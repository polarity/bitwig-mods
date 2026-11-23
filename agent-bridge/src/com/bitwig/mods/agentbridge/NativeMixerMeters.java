package com.bitwig.mods.agentbridge;

import bitwig.obf.MMx; // native meter atom
import bitwig.obf.PiT; // mixer channel, including the mixer channel behind a group
import bitwig.obf.dCo; // engine value subscription
import bitwig.obf.mWt; // one channel of the native stereo meter
import com.bitwig.flt.document.core.master.CmH;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativeMixerMeters {
    private NativeMixerMeters() {}

    record Source(PiT track, String id, String name) {
        MMx meter() {
            return track.LYs().ymo(); // channel strip output, including its fader
        }
    }

    static CompletableFuture<Object> read(CmH document, String projectId, List<Source> sources) {
        var result = new CompletableFuture<Object>();
        var subscriptions = new ArrayList<dCo>();
        try {
            for (Source source : sources) {
                var subscription = source.meter().GwM();
                subscription.beI();
                subscriptions.add(subscription);
            }
        } catch (Throwable failure) {
            release(subscriptions);
            throw failure;
        }

        // Hidden mixer strips have no UI subscriber. Let the engine deliver meter blocks.
        CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS).execute(() -> document.waj().asyncExec(() -> {
            try {
                NativeTransport.requireEngine(document);
                var tracks = sources.stream().map(NativeMixerMeters::readTrack).toList();
                result.complete(fields("project_id", projectId, "tracks", tracks));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            } finally {
                release(subscriptions);
            }
        }));
        return result;
    }

    private static void release(List<dCo> subscriptions) {
        for (var subscription : subscriptions.reversed()) subscription.MgQ();
    }

    private static Map<String, Object> readTrack(Source source) {
        var meter = source.meter();
        return fields("track_id", source.id(), "name", source.name(),
                "channels", List.of(channel("left", meter.beI(0)), channel("right", meter.beI(1))),
                "peak_hold_db", decibels(meter.Bqk()), "overload", meter.byf().getBoolValue());
    }

    static void resetPeakHold(PiT track) {
        track.LYs().ymo().ZRB();
    }

    private static Map<String, Object> channel(String label, mWt meter) {
        // The native Mix view uses the same display-scaled RMS and peak amplitudes.
        return fields("channel", label, "peak_db", decibels(meter.BBg()), "rms_db", decibels(meter.beI()));
    }

    private static Double decibels(double amplitude) {
        return amplitude > 0 && Double.isFinite(amplitude) ? 20 * Math.log10(amplitude) : null;
    }
}
