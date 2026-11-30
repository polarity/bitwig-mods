package com.bitwig.mods.agentbridge;

import bitwig.obf.D; // native note expression owner
import bitwig.obf.aOd; // native expression range and point timeline
import bitwig.obf.aoP; // Bitwig beat rounding
import bitwig.obf.g13; // native expression point
import bitwig.obf.gZu; // timeline event
import bitwig.obf.ge; // display unit
import bitwig.obf.gf; // parameter unit conversion
import bitwig.obf.r1; // point interpolation
import bitwig.obf.sre; // expression kind
import com.bitwig.extension.api.project.timeline.InstrumentNote;
import com.bitwig.flt.document.api.document.ApiObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativeNoteExpressions {
    private enum Kind {
        GAIN("GAIN", "db", ge.MgQ),
        PAN("PAN", "percent", ge.Gef),
        PITCH("TRANSPOSE", "semitones", ge.byf),
        TIMBRE("TIMBRE", "normalized", null),
        PRESSURE("PRESSURE", "normalized", null);

        final String unit;
        final sre type;
        final ge display;

        Kind(String nativeName, String unit, ge display) {
            this.unit = unit;
            this.display = display;
            for (sre value : sre.class.getEnumConstants()) {
                if (((Enum<?>) (Object) value).name().equals(nativeName)) {
                    type = value;
                    return;
                }
            }
            throw new IllegalStateException("Missing native note expression: " + nativeName);
        }

        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    private record Point(double beat, Double value, r1 interpolation, double bend) {}

    private final Map<Kind, List<Point>> changes;

    private NativeNoteExpressions(Map<Kind, List<Point>> changes) {
        this.changes = changes;
    }

    static NativeNoteExpressions parse(Arguments note, double length) {
        if (!note.has("expressions")) return new NativeNoteExpressions(Map.of());
        var curves = new Arguments(note.object("expressions"));
        curves.only("gain", "pan", "pitch", "timbre", "pressure");
        if (curves.json().size() == 0) throw Arguments.invalid("Provide at least one expression curve.");
        var changes = new LinkedHashMap<Kind, List<Point>>();
        for (Kind kind : Kind.values()) {
            if (!curves.has(kind.key())) continue;
            var points = new ArrayList<Point>();
            double previous = -1;
            for (var item : curves.array(kind.key(), 256)) {
                if (!item.isJsonObject()) throw Arguments.invalid("Each expression point must be an object.");
                var args = new Arguments(item.getAsJsonObject());
                args.only("beat", "value", "interpolation", "bend");
                double beat = aoP.beI(args.number("beat", 0, length));
                if (beat < previous) throw Arguments.invalid("Expression points must be sorted by beat.");
                previous = beat;
                Double value = kind == Kind.GAIN && args.has("value") && args.json().get("value").isJsonNull()
                        ? null : args.number("value", kind.display == null ? 0 : -1000, kind.display == null ? 1 : 1000);
                r1 interpolation = switch (args.string("interpolation", "linear")) {
                    case "linear" -> r1.Gef;
                    case "hold" -> r1.beI;
                    default -> throw Arguments.invalid("Choose linear or hold interpolation.");
                };
                double bend = args.has("bend") ? args.number("bend", -1, 1) : 0;
                if (interpolation == r1.beI && bend != 0) throw Arguments.invalid("Hold points cannot have a bend.");
                points.add(new Point(beat, value, interpolation, bend));
            }
            changes.put(kind, points);
        }
        return new NativeNoteExpressions(changes);
    }

    void apply(InstrumentNote note) {
        if (changes.isEmpty()) return;
        var expressions = model(note).EVg();
        for (var entry : changes.entrySet()) {
            Kind kind = entry.getKey();
            expressions.beI(kind.type);
            if (entry.getValue().isEmpty()) continue;
            if (!(expressions.Gef(kind.type, true) instanceof aOd curve)) {
                throw new RequestError("expression_unavailable", "Bitwig did not provide a note expression curve.");
            }
            var range = curve.tWW();
            double min = range.scr(), max = range.ZRB();
            for (Point point : entry.getValue()) {
                double value = point.value == null ? 0 : kind.display == null ? min + point.value * (max - min)
                        : gf.beI(point.value, kind.display, range.BCC());
                if (!Double.isFinite(value) || value < min - 1e-9 || value > max + 1e-9) {
                    throw Arguments.invalid("Value outside Bitwig's range for " + kind.key() + ".");
                }
                var nativePoint = g13.beI(point.beat, Math.clamp(value, min, max));
                nativePoint.beI(point.interpolation);
                nativePoint.Gef(point.bend);
                curve.MgQ((gZu) nativePoint);
            }
            if (curve.beI().size() != entry.getValue().size()) {
                throw new RequestError("expression_edit_unconfirmed", "Bitwig did not preserve all expression points.");
            }
        }
    }

    static Map<String, Object> read(InstrumentNote note, int limit) {
        var result = fields();
        var expressions = model(note).EVg();
        for (Kind kind : Kind.values()) {
            var points = new ArrayList<Object>();
            int count = 0;
            if (expressions.Gef(kind.type, false) instanceof aOd curve) {
                count = curve.beI().size();
                var range = curve.tWW();
                for (int index = 0; index < Math.min(count, limit); index++) {
                    var point = curve.Gef(index);
                    double value = kind.display == null ? (point.beI() - range.scr()) / (range.ZRB() - range.scr())
                            : gf.beI(point.beI(), range.BCC(), kind.display);
                    points.add(fields("beat", point.ie(), "value", Double.isFinite(value) ? value : null,
                            "interpolation", point.MgQ() == r1.beI ? "hold" : "linear", "bend", point.af()));
                }
            }
            result.put(kind.key(), fields("unit", kind.unit, "point_count", count, "points", points));
        }
        return result;
    }

    private static D model(InstrumentNote note) {
        if (note instanceof ApiObject wrapper && wrapper.getTarget() instanceof D model) return model;
        throw new RequestError("note_unavailable", "Bitwig did not return a native note.");
    }
}
