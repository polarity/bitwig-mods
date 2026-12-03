package com.bitwig.mods.recipelab;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Recipe Lab's own file and analysis workers. Never block the JVM-wide common pool, which
 * Bitwig and other mods share. A future that fails (for example through orTimeout) or is
 * cancelled interrupts its still-running task, so expired work stops instead of continuing
 * in the background.
 */
final class RecipeWorkers {
    private static final AtomicInteger THREADS = new AtomicInteger();
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> {
                var thread = new Thread(task, "recipe-lab-worker-" + THREADS.incrementAndGet());
                thread.setDaemon(true);
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });
    static { POOL.allowCoreThreadTimeOut(true); }

    private RecipeWorkers() {}

    /** Like CompletableFuture.supplyAsync, on Recipe Lab's bounded pool. */
    static <T> CompletableFuture<T> supply(Supplier<T> task) {
        var result = new CompletableFuture<T>();
        Future<?> work;
        try {
            work = POOL.submit(() -> {
                if (result.isDone()) return;
                try { result.complete(task.get()); }
                catch (Throwable failure) {
                    result.completeExceptionally(failure instanceof CompletionException ? failure : new CompletionException(failure));
                }
            });
        } catch (RejectedExecutionException failure) {
            result.completeExceptionally(new CompletionException(failure));
            return result;
        }
        result.whenComplete((value, failure) -> { if (failure != null) work.cancel(true); });
        return result;
    }

    /** Long-blocking work such as a modal chooser gets its own thread, never a pool worker. */
    static <T> CompletableFuture<T> dedicated(String name, Supplier<T> task) {
        var result = new CompletableFuture<T>();
        try {
            Thread.ofPlatform().daemon(true).name(name).start(() -> {
                try { result.complete(task.get()); }
                catch (Throwable failure) {
                    result.completeExceptionally(failure instanceof CompletionException ? failure : new CompletionException(failure));
                }
            });
        } catch (RuntimeException | OutOfMemoryError failure) { result.completeExceptionally(new CompletionException(failure)); }
        return result;
    }

    /** Cooperative stop point for loops that read through RandomAccessFile, which ignores interrupts. */
    static void checkInterrupted() throws java.io.InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("Recipe Lab worker stopped.");
    }
}
