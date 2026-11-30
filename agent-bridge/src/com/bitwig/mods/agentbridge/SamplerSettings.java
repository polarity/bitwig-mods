package com.bitwig.mods.agentbridge;

import bitwig.obf.KUZ; // native single-sample or zone resource
import bitwig.obf.ci; // native sample loop mode
import bitwig.obf.dfL; // persisted enum field
import bitwig.obf.kte; // Sample Player descriptor
import com.bitwig.flt.document.api.document.ApiSingleSampleResource;
import com.bitwig.ramona.core.WG;
import com.bitwig.ramona.core.ytz;

import java.util.Arrays;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class SamplerSettings {
    private SamplerSettings() {}

    record Player(ytz model, dfL field) {
        static Player of(ytz model) {
            return new Player(model, ((kte) model.ni_()).wLf());
        }

        String mode() { return field.byf(model).Gef(); }

        String[] choices() {
            return Arrays.stream(field.Bqk().Gef()).map(WG::Gef).toArray(String[]::new);
        }

        WG modeFor(String value) {
            return Arrays.stream(field.Bqk().Gef()).filter(mode -> mode.Gef().equals(value)).findFirst()
                    .orElseThrow(() -> Arguments.invalid("Choose playback_mode from device_resources_get."));
        }

        void set(WG mode) {
            field.Gef(model, mode);
        }
    }

    private record Region(double start, double end) {
        static Region read(Arguments args, String startField, String endField,
                           double oldStart, double oldEnd, double duration) {
            double start = args.has(startField) ? args.number(startField, 0, duration) : oldStart;
            double end = args.has(endField) ? args.number(endField, 0, duration) : oldEnd;
            if ((args.has(startField) || args.has(endField)) && start >= end) {
                throw Arguments.invalid(startField + " must be earlier than " + endField + ".");
            }
            return new Region(start, end);
        }
    }

    static Map<String, Object> read(KUZ sample) {
        var api = new ApiSingleSampleResource(sample);
        return fields("root_key", api.getRootKey(), "sample_start_seconds", api.getSampleStart(),
                "sample_end_seconds", api.getSampleEnd(), "loop_start_seconds", api.getLoopStart(),
                "loop_end_seconds", api.getLoopEnd(), "loop_crossfade_seconds", api.getLoopCrossfade(),
                "gain_db", api.getGain(), "detune_semitones", api.getDetune(), "loop_mode", sample.iFu().Gef());
    }

    static void edit(KUZ sample, Arguments args) {
        var api = new ApiSingleSampleResource(sample);
        var source = sample.IKw();
        double duration = source == null ? 0 : source.Bqk();
        if (!Double.isFinite(duration) || duration <= 0) {
            throw new RequestError("sample_unreadable", "Bitwig could not determine the sample duration.");
        }
        var playback = Region.read(args, "sample_start_seconds", "sample_end_seconds",
                api.getSampleStart(), api.getSampleEnd(), duration);
        var loop = Region.read(args, "loop_start_seconds", "loop_end_seconds",
                api.getLoopStart(), api.getLoopEnd(), duration);
        Double crossfade = number(args, "loop_crossfade_seconds", 0, Math.max(0, loop.end - loop.start));
        Double gain = number(args, "gain_db", -60, 24);
        Double detune = number(args, "detune_semitones", -64, 64);
        Integer root = args.has("root_key") ? args.integer("root_key", 0, 127) : null;
        ci loopMode = args.has("loop_mode") ? switch (args.string("loop_mode")) {
            case "off" -> ci.beI;
            case "loop" -> ci.Gef;
            case "ping_pong" -> ci.sCA;
            default -> throw Arguments.invalid("loop_mode must be off, loop or ping_pong.");
        } : null;

        // Widen each region first so an edit can move its start beyond the old end.
        if (args.has("sample_end_seconds") && playback.end > api.getSampleEnd()) api.setSampleEnd(playback.end);
        if (args.has("sample_start_seconds")) api.setSampleStart(playback.start);
        if (args.has("sample_end_seconds")) api.setSampleEnd(playback.end);
        if (args.has("loop_end_seconds") && loop.end > api.getLoopEnd()) api.setLoopEnd(loop.end);
        if (args.has("loop_start_seconds")) api.setLoopStart(loop.start);
        if (args.has("loop_end_seconds")) api.setLoopEnd(loop.end);
        if (crossfade != null) api.setLoopCrossfade(crossfade);
        if (loopMode != null) sample.beI(loopMode);
        if (gain != null) api.setGain(gain);
        if (detune != null) api.setDetune(detune);
        if (root != null) api.setRootKey(root);
    }

    private static Double number(Arguments args, String name, double min, double max) {
        return args.has(name) ? args.number(name, min, max) : null;
    }
}
