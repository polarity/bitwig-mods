package com.bitwig.mods.productionlogger;

import bitwig.obf.DKS; // Sampler resource slot
import bitwig.obf.KUZ; // single sample
import bitwig.obf.MMW; // multisample
import bitwig.obf.aG; // continuous modulation range
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.device.GoC; // Grid output port
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.document.core.master.device.aoy; // modulation output
import com.bitwig.flt.document.core.master.device.dr2; // modulation mapping
import com.bitwig.flt.document.core.master.device.nWI; // native Grid canvas
import com.bitwig.flt.document.core.master.device.sgH; // device
import com.bitwig.flt.document.core.master.device.utt; // Bitwig-native device
import com.bitwig.flt.packaging.core.SJF; // Bitwig device catalog

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.ToLongFunction;

import static com.bitwig.mods.productionlogger.GridEdit.*;
import static com.bitwig.mods.productionlogger.GridEdit.Module;
import static com.bitwig.mods.productionlogger.GridState.label;
import static com.bitwig.mods.productionlogger.ProjectWalk.deviceId;
import com.bitwig.mods.productionlogger.ProjectWalk.Slot;
import com.bitwig.mods.productionlogger.ProjectWalk.TrackRef;

/** Reads every Grid in the live project and returns plain data for the recording worker. */
record GridSnapshot(Grid grid, UUID device_uuid, String device_type, TrackRef track, List<Slot> chain_path,
                    int device_index, List<ModuleSnapshot> modules, List<Cable> cables,
                    List<Modulation> modulation_routes) {
    record ModuleSnapshot(Module module, Position position, int width, int height, List<PortInfo> inputs,
                          List<PortInfo> outputs, List<ParameterValue> parameters, String text,
                          List<ModulationOutput> modulation_outputs, List<SampleResource> sample_resources) {}
    record PortInfo(String id, String name) {}
    record ParameterValue(Parameter parameter, Value value) {}
    record Endpoint(long module_id, String port_id) {}
    record Cable(Endpoint from, Endpoint to) {}
    record SampleResource(String mode, String name, String path) {}
    record ModulationOutput(long id, String key) {}
    record ModulationTarget(Long grid_id, Long module_id, Long device_id, String parameter_id, String parameter_name) {}
    record Modulation(long source_module_id, long source_output_id, ModulationTarget target, Double amount,
                      Double normalized_depth, Long via_output_id) {}

    static List<GridSnapshot> read(CmH project, ToLongFunction<Object> id) {
        var snapshots = new ArrayList<GridSnapshot>();
        var api = new ApiProject(project);
        try {
            ProjectWalk.read(api, id, (device, track, path, index) -> {
                if (device instanceof utt nativeDevice && nativeDevice.Qnz() != null) {
                    snapshots.add(readGrid(nativeDevice, track, path, index, id));
                }
            });
        } finally {
            api.dispose();
        }
        return List.copyOf(snapshots);
    }

    private static GridSnapshot readGrid(utt device, TrackRef track, List<Slot> path, int index, ToLongFunction<Object> id) {
        nWI canvas = device.Qnz();
        var state = GridState.read(canvas, id);
        var modules = new ArrayList<ModuleSnapshot>();
        var mappings = new ArrayList<Modulation>();
        for (Object item : canvas.dvk()) {
            if (!(item instanceof ZFS module)) continue;
            var entry = state.modules().get(id.applyAsLong(module));
            var inputs = new ArrayList<PortInfo>();
            for (Object itemPort : module.vlg().toList()) {
                var port = state.inputs().get(itemPort).input();
                inputs.add(new PortInfo(port.port_id(), port.name()));
            }
            var outputs = new ArrayList<PortInfo>();
            for (Object itemPort : module.sBA().toList()) {
                var port = (GoC) itemPort;
                outputs.add(new PortInfo(port.az_(), label(port.mYH(), port.az_())));
            }
            var parameters = entry.parameters().entrySet().stream()
                    .map(parameter -> new ParameterValue(parameter.getKey(), parameter.getValue())).toList();
            var modulators = new ArrayList<ModulationOutput>();
            var samples = new ArrayList<SampleResource>();
            for (Object component : module.vUU().toList()) {
                if (component instanceof aoy output) {
                    long outputId = id.applyAsLong(output);
                    modulators.add(new ModulationOutput(outputId, output.az_()));
                    for (Object itemRoute : output.jTT()) {
                        if (itemRoute instanceof dr2 route) mappings.add(mapping(entry.label().id(), outputId, route, id));
                    }
                } else if (component instanceof DKS sampler) {
                    samples.add(sample(sampler));
                }
            }
            modules.add(new ModuleSnapshot(entry.label(), entry.position(), module.IvP(), module.CtA(),
                    inputs, outputs, parameters, entry.text(), modulators, samples));
        }
        var cables = state.inputs().values().stream().filter(connection -> connection.source() != null)
                .map(connection -> new Cable(endpoint(connection.source()), endpoint(connection.input()))).toList();
        UUID uuid = device.beI();
        var type = uuid == null ? null : SJF.Gef(uuid);
        return new GridSnapshot(state.grid(), uuid, type == null ? null : type.Gef(), track, path, index,
                modules, cables, mappings);
    }

    private static Endpoint endpoint(Port port) {
        return new Endpoint(port.module().id(), port.port_id());
    }

    private static Modulation mapping(long moduleId, long outputId, dr2 route, ToLongFunction<Object> id) {
        var address = route.cCV();
        var atom = address.neH();
        ModulationTarget target = null;
        if (atom != null) {
            if (atom.BBg(ZFS.class) instanceof ZFS module && module.L_() instanceof nWI canvas) {
                target = new ModulationTarget(id.applyAsLong(canvas), id.applyAsLong(module), null, atom.aH_(), atom.Bqd());
            } else if (atom.BBg(sgH.class) instanceof sgH device) {
                target = new ModulationTarget(null, null, deviceId(device, id), atom.az_(), atom.Bqd());
            }
        }
        double amount = route.byf();
        Double depth = address.LYs() instanceof aG range && range.UIe() > 0 ? finite(amount / range.UIe()) : null;
        var via = route.ogS();
        Long viaId = via == null || via.BBg() == null ? null : id.applyAsLong(via.BBg());
        return new Modulation(moduleId, outputId, target, finite(amount), depth, viaId);
    }

    private static SampleResource sample(DKS sampler) {
        var resource = sampler.ccv();
        if (resource == null) return new SampleResource("empty", null, null);
        if (resource instanceof KUZ single) {
            var sample = single.IKw();
            var file = sample == null ? null : sample.tWW();
            return new SampleResource("single", resource.bN_(), file == null ? null : file.getAbsolutePath());
        }
        return new SampleResource(resource instanceof MMW ? "multisample" : "other", resource.bN_(), null);
    }

    private static Double finite(double value) { return Double.isFinite(value) ? value : null; }
}
