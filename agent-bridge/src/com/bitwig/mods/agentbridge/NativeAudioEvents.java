package com.bitwig.mods.agentbridge;

import bitwig.obf.ZLk; // native audio event lane
import bitwig.obf.Sia; // native fade interface
import bitwig.obf.Pws; // edit context
import bitwig.obf.aoP; // Bitwig's beat rounding
import bitwig.obf.gZu; // native timeline event
import bitwig.obf.poA; // native audio event
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.extension.api.project.timeline.AudioClip;
import com.bitwig.extension.api.project.timeline.AudioNote;
import com.bitwig.extension.api.project.timeline.WarpMode;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.ramona.core.m1k; // initializes a copy for the native document
import com.google.gson.JsonArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.MAX_BEAT;
import static com.bitwig.mods.agentbridge.ProjectAccess.MIN_LENGTH;
import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Applies ordered edits to a clip's native audio events on Bitwig's document queue. */
final class NativeAudioEvents {
    private static final double EPSILON = 0.0000001;

    private final ApiProject project;
    private final CmH document;
    private final AudioClip clip;
    private final Function<Object, String> id;

    NativeAudioEvents(ApiProject project, CmH document, AudioClip clip, Function<Object, String> id) {
        this.project = project;
        this.document = document;
        this.clip = clip;
        this.id = id;
    }

    static Map<String, Object> summary(AudioNote audio, String id) {
        var source = audio.getAudioFile();
        var mode = audio.getWarpMode();
        poA event = model(audio);
        var info = fields("id", id, "kind", "audio", "start_beat", audio.getTime(), "length_beats", audio.getDuration(),
                "path", source == null ? null : source.getAbsolutePath(), "sample_rate", audio.getSampleRate(),
                "channels", audio.getChannelCount(), "source_seconds", finite(audio.getAudioFileDurationInSeconds()),
                "source_start_seconds", finite(event.odI()), "reversed", event.gNZ(),
                "warp_mode", mode == null ? null : mode.name().toLowerCase(Locale.ROOT),
                "mute", audio.isMuted());
        info.putAll(NativeFades.state(event));
        return info;
    }

    Object read(Arguments args) {
        var audio = find(args.string("event_id"), Map.of());
        var data = summary(audio, id.apply(audio));
        data.put("clip_id", id.apply(clip));
        new NativeAudioExpressions(model(audio), id).readInto(data);
        var markers = audio.getWarpEvents();
        int count = markers.getWarpMarkerCount();
        int offset = args.integer("warp_offset", 0, Integer.MAX_VALUE - 4096, 0);
        int limit = args.integer("warp_limit", 1, 4096, 256);
        var beats = new ArrayList<Map<String, Object>>();
        for (int i = offset; i < Math.min(count, offset + limit); i++) {
            var marker = markers.getWarpMarkerAt(i);
            beats.add(fields("index", i, "beat", marker.getBeatTime(), "source_seconds", marker.getSeconds()));
        }
        data.put("warp_marker_count", count);
        data.put("warp_offset", offset);
        data.put("warp_markers", beats);
        return data;
    }

    Object edit(JsonArray operations, boolean launcher) {
        var aliases = new LinkedHashMap<String, poA>();
        var results = new ArrayList<Object>();
        for (var item : operations) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each audio operation must be an object.");
            var op = new Arguments(item.getAsJsonObject());
            try {
                results.add(apply(op, aliases, launcher));
            } catch (RequestError failure) {
                throw new RequestError(failure.code, "Audio operation " + results.size() + ": " + failure.getMessage());
            }
        }
        var live = events();
        var added = new LinkedHashMap<String, String>();
        aliases.forEach((alias, target) -> {
            if (live.stream().anyMatch(audio -> model(audio) == target)) added.put(alias, id.apply(target));
        });
        return fields("clip_id", id.apply(clip), "event_count", live.size(), "results", results, "event_ids", added);
    }

    private Object apply(Arguments op, Map<String, poA> aliases, boolean launcher) {
        String name = op.string("op");
        if (name.equals("set_clip_fades")) {
            op.only("op", "fade_in_beats", "fade_out_beats", "pre_fade_beats",
                    "fade_in_curve", "fade_out_curve", "fade_in_shape", "fade_out_shape");
            if (op.json().size() == 1) throw Arguments.invalid("Provide a fade property to change.");
            if (!(ArrangerEdits.clip(clip) instanceof Sia target)) {
                throw Arguments.invalid("Choose a clip with audio fades.");
            }
            NativeFades.edit(target, op, clip.getDuration());
            var result = NativeFades.state(target);
            result.put("op", name);
            return result;
        }
        if (name.equals("apply_fades")) {
            op.only("op", "event_ids", "mode");
            var targets = selection(op, aliases);
            NativeFades.apply(targets, op.string("mode"), context(launcher));
            return fields("op", name, "events", targets.stream().map(target -> {
                var state = NativeFades.state(target);
                state.put("event_id", id.apply(target));
                return state;
            }).toList());
        }
        if (name.equals("scale_content")) return scale(op, aliases, context(launcher));
        var audio = find(op.string("event_id"), aliases);
        var model = model(audio);
        ZLk lane = model.cCV();
        if (lane == null) throw new RequestError("audio_event_unavailable", "Bitwig did not return a live audio event lane.");
        var context = document.PqZ().DYQ(); // document's edit context, including tempo
        switch (name) {
            case "move" -> {
                op.only("op", "event_id", "start_beat");
                double start = beat(op, "start_beat", 0, contentEnd());
                checkDestination(model, start, start + audio.getDuration());
                if (start != audio.getTime()) {
                    lane.beI((gZu) model, false);
                    audio.setTime(start);
                    lane.MgQ((gZu) model);
                }
                if (model.cCV() != lane || !sameBeat(model.ie(), start)) throw unconfirmed("move the event");
            }
            case "trim" -> {
                op.only("op", "event_id", "start_beat", "end_beat");
                if (op.json().size() == 2) throw Arguments.invalid("Provide a trim boundary.");
                double start = op.has("start_beat") ? beat(op, "start_beat", model.ie(), model.oiY()) : model.ie();
                double end = op.has("end_beat") ? beat(op, "end_beat", model.ie(), model.oiY()) : model.oiY();
                if (end - start < MIN_LENGTH - EPSILON) throw Arguments.invalid("The trimmed event is too short.");
                double oldStart = model.ie();
                double oldEnd = model.oiY();
                if (end < oldEnd) {
                    model.wGt(end);
                    model.Gef(lane, context); // finish Bitwig's right-edge trim
                }
                if (start > oldStart) {
                    model.beI(start, true, context);
                    model.beI(lane, context); // finish left-edge trim and keep the source aligned
                }
                if (!sameBeat(model.ie(), start) || !sameBeat(model.oiY(), end)) throw unconfirmed("trim the event");
            }
            case "split" -> {
                op.only("op", "event_id", "beat", "ref");
                String alias = alias(op, aliases);
                double at = beat(op, "beat", model.ie(), model.oiY());
                if (at - model.ie() < MIN_LENGTH - EPSILON || model.oiY() - at < MIN_LENGTH - EPSILON) {
                    throw Arguments.invalid("The split must be inside the event and leave two playable ranges.");
                }
                var right = splitEvent(lane, model, at);
                register(aliases, alias, right);
                return fields("op", name, "event_id", id.apply(model), "right_event_id", id.apply(right), "beat", at);
            }
            case "slice" -> {
                op.only("op", "event_id", "mode", "subdivision");
                var slice = new NativeClipSlice(op.string("mode", "eighth"), op.string("subdivision", "straight"));
                String sourceId = id.apply(model);
                double[] cuts = slice.eventCuts(document, model);
                Arrays.sort(cuts);
                double end = model.oiY();
                var positions = new ArrayList<Double>();
                var parts = new ArrayList<String>();
                parts.add(sourceId);
                var remaining = model;
                for (double cut : cuts) {
                    if (!Double.isFinite(cut) || cut - remaining.ie() < MIN_LENGTH - EPSILON
                            || end - cut < MIN_LENGTH - EPSILON) continue;
                    remaining = splitEvent(lane, remaining, cut);
                    positions.add(cut);
                    parts.add(id.apply(remaining));
                }
                return fields("op", name, "event_id", sourceId, "slice_beats", positions, "event_ids", parts);
            }
            case "duplicate" -> {
                op.only("op", "event_id", "start_beat", "ref");
                String alias = alias(op, aliases);
                double start = beat(op, "start_beat", 0, contentEnd());
                checkDestination(null, start, start + audio.getDuration());
                if (!(model.LUX() instanceof poA copy)) throw unconfirmed("copy the audio event");
                m1k.beI(copy); // the same native event clone/initialization used by Split
                copy.scr(start);
                lane.MgQ((gZu) copy);
                if (copy.cCV() != lane || !sameBeat(copy.ie(), start)) throw unconfirmed("duplicate the event");
                register(aliases, alias, copy);
                return fields("op", name, "event_id", id.apply(model), "copy_event_id", id.apply(copy));
            }
            case "delete" -> {
                op.only("op", "event_id");
                lane.beI((gZu) model, false);
                if (events().stream().anyMatch(candidate -> model(candidate) == model)) throw unconfirmed("delete the event");
                return fields("op", name, "event_id", id.apply(model));
            }
            case "set_properties" -> setProperties(audio, op);
            case "set_warp_markers" -> setWarpMarkers(audio, op);
            case "slip" -> {
                op.only("op", "event_id", "source_start_seconds");
                double duration = audio.getAudioFileDurationInSeconds();
                if (!Double.isFinite(duration) || duration <= 0) {
                    throw new RequestError("audio_source_unavailable", "Bitwig did not return the audio source duration.");
                }
                double start = op.number("source_start_seconds", 0, duration);
                double position = model.ie();
                double end = model.oiY();
                NativeAudioTransforms.slip(model, start, context(launcher));
                if (!sameBeat(model.ie(), position) || !sameBeat(model.oiY(), end)) throw unconfirmed("slip the audio source");
            }
            case "reverse" -> {
                op.only("op", "event_id", "reversed");
                boolean state = !op.has("reversed") ? !model.gNZ() : op.bool("reversed");
                NativeAudioTransforms.reverse(model, state, context(launcher));
                if (model.gNZ() != state) throw unconfirmed("reverse the event");
            }
            case "expression_point_add", "expression_point_update", "expression_point_delete" -> {
                return new NativeAudioExpressions(model, id).edit(name, op);
            }
            default -> throw Arguments.invalid("Unknown audio operation: " + name);
        }
        return fields("op", name, "event", summary(audio, id.apply(model)));
    }

    private record ScaledEvent(poA event, ZLk lane, double start, double length) {
        double end() { return start + length; }
    }

    private Object scale(Arguments op, Map<String, poA> aliases, Pws context) {
        op.only("op", "event_ids", "factor", "keep_positions");
        double factor = op.number("factor", Double.MIN_VALUE, MAX_BEAT / MIN_LENGTH);
        boolean keepPositions = !op.has("keep_positions") || op.bool("keep_positions");
        var selected = selection(op, aliases);
        double anchor = selected.stream().mapToDouble(poA::ie).min().orElseThrow();
        var layout = new ArrayList<ScaledEvent>();
        for (var event : selected) {
            ZLk lane = event.cCV();
            if (lane == null) throw unconfirmed("find the event's audio lane");
            double start = keepPositions ? event.ie() : NativeAudioTransforms.scaledStart(event.ie(), anchor, factor);
            double length = NativeAudioTransforms.scaledLength(event.ckt(), factor);
            if (length < MIN_LENGTH - EPSILON || start + length > contentEnd() + EPSILON) {
                throw Arguments.invalid("The scaled event must have a playable length inside the clip's content range.");
            }
            layout.add(new ScaledEvent(event, lane, start, length));
        }
        layout.sort(Comparator.comparingDouble(ScaledEvent::start));
        var existing = events().stream().map(NativeAudioEvents::model)
                .filter(event -> !selected.contains(event)).toList();
        for (int index = 0; index < layout.size(); index++) {
            var item = layout.get(index);
            if (existing.stream().anyMatch(event -> event.cCV() == item.lane()
                    && overlaps(item, event.ie(), event.oiY()))
                    || layout.subList(0, index).stream().anyMatch(other -> other.lane() == item.lane()
                    && overlaps(item, other.start(), other.end()))) {
                throw new RequestError("audio_event_overlap", "The scaled range overlaps another audio event.");
            }
        }
        if (factor != 1) {
            for (var item : layout) item.lane().beI((gZu) item.event(), false);
            for (var item : layout) {
                NativeAudioTransforms.scale(item.event(), item.start(), item.length(), context);
                item.lane().beI((gZu) item.event(), context);
                if (item.event().cCV() != item.lane()
                        || !sameBeat(item.event().ie(), item.start()) || !sameBeat(item.event().oiY(), item.end())) {
                    throw unconfirmed("scale the audio content");
                }
            }
        }
        return fields("op", "scale_content", "events", layout.stream().map(item -> fields(
                "event_id", id.apply(item.event()), "start_beat", item.event().ie(), "length_beats", item.event().ckt())).toList());
    }

    private static boolean overlaps(ScaledEvent item, double start, double end) {
        return item.start() < end - EPSILON && item.end() > start + EPSILON;
    }

    List<poA> selection(Arguments args, Map<String, poA> aliases) {
        var targets = new ArrayList<poA>();
        for (var item : args.array("event_ids", 256)) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                throw Arguments.invalid("Each event_ids entry must be an event ID.");
            }
            var target = model(find(item.getAsString(), aliases));
            if (targets.contains(target)) throw Arguments.invalid("Audio event IDs must be unique.");
            targets.add(target);
        }
        if (targets.isEmpty()) throw Arguments.invalid("Select at least one audio event.");
        return targets;
    }

    Pws context(boolean launcher) {
        var editor = document.PqZ();
        var context = launcher ? editor.yAy() : editor.DYQ();
        if (context == null) throw new RequestError("audio_edit_unavailable", "Bitwig did not provide an audio edit context.");
        return context;
    }

    private poA splitEvent(ZLk lane, poA event, double at) {
        double originalEnd = event.oiY();
        poA[] right = {null};
        lane.beI(event, at, document.PqZ().DYQ(), (left, created) -> {
            if (created instanceof poA part) right[0] = part;
        });
        if (right[0] == null || !sameBeat(event.oiY(), at) || !sameBeat(right[0].ie(), at)
                || !sameBeat(right[0].oiY(), originalEnd)) throw unconfirmed("split the event");
        return right[0];
    }

    private void setProperties(AudioNote audio, Arguments op) {
        op.only("op", "event_id", "fade_in_beats", "fade_out_beats", "pre_fade_beats",
                "fade_in_curve", "fade_out_curve", "fade_in_shape", "fade_out_shape", "gain_db", "mute", "warp_mode");
        if (op.json().size() == 2) throw Arguments.invalid("Provide at least one audio property.");
        if (op.has("warp_mode")) {
            WarpMode mode;
            try {
                mode = WarpMode.valueOf(op.string("warp_mode").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException failure) {
                throw Arguments.invalid("Unknown audio warp mode.");
            }
            audio.setWarpMode(mode);
            if (audio.getWarpMode() != mode) throw unconfirmed("set the warp mode");
        }
        NativeFades.edit(model(audio), op, audio.getDuration());
        if (op.has("mute")) audio.setIsMuted(op.bool("mute"));
        if (op.has("gain_db")) audio.getGain().setValue(op.number("gain_db", -120, 24), Unit.DECIBEL);
    }

    private void setWarpMarkers(AudioNote audio, Arguments op) {
        op.only("op", "event_id", "markers");
        var entries = op.array("markers", 4096);
        if (entries.size() < 2) throw Arguments.invalid("A warp map requires at least two markers.");
        double duration = audio.getAudioFileDurationInSeconds();
        if (!Double.isFinite(duration) || duration <= 0) {
            throw new RequestError("audio_source_unavailable", "Bitwig did not return the audio source duration.");
        }
        var markers = project.getFactory().createWarpEvents();
        double previousBeat = -1;
        double previousSeconds = -1;
        for (var entry : entries) {
            if (!entry.isJsonObject()) throw Arguments.invalid("Each marker must be an object.");
            var marker = new Arguments(entry.getAsJsonObject());
            marker.only("beat", "source_seconds");
            double beat = marker.number("beat", 0, MAX_BEAT);
            double seconds = marker.number("source_seconds", 0, duration);
            if (beat <= previousBeat || seconds <= previousSeconds) {
                throw Arguments.invalid("Warp markers must increase in both beat and source time.");
            }
            markers.addWarpEvent(beat, seconds);
            previousBeat = beat;
            previousSeconds = seconds;
        }
        if (markers.getWarpMarkerCount() != entries.size() || !markers.areWarpMarkersValid()) {
            throw Arguments.invalid("Bitwig rejected the warp marker geometry.");
        }
        audio.setWarpEvents(markers);
        var actual = audio.getWarpEvents();
        if (actual.getWarpMarkerCount() != entries.size()) throw unconfirmed("apply the warp markers");
        for (int i = 0; i < entries.size(); i++) {
            var requested = markers.getWarpMarkerAt(i);
            var confirmed = actual.getWarpMarkerAt(i);
            if (!sameBeat(requested.getBeatTime(), confirmed.getBeatTime())
                    || !sameBeat(requested.getSeconds(), confirmed.getSeconds())) throw unconfirmed("apply the warp markers");
        }
    }

    private AudioNote find(String eventId, Map<String, poA> aliases) {
        poA referred = aliases.get(eventId);
        for (var audio : events()) {
            if (referred != null ? model(audio) == referred : id.apply(audio).equals(eventId)) return audio;
        }
        throw missing("audio event", eventId);
    }

    private List<AudioNote> events() {
        var result = new ArrayList<AudioNote>();
        for (Object candidate : clip.getContent().getEventTimeline().getEvents()) {
            if (candidate instanceof AudioNote audio) result.add(audio);
        }
        return result;
    }

    private void checkDestination(poA ignored, double start, double end) {
        if (end > contentEnd() + EPSILON) throw Arguments.invalid("The event extends past the clip's content range.");
        for (AudioNote candidate : events()) {
            poA event = model(candidate);
            if (event != ignored && event.ie() < end - EPSILON && event.oiY() > start + EPSILON) {
                throw new RequestError("audio_event_overlap", "The destination overlaps another audio event.");
            }
        }
    }

    private double contentEnd() {
        return Math.min(MAX_BEAT, Math.max(clip.getPlayStartOffset() + clip.getDuration(),
                clip.getLoopStart() + clip.getLoopDuration()));
    }

    private static poA model(AudioNote audio) {
        if (audio instanceof ApiObject wrapper && wrapper.getTarget() instanceof poA event) return event;
        throw new RequestError("audio_event_unavailable", "Bitwig did not return its native audio event.");
    }

    private static String alias(Arguments op, Map<String, poA> aliases) {
        if (!op.has("ref")) return null;
        String alias = op.string("ref");
        if (!alias.matches("\\$[a-zA-Z][a-zA-Z0-9_-]{0,63}") || aliases.containsKey(alias)) {
            throw Arguments.invalid("ref must be a unique alias beginning with $ and a letter.");
        }
        return alias;
    }

    private static void register(Map<String, poA> aliases, String alias, poA event) {
        if (alias != null) aliases.put(alias, event);
    }

    private static double beat(Arguments args, String key, double min, double max) {
        return aoP.beI(args.number(key, min, max));
    }

    private static boolean sameBeat(double left, double right) { return Math.abs(left - right) <= EPSILON; }

    private static Double finite(double value) { return Double.isFinite(value) ? value : null; }

    private static RequestError unconfirmed(String action) {
        return new RequestError("audio_edit_unconfirmed", "Bitwig did not " + action + ".");
    }
}
