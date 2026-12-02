package com.bitwig.mods.stepsequencer;

import bitwig.obf.KdW; // editor layer
import bitwig.obf.VJL; // native color
import bitwig.obf.WGw; // track editor layer
import bitwig.obf.XCq; // named drum pad
import bitwig.obf.bjf; // Detail Editor controller
import bitwig.obf.boJ; // a clip's note editor layer
import bitwig.obf.jkg; // note drawing state
import bitwig.obf.ooB; // a clip's note lane for one pitch and channel
import bitwig.obf.wdk; // track
import bitwig.obf.wwN; // MIDI clip
import bitwig.obf.ycA; // track's note and drum-pad model
import bml.pianoroll.Clip;
import bml.pianoroll.Note;
import bml.pianoroll.PianoRoll;
import com.bitwig.base.sound.BkR; // pitch names used in the native note rows
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

record EditorClip(Clip clip, StepGrid.Range range, int channel, double velocity, List<Row> rows, VJL color,
                  LaneLoops loops, double loopDuration, double loopOrigin, int baseSteps) {
    private static final List<Row> CHROMATIC = chromaticRows();

    record Row(int key, String name) {}

    static EditorClip read(bjf editor, StepGrid.Layout layout) {
        boJ lane = clipLane(editor);
        if (lane == null || !(lane.mV_() instanceof wwN nativeClip) || !nativeClip.Fho()) {
            return null;
        }
        Clip clip = PianoRoll.clip(nativeClip);
        double start = nativeClip.dC_();
        double end = nativeClip.Gtj();
        if (nativeClip.Ptj()) {
            end = Math.max(end, nativeClip.Cvo().rqH());
        }
        if (clip == null || !Double.isFinite(start) || !Double.isFinite(end) || end <= start) {
            return null;
        }
        LaneLoops loops = LaneLoopClip.read(clip);
        double origin = LaneLoopClip.origin(clip);
        int channel = lane.mb_();
        var range = loops == null ? new StepGrid.Range(start, end, layout)
                : new StepGrid.Range(0, loops.patternBeats(), loops.layout());
        jkg drawing = lane.IHn();
        double velocity = drawing == null ? 0.0 : drawing.SkU();
        return new EditorClip(clip, range, channel, velocity > 0 ? velocity : 100.0 / 127.0,
                rows(lane, nativeClip, clip, loops, channel), nativeClip.znu(), loops,
                loops == null ? 0 : LaneLoopClip.duration(clip), origin,
                loops == null ? LaneLoopClip.patternSteps(clip, range) : loops.steps());
    }

    private static boJ clipLane(bjf editor) {
        if (editor.Ptj() == null) {
            return null;
        }
        if (editor.Gtj() instanceof boJ focused) {
            return focused;
        }
        boJ onlyClip = null;
        for (Object layer : editor.QNK()) {
            if (!(layer instanceof boJ clip)) {
                continue;
            }
            if (onlyClip != null && onlyClip.mV_() != clip.mV_()) {
                return null;
            }
            onlyClip = clip;
        }
        return onlyClip;
    }

    private static List<Row> rows(boJ lane, wwN clip, Clip wrapped, LaneLoops loops, int channel) {
        KdW layer = lane.wvR();
        KdW trackLayer = layer == null ? null : layer.Xzi();
        wdk track = trackLayer instanceof WGw nativeTrack ? nativeTrack.gj_()
                : clip.pS() instanceof wdk clipTrack ? clipTrack : null;
        if (track == null || !(track.Jq() instanceof ycA pads)) {
            return CHROMATIC;
        }
        TreeMap<Integer, Row> named = new TreeMap<>();
        for (Object item : pads.BXY()) {
            if (item instanceof XCq pad && pad.THY() >= 0 && pad.THY() < 128) {
                String pitch = BkR.vhT(pad.THY(), true);
                String name = pad.vhT();
                named.put(pad.THY(), new Row(pad.THY(), name == null || name.isBlank() || name.equals(pitch)
                        ? pitch : pitch + "  " + name));
            }
        }
        if (named.isEmpty()) {
            return CHROMATIC;
        }
        if (loops == null) {
            for (Object item : clip.A1().JJF().A1()) {
                if (item instanceof ooB noteLane && !noteLane.vhT().isEmpty()) {
                    int key = noteLane.THY();
                    named.putIfAbsent(key, new Row(key, BkR.vhT(key, true)));
                }
            }
        } else {
            templateNotes(wrapped, loops, 0, loops.patternBeats(), channel)
                    .forEach(note -> named.putIfAbsent(note.key(), new Row(note.key(), BkR.vhT(note.key(), true))));
        }
        return List.copyOf(named.descendingMap().values());
    }

    boolean chromatic() {
        return rows == CHROMATIC;
    }

    double playbackBeat(bjf editor, long frameTime) {
        if (!editor.Msw().RGN()) {
            return Double.NaN;
        }
        // The clip's native playback provider reports content time, including launcher and loop playback.
        wwN nativeClip = (wwN) clip.bitwigClip();
        double beat = nativeClip.E3I(frameTime);
        return beat == -1.0 ? Double.NaN : beat;
    }

    List<StepGrid.Event<StepNote>> notes(double start, double end) {
        var nativeNotes = loops == null ? clip.notesBetween(start, end).stream() : templateNotes(clip, loops, start, end, channel);
        return nativeNotes.map(note -> {
                    double offset = loops == null ? 0 : loops.templateOrigin(note.start());
                    return new StepGrid.Event<>(StepNote.read(note), note.key(), note.channel(),
                            note.start() - offset, note.end() - offset, note.velocity());
                })
                .toList();
    }

    private static java.util.stream.Stream<Note> templateNotes(Clip clip, LaneLoops loops, double start, double end, int channel) {
        return java.util.stream.DoubleStream.of(loops.templateStart(), loops.mutedTemplateStart())
                .mapToObj(origin -> clip.notesBetween(origin + start, origin + end))
                .flatMap(List::stream).filter(note -> note.channel() == channel);
    }

    LaneLoops laneSettings() {
        return loops == null ? new LaneLoops(range.layout(), 0, java.util.Map.of(), baseSteps) : loops;
    }

    private static List<Row> chromaticRows() {
        List<Row> rows = new ArrayList<>(128);
        for (int key = 127; key >= 0; key--) {
            rows.add(new Row(key, BkR.vhT(key, true)));
        }
        return List.copyOf(rows);
    }
}
