package com.bitwig.mods.agentbridge;

import bitwig.obf.DyF; // audio clip
import bitwig.obf.EY; // Slice Raw strategy
import bitwig.obf.Edh; // builder for the device and trigger clips
import bitwig.obf.H33; // Launcher slice source
import bitwig.obf.NAh; // native slice settings
import bitwig.obf.OiP; // Bounce and Slice render job
import bitwig.obf.Pb; // note or audio clip
import bitwig.obf.PiT; // native track
import bitwig.obf.UC3; // Bounce and Slice strategy
import bitwig.obf.cD; // source mode
import bitwig.obf.cE; // slice point mode
import bitwig.obf.exT; // Arranger slice source
import bitwig.obf.ixG; // slice used by the instrument builder
import bitwig.obf.lpk; // source of playable slices
import bitwig.obf.mYP; // new Drum Machine track
import bitwig.obf.nfY; // new Sampler track with multisample zones
import com.bitwig.flt.document.core.master.CmH;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Runs Bitwig's slice-to-instrument workflows with explicit settings and sources. */
final class NativeInstrumentSlice {
    private NativeInstrumentSlice() {}

    static CompletableFuture<PiT> apply(CmH document, List<Pb> clips, boolean launcher, String target,
                                        String sourceMode, String mode, int limit, String tap) {
        boolean bounce = switch (sourceMode) {
            case "raw" -> false;
            case "bounce" -> true;
            default -> throw Arguments.invalid("source_mode must be raw or bounce.");
        };
        cE subdivision = switch (mode) {
            case "beat_markers" -> cE.beI;
            case "onsets" -> cE.Gef;
            case "audio_events" -> cE.sCA;
            case "bars" -> cE.MgQ;
            case "half" -> cE.BBg;
            case "quarter" -> cE.unz;
            case "eighth" -> cE.Anf;
            case "sixteenth" -> cE.byf;
            case "thirty_second" -> cE.Bqk;
            default -> throw Arguments.invalid("Choose a musical grid, beat_markers, onsets or audio_events for mode.");
        };
        if (!bounce && clips.stream().anyMatch(clip -> !(clip instanceof DyF))) {
            throw Arguments.invalid("Slice Raw requires audio clips. Choose source_mode bounce for note clips.");
        }
        NativeClipRender.checkIdle(document);
        var sources = clips.stream().map(clip -> launcher ? (lpk) new H33(clip) : new exT(clip)).toList();
        var result = new CompletableFuture<PiT>();
        Edh builder = switch (target) {
            case "drum_machine" -> new mYP(document.svk()) {
                @Override public void BBg() {
                    super.BBg();
                    finish(document, result, MgQ());
                }
            };
            case "multisample" -> new nfY(document.svk()) {
                @Override public void BBg() {
                    super.BBg();
                    finish(document, result, MgQ());
                }
            };
            default -> throw Arguments.invalid("target must be drum_machine or multisample.");
        };

        if (bounce) {
            var render = NativeClipRender.settings(document, tap);
            var settings = NAh.byf();
            settings.beI(cD.beI);
            settings.beI(subdivision);
            settings.beI(render);
            if (sources.stream().noneMatch(source -> !UC3.beI(subdivision, 1.0).beI(source).isEmpty())) {
                throw noSlices();
            }
            var job = new OiP(document, sources, subdivision, builder, limit, settings, 1.0) {
                @Override public void beI(boolean successful, String detail) {
                    try {
                        super.beI(successful, detail);
                        if (!successful) result.completeExceptionally(new RequestError("slice_failed",
                                detail == null || detail.isBlank() ? "Bitwig did not render the slice sources." : detail));
                    } catch (RuntimeException | LinkageError | AssertionError failure) {
                        result.completeExceptionally(failure);
                    }
                }
            };
            NativeClipRender.start(job, render);
        } else {
            var slices = new ArrayList<ixG>();
            for (lpk source : sources) {
                for (Object slice : EY.beI(subdivision, 1.0).beI(source)) slices.add((ixG) slice);
            }
            if (slices.isEmpty()) throw noSlices();
            builder.beI(slices, limit);
        }
        return result;
    }

    private static void finish(CmH document, CompletableFuture<PiT> result, PiT target) {
        document.waj().asyncExec(() -> {
            if (target == null) result.completeExceptionally(noSlices());
            else result.complete(target);
        });
    }

    private static RequestError noSlices() {
        return new RequestError("no_slices", "Bitwig found no playable slices with these sources and settings.");
    }
}
