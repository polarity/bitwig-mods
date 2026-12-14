package com.bitwig.mods.recipelab;

import java.util.ArrayDeque;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** Deterministic fault injection into the same boundaries used by the native adapter. */
public final class RunRecoveryTest {
    private static int checks;
    private static final Executor REJECT = command -> { throw new RejectedExecutionException("queue closed"); };
    private static final class Queue implements Executor {
        final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
        public void execute(Runnable job) { jobs.add(job); }
        void next() { jobs.remove().run(); }
    }
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static Throwable failure(CompletableFuture<?> result) {
        try { result.join(); throw new AssertionError("Expected failure"); }
        catch (CompletionException | CancellationException expected) { return RunStatus.unwrap(expected); }
    }
    private static CompletableFuture<Void> stage(Queue document, Queue timer, String message) {
        var result = new CompletableFuture<Void>();
        RunRecovery.timeout(result, document, timer, () -> new IllegalStateException(message));
        return result;
    }

    public static void main(String[] args) {
        // A fired timer may not complete a stage until it reaches the document queue.
        for (String phase : new String[]{"preparing SVF", "waiting for recipe state; WAV retained"}) {
            var doc = new Queue(); var timer = new Queue();
            var result = stage(doc, timer, phase);
            timer.next();
            check(!result.isDone(), phase + " completed outside the document queue");
            doc.next();
            check(failure(result).getMessage().equals(phase), "timeout lost context");
            int[] edits = {0};
            doc.execute(() -> RunRecovery.ifPending(result, () -> { edits[0]++; result.complete(null); }));
            doc.next();
            check(edits[0] == 0 && result.isCompletedExceptionally(), "late callback edited after timeout");
        }

        var doc = new Queue(); var timer = new Queue();
        var success = stage(doc, timer, "too late");
        doc.execute(() -> RunRecovery.ifPending(success, () -> { timer.next(); success.complete(null); }));
        doc.next(); doc.next();
        check(success.isDone() && !success.isCompletedExceptionally(), "timer raced an active commit");
        var callbackError = new CompletableFuture<Void>();
        RunRecovery.ifPending(callbackError, () -> { throw new AssertionError("native validation"); });
        check(failure(callbackError) instanceof AssertionError, "callback failure stranded executor");

        var rejectedTimer = new CompletableFuture<Void>();
        RunRecovery.timeout(rejectedTimer, Runnable::run, REJECT, () -> new IllegalStateException("timeout"));
        check(failure(rejectedTimer) instanceof RejectedExecutionException, "timer rejection stranded executor");
        var rejectedDocument = new CompletableFuture<Void>();
        RunRecovery.timeout(rejectedDocument, REJECT, Runnable::run, () -> new IllegalStateException("timeout"));
        check(failure(rejectedDocument) instanceof RejectedExecutionException, "document rejection stranded executor");

        int[] cleanup = {0};
        var passed = RunRecovery.recover(CompletableFuture.completedFuture(null), Runnable::run, () -> cleanup[0]++, ignored -> {});
        passed.join();
        check(cleanup[0] == 0, "successful run invoked failure cleanup");
        var primary = new IllegalStateException("WAV retained at render.wav");
        var cleanupDoc = new Queue();
        var source = new CompletableFuture<Void>();
        var recovered = RunRecovery.recover(source, cleanupDoc, () -> cleanup[0]++, ignored -> {});
        source.completeExceptionally(new CompletionException(primary));
        check(!recovered.isDone() && cleanup[0] == 0, "executor released before document cleanup");
        cleanupDoc.next();
        check(failure(recovered) == primary && cleanup[0] == 1, "cleanup lost primary failure or ran twice");

        for (Throwable cleanupError : new Throwable[]{new IllegalStateException("busy"), new AssertionError("rollback"), new LinkageError("native ABI")}) {
            var cancelled = new CancellationException("native cancel");
            int[] logs = {0};
            var failed = RunRecovery.recover(CompletableFuture.failedFuture(new CompletionException(cancelled)), Runnable::run,
                    () -> { if (cleanupError instanceof Error error) throw error; throw (RuntimeException) cleanupError; }, error -> logs[0]++);
            check(failure(failed) == cancelled && logs[0] == 1, "cleanup failure stranded executor or lost original error");
            check(RunStatus.failure(failure(failed)).equals("Cancelled / cleanup failed; inspect Undo."), "cleanup warning hidden by wrapper");
            check(cancelled.getSuppressed()[0].getCause() == cleanupError, "cleanup diagnostics lost");
        }

        var ordinary = RunRecovery.recover(CompletableFuture.failedFuture(new CompletionException(primary)), Runnable::run,
                () -> { throw new IllegalStateException("cleanup refused"); }, ignored -> { throw new AssertionError("logger failed"); });
        check(failure(ordinary) == primary && primary.getSuppressed().length == 2, "logging failure stranded recovery");
        check(RunStatus.failure(failure(ordinary)).equals("Cleanup failed; inspect Undo. Stopped: WAV retained at render.wav"), "ordinary failure hides cleanup warning or WAV path");

        var denied = new CancellationException();
        var noQueue = RunRecovery.recover(CompletableFuture.failedFuture(denied), REJECT, () -> { throw new AssertionError("must not run"); }, ignored -> {});
        check(failure(noQueue) == denied && RunRecovery.cleanupFailed(denied), "rejected cleanup dispatch stranded executor");

        // Timeout enters the same recovery boundary as a native render failure.
        var timeoutDoc = new Queue(); var timeoutTimer = new Queue();
        var capture = stage(timeoutDoc, timeoutTimer, "WAV retained");
        int[] disabled = {0};
        var timeoutRecovered = RunRecovery.recover(capture, timeoutDoc, () -> disabled[0]++, ignored -> {});
        timeoutTimer.next(); timeoutDoc.next();
        check(!timeoutRecovered.isDone(), "state timeout released executor before cleanup");
        timeoutDoc.next();
        check(failure(timeoutRecovered).getMessage().equals("WAV retained") && disabled[0] == 1, "state timeout skipped cleanup");
        int[] placements = {0};
        RunRecovery.ifPending(capture, () -> placements[0]++);
        check(placements[0] == 0 && disabled[0] == 1, "late capture committed or repeated cleanup");
        // A report produced by an expired worker must not overwrite a newer run's panel.
        var reportQueue = new Queue();
        var expired = new CompletableFuture<Void>();
        var fresh = new CompletableFuture<Void>();
        String[] report = {"fresh report"};
        reportQueue.execute(() -> RunRecovery.ifPending(expired, () -> report[0] = "expired worker report"));
        expired.completeExceptionally(new java.util.concurrent.TimeoutException());
        reportQueue.next();
        check(report[0].equals("fresh report"), "late worker report overwrote the current panel");
        reportQueue.execute(() -> RunRecovery.ifPending(fresh, () -> report[0] = "current worker report"));
        reportQueue.next();
        check(report[0].equals("current worker report"), "expired run blocked a fresh report");
        System.out.println("RUN_RECOVERY_TEST_OK checks=" + checks);
    }
}
