package com.bitwig.mods.recipelab;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;

/** Bounded, streaming validation of the native float32 WAV; no project access on this worker. */
final class WaveCheck {
    record Result(long frames, int sampleRate, int channels, double peak, long dataOffset) {}
    static Result read(Path path, double expectedSeconds) throws IOException {
        return scan(path, expectedSeconds, true);
    }

    /** Format and duration only; peak is NaN. For callers that scan the samples themselves. */
    static Result header(Path path, double expectedSeconds) throws IOException {
        return scan(path, expectedSeconds, false);
    }

    private static Result scan(Path path, double expectedSeconds, boolean samples) throws IOException {
        try (var file = new RandomAccessFile(path.toFile(), "r")) {
            if (file.length() < 44 || file.readInt() != 0x52494646) throw new IOException("Missing RIFF WAV header.");
            long riffBytes = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt())) + 8;
            if (riffBytes != file.length()) throw new IOException("WAV container size does not match the file.");
            if (file.readInt() != 0x57415645) throw new IOException("Not a WAVE file.");
            int channels = 0, rate = 0, block = 0, bits = 0, tag = 0;
            long data = -1, size = 0;
            while (file.getFilePointer() + 8 <= file.length()) {
                int id = file.readInt();
                long length = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()));
                long start = file.getFilePointer(), next = start + length + (length & 1);
                if (next < start || start + length > file.length()) throw new IOException("Truncated WAV chunk.");
                if (id == 0x666d7420) {
                    if (length < 16 || length > 4096) throw new IOException("Invalid WAV format chunk.");
                    var fmt = new byte[(int) length]; file.readFully(fmt);
                    var b = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN);
                    tag = Short.toUnsignedInt(b.getShort()); channels = Short.toUnsignedInt(b.getShort());
                    rate = b.getInt(); b.getInt(); block = Short.toUnsignedInt(b.getShort()); bits = Short.toUnsignedInt(b.getShort());
                    if (tag == 0xfffe && length >= 40) tag = b.getInt(24);
                } else if (id == 0x64617461) { data = start; size = length; }
                file.seek(next);
            }
            if (tag != 3 || bits != 32 || channels < 1 || channels > 2 || rate != 48000 || block != channels * 4
                    || data < 0 || size == 0 || size % block != 0) throw new IOException("Expected a non-empty mono/stereo 48 kHz float32 WAV.");
            long frames = size / block;
            // Bitwig rounds its render buffers; the placed native clip retains exact musical bounds.
            if (!Double.isFinite(expectedSeconds) || expectedSeconds <= 0 || Math.abs(frames - expectedSeconds * rate) > 2048)
                throw new IOException("Rendered WAV duration does not match the captured selection.");
            if (!samples) return new Result(frames, rate, channels, Double.NaN, data);
            file.seek(data); double peak = 0;
            byte[] buffer = new byte[65536];
            for (long left = size; left > 0;) {
                RecipeWorkers.checkInterrupted();
                int count = (int) Math.min(left, buffer.length); file.readFully(buffer, 0, count); left -= count;
                var b = ByteBuffer.wrap(buffer, 0, count).order(ByteOrder.LITTLE_ENDIAN);
                while (b.remaining() >= 4) {
                    float sample = b.getFloat();
                    if (!Float.isFinite(sample)) throw new IOException("Rendered WAV contains non-finite samples.");
                    peak = Math.max(peak, Math.abs((double) sample));
                }
            }
            return new Result(frames, rate, channels, peak, data);
        }
    }
}
