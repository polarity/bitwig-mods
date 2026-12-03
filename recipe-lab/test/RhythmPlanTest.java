package com.bitwig.mods.recipelab;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import com.google.gson.JsonObject;

/** Musical repetition, clipping and hostile pattern data, using the packaged recipe. */
public final class RhythmPlanTest {
    private static int checked;
    public static void main(String[] args) throws Exception {
        String text = Files.readString(Path.of(args[0]));
        Recipe recipe = Recipe.parse(text);
        check(recipe.filter().equals("svf_lowpass"), "low-pass contract");
        check(recipe.patterns().stream().map(Recipe.Pattern::name).toList().equals(List.of("Eighth Pulse", "Offbeat", "Two-Bar Accent")), "named library");
        var shortPlan = RecipePlan.create(recipe, new RecipePlan.Span(5.25, 6.35), "live", "eighth-pulse");
        check(shortPlan.cutoff().stream().map(RecipePlan.Point::beat).toList().equals(List.of(5.25, 5.625, 5.75, 6.125, 6.25, 6.35)), "fractional start / repeated half-beats / clipped cycle");
        var longPlan = RecipePlan.create(recipe, new RecipePlan.Span(5.25, 13.25), "live", "eighth-pulse");
        check(longPlan.cutoff().subList(0, 5).equals(shortPlan.cutoff().subList(0, 5)), "longer selection repeats, never stretches");
        check(longPlan.cutoff().size() == 33, "16 eighth pulses and one boundary reset");
        check(shortPlan.cutoff().getLast().equals(new RecipePlan.Point(6.35, 20000, true)), "open boundary reset");
        check(shortPlan.cutoff().get(0).hold() == false && shortPlan.cutoff().get(1).hold(), "decay versus held floor");
        check(shortPlan.enabled().equals(List.of(new RecipePlan.Point(0, 0, true), new RecipePlan.Point(5.25, 1, true), new RecipePlan.Point(6.35, 0, true))), "bypass scope");
        var offbeat = RecipePlan.create(recipe, new RecipePlan.Span(0, 2), "in_place", "offbeat");
        check(offbeat.cutoff().stream().map(RecipePlan.Point::beat).toList().equals(List.of(0.0, .5, .875, 1.0, 1.5, 1.875, 2.0)), "offbeat phase and exact end");
        check(offbeat.enabled().size() == 2, "beat-zero bypass has no duplicate");
        check(offbeat.cutoff().getFirst().value() == 180 && offbeat.cutoff().get(1).value() == 5000, "offbeat opens halfway through beat");
        var accent = RecipePlan.create(recipe, new RecipePlan.Span(0, 16), "new_track", "two-bar-accent");
        check(accent.cutoff().size() == 65, "two eight-beat cycles");
        check(accent.cutoff().get(0).value() == accent.cutoff().get(32).value(), "accent cycle repeats");
        check(accent.cutoff().stream().filter(p -> p.beat() < 8).map(RecipePlan.Point::value).distinct().count() > 4, "accent variation");
        for (String mode : recipe.outputs()) check(RecipePlan.create(recipe, new RecipePlan.Span(0, 4), mode).patternId().equals("eighth-pulse"), "default pattern / output mode");
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0, 1), "live", "missing"));
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0, 1), "live", null));
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0, 4096), "live", "eighth-pulse"));
        mutation(text, root -> rhythm(root).addProperty("reset_hz", 0));
        mutation(text, root -> rhythm(root).addProperty("reset_hz", "Infinity"));
        mutation(text, root -> first(root).addProperty("period_beats", 0));
        mutation(text, root -> first(root).addProperty("period_beats", 65));
        mutation(text, root -> first(root).addProperty("script", "run"));
        mutation(text, root -> first(root).addProperty("id", "../outside"));
        mutation(text, root -> first(root).addProperty("name", ""));
        mutation(text, root -> first(root).getAsJsonArray("steps").get(0).getAsJsonObject().addProperty("beat", .125));
        mutation(text, root -> first(root).getAsJsonArray("steps").get(1).getAsJsonObject().addProperty("beat", 0));
        mutation(text, root -> first(root).getAsJsonArray("steps").get(1).getAsJsonObject().addProperty("beat", .5));
        mutation(text, root -> first(root).getAsJsonArray("steps").get(1).getAsJsonObject().addProperty("hz", 20001));
        mutation(text, root -> first(root).getAsJsonArray("steps").get(0).getAsJsonObject().addProperty("hold", "false"));
        mutation(text, root -> rhythm(root).getAsJsonArray("patterns").add(first(root).deepCopy()));
        mutation(text, root -> rhythm(root).add("patterns", JsonParser.parseString("[]")));
        mutation(text, root -> root.getAsJsonArray("steps").get(0).getAsJsonObject().addProperty("filter", "svf_bandpass"));
        mutation(text, root -> rhythm(root).addProperty("op", "shell.run"));
        System.out.println("RHYTHM_PLAN_TEST_OK checks=" + checked);
    }
    private static JsonObject rhythm(JsonObject root) { return root.getAsJsonArray("steps").get(1).getAsJsonObject(); }
    private static JsonObject first(JsonObject root) { return rhythm(root).getAsJsonArray("patterns").get(0).getAsJsonObject(); }
    private static void mutation(String text, Consumer<JsonObject> change) {
        var root = JsonParser.parseString(text).getAsJsonObject(); change.accept(root);
        fails(() -> Recipe.parse(root.toString()));
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checked++; }
    private static void fails(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException failure) { checked++; return; }
        throw new AssertionError("Expected rejection");
    }
}
