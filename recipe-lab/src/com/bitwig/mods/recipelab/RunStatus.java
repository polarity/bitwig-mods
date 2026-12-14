package com.bitwig.mods.recipelab;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** Keep native blank/control-character failures out of the one-line status footer. */
final class RunStatus {
    static Throwable unwrap(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof ExecutionException)
                && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }

    static String failure(Throwable failure) {
        return failure(failure, false);
    }

    static String failure(Throwable failure, boolean recut) {
        return failure(failure, recut, false);
    }

    static String failure(Throwable failure, boolean recut, boolean fx) {
        var cause = unwrap(failure);
        if (cause instanceof CancellationException)
            return !RunRecovery.cleanupFailed(cause)
                    ? recut ? "Cancelled / originals kept; WAVs retained." : fx ? "Cancelled / originals kept; Recipe FX disabled." : "Cancelled / originals kept; Filter+ disabled."
                    : "Cancelled / cleanup failed; inspect Undo.";
        String message = cause.getMessage();
        if (message != null) message = message.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").strip();
        String status = message == null || message.isBlank()
                ? "Stopped / operation did not finish. Check Undo."
                : "Stopped: " + message;
        return RunRecovery.cleanupFailed(cause) ? "Cleanup failed; inspect Undo. " + status : status;
    }
}
