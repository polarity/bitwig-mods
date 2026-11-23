package com.bitwig.mods.agentbridge;

import com.bitwig.base.async.Pv;
import com.bitwig.extension.api.project.mixer.Device;
import com.bitwig.extension.api.project.mixer.DeviceChain;
import com.bitwig.flt.document.api.document.ApiDeviceChain;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.device.KFW; // parallel chain container
import com.bitwig.flt.document.core.master.device.Mv; // hosted plug-in
import com.bitwig.flt.document.core.master.device.SRR; // nested chain slot
import com.bitwig.flt.document.core.master.device.hKs; // plug-in output chain slot
import com.bitwig.flt.document.core.master.device.k3K; // native device chain
import com.bitwig.flt.document.core.master.device.sgH; // native device
import com.bitwig.flt.document.core.master.device.utt; // Bitwig-native device
import com.bitwig.ramona.core.IqI;
import com.bitwig.ramona.core.m1k; // checks whether native document objects can be moved in place
import com.bitwig.ramona.core.ytz;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Resolves ordered device chains inside one track, including Bitwig's empty native slots. */
final class DeviceChains {
    record Chain(DeviceChain api, k3K model, String name, sgH owner) {}
    record Entry(Device api, sgH model, Chain chain, int index) {}

    private final Chain root;
    private final Function<Object, String> id;

    DeviceChains(DeviceChain root, Function<Object, String> id) {
        if (!(root instanceof ApiObject api) || !(api.getTarget() instanceof k3K model)) {
            throw Arguments.invalid("The track has no native device chain.");
        }
        this.root = new Chain(root, model, "Track", null);
        this.id = id;
    }

    Chain chain(Arguments args, String key) {
        if (!args.has(key)) return root;
        String chainId = args.string(key);
        return allChains(root).stream().filter(chain -> id.apply(chain.model()).equals(chainId))
                .findFirst().orElseThrow(() -> missing("device chain", chainId));
    }

    Entry device(String deviceId) {
        for (Chain chain : allChains(root)) {
            for (Entry entry : entries(chain)) if (id.apply(entry.model()).equals(deviceId)) return entry;
        }
        throw missing("device", deviceId);
    }

    Map<String, Object> tree(Function<Device, Map<String, Object>> info) {
        return chainInfo(root, info);
    }

    List<TrackRouting.PluginTap> pluginTaps() {
        var result = new ArrayList<TrackRouting.PluginTap>();
        for (Chain chain : allChains(root)) {
            if (chain.owner() instanceof Mv && chain.model().L_() instanceof hKs slot
                    && slot.daO() != null && slot.qGB() != null) {
                String chainId = id.apply(chain.model());
                var mixer = slot.qGB();
                result.add(new TrackRouting.PluginTap(chainId + "/pre_fader", chain.name() + " · Pre Fader", mixer.odI()));
                result.add(new TrackRouting.PluginTap(chainId + "/post_fader", chain.name() + " · Post Fader", mixer.oHY()));
            }
        }
        return result;
    }

    Map<String, Object> addLayer(Entry parent, String name, Function<Device, Map<String, Object>> info) {
        if (!(parent.model().gru() instanceof KFW container)) {
            throw Arguments.invalid("Choose a native device with a parallel layer container.");
        }
        SRR layer = SRR.qaW();
        container.Bqk(layer);
        if (name != null) layer.byf(name);
        return chainInfo(wrap(layer, parent.model()), info);
    }

    Object move(CmH document, Entry source, Chain destination, int index) {
        boolean same = source.chain().model() == destination.model();
        if (source.model().zFd() || destination.model().zFd()) {
            throw Arguments.invalid("This device or destination chain is read-only.");
        }
        for (ytz owner = destination.model(); owner != null; owner = owner.L_()) {
            if (owner == source.model()) throw Arguments.invalid("A device cannot move into its own child chain.");
        }
        if (!m1k.beI((IqI) source.model(), (IqI) destination.model())) {
            throw Arguments.invalid("Bitwig cannot move this device in place to the selected chain.");
        }
        if (same && index == source.index()) return moved(source, destination, index);
        int insertion = same && index > source.index() ? index + 1 : index;
        var result = new CompletableFuture<Object>();
        // The same operation as Bitwig's native device move preserves references and owns the Undo step.
        destination.model().BBg(List.of(source.model()), insertion, false, new Pv() {
            @Override public void taskCompleted() {
                document.waj().asyncExec(() -> {
                    try {
                        if (destination.model().IvP().indexOf(source.model()) != index) {
                            throw new RequestError("device_move_refused", "Bitwig did not move the device to that position.");
                        }
                        result.complete(moved(source, destination, index));
                    } catch (Throwable failure) {
                        result.completeExceptionally(failure);
                    }
                });
            }

            @Override public void beI(Exception failure) {
                AgentBridge.MOD.log("could not move device", failure);
                result.completeExceptionally(new RequestError("device_move_failed", "Bitwig could not move the device."));
            }
        });
        return result;
    }

    private Map<String, Object> moved(Entry source, Chain destination, int index) {
        return fields("device_id", id.apply(source.model()), "chain_id", id.apply(destination.model()), "index", index);
    }

    private Map<String, Object> chainInfo(Chain chain, Function<Device, Map<String, Object>> info) {
        var devices = new ArrayList<Object>();
        for (Entry entry : entries(chain)) {
            var details = info.apply(entry.api());
            details.put("index", entry.index());
            details.put("chains", children(entry.model()).stream().map(child -> chainInfo(child, info)).toList());
            devices.add(details);
        }
        return fields("id", id.apply(chain.model()), "name", chain.name(),
                "owner_device_id", chain.owner() == null ? null : id.apply(chain.owner()), "devices", devices);
    }

    private List<Chain> allChains(Chain first) {
        var chains = new ArrayList<Chain>();
        chains.add(first);
        for (int i = 0; i < chains.size(); i++) {
            for (Entry entry : entries(chains.get(i))) chains.addAll(children(entry.model()));
        }
        return chains;
    }

    private List<Chain> children(sgH device) {
        var result = new ArrayList<Chain>();
        if (device.gru() != null) {
            appendSlots(result, device, device.gru().LYs());
        }
        if (device instanceof utt nativeDevice) {
            for (String key : nativeDevice.iUU()) {
                var slot = nativeDevice.iUU(key);
                if (slot != null) appendSlots(result, device, slot.LYs());
            }
        }
        return result;
    }

    private void appendSlots(List<Chain> result, sgH device, List<?> slots) {
        for (Object item : slots) {
            if (item instanceof SRR slot && slot.YQe() != null
                    && result.stream().noneMatch(chain -> chain.model() == slot.YQe())) {
                result.add(wrap(slot, device));
            }
        }
    }

    private Chain wrap(SRR slot, sgH owner) {
        var model = slot.YQe();
        return new Chain((ApiDeviceChain) ((ApiObject) root.api()).wrap(model, ApiDeviceChain.class),
                model, slot.aH_(), owner);
    }

    private static List<Entry> entries(Chain chain) {
        var result = new ArrayList<Entry>();
        var devices = chain.api().getDevices();
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i) instanceof Device device && device instanceof ApiObject wrapper
                    && wrapper.getTarget() instanceof sgH model) {
                result.add(new Entry(device, model, chain, i));
            }
        }
        return result;
    }
}
