package com.bitwig.mods.recipelab;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.io.IOException;

/** Corrupt media must never reach the native replacement commit. */
public final class WaveCheckTest {
    private static int checked;
    public static void main(String[] args) throws Exception {
        var root = Files.createTempDirectory("recipe-wav-");
        var path = root.resolve("check.wav");
        try {
            var bytes = wav(4800);
            Files.write(path, bytes);
            var result = WaveCheck.read(path, .1);
            check(result.frames() == 4800 && result.channels() == 2 && result.peak() == .5, "float WAV");
            fails(() -> WaveCheck.read(path, 1));
            fails(() -> WaveCheck.read(path, Double.NaN));
            var truncated = java.util.Arrays.copyOf(bytes, bytes.length - 4);
            Files.write(path, truncated); fails(() -> WaveCheck.read(path, .1));
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putFloat(44, Float.NaN);
            Files.write(path, bytes); fails(() -> WaveCheck.read(path, .1));
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putFloat(44, Float.POSITIVE_INFINITY);
            Files.write(path, bytes); fails(() -> WaveCheck.read(path, .1));
            bytes = wav(4800); bytes[4] = 0;
            Files.write(path, bytes); fails(() -> WaveCheck.read(path, .1));
            bytes = wav(4800); bytes[20] = 1;
            Files.write(path, bytes); fails(() -> WaveCheck.read(path, .1));
            bytes = wav(4800); ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(24, 44100);
            Files.write(path, bytes); fails(() -> WaveCheck.read(path, .1));
            System.out.println("WAVE_CHECK_TEST_OK checks=" + checked);
        } finally { Files.deleteIfExists(path); Files.delete(root); }
    }
    private static byte[] wav(int frames) {
        var b = ByteBuffer.allocate(44 + frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(b.capacity() - 8).put("WAVEfmt ".getBytes()).putInt(16);
        b.putShort((short) 3).putShort((short) 2).putInt(48000).putInt(384000).putShort((short) 8).putShort((short) 32);
        b.put("data".getBytes()).putInt(frames * 8);
        while(b.remaining() > 0) b.putFloat(.5f);
        return b.array();
    }
    private interface Checked { void run() throws Exception; }
    private static void fails(Checked action) throws Exception {
        try { action.run(); } catch(IOException expected) { checked++; return; }
        throw new AssertionError("Expected invalid WAV rejection");
    }
    private static void check(boolean value, String message) { if(!value) throw new AssertionError(message); checked++; }
}
