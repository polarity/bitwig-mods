package com.bitwig.mods.recipelab;

import bitwig.obf.Ae2; // Native parameter atom.
import bitwig.obf.BrN; // Automation timeline.
import bitwig.obf.aG; // Continuous parameter range.
import bitwig.obf.aoP; // Native beat rounding.
import bitwig.obf.gZu; // Timeline event.
import bitwig.obf.ge; // Display unit.
import bitwig.obf.gf; // Unit conversion.
import bitwig.obf.lpr; // Indexed parameter atom.
import bitwig.obf.oq1; // Automation point.
import bitwig.obf.pgS; // Track automation container.
import bitwig.obf.r1; // Hold/linear interpolation.
import bitwig.obf.xdh; // Continuous parameter atom.
import bitwig.obf.PYf; // Native device signal kind.
import bitwig.obf.eIn; // Owned automation lane.
import bitwig.obf.PiT; // Source track.
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.dEy; // Named Undo transaction.
import com.bitwig.flt.document.core.master.device.EXx; // Filter+ fixed module grid.
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module.
import com.bitwig.flt.document.core.master.device.utt; // Native device.
import com.bitwig.flt.packaging.core.SJF; // Stock device identities.
import com.bitwig.base.async.PPR; // Native slot replacement callback.
import com.bitwig.flt.app.Hvv; // Running application.
import com.bitwig.flt.app.gEH; // Packaged module-file lookup.
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;

/** Small version-specific adapter, following Agent Bridge's native device/automation/Undo paths. */
final class NativeSweep {
    private NativeSweep() {}
    record Owned(utt device, List<eIn> lanes) {}

    static Owned restored(NativeSelection.Source source, Owned expected,
                          List<com.bitwig.flt.document.core.master.device.sgH> originals) {
        if (expected.device().beI().equals(NativeFx.CHAIN)) return NativeFx.restored(source, expected, originals);
        var chain = new ArrayList<com.bitwig.flt.document.core.master.device.sgH>();
        for (int i = 0; i < source.track().YQe().XnJ(); i++) chain.add(source.track().YQe().ymo(i));
        var candidate = RestoredOwnership.candidate(originals, chain, insertion(source.track()));
        if (!(candidate instanceof utt device) || !device.beI().equals(SJF.jTT)
                || !device.aH_().equals(expected.device().aH_()))
            throw new IllegalStateException("Unexpected device after commit rollback; inspect Undo.");
        var cutoff = cutoff(grid(device).Anf(1));
        var enabled = device.GAx();
        var lanes = new ArrayList<eIn>();
        int cutoffLanes = 0, enabledLanes = 0;
        for (Object item : source.track().cHZ().tWW().toList()) if (item instanceof eIn lane) {
            Object atom = lane.qGB().neH();
            if (atom == cutoff) { cutoffLanes++; lanes.add(lane); }
            if (atom == enabled) { enabledLanes++; lanes.add(lane); }
        }
        if (cutoffLanes != 1 || enabledLanes != 1)
            throw new IllegalStateException("Rolled-back recipe automation is ambiguous; inspect Undo.");
        return new Owned(device, List.copyOf(lanes));
    }

    static int insertion(PiT track) {
        var chain = track.YQe();
        int afterInstrument = 0;
        for (int i = 0; i < chain.XnJ(); i++) {
            if (chain.ymo(i).sM3() == PYf.sCA) afterInstrument = i + 1;
        }
        return afterInstrument;
    }

    static CompletableFuture<Owned> execute(NativeSelection.Source source, RecipePlan plan, BooleanSupplier currentProject) {
        double previous = -1;
        for (var point : plan.cutoff()) {
            double beat = aoP.beI(point.beat());
            if (beat <= previous) throw new IllegalArgumentException("Select a longer range for this sweep.");
            previous = beat;
        }
        // Native slot replacement owns an asynchronous Undo step. Do not keep a global Undo
        // group open across it: another user edit could otherwise be swallowed by our group.
        utt model = transaction(source, "Recipe Lab: Insert " + plan.recipe().name(), api -> {
            var chain = new ApiTrack(source.track()).deviceChain();
            var device = api.getFactory().createNativeDevice(SJF.jTT);
            if (device == null || !(((ApiObject) device).getTarget() instanceof utt nativeDevice))
                throw new IllegalStateException("Filter+ is unavailable.");
            device.setDisplayName("Recipe Lab / " + plan.recipe().name());
            device.getEnabled().setValue(false);
            chain.addDevice(insertion(source.track()), device);
            grid(nativeDevice); // Validate before committing the insertion.
            return nativeDevice;
        });
        var captured = new PreparationGuard(NativeSource.stamps(source, plan), NativeSource.devices(source.track()));
        var result = new CompletableFuture<Owned>();
        var grid = grid(model);
        ZFS filter = grid.Anf(1);
        Runnable finish = () -> {
            RunRecovery.ifPending(result, () -> {
                if (!currentProject.getAsBoolean()) throw new IllegalStateException("Source project changed; disabled Filter+ retained.");
                captured.verify(NativeSource.stamps(source, plan), NativeSource.devices(source.track()));
                var lanes = transaction(source, "Recipe Lab: Automate " + plan.recipe().name(), api -> {
                    var chain = new ApiTrack(source.track()).deviceChain();
                    boolean present = chain.getDevices().stream().anyMatch(device -> device instanceof ApiObject wrapper && wrapper.getTarget() == model);
                    if (!present) throw new IllegalStateException("The recipe device was removed before completion.");
                    return apply(source, plan, model);
                });
                result.complete(new Owned(model, lanes));
            });
        };
        try {
            if (UUID.fromString(filter.p1J().beI()).equals(SJF.Uaa)) finish.run();
            else {
                if (!(Hvv.mEL() instanceof gEH studio)) throw new IllegalStateException("Bitwig is still starting.");
                // Same registered module file and slot-replacement API as the native Filter+ menu.
                var file = studio.Gef(SJF.Uaa);
                grid.beI(filter, file.getAbsolutePath(), new PPR() {
                    @Override public void beI(Object replacement) {
                        try { source.project().waj().asyncExec(finish); }
                        catch (RuntimeException | LinkageError failure) { result.completeExceptionally(failure); }
                    }
                    @Override public void beI(Exception failure) { result.completeExceptionally(failure); }
                });
            }
        } catch (Exception | LinkageError failure) { result.completeExceptionally(failure); }
        // Timeout and native completion must be serialized with the document edits.
        // Completing from the timer thread can race an already-started automation commit.
        RunRecovery.timeout(result, command -> source.project().waj().asyncExec(command),
                CompletableFuture.delayedExecutor(30, TimeUnit.SECONDS),
                () -> new IllegalStateException("Timed out preparing SVF; disabled recipe device retained. Use Undo."));
        return result;
    }

    static <T> T transaction(NativeSelection.Source source, String title, Function<ApiProject, T> change) {
        var document = source.project();
        if (document.Wtv().Hqm().Gef()) throw new IllegalStateException("Finish the current Bitwig edit first.");
        var api = new ApiProject(document);
        var undo = new dEy();
        if (!undo.beI(document, title)) { api.dispose(); throw new IllegalStateException("Bitwig is busy."); }
        try {
            var pending = new PendingUndo(document.Wtv());
            Object[] result = new Object[1];
            api.runAsOneModification(() -> {
                try { result[0] = change.apply(api); }
                catch (RuntimeException | LinkageError | AssertionError failure) { pending.cancel(); throw failure; }
            });
            @SuppressWarnings("unchecked") T value = (T) result[0];
            return value;
        } catch (RuntimeException failure) { throw failure; }
        catch (Exception failure) { throw new IllegalStateException(failure); }
        finally { undo.Gef(); api.dispose(); }
    }

    private static EXx grid(utt model) {
        if (!(model.Qnz() instanceof EXx grid) || grid.Anf(1) == null)
            throw new IllegalStateException("Unexpected Filter+ module layout.");
        UUID type = UUID.fromString(grid.Anf(1).p1J().beI());
        if (!List.of(SJF.eRI, SJF.GDV, SJF.Uaa, SJF.ZKI, SJF.HzK, SJF.HWo, SJF.dFd, SJF.LdK, SJF.wxu, SJF.CBO).contains(type))
            throw new IllegalStateException("Unexpected Filter+ filter slot.");
        return grid;
    }

    private static List<eIn> apply(NativeSelection.Source source, RecipePlan plan, utt model) {
        EXx grid = grid(model);
        ZFS filter = grid.Anf(1);
        if (!UUID.fromString(filter.p1J().beI()).equals(SJF.Uaa))
            throw new IllegalStateException("Bitwig did not confirm the SVF slot replacement.");
        selectMode(filter, plan.recipe().filter().equals("svf_lowpass") ? "lowpass" : "bandpass");
        xdh cutoff = cutoff(filter);
        PES cutoffAddress = PES.beI(cutoff);
        Ae2 enabledAtom = model.GAx();
        PES enabledAddress = PES.beI(enabledAtom);
        pgS lanes = source.track().cHZ();
        if (lanes == null || cutoffAddress == null || enabledAddress == null)
            throw new IllegalStateException("This track does not support recipe automation.");
        cutoff.d_(gf.beI(plan.cutoff().getFirst().value(), ge.beI(Unit.HERTZ.getID()), cutoff.XdI().BCC()));
        return List.of(write(lanes, cutoffAddress, plan.cutoff(), cutoff.XdI()),
                write(lanes, enabledAddress, plan.enabled(), null));
    }

    private static xdh cutoff(ZFS module) {
        var matches = atoms(module).stream().filter(xdh.class::isInstance).map(xdh.class::cast)
                .filter(atom -> "Cutoff/Center Frequency".equals(atom.aH_())).toList();
        if (matches.size() != 1) throw new IllegalStateException("SVF cutoff is not uniquely addressable.");
        return matches.get(0);
    }

    private static void selectMode(ZFS module, String mode) {
        lpr matched = null;
        Integer choice = null;
        for (Ae2 atom : atoms(module)) if (atom instanceof lpr value) {
            var range = value.pKg();
            for (int i = 0; i < range.ymo(); i++) {
                String label = key(range.Bqk(i).tWW().get());
                if (label.equals(mode) || label.equals(mode.equals("lowpass") ? "lp" : "bp")) {
                    if (matched != null) throw new IllegalStateException("SVF filter mode is ambiguous.");
                    matched = value;
                    choice = range.Bqk(i).beI();
                }
            }
        }
        if (matched == null) throw new IllegalStateException("SVF " + mode + " mode is unavailable.");
        matched.Gef(choice);
        if (matched.byf() != choice) throw new IllegalStateException("Bitwig did not select SVF " + mode + ".");
    }

    private static List<Ae2> atoms(ZFS module) {
        return module.vUU().toList().stream().filter(Ae2.class::isInstance).map(Ae2.class::cast).toList();
    }
    private static String key(String value) { return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""); }

    static eIn write(pgS lanes, PES address, List<RecipePlan.Point> points, aG hzRange) {
        var lane = lanes.Gef(address, false, false, false);
        if (lane == null) throw new IllegalStateException("Bitwig did not create an automation lane.");
        BrN curve = lane.tWW().Fhl();
        double previous = -1;
        var inserted = new ArrayList<oq1>(points.size());
        for (var point : points) {
            double beat = aoP.beI(point.beat());
            if (beat <= previous) throw new IllegalArgumentException("The selected range is too short for this sweep.");
            previous = beat;
            double value = point.value();
            if (hzRange != null) value = hzRange.beI(gf.beI(value, ge.beI(Unit.HERTZ.getID()), hzRange.BCC()));
            if (!(curve.bT_().beI(beat, value, point.hold() ? r1.beI : r1.Gef, 0) instanceof oq1 event))
                throw new IllegalStateException("Bitwig refused an automation point.");
            curve.beI((gZu) event, curve.sCA(beat, false));
            inserted.add(event);
        }
        // Confirm every insertion with one pass over the lane. A contains() check per point
        // is quadratic for long rhythm patterns (up to 8192 points) on the document thread.
        var present = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
        present.addAll(curve.beI());
        for (var event : inserted)
            if (!present.contains(event)) throw new IllegalStateException("Automation insertion was not confirmed.");
        return lane;
    }
}
