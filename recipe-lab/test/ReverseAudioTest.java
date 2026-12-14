package com.bitwig.mods.recipelab;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Late echoes, phase cancellation, terminal quiet and frame-preserving offline reverse. */
public final class ReverseAudioTest {
    static int checks;
    static final int RATE = 48000;
    static final ReverseAudio.Settings S = new ReverseAudio.Settings(40, 10, -60, -50, 500, 100, 2, 5);
    public static void main(String[] args) throws Exception {
        var recipe = Recipe.parse(Files.readString(Path.of(args[0])));
        check(recipe.tail() != null && recipe.outputs().equals(java.util.List.of("new_track")), "new-track-only contract");
        check(RecipePlan.create(recipe, new RecipePlan.Span(16, 20), "new_track").cutoff().isEmpty(), "no filter automation");
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(16, 20), "live"));
        fails(() -> Recipe.parse(Files.readString(Path.of(args[0])).replace("source.capture", "shell.run")));
        fails(() -> Recipe.parse(Files.readString(Path.of(args[0])).replace("\"wet_percent\": 100", "\"wet_percent\": 50")));
        fails(() -> new ReverseAudio.Settings(40, 50, -60, -50, 500, 100, 2, 5));
        fails(() -> new ReverseAudio.Settings(40, 10, Double.NaN, -50, 500, 100, 2, 5));
        fails(() -> new ReverseAudio.Settings(40, 10, -60, -50, 500, 600, 2, 5));
        fails(() -> new ReverseAudio.Settings(40, 10, -60, -50, 500, 100, 61, 5));
        Path root = Files.createTempDirectory("recipe-reverse-");
        try {
            Path input = root.resolve("wet.wav"), output = root.resolve("reverse.wav");
            float[] samples = new float[(int) (2.1 * RATE) * 2];
            samples[0] = .25f; samples[1] = -.25f;
            pulse(samples, .15, .2f, -.2f); pulse(samples, 1.4, .4f, -.4f);
            write(input, samples, 2); byte[] original = Files.readAllBytes(input);
            var late = ReverseAudio.analyze(input, 2.1, .1, S);
            check(late.resolved(), "late reflection followed by sufficient terminal quiet");
            check(late.lastActiveFrame() >= (long) (1.4 * RATE), "late reflection after a gap longer than hold survives");
            check(late.keptFrames() > 1.4 * RATE && late.keptFrames() < 1.6 * RATE, "margin differs from hold");
            check(late.peaks()[0] > .39 && late.peaks()[1] > .39, "opposite phase channels do not cancel");
            check(late.text().contains("SHA256") && late.text().contains("RESOLVED"), "report and identity");
            var reversed = ReverseAudio.reverse(late, output);
            var checked = WaveCheck.read(output, late.keptFrames() / (double) RATE);
            check(checked.frames() == late.keptFrames() && checked.channels() == 2, "exact derived frames and format");
            check(Arrays.equals(original, Files.readAllBytes(input)), "original wet render unchanged");
            var bytes = ByteBuffer.wrap(Files.readAllBytes(output)).order(ByteOrder.LITTLE_ENDIAN);
            int mirrored = (int) (late.keptFrames() - 1 - (int) (1.4 * RATE));
            check(Math.abs(bytes.getFloat(44 + mirrored * 8) - .4) < 1e-6, "sample frame reversed");
            check(Math.abs(bytes.getFloat(48 + mirrored * 8) + .4) < 1e-6, "channel order retained");
            check(bytes.getFloat(44) == 0 && bytes.getFloat(bytes.capacity() - 4) == 0, "edge fades");
            fails(() -> ReverseAudio.reverse(late, output));
            fails(() -> ReverseAudio.reverse(late, input));
            samples[samples.length - 1] = .01f; write(input, samples, 2);
            var limit = ReverseAudio.analyze(input, 2.1, .1, S);
            check(limit.status().equals("tail_limit") && limit.quietFrames() == 0, "partial final window activity blocks commit");
            fails(() -> ReverseAudio.reverse(limit, root.resolve("limit.wav")));
            fails(() -> ReverseAudio.reverse(late, root.resolve("changed.wav")));
            Arrays.fill(samples, 0); pulse(samples, .1, 0, .004f); write(input, samples, 2);
            var peak = ReverseAudio.analyze(input, 2.1, .1, new ReverseAudio.Settings(40,10,-20,-50,500,100,2,5));
            check(peak.lastActiveFrame() > peak.sourceEndFrame(), "single-channel short peak below RMS threshold detected");
            Arrays.fill(samples, 0); write(input, samples, 2);
            var silent = ReverseAudio.analyze(input, 2.1, .1, S);
            check(silent.status().equals("silent") && silent.keptFrames() == 0, "all silence is distinct");
            fails(() -> ReverseAudio.reverse(silent, root.resolve("silent.wav")));
            Arrays.fill(samples, .0001f); write(input, samples, 2);
            var floor = ReverseAudio.analyze(input, 2.1, .1, S);
            check(floor.resolved() && floor.lastActiveFrame() == floor.sourceEndFrame(), "quiet noise floor resolves without being called all-silent");
            Path faded = root.resolve("floor-reverse.wav"); ReverseAudio.reverse(floor, faded);
            var fadeBytes = ByteBuffer.wrap(Files.readAllBytes(faded)).order(ByteOrder.LITTLE_ENDIAN);
            check(fadeBytes.getFloat(44) == 0 && fadeBytes.getFloat(fadeBytes.capacity()-4) == 0, "nonzero edge material is faded to zero");
            check(Math.abs(fadeBytes.getFloat(44+239*8)-.0001f)<1e-8, "fade reaches unity inside retained media");
            Arrays.fill(samples, .002f); write(input, samples, 2);
            check(ReverseAudio.analyze(input,2.1,.1,S).status().equals("tail_limit"), "RMS alone detects sustained floor below peak threshold");
            for(int f=0;f<samples.length/2;f++) for(int c=0;c<2;c++) samples[f*2+c]=(float)(.1*Math.exp(-10*f/(double)RATE));
            write(input,samples,2); var decay=ReverseAudio.analyze(input,2.1,.1,S);
            check(decay.resolved() && decay.lastActiveFrame()>decay.sourceEndFrame(), "smooth exponential decay reaches terminal quiet");
            fails(() -> ReverseAudio.analyze(input, 2.1, .2, S));
            samples[0] = Float.NaN; write(input, samples, 2); fails(() -> ReverseAudio.analyze(input,2.1,.1,S));
            float[] mono = new float[(int) (2.1 * RATE)]; mono[(int) (.2 * RATE)] = .5f; write(input,mono,1);
            check(ReverseAudio.analyze(input,2.1,.1,S).channels() == 1, "mono analysis");
            System.out.println("REVERSE_AUDIO_TEST_OK checks=" + checks);
        } finally {
            try (var files = Files.list(root)) { for (var file : files.toList()) Files.delete(file); }
            Files.delete(root);
        }
    }
    static void pulse(float[] samples, double time, float left, float right) { int i=(int)(time*RATE)*2; samples[i]=left; samples[i+1]=right; }
    static void write(Path path, float[] samples, int channels) throws Exception {
        var b=ByteBuffer.allocate(44+samples.length*4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(b.capacity()-8).putInt(0x45564157).putInt(0x20746d66).putInt(16);
        b.putShort((short)3).putShort((short)channels).putInt(RATE).putInt(RATE*channels*4).putShort((short)(channels*4)).putShort((short)32);
        b.putInt(0x61746164).putInt(samples.length*4); for(float v:samples)b.putFloat(v);Files.write(path,b.array());
    }
    interface Checked { void run() throws Exception; }
    static void fails(Checked action) throws Exception { try { action.run(); } catch(IllegalArgumentException|java.io.IOException expected) { checks++;return; }throw new AssertionError("Expected rejection"); }
    static void check(boolean value,String label) { if(!value)throw new AssertionError(label);checks++; }
}
