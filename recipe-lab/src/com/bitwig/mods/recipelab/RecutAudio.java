package com.bitwig.mods.recipelab;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/** Bounded offline grid recut. Every source/output boundary is rounded from its absolute beat. */
final class RecutAudio {
    static Recipe.RecutPattern pattern(Recipe recipe, String id, double beats) {
        var cut = recipe.recut();
        if (cut == null) throw new IllegalArgumentException("Not a recut recipe.");
        var pattern = cut.patterns().stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Choose a known recut pattern."));
        double period = cut.grid() * pattern.slices().size(), cycles = beats / period;
        if (!Double.isFinite(beats) || cycles < 1 || Math.abs(cycles - Math.rint(cycles)) > 1e-8
                || cycles * pattern.slices().size() > 4096)
            throw new IllegalArgumentException("Select complete pattern cycles (" + period + " beats each), up to 4096 slices.");
        return pattern;
    }

    static WaveCheck.Result render(Path input, Path output, RecipePlan plan, double bpm) throws IOException {
        if (!Double.isFinite(bpm) || bpm < 20 || bpm > 999) throw new IOException("Unsupported recut tempo.");
        double beats = plan.end() - plan.start(), seconds = beats * 60 / bpm;
        if (seconds > 60) throw new IOException("Recut supports selections up to 60 seconds.");
        var pattern = pattern(plan.recipe(), plan.patternId(), beats);
        var settings = plan.recipe().recut();
        if (Files.exists(output) || input.toAbsolutePath().normalize().equals(output.toAbsolutePath().normalize()))
            throw new IOException("Recut output must use a new file.");
        var checked = WaveCheck.read(input, seconds);
        int channels = checked.channels(), rate = checked.sampleRate();
        int frames = Math.toIntExact(Math.round(seconds * rate));
        int count = Math.toIntExact(Math.round(beats / settings.grid()));
        double perSlot = settings.grid() * 60 / bpm * rate;
        try (var in = new RandomAccessFile(input.toFile(), "r"); var out = new RandomAccessFile(output.toFile(), "rw")) {
            int bytes = Math.multiplyExact(frames, channels * 4);
            var header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            header.putInt(0x46464952).putInt(bytes + 36).putInt(0x45564157).putInt(0x20746d66).putInt(16);
            header.putShort((short) 3).putShort((short) channels).putInt(rate).putInt(rate * channels * 4);
            header.putShort((short) (channels * 4)).putShort((short) 32).putInt(0x61746164).putInt(bytes); out.write(header.array());
            for (int slot = 0; slot < count; slot++) {
                RecipeWorkers.checkInterrupted();
                var slice = pattern.slices().get(slot % pattern.slices().size());
                int begin = (int) Math.round(slot * perSlot), end = slot == count - 1 ? frames : (int) Math.round((slot + 1) * perSlot);
                int length = end - begin;
                int sourceSlot = slot / pattern.slices().size() * pattern.slices().size() + slice.source();
                int sourceBegin = (int) Math.round(sourceSlot * perSlot), sourceEnd = (int) Math.round((sourceSlot + 1) * perSlot);
                // Native exports may end up to WaveCheck's bounded frame tolerance early.
                // Missing endpoint frames are silence, never a repeated last sample or a time stretch.
                byte[] source = new byte[Math.max(length, sourceEnd - sourceBegin) * channels * 4];
                if (slice.source() >= 0) {
                    int available = (int) Math.max(0, Math.min(sourceEnd, checked.frames()) - sourceBegin);
                    in.seek(checked.dataOffset() + (long) sourceBegin * channels * 4);
                    in.readFully(source, 0, available * channels * 4);
                }
                var from = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
                var target = ByteBuffer.allocate(length * channels * 4).order(ByteOrder.LITTLE_ENDIAN);
                int fade = Math.min(length / 2, (int) Math.ceil(settings.fadeMs() * rate / 1000));
                for (int f = 0; f < length; f++) {
                    int sourceAt = slice.reverse() ? sourceEnd - sourceBegin - 1 - f : f;
                    double gain = fade < 2 ? 1 : Math.min(1, Math.min(f, length - 1 - f) / (double) (fade - 1));
                    for (int c = 0; c < channels; c++) {
                        float value = sourceAt < 0 ? 0 : from.getFloat((sourceAt * channels + c) * 4);
                        if (!Float.isFinite(value)) throw new IOException("Recut input changed or contains non-finite samples.");
                        target.putFloat((float) (value * gain));
                    }
                }
                out.write(target.array());
            }
        }
        var result = WaveCheck.read(output, seconds);
        if (result.frames() != frames) throw new IOException("Recut output frame count changed.");
        return result;
    }
}
