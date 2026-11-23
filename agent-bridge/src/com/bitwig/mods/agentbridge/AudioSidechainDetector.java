package com.bitwig.mods.agentbridge;

import bitwig.obf.Ae2; // native scalar parameter
import bitwig.obf.ge; // native display unit
import bitwig.obf.gf; // native unit conversion
import bitwig.obf.lpr; // indexed parameter atom
import bitwig.obf.xdh; // continuous parameter atom
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.flt.document.core.master.device.QFr;
import com.bitwig.ramona.core.m1k;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Detector controls stored in the stock Audio Sidechain modulator's contents. */
final class AudioSidechainDetector {
    private static final String AUDIO_SIDECHAIN = "def3115e-319c-46ce-924f-6adb4f4cf95f";
    private final List<Control> controls;
    private final lpr mode;

    static AudioSidechainDetector forModulator(QFr modulator) {
        var type = modulator.ZRB();
        return type != null && AUDIO_SIDECHAIN.equals(type.beI()) ? new AudioSidechainDetector(modulator) : null;
    }

    private AudioSidechainDetector(QFr modulator) {
        var contents = modulator.MvA();
        List<?> atoms = contents == null ? List.of() : m1k.beI(contents, Ae2.class, null).toList();
        controls = List.of(
                new Control("low_cut_hz", atom(atoms, "LOW_CUT", xdh.class), Unit.HERTZ),
                new Control("high_cut_hz", atom(atoms, "HIGH_CUT", xdh.class), Unit.HERTZ),
                new Control("rise_ms", atom(atoms, "ATTACK", xdh.class), Unit.MILLISECONDS),
                new Control("fall_ms", atom(atoms, "RELEASE", xdh.class), Unit.MILLISECONDS));
        mode = atom(atoms, "MODE", lpr.class);
        if (mode.pKg().ymo() != 2) throw unavailable("Peak/RMS");
    }

    Map<String, Object> read() {
        var result = fields("mode", switch (mode.pKg().Gef(mode.byf())) {
            case 0 -> "peak";
            case 1 -> "rms";
            default -> throw unavailable("Peak/RMS");
        });
        for (var control : controls) result.put(control.key(), control.value());
        return result;
    }

    Runnable prepare(Arguments args) {
        args.only("low_cut_hz", "high_cut_hz", "rise_ms", "fall_ms", "mode");
        var edits = new ArrayList<Runnable>();
        for (var control : controls) {
            if (args.has(control.key())) edits.add(control.edit(args));
        }
        if (args.has("mode")) {
            if (mode.zFd()) throw Arguments.invalid("The detector mode is read-only.");
            int index = switch (args.string("mode")) {
                case "peak" -> 0;
                case "rms" -> 1;
                default -> throw Arguments.invalid("mode must be peak or rms.");
            };
            int nativeValue = mode.pKg().Bqk(index).beI();
            edits.add(() -> mode.Gef(nativeValue));
        }
        if (edits.isEmpty()) throw Arguments.invalid("Provide at least one detector setting.");
        return () -> edits.forEach(Runnable::run);
    }

    private record Control(String key, xdh atom, Unit unit) {
        double value() { return fromNative(atom.GwM()); }

        Runnable edit(Arguments args) {
            if (atom.zFd()) throw Arguments.invalid(key + " is read-only.");
            var range = atom.XdI();
            double nativeMinimum = range.scr();
            double nativeMaximum = range.ZRB();
            double value = args.number(key, fromNative(nativeMinimum), fromNative(nativeMaximum));
            double converted = gf.beI(value, ge.beI(unit.getID()), range.BCC());
            if (!Double.isFinite(converted)) throw Arguments.invalid(key + " is outside the native range.");
            double nativeValue = Math.clamp(converted, nativeMinimum, nativeMaximum);
            return () -> atom.d_(nativeValue);
        }

        private double fromNative(double value) {
            return gf.beI(value, atom.XdI().BCC(), ge.beI(unit.getID()));
        }
    }

    private static <T> T atom(List<?> atoms, String key, Class<T> type) {
        return atoms.stream().filter(item -> item instanceof Ae2 atom && key.equals(atom.az_()))
                .filter(type::isInstance).map(type::cast).findFirst().orElseThrow(() -> unavailable(key));
    }

    private static RequestError unavailable(String control) {
        return new RequestError("sidechain_detector_unavailable", "Bitwig did not expose the Audio Sidechain " + control + " control.");
    }
}
