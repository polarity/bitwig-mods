package com.bitwig.mods.stepsequencer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record LaneLoops(StepGrid.Layout layout, int fixedBeats, Map<LaneLoops.Key, LaneLoops.Lane> lanes, int patternSteps) {
    static final int MAX_BEATS = 256;
    static final int MAX_NOTES = 16384;
    static final int MAX_PATTERN_STEPS = 4096;
    static final int PATTERN_LENGTH = -1;

    LaneLoops(StepGrid.Layout layout, int fixedBeats, Map<Key, Lane> lanes) {
        this(layout, fixedBeats, lanes, 0);
    }

    int steps() {
        return patternSteps == 0 ? layout.columns() : patternSteps;
    }

    double patternBeats() {
        return steps() * layout.step();
    }

    double templateStart() {
        return patternSteps == 0 ? 512 : 8192;
    }

    double mutedTemplateStart() {
        return patternSteps == 0 ? 544 : 16384;
    }

    double templateOrigin(double start) {
        return start >= mutedTemplateStart() ? mutedTemplateStart() : templateStart();
    }

    record Key(int channel, int pitch) {
        Key {
            if (channel < 0 || channel > 15 || pitch < 0 || pitch > 127) {
                throw new IllegalArgumentException("Invalid MIDI lane.");
            }
        }
    }

    record Lane(int steps, boolean reverse) {
        int patternStep(int tick) {
            int position = tick % steps;
            return reverse ? steps - 1 - position : position;
        }
    }

    record Hit<T>(T source, double start, double end) {}

    LaneLoops {
        if (fixedBeats != 0 && fixedBeats != 16 && fixedBeats != 32
                && (fixedBeats != PATTERN_LENGTH || patternSteps == 0)) {
            throw new IllegalArgumentException("Invalid fixed clip length.");
        }
        if (patternSteps < 0 || patternSteps > MAX_PATTERN_STEPS) {
            throw new IllegalArgumentException("The clip pattern is too long for lane editing.");
        }
        lanes = Map.copyOf(lanes);
        for (Lane lane : lanes.values()) {
            if (lane.steps < 1 || lane.steps > (patternSteps == 0 ? layout.columns() : patternSteps)) {
                throw new IllegalArgumentException("Invalid lane length.");
            }
        }
    }

    Lane lane(Key key) {
        return lanes.getOrDefault(key, new Lane(steps(), false));
    }

    LaneLoops withLane(Key key, Lane lane) {
        var next = new HashMap<>(lanes);
        if (lane.equals(new Lane(steps(), false))) {
            next.remove(key);
        } else {
            next.put(key, lane);
        }
        return new LaneLoops(layout, fixedBeats, next, patternSteps);
    }

    LaneLoops cycleLengthMode() {
        return new LaneLoops(layout, switch (fixedBeats) {
            case 0 -> 16;
            case 16 -> 32;
            case 32 -> patternSteps == 0 ? 0 : PATTERN_LENGTH;
            default -> 0;
        }, lanes, patternSteps);
    }

    int clipSteps(Set<Key> occupied) {
        if (fixedBeats == PATTERN_LENGTH) return steps();
        if (fixedBeats != 0) {
            return (int) (fixedBeats / layout.step());
        }
        int limit = Math.max(steps(), (int) (MAX_BEATS / layout.step()));
        Set<Key> active = occupied;
        if (patternSteps == 0) {
            active = new java.util.HashSet<>(occupied);
            active.addAll(lanes.keySet());
        }
        int span = active.isEmpty() ? steps() : 1;
        for (Key key : active) {
            int steps = lane(key).steps;
            span = span / gcd(span, steps) * steps;
            if (span > limit) {
                if (patternSteps > 0) return steps();
                throw new IllegalArgumentException("The full cycle exceeds 256 beats. Choose a fixed clip length.");
            }
        }
        return span;
    }

    LaneLoops usePatternLength() {
        return new LaneLoops(layout, PATTERN_LENGTH, lanes, patternSteps);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int r = a % b;
            a = b;
            b = r;
        }
        return a;
    }

    <T> List<Hit<T>> render(Key key, List<StepGrid.Event<T>> template, int clipSteps) {
        Lane lane = lane(key);
        double step = layout.step();
        var hits = new ArrayList<Hit<T>>();
        for (var event : template) {
            int patternStep = (int) Math.floor(event.start() / step);
            if (patternStep < 0 || patternStep >= lane.steps) {
                continue;
            }
            int first = lane.reverse ? lane.steps - 1 - patternStep : patternStep;
            double offset = event.start() - patternStep * step;
            for (int tick = first; tick < clipSteps; tick += lane.steps) {
                double start = tick * step + offset;
                double boundary = Math.min(clipSteps, tick - tick % lane.steps + lane.steps) * step;
                hits.add(new Hit<>(event.note(), start, Math.min(boundary, start + event.end() - event.start())));
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::start));
        var result = new ArrayList<Hit<T>>(hits.size());
        for (int i = 0; i < hits.size(); i++) {
            Hit<T> hit = hits.get(i);
            double end = i + 1 == hits.size() ? hit.end : Math.min(hit.end, hits.get(i + 1).start);
            if (end > hit.start) {
                result.add(new Hit<>(hit.source, hit.start, end));
            }
        }
        return result;
    }

    int headerPitch() {
        int grid = (layout.columns() == 32 ? 3 : 0) + Integer.numberOfTrailingZeros(layout.division()) - 3;
        return 96 + grid * 3 + Math.max(0, fixedBeats) / 16;
    }

    static LaneLoops fromHeader(int pitch, Map<Key, Lane> lanes) {
        return fromHeader(pitch, lanes, 0);
    }

    static LaneLoops fromHeader(int pitch, Map<Key, Lane> lanes, int patternSteps) {
        int code = pitch - 96;
        if (code < 0 || code >= 18) throw new IllegalArgumentException("Invalid lane-loop header.");
        int grid = code / 3;
        return new LaneLoops(new StepGrid.Layout(grid < 3 ? 16 : 32, 8 << (grid % 3)), (code % 3) * 16, lanes, patternSteps);
    }
}
