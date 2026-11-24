package com.bitwig.mods.agentbridge;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.aG; // continuous value range
import bitwig.obf.cbF; // native Boolean parameter atom
import bitwig.obf.fZ; // flags for Bitwig's value formatter
import bitwig.obf.ge; // native display unit
import bitwig.obf.gf; // unit-aware value formatter and conversion
import bitwig.obf.lpr; // native indexed parameter atom
import bitwig.obf.xdh; // native continuous parameter atom
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.flt.document.api.document.ApiBooleanValueAtom;
import com.bitwig.flt.document.api.document.ApiDecimalValueAtom;
import com.bitwig.flt.document.api.document.ApiIndexedValueAtom;
import com.bitwig.extension.api.project.parameter.Parameter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Native display strings, display units and enum choices for parameter atoms. */
final class NativeValues {
    private NativeValues() {}

    static boolean supported(Object atom) {
        return atom instanceof xdh || atom instanceof cbF || atom instanceof lpr;
    }

    static String kind(Ae2 atom) {
        return switch (atom) {
            case xdh ignored -> "double";
            case cbF ignored -> "boolean";
            case lpr ignored -> "enum";
            default -> throw Arguments.invalid("Unsupported parameter type.");
        };
    }

    /** Wraps a native atom in the extension API parameter type, which converts units like device parameters. */
    static Parameter handle(Ae2 atom) {
        return switch (atom) {
            case xdh value -> new ApiDecimalValueAtom(value);
            case cbF value -> new ApiBooleanValueAtom(value);
            case lpr value -> new ApiIndexedValueAtom(value);
            default -> throw Arguments.invalid("Unsupported parameter type.");
        };
    }

    /** Grid-style description: normalized value plus Bitwig's display text and the value in its display unit. */
    static Map<String, Object> describe(Ae2 atom, String parameterId) {
        String name = atom.Bqd();
        return switch (atom) {
            case xdh value -> {
                var range = value.XdI();
                double raw = value.GwM();
                double normalized = range.beI(raw);
                var result = fields("id", parameterId, "name", name, "kind", "double", "unit", "normalized",
                        "value", Double.isFinite(normalized) ? normalized : null);
                addContinuous(result, value);
                yield result;
            }
            case cbF value -> fields("id", parameterId, "name", name, "kind", "boolean", "value", value.dvk(),
                    "display", value.dvk() ? "On" : "Off");
            case lpr value -> {
                var result = fields("id", parameterId, "name", name, "kind", "enum");
                addChoices(result, value);
                yield result;
            }
            default -> throw new IllegalStateException("Unexpected parameter type.");
        };
    }

    /** Adds display, native_unit, native_value and the native range in that unit. */
    static void addContinuous(Map<String, Object> result, xdh atom) {
        var range = atom.XdI();
        if (range == null) return;
        double raw = atom.GwM();
        result.put("display", display(range, raw));
        ge unit = displayUnit(range);
        if (unit == null) return;
        result.put("native_unit", unitName(unit));
        result.put("native_value", finite(toUnit(range, raw, unit)));
        double first = toUnit(range, range.scr(), unit);
        double second = toUnit(range, range.ZRB(), unit);
        result.put("native_min", finite(Math.min(first, second)));
        result.put("native_max", finite(Math.max(first, second)));
    }

    /** Adds value (zero-based index), display and choices for an indexed parameter. */
    static void addChoices(Map<String, Object> result, lpr atom) {
        var range = atom.pKg();
        var choices = new ArrayList<String>();
        for (int i = 0; i < range.ymo(); i++) choices.add(range.Bqk(i).tWW().get());
        int index = range.Gef(atom.byf());
        result.put("value", index < 0 ? null : index);
        result.put("display", index < 0 || index >= choices.size() ? null : choices.get(index));
        result.put("choices", choices);
    }

    /**
     * Prepares a write. Continuous values are normalized unless {@code unit} names a display unit.
     * Enums accept a zero-based index or a choice label; Booleans accept true or false.
     */
    static Runnable prepare(Ae2 atom, Arguments op) {
        if (atom.zFd()) throw Arguments.invalid("The parameter is read-only.");
        switch (atom) {
            case xdh value -> {
                var range = value.XdI();
                String unitName = op.string("unit", "normalized");
                if (unitName.equals("normalized")) {
                    double nativeValue = range.Gef(op.number("value", 0, 1));
                    return () -> value.d_(nativeValue);
                }
                double nativeValue = fromUnit(range, op.number("value", -1.0e9, 1.0e9), unitName);
                return () -> value.d_(nativeValue);
            }
            case cbF value -> {
                if (op.has("unit")) throw Arguments.invalid("Only continuous parameters accept a unit.");
                boolean state = op.bool("value");
                return () -> value.Gef(state);
            }
            case lpr value -> {
                if (op.has("unit")) throw Arguments.invalid("Only continuous parameters accept a unit.");
                var range = value.pKg();
                int index = choiceIndex(value, op);
                int nativeValue = range.Bqk(index).beI();
                return () -> value.Gef(nativeValue);
            }
            default -> throw new IllegalStateException("Unexpected parameter type.");
        }
    }

    /** Device-parameter semantics: a choice label, or the native enum value that device_parameters reports. */
    static int nativeChoice(lpr atom, Arguments op) {
        var element = op.json().get("value");
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return atom.pKg().Bqk(choiceIndex(atom, op)).beI();
        }
        return op.integer("value", Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    static int choiceIndex(lpr atom, Arguments op) {
        var range = atom.pKg();
        var element = op.json().get("value");
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String wanted = element.getAsString();
            var matches = new ArrayList<Integer>();
            for (int i = 0; i < range.ymo(); i++) {
                if (range.Bqk(i).tWW().get().equalsIgnoreCase(wanted.strip())) matches.add(i);
            }
            if (matches.size() != 1) {
                throw Arguments.invalid("value must be a zero-based index or one of the choices for this parameter.");
            }
            return matches.getFirst();
        }
        return op.integer("value", 0, range.ymo() - 1);
    }

    /** Converts a value in a named display unit to the atom's native value, rejecting values outside its range. */
    static double fromUnit(aG range, double value, String unitName) {
        ge unit = unitByName(unitName);
        double nativeValue = gf.beI(value, unit, range.BCC());
        double first = toUnit(range, range.scr(), unit);
        double second = toUnit(range, range.ZRB(), unit);
        double low = Math.min(first, second);
        double high = Math.max(first, second);
        double tolerance = Math.max(1.0e-9, (high - low) * 1.0e-6);
        if (!Double.isFinite(nativeValue) || value < low - tolerance || value > high + tolerance) {
            throw Arguments.invalid(String.format(Locale.ROOT, "value must be between %s and %s %s.",
                    trim(low), trim(high), unitName));
        }
        return Math.clamp(nativeValue, Math.min(range.scr(), range.ZRB()), Math.max(range.scr(), range.ZRB()));
    }

    static String display(aG range, double raw) {
        try {
            String text = gf.beI(range, raw, EnumSet.of(fZ.Gef, fZ.beI));
            return text == null || text.isBlank() ? null : text.strip();
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static ge displayUnit(aG range) {
        ge unit = range.kwH();
        return unit == null || unit.name().equals("NONE") ? null : unit;
    }

    private static double toUnit(aG range, double raw, ge unit) {
        return gf.beI(raw, range.BCC(), unit);
    }

    static String unitName(ge unit) {
        for (Unit candidate : Unit.values()) {
            if (candidate.getID() == unit.beI()) return candidate.name().toLowerCase(Locale.ROOT);
        }
        return unit.name().toLowerCase(Locale.ROOT);
    }

    private static ge unitByName(String name) {
        Unit unit = Arrays.stream(Unit.values()).filter(item -> item.name().toLowerCase(Locale.ROOT).equals(name))
                .findFirst().orElse(null);
        if (unit == null || unit == Unit.NONE) {
            throw Arguments.invalid("Unknown unit: " + name + ". Use normalized or a unit such as hertz, "
                    + "milliseconds, seconds, percent, semitones or decibel.");
        }
        return ge.beI(unit.getID());
    }

    private static Double finite(double value) {
        return Double.isFinite(value) ? value : null;
    }

    private static String trim(double value) {
        return String.format(Locale.ROOT, "%.6g", value);
    }

    static List<String> unitNames() {
        return Arrays.stream(Unit.values()).filter(unit -> unit != Unit.NONE)
                .map(unit -> unit.name().toLowerCase(Locale.ROOT)).toList();
    }
}
