package com.bitwig.mods.agentbridge;

import com.bitwig.mods.agentbridge.RelativeAutomation.Mode;
import bitwig.obf.BrN; // automation point timeline
import bitwig.obf.ENH; // automation clip content
import bitwig.obf.NSu; // point factory and value domain
import bitwig.obf.Pb; // audio or note clip
import bitwig.obf.Wg; // native lane
import bitwig.obf.aG; // continuous native value range
import bitwig.obf.aoP; // Bitwig beat rounding
import bitwig.obf.aus; // point with interpolation and curvature
import bitwig.obf.eIn; // persistent parameter lane
import bitwig.obf.eOj; // automation clip
import bitwig.obf.gZu; // timeline event
import bitwig.obf.jSU; // removable timeline point
import bitwig.obf.oq1; // automation point
import bitwig.obf.pgS; // track automation container
import bitwig.obf.r1; // hold or linear interpolation
import com.bitwig.flt.document.core.iface.Lpf; // automation lane address
import com.bitwig.flt.document.core.master.PES; // parameter address
import com.bitwig.flt.document.core.master.device.itZ; // native modulator grid

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Operates on individual native points in the arranger lane or one clip's own content. */
final class NativeAutomation {
    private static final double MAX_BEAT = 1_000_000;
    private final pgS lanes;
    private final int sceneCount;
    private final Function<Object, String> id;
    private final aG bpmRange;

    NativeAutomation(pgS lanes, int sceneCount, Function<Object, String> id) {
        this(lanes, sceneCount, id, null);
    }

    NativeAutomation(pgS lanes, int sceneCount, Function<Object, String> id, aG bpmRange) {
        this.lanes = lanes;
        this.sceneCount = sceneCount;
        this.id = id;
        this.bpmRange = bpmRange;
    }

    private List<eIn> lanes() {
        var result = new ArrayList<eIn>();
        for (Object item : lanes.tWW().toList()) if (item instanceof eIn lane) result.add(lane);
        return result;
    }

    record AutomationClip(eOj event, Integer scene) {}

    private List<AutomationClip> clips(eIn lane) {
        var result = new ArrayList<AutomationClip>();
        for (Object item : lane.tWW().beI()) {
            if (item instanceof eOj clip) result.add(new AutomationClip(clip, null));
        }
        for (int scene = 0; scene < sceneCount; scene++) {
            var slot = lane.SQL().unz(scene);
            if (slot != null && slot.beI() instanceof eOj clip) result.add(new AutomationClip(clip, scene));
        }
        return result;
    }

    List<Object> list() {
        var result = new ArrayList<>();
        for (eIn lane : lanes()) {
            var summary = laneSummary(lane);
            summary.put("automation_clips", listClips(lane));
            result.add(summary);
        }
        return result;
    }

    void addSnapshot(Map<String, Object> track, int limit) {
        var owned = lanes();
        track.put("automation_lane_count", owned.size());
        track.put("automation_lanes", owned.stream().limit(limit).map(this::laneSummary).toList());
    }

    private Map<String, Object> laneSummary(eIn lane) {
        var relative = RelativeAutomation.resolve(lane.qGB());
        return fields("id", id.apply(lane), "name", lane.aH_(), "mode", RelativeAutomation.mode(relative).label,
                "parameter_name", relative == null ? lane.aH_() : relative.parameter().neH().aH_(),
                "track_point_count", points(lane.tWW().Fhl()).size());
    }

    List<Map<String, Object>> listClips(eIn lane) {
        return lane == null ? List.of() : clips(lane).stream().map(this::clipInfo).toList();
    }

    private Map<String, Object> clipInfo(AutomationClip clip) {
        eOj event = clip.event();
        Pb source = event.qVz();
        return fields("id", id.apply(event), "source_clip_id", source == null ? null : id.apply(source),
                "view", clip.scene() == null ? "arranger" : "launcher", "scene_index", clip.scene(),
                "start_beat", clip.scene() == null ? event.ie() : null, "length_beats", event.oiY() - event.ie(),
                "play_start_beat", event.dD_(), "loop_enabled", event.Xit(),
                "point_count", points(event.mEL()).size());
    }

    record Target(eIn lane, PES address, AutomationClip clip, Pb source, Integer scene, Mode mode, aG parameterRange) {
        boolean clipLocal() { return clip != null || source != null; }
        BrN curve() {
            if (clip != null) return clip.event().mEL();
            return source == null && lane != null ? lane.tWW().Fhl() : null;
        }
    }

    Target target(Arguments args, PES address, Pb source, Integer scene, boolean create) {
        Mode requested = Mode.requested(args);
        boolean clipLocal = source != null || args.has("automation_clip_id");
        if (requested != null && requested != Mode.ABSOLUTE && !clipLocal) {
            throw Arguments.invalid("Relative automation requires clip_id or automation_clip_id.");
        }
        eIn lane;
        Mode mode;
        aG parameterRange = null;
        if (address == null) {
            String laneId = args.string("lane_id");
            lane = lanes().stream().filter(item -> id.apply(item).equals(laneId)).findFirst()
                    .orElseThrow(() -> missing("automation lane", laneId));
            address = lane.qGB();
            mode = RelativeAutomation.mode(RelativeAutomation.resolve(address));
            if (requested != null && requested != mode) {
                throw Arguments.invalid("The selected automation lane has mode " + mode.label + ".");
            }
        } else if (requested != null && requested != Mode.ABSOLUTE) {
            lane = relativeLane(address, requested);
            if (lane == null) throw new RequestError("relative_route_missing",
                    "This parameter has no matching relative automation routing. Use automation_create_relative_route first.");
            address = lane.qGB();
            mode = requested;
        } else {
            lane = lanes.sCA((Lpf) address);
            mode = Mode.ABSOLUTE;
            // A parameter-based write follows the base route after its absolute lane has moved.
            if (lane == null && address.LYs() instanceof aG range) {
                eIn multiplier = relativeLane(address, Mode.MULTIPLICATIVE);
                if (multiplier != null) {
                    PES baseAddress = RelativeAutomation.resolve(multiplier.qGB()).base();
                    if (baseAddress != null) {
                        address = baseAddress;
                        lane = lanes.sCA((Lpf) address);
                        parameterRange = range;
                    }
                }
            }
        }
        if (args.has("automation_clip_id")) {
            String clipId = args.string("automation_clip_id");
            if (lane != null) {
                for (AutomationClip clip : clips(lane)) {
                    if (id.apply(clip.event()).equals(clipId)) {
                        return new Target(lane, address, clip, null, clip.scene(), mode, parameterRange);
                    }
                }
            }
            throw missing("automation clip", clipId);
        }
        if (source != null && lane != null) {
            AutomationClip match = null;
            for (AutomationClip clip : clips(lane)) {
                boolean matches = scene != null ? scene.equals(clip.scene())
                        : clip.scene() == null && clip.event().qVz() == source;
                if (matches) {
                    if (match != null) throw Arguments.invalid("Several automation clips match. Use automation_clip_id.");
                    match = clip;
                }
            }
            if (match != null) return new Target(lane, address, match, source, scene, mode, parameterRange);
            if (create && scene == null) {
                for (Object item : lane.tWW().beI()) {
                    if (item instanceof eOj clip && clip.ie() < source.oiY() && clip.oiY() > source.ie()) {
                        throw new RequestError("automation_overlap", "An existing automation clip overlaps this range. Use its automation_clip_id.");
                    }
                }
            }
        }
        return new Target(lane, address, null, source, scene, mode, parameterRange);
    }

    private eIn relativeLane(PES address, Mode mode) {
        eIn match = null;
        for (eIn candidate : lanes()) {
            var relative = RelativeAutomation.resolve(candidate.qGB());
            if (relative == null || relative.mode() != mode || relative.parameter().neH() != address.neH()) continue;
            if (match != null) throw Arguments.invalid("Several relative lanes match. Select a lane_id from automation_list.");
            match = candidate;
        }
        return match;
    }

    Supplier<Object> createRelativeRoute(PES address, itZ grid, Arguments args) {
        Mode mode = Mode.requested(args);
        if (mode == null || mode == Mode.ABSOLUTE) {
            throw Arguments.invalid("mode must be additive or multiplicative.");
        }
        eIn existing = relativeLane(address, mode);
        if (existing != null) {
            var setup = RelativeAutomation.resolve(existing.qGB());
            eIn base = setup.base() == null ? null : lanes.sCA((Lpf) setup.base());
            return () -> routeInfo(existing, mode, false, base);
        }

        var routing = new RelativeRouting(address, grid, mode);
        eIn absolute = mode == Mode.MULTIPLICATIVE ? lanes.sCA((Lpf) address) : null;
        var transfer = absolute == null ? null : new BaseAutomationTransfer(absolute, clips(absolute), routing.scale());
        int sourceIndex = absolute == null ? -1 : lanes.tWW().toList().indexOf(absolute);
        return () -> routing.create(route -> {
            try {
                eIn lane = lanes.Gef(route.address(), false, false, false);
                eIn base = route.baseAddress() == null ? null : lanes.Gef(route.baseAddress(), false, false, false);
                if (lane == null || (route.baseAddress() != null && base == null)) {
                    throw new RequestError("relative_route_failed", "Bitwig did not create the automation lanes.");
                }
                if (transfer != null) transfer.copyTo(base);
                var result = routeInfo(lane, mode, true, base);
                if (absolute != null) lanes.beI((Wg) absolute, true);
                return result;
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                try {
                    if (absolute != null && lanes.sCA((Lpf) address) == null) {
                        lanes.beI((Wg) absolute, sourceIndex);
                    }
                    removeLane(route.baseAddress());
                    removeLane(route.address());
                } catch (RuntimeException | LinkageError | AssertionError rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
        });
    }

    private void removeLane(PES address) {
        eIn lane = address == null ? null : lanes.sCA((Lpf) address);
        if (lane != null) lanes.beI((Wg) lane, true);
    }

    private Object routeInfo(eIn lane, Mode mode, boolean created, eIn base) {
        return fields("lane_id", id.apply(lane), "name", lane.aH_(), "mode", mode.label, "created", created,
                "base_lane_id", base == null ? null : id.apply(base));
    }

    Map<String, Object> read(Target target, Arguments args) {
        BrN curve = target.curve();
        var points = points(curve);
        int offset = args.integer("offset", 0, Integer.MAX_VALUE, 0);
        int limit = args.integer("limit", 1, 500, 100);
        var result = scope(target);
        result.put("point_count", points.size());
        result.put("offset", offset);
        result.put("points", points.stream().skip(offset).limit(limit)
                .map(point -> pointInfo(point, curve.bT_(), target.mode())).toList());
        return result;
    }

    Supplier<Object> set(Target target, Arguments args) {
        double beat = beat(target, args);
        double value = pointValue(target, args);
        BrN curve = target.curve();
        oq1 existing = pointAt(curve, beat, null);
        NSu factory = curve == null ? target.address().LYs() : curve.bT_();
        if (factory == null) throw Arguments.invalid("This automation lane has no value range.");
        boolean changeInterpolation = args.has("interpolation");
        boolean changeBend = args.has("curve");
        r1 interpolation = changeInterpolation ? switch (args.string("interpolation")) {
            case "hold" -> r1.beI;
            case "linear" -> r1.Gef;
            default -> throw Arguments.invalid("interpolation must be hold or linear.");
        } : existing instanceof aus point ? point.MgQ() : bpmRange == null ? r1.Gef : r1.beI;
        double bend = changeBend ? args.number("curve", -1, 1) : existing == null ? 0 : existing.dT_();
        if (!(factory.beI(beat, value, interpolation, bend) instanceof oq1 replacement)) {
            throw Arguments.invalid("This automation value range does not accept points.");
        }
        if (!(replacement instanceof aus) && (changeInterpolation || changeBend)) {
            throw Arguments.invalid("This automation value range has fixed interpolation.");
        }
        if (existing != null && replacement.getClass() != existing.getClass()) {
            throw Arguments.invalid("This point uses a different native value type.");
        }
        // The native tempo action anchors the original tempo at zero when it creates a lane later in the song.
        oq1 anchor = bpmRange != null && target.lane() == null && beat > 0
                ? (oq1) factory.beI(0, target.address().neH().FOm(), r1.beI, 0) : null;
        return () -> {
            Target destination = curve == null ? materialize(target) : target;
            BrN points = destination.curve();
            if (anchor != null && pointAt(points, 0, null) == null) {
                insert(points, anchor);
                if (anchor instanceof aus shaped) shaped.MgQ(r1.beI);
            }
            if (existing == null) {
                insert(points, replacement);
                // Bitwig's tempo factory ignores the requested interpolation on new points.
                if (bpmRange != null && replacement instanceof aus shaped) {
                    shaped.MgQ(interpolation);
                }
            } else if (existing instanceof aus point && replacement instanceof aus shaped) {
                // Update only these fields, preserving the point's other native settings.
                point.iMb(shaped.beI());
                if (changeInterpolation) point.MgQ(interpolation);
                if (changeBend) point.jTs(bend);
            } else {
                existing.beI(replacement);
            }
            return changed(destination, existing == null ? replacement : existing);
        };
    }

    Supplier<Object> move(Target target, Arguments args) {
        oq1 point = findPoint(target, args);
        double beat = beat(target, args);
        BrN curve = target.curve();
        if (beat == point.ie()) return () -> changed(target, point);
        if (pointAt(curve, beat, point) != null) {
            throw new RequestError("automation_overlap", "An automation point already exists at that beat.");
        }
        return () -> {
            double before = point.ie();
            curve.beI((jSU) point);
            try {
                point.h_(beat);
                insert(curve, point);
            } catch (RuntimeException failure) {
                if (curve.beI().contains(point)) curve.beI((jSU) point);
                point.h_(before);
                insert(curve, point);
                throw failure;
            }
            return changed(target, point);
        };
    }

    Supplier<Object> delete(Target target, Arguments args) {
        oq1 point = findPoint(target, args);
        return () -> {
            var result = scope(target);
            result.put("deleted_point_id", id.apply(point));
            target.curve().beI((jSU) point);
            return result;
        };
    }

    Supplier<Object> createArrangerClip(Target target, double start, double length) {
        return createArrangerClip(target, start, length, List.of());
    }

    Supplier<Object> createArrangerClip(Target target, double start, double length, Arguments args) {
        return createArrangerClip(target, start, length, parsePoints(target, args, 0, length));
    }

    private Supplier<Object> createArrangerClip(Target target, double start, double length, List<oq1> points) {
        var lane = target.lane();
        if (lane != null) for (Object item : lane.tWW().beI()) {
            if (item instanceof eOj clip && clip.ie() < start + length && start < clip.oiY()) {
                throw new RequestError("automation_overlap", "An existing automation clip overlaps this range.");
            }
        }
        return () -> {
            eIn destination = lane == null ? materialize(target).lane() : lane;
            var clip = eOj.beI(start, length, 0, ENH.beI(destination.qGB()));
            var arranger = destination.tWW();
            arranger.beI((gZu) clip, arranger.sCA(start, false));
            if (clip.ie() != start || Math.abs(clip.oiY() - start - length) > 1e-8
                    || !arranger.beI().contains(clip)) {
                throw new RequestError("automation_clip_unconfirmed", "Bitwig did not insert the automation clip.");
            }
            for (oq1 point : points) insert(clip.mEL(), point);
            var result = clipInfo(new AutomationClip(clip, null));
            result.put("lane_id", id.apply(destination));
            return result;
        };
    }

    Supplier<Object> replacePoints(Target target, Arguments args) {
        var replacement = parsePoints(target, args, target.clipLocal() ? -MAX_BEAT : 0, MAX_BEAT);
        return () -> {
            Target destination = target.curve() == null && !replacement.isEmpty() ? materialize(target) : target;
            BrN curve = destination.curve();
            if (curve != null) {
                for (oq1 point : points(curve)) curve.beI((jSU) point);
                for (oq1 point : replacement) insert(curve, point);
            }
            var result = scope(destination);
            result.put("point_count", points(curve).size());
            return result;
        };
    }

    private List<oq1> parsePoints(Target target, Arguments args, double minimum, double maximum) {
        BrN curve = target.curve();
        NSu factory = curve == null ? target.address().LYs() : curve.bT_();
        if (factory == null) throw Arguments.invalid("This automation lane has no value range.");
        var result = new ArrayList<oq1>();
        double previous = Double.NEGATIVE_INFINITY;
        for (var item : args.array("points", 4096)) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each point must be an object.");
            var point = new Arguments(item.getAsJsonObject());
            point.only("beat", "value", "relative_value", "interpolation", "curve");
            double beat = aoP.beI(point.number("beat", minimum, maximum));
            if (beat <= previous) throw Arguments.invalid("Point beats must increase after Bitwig's beat rounding.");
            previous = beat;
            var interpolation = switch (point.string("interpolation", "linear")) {
                case "hold" -> r1.beI;
                case "linear" -> r1.Gef;
                default -> throw Arguments.invalid("interpolation must be hold or linear.");
            };
            double bend = point.has("curve") ? point.number("curve", -1, 1) : 0;
            if (!(factory.beI(beat, pointValue(target, point), interpolation, bend) instanceof oq1 nativePoint)) {
                throw Arguments.invalid("This automation value range does not accept points.");
            }
            if (!(nativePoint instanceof aus) && (point.has("interpolation") || point.has("curve"))) {
                throw Arguments.invalid("This automation value range has fixed interpolation.");
            }
            result.add(nativePoint);
        }
        return result;
    }

    private double pointValue(Target target, Arguments args) {
        double value = bpmRange == null ? target.mode().value(args) : bpmRange.beI(args.number("bpm", 20, 666));
        var range = target.parameterRange();
        return range == null ? value : RelativeRouting.BaseScale.of(range).normalized(range.Gef(value));
    }

    Supplier<Object> deleteArrangerClip(Target target) {
        if (target.clip() == null || target.clip().scene() != null) {
            throw Arguments.invalid("Choose an Arranger automation clip.");
        }
        var clip = target.clip().event();
        var arranger = target.lane().tWW();
        return () -> {
            arranger.Gef((gZu) clip);
            if (arranger.beI().contains(clip)) {
                throw new RequestError("automation_clip_unconfirmed", "Bitwig did not remove the automation clip.");
            }
            return fields("deleted_automation_clip_id", id.apply(clip));
        };
    }

    private Target materialize(Target target) {
        eIn lane = target.lane();
        if (lane == null) lane = lanes.Gef(target.address(), false, false, false);
        if (lane == null) throw Arguments.invalid("Bitwig could not create an automation lane for this parameter.");
        Pb source = target.source();
        if (source == null) return new Target(lane, target.address(), null, null, null, target.mode(), target.parameterRange());
        var clip = eOj.beI(source.ie(), source.oiY() - source.ie(), source.dD_(), ENH.beI(lane.qGB()));
        if (target.scene() == null) {
            var arranger = lane.tWW();
            arranger.beI((gZu) clip, arranger.sCA(source.ie(), false));
        } else {
            lane.SQL().MgQ(target.scene()).beI(clip);
        }
        clip.Gef(source);
        clip.Gef(false);
        return new Target(lane, target.address(), new AutomationClip(clip, target.scene()), source,
                target.scene(), target.mode(), target.parameterRange());
    }

    private static List<oq1> points(BrN curve) {
        var result = new ArrayList<oq1>();
        if (curve != null) for (Object item : curve.beI()) if (item instanceof oq1 point) result.add(point);
        return result;
    }

    private oq1 findPoint(Target target, Arguments args) {
        String pointId = args.string("point_id");
        return points(target.curve()).stream().filter(point -> id.apply(point).equals(pointId)).findFirst()
                .orElseThrow(() -> missing("automation point", pointId));
    }

    private static oq1 pointAt(BrN curve, double beat, oq1 ignore) {
        oq1 result = null;
        for (oq1 point : points(curve)) {
            if (point != ignore && point.ie() == beat) {
                if (result != null) throw Arguments.invalid("Several points share that beat. Use point_id to move or delete one.");
                result = point;
            }
        }
        return result;
    }

    private static double beat(Target target, Arguments args) {
        double min = target.clipLocal() ? -MAX_BEAT : 0;
        return aoP.beI(args.number("beat", min, MAX_BEAT));
    }

    private static void insert(BrN points, oq1 point) {
        points.beI((gZu) point, points.sCA(point.ie(), false));
    }

    private Map<String, Object> scope(Target target) {
        return fields("lane_id", target.lane() == null ? null : id.apply(target.lane()),
                "scope", target.clipLocal() ? "clip" : "track", "mode", target.mode().label,
                "automation_clip_id", target.clip() == null ? null : id.apply(target.clip().event()));
    }

    private Object changed(Target target, oq1 point) {
        var result = scope(target);
        result.put("point", pointInfo(point, target.curve().bT_(), target.mode()));
        return result;
    }

    private Object pointInfo(oq1 point, NSu factory, Mode mode) {
        double value = factory.beI(point);
        var result = fields("id", id.apply(point), "beat", point.ie(),
                bpmRange == null ? "value" : "bpm", bpmRange == null ? value : bpmRange.Gef(value));
        if (mode != Mode.ABSOLUTE) result.put("relative_value", value - mode.offset);
        if (point instanceof aus shaped) {
            result.put("interpolation", shaped.MgQ().Gef());
            result.put("curve", shaped.dT_());
        }
        return result;
    }
}
