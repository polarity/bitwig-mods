package com.bitwig.mods.agentbridge;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.cbF; // native Boolean parameter atom
import bitwig.obf.lpr; // native indexed parameter atom
import bitwig.obf.xdh; // native continuous parameter atom
import com.bitwig.base.geom.Mlq; // native integer rectangle
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.GoC; // Grid output
import com.bitwig.flt.document.core.master.device.QFr; // native device modulator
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
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private final Set<ZFS> touched = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<String> removed = new ArrayList<>();
    private final Set<String> touchedRoutes = new HashSet<>();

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
                    "parameters", parameters(module).map(atom -> NativeValues.describe(atom, atom.aH_())).toList());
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
        routes.addAll(nativeModulatorRoutes(modules));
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
        return edit(operations, "full");
    }

    static String responseMode(Arguments args) {
        String mode = args.string("response", "full");
        if (!mode.equals("full") && !mode.equals("changed") && !mode.equals("summary")) {
            throw Arguments.invalid("response must be full, changed or summary.");
        }
        return mode;
    }

    Map<String, Object> edit(JsonArray operations, String response) {
        if (device.zFd()) throw Arguments.invalid("This Grid device is read-only.");
        var aliases = new LinkedHashMap<String, ZFS>();
        touched.clear();
        removed.clear();
        touchedRoutes.clear();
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
        if (!response.equals("full")) result = compact(result, response);
        result.put("module_ids", added);
        if (!removed.isEmpty()) result.put("removed_module_ids", List.copyOf(removed));
        return result;
    }

    /** Keeps only the modules, cables and routes that the operations touched, or only counts. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> compact(Map<String, Object> full, String response) {
        var ids = new HashSet<String>();
        for (ZFS module : touched) if (grid.dvk().contains(module)) ids.add(id.apply(module));
        var modules = (List<Map<String, Object>>) full.get("modules");
        var cables = (List<Map<String, Object>>) full.get("cables");
        var routes = (List<Map<String, Object>>) full.get("modulation_routes");
        var changedCables = cables.stream().filter(cable ->
                ids.contains(((Map<String, Object>) cable.get("from")).get("module_id"))
                        || ids.contains(((Map<String, Object>) cable.get("to")).get("module_id"))).toList();
        var changedRoutes = routes.stream().filter(route -> ids.contains(route.get("source_module_id"))
                || ids.contains(route.get("target_module_id")) || touchedRoutes.contains(route.get("id"))).toList();
        if (response.equals("summary")) {
            return fields("device_id", deviceId, "response", "summary", "module_count", modules.size(),
                    "cable_count", cables.size(), "modulation_route_count", routes.size(),
                    "changed_module_ids", ids.stream().sorted().toList(),
                    "changed_route_ids", changedRoutes.stream().map(route -> route.get("id")).toList());
        }
        return fields("device_id", deviceId, "response", "changed",
                "modules", modules.stream().filter(module -> ids.contains(module.get("id"))).toList(),
                "cables", changedCables, "modulation_routes", changedRoutes);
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
        touched.add(module);
    }

    private void move(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "module_id", "x", "y");
        ZFS module = module(op.string("module_id"), aliases);
        place(module, coordinate(op, "x"), coordinate(op, "y"));
        touched.add(module);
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
        removed.add(id.apply(module));
        touched.remove(module);
        // Native removal can reconnect compatible neighbors; report the neighbors as changed.
        inputs(module).forEach(port -> {
            if (port.GKF() != null && port.GKF().BBg(ZFS.class) instanceof ZFS from) touched.add(from);
        });
        for (ZFS other : modules()) {
            inputs(other).forEach(port -> {
                if (port.GKF() != null && port.GKF().BBg(ZFS.class) == module) touched.add(other);
            });
        }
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
        touched.add(source);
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
        touched.add(target);
        String inputId = to.string("port_id");
        return port(inputs(target).filter(candidate -> Objects.equals(candidate.az_(), inputId)), inputId);
    }

    private void setParameter(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "module_id", "parameter_id", "value", "unit");
        ZFS module = module(op.string("module_id"), aliases);
        NativeValues.prepare(parameter(module, op.string("parameter_id")), op).run();
        touched.add(module);
    }

    private void setModulation(Arguments op, Map<String, ZFS> aliases) {
        op.only("op", "source_module_id", "source_modulator_id", "output_id", "target_module_id", "target_device_id",
                "parameter_id", "depth");
        if (op.has("target_module_id") == op.has("target_device_id")) {
            throw Arguments.invalid("Choose target_module_id or target_device_id.");
        }
        if (op.has("source_module_id") == op.has("source_modulator_id")) {
            throw Arguments.invalid("Choose source_module_id (a Grid module) or source_modulator_id "
                    + "(a native modulator on this device).");
        }
        String parameterId = op.string("parameter_id");
        if (op.has("source_modulator_id")) {
            var modulation = new NativeModulation(device.LdK(), id);
            var nativeOutput = modulation.output(op.string("source_modulator_id"), op.string("output_id", null));
            ZFS targetModule = op.has("target_module_id") ? module(op.string("target_module_id"), aliases) : null;
            PES target = targetModule != null ? address(targetModule, parameterId)
                    : deviceParameter.apply(op.string("target_device_id"), parameterId);
            var route = NativeModulation.setRoute(nativeOutput, target, op.number("depth", -1, 1)).get();
            touchedRoutes.add(id.apply(route));
            if (targetModule != null) touched.add(targetModule);
            return;
        }
        var source = module(op.string("source_module_id"), aliases);
        touched.add(source);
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
        PES address = op.has("target_module_id")
                ? address(module(op.string("target_module_id"), aliases), parameterId)
                : deviceParameter.apply(op.string("target_device_id"), parameterId);
        var route = NativeModulation.setRoute(output, address, op.number("depth", -1, 1)).get();
        touchedRoutes.add(id.apply(route));
    }

    /** Modulation and automation address of a Grid module parameter. */
    PES address(String moduleId, String parameterId) {
        return address(module(moduleId, Map.of()), parameterId);
    }

    private static PES address(ZFS module, String parameterId) {
        PES address = PES.beI(parameter(module, parameterId));
        if (address == null || address.LYs() == null) {
            throw Arguments.invalid("The Grid parameter has no modulation or automation range.");
        }
        return address;
    }

    /** Resolves a Grid module parameter atom for the device parameter and automation tools. */
    Ae2 atom(String moduleId, String parameterId) {
        return parameter(module(moduleId, Map.of()), parameterId);
    }

    /**
     * Finds the module parameter whose ID or display name matches when exactly one module exposes it,
     * so panel controls such as Polymer's filter cutoff resolve without a module ID.
     */
    Map.Entry<ZFS, Ae2> uniqueParameter(String parameterId) {
        var matches = new ArrayList<Map.Entry<ZFS, Ae2>>();
        for (ZFS module : modules()) {
            parameters(module).filter(atom -> parameterId.equals(atom.aH_())
                    || (atom.Bqd() != null && parameterId.equalsIgnoreCase(atom.Bqd())))
                    .forEach(atom -> matches.add(Map.entry(module, atom)));
        }
        if (matches.isEmpty()) return null;
        if (matches.size() == 1) return matches.getFirst();
        // Prefer a panel slot (Polymer's filter over its fixed high-pass) when only one slot module matches.
        var slots = DeviceSlots.slotModules(device);
        var inSlots = matches.stream().filter(match -> slots.contains(match.getKey())).toList();
        if (inSlots.size() == 1) return inSlots.getFirst();
        var candidates = matches.stream().map(match -> id.apply(match.getKey()) + " (" + match.getKey().af()
                + ", " + match.getValue().aH_() + ")").distinct().toList();
        throw Arguments.invalid("Several Grid modules expose " + parameterId + ". Pass target_module_id or module_id: "
                + String.join(", ", candidates) + ".");
    }

    String moduleId(ZFS module) {
        return id.apply(module);
    }

    /** Module parameters grouped by module, for devices whose panel controls live in Grid modules. */
    List<Map<String, Object>> moduleParameters() {
        var result = new ArrayList<Map<String, Object>>();
        for (ZFS module : modules()) {
            var parameters = parameters(module).map(atom -> NativeValues.describe(atom, atom.aH_())).toList();
            if (parameters.isEmpty()) continue;
            result.add(fields("module_id", id.apply(module), "module_name", module.af(),
                    "module_uuid", module.p1J() == null ? null : module.p1J().beI(), "parameters", parameters));
        }
        return result;
    }

    /** Routes from this device's own native modulators into modules of this Grid. */
    private List<Map<String, Object>> nativeModulatorRoutes(List<ZFS> modules) {
        var result = new ArrayList<Map<String, Object>>();
        var host = device.LdK();
        if (host == null) return result;
        Set<ZFS> inGrid = Collections.newSetFromMap(new IdentityHashMap<>());
        inGrid.addAll(modules);
        for (Object item : host.dvk()) {
            if (!(item instanceof QFr modulator)) continue;
            for (Object component : modulator.vUU().toList()) {
                if (!(component instanceof aoy output)) continue;
                for (dr2 route : NativeModulation.routes(output)) {
                    var atom = route.cCV().neH();
                    if (atom == null || !(atom.BBg(ZFS.class) instanceof ZFS target) || !inGrid.contains(target)) continue;
                    var info = NativeModulation.routeInfo(route, id);
                    info.put("source_modulator_id", id.apply(modulator));
                    info.put("source_modulator_name", modulator.qVz());
                    info.put("source_output_id", id.apply(output));
                    info.put("target_module_id", id.apply(target));
                    info.put("target_parameter_id", atom.aH_());
                    result.add(info);
                }
            }
        }
        return result;
    }

    private void deleteModulation(Arguments op) {
        op.only("op", "route_id");
        String routeId = op.string("route_id");
        for (ZFS module : modules()) {
            for (aoy output : modulationOutputs(module)) {
                for (dr2 route : NativeModulation.routes(output)) {
                    if (id.apply(route).equals(routeId)) {
                        NativeModulation.deleteRoute(output, route);
                        touchedRoutes.add(routeId);
                        touched.add(module);
                        return;
                    }
                }
            }
        }
        var host = device.LdK();
        if (host != null) {
            for (Object item : host.dvk()) {
                if (!(item instanceof QFr modulator)) continue;
                for (Object component : modulator.vUU().toList()) {
                    if (!(component instanceof aoy output)) continue;
                    for (dr2 route : NativeModulation.routes(output)) {
                        if (id.apply(route).equals(routeId)) {
                            NativeModulation.deleteRoute(output, route);
                            touchedRoutes.add(routeId);
                            return;
                        }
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
