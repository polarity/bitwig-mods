package com.bitwig.mods.recipelab;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Async boundaries shared by native preparation, state capture and failure cleanup. */
final class RunRecovery {
    private RunRecovery() {}

    static void timeout(CompletableFuture<?> result, Executor document, Executor timer,
                        Supplier<? extends Throwable> failure) {
        try {
            timer.execute(() -> {
                try { document.execute(() -> {
                    if (!result.isDone()) result.completeExceptionally(failure.get());
                }); }
                catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); }
            });
        } catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); }
    }

    // Both this callback and the timeout run on the same document queue.
    static void ifPending(CompletableFuture<?> result, Runnable callback) {
        if (result.isDone()) return;
        try { callback.run(); }
        catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); }
    }

    static CompletableFuture<Void> recover(CompletableFuture<Void> result, Executor document,
                                           Runnable cleanup, Consumer<Throwable> report) {
        return result.handle((done, error) -> {
            if (error == null) return CompletableFuture.<Void>completedFuture(null);
            Throwable primary = RunStatus.unwrap(error);
            var stopped = new CompletableFuture<Void>();
            Runnable recover = () -> {
                try { cleanup.run(); }
                catch (RuntimeException | LinkageError | AssertionError failure) { cleanupFailed(primary, failure, report); }
                finally { stopped.completeExceptionally(primary); }
            };
            try { document.execute(recover); }
            catch (RuntimeException | LinkageError | AssertionError failure) {
                cleanupFailed(primary, failure, report);
                stopped.completeExceptionally(primary);
            }
            return stopped;
        }).thenCompose(future -> future);
    }

    private static void cleanupFailed(Throwable primary, Throwable failure, Consumer<Throwable> report) {
        primary.addSuppressed(new CleanupFailure(failure));
        try { report.accept(failure); }
        catch (RuntimeException | LinkageError | AssertionError logging) { primary.addSuppressed(logging); }
    }

    static boolean cleanupFailed(Throwable primary) {
        for (Throwable failure : primary.getSuppressed()) if (failure instanceof CleanupFailure) return true;
        return false;
    }

    private static final class CleanupFailure extends IllegalStateException {
        CleanupFailure(Throwable cause) { super("Recipe cleanup failed; inspect native Undo.", cause); }
    }
}
