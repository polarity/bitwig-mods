package com.bitwig.mods.recipelab;

import bitwig.obf.PiT;
import bitwig.obf.SMn;
import bitwig.obf.Kgl;
import bitwig.obf.OaR;
import bitwig.obf.eIn;
import bitwig.obf.fmW;
import bitwig.obf.lKW;
import bitwig.obf.rll;
import bitwig.obf.spx;
import bitwig.obf.vT;
import bitwig.obf.wtA;
import bitwig.obf.yvd;
import bml.api.Bml;
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.extension.api.project.timeline.WarpMode;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.core.master.GJy;
import com.bitwig.flt.document.core.master.oIf;
import com.bitwig.flt.document.core.master.device.utt;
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

/** Two native renders isolate later source events; only verified derived media reaches the final track. */
final class NativeReverse {
    private static final Bml.Mod MOD = Bml.mod("recipe-lab");
    private static final UUID REVERB = UUID.fromString("5a1cb339-1c4a-4cc7-9cae-bd7a2058153d");
    static CompletableFuture<Void> execute(NativeSelection.Source source, RecipePlan plan, BooleanSupplier current,
                                           Consumer<String> progress, Consumer<String> report) {
        return new Run(source, plan, current, progress, report).start();
    }
    private static final class Run {
        final NativeSelection.Source source;
        final RecipePlan plan;
        final BooleanSupplier current;
        final Consumer<String> progress, report;
        final CompletableFuture<Void> result = new CompletableFuture<>();
        final String token = "Recipe Lab / Reverse work / " + UUID.randomUUID();
        final List<String> clips;
        final List<com.bitwig.flt.document.core.master.device.sgH> devices;
        final GJy parent;
        final Object destination;
        final double bpm, seconds, anchorSeconds;
        Object history;
        Path base, wet, reversed;
        PiT work;
        utt reverb;
        Run(NativeSelection.Source source, RecipePlan plan, BooleanSupplier current, Consumer<String> progress, Consumer<String> report) {
            this.source = source; this.plan = plan; this.current = current; this.progress = progress; this.report = report;
            var doc = source.project();
            if (doc.QfO() != null || doc.Wtv().Hqm().Gef() || doc.RiZ() != null || !doc.U3g())
                throw new IllegalStateException("Finish the current edit or render first.");
            var api = new ApiProject(doc);
            try {
                bpm = api.getTransport().getTempo().getValue(Unit.BPM);
                Object tempo = ((ApiObject) api.getTransport().getTempo()).getTarget();
                // RAW media placement in this first adapter is verified for constant tempo only.
                for (Object value : m1k.beI(doc, eIn.class, null).toList()) if (value instanceof eIn lane
                        && lane.qGB().neH() == tempo && !lane.tWW().beI().isEmpty())
                    throw new IllegalArgumentException("Reverse Reverb currently requires constant project tempo.");
            } finally { api.dispose(); }
            seconds = doc.jPe().BBg(plan.end()) - doc.jPe().BBg(plan.start());
            anchorSeconds = doc.jPe().BBg(plan.start());
            if (!Double.isFinite(seconds) || seconds <= 0 || seconds > 60)
                throw new IllegalArgumentException("Reverse Reverb supports selections up to 60 seconds.");
            if (anchorSeconds < seconds + plan.recipe().tail().marginMs() / 1000)
                throw new IllegalArgumentException("Not enough room before beat zero for this lead-in. Choose a later source entrance.");
            parent = source.track().QJW();
            Object route = source.track().kWU().mEL();
            if (route instanceof wtA ref) route = ref.fp_();
            if (route != null && !(route instanceof spx)) throw new IllegalArgumentException("Unsupported source output routing.");
            destination = route;
            clips = NativeSource.stamps(source, plan); devices = List.copyOf(NativeSource.devices(source.track()));
            history = doc.Wtv().Hqm().wGt();
        }
        CompletableFuture<Void> start() {
            worker(() -> {
                try {
                    Path root = Files.createDirectories(MOD.resource("renders")); String id = "reverse-" + UUID.randomUUID();
                    base = root.resolve(id + "-source.wav"); wet = root.resolve(id + "-wet.wav"); reversed = root.resolve(id + "-reversed.wav");
                    return base;
                } catch (Exception e) { throw new IllegalStateException("Could not create working WAV paths.", e); }
            }, ignored -> {
                verify(); progress.accept("Capturing the selected post-fader sound / source kept...");
                render(source.track(), rll.beI(vT.sCA).beI(source.track()), plan.start(), plan.end(), base,
                        () -> worker(() -> checked(base, seconds), check -> prepareWet()));
            });
            return RunRecovery.recover(result, this::dispatch, this::disableWork,
                    error -> MOD.log("Reverse Reverb cleanup failed; inspect Undo", error));
        }
        void verify() {
            var doc = source.project();
            if (!current.getAsBoolean() || doc.M_() || source.track().QJW() != parent || !parent.xDy().contains(source.track()))
                throw new IllegalStateException("Source project or group changed; working WAVs retained.");
            if (doc.Wtv().Hqm().wGt() != history || !NativeSource.stamps(source, plan).equals(clips)
                    || !NativeSource.devices(source.track()).equals(devices))
                throw new IllegalStateException("Project changed during Reverse Reverb; no placement committed.");
            if (Math.abs(doc.jPe().BBg(plan.end()) - doc.jPe().BBg(plan.start()) - seconds) > 1e-7
                    || Math.abs(doc.jPe().BBg(plan.start()) - anchorSeconds) > 1e-7)
                throw new IllegalStateException("Tempo mapping changed; no placement committed.");
        }
        void prepareWet() {
            verify();
            NativeSweep.transaction(source, "Recipe Lab: Prepare isolated reverb", api -> {
                var track = api.getFactory().createAudioTrack(); track.setTitle(token);
                api.getTrackGroup().addMainTrack(track); work = (PiT) ((ApiObject) track).getTarget();
                track.mixer().getMute().setValue(true); // Explicit device-output render bypasses the mixer.
                addAudio(api, new ApiTrack(work), base, 0, seconds * bpm / 60, "Isolated selected source");
                var device = api.getFactory().createNativeDevice(REVERB);
                if (device == null || !(((ApiObject) device).getTarget() instanceof utt model)) throw new IllegalStateException("Stock Reverb unavailable.");
                device.setDisplayName(token); device.getEnabled().setValue(true);
                device.getDoubleParameter("MIX").setValue(100, Unit.PERCENT);
                if (Math.abs(device.getDoubleParameter("MIX").getValue(Unit.PERCENT) - 100) > 1e-6)
                    throw new IllegalStateException("Could not confirm 100% wet Reverb.");
                track.deviceChain().addDevice(device); reverb = model;
                return null;
            });
            history = source.project().Wtv().Hqm().wGt();
            progress.accept("Rendering isolated 100% wet Reverb plus bounded tail...");
            double horizon = seconds + plan.recipe().tail().maxTailSeconds();
            render(work, reverb.qes(), 0, horizon * bpm / 60, wet, () -> {
                verify(); progress.accept("WAV check / scanning full tail for RMS, peak and late reflections...");
                worker(() -> {
                    try {
                        var analysis = ReverseAudio.analyze(wet, horizon, seconds, plan.recipe().tail());
                        Files.writeString(wet.resolveSibling(wet.getFileName() + ".report.txt"), analysis.text()); publish(analysis.text());
                        if (result.isDone()) throw new CancellationException("Reverse Reverb analysis completed after the run stopped.");
                        if (!analysis.resolved()) throw new IllegalStateException(analysis.status().equals("silent")
                                ? "Wet render is silent. No placement; open the tail report."
                                : "Maximum tail length reached. No placement; open the tail report.");
                        if (analysis.keptFrames() / (double) analysis.rate() > anchorSeconds)
                            throw new IllegalStateException("Lead-in reaches before beat zero. No placement; open the tail report.");
                        var prepared = ReverseAudio.reverse(analysis, reversed);
                        Files.writeString(wet.resolveSibling(wet.getFileName() + ".report.txt"), prepared.text()); publish(prepared.text()); return prepared;
                    } catch (java.io.IOException error) { throw new IllegalStateException("Wet WAV processing failed; files retained at " + wet, error); }
                }, this::captureAndCommit);
            });
        }
        void captureAndCommit(ReverseAudio.Report checked) {
            verify(); progress.accept("Reversed WAV verified / capturing temporary state for Undo...");
            RunRecovery.timeout(result, this::dispatch, CompletableFuture.delayedExecutor(30, TimeUnit.SECONDS),
                    () -> new IllegalStateException("Timed out capturing reverb state. WAVs retained."));
            oIf.beI(reverb, () -> dispatch(() -> RunRecovery.ifPending(result, () -> {
                verify();
                NativeSweep.transaction(source, "Recipe Lab: Place Reverse Reverb", api -> {
                    var target = api.getFactory().createAudioTrack(); target.setTitle(source.label() + " / Reverse Reverb");
                    new com.bitwig.flt.document.api.document.ApiTrackGroup(parent).addMainTrack(target);
                    PiT model = (PiT) ((ApiObject) target).getTarget();
                    if (destination instanceof spx route) route.beI(model.kWU()); else model.kWU().scr();
                    double length = checked.keptFrames() / (double) checked.rate() * bpm / 60;
                    addAudio(api, new ApiTrack(model), reversed, plan.start() - length, length, "Reverse Reverb");
                    if (work == null || !work.QJW().xDy().contains(work) || !work.aH_().equals(token))
                        throw new IllegalStateException("Isolated working track ownership changed.");
                    // Same paired main-track removals as qxz's native deletion callback:
                    // ordering list first, then persistent main-track ownership (not FX/group lists).
                    if (!work.qGB()) throw new IllegalStateException("Working track is no longer a main track.");
                    var owner = work.QJW();
                    owner.Gef((com.bitwig.flt.document.core.master.sJU) work);
                    owner.Gef((com.bitwig.flt.document.core.master.sJU) work, true);
                    if (api.getTrackGroup().mainTracks().stream().anyMatch(x -> x instanceof ApiObject o && o.getTarget() == work))
                        throw new IllegalStateException("Temporary reverb track cleanup was refused.");
                    return null;
                });
                result.complete(null);
            })), error -> result.completeExceptionally(new IllegalStateException("Could not capture temporary reverb state.", error)));
        }
        void render(PiT track, SMn tap, double start, double end, Path path, Runnable next) {
            verify();
            if (source.project().QfO() != null || source.project().RiZ() != null || !source.project().U3g())
                throw new IllegalStateException("Another render is running or audio rendering is unavailable.");
            var job = new lKW(source.project(), List.of(), new String[0], true, start, end) {
                boolean cancelled;
                { String prefix = path.toString().substring(0, path.toString().length() - 4);
                  beI(new fmW(track, start, end, source.project().PqZ().DYQ(), prefix, true) {
                      @Override public Kgl Gef(rll options) { return Kgl.beI(tap, 0, path.toFile(), 0); }
                  }); }
                @Override public OaR Gef() { return OaR.sCA; }
                @Override public String beI() { return "Recipe Lab: Reverse Reverb"; }
                @Override public void iMb() { cancelled = true; super.iMb(); }
                @Override public void beI(boolean success, String detail) {
                    try {
                        super.beI(success, detail);
                        if (cancelled) throw new CancellationException("Reverse Reverb bounce cancelled.");
                        if (!success) throw new IllegalStateException(detail == null ? "Native reverb bounce failed." : detail);
                        dispatch(() -> RunRecovery.ifPending(result, next));
                    } catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); }
                }
            };
            var settings = rll.beI(vT.sCA); settings.kwH().JTf(true); settings.kwH().beI(yvd.sCA); settings.kwH().beI(48000);
            job.Gef(settings);
        }
        void disableWork() {
            // Failed jobs retain only their muted working track. Never delete a possibly edited track.
            if (source.project().M_()) return;
            var root = source.project().jPe().QJW();
            // Rollback can reconstruct the temporary track: rebind only its unique run token.
            var candidates = root.xDy().stream().filter(x -> x instanceof PiT t && t.aH_().equals(token)).toList();
            if (candidates.isEmpty()) {
                if (work != null && work.QJW() != null && work.QJW().xDy().contains(work))
                    throw new IllegalStateException("Temporary work was moved or renamed; inspect native Undo.");
                return;
            }
            if (candidates.size() != 1) throw new IllegalStateException("Temporary track ownership is ambiguous.");
            PiT retained = (PiT) candidates.getFirst();
            NativeSweep.transaction(source, "Recipe Lab: Retain failed reverb work", api -> {
                new ApiTrack(retained).mixer().getMute().setValue(true);
                for (Object value : new ApiTrack(retained).deviceChain().getDevices())
                    if (value instanceof com.bitwig.extension.api.project.mixer.Device device && value instanceof ApiObject object
                            && object.getTarget() instanceof utt model && REVERB.equals(model.beI()) && (model == reverb || model.aH_().equals(token)))
                        device.getEnabled().setValue(false);
                return null;
            });
        }
        void publish(String text) {
            // A timed-out worker may finish after another run has cleared the panel's report.
            dispatch(() -> RunRecovery.ifPending(result, () -> report.accept(text)));
        }
        void dispatch(Runnable task) {
            try { source.project().waj().asyncExec(task); }
            catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); throw error; }
        }
        <T> void worker(Supplier<T> task, Consumer<T> next) {
            CompletableFuture.supplyAsync(task).orTimeout(30, TimeUnit.SECONDS).whenComplete((value, error) ->
                    dispatch(() -> RunRecovery.ifPending(result, () -> {
                        if (error != null) { result.completeExceptionally(error); return; }
                        verify(); next.accept(value);
                    })));
        }
    }
    private static WaveCheck.Result checked(Path path, double seconds) {
        try { return WaveCheck.read(path, seconds); }
        catch (Exception error) { throw new IllegalStateException("Source WAV check failed; retained at " + path, error); }
    }
    private static void addAudio(ApiProject api, ApiTrack track, Path path, double start, double length, String name) {
        var factory = api.getFactory(); var sample = factory.createSampleReferenceForLocalFile(path.toFile());
        if (sample == null) throw new IllegalStateException("Could not open prepared audio.");
        var clip = factory.createAudioClip(false); clip.setTitle(name); clip.setTime(start); clip.setDuration(length);
        clip.setPlayStartOffset(0); clip.setLoopStart(0); clip.setLoopDuration(length); clip.setIsLoopEnabled(false);
        var note = factory.createAudioNote(0, length, sample); note.setWarpMode(WarpMode.RAW);
        clip.getContent().getEventTimeline().addEvent(note); track.clipTimeline().addEvent(clip);
        Object model = ((ApiObject) clip).getTarget();
        if (track.clipTimeline().getEvents().stream().noneMatch(value -> value instanceof ApiObject object && object.getTarget() == model))
            throw new IllegalStateException("Audio placement was refused.");
    }
}
