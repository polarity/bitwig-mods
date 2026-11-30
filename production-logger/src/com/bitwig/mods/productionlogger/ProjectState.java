package com.bitwig.mods.productionlogger;

import bitwig.obf.pVr; // Native timeline event.
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.extension.api.project.timeline.AudioClip;
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.timeline.InstrumentNote;
import com.bitwig.extension.api.project.timeline.NoteClip;
import com.bitwig.extension.api.project.track.TrackGroup;
import com.bitwig.extension.api.project.track.TrackOrTrackGroup;
import com.bitwig.flt.document.api.document.ApiDevice;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.sJU; // Native track hosting track-level modulators.
import com.bitwig.flt.document.core.master.device.sgH;
import com.bitwig.flt.document.core.master.device.utt;
import com.bitwig.mods.productionlogger.ProjectWalk.Slot;
import com.bitwig.mods.productionlogger.ProjectWalk.TrackRef;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToLongFunction;

import static com.bitwig.mods.productionlogger.GridState.label;

/** Plain edit state read from the document queue when Bitwig mutates the project. */
final class ProjectState {
    record TrackState(TrackRef track, Long group_id, String section, int index, String kind, boolean active,
                      boolean mute, Double volume_db, Double pan_percent) {}
    record DeviceState(DeviceEdit.Device device, TrackRef track, List<Slot> chain_path, int index,
                       boolean active, boolean enabled, Map<String, DeviceContents.Resource> contents) {}
    record ClipState(ClipInfo clip, Map<Long, Note> notes) {}
    record ClipInfo(long id, TrackRef track, String name, String kind, String view, Integer scene_index,
                    Double start_beat, double length_beats, double play_start_beat,
                    boolean loop_enabled, double loop_start_beat, double loop_length_beats, boolean mute,
                    Double fade_in_beats, Double fade_out_beats) {}
    record Note(long id, int key, int channel, double start_beat, double length_beats,
                double velocity, double release_velocity, boolean mute, NoteOperators operators) {}
    private record Edit(String kind, String summary, Map<String, Object> fields) implements RecordedEdit {
        @Override public Map<String, Object> data() { return new LinkedHashMap<>(fields); }
    }

    private final Map<Long, TrackState> tracks = new LinkedHashMap<>();
    private final Map<Long, ClipState> clips = new LinkedHashMap<>();
    final Map<Long, DeviceState> devices = new LinkedHashMap<>();
    final Map<Long, ModulatorState> modulators = new LinkedHashMap<>();

    static ProjectState read(CmH project, ToLongFunction<Object> id) {
        var result = new ProjectState();
        var api = new ApiProject(project);
        int sceneCount = project.svk().ce_();
        try {
            ProjectWalk.read(api, id, new ProjectWalk.Visitor() {
                @Override public void track(TrackOrTrackGroup channel, TrackRef ref, Long group, String section, int index) {
                    var track = channel.asTrack();
                    var mixer = channel.mixer();
                    String kind = channel instanceof TrackGroup ? "group" : section.equals("main") && track != null
                            && track.getTrackType() != null ? track.getTrackType().name().toLowerCase(Locale.ROOT) : section;
                    result.tracks.put(ref.id(), new TrackState(ref, group, section, index, kind, channel.isActive(),
                            Boolean.TRUE.equals(mixer.getMute().getValue()), finite(mixer.getVolume().getValue(Unit.DECIBEL)),
                            finite(mixer.getPan().getValue(Unit.PERCENT))));
                    if (channel instanceof ApiObject wrapped && wrapped.getTarget() instanceof sJU nativeTrack
                            && nativeTrack.eNb() instanceof sgH host) {
                        ModulatorState.read(host, null, ref, id, result.modulators);
                    }
                    if (track == null) return;
                    var timeline = track.clipTimeline();
                    if (timeline != null) for (Object item : timeline.getEvents()) {
                        if (item instanceof Clip clip) result.readClip(clip, ref, null, id);
                    }
                    if (track.getTrackType() != null) for (int scene = 0; scene < sceneCount; scene++) {
                        var slot = track.clipSlot(scene);
                        if (slot != null && slot.getClip() instanceof Clip clip) result.readClip(clip, ref, scene, id);
                    }
                }

                @Override public void device(sgH nativeDevice, TrackRef track, List<Slot> path, int index) {
                    var handle = (ApiDevice) api.wrap(nativeDevice, ApiDevice.class);
                    var device = DeviceEdit.describe(nativeDevice, id);
                    result.devices.put(device.id(), new DeviceState(device, track, path, index,
                            handle.getActive(), Boolean.TRUE.equals(handle.getEnabled().getValue()),
                            nativeDevice instanceof utt own ? DeviceContents.read(own) : Map.of()));
                    ModulatorState.read(nativeDevice, device, track, id, result.modulators);
                }
            });
        } finally {
            api.dispose();
        }
        return result;
    }

    private void readClip(Clip clip, TrackRef track, Integer scene, ToLongFunction<Object> id) {
        if (!(clip instanceof ApiObject wrapper)) return;
        long clipId = id.applyAsLong(wrapper.getTarget());
        String kind = clip instanceof NoteClip ? "note" : clip instanceof AudioClip ? "audio" : "clip";
        Double fadeIn = clip instanceof AudioClip audio ? audio.getFadeInTime() : null;
        Double fadeOut = clip instanceof AudioClip audio ? audio.getFadeOutTime() : null;
        var info = new ClipInfo(clipId, track, label(clip.getTitle(), "Untitled"), kind,
                scene == null ? "arranger" : "launcher", scene, scene == null ? clip.getTime() : null,
                clip.getDuration(), clip.getPlayStartOffset(), clip.isLoopEnabled(), clip.getLoopStart(),
                clip.getLoopDuration(), clip.isMuted(), fadeIn, fadeOut);
        var notes = new LinkedHashMap<Long, Note>();
        if (clip instanceof NoteClip && clip.getContent() != null) {
            for (Object item : clip.getContent().getEventTimeline().getEvents()) {
                if (!(item instanceof InstrumentNote note) || !(note instanceof ApiObject wrapped)) continue;
                long noteId = id.applyAsLong(wrapped.getTarget());
                notes.put(noteId, new Note(noteId, note.getKey(), note.getChannel(), note.getTime(), note.getDuration(),
                        note.getOnVelocity(), note.getOffVelocity(), note.isMuted(),
                        wrapped.getTarget() instanceof pVr nativeNote ? NoteOperators.read(nativeNote) : null));
            }
        }
        clips.put(clipId, new ClipState(info, notes));
    }

    List<RecordedEdit> changesFrom(ProjectState previous) {
        var changes = new ArrayList<RecordedEdit>();
        var oldTracks = positions(previous.tracks, tracks, state -> List.of(
                Objects.toString(state.group_id(), "root"), state.section()));
        var newTracks = positions(tracks, previous.tracks, state -> List.of(
                Objects.toString(state.group_id(), "root"), state.section()));
        tracks.forEach((id, track) -> changeTrack(changes, previous.tracks.get(id), track,
                !Objects.equals(oldTracks.get(id), newTracks.get(id))));
        var oldDevices = positions(previous.devices, devices, ProjectState::deviceChain);
        var newDevices = positions(devices, previous.devices, ProjectState::deviceChain);
        devices.forEach((id, device) -> changeDevice(changes, previous.devices.get(id), device,
                !Objects.equals(oldDevices.get(id), newDevices.get(id))));
        modulators.forEach((id, modulator) -> changeModulator(changes, previous.modulators.get(id), modulator));
        previous.modulators.forEach((id, old) -> { if (!modulators.containsKey(id)) changeModulator(changes, old, null); });
        clips.forEach((id, clip) -> changeClip(changes, previous.clips.get(id), clip));
        previous.clips.forEach((id, old) -> { if (!clips.containsKey(id)) changeClip(changes, old, null); });
        previous.devices.forEach((id, old) -> { if (!devices.containsKey(id)) changeDevice(changes, old, null, false); });
        previous.tracks.forEach((id, old) -> { if (!tracks.containsKey(id)) changeTrack(changes, old, null, false); });
        return changes;
    }

    private static List<?> deviceChain(DeviceState state) {
        return List.of(state.track.id(), state.chain_path.stream().map(slot -> List.of(slot.owner_device_id(),
                Objects.toString(slot.name(), ""))).toList());
    }

    // Compare positions among surviving siblings so inserting a track or device does not move every following one.
    private static <T> Map<Long, Integer> positions(Map<Long, T> states, Map<Long, T> others,
                                                  java.util.function.Function<T, List<?>> group) {
        var counts = new LinkedHashMap<List<?>, Integer>();
        var positions = new LinkedHashMap<Long, Integer>();
        states.forEach((id, state) -> {
            T other = others.get(id);
            var key = group.apply(state);
            if (other != null && key.equals(group.apply(other))) positions.put(id, counts.merge(key, 1, Integer::sum));
        });
        return positions;
    }

    private static void changeTrack(List<RecordedEdit> changes, TrackState old, TrackState current, boolean reordered) {
        TrackRef track = (current == null ? old : current).track;
        String name = quote(track.name());
        if (old == null) {
            changes.add(edit("track_added", "Added " + current.kind + " track " + name + ".", "track", track, old, current));
        } else if (current == null) {
            changes.add(edit("track_removed", "Removed track " + name + ".", "track", track, old, current));
        } else {
            var details = new ArrayList<String>();
            difference(details, "name", old.track.name(), track.name());
            difference(details, "type", old.kind, current.kind);
            difference(details, "group", old.group_id, current.group_id);
            difference(details, "section", old.section, current.section);
            if (reordered) difference(details, "position", old.index + 1, current.index + 1);
            difference(details, "active", old.active, current.active);
            difference(details, "mute", old.mute, current.mute);
            difference(details, "volume", number(old.volume_db, " dB"), number(current.volume_db, " dB"));
            difference(details, "pan", number(old.pan_percent, " %"), number(current.pan_percent, " %"));
            if (!details.isEmpty()) changes.add(edit("track_changed", "Track " + name + " — " + join(details), "track", track, old, current));
        }
    }

    private static void changeDevice(List<RecordedEdit> changes, DeviceState old, DeviceState current, boolean reordered) {
        DeviceState site = current == null ? old : current;
        String name = quote(site.device.name());
        String prefix = site.track.name() + " — ";
        if (old == null) {
            changes.add(edit("device_added", prefix + "Added " + site.device.format() + " device " + name + ".", "device", site.device, old, current));
        } else if (current == null) {
            changes.add(edit("device_removed", prefix + "Removed " + name + ".", "device", site.device, old, current));
        } else {
            var details = new ArrayList<String>();
            difference(details, "name", old.device.name(), current.device.name());
            boolean moved = reordered || !deviceChain(old).equals(deviceChain(current));
            if (moved) details.add("moved from " + location(old) + " to " + location(current));
            difference(details, "active", old.active, current.active);
            difference(details, "enabled", old.enabled, current.enabled);
            if (!details.isEmpty()) changes.add(edit(moved ? "device_moved" : "device_changed", prefix + name + " — " + join(details),
                    "device", site.device, old, current));
            DeviceContents.changes(changes, old, current);
        }
    }

    private static void changeModulator(List<RecordedEdit> changes, ModulatorState old, ModulatorState current) {
        ModulatorState site = current == null ? old : current;
        String name = quote(site.modulator().displayName());
        String prefix = site.location() + " — ";
        if (old == null) {
            changes.add(edit("modulator_added", prefix + "Added modulator " + name + ".", "modulator", site.modulator(), old, current));
        } else if (current == null) {
            changes.add(edit("modulator_removed", prefix + "Removed modulator " + name + ".", "modulator", site.modulator(), old, current));
        } else {
            var details = new ArrayList<String>();
            current.describeChanges(old, details);
            if (!details.isEmpty()) changes.add(edit("modulator_changed", prefix + "Modulator " + name + " — " + join(details),
                    "modulator", site.modulator(), old, current));
        }
    }

    private static void changeClip(List<RecordedEdit> changes, ClipState previous, ClipState next) {
        ClipInfo clip = (next == null ? previous : next).clip;
        String prefix = clip.track.name() + " › " + (clip.scene_index == null ? "Arranger" : "Launcher") + " — ";
        String name = quote(clip.name);
        if (previous == null || next == null) {
            boolean added = previous == null;
            var event = edit(added ? "clip_added" : "clip_removed", prefix + (added ? "Added " : "Removed ") + clip.kind
                    + " clip " + name + " at " + placement(clip) + ".", "clip", clip,
                    added ? null : clip, added ? clip : null);
            var fields = event.data();
            fields.put("notes", List.copyOf((added ? next : previous).notes.values()));
            changes.add(new Edit(event.kind(), event.summary(), fields));
            return;
        }
        ClipInfo old = previous.clip;
        var details = new ArrayList<String>();
        boolean moved = old.track.id() != clip.track.id() || !old.view.equals(clip.view)
                || !Objects.equals(old.scene_index, clip.scene_index) || !Objects.equals(old.start_beat, clip.start_beat);
        if (moved) details.add("moved from " + old.track.name() + " at " + placement(old) + " to " + clip.track.name() + " at " + placement(clip));
        difference(details, "name", old.name, clip.name);
        difference(details, "length", number(old.length_beats, " beats"), number(clip.length_beats, " beats"));
        difference(details, "play start", old.play_start_beat, clip.play_start_beat);
        difference(details, "loop", old.loop_enabled, clip.loop_enabled);
        difference(details, "loop start", old.loop_start_beat, clip.loop_start_beat);
        difference(details, "loop length", old.loop_length_beats, clip.loop_length_beats);
        difference(details, "mute", old.mute, clip.mute);
        difference(details, "fade in", old.fade_in_beats, clip.fade_in_beats);
        difference(details, "fade out", old.fade_out_beats, clip.fade_out_beats);
        if (!details.isEmpty()) changes.add(edit(moved ? "clip_moved" : "clip_changed", prefix + name + " — " + join(details),
                "clip", clip, old, clip));
        next.notes.forEach((id, note) -> changeNote(changes, clip, previous.notes.get(id), note));
        previous.notes.forEach((id, note) -> { if (!next.notes.containsKey(id)) changeNote(changes, clip, note, null); });
    }

    private static void changeNote(List<RecordedEdit> changes, ClipInfo clip, Note old, Note current) {
        if (Objects.equals(old, current)) return;
        String prefix = clip.track.name() + " › " + clip.name + " — ";
        String type = old == null ? "note_added" : current == null ? "note_removed" : "note_changed";
        String action;
        if (old == null) action = "Added " + noteAt(current);
        else if (current == null) action = "Removed " + noteAt(old);
        else {
            var details = new ArrayList<String>();
            difference(details, "pitch", pitch(old.key), pitch(current.key));
            difference(details, "clip beat", old.start_beat, current.start_beat);
            difference(details, "length", old.length_beats, current.length_beats);
            difference(details, "velocity", percent(old.velocity), percent(current.velocity));
            difference(details, "release velocity", percent(old.release_velocity), percent(current.release_velocity));
            difference(details, "MIDI channel", old.channel + 1, current.channel + 1);
            difference(details, "mute", old.mute, current.mute);
            if (details.isEmpty()) type = "note_operators_changed";
            if (current.operators != null) current.operators.describeChanges(old.operators, details);
            if (details.isEmpty()) return;
            action = "Edited " + noteAt(old) + " — " + String.join(", ", details);
        }
        changes.add(edit(type, prefix + action + ".", "clip", clip, old, current));
    }

    private static Edit edit(String kind, String summary, String key, Object subject, Object before, Object after) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(key, subject);
        fields.put("before", before);
        fields.put("after", after);
        return new Edit(kind, summary, fields);
    }

    static void difference(List<String> details, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) details.add(field + " from " + text(before) + " to " + text(after));
    }

    private static String location(DeviceState device) {
        var parts = new ArrayList<String>();
        parts.add(device.track.name());
        for (Slot slot : device.chain_path) parts.add(slot.owner_device_name() + " / " + slot.name());
        return String.join(" › ", parts) + " (slot " + (device.index + 1) + ")";
    }

    private static String placement(ClipInfo clip) {
        return clip.scene_index == null ? "Arranger beat " + text(clip.start_beat) : "Launcher scene " + (clip.scene_index + 1);
    }

    private static String text(Object value) {
        return switch (value) {
            case Double number -> number(number, "");
            case Boolean flag -> flag ? "on" : "off";
            case null -> "none";
            default -> value.toString();
        };
    }

    private static String pitch(int key) {
        return List.of("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B").get(key % 12) + (key / 12 - 2);
    }

    private static String noteAt(Note note) { return pitch(note.key) + " at clip beat " + text(note.start_beat); }
    private static String quote(String text) { return "“" + text + "”"; }
    private static String join(List<String> details) { return String.join(", ", details) + "."; }
    private static Double finite(double value) { return Double.isFinite(value) ? value : null; }
    static String percent(double value) { return number(value * 100, " %"); }
    private static String number(Double value, String unit) {
        if (value == null) return "−∞" + unit;
        return String.format(Locale.ROOT, "%.3f", value).replaceFirst("\\.?0+$", "") + unit;
    }
}
