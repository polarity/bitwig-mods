package com.bitwig.mods.recipelab;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Tests semantic failures and musical boundaries, without launching or editing Bitwig. */
public final class RecipePlanTest {
    private static int checked;
    public static void main(String[] args) throws Exception {
        String text = Files.readString(Path.of(args[0]));
        Recipe recipe = Recipe.parse(text);
        var plan = RecipePlan.create(recipe, new RecipePlan.Span(36, 40), "live");
        check(plan.cutoff().get(0).beat() == 36 && plan.cutoff().get(64).beat() == 40, "exact range");
        near(plan.cutoff().get(0).value(), 30);
        near(plan.cutoff().get(64).value(), 2000);
        near(plan.cutoff().get(32).value(), Math.sqrt(30 * 2000));
        check(plan.enabled().equals(List.of(new RecipePlan.Point(0, 0, true),
                new RecipePlan.Point(36, 1, true), new RecipePlan.Point(40, 0, true))), "step bypass boundaries");
        var atZero = RecipePlan.create(recipe, new RecipePlan.Span(0, 4), "live");
        check(atZero.enabled().size() == 2 && atZero.enabled().get(0).value() == 1, "no duplicate beat zero");
        var merged = RecipePlan.contiguous(List.of(new RecipePlan.Span(4, 8), new RecipePlan.Span(0, 4), new RecipePlan.Span(2, 6)));
        check(merged.equals(new RecipePlan.Span(0, 8)), "touching and overlapping clips");
        fails(() -> RecipePlan.contiguous(List.of(new RecipePlan.Span(0, 4), new RecipePlan.Span(8, 12))));
        fails(() -> RecipePlan.contiguous(List.of()));
        fails(() -> new RecipePlan.Span(1, 1));
        fails(() -> new RecipePlan.Span(Double.NaN, 4));
        fails(() -> new RecipePlan.Span(-4, 0));
        check(RecipePlan.create(recipe, new RecipePlan.Span(0, 4), "in_place").end() == 4, "in-place plan");
        check(RecipePlan.create(recipe, new RecipePlan.Span(0, 4), "new_track").end() == 4, "new-track plan");
        fails(() -> RecipePlan.create(recipe, new RecipePlan.Span(0, 4), "unknown"));
        fails(() -> Recipe.parse(text.replace("device.insert_owned", "shell.run")));
        fails(() -> Recipe.parse(text.replace("recipe-lab/1", "recipe-lab/2")));
        fails(() -> Recipe.parse(text.replace("\"from_hz\": 30", "\"from_hz\": 0")));
        fails(() -> Recipe.parse(text.replace("\"from_hz\": 30", "\"from_hz\": 1e309")));
        fails(() -> Recipe.parse(text.replace("\"schema\":", "\"script\": \"evil\", \"schema\":")));
        fails(() -> Recipe.parse(text.replace("svf_bandpass", "ladder")));
        // A shorter explicit range can be planned independently of the source clip bounds.
        var partial = RecipePlan.create(recipe, new RecipePlan.Span(37.25, 38.5), "live");
        check(partial.start() == 37.25 && partial.end() == 38.5, "partial time range");
        System.out.println("RECIPE_PLAN_TEST_OK checks=" + checked);
    }
    private static void near(double actual, double expected) { check(Math.abs(actual - expected) < 1e-8, "numeric value"); }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checked++; }
    private static void fails(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException failure) { checked++; return; }
        throw new AssertionError("Expected rejection");
    }
}
