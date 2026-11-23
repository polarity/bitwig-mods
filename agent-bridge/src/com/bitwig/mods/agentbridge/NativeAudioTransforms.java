package com.bitwig.mods.agentbridge;

import bitwig.obf.EnZ; // the executor Bitwig uses for Normalize
import bitwig.obf.Pws; // native timeline edit context
import bitwig.obf.aoP; // Bitwig beat rounding
import bitwig.obf.ee; // timeline-to-source timing
import bitwig.obf.ge; // display unit
import bitwig.obf.gf; // parameter unit conversion
import bitwig.obf.lbh; // native linear amplitude to dB conversion
import bitwig.obf.poA; // native audio event

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Source and time transforms used by Bitwig's Audio Event editor. */
final class NativeAudioTransforms {
    private NativeAudioTransforms() {}

    static void slip(poA event, double startSeconds, ee context) {
        if (event.ZRB()) {
            event.CKj(startSeconds);
            event.y3f(event.beI(context)); // update Raw's cached source end using the project tempo
        } else {
            event.CKj(aoP.beI(event.Ml2().Gef(startSeconds))); // the existing warp map owns the beat-to-time conversion
        }
        event.n1g();
    }

    static void reverse(poA event, boolean reversed, Pws context) {
        if (event.gNZ() != reversed) event.beI(context); // native Reverse also mirrors the event's expressions
    }

    static void scale(poA event, double start, double length, Pws context) {
        event.beI(0.0, event.ckt(), length, context);
        event.scr(start);
        event.Bqk(length);
    }

    static double scaledLength(double length, double factor) {
        return aoP.beI(length * factor);
    }

    static double scaledStart(double start, double anchor, double factor) {
        return aoP.beI(start, factor, anchor);
    }

    record PeakSource(String eventId, Supplier<?> peak) {
        Peak read() {
            if (!(peak.get() instanceof Number result) || !Double.isFinite(result.doubleValue()) || result.doubleValue() < 0) {
                throw new RequestError("audio_source_unavailable", "Bitwig could not read the source for event " + eventId + ".");
            }
            return new Peak(eventId, result.doubleValue());
        }
    }

    record Peak(String eventId, double amplitude) {
        Map<String, Object> apply(poA event) {
            if (amplitude == 0) return fields("event_id", eventId, "peak", amplitude, "normalized", false, "reason", "silent");
            var gain = event.EVg().JrT();
            gain.XnJ(-lbh.BBg(amplitude)); // native Normalize writes one gain point at the event's start
            double decibels = gf.beI(gain.Gef(0).beI(), gain.tWW().BCC(), ge.MgQ);
            return fields("event_id", eventId, "peak", amplitude, "normalized", true, "gain_db", decibels);
        }
    }

    static PeakSource peakSource(poA event, String eventId, ee context) {
        var sample = event.aKN();
        var file = event.GKF();
        if (sample == null || file == null) {
            throw new RequestError("audio_source_unavailable", "Bitwig did not resolve the source for event " + eventId + ".");
        }
        double start = event.odI();
        double end = event.beI(context);
        if (!(Double.isFinite(start) && Double.isFinite(end)) || start == end) {
            throw new RequestError("audio_source_unavailable", "Bitwig did not return a playable source range for event " + eventId + ".");
        }
        return new PeakSource(eventId, sample.Gef(file.tWW(), Math.min(start, end), Math.max(start, end)));
    }

    static CompletableFuture<List<Peak>> analyze(List<PeakSource> sources) {
        return CompletableFuture.supplyAsync(() -> sources.stream().map(PeakSource::read).toList(), EnZ.MgQ);
    }
}
