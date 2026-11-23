package com.bitwig.mods.agentbridge;

import com.bitwig.extension.api.project.timeline.WarpMarkers;
import com.bitwig.samplefile.Dr3;
import com.bitwig.samplefile.ijY; // native beat and source-time marker

import java.util.ArrayList;
import java.util.List;

/** Fits continuous tempo in beat coordinates, where Bitwig interpolates its Tempo lane. */
final class TempoRamps {
    private static final int MIN_BEATS = 8;
    private static final double MIN_RAMP_CHANGE = 0.045;
    private static final double MAX_PULSE_JUMP = 0.07;

    private TempoRamps() {}

    record Knot(double beat, double bpm) {}

    record Shape(List<Knot> knots) {
        double bpmAt(double beat) {
            int next = 1;
            while (next < knots.size() - 1 && knots.get(next).beat() < beat) next++;
            var left = knots.get(next - 1);
            var right = knots.get(next);
            double fraction = (beat - left.beat()) / (right.beat() - left.beat());
            return Math.clamp(left.bpm() + fraction * (right.bpm() - left.bpm()), 20, 666);
        }
    }

    static Dr3 fromOnsets(double[] times, double duration, double minBpm, double maxBpm) {
        if (times.length <= MIN_BEATS) return null;
        double first = times[1] - times[0];
        double last = times[times.length - 1] - times[times.length - 2];
        double lead = times[0] / first;
        double tail = (duration - times[times.length - 1]) / last;
        if (!(lead <= 1.5 && tail <= 1.5)) return null;

        double[] bpm = new double[times.length - 1];
        for (int i = 0; i < bpm.length; i++) bpm[i] = 60 / (times[i + 1] - times[i]);
        if (fit(bpm, lead, minBpm, maxBpm) == null) return null;

        // Keep the observed beat positions for audio playback, including anchors at the sample edges.
        var markers = new ArrayList<ijY>(times.length + 2);
        markers.add(new ijY(0, 0));
        for (int i = lead < 1.0 / 960 ? 1 : 0; i < times.length; i++) {
            markers.add(new ijY(i + lead, times[i]));
        }
        if (tail >= 1.0 / 960) markers.add(new ijY(times.length - 1 + lead + tail, duration));
        return new Dr3(markers);
    }

    static Shape fromMarkers(WarpMarkers markers) {
        int count = markers.getWarpMarkerCount();
        if (count <= MIN_BEATS) return null;
        // The first and last intervals may contain only part of a beat.
        int from = isOneBeat(markers, 0) ? 0 : 1;
        int to = isOneBeat(markers, count - 2) ? count - 1 : count - 2;
        if (to - from < MIN_BEATS) return null;
        double[] bpm = new double[to - from];
        for (int i = from; i < to; i++) {
            if (!isOneBeat(markers, i)) return null;
            double seconds = markers.getWarpMarkerAt(i + 1).getSeconds() - markers.getWarpMarkerAt(i).getSeconds();
            bpm[i - from] = 60 / seconds;
        }
        return fit(bpm, markers.getWarpMarkerAt(from).getBeatTime(), 20, 666);
    }

    private static boolean isOneBeat(WarpMarkers markers, int index) {
        double length = markers.getWarpMarkerAt(index + 1).getBeatTime() - markers.getWarpMarkerAt(index).getBeatTime();
        return Math.abs(length - 1) < 0.002;
    }

    private static Shape fit(double[] bpm, double origin, double minBpm, double maxBpm) {
        double low = Double.POSITIVE_INFINITY;
        double high = 0;
        for (int i = 0; i < bpm.length; i++) {
            double value = bpm[i];
            if (!(value >= minBpm * 0.98 && value <= maxBpm * 1.02)) return null;
            // Adjacent onsets must support a continuous pulse, without subdivisions or sudden tempo jumps.
            if (i > 0 && Math.abs(value / bpm[i - 1] - 1) > MAX_PULSE_JUMP) return null;
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        if (high / low < 1 + MIN_RAMP_CHANGE) return null;

        var sections = new ArrayList<Line>();
        if (!partition(new Regression(bpm), 0, bpm.length, sections, 0)) return null;
        var knots = new ArrayList<Knot>();
        knots.add(new Knot(origin, sections.getFirst().startBpm()));
        boolean hasRamp = false;
        for (int i = 0; i < sections.size(); i++) {
            var line = sections.get(i);
            hasRamp |= Math.max(line.startBpm(), line.endBpm()) / Math.min(line.startBpm(), line.endBpm()) >= 1 + MIN_RAMP_CHANGE;
            double bpmAtBoundary = line.endBpm();
            if (i + 1 < sections.size()) {
                double right = sections.get(i + 1).startBpm();
                if (Math.abs(bpmAtBoundary / right - 1) > 0.035) return null;
                bpmAtBoundary = (bpmAtBoundary + right) / 2;
            }
            knots.add(new Knot(origin + line.end(), bpmAtBoundary));
        }
        return hasRamp ? new Shape(List.copyOf(knots)) : null;
    }

    private static boolean partition(Regression data, int from, int to, List<Line> lines, int depth) {
        Line whole = data.fit(from, to);
        if (whole.error() <= (to - from) * Math.pow(0.15 + whole.mean() * 0.01, 2)) {
            lines.add(whole);
            return true;
        }
        if (depth >= 6) return false;
        double bestError = whole.error();
        int split = -1;
        for (int at = from + MIN_BEATS; at <= to - MIN_BEATS; at++) {
            double error = data.fit(from, at).error() + data.fit(at, to).error();
            if (error < bestError) {
                bestError = error;
                split = at;
            }
        }
        return split >= 0 && partition(data, from, split, lines, depth + 1)
                && partition(data, split, to, lines, depth + 1);
    }

    private record Line(int end, double startBpm, double endBpm, double error, double mean) {}

    private static final class Regression {
        private final double[] sum;
        private final double[] squares;
        private final double[] weighted;

        Regression(double[] bpm) {
            sum = new double[bpm.length + 1];
            squares = new double[bpm.length + 1];
            weighted = new double[bpm.length + 1];
            for (int i = 0; i < bpm.length; i++) {
                sum[i + 1] = sum[i] + bpm[i];
                squares[i + 1] = squares[i] + bpm[i] * bpm[i];
                weighted[i + 1] = weighted[i] + (i + 0.5) * bpm[i];
            }
        }

        Line fit(int from, int to) {
            double n = to - from;
            double total = sum[to] - sum[from];
            double mean = total / n;
            double covariance = weighted[to] - weighted[from] - (from + to) * 0.5 * total;
            double slope = covariance / (n * (n * n - 1) / 12);
            double error = Math.max(0, squares[to] - squares[from] - mean * total - covariance * slope);
            return new Line(to, mean - slope * n / 2, mean + slope * n / 2, error, mean);
        }
    }
}
