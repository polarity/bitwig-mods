package com.bitwig.mods.agentbridge;

import bitwig.obf.aG; // native expression range and units
import bitwig.obf.aOd; // native expression curve
import bitwig.obf.aoP; // Bitwig's beat rounding
import bitwig.obf.g13; // native expression point
import bitwig.obf.gZu; // timeline event
import bitwig.obf.ge; // display unit
import bitwig.obf.gf; // parameter unit conversion
import bitwig.obf.poA; // native audio event
import bitwig.obf.r1; // hold or linear interpolation
import bitwig.obf.sre; // expression type
import bitwig.obf.td; // native expression value types

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Reads and edits the curves in an audio event's Detail Editor. */
final class NativeAudioExpressions {
    private enum Expression {
        GAIN(sre.sCA, td.Hqm, ge.MgQ, "db"),
        PAN(sre.MgQ, td.y3f, ge.Gef, "percent"),
        PITCH(sre.Gef, td.LYs, ge.byf, "semitones"),
        FORMANT(sre.unz, td.XUO, ge.byf, "semitones");

        final sre key;
        final aG range;
        final ge display;
        final String unit;

        Expression(sre key, aG range, ge display, String unit) {
            this.key = key;
            this.range = range;
            this.display = display;
            this.unit = unit;
        }

        String label() { return name().toLowerCase(Locale.ROOT); }

        double width() { return range.ZRB() - range.scr(); }

        double displayValue(double value) { return gf.beI(value, range.BCC(), display); }

        double readValue(Arguments op) {
            if (this == GAIN && op.has("value") && op.json().get("value").isJsonNull()) return 0;
            double min = displayValue(range.scr());
            double max = displayValue(range.ZRB());
            double value = gf.beI(op.number("value", Double.isFinite(min) ? min : -Double.MAX_VALUE, max),
                    display, range.BCC());
            return Math.clamp(value, range.scr(), range.ZRB());
        }
    }

    private final poA event;
    private final Function<Object, String> id;

    NativeAudioExpressions(poA event, Function<Object, String> id) {
        this.event = event;
        this.id = id;
    }

    void readInto(Map<String, Object> eventState) {
        var curves = fields();
        for (var expression : Expression.values()) {
            var curve = curve(expression, false);
            var points = new ArrayList<Map<String, Object>>();
            if (curve != null) {
                for (int index = 0; index < curve.beI().size(); index++) {
                    points.add(pointState(expression, curve.Gef(index)));
                }
            }
            curves.put(expression.label(), fields("unit", expression.unit,
                    "active", event.beI(expression.key), "points", points));
            if (expression == Expression.GAIN) {
                eventState.put("gain_points", points.stream()
                        .map(point -> fields("beat", point.get("beat"), "gain_db", point.get("value"))).toList());
            }
        }
        eventState.put("expressions", curves);
    }

    Map<String, Object> edit(String operation, Arguments op) {
        Expression expression;
        try {
            expression = Expression.valueOf(op.string("expression").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw Arguments.invalid("Choose gain, pan, pitch or formant as the expression.");
        }
        if (operation.equals("expression_point_delete")) return delete(op, expression);
        boolean adding = operation.equals("expression_point_add");
        if (adding) op.only("op", "event_id", "expression", "beat", "value", "spread", "interpolation", "bend");
        else op.only("op", "event_id", "expression", "point_id", "beat", "value", "spread", "interpolation", "bend");
        if (!adding && op.json().size() == 4) throw Arguments.invalid("Provide a point property to change.");

        var curve = curve(expression, false);
        g13 point = adding ? null : find(curve, op.string("point_id"));
        Double beat = adding || op.has("beat")
                ? aoP.beI(op.number("beat", 0, event.oiY() - event.ie())) : null;
        Double value = adding || op.has("value") ? expression.readValue(op) : null;
        Double spread = op.has("spread") ? op.number("spread", 0, 1) * expression.width() : null;
        Double bend = op.has("bend") ? op.number("bend", -1, 1) : null;
        r1 interpolation = op.has("interpolation") ? switch (op.string("interpolation")) {
            case "hold" -> r1.beI;
            case "linear" -> r1.Gef;
            default -> throw Arguments.invalid("Choose hold or linear as the interpolation.");
        } : null;

        if (beat != null && curve != null && findAt(curve, beat, point) != null) {
            throw new RequestError("expression_point_collision", "Another expression point is already at this beat.");
        }
        if (adding) {
            if (curve == null) curve = curve(expression, true);
            if (curve == null) throw new RequestError("expression_unavailable", "Bitwig did not provide an expression curve.");
            point = g13.beI(beat, value);
            curve.MgQ((gZu) point);
        } else if (beat != null && point.ie() != beat) {
            // The native time setter leaves the ordered list in place.
            boolean reorder = curve.beI().size() > 1;
            if (reorder) curve.beI((gZu) point, false);
            point.h_(beat);
            if (reorder) curve.MgQ((gZu) point);
        }
        if (!adding && value != null) point.beI(value);
        if (spread != null) point.beI(spread, expression.range);
        if (interpolation != null) point.beI(interpolation);
        if (bend != null) point.Gef(bend);
        if (!curve.beI().contains(point) || (beat != null && point.ie() != beat)) {
            throw new RequestError("expression_edit_unconfirmed", "Bitwig did not apply the point edit.");
        }
        return fields("op", operation, "event_id", id.apply(event), "expression", expression.label(),
                "point", pointState(expression, point));
    }

    private Map<String, Object> delete(Arguments op, Expression expression) {
        op.only("op", "event_id", "expression", "point_id");
        var curve = curve(expression, false);
        String pointId = op.string("point_id");
        var point = find(curve, pointId);
        if (curve.beI().size() == 1) event.EVg().beI(expression.key);
        else curve.beI((gZu) point, false);
        var remaining = curve(expression, false);
        if (remaining != null && remaining.beI().contains(point)) {
            throw new RequestError("expression_edit_unconfirmed", "Bitwig did not delete the expression point.");
        }
        return fields("op", "expression_point_delete", "event_id", id.apply(event), "expression", expression.label(),
                "point_id", pointId);
    }

    private aOd curve(Expression expression, boolean create) {
        return event.EVg().Gef(expression.key, create) instanceof aOd curve ? curve : null;
    }

    private g13 find(aOd curve, String pointId) {
        if (curve != null) {
            for (int index = 0; index < curve.beI().size(); index++) {
                var point = curve.Gef(index);
                if (id.apply(point).equals(pointId)) return point;
            }
        }
        throw missing("expression point", pointId);
    }

    private static g13 findAt(aOd curve, double beat, g13 except) {
        for (int index = 0; index < curve.beI().size(); index++) {
            var point = curve.Gef(index);
            if (point != except && point.ie() == beat) return point;
        }
        return null;
    }

    private Map<String, Object> pointState(Expression expression, g13 point) {
        double value = expression.displayValue(point.beI());
        return fields("id", id.apply(point), "beat", point.ie(), "value", Double.isFinite(value) ? value : null,
                "spread", point.dR_() / expression.width(), "interpolation", point.MgQ() == r1.beI ? "hold" : "linear",
                "bend", point.af());
    }
}
