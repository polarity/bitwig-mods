package com.bitwig.mods.recipelab;

import bitwig.obf.PYf;
import bitwig.obf.Rbf;
import bitwig.obf.nNB;
import bitwig.obf.JCt;
import bml.api.Bml;
import com.bitwig.base.async.Pv;
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.core.iface.clipboard.device.DeviceChainInsertionPoint;
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.*;
import com.bitwig.ramona.core.m1k;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Native file insertion into a disabled owned container, then guarded range automation. */
final class NativePreset {
    private static final Bml.Mod MOD = Bml.mod("recipe-lab");
    record Checked(Path file, UUID type, int devices) {}

    static Checked inspect(Path file) {
        var preset = nNB.beI(file.toFile());
        if (preset == null) throw new IllegalArgumentException("Bitwig could not read this preset.");
        try {
            PresetPolicy.rejectMedia(!preset.BZt().isEmpty());
            // File presets contain serialized nNB/JCt models. Bqk is only a
            // live-device backlink when saving and is null after reading a file.
            var root = preset.SQL();
            if (!(root instanceof JCt nativeRoot) || root.GKF() != PYf.beI)
                throw new IllegalArgumentException("Choose a native audio FX preset; instruments, note FX and plug-ins are not supported.");
            var devices = Collections.newSetFromMap(new IdentityHashMap<nNB,Boolean>());
            devices.add(root);
            for(Object value:m1k.beI(root,nNB.class,null).toList())if(value instanceof nNB device)devices.add(device);
            var descriptors=new ArrayList<PresetPolicy.Device>();
            for(var device:devices)descriptors.add(new PresetPolicy.Device(device instanceof JCt,device.GKF()==PYf.beI));
            return new Checked(file, nativeRoot.LRq(), PresetPolicy.validate(false,descriptors));
        } finally { preset.iz_(); }
    }

    private static int validateTree(sgH root) {
        var devices = Collections.newSetFromMap(new IdentityHashMap<sgH,Boolean>());
        devices.add(root);
        for (Object value : m1k.beI(root,sgH.class,null).toList()) if (value instanceof sgH device) devices.add(device);
        var descriptors=new ArrayList<PresetPolicy.Device>();
        for(var device:devices)descriptors.add(new PresetPolicy.Device(device instanceof utt,device.sM3()==PYf.beI));
        return PresetPolicy.validate(false,descriptors);
    }

    static CompletableFuture<NativeSweep.Owned> execute(NativeSelection.Source source, RecipePlan plan,
            Path input, BooleanSupplier current, Consumer<String> report) {
        if (input == null) throw new IllegalArgumentException("Choose a local FX preset first.");
        var clips = NativeSource.stamps(source,plan); var originals = NativeSource.devices(source.track());
        Object history = source.project().Wtv().Hqm().wGt();
        var result = new CompletableFuture<NativeSweep.Owned>();
        RecipeWorkers.supply(() -> {
            try { return inspect(PresetFiles.stage(input,MOD.resource("renders"))); }
            catch (Exception failure) { throw new IllegalStateException("Preset preflight failed: " + failure.getMessage(),failure); }
        }).orTimeout(30,TimeUnit.SECONDS).whenComplete((checked,error) -> {
            try { source.project().waj().asyncExec(() -> RunRecovery.ifPending(result,() -> {
                if (error != null) {
                    var cause=RunStatus.unwrap(error);
                    result.completeExceptionally(new IllegalStateException(cause instanceof TimeoutException
                            ? "Preset preflight timed out; no project edits were made." : cause.getMessage(),cause)); return;
                }
                if (!current.getAsBoolean() || source.project().M_() || source.project().Wtv().Hqm().wGt()!=history
                        || !clips.equals(NativeSource.stamps(source,plan)) || !originals.equals(NativeSource.devices(source.track())))
                    throw new IllegalStateException("Source changed during preset preflight; no preset was inserted.");
                utt root = NativeSweep.transaction(source,"Recipe Lab: Insert preset container",api -> {
                    var device=api.getFactory().createNativeDevice(NativeFx.CHAIN);
                    device.setDisplayName("Recipe Lab / Apply Preset / " + input.getFileName());
                    device.getEnabled().setValue(false); device.getDoubleParameter("GAIN").setValue(0,Unit.DECIBEL);
                    new ApiTrack(source.track()).deviceChain().addDevice(NativeSweep.insertion(source.track()),device);
                    return (utt)((ApiObject)device).getTarget();
                });
                var prepared = NativeSource.devices(source.track());
                // This timeout expires on the same queue as completion. Late native loading may
                // finish inside the retained disabled container, but cannot enable or print it.
                RunRecovery.timeout(result,command -> source.project().waj().asyncExec(command),
                        CompletableFuture.delayedExecutor(30,TimeUnit.SECONDS),
                        () -> new IllegalStateException("Timed out loading preset; disabled container retained."));
                var api = new com.bitwig.flt.document.api.document.ApiProject(source.project());
                k3K model;
                // ApiProject registers a project listener; release it once the chain is resolved.
                try { model=(k3K)((ApiObject)NativeFx.chain(api,root)).getTarget(); } finally { api.dispose(); }
                var target = new DeviceChainInsertionPoint(model,0,null); var payload=new Rbf(checked.file().toFile());
                var options=target.unz(payload); var insertion=options==null?null:target.beI(payload,options);
                if(insertion==null) throw new IllegalStateException("Bitwig refused the preset; disabled container retained.");
                insertion.Gef(new Pv() {
                    @Override public void taskCompleted() { dispatch(() -> RunRecovery.ifPending(result,() -> {
                        if (!current.getAsBoolean() || source.project().M_() || !clips.equals(NativeSource.stamps(source,plan))
                                || !prepared.equals(NativeSource.devices(source.track())))
                            throw new IllegalStateException("Source changed while loading preset; disabled container retained.");
                        if(model.XnJ()!=1 || !(model.ymo(0) instanceof utt loaded) || !loaded.beI().equals(checked.type())
                                || validateTree(loaded)!=checked.devices())
                            throw new IllegalStateException("Loaded preset does not match preflight; disabled container retained.");
                        var owned=NativeSweep.transaction(source,"Recipe Lab: Scope FX preset",ignored -> {
                            var gate=new ArrayList<RecipePlan.Point>();
                            if(plan.start()>0)gate.add(new RecipePlan.Point(0,0,true));
                            gate.add(new RecipePlan.Point(plan.start(),1,true));gate.add(new RecipePlan.Point(plan.end(),0,true));
                            return new NativeSweep.Owned(root,List.of(NativeSweep.write(source.track().cHZ(),PES.beI(root.GAx()),gate,null)));
                        });
                        report.accept("PRESET / " + input + "\nRETAINED INPUT / " + checked.file() + "\nNative FX devices / " + checked.devices());
                        result.complete(owned);
                    })); }
                    @Override public void beI(Exception failure) { dispatch(() -> result.completeExceptionally(new IllegalStateException("Preset loading failed; disabled container retained.",failure))); }
                    private void dispatch(Runnable callback) {
                        try { source.project().waj().asyncExec(callback); }
                        catch(RuntimeException|LinkageError|AssertionError failure){result.completeExceptionally(failure);}
                    }
                });
            })); } catch(RuntimeException|LinkageError|AssertionError failure){result.completeExceptionally(failure);}
        });
        return result;
    }
}
