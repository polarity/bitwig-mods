package com.bitwig.mods.agentbridge;

import bitwig.obf.DyF; // native audio clip
import bitwig.obf.Csh; // take-lane edit target
import bitwig.obf.Epk; // audio clip content, including comping
import bitwig.obf.GhC; // native comp region
import bitwig.obf.aoP; // Bitwig beat rounding
import bitwig.obf.ee; // native timeline edit context
import bitwig.obf.gZu; // native timeline event
import bitwig.obf.poA; // native audio event
import bitwig.obf.uoj; // take-lane identity
import bitwig.obf.vQo; // native take lane
import com.bitwig.base.geom.WNY;
import com.google.gson.JsonArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.MAX_BEAT;
import static com.bitwig.mods.agentbridge.ProjectAccess.MIN_LENGTH;
import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Exposes the clip's native take lanes and composition timeline. */
final class NativeComping {
    private final DyF clip;
    private final Epk content;
    private final Function<Object, String> id;
    private WNY rebuild;

    NativeComping(DyF clip, Function<Object, String> id) {
        this.clip = clip;
        this.content = clip.xGy();
        this.id = id;
    }

    Map<String, Object> read() {
        var takes = new ArrayList<Map<String, Object>>();
        for (int index = 0; index < content.Bqk(); index++) {
            var take = content.sCA(index);
            var lane = take.beI(false);
            var events = new ArrayList<Map<String, Object>>();
            if (lane != null) {
                for (Object item : lane.beI()) {
                    if (item instanceof poA event) {
                        var file = event.GKF();
                        events.add(fields("start_beat", event.ie(), "length_beats", event.ckt(),
                                "path", file == null || file.tWW() == null ? null : file.tWW().getAbsolutePath()));
                    }
                }
            }
            takes.add(fields("id", id.apply(take), "index", index, "name", take.VNw(), "source_start_beat", take.BCC(),
                    "length_beats", take.mEL(), "start_beat", take.dvk(), "events", events));
        }
        return fields("clip_id", id.apply(clip), "takes", takes, "regions", regions().stream().map(this::regionState).toList());
    }

    Object edit(JsonArray operations, Function<Arguments, DyF> sourceClip) {
        var results = new ArrayList<Object>();
        for (var item : operations) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each comp edit must be an object.");
            var op = new Arguments(item.getAsJsonObject());
            try {
                results.add(apply(op, sourceClip));
            } catch (RequestError failure) {
                throw new RequestError(failure.code, "Comp edit " + results.size() + ": " + failure.getMessage());
            }
        }
        refresh();
        var result = read();
        result.put("results", results);
        return result;
    }

    private Object apply(Arguments op, Function<Arguments, DyF> sourceClip) {
        String name = op.string("op");
        switch (name) {
            case "initialize" -> {
                op.only("op");
                initialize();
                return fields("op", name, "take_id", id.apply(content.sCA(0)));
            }
            case "store_composite" -> {
                op.only("op");
                initialize();
                refresh();
                var take = snapshotTake(clip, null, true);
                return fields("op", name, "take_id", id.apply(take));
            }
            case "copy_take" -> {
                op.only("op", "source", "name");
                var source = sourceClip.apply(new Arguments(op.object("source")));
                refresh();
                requireAudio(source.xGy());
                initialize();
                refresh();
                var take = snapshotTake(source, op.has("name") ? takeName(op) : null, false);
                return fields("op", name, "take_id", id.apply(take));
            }
            case "update_take" -> {
                op.only("op", "take_id", "name", "start_beat");
                if (op.json().size() == 2) throw Arguments.invalid("Provide a take property to change.");
                var take = take(op.string("take_id"));
                if (op.has("name")) take.beI(takeName(op));
                if (op.has("start_beat")) {
                    double start = beat(op, "start_beat", -MAX_BEAT, MAX_BEAT);
                    markTake(take);
                    take.BBg(start);
                }
                return fields("op", name, "take_id", id.apply(take));
            }
            case "move_take" -> {
                op.only("op", "take_id", "index");
                var take = take(op.string("take_id"));
                int current = content.beI((uoj) take);
                int index = op.integer("index", 0, content.Bqk() - 1);
                if (current != index) content.beI((Csh) take, current < index ? index + 1 : index);
                if (content.beI((uoj) take) != index) throw unconfirmed("reorder the take");
                return fields("op", name, "take_id", id.apply(take), "index", index);
            }
            case "fold_take" -> {
                op.only("op", "take_id", "length_beats");
                var take = take(op.string("take_id"));
                double length = beat(op, "length_beats", MIN_LENGTH, MAX_BEAT);
                markTake(take);
                content.beI(take, length); // native Fold to Takes
                return fields("op", name, "take_count", content.Bqk());
            }
            case "delete_take" -> {
                op.only("op", "take_id");
                var take = take(op.string("take_id"));
                markTake(take);
                content.beI(List.of(take)); // Delete Take also removes its regions
                if (content.beI((uoj) take) >= 0) throw unconfirmed("delete the take");
                return fields("op", name, "take_id", op.string("take_id"));
            }
            case "set_region" -> {
                op.only("op", "take_id", "start_beat", "end_beat", "offset_beats", "gain");
                var take = take(op.string("take_id"));
                double start = beat(op, "start_beat", -MAX_BEAT, MAX_BEAT);
                double end = beat(op, "end_beat", -MAX_BEAT, MAX_BEAT);
                if (end - start < MIN_LENGTH) throw Arguments.invalid("The comp region must have a positive playable range.");
                mark(start, end);
                var region = GhC.beI(start, end - start);
                region.sCA((Csh) take);
                updateRegion(region, op);
                content.ie().beI((gZu) region, (ee) null); // native swipe insertion trims overlapping regions
                if (!regions().contains(region)) throw unconfirmed("set the comp region");
                return fields("op", name, "region", regionState(region));
            }
            case "update_region" -> {
                op.only("op", "region_id", "take_id", "start_beat", "end_beat", "offset_beats", "gain");
                if (op.json().size() == 2) throw Arguments.invalid("Provide a region property to change.");
                var region = region(op.string("region_id"));
                mark(region.ie(), region.oiY());
                double start = op.has("start_beat") ? beat(op, "start_beat", -MAX_BEAT, MAX_BEAT) : region.ie();
                double end = op.has("end_beat") ? beat(op, "end_beat", -MAX_BEAT, MAX_BEAT) : region.oiY();
                if (end - start < MIN_LENGTH) throw Arguments.invalid("The comp region must have a positive playable range.");
                if (start != region.ie() || end != region.oiY()) {
                    content.ie().beI((gZu) region, false);
                    region.scr(start);
                    region.Bqk(aoP.beI(end - start));
                    mark(start, end);
                    content.ie().beI((gZu) region, (ee) null);
                    if (!regions().contains(region)) throw unconfirmed("resize the comp region");
                }
                if (op.has("take_id")) region.sCA((Csh) take(op.string("take_id")));
                updateRegion(region, op);
                return fields("op", name, "region", regionState(region));
            }
            case "delete_region" -> {
                op.only("op", "region_id");
                var region = region(op.string("region_id"));
                mark(region.ie(), region.oiY());
                content.ie().beI((gZu) region, false);
                if (regions().contains(region)) throw unconfirmed("delete the comp region");
                return fields("op", name, "region_id", op.string("region_id"));
            }
            default -> throw Arguments.invalid("Unknown comp operation: " + name);
        }
    }

    private void initialize() {
        if (content.Bqk() > 0) return;
        requireAudio(content);
        content.beI(clip); // move the plain clip's original events to its first take and select that take
        if (content.Bqk() != 1) throw unconfirmed("initialize comping");
        markTake(content.sCA(0));
    }

    private vQo snapshotTake(DyF source, String name, boolean storeComposite) {
        var copied = source.xGy().QDQ().BCC();
        double sourceStart = source.vce().ie();
        double start = clip.vce().ie();
        double length = source.ckt();
        if (storeComposite) {
            // Match Store Timeline as Take, including audio outside the clip's visible bounds.
            double end = Math.max(copied.ccv(), Math.max(source.vce().oiY(), source.GwM()));
            sourceStart = Math.min(copied.Bqd(), Math.min(sourceStart, source.dD_()));
            start = sourceStart;
            length = end - sourceStart;
        }
        int number = content.sCA(false);
        var take = vQo.beI(aoP.beI(start), aoP.beI(sourceStart), aoP.beI(length), copied);
        take.beI(name == null ? "Take " + (number + 1) : name);
        take.beI(number);
        content.beI(copied);
        content.Gef(take, storeComposite ? 0 : content.Bqk());
        if (content.beI((uoj) take) < 0) throw unconfirmed("store the take");
        return take;
    }

    private static void requireAudio(Epk audio) {
        var lane = audio.Xit();
        if (lane == null || lane.Hqm() == 0) throw Arguments.invalid("The audio clip has no events to use as a take.");
    }

    private void refresh() {
        if (rebuild != null) {
            content.beI(rebuild); // regenerate the affected composite audio through Bitwig's comp engine
            rebuild = null;
        }
    }

    private void mark(double start, double end) {
        var range = new WNY(start, end);
        rebuild = rebuild == null ? range : rebuild.Gef(range);
    }

    private void markTake(vQo take) {
        for (var region : regions()) {
            if (region.LYs() == take) mark(region.ie(), region.oiY());
        }
    }

    private static void updateRegion(GhC region, Arguments op) {
        if (op.has("offset_beats")) region.byf(beat(op, "offset_beats", -MAX_BEAT, MAX_BEAT));
        if (op.has("gain")) region.beI(op.number("gain", 0, 2));
    }

    private Map<String, Object> regionState(GhC region) {
        var take = region.LYs();
        return fields("id", id.apply(region), "start_beat", region.ie(), "end_beat", region.oiY(),
                "take_id", take == null ? null : id.apply(take), "offset_beats", region.PJ3(), "gain", region.byf());
    }

    private List<GhC> regions() {
        var regions = new ArrayList<GhC>();
        var timeline = content.ie();
        for (int index = 0; index < timeline.Hqm(); index++) regions.add(timeline.Gef(index));
        return regions;
    }

    private GhC region(String wanted) {
        for (var candidate : regions()) if (id.apply(candidate).equals(wanted)) return candidate;
        throw missing("comp region", wanted);
    }

    private vQo take(String wanted) {
        for (int index = 0; index < content.Bqk(); index++) {
            var candidate = content.sCA(index);
            if (id.apply(candidate).equals(wanted)) return candidate;
        }
        throw missing("take", wanted);
    }

    private static String takeName(Arguments op) {
        String name = op.string("name");
        if (name.isBlank() || name.length() > 256) throw Arguments.invalid("Take names need 1 to 256 characters.");
        return name;
    }

    private static double beat(Arguments op, String key, double low, double high) {
        return aoP.beI(op.number(key, low, high));
    }

    private static RequestError unconfirmed(String action) {
        return new RequestError("comp_edit_unconfirmed", "Bitwig did not " + action + ".");
    }
}
