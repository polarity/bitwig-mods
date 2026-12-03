package com.bitwig.mods.recipelab;

import bitwig.obf.PiT;
import bitwig.obf.Kgl;
import bitwig.obf.OaR;
import bitwig.obf.eIn;
import bitwig.obf.fmW;
import bitwig.obf.gZu;
import bitwig.obf.lKW;
import bitwig.obf.rll;
import bitwig.obf.spx;
import bitwig.obf.vT;
import bitwig.obf.yvd;
import bml.api.Bml;
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.extension.api.project.timeline.AudioNote;
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.timeline.InstrumentNote;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.ramona.core.m1k;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** No source edits until one atomic commit; In Place captures pre-FX to retain track processing once. */
final class NativeRecut {
    private static final Bml.Mod MOD = Bml.mod("recipe-lab");
    static CompletableFuture<Void> execute(NativeSelection.Source source, RecipePlan plan, String mode,
                                         BooleanSupplier current, Consumer<String> progress) {
        return new Run(source, plan, mode, current, progress).start();
    }
    private static final class Run {
        final NativePrint.Prepared p;
        final BooleanSupplier current;
        final Consumer<String> progress;
        final CompletableFuture<Void> result = new CompletableFuture<>();
        final Object history, parent;
        final double bpm;
        Path input, output;
        Run(NativeSelection.Source source, RecipePlan plan, String mode, BooleanSupplier current, Consumer<String> progress) {
            this.current = current; this.progress = progress;
            if (NativeSweep.insertion(source.track()) != 0) throw new IllegalArgumentException("Drum Recut currently requires an audio track without an instrument.");
            boolean audio = false;
            for (Object event : new ApiTrack(source.track()).clipTimeline().getEvents())
                if (event instanceof Clip clip && clip.getTime() < plan.end() && clip.getTime() + clip.getDuration() > plan.start()) {
                    for (Object note : clip.getContent().getEventTimeline().getEvents()) {
                        if (note instanceof InstrumentNote) throw new IllegalArgumentException("Drum Recut requires audio clips.");
                        audio |= note instanceof AudioNote;
                    }
                }
            if (!audio) throw new IllegalArgumentException("Select audio clips or a range containing audio.");
            p = NativePrint.prepare(source, plan, mode);
            if (p.seconds() > 60) throw new IllegalArgumentException("Drum Recut supports selections up to 60 seconds.");
            var api = new ApiProject(source.project());
            try {
                bpm = api.getTransport().getTempo().getValue(Unit.BPM);
                Object tempo = ((ApiObject) api.getTransport().getTempo()).getTarget();
                for (Object value : m1k.beI(source.project(), eIn.class, null).toList()) if (value instanceof eIn lane
                        && lane.qGB().neH() == tempo && !lane.tWW().beI().isEmpty())
                    throw new IllegalArgumentException("Drum Recut currently requires constant project tempo.");
            } finally { api.dispose(); }
            parent = source.track().QJW(); history = source.project().Wtv().Hqm().wGt();
        }
        CompletableFuture<Void> start() {
            worker(() -> {
                try {
                    var root = Files.createDirectories(MOD.resource("renders")); String id = "recut-" + UUID.randomUUID();
                    input = root.resolve(id + "-source.wav"); output = root.resolve(id + "-recut.wav"); return input;
                } catch (Exception e) { throw new IllegalStateException("Could not create recut paths.", e); }
            }, ignored -> render());
            return result;
        }
        void verify() {
            var source = p.source(); var doc = source.project();
            if (!current.getAsBoolean() || doc.M_() || source.track().QJW() != parent
                    || !source.track().QJW().xDy().contains(source.track()) || doc.Wtv().Hqm().wGt() != history
                    || !NativeSource.stamps(source, p.plan()).equals(p.clips()) || !NativeSource.devices(source.track()).equals(p.devices()))
                throw new IllegalStateException("Project or source changed; recut WAV retained and no placement committed.");
            if (Math.abs(doc.jPe().BBg(p.plan().end()) - doc.jPe().BBg(p.plan().start()) - p.seconds()) > 1e-7)
                throw new IllegalStateException("Tempo mapping changed; no recut committed.");
            if (p.mode().equals("new_track")) NativePrint.rejectSourceConsumers(source);
        }
        void render() {
            verify(); var doc = p.source().project();
            if (doc.QfO() != null || doc.RiZ() != null || !doc.U3g()) throw new IllegalStateException("Finish the current render first.");
            vT point = p.mode().equals("in_place") ? vT.beI : vT.sCA;
            var tap = rll.beI(point).beI(p.source().track());
            progress.accept(p.mode().equals("in_place") ? "Capturing pre-FX audio / retained track FX run once..." : "Capturing post-fader audio / source kept until commit...");
            var job = new lKW(doc, List.of(), new String[0], true, p.plan().start(), p.plan().end()) {
                volatile boolean cancelled;
                { String path = input.toString(); beI(new fmW(p.source().track(), p.plan().start(), p.plan().end(), doc.PqZ().DYQ(), path.substring(0, path.length()-4), true) {
                    @Override public Kgl Gef(rll options) { return Kgl.beI(tap, 0, input.toFile(), 0); }
                }); }
                @Override public OaR Gef() { return OaR.sCA; }
                @Override public String beI() { return "Recipe Lab: Drum Recut"; }
                @Override public void iMb() { cancelled = true; super.iMb(); }
                @Override public void beI(boolean success, String detail) {
                    try {
                        super.beI(success, detail);
                        if (cancelled) throw new CancellationException("Drum Recut capture cancelled.");
                        if (!success) throw new IllegalStateException(detail == null ? "Recut capture failed." : detail);
                        dispatch(() -> RunRecovery.ifPending(result, () -> {
                            verify(); progress.accept("Checking WAV / reordering grid slices with boundary fades...");
                            worker(() -> {
                                try { return RecutAudio.render(input, output, p.plan(), bpm); }
                                catch (Exception e) { throw new IllegalStateException("Recut WAV processing failed; files retained at " + input, e); }
                            }, checked -> commit());
                        }));
                    } catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); }
                }
            };
            var settings = rll.beI(point); settings.kwH().JTf(true); settings.kwH().beI(yvd.sCA); settings.kwH().beI(48000); job.Gef(settings);
        }
        void commit() {
            verify(); progress.accept("WAV verified / committing recut audio...");
            NativeSweep.transaction(p.source(), "Recipe Lab: Drum Recut " + p.mode(), api -> {
                ApiTrack target;
                if (p.mode().equals("in_place")) {
                    for (var clip : NativePrint.inside(p)) p.source().track().ZNA().DYQ().beI((gZu) clip, true);
                    target = new ApiTrack(p.source().track());
                } else {
                    var group = NativePrint.parent(api.getTrackGroup(), p.source().track());
                    if (group == null) throw new IllegalStateException("Source parent changed.");
                    target = (ApiTrack) api.getFactory().createAudioTrack(); target.setTitle(p.source().label() + " / Drum Recut"); group.addMainTrack(target);
                    var model = (PiT) ((ApiObject) target).getTarget();
                    if (p.destination() instanceof spx route) route.beI(model.kWU()); else model.kWU().scr();
                }
                NativeReverse.addAudio(api, target, output, p.plan().start(), p.plan().end() - p.plan().start(), "Drum Recut / " + p.plan().patternId());
                if (p.mode().equals("new_track")) for (var inside : NativePrint.inside(p))
                    for (Object event : new ApiTrack(p.source().track()).clipTimeline().getEvents())
                        if (event instanceof Clip clip && ((ApiObject) clip).getTarget() == inside) clip.setIsMuted(true);
                return null;
            });
            result.complete(null);
        }
        void dispatch(Runnable task) {
            try { p.source().project().waj().asyncExec(task); }
            catch (RuntimeException | LinkageError | AssertionError e) { result.completeExceptionally(e); }
        }
        <T> void worker(Supplier<T> task, Consumer<T> next) {
            CompletableFuture.supplyAsync(task).orTimeout(30, TimeUnit.SECONDS).whenComplete((value, error) ->
                    dispatch(() -> RunRecovery.ifPending(result, () -> {
                        if (error != null) {
                            result.completeExceptionally(RunStatus.unwrap(error) instanceof java.util.concurrent.TimeoutException
                                    ? new IllegalStateException("Drum Recut worker timed out / originals kept; WAVs retained.", error) : error);
                            return;
                        }
                        verify(); next.accept(value);
                    })));
        }
    }
}
