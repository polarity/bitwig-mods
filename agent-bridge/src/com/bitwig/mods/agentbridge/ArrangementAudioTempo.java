package com.bitwig.mods.agentbridge;

import bitwig.obf.BrN; // native tempo points
import bitwig.obf.BZZ; // native automation write
import bitwig.obf.Ri2; // native project tempo
import bitwig.obf.RYp; // native audio event playback visitor
import bitwig.obf.ckR; // playback traversal in start-time order
import bitwig.obf.poA; // native audio event
import bitwig.obf.r1; // native automation interpolation
import com.bitwig.extension.api.project.timeline.AudioClip;
import com.bitwig.extension.api.project.timeline.AudioNote;
import com.bitwig.extension.api.project.timeline.WarpMode;
import com.bitwig.extension.api.project.track.Track;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.iface.Lpf;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.lbk; // Bitwig's beat-marker-to-tempo visitor

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import java.util.stream.DoubleStream;

/** Applies the Arranger tempo command to selected clips or track ranges. */
record ArrangementAudioTempo(CmH document, double start, double end) {
    record ClipSource(Track track, AudioClip clip, String id, double start, double end) {}

    List<AudioClip> apply(Track track, List<AudioClip> clips) {
        var contributing = new LinkedHashSet<AudioClip>();
        visit(track, clips, ArrangementAudioTempo::hasBeatMarkers,
                (clip, note, beat, sourceBeat, duration, render) -> contributing.add(clip));
        requireAudio(contributing.isEmpty());
        document.sCA(ArrangerEdits.lane(track), start, end); // Apply Tempo Curve to Arranger
        return clips.stream().filter(contributing::contains).toList();
    }

    List<AudioClip> apply(List<Track> tracks) {
        var events = new ArrayList<PlayedAudio>();
        for (int priority = 0; priority < tracks.size(); priority++) {
            Track track = tracks.get(priority);
            collect(track, clips(track), priority, events);
        }
        requireAudio(events.isEmpty());
        return writeTempo(resolveOverlaps(events), false);
    }

    List<AudioClip> applyClips(List<ClipSource> sources, boolean fitRamps) {
        var events = new ArrayList<PlayedAudio>();
        for (int priority = 0; priority < sources.size(); priority++) {
            var source = sources.get(priority);
            int previous = events.size();
            var bounds = new ArrangementAudioTempo(document, source.start(), source.end());
            bounds.collect(source.track(), List.of(source.clip()), priority, events);
            if (events.size() == previous) {
                throw new RequestError("tempo_source_unavailable",
                        "Clip " + source.id() + " plays no unmuted stretched audio with a beat-marker map.");
            }
        }
        return writeTempo(resolveOverlaps(events), fitRamps);
    }

    private void collect(Track track, List<AudioClip> clips, int rank, List<PlayedAudio> events) {
        visit(track, clips, ArrangementAudioTempo::hasBeatMarkers, (clip, note, beat, sourceBeat, duration, replay) -> {
            double from = Math.max(start, beat);
            double to = Math.min(end, beat + duration);
            if (from < to) events.add(new PlayedAudio(rank, clip, note, from, to, beat, sourceBeat, replay));
        });
    }

    static List<AudioNote> playedNotes(CmH document, ClipSource source) {
        var played = new LinkedHashSet<AudioNote>();
        new ArrangementAudioTempo(document, source.start(), source.end()).visit(source.track(), List.of(source.clip()),
                note -> true, (clip, note, beat, sourceBeat, duration, replay) -> played.add(note));
        return List.copyOf(played);
    }

    static boolean hasBeatMarkers(AudioNote note) {
        var mode = note.getWarpMode();
        return mode != null && mode != WarpMode.RAW && note.getWarpEvents().getWarpMarkerCount() >= 2;
    }

    List<AudioClip> clips(Track track) {
        var result = new ArrayList<AudioClip>();
        for (Object event : track.clipTimeline().getEvents()) {
            if (event instanceof AudioClip clip && clip.getTime() < end && clip.getTime() + clip.getDuration() > start) {
                result.add(clip);
            }
        }
        return result;
    }

    @FunctionalInterface
    private interface Playback {
        void accept(AudioClip clip, AudioNote note, double beat, double sourceBeat, double duration, Replay replay);
    }

    @FunctionalInterface
    private interface Replay {
        void write(RYp visitor, double beat, double offsetShift, double duration);
    }

    private record NoteSource(AudioClip clip, AudioNote note) {}

    private void visit(Track track, List<AudioClip> clips, Predicate<AudioNote> eligible, Playback playback) {
        var sources = new HashMap<Object, NoteSource>();
        for (AudioClip clip : clips) {
            if (clip.isMuted()) continue;
            for (Object event : clip.getContent().getEventTimeline().getEvents()) {
                if (event instanceof AudioNote note && event instanceof ApiObject wrapper && !note.isMuted() && eligible.test(note)) {
                    sources.put(wrapper.getTarget(), new NoteSource(clip, note));
                }
            }
        }
        if (sources.isEmpty()) return;
        // Use the native playback traversal so offsets, loop repeats and selection edges share Bitwig's coordinates.
        ArrangerEdits.lane(track).Gef(start, end, ckR.sCA,
                (event, expression, key, beat, offset, duration, velocity, spread, mute, release, gain) -> {
                    var source = sources.get(event);
                    if (source != null && event instanceof poA audio && duration > 0) {
                        playback.accept(source.clip(), source.note(), beat, audio.qJX() + offset, duration, (visitor, at, shift, length) ->
                                visitor.noteWillBePlayedBack(event, expression, key, at, offset + shift, length,
                                        velocity, spread, mute, release, gain));
                    }
                }, document.PqZ().DYQ());
    }

    private record PlayedAudio(int rank, AudioClip clip, AudioNote note, double start, double end,
                               double originalStart, double sourceBeat, Replay replay) {}
    private record Region(PlayedAudio event, double start, double end) {}

    private static List<Region> resolveOverlaps(List<PlayedAudio> events) {
        events.sort(Comparator.comparingDouble(PlayedAudio::start));
        double[] boundaries = events.stream().flatMapToDouble(event -> DoubleStream.of(event.start(), event.end()))
                .sorted().distinct().toArray();
        var active = new PriorityQueue<>(Comparator.comparingInt(PlayedAudio::rank).thenComparingDouble(PlayedAudio::start));
        var regions = new ArrayList<Region>();
        int next = 0;
        for (int i = 0; i < boundaries.length - 1; i++) {
            double beat = boundaries[i];
            while (next < events.size() && events.get(next).start() <= beat) active.add(events.get(next++));
            while (!active.isEmpty() && active.peek().end() <= beat) active.remove();
            if (active.isEmpty()) continue;
            var winner = active.peek();
            double from = beat;
            if (!regions.isEmpty() && regions.getLast().event() == winner && regions.getLast().end() == beat) {
                from = regions.removeLast().start();
            }
            regions.add(new Region(winner, from, boundaries[i + 1]));
        }
        return regions;
    }

    private List<AudioClip> writeTempo(List<Region> regions, boolean fitRamps) {
        var transport = document.jPe();
        var tempo = transport.FHC();
        var address = tempo.dcC();
        var lanes = transport.IpB();
        var lane = lanes.sCA((Lpf) address);
        if (lane == null) lane = lanes.Gef((Lpf) address);
        var points = (BrN) lane.MgQ().ZRB();
        var edit = new BZZ(address, false);
        // Reuse both halves of Bitwig's native action with the merged sequence of played regions.
        var visitor = new lbk(document, tempo, edit, points, tempo.bvF());
        var contributing = new LinkedHashSet<AudioClip>();
        var shapes = new HashMap<AudioNote, Optional<TempoRamps.Shape>>();
        for (Region region : regions) {
            var event = region.event();
            var ramp = fitRamps ? shapes.computeIfAbsent(event.note(),
                    note -> Optional.ofNullable(TempoRamps.fromMarkers(note.getWarpEvents()))) : Optional.<TempoRamps.Shape>empty();
            if (ramp.isPresent()) {
                writeRamp(edit, points, tempo, region, ramp.get());
            } else {
                event.replay().write(visitor, region.start(), region.start() - event.originalStart(), region.end() - region.start());
            }
            contributing.add(event.clip());
        }
        edit.Gef();
        transport.jZa().beI(true);
        transport.jZa().byf(address);
        return List.copyOf(contributing);
    }

    private static void writeRamp(BZZ edit, BrN points, Ri2 tempo, Region region, TempoRamps.Shape ramp) {
        var event = region.event();
        double from = event.sourceBeat() + region.start() - event.originalStart();
        double to = from + region.end() - region.start();
        edit.beI(points.beI(region.start(), tempo.Heb(ramp.bpmAt(from)), r1.Gef, 0, tempo.bvF()));
        // The first and last fitted lines already extend through the audio edges.
        var knots = ramp.knots();
        for (int i = 1; i < knots.size() - 1; i++) {
            var knot = knots.get(i);
            if (knot.beat() > from && knot.beat() < to) {
                double beat = region.start() + (knot.beat() - from);
                edit.beI(points.beI(beat, tempo.Heb(knot.bpm()), r1.Gef, 0, tempo.bvF()));
            }
        }
        edit.beI(points.beI(region.end(), tempo.Heb(ramp.bpmAt(to)), r1.Gef, 0, tempo.bvF()));
    }

    private static void requireAudio(boolean empty) {
        if (empty) throw new RequestError("tempo_source_unavailable",
                "The selected range contains no unmuted stretched audio with a beat-marker map.");
    }
}
