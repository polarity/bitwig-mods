package com.bitwig.mods.recipelab;

import bitwig.obf.Ae2;
import bitwig.obf.eIn;
import bitwig.obf.xdh;
import bitwig.obf.aoP;
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.api.document.ApiDeviceChain;
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.utt;
import com.bitwig.flt.document.core.master.device.sgH;
import com.bitwig.flt.document.core.master.device.SRR;
import com.bitwig.flt.document.core.master.device.EXx;
import com.bitwig.flt.document.core.master.device.ZFS;
import com.bitwig.ramona.core.m1k;
import bml.api.Bml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Native serial FX container; explicit schedules and atomic insertion, shared verified print path. */
final class NativeFx {
    static final UUID CHAIN = UUID.fromString("c86d21fb-d544-4daf-a1bf-57de22aa320c");
    static final Map<String,UUID> TYPES = Map.of(
        "reverb",UUID.fromString("5a1cb339-1c4a-4cc7-9cae-bd7a2058153d"),
        "chorus",UUID.fromString("d275f9a6-0e4a-409c-9dc4-d74af90bc7ae"),
        "bitcrusher",UUID.fromString("43875255-6f1f-4d54-a5ad-c45bff793477"),
        "flanger",UUID.fromString("8393c436-b11b-4fee-85dd-b2ef0a2ed380"));
    private static final Bml.Mod MOD = Bml.mod("recipe-lab");

    static CompletableFuture<NativeSweep.Owned> execute(NativeSelection.Source source, RecipePlan plan,
            BooleanSupplier current, Consumer<String> report) {
        var schedule = RandomFxPlan.create(plan.recipe(),plan.patternId(),plan.start(),plan.end());
        for(var cut:schedule.cuts()) if(aoP.beI(cut.end()) <= aoP.beI(cut.start()))
            throw new IllegalArgumentException("Select a longer cut grid; native beat rounding collapses a cut.");
        var clips=NativeSource.stamps(source,plan); var devices=NativeSource.devices(source.track());
        Object history=source.project().Wtv().Hqm().wGt(); var result=new CompletableFuture<NativeSweep.Owned>();
        CompletableFuture.supplyAsync(() -> {
            try {
                Path path=Files.createDirectories(MOD.resource("renders")).resolve("random-"+UUID.randomUUID()+".schedule.json");
                Files.writeString(path,schedule.json()); return path;
            } catch(Exception e) { throw new IllegalStateException("Could not retain the seeded FX schedule.",e); }
        }).orTimeout(30,TimeUnit.SECONDS).whenComplete((path,error) -> {
            try { source.project().waj().asyncExec(() -> RunRecovery.ifPending(result,() -> {
                if(error!=null) { result.completeExceptionally(error);return; }
                if(!current.getAsBoolean() || source.project().M_() || source.project().Wtv().Hqm().wGt()!=history
                        || !clips.equals(NativeSource.stamps(source,plan)) || !devices.equals(NativeSource.devices(source.track())))
                    throw new IllegalStateException("Source changed before FX insertion; schedule retained at "+path);
                var owned=NativeSweep.transaction(source,"Recipe Lab: Seeded FX / "+schedule.seed(),api -> build(api,source,plan,schedule));
                report.accept("SCHEDULE / "+path+"\n"+schedule.json()); result.complete(owned);
            })); } catch(RuntimeException|LinkageError|AssertionError e) { result.completeExceptionally(e); }
        });
        return result;
    }
    private static NativeSweep.Owned build(ApiProject api,NativeSelection.Source source,RecipePlan plan,RandomFxPlan schedule) {
        var root=api.getFactory().createNativeDevice(CHAIN); var model=(utt)((ApiObject)root).getTarget();
        root.setDisplayName("Recipe Lab / Random FX Cuts / Seed "+schedule.seed()); root.getEnabled().setValue(false);
        new ApiTrack(source.track()).deviceChain().addDevice(NativeSweep.insertion(source.track()),root);
        root.getDoubleParameter("GAIN").setValue(-6,Unit.DECIBEL);
        var chain=chain(api,model); var lanes=new ArrayList<eIn>();
        for(String effect:plan.recipe().fx().pool()) {
            UUID uuid=effect.equals("filter")?com.bitwig.flt.packaging.core.SJF.jTT:TYPES.get(effect);
            var device=api.getFactory().createNativeDevice(uuid); var nativeDevice=(utt)((ApiObject)device).getTarget();
            device.setDisplayName("Cut / "+effect); device.getEnabled().setValue(false); chain.addDevice(device);
            if(effect.equals("filter")) {
                var grid=(EXx)nativeDevice.Qnz(); atom(grid.Anf(1),"Resonance").d_(.15);
                atom(grid.Anf(1),"Cutoff Modulation Amount").d_(.5); atom(grid.Anf(3),"Drive").d_(0);
            }
            if(effect.equals("bitcrusher")) { device.getDoubleParameter("DRIVE").setValue(0,Unit.DECIBEL);
                device.getDoubleParameter("JITTER").setValue(0,Unit.PERCENTAGE_OF_RANGE); device.getDoubleParameter("THRESHOLD").setValue(-96,Unit.DECIBEL); }
            var gate=new TreeMap<Double,RecipePlan.Point>(); gate.put(0.0,new RecipePlan.Point(0,0,true));
            var parameters=new LinkedHashMap<String,List<RecipePlan.Point>>();
            for(var cut:schedule.cuts()) {
                gate.put(cut.start(),new RecipePlan.Point(cut.start(),effect.equals(cut.effect())?1:0,true));
                if(effect.equals(cut.effect())) for(var setting:cut.settings().entrySet())
                    parameters.computeIfAbsent(setting.getKey(),ignored -> new ArrayList<>()).add(new RecipePlan.Point(cut.start(),setting.getValue(),true));
            }
            gate.put(plan.end(),new RecipePlan.Point(plan.end(),0,true));
            lanes.add(NativeSweep.write(source.track().cHZ(),PES.beI(nativeDevice.GAx()),List.copyOf(gate.values()),null));
            for(var entry:parameters.entrySet()) {
                xdh parameter=entry.getKey().equals("cutoff_hz")?atom(((EXx)nativeDevice.Qnz()).Anf(1),"Cutoff Frequency")
                        :(xdh)nativeDevice.Gef("CONTENTS/"+entry.getKey());
                if(parameter==null) throw new IllegalStateException("FX parameter unavailable: "+effect+"/"+entry.getKey());
                lanes.add(NativeSweep.write(source.track().cHZ(),PES.beI(parameter),entry.getValue(),entry.getKey().equals("cutoff_hz")?parameter.XdI():null));
            }
        }
        var gate=new ArrayList<RecipePlan.Point>(); if(plan.start()>0)gate.add(new RecipePlan.Point(0,0,true));
        gate.add(new RecipePlan.Point(plan.start(),1,true));gate.add(new RecipePlan.Point(plan.end(),0,true));
        lanes.add(NativeSweep.write(source.track().cHZ(),PES.beI(model.GAx()),gate,null));
        return new NativeSweep.Owned(model,List.copyOf(lanes));
    }
    static ApiDeviceChain chain(ApiProject api,utt model) {
        var chains=Collections.newSetFromMap(new IdentityHashMap<com.bitwig.flt.document.core.master.device.k3K,Boolean>());
        if(model.gru()!=null) appendChains(chains,model.gru().LYs());
        for(String key:model.iUU()) { var bank=model.iUU(key); if(bank!=null) appendChains(chains,bank.LYs()); }
        if(chains.size()!=1) throw new IllegalStateException("Unexpected serial FX container layout.");
        return (ApiDeviceChain)api.wrap(chains.iterator().next(),ApiDeviceChain.class);
    }
    private static void appendChains(Set<com.bitwig.flt.document.core.master.device.k3K> chains,List<?> slots) {
        for(Object item:slots) if(item instanceof SRR slot && slot.YQe()!=null) chains.add(slot.YQe());
    }
    static xdh atom(ZFS module,String label) {
        var matches=new ArrayList<xdh>();
        for(Object value:module.vUU().toList()) if(value instanceof xdh parameter && label.equals(parameter.aH_())) matches.add(parameter);
        if(matches.size()!=1) throw new IllegalStateException("FX module parameter unavailable: "+label);return matches.getFirst();
    }
    static NativeSweep.Owned restored(NativeSelection.Source source,NativeSweep.Owned expected,List<sgH> originals) {
        var candidate=RestoredOwnership.candidate(originals,NativeSource.devices(source.track()),NativeSweep.insertion(source.track()));
        if(!(candidate instanceof utt root) || !CHAIN.equals(root.beI()) || !root.aH_().equals(expected.device().aH_()))
            throw new IllegalStateException("Unexpected FX container after rollback; inspect Undo.");
        var atoms=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        atoms.addAll(m1k.beI(root,Ae2.class,null).toList()); atoms.add(root.GAx());
        var lanes=new ArrayList<eIn>();
        for(Object item:source.track().cHZ().tWW().toList()) if(item instanceof eIn lane && atoms.contains(lane.qGB().neH())) lanes.add(lane);
        if(lanes.size()!=expected.lanes().size())throw new IllegalStateException("FX automation ownership after rollback is ambiguous; inspect Undo.");
        return new NativeSweep.Owned(root,List.copyOf(lanes));
    }
}
