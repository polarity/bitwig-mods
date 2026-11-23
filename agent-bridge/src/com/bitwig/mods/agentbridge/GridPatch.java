package com.bitwig.mods.agentbridge;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.cbF; // native Boolean parameter atom
import bitwig.obf.lpr; // native indexed parameter atom
import bitwig.obf.xdh; // native continuous parameter atom
import com.bitwig.base.geom.Mlq; // native integer rectangle
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.GoC; // Grid output
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.document.core.master.device.aII; // Grid input
import com.bitwig.flt.document.core.master.device.aoy; // native modulation output
import com.bitwig.flt.document.core.master.device.dr2; // native modulation route
import com.bitwig.flt.document.core.master.device.nWI; // module grid document
import com.bitwig.flt.document.core.master.device.utt; // native device
import com.bitwig.flt.document.core.master.device.wh2; // auxiliary device in a grid
import com.bitwig.flt.packaging.core.SJF; // native module definitions
import com.bitwig.flt.packaging.core.odK; // native catalog entry
import com.google.gson.JsonArray;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Reads and edits the live graph of one native Grid device. */
final class GridPatch {
    private static final int MAX_COORDINATE = 32_000;
    private final nWI grid;
    private final String deviceId;
    private final Function<Object, String> id;
    private final BiFunction<String, String, PES> deviceParameter;
    private final utt device;

    GridPatch(utt device, Function<Object, String> id, BiFunction<String, String, PES> deviceParameter) {
        this.grid = device.Qnz();
        if (grid == null) throw new RequestError("not_grid_device", "Choose a device with a Grid module canvas.");
        this.device = device;
        this.id = id;
        this.deviceParameter = deviceParameter;
        this.deviceId = id.apply(device);
    }

    static Object catalog(Arguments args) {
        args.only("query", "offset", "limit");
        String query = args.string("query", "").toLowerCase(Locale.ROOT);
        int offset = args.integer("offset", 0, Integer.MAX_VALUE - 256, 0);
        int limit = args.integer("limit", 1, 256, 64);
        var modules = new ArrayList<odK>();
        for (Object item : SJF.beI()) {
            if (item instanceof odK module && isModule(module)
                    && module.Gef().toLowerCase(Locale.ROOT).contains(query)) modules.add(module);
        }
        modules.sort(Comparator.comparing(odK::Gef, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(odK::beI));
        var items = new ArrayList<Map<String, Object>>();
        for (int i = offset; i < Math.min(offset + limit, modules.size()); i++) {
            odK module = modules.get(i);
            items.add(fields("name", module.Gef(), "module_uuid", module.beI().toString()));
        }
        return fields("items", items, "total", modules.size(), "offset", offset);
    }

    Map<String, Object> read() {
        var modules = modules();
        var descriptions = new ArrayList<Map<String, Object>>();
        var outputs = new IdentityHashMap<GoC, Map<String, Object>>();
        var routes = new ArrayList<Map<String, Object>>();
        for (ZFS module : modules) {
            String moduleId = id.apply(module);
            var ins = inputs(module).map(port -> fields("id", port.az_(), "name", port.beI())).toList();
            var outs = new ArrayList<Map<String, Object>>();
            outputs(module).forEach(port -> {
                outs.add(fields("id", port.az_(), "name", port.mYH()));
                outputs.put(port, endpoint(moduleId, port.az_()));
            });
            var details = fields("id", moduleId, "module_uuid", module.p1J().beI(), "name", module.af(),
                    "x", module.MgQ(), "y", module.unz(), "width", module.IvP(), "height", module.CtA(),
                    "inputs", ins, "outputs", outs,
                    "parameters", parameters(module).map(GridPatch::parameterInfo).toList());
            var modulationOutputs = new ArrayList<Map<String, Object>>();
            for (aoy output : modulationOutputs(module)) {
                String outputId = id.apply(output);
                modulationOutputs.add(fields("id", outputId, "key", output.az_()));
                for (dr2 route : NativeModulation.routes(output)) {
                    var info = NativeModulation.routeInfo(route, id);
                    info.put("source_module_id", moduleId);
                    info.put("source_output_id", outputId);
                    var atom = route.cCV().neH();
                    if (atom != null && atom.BBg(ZFS.class) instanceof ZFS target) {
                        info.put("target_module_id", id.apply(target));
                        info.put("target_parameter_id", atom.aH_());
                    }
                    routes.add(info);
                }
            }
            if (!modulationOutputs.isEmpty()) details.put("modulation_outputs", modulationOutputs);
            var sampler = GridSamples.read(module);
            if (sampler != null) details.put("sampler", sampler);
            descriptions.add(details);
        }
        var cables = new ArrayList<Map<String, Object>>();
        for (ZFS module : modules) {
            inputs(module).forEach(port -> {
                var source = outputs.get(port.GKF()); // native input's connected output
                if (source != null) cables.add(fields("from", source, "to", endpoint(id.apply(module), port.az_())));
            });
        }
        return fields("device_id", deviceId, "modules", descriptions, "cables", cables, "modulation_routes", routes);
    }

    Map<String, Object> edit(JsonArray operations) {
        if (device.zFd()) throw Arguments.invalid("This Grid device is read-only.");
        var aliases = new LinkedHashMap<String, ZFS>();
        for (var item : operations) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each Grid operation must be an object.");
            var op = new Arguments(item.getAsJsonObject());
            switch (op.string("op")) {
                case "add_module" -> add(op, aliases);
                case "move_module" -> move(op, aliases);
                case "remove_module" -> remove(op, aliases);
                case "connect" -> connect(op, aliases);
                case "disconnect" -> disconnect(op, aliases);
                case "set_parameter" -> setParameter(op, aliases);
                case "set_modulation" -> setModulation(op, aliases);
                case "delete_modulation" -> deleteModulation(op);
                case "set_sample" -> {
                    op.only("op", "module_id", "path");
                    GridSamples.set(module(op.string("module_id"), aliases), op.string("path"));
                }
                case "clear_sample" -> {
                    op.only("op", "module_id");
                    GridSamples.clear(module(op.string("module_id"), aliases));
                }
                default -> throw Arguments.invalid("Unknown Grid operation: " + op.string("op"));
            }
        }
        var added = new LinkedHashMap<String, String>();
        aliases.forEach((alias, module) -> {
            if (grid.dvk().contains(module)) added.put(alias, id.apply(module));
        });
        var result = read();
        result.put("module_ids", added);
        return result;
    }

    void clear() {
        for (ZFS module : modules()) remove(module);
    }

    private void add(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "ref", "module_uuid", "x", "y");
        String alias = op.string("ref");
        if (!alias.matches("\\$[a-zA-Z][a-zA-Z0-9_-]{0,63}") || aliases.containsKey(alias)) {
            throw Arguments.invalid("ref must be a unique alias beginning with $ and a letter.");
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(op.string("module_uuid"));
        } catch (IllegalArgumentException failure) {
            throw Arguments.invalid("module_uuid must be a UUID from grid_module_catalog.");
        }
        odK definition = SJF.Gef(uuid);
        if (definition == null || !isModule(definition)) throw missing("Grid module type", uuid.toString());
        int x = coordinate(op, "x");
        int y = coordinate(op, "y");
        ZFS module;
        try {
            module = ZFS.Bqk(uuid); // instantiate Bitwig's own registered module definition
        } catch (Exception failure) {
            AgentBridge.MOD.log("could not load Grid module " + uuid, failure);
            throw new RequestError("grid_module_unavailable", "Bitwig could not load that Grid module.");
        }
        place(module, x, y);
        grid.MgQ((wh2) module); // attach at the end of the live module collection
        if (!grid.dvk().contains(module)) throw unconfirmed("add the module");
        aliases.put(alias, module);
    }

    private void move(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "module_id", "x", "y");
        place(module(op.string("module_id"), aliases), coordinate(op, "x"), coordinate(op, "y"));
    }

    private void place(ZFS module, int x, int y) {
        var bounds = new Mlq(x, y, module.IvP(), module.CtA());
        for (ZFS other : modules()) {
            if (other != module && other.WYl().beI(bounds)) {
                throw new RequestError("grid_module_overlap", "The requested module position overlaps " + id.apply(other) + ".");
            }
        }
        module.sCA(x); // horizontal canvas coordinate
        module.Heb(y); // vertical canvas coordinate
        if (module.MgQ() != x || module.unz() != y) throw unconfirmed("position the module");
    }

    private void remove(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "module_id");
        ZFS module = module(op.string("module_id"), aliases);
        if (DeviceSlots.isFixedModule(device, module)) {
            throw DeviceSlots.fixedModuleError(device); // removal would shift the modules the panel addresses by position
        }
        remove(module);
    }

    private void remove(ZFS module) {
        grid.beI((wh2) module); // native removal can reconnect compatible neighbors
        if (grid.dvk().contains(module)) throw unconfirmed("remove the module");
    }

    private void connect(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "from", "to", "replace");
        var from = new Arguments(op.object("from"));
        from.only("module_id", "port_id");
        ZFS source = module(from.string("module_id"), aliases);
        String outputId = from.string("port_id");
        GoC output = port(outputs(source).filter(candidate -> Objects.equals(candidate.az_(), outputId)), outputId);
        aII input = input(op, aliases);
        if (input.GKF() == output) return;
        boolean replace = op.has("replace") && op.bool("replace");
        if (input.GKF() != null && !replace) {
            throw new RequestError("grid_input_connected", "The input is already connected. Set replace or disconnect it first.");
        }
        input.Gef(output); // native connection atom, grouped by the bridge's existing Undo transaction
        if (input.GKF() != output) throw unconfirmed("connect the cable");
    }

    private void disconnect(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "to");
        aII input = input(op, aliases);
        input.Gef((GoC) null);
        if (input.GKF() != null) throw unconfirmed("disconnect the cable");
    }

    private aII input(Arguments op, Map<String, ZFS> aliases) {
        var to = new Arguments(op.object("to"));
        to.only("module_id", "port_id");
        ZFS target = module(to.string("module_id"), aliases);
        String inputId = to.string("port_id");
        return port(inputs(target).filter(candidate -> Objects.equals(candidate.az_(), inputId)), inputId);
    }

    private void setParameter(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "module_id", "parameter_id", "value");
        ZFS module = module(op.string("module_id"), aliases);
        switch (parameter(module, op.string("parameter_id"))) {
            case xdh value -> value.d_(value.XdI().Gef(op.number("value", 0, 1)));
            case cbF value -> value.Gef(op.bool("value"));
            case lpr value -> {
                var range = value.pKg();
                int index = op.integer("value", 0, range.ymo() - 1);
                value.Gef(range.Bqk(index).beI());
            }
            default -> throw new IllegalStateException("Unexpected Grid parameter type.");
        }
    }

    private void setModulation(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "source_module_id", "output_id", "target_module_id", "target_device_id", "parameter_id", "depth");
        if (op.has("target_module_id") == op.has("target_device_id")) {
            throw Arguments.invalid("Choose target_module_id or target_device_id.");
        }
        var source = module(op.string("source_module_id"), aliases);
        var outputs = modulationOutputs(source);
        aoy output;
        if (op.has("output_id")) {
            String outputId = op.string("output_id");
            output = outputs.stream().filter(item -> id.apply(item).equals(outputId)).findFirst()
                    .orElseThrow(() -> missing("Grid modulation output", outputId));
        } else {
            if (outputs.isEmpty()) throw Arguments.invalid("The source module has no modulation output.");
            if (outputs.size() != 1) throw Arguments.invalid("Choose an output_id from grid_get.");
            output = outputs.getFirst();
        }
        String parameterId = op.string("parameter_id");
        PES address = op.has("target_module_id")
                ? PES.beI(parameter(module(op.string("target_module_id"), aliases), parameterId))
                : deviceParameter.apply(op.string("target_device_id"), parameterId);
        NativeModulation.setRoute(output, address, op.number("depth", -1, 1)).get();
    }

    private void deleteModulation(Arguments op) {
        op.only("op", "route_id");
        String routeId = op.string("route_id");
        for (ZFS module : modules()) {
            for (aoy output : modulationOutputs(module)) {
                for (dr2 route : NativeModulation.routes(output)) {
                    if (id.apply(route).equals(routeId)) {
                        NativeModulation.deleteRoute(output, route);
                        return;
                    }
                }
            }
        }
        throw missing("Grid modulation mapping", routeId);
    }

    private static Ae2 parameter(ZFS module, String parameterId) {
        var matches = parameters(module).filter(atom -> parameterId.equals(atom.aH_())).limit(2).toList();
        if (matches.isEmpty()) throw missing("Grid parameter", parameterId);
        if (matches.size() > 1) throw Arguments.invalid("The Grid parameter ID is ambiguous.");
        return matches.getFirst();
    }

    private static List<aoy> modulationOutputs(ZFS module) {
        List<?> components = module.vUU().toList();
        return components.stream().filter(aoy.class::isInstance).map(aoy.class::cast).toList();
    }

    private ZFS module(String moduleId, Map<String, ZFS> aliases) {
        if (moduleId.startsWith("$")) {
            ZFS added = aliases.get(moduleId);
            if (added != null && grid.dvk().contains(added)) return added;
        } else {
            for (ZFS module : modules()) if (id.apply(module).equals(moduleId)) return module;
        }
        throw missing("Grid module", moduleId);
    }

    private List<ZFS> modules() {
        var modules = new ArrayList<ZFS>();
        for (Object item : grid.dvk()) if (item instanceof ZFS module) modules.add(module);
        return modules;
    }

    @SuppressWarnings("unchecked") // Bitwig declares these streams raw, but casts each native port internally.
    private static Stream<aII> inputs(ZFS module) { return module.vlg(); }

    @SuppressWarnings("unchecked")
    private static Stream<GoC> outputs(ZFS module) { return module.sBA(); }

    private static Stream<Ae2> parameters(ZFS module) {
        var atoms = new ArrayList<Ae2>();
        for (Object item : module.vUU().toList()) {
            if (item instanceof Ae2 atom && (atom instanceof xdh || atom instanceof cbF || atom instanceof lpr)
                    && atom.aH_() != null && !atom.aH_().isBlank()) atoms.add(atom);
        }
        return atoms.stream();
    }

    private static Map<String, Object> parameterInfo(Ae2 atom) {
        String parameterId = atom.aH_();
        String name = atom.Bqd();
        return switch (atom) {
            case xdh value -> {
                double normalized = value.XdI().beI(value.GwM());
                yield fields("id", parameterId, "name", name, "kind", "double", "unit", "normalized",
                        "value", Double.isFinite(normalized) ? normalized : null);
            }
            case cbF value -> fields("id", parameterId, "name", name, "kind", "boolean", "value", value.dvk());
            case lpr value -> {
                var choices = new ArrayList<String>();
                var range = value.pKg();
                for (int i = 0; i < range.ymo(); i++) choices.add(range.Bqk(i).tWW().get());
                int index = range.Gef(value.byf());
                yield fields("id", parameterId, "name", name, "kind", "enum", "value", index < 0 ? null : index,
                        "choices", choices);
            }
            default -> throw new IllegalStateException("Unexpected Grid parameter type.");
        };
    }

    private static <T> T port(Stream<T> matches, String portId) {
        List<T> ports = matches.limit(2).toList();
        if (ports.isEmpty()) throw missing("Grid port", portId);
        if (ports.size() > 1) throw Arguments.invalid("The Grid port ID is ambiguous.");
        return ports.getFirst();
    }

    private static Map<String, Object> endpoint(String moduleId, String portId) {
        return fields("module_id", moduleId, "port_id", portId);
    }

    private static int coordinate(Arguments op, String key) {
        return op.integer(key, -MAX_COORDINATE, MAX_COORDINATE);
    }

    private static boolean isModule(odK definition) {
        return definition.sCA() == com.bitwig.flt.packaging.core.Mlq.sCA; // module category
    }

    private static RequestError unconfirmed(String edit) {
        return new RequestError("grid_edit_unconfirmed", "Bitwig did not " + edit + ".");
    }
}
