package com.bitwig.mods.agentbridge;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.UgB; // native linear modulation transfer
import bitwig.obf.aG; // continuous value range
import bitwig.obf.xdh; // continuous parameter atom
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.QFr; // native modulator
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.document.core.master.device.aoy; // native modulator output
import com.bitwig.flt.document.core.master.device.dr2; // native modulation route
import com.bitwig.flt.document.core.master.device.itZ; // native modulator grid
import com.bitwig.flt.document.core.master.device.sgH; // native device
import com.bitwig.flt.packaging.core.Mlq;
import com.bitwig.flt.packaging.core.SJF;
import com.bitwig.flt.packaging.core.odK;
import com.bitwig.ramona.core.m1k; // document descendant search

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Native modulator grid, outputs and direct parameter mappings. */
final class NativeModulation {
    private final itZ grid;
    private final Function<Object, String> id;

    NativeModulation(itZ grid, Function<Object, String> id) {
        if (grid == null) throw Arguments.invalid("The selected host has no native modulator grid.");
        this.grid = grid;
        this.id = id;
    }

    static Object catalog(Arguments args) {
        args.only("query", "offset", "limit");
        String query = args.string("query", "").toLowerCase(Locale.ROOT);
        int offset = args.integer("offset", 0, Integer.MAX_VALUE, 0);
        int limit = args.integer("limit", 1, 256, 64);
        var types = types().stream().filter(type -> type.Gef().toLowerCase(Locale.ROOT).contains(query))
                .sorted(Comparator.comparing(odK::Gef, String.CASE_INSENSITIVE_ORDER)).toList();
        return fields("items", types.stream().skip(offset).limit(limit)
                        .map(type -> fields("name", type.Gef(), "modulator_uuid", type.beI().toString())).toList(),
                "offset", offset, "total", types.size());
    }

    private static List<odK> types() {
        List<?> items = SJF.beI();
        return items.stream().filter(odK.class::isInstance).map(odK.class::cast)
                .filter(type -> type.sCA() == Mlq.Gef).toList();
    }

    private static UUID type(Arguments args) {
        if (args.has("modulator_uuid") == args.has("modulator_name")) {
            throw Arguments.invalid("Choose modulator_name or modulator_uuid.");
        }
        String key = args.has("modulator_uuid") ? "modulator_uuid" : "modulator_name";
        String value = args.string(key);
        var matches = types().stream().filter(type -> (key.equals("modulator_uuid")
                ? type.beI().toString() : type.Gef()).equalsIgnoreCase(value)).toList();
        if (matches.isEmpty()) throw missing("native modulator type", value);
        if (matches.size() > 1) throw Arguments.invalid("The modulator name is ambiguous. Use modulator_uuid.");
        return matches.getFirst().beI();
    }

    Supplier<Object> add(Arguments args) {
        UUID type = type(args);
        return () -> {
            QFr modulator = QFr.Bqk(type);
            if (modulator == null) throw new RequestError("modulator_unavailable", "Bitwig could not load that modulator.");
            var position = grid.cS_();
            modulator.sCA(position.sCA());
            modulator.Heb(position.MgQ());
            try {
                grid.MgQ(modulator);
                if (!grid.dvk().contains(modulator)) {
                    throw new RequestError("modulator_unavailable", "Bitwig did not attach the modulator to this host.");
                }
                return modulatorInfo(modulator);
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                if (grid.dvk().contains(modulator)) grid.beI(modulator);
                throw failure;
            }
        };
    }

    List<Map<String, Object>> list() {
        return modulators().stream().map(this::modulatorInfo).toList();
    }

    Supplier<Object> set(Arguments args, PES address) {
        var change = setRoute(output(args), address, args.number("depth", -1, 1));
        return () -> routeInfo(change.get(), id);
    }

    static Supplier<dr2> setRoute(aoy output, PES address, double depth) {
        if (!(address.neH() instanceof xdh parameter) || !(address.LYs() instanceof aG range)
                || !Double.isFinite(range.UIe()) || range.UIe() <= 0) {
            throw Arguments.invalid("Choose a continuous native parameter.");
        }
        if (!output.beI(address)) throw Arguments.invalid("Bitwig does not allow this modulation source to target that parameter.");
        double amount = depth * range.UIe();
        dr2 existing = findRoute(output, parameter);
        if (existing != null && existing.ogS() != null) {
            throw Arguments.invalid("This mapping already uses a Via source. Choose a different output or target.");
        }
        if (amount == 0 && existing == null) {
            throw Arguments.invalid("Use a nonzero depth to create a modulation mapping.");
        }
        return () -> {
            if (existing != null) {
                existing.sCA(amount);
                return existing;
            }
            output.Gef(parameter, amount, true, UgB.beI, null);
            dr2 created = findRoute(output, parameter);
            if (created == null) throw new RequestError("modulation_refused", "Bitwig did not create the modulation mapping.");
            return created;
        };
    }

    Supplier<Object> delete(Arguments args) {
        String routeId = args.string("route_id");
        for (QFr modulator : modulators()) {
            for (aoy output : outputs(modulator)) {
                for (dr2 route : routes(output)) {
                    if (id.apply(route).equals(routeId)) return () -> {
                        deleteRoute(output, route);
                        return fields("deleted_route_id", routeId);
                    };
                }
            }
        }
        throw missing("modulation mapping", routeId);
    }

    static void deleteRoute(aoy output, dr2 route) {
        output.beI(route, true);
        if (output.jTT().contains(route)) {
            throw new RequestError("modulation_refused", "Bitwig did not remove the modulation mapping.");
        }
    }

    private aoy output(Arguments args) {
        return output(args.string("modulator_id"), args.string("output_id", null));
    }

    aoy output(String modulatorId, String outputId) {
        var outputs = outputs(modulator(modulatorId));
        if (outputId == null) {
            if (outputs.size() != 1) throw Arguments.invalid("Choose an output_id from modulator_list.");
            return outputs.getFirst();
        }
        return outputs.stream().filter(output -> id.apply(output).equals(outputId))
                .findFirst().orElseThrow(() -> missing("modulator output", outputId));
    }

    /** Removes a modulator and, with it, all of its outgoing mappings. */
    Supplier<Object> deleteModulator(Arguments args) {
        QFr modulator = modulator(args.string("modulator_id"));
        String modulatorId = id.apply(modulator);
        int routes = 0;
        for (aoy output : outputs(modulator)) routes += routes(output).size();
        int removedRoutes = routes;
        return () -> {
            grid.beI(modulator);
            if (grid.dvk().contains(modulator)) {
                throw new RequestError("modulator_refused", "Bitwig did not remove the modulator.");
            }
            return fields("deleted_modulator_id", modulatorId, "removed_route_count", removedRoutes);
        };
    }

    /** Scalar parameter atoms of one modulator, keyed by their native preset key. */
    static List<Ae2> parameterAtoms(QFr modulator) {
        var contents = modulator.MvA();
        List<?> atoms = contents == null ? List.of() : m1k.beI(contents, Ae2.class, null).toList();
        var result = new java.util.ArrayList<Ae2>();
        var seen = new java.util.HashSet<String>();
        for (Object item : atoms) {
            if (!(item instanceof Ae2 atom) || !NativeValues.supported(atom)) continue;
            Object owner = atom.BBg(QFr.class);
            if (owner != null && owner != modulator) continue; // skip atoms of nested hosts
            String key = parameterId(atom);
            if (key == null || !seen.add(key)) continue;
            result.add(atom);
        }
        return result;
    }

    static String parameterId(Ae2 atom) {
        String key = atom.az_();
        if (key == null || key.isBlank()) key = atom.aH_();
        return key == null || key.isBlank() ? null : key;
    }

    static Ae2 parameterAtom(QFr modulator, String parameterId) {
        var atoms = parameterAtoms(modulator);
        var exact = atoms.stream().filter(atom -> parameterId.equals(parameterId(atom))).toList();
        if (exact.size() == 1) return exact.getFirst();
        var named = atoms.stream().filter(atom -> atom.Bqd() != null && atom.Bqd().equalsIgnoreCase(parameterId)).toList();
        if (named.size() == 1) return named.getFirst();
        if (named.size() > 1) throw Arguments.invalid("The modulator parameter name is ambiguous. Use its parameter_id.");
        throw missing("modulator parameter", parameterId);
    }

    QFr modulator(String modulatorId) {
        return modulators().stream().filter(item -> id.apply(item).equals(modulatorId))
                .findFirst().orElseThrow(() -> missing("modulator", modulatorId));
    }

    private List<QFr> modulators() {
        List<?> items = grid.dvk();
        return items.stream().filter(QFr.class::isInstance).map(QFr.class::cast).toList();
    }

    private static List<aoy> outputs(QFr modulator) {
        List<?> items = modulator.vUU().toList();
        return items.stream().filter(aoy.class::isInstance).map(aoy.class::cast).toList();
    }

    static List<dr2> routes(aoy output) {
        List<?> items = output.jTT();
        return items.stream().filter(dr2.class::isInstance).map(dr2.class::cast).toList();
    }

    private static dr2 findRoute(aoy output, xdh parameter) {
        var matches = routes(output).stream().filter(route -> route.cCV().neH() == parameter).toList();
        if (matches.size() > 1) throw Arguments.invalid("Several native mappings already target this parameter.");
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private Map<String, Object> modulatorInfo(QFr modulator) {
        var nativeType = modulator.ZRB();
        return fields("id", id.apply(modulator), "name", modulator.qVz(),
                "modulator_uuid", nativeType == null ? null : nativeType.beI(),
                "outputs", outputs(modulator).stream().map(output -> fields("id", id.apply(output),
                        "key", output.az_(), "routes",
                        routes(output).stream().map(route -> routeInfo(route, id)).toList())).toList());
    }

    static Map<String, Object> routeInfo(dr2 route, Function<Object, String> id) {
        var target = route.cCV();
        var atom = target.neH();
        Object device = atom == null ? null : atom.BBg(sgH.class);
        var via = route.ogS();
        Double depth = target.LYs() instanceof aG range && range.UIe() > 0 ? route.byf() / range.UIe() : null;
        var info = fields("id", id.apply(route), "target_device_id", device == null ? null : id.apply(device),
                "target_parameter", atom == null ? null : atom.aH_(),
                "target_parameter_id", atom == null ? null : atom.az_(), "depth", depth,
                "via_output_id", via == null || via.BBg() == null ? null : id.apply(via.BBg()));
        if (atom != null && atom.BBg(ZFS.class) instanceof ZFS module) {
            // Grid module parameters are addressed by module ID and the parameter ID from grid_get.
            info.put("target_module_id", id.apply(module));
            info.put("target_module_name", module.af());
            info.put("target_parameter_id", atom.aH_());
            info.put("target_parameter", atom.Bqd());
        }
        return info;
    }
}
