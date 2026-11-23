package com.bitwig.mods.agentbridge;

import bitwig.obf.BrN; // Arranger automation timeline
import bitwig.obf.Eff; // native project time signature parameter
import bitwig.obf.JxG; // native automatable parameter interface
import bitwig.obf.aoP; // native beat rounding
import bitwig.obf.bMt; // native time signature encoding
import bitwig.obf.gZu; // native timeline event overload
import bitwig.obf.nEr; // time signature event
import com.bitwig.flt.document.core.master.CmH;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.bitwig.mods.agentbridge.ProjectAccess.MAX_BEAT;
import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class ArrangementMeter {
    record Change(String label, Supplier<Object> run) {}

    private final CmH document;
    private final Eff meter;

    ArrangementMeter(CmH document) {
        this.document = document;
        meter = document.jPe().rtH();
    }

    Object list(Arguments args, Function<Object, String> id) {
        args.only("project_id", "at_beat", "offset", "limit");
        int offset = args.integer("offset", 0, Integer.MAX_VALUE - 500, 0);
        int limit = args.integer("limit", 1, 500, 100);
        var changes = events(timeline());
        var result = fields("base", signature(meter.Anf()), "offset", offset, "total", changes.size(),
                "items", changes.stream().skip(offset).limit(limit).map(event -> info(event, id)).toList());
        if (args.has("at_beat")) {
            double beat = beat(args, "at_beat");
            result.put("effective", fields("beat", beat, "signature", signature(meter.byf(beat))));
        }
        return result;
    }

    Change plan(Arguments args, Function<Object, String> id) {
        return switch (args.string("action")) {
            case "add" -> add(args, id);
            case "update" -> update(args, id);
            case "delete" -> delete(args, id);
            case "set_base" -> base(args);
            default -> throw Arguments.invalid("action must be add, update, delete or set_base.");
        };
    }

    private Change add(Arguments args, Function<Object, String> id) {
        args.only("project_id", "action", "beat", "numerator_groups", "denominator", "ticks");
        double beat = beat(args, "beat");
        var existing = timeline();
        requireFreeBeat(existing, beat, null);
        int value = packed(args, meter.byf(beat));
        return new Change("Agent: Add Time Signature Change", () -> {
            if (existing == null) meter.WzF(); // provision the native Arranger meter lane
            var timeline = timeline();
            if (timeline == null) {
                throw new RequestError("meter_lane_unavailable", "Bitwig could not create an Arranger time signature lane.");
            }
            var event = nEr.beI(beat, value);
            timeline.MgQ((gZu) event);
            confirm(timeline, event, beat, value);
            return info(event, id);
        });
    }

    private Change update(Arguments args, Function<Object, String> id) {
        args.only("project_id", "action", "signature_id", "beat", "numerator_groups", "denominator", "ticks");
        if (!args.has("beat")) requireSignatureEdit(args);
        var timeline = timeline();
        var event = find(timeline, args.string("signature_id"), id);
        double beat = args.has("beat") ? beat(args, "beat") : event.ie();
        requireFreeBeat(timeline, beat, event);
        int value = packed(args, event.BBg());
        return new Change("Agent: Update Time Signature Change", () -> {
            if (event.BBg() != value) event.scr(value);
            if (event.ie() != beat) {
                // Changing the beat in place leaves Bitwig's meter timeline in its old order.
                timeline.Gef((gZu) event);
                event.scr(beat);
                timeline.MgQ((gZu) event);
            }
            confirm(timeline, event, beat, value);
            return info(event, id);
        });
    }

    private Change delete(Arguments args, Function<Object, String> id) {
        args.only("project_id", "action", "signature_id");
        var timeline = timeline();
        var event = find(timeline, args.string("signature_id"), id);
        var previous = info(event, id);
        return new Change("Agent: Delete Time Signature Change", () -> {
            timeline.Gef((gZu) event);
            if (timeline.beI().contains(event)) {
                throw new RequestError("meter_delete_unconfirmed", "Bitwig did not remove the time signature change.");
            }
            return fields("deleted", previous);
        });
    }

    private Change base(Arguments args) {
        args.only("project_id", "action", "numerator_groups", "denominator", "ticks");
        requireSignatureEdit(args);
        int value = packed(args, meter.Anf());
        return new Change("Agent: Set Base Time Signature", () -> {
            meter.gNZ(value);
            if (meter.Anf() != value) throw new RequestError("meter_edit_unconfirmed", "Bitwig did not set the base time signature.");
            return fields("base", signature(meter.Anf()));
        });
    }

    private BrN timeline() {
        var lane = document.jPe().Gef((JxG) meter);
        return lane == null ? null : lane.tWW().Fhl();
    }

    private static List<nEr> events(BrN timeline) {
        if (timeline == null) return List.of();
        var events = new ArrayList<nEr>();
        for (Object item : timeline.beI()) if (item instanceof nEr event) events.add(event);
        events.sort(Comparator.comparingDouble(nEr::ie));
        return events;
    }

    private static nEr find(BrN timeline, String wanted, Function<Object, String> id) {
        for (nEr event : events(timeline)) if (id.apply(event).equals(wanted)) return event;
        throw new RequestError("time_signature_not_found", "No time signature change matches " + wanted + ".");
    }

    private static void requireFreeBeat(BrN timeline, double beat, nEr except) {
        for (nEr event : events(timeline)) {
            if (event != except && event.ie() == beat) {
                throw new RequestError("meter_beat_occupied", "A time signature change already exists at that beat.");
            }
        }
    }

    private static void confirm(BrN timeline, nEr event, double beat, int value) {
        if (event.ie() != beat || event.BBg() != value || !timeline.beI().contains(event)) {
            throw new RequestError("meter_edit_unconfirmed", "Bitwig did not apply the requested time signature change.");
        }
    }

    private static void requireSignatureEdit(Arguments args) {
        if (!args.has("numerator_groups") && !args.has("denominator") && !args.has("ticks")) {
            throw Arguments.invalid("Provide numerator_groups, denominator or ticks.");
        }
    }

    private static double beat(Arguments args, String key) {
        return aoP.beI(args.number(key, 0, MAX_BEAT));
    }

    private static int packed(Arguments args, int previous) {
        int[] groups = {bMt.Bqk(previous), bMt.ymo(previous), bMt.scr(previous), bMt.wGt(previous)};
        if (args.has("numerator_groups")) {
            var input = args.array("numerator_groups", groups.length);
            if (input.isEmpty()) throw Arguments.invalid("Provide at least one numerator group.");
            groups = new int[4];
            for (int i = 0; i < input.size(); i++) {
                var item = input.get(i);
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber()) {
                    throw Arguments.invalid("Numerator groups must be integers from 1 to 63.");
                }
                double number = item.getAsDouble();
                if (number != Math.rint(number) || number < 1 || number > 63) {
                    throw Arguments.invalid("Numerator groups must be integers from 1 to 63.");
                }
                groups[i] = (int) number;
            }
        }
        int denominator = args.integer("denominator", 2, 16, bMt.Heb(previous));
        int ticks = args.integer("ticks", 8, 48, bMt.iMb(previous));
        int result = bMt.beI(groups[0], groups[1], groups[2], groups[3], denominator, ticks);
        if (!bMt.beI(result)) {
            throw Arguments.invalid("Bitwig does not support this combination of numerator groups, denominator and ticks.");
        }
        return result;
    }

    private static Map<String, Object> signature(int value) {
        var groups = new ArrayList<Integer>(4);
        for (int group : new int[] {bMt.Bqk(value), bMt.ymo(value), bMt.scr(value), bMt.wGt(value)}) {
            if (group > 0) groups.add(group);
        }
        return fields("numerator", bMt.byf(value), "numerator_groups", groups, "denominator", bMt.Heb(value),
                "ticks", bMt.iMb(value));
    }

    private static Map<String, Object> info(nEr event, Function<Object, String> id) {
        return fields("id", id.apply(event), "beat", event.ie(), "signature", signature(event.BBg()));
    }
}
