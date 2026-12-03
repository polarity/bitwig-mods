package com.bitwig.mods.recipelab;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Pure planning: musical beats stay independent of the current tempo and meter. */
record RecipePlan(Recipe recipe, String patternId, double start, double end, List<Point> cutoff, List<Point> enabled) {
    record Span(double start, double end) {
        Span {
            if (!Double.isFinite(start) || !Double.isFinite(end) || start < 0 || end <= start || end > 1_000_000)
                throw new IllegalArgumentException("Select a finite, non-empty Arranger range.");
        }
    }
    record Point(double beat, double value, boolean hold) {}

    static Span contiguous(List<Span> source) {
        if (source.isEmpty()) throw new IllegalArgumentException("Select an Arranger clip or time range.");
        var spans = source.stream().sorted(Comparator.comparingDouble(Span::start)).toList();
        double end = spans.get(0).end();
        for (Span span : spans) {
            if (span.start() > end + 1e-8) throw new IllegalArgumentException("Select one contiguous range.");
            end = Math.max(end, span.end());
        }
        return new Span(spans.get(0).start(), end);
    }

    static RecipePlan create(Recipe recipe, Span range, String mode) {
        return create(recipe, range, mode, recipe.patterns().isEmpty() ? null : recipe.patterns().getFirst().id());
    }

    static RecipePlan create(Recipe recipe, Span range, String mode, String patternId) {
        if (!recipe.outputs().contains(mode) || !List.of("live", "in_place", "new_track").contains(mode))
            throw new IllegalArgumentException("This recipe does not support the selected output mode.");
        var cutoff = new ArrayList<Point>();
        if (recipe.preset() != null) return new RecipePlan(recipe,null,range.start(),range.end(),List.of(),List.of());
        if (recipe.fx() != null) {
            RandomFxPlan.create(recipe, patternId, range.start(), range.end());
            return new RecipePlan(recipe, patternId, range.start(), range.end(), List.of(), List.of());
        }
        if (recipe.recut() != null) {
            RecutAudio.pattern(recipe, patternId, range.end() - range.start());
            return new RecipePlan(recipe, patternId, range.start(), range.end(), List.of(), List.of());
        }
        if (recipe.tail() != null) {
            if (patternId != null) throw new IllegalArgumentException("Reverse Reverb does not accept a rhythm pattern.");
            return new RecipePlan(recipe, null, range.start(), range.end(), List.of(), List.of());
        }
        if (!recipe.patterns().isEmpty()) {
            var pattern = recipe.patterns().stream().filter(p -> p.id().equals(patternId)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Choose a known rhythm pattern."));
            double cycles = Math.ceil((range.end() - range.start()) / pattern.period());
            if (cycles * pattern.steps().size() + 1 > 8192) throw new IllegalArgumentException("Select a shorter range; rhythm exceeds 8192 automation points.");
            for (int cycle = 0; cycle < cycles; cycle++) for (var step : pattern.steps()) {
                double beat = range.start() + cycle * pattern.period() + step.beat();
                if (beat < range.end()) cutoff.add(new Point(beat, step.hz(), step.hold()));
            }
            cutoff.add(new Point(range.end(), recipe.toHz(), true));
        } else {
            if (patternId != null) throw new IllegalArgumentException("Sweep does not accept a rhythm pattern.");
            // Intermediate knots describe logarithmic Hz independently of the native scale.
            for (int i = 0; i <= 64; i++) {
                double fraction = i / 64.0;
                cutoff.add(new Point(range.start() + (range.end() - range.start()) * fraction,
                        recipe.fromHz() * Math.pow(recipe.toHz() / recipe.fromHz(), fraction), false));
            }
        }
        var enabled = new ArrayList<Point>();
        if (range.start() > 0) enabled.add(new Point(0, 0, true));
        enabled.add(new Point(range.start(), 1, true));
        enabled.add(new Point(range.end(), 0, true));
        return new RecipePlan(recipe, patternId, range.start(), range.end(), List.copyOf(cutoff), List.copyOf(enabled));
    }
}
