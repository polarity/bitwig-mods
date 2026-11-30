package com.bitwig.mods.productionlogger;

import com.bitwig.extension.api.project.track.TrackGroup;
import com.bitwig.extension.api.project.track.TrackOrTrackGroup;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.device.SRR; // native device chain slot
import com.bitwig.flt.document.core.master.device.k3K; // native device chain
import com.bitwig.flt.document.core.master.device.sgH; // native device
import com.bitwig.flt.document.core.master.device.utt; // Bitwig device

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.ToLongFunction;

/** Walks the same native devices for activity capture and Grid snapshots. */
final class ProjectWalk {
    record TrackRef(long id, String name, List<String> group_path) {}
    record Slot(long owner_device_id, String owner_device_name, String name) {}

    interface Visitor {
        default void track(TrackOrTrackGroup track, TrackRef ref, Long group, String section, int index) {}
        void device(sgH device, TrackRef track, List<Slot> path, int index);
    }

    private final ToLongFunction<Object> id;
    private final Visitor visitor;
    private final Set<k3K> seenChains = Collections.newSetFromMap(new IdentityHashMap<>());

    private ProjectWalk(ToLongFunction<Object> id, Visitor visitor) {
        this.id = id;
        this.visitor = visitor;
    }

    static void read(ApiProject project, ToLongFunction<Object> id, Visitor visitor) {
        var walk = new ProjectWalk(id, visitor);
        TrackGroup root = project.getTrackGroup();
        walk.group(root, null, List.of());
        walk.track(root.masterTrack(), null, "master", 0, List.of());
    }

    private void group(TrackGroup group, Long parent, List<String> path) {
        int index = 0;
        for (Object item : group.mainTracks()) {
            if (!(item instanceof TrackOrTrackGroup track)) continue;
            var ref = track(track, parent, "main", index++, path);
            if (ref != null && track instanceof TrackGroup child) group(child, ref.id(), append(path, ref.name()));
        }
        index = 0;
        for (Object item : group.effectTracks()) {
            if (item instanceof TrackOrTrackGroup track) track(track, parent, "effect", index++, path);
        }
    }

    private TrackRef track(TrackOrTrackGroup track, Long group, String section, int index, List<String> path) {
        if (!(track instanceof ApiObject wrapper)) return null;
        var ref = new TrackRef(id.applyAsLong(wrapper.getTarget()), GridState.label(track.getTitle(), "Track"), path);
        visitor.track(track, ref, group, section, index);
        if (track.deviceChain() instanceof ApiObject chain && chain.getTarget() instanceof k3K model) {
            chain(model, ref, List.of());
        }
        return ref;
    }

    private void chain(k3K chain, TrackRef track, List<Slot> path) {
        if (!seenChains.add(chain)) return;
        List<?> devices = chain.IvP(); // native order used by ApiDeviceChain.getDevices()
        for (int index = 0; index < devices.size(); index++) {
            if (!(devices.get(index) instanceof sgH device)) continue;
            visitor.device(device, track, path, index);
            var layers = device.gru();
            if (layers != null) slots(layers.LYs(), device, track, path);
            if (!(device instanceof utt nativeDevice)) continue;
            for (String key : nativeDevice.iUU()) {
                var slots = nativeDevice.iUU(key);
                if (slots != null) slots(slots.LYs(), device, track, path);
            }
        }
    }

    private void slots(List<?> slots, sgH owner, TrackRef track, List<Slot> path) {
        for (Object item : slots) {
            if (!(item instanceof SRR slot) || slot.YQe() == null) continue;
            var location = new Slot(deviceId(owner, id), owner.af(), slot.aH_());
            chain(slot.YQe(), track, append(path, location));
        }
    }

    static long deviceId(sgH device, ToLongFunction<Object> id) {
        var canvas = device.Qnz();
        return id.applyAsLong(canvas == null ? device : canvas);
    }

    private static <T> List<T> append(List<T> prefix, T item) {
        List<T> result = new ArrayList<>(prefix);
        result.add(item);
        return result;
    }
}
