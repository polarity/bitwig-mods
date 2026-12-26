package com.bitwig.mods.agentbridge;

import bitwig.obf.aCG; // project tab
import bitwig.obf.aDs; // project window
import bitwig.obf.Ae2; // native automatable parameter
import bitwig.obf.aG; // native continuous value range
import bitwig.obf.aoP; // native beat rounding
import bitwig.obf.Pb; // native audio or note clip
import bitwig.obf.DyF; // native audio clip
import bitwig.obf.Sia; // native fade interface
import bitwig.obf.cbF; // native Boolean parameter atom
import bitwig.obf.drf; // Bitwig application event queue
import bitwig.obf.er; // native timeline neighbor search
import bitwig.obf.fS; // input monitor mode
import bitwig.obf.Jvy; // native Arranger cue marker
import bitwig.obf.PiT; // native track
import bitwig.obf.lpr; // native indexed parameter atom
import bitwig.obf.lgA; // clip's per-channel, per-key timeline
import bitwig.obf.uoP; // localized Undo menu labels
import bitwig.obf.xdh; // native continuous parameter atom
import com.bitwig.extension.api.Color;
import com.bitwig.extension.api.project.ProjectMetadata;
import com.bitwig.extension.api.project.Scene;
import com.bitwig.extension.api.project.mixer.Device;
import com.bitwig.extension.api.project.mixer.Mixer;
import com.bitwig.extension.api.project.mixer.NativeDevice;
import com.bitwig.extension.api.project.mixer.Send;
import com.bitwig.extension.api.project.mixer.SendMode;
import com.bitwig.extension.api.project.parameter.DoubleParameter;
import com.bitwig.extension.api.project.parameter.Parameter;
import com.bitwig.extension.api.project.parameter.Unit;
import com.bitwig.extension.api.project.timeline.AudioClip;
import com.bitwig.extension.api.project.timeline.AudioNote;
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.timeline.CueMarker;
import com.bitwig.extension.api.project.timeline.EventTimeline;
import com.bitwig.extension.api.project.timeline.InstrumentNote;
import com.bitwig.extension.api.project.timeline.NoteClip;
import com.bitwig.extension.api.project.timeline.WarpMode;
import com.bitwig.extension.api.project.track.Track;
import com.bitwig.extension.api.project.track.TrackGroup;
import com.bitwig.extension.api.project.track.TrackOrTrackGroup;
import com.bitwig.extension.api.project.track.TrackType;
import com.bitwig.flt.app.Hvv; // Bitwig Studio's application
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiPluginDeviceParameterAtom;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.CmH; // live project document
import com.bitwig.flt.document.core.master.PES; // automation parameter address
import com.bitwig.flt.document.core.master.dEy; // named native Undo transaction
import com.bitwig.flt.document.core.master.oIf; // captures hosted device states
import com.bitwig.flt.document.core.master.GJy; // native track group
import com.bitwig.flt.document.core.master.sJU; // native track channel
import com.bitwig.flt.document.core.master.device.Mv; // hosted plug-in device
import com.bitwig.flt.document.core.master.device.ogX; // hosted plug-in parameter
import com.bitwig.flt.document.core.master.device.utt; // native device model
import com.bitwig.flt.document.core.master.device.sgH; // native modulator host
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.packaging.core.SJF; // built-in device catalog
import com.bitwig.flt.packaging.core.Mlq; // catalog item category
import com.bitwig.flt.packaging.core.odK; // built-in device catalog entry
import com.bitwig.ramona.core.ytz; // native document object
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Resolves the active tab on every call. Native objects stay on Bitwig's UI thread. */
final class ProjectAccess {
    static final double MAX_BEAT = 1_000_000;
    static final double MIN_LENGTH = 1.0 / 960.0;
    private static final double EPSILON = 0.0000001;
    private static final Set<String> BATCH_TOOLS = Set.of(
            "arrangement_move_section", "arrangement_duplicate_section",
            "arrangement_insert_section", "arrangement_insert_time", "arrangement_remove_section",
            "arrangement_ripple_move_section",
            "arrangement_reorder_sections",
            "arrangement_meter_edit", "arrangement_tempo_edit", "arrangement_tempo_from_audio",
            "project_update", "transport_set_loop", "cue_add", "cue_update", "cue_delete",
            "scene_update", "scene_duplicate", "scene_delete", "launcher_slot_set_stop_button",
            "track_add", "track_update",
            "clip_add_notes", "clip_edit_notes", "clip_update", "clip_duplicate", "clip_delete",
            "clip_move", "clip_trim", "clip_split", "clip_slice_in_place", "clip_consolidate",
            "clip_edit_audio_events", "clip_apply_fades", "clip_edit_event_repeats", "clip_edit_event_operators", "clip_comp_edit",
            "automation_set_point", "automation_move_point", "automation_delete_point", "grid_create", "grid_edit",
            "automation_replace_points", "automation_clip_create", "automation_clip_delete",
            "device_add_native", "device_update", "device_parameter_set", "modulator_add", "modulator_delete",
            "modulator_parameter_set", "modulation_set", "modulation_delete", "native_sidechain_set", "track_routing_set");
    // "$2.id" or "$0.modulators.1.id" refer to a field of an earlier batch result.
    private static final Pattern BATCH_REFERENCE = Pattern.compile("\\$(\\d{1,2})((?:\\.[A-Za-z0-9_]+)+)");
    private WeakReference<CmH> active = new WeakReference<>(null);
    private String projectId;
    private long nextId;
    private final Map<Object, String> ids = new WeakHashMap<>();
    private boolean batching;

    static aCG activeTab() {
        Hvv app = Hvv.mEL(); // the Studio instance, available after startup
        aDs window = app == null ? null : app.LRq(); // most recently active project window
        return window == null ? null : window.DYQ(); // selected tab in that window
    }

    Object call(CmH document, String method, Arguments args) {
        bind(document);
        if (method.equals("bridge_status")) {
            args.only();
            return fields("protocol", 1, "project_id", projectId, "project_open", document != null);
        }
        if (method.equals("device_catalog")) return catalog(args);
        if (method.equals("plugin_catalog")) return NativePlugins.catalog(args);
        if (method.equals("modulator_catalog")) return NativeModulation.catalog(args);
        if (method.equals("grid_module_catalog")) return GridPatch.catalog(args);
        if (method.equals("project_scale_catalog")) return NativeProjectKey.catalog(args);
        if (document == null) throw new RequestError("no_project", "Open a project in Bitwig first.");
        verifyProject(args);
        switch (method) {
            case "transport_get", "transport_play", "transport_record", "transport_stop", "transport_seek", "audio_engine_status" -> {
                return NativeTransport.call(document, projectId, method, args);
            }
            case "recording_settings_get", "recording_settings_set" -> {
                return NativeRecordingSettings.call(document.jPe(), projectId, method, args);
            }
            case "metronome_get", "metronome_set" -> {
                return NativeMetronome.project(document.DpD(), projectId, method, args);
            }
        }
        ApiProject project = new ApiProject(document);
        try {
            return callProject(project, document, method, args);
        } finally {
            project.dispose();
        }
    }

    private Object callProject(ApiProject project, CmH document, String method, Arguments args) {
        return switch (method) {
            case "project_get" -> projectInfo(project, document, args);
            case "project_snapshot" -> projectSnapshot(project, document, args);
            case "project_export_dawproject" -> ProjectInterchange.exportDaw(project, args);
            case "project_import_dawproject" -> {
                args.only("project_id", "path");
                Path path = ProjectInterchange.path(args, ".dawproject");
                yield transaction(project, document, args, "Agent: Import DAWproject", true,
                        () -> ProjectInterchange.importDaw(project, document, path));
            }
            case "project_save_copy" -> ProjectInterchange.saveCopy(document, args);
            case "groove_get", "groove_set" -> groove(project, document, method, args);
            case "project_update" -> updateProject(project, document, args);
            case "project_edit_batch" -> editBatch(project, document, args);
            case "project_history_get" -> projectHistory(document, args);
            case "project_undo", "project_redo" -> stepProjectHistory(document, args, method.equals("project_redo"));
            case "project_export_audio", "project_analyze_audio" ->
                    renderAudio(project, document, args, method.equals("project_analyze_audio"));
            case "transport_set_loop" -> setArrangerLoop(project, document, args);
            case "arrangement_move_section", "arrangement_duplicate_section" ->
                    transferSection(project, document, args, method.equals("arrangement_move_section"));
            case "arrangement_insert_section", "arrangement_insert_time", "arrangement_remove_section" ->
                    rippleArrangement(project, document, method, args);
            case "arrangement_list_sections" -> listArrangementSections(project, args);
            case "arrangement_meter_list" -> new ArrangementMeter(document).list(args, this::id);
            case "arrangement_meter_edit" -> {
                var change = new ArrangementMeter(document).plan(args, this::id);
                yield transaction(project, document, args, change.label(), true, change.run());
            }
            case "arrangement_tempo_list", "arrangement_tempo_edit" -> arrangementTempo(project, document, method, args);
            case "arrangement_tempo_from_audio" -> tempoFromAudio(project, document, args);
            case "arrangement_tempo_detect_from_audio" -> detectTempoFromAudio(project, document, args);
            case "arrangement_ripple_move_section" -> rippleMoveSection(project, document, args);
            case "arrangement_reorder_sections" -> reorderArrangementSections(project, document, args);
            case "track_get" -> getTrack(project, args);
            case "track_meters_get", "track_peak_hold_reset" -> mixerMeters(project, document, method, args);
            case "track_add" -> addTrack(project, document, args);
            case "track_duplicate" -> duplicateTrack(project, document, args);
            case "track_update" -> updateTrack(project, document, args);
            case "track_recording_set" -> setTrackRecording(project, args);
            case "track_move" -> moveTrack(project, document, args);
            case "track_group" -> groupTracks(project, document, args);
            case "track_delete" -> deleteTrack(project, document, args);
            case "track_routing_get", "track_routing_set" -> routeTrack(project, document, method, args);
            case "launcher_slot_get", "launcher_slot_record", "launcher_slot_launch", "launcher_slot_set_stop_button",
                 "launcher_slot_settings_get", "launcher_slot_settings_set" ->
                    launcherSlot(project, document, method, args);
            case "launcher_track_stop", "launcher_track_return_to_arranger" -> launcherTrack(project, document, method, args);
            case "clips_list" -> listClips(project, document, args);
            case "clip_get" -> getClip(project, document, args);
            case "clip_audio_event_get" -> readAudioEvent(project, document, args);
            case "clip_comp_get", "clip_comp_edit" -> clipComp(project, document, args, method.equals("clip_comp_edit"));
            case "clip_edit_audio_events" -> editAudioEvents(project, document, args);
            case "clip_normalize_audio_events" -> normalizeAudioEvents(project, document, args);
            case "clip_apply_fades" -> applyClipFades(project, document, args);
            case "clip_event_repeats_get", "clip_edit_event_repeats", "clip_event_operators_get", "clip_edit_event_operators" ->
                    eventOperators(project, document, args, !method.endsWith("_get"), method.contains("repeats"));
            case "clip_add_notes" -> addNoteClip(project, document, args);
            case "clip_edit_notes" -> editNotes(project, document, args);
            case "clip_note_expressions_get" -> noteExpressions(project, document, args);
            case "clip_append_audio_event" -> appendAudioEvent(project, document, args);
            case "clip_duplicate" -> duplicateClip(project, document, args);
            case "clip_delete" -> deleteClip(project, document, args);
            case "clip_move" -> moveClip(project, document, args);
            case "clip_trim" -> trimClip(project, document, args);
            case "clip_split" -> splitClip(project, document, args);
            case "clip_slice_in_place" -> sliceClips(project, document, args);
            case "clip_slice_to_instrument" -> sliceToInstrument(project, document, args);
            case "clip_slice_to_sliced_sampler" -> sliceToSlicedSampler(project, document, args);
            case "clip_consolidate" -> consolidateClips(project, document, args);
            case "clip_bounce", "clip_bounce_in_place" ->
                    bounceClips(project, document, args, method.equals("clip_bounce_in_place"));
            case "clip_update" -> updateClip(project, document, args);
            case "clip_import_audio" -> importAudio(project, document, args);
            case "scene_add" -> addScene(project, document, args);
            case "scene_list", "scene_move", "scene_launch", "scene_update", "scene_duplicate", "scene_delete" ->
                    scene(project, document, method, args);
            case "device_chain_list", "device_chain_add", "device_move" ->
                    deviceChains(project, document, method, args);
            case "device_add_native" -> addDevice(project, document, args);
            case "device_add_plugin" -> addPlugin(project, document, args);
            case "plugin_routing_get", "plugin_routing_edit" -> pluginRouting(project, document, method, args);
            case "native_sidechain_get", "native_sidechain_set" -> nativeSidechain(project, document, method, args);
            case "grid_create" -> createGrid(project, document, args);
            case "grid_get" -> {
                args.only("project_id", "track_id", "device_id");
                yield gridPatch(project, args).read();
            }
            case "grid_edit" -> editGrid(project, document, args);
            case "device_slots_get" -> {
                args.only("project_id", "track_id", "device_id");
                yield DeviceSlots.read(gridDevice(project, args), this::id);
            }
            case "device_slot_set" -> setDeviceSlot(project, document, args);
            case "device_load_preset" -> loadPreset(document, project, args);
            case "device_save_preset" -> savePreset(project, args);
            case "device_export_vst3_preset" -> {
                args.only("project_id", "track_id", "device_id", "path");
                args.string("project_id");
                NativeTransport.requireEngine(document);
                yield NativePlugins.exportVst3Preset(hostedPlugin(findDevice(project, args)), args);
            }
            case "device_update" -> updateDevice(project, document, args);
            case "device_delete", "device_layer_get", "device_layer_update", "device_layer_move",
                 "device_layer_delete" -> editDeviceChain(project, document, method, args);
            case "device_drum_pads_list", "device_drum_pad_set" -> drumPads(project, document, method, args);
            case "device_resources_get", "device_sampler_load", "device_sampler_update", "device_convolution_load" ->
                    deviceResources(project, document, method, args);
            case "device_parameters" -> listParameters(project, args);
            case "device_parameter_get" -> getParameter(project, args);
            case "device_parameter_set" -> setParameter(project, document, args);
            case "routing_overview" -> routingOverview(project, document, args);
            case "modulator_list", "modulator_add", "modulation_set", "modulation_delete", "modulator_delete",
                 "modulator_parameters_get", "modulator_parameter_set" ->
                    modulation(project, document, method, args);
            case "automation_list", "automation_get_points", "automation_set_point",
                 "automation_replace_points", "automation_clip_create", "automation_clip_delete",
                 "automation_move_point", "automation_delete_point", "automation_create_relative_route" ->
                    automation(project, document, method, args);
            case "cue_add" -> addCue(project, document, args);
            case "cue_update", "cue_delete" -> editCue(project, document, method, args);
            case "cue_transport" -> cueTransport(project, document, args);
            default -> throw new RequestError("unknown_method", "Unknown tool: " + method);
        };
    }

    String bind(CmH document) {
        if (document != active.get() || (document == null && projectId != null)) {
            active = new WeakReference<>(document);
            projectId = document == null ? null : UUID.randomUUID().toString();
            ids.clear();
            nextId = 0;
        }
        return projectId;
    }

    private Object setArrangerLoop(ApiProject project, CmH document, Arguments args) {
        Runnable change = NativeTransport.loopChange(document, args);
        return edit(project, document, args, "Agent: Edit Arranger Loop", () -> {
            change.run();
            return NativeTransport.snapshot(document, projectId);
        });
    }

    private Object transferSection(ApiProject project, CmH document, Arguments args, boolean move) {
        args.only("project_id", "start_beat", "end_beat", "destination_beat", "track_ids");
        var section = ArrangementSection.parse(args);
        var scope = arrangementScope(project, document, args);
        section.checkDestination(document, scope.channels(), scope.wholeProject());
        String label = move ? "Agent: Move Arrangement Section" : "Agent: Duplicate Arrangement Section";
        return transaction(project, document, args, label, true, () -> {
            section.transfer(document, scope.roots(), scope.wholeProject(), move);
            return fields("project_id", projectId, "track_ids", scope.trackIds(), "start_beat", section.start(),
                    "end_beat", section.end(), "destination_beat", section.destination(),
                    "destination_end_beat", section.destinationEnd(), "moved", move);
        });
    }

    private record ArrangementScope(List<sJU> roots, List<sJU> channels, List<String> trackIds, boolean wholeProject) {}

    private ArrangementScope arrangementScope(ApiProject project, CmH document, Arguments args) {
        boolean wholeProject = !args.has("track_ids");
        var requested = new LinkedHashSet<String>();
        if (!wholeProject) {
            for (var value : args.array("track_ids", 512)) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    throw Arguments.invalid("track_ids must contain strings.");
                }
                requested.add(value.getAsString());
            }
            if (requested.isEmpty()) throw Arguments.invalid("Choose at least one track.");
        }
        var roots = new ArrayList<sJU>();
        if (wholeProject) roots.add(document.svk());
        var channels = new ArrayList<sJU>();
        var trackIds = new ArrayList<String>();
        var includedGroups = new HashSet<String>();
        // Tracks are visited in project order with each group before its children.
        for (var entry : tracks(project)) {
            var trackId = id(entry.channel());
            boolean selected = requested.remove(trackId);
            boolean includedByGroup = includedGroups.contains(entry.parentId());
            if (!wholeProject && !selected && !includedByGroup) continue;
            var model = TrackStructure.model(entry.channel());
            channels.add(model);
            trackIds.add(trackId);
            if (!wholeProject && !includedByGroup) roots.add(model);
            if (entry.channel() instanceof TrackGroup) includedGroups.add(trackId);
        }
        if (!requested.isEmpty()) throw missing("track", requested.getFirst());
        return new ArrangementScope(roots, channels, trackIds, wholeProject);
    }

    private Object rippleArrangement(ApiProject project, CmH document, String method, Arguments args) {
        boolean insertSection = method.equals("arrangement_insert_section");
        boolean remove = method.equals("arrangement_remove_section");
        switch (method) {
            case "arrangement_insert_section" -> args.only("project_id", "start_beat", "end_beat",
                    "start_cue", "end_cue", "destination_beat", "destination_cue", "track_ids");
            case "arrangement_remove_section" ->
                    args.only("project_id", "start_beat", "end_beat", "start_cue", "end_cue", "track_ids");
            default -> args.only("project_id", "start_beat", "end_beat", "track_ids");
        }
        var cues = rippleCues(project, args);
        var range = rippleRange(project, args, cues);
        double at;
        if (!insertSection) {
            at = range.start();
        } else if (args.has("start_cue") && !args.has("destination_cue") && !args.has("destination_beat")) {
            at = range.end();
        } else {
            at = rippleBeat(args, cues, "destination_beat", "destination_cue");
        }
        if (insertSection && at + range.length() > MAX_BEAT) {
            throw Arguments.invalid("The inserted range ends beyond the beat limit.");
        }
        String label = switch (method) {
            case "arrangement_insert_section" -> "Agent: Insert Arrangement Section";
            case "arrangement_insert_time" -> "Agent: Insert Arrangement Time";
            default -> "Agent: Remove Arrangement Section";
        };
        var scope = arrangementScope(project, document, args);
        var history = document.Wtv().Hqm();
        var previous = history.wGt();
        transaction(project, document, args, label, true, () -> {
            if (insertSection) range.insertSection(document, at, scope.roots(), scope.wholeProject());
            else if (remove) range.remove(document, scope.roots());
            else range.insertTime(document, at, scope.roots(), scope.wholeProject());
            return null;
        });
        return fields("project_id", projectId, "start_beat", range.start(), "end_beat", range.end(),
                "edit_beat", at, "shift_beats", remove ? -range.length() : range.length(), "track_ids", scope.trackIds(),
                "undo_label", history.wGt() == previous ? null : label);
    }

    private Object listArrangementSections(ApiProject project, Arguments args) {
        args.only("project_id");
        var cues = new CueSections(project, this::id);
        return fields("project_id", projectId, "sections", cues.sections(arrangementEnd(tracks(project))));
    }

    private Object reorderArrangementSections(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "order", "track_ids");
        args.string("project_id");
        var cues = new CueSections(project, this::id);
        var order = new ArrayList<Double>();
        var selected = new HashSet<Double>();
        for (var item : args.array("order", 64)) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                throw Arguments.invalid("Each item in order must be a cue name or ID.");
            }
            double beat = cues.resolve(item.getAsString());
            checkRippleBeat(beat, "The cue beat");
            if (!selected.add(beat)) throw Arguments.invalid("Each section can appear only once in order.");
            order.add(beat);
        }
        if (order.size() < 2) throw Arguments.invalid("Provide at least two sections in order.");
        double start = order.stream().mapToDouble(Double::doubleValue).min().orElseThrow();
        double last = order.stream().mapToDouble(Double::doubleValue).max().orElseThrow();
        double end = cueSectionEnd(project, cues, last);
        var plan = ArrangementReorder.plan(cues, order, start, end);
        var scope = arrangementScope(project, document, args);
        String label = "Agent: Reorder Arrangement Sections";
        var history = document.Wtv().Hqm();
        var previous = history.wGt();
        Object sections;
        if (plan.moveCount() == 0) {
            sections = scope.wholeProject() ? cues.sectionsBetween(start, end) : plan.trackSections(cues);
        } else {
            sections = transaction(project, document, args, label, true, () -> {
                plan.apply(document, scope.roots(), scope.wholeProject());
                var updated = new CueSections(project, this::id);
                if (!scope.wholeProject()) {
                    if (!cues.sameMarkers(updated)) {
                        throw new RequestError("arrangement_reorder_unconfirmed", "Bitwig changed a cue during the track reorder.");
                    }
                    return plan.trackSections(cues);
                }
                if (!updated.boundaries(start, end).equals(plan.finalBoundaries())) {
                    throw new RequestError("arrangement_reorder_unconfirmed", "Bitwig did not place the cue markers in the requested order.");
                }
                return updated.sectionsBetween(start, end);
            });
        }
        return fields("project_id", projectId, "track_ids", scope.trackIds(), "start_beat", start, "end_beat", end, "sections", sections,
                "moves", plan.moveCount(), "undo_label", history.wGt() == previous ? null : label);
    }

    private Object rippleMoveSection(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "start_beat", "end_beat", "destination_beat",
                "start_cue", "end_cue", "destination_cue", "track_ids");
        args.string("project_id");
        var cues = rippleCues(project, args);
        var range = rippleRange(project, args, cues);
        double destination = rippleBeat(args, cues, "destination_beat", "destination_cue");
        double target = range.moveTarget(destination);
        var scope = arrangementScope(project, document, args);
        String label = "Agent: Ripple Move Arrangement Section";
        var history = document.Wtv().Hqm();
        var previous = history.wGt();
        if (target != range.start()) {
            transaction(project, document, args, label, true, () -> {
                range.moveSection(document, destination, scope.roots(), scope.wholeProject());
                return null;
            });
        }
        return fields("project_id", projectId, "track_ids", scope.trackIds(),
                "start_beat", range.start(), "end_beat", range.end(), "destination_beat", destination,
                "final_start_beat", target, "final_end_beat", target + range.length(),
                "undo_label", history.wGt() == previous ? null : label);
    }

    private CueSections rippleCues(ApiProject project, Arguments args) {
        return args.has("start_cue") || args.has("end_cue") || args.has("destination_cue")
                ? new CueSections(project, this::id) : null;
    }

    private ArrangementRipple rippleRange(ApiProject project, Arguments args, CueSections cues) {
        double start = rippleBeat(args, cues, "start_beat", "start_cue");
        double end;
        if (args.has("start_cue") && !args.has("end_beat") && !args.has("end_cue")) {
            end = cueSectionEnd(project, cues, start);
        } else {
            end = rippleBeat(args, cues, "end_beat", "end_cue");
        }
        ArrangementSection.checkLength(start, end);
        return new ArrangementRipple(start, end);
    }

    private double cueSectionEnd(ApiProject project, CueSections cues, double start) {
        Double next = cues.nextBeat(start);
        double end = next == null ? arrangementEnd(tracks(project)) : next;
        if (end <= start) {
            throw Arguments.invalid("The last cue has no later Arranger clip end. Add a later cue or supply an explicit end where supported.");
        }
        checkRippleBeat(end, "The inferred section end");
        return end;
    }

    private static double rippleBeat(Arguments args, CueSections cues, String beatKey, String cueKey) {
        if (!args.has(cueKey)) return ArrangementSection.beat(args, beatKey);
        if (args.has(beatKey)) throw Arguments.invalid("Provide " + beatKey + " or " + cueKey + ", not both.");
        double beat = cues.resolve(args.string(cueKey));
        checkRippleBeat(beat, cueKey);
        return beat;
    }

    private static void checkRippleBeat(double beat, String field) {
        if (!Double.isFinite(beat) || beat < 0 || beat > MAX_BEAT) {
            throw Arguments.invalid(field + " is outside the supported Arranger range.");
        }
    }

    private record BatchEdit(String method, Arguments args) {}

    private Object editBatch(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "label", "operations");
        String label = args.has("label") ? title(args, "label") : "Edit Arrangement";
        var operations = new ArrayList<BatchEdit>();
        String targetProject = args.string("project_id");
        for (var value : args.array("operations", 64)) {
            if (!value.isJsonObject()) throw Arguments.invalid("Each operation must be an object.");
            var item = new Arguments(value.getAsJsonObject());
            item.only("tool", "arguments");
            String tool = item.string("tool");
            if (!BATCH_TOOLS.contains(tool)) {
                throw Arguments.invalid("Operation " + operations.size() + " cannot be batched: " + tool + ".");
            }
            JsonObject input = item.object("arguments").deepCopy();
            verifyProject(new Arguments(input));
            input.addProperty("project_id", targetProject);
            operations.add(new BatchEdit(tool, new Arguments(input)));
        }
        if (operations.isEmpty()) throw Arguments.invalid("operations must contain at least one edit.");
        String undoLabel = "Agent: " + label;
        var history = document.Wtv().Hqm();
        var previous = history.wGt();
        var results = new ArrayList<Object>();
        transaction(project, document, args, undoLabel, true, () -> {
            batching = true;
            try {
                for (var operation : operations) {
                    try {
                        resolveReferences(operation.args().json(), results);
                        results.add(callProject(project, document, operation.method(), operation.args()));
                    } catch (RequestError failure) {
                        throw new RequestError(failure.code, "Operation " + results.size() + " (" +
                                operation.method() + "): " + failure.getMessage());
                    }
                }
                return null;
            } finally {
                batching = false;
            }
        });
        return fields("project_id", projectId, "undo_label", history.wGt() == previous ? null : undoLabel,
                "results", results);
    }

    /** Replaces "$N.field.path" strings with values from earlier results in the same batch. */
    private static void resolveReferences(JsonObject input, List<Object> results) {
        for (String key : List.copyOf(input.keySet())) {
            if (key.equals("project_id")) continue;
            input.add(key, resolveReference(input.get(key), results));
        }
    }

    private static JsonElement resolveReference(JsonElement value, List<Object> results) {
        if (value.isJsonObject()) {
            resolveReferences(value.getAsJsonObject(), results);
            return value;
        }
        if (value.isJsonArray()) {
            var copy = new JsonArray();
            for (var item : value.getAsJsonArray()) copy.add(resolveReference(item, results));
            return copy;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return value;
        var match = BATCH_REFERENCE.matcher(value.getAsString());
        if (!match.matches()) return value;
        int index = Integer.parseInt(match.group(1));
        if (index >= results.size()) {
            throw Arguments.invalid("Reference " + value.getAsString() + " points to an operation that has not run yet.");
        }
        Object current = results.get(index);
        for (String part : match.group(2).substring(1).split("\\.")) {
            if (current instanceof Map<?, ?> map && map.containsKey(part)) current = map.get(part);
            else if (current instanceof List<?> list && part.matches("\\d+") && Integer.parseInt(part) < list.size()) {
                current = list.get(Integer.parseInt(part));
            } else {
                throw Arguments.invalid("Reference " + value.getAsString() + " does not match the earlier result.");
            }
        }
        if (current instanceof String text) return new JsonPrimitive(text);
        if (current instanceof Number number) return new JsonPrimitive(number);
        if (current instanceof Boolean bool) return new JsonPrimitive(bool);
        throw Arguments.invalid("Reference " + value.getAsString() + " must resolve to a string, number or Boolean.");
    }

    private Object projectHistory(CmH document, Arguments args) {
        args.only("project_id");
        var undo = document.Wtv();
        var history = undo.Hqm();
        return fields("project_id", projectId,
                "undo", undo.dvk() ? fields("id", id(history.wGt()), "label", history.PJ3()) : null,
                "redo", undo.BCC() ? fields("id", id(history.Heb()), "label", history.gNZ()) : null);
    }

    private Object stepProjectHistory(CmH document, Arguments args, boolean redo) {
        args.only("project_id", "expected_label", "expected_step_id");
        args.string("project_id");
        var undo = document.Wtv();
        var history = undo.Hqm();
        String operation = redo ? "Redo" : "Undo";
        String code = redo ? "redo" : "undo";
        if (!(redo ? undo.BCC() : undo.dvk())) {
            throw new RequestError(code + "_unavailable", "Bitwig has no available " + operation + " step.");
        }
        String label = args.has("expected_label") ? args.string("expected_label") : null;
        String expectedId = args.has("expected_step_id") ? args.string("expected_step_id") : null;
        if (label == null && expectedId == null) throw Arguments.invalid("Provide expected_step_id or expected_label.");
        if (label != null && label.isBlank()) throw Arguments.invalid("expected_label must be non-empty.");
        if (expectedId != null && expectedId.isBlank()) throw Arguments.invalid("expected_step_id must be non-empty.");
        var previous = history.wGt();
        var step = redo ? history.Heb() : previous;
        String stepId = id(step);
        String actualLabel = redo ? history.gNZ() : history.PJ3();
        if ((expectedId != null && !expectedId.equals(stepId)) ||
                (label != null && !actualLabel.equals(label) && !actualLabel.equals(uoP.sCA(label)))) {
            throw new RequestError(code + "_mismatch", "The latest " + operation + " step is " + actualLabel + ".");
        }
        if (redo) document.S1Z();
        else document.Wzm();
        if (history.wGt() == previous) {
            throw new RequestError(code + "_unconfirmed", "Bitwig did not " + code + " the edit.");
        }
        return fields("project_id", projectId, redo ? "redone" : "undone", true, "step_id", stepId,
                code + "_label", label == null ? actualLabel : label);
    }

    void verifyProject(Arguments args) {
        if (args.has("project_id") && !args.string("project_id").equals(projectId)) {
            throw new RequestError("project_changed", "The active project changed. Call project_get again.");
        }
    }

    private Object projectInfo(ApiProject project, CmH document, Arguments args) {
        args.only("project_id");
        var transport = project.getTransport();
        var signature = transport.getTimeSignature();
        var metadata = new LinkedHashMap<String, Object>();
        for (ProjectMetadata field : ProjectMetadata.values()) {
            String value = project.getMetadataText(field);
            if (value != null && !value.isBlank()) metadata.put(lower(field), value);
        }
        var tracks = new ArrayList<Object>();
        for (TrackEntry entry : tracks(project)) tracks.add(trackInfo(entry));
        var markers = new ArrayList<CueMarker>();
        for (Object event : project.getCueMarkers().getEvents()) {
            if (event instanceof CueMarker cue) markers.add(cue);
        }
        markers.sort(Comparator.comparingDouble(CueMarker::getTime));
        var cues = markers.stream().map(this::cueInfo).toList();
        String path = document.iEE();
        return fields("project_id", projectId, "path", path == null || path.isBlank() ? null : path,
                "tempo_bpm", transport.getTempo().getValue(Unit.BPM),
                "time_signature", List.of(signature.getNumerator(), signature.getDenominator()),
                "key_signature", NativeProjectKey.read(document.jPe()),
                "metadata", metadata, "tracks", tracks, "cues", cues, "scene_count", sceneCount(document));
    }

    private Object updateProject(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "tempo_bpm", "numerator", "denominator", "title", "artist", "comment", "key_signature");
        Double bpm = args.has("tempo_bpm") ? args.number("tempo_bpm", 20, 666) : null;
        boolean signature = args.has("numerator") || args.has("denominator");
        int numerator = signature ? args.integer("numerator", 1, 64) : 0;
        int denominator = signature ? args.integer("denominator", 1, 32) : 0;
        if (signature && Integer.bitCount(denominator) != 1) throw Arguments.invalid("denominator must be a power of two.");
        var key = args.has("key_signature") ? NativeProjectKey.parse(new Arguments(args.object("key_signature"))) : null;
        Map<ProjectMetadata, String> metadata = new LinkedHashMap<>();
        for (ProjectMetadata field : List.of(ProjectMetadata.TITLE, ProjectMetadata.ARTIST, ProjectMetadata.COMMENT)) {
            if (args.has(lower(field))) metadata.put(field, args.string(lower(field)));
        }
        if (bpm == null && !signature && key == null && metadata.isEmpty()) throw Arguments.invalid("Provide at least one change.");
        return edit(project, document, args, "Agent: Edit Project", () -> {
            var transport = project.getTransport();
            if (bpm != null) transport.getTempo().setValue(bpm, Unit.BPM);
            if (signature) transport.setTimeSignature(project.getFactory().createTimeSignature(numerator, denominator,
                    transport.getTimeSignature().getTickRate()));
            if (key != null) key.apply(document.jPe());
            metadata.forEach(project::setMetadataText);
            var actual = transport.getTimeSignature();
            var readback = new LinkedHashMap<String, String>();
            metadata.keySet().forEach(field -> readback.put(lower(field), project.getMetadataText(field)));
            return fields("project_id", projectId, "tempo_bpm", transport.getTempo().getValue(Unit.BPM),
                    "time_signature", List.of(actual.getNumerator(), actual.getDenominator()),
                    "key_signature", NativeProjectKey.read(document.jPe()), "metadata", readback);
        });
    }

    private Object groove(ApiProject project, CmH document, String method, Arguments args) {
        var transport = project.getTransport();
        Supplier<Object> read = () -> fields("project_id", projectId, "enabled", transport.getEnableGroove().getValue(),
                "shuffle_percent", transport.getShuffleAmount().getValue(Unit.PERCENTAGE_OF_RANGE),
                "accent_percent", transport.getAccentAmount().getValue(Unit.PERCENTAGE_OF_RANGE),
                "accent_phase_percent", transport.getAccentPhase().getValue(Unit.PERCENTAGE_OF_RANGE));
        if (method.equals("groove_get")) {
            args.only("project_id");
            return read.get();
        }
        args.only("project_id", "enabled", "shuffle_percent", "accent_percent", "accent_phase_percent");
        if (args.json().size() < 2) throw Arguments.invalid("Provide at least one groove setting.");
        Boolean enabled = args.has("enabled") ? args.bool("enabled") : null;
        Double shuffle = percentage(args, "shuffle_percent");
        Double accent = percentage(args, "accent_percent");
        Double phase = percentage(args, "accent_phase_percent");
        return edit(project, document, args, "Agent: Set Groove", () -> {
            if (enabled != null) transport.getEnableGroove().setValue(enabled);
            if (shuffle != null) transport.getShuffleAmount().setValue(shuffle, Unit.PERCENTAGE_OF_RANGE);
            if (accent != null) transport.getAccentAmount().setValue(accent, Unit.PERCENTAGE_OF_RANGE);
            if (phase != null) transport.getAccentPhase().setValue(phase, Unit.PERCENTAGE_OF_RANGE);
            return read.get();
        });
    }

    private static Double percentage(Arguments args, String name) {
        return args.has(name) ? args.number(name, 0, 100) : null;
    }

    private Object projectSnapshot(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_ids", "track_offset", "track_limit", "detail", "item_limit");
        String detail = args.string("detail", "overview");
        if (!Set.of("overview", "clips", "production").contains(detail)) {
            throw Arguments.invalid("Choose overview, clips or production as the detail.");
        }
        int offset = args.integer("track_offset", 0, Integer.MAX_VALUE - 16, 0);
        int limit = args.integer("track_limit", 1, 16, 8);
        int items = args.integer("item_limit", 1, 32, 8);
        List<TrackEntry> selected = tracks(project);
        if (args.has("track_ids")) {
            var ids = new LinkedHashSet<String>();
            for (var item : args.array("track_ids", 64)) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                    throw Arguments.invalid("Each track_ids item must be a track ID.");
                }
                ids.add(item.getAsString());
            }
            selected = ids.stream().map(trackId -> findTrack(project, trackId)).toList();
        }
        boolean production = detail.equals("production");
        var page = new ArrayList<Object>();
        for (int index = offset; index < Math.min(offset + limit, selected.size()); index++) {
            var entry = selected.get(index);
            var summary = trackInfo(entry);
            if (!detail.equals("overview") && entry.channel() instanceof Track track) {
                var clips = track.clipTimeline().getEvents();
                summary.put("arranger_clip_count", clips.size());
                summary.put("arranger_clips", clips.stream().filter(Clip.class::isInstance).limit(items)
                        .map(clip -> snapshotClip((Clip) clip, null, production, items)).toList());
                if (!entry.kind().equals("effect") && !entry.kind().equals("master")) {
                    int scenes = sceneCount(document);
                    var slots = new ArrayList<Object>();
                    for (int scene = 0; scene < Math.min(scenes, items); scene++) {
                        Clip clip = track.clipSlot(scene).getClip();
                        if (clip != null) slots.add(snapshotClip(clip, scene, production, items));
                    }
                    summary.put("launcher_scene_count", scenes);
                    summary.put("launcher_scenes_scanned", Math.min(scenes, items));
                    summary.put("launcher_clips", slots);
                }
            }
            if (production) {
                var devices = entry.channel().deviceChain().getDevices();
                summary.put("device_count", devices.size());
                summary.put("devices", devices.stream().filter(Device.class::isInstance).limit(items)
                        .map(device -> deviceInfo((Device) device)).toList());
                if (entry.channel() instanceof ApiObject wrapper && wrapper.getTarget() instanceof sJU model
                        && model.cHZ() != null) {
                    new NativeAutomation(model.cHZ(), sceneCount(document), this::id).addSnapshot(summary, items);
                }
            }
            page.add(summary);
        }
        String path = document.iEE();
        var transport = project.getTransport();
        var meter = transport.getTimeSignature();
        return fields("project_id", projectId, "path", path == null || path.isBlank() ? null : path, "detail", detail,
                "track_offset", offset, "track_count", selected.size(), "tracks", page,
                "scene_count", sceneCount(document), "tempo_bpm", transport.getTempo().getValue(Unit.BPM),
                "time_signature", List.of(meter.getNumerator(), meter.getDenominator()),
                "key_signature", NativeProjectKey.read(document.jPe()));
    }

    private Object snapshotClip(Clip clip, Integer scene, boolean includeEvents, int itemLimit) {
        var snapshot = clipInfo(clip, scene);
        if (includeEvents) {
            var timeline = clip.getContent().getEventTimeline().getEvents();
            var events = new ArrayList<Object>();
            for (int index = 0; index < Math.min(timeline.size(), Math.min(itemLimit, 8)); index++) {
                var event = timeline.get(index);
                if (event instanceof InstrumentNote note) events.add(noteInfo(note));
                if (event instanceof AudioNote audio) events.add(NativeAudioEvents.summary(audio, id(audio)));
            }
            snapshot.put("events", events);
            snapshot.put("event_count", timeline.size());
        }
        return snapshot;
    }

    private Object getTrack(ApiProject project, Arguments args) {
        args.only("project_id", "track_id");
        TrackEntry entry = track(project, args);
        var result = trackInfo(entry);
        result.put("sends", sends(entry.channel().mixer()));
        var devices = new ArrayList<Object>();
        for (Object candidate : entry.channel().deviceChain().getDevices()) {
            if (candidate instanceof Device device) devices.add(deviceInfo(device));
        }
        result.put("devices", devices);
        return result;
    }

    private List<Object> sends(Mixer mixer) {
        var sends = new ArrayList<Object>();
        for (int index = 0; index < mixer.getSendCount(); index++) {
            var send = mixer.getSend(index);
            Track target = send.getTargetTrack();
            sends.add(fields("index", index, "target", target == null ? null : target.getTitle(),
                    "target_track_id", target == null ? null : id(target),
                    "amount_db", finite(send.getAmount().getValue(Unit.DECIBEL)),
                    "mode", lower(send.getSendMode()), "effective_mode", lower(send.getEffectiveSendMode())));
        }
        return sends;
    }

    private Object addTrack(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "name", "kind", "group_id", "color");
        String name = title(args, "name");
        String kind = args.string("kind");
        if (!List.of("instrument", "audio", "hybrid", "group", "effect").contains(kind)) {
            throw Arguments.invalid("kind must be instrument, audio, hybrid, group or effect.");
        }
        TrackGroup parent = project.getTrackGroup();
        String parentId = args.has("group_id") ? args.string("group_id") : null;
        if (parentId != null) {
            var owner = findTrack(project, parentId);
            if (!(owner.channel() instanceof TrackGroup group)) throw Arguments.invalid("group_id must identify a group.");
            parent = group;
        }
        TrackGroup destination = parent;
        Color color = optionalColor(args);
        return edit(project, document, args, "Agent: Add Track", () -> {
            var factory = project.getFactory();
            TrackOrTrackGroup channel = switch (kind) {
                case "audio", "effect" -> factory.createAudioTrack();
                case "hybrid" -> factory.createHybridTrack();
                case "group" -> factory.createTrackGroup();
                default -> factory.createInstrumentTrack();
            };
            channel.setTitle(name);
            if (color != null) channel.setColor(color);
            if (kind.equals("effect")) destination.addEffectTrack((Track) channel);
            else destination.addMainTrack(channel);
            return trackInfo(findTrack(project, id(channel)));
        });
    }

    private Object updateTrack(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "name", "color", "active", "mute", "solo", "volume_db", "pan_percent", "send");
        TrackEntry entry = track(project, args);
        var channel = entry.channel();
        Mixer mixer = channel.mixer();
        List<Runnable> updates = new ArrayList<>();
        if (args.has("name")) {
            String name = title(args, "name");
            updates.add(() -> channel.setTitle(name));
        }
        Color color = optionalColor(args);
        if (color != null) updates.add(() -> channel.setColor(color));
        if (args.has("active")) {
            boolean enabled = args.bool("active");
            updates.add(() -> channel.setIsActive(enabled));
        }
        if (args.has("mute")) {
            boolean muted = args.bool("mute");
            updates.add(() -> mixer.getMute().setValue(muted));
        }
        if (args.has("solo")) {
            requireMovable(entry);
            boolean solo = args.bool("solo");
            updates.add(() -> TrackStructure.model(channel).ocs().xDy().mEL().setBoolValue(solo));
        }
        if (args.has("volume_db")) {
            double db = args.number("volume_db", -120, 12);
            updates.add(() -> mixer.getVolume().setValue(db, Unit.DECIBEL));
        }
        if (args.has("pan_percent")) {
            double pan = args.number("pan_percent", -100, 100);
            updates.add(() -> mixer.getPan().setValue(pan, Unit.PERCENT));
        }
        if (args.has("send")) {
            Arguments send = new Arguments(args.object("send"));
            send.only("index", "target_track_id", "amount_db", "mode");
            Send target = resolveSend(mixer, send);
            if (send.has("amount_db")) {
                double level = send.number("amount_db", -120, 12);
                updates.add(() -> target.getAmount().setValue(level, Unit.DECIBEL));
            }
            if (send.has("mode")) {
                SendMode mode = switch (send.string("mode")) {
                    case "auto" -> SendMode.AUTO;
                    case "pre" -> SendMode.PRE;
                    case "post" -> SendMode.POST;
                    default -> throw Arguments.invalid("Send mode must be auto, pre or post.");
                };
                updates.add(() -> target.setMode(mode));
            }
            if (!send.has("amount_db") && !send.has("mode")) throw Arguments.invalid("Provide a send amount or mode.");
        }
        if (updates.isEmpty()) throw Arguments.invalid("Provide at least one change.");
        return edit(project, document, args, "Agent: Edit Track", () -> {
            updates.forEach(Runnable::run);
            var result = trackInfo(entry);
            if (args.has("send")) result.put("sends", sends(mixer));
            return result;
        });
    }

    private Send resolveSend(Mixer mixer, Arguments args) {
        if (args.has("index") == args.has("target_track_id")) {
            throw Arguments.invalid("Specify either a send index or a target_track_id.");
        }
        if (args.has("index")) return mixer.getSend(args.integer("index", 0, mixer.getSendCount() - 1));
        String targetId = args.string("target_track_id");
        for (int index = 0; index < mixer.getSendCount(); index++) {
            Send send = mixer.getSend(index);
            Track target = send.getTargetTrack();
            if (target != null && id(target).equals(targetId)) return send;
        }
        throw new RequestError("send_not_found", "This track has no send to that return. Read its current sends with track_get.");
    }

    private Object duplicateTrack(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id");
        args.string("project_id");
        TrackEntry original = track(project, args);
        if (original.kind().equals("master") || !(original.channel() instanceof ApiObject wrapper)
                || !(wrapper.getTarget() instanceof ytz target)) {
            throw Arguments.invalid("Choose a regular, group or effect track.");
        }
        var existing = new HashSet<String>();
        for (TrackEntry entry : tracks(project)) existing.add(id(entry.channel()));
        // Bitwig's native document duplication operation copies the complete track and its content.
        Collection<ytz> targets = List.of(target);
        document.beI("Agent: Duplicate Track", false);
        try {
            document.sCA(targets); // select the document-object overload, not the List overload for another model
        } finally {
            document.beI(false);
        }
        for (TrackEntry entry : tracks(project)) {
            if (entry.kind().equals(original.kind()) && Objects.equals(entry.parentId(), original.parentId())
                    && !existing.contains(id(entry.channel()))) return trackInfo(entry);
        }
        throw new RequestError("duplicate_unconfirmed", "Bitwig did not return a matching duplicate. Re-read the project.");
    }

    private record TrackEntry(TrackOrTrackGroup channel, String parentId, String kind) {}

    private Object moveTrack(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "destination_group_id", "destination_index");
        TrackEntry entry = track(project, args);
        requireMovable(entry);
        sJU model = TrackStructure.model(entry.channel());
        GJy source = model.QJW();
        GJy destination = args.has("destination_group_id")
                ? destinationGroup(project, document, args.string("destination_group_id")) : source;
        for (GJy ancestor = destination; ancestor != null; ancestor = ancestor.QJW()) {
            if (ancestor == model) throw Arguments.invalid("A group cannot be moved into itself or one of its descendants.");
        }
        boolean effect = entry.kind().equals("effect");
        int finalIndex = TrackStructure.siblings(destination, effect).size() - (destination == source ? 1 : 0);
        int index = args.integer("destination_index", 0, finalIndex, finalIndex);
        return edit(project, document, args, "Agent: Move Track", () -> {
            TrackStructure.move(model, destination, effect, index);
            if (model.QJW() != destination || TrackStructure.siblings(destination, effect).indexOf(model) != index) {
                throw new RequestError("move_unconfirmed", "Bitwig did not place the track at the requested position.");
            }
            return trackInfo(findTrack(project, id(model)));
        });
    }

    private Object groupTracks(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_ids", "name", "color");
        String name = title(args, "name");
        Color color = optionalColor(args);
        var requested = new HashSet<sJU>();
        GJy owner = null;
        for (var value : args.array("track_ids", 256)) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw Arguments.invalid("Each track ID must be a string.");
            }
            TrackEntry entry = findTrack(project, value.getAsString());
            requireMovable(entry);
            if (entry.kind().equals("effect")) throw Arguments.invalid("Use track_move to place returns in a group.");
            sJU model = TrackStructure.model(entry.channel());
            if (!requested.add(model)) throw Arguments.invalid("Track IDs must be unique.");
            if (owner == null) owner = model.QJW();
            else if (owner != model.QJW()) throw Arguments.invalid("Select sibling tracks in the same group.");
        }
        if (owner == null) throw Arguments.invalid("Choose at least one track to group.");
        GJy parent = owner;
        List<?> order = List.copyOf(parent.xDy());
        List<?> selected = order.stream().filter(requested::contains).toList();
        int index = order.indexOf(selected.getFirst());
        return edit(project, document, args, "Agent: Group Tracks", () -> {
            var group = project.getFactory().createTrackGroup();
            group.setTitle(name);
            if (color != null) group.setColor(color);
            GJy destination = (GJy) TrackStructure.model(group);
            parent.beI(destination, index);
            destination.beI(parent, selected, 0, 0);
            var result = trackInfo(findTrack(project, id(group)));
            result.put("track_ids", selected.stream().map(this::id).toList());
            return result;
        });
    }

    private Object deleteTrack(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "group_contents");
        args.string("project_id");
        TrackEntry entry = track(project, args);
        requireMovable(entry);
        sJU model = TrackStructure.model(entry.channel());
        if (model instanceof GJy group) {
            switch (args.string("group_contents")) {
                case "keep" -> edit(project, document, args, "Agent: Move Group Contents Out", () -> {
                    TrackStructure.keepChildren(group);
                    return null;
                });
                case "delete" -> { }
                default -> throw Arguments.invalid("group_contents must be keep or delete.");
            }
        } else if (args.has("group_contents")) throw Arguments.invalid("group_contents is only valid for a group.");
        return TrackStructure.delete(document, model, id(model));
    }

    private GJy destinationGroup(ApiProject project, CmH document, String id) {
        if (id.equals("root")) return document.svk();
        sJU model = TrackStructure.model(findTrack(project, id).channel());
        if (model instanceof GJy group) return group;
        throw Arguments.invalid("destination_group_id must identify a group or be root.");
    }

    private Object routeTrack(ApiProject project, CmH document, String method, Arguments args) {
        boolean write = method.equals("track_routing_set");
        if (write) args.only("project_id", "track_id", "direction", "route_id", "verbose");
        else args.only("project_id", "track_id", "verbose");
        boolean verbose = !args.has("verbose") || args.bool("verbose");
        TrackEntry entry = track(project, args);
        var model = TrackStructure.model(entry.channel()).ocs();
        var channels = routingChannels(project);
        if (!write) return routingInfo(document, entry, channels, verbose);
        Runnable change = TrackRouting.change(document, model, channels, args.string("direction"), args.string("route_id"));
        return edit(project, document, args, "Agent: Change Track Routing", () -> {
            change.run();
            return routingInfo(document, entry, channels, verbose);
        });
    }

    private Map<String, Object> routingInfo(CmH document, TrackEntry entry, List<TrackRouting.Channel> channels,
                                            boolean verbose) {
        var result = TrackRouting.get(document, TrackStructure.model(entry.channel()).ocs(), channels);
        if (!verbose) {
            result.remove("inputs");
            result.remove("outputs");
        }
        result.put("track_id", id(entry.channel()));
        result.put("sends", sends(entry.channel().mixer()));
        return result;
    }

    /** Output, parent group and the expected destination of every track, without the lists of possible routes. */
    private Object routingOverview(ApiProject project, CmH document, Arguments args) {
        args.only("project_id");
        args.string("project_id");
        var tracks = tracks(project);
        var channels = routingChannels(project);
        String masterId = null;
        for (TrackEntry entry : tracks) if (entry.kind().equals("master")) masterId = id(entry.channel());
        var items = new ArrayList<Map<String, Object>>();
        int mismatches = 0;
        for (TrackEntry entry : tracks) {
            if (entry.kind().equals("master")) continue;
            var routing = TrackRouting.get(document, TrackStructure.model(entry.channel()).ocs(), channels);
            @SuppressWarnings("unchecked")
            var output = (Map<String, Object>) routing.get("output");
            String expected = entry.parentId() != null ? entry.parentId() : masterId;
            Object actual = output == null ? null : output.get("track_id");
            boolean ok = expected != null && expected.equals(actual);
            if (!ok) mismatches++;
            items.add(fields("track_id", id(entry.channel()), "name", entry.channel().getTitle(), "kind", entry.kind(),
                    "parent_id", entry.parentId(), "output", output, "expected_output_track_id", expected,
                    "output_matches_parent", ok));
        }
        return fields("project_id", projectId, "master_track_id", masterId, "tracks", items,
                "mismatch_count", mismatches);
    }

    private List<TrackRouting.Channel> routingChannels(ApiProject project) {
        return tracks(project).stream().map(track -> {
            var channel = track.channel();
            var chains = new DeviceChains(channel.deviceChain(), this::id);
            return new TrackRouting.Channel(id(channel), channel.getTitle(), TrackStructure.model(channel).ocs(),
                    chains.pluginTaps(), chains::noteTaps);
        }).toList();
    }

    private static void requireMovable(TrackEntry entry) {
        if (entry.kind().equals("master")) throw Arguments.invalid("Choose a regular, group or effect track.");
    }

    private Object renderAudio(ApiProject project, CmH document, Arguments args, boolean analysis) {
        if (analysis) args.only("project_id", "mode", "track_ids", "start_beat", "end_beat", "render_dir", "bands",
                "fundamental", "timeline", "sidechain");
        else args.only("project_id", "mode", "output_dir", "track_ids", "start_beat", "end_beat", "sample_rate", "bit_depth");
        args.string("project_id");
        String mode = args.string("mode", "mixdown");
        List<TrackEntry> tracks = tracks(project);
        List<TrackEntry> selected = switch (mode) {
            case "mixdown" -> {
                if (args.has("track_ids")) throw Arguments.invalid("track_ids is only supported for stems.");
                yield tracks.stream().filter(entry -> entry.kind().equals("master")).toList();
            }
            case "stems" -> {
                if (!args.has("track_ids")) yield tracks.stream().filter(entry -> entry.parentId() == null
                        && !entry.kind().equals("master")).toList();
                var byId = new LinkedHashMap<String, TrackEntry>();
                for (TrackEntry entry : tracks) byId.put(id(entry.channel()), entry);
                var requested = new LinkedHashMap<String, TrackEntry>();
                for (var value : args.array("track_ids", 256)) {
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                        throw Arguments.invalid("Each track ID must be a string.");
                    }
                    String key = value.getAsString();
                    TrackEntry entry = byId.get(key);
                    if (entry == null) throw missing("track", key);
                    if (entry.kind().equals("master")) throw Arguments.invalid("Use mixdown to export the master track.");
                    if (requested.putIfAbsent(key, entry) != null) throw Arguments.invalid("Track IDs must be unique.");
                }
                yield List.copyOf(requested.values());
            }
            default -> throw Arguments.invalid("mode must be mixdown or stems.");
        };
        AudioAnalysis.Options options = analysis ? AudioAnalysis.Options.parse(args) : null;
        if (analysis && args.has("sidechain")) {
            if (!mode.equals("stems")) throw Arguments.invalid("sidechain analysis requires mode stems.");
            var sidechain = sidechainProbe(project, document, new Arguments(args.object("sidechain")));
            options = options.withSidechain(sidechain);
            var byId = new LinkedHashMap<String, TrackEntry>();
            for (TrackEntry entry : tracks) byId.put(id(entry.channel()), entry);
            var extended = new ArrayList<>(selected);
            for (String trackId : List.of(sidechain.triggerTrackId(), sidechain.followerTrackId())) {
                if (extended.stream().noneMatch(entry -> id(entry.channel()).equals(trackId))) {
                    TrackEntry entry = byId.get(trackId);
                    if (entry == null || entry.kind().equals("master")) {
                        throw Arguments.invalid("The sidechain trigger must be a track other than the master.");
                    }
                    extended.add(entry);
                }
            }
            selected = extended;
        }
        if (selected.isEmpty()) throw Arguments.invalid("Select at least one track to export.");
        var sources = new ArrayList<NativeAudioExport.Source>();
        for (TrackEntry entry : selected) {
            if (!(entry.channel() instanceof ApiObject wrapper) || !(wrapper.getTarget() instanceof sJU model)) {
                throw new RequestError("export_unavailable", "Bitwig cannot render track " + entry.channel().getTitle() + ".");
            }
            sources.add(new NativeAudioExport.Source(model.ocs(), id(entry.channel()), entry.channel().getTitle()));
        }
        double start = args.has("start_beat") ? args.number("start_beat", 0, MAX_BEAT) : 0;
        double end = args.has("end_beat") ? args.number("end_beat", 0, MAX_BEAT) : arrangementEnd(tracks);
        if (end - start < MIN_LENGTH) {
            throw Arguments.invalid("Supply an end_beat after start_beat or add clips to the Arranger.");
        }
        if (analysis) return NativeAudioExport.analyze(document, mode, start, end, sources, options);
        return NativeAudioExport.start(document, mode, start, end, sources, args);
    }

    /** Reads an Audio Sidechain modulator's detector settings, trigger source and mappings for a render analysis. */
    private AudioAnalysis.Sidechain sidechainProbe(ApiProject project, CmH document, Arguments args) {
        args.only("track_id", "device_id", "modulator_id", "resolution_ms");
        var entry = track(project, args);
        var chains = new DeviceChains(entry.channel().deviceChain(), this::id);
        var device = args.has("device_id") ? chains.device(args.string("device_id")).model() : null;
        Object host = device != null ? device
                : entry.channel() instanceof ApiObject api && api.getTarget() instanceof sJU track ? track.eNb() : null;
        var modulation = new NativeModulation(host instanceof sgH model ? model.LdK() : null, this::id);
        var modulator = modulation.modulator(args.string("modulator_id"));
        var detector = AudioSidechainDetector.forModulator(modulator);
        if (detector == null) throw Arguments.invalid("sidechain.modulator_id must be an Audio Sidechain modulator.");
        var ports = new NativeSidechain(modulator.MvA(), modulator, this::id).read(document, routingChannels(project));
        String trigger = null;
        for (var port : ports) {
            @SuppressWarnings("unchecked")
            var routing = (Map<String, Object>) port.get("routing");
            @SuppressWarnings("unchecked")
            var input = routing == null ? null : (Map<String, Object>) routing.get("input");
            if (input != null && input.get("track_id") instanceof String trackId) trigger = trackId;
        }
        if (trigger == null) {
            throw Arguments.invalid("Route the Audio Sidechain modulator to a track with native_sidechain_set first.");
        }
        var settings = detector.read();
        double resolution = args.has("resolution_ms") ? args.number("resolution_ms", 1, 1000) : 5;
        var routes = new ArrayList<Object>();
        for (var item : modulation.list()) {
            if (args.string("modulator_id").equals(item.get("id"))) routes.add(item.get("outputs"));
        }
        return new AudioAnalysis.Sidechain(trigger, id(entry.channel()), args.string("modulator_id"),
                ((Number) settings.get("low_cut_hz")).doubleValue(), ((Number) settings.get("high_cut_hz")).doubleValue(),
                ((Number) settings.get("rise_ms")).doubleValue(), ((Number) settings.get("fall_ms")).doubleValue(),
                "rms".equals(settings.get("mode")), resolution, settings, routes);
    }

    private static double arrangementEnd(List<TrackEntry> tracks) {
        double end = 0;
        for (TrackEntry entry : tracks) {
            if (!(entry.channel() instanceof Track track)) continue;
            for (Object event : track.clipTimeline().getEvents()) {
                if (event instanceof Clip clip) end = Math.max(end, clip.getTime() + clip.getDuration());
            }
        }
        return end;
    }

    private List<TrackEntry> tracks(ApiProject project) {
        List<TrackEntry> result = new ArrayList<>();
        TrackGroup root = project.getTrackGroup();
        collectTracks(root, null, result);
        result.add(new TrackEntry(root.masterTrack(), null, "master"));
        return result;
    }

    private void collectTracks(TrackGroup group, String parentId, List<TrackEntry> result) {
        for (Object item : group.mainTracks()) {
            if (item instanceof TrackGroup child) {
                result.add(new TrackEntry(child, parentId, "group"));
                collectTracks(child, id(child), result);
            } else if (item instanceof Track track) {
                result.add(new TrackEntry(track, parentId, lower(track.getTrackType())));
            }
        }
        for (Object item : group.effectTracks()) {
            if (item instanceof Track track) result.add(new TrackEntry(track, parentId, "effect"));
        }
    }

    private TrackEntry track(ApiProject project, Arguments args) {
        return findTrack(project, args.string("track_id"));
    }

    private Object mixerMeters(ApiProject project, CmH document, String method, Arguments args) {
        args.only("project_id", "track_id");
        boolean reset = method.equals("track_peak_hold_reset");
        if (reset) args.string("project_id");
        List<TrackEntry> selected = reset || args.has("track_id") ? List.of(track(project, args)) : tracks(project);
        NativeTransport.requireEngine(document);
        if (reset) {
            var entry = selected.getFirst();
            NativeMixerMeters.resetPeakHold(TrackStructure.model(entry.channel()).ocs());
            return fields("project_id", projectId, "track_id", id(entry.channel()), "reset_requested", true);
        }
        var meters = selected.stream().map(entry -> new NativeMixerMeters.Source(
                TrackStructure.model(entry.channel()).ocs(), id(entry.channel()), entry.channel().getTitle())).toList();
        return NativeMixerMeters.read(document, projectId, meters);
    }

    private TrackEntry findTrack(ApiProject project, String wanted) {
        for (TrackEntry entry : tracks(project)) {
            if (id(entry.channel()).equals(wanted)) return entry;
        }
        throw missing("track", wanted);
    }

    private Map<String, Object> trackInfo(TrackEntry entry) {
        var channel = entry.channel();
        Mixer mixer = channel.mixer();
        sJU model = TrackStructure.model(channel);
        boolean master = entry.kind().equals("master");
        int index = master ? -1 : TrackStructure.siblings(model.QJW(), entry.kind().equals("effect")).indexOf(model);
        PiT recordingTrack = model instanceof PiT track && !entry.kind().equals("effect") ? track : null;
        return fields("id", id(channel), "name", channel.getTitle(), "kind", entry.kind(),
                "group_id", entry.parentId(), "index", master ? null : index,
                "solo", !master && model.ocs().xDy().mEL().getBoolValue(),
                "record_arm", recordingTrack == null ? null : recordingTrack.EVg(),
                "monitor_mode", recordingTrack == null ? null : lower(recordingTrack.PBq()),
                "color", hex(channel.getColor()), "active", channel.isActive(),
                "mute", mixer.getMute().getValue(), "volume_db", finite(mixer.getVolume().getValue(Unit.DECIBEL)),
                "pan_percent", finite(mixer.getPan().getValue(Unit.PERCENT)));
    }

    private static PiT recordingTrack(TrackEntry entry) {
        if (TrackStructure.model(entry.channel()) instanceof PiT track && !entry.kind().equals("effect")) return track;
        throw new RequestError("not_recordable", "Choose an audio, hybrid or instrument track.");
    }

    private Object setTrackRecording(ApiProject project, Arguments args) {
        args.only("project_id", "track_id", "record_arm", "monitor_mode");
        args.string("project_id");
        TrackEntry entry = track(project, args);
        PiT track = recordingTrack(entry);
        Boolean armed = args.has("record_arm") ? args.bool("record_arm") : null;
        fS monitor = args.has("monitor_mode") ? switch (args.string("monitor_mode")) {
            case "off" -> fS.beI;
            case "auto" -> fS.Gef;
            case "on" -> fS.sCA;
            default -> throw Arguments.invalid("monitor_mode must be off, auto or on.");
        } : null;
        if (armed == null && monitor == null) throw Arguments.invalid("Provide record_arm, monitor_mode or both.");
        // These native session settings do not enter Bitwig's project Undo history.
        if (armed != null) track.byf(armed);
        if (monitor != null) track.beI(monitor);
        return trackInfo(entry);
    }

    private Object launcherSlot(ApiProject project, CmH document, String method, Arguments args) {
        switch (method) {
            case "launcher_slot_record" -> args.only("project_id", "track_id", "scene_index", "action");
            case "launcher_slot_launch" -> args.only("project_id", "track_id", "scene_index", "clip_id");
            case "launcher_slot_set_stop_button" -> args.only("project_id", "track_id", "scene_index", "has_stop_button");
            case "launcher_slot_settings_set" -> args.only("project_id", "track_id", "scene_index", "clip_id",
                    "launch_quantization", "launch_mode", "next_action", "next_action_beats", "quantize_to_loop");
            default -> args.only("project_id", "track_id", "scene_index");
        }
        TrackEntry entry = track(project, args);
        var model = recordingTrack(entry);
        int scene = args.integer("scene_index", 0, sceneCount(document) - 1);
        var slot = model.sCA(scene);
        if (slot == null) throw new RequestError("slot_unavailable", "Bitwig has no Launcher slot at this scene.");
        Supplier<Map<String, Object>> state = () -> {
            var clip = slot.Ml2();
            return fields("project_id", projectId, "track_id", id(entry.channel()), "scene_index", scene,
                    "clip_id", clip == null ? null : id(clip), "recording_queued", slot.PJ3(),
                    "recording", clip != null && clip.XzC(), "playing", clip != null && clip.zzi(),
                    "playback_queued", clip != null && clip.UIe(),
                    "has_stop_button", slot.tWW());
        };
        if (method.equals("launcher_slot_settings_get") || method.equals("launcher_slot_settings_set")) {
            Clip clip = entry.channel().asTrack().clipSlot(scene).getClip();
            if (clip == null) throw new RequestError("slot_empty", "Choose a Launcher slot containing a clip.");
            if (method.equals("launcher_slot_settings_get")) return NativeLauncher.settings(clip);
            String clipId = args.string("clip_id");
            if (!id(clip).equals(clipId)) throw missing("clip", clipId);
            var playingClip = slot.Ml2();
            if (playingClip != null && playingClip.XzC()) {
                throw new RequestError("slot_recording", "Finish recording before editing launch settings.");
            }
            var changes = NativeLauncher.parse(args);
            return edit(project, document, args, "Agent: Edit Launcher Settings", () -> {
                changes.apply(clip);
                return NativeLauncher.settings(clip);
            });
        }
        if (method.equals("launcher_slot_set_stop_button")) {
            if (slot.Ml2() != null) throw new RequestError("slot_occupied", "Choose an empty Launcher slot.");
            boolean hasStopButton = args.bool("has_stop_button");
            return edit(project, document, args, "Agent: Set Launcher Stop Button", () -> {
                slot.Gef(hasStopButton);
                return state.get();
            });
        }
        if (method.equals("launcher_slot_launch")) {
            args.string("project_id");
            var clip = slot.Ml2();
            if (clip == null) throw new RequestError("slot_empty", "Choose a Launcher slot containing a clip.");
            if (args.has("clip_id") && !id(clip).equals(args.string("clip_id"))) {
                throw missing("clip", args.string("clip_id"));
            }
            if (clip.XzC()) throw new RequestError("slot_recording", "Finish the take with launcher_slot_record.");
            NativeTransport.requireEngine(document);
            slot.Gef(true, false); // regular native launch with the clip's launch settings
            clip.qJX(); // apply Bitwig's default button release behavior
            var launched = state.get();
            launched.put("launch_requested", true);
            return launched;
        }
        if (method.equals("launcher_slot_record")) {
            args.string("project_id");
            NativeTransport.requireEngine(document);
            switch (args.string("action")) {
                case "start" -> {
                    if (slot.PJ3() || (slot.Ml2() != null && slot.Ml2().XzC())) break;
                    if (slot.Ml2() != null) throw new RequestError("slot_occupied", "Choose an empty Launcher slot.");
                    if (!model.EVg() || !entry.channel().isActive()) {
                        throw new RequestError("track_not_armed", "Activate the track and arm it with track_recording_set.");
                    }
                    slot.mEL(); // native Record Clip
                }
                case "finish" -> {
                    if (slot.Ml2() == null || !slot.Ml2().XzC()) {
                        throw new RequestError("slot_not_recording", "Wait for the slot to start recording before finishing.");
                    }
                    slot.MgQ(false, slot.GGt()); // launch the recording to transition into playback
                }
                default -> throw Arguments.invalid("action must be start or finish.");
            }
        }
        return state.get();
    }

    private Object launcherTrack(ApiProject project, CmH document, String method, Arguments args) {
        boolean stop = method.equals("launcher_track_stop");
        if (stop) args.only("project_id", "track_id", "immediate");
        else args.only("project_id", "track_id");
        args.string("project_id");
        var entry = track(project, args);
        var model = recordingTrack(entry);
        NativeTransport.requireEngine(document);
        if (stop) NativeLauncher.stop(model, args.has("immediate") && args.bool("immediate"));
        else model.xpL();
        return fields("project_id", projectId, "track_id", id(entry.channel()), "requested", true);
    }

    private Object listClips(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "view", "offset", "limit");
        Track track = track(project, args).channel().asTrack();
        boolean launcher = launcher(args);
        int offset = args.integer("offset", 0, Integer.MAX_VALUE - 256, 0);
        int limit = args.integer("limit", 1, 256, 64);
        List<Object> result = new ArrayList<>();
        int total;
        if (launcher) {
            total = sceneCount(document);
            for (int scene = offset; scene < Math.min(offset + limit, total); scene++) {
                Clip clip = track.clipSlot(scene).getClip();
                result.add(fields("scene_index", scene, "scene_name", project.getScene(scene).getTitle(),
                        "clip", clip == null ? null : clipInfo(clip, scene)));
            }
        } else {
            List<?> events = track.clipTimeline().getEvents();
            total = events.size();
            for (int index = offset; index < Math.min(offset + limit, total); index++) {
                if (events.get(index) instanceof Clip clip) result.add(clipInfo(clip, null));
            }
        }
        return fields("view", launcher ? "launcher" : "arranger", "offset", offset, "total", total, "items", result);
    }

    private Object getClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "offset", "limit");
        Clip clip = findClip(track(project, args).channel().asTrack(), document, args);
        Integer scene = args.has("scene_index") ? args.integer("scene_index", 0, sceneCount(document) - 1) : null;
        Map<String, Object> result = clipInfo(clip, scene);
        List<?> events = clip.getContent().getEventTimeline().getEvents();
        int offset = args.integer("offset", 0, Integer.MAX_VALUE - 4096, 0);
        int limit = args.integer("limit", 1, 4096, 256);
        List<Object> items = new ArrayList<>();
        for (int index = offset; index < Math.min(offset + limit, events.size()); index++) {
            var event = events.get(index);
            if (event instanceof InstrumentNote note) items.add(noteInfo(note));
            if (event instanceof AudioNote audio) items.add(NativeAudioEvents.summary(audio, id(audio)));
        }
        result.put("event_offset", offset);
        result.put("event_count", events.size());
        result.put("events", items);
        return result;
    }

    private Object readAudioEvent(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "event_id", "warp_offset", "warp_limit");
        return audioEvents(project, document, args).read(args);
    }

    private Object editAudioEvents(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "operations");
        var operations = args.array("operations", 128);
        if (operations.isEmpty()) throw Arguments.invalid("Provide at least one audio operation.");
        var events = audioEvents(project, document, args);
        return transaction(project, document, args, "Agent: Edit Audio Events", true,
                () -> events.edit(operations, args.has("scene_index")));
    }

    private NativeAudioEvents audioEvents(ApiProject project, CmH document, Arguments args) {
        Clip clip = findClip(track(project, args).channel().asTrack(), document, args);
        if (!(clip instanceof AudioClip audio)) throw Arguments.invalid("Choose an audio clip.");
        return new NativeAudioEvents(project, document, audio, this::id);
    }

    private Object clipComp(ApiProject project, CmH document, Arguments args, boolean edit) {
        if (edit) args.only("project_id", "track_id", "clip_id", "scene_index", "operations");
        else args.only("project_id", "track_id", "clip_id", "scene_index");
        var clip = compingClip(project, document, args, edit);
        var comp = new NativeComping(clip, this::id);
        if (!edit) return comp.read();
        var operations = args.array("operations", 128);
        if (operations.isEmpty()) throw Arguments.invalid("Provide at least one comp edit.");
        return transaction(project, document, args, "Agent: Edit Audio Comp", true, () -> comp.edit(operations, source -> {
            source.only("track_id", "clip_id", "scene_index");
            return compingClip(project, document, source, true);
        }));
    }

    private DyF compingClip(ApiProject project, CmH document, Arguments locator, boolean needsStableAudio) {
        var track = clipRenderTrack(project, locator.string("track_id"));
        var clip = findClip(track, document, locator);
        if (clip instanceof ApiObject wrapper && wrapper.getTarget() instanceof DyF audio) {
            if (needsStableAudio && audio.XzC()) {
                throw new RequestError("clip_recording", "Finish recording into this audio clip first.");
            }
            return audio;
        }
        throw Arguments.invalid("Choose an audio clip for comping.");
    }

    private CompletableFuture<Object> normalizeAudioEvents(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "event_ids");
        args.string("project_id");
        var events = audioEvents(project, document, args);
        var context = events.context(args.has("scene_index"));
        var sources = events.selection(args, Map.of()).stream()
                .map(event -> NativeAudioTransforms.peakSource(event, id(event), context)).toList();
        var originalStep = document.Wtv().Hqm().wGt();
        return NativeAudioTransforms.analyze(sources)
                .thenApplyAsync(peaks -> {
                    var tab = activeTab();
                    if (tab == null || tab.Anf() != document) {
                        throw new RequestError("project_changed", "The active project changed during audio normalization.");
                    }
                    return peaks;
                }, drf.EO()::asyncExec)
                .thenApplyAsync(peaks -> {
                    verifyProject(args);
                    if (document.Wtv().Hqm().wGt() != originalStep) {
                        throw new RequestError("project_changed", "The project was edited during audio normalization.");
                    }
                    var live = new ApiProject(document);
                    try {
                        var targets = audioEvents(live, document, args).selection(args, Map.of());
                        return transaction(live, document, args, "Agent: Normalize Audio Events", true, () -> {
                            var results = new ArrayList<Map<String, Object>>(targets.size());
                            for (int index = 0; index < targets.size(); index++) {
                                results.add(peaks.get(index).apply(targets.get(index)));
                            }
                            return fields("clip_id", args.string("clip_id"), "events", results);
                        });
                    } finally {
                        live.dispose();
                    }
                }, document.waj()::asyncExec);
    }

    private Object eventOperators(ApiProject project, CmH document, Arguments args, boolean edit, boolean repeatsOnly) {
        if (edit) args.only("project_id", "track_id", "clip_id", "scene_index", "operations");
        else args.only("project_id", "track_id", "clip_id", "scene_index", "event_id");
        Clip clip = findClip(clipRenderTrack(project, args.string("track_id")), document, args);
        if (!(clip instanceof NoteClip || clip instanceof AudioClip)) throw Arguments.invalid("Choose a note or audio clip.");
        var operators = new NativeEventOperators(document, clip, args.has("scene_index"), this::id);
        if (!edit) return operators.read(args.string("event_id"), repeatsOnly);
        var operations = args.array("operations", 128);
        if (operations.isEmpty()) throw Arguments.invalid("Provide at least one Operator edit.");
        String title = repeatsOnly ? "Agent: Edit Event Repeats" : "Agent: Edit Event Operators";
        return transaction(project, document, args, title, true, () -> operators.edit(operations, repeatsOnly));
    }

    private Clip findClip(Track track, CmH document, Arguments args) {
        String wanted = args.string("clip_id");
        if (args.has("scene_index")) {
            int scene = args.integer("scene_index", 0, sceneCount(document) - 1);
            Clip clip = track.clipSlot(scene).getClip();
            if (clip != null && id(clip).equals(wanted)) return clip;
        } else {
            for (Object event : track.clipTimeline().getEvents()) {
                if (event instanceof Clip clip && id(clip).equals(wanted)) return clip;
            }
        }
        throw missing("clip", wanted);
    }

    private record ClipRenderRange(String trackId, List<Pb> sources, double start, double end) {}
    private record SelectedRenderClip(String trackId, String clipId, Integer scene, Pb model, double start, double end) {}

    private List<SelectedRenderClip> renderClipSelection(ApiProject project, CmH document, Arguments args,
                                                        boolean allowLauncher) {
        var selection = new ArrayList<SelectedRenderClip>();
        var selectedIds = new HashSet<String>();
        for (var item : args.array("clips", 256)) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each item in clips must contain track_id and clip_id.");
            var locator = new Arguments(item.getAsJsonObject());
            if (allowLauncher) locator.only("track_id", "clip_id", "scene_index");
            else locator.only("track_id", "clip_id");
            Integer scene = locator.has("scene_index") ? locator.integer("scene_index", 0, sceneCount(document) - 1) : null;
            if (!selection.isEmpty() && (scene == null) != (selection.getFirst().scene() == null)) {
                throw Arguments.invalid("Choose clips from one view. Include scene_index for every Launcher clip.");
            }
            String trackId = locator.string("track_id");
            String clipId = locator.string("clip_id");
            if (!selectedIds.add(clipId)) throw Arguments.invalid("Clip IDs must be unique.");
            var track = clipRenderTrack(project, trackId);
            var clip = ArrangerEdits.clip(findClip(track, document, locator));
            if (scene != null) {
                var slot = ArrangerEdits.trackModel(track).sCA(scene);
                if (clip.XzC() || (slot != null && slot.PJ3())) {
                    throw new RequestError("slot_recording", "Finish or cancel recording in the selected Launcher slot first.");
                }
            } else if (!(clip.ie() >= 0 && clip.oiY() > clip.ie() && clip.oiY() <= MAX_BEAT)) {
                throw Arguments.invalid("Choose clips with positive lengths within the Arranger range.");
            }
            selection.add(new SelectedRenderClip(trackId, clipId, scene, clip, clip.ie(), clip.oiY()));
        }
        if (selection.isEmpty()) throw Arguments.invalid("Choose at least one clip in clips.");
        return selection;
    }

    private Object applyClipFades(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "clips", "mode");
        var selected = renderClipSelection(project, document, args, true);
        var targets = new ArrayList<Sia>(selected.size());
        for (var clip : selected) {
            if (!(clip.model() instanceof Sia audio)) throw Arguments.invalid("Choose only audio clips for fades.");
            targets.add(audio);
        }
        String mode = args.string("mode");
        return transaction(project, document, args, "Agent: Edit Clip Fades", true, () -> {
            var editor = document.PqZ();
            NativeFades.apply(targets, mode, selected.getFirst().scene() == null ? editor.DYQ() : editor.yAy());
            var results = new ArrayList<Map<String, Object>>(selected.size());
            for (int index = 0; index < selected.size(); index++) {
                var clip = selected.get(index);
                var state = NativeFades.state(targets.get(index));
                state.put("clip_id", clip.clipId());
                state.put("track_id", clip.trackId());
                state.put("scene_index", clip.scene());
                results.add(state);
            }
            return fields("mode", mode, "clips", results);
        });
    }

    private Object bounceClips(ApiProject project, CmH document, Arguments args, boolean inPlace) {
        args.only("project_id", "clips", "bounce_point");
        String expectedProject = args.string("project_id");
        String tap = args.string("bounce_point", "pre_fx");
        var selection = renderClipSelection(project, document, args, true);
        boolean launcher = selection.getFirst().scene() != null;
        var models = selection.stream().map(SelectedRenderClip::model).toList();
        if (inPlace) {
            return NativeClipRender.bounce(document, models, tap, launcher, () -> readRenderProject(document, expectedProject, live -> {
                var clips = selection.stream().map(source -> bounceResult(
                        clipRenderTrack(live, source.trackId()), source.trackId(), source)).toList();
                return fields("project_id", expectedProject, "bounce_point", tap, "clips", clips);
            }));
        }
        return NativeClipRender.bounceToNewTracks(document, models, tap, launcher, targets ->
                readRenderProject(document, expectedProject, live -> newTrackBounceResult(live, tap, selection, targets)));
    }

    private Object readRenderProject(CmH document, String expectedProject, Function<ApiProject, Object> readback) {
        if (document.M_() || active.get() != document || !expectedProject.equals(projectId)) {
            throw new RequestError("project_changed", "The active project changed during the operation.");
        }
        var live = new ApiProject(document);
        try {
            return readback.apply(live);
        } finally {
            live.dispose();
        }
    }

    private Object newTrackBounceResult(ApiProject project, String tap, List<SelectedRenderClip> selection,
                                        Map<Pb, PiT> targets) {
        var bouncedTracks = new LinkedHashMap<String, Map<String, Object>>();
        var clips = new ArrayList<Map<String, Object>>();
        for (var source : selection) {
            var target = targets.get(source.model());
            if (target == null) throw bounceResultMissing();
            String trackId = id(target);
            var destination = findTrack(project, trackId);
            if (!(destination.channel() instanceof Track track)) throw bounceResultMissing();
            bouncedTracks.computeIfAbsent(trackId, ignored -> {
                var info = trackInfo(destination);
                info.put("source_track_id", source.trackId());
                return info;
            });
            var clip = bounceResult(track, trackId, source);
            clip.put("source_track_id", source.trackId());
            clips.add(clip);
        }
        return fields("project_id", projectId, "bounce_point", tap, "tracks", List.copyOf(bouncedTracks.values()),
                "clips", clips);
    }

    private Map<String, Object> bounceResult(Track track, String targetId, SelectedRenderClip source) {
        if (source.scene() != null) {
            var rendered = track.clipSlot(source.scene()).getClip();
            if (rendered instanceof AudioClip && ArrangerEdits.clip(rendered) != source.model()) {
                return clipRenderInfo(rendered, source.scene(), targetId, List.of(source.clipId()));
            }
        } else {
            for (Object event : track.clipTimeline().getEvents()) {
                if (!(event instanceof AudioClip rendered)) continue;
                var model = ArrangerEdits.clip(rendered);
                if (model != source.model() && model.ie() == source.start() && model.oiY() == source.end()) {
                    return clipRenderInfo(rendered, null, targetId, List.of(source.clipId()));
                }
            }
        }
        throw bounceResultMissing();
    }

    private Map<String, Object> clipRenderInfo(Clip clip, Integer scene, String trackId, List<String> sources) {
        var info = clipInfo(clip, scene);
        info.put("track_id", trackId);
        info.put("source_clip_ids", sources);
        return info;
    }

    private static RequestError bounceResultMissing() {
        return new RequestError("bounce_failed", "Bitwig did not return the expected bounced clip. Re-read the project before retrying.");
    }

    private Object consolidateClips(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "clips");
        args.string("project_id");
        var selection = renderClipSelection(project, document, args, false);
        var groups = new LinkedHashMap<String, List<Pb>>();
        for (var source : selection) {
            groups.computeIfAbsent(source.trackId(), ignored -> new ArrayList<>()).add(source.model());
        }
        var candidates = new ArrayList<ClipRenderRange>();
        for (var group : groups.entrySet()) {
            var sources = group.getValue();
            double start = sources.stream().mapToDouble(Pb::ie).min().orElseThrow();
            double end = sources.stream().mapToDouble(Pb::oiY).max().orElseThrow();
            var track = clipRenderTrack(project, group.getKey());
            NativeClipRender.checkConsolidate(ArrangerEdits.lane(track), sources, start, end);
            candidates.add(new ClipRenderRange(group.getKey(), sources, start, end));
        }
        return transaction(project, document, args, "Agent: Consolidate Clips", true, () -> {
            var clips = candidates.stream().map(range -> {
                var track = clipRenderTrack(project, range.trackId());
                var replacement = NativeClipRender.consolidate(document, ArrangerEdits.lane(track), range.start(), range.end());
                return clipRenderResult(track, range, replacement);
            }).toList();
            return fields("project_id", projectId, "clips", clips);
        });
    }

    private Object sliceClips(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "clips", "mode", "subdivision");
        args.string("project_id");
        String mode = args.string("mode", "eighth");
        String subdivision = args.string("subdivision", "straight");
        var operation = new NativeClipSlice(mode, subdivision);
        var selection = renderClipSelection(project, document, args, false);
        var models = selection.stream().map(SelectedRenderClip::model).toList();
        operation.checkSources(models);
        return transaction(project, document, args, "Agent: Slice Clips in Place", true, () -> {
            operation.apply(document, models);
            var groups = selection.stream().map(source -> {
                var track = clipRenderTrack(project, source.trackId());
                var parts = new ArrayList<Map<String, Object>>();
                for (Object item : track.clipTimeline().getEvents()) {
                    if (item instanceof Clip clip) {
                        var event = ArrangerEdits.clip(clip);
                        if (event.ie() >= source.start() && event.ie() < source.end() && event.oiY() <= source.end()) {
                            parts.add(clipRenderInfo(clip, null, source.trackId(), List.of(source.clipId())));
                        }
                    }
                }
                if (parts.isEmpty()) {
                    throw new RequestError("slice_failed", "Bitwig did not return the selected Arranger range after slicing.");
                }
                return fields("track_id", source.trackId(), "source_clip_id", source.clipId(), "clips", parts);
            }).toList();
            return fields("project_id", projectId, "mode", mode, "subdivision", subdivision, "results", groups);
        });
    }

    private Object sliceToInstrument(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "clips", "target", "source_mode", "mode", "max_slices", "bounce_point");
        String expectedProject = args.string("project_id");
        String target = args.string("target");
        String sourceMode = args.string("source_mode", "raw");
        String mode = args.string("mode", "eighth");
        int limit = args.integer("max_slices", 1, 128, 128);
        String tap = args.string("bounce_point", "pre_fx");
        if (sourceMode.equals("raw") && args.has("bounce_point")) {
            throw Arguments.invalid("bounce_point requires source_mode bounce.");
        }
        var selection = renderClipSelection(project, document, args, true);
        boolean launcher = selection.getFirst().scene() != null;
        var models = selection.stream().map(SelectedRenderClip::model).toList();
        return NativeInstrumentSlice.apply(document, models, launcher, target, sourceMode, mode, limit, tap)
                .thenApply(track -> readRenderProject(document, expectedProject, live ->
                        slicedInstrumentResult(live, track, target, sourceMode, mode, selection)));
    }

    private Object slicedInstrumentResult(ApiProject project, PiT targetTrack, String target, String sourceMode,
                                          String mode, List<SelectedRenderClip> sources) {
        String trackId = id(targetTrack);
        var entry = findTrack(project, trackId);
        if (!(entry.channel() instanceof Track track)) {
            throw new RequestError("slice_failed", "Bitwig did not create the expected instrument track.");
        }
        var sourceIds = sources.stream().map(SelectedRenderClip::clipId).toList();
        var clips = new ArrayList<Map<String, Object>>();
        if (sources.getFirst().scene() != null) {
            for (int scene : sources.stream().map(SelectedRenderClip::scene).distinct().sorted().toList()) {
                if (track.clipSlot(scene).getClip() instanceof NoteClip clip) clips.add(placedClip(clip, trackId, scene));
            }
        } else {
            for (Object event : track.clipTimeline().getEvents()) {
                if (event instanceof NoteClip clip) clips.add(placedClip(clip, trackId));
            }
        }
        var devices = new ArrayList<Map<String, Object>>();
        for (Object item : track.deviceChain().getDevices()) {
            if (item instanceof Device device) devices.add(deviceInfo(device));
        }
        if (clips.isEmpty() || devices.isEmpty()) {
            throw new RequestError("slice_failed", "Bitwig did not return the populated instrument and its trigger clips.");
        }
        return fields("project_id", projectId, "target", target, "source_mode", sourceMode, "mode", mode,
                "track", trackInfo(entry), "devices", devices, "clips", clips, "source_clip_ids", sourceIds);
    }

    private Object sliceToSlicedSampler(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index");
        String expectedProject = args.string("project_id");
        String sourceTrackId = args.string("track_id");
        String sourceClipId = args.string("clip_id");
        var sourceTrack = clipRenderTrack(project, sourceTrackId);
        var clip = ArrangerEdits.clip(findClip(sourceTrack, document, args));
        boolean launcher = args.has("scene_index");
        if (launcher && clip.XzC()) {
            throw new RequestError("slot_recording", "Finish recording in the selected Launcher slot first.");
        }
        return NativeSlicedSampler.apply(document, clip, launcher).thenApply(destination ->
                readRenderProject(document, expectedProject, live -> {
                    var entry = findTrack(live, id(destination));
                    var items = entry.channel().deviceChain().getDevices();
                    if (items.size() != 1 || !(items.getFirst() instanceof Device sampler)) {
                        throw new RequestError("slice_unconfirmed", "Bitwig did not return the expected Sampler track.");
                    }
                    return fields("project_id", projectId, "track", trackInfo(entry), "device", deviceInfo(sampler),
                            "source_track_id", sourceTrackId, "source_clip_id", sourceClipId);
                }));
    }

    private Track clipRenderTrack(ApiProject project, String trackId) {
        if (findTrack(project, trackId).channel() instanceof Track track) return track;
        throw Arguments.invalid("Choose a track with note or audio clips.");
    }

    private Map<String, Object> clipRenderResult(Track track, ClipRenderRange range, Pb replacement) {
        for (Object event : track.clipTimeline().getEvents()) {
            if (event instanceof Clip clip && ArrangerEdits.clip(clip) == replacement) {
                return clipRenderInfo(clip, null, range.trackId(), range.sources().stream().map(this::id).toList());
            }
        }
        throw new RequestError("clip_render_failed", "Bitwig did not return the expected Arranger clip.");
    }

    private Map<String, Object> clipInfo(Clip clip, Integer scene) {
        var result = fields("id", id(clip), "name", clip.getTitle(), "kind",
                clip instanceof NoteClip ? "notes" : clip instanceof AudioClip ? "audio" : "other",
                "scene_index", scene, "start_beat", scene == null ? clip.getTime() : null,
                "length_beats", clip.getDuration(), "play_start_beat", clip.getPlayStartOffset(),
                "loop_enabled", clip.isLoopEnabled(), "loop_start_beat", clip.getLoopStart(),
                "loop_length_beats", clip.getLoopDuration(), "mute", clip.isMuted(), "color", hex(clip.getColor()));
        if (clip instanceof AudioClip audio) {
            if (clip instanceof ApiObject wrapper && wrapper.getTarget() instanceof Sia fades) {
                result.putAll(NativeFades.state(fades));
            } else {
                result.put("fade_in_beats", audio.getFadeInTime());
                result.put("fade_out_beats", audio.getFadeOutTime());
            }
        }
        if (scene != null && clip instanceof ApiObject wrapper && wrapper.getTarget() instanceof Pb model) {
            result.put("playing", model.zzi());
            result.put("playback_queued", model.UIe());
        }
        return result;
    }

    private Object addNoteClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "name", "start_beat", "scene_index", "length_beats", "notes");
        Track track = track(project, args).channel().asTrack();
        if (track.getTrackType() == TrackType.AUDIO) throw Arguments.invalid("Choose an instrument or hybrid track.");
        Placement place = placement(track, document, args);
        String name = title(args, "name");
        double length = args.number("length_beats", MIN_LENGTH, MAX_BEAT);
        List<MidiNote> notes = parseNotes(args, "notes", length);
        checkVacant(track, place, length);
        return transaction(project, document, args, "Agent: Add Note Clip", true, () -> {
            var factory = project.getFactory();
            NoteClip clip = factory.createNoteClip(place.scene() != null);
            initializeClip(clip, name, place, length);
            appendNotes(project, clip.getContent().getEventTimeline(), notes);
            insert(track, clip, place);
            return clipInfo(clip, place.scene());
        });
    }

    private Object editNotes(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "append", "updates", "delete_note_ids");
        Clip clip = findClip(track(project, args).channel().asTrack(), document, args);
        if (!(clip instanceof NoteClip)) throw Arguments.invalid("Choose a note clip.");
        EventTimeline content = clip.getContent().getEventTimeline();
        double length = Math.max(clip.getPlayStartOffset() + clip.getDuration(),
                clip.getLoopStart() + clip.getLoopDuration());
        List<MidiNote> append = args.has("append") ? parseNotes(args, "append", length) : List.of();
        Map<String, InstrumentNote> notes = new LinkedHashMap<>();
        for (Object candidate : content.getEvents()) {
            if (candidate instanceof InstrumentNote note) notes.put(id(note), note);
        }
        List<NoteEdit> changes = new ArrayList<>();
        List<NativeNotes> removals = new ArrayList<>();
        if (args.has("delete_note_ids")) {
            for (var item : args.array("delete_note_ids", 4096)) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                    throw Arguments.invalid("Each delete_note_ids item must be a note ID string.");
                }
                String noteId = item.getAsString();
                InstrumentNote note = notes.remove(noteId);
                if (note == null) throw missing("note", noteId);
                removals.add(NativeNotes.of(note));
            }
        }
        if (args.has("updates")) {
            for (var item : args.array("updates", 4096)) {
                if (!item.isJsonObject()) throw Arguments.invalid("Each update must be an object.");
                Arguments update = new Arguments(item.getAsJsonObject());
                String noteId = update.string("note_id");
                InstrumentNote note = notes.remove(noteId);
                if (note == null) throw missing("note", noteId);
                changes.add(NoteEdit.parse(note, update, length));
            }
        }
        if (append.isEmpty() && changes.isEmpty() && removals.isEmpty()) {
            throw Arguments.invalid("Provide notes to append, update or delete.");
        }
        if (!removals.isEmpty() || changes.stream().anyMatch(NoteEdit::relocated)) {
            checkNoteOverlaps(notes.values(), changes, append);
        }
        return transaction(project, document, args, "Agent: Edit Clip Notes", true, () -> {
            removals.forEach(NativeNotes::detach);
            changes.forEach(NoteEdit::detach);
            changes.forEach(NoteEdit::apply);
            appendNotes(project, content, append);
            return fields("clip_id", id(clip), "updated", changes.size(), "deleted", removals.size(),
                    "event_count", content.getEvents().size());
        });
    }

    private Object noteExpressions(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "note_id", "point_limit");
        var clip = findClip(track(project, args).channel().asTrack(), document, args);
        String noteId = args.string("note_id");
        int limit = args.integer("point_limit", 1, 4096, 256);
        for (Object event : clip.getContent().getEventTimeline().getEvents()) {
            if (event instanceof InstrumentNote note && id(note).equals(noteId)) {
                return fields("clip_id", id(clip), "note_id", noteId,
                        "expressions", NativeNoteExpressions.read(note, limit));
            }
        }
        throw missing("note", noteId);
    }

    private record NoteEdit(InstrumentNote note, NativeNotes nativeNote, lgA timeline,
                            int key, int channel, double start, double length, Double velocity,
                            Double releaseVelocity, Boolean mute, NativeNoteExpressions expressions) {
        static NoteEdit parse(InstrumentNote note, Arguments args, double clipLength) {
            args.only("note_id", "key", "channel", "start_beat", "length_beats", "velocity", "release_velocity", "mute", "expressions");
            if (args.json().size() == 1) throw Arguments.invalid("Each update needs at least one property to change.");
            int key = args.integer("key", 0, 127, note.getKey());
            int channel = args.integer("channel", 0, 15, note.getChannel());
            double start = args.has("start_beat") ? args.number("start_beat", 0, clipLength) : note.getTime();
            double length = args.has("length_beats") ? args.number("length_beats", MIN_LENGTH, clipLength) : note.getDuration();
            if ((args.has("start_beat") || args.has("length_beats")) && start + length > clipLength + EPSILON) {
                throw Arguments.invalid("A note extends past the end of its clip content.");
            }
            boolean relocated = key != note.getKey() || channel != note.getChannel()
                    || start != note.getTime() || length != note.getDuration();
            NativeNotes nativeNote = relocated ? NativeNotes.of(note) : null;
            return new NoteEdit(note, nativeNote, relocated ? nativeNote.timeline() : null,
                    key, channel, start, length, args.has("velocity") ? args.number("velocity", 0, 1) : null,
                    args.has("release_velocity") ? args.number("release_velocity", 0, 1) : null,
                    args.has("mute") ? args.bool("mute") : null, NativeNoteExpressions.parse(args, length));
        }

        boolean relocated() { return nativeNote != null; }

        void detach() {
            if (relocated()) nativeNote.detach();
        }

        void apply() {
            if (relocated()) {
                note.setTime(start);
                note.setDuration(length);
                nativeNote.insert(timeline, channel, key);
            }
            if (velocity != null) note.setOnVelocity(velocity);
            if (releaseVelocity != null) note.setOffVelocity(releaseVelocity);
            if (mute != null) note.setIsMuted(mute);
            expressions.apply(note);
        }
    }

    private record NoteSpan(int lane, double start, double end, boolean edited) {
        static NoteSpan of(int channel, int key, double start, double length, boolean edited) {
            return new NoteSpan(channel * 128 + key, start, start + length, edited);
        }
    }

    private static void checkNoteOverlaps(Collection<InstrumentNote> untouched, List<NoteEdit> changes,
                                          List<MidiNote> appended) {
        var spans = new ArrayList<NoteSpan>();
        for (InstrumentNote note : untouched) {
            spans.add(NoteSpan.of(note.getChannel(), note.getKey(), note.getTime(), note.getDuration(), false));
        }
        for (NoteEdit note : changes) {
            spans.add(NoteSpan.of(note.channel(), note.key(), note.start(), note.length(), note.relocated()));
        }
        for (MidiNote note : appended) {
            spans.add(NoteSpan.of(note.channel(), note.key(), note.start(), note.length(), true));
        }
        spans.sort(Comparator.comparingInt(NoteSpan::lane).thenComparingDouble(NoteSpan::start));
        int lane = -1;
        double end = 0;
        double editedEnd = 0;
        for (NoteSpan span : spans) {
            if (lane != span.lane()) {
                lane = span.lane();
                end = editedEnd = Double.NEGATIVE_INFINITY;
            }
            if (span.start() < (span.edited() ? end : editedEnd) - EPSILON) {
                throw new RequestError("note_overlap", "Moving or resizing a note would overlap a note on the same key and channel.");
            }
            end = Math.max(end, span.end());
            if (span.edited()) editedEnd = Math.max(editedEnd, span.end());
        }
    }

    private static List<MidiNote> parseNotes(Arguments args, String key, double length) {
        List<MidiNote> notes = new ArrayList<>();
        for (var item : args.array(key, 4096)) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each note must be an object.");
            notes.add(MidiNote.parse(new Arguments(item.getAsJsonObject()), length));
        }
        return notes;
    }

    private static void appendNotes(ApiProject project, EventTimeline content, List<MidiNote> notes) {
        var factory = project.getFactory();
        for (MidiNote note : notes) {
            InstrumentNote event = factory.createInstrumentNote(note.channel(), note.key(), note.start(),
                    note.length(), 0, 0);
            event.setOnVelocity(note.velocity());
            event.setIsMuted(note.mute());
            note.expressions().apply(event);
            content.addEvent(event);
        }
    }

    private Object updateClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "name", "mute", "color",
                "play_start_beat", "loop_enabled", "loop_start_beat", "loop_length_beats");
        Track track = track(project, args).channel().asTrack();
        Clip clip = findClip(track, document, args);
        Integer scene = args.has("scene_index") ? args.integer("scene_index", 0, sceneCount(document) - 1) : null;
        String name = args.has("name") ? title(args, "name") : null;
        Boolean muted = args.has("mute") ? args.bool("mute") : null;
        Color color = optionalColor(args);
        Double playStart = args.has("play_start_beat") ? args.number("play_start_beat", -MAX_BEAT, MAX_BEAT) : null;
        Boolean loopEnabled = args.has("loop_enabled") ? args.bool("loop_enabled") : null;
        Double loopStart = args.has("loop_start_beat") ? args.number("loop_start_beat", -MAX_BEAT, MAX_BEAT) : null;
        Double loopLength = args.has("loop_length_beats") ? args.number("loop_length_beats", MIN_LENGTH, MAX_BEAT) : null;
        if (name == null && muted == null && color == null && playStart == null && loopEnabled == null
                && loopStart == null && loopLength == null) throw Arguments.invalid("Provide at least one change.");
        return edit(project, document, args, "Agent: Edit Clip", () -> {
            if (name != null) clip.setTitle(name);
            if (muted != null) clip.setIsMuted(muted);
            if (color != null) clip.setColor(color);
            if (playStart != null || loopEnabled != null || loopStart != null || loopLength != null) {
                ClipLifecycle.updateTiming(track, clip, scene, () -> {
                    double length = clip.getLoopDuration();
                    if (loopStart != null) clip.setLoopStart(loopStart);
                    if (loopLength != null || loopStart != null) {
                        clip.setLoopDuration(loopLength == null ? length : loopLength);
                    }
                    if (playStart != null) clip.setPlayStartOffset(playStart);
                    if (loopEnabled != null) clip.setIsLoopEnabled(loopEnabled);
                });
            }
            return clipInfo(clip, scene);
        });
    }

    private Object duplicateClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "destination_track_id",
                "start_beat", "destination_scene_index");
        Track source = track(project, args).channel().asTrack();
        Clip clip = findClip(source, document, args);
        String destinationId = args.string("destination_track_id", args.string("track_id"));
        Track destination = findTrack(project, destinationId).channel().asTrack();
        checkClipTrack(destination, clip);
        boolean toLauncher = args.has("destination_scene_index");
        if (args.has("start_beat") == toLauncher || (args.has("scene_index") && !toLauncher)) {
            throw Arguments.invalid("Choose start_beat for an Arranger copy or destination_scene_index for a Launcher destination.");
        }
        Integer scene = toLauncher ? args.integer("destination_scene_index", 0, sceneCount(document) - 1) : null;
        Integer sourceScene = args.has("scene_index") ? args.integer("scene_index", 0, sceneCount(document) - 1) : null;
        double beat = toLauncher ? 0 : aoP.beI(args.number("start_beat", 0, MAX_BEAT));
        checkVacant(destination, new Placement(beat, scene), clip.getDuration());
        ClipLifecycle.checkAutomationVacant(destination, scene, beat, clip.getDuration());
        return transaction(project, document, args, "Agent: Duplicate Clip", true, () -> {
            ClipLifecycle.duplicate(document, source, clip, sourceScene, destination, scene, beat);
            Clip copy = scene == null ? clipAt(destination, beat) : destination.clipSlot(scene).getClip();
            if (copy == null || id(copy).equals(id(clip))) {
                throw new RequestError("clip_copy_unconfirmed", "Bitwig did not create a new clip at the destination.");
            }
            if (copy.getDuration() != clip.getDuration()) {
                // Native paste can shorten the visible span to its first loop pass.
                ClipLifecycle.updateTiming(destination, copy, scene, () -> copy.setDuration(clip.getDuration()));
            }
            var result = clipInfo(copy, scene);
            result.put("track_id", destinationId);
            return result;
        });
    }

    private static Clip clipAt(Track track, double beat) {
        for (Object item : track.clipTimeline().getEvents()) {
            if (item instanceof Clip clip && Math.abs(clip.getTime() - beat) <= EPSILON) return clip;
        }
        return null;
    }

    private Object deleteClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index");
        Track track = track(project, args).channel().asTrack();
        Clip clip = findClip(track, document, args);
        Integer scene = args.has("scene_index") ? args.integer("scene_index", 0, sceneCount(document) - 1) : null;
        double beat = clip.getTime();
        return edit(project, document, args, "Agent: Delete Clip", () -> {
            ClipLifecycle.delete(track, clip, scene);
            if (scene == null ? clipAt(track, beat) != null : track.clipSlot(scene).getClip() != null) {
                throw new RequestError("clip_delete_unconfirmed", "Bitwig did not delete the selected clip.");
            }
            return fields("deleted_clip_id", args.string("clip_id"), "track_id", args.string("track_id"), "scene_index", scene);
        });
    }

    private static void checkClipTrack(Track destination, Clip clip) {
        if ((clip instanceof NoteClip && destination.getTrackType() == TrackType.AUDIO)
                || (clip instanceof AudioClip && destination.getTrackType() == TrackType.INSTRUMENT)) {
            throw Arguments.invalid("The destination track cannot play this clip type.");
        }
    }

    private Object moveClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "start_beat", "destination_track_id");
        Track source = track(project, args).channel().asTrack();
        Clip clip = findClip(source, document, args);
        String destinationId = args.string("destination_track_id", args.string("track_id"));
        Track destination = findTrack(project, destinationId).channel().asTrack();
        checkClipTrack(destination, clip);
        ArrangerEdits.clip(clip);
        ArrangerEdits.lane(source);
        ArrangerEdits.lane(destination);
        double start = args.number("start_beat", 0, MAX_BEAT);
        checkVacant(destination, new Placement(start, null), clip.getDuration(), clip);
        if (args.string("track_id").equals(destinationId) && Math.abs(start - clip.getTime()) <= EPSILON) {
            args.string("project_id");
            return placedClip(clip, destinationId);
        }
        return edit(project, document, args, "Agent: Move Clip", () -> {
            ArrangerEdits.move(document, clip, source, destination, start);
            return placedClip(clip, destinationId);
        });
    }

    private Object trimClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "start_beat", "end_beat");
        Track track = track(project, args).channel().asTrack();
        Clip clip = findClip(track, document, args);
        ArrangerEdits.clip(clip);
        ArrangerEdits.lane(track);
        if (!args.has("start_beat") && !args.has("end_beat")) {
            throw Arguments.invalid("Provide start_beat, end_beat or both.");
        }
        double previousStart = clip.getTime();
        double previousEnd = previousStart + clip.getDuration();
        double start = args.has("start_beat") ? args.number("start_beat", previousStart, previousEnd) : previousStart;
        double end = args.has("end_beat") ? args.number("end_beat", previousStart, previousEnd) : previousEnd;
        if (end - start < MIN_LENGTH) throw Arguments.invalid("The remaining clip must be at least 1/960 beat long.");
        if (start == previousStart && end == previousEnd) {
            args.string("project_id");
            return placedClip(clip, args.string("track_id"));
        }
        return edit(project, document, args, "Agent: Trim Clip", () -> {
            ArrangerEdits.trim(document, clip, track, start, end);
            return placedClip(clip, args.string("track_id"));
        });
    }

    private Object splitClip(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "at_beat");
        Track track = track(project, args).channel().asTrack();
        Clip clip = findClip(track, document, args);
        ArrangerEdits.clip(clip);
        ArrangerEdits.lane(track);
        double at = args.number("at_beat", clip.getTime() + MIN_LENGTH,
                clip.getTime() + clip.getDuration() - MIN_LENGTH);
        return edit(project, document, args, "Agent: Split Clip", () -> {
            Object right = ArrangerEdits.split(document, clip, track, at);
            for (Object item : track.clipTimeline().getEvents()) {
                if (item instanceof Clip part && part instanceof ApiObject wrapper && wrapper.getTarget() == right) {
                    String trackId = args.string("track_id");
                    return fields("left", placedClip(clip, trackId), "right", placedClip(part, trackId));
                }
            }
            throw new RequestError("split_unconfirmed", "Bitwig split the clip, but its right half could not be read back.");
        });
    }

    private Map<String, Object> placedClip(Clip clip, String trackId) {
        return placedClip(clip, trackId, null);
    }

    private Map<String, Object> placedClip(Clip clip, String trackId, Integer scene) {
        var result = clipInfo(clip, scene);
        result.put("track_id", trackId);
        return result;
    }

    private Object importAudio(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "name", "start_beat", "scene_index", "path");
        Track track = track(project, args).channel().asTrack();
        if (track.getTrackType() == TrackType.INSTRUMENT) throw Arguments.invalid("Choose an audio or hybrid track.");
        Placement place = placement(track, document, args);
        File file = wavFile(args);
        String name = args.has("name") ? title(args, "name") : file.getName();
        // Check availability before Bitwig creates the sample reference.
        checkVacant(track, place, MIN_LENGTH);
        return edit(project, document, args, "Agent: Import Audio Clip", () -> {
            var factory = project.getFactory();
            var sample = factory.createSampleReferenceForLocalFile(file);
            if (sample == null) throw new RequestError("audio_import_failed", "Bitwig could not open the WAV.");
            double seconds = sample.getDurationInSeconds();
            double length = seconds * project.getTransport().getTempo().getValue(Unit.BPM) / 60.0;
            if (!Double.isFinite(length) || length < MIN_LENGTH || length > MAX_BEAT) {
                throw new RequestError("audio_import_failed", "The WAV duration is outside the supported range.");
            }
            checkVacant(track, place, length);
            AudioClip clip = factory.createAudioClip(place.scene() != null);
            initializeClip(clip, name, place, length);
            AudioNote note = factory.createAudioNote(0, length, sample);
            note.setWarpMode(WarpMode.RAW);
            clip.getContent().getEventTimeline().addEvent(note);
            insert(track, clip, place);
            return clipInfo(clip, place.scene());
        });
    }

    private static File wavFile(Arguments args) {
        try {
            Path path = Path.of(args.string("path"));
            File file = path.toFile();
            if (path.isAbsolute() && file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".wav")) {
                return file;
            }
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid WAV path.");
        }
        throw Arguments.invalid("path must be an absolute path to an existing WAV file.");
    }

    private Object appendAudioEvent(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "clip_id", "scene_index", "path", "start_beat", "length_beats");
        var track = track(project, args).channel().asTrack();
        if (!(findClip(track, document, args) instanceof AudioClip clip)) {
            throw Arguments.invalid("Choose an audio clip.");
        }
        File file = wavFile(args);
        double end = Math.max(clip.getPlayStartOffset() + clip.getDuration(),
                clip.getLoopStart() + clip.getLoopDuration());
        double start = args.number("start_beat", 0, end);
        Double requested = args.has("length_beats") ? args.number("length_beats", MIN_LENGTH, end) : null;
        var content = clip.getContent().getEventTimeline();
        return transaction(project, document, args, "Agent: Add Audio Event", true, () -> {
            var factory = project.getFactory();
            var sample = factory.createSampleReferenceForLocalFile(file);
            if (sample == null) throw new RequestError("audio_import_failed", "Bitwig could not open the WAV.");
            double available = sample.getDurationInSeconds() * project.getTransport().getTempo().getValue(Unit.BPM) / 60;
            double length = requested == null ? available : requested;
            if (!Double.isFinite(available) || length < MIN_LENGTH || length > available + EPSILON
                    || start + length > end + EPSILON) {
                throw Arguments.invalid("The audio event must fit inside both the sample and clip content.");
            }
            for (Object item : content.getEvents()) {
                if (item instanceof AudioNote audio && start < audio.getTime() + audio.getDuration() - EPSILON
                        && start + length > audio.getTime() + EPSILON) {
                    throw new RequestError("event_overlap", "Choose an unoccupied range in the audio clip.");
                }
            }
            var audio = factory.createAudioNote(start, length, sample);
            audio.setWarpMode(WarpMode.RAW);
            content.addEvent(audio);
            return NativeAudioEvents.summary(audio, id(audio));
        });
    }

    private record MidiNote(int key, int channel, double start, double length, double velocity, boolean mute,
                            NativeNoteExpressions expressions) {
        static MidiNote parse(Arguments note, double clipLength) {
            note.only("key", "channel", "start_beat", "length_beats", "velocity", "mute", "expressions");
            double start = note.number("start_beat", 0, clipLength);
            double length = note.number("length_beats", MIN_LENGTH, clipLength);
            if (start + length > clipLength + EPSILON) throw Arguments.invalid("A note extends past the end of its clip.");
            return new MidiNote(note.integer("key", 0, 127), note.integer("channel", 0, 15, 0),
                    start, length, note.has("velocity") ? note.number("velocity", 0, 1) : 0.8,
                    note.has("mute") && note.bool("mute"), NativeNoteExpressions.parse(note, length));
        }
    }

    private Object noteInfo(InstrumentNote note) {
        return fields("id", id(note), "kind", "note", "key", note.getKey(), "channel", note.getChannel(),
                "start_beat", note.getTime(), "length_beats", note.getDuration(), "velocity", note.getOnVelocity(),
                "release_velocity", note.getOffVelocity(), "mute", note.isMuted());
    }

    private record Placement(double beat, Integer scene) {}

    private static Placement placement(Track track, CmH document, Arguments args) {
        if (args.has("start_beat") == args.has("scene_index")) {
            throw Arguments.invalid("Provide exactly one of start_beat and scene_index.");
        }
        if (!args.has("scene_index")) return new Placement(args.number("start_beat", 0, MAX_BEAT), null);
        if (track.getTrackType() == null) throw Arguments.invalid("Choose a track with launcher slots.");
        return new Placement(0, args.integer("scene_index", 0, sceneCount(document) - 1));
    }

    private static void checkVacant(Track track, Placement place, double length) {
        checkVacant(track, place, length, null);
    }

    private static void checkVacant(Track track, Placement place, double length, Clip ignored) {
        if (place.scene() != null) {
            if (track.clipSlot(place.scene()).getClip() != null) {
                throw new RequestError("clip_overlap", "The launcher slot is occupied.");
            }
            return;
        }
        if (place.beat() + length > MAX_BEAT) throw Arguments.invalid("The clip extends past the supported timeline.");
        for (Object event : track.clipTimeline().getEvents()) {
            if (event instanceof Clip clip && !clip.equals(ignored) && clip.getTime() < place.beat() + length - EPSILON
                    && clip.getTime() + clip.getDuration() > place.beat() + EPSILON) {
                throw new RequestError("clip_overlap", "The target range overlaps an existing arranger clip.");
            }
        }
    }

    private static void initializeClip(Clip clip, String name, Placement place, double length) {
        clip.setTitle(name);
        clip.setTime(place.beat());
        clip.setDuration(length);
        clip.setLoopStart(0);
        clip.setLoopDuration(length);
        clip.setIsLoopEnabled(place.scene() != null);
    }

    private static void insert(Track track, Clip clip, Placement place) {
        if (place.scene() == null) track.clipTimeline().addEvent(clip);
        else track.clipSlot(place.scene()).setClip(clip);
    }

    private Object addScene(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "name", "color");
        String name = title(args, "name");
        Color color = optionalColor(args);
        int index = sceneCount(document);
        return edit(project, document, args, "Agent: Add Scene", () -> {
            var scene = project.getScene(index); // the native API appends when the index is exactly the current count
            scene.setTitle(name);
            if (color != null) scene.setColor(color);
            return sceneInfo(scene, index);
        });
    }

    private Object scene(ApiProject project, CmH document, String method, Arguments args) {
        int count = sceneCount(document);
        if (method.equals("scene_list")) {
            args.only("project_id", "offset", "limit");
            int offset = args.integer("offset", 0, Integer.MAX_VALUE - 500, 0);
            int limit = args.integer("limit", 1, 500, 100);
            var scenes = new ArrayList<Object>();
            for (int i = offset; i < Math.min(count, offset + limit); i++) {
                scenes.add(sceneInfo(project.getScene(i), i));
            }
            return fields("scenes", scenes, "offset", offset, "total", count);
        }
        switch (method) {
            case "scene_move", "scene_duplicate" -> args.only("project_id", "scene_id", "scene_index", "destination_index");
            case "scene_update" -> args.only("project_id", "scene_id", "scene_index", "name", "color");
            default -> args.only("project_id", "scene_id", "scene_index");
        }
        args.string("project_id");
        int index = sceneIndex(project, args, count);
        var root = document.svk();
        var model = root.XUO(index);
        var scene = project.getScene(index);
        if (method.equals("scene_launch")) {
            model.Gef(true, false); // standard launch with Bitwig's quantization and scene settings
            var result = sceneInfo(scene, index);
            result.put("launch_requested", true);
            return result;
        }
        if (method.equals("scene_update")) {
            String name = args.has("name") ? title(args, "name") : null;
            Color color = optionalColor(args);
            if (name == null && color == null) throw Arguments.invalid("Provide name, color or both.");
            return edit(project, document, args, "Agent: Update Scene", () -> {
                if (name != null) scene.setTitle(name);
                if (color != null) scene.setColor(color);
                return sceneInfo(scene, index);
            });
        }
        if (method.equals("scene_duplicate")) {
            int destination = args.integer("destination_index", 0, count, index + 1);
            return transaction(project, document, args, "Agent: Duplicate Scene", true, () -> {
                var copies = new ArrayList<>();
                root.beI(root.eg_(), new int[] {index}, destination, copies, false);
                if (sceneCount(document) != count + 1 || copies.size() != 1 || root.XUO(destination) != copies.getFirst()) {
                    throw new RequestError("scene_duplicate_unconfirmed", "Bitwig did not copy the scene to that position.");
                }
                return sceneInfo(project.getScene(destination), destination);
            });
        }
        if (method.equals("scene_delete")) {
            var removed = sceneInfo(scene, index);
            return transaction(project, document, args, "Agent: Delete Scene", true, () -> {
                root.sCA(new int[] {index});
                if (sceneCount(document) != count - 1 || (index < count - 1 && root.XUO(index) == model)) {
                    throw new RequestError("scene_delete_unconfirmed", "Bitwig did not remove the scene.");
                }
                return fields("deleted", removed, "total", sceneCount(document));
            });
        }
        int destination = args.integer("destination_index", 0, count - 1);
        if (index != destination) {
            // Bitwig takes an insertion boundary in the original list.
            document.svk().sCA(new int[] {index}, destination > index ? destination + 1 : destination);
            if (document.svk().XUO(destination) != model) {
                throw new RequestError("scene_move_unconfirmed", "Bitwig did not move the scene to that position.");
            }
        }
        return sceneInfo(project.getScene(destination), destination);
    }

    private int sceneIndex(ApiProject project, Arguments args, int count) {
        if (args.has("scene_id") == args.has("scene_index")) throw Arguments.invalid("Choose scene_id or scene_index.");
        if (args.has("scene_index")) return args.integer("scene_index", 0, count - 1);
        String wanted = args.string("scene_id");
        for (int i = 0; i < count; i++) if (id(project.getScene(i)).equals(wanted)) return i;
        throw missing("scene", wanted);
    }

    private Map<String, Object> sceneInfo(Scene scene, int index) {
        return fields("id", id(scene), "scene_index", index, "name", scene.getTitle(), "color", hex(scene.getColor()));
    }

    private Object catalog(Arguments args) {
        args.only("query", "offset", "limit");
        String query = args.string("query", "").toLowerCase(Locale.ROOT);
        int offset = args.integer("offset", 0, Integer.MAX_VALUE - 256, 0);
        int limit = args.integer("limit", 1, 256, 64);
        var devices = new ArrayList<odK>();
        for (Object item : SJF.beI()) {
            if (item instanceof odK device && device.sCA() == Mlq.beI
                    && device.Gef().toLowerCase(Locale.ROOT).contains(query)) devices.add(device);
        }
        devices.sort(Comparator.comparing(odK::Gef, String.CASE_INSENSITIVE_ORDER));
        List<Object> results = new ArrayList<>();
        for (int i = offset; i < Math.min(offset + limit, devices.size()); i++) {
            var device = devices.get(i);
            results.add(fields("name", device.Gef(), "device_uuid", device.beI().toString()));
        }
        return fields("items", results, "total", devices.size(), "offset", offset);
    }

    private Object addDevice(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "device_uuid", "device_name", "name", "chain_id", "index");
        var chain = chains(project, args).chain(args, "chain_id").api();
        int size = chain.getDevices().size();
        int index = args.integer("index", 0, size, size);
        UUID uuid = deviceType(args);
        String name = args.has("name") ? title(args, "name") : null;
        return edit(project, document, args, "Agent: Add Device", () -> {
            NativeDevice device = project.getFactory().createNativeDevice(uuid);
            if (device == null) throw new RequestError("device_unavailable", "Bitwig did not find that native device UUID.");
            if (name != null) device.setDisplayName(name);
            chain.addDevice(index, device);
            return deviceInfo(device);
        });
    }

    private Object addPlugin(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "format", "plugin_id", "chain_id", "index");
        var target = chains(project, args).chain(args, "chain_id");
        var chain = target.model();
        if (chain.zFd()) throw Arguments.invalid("The destination device chain is read-only.");
        int size = target.api().getDevices().size();
        int index = args.integer("index", 0, size, size);
        return transaction(project, document, args, "Agent: Add Plug-in", true, () -> {
            Mv plugin = NativePlugins.create(args);
            chain.beI(plugin, index);
            List<?> devices = target.api().getDevices();
            if (devices.size() != size + 1 || !(devices.get(index) instanceof Device handle)
                    || !id(handle).equals(id(plugin))) {
                throw new RequestError("plugin_unconfirmed", "Bitwig did not insert the plug-in at that position.");
            }
            return deviceInfo(handle);
        });
    }

    private Object pluginRouting(ApiProject project, CmH document, String method, Arguments args) {
        boolean write = method.equals("plugin_routing_edit");
        if (write) args.only("project_id", "track_id", "device_id", "operations");
        else args.only("project_id", "track_id", "device_id");
        var plugin = hostedPlugin(findDevice(project, args));
        if (plugin == null) throw Arguments.invalid("Choose a CLAP or VST3 plug-in.");
        var routing = new PluginRouting(plugin, this::id);
        if (!write) return routing.read(document, routingChannels(project));
        return transaction(project, document, args, "Agent: Edit Plug-in Routing", true, () -> {
            routing.edit(document, args, () -> routingChannels(project));
            return routing.read(document, routingChannels(project));
        });
    }

    private Object nativeSidechain(ApiProject project, CmH document, String method, Arguments args) {
        boolean write = method.equals("native_sidechain_set");
        if (write) {
            args.only("project_id", "track_id", "device_id", "modulator_id", "input_id", "route_id", "detector", "verbose");
            if (!args.has("route_id") && !args.has("detector")) {
                throw Arguments.invalid("Provide route_id, detector, or both.");
            }
            if (args.has("input_id") && !args.has("route_id")) {
                throw Arguments.invalid("input_id requires route_id.");
            }
        }
        else args.only("project_id", "track_id", "device_id", "modulator_id", "verbose");
        boolean verbose = !args.has("verbose") || args.bool("verbose");
        var entry = track(project, args);
        var chains = new DeviceChains(entry.channel().deviceChain(), this::id);
        var device = args.has("device_id") ? chains.device(args.string("device_id")).model() : null;
        String modulatorId = args.string("modulator_id", null);
        NativeSidechain sidechain;
        AudioSidechainDetector detector;
        if (modulatorId != null) {
            Object host = device != null ? device
                    : entry.channel() instanceof ApiObject api && api.getTarget() instanceof sJU track ? track.eNb() : null;
            var modulation = new NativeModulation(host instanceof sgH model ? model.LdK() : null, this::id);
            var modulator = modulation.modulator(modulatorId);
            sidechain = new NativeSidechain(modulator.MvA(), modulator, this::id);
            detector = AudioSidechainDetector.forModulator(modulator);
        } else if (device instanceof utt nativeDevice) {
            sidechain = new NativeSidechain(nativeDevice.edx(), nativeDevice, this::id);
            detector = null;
        } else {
            throw Arguments.invalid("Choose a Bitwig-native device or provide a modulator_id.");
        }
        var channels = routingChannels(project);
        Supplier<Object> read = () -> {
            var ports = sidechain.read(document, channels);
            if (!verbose) {
                for (var port : ports) {
                    @SuppressWarnings("unchecked")
                    var routing = (Map<String, Object>) port.get("routing");
                    if (routing != null) routing.remove("inputs");
                }
            }
            var result = fields("track_id", args.string("track_id"),
                    "device_id", device == null ? null : id(device), "modulator_id", modulatorId,
                    "sidechains", ports);
            if (detector != null) result.put("detector", detector.read());
            return result;
        };
        if (!write) return read.get();
        Runnable changeDetector = null;
        if (args.has("detector")) {
            if (detector == null) throw Arguments.invalid("Choose an Audio Sidechain modulator to set detector controls.");
            changeDetector = detector.prepare(new Arguments(args.object("detector")));
        }
        var detectorEdit = changeDetector;
        return transaction(project, document, args, "Agent: Set Native Sidechain", true, () -> {
            if (args.has("route_id")) sidechain.set(document, channels, args);
            if (detectorEdit != null) detectorEdit.run();
            return read.get();
        });
    }

    private Object createGrid(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "device_type", "chain_id", "index", "name", "empty", "operations", "response");
        String response = GridPatch.responseMode(args);
        String type = switch (args.string("device_type")) {
            case "poly" -> "Poly Grid";
            case "fx" -> "FX Grid";
            case "note" -> "Note Grid";
            default -> throw Arguments.invalid("device_type must be poly, fx or note.");
        };
        var selector = new JsonObject();
        selector.addProperty("device_name", type);
        UUID uuid = deviceType(new Arguments(selector));
        var chains = chains(project, args);
        var target = chains.chain(args, "chain_id");
        if (target.model().zFd()) throw Arguments.invalid("The destination device chain is read-only.");
        var chain = target.api();
        int size = chain.getDevices().size();
        int index = args.integer("index", 0, size, size);
        String name = args.has("name") ? title(args, "name") : null;
        boolean empty = args.has("empty") && args.bool("empty");
        var operations = args.has("operations") ? args.array("operations", 128) : null;
        return transaction(project, document, args, "Agent: Create Grid Patch", true, () -> {
            NativeDevice device = project.getFactory().createNativeDevice(uuid);
            if (!(device instanceof ApiObject wrapper) || !(wrapper.getTarget() instanceof utt model)) {
                throw new RequestError("device_unavailable", "Bitwig could not create that Grid device.");
            }
            if (name != null) device.setDisplayName(name);
            chain.addDevice(index, device);
            if (chain.getDevices().size() != size + 1 || !id(chain.getDevices().get(index)).equals(id(model))) {
                throw new RequestError("grid_edit_unconfirmed", "Bitwig did not insert the Grid device.");
            }
            var patch = gridPatch(model, chains);
            if (empty) patch.clear();
            var result = operations == null ? patch.read() : patch.edit(operations, response);
            result.put("device", deviceInfo(device));
            return result;
        });
    }

    private Object editGrid(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "device_id", "operations", "response");
        var operations = args.array("operations", 128);
        if (operations.isEmpty()) throw Arguments.invalid("Provide at least one Grid operation.");
        String response = GridPatch.responseMode(args);
        var patch = gridPatch(project, args);
        return transaction(project, document, args, "Agent: Edit Grid Patch", true, () -> patch.edit(operations, response));
    }

    private GridPatch gridPatch(ApiProject project, Arguments args) {
        var chains = chains(project, args);
        var device = chains.device(args.string("device_id"));
        if (!(device.model() instanceof utt model)) {
            throw new RequestError("not_grid_device", "Choose a device with a Grid module canvas.");
        }
        return gridPatch(model, chains);
    }

    private utt gridDevice(ApiProject project, Arguments args) {
        if (!(chains(project, args).device(args.string("device_id")).model() instanceof utt model)) {
            throw new RequestError("no_device_slots", "Choose a Polymer, Filter+ or Sweep device.");
        }
        return model;
    }

    private Object setDeviceSlot(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "device_id", "slot", "module_uuid");
        args.string("project_id"); // Require an ID previously read from the active tab.
        UUID uuid;
        try {
            uuid = UUID.fromString(args.string("module_uuid"));
        } catch (IllegalArgumentException failure) {
            throw Arguments.invalid("module_uuid must be a UUID from device_slots_get.");
        }
        var device = gridDevice(project, args);
        String slot = args.string("slot");
        // The native slot replacement loads the module file and owns its Undo step, like the slot menu.
        return DeviceSlots.set(document, device, slot, uuid, () -> {
            ApiProject current = new ApiProject(document);
            try {
                var state = DeviceSlots.read(gridDevice(current, args), this::id);
                state.put("slot", slot);
                return state;
            } finally {
                current.dispose();
            }
        });
    }

    private GridPatch gridPatch(utt device, DeviceChains chains) {
        return new GridPatch(device, this::id, (deviceId, parameterId) -> {
            if (!(chains.device(deviceId).api() instanceof NativeDevice target)) {
                throw Arguments.invalid("Choose a Bitwig-native device modulation target.");
            }
            var parameter = target.getDoubleParameter(parameterId);
            if (parameter == null) throw missing("parameter", parameterId);
            return parameterAddress(parameter);
        });
    }

    private Object loadPreset(CmH document, ApiProject project, Arguments args) {
        args.only("project_id", "track_id", "path", "chain_id");
        args.string("project_id");
        Path path;
        try {
            path = Path.of(args.string("path")).normalize();
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid preset path.");
        }
        if (!path.isAbsolute() || path.getFileName() == null
                || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bwpreset")
                || !Files.isRegularFile(path)) {
            throw Arguments.invalid("Use an absolute path to an existing .bwpreset file.");
        }
        String trackId = args.string("track_id");
        var chain = chains(project, args).chain(args, "chain_id").api();
        var existing = new HashSet<String>();
        for (Object device : chain.getDevices()) existing.add(id(device));
        return PresetImport.load(document, chain, path, () -> {
            ApiProject current = new ApiProject(document);
            try {
                var freshChain = chains(current, args).chain(args, "chain_id").api();
                List<Object> loaded = new ArrayList<>();
                for (Object candidate : freshChain.getDevices()) {
                    if (candidate instanceof Device device && !existing.contains(id(device))) {
                        loaded.add(deviceInfo(device));
                    }
                }
                if (loaded.isEmpty()) {
                    throw new RequestError("preset_unconfirmed", "Bitwig did not report any new devices in the selected chain.");
                }
                return fields("track_id", trackId, "path", path.toString(), "devices", loaded);
            } finally {
                current.dispose();
            }
        });
    }

    private Object savePreset(ApiProject project, Arguments args) {
        args.only("project_id", "track_id", "device_id", "path", "creator",
                "category", "tags", "description", "embed_external", "embed_packaged");
        args.string("project_id");
        var device = chains(project, args).device(args.string("device_id"));
        return NativePresetFiles.save(device.model(), projectId, args);
    }

    private static UUID deviceType(Arguments args) {
        if (args.has("device_uuid") == args.has("device_name")) {
            throw Arguments.invalid("Provide exactly one of device_uuid and device_name.");
        }
        if (args.has("device_uuid")) {
            try {
                return UUID.fromString(args.string("device_uuid"));
            } catch (IllegalArgumentException invalid) {
                throw Arguments.invalid("device_uuid must be a Bitwig native device UUID.");
            }
        }
        String name = args.string("device_name");
        UUID match = null;
        for (Object item : SJF.beI()) {
            if (item instanceof odK device && device.sCA() == Mlq.beI && device.Gef().equalsIgnoreCase(name)) {
                if (match != null && !match.equals(device.beI())) {
                    throw Arguments.invalid("The device name is ambiguous. Choose a UUID from device_catalog.");
                }
                match = device.beI();
            }
        }
        if (match == null) throw missing("device", name);
        return match;
    }

    private Object updateDevice(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "device_id", "name", "active", "enabled");
        Device device = findDevice(project, args);
        String name = args.has("name") ? title(args, "name") : null;
        Boolean active = args.has("active") ? args.bool("active") : null;
        Boolean enabled = args.has("enabled") ? args.bool("enabled") : null;
        if (name == null && active == null && enabled == null) throw Arguments.invalid("Provide at least one change.");
        return edit(project, document, args, "Agent: Edit Device", () -> {
            if (name != null) device.setDisplayName(name);
            if (active != null) device.setActive(active);
            if (enabled != null) device.getEnabled().setValue(enabled);
            return deviceInfo(device);
        });
    }

    private Object editDeviceChain(ApiProject project, CmH document, String method, Arguments args) {
        switch (method) {
            case "device_delete" -> args.only("project_id", "track_id", "device_id");
            case "device_layer_update" -> args.only("project_id", "track_id", "chain_id", "name", "volume_db", "pan", "mute");
            case "device_layer_move" -> args.only("project_id", "track_id", "chain_id", "index");
            default -> args.only("project_id", "track_id", "chain_id");
        }
        var chains = new DeviceChains(track(project, args).channel().deviceChain(), this::id);
        if (method.equals("device_delete")) {
            var device = chains.device(args.string("device_id"));
            return deleteDeviceContent(document, args, "Agent: Delete Device", device.model(), () -> chains.delete(device));
        }
        args.string("chain_id");
        var layer = chains.chain(args, "chain_id");
        return switch (method) {
            case "device_layer_get" -> chains.layerState(layer);
            case "device_layer_update" -> {
                String name = args.has("name") ? title(args, "name") : null;
                Double volume = args.has("volume_db") ? args.number("volume_db", -120, 6) : null;
                Double pan = args.has("pan") ? args.number("pan", -1, 1) : null;
                Boolean mute = args.has("mute") ? args.bool("mute") : null;
                if (name == null && volume == null && pan == null && mute == null) {
                    throw Arguments.invalid("Provide at least one layer setting.");
                }
                yield edit(project, document, args, "Agent: Edit Device Layer",
                        () -> chains.updateLayer(layer, name, volume, pan, mute));
            }
            case "device_layer_move" -> {
                args.string("project_id");
                yield chains.moveLayer(document, layer, args);
            }
            case "device_layer_delete" -> deleteDeviceContent(document, args, "Agent: Delete Device Layer",
                    chains.layerForDeletion(layer), () -> chains.deleteLayer(layer));
            default -> throw new IllegalStateException(method);
        };
    }

    private Object deleteDeviceContent(CmH document, Arguments args, String title,
                                       com.bitwig.ramona.core.ytz content, Supplier<Object> change) {
        args.string("project_id");
        var pending = new CompletableFuture<Object>();
        oIf.beI(content, () -> document.waj().asyncExec(() -> {
            var current = new ApiProject(document);
            try {
                pending.complete(transaction(current, document, args, title, true, change));
            } catch (Throwable failure) {
                pending.completeExceptionally(failure);
            } finally {
                current.dispose();
            }
        }), failure -> pending.completeExceptionally(ProjectInterchange.failed("device_state_capture_failed",
                "Bitwig could not capture the device state for Undo.", failure)));
        return pending;
    }

    private Object listParameters(ApiProject project, Arguments args) {
        args.only("project_id", "track_id", "device_id", "include_modules");
        Device device = findDevice(project, args);
        var plugin = hostedPlugin(device);
        if (plugin != null) {
            var parameters = NativePlugins.parameters(plugin).stream().map(atom ->
                    new DeviceParameter(atom.az_(), "double", null, new ApiPluginDeviceParameterAtom(atom)).read()).toList();
            return fields("device_id", id(device), "load_state", NativePlugins.loadState(plugin.dcC()),
                    "parameters", parameters);
        }
        if (!(device instanceof NativeDevice nativeDevice) || !(device instanceof ApiObject wrapper)
                || !(wrapper.getTarget() instanceof utt model)) {
            throw new RequestError("not_native_device", "This operation requires a Bitwig-native device.");
        }
        List<Object> result = new ArrayList<>();
        for (String path : model.iqe()) { // native preset paths of direct device parameters
            if (!path.startsWith("CONTENTS/")) continue;
            String key = path.substring("CONTENTS/".length());
            DeviceParameter parameter = switch (model.Gef(path)) { // resolve the typed native atom
                case xdh ignored -> new DeviceParameter(key, "double", null, nativeDevice.getDoubleParameter(key));
                case cbF ignored -> new DeviceParameter(key, "boolean", null, nativeDevice.getBooleanParameter(key));
                case lpr ignored -> new DeviceParameter(key, "enum", null, nativeDevice.getEnumParameter(key));
                case null, default -> null;
            };
            if (parameter != null && parameter.handle() != null) result.add(parameter.read());
        }
        var info = fields("device_id", id(device), "parameters", result);
        // Polymer, Filter+ and Sweep keep their panel controls in Grid modules.
        boolean slotted = model.Qnz() != null && DeviceSlots.hasLayout(model);
        boolean modules = args.has("include_modules") ? args.bool("include_modules") : slotted;
        if (modules && model.Qnz() != null) {
            info.put("module_parameters", gridPatch(model, chains(project, args)).moduleParameters());
        }
        return info;
    }

    private Object drumPads(ApiProject project, CmH document, String method, Arguments args) {
        var chains = chains(project, args);
        var device = chains.device(args.string("device_id"));
        if (method.equals("device_drum_pads_list")) {
            args.only("project_id", "track_id", "device_id", "key", "include_empty");
            Integer key = args.has("key") ? args.integer("key", 0, 127) : null;
            return chains.drumPads(device, key, args.has("include_empty") && args.bool("include_empty"));
        }
        args.only("project_id", "track_id", "device_id", "key", "name");
        int key = args.integer("key", 0, 127);
        String name = args.has("name") ? title(args, "name") : null;
        return transaction(project, document, args, "Agent: Set Drum Pad", true,
                () -> chains.setDrumPad(device, key, name));
    }

    private Object deviceResources(ApiProject project, CmH document, String method, Arguments args) {
        var device = findDevice(project, args);
        if (!(device instanceof ApiObject wrapper && wrapper.getTarget() instanceof utt nativeDevice)) {
            throw Arguments.invalid("Choose a Bitwig-native device.");
        }
        return switch (method) {
            case "device_resources_get" -> {
                args.only("project_id", "track_id", "device_id");
                yield DeviceResources.read(nativeDevice, this::id);
            }
            case "device_sampler_load" -> {
                args.only("project_id", "track_id", "device_id", "resource_id", "path", "root_key", "zones");
                yield transaction(project, document, args, "Agent: Load Sampler Content", true,
                        () -> DeviceResources.setSample(project, nativeDevice, args, this::id));
            }
            case "device_sampler_update" -> {
                args.only("project_id", "track_id", "device_id", "resource_id", "zone_index", "settings", "playback_mode");
                yield transaction(project, document, args, "Agent: Edit Sampler", true,
                        () -> DeviceResources.updateSampler(nativeDevice, args, this::id));
            }
            case "device_convolution_load" -> {
                args.only("project_id", "track_id", "device_id", "resource_id", "vendor", "package", "version", "path");
                yield transaction(project, document, args, "Agent: Load Impulse", true,
                        () -> DeviceResources.setImpulse(nativeDevice, args, this::id));
            }
            default -> throw new IllegalStateException(method);
        };
    }

    private Object getParameter(ApiProject project, Arguments args) {
        args.only("project_id", "track_id", "device_id", "module_id", "parameter_id", "kind", "unit");
        return parameter(project, args).read();
    }

    private Object setParameter(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "device_id", "module_id", "parameter_id", "kind", "unit", "value");
        DeviceParameter parameter = parameter(project, args);
        return edit(project, document, args, "Agent: Edit Device Parameter", writeParameter(parameter, args));
    }

    /** Prepares a parameter write on the document thread; plug-in parameters apply immediately. */
    private Supplier<Object> writeParameter(DeviceParameter parameter, Arguments args) {
        var parameterHandle = parameter.handle();
        if (parameterHandle instanceof ApiPluginDeviceParameterAtom handle) {
            args.string("project_id");
            double pluginValue = args.number("value", 0, 1);
            return () -> {
                NativePlugins.setParameter((ogX) handle.getTarget(), pluginValue);
                return parameter.read();
            };
        }
        Runnable change = switch (parameter.kind()) {
            case "boolean" -> {
                boolean value = args.bool("value");
                yield () -> parameterHandle.setValue(value);
            }
            case "enum" -> {
                int value = ((ApiObject) parameterHandle).getTarget() instanceof lpr atom
                        ? NativeValues.nativeChoice(atom, args)
                        : args.integer("value", Integer.MIN_VALUE, Integer.MAX_VALUE);
                yield () -> parameterHandle.setValue(value);
            }
            default -> {
                if (parameter.unit() != null) {
                    double value = args.number("value", -1.0e9, 1.0e9);
                    yield () -> ((DoubleParameter) parameterHandle).setValue(value, parameter.unit());
                }
                double value = args.number("value", 0, 1);
                yield () -> parameter.setNormalized(value);
            }
        };
        return () -> {
            change.run();
            return parameter.read();
        };
    }

    private DeviceParameter parameter(ApiProject project, Arguments args) {
        String parameterId = args.string("parameter_id");
        if (args.has("module_id")) return moduleParameter(project, args, parameterId);
        String kind = args.string("kind");
        Device device = findDevice(project, args);
        var plugin = hostedPlugin(device);
        if (plugin != null) {
            if (!kind.equals("double") || !args.string("unit", "normalized").equals("normalized")) {
                throw Arguments.invalid("Hosted plug-in parameters use kind double and normalized values.");
            }
            var atom = NativePlugins.parameters(plugin).stream()
                    .filter(item -> parameterId.equals(item.az_())).findFirst()
                    .orElseThrow(() -> missing("plug-in parameter", parameterId));
            return new DeviceParameter(parameterId, kind, null, new ApiPluginDeviceParameterAtom(atom));
        }
        if (!(device instanceof NativeDevice nativeDevice)) {
            throw new RequestError("not_native_device", "This operation requires a Bitwig-native device.");
        }
        Parameter handle = switch (kind) {
            case "boolean" -> nativeDevice.getBooleanParameter(parameterId);
            case "enum" -> nativeDevice.getEnumParameter(parameterId);
            case "double" -> nativeDevice.getDoubleParameter(parameterId);
            default -> throw Arguments.invalid("kind must be double, boolean or enum.");
        };
        if (handle == null) throw missing("parameter", parameterId);
        return new DeviceParameter(parameterId, kind, requestedUnit(kind, args), handle);
    }

    private static Unit requestedUnit(String kind, Arguments args) {
        if (kind.equals("double")) {
            String name = args.string("unit", "normalized");
            return name.equals("normalized") ? null : unit(name);
        }
        if (args.has("unit")) throw Arguments.invalid("Only continuous parameters accept a unit.");
        return null;
    }

    /** A Grid module parameter of Polymer, Filter+, Sweep or a Grid device, addressed like a device parameter. */
    private DeviceParameter moduleParameter(ApiProject project, Arguments args, String parameterId) {
        var chains = chains(project, args);
        if (!(chains.device(args.string("device_id")).model() instanceof utt model) || model.Qnz() == null) {
            throw new RequestError("not_grid_device", "module_id requires a device with a Grid module canvas.");
        }
        var atom = gridPatch(model, chains).atom(args.string("module_id"), parameterId);
        String kind = NativeValues.kind(atom);
        if (args.has("kind") && !args.string("kind").equals(kind)) {
            throw Arguments.invalid("The Grid parameter " + parameterId + " has kind " + kind + ".");
        }
        return new DeviceParameter(parameterId, kind, requestedUnit(kind, args), NativeValues.handle(atom));
    }

    private Object modulation(ApiProject project, CmH document, String method, Arguments args) {
        var entry = track(project, args);
        var chains = new DeviceChains(entry.channel().deviceChain(), this::id);
        DeviceChains.Entry device = args.has("device_id") ? chains.device(args.string("device_id")) : null;
        Object host = device != null ? device.model()
                : entry.channel() instanceof ApiObject api && api.getTarget() instanceof sJU track ? track.eNb() : null;
        var modulation = new NativeModulation(host instanceof sgH model ? model.LdK() : null, this::id);
        return switch (method) {
            case "modulator_list" -> {
                args.only("project_id", "track_id", "device_id");
                yield fields("track_id", args.string("track_id"), "device_id", device == null ? null : id(device.model()),
                        "modulators", modulation.list());
            }
            case "modulator_add" -> {
                args.only("project_id", "track_id", "device_id", "modulator_name", "modulator_uuid");
                yield edit(project, document, args, "Agent: Add Modulator", modulation.add(args));
            }
            case "modulator_delete" -> {
                args.only("project_id", "track_id", "device_id", "modulator_id");
                yield edit(project, document, args, "Agent: Delete Modulator", modulation.deleteModulator(args));
            }
            case "modulator_parameters_get" -> {
                args.only("project_id", "track_id", "device_id", "modulator_id");
                var modulator = modulation.modulator(args.string("modulator_id"));
                var parameters = new ArrayList<Object>();
                for (var atom : NativeModulation.parameterAtoms(modulator)) {
                    parameters.add(new DeviceParameter(NativeModulation.parameterId(atom), NativeValues.kind(atom), null,
                            NativeValues.handle(atom)).read());
                }
                yield fields("track_id", args.string("track_id"), "device_id", device == null ? null : id(device.model()),
                        "modulator_id", id(modulator), "name", modulator.qVz(), "parameters", parameters);
            }
            case "modulator_parameter_set" -> {
                args.only("project_id", "track_id", "device_id", "modulator_id", "parameter_id", "unit", "value");
                var modulator = modulation.modulator(args.string("modulator_id"));
                var atom = NativeModulation.parameterAtom(modulator, args.string("parameter_id"));
                if (atom.zFd()) throw Arguments.invalid("The modulator parameter is read-only.");
                String kind = NativeValues.kind(atom);
                var parameter = new DeviceParameter(NativeModulation.parameterId(atom), kind, requestedUnit(kind, args),
                        NativeValues.handle(atom));
                var write = writeParameter(parameter, args);
                yield edit(project, document, args, "Agent: Edit Modulator Parameter", () -> {
                    var result = (Map<String, Object>) write.get();
                    result.put("modulator_id", id(modulator));
                    return result;
                });
            }
            case "modulation_set" -> {
                args.only("project_id", "track_id", "device_id", "modulator_id", "output_id",
                        "target_device_id", "target_module_id", "parameter_id", "mixer_parameter", "send_index", "depth");
                Parameter target;
                PES address;
                if (args.has("mixer_parameter")) {
                    if (args.has("target_device_id") || args.has("target_module_id") || args.has("parameter_id")) {
                        throw Arguments.invalid("Choose a mixer parameter or a device parameter.");
                    }
                    if (args.has("send_index") && !args.string("mixer_parameter").equals("send")) {
                        throw Arguments.invalid("send_index requires mixer_parameter send.");
                    }
                    target = mixerAutomation(entry.channel().mixer(), args);
                    address = parameterAddress(target);
                } else {
                    if (args.has("send_index")) throw Arguments.invalid("send_index requires mixer_parameter send.");
                    DeviceChains.Entry destination = args.has("target_device_id")
                            ? chains.device(args.string("target_device_id")) : device;
                    if (destination == null || !(destination.api() instanceof NativeDevice nativeDevice)) {
                        throw Arguments.invalid("Choose a Bitwig-native target device.");
                    }
                    String parameterId = args.string("parameter_id");
                    var grid = destination.model() instanceof utt model && model.Qnz() != null
                            ? gridPatch(model, chains) : null;
                    if (args.has("target_module_id")) {
                        if (grid == null) throw Arguments.invalid("target_module_id requires a target device with Grid modules.");
                        address = grid.address(args.string("target_module_id"), parameterId);
                    } else {
                        target = nativeDevice.getDoubleParameter(parameterId);
                        if (target != null) {
                            address = parameterAddress(target);
                        } else {
                            // Polymer, Filter+ and Sweep keep panel controls such as Cutoff in Grid modules.
                            var match = grid == null ? null : grid.uniqueParameter(parameterId);
                            if (match == null) throw missing("continuous parameter", parameterId);
                            address = grid.address(grid.moduleId(match.getKey()), match.getValue().aH_());
                        }
                    }
                }
                yield edit(project, document, args, "Agent: Set Modulation Mapping", modulation.set(args, address));
            }
            case "modulation_delete" -> {
                args.only("project_id", "track_id", "device_id", "route_id");
                yield edit(project, document, args, "Agent: Delete Modulation Mapping", modulation.delete(args));
            }
            default -> throw new IllegalStateException(method);
        };
    }

    private Object automation(ApiProject project, CmH document, String method, Arguments args) {
        var channel = track(project, args).channel();
        if (!(channel instanceof ApiObject wrapper) || !(wrapper.getTarget() instanceof sJU model)
                || model.cHZ() == null) {
            throw Arguments.invalid("Choose a track with automation lanes.");
        }
        var automation = new NativeAutomation(model.cHZ(), sceneCount(document), this::id);
        if (method.equals("automation_list")) {
            args.only("project_id", "track_id");
            return fields("track_id", args.string("track_id"), "lanes", automation.list());
        }
        if (method.equals("automation_create_relative_route")) {
            args.only("project_id", "track_id", "mixer_parameter", "send_index", "device_id", "module_id",
                    "parameter_id", "kind", "mode");
            PES address = automationAddress(project, channel.mixer(), args);
            Object host = args.has("mixer_parameter") ? model.eNb() : address.neH().BBg(sgH.class);
            var grid = host instanceof sgH device ? device.LdK() : null;
            var change = automation.createRelativeRoute(address, grid, args);
            return edit(project, document, args, "Agent: Create Relative Automation Routing", change);
        }

        boolean set = method.equals("automation_set_point") || method.equals("automation_replace_points")
                || method.equals("automation_clip_create");
        boolean read = method.equals("automation_get_points");
        switch (method) {
            case "automation_get_points" -> args.only("project_id", "track_id", "lane_id", "automation_clip_id",
                    "clip_id", "scene_index", "mode", "offset", "limit");
            case "automation_set_point" -> args.only("project_id", "track_id", "lane_id", "automation_clip_id",
                    "clip_id", "scene_index", "mixer_parameter", "send_index", "device_id", "module_id", "parameter_id",
                    "kind", "mode", "beat", "value", "relative_value", "interpolation", "curve");
            case "automation_replace_points" -> args.only("project_id", "track_id", "lane_id", "automation_clip_id",
                    "clip_id", "scene_index", "mixer_parameter", "send_index", "device_id", "module_id", "parameter_id",
                    "kind", "mode", "points");
            case "automation_clip_create" -> args.only("project_id", "track_id", "lane_id", "mixer_parameter", "send_index",
                    "device_id", "module_id", "parameter_id", "kind", "start_beat", "length_beats", "points");
            case "automation_clip_delete" -> {
                args.only("project_id", "track_id", "lane_id", "automation_clip_id");
                args.string("automation_clip_id");
            }
            case "automation_move_point" -> args.only("project_id", "track_id", "lane_id", "automation_clip_id",
                    "clip_id", "scene_index", "mode", "point_id", "beat");
            case "automation_delete_point" -> args.only("project_id", "track_id", "lane_id", "automation_clip_id",
                    "clip_id", "scene_index", "mode", "point_id");
            default -> throw new IllegalStateException(method);
        }
        Pb clip = null;
        Integer scene = null;
        if (args.has("clip_id")) {
            if (args.has("automation_clip_id")) throw Arguments.invalid("Choose clip_id or automation_clip_id.");
            if (!(channel instanceof Track track)) throw Arguments.invalid("This track has no audio or note clips.");
            clip = ArrangerEdits.clip(findClip(track, document, args));
            if (args.has("scene_index")) scene = args.integer("scene_index", 0, sceneCount(document) - 1);
        } else if (args.has("scene_index")) {
            throw Arguments.invalid("scene_index requires clip_id.");
        }

        PES parameterAddress = null;
        if (set) {
            boolean mixerTarget = args.has("mixer_parameter");
            boolean deviceTarget = args.has("device_id") || args.has("parameter_id") || args.has("kind");
            if ((args.has("lane_id") ? 1 : 0) + (mixerTarget ? 1 : 0) + (deviceTarget ? 1 : 0) != 1) {
                throw Arguments.invalid("Choose lane_id, mixer_parameter or a device parameter.");
            }
            if (args.has("send_index") && !"send".equals(args.string("mixer_parameter", ""))) {
                throw Arguments.invalid("send_index requires mixer_parameter send.");
            }
            if (mixerTarget || deviceTarget) parameterAddress = automationAddress(project, channel.mixer(), args);
        }
        var target = automation.target(args, parameterAddress, clip, scene, set);
        if (read) return automation.read(target, args);

        var change = switch (method) {
            case "automation_set_point" -> automation.set(target, args);
            case "automation_replace_points" -> automation.replacePoints(target, args);
            case "automation_clip_create" -> {
                double start = aoP.beI(args.number("start_beat", 0, MAX_BEAT));
                double length = aoP.beI(args.number("length_beats", MIN_LENGTH, MAX_BEAT));
                if (start + length > MAX_BEAT) throw Arguments.invalid("The automation clip exceeds the Arranger range.");
                yield automation.createArrangerClip(target, start, length, args);
            }
            case "automation_clip_delete" -> {
                if (target.clip() != null && target.clip().event().qVz() != null) {
                    throw Arguments.invalid("Choose a standalone Arranger automation clip.");
                }
                yield automation.deleteArrangerClip(target);
            }
            case "automation_move_point" -> automation.move(target, args);
            case "automation_delete_point" -> automation.delete(target, args);
            default -> throw new IllegalStateException(method);
        };
        String title = switch (method) {
            case "automation_set_point" -> "Agent: Set Automation Point";
            case "automation_move_point" -> "Agent: Move Automation Point";
            case "automation_replace_points" -> "Agent: Replace Automation Points";
            case "automation_clip_create" -> "Agent: Add Automation Clip";
            case "automation_clip_delete" -> "Agent: Delete Automation Clip";
            default -> "Agent: Delete Automation Point";
        };
        boolean bulk = Set.of("automation_replace_points", "automation_clip_create", "automation_clip_delete").contains(method);
        return transaction(project, document, args, title, bulk, change);
    }

    private Object tempoFromAudio(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_id", "track_ids", "clip_id", "clips", "start_beat", "end_beat");
        if (args.has("clips")) return tempoFromSelectedClips(project, document, args);
        if (args.has("track_ids")) return tempoAcrossTracks(project, document, args);
        boolean byClip = args.has("clip_id");
        if (byClip ? args.has("start_beat") || args.has("end_beat") : !args.has("start_beat") || !args.has("end_beat")) {
            throw Arguments.invalid("Provide either clip_id or both start_beat and end_beat.");
        }
        Track track = tempoTrack(project, args.string("track_id"));
        double start;
        double end;
        List<AudioClip> clips;
        if (byClip) {
            var source = tempoClip(track, document, args);
            start = source.start();
            end = source.end();
            clips = List.of(source.clip());
        } else {
            start = ArrangementSection.beat(args, "start_beat");
            end = ArrangementSection.beat(args, "end_beat");
            ArrangementSection.checkLength(start, end);
            clips = new ArrangementAudioTempo(document, start, end).clips(track);
        }
        return transaction(project, document, args, "Agent: Apply Tempo Curve to Arranger", true, () -> {
            var contributing = new ArrangementAudioTempo(document, start, end).apply(track, clips);
            var result = fields("project_id", projectId, "track_id", args.string("track_id"),
                    "start_beat", start, "end_beat", end);
            if (byClip) result.put("clip_id", id(contributing.getFirst()));
            else result.put("clip_ids", contributing.stream().map(this::id).toList());
            return result;
        });
    }

    private Object tempoAcrossTracks(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "track_ids", "start_beat", "end_beat");
        double start = ArrangementSection.beat(args, "start_beat");
        double end = ArrangementSection.beat(args, "end_beat");
        ArrangementSection.checkLength(start, end);
        var trackIds = new LinkedHashSet<String>();
        var tracks = new ArrayList<Track>();
        for (var item : args.array("track_ids", 256)) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                throw Arguments.invalid("Each item in track_ids must be a track ID.");
            }
            String id = item.getAsString();
            if (!trackIds.add(id)) throw Arguments.invalid("Track IDs must be unique.");
            tracks.add(tempoTrack(project, id));
        }
        if (tracks.isEmpty()) throw Arguments.invalid("Choose at least one track in track_ids.");
        return transaction(project, document, args, "Agent: Apply Tempo Curve to Arranger", true, () -> {
            var contributing = new ArrangementAudioTempo(document, start, end).apply(tracks);
            return fields("project_id", projectId, "track_ids", List.copyOf(trackIds), "start_beat", start,
                    "end_beat", end, "clip_ids", contributing.stream().map(this::id).toList());
        });
    }

    private Object tempoFromSelectedClips(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "clips");
        var sources = tempoClipSelection(project, document, args);
        return transaction(project, document, args, "Agent: Apply Tempo Curve to Arranger", true,
                () -> applySelectedTempo(document, sources, false));
    }

    private CompletableFuture<Object> detectTempoFromAudio(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "clips", "min_bpm", "max_bpm");
        args.string("project_id");
        double minBpm = args.has("min_bpm") ? args.number("min_bpm", 20, 666) : 80;
        double maxBpm = args.has("max_bpm") ? args.number("max_bpm", 20, 666) : 160;
        if (maxBpm <= minBpm) throw Arguments.invalid("max_bpm must be greater than min_bpm.");
        var sources = tempoClipSelection(project, document, args);
        var originalUndoStep = document.Wtv().Hqm().wGt();
        return NativeTempoDetection.analyze(document, sources, minBpm, maxBpm, this::id)
                .thenApplyAsync(detected -> {
                    var tab = activeTab();
                    if (tab == null || tab.Anf() != document) {
                        throw new RequestError("project_changed", "The active project changed during tempo detection.");
                    }
                    return detected;
                }, drf.EO()::asyncExec)
                .thenApplyAsync(detected -> {
                    if (document.Wtv().Hqm().wGt() != originalUndoStep) {
                        throw new RequestError("project_changed", "The project was edited during tempo detection.");
                    }
                    var live = new ApiProject(document);
                    try {
                        var selected = tempoClipSelection(live, document, args);
                        return transaction(live, document, args, "Agent: Detect Audio Tempo to Arranger", true, () -> {
                            var applied = detected.stream().map(NativeTempoDetection.Detected::apply).toList();
                            var result = applySelectedTempo(document, selected, true);
                            result.put("detected_events", applied);
                            return result;
                        });
                    } finally {
                        live.dispose();
                    }
                }, document.waj()::asyncExec);
    }

    private List<ArrangementAudioTempo.ClipSource> tempoClipSelection(ApiProject project, CmH document, Arguments args) {
        var sources = new ArrayList<ArrangementAudioTempo.ClipSource>();
        var selectedIds = new HashSet<String>();
        for (var item : args.array("clips", 256)) {
            if (!item.isJsonObject()) throw Arguments.invalid("Each item in clips must contain track_id and clip_id.");
            var locator = new Arguments(item.getAsJsonObject());
            locator.only("track_id", "clip_id");
            var source = tempoClip(tempoTrack(project, locator.string("track_id")), document, locator);
            if (!selectedIds.add(source.id())) throw Arguments.invalid("Clip IDs must be unique.");
            sources.add(source);
        }
        if (sources.isEmpty()) throw Arguments.invalid("Choose at least one clip in clips.");
        return sources;
    }

    private Map<String, Object> applySelectedTempo(CmH document, List<ArrangementAudioTempo.ClipSource> sources, boolean fitRamps) {
        double start = sources.stream().mapToDouble(ArrangementAudioTempo.ClipSource::start).min().orElseThrow();
        double end = sources.stream().mapToDouble(ArrangementAudioTempo.ClipSource::end).max().orElseThrow();
        var contributing = new ArrangementAudioTempo(document, start, end).applyClips(sources, fitRamps);
        return fields("project_id", projectId, "start_beat", start, "end_beat", end,
                "selected_clip_ids", sources.stream().map(ArrangementAudioTempo.ClipSource::id).toList(),
                "clip_ids", contributing.stream().map(this::id).toList());
    }

    private Track tempoTrack(ApiProject project, String trackId) {
        if (findTrack(project, trackId).channel() instanceof Track track) return track;
        throw Arguments.invalid("Choose an Arranger track that holds audio clips.");
    }

    private ArrangementAudioTempo.ClipSource tempoClip(Track track, CmH document, Arguments locator) {
        Clip selected = findClip(track, document, locator);
        if (!(selected instanceof AudioClip clip)) throw Arguments.invalid("Choose an Arranger audio clip.");
        var model = ArrangerEdits.clip(clip);
        double start = model.ie();
        double end = model.oiY();
        if (!(start >= 0 && end > start && end <= MAX_BEAT)) {
            throw Arguments.invalid("The audio clip must have a positive length within the Arranger range.");
        }
        return new ArrangementAudioTempo.ClipSource(track, clip, id(clip), start, end);
    }

    private Object arrangementTempo(ApiProject project, CmH document, String method, Arguments args) {
        var transport = document.jPe();
        var tempo = project.getTransport().getTempo();
        PES address = parameterAddress(tempo);
        if (!(address.LYs() instanceof aG bpmRange)) {
            throw new RequestError("tempo_unavailable", "Bitwig did not provide a tempo automation range.");
        }
        var automation = new NativeAutomation(transport.cHZ(), sceneCount(document), this::id, bpmRange);
        if (method.equals("arrangement_tempo_list")) {
            args.only("project_id", "at_beat", "automation_clip_id", "offset", "limit");
            var target = automation.target(args, address, null, null, false);
            var result = automation.read(target, args);
            double base = tempo.getValue(Unit.BPM);
            result.put("base_bpm", base);
            var lane = target.lane();
            result.put("automation_clips", automation.listClips(lane));
            if (args.has("at_beat")) {
                double beat = aoP.beI(args.number("at_beat", 0, MAX_BEAT));
                double effective = lane == null || !lane.tWW().SQL() ? base : bpmRange.Gef(lane.beI(beat, true));
                result.put("effective", fields("beat", beat, "bpm", effective, "seconds", transport.BBg(beat)));
            }
            return result;
        }

        String action = args.string("action");
        switch (action) {
            case "set" -> {
                args.only("project_id", "action", "automation_clip_id", "beat", "bpm", "interpolation", "curve");
                if (args.has("curve") && args.number("curve", -1, 1) != 0) {
                    throw Arguments.invalid("Tempo playback supports Hold and straight Linear ramps. curve must be zero.");
                }
            }
            case "move" -> args.only("project_id", "action", "automation_clip_id", "point_id", "beat");
            case "delete" -> args.only("project_id", "action", "automation_clip_id", "point_id");
            case "create_clip" -> args.only("project_id", "action", "start_beat", "length_beats");
            case "delete_clip" -> args.only("project_id", "action", "automation_clip_id");
            default -> throw Arguments.invalid("action must be set, move, delete, create_clip or delete_clip.");
        }
        var target = automation.target(args, address, null, null, action.equals("set"));
        var change = switch (action) {
            case "set" -> automation.set(target, args);
            case "move" -> automation.move(target, args);
            case "delete" -> automation.delete(target, args);
            case "create_clip" -> {
                double start = aoP.beI(args.number("start_beat", 0, MAX_BEAT));
                double length = aoP.beI(args.number("length_beats", MIN_LENGTH, MAX_BEAT));
                if (start + length > MAX_BEAT) throw Arguments.invalid("The tempo clip exceeds the Arranger range.");
                yield automation.createArrangerClip(target, start, length);
            }
            default -> automation.deleteArrangerClip(target);
        };
        String label = switch (action) {
            case "set" -> "Agent: Set Tempo Point";
            case "move" -> "Agent: Move Tempo Point";
            case "delete" -> "Agent: Delete Tempo Point";
            case "create_clip" -> "Agent: Add Tempo Clip";
            default -> "Agent: Delete Tempo Clip";
        };
        return transaction(project, document, args, label, true, change);
    }

    private PES automationAddress(ApiProject project, Mixer mixer, Arguments args) {
        boolean mixerTarget = args.has("mixer_parameter");
        boolean deviceTarget = args.has("device_id") || args.has("parameter_id") || args.has("kind");
        if (mixerTarget == deviceTarget) throw Arguments.invalid("Choose a mixer parameter or a device parameter.");
        if (args.has("send_index") && !"send".equals(args.string("mixer_parameter", ""))) {
            throw Arguments.invalid("send_index requires mixer_parameter send.");
        }
        return parameterAddress(mixerTarget ? mixerAutomation(mixer, args) : parameter(project, args).handle());
    }

    private static PES parameterAddress(Parameter handle) {
        if (!(handle instanceof ApiObject object) || !(object.getTarget() instanceof Ae2 atom)) {
            throw Arguments.invalid("The selected parameter has no native automation address.");
        }
        PES address = PES.beI(atom);
        if (address == null || address.LYs() == null) {
            throw Arguments.invalid("The selected parameter has no automation value range.");
        }
        return address;
    }

    private static Parameter mixerAutomation(Mixer mixer, Arguments args) {
        return switch (args.string("mixer_parameter")) {
            case "volume" -> mixer.getVolume();
            case "pan" -> mixer.getPan();
            case "mute" -> mixer.getMute();
            case "send" -> {
                int index = args.integer("send_index", 0, mixer.getSendCount() - 1);
                yield mixer.getSend(index).getAmount();
            }
            default -> throw Arguments.invalid("mixer_parameter must be volume, pan, mute or send.");
        };
    }

    private Device findDevice(ApiProject project, Arguments args) {
        return chains(project, args).device(args.string("device_id")).api();
    }

    private DeviceChains chains(ApiProject project, Arguments args) {
        return new DeviceChains(track(project, args).channel().deviceChain(), this::id);
    }

    private Object deviceChains(ApiProject project, CmH document, String method, Arguments args) {
        var chains = chains(project, args);
        if (method.equals("device_chain_list")) {
            args.only("project_id", "track_id");
            return fields("track_id", args.string("track_id"), "chain", chains.tree(this::deviceInfo));
        }
        if (method.equals("device_chain_add")) {
            args.only("project_id", "track_id", "device_id", "name");
            var parent = chains.device(args.string("device_id"));
            String name = args.has("name") ? title(args, "name") : null;
            return edit(project, document, args, "Agent: Add Device Layer",
                    () -> chains.addLayer(parent, name, this::deviceInfo));
        }
        args.only("project_id", "track_id", "device_id", "destination_chain_id", "index");
        args.string("project_id");
        var source = chains.device(args.string("device_id"));
        var destination = args.has("destination_chain_id") ? chains.chain(args, "destination_chain_id") : source.chain();
        int maximum = destination.api().getDevices().size() - (destination.model() == source.chain().model() ? 1 : 0);
        return chains.move(document, source, destination, args.integer("index", 0, maximum));
    }

    private record DeviceParameter(String id, String kind, Unit unit, Parameter handle) {
        void setNormalized(double value) {
            var atom = (xdh) ((ApiObject) handle).getTarget();
            handle.setValue(atom.XdI().Gef(value));
        }

        Object read() {
            boolean normalized = kind.equals("double") && unit == null;
            Object value = normalized && ((ApiObject) handle).getTarget() instanceof xdh atom
                    ? finite(atom.XdI().beI(atom.GwM()))
                    : handle instanceof ApiPluginDeviceParameterAtom atom ? finite(atom.getValue())
                    : unit == null ? handle.getValue() : finite(((DoubleParameter) handle).getValue(unit));
            if (value instanceof Enum<?> enumeration) value = lower(enumeration);
            var result = fields("parameter_id", id, "name", handle.getName(), "kind", kind,
                    "unit", normalized ? "normalized" : lower(unit), "value", value);
            Object target = handle instanceof ApiObject wrapper ? wrapper.getTarget() : null;
            switch (target) {
                case xdh atom -> NativeValues.addContinuous(result, atom);
                case lpr atom -> {
                    NativeValues.addChoices(result, atom);
                    result.put("value", value); // keep the API's value next to the native index
                    var choices = (List<?>) result.get("choices");
                    int index = atom.pKg().Gef(atom.byf());
                    result.put("index", index < 0 ? null : index);
                    if (index >= 0 && index < choices.size()) result.put("display", choices.get(index));
                }
                case cbF atom -> result.put("display", atom.dvk() ? "On" : "Off");
                case null, default -> { }
            }
            return result;
        }
    }

    private static Mv hostedPlugin(Device device) {
        return device instanceof ApiObject wrapper && wrapper.getTarget() instanceof Mv plugin
                && NativePlugins.format(plugin.egT()) != null ? plugin : null;
    }

    private static UUID nativeUuid(Device device) {
        return device instanceof ApiObject wrapper && wrapper.getTarget() instanceof utt model ? model.beI() : null;
    }

    /** The user's device name, or the name of its native type or plug-in. */
    static String deviceName(Device device) {
        String name = device.getDisplayName();
        if (name != null && !name.isBlank()) return name;
        UUID uuid = nativeUuid(device);
        odK type = uuid == null ? null : SJF.Gef(uuid);
        if (type != null) name = type.Gef();
        if (name != null && !name.isBlank()) return name;
        var plugin = hostedPlugin(device);
        var processor = plugin == null ? null : plugin.dcC();
        return processor == null ? name : processor.qzt();
    }

    private Map<String, Object> deviceInfo(Device device) {
        UUID uuid = nativeUuid(device);
        var info = fields("id", id(device), "name", deviceName(device), "native", device instanceof NativeDevice,
                "device_uuid", uuid == null ? null : uuid.toString(), "active", device.getActive(),
                "enabled", device.getEnabled().getValue());
        var plugin = hostedPlugin(device);
        if (plugin != null) {
            var type = plugin.egT();
            var processor = plugin.dcC();
            info.put("format", NativePlugins.format(type));
            info.put("plugin_id", NativePlugins.pluginId(type));
            info.put("load_state", NativePlugins.loadState(processor));
        }
        return info;
    }

    private Object addCue(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "name", "beat", "color", "comment");
        String name = title(args, "name");
        double beat = args.number("beat", 0, MAX_BEAT);
        Color color = optionalColor(args);
        String comment = args.string("comment", "");
        return edit(project, document, args, "Agent: Add Cue Marker", () -> {
            var marker = project.getFactory().createCueMarker(beat);
            marker.setTitle(name);
            if (color != null) marker.setColor(color);
            project.getCueMarkers().addEvent(marker);
            if (!comment.isEmpty()) cueModel(marker).Anf(comment);
            return cueInfo(marker);
        });
    }

    private Map<String, Object> cueInfo(CueMarker cue) {
        return fields("id", id(cue), "name", cue.getTitle(), "beat", cue.getTime(), "color", hex(cue.getColor()),
                "comment", cueModel(cue).nhI());
    }

    private static Jvy cueModel(CueMarker cue) {
        return (Jvy) ((ApiObject) cue).getTarget();
    }

    private Object editCue(ApiProject project, CmH document, String method, Arguments args) {
        boolean delete = method.equals("cue_delete");
        if (delete) args.only("project_id", "cue_id");
        else args.only("project_id", "cue_id", "name", "beat", "color", "comment");
        CueMarker cue = findCue(project, args.string("cue_id"));
        if (delete) {
            var info = cueInfo(cue);
            return edit(project, document, args, "Agent: Delete Cue Marker", () -> {
                document.jPe().juy().Gef(cueModel(cue));
                return fields("deleted", info);
            });
        }
        String name = args.has("name") ? title(args, "name") : null;
        Double beat = args.has("beat") ? aoP.beI(args.number("beat", 0, MAX_BEAT)) : null;
        Color color = optionalColor(args);
        String comment = args.has("comment") ? args.string("comment") : null;
        if (name == null && beat == null && color == null && comment == null) {
            throw Arguments.invalid("Provide name, beat, color or comment.");
        }
        return transaction(project, document, args, "Agent: Update Cue Marker", true, () -> {
            if (name != null) cue.setTitle(name);
            if (color != null) cue.setColor(color);
            var marker = cueModel(cue);
            if (comment != null) marker.Anf(comment);
            if (beat != null && marker.ie() != beat) {
                var timeline = document.jPe().juy();
                timeline.Gef(marker);
                marker.scr(beat);
                timeline.MgQ(marker);
                if (!timeline.beI().contains(marker)) {
                    throw new RequestError("cue_update_unconfirmed", "Bitwig did not move the cue marker.");
                }
            }
            return cueInfo(cue);
        });
    }

    private CueMarker findCue(ApiProject project, String wanted) {
        for (Object event : project.getCueMarkers().getEvents()) {
            if (event instanceof CueMarker cue && id(cue).equals(wanted)) return cue;
        }
        throw missing("cue", wanted);
    }

    private Object cueTransport(ApiProject project, CmH document, Arguments args) {
        args.only("project_id", "cue_id", "direction", "action");
        args.string("project_id");
        if (args.has("cue_id") == args.has("direction")) throw Arguments.invalid("Choose cue_id or direction.");
        boolean launch = switch (args.string("action")) {
            case "launch" -> true;
            case "jump" -> false;
            default -> throw Arguments.invalid("action must be jump or launch.");
        };
        Jvy marker;
        if (args.has("cue_id")) {
            marker = cueModel(findCue(project, args.string("cue_id")));
        } else {
            var transport = document.jPe();
            var markers = new ArrayList<Jvy>();
            for (Object item : transport.juy().beI()) if (item instanceof Jvy cue) markers.add(cue);
            // Projects saved by earlier bridge builds can contain cues in insertion order.
            markers.sort(Comparator.comparingDouble(Jvy::ie));
            marker = (Jvy) switch (args.string("direction")) {
                case "next" -> er.ymo(markers, transport.np2());
                case "previous" -> er.byf(markers, transport.np2());
                default -> throw Arguments.invalid("direction must be next or previous.");
            };
            if (marker == null) throw new RequestError("no_adjacent_cue", "There is no cue marker in that direction.");
        }
        double beat = Math.max(0, marker.ie());
        var state = NativeTransport.cue(document, projectId, beat, launch);
        return fields("project_id", projectId, "cue_id", id(marker), "target_beat", beat, "action_requested",
                launch ? "launch" : "jump", "transport", state);
    }

    private Object edit(ApiProject project, CmH document, Arguments args, String title, Supplier<Object> change) {
        return transaction(project, document, args, title, false, change);
    }

    private Object transaction(ApiProject project, CmH document, Arguments args, String title,
                               boolean rollbackOnFailure, Supplier<Object> change) {
        args.string("project_id"); // Require an ID previously read from the active tab.
        if (batching) return change.get();
        var history = rollbackOnFailure ? document.Wtv().Hqm() : null;
        if (history != null && history.Gef()) {
            throw new RequestError("bitwig_busy", "Finish the current Bitwig edit before starting this transaction.");
        }
        var undo = new dEy();
        if (!undo.beI(document, title)) throw new RequestError("bitwig_busy", "Bitwig could not start an Undo transaction.");
        Object[] result = new Object[1];
        try {
            var pending = history == null ? null : new PendingUndo(document.Wtv());
            project.runAsOneModification(() -> {
                try {
                    result[0] = change.get();
                } catch (RuntimeException | LinkageError | AssertionError failure) {
                    if (pending != null) pending.cancel();
                    throw failure;
                }
            });
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        } finally {
            undo.Gef();
        }
        return result[0];
    }

    private String id(Object wrapper) {
        Object nativeObject = wrapper instanceof ApiObject object ? object.getTarget() : wrapper;
        return ids.computeIfAbsent(nativeObject, ignored -> projectId + "/" + ++nextId);
    }

    private static int sceneCount(CmH document) {
        return document.svk().ce_(); // root track group and its current scene count
    }

    private static boolean launcher(Arguments args) {
        return switch (args.string("view", "arranger")) {
            case "arranger" -> false;
            case "launcher" -> true;
            default -> throw Arguments.invalid("view must be arranger or launcher.");
        };
    }

    private static String title(Arguments args, String key) {
        String value = args.string(key);
        if (value.isBlank() || value.length() > 256) throw Arguments.invalid(key + " must contain 1 to 256 characters.");
        return value;
    }

    private static Color optionalColor(Arguments args) {
        if (!args.has("color")) return null;
        String hex = args.string("color");
        if (!hex.matches("#[0-9a-fA-F]{6}")) throw Arguments.invalid("color must have the form #RRGGBB.");
        return Color.fromRGB255(Integer.parseInt(hex.substring(1, 3), 16), Integer.parseInt(hex.substring(3, 5), 16),
                Integer.parseInt(hex.substring(5, 7), 16));
    }

    private static String hex(Color color) { return color == null ? null : color.toHex(); }
    private static String lower(Enum<?> value) { return value == null ? null : value.name().toLowerCase(Locale.ROOT); }
    private static Double finite(double value) { return Double.isFinite(value) ? value : null; }

    private static Unit unit(String name) {
        return Arrays.stream(Unit.values()).filter(unit -> lower(unit).equals(name)).findFirst()
                .orElseThrow(() -> Arguments.invalid("Unknown unit: " + name));
    }

    static RequestError missing(String kind, String id) {
        return new RequestError(kind + "_not_found", "No " + kind + " matches " + id + " in the specified context.");
    }

    static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
}
