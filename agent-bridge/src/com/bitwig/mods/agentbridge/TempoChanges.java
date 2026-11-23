package com.bitwig.mods.agentbridge;

import bitwig.obf.aor; // detected onsets with times and strengths
import com.bitwig.samplefile.Dr3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/** Fits a piecewise tempo map when onsets support consecutive, distinct beat pulses. */
final class TempoChanges {
    private static final int MIN_INTERVALS = 6;
    private static final double PULSE_TOLERANCE = 0.035;
    private static final double TEMPO_CHANGE = 0.07;

    private TempoChanges() {}

    static Dr3 refine(Dr3 nativeMap, aor onsets, double duration, double minBpm, double maxBpm) {
        if (onsets == null) return nativeMap;
        double peak = Arrays.stream(onsets.sCA()).max().orElse(0);
        if (!(peak > 0)) return nativeMap;
        Dr3 stepMap = nativeMap;
        boolean foundSteps = false;
        // Start with all onsets, then try dropping weaker hits such as subdivisions.
        for (double strength : new double[]{0, 0.10, 0.25, 0.50, 0.75}) {
            double floor = strength * peak;
            double[] times = IntStream.range(0, onsets.beI())
                    .filter(i -> onsets.Gef(i) >= floor && onsets.beI(i) >= 0 && onsets.beI(i) < duration)
                    .mapToDouble(onsets::beI).sorted().distinct().toArray();
            Dr3 ramp = TempoRamps.fromOnsets(times, duration, minBpm, maxBpm);
            if (ramp != null) return ramp;
            if (foundSteps) continue;
            List<Pulse> pulses = pulses(times, 60 / maxBpm, 60 / minBpm);
            if (pulses.size() < 2 || !complete(pulses, duration)) continue;
            stepMap = matches(nativeMap, pulses) ? nativeMap : map(pulses, duration);
            foundSteps = true;
        }
        return stepMap;
    }

    private record Pulse(double start, double end, double interval) {}

    private static List<Pulse> pulses(double[] times, double shortest, double longest) {
        var result = new ArrayList<Pulse>();
        int first = 0;
        for (int i = 1; i < times.length; i++) {
            double interval = times[i] - times[i - 1];
            int intervals = i - 1 - first;
            double period = intervals == 0 ? interval : (times[i - 1] - times[first]) / intervals;
            if (Math.abs(interval / period - 1) > PULSE_TOLERANCE) {
                addPulse(result, times, first, i - 1, shortest, longest);
                first = i - 1;
            }
        }
        addPulse(result, times, first, times.length - 1, shortest, longest);
        return result;
    }

    private static void addPulse(List<Pulse> pulses, double[] times, int first, int last, double shortest, double longest) {
        int intervals = last - first;
        if (intervals < MIN_INTERVALS) return;
        double interval = (times[last] - times[first]) / intervals;
        if (interval >= shortest && interval <= longest) pulses.add(new Pulse(times[first], times[last], interval));
    }

    private static boolean complete(List<Pulse> pulses, double duration) {
        var first = pulses.getFirst();
        var last = pulses.getLast();
        if (first.start() > first.interval() * 1.5 || duration - last.end() > last.interval() * 1.5) return false;
        for (int i = 1; i < pulses.size(); i++) {
            var before = pulses.get(i - 1);
            var after = pulses.get(i);
            double ratio = Math.max(before.interval(), after.interval()) / Math.min(before.interval(), after.interval());
            // A long break or a near-doubled rate can be a change of rhythmic subdivision.
            double gap = after.start() - before.end();
            if (gap > Math.max(before.interval(), after.interval()) * 1.25
                    || ratio < 1 + TEMPO_CHANGE || Math.abs(ratio - 2) < TEMPO_CHANGE) return false;
        }
        return true;
    }

    private static boolean matches(Dr3 map, List<Pulse> pulses) {
        if (map == null || map.Gef() < 2 || !map.beI()) return false;
        int index = 1;
        for (Pulse pulse : pulses) {
            double midpoint = (pulse.start() + pulse.end()) / 2;
            while (index < map.Gef() - 1 && map.beI(index).beI() < midpoint) index++;
            var right = map.beI(index);
            var left = map.beI(index - 1);
            double interval = (right.beI() - left.beI()) / (right.Gef() - left.Gef());
            if (Math.abs(interval / pulse.interval() - 1) > PULSE_TOLERANCE) return false;
        }
        return true;
    }

    private static Dr3 map(List<Pulse> pulses, double duration) {
        var markers = new Dr3(pulses.size() + 1);
        markers.beI(0, 0);
        double beat = 0;
        double start = 0;
        for (int i = 0; i < pulses.size(); i++) {
            Pulse pulse = pulses.get(i);
            double end = i == pulses.size() - 1 ? duration : pulses.get(i + 1).start();
            beat += (end - start) / pulse.interval();
            markers.beI(beat, end);
            start = end;
        }
        return markers;
    }
}
