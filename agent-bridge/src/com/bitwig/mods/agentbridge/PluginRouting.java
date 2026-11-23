package com.bitwig.mods.agentbridge;

import bitwig.obf.aWX; // hosted plug-in load state
import bitwig.obf.jN; // native input selector
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.device.D3D; // advertised plug-in output
import com.bitwig.flt.document.core.master.device.Mv; // hosted plug-in
import com.bitwig.flt.document.core.master.device.R1c; // hosted processor
import com.bitwig.flt.document.core.master.device.b3K; // output chain collection
import com.bitwig.flt.document.core.master.device.hKs; // assigned plug-in output chain

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Routes hosted audio through the native plug-in's input selector and output chain collection. */
final class PluginRouting {
    private final Mv plugin;
    private final R1c processor;
    private final Function<Object, String> id;

    PluginRouting(Mv plugin, Function<Object, String> id) {
        this.plugin = plugin;
        this.processor = plugin.dcC();
        this.id = id;
    }

    Map<String, Object> read(CmH document, List<TrackRouting.Channel> channels) {
        var selector = sidechain();
        return fields("device_id", id.apply(plugin), "load_state", NativePlugins.loadState(processor),
                "sidechain", selector == null ? null : TrackRouting.sidechain(document, selector, channels),
                "output_buses", buses().stream().map(this::busInfo).toList(),
                "output_chains", chains().stream().map(this::chainInfo).toList());
    }

    void edit(CmH document, Arguments args, Supplier<List<TrackRouting.Channel>> channels) {
        if (plugin.zFd()) throw Arguments.invalid("This plug-in is read-only.");
        var operations = args.array("operations", 64);
        if (operations.isEmpty()) throw Arguments.invalid("Provide at least one routing operation.");
        for (var item : operations) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each routing operation must be an object.");
            var op = new Arguments(item.getAsJsonObject());
            switch (op.string("op")) {
                case "set_sidechain" -> {
                    op.only("op", "route_id");
                    requireLoaded();
                    var selector = sidechain();
                    if (selector == null) {
                        throw Arguments.invalid("This plug-in does not have an external sidechain input.");
                    }
                    TrackRouting.setSidechain(document, selector, channels.get(), op.string("route_id"));
                }
                case "add_output" -> {
                    op.only("op", "bus_id");
                    add(bus(op.string("bus_id")));
                }
                case "add_missing_outputs" -> {
                    op.only("op");
                    requireLoaded();
                    for (var bus : buses()) add(bus);
                }
                case "set_output" -> {
                    op.only("op", "chain_id", "bus_id");
                    var slot = chain(op.string("chain_id"));
                    if (slot.zFd()) throw Arguments.invalid("This output chain is read-only.");
                    var bus = bus(op.string("bus_id"));
                    var assigned = processor.Gef(bus.Bqk());
                    if (assigned == slot) continue;
                    if (assigned != null) throw Arguments.invalid("That output bus already has a chain.");
                    slot.MgQ(bus);
                    if (processor.Gef(bus.Bqk()) != slot) throw refused("assign the output bus");
                }
                case "remove_output" -> {
                    op.only("op", "chain_id");
                    var slot = chain(op.string("chain_id"));
                    if (slot.zFd()) throw Arguments.invalid("This output chain is read-only.");
                    container().Gef(slot, true);
                    if (container().LYs().contains(slot)) throw refused("remove the output chain");
                }
                default -> throw Arguments.invalid("Unknown plug-in routing operation: " + op.string("op"));
            }
        }
    }

    private void requireLoaded() {
        if (processor == null || processor.LYs() != aWX.BBg) {
            throw new RequestError("plugin_not_ready", "Plug-in state is " + NativePlugins.loadState(processor) + ".");
        }
    }

    private jN sidechain() {
        var port = processor == null || !processor.vce() ? null : processor.pDG(); // native sidechain widget eligibility
        return port == null ? null : port.DIi();
    }

    private b3K container() {
        return plugin.Uxd();
    }

    private List<D3D> buses() {
        if (processor == null) return List.of();
        var result = new ArrayList<D3D>();
        for (Object item : processor.dcC()) if (item instanceof D3D bus) result.add(bus);
        return result;
    }

    private List<hKs> chains() {
        var container = container();
        if (container == null) return List.of();
        var result = new ArrayList<hKs>();
        for (Object item : container.LYs()) if (item instanceof hKs slot) result.add(slot);
        return result;
    }

    private D3D bus(String busId) {
        requireLoaded();
        return buses().stream().filter(bus -> busId(bus).equals(busId)).findFirst()
                .orElseThrow(() -> missing("plug-in output bus", busId));
    }

    private hKs chain(String chainId) {
        return chains().stream().filter(slot -> id.apply(slot.YQe()).equals(chainId)).findFirst()
                .orElseThrow(() -> missing("plug-in output chain", chainId));
    }

    private void add(D3D bus) {
        if (processor.Gef(bus.Bqk()) != null) return;
        var slot = hKs.beI(bus);
        container().Bqk(slot);
        if (processor.Gef(bus.Bqk()) != slot) throw refused("add the output chain");
    }

    private Map<String, Object> busInfo(D3D bus) {
        var slot = processor.Gef(bus.Bqk());
        return fields("bus_id", busId(bus), "name", bus.beI(), "channel_indexes", bus.Bqk(),
                "chain_id", slot == null ? null : id.apply(slot.YQe()));
    }

    private Map<String, Object> chainInfo(hKs slot) {
        var bus = slot.daO();
        return fields("chain_id", id.apply(slot.YQe()), "name", slot.aH_(),
                "bus_id", bus == null ? null : busId(bus), "channel_indexes", slot.vws());
    }

    private static String busId(D3D bus) {
        return Arrays.stream(bus.Bqk()).mapToObj(Integer::toString).collect(Collectors.joining(",", "channels/", ""));
    }

    private static RequestError refused(String action) {
        return new RequestError("route_unconfirmed", "Bitwig did not " + action + ".");
    }
}
