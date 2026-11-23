package com.bitwig.mods.agentbridge;

import bitwig.obf.Tjg; // Detect Event Tempo analysis and event updates
import bitwig.obf.anN; // loaded audio analysis source
import bitwig.obf.aor; // detected audio onsets
import bitwig.obf.fnU; // analysis result
import bitwig.obf.poA; // native audio event
import com.bitwig.base.io.Lpf;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.fRJ; // audio source reference
import com.bitwig.samplefile.Dr3; // native beat-marker map

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Analyzes selected audio through Bitwig before changing either the events or the tempo lane. */
final class NativeTempoDetection {
    private NativeTempoDetection() {}

    private record Target(String clipId, String eventId, poA event, fRJ file, Lpf path) {}

    record Detected(String clipId, String eventId, poA event, fRJ file, Dr3 markers) {
        Map<String, Object> apply() {
            if (event.L_() == null || event.GKF() != file) {
                throw new RequestError("project_changed", "The audio source for event " + eventId + " changed during tempo detection.");
            }
            // Match Detect Event Tempo's Preserve Sample Position option.
            Tjg.beI(event, file.Bqk(), markers);
            Tjg.beI(markers, event, event.Ml2(), true);
            int count = event.Ml2().beI().size();
            if (event.ZRB() || count < 2) {
                throw new RequestError("tempo_detection_unconfirmed", "Bitwig did not apply detected markers to event " + eventId + ".");
            }
            return ProjectAccess.fields("clip_id", clipId, "event_id", eventId, "beat_marker_count", count);
        }
    }

    static CompletableFuture<List<Detected>> analyze(CmH document, List<ArrangementAudioTempo.ClipSource> sources,
                                                      double minBpm, double maxBpm, Function<Object, String> id) {
        var targets = new ArrayList<Target>();
        var seen = new HashSet<poA>();
        for (var source : sources) {
            var notes = ArrangementAudioTempo.playedNotes(document, source);
            if (notes.isEmpty()) {
                throw new RequestError("tempo_source_unavailable", "Clip " + source.id() + " plays no unmuted audio.");
            }
            for (var note : notes) {
                if (ArrangementAudioTempo.hasBeatMarkers(note)) continue;
                if (!(note instanceof ApiObject wrapper && wrapper.getTarget() instanceof poA event)) {
                    throw new RequestError("audio_source_unavailable", "Bitwig did not supply the audio event in clip " + source.id() + ".");
                }
                if (!seen.add(event)) continue;
                var reference = event.GKF();
                var path = reference == null ? null : reference.beI();
                if (path == null || path.byf() || path.beI() == null || !path.beI().isFile()) {
                    throw new RequestError("audio_source_unavailable", "Clip " + source.id() + " needs a readable local audio source.");
                }
                targets.add(new Target(source.id(), id.apply(event), event, reference, path));
            }
        }

        var analyses = new HashMap<Lpf, CompletableFuture<Dr3>>();
        var jobs = new ArrayList<CompletableFuture<Detected>>();
        for (var target : targets) {
            var analysis = analyses.computeIfAbsent(target.path(), path -> detect(document, target, minBpm, maxBpm));
            jobs.add(analysis.thenApply(markers ->
                    new Detected(target.clipId(), target.eventId(), target.event(), target.file(), markers)));
        }
        return CompletableFuture.allOf(jobs.toArray(CompletableFuture<?>[]::new))
                .thenApply(ignored -> jobs.stream().map(CompletableFuture::join).toList());
    }

    private static CompletableFuture<Dr3> detect(CmH document, Target target, double minBpm, double maxBpm) {
        return target.file().XUO().toCompletableFuture().thenComposeAsync(source -> {
            if (!(source instanceof anN sample)) {
                throw new RequestError("audio_source_unavailable", "Bitwig could not load the audio for clip " + target.clipId() + ".");
            }
            // Use the native change-detection defaults, and analyze the signal even when the filename suggests a BPM.
            CompletableFuture<?> analysis = Tjg.beI(document.RU1(), sample.ymo().Heb(), false, false,
                    target.path(), minBpm, maxBpm, sample, 0.25, true, 8.0);
            return analysis.handle((result, failure) -> {
                if (failure != null) AgentBridge.MOD.log("Could not analyze event tempo", failure);
                return result instanceof fnU detected ? detected.beI() : null;
            }).thenCompose(nativeMap -> {
                CompletableFuture<?> onsets = sample.Gef(target.path().beI());
                return onsets.handle((result, failure) -> {
                    if (failure != null) AgentBridge.MOD.log("Could not analyze tempo changes from onsets", failure);
                    Dr3 markers = TempoChanges.refine(nativeMap, result instanceof aor detected ? detected : null,
                            sample.Gef(), minBpm, maxBpm);
                    if (markers == null || markers.Gef() < 2 || !markers.beI()) {
                        throw new RequestError("tempo_detection_failed", "Bitwig found no usable tempo in clip " + target.clipId() + ".");
                    }
                    return markers;
                });
            });
        }, document.waj()::asyncExec);
    }
}
