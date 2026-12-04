package com.bitwig.mods.sampleclusters;

import bitwig.obf.DKS;
import bitwig.obf.aIt;
import bitwig.obf.drf;
import com.bitwig.flt.app.Hvv;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiDrumPads;
import com.bitwig.flt.document.api.document.ApiSamplerResourceComponent;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.dEy;
import com.bitwig.flt.document.core.master.device.utt;
import com.bitwig.flt.document.core.master.device.dZe;
import com.bitwig.flt.document.core.master.device.SRR;
import com.bitwig.flt.document.core.master.device.beU;
import com.bitwig.flt.document.core.master.device.YVC;
import com.bitwig.flt.packaging.core.SJF;
import com.bitwig.flt.packaging.core.odK;
import com.bitwig.extension.api.project.mixer.DeviceChain;
import com.bitwig.extension.api.project.mixer.NativeDevice;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Adds new tracks only, inside one native Undo transaction. */
final class PackInsertion {
    record Sample(String role, int note, java.nio.file.Path path) { }

    static void create(List<Sample> samples, boolean kit, Consumer<String> done) {
        var app = Hvv.mEL(); var window = app == null ? null : app.LRq();
        var tab = window == null ? null : window.DYQ();
        if (tab == null || !(tab.Anf() instanceof CmH document)) { done.accept("Open a Bitwig project first"); return; }
        if (samples.isEmpty()) { done.accept("No filled slots: generate a pack first"); return; }
        // Freeze original file identities before entering the document queue.
        List<Sample> frozen = List.copyOf(samples);
        document.waj().asyncExec(() -> {
            String result;
            try {
                for (var sample : frozen) if (!Files.isRegularFile(sample.path))
                    throw new IllegalStateException("Sample unavailable: " + sample.path.getFileName());
                var project = new ApiProject(document);
                var samplerId = device("Sampler"); var machineId = kit ? device("Drum Machine") : null;
                var undo = new dEy();
                if (document.Wtv().Hqm().Gef() || !undo.beI(document, kit ? "Sample Clusters: Create Drum Machine" : "Sample Clusters: Create Sampler"))
                    throw new IllegalStateException("Finish the current Bitwig edit first");
                try {
                    var manager=document.Wtv();
                    var pending=manager.y3f();
                    if(pending==null)throw new IllegalStateException("No pending Undo transaction");
                    project.runAsOneModification(() -> {
                        try {
                        var track = project.getFactory().createInstrumentTrack();
                        track.setTitle(kit ? "Sample Clusters Kit" : frozen.getFirst().role + " · " + frozen.getFirst().path.getFileName());
                        // Build detached content first. Failure before attachment leaves the project intact.
                        try {
                            if (kit) {
                                var machine = add(project, track.deviceChain(), machineId);
                                var bank = component(machine, aIt.class);
                                for (var sample : frozen) {
                                    var pad = new ApiDrumPads(bank).getDrumPad(sample.note);
                                    pad.setName(sample.role);
                                    load(project, add(project, pad.getDeviceChain(), samplerId), sample);
                                }
                            } else load(project, add(project, track.deviceChain(), samplerId), frozen.getFirst());
                            project.getTrackGroup().addMainTrack(track);
                        } catch (RuntimeException | LinkageError failure) {
                            // The new track is still detached. Never undo the user's previous operation.
                            throw failure;
                        }
                        } catch(RuntimeException|LinkageError|AssertionError failure) {
                            while(pending.LYs()){pending.BCC();manager.jTs();}
                            pending.iMb=true;
                            throw failure;
                        }
                    });
                } finally { undo.Gef(); }
                result = kit ? "Created Drum Machine · " + frozen.size() + " populated pads" : "Created Sampler · " + frozen.getFirst().role;
            } catch (Exception | LinkageError | AssertionError failure) { result = "Creation failed: " + failure.getMessage(); }
            String message = result;
            drf.EO().asyncExec(() -> done.accept(message));
        });
    }
    private static UUID device(String name) {
        for (Object item : SJF.beI()) if (item instanceof odK entry && name.equals(entry.Gef())) return entry.beI();
        throw new IllegalStateException(name + " is unavailable");
    }
    private static NativeDevice add(ApiProject project, DeviceChain chain, UUID id) {
        var device = project.getFactory().createNativeDevice(id);
        if (device == null) throw new IllegalStateException("Native device unavailable");
        chain.addDevice(chain.getDevices().size(), device);
        return device;
    }
    private static void load(ApiProject project, NativeDevice device, Sample sample) {
        var reference = project.getFactory().createSampleReferenceForLocalFile(sample.path.toFile());
        if (reference == null || reference.getDurationInSeconds() <= 0) throw new IllegalStateException("Unreadable " + sample.path);
        var loaded = new ApiSamplerResourceComponent(component(device, DKS.class)).loadSample(reference, false);
        if (loaded == null) throw new IllegalStateException("Could not load " + sample.path);
    }
    private static <T> T component(NativeDevice api, Class<T> type) {
        if (!(api instanceof ApiObject wrapper) || !(wrapper.getTarget() instanceof utt device))
            throw new IllegalStateException("Native device required");
        var pending = new ArrayList<Object>(); pending.add(device.edx());
        var seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < pending.size(); i++) {
            Object item = pending.get(i);
            if (item == null || !seen.add(item)) continue;
            if (type.isInstance(item)) return type.cast(item);
            if (item instanceof dZe container && !(item instanceof SRR || item instanceof beU || item instanceof YVC)) pending.addAll(container.ogS());
        }
        throw new IllegalStateException("Missing " + type.getSimpleName() + " component");
    }
}
