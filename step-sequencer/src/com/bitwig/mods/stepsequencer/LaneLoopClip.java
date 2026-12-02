package com.bitwig.mods.stepsequencer;

import bitwig.obf.LYu; // native instrument note
import bitwig.obf.wwN; // native instrument note clip
import bitwig.obf.ycA; // native track
import bml.pianoroll.Clip;
import bml.pianoroll.Note;
import bml.pianoroll.PianoRoll;
import bml.pianoroll.Refused;
import com.bitwig.flt.document.api.document.ApiInstrumentNoteClipEvent;
import com.bitwig.flt.document.api.document.ApiModificationProcessor;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.core.master.IoW; // native undoable change
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A native playing region plus editable native note templates beyond its loop end. */
final class LaneLoopClip {
    private static final double TICK = 1.0 / 1048576;
    // Muted native notes keep clip settings in the same project and Undo group as the generated notes.
    private static final int SETTINGS_CHANNEL = 15;
    private static final double HEADER_TIME = 384 + 29.0 / 1024;
    private static final double LANE_SETTINGS_START = 385;
    private static final double LANE_SETTINGS_END = LANE_SETTINGS_START + 16 * 128 / 32.0;
    private static final double MARKER_LENGTH = 1.0 / 128;

    private LaneLoopClip() {}

    private static final double MULTIPAGE_HEADER = 6144;
    private static final double MULTIPAGE_LANES = 6145;

    static LaneLoops read(Clip clip) {
        int header = markerPitch(clip, MULTIPAGE_HEADER);
        boolean multipage = header >= 96 && header < 114;
        int span = 0;
        boolean usePatternLength = false;
        if (multipage) {
            int low = markerPitch(clip, MULTIPAGE_HEADER + 0.125);
            int high = markerPitch(clip, MULTIPAGE_HEADER + 0.25);
            if (low < 0 || high < 0 || high >= 64) return null;
            usePatternLength = high >= 32;
            span = 1 + low + 128 * (high % 32);
        } else {
            header = markerPitch(clip, HEADER_TIME);
            if (header < 96 || header >= 114) return null;
        }
        var config = LaneLoops.fromHeader(header, Map.of(), span);
        double start = multipage ? MULTIPAGE_LANES : LANE_SETTINGS_START;
        var codes = new HashMap<Integer, Integer>();
        for (Object item : nativeClip(clip).Zai().vhT(start, start + 64)) {
            if (!(item instanceof LYu note) || !isMarker(note)) continue;
            double offset = (note.bNE() - start) * (multipage ? 64 : 32);
            if (offset < 0 || offset != Math.rint(offset)) continue;
            int slot = (int) offset;
            int code = note.vhT();
            if (multipage && slot % 2 == 1) code *= 128;
            codes.merge(multipage ? slot / 2 : slot, code, Integer::sum);
        }
        var lanes = new HashMap<LaneLoops.Key, LaneLoops.Lane>();
        codes.forEach((lane, code) -> {
            int steps = multipage ? code / 2 + 1 : code > 32 ? code - 32 : code;
            boolean reverse = multipage ? code % 2 == 1 : code > 32;
            if (steps >= 1 && steps <= config.steps()) {
                lanes.put(new LaneLoops.Key(lane / 128, lane % 128), new LaneLoops.Lane(steps, reverse));
            }
        });
        var stored = LaneLoops.fromHeader(header, lanes, span);
        return usePatternLength ? stored.usePatternLength() : stored;
    }

    private static int markerPitch(Clip clip, double time) {
        for (Object item : nativeClip(clip).Zai().vhT(time, time + MARKER_LENGTH)) {
            if (item instanceof LYu note && note.bNE() == time && isMarker(note)) return note.vhT();
        }
        return -1;
    }

    static double duration(Clip clip) {
        return new ApiInstrumentNoteClipEvent(nativeClip(clip)).getLoopDuration();
    }

    static double origin(Clip clip) {
        var api = new ApiInstrumentNoteClipEvent(nativeClip(clip));
        return api.isLoopEnabled() ? api.getLoopStart() : api.getPlayStartOffset();
    }

    static int patternSteps(Clip clip, StepGrid.Range range) {
        var api = new ApiInstrumentNoteClipEvent(nativeClip(clip));
        double length = api.isLoopEnabled() ? api.getLoopDuration() : range.end() - origin(clip);
        return (int) Math.max(1, Math.ceil((length - TICK) / range.layout().step()));
    }

    static void edit(EditorClip clip, LaneLoops next, Set<LaneLoops.Key> lanes, String label, Runnable change) {
        var nativeClip = nativeClip(clip.clip());
        var api = new ApiInstrumentNoteClipEvent(nativeClip);
        double anchor = origin(clip.clip());
        boolean first = clip.loops() == null;
        double previousLength = api.isLoopEnabled() ? api.getLoopDuration() : clip.range().end() - anchor;
        double previousDuration = api.getDuration();
        if (first && anchor + previousLength >= MULTIPAGE_HEADER) {
            throw new Refused("The clip extends beyond the supported range for lane editing.");
        }
        if (!first) {
            if (!api.isLoopEnabled()) throw new Refused("Re-enable the clip loop to edit its lanes.");
            verifyRender(clip.clip(), clip.loops(), anchor, previousLength);
        }
        transaction(nativeClip, label, () -> {
            if (first) {
                for (Note note : allNotes(clip.clip())) {
                    if (note.start() >= MULTIPAGE_HEADER) {
                        throw new Refused("This clip contains notes beyond the supported time range for lane editing.");
                    }
                    if (note.start() < anchor || note.start() >= anchor + previousLength) continue;
                    var original = event(note);
                    double templateOrigin = original.PtX() ? next.mutedTemplateStart() : next.templateStart();
                    var template = duplicate(original, templateOrigin + note.start() - anchor, note.end() - note.start());
                    template.lUH(true);
                    insert(nativeClip, key(note), template);
                }
            }
            change.run();
            rebuild(clip.clip(), clip.loops(), next, lanes, anchor, previousLength, previousDuration);
        });
    }

    static void add(Clip clip, LaneLoops config, LaneLoops.Key key, double start, double length, double velocity) {
        double time = config.templateStart() + start;
        var template = LYu.vhT(time, length, velocity);
        template.lUH(true);
        insert(nativeClip(clip), key, template);
    }

    static void remove(Note note) {
        var event = event(note);
        event.NoB().HEY(List.of(event));
    }

    static void placement(Clip clip, LaneLoops config, Note note, StepGrid.Placement placement) {
        double origin = config.templateOrigin(note.start());
        var copy = duplicate(event(note), origin + placement.start(), placement.end() - placement.start());
        remove(note);
        insert(nativeClip(clip), new LaneLoops.Key(note.channel(), placement.key()), copy);
    }

    static void velocity(Note note, double velocity) {
        event(note).vhT(velocity);
    }

    private static void rebuild(Clip clip, LaneLoops previous, LaneLoops config, Set<LaneLoops.Key> changed,
                                double anchor, double previousLength, double previousDuration) {
        var nativeClip = nativeClip(clip);
        var api = new ApiInstrumentNoteClipEvent(nativeClip);
        List<Note> notes = allNotes(clip);
        var templates = templates(notes, config);
        int steps = config.clipSteps(templates.keySet());
        double beats = steps * config.layout().step();
        double intro = anchor - api.getPlayStartOffset();
        double minimum = nativeClip.dz_() == null && previousDuration > previousLength + intro + TICK
                ? previousDuration : TICK;
        double duration = Math.max(minimum, beats + intro);
        boolean all = previous == null || Math.abs(beats - previousLength) > TICK || changed.isEmpty();
        if (all && config.patternSteps() > 0 && config.fixedBeats() == 0 && beats > config.patternBeats()
                && !hasRoom(nativeClip, api, duration)) {
            config = config.usePatternLength();
            steps = config.steps();
            beats = config.patternBeats();
            duration = Math.max(minimum, beats + intro);
        }
        if (all) {
            if (!hasRoom(nativeClip, api, duration)) throw new Refused("The new loop needs more room on this Arranger track.");
            for (Note note : notes) {
                if (note.start() >= anchor + previousLength && note.start() < anchor + beats
                        && !templateNote(note, config)) {
                    throw new Refused("The new loop would overlap notes outside the current loop.");
                }
            }
        }
        Map<LaneLoops.Key, List<LaneLoops.Hit<StepNote>>> rendered = render(config, templates, steps);
        if (!config.equals(previous)) writeSettings(clip, config);
        for (Note note : notes) {
            if (note.start() >= anchor && note.start() < anchor + previousLength
                    && (all || changed.contains(key(note)))) {
                remove(note);
            }
        }
        for (var entry : rendered.entrySet()) {
            if (!all && !changed.contains(entry.getKey())) continue;
            for (var hit : entry.getValue()) {
                var source = hit.source().note();
                var copy = duplicate(event(source), anchor + hit.start(), hit.end() - hit.start());
                copy.lUH(source.start() >= config.mutedTemplateStart());
                insert(nativeClip, entry.getKey(), copy);
            }
        }
        if (all) {
            api.setLoopStart(anchor);
            api.setLoopDuration(beats);
            api.setIsLoopEnabled(true);
        }
        if (api.getDuration() != duration) {
            api.setDuration(duration);
        }
        if (nativeClip.dz_() != null) {
            double stop = api.getPlayStartOffset() + duration;
            if (nativeClip.Gtj() != stop) nativeClip.tFJ(stop);
        }
    }

    private static boolean hasRoom(wwN clip, ApiInstrumentNoteClipEvent api, double length) {
        if (clip.dz_() != null || clip.dy_() == null || !(clip.dy_().Jq() instanceof ycA nativeTrack)) return true;
        double start = api.getTime();
        for (Object event : new ApiTrack(nativeTrack).clipTimeline().getEvents()) {
            if (event instanceof com.bitwig.extension.api.project.timeline.Clip other
                    && Math.abs(other.getTime() - start) >= TICK
                    && other.getTime() < start + length && other.getTime() + other.getDuration() > start) {
                return false;
            }
        }
        return true;
    }

    private static Map<LaneLoops.Key, List<LaneLoops.Hit<StepNote>>> render(
            LaneLoops config, Map<LaneLoops.Key, List<StepGrid.Event<StepNote>>> templates, int steps) {
        var result = new HashMap<LaneLoops.Key, List<LaneLoops.Hit<StepNote>>>();
        int count = 0;
        for (var entry : templates.entrySet()) {
            var hits = config.render(entry.getKey(), entry.getValue(), steps);
            count += hits.size();
            if (count > LaneLoops.MAX_NOTES) throw new Refused("This render is too dense. Choose a shorter fixed clip length.");
            result.put(entry.getKey(), hits);
        }
        return result;
    }

    private static void verifyRender(Clip clip, LaneLoops config, double anchor, double loopBeats) {
        List<Note> notes = allNotes(clip);
        var template = templates(notes, config);
        int clipSteps = config.clipSteps(template.keySet());
        if (Math.abs(clipSteps * config.layout().step() - loopBeats) > TICK) throw changedElsewhere();
        var expected = new ArrayList<Signature>();
        render(config, template, clipSteps).forEach((key, hits) -> hits.forEach(hit ->
                expected.add(Signature.of(hit.source(), anchor + hit.start(), anchor + hit.end(),
                        hit.source().note().start() >= config.mutedTemplateStart()))));
        var actual = new ArrayList<Signature>();
        for (Note note : notes) {
            if (note.start() >= anchor && note.start() < anchor + loopBeats) {
                actual.add(Signature.of(StepNote.read(note), note.start(), note.end(), event(note).PtX()));
            }
        }
        expected.sort(Signature.ORDER);
        actual.sort(Signature.ORDER);
        if (!expected.equals(actual)) throw changedElsewhere();
    }

    private record Signature(int channel, int key, long start, long end, double velocity, int repeat, double chance,
                             boolean muted) {
        static final Comparator<Signature> ORDER = Comparator.comparingInt(Signature::channel)
                .thenComparingInt(Signature::key).thenComparingLong(Signature::start).thenComparingLong(Signature::end);

        static Signature of(StepNote note, double start, double end, boolean muted) {
            return new Signature(note.note().channel(), note.note().key(), Math.round(start / TICK), Math.round(end / TICK),
                    note.note().velocity(), note.repeat(), note.chance(), muted);
        }
    }

    private static Refused changedElsewhere() {
        return new Refused("The clip notes or loop were changed in Bitwig. Undo that change to continue editing its lanes.");
    }

    private static Map<LaneLoops.Key, List<StepGrid.Event<StepNote>>> templates(List<Note> notes, LaneLoops config) {
        var result = new HashMap<LaneLoops.Key, List<StepGrid.Event<StepNote>>>();
        for (Note note : notes) {
            if (templateNote(note, config)) {
                double origin = config.templateOrigin(note.start());
                result.computeIfAbsent(key(note), ignored -> new ArrayList<>()).add(
                        new StepGrid.Event<>(StepNote.read(note), note.key(), note.channel(),
                                note.start() - origin, note.end() - origin, note.velocity()));
            }
        }
        return result;
    }

    private static boolean templateNote(Note note, LaneLoops config) {
        double origin = config.templateOrigin(note.start());
        return note.start() >= origin && note.start() < origin + config.patternBeats() && event(note).PtX();
    }

    private static boolean settingsNote(Note note, LaneLoops config) {
        return (config.patternSteps() == 0
                ? note.start() == HEADER_TIME || note.start() >= LANE_SETTINGS_START && note.start() < LANE_SETTINGS_END
                : note.start() >= MULTIPAGE_HEADER && note.start() < MULTIPAGE_LANES + 64)
                && isMarker(event(note));
    }

    private static boolean isMarker(LYu note) {
        return note.pKm() == SETTINGS_CHANNEL && note.PtX() && note.NkU() == MARKER_LENGTH;
    }

    private static void writeSettings(Clip clip, LaneLoops config) {
        boolean multipage = config.patternSteps() > 0;
        double header = multipage ? MULTIPAGE_HEADER : HEADER_TIME;
        double lanesStart = multipage ? MULTIPAGE_LANES : LANE_SETTINGS_START;
        clip.notesBetween(header, lanesStart + 64).stream()
                .filter(note -> settingsNote(note, config)).forEach(LaneLoopClip::remove);
        wwN nativeClip = nativeClip(clip);
        insertMarker(nativeClip, config.headerPitch(), header);
        if (multipage) {
            int span = config.patternSteps() - 1;
            insertMarker(nativeClip, span % 128, header + 0.125);
            int upper = span / 128 + (config.fixedBeats() == LaneLoops.PATTERN_LENGTH ? 32 : 0);
            insertMarker(nativeClip, upper, header + 0.25);
        }
        config.lanes().forEach((key, lane) -> {
            double position = lanesStart + (key.channel() * 128 + key.pitch()) / 32.0;
            if (multipage) {
                int code = 2 * (lane.steps() - 1) + (lane.reverse() ? 1 : 0);
                insertMarker(nativeClip, code % 128, position);
                if (code >= 128) insertMarker(nativeClip, code / 128, position + 1.0 / 64);
            } else {
                insertMarker(nativeClip, lane.steps() + (lane.reverse() ? 32 : 0), position);
            }
        });
    }

    private static void insertMarker(wwN clip, int pitch, double start) {
        var note = LYu.vhT(start, MARKER_LENGTH, 0.5);
        note.lUH(true);
        insert(clip, new LaneLoops.Key(SETTINGS_CHANNEL, pitch), note);
    }
    private static LaneLoops.Key key(Note note) { return new LaneLoops.Key(note.channel(), note.key()); }
    private static LYu event(Note note) { return (LYu) note.bitwigNote(); }
    private static wwN nativeClip(Clip clip) { return (wwN) clip.bitwigClip(); }
    private static List<Note> allNotes(Clip clip) { return clip.notesBetween(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY); }

    private static LYu duplicate(LYu source, double start, double length) {
        var copy = (LYu) source.clone();
        copy.A1(Math.round(start / TICK) * TICK);
        copy.lUH(Math.round(length / TICK) * TICK);
        return copy;
    }

    private static void insert(wwN clip, LaneLoops.Key key, LYu note) {
        clip.Zai().THY(key.channel(), key.pitch(), true).kpO(note);
    }

    private static void transaction(wwN clip, String label, Runnable operation) {
        var history = clip.MnS().tHb();
        if (history.pxl() != null && history.pxl().E3I()) {
            throw new Refused("Finish the current Bitwig edit first.");
        }
        var change = new IoW();
        if (!change.vhT(clip, label)) throw new Refused("Bitwig could not start the Undo step.");
        try {
            var pending = history.jRZ();
            if (pending == null) throw new Refused("Bitwig did not open an Undo step.");
            final Throwable[] failure = {null};
            ApiModificationProcessor.modify(() -> {
                try {
                    operation.run();
                } catch (RuntimeException | LinkageError | AssertionError error) {
                    while (pending.Msw()) {
                        pending.eCM();
                        history.UlY();
                    }
                    pending.KD = true;
                    failure[0] = error;
                }
            });
            if (failure[0] instanceof RuntimeException error) throw error;
            if (failure[0] instanceof Error error) throw error;
        } finally {
            if (!change.E3I()) StepSequencer.MOD.log(label + ": Bitwig could not close the Undo step");
        }
    }
}
