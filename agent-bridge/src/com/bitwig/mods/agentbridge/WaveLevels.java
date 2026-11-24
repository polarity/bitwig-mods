package com.bitwig.mods.agentbridge;

import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class WaveLevels {
    static final int SAMPLE_RATE = 48_000;
    private static final int HOP = SAMPLE_RATE / 10;
    private static final int FLOAT_BYTES = Float.BYTES;
    private static final double ABSOLUTE_GATE = Math.pow(10, (-70 + 0.691) / 10);

    private WaveLevels() {}

    /** Receives every frame of a render, for measurements beyond Peak, RMS and LUFS. */
    interface FrameSink {
        void start(int channels, long frames);
        void add(double[] frame);
        void finish(Map<String, Object> result);
    }

    static Map<String, Object> read(Path path) throws IOException {
        return read(path, List.of());
    }

    static Map<String, Object> read(Path path, List<FrameSink> sinks) throws IOException {
        try (var file = new RandomAccessFile(path.toFile(), "r")) {
            var format = locateData(file);
            for (FrameSink sink : sinks) sink.start(format.channels(), format.frames());
            double[] frameValues = new double[format.channels()];
            var meters = new Channel[format.channels()];
            for (int index = 0; index < meters.length; index++) meters[index] = new Channel();
            var loudness = new Loudness();
            int bytesPerFrame = meters.length * FLOAT_BYTES;
            byte[] buffer = new byte[4096 * bytesPerFrame];
            var samples = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN);
            for (long remaining = format.frames(); remaining > 0;) {
                int frameCount = (int) Math.min(buffer.length / bytesPerFrame, remaining);
                file.readFully(buffer, 0, frameCount * bytesPerFrame);
                samples.rewind();
                for (int frame = 0; frame < frameCount; frame++) {
                    double weightedEnergy = 0;
                    for (int channel = 0; channel < meters.length; channel++) {
                        float value = samples.getFloat();
                        if (!Float.isFinite(value)) throw new IOException("The render contains a non-finite sample.");
                        weightedEnergy += meters[channel].add(value);
                        frameValues[channel] = value;
                    }
                    loudness.add(weightedEnergy);
                    for (FrameSink sink : sinks) sink.add(frameValues);
                }
                remaining -= frameCount;
            }
            var channels = new ArrayList<Map<String, Object>>();
            for (int index = 0; index < meters.length; index++) {
                Channel meter = meters[index];
                channels.add(fields("channel", meters.length == 1 ? "mono" : index == 0 ? "left" : "right",
                        "peak_dbfs", decibels(meter.peak * meter.peak),
                        "rms_dbfs", decibels(meter.energy / format.frames()), "over_samples", meter.overSamples));
            }
            var result = fields("frames", format.frames(), "duration_seconds", (double) format.frames() / SAMPLE_RATE,
                    "channels", channels, "integrated_lufs", loudness.integrated());
            for (FrameSink sink : sinks) sink.finish(result);
            return result;
        }
    }

    private record Format(int channels, long frames) {}

    private static Format locateData(RandomAccessFile file) throws IOException {
        String container = chunkId(file);
        if (!container.equals("RIFF") && !container.equals("RF64")) throw new IOException("Expected a RIFF or RF64 WAV.");
        file.skipBytes(Integer.BYTES);
        if (!chunkId(file).equals("WAVE")) throw new IOException("Expected a WAV render.");
        long largeDataSize = -1;
        int channels = 0;
        while (file.getFilePointer() + 8 <= file.length()) {
            String kind = chunkId(file);
            long size = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()));
            long start = file.getFilePointer();
            if (kind.equals("data")) {
                if (size == 0xffffffffL) size = largeDataSize;
                int bytesPerFrame = channels * FLOAT_BYTES;
                if (channels == 0 || size <= 0 || size > file.length() - start || size % bytesPerFrame != 0) {
                    throw new IOException("The WAV data chunk is incomplete or has an unsupported format.");
                }
                return new Format(channels, size / bytesPerFrame);
            }
            if (size > file.length() - start) throw new EOFException("The WAV has a truncated chunk.");
            switch (kind) {
                case "ds64" -> {
                    if (size < 28) throw new IOException("The RF64 size chunk is incomplete.");
                    file.readLong(); // RIFF size
                    largeDataSize = Long.reverseBytes(file.readLong());
                }
                case "fmt " -> channels = readFormat(file, size);
            }
            file.seek(start + size + (size & 1));
        }
        throw new IOException("The WAV has no audio data.");
    }

    private static int readFormat(RandomAccessFile file, long size) throws IOException {
        if (size < 16) throw new IOException("The WAV format chunk is incomplete.");
        int code = Short.toUnsignedInt(Short.reverseBytes(file.readShort()));
        int channels = Short.reverseBytes(file.readShort());
        int rate = Integer.reverseBytes(file.readInt());
        file.readInt(); // byte rate
        int alignment = Short.reverseBytes(file.readShort());
        int bits = Short.reverseBytes(file.readShort());
        if (code == 0xfffe && size >= 40) {
            file.skipBytes(8); // extension size, valid bits and channel mask
            long subtype = file.readLong();
            long guidTail = file.readLong();
            if (subtype == 0x0300000000001000L && guidTail == 0x800000aa00389b71L) code = 3;
        }
        if (code != 3 || rate != SAMPLE_RATE || bits != 32 || channels < 1 || channels > 2
                || alignment != channels * FLOAT_BYTES) {
            throw new IOException("Expected a mono or stereo 48 kHz floating-point WAV.");
        }
        return channels;
    }

    private static String chunkId(RandomAccessFile file) throws IOException {
        byte[] id = new byte[4];
        file.readFully(id);
        return new String(id, java.nio.charset.StandardCharsets.US_ASCII);
    }

    static Double decibels(double energy) {
        return energy > 0 ? 10 * Math.log10(energy) : null;
    }

    private static final class Channel {
        // K-weighting coefficients for 48 kHz from ITU-R BS.1770-5, Annex 1.
        private final Biquad shelf = new Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285,
                -1.69065929318241, 0.73248077421585);
        private final Biquad highpass = new Biquad(1, -2, 1, -1.99004745483398, 0.99007225036621);
        double peak;
        double energy;
        long overSamples;

        double add(double sample) {
            double magnitude = Math.abs(sample);
            peak = Math.max(peak, magnitude);
            energy += sample * sample;
            if (magnitude > 1) overSamples++;
            double filtered = highpass.apply(shelf.apply(sample));
            return filtered * filtered;
        }
    }

    private static final class Loudness {
        private final double[] recent = new double[4]; // 400 ms gates with 100 ms hops
        private final List<Double> gates = new ArrayList<>();
        private int index;
        private int hops;
        private int frames;
        private double energy;

        void add(double weightedEnergy) {
            energy += weightedEnergy;
            if (++frames < HOP) return;
            recent[index] = energy;
            index = (index + 1) % recent.length;
            energy = 0;
            frames = 0;
            if (hops < recent.length) hops++;
            if (hops == recent.length) {
                double mean = (recent[0] + recent[1] + recent[2] + recent[3]) / (HOP * recent.length);
                if (mean > ABSOLUTE_GATE) gates.add(mean);
            }
        }

        Double integrated() {
            if (gates.isEmpty()) return null;
            double mean = gates.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
            double threshold = Math.max(ABSOLUTE_GATE, mean / 10);
            return -0.691 + 10 * Math.log10(gates.stream().mapToDouble(Double::doubleValue)
                    .filter(energy -> energy > threshold).average().orElseThrow());
        }
    }

    private static final class Biquad {
        private final double b0, b1, b2, a1, a2;
        private double z1, z2;

        Biquad(double b0, double b1, double b2, double a1, double a2) {
            this.b0 = b0;
            this.b1 = b1;
            this.b2 = b2;
            this.a1 = a1;
            this.a2 = a2;
        }

        double apply(double input) {
            double filtered = b0 * input + z1;
            z1 = b1 * input - a1 * filtered + z2;
            z2 = b2 * input - a2 * filtered;
            return filtered;
        }
    }
}
