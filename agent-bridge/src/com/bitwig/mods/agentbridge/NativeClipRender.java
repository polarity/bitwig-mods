package com.bitwig.mods.agentbridge;

import bitwig.obf.Arq; // common native bounce job
import bitwig.obf.EmB; // native Arranger bounce job
import bitwig.obf.Eoh; // Arranger selection context
import bitwig.obf.Guh; // native range copy options
import bitwig.obf.Pb; // native note or audio clip
import bitwig.obf.PiT; // native track
import bitwig.obf.aIM; // native bounce to new tracks
import bitwig.obf.gco; // Arranger clip render entry
import bitwig.obf.gZu; // timeline event
import bitwig.obf.rll; // render options
import bitwig.obf.v3r; // Arranger lane
import bitwig.obf.vT; // render tap
import bitwig.obf.wcS; // Launcher clip render entry
import bitwig.obf.zoK; // native Launcher bounce job
import com.bitwig.flt.document.core.master.CmH;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/** Native clip bounce and Arranger consolidate operations. */
final class NativeClipRender {
    private NativeClipRender() {}

    static void checkConsolidate(v3r lane, List<Pb> selected, double start, double end) {
        for (Object item : lane.beI()) {
            if (item instanceof Pb clip && clip.ie() < end && clip.oiY() > start && !selected.contains(clip)) {
                throw new RequestError("clip_overlap", "Consolidate would include an unselected clip. Include it or choose a narrower span.");
            }
        }
    }

    static Pb consolidate(CmH document, v3r lane, double start, double end) {
        // Use the same lane operations as Bitwig's Consolidate command, inside the bridge's undo transaction.
        var combined = lane.beI(start, end, new Guh(false, false, false, false, false, false));
        if (!(combined instanceof Pb clip)) {
            throw new RequestError("consolidate_failed", "Bitwig did not create a consolidated clip.");
        }
        clip.scr(start);
        lane.Gef(start, end, document.PqZ().DYQ());
        lane.MgQ((gZu) clip);
        return clip;
    }

    static CompletableFuture<Object> bounce(CmH document, List<Pb> selected, String tap, boolean launcher,
                                            Supplier<Object> readback) {
        var settings = settings(document, tap);
        var result = new CompletableFuture<Object>();
        if (launcher) {
            var job = new zoK(document, selected);
            start(job, settings);
            // The final native Launcher job signals this latch after replacement and undo are settled.
            var finished = job.tWW();
            Thread.startVirtualThread(() -> {
                try {
                    while (!finished.await(1, TimeUnit.SECONDS)) {
                        if (document.M_()) throw closedProject();
                    }
                    readResult(document, result, readback);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    result.completeExceptionally(new RequestError("bounce_interrupted", "Waiting for Bitwig's bounce was interrupted."));
                } catch (RuntimeException | LinkageError | AssertionError failure) {
                    result.completeExceptionally(failure);
                }
            });
        } else {
            var context = document.PqZ().DYQ();
            if (context == null || context.XUO() == null) {
                throw new RequestError("bounce_unavailable", "Bitwig has no Arranger edit context for this project.");
            }
            var job = new BounceJob(document, selected, context.XUO(), result, readback);
            start(job, settings);
        }
        return result;
    }

    static CompletableFuture<Object> bounceToNewTracks(CmH document, List<Pb> selected, String tap, boolean launcher,
                                                       Function<Map<Pb, PiT>, Object> readback) {
        var settings = settings(document, tap);
        var result = new CompletableFuture<Object>();
        var job = new NewTrackBounceJob(document, selected, launcher, result, readback);
        start(job, settings);
        return result;
    }

    static rll settings(CmH document, String tap) {
        var point = switch (tap) {
            case "pre_fx" -> vT.beI;
            case "pre_fader" -> vT.Gef;
            case "post_fader" -> vT.sCA;
            default -> throw Arguments.invalid("bounce_point must be pre_fx, pre_fader or post_fader.");
        };
        checkAvailable(document);
        return rll.beI(point);
    }

    static void checkAvailable(CmH document) {
        checkIdle(document);
        var reason = document.RiZ();
        if (reason != null) throw new RequestError("bounce_unavailable", reason);
        if (!document.U3g()) throw new RequestError("bounce_unavailable", "Audio rendering is unavailable in this Bitwig session.");
    }

    static void checkIdle(CmH document) {
        if (document.QfO() != null || document.Wtv().Hqm().Gef()) {
            throw new RequestError("bitwig_busy", "Finish the current Bitwig edit or render first.");
        }
    }

    static void start(Arq job, rll settings) {
        try {
            job.Gef(settings);
        } catch (Exception failure) {
            throw new RequestError("bounce_failed", "Bitwig could not start the bounce. " + failure.getMessage());
        }
    }

    private static void readResult(CmH document, CompletableFuture<Object> result, Supplier<Object> readback) {
        if (document.M_()) throw closedProject();
        document.waj().asyncExec(() -> {
            try {
                result.complete(readback.get());
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                result.completeExceptionally(failure);
            }
        });
    }

    private static RequestError closedProject() {
        return new RequestError("project_changed", "The project closed while Bitwig was bouncing clips.");
    }

    private static void finish(CmH document, CompletableFuture<Object> result, boolean successful, String detail,
                               Supplier<Object> readback) {
        if (!successful) {
            throw new RequestError("bounce_failed",
                    detail == null || detail.isBlank() ? "Bitwig did not complete the bounce." : detail);
        }
        readResult(document, result, readback);
    }

    private static final class BounceJob extends EmB {
        private final CmH document;
        private final CompletableFuture<Object> result;
        private final Supplier<Object> readback;

        BounceJob(CmH document, List<Pb> selected, Eoh context, CompletableFuture<Object> result,
                  Supplier<Object> readback) {
            super(selected, context);
            this.document = document;
            this.result = result;
            this.readback = readback;
        }

        @Override public void beI(boolean successful, String detail) {
            try {
                super.beI(successful, detail);
                finish(document, result, successful, detail, readback);
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                result.completeExceptionally(failure);
            }
        }
    }

    private static final class NewTrackBounceJob extends aIM {
        private final Map<Pb, PiT> destinations = new IdentityHashMap<>();
        private final CmH document;
        private final CompletableFuture<Object> result;
        private final Function<Map<Pb, PiT>, Object> readback;

        NewTrackBounceJob(CmH document, List<Pb> selected, boolean launcher, CompletableFuture<Object> result,
                          Function<Map<Pb, PiT>, Object> readback) {
            super(document);
            this.document = document;
            this.result = result;
            this.readback = readback;
            for (Pb source : selected) {
                if (launcher) beI(new wcS(source, document.PqZ().yAy()) {
                    @Override public void beI(PiT target) {
                        super.beI(target);
                        destinations.put(source, target);
                    }
                });
                else beI(new gco(source, document.PqZ().DYQ()) {
                    @Override public void beI(PiT target) {
                        super.beI(target);
                        destinations.put(source, target);
                    }
                });
            }
        }

        @Override public void beI(boolean successful, String detail) {
            try {
                super.beI(successful, detail);
                finish(document, result, successful, detail, () -> readback.apply(destinations));
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                result.completeExceptionally(failure);
            }
        }
    }
}
