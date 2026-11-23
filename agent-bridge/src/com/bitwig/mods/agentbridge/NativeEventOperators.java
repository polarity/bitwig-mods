package com.bitwig.mods.agentbridge;

import bitwig.obf.CCT; // Launcher clip event editor
import bitwig.obf.TKQ; // one event in a clip editor
import bitwig.obf.Tjg; // native note and audio event editor
import bitwig.obf.UQU; // native Occurrence condition
import bitwig.obf.gum; // Recurrence length and step encoding
import bitwig.obf.pVr; // native note or audio event
import bitwig.obf.poA; // native audio event
import bitwig.obf.uVS; // Arranger clip event editor
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.master.CmH;
import com.google.gson.JsonArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Edits Bitwig's note and audio event Operators. */
final class NativeEventOperators {
    private final CmH document;
    private final Clip clip;
    private final boolean launcher;
    private final Function<Object, String> id;

    NativeEventOperators(CmH document, Clip clip, boolean launcher, Function<Object, String> id) {
        this.document = document;
        this.clip = clip;
        this.launcher = launcher;
        this.id = id;
    }

    Object read(String eventId, boolean repeatsOnly) {
        var event = find(eventId);
        var result = repeatsOnly ? repeatState(event) : fields(
                "chance", chanceState(event), "occurrence", occurrenceState(event),
                "recurrence", recurrenceState(event), "repeats", operatorRepeatsState(event));
        result.put("clip_id", id.apply(clip));
        result.put("event_id", eventId);
        return result;
    }

    Object edit(JsonArray operations, boolean repeatsOnly) {
        var results = new ArrayList<Map<String, Object>>();
        for (var item : operations) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each Operator edit must be an object.");
            var op = new Arguments(item.getAsJsonObject());
            try {
                var event = find(op.string("event_id"));
                var result = repeatsOnly ? editRepeats(event, op) : editOperator(event, op);
                result.put("event_id", op.string("event_id"));
                result.put("op", op.string("op"));
                results.add(result);
            } catch (RequestError failure) {
                throw new RequestError(failure.code, "Operator edit " + results.size() + ": " + failure.getMessage());
            }
        }
        return fields("clip_id", id.apply(clip), "results", results);
    }

    private Map<String, Object> editRepeats(pVr event, Arguments op) {
        return switch (op.string("op")) {
            case "set" -> setRepeats(event, op, true);
            case "slice" -> slice(event, op);
            default -> throw Arguments.invalid("op must be set or slice.");
        };
    }

    private Map<String, Object> editOperator(pVr event, Arguments op) {
        return switch (op.string("op")) {
            case "chance" -> setChance(event, op);
            case "occurrence" -> setOccurrence(event, op);
            case "recurrence" -> setRecurrence(event, op);
            case "repeats" -> setRepeats(event, op, false);
            case "slice_repeats" -> slice(event, op);
            default -> throw Arguments.invalid("Choose chance, occurrence, recurrence, repeats or slice_repeats.");
        };
    }

    private static Map<String, Object> setChance(pVr event, Arguments args) {
        args.only("op", "event_id", "enabled", "probability");
        if (args.has("probability")) event.byf(args.number("probability", 0, 1)); // Chance value
        if (args.has("enabled")) event.BBg(args.bool("enabled")); // Chance toggle
        requireChange(args);
        return chanceState(event);
    }

    private static Map<String, Object> setOccurrence(pVr event, Arguments args) {
        args.only("op", "event_id", "enabled", "condition");
        if (args.has("condition")) {
            UQU condition;
            try {
                condition = UQU.valueOf(args.string("condition").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException failure) {
                throw Arguments.invalid("Choose a native Occurrence condition.");
            }
            if (event.Gef(condition) != condition) {
                throw Arguments.invalid("Occurrence conditions based on the previous key or channel require a note event.");
            }
            event.beI(condition); // Occurrence condition
        }
        if (args.has("enabled")) event.unz(args.bool("enabled")); // Occurrence toggle
        requireChange(args);
        return occurrenceState(event);
    }

    private static Map<String, Object> setRecurrence(pVr event, Arguments args) {
        args.only("op", "event_id", "enabled", "steps");
        if (args.has("steps")) {
            var steps = args.array("steps", 8);
            if (steps.isEmpty()) throw Arguments.invalid("Recurrence needs one to eight steps.");
            int flags = 0;
            for (int index = 0; index < steps.size(); index++) {
                var item = steps.get(index);
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isBoolean()) {
                    throw Arguments.invalid("Each Recurrence step must be true or false.");
                }
                flags = gum.beI(flags, index, steps.size() == 1 || item.getAsBoolean());
            }
            event.PJ3(gum.beI(steps.size(), flags)); // combine cycle length and step flags
        }
        if (args.has("enabled")) event.Anf(args.bool("enabled")); // Recurrence toggle
        requireChange(args);
        return recurrenceState(event);
    }

    private static Map<String, Object> setRepeats(pVr event, Arguments args, boolean repeatsOnly) {
        if (repeatsOnly) args.only("op", "event_id", "mode", "rate", "curve");
        else args.only("op", "event_id", "mode", "rate", "curve", "enabled", "fade");
        Integer rate = null;
        if (args.has("mode")) {
            rate = switch (args.string("mode")) {
                case "off" -> {
                    if (args.has("rate")) throw Arguments.invalid("rate is only used with count or division.");
                    yield 0;
                }
                case "count" -> args.integer("rate", 2, 128) - 1;
                case "division" -> 1 - args.integer("rate", 2, 128);
                default -> throw Arguments.invalid("mode must be off, count or division.");
            };
        } else if (args.has("rate")) {
            throw Arguments.invalid("rate is only used with count or division.");
        }
        requireChange(args);
        Double curve = args.has("curve") ? args.number("curve", -1, 1) : null;
        Double fade = args.has("fade") ? args.number("fade", 0, 1) : null;
        if (fade != null && !(event instanceof poA)) throw Arguments.invalid("Repeat Fade requires an audio event.");
        if (rate != null) {
            event.gNZ(rate); // signed native repeat rate
            if (repeatsOnly || !args.has("enabled")) event.byf(rate != 0); // enable the Repeats operator
        }
        if (args.has("enabled")) event.byf(args.bool("enabled"));
        if (curve != null) event.ymo(curve); // repeat curve
        if (fade != null && event instanceof poA audio) audio.Ml2(fade); // normalized Repeat Fade
        return repeatsOnly ? repeatState(event) : operatorRepeatsState(event);
    }

    private Map<String, Object> slice(pVr event, Arguments args) {
        args.only("op", "event_id");
        if (effectiveRate(event) == 0) return fields("event_ids", List.of(id.apply(event)), "sliced", false);
        var others = Collections.newSetFromMap(new IdentityHashMap<pVr, Boolean>());
        events().stream().filter(candidate -> candidate != event).forEach(others::add);
        var editorContext = document.PqZ();
        var context = launcher ? editorContext.yAy() : editorContext.DYQ();
        if (context == null) throw new RequestError("slice_unavailable", "Bitwig has no clip edit context.");
        Tjg editor = launcher ? CCT.Xit() : uVS.UIe();
        editor.Anf(TKQ.beI(event, ArrangerEdits.clip(clip), 0, context), context); // native Slice at Repeats

        var live = events();
        var parts = live.stream().filter(candidate -> !others.contains(candidate))
                .sorted(Comparator.comparingDouble(pVr::ie)).toList();
        if (parts.isEmpty() || parts.stream().anyMatch(part -> part == event || effectiveRate(part) != 0)) {
            throw new RequestError("slice_failed", "Bitwig did not return the expected independent events.");
        }
        return fields("event_ids", parts.stream().map(id).toList(), "sliced", true);
    }

    private static Map<String, Object> chanceState(pVr event) {
        return fields("enabled", event.af(), "probability", event.kwH());
    }

    private static Map<String, Object> occurrenceState(pVr event) {
        return fields("enabled", event.Hqm(), "condition", event.nhI().name().toLowerCase(Locale.ROOT));
    }

    private static Map<String, Object> recurrenceState(pVr event) {
        int encoded = event.fmw();
        int length = gum.byf(encoded);
        if (length == 1) return fields("enabled", event.XUO(), "steps", List.of(true));
        var steps = new ArrayList<Boolean>(length);
        for (int index = 0; index < length; index++) steps.add(gum.Gef(encoded, index));
        return fields("enabled", event.XUO(), "steps", steps);
    }

    private static Map<String, Object> repeatState(pVr event) {
        return repeatState(event, effectiveRate(event));
    }

    private static Map<String, Object> operatorRepeatsState(pVr event) {
        var state = repeatState(event, event.neH());
        state.put("enabled", event.IvP());
        if (event instanceof poA audio) state.put("fade", audio.vUU());
        return state;
    }

    private static Map<String, Object> repeatState(pVr event, int rate) {
        String mode = rate == 0 ? "off" : rate > 0 ? "count" : "division";
        return fields("mode", mode, "rate", rate == 0 ? null : Math.abs(rate) + 1, "curve", event.iFu());
    }

    private static int effectiveRate(pVr event) {
        return event.IvP() ? event.neH() : 0;
    }

    private static void requireChange(Arguments args) {
        if (args.json().size() == 2) throw Arguments.invalid("Provide a property to change.");
    }

    private pVr find(String eventId) {
        for (pVr event : events()) {
            if (id.apply(event).equals(eventId)) return event;
        }
        throw missing("event", eventId);
    }

    private List<pVr> events() {
        var events = new ArrayList<pVr>();
        for (Object wrapper : clip.getContent().getEventTimeline().getEvents()) {
            if (wrapper instanceof ApiObject object && object.getTarget() instanceof pVr model) events.add(model);
        }
        return events;
    }
}
