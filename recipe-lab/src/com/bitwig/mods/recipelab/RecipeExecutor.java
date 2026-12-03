package com.bitwig.mods.recipelab;

import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Local executor boundary: validate/freeze the plan before dispatching version-specific operations. */
final class RecipeExecutor {
    private volatile boolean running; // A bounded timeout can complete on a worker thread.
    volatile String lastReport;

    CompletableFuture<Void> execute(Recipe recipe, NativeSelection.Source source, String mode, String patternId, BooleanSupplier currentProject, Consumer<String> progress) {
        if (running) throw new IllegalStateException("A recipe is already running in this window.");
        RecipePlan frozen = RecipePlan.create(recipe, source.range(), mode, patternId);
        if (!currentProject.getAsBoolean()) throw new IllegalStateException("The source project changed.");
        if (recipe.tail() != null) {
            running = true; lastReport = null;
            try { return NativeReverse.execute(source, frozen, currentProject, progress, report -> lastReport = report)
                    .whenComplete((done, failure) -> running = false); }
            catch (RuntimeException | LinkageError | AssertionError failure) { running = false; throw failure; }
        }
        var print = mode.equals("live") ? null : NativePrint.prepare(source, frozen, mode);
        running = true;
        try {
            // Typed filter recipes share ownership, asynchronous module replacement and
            // the verified print path. Freeze the chosen pattern before any document edit.
            return NativeSweep.execute(source, frozen, currentProject)
                    .thenCompose(owned -> print == null ? CompletableFuture.completedFuture(null)
                            : NativePrint.execute(print, owned, currentProject, progress))
                    .whenComplete((done, failure) -> running = false);
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            running = false;
            throw failure;
        }
    }
}
