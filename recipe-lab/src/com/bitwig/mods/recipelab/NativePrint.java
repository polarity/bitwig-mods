package com.bitwig.mods.recipelab;

import bitwig.obf.DyF; // Rendered audio clip.
import bitwig.obf.Pb; // Source clip.
import bitwig.obf.PiT; // Track.
import bitwig.obf.SMn; // Exact render signal junction.
import bitwig.obf.Kgl; // Native file-render target.
import bitwig.obf.OaR; // Render-result construction policy.
import bitwig.obf.Wg; // Automation lane.
import bitwig.obf.eIn; // Persistent automation lane.
import bitwig.obf.eOj; // Automation clip.
import bitwig.obf.fV; // Audio/instrument/hybrid track kind.
import bitwig.obf.fmW; // Native file export entry.
import bitwig.obf.gZu; // Timeline event.
import bitwig.obf.jN; // Persistent audio input selector, including sidechains.
import bitwig.obf.lKW; // Export-only render job, no timeline placement.
import bitwig.obf.rll; // Render options.
import bitwig.obf.spx; // Output destination.
import bitwig.obf.vT; // Render tap.
import bitwig.obf.wtA; // Persistent output reference.
import bitwig.obf.yvd; // Float32 output format.
import bml.api.Bml;
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.track.TrackGroup;
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.core.master.oIf;
import com.bitwig.flt.document.core.master.device.sgH;
import com.bitwig.flt.document.core.master.device.utt;
import com.bitwig.ramona.core.m1k;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Stage a native WAV, verify it offline, then commit media + owned-effect cleanup together. */
final class NativePrint {
    private static final Bml.Mod MOD = Bml.mod("recipe-lab");
    record Prepared(NativeSelection.Source source, RecipePlan plan, String mode, List<String> clips,
                    List<sgH> devices, double seconds, Object destination) {}

    static Prepared prepare(NativeSelection.Source source, RecipePlan plan, String mode) {
        var doc = source.project();
        if (doc.QfO() != null || doc.Wtv().Hqm().Gef()) throw new IllegalStateException("Finish the current edit or render first.");
        if (doc.RiZ() != null || !doc.U3g()) throw new IllegalStateException("Audio rendering is unavailable in this project.");
        var devices = NativeSource.devices(source.track());
        if (mode.equals("in_place")) {
            int insertion = NativeSweep.insertion(source.track());
            if (insertion > 0) {
                if (insertion != 1 || !(devices.get(0) instanceof utt instrument)
                        || !UUID.fromString("8f58138b-03aa-4e9d-83bd-a038c99a4ed5").equals(instrument.beI()))
                    throw new IllegalArgumentException("In Place currently supports Polymer first in the chain; use New Track for other instruments or pre-instrument FX.");
                if (nestedEffects(instrument)) throw new IllegalArgumentException("In Place cannot yet verify instrument FX slots; use New Track.");
            }
            for (Object item : source.track().cHZ().tWW().toList()) if (item instanceof eIn lane)
                for (Object event : lane.tWW().beI()) if (event instanceof eOj clip && clip.ie() < plan.end() && clip.oiY() > plan.start())
                    throw new IllegalArgumentException("In Place with existing automation clips is not supported yet; track-point automation is supported.");
        } else {
            rejectSourceConsumers(source);
            // A post-fader print contains track FX, pan and gain, but not return-track audio.
            var mixer = new ApiTrack(source.track()).mixer();
            for (int i = 0; i < mixer.getSendCount(); i++) {
                var send = mixer.getSend(i);
                if (send.getAmount().getValue(Unit.DECIBEL) > -119) throw new IllegalArgumentException("New Track currently requires inactive sends.");
                Object atom = ((ApiObject) send.getAmount()).getTarget();
                for (Object item : source.track().cHZ().tWW().toList()) if (item instanceof eIn lane && lane.qGB().neH() == atom)
                    throw new IllegalArgumentException("New Track cannot yet preserve automated sends.");
            }
        }
        Object destination = source.track().kWU().mEL();
        if (destination instanceof wtA ref) destination = ref.fp_();
        if (mode.equals("new_track") && destination != null && !(destination instanceof spx))
            throw new IllegalArgumentException("Unsupported source output routing.");
        double seconds = doc.jPe().BBg(plan.end()) - doc.jPe().BBg(plan.start());
        if (seconds <= 0 || seconds > 3600) throw new IllegalArgumentException("Select a range shorter than one hour.");
        return new Prepared(source, plan, mode, NativeSource.stamps(source, plan), List.copyOf(devices), seconds, destination);
    }

    static CompletableFuture<Void> execute(Prepared p, NativeSweep.Owned owned, BooleanSupplier current, Consumer<String> progress) {
        var result = new CompletableFuture<Void>();
        var recovery = new Recovery(owned);
        try {
            verifySource(p, owned, current);
            progress.accept("Preparing the native bounce...");
            CompletableFuture.supplyAsync(() -> {
                try { return Files.createDirectories(MOD.resource("renders")).resolve(p.plan().recipe().id() + "-" + UUID.randomUUID() + ".wav"); }
                catch (Exception failure) { throw new IllegalStateException("Could not create the render folder.", failure); }
            }).whenComplete((path, failure) -> p.source().project().waj().asyncExec(() -> {
                if (failure != null) { result.completeExceptionally(failure); return; }
                try {
                    verifySource(p, owned, current);
                    progress.accept("Bouncing / original clips remain untouched...");
                    var job = new PrintJob(p, owned, path, result, current, progress, recovery);
                    var settings = rll.beI(vT.sCA);
                    settings.kwH().JTf(true); settings.kwH().beI(yvd.sCA); settings.kwH().beI(48000);
                    job.Gef(settings);
                } catch (Exception | LinkageError | AssertionError error) { result.completeExceptionally(error); }
            }));
        } catch (RuntimeException | LinkageError | AssertionError failure) { result.completeExceptionally(failure); }
        // Keep the executor locked until cleanup completes, including its failure path.
        return RunRecovery.recover(result, command -> p.source().project().waj().asyncExec(command), () -> {
            var failed = recovery.current();
            if (!p.source().project().M_() && p.source().track().YQe().IvP().contains(failed.device()))
                NativeSweep.transaction(p.source(), "Recipe Lab: Disable failed print", api -> {
                    for (eIn lane : failed.lanes()) if (p.source().track().cHZ().tWW().toList().contains(lane))
                        p.source().track().cHZ().beI((Wg) lane, true);
                    for (Object device : new ApiTrack(p.source().track()).deviceChain().getDevices())
                        if (((ApiObject) device).getTarget() == failed.device())
                            ((com.bitwig.extension.api.project.mixer.Device) device).getEnabled().setValue(false);
                    return null;
                });
        }, cleanup -> MOD.log("Failed print cleanup; use native Undo", cleanup));
    }

    private static final class Recovery {
        private NativeSweep.Owned owned;
        private Throwable failure;
        Recovery(NativeSweep.Owned owned) { this.owned = owned; }
        void afterRollback(Prepared p) {
            // Native deletion Undo reconstructs devices/lanes; old Java identities are stale.
            // Resolve synchronously before any subsequent UI edit can run.
            try { owned = NativeSweep.restored(p.source(), owned, p.devices()); }
            catch (RuntimeException | LinkageError | AssertionError error) { failure = error; }
        }
        NativeSweep.Owned current() {
            if (failure != null) throw new IllegalStateException("Cannot recover recipe ownership after rollback.", failure);
            return owned;
        }
    }

    private static final class PrintJob extends lKW {
        private volatile boolean cancelled;
        private final Recovery recovery;
        private final fmW entry;
        private final Prepared prepared;
        private final NativeSweep.Owned owned;
        private final Path path;
        private final CompletableFuture<Void> result;
        private final BooleanSupplier current;
        private final Consumer<String> progress;
        PrintJob(Prepared p, NativeSweep.Owned owned, Path path, CompletableFuture<Void> result,
                 BooleanSupplier current, Consumer<String> progress, Recovery recovery) {
            super(p.source().project(), List.of(), new String[0], true, p.plan().start(), p.plan().end());
            this.prepared = p; this.owned = owned; this.path = path; this.result = result; this.current = current; this.progress = progress; this.recovery = recovery;
            String prefix = path.toString().substring(0, path.toString().length() - 4);
            SMn tap = p.mode().equals("in_place") ? owned.device().qes() : rll.beI(vT.sCA).beI(p.source().track());
            entry = new fmW(p.source().track(), p.plan().start(), p.plan().end(), p.source().project().PqZ().DYQ(), prefix, true) {
                @Override public Kgl Gef(rll options) { return Kgl.beI(tap, 0, path.toFile(), 0); }
            };
            beI(entry);
        }
        @Override public OaR Gef() { return OaR.sCA; } // Construct the native audio clip, do not place it.
        @Override public String beI() { return "Recipe Lab: Bounce " + prepared.plan().recipe().name(); }
        @Override public void iMb() {
            // Native progress Cancel calls this method; wait for its completion callback
            // before cleanup, while the engine still owns the render resources.
            cancelled = true;
            super.iMb();
        }
        @Override public void beI(boolean success, String detail) {
            try {
                super.beI(success, detail);
                if (cancelled) throw new CancellationException("Bounce cancelled.");
                if (!success) throw new IllegalStateException(detail == null || detail.isBlank() ? "Bitwig did not finish the bounce." : detail);
                prepared.source().project().waj().asyncExec(() -> verifyAndCommit());
            } catch (RuntimeException | LinkageError | AssertionError failure) { result.completeExceptionally(failure); }
        }
        private void verifyAndCommit() {
            Object history = prepared.source().project().Wtv().Hqm().wGt();
            progress.accept("Checking WAV format, duration and finite samples...");
            CompletableFuture.supplyAsync(() -> {
                try { return WaveCheck.read(path, prepared.seconds()); }
                catch (Exception failure) { throw new IllegalStateException("WAV check failed; render retained at " + path, failure); }
            }).whenComplete((checked, failure) -> prepared.source().project().waj().asyncExec(() -> {
                if (failure != null) { result.completeExceptionally(failure); return; }
                try {
                    verifySource(prepared, owned, current);
                    if (prepared.source().project().Wtv().Hqm().wGt() != history) throw new IllegalStateException("Project changed during WAV verification; no replacement was committed.");
                    if (entry.PJ3() == null) throw new IllegalStateException("Bitwig did not construct the rendered audio clip.");
                    progress.accept("WAV verified / placing audio and removing recipe effects...");
                    // Capture the owned processor's engine state before deleting it, just as Agent Bridge does.
                    RunRecovery.timeout(result, command -> prepared.source().project().waj().asyncExec(command),
                            CompletableFuture.delayedExecutor(30, java.util.concurrent.TimeUnit.SECONDS),
                            () -> new IllegalStateException("Timed out waiting for recipe state; WAV retained at " + path));
                    oIf.beI(owned.device(), () -> prepared.source().project().waj().asyncExec(() ->
                            RunRecovery.ifPending(result, () -> {
                                verifySource(prepared, owned, current);
                                if (prepared.source().project().Wtv().Hqm().wGt() != history) throw new IllegalStateException("Project changed before commit; WAV retained.");
                                try { commit(prepared, owned, entry.PJ3()); }
                                catch (RuntimeException | LinkageError | AssertionError error) {
                                    recovery.afterRollback(prepared);
                                    throw error;
                                }
                                result.complete(null);
                            })), error -> result.completeExceptionally(new IllegalStateException("Could not capture recipe state for Undo.", error)));
                } catch (RuntimeException | LinkageError | AssertionError error) { result.completeExceptionally(error); }
            }));
        }
    }

    private static void commit(Prepared p, NativeSweep.Owned owned, DyF audio) {
        NativeSweep.transaction(p.source(), "Recipe Lab: Commit " + p.plan().recipe().name() + " " + p.mode(), api -> {
            var source = p.source().track();
            var context = p.source().project().PqZ().DYQ();
            var lane = source.ZNA().DYQ();
            // Everything below becomes visible to the engine as one coordinated model modification.
            for (eIn ownedLane : owned.lanes()) source.cHZ().beI((Wg) ownedLane, true);
            source.YQe().beI(owned.device(), true);
            if (source.YQe().IvP().contains(owned.device())) throw new IllegalStateException("Recipe device cleanup was refused.");
            if (p.mode().equals("in_place")) {
                for (Pb clip : inside(p)) lane.beI((gZu) clip, true);
                if (source.jTT() == fV.beI) source.beI(fV.sCA);
                lane.beI((gZu) audio, context);
                if (!lane.beI().contains(audio)) throw new IllegalStateException("Printed audio placement was refused.");
            } else {
                TrackGroup parent = parent(api.getTrackGroup(), source);
                if (parent == null) throw new IllegalStateException("The source track moved out of its group.");
                var target = api.getFactory().createAudioTrack();
                target.setTitle(p.source().label() + " / " + p.plan().recipe().name());
                parent.addMainTrack(target);
                PiT track = (PiT) ((ApiObject) target).getTarget();
                if (p.destination() instanceof spx route) route.beI(track.kWU()); else track.kWU().scr();
                audio.beI(source.ZNA(), track.ZNA(), null, true, new java.util.HashMap<>(), false);
                track.ZNA().DYQ().beI((gZu) audio, context);
                if (!track.ZNA().DYQ().beI().contains(audio)) throw new IllegalStateException("New-track placement was refused.");
                for (Pb clip : inside(p)) {
                    for (Object event : new ApiTrack(source).clipTimeline().getEvents())
                        if (event instanceof Clip wrapper && ((ApiObject) wrapper).getTarget() == clip) wrapper.setIsMuted(true);
                }
            }
            return null;
        });
    }

    private static List<Pb> inside(Prepared p) {
        var lane = p.source().track().ZNA().DYQ();
        var context = p.source().project().PqZ().DYQ();
        for (double at : new double[]{p.plan().start(), p.plan().end()}) {
            for (Object value : new ArrayList<>(lane.beI())) if (value instanceof Pb clip && clip.ie() < at && clip.oiY() > at)
                lane.beI(clip, at, context, (left, right) -> {});
        }
        var result = new ArrayList<Pb>();
        for (Object value : lane.beI()) if (value instanceof Pb clip && clip.ie() >= p.plan().start() - 1e-8 && clip.oiY() <= p.plan().end() + 1e-8) result.add(clip);
        return result;
    }

    private static TrackGroup parent(TrackGroup group, PiT source) {
        for (Object value : group.mainTracks()) {
            if (value instanceof ApiObject object && object.getTarget() == source) return group;
            if (value instanceof TrackGroup child) { var found = parent(child, source); if (found != null) return found; }
        }
        return null;
    }
    private static boolean nestedEffects(utt device) {
        if (device.gru() != null) for (Object item : device.gru().LYs())
            if (item instanceof com.bitwig.flt.document.core.master.device.SRR slot && slot.YQe() != null && slot.YQe().XnJ() > 0) return true;
        for (String key : device.iUU()) {
            var bank = device.iUU(key);
            if (bank != null) for (Object item : bank.LYs())
                if (item instanceof com.bitwig.flt.document.core.master.device.SRR slot && slot.YQe() != null && slot.YQe().XnJ() > 0) return true;
        }
        return false;
    }
    private static void verifySource(Prepared p, NativeSweep.Owned owned, BooleanSupplier current) {
        if (!current.getAsBoolean() || p.source().project().M_()) throw new IllegalStateException("The source project changed; WAV retained.");
        if (p.mode().equals("new_track")) rejectSourceConsumers(p.source());
        if (!NativeSource.stamps(p.source(), p.plan()).equals(p.clips())) throw new IllegalStateException("Source clips changed; no replacement was committed.");
        var chain = NativeSource.devices(p.source().track());
        if (!chain.remove(owned.device()) || !chain.equals(p.devices())) throw new IllegalStateException("The source device chain changed; no replacement was committed.");
        double seconds = p.source().project().jPe().BBg(p.plan().end()) - p.source().project().jPe().BBg(p.plan().start());
        if (Math.abs(seconds - p.seconds()) > 1e-7) throw new IllegalStateException("Tempo changed during the recipe; no replacement was committed.");
    }

    private static void rejectSourceConsumers(NativeSelection.Source source) {
        // Muting source fragments silences their old taps. Never silently reroute a user's
        // sidechain/receiver to a post-fader print with different pre/post/device semantics.
        for (Object item : m1k.beI(source.project(), jN.class, null).toList()) if (item instanceof jN input) {
            wtA selected = input.LYs();
            wtA endpoint = selected == null ? null : selected.fp_();
            if (endpoint != null && (endpoint == source.track().JVj() || endpoint == source.track().t1i()
                    || endpoint.BBg(PiT.class) == source.track()))
                throw new IllegalArgumentException("New Track cannot preserve audio inputs or sidechains fed by this source; use Live or In Place.");
        }
    }
}


