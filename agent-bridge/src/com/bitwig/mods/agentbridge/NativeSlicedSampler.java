package com.bitwig.mods.agentbridge;

import bitwig.obf.Pb; // native note or audio clip
import bitwig.obf.PiT; // native track
import bitwig.obf.ZIS; // native clip render entry
import bitwig.obf.cS; // render context without an editor selection
import bitwig.obf.gco; // Arranger render source
import bitwig.obf.rll; // native render settings
import bitwig.obf.wRI; // native Slice to sliced Sampler render job
import bitwig.obf.wcS; // Launcher render source
import com.bitwig.flt.document.core.master.CmH;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Bitwig's quick single-clip bounce into a sliced Sampler. */
final class NativeSlicedSampler {
    private NativeSlicedSampler() {}

    static CompletableFuture<PiT> apply(CmH document, Pb clip, boolean launcher) {
        NativeClipRender.checkAvailable(document);
        ZIS source = launcher ? new wcS(clip, document.PqZ().yAy()) : new gco(clip, new cS(document));
        var job = new SamplerJob(document, clip, source);
        NativeClipRender.start(job, rll.Bqk()); // the native quick command's default render settings
        return job.result;
    }

    private static final class SamplerJob extends wRI {
        private final CmH document;
        private final CompletableFuture<PiT> result = new CompletableFuture<>();

        SamplerJob(CmH document, Pb clip, ZIS source) {
            super(document, source, clip.GN()); // insert into the source's parent group
            this.document = document;
        }

        @Override public void beI(boolean successful, String detail) {
            try {
                super.beI(successful, detail);
                if (successful) {
                    // Rendering finishes before Bitwig's background task constructs and inserts the Sampler.
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                    awaitSampler(deadline);
                } else {
                    throw new RequestError("slice_failed",
                            detail == null || detail.isBlank() ? "Bitwig did not render the Sampler source." : detail);
                }
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                result.completeExceptionally(failure);
            }
        }

        private void awaitSampler(long deadline) {
            CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS).execute(() -> {
                if (document.M_()) {
                    result.completeExceptionally(new RequestError("project_changed", "The slice source project closed."));
                    return;
                }
                if (System.nanoTime() >= deadline) {
                    result.completeExceptionally(new RequestError("slice_unconfirmed",
                            "Bitwig did not confirm the Sampler insertion. Re-read the project before retrying."));
                    return;
                }
                try {
                    document.waj().asyncExec(() -> readSampler(deadline));
                } catch (RuntimeException | LinkageError | AssertionError failure) {
                    result.completeExceptionally(failure);
                }
            });
        }

        private void readSampler(long deadline) {
            try {
                PiT destination = ((wRI) this).sCA; // the track created for this specific job
                var sampler = ((wRI) this).Anf; // the Sampler being loaded by the native background task
                if (destination != null && sampler != null && destination.YQe().IvP().contains(sampler)) {
                    result.complete(destination);
                } else {
                    awaitSampler(deadline);
                }
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                result.completeExceptionally(failure);
            }
        }
    }
}
