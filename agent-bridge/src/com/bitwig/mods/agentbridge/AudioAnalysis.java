package com.bitwig.mods.agentbridge;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/**
 * Optional measurements on the 48 kHz float renders of project_analyze_audio: true peak,
 * band levels, fundamental estimate, level timelines and Audio Sidechain ducking.
 */
final class AudioAnalysis {
    static final String RENDER_DIR_VARIABLE = "BITWIG_AGENT_RENDER_DIR";
    private static final int RATE = WaveLevels.SAMPLE_RATE;
    private static final double[] OCTAVE_CENTERS = {31.5, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    private static final int MAX_POINTS = 4000;
    private static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    private AudioAnalysis() {}

    record Band(String name, double lowHz, double highHz) {}

    record Fundamental(double minHz, double maxHz) {}

    record Sidechain(String triggerTrackId, String followerTrackId, String modulatorId, double lowCutHz,
                     double highCutHz, double riseMs, double fallMs, boolean rms, double resolutionMs,
                     Map<String, Object> detector, List<Object> routes) {}

    record Options(Path renderDir, List<Band> bands, Fundamental fundamental, Double timelineMs, Sidechain sidechain) {
        static Options parse(Arguments args) {
            return new Options(AudioAnalysis.renderDir(args), AudioAnalysis.bands(args),
                    AudioAnalysis.fundamental(args), AudioAnalysis.timeline(args), null);
        }

        Options withSidechain(Sidechain value) {
            return new Options(renderDir, bands, fundamental, timelineMs, value);
        }
    }

    private static Path renderDir(Arguments args) {
        String text = args.has("render_dir") ? args.string("render_dir") : System.getenv(RENDER_DIR_VARIABLE);
        if (text == null || text.isBlank()) return null;
        Path path;
        try {
            path = Path.of(text).normalize();
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid render_dir.");
        }
        if (!path.isAbsolute() || !Files.isDirectory(path)) {
            String source = args.has("render_dir") ? "render_dir" : RENDER_DIR_VARIABLE;
            throw Arguments.invalid(source + " must be an absolute path to an existing folder.");
        }
        return path;
    }

    private static List<Band> bands(Arguments args) {
        if (!args.has("bands")) return List.of();
        var value = args.json().get("bands");
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            if (!value.getAsString().equals("octave")) throw Arguments.invalid("bands must be \"octave\" or a list of bands.");
            var result = new ArrayList<Band>();
            for (double center : OCTAVE_CENTERS) {
                String name = center < 1000 ? trim(center) + " Hz" : trim(center / 1000) + " kHz";
                result.add(new Band(name, center / Math.sqrt(2), Math.min(center * Math.sqrt(2), 23_500)));
            }
            return result;
        }
        var result = new ArrayList<Band>();
        for (var item : args.array("bands", 32)) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each band must be an object with low_hz and high_hz.");
            var band = new Arguments(item.getAsJsonObject());
            band.only("name", "low_hz", "high_hz");
            double low = band.number("low_hz", 0, 23_000);
            double high = band.number("high_hz", 1, 24_000);
            if (high <= low) throw Arguments.invalid("Each band needs high_hz above low_hz.");
            result.add(new Band(band.string("name", trim(low) + "-" + trim(high) + " Hz"), low, high));
        }
        if (result.isEmpty()) throw Arguments.invalid("bands must contain at least one band.");
        return result;
    }

    private static Fundamental fundamental(Arguments args) {
        if (!args.has("fundamental")) return null;
        var value = args.json().get("fundamental");
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean() ? new Fundamental(20, 1000) : null;
        }
        var options = new Arguments(args.object("fundamental"));
        options.only("min_hz", "max_hz");
        double min = options.has("min_hz") ? options.number("min_hz", 20, 4000) : 20;
        double max = options.has("max_hz") ? options.number("max_hz", 25, 5000) : 1000;
        if (max <= min * 1.5) throw Arguments.invalid("fundamental.max_hz must be at least 1.5 times min_hz.");
        return new Fundamental(min, max);
    }

    private static Double timeline(Arguments args) {
        if (!args.has("timeline")) return null;
        var options = new Arguments(args.object("timeline"));
        options.only("resolution_ms");
        return options.has("resolution_ms") ? options.number("resolution_ms", 1, 10_000) : 50.0;
    }

    /** The sinks for one rendered track. */
    static List<WaveLevels.FrameSink> sinks(Options options, String trackId) {
        var sinks = new ArrayList<WaveLevels.FrameSink>();
        sinks.add(new TruePeak());
        if (options == null) return sinks;
        if (!options.bands().isEmpty()) sinks.add(new Bands(options.bands()));
        if (options.fundamental() != null) sinks.add(new Pitch(options.fundamental()));
        if (options.timelineMs() != null) sinks.add(new Timeline("timeline", options.timelineMs()));
        var sidechain = options.sidechain();
        if (sidechain != null && sidechain.triggerTrackId().equals(trackId)) sinks.add(new Detector(sidechain));
        if (sidechain != null && sidechain.followerTrackId().equals(trackId)) {
            sinks.add(new Timeline("sidechain_follower", sidechain.resolutionMs()));
        }
        return sinks;
    }

    /** Combines the trigger's detector curve with the follower's measured level after every track was read. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> sidechainReport(Sidechain sidechain, List<Map<String, Object>> tracks) {
        Map<String, Object> detector = null;
        Map<String, Object> follower = null;
        for (var track : tracks) {
            if (track.remove("sidechain_detector") instanceof Map<?, ?> value
                    && sidechain.triggerTrackId().equals(track.get("track_id"))) detector = (Map<String, Object>) value;
            if (track.remove("sidechain_follower") instanceof Map<?, ?> value
                    && sidechain.followerTrackId().equals(track.get("track_id"))) follower = (Map<String, Object>) value;
        }
        if (detector == null || follower == null) return null;
        var level = (List<Double>) follower.get("rms_db");
        double reference = percentile(level, 0.95);
        var ducking = new ArrayList<Double>();
        for (Double value : level) ducking.add(value == null || !Double.isFinite(reference) ? null : round(value - reference));
        var onsets = (List<Double>) detector.get("onsets_seconds");
        double resolution = sidechain.resolutionMs() / 1000;
        var depths = new ArrayList<Double>();
        var recoveries = new ArrayList<Double>();
        for (double onset : onsets) {
            int first = (int) Math.floor(onset / resolution);
            int last = Math.min(ducking.size() - 1, first + (int) Math.ceil(0.25 / resolution));
            double deepest = 0;
            int deepestIndex = -1;
            for (int i = Math.max(0, first); i <= last; i++) {
                Double value = ducking.get(i);
                if (value != null && value < deepest) {
                    deepest = value;
                    deepestIndex = i;
                }
            }
            if (deepestIndex < 0) continue;
            depths.add(deepest);
            for (int i = deepestIndex; i < ducking.size(); i++) {
                Double value = ducking.get(i);
                if (value != null && value >= -1) {
                    recoveries.add(round((i * resolution - onset) * 1000));
                    break;
                }
            }
        }
        double deepestOverall = ducking.stream().filter(value -> value != null).mapToDouble(Double::doubleValue)
                .min().orElse(Double.NaN);
        return fields("modulator_id", sidechain.modulatorId(), "trigger_track_id", sidechain.triggerTrackId(),
                "follower_track_id", sidechain.followerTrackId(), "detector_settings", sidechain.detector(),
                "mappings", sidechain.routes(), "resolution_ms", sidechain.resolutionMs(),
                "detector_db", detector.get("detector_db"), "detector_estimated", true,
                "follower_rms_db", level, "follower_reference_db", Double.isFinite(reference) ? round(reference) : null,
                "ducking_db", ducking, "onsets_seconds", onsets,
                "summary", fields("trigger_count", onsets.size(),
                        "max_ducking_db", Double.isFinite(deepestOverall) ? round(deepestOverall) : null,
                        "median_ducking_at_trigger_db", median(depths),
                        "median_recovery_ms", median(recoveries)));
    }

    // ---- true peak

    /** BS.1770-style 4x oversampled true peak with a windowed-sinc polyphase interpolator. */
    private static final class TruePeak implements WaveLevels.FrameSink {
        private static final int FACTOR = 4;
        private static final int TAPS = 16; // per phase
        private static final double[][] PHASES = design();
        private double[][] history;
        private int position;
        private double[] peaks;

        private static double[][] design() {
            int length = FACTOR * TAPS;
            double center = (length - 1) / 2.0;
            double cutoff = 0.5 / FACTOR * 0.92; // cycles per oversampled sample, below the source Nyquist
            double beta = 7;
            double[][] phases = new double[FACTOR][TAPS];
            for (int m = 0; m < length; m++) {
                double t = m - center;
                double sinc = t == 0 ? 2 * cutoff : Math.sin(2 * Math.PI * cutoff * t) / (Math.PI * t);
                double ratio = 2.0 * m / (length - 1) - 1;
                double window = bessel(beta * Math.sqrt(Math.max(0, 1 - ratio * ratio))) / bessel(beta);
                phases[m % FACTOR][m / FACTOR] = sinc * window;
            }
            for (double[] phase : phases) {
                double sum = Arrays.stream(phase).sum();
                for (int i = 0; i < phase.length; i++) phase[i] /= sum; // unity DC gain per phase
            }
            return phases;
        }

        private static double bessel(double x) {
            double sum = 1, term = 1;
            for (int k = 1; k < 32; k++) {
                term *= (x / (2 * k)) * (x / (2 * k));
                sum += term;
            }
            return sum;
        }

        @Override public void start(int channels, long frames) {
            history = new double[channels][TAPS];
            peaks = new double[channels];
        }

        @Override public void add(double[] frame) {
            position = (position + 1) % TAPS;
            for (int channel = 0; channel < frame.length; channel++) {
                double[] buffer = history[channel];
                buffer[position] = frame[channel];
                double peak = Math.max(peaks[channel], Math.abs(frame[channel]));
                for (double[] phase : PHASES) {
                    double sum = 0;
                    int index = position;
                    for (double coefficient : phase) {
                        sum += coefficient * buffer[index];
                        index = index == 0 ? TAPS - 1 : index - 1;
                    }
                    peak = Math.max(peak, Math.abs(sum));
                }
                peaks[channel] = peak;
            }
        }

        @Override @SuppressWarnings("unchecked")
        public void finish(Map<String, Object> result) {
            var channels = (List<Map<String, Object>>) result.get("channels");
            double overall = 0;
            for (int i = 0; i < peaks.length; i++) {
                channels.get(i).put("true_peak_dbtp", WaveLevels.decibels(peaks[i] * peaks[i]));
                overall = Math.max(overall, peaks[i]);
            }
            result.put("true_peak_dbtp", WaveLevels.decibels(overall * overall));
        }
    }

    // ---- band levels

    private static final class Bands implements WaveLevels.FrameSink {
        private final List<Band> bands;
        private Biquad[][][] filters; // band, channel, stages
        private double[] energy;
        private double total;
        private long frames;

        Bands(List<Band> bands) { this.bands = bands; }

        @Override public void start(int channels, long frameCount) {
            filters = new Biquad[bands.size()][channels][];
            for (int b = 0; b < bands.size(); b++) {
                for (int c = 0; c < channels; c++) filters[b][c] = bandPass(bands.get(b).lowHz(), bands.get(b).highHz());
            }
            energy = new double[bands.size()];
        }

        @Override public void add(double[] frame) {
            frames++;
            for (double sample : frame) total += sample * sample;
            for (int b = 0; b < filters.length; b++) {
                for (int c = 0; c < frame.length; c++) {
                    double value = frame[c];
                    for (Biquad stage : filters[b][c]) value = stage.apply(value);
                    energy[b] += value * value;
                }
            }
        }

        @Override public void finish(Map<String, Object> result) {
            int channels = filters.length == 0 ? 1 : filters[0].length;
            double full = frames == 0 ? 0 : total / (frames * channels);
            var items = new ArrayList<Map<String, Object>>();
            for (int b = 0; b < bands.size(); b++) {
                var band = bands.get(b);
                double mean = frames == 0 ? 0 : energy[b] / (frames * channels);
                Double level = WaveLevels.decibels(mean);
                items.add(fields("name", band.name(), "low_hz", band.lowHz(), "high_hz", band.highHz(),
                        "rms_dbfs", level == null ? null : round(level),
                        "relative_db", level == null || full <= 0 ? null : round(level - 10 * Math.log10(full)),
                        "energy_share", full <= 0 ? null : round4(mean / full)));
            }
            result.put("bands", items);
        }
    }

    // ---- fundamental frequency

    /** YIN on the loudest frames of a 12 kHz mono copy. */
    private static final class Pitch implements WaveLevels.FrameSink {
        private static final int DECIMATION = 4;
        private static final int RATE_LOW = RATE / DECIMATION;
        private static final int FRAME = 2048;
        private final Fundamental limits;
        private final Biquad[] antiAlias = {lowPass(2000, 0.54119610), lowPass(2000, 1.30656296)};
        private float[] signal;
        private int length;
        private int phase;

        Pitch(Fundamental limits) { this.limits = limits; }

        @Override public void start(int channels, long frames) {
            signal = new float[(int) Math.min(Integer.MAX_VALUE - 8, frames / DECIMATION + 1)];
        }

        @Override public void add(double[] frame) {
            double mono = 0;
            for (double sample : frame) mono += sample;
            mono /= frame.length;
            for (Biquad stage : antiAlias) mono = stage.apply(mono);
            if (phase++ % DECIMATION == 0 && length < signal.length) signal[length++] = (float) mono;
        }

        @Override public void finish(Map<String, Object> result) {
            int maxLag = Math.min(FRAME / 2, (int) Math.ceil(RATE_LOW / limits.minHz()));
            int minLag = Math.max(2, (int) Math.floor(RATE_LOW / limits.maxHz()));
            int window = FRAME - maxLag;
            int hop = FRAME / 2;
            var frames = new ArrayList<double[]>(); // start, rms
            for (int start = 0; start + FRAME <= length; start += hop) {
                double sum = 0;
                for (int i = start; i < start + FRAME; i++) sum += signal[i] * signal[i];
                frames.add(new double[]{start, Math.sqrt(sum / FRAME)});
            }
            if (frames.isEmpty()) {
                result.put("fundamental", fields("hz", null, "confidence", 0.0));
                return;
            }
            double loudest = frames.stream().mapToDouble(item -> item[1]).max().orElse(0);
            var candidates = frames.stream().filter(item -> item[1] > loudest * 0.1)
                    .sorted((a, b) -> Double.compare(b[1], a[1])).limit(40).toList();
            var estimates = new ArrayList<Double>();
            double[] difference = new double[maxLag + 1];
            for (double[] item : candidates) {
                int start = (int) item[0];
                for (int lag = 1; lag <= maxLag; lag++) {
                    double sum = 0;
                    for (int i = start; i < start + window; i++) {
                        double delta = signal[i] - signal[i + lag];
                        sum += delta * delta;
                    }
                    difference[lag] = sum;
                }
                double running = 0;
                int chosen = -1;
                double[] normalized = new double[maxLag + 1];
                normalized[0] = 1;
                for (int lag = 1; lag <= maxLag; lag++) {
                    running += difference[lag];
                    normalized[lag] = running == 0 ? 1 : difference[lag] * lag / running;
                }
                for (int lag = minLag; lag < maxLag; lag++) {
                    if (normalized[lag] < 0.15) {
                        while (lag + 1 < maxLag && normalized[lag + 1] < normalized[lag]) lag++;
                        chosen = lag;
                        break;
                    }
                }
                if (chosen < 0) continue;
                double refined = chosen;
                if (chosen > 1 && chosen < maxLag) {
                    double a = normalized[chosen - 1], b = normalized[chosen], c = normalized[chosen + 1];
                    double denominator = a - 2 * b + c;
                    if (denominator != 0) refined = chosen + 0.5 * (a - c) / denominator;
                }
                estimates.add(RATE_LOW / refined);
            }
            Double hz = median(estimates);
            var info = fields("hz", hz == null ? null : round(hz), "confidence",
                    candidates.isEmpty() ? 0.0 : round4((double) estimates.size() / candidates.size()),
                    "frames", candidates.size(), "min_hz", limits.minHz(), "max_hz", limits.maxHz());
            if (hz != null) {
                double midi = 69 + 12 * Math.log(hz / 440) / Math.log(2);
                int key = (int) Math.round(midi);
                info.put("key", key);
                info.put("note", NOTE_NAMES[Math.floorMod(key, 12)] + (Math.floorDiv(key, 12) - 2));
                info.put("cents", round((midi - key) * 100));
            }
            result.put("fundamental", info);
        }
    }

    // ---- level timeline

    private static final class Timeline implements WaveLevels.FrameSink {
        private final String key;
        private final double requestedMs;
        private int window;
        private int count;
        private int channels;
        private double energy;
        private double peak;
        private final List<Double> rms = new ArrayList<>();
        private final List<Double> peaks = new ArrayList<>();

        Timeline(String key, double resolutionMs) {
            this.key = key;
            this.requestedMs = resolutionMs;
        }

        @Override public void start(int channelCount, long frames) {
            channels = channelCount;
            window = Math.max(1, (int) Math.round(requestedMs * RATE / 1000));
            if (frames / window > MAX_POINTS) window = (int) Math.ceil((double) frames / MAX_POINTS);
        }

        @Override public void add(double[] frame) {
            for (double sample : frame) {
                energy += sample * sample;
                peak = Math.max(peak, Math.abs(sample));
            }
            if (++count == window) flush();
        }

        private void flush() {
            Double level = WaveLevels.decibels(energy / (count * channels));
            Double top = WaveLevels.decibels(peak * peak);
            rms.add(level == null ? null : round(level));
            peaks.add(top == null ? null : round(top));
            energy = 0;
            peak = 0;
            count = 0;
        }

        @Override public void finish(Map<String, Object> result) {
            if (count > 0) flush();
            result.put(key, fields("resolution_ms", round(window * 1000.0 / RATE), "start_seconds", 0.0,
                    "rms_db", rms, "peak_db", peaks));
        }
    }

    // ---- Audio Sidechain detector estimate

    /** Approximates the detector: band-limit, rectify (Peak) or square (RMS), then one-pole Rise and Fall. */
    private static final class Detector implements WaveLevels.FrameSink {
        private final Sidechain settings;
        private Biquad[] filters;
        private double rise;
        private double fall;
        private double envelope;
        private int window;
        private int count;
        private double windowPeak;
        private final List<Double> curve = new ArrayList<>();
        private final List<Double> onsets = new ArrayList<>();
        private long frame;

        Detector(Sidechain settings) { this.settings = settings; }

        @Override public void start(int channels, long frames) {
            var stages = new ArrayList<Biquad>();
            if (settings.lowCutHz() > 5) stages.add(highPass(settings.lowCutHz(), Math.sqrt(0.5)));
            if (settings.highCutHz() < 20_000) stages.add(lowPass(settings.highCutHz(), Math.sqrt(0.5)));
            filters = stages.toArray(Biquad[]::new);
            rise = coefficient(settings.riseMs());
            fall = coefficient(settings.fallMs());
            window = Math.max(1, (int) Math.round(settings.resolutionMs() * RATE / 1000));
            if (frames / window > MAX_POINTS) window = (int) Math.ceil((double) frames / MAX_POINTS);
        }

        private static double coefficient(double milliseconds) {
            return milliseconds <= 0 ? 0 : Math.exp(-1000.0 / (milliseconds * RATE));
        }

        @Override public void add(double[] values) {
            double mono = 0;
            for (double sample : values) mono += sample;
            mono /= values.length;
            for (Biquad stage : filters) mono = stage.apply(mono);
            double input = settings.rms() ? mono * mono : Math.abs(mono);
            double a = input > envelope ? rise : fall;
            envelope = a * envelope + (1 - a) * input;
            double level = settings.rms() ? Math.sqrt(envelope) : envelope;
            windowPeak = Math.max(windowPeak, level);
            frame++;
            if (++count == window) {
                Double db = WaveLevels.decibels(windowPeak * windowPeak);
                curve.add(db == null ? null : round(db));
                windowPeak = 0;
                count = 0;
            }
        }

        @Override public void finish(Map<String, Object> result) {
            double top = curve.stream().filter(value -> value != null).mapToDouble(Double::doubleValue).max()
                    .orElse(Double.NEGATIVE_INFINITY);
            double threshold = top - 12;
            boolean above = false;
            double resolution = window / (double) RATE;
            double lastOnset = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < curve.size(); i++) {
                Double value = curve.get(i);
                boolean now = value != null && value >= threshold;
                double time = i * resolution;
                if (now && !above && time - lastOnset > 0.05) {
                    onsets.add(round4(time));
                    lastOnset = time;
                }
                above = now;
            }
            result.put("sidechain_detector", fields("detector_db", curve, "onsets_seconds", onsets));
        }
    }

    // ---- shared helpers

    private static final class Biquad {
        private final double b0, b1, b2, a1, a2;
        private double z1, z2;

        Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0;
            this.b1 = b1 / a0;
            this.b2 = b2 / a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        double apply(double input) {
            double output = b0 * input + z1;
            z1 = b1 * input - a1 * output + z2;
            z2 = b2 * input - a2 * output;
            return output;
        }
    }

    private static Biquad lowPass(double hz, double q) {
        double w = 2 * Math.PI * Math.min(hz, RATE * 0.49) / RATE;
        double cos = Math.cos(w), alpha = Math.sin(w) / (2 * q);
        return new Biquad((1 - cos) / 2, 1 - cos, (1 - cos) / 2, 1 + alpha, -2 * cos, 1 - alpha);
    }

    private static Biquad highPass(double hz, double q) {
        double w = 2 * Math.PI * Math.min(hz, RATE * 0.49) / RATE;
        double cos = Math.cos(w), alpha = Math.sin(w) / (2 * q);
        return new Biquad((1 + cos) / 2, -(1 + cos), (1 + cos) / 2, 1 + alpha, -2 * cos, 1 - alpha);
    }

    /** Fourth-order Butterworth high-pass and low-pass edges. */
    private static Biquad[] bandPass(double low, double high) {
        var stages = new ArrayList<Biquad>();
        if (low > 1) {
            stages.add(highPass(low, 0.54119610));
            stages.add(highPass(low, 1.30656296));
        }
        if (high < RATE * 0.49) {
            stages.add(lowPass(high, 0.54119610));
            stages.add(lowPass(high, 1.30656296));
        }
        return stages.toArray(Biquad[]::new);
    }

    private static double percentile(List<Double> values, double fraction) {
        double[] sorted = values.stream().filter(value -> value != null).mapToDouble(Double::doubleValue).sorted().toArray();
        if (sorted.length == 0) return Double.NaN;
        return sorted[(int) Math.min(sorted.length - 1, Math.floor(fraction * (sorted.length - 1)))];
    }

    private static Double median(List<Double> values) {
        double[] sorted = values.stream().filter(value -> value != null).mapToDouble(Double::doubleValue).sorted().toArray();
        if (sorted.length == 0) return null;
        double middle = sorted.length % 2 == 1 ? sorted[sorted.length / 2]
                : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
        return round(middle);
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000) / 10_000.0;
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}
