package com.bitwig.mods.recipelab;

import java.nio.file.*;

public final class PresetPlanTest {
    public static void main(String[] args) throws Exception {
        String text=Files.readString(Path.of(args[0])); var recipe=Recipe.parse(text);
        if(!recipe.preset().equals("$parameters.preset"))throw new AssertionError("Preset parameter");
        for(String mode:recipe.outputs()) {
            var plan=RecipePlan.create(recipe,new RecipePlan.Span(4,8),mode);
            if(plan.start()!=4 || plan.end()!=8 || !plan.cutoff().isEmpty())throw new AssertionError("Preset range");
        }
        rejects(() -> Recipe.parse(text.replace("audio_fx","instrument")));
        rejects(() -> Recipe.parse(text.replace("true","false")));
        rejects(() -> Recipe.parse(text.replace("true","\"true\"")));
        rejects(() -> Recipe.parse(text.replace("$parameters.preset","relative.bwpreset")));
        rejects(() -> PresetFiles.path("C:/test/sample.wav"));
        rejects(() -> PresetFiles.path(null));
        Path root=Files.createTempDirectory("recipe-preset-test-");
        try {
            Path input=root.resolve("Nested FX.bwpreset"); Files.writeString(input,"fixture");
            Path a=PresetFiles.stage(input,root.resolve("renders")); Path b=PresetFiles.stage(input,root.resolve("renders"));
            if(a.equals(b)||!Files.readString(a).equals("fixture"))throw new AssertionError("Unique immutable copy");
            Files.writeString(input,"changed");
            if(!Files.readString(a).equals("fixture"))throw new AssertionError("Original edit changed staged input");
            Files.write(input,new byte[0]); rejects(() -> PresetFiles.stage(input,root.resolve("renders")));
            rejects(() -> PresetFiles.stage(root.resolve("missing.bwpreset"),root));
            Files.delete(a);Files.delete(b);Files.delete(a.getParent());Files.delete(input);
        } finally {Files.delete(root);}
        System.out.println("PRESET_PLAN_TEST_OK checks=14");
    }
    interface Action {void run() throws Exception;}
    static void rejects(Action action) throws Exception {
        try {action.run();}catch(IllegalArgumentException|java.io.IOException expected){return;}
        throw new AssertionError("Invalid preset accepted");
    }
}
