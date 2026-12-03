package com.bitwig.mods.recipelab;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Completed-file analysis and derived media only; never accesses the document. */
final class ReverseAudio {
    record Settings(double windowMs, double hopMs, double rmsDb, double peakDb, double holdMs,
                    double marginMs, double maxTailSeconds, double fadeMs) {
        Settings {
            bound(windowMs, 1, 200); bound(hopMs, 1, windowMs); bound(rmsDb, -144, -6); bound(peakDb, -144, -6);
            bound(holdMs, windowMs, 5000); bound(marginMs, 0, holdMs); bound(maxTailSeconds, 1, 60); bound(fadeMs, 0, 100);
            if (maxTailSeconds * 1000 < holdMs + windowMs) throw new IllegalArgumentException("Tail budget must exceed the quiet hold and window.");
        }
        private static void bound(double n, double lo, double hi) {
            if (!Double.isFinite(n) || n < lo || n > hi) throw new IllegalArgumentException("Invalid tail-analysis settings.");
        }
    }
    record Report(String status, long frames, int rate, int channels, long sourceEndFrame, long lastActiveFrame,
                  long quietFrames, long keptFrames, double[] peaks, double[] rms, Settings settings, Path input, Path output, String inputHash) {
        boolean resolved() { return status.equals("resolved"); }
        String text() {
            var s = new StringBuilder("REVERSE REVERB / ").append(status.toUpperCase(Locale.ROOT)).append('\n');
            s.append(String.format(Locale.ROOT, "Horizon %.3f s / source end %.3f s\nLast active frame %d / terminal quiet %.3f s\nKept %.3f s / %d frames\n",
                    frames / (double) rate, sourceEndFrame / (double) rate, lastActiveFrame, quietFrames / (double) rate, keptFrames / (double) rate, keptFrames));
            s.append(String.format(Locale.ROOT, "RMS %.1f dBFS / peak %.1f dBFS\nWindow %.0f ms / hop %.0f ms / hold %.0f ms\nMargin %.0f ms / fade %.0f ms / budget %.0f s\n",
                    settings.rmsDb(), settings.peakDb(), settings.windowMs(), settings.hopMs(), settings.holdMs(), settings.marginMs(), settings.fadeMs(), settings.maxTailSeconds()));
            for (int c = 0; c < channels; c++) s.append(String.format(Locale.ROOT, "Channel %d: peak %.2f / RMS %.2f dBFS\n", c + 1, db(peaks[c]), db(rms[c])));
            s.append("Full horizon scanned; late activity resets quietness.\nNo finite horizon excludes later reflections.\nInput SHA256: ").append(inputHash).append("\nInput: ").append(input).append("\nOutput: ").append(output == null ? "not prepared" : output).append('\n');
            if (!resolved()) s.append("No placement. Original source remains unchanged.\nEdit max_tail_seconds (up to 60), reload, and run again.\nA retry captures the current source afresh.");
            return s.toString();
        }
    }

    static Report analyze(Path input, double expectedSeconds, double sourceSeconds, Settings settings) throws IOException {
        var checked = WaveCheck.header(input, expectedSeconds);
        if (!Double.isFinite(sourceSeconds) || sourceSeconds <= 0 || sourceSeconds > 60 || expectedSeconds > 120.01
                || Math.abs(expectedSeconds - sourceSeconds - settings.maxTailSeconds()) > .001)
            throw new IOException("Invalid declared source/tail horizon.");
        int frames = Math.toIntExact(checked.frames()), channels = checked.channels(), rate = checked.sampleRate();
        int sourceEnd = (int) Math.ceil(sourceSeconds * rate);
        if (sourceEnd >= frames) throw new IOException("The WAV does not contain its declared tail horizon.");
        int window = (int) Math.ceil(settings.windowMs() * rate / 1000), hop = (int) Math.ceil(settings.hopMs() * rate / 1000);
        // One streaming pass hashes the file, rejects non-finite samples and reduces the tail to
        // hop-sized blocks. Each window is `whole` complete blocks plus the first `head` frames of
        // the next block, so no sample array is held and windows are not re-summed sample by sample.
        int whole = window / hop, head = window - whole * hop, blocks = (frames - sourceEnd + hop - 1) / hop;
        double[][] blockEnergy = new double[channels][blocks + whole + 1], blockPeak = new double[channels][blocks + whole + 1];
        double[][] headEnergy = new double[channels][blocks + whole + 1], headPeak = new double[channels][blocks + whole + 1];
        double[] peaks = new double[channels], energy = new double[channels];
        var digest = sha256();
        try (var in = Files.newInputStream(input)) {
            byte[] buffer = new byte[65536];
            for (long left = checked.dataOffset(); left > 0;) {
                int count = in.readNBytes(buffer, 0, (int) Math.min(left, buffer.length));
                if (count == 0) throw new IOException("WAV changed during analysis.");
                digest.update(buffer, 0, count); left -= count;
            }
            long samples = (long) frames * channels;
            int frame = 0, channel = 0;
            for (long index = 0; index < samples;) {
                RecipeWorkers.checkInterrupted();
                int count = (int) Math.min(samples - index, buffer.length / 4);
                if (in.readNBytes(buffer, 0, count * 4) != count * 4) throw new IOException("WAV changed during analysis.");
                digest.update(buffer, 0, count * 4);
                var b = ByteBuffer.wrap(buffer, 0, count * 4).order(ByteOrder.LITTLE_ENDIAN);
                for (int n = 0; n < count; n++, index++) {
                    float value = b.getFloat();
                    if (!Float.isFinite(value)) throw new IOException("Rendered WAV contains non-finite samples.");
                    double magnitude = Math.abs((double) value), power = (double) value * value;
                    peaks[channel] = Math.max(peaks[channel], magnitude); energy[channel] += power;
                    if (frame >= sourceEnd) {
                        int offset = frame - sourceEnd, block = offset / hop;
                        blockEnergy[channel][block] += power; blockPeak[channel][block] = Math.max(blockPeak[channel][block], magnitude);
                        if (offset - block * hop < head) {
                            headEnergy[channel][block] += power; headPeak[channel][block] = Math.max(headPeak[channel][block], magnitude);
                        }
                    }
                    if (++channel == channels) { channel = 0; frame++; }
                }
            }
            for (int count; (count = in.read(buffer)) >= 0;) { RecipeWorkers.checkInterrupted(); digest.update(buffer, 0, count); }
        }
        double[] rms = new double[channels]; boolean silent = true;
        for (int c = 0; c < channels; c++) { rms[c] = Math.sqrt(energy[c] / frames); silent &= peaks[c] == 0; }
        double rmsLimit = Math.pow(10, settings.rmsDb() / 20), peakLimit = Math.pow(10, settings.peakDb() / 20);
        long last = sourceEnd;
        // Include partial final windows and scan beyond every quiet gap, channel by channel.
        for (int k = 0; k < blocks; k++) {
            if (k % 1024 == 0) RecipeWorkers.checkInterrupted();
            int start = sourceEnd + k * hop, end = Math.min(frames, start + window); boolean active = false;
            for (int c = 0; c < channels; c++) {
                double sum = 0, peak = 0;
                for (int block = k; block < k + whole; block++) { sum += blockEnergy[c][block]; peak = Math.max(peak, blockPeak[c][block]); }
                sum += headEnergy[c][k + whole]; peak = Math.max(peak, headPeak[c][k + whole]);
                active |= Math.sqrt(sum / (end - start)) > rmsLimit || peak > peakLimit;
            }
            if (active) last = end;
        }
        long quiet = frames - last;
        boolean resolved = quiet >= Math.ceil(settings.holdMs() * rate / 1000);
        long kept = Math.min(frames, last + (long) Math.ceil(settings.marginMs() * rate / 1000));
        return new Report(silent ? "silent" : resolved ? "resolved" : "tail_limit", frames, rate, channels, sourceEnd,
                last, quiet, silent ? 0 : kept, peaks, rms, settings, input, null, java.util.HexFormat.of().formatHex(digest.digest()));
    }

    static Report reverse(Report report, Path output) throws IOException {
        if (!report.resolved()) throw new IOException("Unresolved or silent wet audio cannot be placed.");
        if (Files.exists(output) || report.input().toAbsolutePath().normalize().equals(output.toAbsolutePath().normalize()))
            throw new IOException("Derived output must have a new path.");
        if (!hash(report.input()).equals(report.inputHash())) throw new IOException("Working WAV identity changed after analysis.");
        // The matching hash proves these are the bytes analyze() already validated sample by sample.
        var checked = WaveCheck.header(report.input(), report.frames() / (double) report.rate());
        int channels = report.channels(); long frames = report.keptFrames();
        if (checked.frames() != report.frames() || checked.channels() != channels || frames < 1 || frames > checked.frames())
            throw new IOException("Working WAV changed before preparation.");
        int fade = (int) Math.min(frames / 2, Math.ceil(report.settings().fadeMs() * report.rate() / 1000));
        try (var in = new RandomAccessFile(report.input().toFile(), "r"); var out = new RandomAccessFile(output.toFile(), "rw")) {
            long bytes = frames * channels * 4;
            var header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            header.putInt(0x46464952).putInt((int) bytes + 36).putInt(0x45564157).putInt(0x20746d66).putInt(16);
            header.putShort((short) 3).putShort((short) channels).putInt(report.rate()).putInt(report.rate() * channels * 4);
            header.putShort((short) (channels * 4)).putShort((short) 32).putInt(0x61746164).putInt((int) bytes); out.write(header.array());
            // Reverse blocks, preserving the channel order in each sample frame.
            for (long start = 0; start < frames;) {
                RecipeWorkers.checkInterrupted();
                int count = (int) Math.min(8192, frames - start);
                byte[] data = new byte[count * channels * 4];
                in.seek(checked.dataOffset() + (frames - start - count) * channels * 4); in.readFully(data);
                var src = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
                var dst = ByteBuffer.allocate(data.length).order(ByteOrder.LITTLE_ENDIAN);
                for (int f = 0; f < count; f++) {
                    long at = start + f;
                    double gain = fade < 2 ? 1 : Math.min(1, Math.min(at, frames - 1 - at) / (double) (fade - 1));
                    for (int c = 0; c < channels; c++) dst.putFloat((float) (src.getFloat(((count - 1 - f) * channels + c) * 4) * gain));
                }
                out.write(dst.array()); start += count;
            }
        }
        WaveCheck.read(output, frames / (double) report.rate());
        return new Report(report.status(), report.frames(), report.rate(), channels, report.sourceEndFrame(), report.lastActiveFrame(),
                report.quietFrames(), frames, report.peaks(), report.rms(), report.settings(), report.input(), output, report.inputHash());
    }
    private static String hash(Path path) throws IOException {
        var digest = sha256();
        try (var in = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            for (int count; (count = in.read(buffer)) >= 0;) { RecipeWorkers.checkInterrupted(); digest.update(buffer, 0, count); }
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }
    private static java.security.MessageDigest sha256() {
        try { return java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static double db(double value) { return value == 0 ? Double.NEGATIVE_INFINITY : 20 * Math.log10(value); }
}
