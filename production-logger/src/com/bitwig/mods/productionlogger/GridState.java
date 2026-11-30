package com.bitwig.mods.productionlogger;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.cbF; // native Boolean parameter
import bitwig.obf.eqS; // native string panel value
import bitwig.obf.fZ; // flags for Bitwig's value formatter
import bitwig.obf.gf; // Bitwig's unit-aware value formatter
import bitwig.obf.lpr; // native indexed parameter
import bitwig.obf.xdh; // native continuous parameter
import com.bitwig.flt.document.core.master.device.GoC; // Grid output
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.document.core.master.device.aII; // Grid input
import com.bitwig.flt.document.core.master.device.nWI; // native Grid canvas
import com.bitwig.flt.document.core.master.device.utt; // native device
import com.bitwig.flt.packaging.core.SJF; // built-in module type IDs

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToLongFunction;

import static com.bitwig.mods.productionlogger.GridEdit.*;
import static com.bitwig.mods.productionlogger.GridEdit.Module;

record GridState(Grid grid, Map<Long, ModuleState> modules, Map<aII, Connection> inputs) {
    record Connection(Port input, Port source) {}
    record ModuleState(Module label, Position position, Map<Parameter, Value> parameters, String text) {}

    static GridState read(nWI canvas, ToLongFunction<Object> id) {
        var grid = gridLabel(canvas, id);
        var modules = new LinkedHashMap<Long, ModuleState>();
        var inputs = new LinkedHashMap<aII, Connection>();
        for (Object item : canvas.dvk()) {
            if (!(item instanceof ZFS module)) continue;
            var moduleLabel = moduleLabel(module, id);
            var parameters = new LinkedHashMap<Parameter, Value>();
            String text = hasType(module, SJF.S1Z) ? module.af() : null;
            for (Object component : module.vUU().toList()) {
                if (component instanceof eqS string && isCommentText(string)) text = string.af();
                if (!(component instanceof Ae2 atom) || atom.aH_() == null || atom.aH_().isBlank()) continue;
                Value value = value(atom);
                if (value != null) parameters.put(new Parameter(atom.aH_(), label(atom.Bqd(), atom.aH_())), value);
            }
            modules.put(moduleLabel.id(), new ModuleState(moduleLabel, new Position(module.MgQ(), module.unz()), parameters, text));
            for (Object itemPort : module.vlg().toList()) {
                var input = (aII) itemPort;
                var target = new Port(moduleLabel, input.az_(), label(input.beI(), input.az_()));
                inputs.put(input, new Connection(target, source(input.GKF(), id)));
            }
        }
        return new GridState(grid, modules, inputs);
    }

    static Grid gridLabel(nWI canvas, ToLongFunction<Object> id) {
        var owner = (utt) canvas.BBg(utt.class);
        return new Grid(id.applyAsLong(canvas), owner == null ? "Grid" : label(owner.af(), "Grid"));
    }

    static Module moduleLabel(ZFS module, ToLongFunction<Object> id) {
        var definition = module.p1J();
        return new Module(id.applyAsLong(module), label(module.af(), "Grid module"),
                definition == null ? null : definition.beI());
    }

    static boolean isCommentText(eqS atom) {
        return "TEXT".equals(atom.az_()) && atom.BBg(ZFS.class) instanceof ZFS module && hasType(module, SJF.b1s);
    }

    static boolean hasType(ZFS module, UUID type) {
        var definition = module.p1J();
        return definition != null && type.toString().equals(definition.beI());
    }

    private static Port source(GoC output, ToLongFunction<Object> id) {
        if (output == null || !(output.BBg(ZFS.class) instanceof ZFS module)) return null;
        return new Port(moduleLabel(module, id), output.az_(), label(output.mYH(), output.az_()));
    }

    static Value value(Ae2 atom) {
        return switch (atom) {
            case xdh knob -> {
                double raw = knob.GwM(); // base value, before modulation and automation
                var range = knob.XdI();
                if (range == null || !Double.isFinite(raw)) yield null;
                double normalized = range.beI(raw);
                String display = gf.beI(range, raw, EnumSet.of(fZ.Gef, fZ.beI));
                yield new Value(raw, label(display, Double.toString(raw)), Double.isFinite(normalized) ? normalized : null);
            }
            case cbF toggle -> new Value(toggle.dvk(), toggle.dvk() ? "On" : "Off", null);
            case lpr choice -> {
                var range = choice.pKg();
                var selected = choice.byf();
                if (range == null) yield null;
                int index = range.Gef(selected);
                yield index < 0 ? null : new Value(index, label(range.Bqk(index).tWW().get(), Integer.toString(index)), null);
            }
            default -> null;
        };
    }

    List<GridEdit> changesFrom(GridState previous) {
        var changes = new ArrayList<GridEdit>();
        for (ModuleState current : modules.values()) {
            Module module = current.label();
            var old = previous.modules.get(module.id());
            if (old == null) {
                changes.add(new GridEdit("module_added", grid, module, null, null, null, current.position()));
                continue;
            }
            if (!old.position().equals(current.position())) {
                changes.add(new GridEdit("module_moved", grid, module, null, null, old.position(), current.position()));
            }
            current.parameters().forEach((parameter, value) -> {
                Value original = old.parameters().get(parameter);
                if (original == null || Objects.equals(original.value(), value.value())) return;
                changes.add(new GridEdit("parameter_changed", grid, module, parameter, null, original, value));
            });
        }
        inputs.forEach((input, connection) -> {
            var old = previous.inputs.get(input);
            cableChange(changes, connection.input(), old == null ? null : old.source(), connection.source());
        });
        previous.inputs.forEach((input, connection) -> {
            if (!inputs.containsKey(input)) cableChange(changes, connection.input(), connection.source(), null);
        });
        for (ModuleState old : previous.modules.values()) {
            if (!modules.containsKey(old.label().id())) {
                changes.add(new GridEdit("module_removed", grid, old.label(), null, null, old.position(), null));
            }
        }
        return changes;
    }

    private void cableChange(List<GridEdit> changes, Port input, Port before, Port after) {
        if (Objects.equals(before, after)) return;
        changes.add(new GridEdit("cable_changed", grid, input.module(), null, input, before, after));
    }

    static String label(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
