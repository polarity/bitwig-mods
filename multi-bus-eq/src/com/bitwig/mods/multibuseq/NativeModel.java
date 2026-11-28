package com.bitwig.mods.multibuseq;

import bitwig.obf.iok; // native color
import bitwig.obf.xJo; // audio channel of a track or group
import com.bitwig.extension.api.project.mixer.Device;
import com.bitwig.extension.api.project.track.Channel;
import com.bitwig.extension.api.project.track.TrackGroup;
import com.bitwig.extension.api.project.track.TrackOrTrackGroup;
import com.bitwig.flt.document.api.document.ApiModificationProcessor;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.iface.RYd; // channel identity and native color
import com.bitwig.flt.document.core.master.IOJ; // named Undo transaction
import com.bitwig.flt.document.core.master.g2L; // project document
import com.bitwig.flt.document.core.master.device.AxS; // native device instance
import com.bitwig.flt.document.core.master.device.xlG; // common device
import com.bitwig.flt.packaging.core.Wkj; // stock device catalog, including the EQ-5 UUID
import com.bitwig.ramona.core.Dgc; // owned object reference
import com.bitwig.ramona.core.bnq; // owned object list
import com.bitwig.ramona.core.oDc; // document object
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.function.BiConsumer;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Direct native model access. No controller extension, network service or routing edits. */
final class NativeModel implements AutoCloseable {
    static final iok NEUTRAL = iok.cfM(166, 169, 172);
    static iok displayColor(iok color) {
        return color == null || color.Ucl() == 0 || (color.qoU() & 0xffffff) == 0 ? NEUTRAL : color;
    }
    record Bus(Channel api, RYd nativeChannel, String name, boolean suggested) {
        UUID id() { return nativeChannel.kFU(); }
        iok color() { return displayColor(nativeChannel.BDm().cfM()); }
    }
    record Equalizer(AxS model, String label) { UUID id() { return model.kFU(); } }
    final g2L project;
    final ApiProject api;
    NativeModel(g2L project) { this.project = project; this.api = new ApiProject(project); }

    List<Bus> buses() {
        var result = new ArrayList<Bus>();
        var root = api.getTrackGroup();
        Object destination = target(root.masterTrack().audioDestination());
        collect(root, destination, result, 0);
        add(root.masterTrack(), "Master", false, result);
        return result;
    }
    private void collect(TrackGroup group, Object masterDestination, List<Bus> into, int depth) {
        if (depth > 64) throw new IllegalStateException("Track hierarchy is too deep");
        for (Object item : group.mainTracks()) {
            if (item instanceof TrackGroup child) {
                var track = child.asTrack();
                boolean direct = masterDestination != null && masterDestination == target(track.destinationSelector().getDestination());
                add(track, child.getTitle(), direct, into);
                collect(child, masterDestination, into, depth + 1);
            } else if (item instanceof TrackOrTrackGroup track) add(track.asTrack(), track.getTitle(), false, into);
        }
        for (Object item : group.effectTracks()) if (item instanceof Channel track) add(track, track.getTitle(), false, into);
    }
    private void add(Channel api, String name, boolean suggested, List<Bus> into) {
        if (target(api) instanceof RYd channel && into.stream().noneMatch(bus -> bus.id().equals(channel.kFU()))) into.add(new Bus(api, channel, name, suggested));
    }
    static Object target(Object object) { return object instanceof ApiObject wrapper ? wrapper.getTarget() : null; }
    boolean attached(oDc device) {
        for (oDc parent = device; parent != null; parent = parent.K_()) if (parent == project) return true;
        return false;
    }
    /** Restore specific saved identities. A moved EQ may no longer be under its saved track. */
    void restore(List<Bus> buses, List<Connections.Entry> entries, BiConsumer<Bus, List<Equalizer>> found) {
        var tracks = new HashSet<UUID>();
        var missing = new HashSet<UUID>();
        for (var entry : entries) { tracks.add(entry.track()); missing.add(entry.device()); }
        for (boolean savedTrack : new boolean[]{true, false}) {
            for (var bus : buses) {
                if (missing.isEmpty()) return;
                if (tracks.contains(bus.id()) != savedTrack) continue;
                var eqs = equalizers(bus);
                if (eqs.stream().noneMatch(eq -> missing.contains(eq.id()))) continue;
                found.accept(bus, eqs);
                for (var eq : eqs) missing.remove(eq.id());
            }
        }
    }
    List<Equalizer> equalizers(Bus bus) {
        var result = new ArrayList<Equalizer>();
        Set<oDc> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object candidate : bus.api().deviceChain().getDevices()) {
            if (target(candidate) instanceof xlG device) walk(device, seen, result, 0);
        }
        return result;
    }
    private void walk(oDc object, Set<oDc> seen, List<Equalizer> into, int depth) {
        if (!seen.add(object)) return;
        if (depth > 64 || seen.size() > 32768) throw new IllegalStateException("Device tree is too large");
        if (object instanceof AxS device && Wkj.OzW.equals(device.cfM())) {
            into.add(new Equalizer(device, device.aG_()));
        }
        for (Object field : object.upC()) if (field instanceof bnq list) for (int i = 0; i < list.MRY(); i++) {
            if (list.Hnt(i) instanceof oDc child && child.K_() == object) walk(child, seen, into, depth + 1);
        }
        for (Object field : object.CXm()) if (field instanceof Dgc reference && reference.getValue() instanceof oDc child && child.K_() == object) walk(child, seen, into, depth + 1);
    }
    Connections connections() { return Connections.decode(ProjectStorage.read(project)); }
    void toggle(Bus bus, Equalizer existing) {
        Connections before = connections();
        if (existing == null || !attached(existing.model()) || equalizers(bus).stream().noneMatch(eq -> eq.model() == existing.model())) throw new IllegalArgumentException("The chosen EQ-5 is no longer on this track");
        if (before.entries().stream().anyMatch(entry -> entry.device().equals(existing.id()))) disconnect(existing.id());
        else edit("Add EQ to Multi Bus EQ", before.connect(new Connections.Entry(bus.id(), existing.id(), bus.name(), true)));
    }
    void disconnect(UUID device) { edit("Remove EQ from Multi Bus EQ", connections().remove(device)); }
    void visibility(UUID device) { edit("Show or Hide EQ Curve", connections().visibility(device)); }
    void spectrum(UUID device) { edit("Show or Hide EQ Spectrum", connections().spectrum(device)); }
    void unlink(UUID device) { edit("Unlink Inverse EQs", connections().unlink(device)); }
    void link(Equalizer source, Equalizer target) {
        AxS from = source.model(), to = target.model();
        if (!attached(from) || !attached(to)) throw new IllegalArgumentException("An EQ is missing");
        InverseLinks.validate(from);
        Connections after = connections().link(source.id(), target.id());
        transaction("Link Inverse EQs", () -> InverseLinks.suspended(project, () -> {
            InverseLinks.copy(from, to);
            ProjectStorage.write(project, after);
        }));
    }
    private void edit(String label, Connections after) { transaction(label, () -> ProjectStorage.write(project, after)); }
    void transaction(String label, Runnable edit) {
        IOJ change = new IOJ();
        if (!change.cfM(project, label)) throw new IllegalStateException("Bitwig refused the Undo step");
        Throwable[] failure = {null};
        try {
            ApiModificationProcessor.modify(() -> {
                try { edit.run(); } catch (RuntimeException | LinkageError error) { failure[0] = error; }
            });
        } finally {
            if (!change.MRY()) throw new IllegalStateException("Bitwig refused to finish the Undo step", failure[0]);
        }
        if (failure[0] instanceof RuntimeException error) throw error;
        if (failure[0] instanceof LinkageError error) throw error;
    }
    @Override public void close() { api.dispose(); }
}
