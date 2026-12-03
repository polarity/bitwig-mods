package com.bitwig.mods.recipelab;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** Regression cases from native render cancellation and wrapped worker failures. */
public final class RunStatusTest {
    public static void main(String[] args) {
        check(new IllegalStateException("\r\n"), "Stopped / operation did not finish. Check Undo.");
        check(new IllegalStateException((String) null), "Stopped / operation did not finish. Check Undo.");
        check(new IllegalStateException("disk\nfull\u0000"), "Stopped: disk full");
        check(new CompletionException(new ExecutionException(new IllegalArgumentException("Source changed"))), "Stopped: Source changed");
        check(new CancellationException(), "Cancelled / originals kept; Filter+ disabled.");
        check(new CompletionException(new CancellationException("")), "Cancelled / originals kept; Filter+ disabled.");
        var cancellation = new CancellationException();
        var recovered = RunRecovery.recover(java.util.concurrent.CompletableFuture.failedFuture(cancellation),
                Runnable::run, () -> { throw new IllegalStateException("Cleanup refused"); }, ignored -> {});
        try { recovered.join(); } catch (CompletionException expected) { /* Check the same primary failure below. */ }
        check(new CompletionException(cancellation), "Cancelled / cleanup failed; inspect Undo.");
        check(new IllegalStateException("WAV retained at render.wav", new java.io.IOException("Bad header")), "Stopped: WAV retained at render.wav");
        if (!RunStatus.failure(new CompletionException(new CancellationException()), true)
                .equals("Cancelled / originals kept; WAVs retained.")) throw new AssertionError("Recut cancellation status");
        if (!RunStatus.failure(new CompletionException(cancellation), true)
                .equals("Cancelled / cleanup failed; inspect Undo.")) throw new AssertionError("Recut cleanup warning");
        if (!RunStatus.failure(new CompletionException(new CancellationException()), false, true)
                .equals("Cancelled / originals kept; Recipe FX disabled.")) throw new AssertionError("FX cancellation status");
        if (!RunStatus.failure(new CompletionException(cancellation), false, true)
                .equals("Cancelled / cleanup failed; inspect Undo.")) throw new AssertionError("FX cleanup warning");
        System.out.println("RUN_STATUS_TEST_OK checks=12");
    }
    private static void check(Throwable failure, String expected) {
        if (!RunStatus.failure(failure).equals(expected)) throw new AssertionError(RunStatus.failure(failure));
    }
}
