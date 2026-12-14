package com.bitwig.mods.recipelab;

import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Sample-level regression for reorder/repeat/rest/reverse, clock rounding and recipe refusal. */
public final class RecutAudioTest {
    private static int checks;
    private static void check(boolean test, String message) { checks++; if (!test) throw new AssertionError(message); }
    interface Action { void run() throws Exception; }
    private static void fails(Action action) throws Exception {
        try { action.run(); } catch (IllegalArgumentException | java.io.IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection");
    }
    public static void main(String[] args) throws Exception {
        String text = Files.readString(Path.of(args[0])); var recipe = Recipe.parse(text);
        check(recipe.outputs().equals(java.util.List.of("in_place", "new_track")), "exact output capabilities");
        check(recipe.recut() != null && recipe.tail() == null && recipe.patterns().size() == 3, "separate recut adapter");
        var plan = RecipePlan.create(recipe, new RecipePlan.Span(7.5, 15.5), "in_place", "broken");
        check(plan.cutoff().isEmpty() && plan.enabled().isEmpty(), "no owned filter automation");
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0,4), "live"));
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0,3.75), "in_place"));
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0,4), "new_track", "missing"));
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0,1028), "in_place"));
        fails(() -> Recipe.parse(text.replace("\"audio.recut\"", "\"shell.exec\"")));
        fails(() -> Recipe.parse(text.replace("\"grid_beats\": 0.25", "\"grid_beats\": 0.3")));
        fails(() -> Recipe.parse(text.replace("\"fade_ms\": 3", "\"fade_ms\": -1")));
        fails(() -> Recipe.parse(text.replaceFirst("\"source\": 0", "\"source\": 0.5")));
        fails(() -> Recipe.parse(text.replaceFirst("\"source\": 0", "\"source\": 16")));
        fails(() -> Recipe.parse(text.replaceFirst("\"reverse\": false", "\"reverse\": 1")));
        fails(() -> Recipe.parse(text.replaceFirst("\"source\": 0,\\s*\"reverse\": false", "\"source\": -1, \"reverse\": true")));
        var json = JsonParser.parseString(text).getAsJsonObject();
        json.getAsJsonArray("steps").get(0).getAsJsonObject().getAsJsonArray("patterns").add(
                json.getAsJsonArray("steps").get(0).getAsJsonObject().getAsJsonArray("patterns").get(0).deepCopy());
        fails(() -> Recipe.parse(json.toString()));
        Path root = Files.createTempDirectory("recut-tests-");
        try {
            double bpm = 137.13, seconds = 8*60/bpm, perSlot = .25*60/bpm*48000;
            int frames = (int) Math.round(seconds*48000);
            float[] samples = new float[frames*2];
            for(int f=0;f<frames;f++) { samples[2*f]=(float)(.1+.4*f/frames); samples[2*f+1]=-samples[2*f]; }
            Path input = root.resolve("input.wav"); write(input, samples, 2); byte[] original=Files.readAllBytes(input);
            var noFade = Recipe.parse(text.replace("\"fade_ms\": 3", "\"fade_ms\": 0"));
            for(var pattern : noFade.recut().patterns()) {
                Path output=root.resolve(pattern.id()+".wav");
                var p=RecipePlan.create(noFade, new RecipePlan.Span(7.5,15.5), "new_track", pattern.id());
                var result=RecutAudio.render(input,output,p,bpm);
                check(result.frames()==frames && result.channels()==2, "exact stereo output frame count");
                var decoded=ByteBuffer.wrap(Files.readAllBytes(output)).order(ByteOrder.LITTLE_ENDIAN);
                boolean exact=true, rest=false, reversed=false, repeat=false;
                for(int slot=0;slot<32;slot++) {
                    int from=(int)Math.round(slot*perSlot), to=slot==31?frames:(int)Math.round((slot+1)*perSlot);
                    var slice=pattern.slices().get(slot%16);
                    int sourceSlot=slot/16*16+slice.source();
                    int begin=(int)Math.round(sourceSlot*perSlot), end=(int)Math.round((sourceSlot+1)*perSlot);
                    for(int f=0;f<to-from;f++) for(int c=0;c<2;c++) {
                        int sf=slice.reverse()?end-1-f:begin+f;
                        float expected=slice.source()<0 || sf<begin || sf>=end || sf>=frames ? 0:samples[2*sf+c];
                        exact &= decoded.getFloat(44+((from+f)*2+c)*4)==expected;
                    }
                    rest|=slice.source()<0; reversed|=slice.reverse(); repeat|=slot%16>0 && slice.source()==pattern.slices().get((slot-1)%16).source();
                }
                check(exact, "every sample matches source slot/channel and reverse direction across cycles");
                if(pattern.id().equals("stutter")) check(rest&&repeat,"rests and repetition exercised");
                if(pattern.id().equals("reverse-fill")) check(reversed,"reverse exercised");
                fails(() -> RecutAudio.render(input,output,p,bpm));
            }
            check(Arrays.equals(original, Files.readAllBytes(input)), "original WAV preserved");
            Path faded=root.resolve("faded.wav"); RecutAudio.render(input,faded,plan,bpm);
            var decoded=ByteBuffer.wrap(Files.readAllBytes(faded)).order(ByteOrder.LITTLE_ENDIAN); boolean edges=true;
            for(int slot=0;slot<32;slot++) {
                int begin=(int)Math.round(slot*perSlot),end=slot==31?frames:(int)Math.round((slot+1)*perSlot);
                for(int c=0;c<2;c++) edges &= decoded.getFloat(44+(begin*2+c)*4)==0 && decoded.getFloat(44+((end-1)*2+c)*4)==0;
            }
            check(edges,"each slice edge faded to zero");
            fails(() -> RecutAudio.render(input,input,plan,bpm));
            fails(() -> RecutAudio.render(input,root.resolve("nan.wav"),plan,Double.NaN));
            fails(() -> RecutAudio.render(input,root.resolve("slow.wav"),plan,1));
            fails(() -> RecutAudio.render(input,root.resolve("long.wav"),RecipePlan.create(recipe,new RecipePlan.Span(0,64),"in_place"),20));
            // A native bounce can be a short block early; pad only missing endpoint frames.
            Path shortInput=root.resolve("short.wav"),shortOut=root.resolve("short-out.wav");
            write(shortInput,Arrays.copyOf(samples,samples.length-100*2),2);
            var identity=Recipe.parse(text.replace("\"fade_ms\": 3","\"fade_ms\": 0"));
            check(RecutAudio.render(shortInput,shortOut,RecipePlan.create(identity,new RecipePlan.Span(0,8),"in_place","broken"),bpm).frames()==frames,
                    "bounded short input retains planned output duration");
            Path mono=root.resolve("mono.wav"); float[] monoData=new float[frames]; Arrays.fill(monoData,.2f); write(mono,monoData,1);
            check(RecutAudio.render(mono,root.resolve("mono-out.wav"),plan,bpm).channels()==1,"mono preserved");
            System.out.println("RECUT_AUDIO_TEST_OK checks="+checks);
        } finally { try(var files=Files.list(root)){for(var file:files.toList())Files.delete(file);} Files.delete(root); }
    }
    private static void write(Path path,float[] samples,int channels) throws Exception {
        var b=ByteBuffer.allocate(44+samples.length*4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(b.capacity()-8).putInt(0x45564157).putInt(0x20746d66).putInt(16);
        b.putShort((short)3).putShort((short)channels).putInt(48000).putInt(48000*channels*4).putShort((short)(channels*4)).putShort((short)32);
        b.putInt(0x61746164).putInt(samples.length*4);for(float value:samples)b.putFloat(value);Files.write(path,b.array());
    }
}
