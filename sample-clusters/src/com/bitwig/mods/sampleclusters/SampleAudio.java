package com.bitwig.mods.sampleclusters;

import java.nio.file.Path;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;

/** Measured preview data, read off the UI thread. Unsupported codecs stay explicitly unavailable. */
record SampleAudio(Path file, float[] peaks, double seconds, float rate, int bits, int channels,
                   double peakDb, double rmsDb, String error) {
    static SampleAudio read(Path file) {
        try (var source = AudioSystem.getAudioInputStream(file.toFile())) {
            var original = source.getFormat();
            var pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, original.getSampleRate(), 16,
                    original.getChannels(), original.getChannels() * 2, original.getSampleRate(), false);
            try (var audio = AudioSystem.getAudioInputStream(pcm, source)) {
                long frames = source.getFrameLength();
                if (frames <= 0) throw new IllegalStateException("Unknown audio length");
                var peaks = new float[768]; var buffer = new byte[pcm.getFrameSize() * 4096];
                long frame = 0, count = 0; double sum = 0, max = 0;
                for (int length; (length = audio.read(buffer)) >= 0;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    for (int offset = 0; offset + pcm.getFrameSize() <= length; offset += pcm.getFrameSize(), frame++) {
                        int bin = (int)Math.min(peaks.length - 1, frame * peaks.length / frames);
                        for (int c = 0; c < pcm.getChannels(); c++) {
                            int i = offset + c * 2;
                            double value = (short)((buffer[i] & 255) | buffer[i + 1] << 8) / 32768.;
                            peaks[bin] = Math.max(peaks[bin], (float)Math.abs(value));
                            sum += value * value; max = Math.max(max, Math.abs(value)); count++;
                        }
                    }
                }
                return new SampleAudio(file, peaks, frame / (double)pcm.getFrameRate(), original.getSampleRate(),
                        original.getSampleSizeInBits(), original.getChannels(), 20 * Math.log10(Math.max(1e-12, max)),
                        10 * Math.log10(Math.max(1e-24, sum / Math.max(1, count))), "");
            }
        } catch (Exception failure) {
            return new SampleAudio(file, new float[0], Double.NaN, 0, 0, 0, Double.NaN, Double.NaN,
                    "Waveform unavailable for this codec");
        }
    }
}
