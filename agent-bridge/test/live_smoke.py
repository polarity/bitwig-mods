"""Exercise the installed CLI and MCP bridge against a fresh Bitwig project tab."""

import argparse
import json
import math
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import threading
import time
from uuid import uuid4
import wave
from zipfile import ZipFile


def make_audio(path, seconds=1, frequency=440, peak=2500):
    with wave.open(str(path), "wb") as output:
        output.setparams((1, 2, 48_000, 0, "NONE", "not compressed"))
        output.writeframes(struct.pack("<48000h", *(
            round(peak * math.sin(2 * math.pi * frequency * index / 48_000)) for index in range(48_000)
        )) * seconds)


def test_mcp(command, project_id):
    def message(method, request_id=None, **params):
        request = {"jsonrpc": "2.0", "method": method, "params": params}
        if request_id is not None:
            request["id"] = request_id
        return json.dumps(request)

    lines = [
        message("initialize", 1, protocolVersion="2025-11-25", capabilities={},
                clientInfo={"name": "bridge-smoke", "version": "1"}),
        message("notifications/initialized"),
        message("tools/list", 2),
        message("tools/call", 3, name="project_get"),
        message("tools/call", 4, name="cue_add", arguments={
            "project_id": project_id, "name": "MCP Cue", "beat": 8,
        }),
        message("tools/call", 5, name="ui_status"),
        message("tools/call", 6, name="project_get"),
    ]
    result = subprocess.run([*command, "mcp"], input="\n".join(lines) + "\n",
                            encoding="utf-8", capture_output=True, check=True, timeout=20)
    init, tools, state, marker, ui, repeated = [json.loads(line)["result"] for line in result.stdout.splitlines()]
    assert init["protocolVersion"] == "2025-11-25"
    profile_path = Path(command[1]).with_name("production-profile.md")
    profile = profile_path.read_text(encoding="utf-8-sig").strip() if profile_path.is_file() else ""
    wiki_path = Path.home() / "Documents/Bitwig Studio/Agent Bridge/Production Wiki/README.md"
    wiki = wiki_path.read_text(encoding="utf-8-sig").strip() if wiki_path.is_file() else ""
    guidance = [item["text"] for item in state["content"][1:]]
    assert len(guidance) == bool(profile) + bool(wiki)
    if profile:
        assert guidance[0] == profile and profile in init["instructions"]
    if wiki:
        assert guidance[-1].endswith(wiki) and wiki in init["instructions"]
    if profile or wiki:
        new_project = next(tool for tool in tools["tools"] if tool["name"] == "project_new")
        assert "attached production guidance" in new_project["description"]
    assert len(repeated["content"]) == 1
    assert json.loads(state["content"][0]["text"]) == state["structuredContent"]
    assert {"project_get", "project_scale_catalog", "clip_edit_notes", "track_duplicate", "clip_move", "clip_trim", "clip_split",
            "clip_bounce", "clip_bounce_in_place", "clip_consolidate", "clip_slice_in_place", "clip_slice_to_instrument",
            "clip_slice_to_sliced_sampler",
            "clip_event_repeats_get", "clip_edit_event_repeats",
            "clip_event_operators_get", "clip_edit_event_operators",
            "device_load_preset", "automation_list", "automation_get_points", "automation_set_point",
            "automation_move_point", "automation_delete_point",
            "automation_create_relative_route", "device_chain_list", "device_chain_add", "device_move",
            "modulator_catalog", "modulator_list", "modulator_add", "modulation_set",
            "modulation_delete", "clip_duplicate", "clip_delete", "scene_list", "scene_move",
            "scene_launch", "preset_search", "sample_search", "project_save", "project_collect_and_save",
            "project_export_audio", "project_export_status", "track_move", "track_group", "track_delete",
            "track_routing_get", "track_routing_set", "transport_get", "transport_play", "transport_stop",
            "transport_seek", "transport_set_loop", "audio_engine_status", "project_list_tabs",
            "project_select_tab", "arrangement_move_section", "arrangement_duplicate_section",
            "project_edit_batch", "project_history_get", "project_undo", "project_redo",
            "arrangement_insert_section", "arrangement_insert_time",
            "arrangement_remove_section", "arrangement_ripple_move_section",
            "arrangement_list_sections", "arrangement_reorder_sections", "grid_module_catalog",
            "grid_create", "grid_get", "grid_edit", "ui_status", "clip_audio_event_get",
            "clip_edit_audio_events", "clip_apply_fades", "clip_normalize_audio_events", "clip_comp_get", "clip_comp_edit",
            "transport_record", "track_recording_set", "recording_settings_get", "recording_settings_set",
            "launcher_slot_get", "launcher_slot_record", "launcher_slot_launch", "launcher_slot_set_stop_button",
            "scene_update", "scene_duplicate", "scene_delete", "cue_update", "cue_delete", "track_meters_get",
            "cue_transport", "arrangement_meter_list", "arrangement_meter_edit",
            "arrangement_tempo_list", "arrangement_tempo_edit", "arrangement_tempo_from_audio",
            "arrangement_tempo_detect_from_audio",
            "track_peak_hold_reset", "project_analyze_audio",
            "project_audio_analysis_status", "device_save_preset", "preset_get",
            "plugin_catalog", "device_add_plugin", "plugin_routing_get", "plugin_routing_edit",
            "native_sidechain_get", "native_sidechain_set", "device_slots_get", "device_slot_set"} <= {
                tool["name"] for tool in tools["tools"]}
    assert state["structuredContent"]["project_id"] == project_id
    assert marker["structuredContent"]["name"] == "MCP Cue"
    window_state = ui["structuredContent"]
    assert window_state["ui_snapshot"] == "fresh" and window_state["snapshot_at"], window_state
    assert any(window["kind"] == "project_window" for window in window_state["windows"]), window_state
    dialog = window_state["blocking_dialog"]
    assert isinstance(window_state["blocked_by_dialog"], bool) and window_state["blocked_by_dialog"] == (dialog is not None)
    if dialog is not None:
        assert dialog in window_state["windows"] and dialog["modal"], window_state
    print(f"MCP_OK tools={len(tools['tools'])}")


def test_automation(rpc, base, audio, keys, clip, launcher, scene, imported, device):
    def check_point(point, beat, value):
        assert point["beat"] == beat, point
        assert math.isclose(point["value"], value, abs_tol=1e-6), point

    assert rpc("automation_list", track_id=keys)["lanes"] == []
    rpc("automation_set_point", **base, track_id=keys, clip_id=clip["id"], mixer_parameter="pan",
        mode="additive", beat=0.25, relative_value=0.2, error="no matching relative automation routing")
    assert rpc("automation_list", track_id=keys)["lanes"] == []
    mix = {"track_id": keys, "mixer_parameter": "pan"}
    lane = rpc("automation_set_point", **base, **mix, beat=0, value=0.2, curve=0.4)
    first = lane["point"]
    locator = {"track_id": keys, "lane_id": lane["lane_id"]}
    second = rpc("automation_set_point", **base, **locator, beat=12, value=0.9)["point"]
    upsert = rpc("automation_set_point", **base, **locator, beat=0, value=0.3)["point"]
    assert upsert["id"] == first["id"] and math.isclose(upsert["curve"], 0.4, abs_tol=1e-6)
    rpc("automation_move_point", **base, **locator, point_id=first["id"], beat=12,
        error="already exists at that beat")
    moved = rpc("automation_move_point", **base, **locator, point_id=first["id"], beat=13.25)["point"]
    assert moved["id"] == first["id"] and moved["curve"] == upsert["curve"]
    check_point(moved, 13.25, 0.3)
    assert rpc("automation_get_points", **locator)["points"] == [second, moved]
    rpc("automation_delete_point", **base, **locator, point_id=second["id"])
    assert rpc("automation_get_points", **locator)["points"] == [moved]
    baseline = rpc("automation_set_point", **base, **locator, beat=0, value=0.5, interpolation="hold")["point"]

    shapes = [(clip["id"], {}, 0.4), (launcher["id"], {"scene_index": scene}, 0.6)]
    for source, slot, value in shapes:
        clip_args = {"clip_id": source, **slot}
        assert rpc("automation_get_points", **locator, **clip_args)["points"] == []
        added = rpc("automation_set_point", **base, **locator, **clip_args, beat=0.25, value=value)
        check_point(added["point"], 0.25, value)
        scope = {"automation_clip_id": added["automation_clip_id"]}
        assert rpc("automation_get_points", **locator, **scope)["points"] == [added["point"]]
        rpc("automation_delete_point", **base, **locator, **scope, point_id=moved["id"], error="No automation point matches")
        rpc("automation_move_point", **base, **locator, **scope, point_id=added["point"]["id"], beat=1.25)
        removed = rpc("automation_set_point", **base, **locator, **scope, beat=2, value=0.1)["point"]
        rpc("automation_delete_point", **base, **locator, **scope, point_id=removed["id"])
        points = rpc("automation_get_points", **locator, **clip_args)["points"]
        assert len(points) == 1
        check_point(points[0], 1.25, value)
    lane = next(lane for lane in rpc("automation_list", track_id=keys)["lanes"] if lane["id"] == locator["lane_id"])
    assert lane["track_point_count"] == 2
    assert {(item["view"], item["source_clip_id"]) for item in lane["automation_clips"]} == {
        ("arranger", clip["id"]), ("launcher", launcher["id"]),
    }
    assert rpc("automation_get_points", **locator, offset=1, limit=1)["points"] == [moved]
    assert rpc("automation_get_points", **locator)["points"] == [baseline, moved]

    parameter = rpc("automation_set_point", **base, track_id=keys, device_id=device,
                    parameter_id="OUTPUT", kind="double", beat=2, value=0.51)
    check_point(parameter["point"], 2, 0.51)
    level = rpc("automation_set_point", **base, track_id=audio, mixer_parameter="volume",
                clip_id=imported["id"], beat=0.5, value=0.7)
    check_point(level["point"], 0.5, 0.7)
    mute = rpc("automation_set_point", **base, track_id=audio, mixer_parameter="mute", beat=2, value=1)
    check_point(mute["point"], 2, 1)
    mute_args = {"track_id": audio, "lane_id": mute["lane_id"]}
    unmuted = rpc("automation_set_point", **base, **mute_args, beat=2, value=0)["point"]
    assert unmuted["id"] == mute["point"]["id"]
    check_point(unmuted, 2, 0)
    assert rpc("automation_get_points", **mute_args)["points"] == [unmuted]
    print("AUTOMATION_OK track, arranger and launcher", flush=True)


def check_restored_automation(rpc, tracks):
    keys = tracks["Keys"]
    lane = next(lane for lane in rpc("automation_list", track_id=keys)["lanes"]
                if len(lane["automation_clips"]) == 2)
    locator = {"track_id": keys, "lane_id": lane["id"]}
    baseline, moved = rpc("automation_get_points", **locator)["points"]
    assert baseline["beat"] == 0 and baseline["interpolation"] == "hold"
    assert moved["beat"] == 13.25 and math.isclose(moved["curve"], 0.4, abs_tol=1e-6)
    for item in lane["automation_clips"]:
        clip_points = rpc("automation_get_points", **locator, automation_clip_id=item["id"])["points"]
        assert len(clip_points) == 1 and clip_points[0]["beat"] == 1.25
        assert math.isclose(clip_points[0]["value"], {"arranger": 0.4, "launcher": 0.6}[item["view"]], abs_tol=1e-6)


def test_fresh_relative_routes(rpc, base):
    track = rpc("track_add", **base, name="Fresh Relative", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    clip = rpc("clip_add_notes", **owner, name="Relative Arranger", start_beat=4, length_beats=4, notes=[])
    scene = rpc("scene_add", **base, name="Relative")["scene_index"]
    launcher = rpc("clip_add_notes", **owner, name="Relative Launcher", scene_index=scene, length_beats=4, notes=[])
    route = "automation_create_relative_route"
    device = rpc("device_add_native", **owner, device_name="Polymer")["id"]
    assert rpc("automation_list", track_id=track)["lanes"] == []
    rpc(route, **owner, mixer_parameter="mute", mode="multiplicative", error="continuous Bitwig-native parameter")

    # Both setup orders are meaningful. Pan's centered range can make the absolute
    # Macro's routing depth equal to the additive depth, so their IDs must differ.
    for target, parameter, modes, source in (
        ({"mixer_parameter": "pan"}, "Pan", ("multiplicative", "additive"), {"clip_id": clip["id"]}),
        ({"device_id": device, "parameter_id": "OUTPUT", "kind": "double"}, "Output",
         ("additive", "multiplicative"), {"clip_id": launcher["id"], "scene_index": scene}),
    ):
        results = {}
        for mode in modes:
            setup = rpc(route, **owner, **target, mode=mode)
            assert setup["created"] and setup["mode"] == mode
            results[mode] = setup
            value = -0.2 if mode == "additive" else 0.65
            change = rpc("automation_set_point", **owner, **target, **source, mode=mode,
                         beat=1.5, relative_value=value)
            assert change["lane_id"] == setup["lane_id"] and change["mode"] == mode
            assert math.isclose(change["point"]["relative_value"], value, abs_tol=1e-7)
        add, mul = results["additive"], results["multiplicative"]
        assert len({add["lane_id"], mul["lane_id"], mul["base_lane_id"]}) == 3
        lanes = {lane["id"]: lane for lane in rpc("automation_list", track_id=track)["lanes"]}
        assert lanes[mul["base_lane_id"]]["mode"] == "absolute"
        for mode, setup in results.items():
            retry = rpc(route, **owner, **target, mode=mode)
            assert retry == dict(setup, created=False)
            lane = lanes[setup["lane_id"]]
            assert (lane["mode"], lane["parameter_name"]) == (mode, parameter)
            assert len(lane["automation_clips"]) == 1

    print("FRESH_RELATIVE_ROUTING_OK mixer and device, both setup orders", flush=True)


def test_device_chains(rpc, base, preset):
    track = rpc("track_add", **base, name="Nested Modulation", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    device = rpc("device_add_native", **owner, device_name="Instrument Layer")["id"]
    create_layer = {"device_id": device}
    voices = rpc("device_chain_add", **owner, **create_layer, name="Voices")
    spare = rpc("device_chain_add", **owner, **create_layer, name="Spare")
    assert voices["name"] == "Voices" and voices["owner_device_id"] == device
    rpc("device_move", **owner, **create_layer, destination_chain_id=voices["id"],
        index=0, error="own child chain")
    chain = dict(owner, chain_id=voices["id"])
    synth = rpc("device_add_native", **chain, device_name="Polymer")["id"]
    root = rpc("device_chain_list", **owner)["chain"]
    synth_device = root["devices"][0]["chains"][0]["devices"][0]
    fx = next(chain for chain in synth_device["chains"] if chain["name"] == "FX")
    assert not fx["devices"]
    rpc("device_add_native", **owner, chain_id=fx["id"], device_name="Tool")
    filter_id = rpc("device_add_native", **chain, device_name="Ladder")["id"]
    tool = rpc("device_add_native", **chain, device_name="Tool")["id"]
    filter_target = dict(owner, device_id=filter_id)
    params = rpc("device_parameters", **filter_target)["parameters"]
    cutoff = next(p["parameter_id"] for p in params if p["name"] == "Filter Frequency")
    rpc("device_parameter_set", **filter_target, parameter_id=cutoff, kind="double", value=0.56)
    types = rpc("modulator_catalog", query="LFO")["items"]
    lfo_type = next(item for item in types if item["name"] == "LFO")
    modulator = rpc("modulator_add", **filter_target, modulator_uuid=lfo_type["modulator_uuid"])
    output, = modulator["outputs"]
    mapping = dict(filter_target, modulator_id=modulator["id"], output_id=output["id"], parameter_id=cutoff)
    route = rpc("modulation_set", **mapping, depth=0.20)
    assert route["target_device_id"] == filter_id and route["target_parameter_id"] == cutoff
    edited = rpc("modulation_set", **mapping, depth=-0.15)
    assert edited["id"] == route["id"] and math.isclose(edited["depth"], -0.15, abs_tol=1e-7)
    rpc("modulation_delete", **filter_target, route_id=route["id"])
    listed, = rpc("modulator_list", **filter_target)["modulators"]
    assert listed["outputs"][0]["routes"] == []
    rpc("modulation_set", **mapping, depth=0.25)

    # A track-level modulator reaches a nested device without changing its chain or host.
    track_lfo = rpc("modulator_add", **owner, modulator_name="LFO")
    rpc("modulation_set", **owner, modulator_id=track_lfo["id"], target_device_id=filter_id,
        parameter_id=cutoff, depth=-0.1)

    rpc("device_move", **owner, device_id=tool, destination_chain_id=spare["id"], index=0)
    rpc("device_move", **filter_target, index=1)  # retry at the current position
    rpc("device_move", **owner, device_id=synth, index=1)  # forward move to the end
    assert rpc("device_move", **owner, device_id=synth, index=0)["device_id"] == synth
    rpc("device_move", **filter_target, index=0)
    if preset:
        loaded = rpc("device_load_preset", **owner, chain_id=spare["id"], path=str(preset.resolve()))["devices"]
        assert loaded
    check_device_chains(rpc, track, preset)
    print("DEVICE_CHAINS_OK layers, cross-chain move, nested preset and Ladder modulation", flush=True)


def test_preset_save(command, base, out, media_preset):
    def rpc(tool, **arguments):
        return mcp_call(command, tool, **arguments)

    track = rpc("track_add", **base, name="Preset Source", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    source = rpc("device_add_native", **owner, device_name="Instrument Layer")["id"]
    locator = dict(owner, device_id=source)
    voices = rpc("device_chain_add", **locator, name="Preset Voices")["id"]
    layer = dict(owner, chain_id=voices)
    synth = rpc("device_add_native", **layer, device_name="Polymer")["id"]
    synth_target = dict(owner, device_id=synth)
    rpc("device_parameter_set", **synth_target, parameter_id="OUTPUT", kind="double", value=0.42)
    ladder = rpc("device_add_native", **layer, device_name="Ladder")["id"]
    filter_target = dict(owner, device_id=ladder)
    cutoff = next(p["parameter_id"] for p in rpc("device_parameters", **filter_target)["parameters"]
                  if p["name"] == "Filter Frequency")
    rpc("device_parameter_set", **filter_target, parameter_id=cutoff, kind="double", value=0.56)
    lfo = rpc("modulator_add", **filter_target, modulator_name="LFO")
    rpc("modulation_set", **filter_target, modulator_id=lfo["id"], output_id=lfo["outputs"][0]["id"],
        parameter_id=cutoff, depth=0.25)
    original = rpc("device_chain_list", **owner)["chain"]

    path = out / "Captured Instrument.bwpreset"
    props = dict(creator="Agent Smoke", category="Synth",
                 tags="Bright Digital", description="Nested preset round-trip")
    rpc("device_save_preset", **locator, path="relative.bwpreset", error="absolute .bwpreset path")
    rpc("device_save_preset", **locator, path=str(out / ".bwpreset"), error="must contain 1 to 128")
    bad = out / "Invalid.bwpreset"
    bad.write_bytes(b"invalid preset data")
    rpc("preset_get", path=str(bad), error="could not read the preset")
    saved = rpc("device_save_preset", **locator, path=str(path), **props)
    assert saved["saved"] and saved["device_id"] == source and saved["size_bytes"] == path.stat().st_size, saved
    info = rpc("preset_get", path=str(path))
    assert all(info[key] == value for key, value in props.items()), info
    assert info["name"] == path.stem and info["device_type"] == "Instrument Layer" and info["media"] == [], info
    contents = path.read_bytes()
    rpc("device_save_preset", **locator, path=str(path), error="new .bwpreset filename")
    assert path.read_bytes() == contents
    assert rpc("device_chain_list", **owner)["chain"] == original
    found = rpc("preset_search", query=path.stem, roots=[str(out)])["items"]
    assert any(Path(entry["path"]) == path for entry in found), found

    destination = rpc("track_add", **base, name="Preset Reload", kind="instrument")["id"]
    restored = rpc("device_load_preset", **base, track_id=destination, path=str(path))["devices"]
    assert len(restored) == 1
    root = rpc("device_chain_list", **base, track_id=destination)["chain"]["devices"][0]
    voice = next(chain for chain in root["chains"] if chain["name"] == "Preset Voices")
    loaded_synth, loaded_filter = voice["devices"]
    assert loaded_synth["id"] != synth and loaded_filter["id"] != ladder
    synth_state = rpc("device_parameter_get", **base, track_id=destination, device_id=loaded_synth["id"],
                      parameter_id="OUTPUT", kind="double")
    filter_state = rpc("device_parameter_get", **base, track_id=destination, device_id=loaded_filter["id"],
                       parameter_id=cutoff, kind="double")
    assert math.isclose(synth_state["value"], 0.42, abs_tol=1e-6), synth_state
    assert math.isclose(filter_state["value"], 0.56, abs_tol=1e-6), filter_state
    modulators = rpc("modulator_list", **base, track_id=destination, device_id=loaded_filter["id"])["modulators"]
    route, = modulators[0]["outputs"][0]["routes"]
    assert route["target_device_id"] == loaded_filter["id"] and math.isclose(route["depth"], 0.25, abs_tol=1e-6)
    assert rpc("project_undo", **base, expected_label="Copy Instrument Layer Device")["undone"]
    assert rpc("device_chain_list", **base, track_id=destination)["chain"]["devices"] == []
    assert path.read_bytes() == contents
    assert not list(out.glob(".agent-preset-*"))
    print("PRESET_SAVE_OK device state, metadata, file collision, nested reload, modulation and Undo")

    if media_preset:
        media_preset = media_preset.resolve()
        media_track = rpc("track_add", **base, name="Embedded Grid Source", kind="instrument")["id"]
        fixture = rpc("preset_get", path=str(media_preset))
        assert fixture["device_type"] == "Poly Grid" and fixture["media"], fixture
        media_grid, = rpc("device_load_preset", **base, track_id=media_track, path=str(media_preset))["devices"]
        grid_locator = dict(base, track_id=media_track, device_id=media_grid["id"])
        initial_grid = grid_signature(rpc("grid_get", **grid_locator))
        media_path = out / "Embedded Grid Copy.bwpreset"
        copied = rpc("device_save_preset", **grid_locator, path=str(media_path), embed_external=True)
        assert copied["media"] == fixture["media"] and copied["creator"] == fixture["creator"], copied
        with ZipFile(media_preset) as original_zip, ZipFile(media_path) as copied_zip:
            for ref in fixture["media"]:
                entry = ref["embedded_entry"]
                assert entry and copied_zip.read(entry) == original_zip.read(entry)
        reloaded, = rpc("device_load_preset", **base, track_id=destination, path=str(media_path))["devices"]
        graph = rpc("grid_get", **base, track_id=destination, device_id=reloaded["id"])
        assert grid_signature(graph) == initial_grid
        print("PRESET_MEDIA_OK native Grid preset round-trip and byte-identical embedded media")


def grid_signature(patch):
    # Bitwig may recreate modules and modulation outputs during Undo or reopening.
    modules = []
    lookup = {}
    for module in patch["modules"]:
        lookup[module["id"]] = (module["x"], module["y"])
        details = {key: value for key, value in module.items() if key != "id"}
        if "modulation_outputs" in details:
            details["modulation_outputs"] = [output["key"] for output in details["modulation_outputs"]]
        modules.append(details)
    cables = {(lookup[cable["from"]["module_id"]], cable["from"]["port_id"],
               lookup[cable["to"]["module_id"]], cable["to"]["port_id"]) for cable in patch["cables"]}
    return sorted(modules, key=lambda item: (item["x"], item["y"])), cables


def loaded_plugin_parameter(rpc, owner, device, name):
    deadline = time.monotonic() + 12
    locator = dict(owner, device_id=device["id"])
    while True:
        state = rpc("device_parameters", **locator)
        if state["load_state"] == "loaded":
            parameter, = (p for p in state["parameters"] if p["name"] == name)
            return parameter
        if state["load_state"] in {"plugin_missing", "could_not_load_plugin", "crashed"} or time.monotonic() >= deadline:
            raise AssertionError((device, state["load_state"], rpc("ui_status")))
        time.sleep(0.2)


def activate_test_engine(rpc, base):
    tab_id = rpc("project_list_tabs", **base)["active_tab_id"]
    result = rpc("project_select_tab", **base, tab_id=tab_id, activate_engine=True)
    assert result["engine_state"] == "connected" and not result["changed"], result


def test_plugins(rpc, base, out, plugin_name, parameter_name):
    activate_test_engine(rpc, base)
    fixtures = {}
    first = rpc("plugin_catalog", query=plugin_name, limit=1)
    second = rpc("plugin_catalog", query=plugin_name, limit=1, offset=1)
    assert first["total"] == second["total"] >= 2 and first["items"] != second["items"]
    for format, value in (("vst3", 0.37), ("clap", 0.62)):
        track_name = f"Plugin Test {format}"
        track = rpc("track_add", **base, kind="audio", name=track_name)
        owner = dict(base, track_id=track["id"])
        target = dict(owner)
        if format == "clap":
            layer = rpc("device_add_native", **owner, device_name="FX Layer")
            chain = rpc("device_chain_add", **owner, device_id=layer["id"], name="Plug-in Layer")
            target["chain_id"] = chain["id"]
        tool = rpc("device_add_native", **target, device_name="Tool")

        def devices():
            tree = rpc("device_chain_list", **owner)["chain"]
            if format == "clap":
                tree = next(item for item in tree["devices"][0]["chains"] if item["id"] == target["chain_id"])
            return tree["devices"]

        items = rpc("plugin_catalog", format=format, query=plugin_name)["items"]
        entry, = (item for item in items if item["name"] == plugin_name)
        assert rpc("plugin_catalog", format=format, query=entry["plugin_id"])["items"] == [entry]
        rpc("device_add_plugin", **target, format=format, plugin_id="invalid-bridge-id", error="No indexed plug-in matches")
        assert [device["id"] for device in devices()] == [tool["id"]]
        selector = dict(target, format=format, plugin_id=entry["plugin_id"], index=0)
        first_device = rpc("device_add_plugin", **selector)
        assert [device["id"] for device in devices()] == [first_device["id"], tool["id"]]
        loaded_plugin_parameter(rpc, owner, first_device, parameter_name)
        assert rpc("project_undo", **base, expected_label="Agent: Add Plug-in")["undone"]
        assert [device["id"] for device in devices()] == [tool["id"]]
        device = rpc("device_add_plugin", **selector)
        assert device["name"] and device["format"] == format and device["plugin_id"] == entry["plugin_id"], device
        original = loaded_plugin_parameter(rpc, owner, device, parameter_name)
        locator = dict(owner, device_id=device["id"], parameter_id=original["parameter_id"], kind="double")
        rpc("device_parameter_set", **locator, value=1.1, error="must be between")
        assert rpc("device_parameter_get", **locator) == original

        first_value = 0.8 if original["value"] < 0.5 else 0.2
        modified = rpc("device_parameter_set", **locator, value=first_value)
        assert math.isclose(modified["value"], first_value, abs_tol=1e-6), modified
        time.sleep(0.4)  # Plug-ins publish their Undo entry after the engine acknowledges the edit.
        undo_label = f"{plugin_name}: Change {parameter_name}"
        assert rpc("project_undo", **base, expected_label=undo_label)["undone"]
        deadline = time.monotonic() + 4
        while True:
            unchanged = rpc("device_parameter_get", **locator)
            if math.isclose(unchanged["value"], original["value"], abs_tol=1e-6):
                break
            assert time.monotonic() < deadline, unchanged
            time.sleep(0.1)
        assert math.isclose(rpc("device_parameter_set", **locator, value=value)["value"], value, abs_tol=1e-6)

        preset = out / f"Saved {format}.bwpreset"
        saved = rpc("device_save_preset", **owner, device_id=device["id"], path=str(preset))
        assert saved["size_bytes"] > 0 and preset.exists(), saved
        destination = rpc("track_add", **base, kind="audio", name=f"Preset Verification {format}")
        preset_owner = dict(base, track_id=destination["id"])
        restored, = rpc("device_load_preset", **preset_owner, path=str(preset))["devices"]
        assert restored["format"] == format and restored["plugin_id"] == entry["plugin_id"], restored
        preset_param = loaded_plugin_parameter(rpc, preset_owner, restored, parameter_name)
        assert math.isclose(preset_param["value"], value, abs_tol=1e-6), preset_param
        assert [item["id"] for item in devices()] == [device["id"], tool["id"]]

        point = rpc("automation_set_point", **locator, beat=3, value=0.25)
        assert rpc("automation_get_points", **owner, lane_id=point["lane_id"])["points"] == [point["point"]]
        fixtures[track_name] = (format, entry["plugin_id"], original["parameter_id"], value)
    print("PLUGIN_OK catalog, root and nested insertion, normalized parameters, Undo, preset state and automation")
    return fixtures


def check_plugins_reopen(rpc, base, fixtures, parameter_name):
    activate_test_engine(rpc, base)
    tracks = rpc("project_get", **base)["tracks"]
    for name, (format, plugin_id, parameter_id, value) in fixtures.items():
        track = next(track for track in tracks if track["name"] == name)
        owner = dict(base, track_id=track["id"])
        tree = rpc("device_chain_list", **owner)["chain"]
        if format == "clap":
            tree = next(chain for chain in tree["devices"][0]["chains"] if chain["name"] == "Plug-in Layer")
        hosted, tool = tree["devices"]
        assert hosted["format"] == format and hosted["plugin_id"] == plugin_id and tool["name"] == "Tool"
        restored = loaded_plugin_parameter(rpc, owner, hosted, parameter_name)
        assert restored["parameter_id"] == parameter_id and math.isclose(restored["value"], value, abs_tol=1e-6), restored
        lane, = rpc("automation_list", **owner)["lanes"]
        point, = rpc("automation_get_points", **owner, lane_id=lane["id"])["points"]
        assert lane["parameter_name"] == parameter_name and (point["beat"], point["value"]) == (3, 0.25)
    print("PLUGIN_REOPEN_OK CLAP and VST3 instances, parameter values and automation")


def plugin_routing(rpc, owner, device_id):
    deadline = time.monotonic() + 12
    while True:
        state = rpc("plugin_routing_get", **owner, device_id=device_id)
        if state["load_state"] == "loaded":
            return state
        if state["load_state"] in {"plugin_missing", "could_not_load_plugin", "crashed"} or time.monotonic() >= deadline:
            raise AssertionError((state, rpc("ui_status")))
        time.sleep(0.2)


def routing_rms(rpc, base, *owners):
    job = rpc("project_analyze_audio", **base, mode="stems", start_beat=0.4, end_beat=3.4,
              track_ids=[owner["track_id"] for owner in owners])
    deadline = time.monotonic() + 20
    while job["status"] in ("running", "analyzing") and time.monotonic() < deadline:
        time.sleep(0.15)
        job = rpc("project_audio_analysis_status", analysis_id=job["analysis_id"])
    assert job["status"] == "completed", job
    return {track["track_id"]: track["channels"][0]["rms_dbfs"] for track in job["tracks"]}


def native_sidechain_input(rpc, owner):
    port, = rpc("native_sidechain_get", **owner)["sidechains"]
    return port


def assert_detector(actual, expected):
    assert actual["mode"] == expected["mode"], actual
    for field in ("low_cut_hz", "high_cut_hz", "rise_ms", "fall_ms"):
        assert math.isclose(actual[field], expected[field], abs_tol=1e-6), (field, actual)


SIDECHAIN_DETECTOR_FIXTURE = {"low_cut_hz": 45, "high_cut_hz": 390, "rise_ms": 4.5, "fall_ms": 140, "mode": "rms"}


def find_parameter(parameters, *words, kind="double"):
    """First parameter of a kind whose ID or name contains one of the words."""
    for word in words:
        for parameter in parameters:
            key = (parameter.get("id") or parameter.get("parameter_id") or "").lower()
            name = (parameter.get("name") or "").lower()
            if parameter["kind"] == kind and (word in key or word in name):
                return parameter
    raise AssertionError((words, [(p.get("id") or p.get("parameter_id"), p.get("name")) for p in parameters]))


def poll_analysis(rpc, job, timeout=60):
    deadline = time.monotonic() + timeout
    while job["status"] in ("running", "analyzing") and time.monotonic() < deadline:
        time.sleep(0.2)
        job = rpc("project_audio_analysis_status", analysis_id=job["analysis_id"])
    assert job["status"] == "completed", job
    return job


def test_modulator_grid(rpc, base, out):
    """Native modulators on Polymer's Grid modules, modulator parameters, deletion, units, batches and compact replies."""
    track = rpc("track_add", **base, name="Modulator Grid", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    polymer = dict(owner, device_id=rpc("device_add_native", **owner, device_name="Polymer")["id"])

    # 5: Polymer's panel controls appear as module parameters.
    listed = rpc("device_parameters", **polymer)
    filter_slot = {slot["slot"]: slot for slot in rpc("device_slots_get", **polymer)["slots"]}["filter"]
    module_groups = {group["module_id"]: group for group in listed["module_parameters"]}
    assert filter_slot["module_id"] in module_groups, listed["module_parameters"]
    filter_module = filter_slot["module_id"]
    cutoff = find_parameter(module_groups[filter_module]["parameters"], "cutoff", "freq")
    resonance = find_parameter(module_groups[filter_module]["parameters"], "reson", "res")

    # 4: grid_get reports display text and native units; set_parameter accepts a unit.
    graph = rpc("grid_get", **polymer)
    module, = [item for item in graph["modules"] if item["id"] == filter_module]
    shown = next(item for item in module["parameters"] if item["id"] == cutoff["id"])
    assert shown["display"] and shown["unit"] == "normalized", shown
    unit = shown.get("native_unit")
    if unit:
        low, high = shown["native_min"], shown["native_max"]
        wanted = low + 0.3 * (high - low)
        changed = rpc("grid_edit", **polymer, response="changed", operations=[
            {"op": "set_parameter", "module_id": filter_module, "parameter_id": cutoff["id"], "value": wanted, "unit": unit}])
        assert [item["id"] for item in changed["modules"]] == [filter_module], changed
        after = next(item for item in changed["modules"][0]["parameters"] if item["id"] == cutoff["id"])
        assert math.isclose(after["native_value"], wanted, rel_tol=1e-3, abs_tol=1e-3), (wanted, after)
        rpc("grid_edit", **polymer, operations=[{"op": "set_parameter", "module_id": filter_module,
            "parameter_id": cutoff["id"], "value": high * 10 + 1, "unit": unit}], error="must be between")
    summary = rpc("grid_edit", **polymer, response="summary", operations=[
        {"op": "set_parameter", "module_id": filter_module, "parameter_id": cutoff["id"], "value": 0.55}])
    assert summary["changed_module_ids"] == [filter_module] and "modules" not in summary, summary
    full_size = len(json.dumps(rpc("grid_get", **polymer)))
    assert len(json.dumps(summary)) * 10 < full_size, (len(json.dumps(summary)), full_size)
    by_module = rpc("device_parameter_get", **polymer, module_id=filter_module, parameter_id=cutoff["id"])
    assert math.isclose(by_module["value"], 0.55, abs_tol=1e-6) and by_module["display"], by_module

    # 1-2: Random on Polymer, its Rate, and a mapping into the filter module.
    random = rpc("modulator_add", **polymer, modulator_name="Random")
    target = dict(polymer, modulator_id=random["id"])
    parameters = rpc("modulator_parameters_get", **target)["parameters"]
    assert parameters and all("display" in item for item in parameters if item["kind"] != "boolean"), parameters
    rate = find_parameter(parameters, "rate", "speed", "freq")
    rate_value = 0.37 if not math.isclose(rate["value"], 0.37, abs_tol=0.01) else 0.61
    updated = rpc("modulator_parameter_set", **target, parameter_id=rate["parameter_id"], value=rate_value)
    assert math.isclose(updated["value"], rate_value, abs_tol=1e-6) and updated["modulator_id"] == random["id"], updated
    if updated.get("native_unit"):
        again = rpc("modulator_parameter_set", **target, parameter_id=rate["parameter_id"],
                    value=updated["native_value"], unit=updated["native_unit"])
        assert math.isclose(again["value"], rate_value, abs_tol=1e-4), (updated, again)
    enum = next((item for item in parameters if item["kind"] == "enum" and len(item["choices"]) > 1), None)
    if enum:
        label = enum["choices"][1]
        picked = rpc("modulator_parameter_set", **target, parameter_id=enum["parameter_id"], value=label)
        assert picked["display"] == label, picked
        rpc("modulator_parameter_set", **target, parameter_id=enum["parameter_id"], value=enum["choices"][enum["index"]])

    rpc("modulation_set", **target, target_module_id="missing", parameter_id=cutoff["id"], depth=0.3,
        error="No Grid module matches")
    route = rpc("modulation_set", **target, target_module_id=filter_module, parameter_id=cutoff["id"], depth=0.3)
    assert route["target_module_id"] == filter_module and math.isclose(route["depth"], 0.3, abs_tol=1e-6), route
    # The reported flow: the display name of the panel control, without a module ID.
    # A different depth, so the call records its own Undo step; Undo below returns to 0.3.
    by_name = rpc("modulation_set", **target, parameter_id=cutoff["name"], depth=0.35)
    assert by_name["id"] == route["id"] and by_name["target_module_id"] == filter_module, (route, by_name)
    assert math.isclose(by_name["depth"], 0.35, abs_tol=1e-6), by_name

    def mapping():
        listed = {item["id"]: item for item in rpc("modulator_list", **polymer)["modulators"]}
        routes = [r for output in listed[random["id"]]["outputs"] for r in output["routes"]] if random["id"] in listed else []
        grid_routes = [r for r in rpc("grid_get", **polymer)["modulation_routes"]
                       if r.get("source_modulator_id") == random["id"]]
        return routes, grid_routes

    routes, grid_routes = mapping()
    assert [(r["target_module_id"], r["target_parameter_id"]) for r in routes] == [(filter_module, cutoff["id"])], routes
    assert [r["id"] for r in grid_routes] == [route["id"]], grid_routes
    assert rpc("project_undo", **base, expected_label="Agent: Set Modulation Mapping")["undone"]
    assert math.isclose(mapping()[0][0]["depth"], 0.3, abs_tol=1e-6), mapping()
    assert rpc("project_undo", **base, expected_label="Agent: Set Modulation Mapping")["undone"]
    assert mapping() == ([], []), mapping()
    assert rpc("project_redo", **base, expected_label="Redo Agent: Set Modulation Mapping")["redone"]
    routes, grid_routes = mapping()
    assert len(routes) == 1 and math.isclose(routes[0]["depth"], 0.3, abs_tol=1e-6) and len(grid_routes) == 1, routes

    # grid_edit with a native modulator as source.
    grid_route = rpc("grid_edit", **polymer, response="changed", operations=[
        {"op": "set_modulation", "source_modulator_id": random["id"], "target_module_id": filter_module,
         "parameter_id": resonance["id"], "depth": -0.2}])
    added, = [r for r in grid_route["modulation_routes"] if r.get("target_parameter_id") == resonance["id"]]
    assert added["source_modulator_id"] == random["id"] and math.isclose(added["depth"], -0.2, abs_tol=1e-6), added
    rpc("grid_edit", **polymer, operations=[{"op": "delete_modulation", "route_id": added["id"]}])
    assert len(mapping()[0]) == 1

    # 3: delete a modulator with a mapping, Undo restores both.
    before_lfo = rpc("modulator_list", **polymer)["modulators"]
    lfo = rpc("modulator_add", **polymer, modulator_name="LFO")
    rpc("modulation_set", **polymer, modulator_id=lfo["id"], target_module_id=filter_module,
        parameter_id=resonance["id"], depth=0.1)
    deleted = rpc("modulator_delete", **polymer, modulator_id=lfo["id"])
    assert deleted == {"deleted_modulator_id": lfo["id"], "removed_route_count": 1}, deleted
    names = lambda: sorted(item["name"] for item in rpc("modulator_list", **polymer)["modulators"])
    initial = sorted(item["name"] for item in before_lfo)
    assert names() == initial, names()
    assert rpc("project_undo", **base, expected_label="Agent: Delete Modulator")["undone"]
    restored = [item for item in rpc("modulator_list", **polymer)["modulators"] if item["name"] == "LFO"]
    assert len(restored) == 1 and restored[0]["outputs"][0]["routes"], restored
    assert rpc("project_redo", **base, expected_label="Redo Agent: Delete Modulator")["redone"]
    assert names() == initial, names()

    # 8: batch with references to an earlier result.
    batch = rpc("project_edit_batch", **base, label="Modulator Batch", operations=[
        {"tool": "modulator_add", "arguments": dict(polymer, modulator_name="LFO")},
        {"tool": "modulation_set", "arguments": dict(polymer, modulator_id="$0.id", target_module_id=filter_module,
                                                     parameter_id=resonance["id"], depth=0.15)},
        {"tool": "device_parameter_set", "arguments": dict(polymer, module_id=filter_module,
                                                           parameter_id=resonance["id"], value=0.4)},
        {"tool": "device_update", "arguments": dict(polymer, name="Batch Polymer")},
    ])
    assert batch["undo_label"] == "Agent: Modulator Batch", batch
    assert batch["results"][1]["target_module_id"] == filter_module, batch["results"][1]
    assert names() == sorted(initial + ["LFO"]), names()
    assert rpc("project_undo", **base, expected_label="Agent: Modulator Batch")["undone"]
    assert names() == initial, names()

    # 6: enums expose choices; 7: compact routing replies.
    eq = rpc("device_add_native", **owner, device_name="EQ-5")
    enums = [item for item in rpc("device_parameters", **owner, device_id=eq["id"])["parameters"] if item["kind"] == "enum"]
    assert enums and all(item["choices"] and item["display"] in item["choices"] for item in enums), enums
    first = enums[0]
    other = next(choice for choice in first["choices"] if choice != first["display"])
    picked = rpc("device_parameter_set", **owner, device_id=eq["id"], parameter_id=first["parameter_id"],
                 kind="enum", value=other)
    assert picked["display"] == other, picked
    short = rpc("track_routing_get", **owner, verbose=False)
    assert "outputs" not in short and "inputs" not in short and short["output"], short
    overview = rpc("routing_overview", **base)
    row = next(item for item in overview["tracks"] if item["track_id"] == track)
    assert row["output_matches_parent"] and row["expected_output_track_id"] == overview["master_track_id"], row

    expected = {"filter_module_name": module_groups[filter_module]["module_name"],
                "filter_module_uuid": module_groups[filter_module]["module_uuid"],
                "cutoff": cutoff["id"], "rate": rate["parameter_id"], "rate_value": rate_value, "depth": 0.3}
    print(f"MODULATOR_GRID_OK Random -> {expected['filter_module_name']}.{cutoff['id']} depth 0.3, "
          f"{rate['parameter_id']}={updated.get('display')}, modulator delete/undo, batch refs, enum choices, "
          f"compact replies ({len(json.dumps(summary))} vs {full_size} bytes)", flush=True)
    return expected


def check_modulator_grid_reload(rpc, base, expected):
    before = base["project_id"]
    reloaded = rpc("project_reload", **base)
    assert reloaded["reloaded"] and reloaded["project_id"] != before and reloaded["previous_project_id"] == before, reloaded
    assert reloaded["loaded_at"] and reloaded["load_ms"] >= 0, reloaded
    rpc("project_get", project_id=before, error="active project changed")
    state = rpc("project_get", project_id=reloaded["project_id"])
    assert state["path"] == reloaded["path"], (state["path"], reloaded)
    status = rpc("ui_status")
    assert status["blocked_by_dialog"] is not True, status
    track = next(item["id"] for item in state["tracks"] if item["name"] == "Modulator Grid")
    owner = dict(project_id=reloaded["project_id"], track_id=track)
    polymer_id = next(item["id"] for item in rpc("device_chain_list", **owner)["chain"]["devices"]
                      if item["name"] == "Polymer")
    polymer = dict(owner, device_id=polymer_id)
    modulators = rpc("modulator_list", **polymer)["modulators"]
    random, = [item for item in modulators if item["name"] == "Random"]
    routes = [route for output in random["outputs"] for route in output["routes"]]
    assert len(routes) == 1, routes
    route = routes[0]
    module = next(item for item in rpc("grid_get", **polymer)["modules"] if item["id"] == route["target_module_id"])
    assert module["module_uuid"] == expected["filter_module_uuid"], module
    assert route["target_parameter_id"] == expected["cutoff"], route
    assert math.isclose(route["depth"], expected["depth"], abs_tol=1e-6), route
    rate = next(item for item in rpc("modulator_parameters_get", **polymer, modulator_id=random["id"])["parameters"]
                if item["parameter_id"] == expected["rate"])
    assert math.isclose(rate["value"], expected["rate_value"], abs_tol=1e-6), rate
    grid_routes = [item for item in rpc("grid_get", **polymer)["modulation_routes"]
                   if item.get("source_modulator_id") == random["id"]]
    assert [item["id"] for item in grid_routes] == [route["id"]], grid_routes
    print(f"MODULATOR_GRID_RELOAD_OK new project_id after {reloaded['load_ms']} ms, Random -> "
          f"{module['name']}.{route['target_parameter_id']} depth {route['depth']:.2f}, "
          f"{expected['rate']}={rate['display']}, no blocking dialog", flush=True)
    return {"project_id": reloaded["project_id"]}, owner


def test_analysis_extras(rpc, base, owner, out):
    """10-11: true peak, bands, fundamental, timeline and Audio Sidechain ducking from a render."""
    activate_test_engine(rpc, base)
    rpc("clip_add_notes", **owner, name="Modulator Grid Note", start_beat=0, length_beats=4,
        notes=[dict(key=45, start_beat=0, length_beats=4)])
    trigger = dict(base, track_id=rpc("track_add", **base, name="SC Trigger", kind="instrument")["id"])
    rpc("device_add_native", **trigger, device_name="Polymer")
    rpc("clip_add_notes", **trigger, name="SC Hits", start_beat=0, length_beats=4,
        notes=[dict(key=36, start_beat=beat, length_beats=0.2, velocity=1.0) for beat in (0, 1, 2, 3)])
    tool = dict(owner, device_id=rpc("device_add_native", **owner, device_name="Tool")["id"])
    sidechain = rpc("modulator_add", **tool, modulator_name="Audio Sidechain")
    rpc("native_sidechain_set", **tool, modulator_id=sidechain["id"], route_id=f"{trigger['track_id']}/pre_fader",
        detector={"low_cut_hz": 30, "high_cut_hz": 300, "rise_ms": 2, "fall_ms": 120, "mode": "peak"})
    rpc("modulation_set", **tool, modulator_id=sidechain["id"], parameter_id="VOLUME", depth=-0.6)
    rpc("project_save", **base)
    job = rpc("project_analyze_audio", **base, mode="stems", track_ids=[owner["track_id"]], start_beat=0, end_beat=4,
              render_dir=str(out), bands="octave", fundamental=True, timeline={"resolution_ms": 20},
              sidechain={"track_id": owner["track_id"], "device_id": tool["device_id"], "modulator_id": sidechain["id"]})
    job = poll_analysis(rpc, job)
    assert Path(job["render_dir"]) == out, job["render_dir"]
    assert not list(out.glob(".agent-bridge-mix-*")), list(out.glob(".agent-bridge-mix-*"))
    tracks = {item["track_id"]: item for item in job["tracks"]}
    assert set(tracks) == {owner["track_id"], trigger["track_id"]}, tracks.keys()
    pad = tracks[owner["track_id"]]
    for channel in pad["channels"]:
        assert channel["true_peak_dbtp"] >= channel["peak_dbfs"] - 1e-6, channel
    assert len(pad["bands"]) == 10 and pad["timeline"]["rms_db"], pad["bands"]
    fundamental = pad["fundamental"]
    # Key 45 plays 110 Hz; the default Polymer's sub oscillator one octave down sets the period at 55 Hz.
    assert fundamental["hz"] and abs(fundamental["hz"] - 55) / 55 < 0.03 and fundamental["note"] == "A0", fundamental
    report = job["sidechain"]
    summary = report["summary"]
    assert report["trigger_track_id"] == trigger["track_id"] and summary["trigger_count"] >= 3, summary
    assert summary["max_ducking_db"] is not None and summary["max_ducking_db"] < -3, summary
    print(f"ANALYSIS_EXTRAS_OK true peak {pad['true_peak_dbtp']:.2f} dBTP, f0 {fundamental['hz']} Hz "
          f"({fundamental['note']}), {summary['trigger_count']} triggers, max ducking {summary['max_ducking_db']} dB, "
          f"median recovery {summary['median_recovery_ms']} ms", flush=True)


def test_native_sidechains(rpc, base, out):
    activate_test_engine(rpc, base)
    key = dict(base, track_id=rpc("track_add", **base, name="Native Sidechain Key", kind="audio")["id"])
    program = dict(base, track_id=rpc("track_add", **base, name="Native Sidechain Program", kind="audio")["id"])
    for owner, filename, frequency, peak in (
        (key, "Native Key.wav", 110, 22_000), (program, "Native Program.wav", 330, 6_500)
    ):
        path = out / filename
        make_audio(path, seconds=2, frequency=frequency, peak=peak)
        rpc("clip_import_audio", **owner, path=str(path), start_beat=0)
    tool = dict(program, device_id=rpc("device_add_native", **program, device_name="Tool")["id"])
    assert rpc("native_sidechain_get", **tool)["sidechains"] == []
    modulator = rpc("modulator_add", **tool, modulator_name="Audio Sidechain")
    target = dict(tool, modulator_id=modulator["id"])
    port = native_sidechain_input(rpc, target)
    initial = rpc("native_sidechain_get", **target)["detector"]
    pre = f"{key['track_id']}/pre_fader"
    post = f"{key['track_id']}/post_fader"
    available = {item["route_id"] for item in port["routing"]["inputs"]}
    assert {pre, post} <= available
    assert port["routing"]["input"]["route_id"] == "none"
    rpc("native_sidechain_set", **target, route_id="missing-sidechain-source", error="unavailable")
    assert native_sidechain_input(rpc, target)["routing"]["input"]["route_id"] == "none"
    baseline = routing_rms(rpc, base, key, program)[program["track_id"]]
    depth = rpc("modulation_set", **target, parameter_id="VOLUME", depth=-0.5)
    assert depth["target_device_id"] == tool["device_id"] and math.isclose(depth["depth"], -0.5)
    rpc("native_sidechain_set", **target, route_id=pre, detector={"rise_ms": -1}, error="rise_ms")
    assert native_sidechain_input(rpc, target)["routing"]["input"]["route_id"] == "none"
    assert_detector(rpc("native_sidechain_get", **target)["detector"], initial)
    updated = rpc("native_sidechain_set", **target, input_id=port["input_id"], route_id=pre,
                  detector=SIDECHAIN_DETECTOR_FIXTURE)
    assert_detector(updated["detector"], SIDECHAIN_DETECTOR_FIXTURE)
    assert native_sidechain_input(rpc, target)["routing"]["input"]["route_id"] == pre
    assert rpc("project_undo", **base, expected_label="Agent: Set Native Sidechain")["undone"]
    undone = rpc("native_sidechain_get", **target)
    assert_detector(undone["detector"], initial)
    assert undone["sidechains"][0]["routing"]["input"]["route_id"] == "none"
    rpc("native_sidechain_set", **target, route_id=pre, detector=SIDECHAIN_DETECTOR_FIXTURE)
    changed = rpc("native_sidechain_set", **target, detector={"mode": "peak", "rise_ms": 8})
    assert_detector(changed["detector"], dict(SIDECHAIN_DETECTOR_FIXTURE, mode="peak", rise_ms=8))
    assert changed["sidechains"][0]["routing"]["input"]["route_id"] == pre
    assert rpc("project_undo", **base, expected_label="Agent: Set Native Sidechain")["undone"]
    assert_detector(rpc("native_sidechain_get", **target)["detector"], SIDECHAIN_DETECTOR_FIXTURE)
    ducked = routing_rms(rpc, base, key, program)[program["track_id"]]
    assert ducked < baseline - 1, (baseline, ducked)
    rpc("native_sidechain_set", **target, route_id="none")
    assert native_sidechain_input(rpc, target)["routing"]["input"]["route_id"] == "none"
    assert rpc("project_undo", **base, expected_label="Agent: Set Native Sidechain")["undone"]
    assert native_sidechain_input(rpc, target)["routing"]["input"]["route_id"] == pre

    compressor = dict(program, device_id=rpc("device_add_native", **program, device_name="Compressor+")["id"])
    assert "detector" not in rpc("native_sidechain_get", **compressor)
    assert native_sidechain_input(rpc, compressor)["routing"]["input"]["route_id"] == "none"
    rpc("native_sidechain_set", **compressor, route_id=post)
    assert native_sidechain_input(rpc, compressor)["routing"]["input"]["route_id"] == post
    track_modulator = rpc("modulator_add", **program, modulator_name="Audio Sidechain")
    track_target = dict(program, modulator_id=track_modulator["id"])
    rpc("native_sidechain_set", **track_target, route_id=post)
    assert native_sidechain_input(rpc, track_target)["routing"]["input"]["route_id"] == post
    print(f"NATIVE_SIDECHAIN_OK Tool {baseline:.2f} to {ducked:.2f} dBFS RMS, Compressor+, track modulator and Undo")


def note_timeline(rpc, base, owner):
    job = rpc("project_analyze_audio", **base, mode="stems", track_ids=[owner["track_id"]],
              start_beat=0, end_beat=4, timeline={"resolution_ms": 25})
    track, = poll_analysis(rpc, job)["tracks"]
    levels = [-120 if level is None else max(level, -120) for level in track["timeline"]["rms_db"]]
    on, off = [], []
    for index, level in enumerate(levels):  # 25 ms is 0.05 beat; notes sound for the first 0.4 of each beat
        phase = index * 0.05 % 1
        if 0.1 <= phase < 0.35:
            on.append(level)
        elif 0.75 <= phase < 0.95:
            off.append(level)
    return on, off


def test_note_sidechains(rpc, base):
    def track(name):
        return dict(base, track_id=rpc("track_add", **base, name=name, kind="instrument")["id"])

    def device(owner, name):
        return dict(owner, device_id=rpc("device_add_native", **owner, device_name=name)["id"])

    key, program, receiver = track("Note Key"), track("Note Program"), track("Note Receiver")
    rpc("clip_add_notes", **key, name="Note Key", start_beat=0, length_beats=4, notes=[
        {"key": 60, "start_beat": beat, "length_beats": 0.4, "velocity": 1} for beat in range(4)])
    source = f"{key['track_id']}/notes"
    key_device = device(key, "Note Transpose")["device_id"]
    layer = device(key, "Note FX Layer")
    chain = rpc("device_chain_add", **layer, name="Nested")["id"]
    nested = rpc("device_add_native", **key, device_name="Note Transpose", chain_id=chain)["id"]
    device(program, "Test Tone")
    tool = device(program, "Tool")
    modulator = rpc("modulator_add", **tool, modulator_name="Note Sidechain")
    target = dict(tool, modulator_id=modulator["id"])
    rpc("modulation_set", **target, parameter_id="VOLUME", depth=-0.6)
    note_receiver = device(receiver, "Note Receiver")
    device(receiver, "Polymer")
    results = {}
    for name, owner in (("Note Sidechain", target), ("Note Receiver", note_receiver)):
        port = native_sidechain_input(rpc, owner)
        routes = {item["route_id"]: item for item in port["routing"]["inputs"]}
        assert port["signal"] == "notes" and port["routing"]["input"]["route_id"] == "none", port
        assert routes[source]["name"] == "Note Key · Notes", routes
        assert routes[f"{key_device}/notes"]["name"] == "Note Key · Note Transpose", routes
        assert routes[f"{nested}/notes"]["name"] == "Note Key · Nested · Note Transpose", routes
        assert {item["kind"] for item in routes.values()} <= {"none", "track", "device_output"}, routes
        assert all(route == "none" or route.endswith("/notes") for route in routes), routes
        rpc("native_sidechain_set", **owner, route_id=f"{key['track_id']}/post_fader", error="unavailable")
        silent = note_timeline(rpc, base, owner)
        for route in (f"{key_device}/notes", source):
            changed, = rpc("native_sidechain_set", **owner, route_id=route)["sidechains"]
            assert changed["routing"]["input"] == routes[route], changed
            results[name, route] = note_timeline(rpc, base, owner)
        assert rpc("project_undo", **base, expected_label="Agent: Set Native Sidechain")["undone"]
        assert native_sidechain_input(rpc, owner)["routing"]["input"]["route_id"] == f"{key_device}/notes"
        rpc("native_sidechain_set", **owner, route_id="none")
        assert native_sidechain_input(rpc, owner)["routing"]["input"]["route_id"] == "none"
        cleared = note_timeline(rpc, base, owner)
        rpc("native_sidechain_set", **owner, route_id=source)
        for on, off in (silent, cleared):
            if owner is target:
                assert max(on + off) - min(on + off) < 0.5 and min(on) > -100, (on, off)
            else:
                assert max(on + off) <= -100, (on, off)
    for route in (f"{key_device}/notes", source):
        on, off = results["Note Sidechain", route]
        assert max(on) < min(off) - 3, (route, on, off)
        on, off = results["Note Receiver", route]
        assert min(on) > -60, (route, on, off)
    audio = rpc("modulator_add", **tool, modulator_name="Audio Sidechain")
    port = native_sidechain_input(rpc, dict(tool, modulator_id=audio["id"]))
    assert port["signal"] == "audio" and not any(
        item["route_id"].endswith("/notes") for item in port["routing"]["inputs"]), port
    rpc("modulator_delete", **tool, modulator_id=audio["id"])
    on, off = results["Note Sidechain", source]
    print(f"NOTE_SIDECHAIN_OK Tool {max(off):.2f} to {min(on):.2f} dBFS RMS on notes, Note Receiver, device source and Undo")


def check_note_sidechain_reopen(rpc, project):
    base = {"project_id": project["project_id"]}
    tracks = {item["name"]: item["id"] for item in project["tracks"]}
    source = f"{tracks['Note Key']}/notes"
    program, receiver = dict(base, track_id=tracks["Note Program"]), dict(base, track_id=tracks["Note Receiver"])
    devices = {item["name"]: item["id"] for owner in (program, receiver)
               for item in rpc("device_chain_list", **owner)["chain"]["devices"]}
    tool = dict(program, device_id=devices["Tool"])
    modulator, = rpc("modulator_list", **tool)["modulators"]
    for owner in (dict(tool, modulator_id=modulator["id"]), dict(receiver, device_id=devices["Note Receiver"])):
        assert native_sidechain_input(rpc, owner)["routing"]["input"]["route_id"] == source
    on, off = note_timeline(rpc, base, program)
    assert max(on) < min(off) - 3, (on, off)
    on, off = note_timeline(rpc, base, receiver)
    assert min(on) > -60, (on, off)
    print("NOTE_SIDECHAIN_REOPEN_OK Note Sidechain and Note Receiver sources and their effect")


def check_native_sidechain_reopen(rpc, project):
    tracks = {item["name"]: item["id"] for item in project["tracks"]}
    owner = dict(project_id=project["project_id"], track_id=tracks["Native Sidechain Program"])
    source = tracks["Native Sidechain Key"]
    devices = rpc("device_chain_list", **owner)["chain"]["devices"]
    tool = dict(owner, device_id=next(item["id"] for item in devices if item["name"] == "Tool"))
    compressor = dict(owner, device_id=next(item["id"] for item in devices if item["name"] == "Compressor+"))
    modulator, = rpc("modulator_list", **tool)["modulators"]
    track_modulator, = rpc("modulator_list", **owner)["modulators"]
    for target, tap in ((dict(tool, modulator_id=modulator["id"]), "pre_fader"),
                        (compressor, "post_fader"), (dict(owner, modulator_id=track_modulator["id"]), "post_fader")):
        assert native_sidechain_input(rpc, target)["routing"]["input"]["route_id"] == f"{source}/{tap}"
    route, = modulator["outputs"][0]["routes"]
    assert route["target_parameter_id"] == "VOLUME" and math.isclose(route["depth"], -0.5)
    detector = rpc("native_sidechain_get", **tool, modulator_id=modulator["id"])["detector"]
    assert_detector(detector, SIDECHAIN_DETECTOR_FIXTURE)


def test_plugin_routing(rpc, base, out, sidechain_format):
    activate_test_engine(rpc, base)

    def add_track(name, kind="audio"):
        return dict(base, track_id=rpc("track_add", **base, name=name, kind=kind)["id"])

    def plugin(owner, name, format):
        item, = (item for item in rpc("plugin_catalog", format=format, query=name)["items"]
                 if item["name"] == name)
        return rpc("device_add_plugin", **owner, format=format, plugin_id=item["plugin_id"])["id"]

    def edit(owner, device, *operations, error=None):
        return rpc("plugin_routing_edit", **owner, device_id=device, operations=operations, error=error)

    def undo():
        assert rpc("project_undo", **base, expected_label="Agent: Edit Plug-in Routing")["undone"]

    drums = add_track("Plug-in Multiout", "instrument")
    drum_device = plugin(drums, "Handy Drums- Jazz Standard x64", "vst3")
    state = plugin_routing(rpc, drums, drum_device)
    first, second, *_ = state["output_buses"]
    assert (first["channel_indexes"], second["channel_indexes"]) == ([0, 1], [2, 3]), state
    assert len(state["output_buses"]) >= 4 and not state["output_chains"], state
    assert state["sidechain"] is None
    first_only = edit(drums, drum_device, dict(op="add_output", bus_id=first["bus_id"]))
    chain, = first_only["output_chains"]
    assert chain["bus_id"] == first["bus_id"] and first_only["output_buses"][0]["chain_id"] == chain["chain_id"]
    chain_effect = rpc("device_add_native", **drums, chain_id=chain["chain_id"], device_name="Tool")
    reassigned = edit(drums, drum_device, dict(op="set_output", chain_id=chain["chain_id"], bus_id=second["bus_id"]))
    assert reassigned["output_chains"][0]["chain_id"] == chain["chain_id"]
    assert reassigned["output_chains"][0]["channel_indexes"] == [2, 3]
    undo()
    assert plugin_routing(rpc, drums, drum_device)["output_chains"] == [chain]
    edit(drums, drum_device, dict(op="add_output", bus_id=second["bus_id"]),
         dict(op="set_output", chain_id=chain["chain_id"], bus_id=second["bus_id"]), error="already has a chain")
    assert plugin_routing(rpc, drums, drum_device)["output_chains"] == [chain]
    bulk = edit(drums, drum_device, dict(op="add_missing_outputs"))
    assert len(bulk["output_chains"]) == len(state["output_buses"])
    assert all(bus["chain_id"] for bus in bulk["output_buses"])
    undo()
    assert plugin_routing(rpc, drums, drum_device)["output_chains"] == [chain]
    assert not edit(drums, drum_device, dict(op="remove_output", chain_id=chain["chain_id"]))["output_chains"]
    undo()
    restored, = plugin_routing(rpc, drums, drum_device)["output_chains"]
    tree = rpc("device_chain_list", **drums)["chain"]["devices"][0]["chains"]
    assert tree[0]["id"] == restored["chain_id"] and tree[0]["devices"][0]["name"] == chain_effect["name"]
    full = edit(drums, drum_device, dict(op="add_missing_outputs"))

    program = add_track("Plug-in Program")
    key = add_track("Plug-in Key")
    receiver = add_track("Plug-in Tap")
    for name, owner, amplitude in (("Program", program, 6500), ("Key", key, 23000)):
        path = out / f"{name}.wav"
        frames = [round(amplitude * math.sin(2 * math.pi * 440 * index / 48_000)) for index in range(96_000)]
        with wave.open(str(path), "wb") as file:
            file.setparams((1, 2, 48_000, 0, "NONE", "not compressed"))
            file.writeframes(struct.pack("<96000h", *frames))
        rpc("clip_import_audio", **owner, path=str(path), start_beat=0)
    effect = plugin(program, "Polarity-SC-Dark", sidechain_format)
    clean = plugin_routing(rpc, program, effect)
    assert clean["sidechain"]["input"]["route_id"] == "none", clean
    assert not any(source["route_id"] == f"{program['track_id']}/post_fader" for source in clean["sidechain"]["inputs"])
    sidechain_id = f"{key['track_id']}/post_fader"
    assert any(source["route_id"] == sidechain_id for source in clean["sidechain"]["inputs"])
    for name in ("Mode", "Downwards Ratio"):
        parameter = next(item for item in rpc("device_parameters", **program, device_id=effect)["parameters"]
                         if item["name"] == name)
        rpc("device_parameter_set", **program, device_id=effect, parameter_id=parameter["parameter_id"],
            kind="double", value=1)
    baseline = routing_rms(rpc, base, program)[program["track_id"]]
    assert baseline is not None
    sidechain = dict(op="set_sidechain", route_id=sidechain_id)
    attach_bus = dict(op="add_output", bus_id=clean["output_buses"][0]["bus_id"])
    edit(program, effect, sidechain, dict(op="set_sidechain", route_id="absent-source"), error="unavailable")
    assert plugin_routing(rpc, program, effect)["sidechain"]["input"]["route_id"] == "none"
    coupled = edit(program, effect, sidechain, attach_bus)
    assert coupled["sidechain"]["input"]["route_id"] == sidechain_id and coupled["output_chains"]
    undo()
    reset = plugin_routing(rpc, program, effect)
    assert not reset["output_chains"] and reset["sidechain"]["input"]["route_id"] == "none"
    coupled = edit(program, effect, attach_bus, sidechain)
    chain_id = coupled["output_chains"][0]["chain_id"]
    candidates = {route["route_id"] for route in rpc("track_routing_get", **receiver)["inputs"]}
    taps = [f"{chain_id}/{point}" for point in ("pre_fader", "post_fader")]
    assert set(taps) <= candidates
    rpc("track_recording_set", **receiver, monitor_mode="on")
    for tap in taps:
        route = rpc("track_routing_set", **receiver, direction="input", route_id=tap)
        assert route["input"]["kind"] == "plugin_output" and route["input"]["route_id"] == tap, route["input"]
        ducked = routing_rms(rpc, base, program, receiver)
        assert ducked[program["track_id"]] < baseline - 8, ducked
        assert math.isclose(ducked[receiver["track_id"]], ducked[program["track_id"]], abs_tol=0.1), ducked
    cleared = edit(program, effect, dict(op="set_sidechain", route_id="none"))
    assert cleared["sidechain"]["input"]["route_id"] == "none"
    dry = routing_rms(rpc, base, program, receiver)
    assert all(math.isclose(value, baseline, abs_tol=0.1) for value in dry.values()), dry
    undo()
    assert plugin_routing(rpc, program, effect)["sidechain"]["input"]["route_id"] == sidechain_id

    key_device = plugin(key, "Polarity-SC-Dark", sidechain_format)
    key_bus, = plugin_routing(rpc, key, key_device)["output_buses"]
    key_chain, = edit(key, key_device, dict(op="add_output", bus_id=key_bus["bus_id"]))["output_chains"]
    key_tap = f"{key_chain['chain_id']}/post_fader"
    routed = edit(program, effect, dict(op="set_sidechain", route_id=key_tap))
    assert routed["sidechain"]["input"]["route_id"] == key_tap
    chain_keyed = routing_rms(rpc, base, program, receiver)
    assert chain_keyed[program["track_id"]] < baseline - 8, chain_keyed
    assert math.isclose(chain_keyed[receiver["track_id"]], chain_keyed[program["track_id"]], abs_tol=0.1), chain_keyed
    print(f"PLUGIN_ROUTING_OK {len(full['output_chains'])} VST3 buses, {sidechain_format.upper()} sidechain {baseline:.2f} to "
          f"{chain_keyed[program['track_id']]:.2f} dBFS RMS, track and chain sources, isolated tap, Undo and rollback")
    return [chain["bus_id"] for chain in full["output_chains"]], chain_keyed[program["track_id"]]


def check_plugin_routing_reopen(rpc, base, expected):
    activate_test_engine(rpc, base)
    tracks = {track["name"]: dict(base, track_id=track["id"]) for track in rpc("project_get", **base)["tracks"]}
    drums, program, key, receiver = (tracks[name] for name in
                                     ("Plug-in Multiout", "Plug-in Program", "Plug-in Key", "Plug-in Tap"))

    def routing(owner):
        device, = rpc("device_chain_list", **owner)["chain"]["devices"]
        return plugin_routing(rpc, owner, device["id"])

    assert [chain["bus_id"] for chain in routing(drums)["output_chains"]] == expected[0]
    state = routing(program)
    chain, = state["output_chains"]
    key_chain, = routing(key)["output_chains"]
    assert state["sidechain"]["input"]["route_id"] == f"{key_chain['chain_id']}/post_fader"
    assert rpc("track_routing_get", **receiver)["input"]["route_id"] == f"{chain['chain_id']}/post_fader"
    assert all(math.isclose(value, expected[1], abs_tol=0.1)
               for value in routing_rms(rpc, base, program, receiver).values())
    print("PLUGIN_ROUTING_REOPEN_OK persisted output chains, sidechain source and tap signal")


def test_grid_samples(command, base, out):
    def rpc(tool, **arguments):
        return mcp_call(command, tool, **arguments)

    def add(alias, name, x):
        catalog = rpc("grid_module_catalog", query=name)["items"]
        module_type = next(item["module_uuid"] for item in catalog if item["name"] == name)
        return {"op": "add_module", "module_uuid": module_type, "ref": alias, "x": x, "y": 0}

    def assign(path, module="$sampler"):
        return {"op": "set_sample", "module_id": module, "path": str(path)}

    def sampler(patch):
        return next(module["sampler"] for module in patch["modules"] if module["name"] == "Sampler")

    original = out / "Grid Sample.wav"
    replacement = out / "Grid Replacement.wav"
    make_audio(original)
    shutil.copyfile(original, replacement)
    track = rpc("track_add", **base, name="Grid Sample Track", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    operations = [add("$sampler", "Sampler", -8), add("$out", "Audio Out", 2), assign(original),
                  {"op": "connect", "from": {"module_id": "$sampler", "port_id": "OUT"},
                   "to": {"module_id": "$out", "port_id": "IN"}}]
    created = rpc("grid_create", **owner, device_type="poly", empty=True, operations=operations)
    source = sampler(created)
    assert source["mode"] == "single" and Path(source["path"]) == original, source
    assert (source["sample_rate"], source["channels"], source["duration_seconds"]) == (48000, 1, 1), source
    module = created["module_ids"]["$sampler"]
    locator = dict(owner, device_id=created["device_id"])
    replace = assign(replacement, module)
    clear = {"op": "clear_sample", "module_id": module}
    assert sampler(rpc("grid_get", **locator)) == source
    rpc("grid_edit", **locator, operations=[replace, assign(out / "absent.wav", module)], error="existing audio file")
    assert sampler(rpc("grid_get", **locator)) == source
    rpc("grid_edit", **locator, operations=[assign(original, created["module_ids"]["$out"])], error="Sampler resource")
    for op, expected in ((replace, "single"), (clear, "empty")):
        updated = sampler(rpc("grid_edit", **locator, operations=[op]))
        assert updated["mode"] == expected, updated
        if expected == "single":
            assert Path(updated["path"]) == replacement
        assert rpc("project_undo", **base, expected_label="Agent: Edit Grid Patch")["undone"]
        assert sampler(rpc("grid_get", **locator)) == source

    rpc("clip_add_notes", **owner, name="Grid Sample Trigger", start_beat=0, length_beats=2,
        notes=[{"key": 60, "start_beat": 0, "length_beats": 1}])
    job = rpc("project_analyze_audio", **base, mode="stems", track_ids=[track], start_beat=0, end_beat=2)
    deadline = time.monotonic() + 20
    while job["status"] in ("running", "analyzing") and time.monotonic() < deadline:
        time.sleep(0.15)
        job = rpc("project_audio_analysis_status", analysis_id=job["analysis_id"])
    assert job["status"] == "completed", job
    assert any(channel["peak_dbfs"] is not None and channel["peak_dbfs"] > -45
               for channel in job["tracks"][0]["channels"]), job

    for embed in (False, True):
        preset = out / ("Collected Grid Sample.bwpreset" if embed else "Linked Grid Sample.bwpreset")
        saved = rpc("device_save_preset", **locator, path=str(preset), embed_external=embed)
        ref, = saved["media"]
        assert bool(ref["embedded_entry"]) == embed, ref
        if embed:
            with ZipFile(preset) as archive:
                assert archive.read(ref["embedded_entry"]) == original.read_bytes()
    print("GRID_SAMPLES_OK native assignment, replay, rollback, Undo and external preset collection")
    return source


def check_grid_sample_reopen(command, base, source):
    tracks = mcp_call(command, "project_get", **base)["tracks"]
    track = next(track["id"] for track in tracks if track["name"] == "Grid Sample Track")
    owner = dict(base, track_id=track)
    device, = mcp_call(command, "device_chain_list", **owner)["chain"]["devices"]
    modules = mcp_call(command, "grid_get", **owner, device_id=device["id"])["modules"]
    assert next(item["sampler"] for item in modules if item["name"] == "Sampler") == source
    print("GRID_SAMPLES_REOPEN_OK saved sample path and native file metadata")


def grid_modulation_peak(rpc, owner, start=0, end=2):
    project_id = owner["project_id"]
    if not rpc("audio_engine_status", project_id=project_id)["connected"]:
        tab = rpc("project_list_tabs", project_id=project_id)["active_tab_id"]
        activation = rpc("project_select_tab", project_id=project_id, tab_id=tab, activate_engine=True)
        assert activation["engine_state"] == "connected" and not activation["changed"], activation
    job = rpc("project_analyze_audio", project_id=owner["project_id"], mode="stems",
              track_ids=[owner["track_id"]], start_beat=start, end_beat=end)
    deadline = time.monotonic() + 20
    while job["status"] in ("running", "analyzing") and time.monotonic() < deadline:
        time.sleep(0.15)
        job = rpc("project_audio_analysis_status", analysis_id=job["analysis_id"])
    assert job["status"] == "completed", job
    peak = job["tracks"][0]["channels"][0]["peak_dbfs"]
    assert peak is not None, job
    return peak


def test_grid_modulation(rpc, base):
    def add(alias, name, x):
        items = rpc("grid_module_catalog", query=name)["items"]
        definition = next(item for item in items if item["name"] == name)
        return dict(op="add_module", ref=alias, module_uuid=definition["module_uuid"], x=x, y=0)

    def connect(source, target):
        return {"op": "connect", "from": {"module_id": source, "port_id": "OUT"},
                "to": {"module_id": target, "port_id": "IN"}}

    track = rpc("track_add", **base, name="Grid Modulation Track", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    internal = dict(op="set_modulation", source_module_id="$source", target_module_id="$amp",
                    parameter_id="Amplification Amount", depth=0.2)
    graph = rpc("grid_create", **owner, device_type="poly", empty=True, operations=[
        add("$sine", "Sine", 0), add("$amp", "Amplify", 16), add("$audio", "Audio Out", 32),
        add("$value", "Value", 48), add("$source", "Modulator Out", 64),
        connect("$sine", "$amp"), connect("$amp", "$audio"), connect("$value", "$source"),
        dict(op="set_parameter", module_id="$value", parameter_id="Value", value=1),
        dict(op="set_parameter", module_id="$amp", parameter_id="Amplification Amount", value=0.25),
        internal,
    ])
    locator = dict(owner, device_id=graph["device_id"])
    module = graph["module_ids"]
    source = next(item for item in graph["modules"] if item["id"] == module["$source"])
    output, = source["modulation_outputs"]
    mapped, = graph["modulation_routes"]
    assert mapped["source_module_id"] == source["id"] and mapped["source_output_id"] == output["id"], mapped
    assert mapped["target_device_id"] == graph["device_id"] and mapped["target_module_id"] == module["$amp"], mapped
    assert mapped["target_parameter_id"] == internal["parameter_id"] and math.isclose(mapped["depth"], 0.2), mapped

    def edit(*ops, error=None):
        return rpc("grid_edit", **locator, operations=ops, error=error)

    def routes():
        return rpc("grid_get", **locator)["modulation_routes"]

    def undo():
        assert rpc("project_undo", **base, expected_label="Agent: Edit Grid Patch")["undone"]

    rpc("clip_add_notes", **owner, name="Grid Modulation Trigger", start_beat=0, length_beats=2,
        notes=[dict(key=60, start_beat=0, length_beats=1)])
    rpc("track_update", **owner, volume_db=-20)
    internal_peak = grid_modulation_peak(rpc, owner)
    remove_internal = dict(op="delete_modulation", route_id=mapped["id"])
    assert edit(remove_internal)["modulation_routes"] == []
    baseline_peak = grid_modulation_peak(rpc, owner)
    assert internal_peak > baseline_peak + 10, (baseline_peak, internal_peak)
    undo()
    restored, = routes()
    assert math.isclose(restored["depth"], mapped["depth"]) and restored["target_module_id"] == module["$amp"]

    change = dict(internal, source_module_id=source["id"], target_module_id=module["$amp"],
                  output_id=output["id"], depth=0.12)
    updated, = edit(change)["modulation_routes"]
    assert updated["id"] == restored["id"] and math.isclose(updated["depth"], 0.12), updated
    undo()
    assert routes() == [restored]

    grid, = rpc("device_chain_list", **owner)["chain"]["devices"]
    fx = next(chain for chain in grid["chains"] if chain["name"] == "FX")
    tool = rpc("device_add_native", **owner, chain_id=fx["id"], device_name="Tool")
    params = rpc("device_parameters", **owner, device_id=tool["id"])["parameters"]
    gain = next(param["parameter_id"] for param in params if param["name"] == "Gain")
    external = dict(op="set_modulation", source_module_id=source["id"], target_device_id=tool["id"],
                    parameter_id=gain, depth=-0.06)
    sibling = rpc("device_add_native", **owner, device_name="Tool")
    edit(change, dict(external, target_device_id=sibling["id"]), error="does not allow")
    assert routes() == [restored]

    assigned = edit(external)["modulation_routes"]
    native_route = next(route for route in assigned if route["target_device_id"] == tool["id"])
    assert len(assigned) == 2 and native_route["target_parameter_id"] == gain, assigned
    assert math.isclose(native_route["depth"], -0.06), native_route
    external_peak = grid_modulation_peak(rpc, owner)
    assert external_peak < internal_peak - 3, (external_peak, internal_peak)
    assert edit(dict(op="delete_modulation", route_id=native_route["id"]))["modulation_routes"] == [restored]
    undo()
    assert len(routes()) == 2
    print(f"GRID_MODULATION_OK peaks {baseline_peak:.2f}, {internal_peak:.2f}, {external_peak:.2f} dBFS")
    return external_peak


def check_grid_modulation_reopen(rpc, base, external_peak):
    track = next(track for track in rpc("project_get", **base)["tracks"] if track["name"] == "Grid Modulation Track")
    owner = dict(base, track_id=track["id"])
    grid, _ = rpc("device_chain_list", **owner)["chain"]["devices"]
    fx = next(chain for chain in grid["chains"] if chain["name"] == "FX")
    tool, = fx["devices"]
    graph = rpc("grid_get", **owner, device_id=grid["id"])
    modules = {module["name"]: module for module in graph["modules"]}
    routes = {route["target_device_id"]: route for route in graph["modulation_routes"]}
    internal = routes[grid["id"]]
    assert internal["target_module_id"] == modules["Amplify"]["id"]
    assert math.isclose(internal["depth"], 0.2) and math.isclose(routes[tool["id"]]["depth"], -0.06), routes
    assert all(route["source_module_id"] == modules["Modulator Out"]["id"] for route in routes.values()), routes
    assert math.isclose(grid_modulation_peak(rpc, owner), external_peak, abs_tol=0.1)
    print("GRID_MODULATION_REOPEN_OK persisted mappings and audio response")


def slot_modules(rpc, locator):
    """Read a device's slots by key, together with its Grid module list."""
    slots = {slot["slot"]: slot for slot in rpc("device_slots_get", **locator)["slots"]}
    modules = rpc("grid_get", **locator)["modules"]
    return slots, modules


def test_polymer_slots(rpc, base):
    track = rpc("track_add", **base, name="Polymer Slots", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    polymer = rpc("device_add_native", **owner, device_name="Polymer")
    locator = dict(owner, device_id=polymer["id"])
    slots, modules = slot_modules(rpc, locator)
    assert set(slots) == {"oscillator", "filter", "amp_envelope", "filter_envelope"}, slots
    for slot in slots.values():
        assert "layout_error" not in slot, slot
        current, = [choice for choice in slot["choices"] if choice["current"]]
        assert current["module_uuid"] == slot["module_uuid"], slot
    oscillator = slots["oscillator"]
    index = next(i for i, module in enumerate(modules) if module["id"] == oscillator["module_id"])
    wavetable = next(choice for choice in oscillator["choices"] if choice["name"] == "Wavetable")
    assert not wavetable["current"], oscillator
    feeds = {cable["to"]["module_id"] for cable in rpc("grid_get", **locator)["cables"]
             if cable["from"]["module_id"] == oscillator["module_id"]}
    assert feeds, "The stock oscillator should feed Polymer's mixer"

    rpc("device_slot_set", **locator, slot="oscillator", module_uuid=slots["filter"]["module_uuid"],
        error="not available")
    rpc("grid_edit", **locator, operations=[{"op": "remove_module", "module_id": slots["filter"]["module_id"]}],
        error="device_slot_set")
    assert slot_modules(rpc, locator) == (slots, modules)

    changed = rpc("device_slot_set", **locator, slot="oscillator", module_uuid=wavetable["module_uuid"])
    after = {slot["slot"]: slot for slot in changed["slots"]}["oscillator"]
    assert after["module_uuid"] == wavetable["module_uuid"] and after["name"] == "Wavetable", after
    slots_after, modules_after = slot_modules(rpc, locator)
    assert len(modules_after) == len(modules), (len(modules), len(modules_after))
    assert modules_after[index]["id"] == after["module_id"], modules_after[index]
    assert modules_after[index]["module_uuid"] == wavetable["module_uuid"], modules_after[index]
    assert [module["module_uuid"] for i, module in enumerate(modules_after) if i != index] == [
        module["module_uuid"] for i, module in enumerate(modules) if i != index]
    assert all("layout_error" not in slot for slot in slots_after.values()), slots_after
    graph = rpc("grid_get", **locator)
    assert {cable["to"]["module_id"] for cable in graph["cables"]
            if cable["from"]["module_id"] == after["module_id"]} == feeds, graph["cables"]
    unchanged = rpc("device_slot_set", **locator, slot="oscillator", module_uuid=wavetable["module_uuid"])
    assert {slot["slot"]: slot for slot in unchanged["slots"]}["oscillator"]["module_id"] == after["module_id"]

    label = rpc("project_history_get", **base)["undo"]["label"]
    assert rpc("project_undo", **base, expected_label=label)["undone"]
    restored, _ = slot_modules(rpc, locator)
    assert restored["oscillator"]["module_uuid"] == oscillator["module_uuid"], restored["oscillator"]
    redo_label = rpc("project_history_get", **base)["redo"]["label"]
    assert rpc("project_redo", **base, expected_label=redo_label)["redone"]
    redone, modules_redone = slot_modules(rpc, locator)
    assert redone["oscillator"]["module_uuid"] == wavetable["module_uuid"], redone["oscillator"]
    assert modules_redone[index]["module_uuid"] == wavetable["module_uuid"]

    rpc("clip_add_notes", **owner, name="Polymer Slot Note", start_beat=0, length_beats=2,
        notes=[dict(key=57, start_beat=0, length_beats=1)])
    peak = grid_modulation_peak(rpc, owner)
    assert peak > -40, peak
    print(f"POLYMER_SLOTS_OK oscillator Wavetable at module index {index}, undo label {label!r}, "
          f"rendered peak {peak:.2f} dBFS", flush=True)
    return index, wavetable["module_uuid"], peak


def test_effect_slots(rpc, base, wav):
    """Switch every slot of Filter+ and Sweep and render each effect on a test tone."""
    expected = {}
    for device_name, changes in (("Filter+", {"filter": "SVF", "shaper": "Saturator"}),
                                 ("Sweep", {"filter_a": "Sallen-Key", "filter_b": "Comb", "shaper": "Wavefolder"})):
        track = rpc("track_add", **base, name=f"{device_name} Slots", kind="audio")["id"]
        owner = dict(base, track_id=track)
        rpc("clip_import_audio", **owner, name="Slot Tone", start_beat=0, path=str(wav))
        device = rpc("device_add_native", **owner, device_name=device_name)
        locator = dict(owner, device_id=device["id"])
        slots, modules = slot_modules(rpc, locator)
        assert set(slots) == set(changes), (device_name, slots)
        assert all("layout_error" not in slot for slot in slots.values()), slots
        positions = {key: next(i for i, module in enumerate(modules) if module["id"] == slot["module_id"])
                     for key, slot in slots.items()}
        rpc("grid_edit", **locator, operations=[{"op": "remove_module", "module_id": slots["shaper"]["module_id"]}],
            error="device_slot_set")
        wrong = next(key for key in slots if key != "shaper")
        rpc("device_slot_set", **locator, slot="shaper", module_uuid=slots[wrong]["module_uuid"], error="not available")
        rpc("device_slot_set", **locator, slot="oscillator", module_uuid=slots[wrong]["module_uuid"], error="slots are")
        for key, name in changes.items():
            uuid = next(choice["module_uuid"] for choice in slots[key]["choices"] if choice["name"] == name)
            rpc("device_slot_set", **locator, slot=key, module_uuid=uuid)
        after, modules_after = slot_modules(rpc, locator)
        assert len(modules_after) == len(modules), (device_name, len(modules), len(modules_after))
        for key, name in changes.items():
            current, = [choice["name"] for choice in after[key]["choices"] if choice["current"]]
            assert current == name and "layout_error" not in after[key], after[key]
            assert modules_after[positions[key]]["id"] == after[key]["module_id"], (device_name, key)
        peak = grid_modulation_peak(rpc, owner)
        assert peak > -40, (device_name, peak)
        expected[device_name] = ({key: after[key]["module_uuid"] for key in changes}, positions, peak)
        print(f"DEVICE_SLOTS_OK {device_name} {changes} at {positions}, rendered peak {peak:.2f} dBFS", flush=True)
    return expected


def check_effect_slots_reopen(rpc, base, expected):
    tracks = {track["name"]: track["id"] for track in rpc("project_get", **base)["tracks"]}
    for device_name, (uuids, positions, peak) in expected.items():
        owner = dict(base, track_id=tracks[f"{device_name} Slots"])
        device, = rpc("device_chain_list", **owner)["chain"]["devices"]
        slots, modules = slot_modules(rpc, dict(owner, device_id=device["id"]))
        for key, uuid in uuids.items():
            assert slots[key]["module_uuid"] == uuid and modules[positions[key]]["module_uuid"] == uuid, (device_name, key)
        assert math.isclose(grid_modulation_peak(rpc, owner), peak, abs_tol=0.5), device_name
    print("DEVICE_SLOTS_REOPEN_OK Filter+ and Sweep slot modules, positions and audio", flush=True)


def check_polymer_slots_reopen(rpc, base, index, module_uuid, peak):
    track = next(track for track in rpc("project_get", **base)["tracks"] if track["name"] == "Polymer Slots")
    owner = dict(base, track_id=track["id"])
    polymer, = rpc("device_chain_list", **owner)["chain"]["devices"]
    slots, modules = slot_modules(rpc, dict(owner, device_id=polymer["id"]))
    assert slots["oscillator"]["module_uuid"] == module_uuid and modules[index]["module_uuid"] == module_uuid
    assert all("layout_error" not in slot for slot in slots.values()), slots
    assert math.isclose(grid_modulation_peak(rpc, owner), peak, abs_tol=0.5)
    print("POLYMER_SLOTS_REOPEN_OK slot module, position and audio after reopening", flush=True)


def test_grid(rpc, base, out):
    def endpoint(module, port):
        return {"module_id": module, "port_id": port}

    def cable(source, target):
        return {"from": endpoint(source, "OUT"), "to": endpoint(target, "IN")}

    def set_parameter(module, parameter, value):
        return {"op": "set_parameter", "module_id": module, "parameter_id": parameter, "value": value}

    track = rpc("track_add", **base, name="Grid Bridge", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    layer_device = rpc("device_add_native", **owner, device_name="Instrument Layer")["id"]
    layer = rpc("device_chain_add", **owner, device_id=layer_device, name="Grid Voice")
    destination = dict(owner, chain_id=layer["id"])
    rpc("grid_get", **owner, device_id=layer_device, error="Grid module canvas")
    for device_type, expected in (("fx", {"Audio In", "Audio Out"}), ("note", {"Note In", "Note Out"})):
        factory = rpc("grid_create", **destination, device_type=device_type)
        assert {module["name"] for module in factory["modules"]} == expected and factory["cables"]
        assert rpc("project_undo", **base, expected_label="Agent: Create Grid Patch")["undone"]

    modules = [("$osc", "Sine", -8), ("$filter", "Low-pass", -3),
               ("$env", "ADSR", 1), ("$out", "Audio Out", 5)]
    operations = []
    for alias, name, x in modules:
        catalog = rpc("grid_module_catalog", query=name)
        module_type = next(entry["module_uuid"] for entry in catalog["items"] if entry["name"] == name)
        operations.append({"op": "add_module", "ref": alias, "module_uuid": module_type, "x": x, "y": -1})
    operations += [{"op": "connect", **cable(modules[i][0], modules[i + 1][0])} for i in range(3)]
    operations.append(set_parameter("$filter", "Cutoff Frequency", 0.8))

    invalid_port = {"op": "connect", "from": endpoint("$osc", "missing-port"), "to": endpoint("$filter", "IN")}
    rpc("grid_create", **destination, device_type="poly", empty=True, operations=operations + [invalid_port],
        error="No Grid port matches")
    assert rpc("device_chain_list", **owner)["chain"]["devices"][0]["chains"][0]["devices"] == []
    rpc("grid_create", **destination, device_type="poly", empty=True, operations=operations)
    assert rpc("project_undo", **base, expected_label="Agent: Create Grid Patch")["undone"]
    assert rpc("device_chain_list", **owner)["chain"]["devices"][0]["chains"][0]["devices"] == []
    created = rpc("grid_create", **destination, device_type="poly", name="Grid Test Voice",
                  empty=True, operations=operations)
    locator = dict(owner, device_id=created["device_id"])
    osc, filt, env, audio_out = (created["module_ids"][entry[0]] for entry in modules)

    def edit(*ops, **options):
        return rpc("grid_edit", **locator, operations=list(ops), **options)

    def read():
        return rpc("grid_get", **locator)

    original = read()
    assert [(module["name"], module["x"], module["y"]) for module in original["modules"]] == [
        (name, x, -1) for _, name, x in modules]
    assert original["cables"] == [cable(osc, filt), cable(filt, env), cable(env, audio_out)]
    move = {"op": "move_module", "module_id": filt, "x": -4, "y": 2}
    replacement = {"op": "connect", **cable(osc, env)}
    edit(move, replacement, error="already connected")
    assert read() == original
    edit(dict(move, x=1, y=-1), error="overlaps")
    edit(move, set_parameter(env, "Model", 999), error="must be between")
    assert read() == original
    changed = edit(move, dict(replacement, replace=True),
                   set_parameter(filt, "Cutoff Frequency", 0.6),
                   set_parameter(env, "Model", 2), set_parameter(env, "Gate on Notes", False))
    assert changed["cables"] == [cable(osc, filt), cable(osc, env), cable(env, audio_out)]
    selected = next(module for module in changed["modules"] if module["id"] == filt)
    assert (selected["x"], selected["y"]) == (-4, 2)
    assert math.isclose(next(p["value"] for p in selected["parameters"] if p["id"] == "Cutoff Frequency"), 0.6)
    envelope = {p["id"]: p for module in changed["modules"] if module["id"] == env for p in module["parameters"]}
    assert envelope["Gate on Notes"]["value"] is False
    assert envelope["Model"]["choices"][envelope["Model"]["value"]] == "Digital"
    assert rpc("project_undo", **base, expected_label="Agent: Edit Grid Patch")["undone"]
    assert read() == original
    disconnected = edit({"op": "disconnect", "to": endpoint(filt, "IN")})
    assert cable(osc, filt) not in disconnected["cables"]
    assert rpc("project_undo", **base, expected_label="Agent: Edit Grid Patch")["undone"]
    assert read() == original
    batch = [{"tool": "grid_edit", "arguments": {"track_id": track, "device_id": locator["device_id"],
                                                "operations": [{"op": "remove_module", "module_id": filt}]}}]
    deleted = rpc("project_edit_batch", **base, label="Remove Grid Filter", operations=batch)["results"][0]
    assert [module["id"] for module in deleted["modules"]] == [osc, env, audio_out]
    assert deleted["cables"] == [cable(osc, env), cable(env, audio_out)]
    assert rpc("project_undo", **base, expected_label="Agent: Remove Grid Filter")["undone"]
    assert grid_signature(read()) == grid_signature(original)

    rpc("clip_add_notes", **owner, name="Grid Voice Note", start_beat=2, length_beats=2,
        notes=[{"key": 60, "start_beat": 0, "length_beats": 1.5, "velocity": 0.75}])
    job = rpc("project_export_audio", **base, mode="stems", track_ids=[track], output_dir=str(out / "Grid Stem"),
              start_beat=2, end_beat=4, bit_depth=16)
    deadline = time.monotonic() + 30
    while job["status"] == "running" and time.monotonic() < deadline:
        time.sleep(0.25)
        job = rpc("project_export_status", export_id=job["export_id"])
    assert job["status"] == "completed", job
    with wave.open(job["files"][0]["path"], "rb") as source:
        frames = source.readframes(source.getnframes())
        assert source.getsampwidth() == 2 and max(abs(sample) for sample, in struct.iter_unpack("<h", frames)) > 1000
    print("GRID_OK Poly/FX/Note, nested chain, graph, scalar writes, Undo, rollback and audible stem", flush=True)
    return grid_signature(read())


def check_grid_persistence(rpc, track, expected):
    parent, = rpc("device_chain_list", track_id=track)["chain"]["devices"]
    voice, = parent["chains"][0]["devices"]
    assert voice["name"] == "Grid Test Voice"
    actual = grid_signature(rpc("grid_get", track_id=track, device_id=voice["id"]))
    assert actual == expected, (actual, expected)
    print("GRID_REOPEN_OK modules, layout, parameters and cables", flush=True)


def check_device_chains(rpc, track, preset):
    locator = {"track_id": track}
    parent, = rpc("device_chain_list", **locator)["chain"]["devices"]
    by_name = {chain["name"]: chain for chain in parent["chains"]}
    voices, spare = by_name["Voices"], by_name["Spare"]
    assert [device["name"] for device in voices["devices"]] == ["Ladder", "Polymer"]
    fx = next(chain for chain in voices["devices"][1]["chains"] if chain["name"] == "FX")
    assert [device["name"] for device in fx["devices"]] == ["Tool"]
    assert spare["devices"][0]["name"] == "Tool" and len(spare["devices"]) >= (2 if preset else 1)
    filter_id = voices["devices"][0]["id"]
    for loader, depth in (({"device_id": filter_id}, 0.25), ({}, -0.1)):
        lfo, = rpc("modulator_list", **locator, **loader)["modulators"]
        output, = lfo["outputs"]
        route, = output["routes"]
        assert route["target_device_id"] == filter_id and route["target_parameter"] == "Filter Frequency"
        assert math.isclose(route["depth"], depth, abs_tol=1e-7)
    result = rpc("device_parameter_get", **locator, device_id=filter_id, parameter_id="FREQUENCY", kind="double")
    assert math.isclose(result["value"], 0.56, abs_tol=1e-7)


def automation_snapshot(rpc, track, lane_id):
    locator = {"track_id": track, "lane_id": lane_id}
    lane = next(lane for lane in rpc("automation_list", track_id=track)["lanes"] if lane["id"] == lane_id)

    def curve(**clip_selector):
        return [{k: v for k, v in point.items() if k != "id"}
                for point in rpc("automation_get_points", **locator, **clip_selector)["points"]]

    return (
        curve(),
        [({k: v for k, v in clip.items() if k not in ("id", "source_clip_id")},
          curve(automation_clip_id=clip["id"])) for clip in lane["automation_clips"]],
    )


def test_absolute_migration(rpc, base):
    track = rpc("track_add", **base, name="Migrated Absolute", kind="instrument")["id"]
    owner = dict(base, track_id=track)
    target = dict(owner, mixer_parameter="pan")
    arranger = rpc("clip_add_notes", **owner, name="Absolute Arranger", start_beat=4, length_beats=4, notes=[])
    scene = rpc("scene_add", **base, name="Migrated Absolute")["scene_index"]
    launcher = rpc("clip_add_notes", **owner, name="Absolute Launcher", scene_index=scene, length_beats=4, notes=[])
    rpc("clip_trim", **owner, clip_id=arranger["id"], start_beat=4.5)
    old = rpc("automation_set_point", **target, beat=0, value=0.41, interpolation="hold")["lane_id"]
    rpc("automation_set_point", **target, beat=12, value=0.83, curve=-0.4)
    for location in ({"clip_id": arranger["id"]}, {"clip_id": launcher["id"], "scene_index": scene}):
        rpc("automation_set_point", **target, **location, beat=1, value=0.14, curve=0.6)
        rpc("automation_set_point", **target, **location, beat=2.5, value=0.92, interpolation="hold")
    route = "automation_create_relative_route"
    add = rpc(route, **target, mode="additive")
    rpc("automation_set_point", **target, mode="additive", clip_id=arranger["id"], beat=1, relative_value=-0.2)
    expected = automation_snapshot(rpc, track, old)
    added = automation_snapshot(rpc, track, add["lane_id"])
    setup = rpc(route, **target, mode="multiplicative")
    assert setup["created"] and setup["base_lane_id"] != old
    assert rpc(route, **target, mode="multiplicative") == dict(setup, created=False)
    lanes = rpc("automation_list", track_id=track)["lanes"]
    assert {lane["id"] for lane in lanes} == {add["lane_id"], setup["lane_id"], setup["base_lane_id"]}
    assert automation_snapshot(rpc, track, add["lane_id"]) == added
    base_lane = next(lane for lane in lanes if lane["id"] == setup["base_lane_id"])
    assert {clip["source_clip_id"] for clip in base_lane["automation_clips"]} == {arranger["id"], launcher["id"]}
    check_migrated_absolute(rpc, track, expected)

    volume = dict(owner, mixer_parameter="volume")
    rpc("automation_set_point", **volume, beat=0, value=0.41)
    gain = rpc(route, **volume, mode="multiplicative")["base_lane_id"]
    migrated, = rpc("automation_get_points", track_id=track, lane_id=gain)["points"]
    assert math.isclose(migrated["value"], 0.705, abs_tol=1e-7), migrated
    written = rpc("automation_set_point", **volume, mode="absolute", beat=12, value=0.82)
    assert written["lane_id"] == gain
    assert math.isclose(written["point"]["value"], 0.91, abs_tol=1e-7), written
    assert len(rpc("automation_list", track_id=track)["lanes"]) == 5
    print("ABSOLUTE_MIGRATION_OK Arranger, Launcher and parameter-based writes", flush=True)
    return expected


def check_migrated_absolute(rpc, track, expected):
    base_lane = next(lane for lane in rpc("automation_list", track_id=track)["lanes"]
                     if lane["name"] == "Pan/Abs")
    actual_track, actual_clips = automation_snapshot(rpc, track, base_lane["id"])
    expected_track, expected_clips = expected
    assert [info for info, _ in actual_clips] == [info for info, _ in expected_clips], (actual_clips, expected_clips)
    for actual, before in zip([actual_track, *(curve for _, curve in actual_clips)],
                              [expected_track, *(curve for _, curve in expected_clips)], strict=True):
        for point, old in zip(actual, before, strict=True):
            assert math.isclose(point["value"], old["value"], abs_tol=1e-7), (point, old)
            assert {k: v for k, v in point.items() if k != "value"} == {k: v for k, v in old.items() if k != "value"}


def check_restored_fresh_relative(rpc, track):
    lanes = rpc("automation_list", track_id=track)["lanes"]
    pending = {(parameter, mode) for parameter in ("Pan", "Output")
               for mode in ("additive", "multiplicative")}
    for lane in lanes:
        key = (lane["parameter_name"], lane["mode"])
        if key not in pending:
            continue
        pending.remove(key)
        clip, = lane["automation_clips"]
        point, = rpc("automation_get_points", track_id=track, lane_id=lane["id"],
                     mode=lane["mode"], automation_clip_id=clip["id"])["points"]
        assert point["beat"] == 1.5
        assert math.isclose(point["relative_value"], -0.2 if key[1] == "additive" else 0.65, abs_tol=1e-7)
    assert not pending, pending


def test_relative_automation(rpc, wait_for_project, fixture, out):
    """Open a copy of a Bitwig 5 project with both relative Volume curves in Launcher scene 1."""
    def open_project(path):
        before = rpc("bridge_status")["project_id"]
        assert rpc("project_open", path=str(path))["opened"]
        return wait_for_project(lambda state: state["project_id"] != before)

    def relative_lanes(track_id):
        lanes = rpc("automation_list", track_id=track_id)["lanes"]
        return {lane["mode"]: lane for lane in lanes if lane["mode"] != "absolute"}

    def point_matches(point, beat, relative_value, offset):
        assert point["beat"] == beat, point
        assert math.isclose(point["relative_value"], relative_value, abs_tol=1e-7), point
        assert math.isclose(point["value"], relative_value + offset, abs_tol=1e-7), point

    name = f"Agent Relative {uuid4().hex[:8]}"
    fixture = fixture.resolve()
    legacy = out / f"{name} Original" / fixture.name
    shutil.copytree(fixture.parent, legacy.parent)
    project = open_project(legacy)
    keys = next(track["id"] for track in project["tracks"] if track["name"] == "Inst 1")
    base = {"project_id": project["project_id"], "track_id": keys}
    lanes = relative_lanes(keys)
    assert set(lanes) == {"additive", "multiplicative"}, lanes
    arranger = rpc("clip_add_notes", **base, start_beat=16, length_beats=4,
                   name="Relative Arranger", notes=[])
    expected = {}
    for mode, value, offset in (("additive", -0.2, 0.5), ("multiplicative", 0.65, 0)):
        lane = lanes[mode]
        assert lane["parameter_name"] == "Volume", lane
        clip = next(item for item in lane["automation_clips"] if item["scene_index"] == 0)
        ls = {"track_id": keys, "lane_id": lane["id"], "mode": mode, "automation_clip_id": clip["id"]}
        before = rpc("automation_get_points", **ls)["points"]
        assert len(before) == 1
        # The Bitwig 5 fixture has a positive additive point at beat 1 and a
        # multiplicative point below unity at beat 2. Read using both selectors.
        assert before[0]["beat"] == (1 if mode == "additive" else 2)
        assert 0 < before[0]["relative_value"] < (0.5 if mode == "additive" else 1)
        by_source = rpc("automation_get_points", track_id=keys, lane_id=lane["id"],
                        clip_id=clip["source_clip_id"], scene_index=0, mode=mode)
        assert by_source["points"] == before

        stamp = {"project_id": base["project_id"]}
        wrong_mode = "multiplicative" if mode == "additive" else "additive"
        rpc("automation_set_point", **stamp, **dict(ls, mode=wrong_mode), beat=0.5,
            relative_value=value, error=f"lane has mode {mode}")
        rpc("automation_set_point", **stamp, **ls, beat=0.5, relative_value=1.01, error="relative_value must be")
        p = rpc("automation_set_point", **stamp, **ls, beat=0.5, relative_value=value, curve=0.3)["point"]
        point_matches(p, 0.5, value, offset)
        moved = rpc("automation_move_point", **stamp, **ls, point_id=p["id"], beat=0.75)["point"]
        assert moved["id"] == p["id"] and moved["curve"] == p["curve"]
        point_matches(moved, 0.75, value, offset)
        assert rpc("automation_get_points", **ls)["points"] == [moved, *before]
        rpc("automation_delete_point", **stamp, **ls, point_id=p["id"])
        assert rpc("automation_get_points", **ls)["points"] == before

        created = rpc("automation_set_point", **base, clip_id=arranger["id"], mixer_parameter="volume",
                      mode=mode, beat=1.25, relative_value=value)
        assert created["lane_id"] == lane["id"] and created["mode"] == mode
        point_matches(created["point"], 1.25, value, offset)
        expected[mode] = (before[0], value, offset)

    saved = Path(rpc("project_save_as", project_id=base["project_id"], path=str(out / f"{name}.bwproject"))["path"])
    reopened = out / f"{name} Copy"
    shutil.copytree(saved.parent, reopened)
    restored = open_project(reopened / saved.name)
    keys = next(track["id"] for track in restored["tracks"] if track["name"] == "Inst 1")
    restored_lanes = relative_lanes(keys)
    assert set(restored_lanes) == set(expected)
    for mode, lane in restored_lanes.items():
        before, value, offset = expected[mode]
        assert {item["view"] for item in lane["automation_clips"]} == {"arranger", "launcher"}
        for clip in lane["automation_clips"]:
            points = rpc("automation_get_points", track_id=keys, lane_id=lane["id"],
                         automation_clip_id=clip["id"], mode=mode)["points"]
            assert len(points) == 1
            if clip["view"] == "arranger":
                point_matches(points[0], 1.25, value, offset)
            else:
                point_matches(points[0], before["beat"], before["relative_value"], offset)
    print("RELATIVE_AUTOMATION_OK migrated Launcher curves and new Arranger curves", flush=True)


def test_clip_edits(rpc, base, wav, preset):
    source = rpc("track_add", **base, name="Edit Source", kind="instrument")["id"]
    target = rpc("track_add", **base, name="Edit Target", kind="instrument")["id"]
    notes = [
        {"key": 60, "start_beat": 0, "length_beats": 1},
        {"key": 60, "start_beat": 2, "length_beats": 1},
        {"key": 70, "start_beat": 4, "length_beats": 1},
    ]
    clip = rpc("clip_add_notes", **base, track_id=source, name="Surgery", start_beat=16, length_beats=8, notes=notes)
    locator = {"track_id": source, "clip_id": clip["id"]}
    original = rpc("clip_get", **locator)["events"]
    first, second, third = original
    rpc("clip_edit_notes", **base, **locator, updates=[{"note_id": second["id"], "start_beat": 0.5}],
        error="would overlap a note")
    rpc("clip_edit_notes", **base, **locator, delete_note_ids=[third["id"], "missing"], error="No note matches")
    assert rpc("clip_get", **locator)["events"] == original
    result = rpc("clip_edit_notes", **base, **locator,
                 updates=[{"note_id": second["id"], "key": 64, "channel": 3, "start_beat": 1.25,
                           "length_beats": 0.5, "release_velocity": 0.34}],
                 delete_note_ids=[third["id"]])
    assert (result["updated"], result["deleted"], result["event_count"]) == (1, 1, 2)
    untouched, changed = rpc("clip_get", **locator)["events"]
    assert untouched == first
    assert changed["id"] == second["id"]
    assert (changed["key"], changed["channel"], changed["start_beat"], changed["length_beats"]) == (64, 3, 1.25, 0.5)
    assert abs(changed["release_velocity"] - 0.34) < 0.001

    scene = rpc("scene_add", **base, name="Note edits")["scene_index"]
    launcher = rpc("clip_add_notes", **base, track_id=source, name="Launcher Edits", scene_index=scene,
                   length_beats=8, notes=notes)
    launcher_locator = {"track_id": source, "clip_id": launcher["id"], "scene_index": scene}
    launcher_notes = rpc("clip_get", **launcher_locator)["events"]
    rpc("clip_edit_notes", **base, **launcher_locator, delete_note_ids=[launcher_notes[0]["id"]],
        updates=[{"note_id": launcher_notes[1]["id"], "key": 61}])
    assert [note["key"] for note in rpc("clip_get", **launcher_locator)["events"]] == [61, 70]

    assert rpc("clip_move", **base, **locator, start_beat=12)["start_beat"] == 12
    rpc("clip_add_notes", **base, track_id=target, name="Occupied", start_beat=4, length_beats=4, notes=[])
    rpc("clip_move", **base, **locator, start_beat=4, destination_track_id=target, error="overlaps")
    assert rpc("clip_get", **locator)["start_beat"] == 12
    moved = rpc("clip_move", **base, **locator, start_beat=8, destination_track_id=target)
    assert moved["id"] == clip["id"] and moved["track_id"] == target
    assert rpc("clips_list", track_id=source)["total"] == 0
    locator["track_id"] = target
    trimmed = rpc("clip_trim", **base, **locator, start_beat=8.5, end_beat=14)
    assert (trimmed["start_beat"], trimmed["length_beats"], trimmed["play_start_beat"]) == (8.5, 5.5, 0.5)
    split = rpc("clip_split", **base, **locator, at_beat=9.5)
    assert split["left"]["id"] == clip["id"] and split["left"]["length_beats"] == 1
    assert split["right"]["id"] != clip["id"] and split["right"]["play_start_beat"] == 1.5
    assert rpc("clip_get", track_id=target, clip_id=split["right"]["id"])["events"][1]["key"] == 64

    audio = rpc("track_add", **base, name="Audio Edit Source", kind="audio")["id"]
    hybrid = rpc("track_add", **base, name="Audio Edit Target", kind="hybrid")["id"]
    clip = rpc("clip_import_audio", **base, track_id=audio, start_beat=0, path=str(wav))
    rpc("clip_move", **base, track_id=audio, clip_id=clip["id"], start_beat=4, destination_track_id=hybrid)
    locator = {"track_id": hybrid, "clip_id": clip["id"]}
    trimmed = rpc("clip_trim", **base, **locator, start_beat=4.25, end_beat=5.5)
    assert trimmed["length_beats"] == 1.25 and trimmed["play_start_beat"] == 0.25
    split = rpc("clip_split", **base, **locator, at_beat=4.75)
    right = rpc("clip_get", track_id=hybrid, clip_id=split["right"]["id"])
    assert right["start_beat"] == 4.75 and right["length_beats"] == 0.75 and right["play_start_beat"] == 0.75
    assert Path(right["events"][0]["path"]).resolve() == wav

    rpc("device_load_preset", **base, track_id=source, path=str(wav), error="existing .bwpreset file")
    if preset:
        loaded = rpc("device_load_preset", **base, track_id=source, path=str(preset.resolve()))["devices"]
        assert loaded and all(device["id"] for device in loaded)
        assert rpc("track_get", track_id=source)["devices"] == loaded
    print(f"CLIP_EDITS_OK preset={'loaded' if preset else 'unavailable'}", flush=True)


def mcp_call(command, tool, *, error=None, **arguments):
    requests = [
        {"jsonrpc": "2.0", "method": "initialize", "id": 1,
         "params": {"protocolVersion": "2025-11-25", "capabilities": {},
                    "clientInfo": {"name": "bridge-smoke", "version": "1"}}},
        {"jsonrpc": "2.0", "method": "notifications/initialized"},
        {"jsonrpc": "2.0", "method": "tools/call", "id": 2,
         "params": {"name": tool, "arguments": arguments}},
    ]
    run = subprocess.run([*command, "mcp"], input="\n".join(map(json.dumps, requests)) + "\n",
                         encoding="utf-8", capture_output=True, check=True, timeout=65)
    reply = json.loads(run.stdout.splitlines()[-1])["result"]
    if error:
        assert reply["isError"] and error in str(reply["content"]), (tool, reply)
        return None
    assert not reply.get("isError"), (tool, reply)
    return reply["structuredContent"]


def test_clip_render(rpc, base, wav):
    activate_test_engine(rpc, base)
    make_audio(wav)
    audio = rpc("track_add", **base, name="Render Audio", kind="audio")["id"]
    instrument = rpc("track_add", **base, name="Render Instrument", kind="hybrid")["id"]
    rpc("device_add_native", **base, track_id=instrument, device_name="Polymer")

    def add_note(start, key):
        clip = rpc("clip_add_notes", **base, track_id=instrument, name=f"Note {key}", start_beat=start,
                   length_beats=2, notes=[{"key": key, "start_beat": 0.25, "length_beats": 1}])
        return {"track_id": instrument, "clip_id": clip["id"]}

    def add_audio(start):
        clip = rpc("clip_import_audio", **base, track_id=audio, name=f"Audio {start}",
                   start_beat=start, path=str(wav))
        return {"track_id": audio, "clip_id": clip["id"]}

    def latest():
        return rpc("project_history_get", **base)["undo"]

    def topology(track):
        return [(clip["start_beat"], clip["length_beats"], clip["kind"])
                for clip in rpc("clips_list", **base, track_id=track)["items"]]

    def contents(clip):
        return rpc("clip_get", **base, track_id=clip["track_id"], clip_id=clip["id"])["events"]

    notes = [add_note(4, 60), add_note(8, 67)]
    audio_clips = [add_audio(4), add_audio(10)]
    intervening = add_audio(7)
    before = latest()
    rpc("clip_consolidate", **base, clips=notes + audio_clips, error="unselected clip")
    assert latest() == before
    assert topology(instrument) == [(4, 2, "notes"), (8, 2, "notes")]
    rpc("clip_delete", **base, **intervening)
    prior = latest()
    rpc("project_edit_batch", **base, operations=[
        {"tool": "clip_consolidate", "arguments": {"clips": notes}},
        {"tool": "clip_consolidate", "arguments": {"clips": []}},
    ], error="Choose at least one clip")
    assert latest() == prior and topology(instrument) == [(4, 2, "notes"), (8, 2, "notes")]
    notes = [{"track_id": instrument, "clip_id": item["id"]}
             for item in rpc("clips_list", **base, track_id=instrument)["items"]]

    combined = rpc("clip_consolidate", **base, clips=[notes[1], audio_clips[0], notes[0], audio_clips[1]])["clips"]
    assert len(combined) == 2
    clip, audio_clip = combined
    assert (clip["track_id"], clip["start_beat"], clip["length_beats"], clip["kind"]) == (instrument, 4, 6, "notes")
    assert set(clip["source_clip_ids"]) == {source["clip_id"] for source in notes}
    assert [(note["key"], note["start_beat"] - clip["play_start_beat"])
            for note in contents(clip)] == [(60, 0.25), (67, 4.25)]
    assert (audio_clip["track_id"], audio_clip["start_beat"], audio_clip["length_beats"], audio_clip["kind"]) == (audio, 4, 8, "audio")
    assert [event["start_beat"] - audio_clip["play_start_beat"] for event in contents(audio_clip)] == [0, 6]
    consolidated = latest()
    rpc("project_undo", **base, expected_step_id=consolidated["id"])
    assert latest() == prior
    assert topology(instrument) == [(4, 2, "notes"), (8, 2, "notes")]
    assert topology(audio) == [(4, 2, "audio"), (10, 2, "audio")]
    rpc("project_redo", **base, expected_step_id=consolidated["id"])
    assert topology(instrument) == [(4, 6, "notes")] and topology(audio) == [(4, 8, "audio")]

    prior = latest()
    combined = [dict(rpc("clips_list", **base, track_id=track)["items"][0], track_id=track)
                for track in (instrument, audio)]
    locators = [{"track_id": item["track_id"], "clip_id": item["id"]} for item in combined]
    rpc("clip_bounce_in_place", **base, clips=[locators[0], locators[0]], error="unique")
    rpc("clip_bounce_in_place", **base, clips=[locators[0], dict(locators[1], clip_id="stale")],
        error="No clip matches")
    assert latest() == prior
    bounced = rpc("clip_bounce_in_place", **base, clips=locators)
    assert bounced["bounce_point"] == "pre_fx"
    assert len(bounced["clips"]) == 2
    for item, source in zip(bounced["clips"], combined):
        assert item["kind"] == "audio" and item["id"] != source["id"]
        assert item["source_clip_ids"] == [source["id"]]
        assert (item["track_id"], item["start_beat"], item["length_beats"]) == (
            source["track_id"], source["start_beat"], source["length_beats"])
        require_bounce_signal(Path(contents(item)[0]["path"]), wav)
    step = latest()
    rpc("project_undo", **base, expected_step_id=step["id"])
    assert latest() == prior
    assert topology(instrument) == [(4, 6, "notes")]
    restored_audio = rpc("clips_list", **base, track_id=audio)["items"][0]
    assert len(contents(dict(restored_audio, track_id=audio))) == 2
    rpc("project_redo", **base, expected_step_id=step["id"])
    assert topology(instrument) == [(4, 6, "audio")]

    for tap, starts in (("pre_fader", (16, 18)), ("post_fader", (22,))):
        sources = [add_audio(start) for start in starts]
        result = rpc("clip_bounce_in_place", **base, clips=sources, bounce_point=tap)
        assert result["bounce_point"] == tap and len(result["clips"]) == len(starts)
        for rendered, start in zip(result["clips"], starts):
            assert (rendered["start_beat"], rendered["length_beats"], rendered["kind"]) == (start, 2, "audio")
            require_bounce_signal(Path(contents(rendered)[0]["path"]), wav)

    print("CLIP_RENDER_OK note and audio bounce at three render taps, consolidate across tracks, native Undo/Redo", flush=True)
    return {"Render Instrument": topology(instrument), "Render Audio": topology(audio)}


def test_launcher_clip_bounce(rpc, base, wav):
    synth_name, audio_name = "Launcher Bounce Synth", "Launcher Bounce Audio"
    synth = rpc("track_add", **base, name=synth_name, kind="instrument")["id"]
    audio = rpc("track_add", **base, name=audio_name, kind="audio")["id"]
    rpc("device_add_native", **base, track_id=synth, device_name="Polymer")
    first, spare, last = [
        rpc("scene_add", **base, name=f"Launcher Bounce {index}")["scene_index"] for index in range(3)
    ]

    def note(scene, key):
        where = dict(base, track_id=synth, scene_index=scene)
        clip = rpc("clip_add_notes", **where, name=f"Launch Note {key}", length_beats=2, notes=[
            {"key": key, "start_beat": 0.25, "length_beats": 1},
        ])
        return {"track_id": synth, "scene_index": scene, "clip_id": clip["id"]}

    def sample(scene):
        clip = rpc("clip_import_audio", **base, track_id=audio, scene_index=scene, path=str(wav))
        return {"track_id": audio, "scene_index": scene, "clip_id": clip["id"]}

    def clip_at(track, scene):
        locator = dict(base, track_id=track, scene_index=scene)
        slot = rpc("launcher_slot_get", **locator)
        return rpc("clip_get", **locator, clip_id=slot["clip_id"]) if slot["clip_id"] else None

    def latest():
        return rpc("project_history_get", **base)["undo"]

    a = note(first, 60)
    unchanged = note(spare, 64)
    b = note(last, 67)
    c = sample(first)
    before = latest()
    bounce = "clip_bounce_in_place"
    rpc(bounce, **base, clips=[a, dict(b, scene_index=first)], error="No clip matches")
    rpc(bounce, **base, clips=[a, dict(c, scene_index=last)], error="No clip matches")
    rpc(bounce, **base, clips=[a, a], error="unique")
    rpc(bounce, **base, clips=[a, dict(track_id=audio, clip_id=c["clip_id"])], error="one view")
    assert latest() == before
    assert clip_at(synth, first)["id"] == a["clip_id"] and clip_at(audio, first)["id"] == c["clip_id"]

    input_clips = [b, c, a]
    result = rpc(bounce, **base, clips=input_clips)
    assert result["bounce_point"] == "pre_fx" and len(result["clips"]) == 3
    for item, source in zip(result["clips"], input_clips):
        assert item["source_clip_ids"] == [source["clip_id"]] and item["id"] != source["clip_id"]
        assert (item["track_id"], item["scene_index"], item["start_beat"], item["kind"]) == (
            source["track_id"], source["scene_index"], None, "audio")
        current = clip_at(item["track_id"], item["scene_index"])
        assert current["id"] == item["id"] and current["loop_length_beats"] == 2
        if item["track_id"] == synth:
            assert current["loop_start_beat"] == 2 and current["length_beats"] == 4
        require_bounce_signal(Path(current["events"][0]["path"]), wav)
    assert clip_at(synth, spare)["id"] == unchanged["clip_id"]
    assert clip_at(audio, last) is None

    step = latest()
    rpc("project_undo", **base, expected_step_id=step["id"])
    assert latest() == before
    assert [clip_at(synth, scene)["events"][0]["key"] for scene in (first, spare, last)] == [60, 64, 67]
    assert Path(clip_at(audio, first)["events"][0]["path"]) == wav
    rpc("project_redo", **base, expected_step_id=step["id"])
    assert [clip_at(synth, scene)["kind"] for scene in (first, spare, last)] == ["audio", "notes", "audio"]

    for tap in ("pre_fader", "post_fader"):
        prior = clip_at(audio, first)
        source = {"track_id": audio, "scene_index": first, "clip_id": prior["id"]}
        result = rpc(bounce, **base, clips=[source], bounce_point=tap)
        assert result["bounce_point"] == tap and result["clips"][0]["id"] != prior["id"]
        current = clip_at(audio, first)
        assert current["id"] == result["clips"][0]["id"]
        require_bounce_signal(Path(current["events"][0]["path"]), wav)

    print("LAUNCHER_BOUNCE_OK three taps, note and audio clips across scenes and tracks, slot guards and Undo/Redo", flush=True)
    return {synth_name: {first: "audio", spare: "notes", last: "audio"}, audio_name: {first: "audio", last: None}}


def require_bounce_signal(path, original):
    assert path != original and path.is_file(), path
    file = path.read_bytes()
    assert file[:4] == b"RIFF" and file[8:12] == b"WAVE", path
    offset = 12
    while offset + 8 <= len(file):
        kind, length = struct.unpack_from("<4sI", file, offset)
        offset += 8
        if kind == b"data":
            assert len(set(file[offset:offset + length])) > 1, f"Silent bounce: {path}"
            return
        offset += length + length % 2
    raise AssertionError(f"No audio in {path}")


def test_bounce_to_new_tracks(rpc, base, wav):
    def tracks():
        return {track["id"]: track for track in rpc("project_get", **base)["tracks"]}

    def latest():
        return rpc("project_history_get", **base)["undo"]

    def read(locator):
        return rpc("clip_get", **base, **locator)

    group = rpc("track_add", **base, name="Bounce Source Group", kind="group")["id"]
    expected = {}
    for view, tap in (("arranger", "pre_fader"), ("launcher", "post_fader")):
        audio = rpc("track_add", **base, name=f"{view} bounce source audio", kind="audio")["id"]
        synth = rpc("track_add", **base, name=f"{view} bounce source synth", kind="instrument", group_id=group)["id"]
        rpc("device_add_native", **base, track_id=synth, device_name="Polymer")
        if view == "launcher":
            first, second = [rpc("scene_add", **base, name=f"New-track bounce {name}")["scene_index"]
                             for name in ("First", "Second")]
            positions = [{"scene_index": first}, {"scene_index": second}]
        else:
            positions = [{"start_beat": 28}, {"start_beat": 34}]

        sources = []
        for index, position in enumerate(positions):
            note = rpc("clip_add_notes", **base, track_id=synth, **position,
                       name=f"Bounce source note {index + 1}", length_beats=2, notes=[
                {"key": 60 + index, "start_beat": 0.25, "length_beats": 1},
            ])
            sources.append(dict(track_id=synth, clip_id=note["id"]))
        sample = rpc("clip_import_audio", **base, track_id=audio, **positions[0], path=str(wav))
        sources.append(dict(track_id=audio, clip_id=sample["id"]))
        if view == "launcher":
            for source, position in zip(sources, (*positions, positions[0])):
                source.update(position)

        original = [read(item) for item in sources]
        before_tracks = tracks()
        prior_undo = latest()
        rpc("clip_bounce", **base, clips=[sources[0], dict(sources[2], clip_id="stale")], error="No clip matches")
        assert latest() == prior_undo and tracks().keys() == before_tracks.keys()
        result = rpc("clip_bounce", **base, clips=sources, bounce_point=tap)
        assert result["bounce_point"] == tap and len(result["clips"]) == 3
        assert [read(item) for item in sources] == original
        targets = {track["source_track_id"]: track for track in result["tracks"]}
        assert targets.keys() == {audio, synth}
        assert targets[synth]["group_id"] == group and targets[audio]["group_id"] is None
        dst_ids = {item["id"] for item in targets.values()}
        assert dst_ids == tracks().keys() - before_tracks.keys()
        for source, old, item in zip(sources, original, result["clips"]):
            destination = targets[source["track_id"]]
            assert item["track_id"] == destination["id"] and destination["kind"] == "audio"
            assert item["source_track_id"] == source["track_id"] and item["source_clip_ids"] == [source["clip_id"]]
            assert item["kind"] == "audio" and item["id"] != old["id"]
            assert (item["start_beat"], item["scene_index"]) == (old["start_beat"], old["scene_index"])
            where = dict(track_id=item["track_id"], clip_id=item["id"])
            if item["scene_index"] is not None:
                where["scene_index"] = item["scene_index"]
            rendered = read(where)
            require_bounce_signal(Path(rendered["events"][0]["path"]), wav)
            expected.setdefault(destination["name"], []).append((item["start_beat"], item["scene_index"]))

        step = latest()
        rpc("project_undo", **base, expected_step_id=step["id"])
        assert latest() == prior_undo and tracks().keys() == before_tracks.keys()
        assert [read(item) for item in sources] == original
        rpc("project_redo", **base, expected_step_id=step["id"])
        assert sorted(track["name"] for track in tracks().values()) == sorted(
            [track["name"] for track in before_tracks.values()] + [track["name"] for track in targets.values()])
        assert [read(item) for item in sources] == original
    print("BOUNCE_NEW_TRACKS_OK Arranger and Launcher, grouped destinations, original clips, joint Undo/Redo", flush=True)
    return expected


def test_clip_slice(rpc, base, wav):
    synth_name, audio_name = "Slice Note Sources", "Slice Audio Sources"
    synth = rpc("track_add", **base, name=synth_name, kind="instrument")["id"]
    audio = rpc("track_add", **base, name=audio_name, kind="audio")["id"]

    def latest():
        return rpc("project_history_get", **base)["undo"]

    def signature(track):
        return [(clip["start_beat"], clip["length_beats"], clip["kind"])
                for clip in rpc("clips_list", **base, track_id=track)["items"]]

    def locator(track, clip):
        return {"track_id": track, "clip_id": clip["id"]}

    notes = locator(synth, rpc("clip_add_notes", **base, track_id=synth, name="Slice notes",
                               start_beat=8, length_beats=2, notes=[
        {"key": 60, "start_beat": 0.25, "length_beats": 0.25},
        {"key": 64, "start_beat": 1.5, "length_beats": 0.25},
    ]))
    sound = locator(audio, rpc("clip_import_audio", **base, track_id=audio, start_beat=8, path=str(wav)))
    previous = latest()
    rpc("clip_slice_in_place", **base, clips=[sound, dict(notes, clip_id="stale")], error="No clip matches")
    rpc("clip_slice_in_place", **base, clips=[sound, notes], mode="beat_markers", error="Choose audio clips")
    assert latest() == previous
    rsp = rpc("clip_slice_in_place", **base, clips=[notes, sound], mode="quarter")
    assert [group["source_clip_id"] for group in rsp["results"]] == [notes["clip_id"], sound["clip_id"]]
    for track, kind in ((synth, "notes"), (audio, "audio")):
        assert signature(track) == [(8, 1, kind), (9, 1, kind)]
    audio_parts = rsp["results"][1]["clips"]
    for part, beat in zip(audio_parts, (8, 9)):
        clip = rpc("clip_get", **base, track_id=audio, clip_id=part["id"])
        through = [event for event in clip["events"] if event["start_beat"] <= clip["play_start_beat"]
                   < event["start_beat"] + event["length_beats"]]
        event, = through
        source = event["source_start_seconds"] + 0.5 * (clip["play_start_beat"] - event["start_beat"])
        assert math.isclose(source, (beat - 8) * 0.5, abs_tol=0.0001), clip
    step = latest()
    rpc("project_undo", **base, expected_step_id=step["id"])
    assert latest() == previous and signature(synth) == [(8, 2, "notes")] and signature(audio) == [(8, 2, "audio")]
    rpc("project_redo", **base, expected_step_id=step["id"])
    assert signature(synth) == [(8, 1, "notes"), (9, 1, "notes")]

    triplet = locator(synth, rpc("clip_add_notes", **base, track_id=synth, name="Triplet slices",
                                start_beat=14, length_beats=2, notes=[]))
    before_triplet = latest()
    rpc("project_edit_batch", **base, operations=[
        {"tool": "clip_slice_in_place", "arguments": {"clips": [triplet], "mode": "quarter", "subdivision": "triplet"}},
        {"tool": "clip_slice_in_place", "arguments": {"clips": []}},
    ], error="Choose at least one clip")
    assert latest() == before_triplet and signature(synth)[-1] == (14, 2, "notes")
    current = rpc("clips_list", **base, track_id=synth)["items"][-1]
    divisions = rpc("clip_slice_in_place", **base, clips=[locator(synth, current)], mode="quarter",
                    subdivision="triplet")["results"][0]["clips"]
    assert len(divisions) == 3, divisions
    for clip, beat in zip(divisions, (14, 14 + 2 / 3, 14 + 4 / 3)):
        assert math.isclose(clip["start_beat"], beat, abs_tol=1 / 960), divisions

    warp_file = wav.with_name(f"{wav.stem} Warp.wav")
    make_audio(warp_file, seconds=4)
    warped = import_warped_audio(rpc, dict(base, track_id=audio), warp_file, 12,
                                 ((0, 0), (2, 0.75), (4, 2.25), (8, 4)))
    warp_locator = {key: warped[key] for key in ("track_id", "clip_id")}
    marked = rpc("clip_slice_in_place", **base, clips=[warp_locator], mode="beat_markers")["results"][0]["clips"]
    assert [clip["start_beat"] for clip in marked] == [12, 14, 16], marked

    pulse = wav.with_name(f"{wav.stem} Slices.wav")
    make_tempo_audio(pulse, 120)
    source = locator(audio, rpc("clip_import_audio", **base, track_id=audio, start_beat=24, path=str(pulse)))
    deadline = time.monotonic() + 8
    while True:
        transients = rpc("clip_slice_in_place", **base, clips=[source], mode="onsets")["results"][0]["clips"]
        if len(transients) > 1 or time.monotonic() >= deadline:
            break
        time.sleep(0.2)
    assert len(transients) >= 20, transients
    assert all(0.9 <= b["start_beat"] - a["start_beat"] <= 1.1 for a, b in zip(transients[1:], transients[2:])), transients
    print("SLICE_IN_PLACE_OK native grid, beat markers and onsets with guarded selection and Undo/Redo", flush=True)
    return {synth_name: signature(synth), audio_name: signature(audio)}


def test_audio_event_slice(rpc, base, wav):
    def detail(source):
        return rpc("clip_get", **base, **source)

    def signature(source):
        return audio_event_geometry(detail(source))

    def latest():
        return rpc("project_history_get", **base)["undo"]

    def put(track, place, path):
        created = rpc("clip_import_audio", **base, track_id=track, path=str(path), **place)
        source = dict(track_id=track, clip_id=created["id"])
        if "scene_index" in place:
            source.update(place)
        return source

    grid_file = wav.with_name(f"{wav.stem} Event Grid.wav")
    warp_file = wav.with_name(f"{wav.stem} Event Warp.wav")
    pulse = wav.with_name(f"{wav.stem} Event Onsets.wav")
    make_audio(grid_file, seconds=2)
    make_audio(warp_file, seconds=4)
    make_tempo_audio(pulse, 120)
    expected = {}
    for view in ("arranger", "launcher"):
        name = f"Event Slices {view}"
        track = rpc("track_add", **base, name=name, kind="audio")["id"]
        placements = (
            [{"start_beat": beat} for beat in (8, 16, 32)] if view == "arranger" else [
                {"scene_index": rpc("scene_add", **base, name=f"Event Slice {kind}")["scene_index"]}
                for kind in ("Grid", "Markers", "Onsets")
            ]
        )
        grid, warped, onset = [put(track, place, path) for place, path in zip(placements, (grid_file, warp_file, pulse))]
        source_event, = detail(grid)["events"]
        rpc("clip_edit_audio_events", **base, **grid, operations=[
            {"op": "trim", "event_id": source_event["id"], "start_beat": 0.25, "end_beat": 3.75},
        ])
        before = signature(grid)
        step_before = latest()
        slice_grid = {"op": "slice", "event_id": source_event["id"], "mode": "quarter"}
        rpc("clip_edit_audio_events", **base, **grid, operations=[
            slice_grid, {"op": "delete", "event_id": "stale"},
        ], error="No audio event matches")
        assert signature(grid) == before and latest() == step_before
        event, = detail(grid)["events"]
        slice_grid["event_id"] = event["id"]
        sliced = rpc("clip_edit_audio_events", **base, **grid, operations=[slice_grid])["results"][0]
        actual = detail(grid)["events"]
        assert sliced["slice_beats"] == [1, 2, 3]
        assert sliced["event_ids"] == [event["id"] for event in actual]
        assert signature(grid) == [(0.25, 0.75, 0.125), (1, 1, 0.5), (2, 1, 1), (3, 0.75, 1.5)]
        step = latest()
        rpc("project_undo", **base, expected_step_id=step["id"])
        assert latest() == step_before and signature(grid) == before
        rpc("project_redo", **base, expected_step_id=step["id"])
        assert len(signature(grid)) == 4

        event, = detail(warped)["events"]
        rpc("clip_edit_audio_events", **base, **warped, operations=[
            {"op": "set_properties", "event_id": event["id"], "warp_mode": "stretch"},
            {"op": "set_warp_markers", "event_id": event["id"], "markers": [
                {"beat": beat, "source_seconds": seconds}
                for beat, seconds in ((0, 0), (2, 0.75), (4, 2.25), (8, 4))
            ]},
        ])
        beats = rpc("clip_edit_audio_events", **base, **warped, operations=[
            {"op": "slice", "event_id": event["id"], "mode": "beat_markers"},
        ])["results"][0]["slice_beats"]
        assert beats == [2, 4] and [start for start, _, _ in signature(warped)] == [0, 2, 4]

        event, = detail(onset)["events"]
        deadline = time.monotonic() + 8
        while True:
            cuts = rpc("clip_edit_audio_events", **base, **onset, operations=[
                {"op": "slice", "event_id": event["id"], "mode": "onsets"},
            ])["results"][0]["slice_beats"]
            if cuts or time.monotonic() >= deadline:
                break
            time.sleep(0.2)
        assert len(cuts) >= 20 and all(0.9 <= right - left <= 1.1 for left, right in zip(cuts, cuts[1:])), cuts
        expected[name] = [(place, signature(source)) for place, source in zip(placements, (grid, warped, onset))]
    print("AUDIO_EVENT_SLICE_OK grid, beat markers, onsets, source alignment, Undo/Redo and rollback in both views", flush=True)
    return expected


def audio_event_geometry(clip):
    return [(round(event["start_beat"], 8), round(event["length_beats"], 8), round(event["source_start_seconds"], 8))
            for event in clip["events"]]


def check_audio_event_slice_reopen(rpc, base, track, placements):
    for place, expected in placements:
        owner = dict(base, track_id=track)
        if "scene_index" in place:
            owner.update(place)
            clip_id = rpc("launcher_slot_get", **owner)["clip_id"]
        else:
            clip_id, = (item["id"] for item in rpc("clips_list", **owner)["items"]
                        if item["start_beat"] == place["start_beat"])
        assert audio_event_geometry(rpc("clip_get", **owner, clip_id=clip_id)) == expected


def test_event_repeats(rpc, base, wav):
    sample = wav.with_name(f"{wav.stem} Repeats.wav")
    make_audio(sample, seconds=2)
    scene = rpc("scene_add", **base, name="Repeats Source")["scene_index"]
    expected = {}
    for view in ("arranger", "launcher"):
        for kind in ("notes", "audio"):
            name = f"Repeats {view} {kind}"
            track = rpc("track_add", **base, name=name, kind="instrument" if kind == "notes" else "audio")["id"]
            placement = {"start_beat": 10} if view == "arranger" else {"scene_index": scene}
            owner = dict(base, track_id=track)
            if kind == "notes":
                clip = rpc("clip_add_notes", **owner, **placement, name=name, length_beats=4, notes=[
                    {"key": 64, "channel": 2, "start_beat": 0, "length_beats": 4, "velocity": 0.5},
                ])
            else:
                clip = rpc("clip_import_audio", **owner, **placement, path=str(sample))
            locator = dict(owner, clip_id=clip["id"])
            if view == "launcher":
                locator.update(placement)

            def contents():
                return rpc("clip_get", **locator)["events"]

            def latest():
                return rpc("project_history_get", **base)["undo"]

            event, = contents()
            event_id = event["id"]
            before = latest()
            state = rpc("clip_event_repeats_get", **locator, event_id=event_id)
            assert state["mode"] == "off" and state["rate"] is None
            no_op = rpc("clip_edit_event_repeats", **locator, operations=[{"op": "slice", "event_id": event_id}])
            assert no_op["results"][0]["sliced"] is False and latest() == before

            mode = "count" if view == "arranger" else "division"
            curve = 0 if kind == "notes" else 0.25
            op = {"op": "set", "event_id": event_id, "mode": mode, "rate": 4, "curve": curve}
            rpc("clip_edit_event_repeats", **locator, operations=[
                op, {"op": "slice", "event_id": "stale"},
            ], error="No event matches")
            assert latest() == before
            event, = contents()
            op["event_id"] = event["id"]
            assert rpc("clip_event_repeats_get", **locator, event_id=event["id"])["mode"] == "off"
            written = rpc("clip_edit_event_repeats", **locator, operations=[op])["results"][0]
            assert (written["mode"], written["rate"], written["curve"]) == (mode, 4, curve)
            state = rpc("clip_event_repeats_get", **locator, event_id=event["id"])
            assert (state["mode"], state["rate"], state["curve"]) == (mode, 4, curve)
            repeat_step = latest()

            result = rpc("clip_edit_event_repeats", **locator, operations=[
                {"op": "slice", "event_id": event["id"]},
            ])["results"][0]
            parts = contents()
            assert result["sliced"] and result["event_ids"] == [part["id"] for part in parts]
            assert len(parts) == 4 and event["id"] not in result["event_ids"]
            assert all(rpc("clip_event_repeats_get", **locator, event_id=part["id"])["mode"] == "off"
                       for part in parts)
            if kind == "notes":
                assert [(part["key"], part["channel"], part["start_beat"], part["length_beats"])
                        for part in parts] == [(64, 2, offset, 1) for offset in range(4)]
            else:
                assert any(not math.isclose(part["start_beat"], offset) for offset, part in enumerate(parts))
                assert {Path(part["path"]) for part in parts} == {sample}
            sliced_step = latest()
            rpc("project_undo", **base, expected_step_id=sliced_step["id"])
            restored, = contents()
            assert latest() == repeat_step
            assert rpc("clip_event_repeats_get", **locator, event_id=restored["id"])["mode"] == mode
            rpc("project_redo", **base, expected_step_id=sliced_step["id"])
            expected[name] = (placement, repeat_geometry(contents()))
    print("EVENT_REPEATS_OK count, division, curve, native slicing, undo and rollback in both views", flush=True)
    return expected


def repeat_geometry(events):
    return [(event["kind"], event.get("key"), event["start_beat"], event["length_beats"]) for event in events]


def check_event_repeats_reopen(rpc, base, track, placement, expected):
    owner = dict(base, track_id=track)
    if "scene_index" in placement:
        owner.update(placement)
        clip_id = rpc("launcher_slot_get", **owner)["clip_id"]
    else:
        clip, = rpc("clips_list", **owner)["items"]
        assert clip["start_beat"] == placement["start_beat"]
        clip_id = clip["id"]
    events = rpc("clip_get", **owner, clip_id=clip_id)["events"]
    assert repeat_geometry(events) == expected
    for event in events:
        assert rpc("clip_event_repeats_get", **owner, clip_id=clip_id, event_id=event["id"])["mode"] == "off"


def test_event_operators(rpc, base, wav):
    make_audio(wav, seconds=2)
    scene = rpc("scene_add", **base, name="Operators Source")["scene_index"]
    expected = {}
    for view in ("arranger", "launcher"):
        for kind in ("notes", "audio"):
            name = f"Operators {view} {kind}"
            track = rpc("track_add", **base, name=name, kind="instrument" if kind == "notes" else "audio")["id"]
            placement = {"start_beat": 4} if view == "arranger" else {"scene_index": scene}
            owner = dict(base, track_id=track)
            if kind == "notes":
                clip = rpc("clip_add_notes", **owner, **placement, name=name, length_beats=4,
                           notes=[{"key": 64, "start_beat": 0, "length_beats": 4}])
            else:
                clip = rpc("clip_import_audio", **owner, **placement, path=str(wav))
            locator = dict(owner, clip_id=clip["id"])
            if view == "launcher":
                locator.update(placement)

            def read():
                event, = rpc("clip_get", **locator)["events"]
                return event["id"], event_operator_state(rpc, locator, event["id"])

            def latest():
                return rpc("project_history_get", **base)["undo"]

            event, original = read()
            assert original["recurrence"]["steps"] == [True]
            condition = "prev_channel" if kind == "notes" else "not_fill"
            steps = [True, False, False, True, False, True, False, True]
            chance = dict(enabled=True, probability=0.25)
            occurrence = dict(enabled=True, condition=condition)
            recurrence = dict(enabled=True, steps=steps)
            repeats = dict(enabled=True, mode="division", rate=8, curve=-0.5)
            if kind == "audio":
                repeats["fade"] = 0.375
            edited = dict(chance=chance, occurrence=occurrence, recurrence=recurrence, repeats=repeats)
            operations = [dict(op=op, event_id=event, **state) for op, state in edited.items()]
            before = latest()
            invalid_condition = "does_not_exist" if kind == "notes" else "prev_key"
            rpc("clip_edit_event_operators", **locator, operations=[
                operations[0], dict(op="occurrence", event_id=event, condition=invalid_condition),
            ], error="Occurrence condition" if kind == "notes" else "require a note event")
            assert read()[1] == original and latest() == before

            event, _ = read()
            for operation in operations:
                operation["event_id"] = event
            rpc("clip_edit_event_operators", **locator, operations=operations)
            assert read()[1] == edited
            edited_step = latest()
            bypassed = {op: dict(state, enabled=False) for op, state in edited.items()}
            rpc("clip_edit_event_operators", **locator, operations=[
                dict(op=op, event_id=event, enabled=False) for op in edited
            ])
            assert read()[1] == bypassed
            assert rpc("clip_event_repeats_get", **locator, event_id=event)["mode"] == "off"
            bypassed_step = latest()
            rpc("project_undo", **base, expected_step_id=bypassed_step["id"])
            assert read()[1] == edited and latest() == edited_step
            rpc("project_redo", **base, expected_step_id=bypassed_step["id"])
            assert read()[1] == bypassed
            event, _ = read()
            rpc("clip_edit_event_operators", **locator, operations=[
                dict(op="recurrence", event_id=event, steps=[False]),
            ])
            assert read()[1]["recurrence"] == dict(enabled=False, steps=[True])
            rpc("project_undo", **base, expected_step_id=latest()["id"])
            assert read()[1] == bypassed
            expected[name] = (placement, bypassed)

    print("EVENT_OPERATORS_OK native values, eight-step masks, audio Fade, bypass, Undo and rollback", flush=True)
    return expected


def event_operator_state(rpc, owner, event_id):
    result = rpc("clip_event_operators_get", **owner, event_id=event_id)
    return {key: result[key] for key in ("chance", "occurrence", "recurrence", "repeats")}


def check_event_operators_reopen(rpc, base, project, expected):
    tracks = {track["name"]: track["id"] for track in project["tracks"]}
    for name, (placement, values) in expected.items():
        owner = dict(base, track_id=tracks[name])
        if "scene_index" in placement:
            owner.update(placement)
            clip_id = rpc("launcher_slot_get", **owner)["clip_id"]
        else:
            clip, = rpc("clips_list", **owner)["items"]
            assert clip["start_beat"] == placement["start_beat"]
            clip_id = clip["id"]
        owner["clip_id"] = clip_id
        event, = rpc("clip_get", **owner)["events"]
        assert event_operator_state(rpc, owner, event["id"]) == values


def test_instrument_slice(rpc, base, wav):
    activate_test_engine(rpc, base)
    make_audio(wav, seconds=2)
    audio = rpc("track_add", **base, name="Raw Slice Source", kind="audio")["id"]
    synth = rpc("track_add", **base, name="Bounce Slice Source", kind="instrument")["id"]
    rpc("device_add_native", **base, track_id=synth, device_name="Polymer")
    scene = rpc("scene_add", **base, name="Slice Triggers")["scene_index"]
    cases = [
        ("drum_machine", "raw", audio, {"start_beat": 4}, 3),
        ("multisample", "raw", audio, {"scene_index": scene}, 4),
        ("multisample", "bounce", synth, {"start_beat": 12}, 4),
        ("drum_machine", "bounce", synth, {"scene_index": scene}, 4),
    ]
    expected = []
    for target, source_mode, source_track, place, count in cases:
        if source_mode == "raw":
            original = rpc("clip_import_audio", **base, track_id=source_track, **place, path=str(wav))
        else:
            original = rpc("clip_add_notes", **base, track_id=source_track, **place, name="Four synth notes",
                           length_beats=4, notes=[
                {"key": 60 + beat, "start_beat": beat, "length_beats": 0.75} for beat in range(4)
            ])
        source = {"track_id": source_track, "clip_id": original["id"]}
        if "scene_index" in place:
            source["scene_index"] = scene
        before = rpc("clip_get", **base, **source)
        previous = rpc("project_history_get", **base)["undo"]
        rpc("clip_slice_to_instrument", **base, clips=[dict(source, clip_id="stale")], target=target,
            error="No clip matches")
        if source_mode == "bounce":
            rpc("clip_slice_to_instrument", **base, clips=[source], target=target, error="requires audio clips")
        assert rpc("project_history_get", **base)["undo"] == previous
        tracks_before = {track["id"] for track in rpc("project_get", **base)["tracks"]}
        result = rpc("clip_slice_to_instrument", **base, clips=[source], target=target, mode="quarter",
                     source_mode=source_mode, max_slices=count)
        assert result["source_clip_ids"] == [original["id"]] and result["target"] == target
        assert result["source_mode"] == source_mode and result["mode"] == "quarter"
        assert rpc("clip_get", **base, **source) == before
        track, = [track for track in rpc("project_get", **base)["tracks"] if track["id"] not in tracks_before]
        assert track["id"] == result["track"]["id"] and track["kind"] == "instrument"
        clips = result["clips"]
        trigger, = clips
        device, = result["devices"]
        assert device["name"] == ("Drum Machine" if target == "drum_machine" else "Sampler"), device
        assert trigger["start_beat"] == place.get("start_beat") and trigger["scene_index"] == place.get("scene_index")
        owner = dict(base, track_id=track["id"])
        trigger_locator = {key: source[key] for key in ("scene_index",) if key in source}
        notes = rpc("clip_get", **owner, **trigger_locator, clip_id=trigger["id"])["events"]
        signature = [(note["key"], note["start_beat"] - trigger["play_start_beat"]) for note in notes]
        assert len({key for key, _ in signature}) == count and [time for _, time in signature] == list(range(count)), notes

        step = rpc("project_history_get", **base)["undo"]
        rpc("project_undo", **base, expected_step_id=step["id"])
        assert rpc("project_history_get", **base)["undo"] == previous
        assert {track["id"] for track in rpc("project_get", **base)["tracks"]} == tracks_before
        assert rpc("clip_get", **base, **source) == before
        rpc("project_redo", **base, expected_step_id=step["id"])
        restored, = [item for item in rpc("project_get", **base)["tracks"] if item["id"] not in tracks_before]
        rpc("track_update", **base, track_id=restored["id"], name=f"Slice Test {target} {source_mode}")
        expected.append((f"Slice Test {target} {source_mode}", device["name"], place, signature))
        if "start_beat" in place:
            assert grid_modulation_peak(rpc, dict(base, track_id=restored["id"]),
                                        place["start_beat"], place["start_beat"] + count) > -70

    print("SLICE_TO_INSTRUMENT_OK raw and bounced slices to Drum Machine and Multisample in both views", flush=True)
    return expected


def check_instrument_slice_reopen(rpc, base, project, expected):
    for name, device_name, place, signature in expected:
        track, = [candidate for candidate in project["tracks"] if candidate["name"] == name]
        owner = dict(base, track_id=track["id"])
        device, = rpc("track_get", **owner)["devices"]
        assert device["name"] == device_name
        if "scene_index" in place:
            slot = rpc("launcher_slot_get", **owner, **place)
            clip = rpc("clip_get", **owner, **place, clip_id=slot["clip_id"])
        else:
            clip, = rpc("clips_list", **owner)["items"]
            assert clip["start_beat"] == place["start_beat"]
            clip = rpc("clip_get", **owner, clip_id=clip["id"])
        assert [(note["key"], note["start_beat"] - clip["play_start_beat"])
                for note in clip["events"]] == signature
        if "start_beat" in place:
            assert grid_modulation_peak(rpc, owner, place["start_beat"], place["start_beat"] + len(signature)) > -70


def test_sliced_sampler(rpc, base, out, wav):
    def latest():
        return rpc("project_history_get", **base)["undo"]

    def track_ids():
        return {track["id"] for track in rpc("project_get", **base)["tracks"]}

    group = rpc("track_add", **base, name="Quick Slice Group", kind="group")["id"]
    sampler_type = next(item["device_uuid"] for item in rpc("device_catalog", query="Sampler")["items"]
                        if item["name"] == "Sampler")
    scene = rpc("scene_add", **base, name="Quick Slice Source")["scene_index"]
    names = []
    for placement, name in (({"start_beat": 24}, "Quick Slice Arranger"), ({"scene_index": scene}, "Quick Slice Launcher")):
        source_track = rpc("track_add", **base, name=f"{name} Source", kind="audio", group_id=group)["id"]
        original = rpc("clip_import_audio", **base, track_id=source_track, **placement, path=str(wav))
        source = dict(base, track_id=source_track, clip_id=original["id"])
        if "scene_index" in placement:
            source.update(placement)
        before = rpc("clip_get", **source)
        history = latest()
        tracks_before = track_ids()
        rpc("clip_slice_to_sliced_sampler", **dict(source, clip_id="stale"), error="No clip matches")
        assert latest() == history and track_ids() == tracks_before
        created = rpc("clip_slice_to_sliced_sampler", **source)
        target = created["track"]
        device = created["device"]
        assert target["group_id"] == group and target["kind"] == "instrument", target
        assert track_ids() - tracks_before == {target["id"]}
        assert created["source_track_id"] == source_track and created["source_clip_id"] == original["id"]
        assert device["device_uuid"] == sampler_type and rpc("clip_get", **source) == before

        step = latest()
        assert step != history and rpc("project_undo", **base, expected_step_id=step["id"])["undone"]
        assert latest() == history and track_ids() == tracks_before and rpc("clip_get", **source) == before
        rpc("project_redo", **base, expected_step_id=step["id"])
        track_id, = track_ids() - tracks_before
        owner = dict(base, track_id=track_id)
        rpc("track_update", **owner, name=name)
        sampler, = rpc("track_get", **owner)["devices"]
        assert sampler["device_uuid"] == sampler_type
        assert_saved_sampler_media(rpc, owner, sampler["id"], out / f"{name}.bwpreset")
        names.append(name)
    print("SLICED_SAMPLER_OK native Sampler and rendered media in both views, source preservation and Undo/Redo", flush=True)
    return sampler_type, names


def assert_saved_sampler_media(rpc, owner, device_id, path):
    preset = rpc("device_save_preset", **owner, device_id=device_id, path=str(path), embed_external=True)
    media, = preset["media"]
    assert media["embedded_entry"], media
    with ZipFile(path) as archive:
        sample = archive.read(media["embedded_entry"])
        assert len(sample) > 128, media


def check_sliced_sampler_reopen(rpc, base, project, sampler_type, names, out):
    for name in names:
        track, = [candidate for candidate in project["tracks"] if candidate["name"] == name]
        owner = dict(base, track_id=track["id"])
        sampler, = rpc("track_get", **owner)["devices"]
        assert sampler["device_uuid"] == sampler_type
        assert_saved_sampler_media(rpc, owner, sampler["id"], out / f"{name} Reloaded.bwpreset")


def audio_clip_signature(rpc, locator):
    clip = rpc("clip_get", **locator)
    events = []
    for event in clip["events"]:
        detail = rpc("clip_audio_event_get", **locator, event_id=event["id"])
        for curve in detail["expressions"].values():
            for point in curve["points"]:
                point.pop("id")
        events.append({key: value for key, value in detail.items() if key not in {"id", "clip_id", "path"}})
    return clip["fade_in_beats"], clip["fade_out_beats"], events


def test_audio_events(rpc, base, wav, command):
    track = rpc("track_add", **base, name="Audio Events", kind="audio")["id"]
    owner = dict(base, track_id=track)
    marker_map = [{"beat": 0, "source_seconds": 0}, {"beat": 0.5, "source_seconds": 0.2},
                  {"beat": 2, "source_seconds": 1}]
    states = []
    for placement in ({"start_beat": 500}, {"scene_index": 0}):
        clip = rpc("clip_import_audio", **owner, **placement, path=str(wav))
        locator = dict(owner, clip_id=clip["id"])
        if "scene_index" in placement:
            locator.update(placement)

        def edit(*operations, **opts):
            return mcp_call(command, "clip_edit_audio_events", **locator, operations=list(operations), **opts)

        first, = rpc("clip_get", **locator)["events"]
        event_id = first["id"]
        assert first["source_start_seconds"] == 0 and first["length_beats"] == 2, first
        before = audio_clip_signature(rpc, locator)
        batch = (
            {"op": "trim", "event_id": event_id, "start_beat": 0.25, "end_beat": 1.75},
            {"op": "split", "event_id": event_id, "beat": 0.75, "ref": "$right"},
            {"op": "move", "event_id": event_id, "start_beat": 0},
            {"op": "set_properties", "event_id": event_id, "fade_in_beats": 0.125,
             "fade_out_beats": 0.0625, "gain_db": -6},
            {"op": "set_clip_fades", "fade_in_beats": 0.0625, "fade_out_beats": 0.125},
        )
        edit(*batch, {"op": "move", "event_id": "$right", "start_beat": 0}, error="overlaps another audio event")
        assert audio_clip_signature(rpc, locator) == before
        edit(*batch)
        clip_fades_in, clip_fades_out, events = audio_clip_signature(rpc, locator)
        assert (clip_fades_in, clip_fades_out) == (0.0625, 0.125)
        assert [(item["start_beat"], item["length_beats"]) for item in events] == [(0, 0.5), (0.75, 1)]
        assert [round(item["source_start_seconds"], 7) for item in events] == [0.125, 0.375], events
        assert (events[0]["fade_in_beats"], events[0]["fade_out_beats"]) == (0.125, 0.0625)
        gain, = events[0]["gain_points"]
        assert gain["beat"] == 0 and math.isclose(gain["gain_db"], -6)
        assert rpc("project_undo", **base, expected_label="Agent: Edit Audio Events")["undone"]
        assert audio_clip_signature(rpc, locator) == before

        right_id = edit(*batch)["event_ids"]["$right"]
        stable = audio_clip_signature(rpc, locator)
        edit({"op": "set_properties", "event_id": right_id, "mute": True},
             {"op": "set_warp_markers", "event_id": right_id, "markers": marker_map[::-1]},
             error="increase in both beat and source time")
        assert audio_clip_signature(rpc, locator) == stable
        batch_op = {"tool": "clip_edit_audio_events",
                    "arguments": {**{key: value for key, value in locator.items() if key != "project_id"},
                                  "operations": [{"op": "set_properties", "event_id": right_id, "mute": True}]}}
        invalid_op = {"tool": "clip_edit_audio_events",
                      "arguments": {**batch_op["arguments"],
                                    "operations": [{"op": "delete", "event_id": "missing-event"}]}}
        rpc("project_edit_batch", **base, operations=[batch_op, invalid_op], error="No audio event matches")
        assert audio_clip_signature(rpc, locator) == stable
        edit({"op": "delete", "event_id": right_id},
             {"op": "duplicate", "event_id": event_id, "start_beat": 1.25, "ref": "$copy"},
             {"op": "set_properties", "event_id": "$copy", "mute": True})
        _, _, copied = audio_clip_signature(rpc, locator)
        assert copied[1]["mute"] and copied[1]["start_beat"] == 1.25
        assert copied[0]["gain_points"] == copied[1]["gain_points"]
        assert copied[0]["source_start_seconds"] == copied[1]["source_start_seconds"]
        assert rpc("project_undo", **base, expected_label="Agent: Edit Audio Events")["undone"]
        assert audio_clip_signature(rpc, locator) == stable

        _, restored = rpc("clip_get", **locator)["events"]
        change_warp = {"op": "set_properties", "event_id": restored["id"], "warp_mode": "stretch"}
        warp = {"op": "set_warp_markers", "event_id": restored["id"], "markers": marker_map}
        edit(change_warp, warp)
        details = mcp_call(command, "clip_audio_event_get", **locator, event_id=restored["id"],
                                 warp_offset=1, warp_limit=1)
        assert details["warp_mode"] == "stretch" and details["warp_marker_count"] == 3
        assert details["warp_markers"] == [{"index": 1, **marker_map[1]}]
        states.append(audio_clip_signature(rpc, locator))
    print("AUDIO_EVENTS_OK Arranger and Launcher via MCP, source alignment, fades, gain, warp, Undo and rollback", flush=True)
    return states


def check_audio_event_persistence(rpc, track, expected):
    arranger, = rpc("clips_list", track_id=track)["items"]
    launcher = rpc("clips_list", track_id=track, view="launcher", limit=1)["items"][0]["clip"]
    assert audio_clip_signature(rpc, {"track_id": track, "clip_id": arranger["id"]}) == expected[0]
    assert audio_clip_signature(rpc, {"track_id": track, "clip_id": launcher["id"], "scene_index": 0}) == expected[1]
    print("AUDIO_EVENTS_REOPEN_OK geometry, fades, gain and warp maps", flush=True)


def test_audio_expressions(rpc, base, wav):
    make_audio(wav, seconds=2)
    track = rpc("track_add", **base, name="Audio Expressions", kind="audio")["id"]
    owner = dict(base, track_id=track)
    scene = rpc("scene_add", **base, name="Audio Expressions")["scene_index"]
    expected = []
    for placement in ({"start_beat": 4}, {"scene_index": scene}):
        clip = rpc("clip_import_audio", **owner, **placement, path=str(wav))
        locator = dict(owner, clip_id=clip["id"])
        if "scene_index" in placement:
            locator.update(placement)

        def detail():
            event, = rpc("clip_get", **locator)["events"]
            return rpc("clip_audio_event_get", **locator, event_id=event["id"])

        def signature():
            return audio_clip_signature(rpc, locator)

        def edit(*operations, **checks):
            event_id = detail()["id"]
            result = rpc("clip_edit_audio_events", **locator, operations=[
                dict(event_id=event_id, **operation) for operation in operations], **checks)
            return result["results"] if result is not None else None

        edit(dict(op="set_properties", warp_mode="raw"))
        assert not detail()["expressions"]["pitch"]["active"]
        assert not detail()["expressions"]["formant"]["active"]
        original = signature()
        values = {"gain": -12, "pan": 50, "pitch": -7, "formant": 6}
        operations = [dict(op="expression_point_add", expression=key, beat=0.5, value=value, spread=0.25)
                      for key, value in values.items()]
        operations.append(dict(op="expression_point_add", expression="pan", beat=1, value=10))
        created = edit(*operations)
        first = {result["expression"]: result["point"] for result in created[:4]}
        for key, value in values.items():
            assert math.isclose(first[key]["value"], value, abs_tol=1e-8), first[key]
            assert first[key]["spread"] == 0.25 and first[key]["beat"] == 0.5, first[key]
        assert {"beat": 0.5, "gain_db": first["gain"]["value"]} in detail()["gain_points"]
        inserted = signature()
        added_step = rpc("project_history_get", **base)["undo"]
        pan_move = dict(op="expression_point_update", expression="pan", point_id=first["pan"]["id"],
                        beat=1.5, interpolation="hold", bend=-0.5)
        last_formant = dict(op="expression_point_delete", expression="formant", point_id=first["formant"]["id"])
        edit(last_formant, dict(pan_move, beat=1), error="already at this beat")
        assert signature() == inserted and rpc("project_history_get", **base)["undo"] == added_step

        first = {key: next(point for point in curve["points"] if point["beat"] == 0.5)
                 for key, curve in detail()["expressions"].items()}
        edit(dict(pan_move, point_id=first["pan"]["id"]),
             dict(last_formant, point_id=first["formant"]["id"]),
             dict(op="expression_point_update", expression="gain", point_id=first["gain"]["id"], value=None))
        expressions = detail()["expressions"]
        assert expressions["gain"]["points"][-1]["value"] is None
        assert expressions["formant"]["points"] == []
        assert [point["beat"] for point in expressions["pan"]["points"] if point["beat"] >= 0.5] == [1, 1.5]
        moved = expressions["pan"]["points"][-1]
        assert (moved["id"], moved["value"], moved["spread"], moved["interpolation"], moved["bend"]) == (
            first["pan"]["id"], 50, 0.25, "hold", -0.5)
        edited = signature()
        edited_step = rpc("project_history_get", **base)["undo"]
        rpc("project_undo", **base, expected_step_id=edited_step["id"])
        assert signature() == inserted
        rpc("project_undo", **base, expected_step_id=added_step["id"])
        assert signature() == original
        rpc("project_redo", **base, expected_step_id=added_step["id"])
        assert signature() == inserted
        rpc("project_redo", **base, expected_step_id=edited_step["id"])
        assert signature() == edited
        expected.append(edited)

    print("AUDIO_EXPRESSIONS_OK four curves, spread, point reorder, deletion, rollback and Undo/Redo", flush=True)
    return expected, scene


def test_audio_expression_playback(rpc, base, wav, out):
    track = rpc("track_add", **base, name="Audio Expression Playback", kind="audio")["id"]
    owner = dict(base, track_id=track)
    clip = rpc("clip_import_audio", **owner, start_beat=4, path=str(wav))
    locator = dict(owner, clip_id=clip["id"])
    event, = rpc("clip_get", **locator)["events"]

    def render(folder):
        job = rpc("project_export_audio", **base, mode="stems", track_ids=[track],
                  start_beat=4.25, end_beat=5.75, output_dir=str(folder), bit_depth=16)
        deadline = time.monotonic() + 30
        while job["status"] == "running" and time.monotonic() < deadline:
            time.sleep(0.25)
            job = rpc("project_export_status", export_id=job["export_id"])
        assert job["status"] == "completed", job
        with wave.open(job["files"][0]["path"], "rb") as source:
            assert source.getnchannels() == 2 and source.getsampwidth() == 2
            samples = list(struct.iter_unpack("<hh", source.readframes(source.getnframes())))
        return [math.sqrt(sum(frame[channel] ** 2 for frame in samples) / len(samples))
                for channel in range(2)]

    baseline = render(out / "Expression Baseline")
    assert min(baseline) > 100 and math.isclose(*baseline, rel_tol=0.05), baseline
    detail = rpc("clip_audio_event_get", **locator, event_id=event["id"])
    operations = []
    for key, value in (("gain", -18), ("pan", 100)):
        start = next((point for point in detail["expressions"][key]["points"] if point["beat"] == 0), None)
        edit = dict(event_id=event["id"], expression=key, value=value)
        if start:
            edit.update(op="expression_point_update", point_id=start["id"])
        else:
            edit.update(op="expression_point_add", beat=0)
        operations.append(edit)
    rpc("clip_edit_audio_events", **locator, operations=operations)
    left, right = render(out / "Expression Panned")
    assert left < right * 0.05 and 0.07 < right / baseline[1] < 0.22, (baseline, left, right)
    print("AUDIO_EXPRESSION_PLAYBACK_OK native gain and pan in rendered stereo stem", flush=True)


def fade_state(obj):
    return {key: value for key, value in obj.items() if key.startswith(("fade_", "pre_fade_"))}


def fade_fixture_state(rpc, owner, scene):
    clips = sorted(rpc("clips_list", **owner)["items"], key=lambda clip: clip["start_beat"])
    result = []
    for clip in clips:
        detail = rpc("clip_get", **owner, clip_id=clip["id"])
        result.append((fade_state(detail), [fade_state(event) for event in detail["events"]]))
    launcher_id = rpc("launcher_slot_get", **owner, scene_index=scene)["clip_id"]
    launcher = rpc("clip_get", **owner, scene_index=scene, clip_id=launcher_id)
    result.append((fade_state(launcher), [fade_state(event) for event in launcher["events"]]))
    return result


def test_audio_fades(rpc, base, wav):
    make_audio(wav, seconds=2)
    track_id = rpc("track_add", **base, name="Audio Fades", kind="audio")["id"]
    owner = dict(base, track_id=track_id)
    scene = rpc("scene_add", **base, name="Audio Fades")["scene_index"]
    source = rpc("clip_import_audio", **owner, start_beat=4, path=str(wav))
    split = rpc("clip_split", **owner, clip_id=source["id"], at_beat=6)
    selection = [{"track_id": track_id, "clip_id": split[side]["id"]} for side in ("left", "right")]
    opening = rpc("clip_import_audio", **owner, scene_index=scene, path=str(wav))
    launcher = dict(owner, scene_index=scene, clip_id=opening["id"])
    event, = rpc("clip_get", **launcher)["events"]
    rpc("clip_edit_audio_events", **launcher, operations=[
        dict(op="split", event_id=event["id"], beat=2)])

    def snapshot():
        return fade_fixture_state(rpc, owner, scene)

    rpc("clip_apply_fades", **base, mode="reset", clips=selection)
    reset = snapshot()
    assert all(item[0]["fade_in_beats"] == item[0]["fade_out_beats"] == 0 for item in reset[:2])
    rpc("clip_apply_fades", **base, mode="auto_crossfade", clips=selection)
    auto = snapshot()
    assert auto[0][0]["fade_out_beats"] > 0 and auto[1][0]["pre_fade_beats"] > 0, auto
    step = rpc("project_history_get", **base)["undo"]["id"]
    rpc("project_undo", **base, expected_step_id=step)
    assert snapshot() == reset
    rpc("project_redo", **base, expected_step_id=step)
    assert snapshot() == auto

    events = rpc("clip_get", **launcher)["events"]
    event_ids = [item["id"] for item in events]
    reset_events = dict(op="apply_fades", mode="reset", event_ids=event_ids)
    auto_events = dict(op="apply_fades", mode="auto_fade", event_ids=event_ids)
    rpc("clip_edit_audio_events", **launcher, operations=[reset_events, auto_events])
    assert all(item["fade_in_beats"] > 0 for item in snapshot()[2][1])
    rpc("clip_edit_audio_events", **launcher, operations=[dict(auto_events, mode="auto_crossfade")])
    assert snapshot()[2][1][1]["pre_fade_beats"] > 0
    clip_changes = dict(op="set_clip_fades", pre_fade_beats=0.125, fade_in_shape="slope",
                        fade_out_shape="s_curve", fade_in_curve=0.625, fade_out_curve=1.25)
    event_changes = dict(op="set_properties", event_id=event_ids[1], pre_fade_beats=0.25,
                         fade_in_shape="s_curve", fade_out_shape="slope", fade_in_curve=0.75, fade_out_curve=1.5)
    prior = snapshot()
    rpc("clip_edit_audio_events", **launcher, operations=[clip_changes, dict(event_changes, fade_in_beats=0.125)],
        error="Choose fade_in_beats or pre_fade_beats")
    assert snapshot() == prior
    event_changes["event_id"] = rpc("clip_get", **launcher)["events"][1]["id"]
    rpc("clip_edit_audio_events", **launcher, operations=[clip_changes, event_changes])
    expected = snapshot()
    for keys, actual in ((clip_changes, expected[2][0]), (event_changes, expected[2][1][1])):
        assert all(actual[key] == value for key, value in fade_state(keys).items()), (keys, actual)
    assert expected[2][1][1]["fade_in_beats"] == -0.25
    print("AUDIO_FADES_OK Arranger and Launcher, action modes, curves, precedence, Undo/Redo and rollback", flush=True)
    return expected, scene


def tone_amplitude(samples, hz, rate=48_000):
    phases = [2 * math.pi * hz * index / rate for index in range(len(samples))]
    return 2 * math.hypot(sum(sample * math.cos(phase) for sample, phase in zip(samples, phases)),
                          sum(sample * math.sin(phase) for sample, phase in zip(samples, phases))) / len(samples)


def test_crossfade_playback(rpc, base, out, stem, wav):
    high = out / f"{stem} 660 Hz.wav"
    make_audio(high, seconds=2, frequency=660)
    track = rpc("track_add", **base, name="Crossfade Playback", kind="audio")["id"]
    owner = dict(base, track_id=track)
    left = rpc("clip_import_audio", **owner, start_beat=4, path=str(wav))["id"]
    right = rpc("clip_import_audio", **owner, start_beat=10, path=str(high))["id"]
    rpc("clip_trim", **owner, clip_id=left, end_beat=6)
    rpc("clip_trim", **owner, clip_id=right, start_beat=11)
    rpc("clip_move", **owner, clip_id=right, start_beat=6)
    rpc("project_edit_batch", **base, label="Test Crossfade", operations=[
        dict(tool="clip_edit_audio_events", arguments=dict(track_id=track, clip_id=clip_id,
             operations=[dict(op="set_clip_fades", **fades)]))
        for clip_id, fades in (
            (left, dict(fade_out_beats=0.5, fade_out_shape="s_curve")),
            (right, dict(pre_fade_beats=0.5, fade_in_shape="s_curve")),
        )
    ])
    job = rpc("project_export_audio", **base, mode="stems", track_ids=[track], sample_rate=48_000,
              start_beat=5, end_beat=7, output_dir=str(out / f"{stem} Crossfade"), bit_depth=16)
    deadline = time.monotonic() + 30
    while job["status"] == "running" and time.monotonic() < deadline:
        time.sleep(0.25)
        job = rpc("project_export_status", export_id=job["export_id"])
    assert job["status"] == "completed", job
    with wave.open(job["files"][0]["path"], "rb") as source:
        assert (source.getnchannels(), source.getframerate(), source.getsampwidth()) == (2, 48_000, 2)
        samples = [sample for sample, _ in struct.iter_unpack("<hh", source.readframes(source.getnframes()))]

    def amplitude(beat, hz):
        offset = round((beat - 5) * 24_000) - 1_200
        window = samples[offset:offset + 2_400]
        assert len(window) == 2_400
        return tone_amplitude(window, hz)

    before = [amplitude(5.25, hz) for hz in (440, 660)]
    during = [amplitude(5.75, hz) for hz in (440, 660)]
    after = [amplitude(6.25, hz) for hz in (440, 660)]
    assert before[0] > 100 and after[1] > 100, (before, after)
    assert before[1] < before[0] * 0.05 and after[0] < after[1] * 0.05, (before, after)
    assert during[0] > before[0] * 0.2 and during[1] > after[1] * 0.2, during
    print("AUDIO_CROSSFADE_PLAYBACK_OK both sources present in the overlap", flush=True)


def test_audio_transforms(rpc, base, wav):
    make_audio(wav, seconds=2, peak=8192)
    track = rpc("track_add", **base, name="Audio Transforms", kind="audio")["id"]
    owner = dict(base, track_id=track)
    scene = rpc("scene_add", **base, name="Audio Transforms")["scene_index"]
    expected = []
    for place in ({"start_beat": 4}, {"scene_index": scene}):
        clip = rpc("clip_import_audio", **owner, **place, path=str(wav))
        locator = dict(owner, clip_id=clip["id"])
        if "scene_index" in place:
            locator.update(place)

        def edit(*operations, **checks):
            return rpc("clip_edit_audio_events", **locator, operations=list(operations), **checks)

        def event_ids():
            return [item["id"] for item in rpc("clip_get", **locator)["events"]]

        def state():
            return audio_clip_signature(rpc, locator)

        first, = event_ids()
        edit(dict(op="set_properties", event_id=first, warp_mode="raw"),
             dict(op="split", event_id=first, beat=2))
        first, second = event_ids()
        edit(dict(op="trim", event_id=first, end_beat=1),
             dict(op="slip", event_id=first, source_start_seconds=0.25))
        slipped = state()
        left = slipped[2][0]
        assert (left["start_beat"], left["length_beats"], left["source_start_seconds"], left["reversed"]) == (0, 1, 0.25, False)

        edit(dict(op="reverse", event_id=first, reversed=True))
        reversed_state = state()
        right_to_left = reversed_state[2][0]
        assert right_to_left["reversed"] and math.isclose(right_to_left["source_start_seconds"], 0.75, abs_tol=1e-7)
        step = rpc("project_history_get", **base)["undo"]
        rpc("project_undo", **base, expected_step_id=step["id"])
        assert state() == slipped
        rpc("project_redo", **base, expected_step_id=step["id"])
        assert state() == reversed_state
        first, second = event_ids()
        edit(dict(op="reverse", event_id=first, reversed=False))
        assert state()[2][0]["reversed"] is False

        first, second = event_ids()
        before_gain = state()
        measured, = rpc("clip_normalize_audio_events", **locator, event_ids=[first])["events"]
        assert measured["normalized"] and math.isclose(measured["peak"], 0.25, abs_tol=0.001), measured
        assert math.isclose(measured["gain_db"], 12.0412, abs_tol=0.1), measured
        normalized = state()
        gain, = normalized[2][0]["gain_points"]
        assert math.isclose(gain["gain_db"], measured["gain_db"], abs_tol=1e-7)
        step = rpc("project_history_get", **base)["undo"]
        rpc("project_undo", **base, expected_step_id=step["id"])
        assert state() == before_gain
        rpc("project_redo", **base, expected_step_id=step["id"])
        assert state() == normalized
        assert state()[2][1] == before_gain[2][1]

        first, second = event_ids()
        edit(dict(op="set_properties", event_id=first, warp_mode="stretch"),
             dict(op="set_properties", event_id=second, warp_mode="stretch"))
        first, second = event_ids()
        ready = state()
        edit(dict(op="slip", event_id=first, source_start_seconds=0.5),
             dict(op="scale_content", event_ids=[second], factor=3), error="inside the clip")
        assert state() == ready
        first, second = event_ids()
        edit(dict(op="slip", event_id=first, source_start_seconds=0.5),
             dict(op="scale_content", event_ids=[second, first], factor=0.5, keep_positions=False))
        scaled = state()
        assert [(item["start_beat"], item["length_beats"]) for item in scaled[2]] == [(0, 0.5), (1, 1)]
        step = rpc("project_history_get", **base)["undo"]
        rpc("project_undo", **base, expected_step_id=step["id"])
        assert state() == ready
        rpc("project_redo", **base, expected_step_id=step["id"])
        assert state() == scaled
        expected.append(scaled)
    print("AUDIO_TRANSFORMS_OK slip, reverse, peak, grouped scale, Undo/Redo and rollback", flush=True)
    return expected, scene


def test_audio_reverse_render(rpc, base, out, name):
    path = out / f"{name} Reverse Source.wav"
    with wave.open(str(path), "wb") as audio:
        audio.setparams((1, 2, 48_000, 0, "NONE", "not compressed"))
        for frequency in (440, 660):
            audio.writeframes(struct.pack("<48000h", *(
                round(8192 * math.sin(2 * math.pi * frequency * index / 48_000)) for index in range(48_000)
            )))

    track = rpc("track_add", **base, name="Audio Reverse Render", kind="audio")["id"]
    owner = dict(base, track_id=track)
    clip = rpc("clip_import_audio", **owner, start_beat=4, path=str(path))
    locator = dict(owner, clip_id=clip["id"])
    event, = rpc("clip_get", **locator)["events"]
    rpc("clip_edit_audio_events", **locator, operations=[
        dict(op="set_properties", event_id=event["id"], warp_mode="raw"),
        dict(op="trim", event_id=event["id"], end_beat=2),
        dict(op="slip", event_id=event["id"], source_start_seconds=0.5),
        dict(op="reverse", event_id=event["id"], reversed=True),
    ])
    job = rpc("project_export_audio", **base, mode="stems", track_ids=[track], start_beat=4, end_beat=6,
              bit_depth=16, sample_rate=48_000, output_dir=str(out / f"{name} Reverse Render"))
    deadline = time.monotonic() + 30
    while job["status"] == "running" and time.monotonic() < deadline:
        time.sleep(0.25)
        job = rpc("project_export_status", export_id=job["export_id"])
    assert job["status"] == "completed", job
    with wave.open(job["files"][0]["path"], "rb") as source:
        assert (source.getnchannels(), source.getframerate(), source.getsampwidth()) == (2, 48_000, 2)
        stereo = list(struct.iter_unpack("<hh", source.readframes(source.getnframes())))
    early = [row[0] for row in stereo[6_000:10_800]]
    late = [row[0] for row in stereo[36_000:40_800]]
    for samples, expected, other in ((early, 660, 440), (late, 440, 660)):
        target = tone_amplitude(samples, expected)
        assert target > 100 and tone_amplitude(samples, other) < target * 0.05, expected
    print("AUDIO_REVERSE_RENDER_OK slipped source rendered with 660 Hz before 440 Hz", flush=True)


def comp_signature(comp):
    indexes = {take["id"]: take["index"] for take in comp["takes"]}
    takes = [{key: value for key, value in take.items() if key != "id"} for take in comp["takes"]]
    regions = [dict(take_index=indexes.get(region["take_id"]),
                    **{key: value for key, value in region.items() if key not in ("id", "take_id")})
               for region in comp["regions"]]
    return takes, regions


def test_audio_comping(rpc, base, out, name):
    low = out / f"{name} 440 Hz.wav"
    high = out / f"{name} 660 Hz.wav"
    make_audio(low, seconds=2)
    make_audio(high, seconds=2, frequency=660)
    donor_track = rpc("track_add", **base, name="Comp Donor", kind="audio")["id"]
    donor_clip = rpc("clip_import_audio", **base, track_id=donor_track, start_beat=12, path=str(high))["id"]
    donor = dict(track_id=donor_track, clip_id=donor_clip)
    donor_before = audio_clip_signature(rpc, dict(base, **donor))
    track = rpc("track_add", **base, name="Audio Comp", kind="audio")["id"]
    owner = dict(base, track_id=track)
    scene = rpc("scene_add", **base, name="Audio Comp")["scene_index"]
    expected = []
    for place in ({"start_beat": 4}, {"scene_index": scene}):
        clip = rpc("clip_import_audio", **owner, **place, path=str(low))
        locator = dict(owner, clip_id=clip["id"])
        if "scene_index" in place:
            locator.update(place)

        def read():
            return rpc("clip_comp_get", **locator)

        def edit(*operations, **checks):
            return rpc("clip_comp_edit", **locator, operations=list(operations), **checks)

        assert comp_signature(read()) == ([], [])
        built = edit(dict(op="initialize"), dict(op="copy_take", source=donor, name="Harmony"))
        original, harmony = built["takes"]
        assert len(built["regions"]) == 1 and built["regions"][0]["take_id"] == original["id"], built
        assert Path(original["events"][0]["path"]).resolve() == low
        assert Path(harmony["events"][0]["path"]).resolve() == high
        initialized = comp_signature(read())
        selection = dict(op="set_region", take_id=harmony["id"], start_beat=1, end_beat=3, gain=0.75)
        edit(selection, dict(op="delete_region", region_id="unknown"), error="No comp region matches")
        assert comp_signature(read()) == initialized

        original, harmony = read()["takes"]
        chosen = edit(dict(selection, take_id=harmony["id"]))
        assert [(item["start_beat"], item["end_beat"], item["take_id"]) for item in chosen["regions"]] == [
            (0, 1, original["id"]), (1, 3, harmony["id"]), (3, 4, original["id"])]
        region = chosen["regions"][1]["id"]
        touched = edit(dict(op="update_region", region_id=region, start_beat=1.25, end_beat=2.75,
                            offset_beats=0.125, gain=0.5),
                       dict(op="update_take", take_id=harmony["id"], name="Harmony Shifted", start_beat=0.25))
        step = rpc("project_history_get", **base)["undo"]["id"]
        changed = comp_signature(touched)
        rpc("project_undo", **base, expected_step_id=step)
        assert comp_signature(read()) == comp_signature(chosen)
        rpc("project_redo", **base, expected_step_id=step)
        assert comp_signature(read()) == changed
        _, harmony = read()["takes"]
        reordered = edit(dict(op="move_take", take_id=harmony["id"], index=0))
        assert reordered["takes"][0]["name"] == "Harmony Shifted"
        preserved = comp_signature(reordered)
        stored = edit(dict(op="store_composite"))
        assert len(stored["takes"]) == 3 and len(stored["results"]) == 1
        taken = stored["results"][0]["take_id"]
        after_delete = edit(dict(op="delete_take", take_id=taken))
        assert comp_signature(after_delete) == preserved
        _, original = after_delete["takes"]
        folded = edit(dict(op="fold_take", take_id=original["id"], length_beats=2))
        assert len(folded["takes"]) == 3
        fold_step = rpc("project_history_get", **base)["undo"]["id"]
        rpc("project_undo", **base, expected_step_id=fold_step)
        assert comp_signature(read()) == preserved
        expected.append(preserved)

    assert audio_clip_signature(rpc, dict(base, **donor)) == donor_before
    job = rpc("project_export_audio", **base, mode="stems", track_ids=[track], sample_rate=48_000, bit_depth=16,
              start_beat=4, end_beat=8, output_dir=str(out / f"{name} Comp Render"))
    deadline = time.monotonic() + 30
    while job["status"] == "running" and time.monotonic() < deadline:
        time.sleep(0.25)
        job = rpc("project_export_status", export_id=job["export_id"])
    assert job["status"] == "completed", job
    with wave.open(job["files"][0]["path"], "rb") as audio:
        assert (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) == (2, 2, 48_000)
        samples = [left for left, _ in struct.iter_unpack("<hh", audio.readframes(audio.getnframes()))]
    for beat, hz, other in ((0.5, 440, 660), (2, 660, 440), (3.5, 440, 660)):
        center = round(beat * 24_000)
        segment = samples[center - 1_200:center + 1_200]
        level = tone_amplitude(segment, hz)
        assert level > 100 and tone_amplitude(segment, other) < level * 0.05, (beat, hz, level)
    print("AUDIO_COMPING_OK take editing, regions, rollback, Undo/Redo and audible 440/660/440 comp", flush=True)
    return expected, scene


def test_clip_lifecycle(rpc, base, wav):
    track = rpc("track_add", **base, kind="hybrid", name="Clip Lifecycle")["id"]
    owner = dict(base, track_id=track)
    first = rpc("scene_add", **base, name="Clip Lifecycle A")
    second = rpc("scene_add", **base, name="Clip Lifecycle B", color="#3B6086")
    third = rpc("scene_add", **base, name="Clip Lifecycle C")
    notes = [{"key": key, "start_beat": beat, "length_beats": 0.5, "velocity": 0.6}
             for key, beat in ((60, 1), (67, 3))]
    timing = {"play_start_beat": 0.25, "loop_enabled": True, "loop_start_beat": 0.5, "loop_length_beats": 2}
    for launcher in (False, True):
        placement = {"scene_index": first["scene_index"]} if launcher else {"start_beat": 2}
        scene = placement if launcher else {}
        source = rpc("clip_add_notes", **owner, **placement, name="Looped Notes", length_beats=4, notes=notes)
        locator = dict(owner, **scene, clip_id=source["id"])
        rpc("automation_set_point", **locator, mixer_parameter="pan", beat=1, value=0.57, curve=0.3)
        edited = rpc("clip_update", **locator, **timing)
        assert edited["length_beats"] == 4 and all(edited[k] == v for k, v in timing.items())
        original = rpc("automation_list", track_id=track)["lanes"][0]["automation_clips"]
        bound = next(clip for clip in original if clip["source_clip_id"] == source["id"])
        assert bound["play_start_beat"] == 0.25 and bound["loop_enabled"]
        target = {"destination_scene_index": second["scene_index"]} if launcher else {"start_beat": 12}
        copy = rpc("clip_duplicate", **locator, **target)
        assert copy["id"] != source["id"] and copy["length_beats"] == 4
        assert all(copy[k] == v for k, v in timing.items())
        rpc("clip_duplicate", **locator, **target, error="occupied" if launcher else "overlaps")
        copy_locator = dict(owner, clip_id=copy["id"])
        if launcher:
            copy_locator["scene_index"] = second["scene_index"]
        contents = rpc("clip_get", **copy_locator)
        assert [event["key"] for event in contents["events"]] == [60, 67]
        rpc("clip_edit_notes", **copy_locator, updates=[{"note_id": contents["events"][0]["id"], "key": 61}])
        assert rpc("clip_get", **locator)["events"][0]["key"] == 60
        lane = rpc("automation_list", track_id=track)["lanes"][0]
        curve = rpc("automation_get_points", **copy_locator, lane_id=lane["id"])["points"]
        assert len(curve) == 1 and math.isclose(curve[0]["curve"], 0.3, abs_tol=1e-7)
        if not launcher:
            rpc("clip_delete", **copy_locator)
            rpc("clip_get", **copy_locator, error="No clip matches")

    # Move the same scene in both directions with the clip and its automation.
    before = [scene["id"] for scene in rpc("scene_list")["scenes"]]
    moved = rpc("scene_move", **base, scene_id=second["id"], destination_index=first["scene_index"])
    assert moved["id"] == second["id"] and moved["scene_index"] == first["scene_index"]
    assert rpc("clip_get", **owner, clip_id=copy["id"], scene_index=first["scene_index"])["length_beats"] == 4
    final_index = third["scene_index"]
    moved = rpc("scene_move", **base, scene_id=second["id"], destination_index=final_index)
    assert moved["scene_index"] == final_index and moved["color"] == second["color"]
    before.remove(second["id"])
    before.insert(final_index, second["id"])
    assert [item["id"] for item in rpc("scene_list")["scenes"]] == before
    launched = rpc("scene_launch", **base, scene_id=second["id"])
    assert launched["launch_requested"] and launched["scene_index"] == final_index
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        if rpc("clip_get", **owner, clip_id=copy["id"], scene_index=final_index)["playing"]:
            break
        time.sleep(0.15)
    else:
        raise AssertionError("The clip in the launched scene did not start playing")
    rpc("clip_delete", **owner, clip_id=copy["id"], scene_index=final_index)
    rpc("clip_get", **owner, clip_id=copy["id"], scene_index=final_index, error="No clip matches")

    audio = rpc("clip_import_audio", **owner, name="Copied Audio", start_beat=20, path=str(wav))
    copied = rpc("clip_duplicate", **owner, clip_id=audio["id"], start_beat=24)
    contents = rpc("clip_get", **owner, clip_id=copied["id"])
    assert contents["length_beats"] == audio["length_beats"]
    assert Path(contents["events"][0]["path"]).resolve() == wav
    audio_track = rpc("track_add", **base, name="Launcher Audio Copy", kind="audio")["id"]
    audio_scene = rpc("scene_add", **base, name="Audio Test")["scene_index"]
    audio = rpc("clip_import_audio", **owner, name="Launcher Audio", scene_index=audio_scene, path=str(wav))
    audio_locator = dict(owner, clip_id=audio["id"], scene_index=audio["scene_index"])
    changed = rpc("clip_update", **audio_locator, play_start_beat=0.25, loop_start_beat=0.5, loop_length_beats=1)
    copy = rpc("clip_duplicate", **audio_locator, destination_track_id=audio_track, destination_scene_index=0)
    assert copy["length_beats"] == changed["length_beats"]
    locator = {"track_id": audio_track, "clip_id": copy["id"], "scene_index": 0}
    assert Path(rpc("clip_get", **locator)["events"][0]["path"]).resolve() == wav
    assert not rpc("clip_update", **base, **locator, loop_enabled=False)["loop_enabled"]
    rpc("clip_delete", **base, **locator)
    print("CLIP_LIFECYCLE_OK looped notes, audio, copied automation and scene playback", flush=True)


def launcher_landmarks_snapshot(rpc, project):
    scenes = rpc("scene_list", limit=500)["scenes"]
    copied = next(scene for scene in scenes if scene["name"] == "Landmark Copy")
    original = next(scene for scene in scenes if scene["name"] == "Landmark Source")
    assert copied["scene_index"] < original["scene_index"]
    assert copied["color"] != original["color"]
    tracks = {track["name"]: track["id"] for track in project["tracks"]}
    clips = []
    for scene in (copied, original):
        for name in ("Landmark Keys", "Landmark Audio"):
            target = {"track_id": tracks[name], "scene_index": scene["scene_index"]}
            clip_id = rpc("launcher_slot_get", **target)["clip_id"]
            clip = rpc("clip_get", **target, clip_id=clip_id)
            if name == "Landmark Keys":
                lane = next(lane for lane in rpc("automation_list", track_id=tracks[name])["lanes"]
                            if lane["name"] == "Pan")
                points = rpc("automation_get_points", **target, clip_id=clip["id"], lane_id=lane["id"])["points"]
                clips.append((clip["name"], clip["loop_length_beats"], clip["play_start_beat"],
                              tuple(event["key"] for event in clip["events"]),
                              tuple((point["beat"], point["value"]) for point in points)))
            else:
                clips.append((clip["name"], clip["length_beats"], clip["events"][0]["source_seconds"]))
    assert not rpc("launcher_slot_get", track_id=tracks["Landmark Through"],
                   scene_index=copied["scene_index"])["has_stop_button"]
    markers = [(cue["name"], cue["beat"], cue["color"], cue["comment"]) for cue in project["cues"]
               if cue["name"].startswith("Landmark")]
    return (copied["color"], original["color"], clips, markers)


def test_launcher_landmarks(rpc, base, wav):
    group = rpc("track_add", **base, kind="group", name="Landmark Group")["id"]
    keys = rpc("track_add", **base, kind="instrument", name="Landmark Keys", group_id=group)["id"]
    audio = rpc("track_add", **base, kind="audio", name="Landmark Audio")["id"]
    through = rpc("track_add", **base, kind="instrument", name="Landmark Through")["id"]
    earlier = rpc("scene_add", **base, name="Landmark Play Through")
    source = rpc("scene_add", **base, name="Landmark First", color="#3B6086")
    rpc("scene_update", **base, scene_id=source["id"], name="Landmark Source")
    source_slot = {"track_id": keys, "scene_index": source["scene_index"]}
    note = {"key": 64, "start_beat": 1, "length_beats": 0.5, "velocity": 0.7}
    created = rpc("clip_add_notes", **base, **source_slot, name="Landmark Notes", length_beats=8, notes=[note])
    rpc("clip_update", **base, **source_slot, clip_id=created["id"],
        loop_enabled=True, loop_length_beats=4, play_start_beat=0.5)
    rpc("automation_set_point", **base, **source_slot, clip_id=created["id"], mixer_parameter="pan", beat=2, value=0.61)
    audio_slot = {"track_id": audio, "scene_index": source["scene_index"]}
    sound = rpc("clip_import_audio", **base, **audio_slot, name="Landmark Recording", path=str(wav))
    rpc("clip_update", **base, **audio_slot, clip_id=sound["id"], loop_enabled=True)
    playing_through = {"track_id": through, "scene_index": earlier["scene_index"]}
    sustained = rpc("clip_add_notes", **base, **playing_through, name="Landmark Sustained", length_beats=8, notes=[note])
    rpc("clip_update", **base, **playing_through, clip_id=sustained["id"], loop_enabled=True)
    source_through = {"track_id": through, "scene_index": source["scene_index"]}
    assert rpc("launcher_slot_get", **source_through)["has_stop_button"]
    assert not rpc("launcher_slot_set_stop_button", **base, **source_through,
                   has_stop_button=False)["has_stop_button"]
    rpc("project_undo", **base, expected_label="Agent: Set Launcher Stop Button")
    assert rpc("launcher_slot_get", **source_through)["has_stop_button"]
    rpc("launcher_slot_set_stop_button", **base, **source_through, has_stop_button=False)
    rpc("launcher_slot_set_stop_button", **base, **source_slot, has_stop_button=False, error="Choose an empty")
    rpc("launcher_slot_launch", **base, **source_through, error="containing a clip")
    rpc("launcher_slot_launch", **base, **source_slot, clip_id="stale", error="No clip matches")

    def wait_for_playing(slot, expected):
        deadline = time.monotonic() + 6
        while time.monotonic() < deadline:
            if rpc("launcher_slot_get", **slot)["playing"] == expected:
                return
            time.sleep(0.1)
        raise AssertionError(f"Unexpected playing state for {slot}: expected {expected}")

    activate_test_engine(rpc, base)
    rpc("transport_play", **base)
    try:
        assert rpc("launcher_slot_launch", **base, **source_slot, clip_id=created["id"])["launch_requested"]
        wait_for_playing(source_slot, True)
        assert not rpc("launcher_slot_get", **audio_slot)["playing"]
        rpc("launcher_slot_launch", **base, **playing_through)
        wait_for_playing(playing_through, True)
        rpc("scene_launch", **base, scene_id=source["id"])
        wait_for_playing(audio_slot, True)
        assert rpc("launcher_slot_get", **playing_through)["playing"]
        rpc("launcher_slot_set_stop_button", **base, **source_through, has_stop_button=True)
        rpc("scene_launch", **base, scene_id=source["id"])
        wait_for_playing(playing_through, False)
        rpc("launcher_slot_set_stop_button", **base, **source_through, has_stop_button=False)
        rpc("scene_launch", **base, scene_id=earlier["id"])
        wait_for_playing(audio_slot, False)
        wait_for_playing(playing_through, True)
        assert rpc("launcher_slot_launch", **base, **audio_slot, clip_id=sound["id"])["launch_requested"]
        wait_for_playing(audio_slot, True)
        assert rpc("launcher_slot_get", **playing_through)["playing"]
    finally:
        rpc("transport_stop", **base)

    rpc("scene_duplicate", **base, scene_index=source["scene_index"])
    rpc("project_undo", **base, expected_label="Agent: Duplicate Scene")
    assert sum(scene["name"] == "Landmark Source" for scene in rpc("scene_list")["scenes"]) == 1
    copy = rpc("scene_duplicate", **base, scene_id=source["id"], destination_index=0)
    assert copy["id"] != source["id"] and copy["color"] == source["color"] and copy["scene_index"] == 0
    copy = rpc("scene_update", **base, scene_id=copy["id"], name="Landmark Copy", color="#F16161")
    copy_slot = {"track_id": keys, "scene_index": copy["scene_index"]}
    copy_slot["clip_id"] = rpc("launcher_slot_get", **copy_slot)["clip_id"]
    copied = rpc("clip_get", **copy_slot)
    assert copied["id"] != created["id"] and copied["events"][0]["key"] == 64
    rpc("clip_edit_notes", **base, **copy_slot,
        updates=[{"note_id": copied["events"][0]["id"], "key": 66}])
    rpc("project_edit_batch", **base, label="Reject Scene Delete", operations=[
        {"tool": "scene_delete", "arguments": {"scene_id": copy["id"]}},
        {"tool": "scene_update", "arguments": {"scene_id": "stale", "name": "Invalid"}},
    ], error="Operation 1")
    slot = {"track_id": keys, "scene_index": copy["scene_index"]}
    copy_slot["clip_id"] = rpc("launcher_slot_get", **slot)["clip_id"]
    copy = next(scene for scene in rpc("scene_list")["scenes"] if scene["name"] == "Landmark Copy")
    assert rpc("clip_get", **copy_slot)["events"][0]["key"] == 66
    removed = rpc("scene_delete", **base, scene_id=copy["id"])
    assert removed["deleted"]["name"] == "Landmark Copy"
    assert all(scene["id"] != copy["id"] for scene in rpc("scene_list")["scenes"])
    rpc("project_undo", **base, expected_label="Agent: Delete Scene")
    copy_slot["clip_id"] = rpc("launcher_slot_get", **slot)["clip_id"]
    assert rpc("clip_get", **copy_slot)["events"][0]["key"] == 66

    mark = rpc("cue_add", **base, name="Landmark Early", beat=2, comment="Original text")
    late = rpc("cue_add", **base, name="Landmark Late", beat=11)
    change = {"tool": "cue_update", "arguments": {
        "cue_id": mark["id"], "name": "Landmark Moved", "beat": 14.25, "color": "#F16161",
        "comment": "Verse after the break\nEnter with keys"}}
    remove = {"tool": "cue_delete", "arguments": {"cue_id": late["id"]}}
    rpc("cue_update", **base, cue_id=mark["id"], error="Provide name, beat, color or comment")
    rpc("cue_delete", **base, cue_id="stale", error="No cue matches")
    rpc("project_edit_batch", **base, label="Move and Remove Markers", operations=[change, remove])
    rpc("project_undo", **base, expected_label="Agent: Move and Remove Markers")
    restored = [cue for cue in rpc("project_get")["cues"] if cue["name"].startswith("Landmark")]
    assert [tuple(cue[key] for key in ("name", "beat", "color", "comment")) for cue in restored] == [
        tuple(cue[key] for key in ("name", "beat", "color", "comment")) for cue in (mark, late)
    ]
    mark, late = restored
    change["arguments"]["cue_id"] = mark["id"]
    updated = rpc("cue_update", **base, **change["arguments"])
    assert updated["id"] == mark["id"] and updated["beat"] == 14.25
    assert updated["comment"] == change["arguments"]["comment"]
    assert rpc("cue_update", **base, cue_id=late["id"], comment="temporary")["comment"] == "temporary"
    assert rpc("cue_update", **base, cue_id=late["id"], comment="") == late
    cues = [cue for cue in rpc("project_get")["cues"] if cue["name"].startswith("Landmark")]
    assert cues == [late, updated]
    assert rpc("cue_delete", **base, cue_id=late["id"])["deleted"] == late
    sections = rpc("arrangement_list_sections")["sections"]
    assert any(section["start_cue_id"] == mark["id"] and section["start_beat"] == 14.25 for section in sections)
    snapshot = launcher_landmarks_snapshot(rpc, rpc("project_get"))
    assert snapshot[2][0][:4] == ("Landmark Notes", 4, 0.5, (66,))
    assert snapshot[2][2][:4] == ("Landmark Notes", 4, 0.5, (64,))
    assert snapshot[2][0][4] == snapshot[2][2][4] and len(snapshot[2][0][4]) == 1
    assert snapshot[2][1] == snapshot[2][3] and snapshot[2][1][0] == "Landmark Recording"
    assert snapshot[3] == [("Landmark Moved", 14.25, updated["color"], updated["comment"])]
    print("LAUNCHER_LANDMARKS_OK single clip launch, empty-slot setting, scene edits, cue edits, Undo and rollback", flush=True)
    return snapshot


def check_restored_clip_lifecycle(rpc, track):
    scenes = rpc("scene_list")["scenes"]
    assert [scene["name"] for scene in scenes if scene["name"].startswith("Clip Lifecycle ")] == [
        "Clip Lifecycle A", "Clip Lifecycle C", "Clip Lifecycle B"]
    arr = rpc("clips_list", track_id=track)["items"]
    assert [(item["start_beat"], item["name"]) for item in arr] == [
        (2, "Looped Notes"), (20, "Copied Audio"), (24, "Copied Audio")]
    launcher = rpc("clips_list", track_id=track, view="launcher")["items"]
    assert next(item for item in launcher if item["scene_name"] == "Clip Lifecycle B")["clip"] is None
    source = next(item["clip"] for item in launcher if item["scene_name"] == "Clip Lifecycle A")
    assert source["length_beats"] == 4 and source["loop_enabled"] and source["play_start_beat"] == 0.25


def test_transport(rpc, base):
    def wait_for_transport(matches):
        deadline = time.monotonic() + 4
        while time.monotonic() < deadline:
            state = rpc("transport_get", **base)
            if matches(state):
                return state
            time.sleep(0.05)
        raise AssertionError(state)

    deadline = time.monotonic() + 6
    engine = rpc("audio_engine_status", **base)
    while engine["state"] == "connecting" and time.monotonic() < deadline:
        time.sleep(0.1)
        engine = rpc("audio_engine_status", **base)
    assert engine["state"] == "connected" and engine["connected"], engine
    rpc("transport_seek", project_id="stale", position_beat=1, error="active project changed")
    moved = rpc("transport_seek", **base, position_beat=3.25)
    assert not moved["playing"] and moved["position_beat"] == 3.25, moved
    still = rpc("transport_stop", **base)
    assert not still["playing"] and math.isclose(still["position_beat"], 3.25, abs_tol=0.002), still
    assert rpc("transport_play", **base)["playing"]
    wait_for_transport(lambda state: state["playing_on_engine"] and state["position_beat"] > 3.25)
    assert rpc("transport_seek", **base, position_beat=12)["playing"]
    wait_for_transport(lambda state: state["playing_on_engine"] and 12 <= state["position_beat"] < 15)
    assert not rpc("transport_stop", **base)["playing"]
    wait_for_transport(lambda state: not state["playing_on_engine"])

    rpc("transport_set_loop", **base, start_beat=2, end_beat=2.1, enabled=True, error="at least 0.25")
    loop = rpc("transport_set_loop", **base, start_beat=2, end_beat=3, enabled=True)["loop"]
    assert loop == {"enabled": True, "start_beat": 2, "end_beat": 3, "length_beats": 1}, loop
    shifted = rpc("transport_set_loop", **base, start_beat=2.5)["loop"]
    assert shifted["enabled"] and shifted["start_beat"] == 2.5 and shifted["end_beat"] == 3.5, shifted
    assert rpc("transport_play", **base, position_beat=2.5)["playing"]
    wait_for_transport(lambda state: state["playing_on_engine"])
    time.sleep(0.85)
    looped = rpc("transport_get", **base)
    assert looped["playing_on_engine"] and 2.49 <= looped["position_beat"] <= 3.51, looped
    assert not rpc("transport_stop", **base)["playing"]
    wait_for_transport(lambda state: not state["playing_on_engine"])
    loop = rpc("transport_set_loop", **base, enabled=False)["loop"]
    assert not loop["enabled"] and loop["start_beat"] == 2.5 and loop["end_beat"] == 3.5
    assert rpc("transport_seek", **base, position_beat=0)["position_beat"] == 0
    print("TRANSPORT_OK play, stop, seek while stopped and playing, and native Arranger loop")


def test_cue_transport(rpc, base):
    def transport():
        return rpc("transport_get", **base)

    def wait_for_transport(check):
        deadline = time.monotonic() + 9
        while time.monotonic() < deadline:
            state = transport()
            if check(state):
                return state
            time.sleep(0.04)
        raise AssertionError(state)

    rpc("project_update", **base, tempo_bpm=60, numerator=4, denominator=4)
    early = rpc("cue_add", **base, name="Cue One", beat=12)
    late = rpc("cue_add", **base, name="Cue Two", beat=24)
    rpc("transport_seek", **base, position_beat=0)
    rpc("cue_transport", **base, action="jump", direction="previous", error="no cue marker in that direction")
    rpc("cue_transport", **base, action="jump", cue_id="stale", error="No cue matches")
    rpc("cue_transport", **base, action="jump", cue_id=early["id"], direction="next", error="Choose cue_id or direction")
    rpc("cue_transport", project_id="stale", action="jump", direction="next", error="active project changed")
    jumped = rpc("cue_transport", **base, action="jump", direction="next")
    assert jumped["cue_id"] == early["id"] and jumped["target_beat"] == 12
    assert jumped["transport"]["play_start_beat"] == 12 and not jumped["transport"]["playing"], jumped
    rpc("transport_seek", **base, position_beat=32)
    wait_for_transport(lambda state: state["position_beat"] == 32)
    jumped = rpc("cue_transport", **base, action="jump", direction="previous")
    assert jumped["cue_id"] == late["id"] and jumped["transport"]["play_start_beat"] == 24, jumped

    activate_test_engine(rpc, base)
    direct = rpc("cue_transport", **base, action="launch", cue_id=early["id"])
    assert direct["action_requested"] == "launch" and direct["target_beat"] == 12
    try:
        wait_for_transport(lambda state: state["playing_on_engine"] and 12 <= state["position_beat"] < 14)
    finally:
        rpc("transport_stop", **base)
    rpc("transport_play", **base, position_beat=0.5)
    try:
        wait_for_transport(lambda state: 0.5 <= state["position_beat"] < 3)
        launch = rpc("cue_transport", **base, action="launch", direction="next")
        assert launch["cue_id"] == early["id"]
        assert launch["transport"]["pending_jump_beat"] == 12 and launch["transport"]["position_beat"] < 4, launch
        # The engine remains before the next bar while the cue is queued.
        pending = transport()
        assert pending["position_beat"] < 4 and pending["pending_jump_beat"] == 12, pending
        wait_for_transport(lambda state: 12 <= state["position_beat"] < 15 and state["pending_jump_beat"] is None)
        jumped = rpc("cue_transport", **base, action="jump", direction="next")
        assert jumped["cue_id"] == late["id"] and jumped["transport"]["playing"]
        wait_for_transport(lambda state: 24 <= state["position_beat"] < 27 and state["pending_jump_beat"] is None)
    finally:
        rpc("transport_stop", **base)
    moved = rpc("cue_update", **base, cue_id=early["id"], beat=36)
    assert moved["id"] == early["id"]
    rpc("transport_seek", **base, position_beat=18)
    wait_for_transport(lambda state: state["position_beat"] == 18)
    assert rpc("cue_transport", **base, action="jump", direction="next")["cue_id"] == late["id"]
    rpc("project_undo", **base, expected_label="Agent: Update Cue Marker")
    print("CUE_TRANSPORT_OK adjacent and direct navigation, immediate launch from stop and quantized launch while playing", flush=True)


def meter_signature(rpc, base):
    result = rpc("arrangement_meter_list", **base)
    return result["base"], [(item["beat"], item["signature"]) for item in result["items"]]


def test_arrangement_meter(rpc, base):
    def meter(**kwargs):
        return rpc("arrangement_meter_list", **base, **kwargs)

    def edit(action, **kwargs):
        return rpc("arrangement_meter_edit", **base, action=action, **kwargs)

    base_meter = {"numerator": 4, "numerator_groups": [4], "denominator": 4, "ticks": 16}
    assert meter(at_beat=0)["effective"]["signature"] == base_meter
    assert meter()["items"] == []
    initial = edit("add", beat=0, numerator_groups=[3], denominator=4)
    assert meter(at_beat=0)["effective"]["signature"] == initial["signature"]
    rpc("project_undo", **base, expected_label="Agent: Add Time Signature Change")
    assert meter()["items"] == []
    first = edit("add", beat=8, numerator_groups=[3, 2], denominator=8, ticks=24)
    second = edit("add", beat=18, numerator_groups=[7], denominator=8, ticks=16)
    origin, _, _ = meter()["items"]
    assert origin["beat"] == 0 and origin["signature"] == base_meter
    original_map = meter_signature(rpc, base)
    assert meter(at_beat=9)["effective"]["signature"] == first["signature"]
    assert meter(at_beat=19, offset=2, limit=1)["items"] == [second]
    assert meter(at_beat=19)["effective"]["signature"] == second["signature"]
    assert meter(at_beat=7.5)["effective"]["signature"] == base_meter
    edit("add", beat=8.00000001, error="already exists")
    edit("add", beat=9, denominator=16, ticks=12, error="does not support")
    edit("add", beat=9, numerator_groups=[1.5], error="integers from 1 to 63")
    edit("update", signature_id=first["id"], error="Provide numerator_groups")
    edit("update", signature_id="stale", beat=6, error="No time signature change matches")
    edit("update", signature_id=first["id"], beat=18, error="already exists")
    crossed = edit("update", signature_id=first["id"], beat=24.5)
    assert crossed["id"] == first["id"]
    assert [item["id"] for item in meter()["items"]] == [origin["id"], second["id"], first["id"]]
    assert meter(at_beat=19)["effective"]["signature"] == second["signature"]
    assert meter(at_beat=25)["effective"]["signature"] == first["signature"]
    rpc("project_undo", **base, expected_label="Agent: Update Time Signature Change")
    assert meter_signature(rpc, base) == original_map
    origin, first, second = meter()["items"]
    moved = edit("update", signature_id=first["id"], beat=12, numerator_groups=[2, 2, 3])
    assert moved["id"] == first["id"] and moved["beat"] == 12 and moved["signature"] == {
        "numerator": 7, "numerator_groups": [2, 2, 3], "denominator": 8, "ticks": 24}
    assert meter(at_beat=9)["effective"]["signature"] == base_meter
    assert meter(at_beat=13)["effective"]["signature"] == moved["signature"]
    rpc("project_undo", **base, expected_label="Agent: Update Time Signature Change")
    assert meter_signature(rpc, base) == original_map
    origin, first, second = meter()["items"]
    moved = edit("update", signature_id=first["id"], beat=12, numerator_groups=[2, 2, 3])
    expected = meter_signature(rpc, base)
    add = {"tool": "arrangement_meter_edit", "arguments": {"action": "add", "beat": 4}}
    invalid = {"tool": "arrangement_meter_edit", "arguments": {"action": "update",
                                                              "signature_id": moved["id"], "beat": 18}}
    rpc("project_edit_batch", **base, label="Reject Meter Batch", operations=[add, invalid], error="Operation 1")
    assert meter_signature(rpc, base) == expected
    remove = {"tool": "arrangement_meter_edit", "arguments": {"action": "delete", "signature_id": second["id"]}}
    rpc("project_edit_batch", **base, label="Edit Meter Together", operations=[add, remove])
    assert [item["beat"] for item in meter()["items"]] == [0, 4, 12]
    rpc("project_undo", **base, expected_label="Agent: Edit Meter Together")
    assert meter_signature(rpc, base) == expected
    current = meter()["items"][2]
    assert edit("delete", signature_id=current["id"])["deleted"] == current
    assert meter(at_beat=19)["effective"]["signature"] == moved["signature"]
    updated_base = edit("set_base", numerator_groups=[2, 3], denominator=8, ticks=16)["base"]
    assert meter(at_beat=0)["base"] == updated_base
    assert meter(at_beat=0)["effective"]["signature"] == base_meter
    updated_origin = edit("update", signature_id=origin["id"], numerator_groups=[2, 3], denominator=8)["signature"]
    assert meter(at_beat=0)["effective"]["signature"] == updated_origin == updated_base
    assert meter(at_beat=13)["effective"]["signature"] == moved["signature"]
    assert rpc("project_get", **base)["time_signature"] == [5, 8]
    print("ARRANGEMENT_METER_OK base, beat queries, additive groupings, ticks, edits, validation, Undo and rollback", flush=True)
    return meter_signature(rpc, base)


def tempo_signature(rpc, base, **target):
    result = rpc("arrangement_tempo_list", **base, **target)
    return [
        {key: value for key, value in point.items() if key != "id"} for point in result["points"]
    ]


def test_tempo_from_audio(mcp, base, wav):
    make_audio(wav, seconds=4)
    tool = "arrangement_tempo_from_audio"
    track = mcp("track_add", **base, name="Tempo Reference", kind="audio")["id"]
    owner = dict(base, track_id=track)
    clip = mcp("clip_import_audio", **owner, start_beat=16, path=str(wav))
    assert clip["length_beats"] == 8, clip
    source = dict(owner, clip_id=clip["id"])
    event, = mcp("clip_get", **source)["events"]
    mcp("clip_edit_audio_events", **source, operations=[
        {"op": "set_properties", "event_id": event["id"], "warp_mode": "raw"},
    ])
    mcp(tool, **source, error="beat-marker map")
    assert tempo_signature(mcp, base) == []
    notes = mcp("track_add", **base, name="Note Reference", kind="instrument")["id"]
    note_clip = mcp("clip_add_notes", **base, track_id=notes, name="Notes", start_beat=16, length_beats=4,
                    notes=[{"key": 60, "start_beat": 0, "length_beats": 1}])

    mcp(tool, **base, track_id=notes, clip_id=note_clip["id"], error="Choose an Arranger audio clip")
    mcp(tool, **owner, clip_id="missing", error="No clip matches")

    markers = [{"beat": beat, "source_seconds": seconds}
               for beat, seconds in ((0, 0), (2, 0.75), (4, 2.25), (8, 4))]
    mcp("clip_edit_audio_events", **source, operations=[
        {"op": "set_properties", "event_id": event["id"], "warp_mode": "stretch"},
        {"op": "set_warp_markers", "event_id": event["id"], "markers": markers},
    ])
    original_audio = audio_clip_signature(mcp, source)

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    undo_label = "Agent: Apply Tempo Curve to Arranger"
    mcp(tool, **source)
    assert [round(position(beat)["bpm"], 4) for beat in (15, 17, 19, 22, 25)] == [120, 160, 80, 137.1429, 120]
    assert mcp("project_undo", **base, expected_label=undo_label)["undone"]
    assert tempo_signature(mcp, base) == []

    tempo_clip = mcp("arrangement_tempo_edit", **base, action="create_clip", start_beat=17, length_beats=5)
    mcp("arrangement_tempo_edit", **base, action="set", automation_clip_id=tempo_clip["id"], beat=0, bpm=100)
    mcp(tool, **source)
    assert mcp("arrangement_tempo_list", **base)["automation_clips"] == []
    assert math.isclose(position(19)["bpm"], 80, abs_tol=1e-6)
    assert mcp("project_undo", **base, expected_label=undo_label)["undone"]
    restored_tempo_clip, = mcp("arrangement_tempo_list", **base)["automation_clips"]
    assert restored_tempo_clip["start_beat"] == 17 and math.isclose(position(19)["bpm"], 100, abs_tol=1e-6)
    mcp("arrangement_tempo_edit", **base, action="delete_clip", automation_clip_id=restored_tempo_clip["id"])

    for beat, bpm in ((8, 110), (18.5, 115), (28, 130)):
        mcp("arrangement_tempo_edit", **base, action="set", beat=beat, bpm=bpm, interpolation="linear")
    original = tempo_signature(mcp, base)
    outside_beats = [0, 8, 15, 15.75, 24.25, 25, 28, 32]
    outside_bpm = [position(beat)["bpm"] for beat in outside_beats]
    operation = {"tool": tool, "arguments": {"track_id": track, "clip_id": clip["id"]}}
    mcp("project_edit_batch", **base, label="Reject Audio Tempo", operations=[
        operation, {"tool": tool, "arguments": {"track_id": track, "clip_id": "missing"}},
    ], error="Operation 1")
    assert tempo_signature(mcp, base) == original

    result = mcp(tool, **source)
    assert (result["clip_id"], result["start_beat"], result["end_beat"]) == (clip["id"], 16, 24), result
    curve = tempo_signature(mcp, base)
    assert curve != original and not any(point["beat"] == 18.5 for point in curve), curve
    after_outside = [position(beat)["bpm"] for beat in outside_beats]
    assert all(math.isclose(a, b, abs_tol=1e-6) for a, b in zip(after_outside, outside_bpm)), (outside_bpm, after_outside, curve)
    origin = position(16)["seconds"]
    for marker in markers:
        target = position(16 + marker["beat"])
        assert math.isclose(target["seconds"] - origin, marker["source_seconds"], abs_tol=0.008), (target, marker, curve)
    for beat, bpm in ((17, 160), (19, 80), (22, 240 / 1.75)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], bpm, abs_tol=0.01), (actual, bpm, curve)

    undone = mcp("project_undo", **base, expected_label=undo_label)
    assert undone["undone"]
    assert tempo_signature(mcp, base) == original
    assert audio_clip_signature(mcp, source) == original_audio
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == curve
    print("TEMPO_FROM_AUDIO_OK beat markers, elapsed seconds, surrounding ramps, tempo clips, Undo, Redo and rollback", flush=True)
    return position(22)


def import_warped_audio(mcp, owner, wav, start, mapping):
    clip = mcp("clip_import_audio", **owner, start_beat=start, path=str(wav))
    assert clip["length_beats"] == 8, clip
    source = dict(owner, clip_id=clip["id"])
    event, = mcp("clip_get", **source)["events"]
    mcp("clip_edit_audio_events", **source, operations=[
        {"op": "set_properties", "event_id": event["id"], "warp_mode": "stretch"},
        {"op": "set_warp_markers", "event_id": event["id"],
         "markers": [{"beat": beat, "source_seconds": seconds} for beat, seconds in mapping]},
    ])
    return source


def test_tempo_from_audio_range(mcp, base, wav):
    tool = "arrangement_tempo_from_audio"
    track = mcp("track_add", **base, name="Tempo Range Reference", kind="audio")["id"]
    owner = dict(base, track_id=track)
    sources = [
        import_warped_audio(mcp, owner, wav, 48, ((0, 0), (2, 0.75), (4, 2.25), (8, 4))),
        import_warped_audio(mcp, owner, wav, 58, ((0, 0), (2, 1), (4, 1.5), (8, 4))),
    ]

    other_track = mcp("track_add", **base, name="Unselected Reference", kind="audio")["id"]
    other = mcp("clip_duplicate", **sources[0], destination_track_id=other_track, start_beat=48)
    other_source = dict(base, track_id=other_track, clip_id=other["id"])
    other_event, = mcp("clip_get", **other_source)["events"]
    mcp("clip_edit_audio_events", **other_source, operations=[
        {"op": "set_warp_markers", "event_id": other_event["id"],
         "markers": [{"beat": 0, "source_seconds": 0}, {"beat": 8, "source_seconds": 4}]},
    ])
    all_sources = [*sources, other_source]
    audio_before = [audio_clip_signature(mcp, source) for source in all_sources]
    for beat, bpm in ((40, 100), (52, 115), (57, 150), (68, 131)):
        mcp("arrangement_tempo_edit", **base, action="set", beat=beat, bpm=bpm, interpolation="linear")
    original = tempo_signature(mcp, base)
    selection = {"start_beat": 49, "end_beat": 63}

    mcp(tool, **sources[0], **selection, error="Provide either")
    mcp(tool, **owner, start_beat=49, error="Provide either")
    mcp(tool, **owner, start_beat=63, end_beat=49, error="at least 1/960 beat")
    mcp(tool, **owner, start_beat=56, end_beat=58, error="beat-marker map")
    mcp(tool, **dict(owner, project_id="stale"), **selection, error="active project changed")
    assert tempo_signature(mcp, base) == original

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    outside_beats = (48, 48.75, 63.25, 65, 68)
    outside_bpm = [position(beat)["bpm"] for beat in outside_beats]
    operations = [{"tool": tool, "arguments": {"track_id": track, **selection}},
                  {"tool": tool, "arguments": {"track_id": track, "start_beat": 56, "end_beat": 58}}]
    mcp("project_edit_batch", **base, label="Reject Audio Tempo Range", operations=operations, error="Operation 1")
    assert tempo_signature(mcp, base) == original

    result = mcp(tool, **owner, **selection)
    assert (result["start_beat"], result["end_beat"]) == (49, 63), result
    assert result["clip_ids"] == [source["clip_id"] for source in sources], result
    curve = tempo_signature(mcp, base)
    outside_after = [position(beat)["bpm"] for beat in outside_beats]
    assert all(math.isclose(a, b, abs_tol=1e-6) for a, b in zip(outside_bpm, outside_after)), (outside_after, curve)
    gap_midpoint = (240 / 1.75 + 120) / 2
    for beat, bpm in ((49.5, 160), (51, 80), (54, 240 / 1.75), (57, gap_midpoint),
                      (59, 120), (61, 240), (62.5, 96)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], bpm, abs_tol=0.01), (actual, bpm, curve)
    for start, markers in ((49, ((50, 0.375), (52, 1.875), (56, 3.625))),
                           (58, ((60, 1), (62, 1.5), (63, 2.125)))):
        origin = position(start)["seconds"]
        for beat, expected in markers:
            actual = position(beat)
            assert math.isclose(actual["seconds"] - origin, expected, abs_tol=0.008), (actual, expected, curve)
    assert [audio_clip_signature(mcp, source) for source in all_sources] == audio_before

    undone = mcp("project_undo", **base, expected_label="Agent: Apply Tempo Curve to Arranger")
    assert undone["undone"] and tempo_signature(mcp, base) == original
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == curve
    print("TEMPO_FROM_AUDIO_RANGE_OK two clips, partial edges, gap, track scope, marker timing, Undo/Redo and rollback", flush=True)
    return position(61)


def test_tempo_from_audio_tracks(mcp, base, wav):
    tool = "arrangement_tempo_from_audio"
    first, second, masked = (mcp("track_add", **base, name=name, kind="audio")["id"]
                             for name in ("Preferred Tempo", "Secondary Tempo", "Masked Tempo"))
    map_a = ((0, 0), (2, 0.75), (4, 2.25), (8, 4))
    map_b = ((0, 0), (2, 1), (4, 1.5), (8, 4))
    sources = [
        import_warped_audio(mcp, dict(base, track_id=second), wav, 76, map_b),
        import_warped_audio(mcp, dict(base, track_id=first), wav, 86, map_a),
        import_warped_audio(mcp, dict(base, track_id=second), wav, 88, map_b),
        import_warped_audio(mcp, dict(base, track_id=masked), wav, 86, ((0, 0), (8, 4))),
    ]
    audio_before = [audio_clip_signature(mcp, source) for source in sources]
    for beat, bpm in ((72, 110), (85, 147), (90, 115), (100, 132)):
        mcp("arrangement_tempo_edit", **base, action="set", beat=beat, bpm=bpm, interpolation="linear")
    original = tempo_signature(mcp, base)
    selection = {"track_ids": [first, second, masked], "start_beat": 77, "end_beat": 95}
    mcp(tool, **base, **selection, track_id=first, error="Unknown field: track_id")
    mcp(tool, **base, **dict(selection, track_ids=[first, first]), error="Track IDs must be unique")
    mcp(tool, **base, **dict(selection, track_ids=[first, "missing"]), error="No track matches")
    mcp(tool, **base, **dict(selection, start_beat=84, end_beat=86), error="beat-marker map")

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    def expect_positions(expected_bpm):
        for beat, bpm in expected_bpm:
            actual = position(beat)
            assert math.isclose(actual["bpm"], bpm, abs_tol=0.01), (actual, bpm, tempo_signature(mcp, base))

    outside_beats = (76.75, 95.25, 99)
    outside_bpm = [(beat, position(beat)["bpm"]) for beat in outside_beats]
    mcp("project_edit_batch", **base, label="Reject Multi-Track Tempo", operations=[
        {"tool": tool, "arguments": selection},
        {"tool": tool, "arguments": dict(selection, track_ids=["missing"])},
    ], error="Operation 1")
    assert tempo_signature(mcp, base) == original

    label = "Agent: Apply Tempo Curve to Arranger"
    mcp(tool, **base, **dict(selection, track_ids=[second, first, masked]))
    expect_positions(((87, 160), (89, 120), (91, 240), (93, 96)))
    assert mcp("project_undo", **base, expected_label=label)["undone"]
    assert tempo_signature(mcp, base) == original

    result = mcp(tool, **base, **selection)
    assert result["track_ids"] == selection["track_ids"]
    assert (result["start_beat"], result["end_beat"]) == (77, 95)
    assert result["clip_ids"] == [source["clip_id"] for source in sources[:3]], result
    expect_positions((*outside_bpm, (77.5, 120), (79, 240), (82, 96), (85, 128),
                      (87, 160), (89, 80), (91, 240 / 1.75), (94.5, 96)))
    for start, markers in ((77, ((78, 0.5), (80, 1), (84, 3.5))),
                           (86, ((88, 0.75), (90, 2.25), (94, 4))),
                           (94, ((95, 0.625),))):
        origin = position(start)["seconds"]
        for beat, seconds in markers:
            actual = position(beat)["seconds"] - origin
            assert math.isclose(actual, seconds, abs_tol=0.008), (start, beat, seconds, actual)
    assert [audio_clip_signature(mcp, source) for source in sources] == audio_before
    curve = tempo_signature(mcp, base)
    undone = mcp("project_undo", **base, expected_label=label)
    assert undone["undone"] and tempo_signature(mcp, base) == original
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == curve
    print("TEMPO_FROM_AUDIO_TRACKS_OK multiple tracks, gap, overlap priority in both orders, resumed source, Undo and rollback", flush=True)
    return position(94.5)


def test_tempo_from_selected_clips(mcp, base, wav):
    tool = "arrangement_tempo_from_audio"
    first, second = (mcp("track_add", **base, name=name, kind="audio")["id"]
                     for name in ("Selected Clips A", "Selected Clips B"))
    owner_a, owner_b = (dict(base, track_id=track) for track in (first, second))
    map_a = ((0, 0), (2, 0.75), (4, 2.25), (8, 4))
    map_b = ((0, 0), (2, 1), (4, 1.5), (8, 4))
    a = import_warped_audio(mcp, owner_a, wav, 108, map_a)
    b = import_warped_audio(mcp, owner_b, wav, 124, map_b)
    overlap = import_warped_audio(mcp, owner_b, wav, 112, map_b)
    omitted = import_warped_audio(mcp, owner_a, wav, 116, ((0, 0), (8, 2.4)))
    raw = mcp("clip_import_audio", **owner_a, start_beat=140, path=str(wav))
    inputs = [a, b, overlap, omitted]
    before_audio = [audio_clip_signature(mcp, source) for source in inputs]

    def locator(source):
        return {key: source[key] for key in ("track_id", "clip_id")}

    for beat, bpm in ((104, 112), (120, 163), (136, 132)):
        mcp("arrangement_tempo_edit", **base, action="set", beat=beat, bpm=bpm, interpolation="linear")
    baseline = tempo_signature(mcp, base)
    chosen = [locator(b), locator(a)]
    mcp(tool, **base, clips=[], error="Choose at least one clip")
    mcp(tool, **base, clips=chosen, end_beat=132, error="Unknown field: end_beat")
    mcp(tool, **base, clips=[chosen[0], chosen[0]], error="Clip IDs must be unique")
    mcp(tool, **base, clips=[chosen[0], dict(chosen[1], track_id=second)], error="No clip matches")
    mcp(tool, **base, clips=[chosen[0], {"track_id": first, "clip_id": raw["id"]}], error="beat-marker map")
    assert tempo_signature(mcp, base) == baseline

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    def expect(beat, bpm):
        actual = position(beat)
        assert math.isclose(actual["bpm"], bpm, abs_tol=0.01), (actual, bpm, tempo_signature(mcp, base))

    outside = [(beat, position(beat)["bpm"]) for beat in (107.75, 132.25, 136)]
    mcp("project_edit_batch", **base, label="Reject Explicit Tempo Clips", operations=[
        {"tool": tool, "arguments": {"clips": chosen}},
        {"tool": tool, "arguments": {"clips": [{"track_id": first, "clip_id": "missing"}]}},
    ], error="Operation 1")
    assert tempo_signature(mcp, base) == baseline

    label = "Agent: Apply Tempo Curve to Arranger"
    mcp(tool, **base, clips=[locator(overlap), *chosen])
    expect(114.5, 240)
    assert mcp("project_undo", **base, expected_label=label)["undone"]
    mcp(tool, **base, clips=[*chosen[::-1], locator(overlap)])
    expect(114.5, 240 / 1.75)
    expect(117, 96)
    assert mcp("project_undo", **base, expected_label=label)["undone"]
    assert tempo_signature(mcp, base) == baseline

    result = mcp(tool, **base, clips=chosen)
    assert (result["start_beat"], result["end_beat"]) == (108, 132), result
    assert result["selected_clip_ids"] == [b["clip_id"], a["clip_id"]]
    assert result["clip_ids"] == [a["clip_id"], b["clip_id"]]
    for beat, bpm in (*outside, (109, 160), (111, 80), (114, 240 / 1.75),
                      (120, (240 / 1.75 + 120) / 2), (125, 120), (127, 240), (130, 96)):
        expect(beat, bpm)
    for start in (108, 124):
        duration = position(start + 8)["seconds"] - position(start)["seconds"]
        assert math.isclose(duration, 4, abs_tol=0.008), (start, duration)
    assert [audio_clip_signature(mcp, source) for source in inputs] == before_audio
    curve = tempo_signature(mcp, base)
    undone = mcp("project_undo", **base, expected_label=label)
    assert undone["undone"] and tempo_signature(mcp, base) == baseline
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == curve
    print("TEMPO_FROM_SELECTED_CLIPS_OK exact clip scope, gaps, clip priority, marker timing, Undo and rollback", flush=True)
    return position(127)


def tempo_pulse(rate):
    return struct.pack("<4800h", *(
        round(19_000 * math.exp(-index / 830) * math.sin(2 * math.pi * 70 * index / rate)
              + 9_000 * math.exp(-index / 90) * math.sin(2 * math.pi * 1900 * index / rate))
        for index in range(4800)
    ))


def make_tempo_audio(path, *tempos):
    rate = 48_000
    click = tempo_pulse(rate)
    pad = bytes(4800)
    with wave.open(str(path), "wb") as output:
        output.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        for bpm in tempos:
            stride = round(rate * 60 / bpm)
            beat = pad + click + bytes(2 * (stride - 7200))
            output.writeframes(beat * 24)


def test_tempo_detection(mcp, base, out, wav):
    tool = "arrangement_tempo_detect_from_audio"
    first, second = (mcp("track_add", **base, name=name, kind="audio")["id"]
                     for name in ("Detected Tempo A", "Detected Tempo B"))
    owners = [dict(base, track_id=track) for track in (first, second)]
    sources = []
    for owner, beat, bpm, name in zip(owners, (150, 190), (96, 144), ("Pulse A.wav", "Pulse B.wav")):
        file = out / name
        make_tempo_audio(file, bpm)
        clip = mcp("clip_import_audio", **owner, start_beat=beat, path=str(file))
        sources.append(dict(owner, clip_id=clip["id"]))
    manual = import_warped_audio(mcp, owners[0], wav, 230, ((0, 0), (8, 4)))
    silent_wav = out / "Silence.wav"
    with wave.open(str(silent_wav), "wb") as output:
        output.setparams((1, 2, 48_000, 0, "NONE", "not compressed"))
        output.writeframes(bytes(2 * 48_000 * 12))
    silent = mcp("clip_import_audio", **owners[1], start_beat=260, path=str(silent_wav))
    locators = [{key: source[key] for key in ("track_id", "clip_id")} for source in (*sources, manual)]
    original_clips = [audio_clip_signature(mcp, source) for source in (*sources, manual)]
    assert all(events[0]["warp_mode"] == "raw" for _, _, events in original_clips[:2]), original_clips
    original = tempo_signature(mcp, base)
    mcp(tool, **base, clips=locators, min_bpm=140, max_bpm=100, error="max_bpm must be greater")
    mcp(tool, **base, clips=[locators[0], {"track_id": second, "clip_id": silent["id"]}], error="no usable tempo")
    assert tempo_signature(mcp, base) == original
    assert audio_clip_signature(mcp, sources[0]) == original_clips[0]

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    outside = [(beat, position(beat)["bpm"]) for beat in (149, 239, 250)]
    result = mcp(tool, **base, clips=locators)
    assert (result["start_beat"], result["end_beat"]) == (150, 238), result
    assert result["clip_ids"] == [locator["clip_id"] for locator in locators], result
    assert [item["clip_id"] for item in result["detected_events"]] == [source["clip_id"] for source in sources], result
    assert all(item["beat_marker_count"] >= 2 for item in result["detected_events"]), result
    assert audio_clip_signature(mcp, manual) == original_clips[-1]
    for beat, bpm in (*outside, (155, 96), (195, 144), (232, 120)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], bpm, abs_tol=3), (actual, bpm, tempo_signature(mcp, base))
    for start, bpm in ((154, 96), (194, 144)):
        duration = position(start + 8)["seconds"] - position(start)["seconds"]
        assert math.isclose(duration, 480 / bpm, abs_tol=0.12), (start, duration, tempo_signature(mcp, base))
    actual_clips = [audio_clip_signature(mcp, source) for source in sources]
    curve = tempo_signature(mcp, base)
    assert all(events[0]["warp_mode"] != "raw" and len(events[0]["warp_markers"]) >= 2 for _, _, events in actual_clips)
    undone = mcp("project_undo", **base, expected_label="Agent: Detect Audio Tempo to Arranger")
    assert undone["undone"] and tempo_signature(mcp, base) == original
    assert [audio_clip_signature(mcp, source) for source in (*sources, manual)] == original_clips
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == curve
    assert [audio_clip_signature(mcp, source) for source in sources] == actual_clips
    print("TEMPO_DETECTION_OK raw events at different tempos, silence rejection, existing markers, native timing and joint Undo", flush=True)
    return position(195), actual_clips


def test_internal_tempo_changes(mcp, base, out, wav):
    variable_track, other_track = (mcp("track_add", **base, name=name, kind="audio")["id"]
                                   for name in ("Variable Tempo Source", "Additional Tempo Source"))
    gesture = out / "Two Pulse Rates.wav"
    make_tempo_audio(gesture, 96, 144)
    owner = dict(base, track_id=variable_track)
    clip = mcp("clip_import_audio", **owner, start_beat=300, path=str(gesture))
    source = dict(owner, clip_id=clip["id"])
    other = import_warped_audio(mcp, dict(base, track_id=other_track), wav, 366, ((0, 0), (8, 4)))
    raw = audio_clip_signature(mcp, source)
    assert raw[2][0]["warp_mode"] == "raw"
    mcp("arrangement_tempo_edit", **base, action="set", beat=288, bpm=108, interpolation="linear")
    mcp("arrangement_tempo_edit", **base, action="set", beat=400, bpm=128)
    original = tempo_signature(mcp, base)

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    outside = [(beat, position(beat)["bpm"]) for beat in (298, 375, 399)]
    result = mcp("arrangement_tempo_detect_from_audio", **base,
                 clips=[{key: item[key] for key in ("track_id", "clip_id")} for item in (source, other)])
    assert result["clip_ids"] == [source["clip_id"], other["clip_id"]], result
    detected, = result["detected_events"]
    assert detected["clip_id"] == source["clip_id"] and detected["beat_marker_count"] >= 3, detected
    for beat, bpm in ((307, 96), (318, 96), (331, 144), (340, 144), (368, 120)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], bpm, abs_tol=2), (actual, bpm, tempo_signature(mcp, base))
    for start, end, bpm in ((306, 316, 96), (329, 339, 144)):
        duration = position(end)["seconds"] - position(start)["seconds"]
        assert math.isclose(duration, (end - start) * 60 / bpm, abs_tol=0.06), (start, bpm, duration)
    after = audio_clip_signature(mcp, source)
    assert any(abs(marker["source_seconds"] - 15) < 0.15 for marker in after[2][0]["warp_markers"]), after
    for beat, bpm in outside:
        assert math.isclose(position(beat)["bpm"], bpm, abs_tol=1e-6)

    final = tempo_signature(mcp, base)
    undone = mcp("project_undo", **base, expected_label="Agent: Detect Audio Tempo to Arranger")
    assert undone["undone"] and tempo_signature(mcp, base) == original
    assert audio_clip_signature(mcp, source) == raw
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == final and audio_clip_signature(mcp, source) == after
    print("INTERNAL_TEMPO_CHANGE_OK 96 to 144 BPM in one raw clip, shared map, elapsed time and Undo/Redo", flush=True)
    return position(331), after


def ramp_elapsed(beats, initial_bpm, slope):
    return 60 * beats / initial_bpm if slope == 0 else 60 / slope * math.log1p(slope * beats / initial_bpm)


def make_ramp_audio(path, sections):
    rate = 48_000
    click = tempo_pulse(rate)
    time = 0
    onsets = []
    for beats, start_bpm, end_bpm in sections:
        slope = (end_bpm - start_bpm) / beats
        onsets.extend(time + ramp_elapsed(beat, start_bpm, slope) for beat in range(beats))
        time += ramp_elapsed(beats, start_bpm, slope)
    signal = bytearray(round(rate * time) * 2)
    for onset in onsets:
        index = round(rate * (onset + 0.05)) * 2
        signal[index:index + len(click)] = click
    with wave.open(str(path), "wb") as output:
        output.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        output.writeframes(signal)


def test_tempo_ramps(mcp, base, out, flat_wav):
    tool = "arrangement_tempo_detect_from_audio"
    tracks = [mcp("track_add", **base, name=name, kind="audio")["id"]
              for name in ("Increasing Tempo Source", "Decreasing Tempo Source")]
    sources = []
    for track, start, name, sections in zip(tracks, (440, 530), ("Rising Pulse.wav", "Falling Pulse.wav"),
                                            ([(48, 96, 144)], [(12, 124, 124), (24, 124, 98), (12, 98, 98)])):
        wav = out / name
        make_ramp_audio(wav, sections)
        clip = mcp("clip_import_audio", **base, track_id=track, path=str(wav), start_beat=start)
        sources.append({"track_id": track, "clip_id": clip["id"]})
    before_audio = [audio_clip_signature(mcp, dict(base, **source)) for source in sources]
    for beat, bpm in ((420, 113), (600, 130)):
        mcp("arrangement_tempo_edit", **base, action="set", beat=beat, bpm=bpm, interpolation="linear")
    original = tempo_signature(mcp, base)

    def position(beat):
        return mcp("arrangement_tempo_list", **base, at_beat=beat)["effective"]

    outside = [(beat, position(beat)["bpm"]) for beat in (439, 590)]
    result = mcp(tool, **base, clips=sources)
    assert result["clip_ids"] == [clip["clip_id"] for clip in sources], result
    assert all(event["beat_marker_count"] >= 45 for event in result["detected_events"]), result
    curve = tempo_signature(mcp, base)
    changed_points = [point for point in curve if 440 <= point["beat"] < 580]
    interior = [point for point in changed_points if 442 < point["beat"] < 486]
    assert not interior, interior
    for beat, bpm in (*outside, (446, 102), (452, 108), (464, 120), (476, 132), (482, 138),
                      (536, 124), (548, 117.5), (554, 111), (560, 104.5), (572, 98)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], bpm, abs_tol=1.2), (actual, bpm, changed_points)
    for start, end, bpm, slope in ((446, 482, 102, 1), (548, 560, 117.5, -26 / 24)):
        measured = position(end)["seconds"] - position(start)["seconds"]
        expected = ramp_elapsed(end - start, bpm, slope)
        assert math.isclose(measured, expected, abs_tol=0.075), (start, measured, expected)
    warped = [audio_clip_signature(mcp, dict(base, **source)) for source in sources]

    label = "Agent: Detect Audio Tempo to Arranger"
    undone = mcp("project_undo", **base, expected_label=label)
    assert undone["undone"] and tempo_signature(mcp, base) == original
    assert [audio_clip_signature(mcp, dict(base, **source)) for source in sources] == before_audio
    assert mcp("project_redo", **base, expected_step_id=undone["step_id"])["redone"]
    assert tempo_signature(mcp, base) == curve
    assert [audio_clip_signature(mcp, dict(base, **source)) for source in sources] == warped

    overlay = import_warped_audio(mcp, dict(base, track_id=tracks[1]), flat_wav, 466, ((0, 0), (8, 4)))
    result = mcp(tool, **base, clips=[{key: overlay[key] for key in ("track_id", "clip_id")}, *sources])
    assert result["detected_events"] == [], result
    for beat, expected in ((462, 118), (470, 120), (476, 132), (482, 138)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], expected, abs_tol=1.2), (actual, expected)
    assert mcp("project_undo", **base, expected_label=label)["undone"]
    assert tempo_signature(mcp, base) == curve

    repetition = mcp("clip_duplicate", **base, **sources[0], destination_track_id=tracks[1], start_beat=650)
    cropped = {"track_id": tracks[1], "clip_id": repetition["id"]}
    mcp("clip_trim", **base, **cropped, start_beat=662, end_beat=686)
    assert mcp(tool, **base, clips=[cropped])["detected_events"] == []
    for beat, expected in ((664, 110), (674, 120), (684, 130)):
        actual = position(beat)
        assert math.isclose(actual["bpm"], expected, abs_tol=1.2), (actual, expected)
    assert mcp("project_undo", **base, expected_label=label)["undone"]
    assert tempo_signature(mcp, base) == curve
    print("TEMPO_RAMPS_OK rising and falling ramps, steady edges, elapsed time, overlap, trim and Undo/Redo", flush=True)
    return curve, position(464), warped


def test_arrangement_tempo(rpc, base):
    def tempo(**kwargs):
        return rpc("arrangement_tempo_list", **base, **kwargs)

    def edit(action, **kwargs):
        return rpc("arrangement_tempo_edit", **base, action=action, **kwargs)

    def position(beat, bpm, seconds=None):
        actual = tempo(at_beat=beat)["effective"]
        assert actual["beat"] == beat and math.isclose(actual["bpm"], bpm, abs_tol=1e-6), actual
        if seconds is not None:
            assert math.isclose(actual["seconds"], seconds, abs_tol=0.002), actual
        return actual

    rpc("project_update", **base, tempo_bpm=100)
    assert tempo()["point_count"] == 0
    position(4, 100, 2.4)
    edit("set", beat=8, bpm=667, error="bpm must be between")
    edit("set", beat=-1, bpm=120, error="beat must be between")
    edit("set", beat=8, bpm=120, automation_clip_id="stale", error="No automation clip matches")
    step = edit("set", beat=8, bpm=120)["point"]
    assert step["interpolation"] == "hold", step
    first, second = tempo()["points"]
    assert first["beat"] == 0 and first["interpolation"] == "hold"
    assert math.isclose(first["bpm"], 100, abs_tol=1e-6) and second == step, (first, second)
    position(4, 100, 2.4)
    position(8, 120, 4.8)
    position(12, 120, 6.8)
    rpc("project_undo", **base, expected_label="Agent: Set Tempo Point")
    assert tempo()["point_count"] == 0
    position(12, 100, 7.2)

    edit("set", beat=8, bpm=120, interpolation="linear")
    final = edit("set", beat=16, bpm=180)["point"]
    ramp_midpoint = position(12, 150, 4.8 + 8 * math.log(1.25))
    linear_end = position(16, 180)
    assert math.isclose(linear_end["seconds"] - 4.8, 8 * math.log(1.5), abs_tol=0.025), linear_end
    before = tempo_signature(rpc, base)
    edit("set", beat=8, bpm=120, curve=0.6, error="curve must be zero")
    assert tempo_signature(rpc, base) == before
    assert tempo(offset=1, limit=1)["points"][0]["beat"] == 8
    edit("move", point_id=final["id"], beat=8, error="already exists")
    move = edit("move", point_id=final["id"], beat=4)["point"]
    assert move["id"] == final["id"] and move["beat"] == 4
    position(6, 180)
    rpc("project_undo", **base, expected_label="Agent: Move Tempo Point")
    assert tempo_signature(rpc, base) == before
    assert tempo(at_beat=12)["effective"] == ramp_midpoint

    head = tempo()["points"][1]
    duplicate = {"tool": "arrangement_tempo_edit", "arguments": {"action": "move", "point_id": head["id"], "beat": 16}}
    insert = {"tool": "arrangement_tempo_edit", "arguments": {"action": "set", "beat": 24, "bpm": 95}}
    rpc("project_edit_batch", **base, label="Reject Tempo Changes", operations=[insert, duplicate], error="Operation 1")
    assert tempo_signature(rpc, base) == before
    high = tempo()["points"][-1]
    rpc("project_edit_batch", **base, label="Replace End Tempo", operations=[
        insert, {"tool": "arrangement_tempo_edit", "arguments": {"action": "delete", "point_id": high["id"]}},
    ])
    assert [point["beat"] for point in tempo()["points"]] == [0, 8, 24]
    rpc("project_undo", **base, expected_label="Agent: Replace End Tempo")
    assert tempo_signature(rpc, base) == before
    print("ARRANGEMENT_TEMPO_OK BPM, initial anchor, steps, linear ramps, elapsed seconds, edits, Undo and rollback", flush=True)

    clip = edit("create_clip", start_beat=32, length_beats=8)
    assert clip["start_beat"] == 32 and clip["length_beats"] == 8 and clip["view"] == "arranger"
    with_clip = tempo_signature(rpc, base)
    assert with_clip[:-1] == before
    assert with_clip[-1]["beat"] == 40 and math.isclose(with_clip[-1]["bpm"], 100, abs_tol=1e-6)
    edit("create_clip", start_beat=36, length_beats=8, error="overlaps")
    clip_target = {"automation_clip_id": clip["id"]}
    seed, = tempo(**clip_target)["points"]
    assert seed["beat"] == 0 and math.isclose(seed["bpm"], 100, abs_tol=1e-6)
    clip_start = edit("set", **clip_target, beat=0, bpm=90, interpolation="hold")["point"]
    assert clip_start["id"] == seed["id"] and clip_start["interpolation"] == "hold"
    transition = edit("set", **clip_target, beat=4, bpm=150)["point"]
    assert tempo(**clip_target)["scope"] == "clip" and tempo()["automation_clips"][0]["id"] == clip["id"]
    clip_points = tempo_signature(rpc, base, **clip_target)
    assert [point["beat"] for point in clip_points] == [0, 4]
    position(31, 180)
    position(34, 90)
    position(38, 150)
    boundary = position(40, 100)
    position(41, 100, boundary["seconds"] + 0.6)
    edit("move", **clip_target, point_id=transition["id"], beat=5)
    position(36.5, 90)
    rpc("project_undo", **base, expected_label="Agent: Move Tempo Point")
    assert tempo_signature(rpc, base, **clip_target) == clip_points
    transition = tempo(**clip_target)["points"][1]
    edit("delete", **clip_target, point_id=transition["id"])
    position(38, 90)
    rpc("project_undo", **base, expected_label="Agent: Delete Tempo Point")
    assert tempo_signature(rpc, base, **clip_target) == clip_points
    assert edit("delete_clip", **clip_target)["deleted_automation_clip_id"] == clip["id"]
    assert tempo()["automation_clips"] == []
    assert tempo_signature(rpc, base) == with_clip
    position(34, 180)
    position(40, 100)
    rpc("project_undo", **base, expected_label="Agent: Delete Tempo Clip")
    clip_id = tempo()["automation_clips"][0]["id"]
    assert tempo_signature(rpc, base, automation_clip_id=clip_id) == clip_points
    position(34, 90)
    assert tempo_signature(rpc, base) == with_clip
    print("ARRANGEMENT_TEMPO_CLIP_OK creation, local points, global playback map, delete and Undo", flush=True)
    return with_clip, ramp_midpoint, clip_points


def test_project_history(rpc, base):
    def history():
        return rpc("project_history_get", **base)

    def names():
        return [cue["name"] for cue in rpc("project_get", **base)["cues"]]

    assert history()["redo"] is None
    rpc("project_redo", **base, expected_step_id="missing", error="no available Redo step")
    rpc("cue_add", **base, name="History First", beat=4)
    first = history()["undo"]
    rpc("cue_add", **base, name="History Second", beat=8)
    second = history()["undo"]
    assert first["label"] == second["label"] and first["id"] != second["id"]
    rpc("project_undo", **base, expected_step_id=first["id"], expected_label=second["label"], error="latest Undo step")
    rpc("project_undo", **base, error="Provide expected_step_id or expected_label")
    assert names() == ["History First", "History Second"] and history()["undo"] == second
    undone = rpc("project_undo", **base, expected_step_id=second["id"])
    assert undone["undone"] and undone["step_id"] == second["id"] and names() == ["History First"]
    state = history()
    assert state["undo"] == first and state["redo"]["id"] == second["id"]
    rpc("project_redo", **base, expected_step_id=first["id"], error="latest Redo step")
    rpc("project_redo", project_id="stale", expected_step_id=second["id"], error="active project changed")
    redone = rpc("project_redo", **base, expected_step_id=second["id"], expected_label=state["redo"]["label"])
    assert redone["redone"] and redone["step_id"] == second["id"]
    assert history()["undo"] == second and history()["redo"] is None
    assert names() == ["History First", "History Second"]
    batch = rpc("project_edit_batch", **base, label="Add Two History Cues", operations=[
        {"tool": "cue_add", "arguments": {"name": "Batch A", "beat": 12}},
        {"tool": "cue_add", "arguments": {"name": "Batch B", "beat": 16}},
    ])
    step = history()["undo"]
    assert step["label"].endswith(batch["undo_label"])
    assert rpc("project_undo", **base, expected_label=batch["undo_label"])["step_id"] == step["id"]
    assert names() == ["History First", "History Second"]
    assert rpc("project_redo", **base, expected_label=history()["redo"]["label"])["step_id"] == step["id"]
    assert names() == ["History First", "History Second", "Batch A", "Batch B"]
    rpc("project_undo", **base, expected_step_id=step["id"])
    rpc("cue_add", **base, name="History Branch", beat=20)
    assert history()["redo"] is None and names() == ["History First", "History Second", "History Branch"]
    rpc("project_redo", **base, expected_step_id=step["id"], error="no available Redo step")
    print("PROJECT_HISTORY_OK step IDs, same-label guard, native Undo/Redo, grouped edits and branch invalidation", flush=True)
    return names()


def test_project_tabs(rpc, original, copy):
    state = rpc("project_get")
    listed = rpc("project_list_tabs", project_id=state["project_id"])
    tabs = {Path(tab["path"]): tab for tab in listed["tabs"] if tab["path"]}
    assert tabs[copy]["active"] and not tabs[original]["active"]
    assert listed["active_tab_id"] == tabs[copy]["tab_id"]
    assert any(tab["path"] is None and tab["name"] == "Open Checkpoint" for tab in listed["tabs"])
    assert len({tab["tab_id"] for tab in listed["tabs"]}) == len(listed["tabs"])
    assert all(tab["engine_state"] in {"connected", "connecting", "not_connected"} for tab in listed["tabs"])
    rpc("project_select_tab", tab_id="missing-tab", error="No tab matches")

    selected = rpc("project_select_tab", project_id=state["project_id"], tab_id=tabs[original]["tab_id"])
    assert selected["active"] and selected["changed"] and Path(selected["path"]) == original
    assert selected["project_id"] != state["project_id"]
    assert rpc("project_get")["project_id"] == selected["project_id"]
    rpc("transport_seek", project_id=state["project_id"], position_beat=5, error="active project changed")
    assert rpc("audio_engine_status", project_id=selected["project_id"])["state"] == "connected"
    same = rpc("project_select_tab", tab_id=tabs[original]["tab_id"])
    assert not same["changed"] and same["project_id"] == selected["project_id"]

    selected = rpc("project_select_tab", tab_id=tabs[copy]["tab_id"])
    assert Path(rpc("project_get")["path"]) == copy and selected["project_id"] != state["project_id"]
    engine = rpc("audio_engine_status", project_id=selected["project_id"])
    assert selected["engine_state"] == engine["state"], (selected, engine)
    if not engine["connected"]:
        rpc("transport_play", project_id=selected["project_id"], error="Activate the audio engine")
    current = rpc("transport_get", project_id=selected["project_id"])
    assert current["loop"] == {"enabled": False, "start_beat": 2.5, "end_beat": 3.5, "length_beats": 1}
    rpc("project_select_tab", project_id=state["project_id"], tab_id=tabs[copy]["tab_id"],
        activate_engine=True, error="active project changed")
    active = rpc("project_select_tab", project_id=selected["project_id"], tab_id=tabs[copy]["tab_id"],
                 activate_engine=True)
    assert not active["changed"] and active["engine_state"] == "connected", active
    again = rpc("project_select_tab", tab_id=tabs[copy]["tab_id"], activate_engine=True)
    assert again == active
    switch_back = rpc("project_select_tab", tab_id=tabs[original]["tab_id"], activate_engine=True)
    assert switch_back["changed"] and switch_back["engine_state"] == "connected", switch_back
    assert rpc("project_select_tab", tab_id=tabs[copy]["tab_id"])["active"]
    print("PROJECT_TABS_OK stable tab IDs, project guards, engine state and explicit activation")


def test_live_meters(command, base, out):
    def rpc(tool, **arguments):
        return mcp_call(command, tool, **arguments)

    def read_meters():
        return {item["track_id"]: item for item in rpc("track_meters_get", **base)["tracks"]}

    def await_meters(matches):
        deadline = time.monotonic() + 6
        while time.monotonic() < deadline:
            meters = read_meters()
            if matches(meters):
                return meters
            time.sleep(0.08)
        raise AssertionError((meters, rpc("ui_status")["blocking_dialog"]))

    group = rpc("track_add", **base, name="Meter Bus", kind="group")["id"]
    source = rpc("track_add", **base, name="Stereo Signal", kind="audio", group_id=group)["id"]
    quiet = rpc("track_add", **base, name="Silent Return", kind="effect")["id"]
    master = next(track["id"] for track in rpc("project_get", **base)["tracks"] if track["kind"] == "master")
    assert rpc("track_routing_set", **base, track_id=source, direction="output", route_id=group)["output"]["track_id"] == group
    assert rpc("track_routing_set", **base, track_id=group, direction="output", route_id=master)["output"]["track_id"] == master
    assert rpc("track_routing_set", **base, track_id=master, direction="output", route_id="none")["output"]["kind"] == "none"
    path = out / "Stereo Signal.wav"
    frame = struct.Struct("<hh")
    second = b"".join(frame.pack(round(21299 * amplitude), round(5325 * amplitude))
                      for index in range(48000) for amplitude in (math.sin(2 * math.pi * 997 * index / 48000),))
    with wave.open(str(path), "wb") as fixture:
        fixture.setparams((2, 2, 48000, 0, "NONE", "not compressed"))
        fixture.writeframes(second * 12)
    rpc("clip_import_audio", **base, track_id=source, start_beat=0, path=str(path))
    rpc("track_meters_get", **base, track_id="missing", error="No track matches")
    rpc("track_peak_hold_reset", project_id="stale", track_id=source, error="active project changed")
    assert {source, quiet, group, master} <= read_meters().keys()
    try:
        rpc("transport_play", **base, position_beat=0)
        meters = await_meters(lambda values: all(
            values[track]["channels"][0]["rms_db"] is not None for track in (source, group, master)))
        for track in (source, group, master):
            left, right = meters[track]["channels"]
            assert (left["channel"], right["channel"]) == ("left", "right")
            assert math.isclose(left["peak_db"], 20 * math.log10(0.65), abs_tol=0.5), meters[track]
            assert math.isclose(left["peak_db"] - right["peak_db"], 20 * math.log10(4), abs_tol=0.3), meters[track]
            assert math.isclose(left["rms_db"], left["peak_db"], abs_tol=0.8), meters[track]
        assert all(channel["peak_db"] is None and channel["rms_db"] is None for channel in meters[quiet]["channels"])
        assert not meters[source]["overload"]
        rpc("track_update", **base, track_id=source, volume_db=6)
        hot = await_meters(lambda values: values[source]["overload"])
        assert hot[source]["peak_hold_db"] > 1, hot[source]
        rpc("track_update", **base, track_id=source, volume_db=0)
        await_meters(lambda values: values[source]["channels"][0]["peak_db"] is not None
                     and values[source]["channels"][0]["peak_db"] < -3)
        assert read_meters()[source]["peak_hold_db"] > 1
        assert rpc("track_peak_hold_reset", **base, track_id=source)["reset_requested"]
        refreshed = await_meters(lambda values: values[source]["peak_hold_db"] is not None
                                 and values[source]["peak_hold_db"] < -3)
        assert not refreshed[source]["overload"] and refreshed[group]["peak_hold_db"] > 1, refreshed
        one = rpc("track_meters_get", **base, track_id=source)["tracks"]
        assert len(one) == 1 and one[0]["track_id"] == source
    finally:
        rpc("transport_stop", **base)
    print("LIVE_METERS_OK stereo Peak and RMS, group and master, silence, overload and independent Peak Hold reset")


def test_mix_analysis(command, base):
    def rpc(tool, **arguments):
        return mcp_call(command, tool, **arguments)

    project = rpc("project_get", **base)
    tracks = {track["name"]: track["id"] for track in project["tracks"]}
    source, bus, quiet = (tracks[name] for name in ("Stereo Signal", "Meter Bus", "Silent Return"))
    master = next(track["id"] for track in project["tracks"] if track["kind"] == "master")
    rpc("project_analyze_audio", **base, start_beat=4, end_beat=4, error="after start_beat")
    rpc("project_analyze_audio", **base, mode="stems", track_ids=[source, source], error="must be unique")
    rpc("project_audio_analysis_status", analysis_id="missing", error="No analysis matches")
    folder = Path(project["path"]).parent
    stale, legacy, kept = plant_stale_analysis_folders(folder)

    def analyze(start, end, **scope):
        started = rpc("project_analyze_audio", **base, start_beat=start, end_beat=end, **scope)
        job = {"analysis_id": started["analysis_id"]}
        assert started["status"] in ("running", "analyzing", "completed"), started
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            result = rpc("project_audio_analysis_status", **job)
            assert result["status"] != "failed", result
            if result["status"] == "completed":
                assert result["sample_rate"] == 48000 and (result["start_beat"], result["end_beat"]) == (start, end)
                assert result["tracks"] is not None and len(result["tracks"]) == len(scope.get("track_ids", [1])), result
                assert not analysis_leftovers(folder), analysis_leftovers(folder)
                rpc("project_export_status", export_id=started["analysis_id"], error="No export matches")
                return {track["track_id"]: track for track in result["tracks"]}
            time.sleep(0.12)
        raise AssertionError((result, rpc("ui_status")["blocking_dialog"]))

    def verify_tone(track):
        # Use the frame count Bitwig rendered, allowing its normal buffer alignment.
        assert abs(track["frames"] - 96000) <= 512 and track["duration_seconds"] == track["frames"] / 48000, track
        left, right = track["channels"]
        for meter, amplitude in zip((left, right), (0.65, 0.1625)):
            peak = 20 * math.log10(amplitude)
            assert math.isclose(meter["peak_dbfs"], peak, abs_tol=0.1), track
            assert math.isclose(meter["rms_dbfs"], peak - 10 * math.log10(2), abs_tol=0.1), track
            assert meter["over_samples"] == 0, track
        # Annex 1 gives -3.01 LUFS for one full-scale 997 Hz channel.
        reference = -3.01 + 10 * math.log10(0.65 ** 2 + 0.1625 ** 2)
        assert math.isclose(track["integrated_lufs"], reference, abs_tol=0.1), track

    stems = analyze(2, 6, mode="stems", track_ids=[source, bus, quiet])
    assert set(stems) == {source, bus, quiet}, stems
    assert not stale.exists() and not legacy.exists(), (stale, legacy)
    assert all(path.exists() for path in kept), kept
    for path in kept:
        shutil.rmtree(path) if path.is_dir() else path.unlink()
    verify_tone(stems[source])
    verify_tone(stems[bus])
    assert stems[quiet]["integrated_lufs"] is None
    assert all(channel["peak_dbfs"] is None and channel["rms_dbfs"] is None for channel in stems[quiet]["channels"])
    verify_tone(analyze(4, 8)[master])
    silent = analyze(26, 28, mode="stems", track_ids=[source])[source]
    assert abs(silent["frames"] - 48000) <= 512 and silent["integrated_lufs"] is None, silent
    assert all(channel["peak_dbfs"] is None for channel in silent["channels"]), silent
    test_analysis_space_check(rpc, base, folder, [source, bus, quiet], project["tempo_bpm"])
    test_failed_analysis_cleanup(rpc, base, folder, source)
    assert rpc("project_get", **base) == project
    print("MIX_ANALYSIS_OK range, post-fader stems, master, Peak and RMS, integrated LUFS and silence")
    print("MIX_ANALYSIS_CLEANUP_OK project-folder renders removed after success and failure, stale folders swept, space check")


def bitwig_temp():
    # Bitwig sets java.io.tmpdir to %TEMP%\bitwig; bridge builds up to 0.1.0-dev.64 rendered there.
    return Path(os.environ["TEMP"]) / "bitwig"


def analysis_leftovers(folder):
    found = [path for path in folder.glob(".agent-bridge-mix-*") if path.is_dir()]
    temp = bitwig_temp()
    if temp.is_dir():
        found += [path for path in temp.glob("agent-bridge-mix-*") if path.is_dir()]
    return found


def plant_stale_analysis_folders(folder):
    """Leave folders as a crash would, plus look-alikes that the sweep must keep."""
    stale = folder / ".agent-bridge-mix-smoke-stale"
    (stale / "nested").mkdir(parents=True)
    (stale / "01 - Old.wav").write_bytes(b"RIFF" + bytes(64))
    (stale / "nested" / "analysis.bin").write_bytes(bytes(16))
    # A few bytes only: the system drive may be nearly full.
    legacy = bitwig_temp() / "agent-bridge-mix-smoke-stale"
    legacy.mkdir(parents=True)
    (legacy / "Mixdown.wav").write_bytes(b"RIFF" + bytes(16))
    kept = [folder / ".agent-bridge-mixdown-smoke-keep", folder / "agent-bridge-mix-smoke-keep",
            folder / ".agent-bridge-mix-smoke-keep.txt"]
    kept[0].mkdir()
    kept[1].mkdir()
    kept[2].write_text("not a folder", encoding="utf-8")
    return stale, legacy, kept


def test_analysis_space_check(rpc, base, folder, tracks, bpm):
    """A range that cannot fit on the project drive fails before rendering, naming the folder."""
    free = shutil.disk_usage(folder).free
    per_beat = len(tracks) * 48000 * 2 * 4 * 60 / bpm
    end = math.ceil(2 * free / per_beat) + 4
    if end > 1_000_000:
        print(f"MIX_ANALYSIS_SPACE_SKIPPED {free // 2 ** 30} GB free exceeds the longest range")
        return
    rpc("project_analyze_audio", **base, mode="stems", track_ids=tracks, start_beat=0, end_beat=end,
        # mcp_call matches against repr text, which doubles Windows backslashes.
        error="Not enough free space in " + repr(str(folder))[1:-1])
    assert not analysis_leftovers(folder), analysis_leftovers(folder)


def test_failed_analysis_cleanup(rpc, base, folder, track):
    """Block Bitwig's output file so the render fails after the analysis folder exists."""
    import ctypes
    from ctypes import wintypes

    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.CreateFileW.restype = wintypes.HANDLE
    kernel.CreateFileW.argtypes = (wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD, wintypes.LPVOID,
                                   wintypes.DWORD, wintypes.DWORD, wintypes.HANDLE)
    invalid = wintypes.HANDLE(-1).value
    name = next(t["name"] for t in rpc("project_get", **base)["tracks"] if t["id"] == track)

    for attempt in range(4):
        before = {path.name for path in folder.glob(".agent-bridge-mix-*")}
        seen = {}
        stop = threading.Event()

        def block():
            while not stop.is_set():
                for entry in os.scandir(folder):
                    if entry.name.startswith(".agent-bridge-mix-") and entry.name not in before:
                        # No sharing: Bitwig can neither write nor replace the stem until we close it.
                        handle = kernel.CreateFileW(os.path.join(entry.path, f"01 - {name}.wav"),
                                                    0x40000000, 0, None, 1, 0x80, None)
                        seen.update(path=Path(entry.path), attributes=os.stat(entry.path).st_file_attributes,
                                    handle=handle if handle != invalid else None)
                        return

        watcher = threading.Thread(target=block, daemon=True)
        watcher.start()
        started = rpc("project_analyze_audio", **base, mode="stems", track_ids=[track], start_beat=0, end_beat=16)
        watcher.join(5)
        stop.set()
        assert seen, "the analysis folder never appeared in the project folder"
        assert seen["path"].parent == folder and seen["attributes"] & 0x2, seen  # FILE_ATTRIBUTE_HIDDEN
        if seen["handle"] is None:
            print(f"MIX_ANALYSIS_BLOCK_RETRY {attempt + 1}: Bitwig opened the stem first", flush=True)
        else:
            time.sleep(1.5)  # keep the lock while Bitwig fails and the bridge retries its cleanup
            kernel.CloseHandle(seen["handle"])
        deadline = time.monotonic() + 30
        while (job := rpc("project_audio_analysis_status", analysis_id=started["analysis_id"]))["status"] in (
                "running", "analyzing"):
            assert time.monotonic() < deadline, (job, rpc("ui_status")["blocking_dialog"])
            time.sleep(0.12)
        assert not analysis_leftovers(folder), analysis_leftovers(folder)
        if seen["handle"] is None:
            assert job["status"] == "completed" and len(job["tracks"]) == 1, job
            continue
        assert job["status"] == "failed" and job["message"] and job.get("tracks") is None, job
        print(f"MIX_ANALYSIS_FAILURE_OK {job['message']}", flush=True)
        return
    raise AssertionError("could not block Bitwig's render output in four attempts")


def recording_signature(rpc, locator, project_directory):
    clip = rpc("clip_get", **locator)
    assert clip["kind"] == "audio" and clip["length_beats"] > 0 and clip["event_count"] == 1, clip
    event = clip["events"][0]
    path = Path(event["path"])
    peak = recording_media_peak(path, project_directory, event["sample_rate"])
    return clip["start_beat"], clip["length_beats"], path.name, peak


def recording_media_peak(path, project_directory, expected_rate=None):
    assert path.is_relative_to(project_directory) and path.parent.name == "recordings", path
    wav = path.read_bytes()
    assert wav[:4] == b"RIFF" and wav[8:12] == b"WAVE", path
    audio_format = None
    peak = 0
    cursor = 12
    while cursor + 8 <= len(wav):
        kind, length = struct.unpack_from("<4sI", wav, cursor)
        start = cursor + 8
        if kind == b"fmt ":
            format_id, _, rate, _, _, width = struct.unpack_from("<HHIIHH", wav, start)
            assert expected_rate is None or rate == expected_rate
            audio_format = (format_id, width)
        elif kind == b"data":
            assert audio_format == (3, 32), audio_format
            samples = struct.iter_unpack("<f", wav[start:start + length])
            peak = max((abs(value) for value, in samples), default=0)
            break
        cursor = start + length + length % 2
    assert 0.01 < peak < 1.0, (path, peak)
    return peak


def test_recording(command, base, wav, project_directory, *, launcher_takes=False):
    def rpc(tool, **arguments):
        return mcp_call(command, tool, **arguments)

    def await_state(read, matches, timeout=12):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            state = read()
            if matches(state):
                return state
            time.sleep(0.12)
        raise AssertionError((state, rpc("ui_status")["blocking_dialog"]))

    await_state(lambda: rpc("audio_engine_status", **base), lambda state: state["connected"])
    source = rpc("track_add", **base, name="Recording Signal", kind="audio")["id"]
    target = rpc("track_add", **base, name="Recording Target", kind="audio")["id"]
    owner = {**base, "track_id": target}
    scene = rpc("scene_add", **base, name="Recording Slot")["scene_index"]
    slot = {**owner, "scene_index": scene}
    recording_beat = 16
    path = wav.with_name("Recording Signal.wav")
    with wave.open(str(wav), "rb") as original, wave.open(str(path), "wb") as extended:
        extended.setparams(original.getparams())
        extended.writeframes(original.readframes(original.getnframes()) * 20)
    rpc("clip_import_audio", **base, track_id=source, start_beat=recording_beat, path=str(path))
    route = rpc("track_routing_set", **owner, direction="input", route_id=f"{source}/post_fader")
    assert route["input"]["track_id"] == source
    for track in (source, target):
        rpc("track_routing_set", **base, track_id=track, direction="output", route_id="none")
    settings = "track_recording_set"
    for kind in ("hybrid", "instrument"):
        track = rpc("track_add", **base, name=f"Recording {kind}", kind=kind)["id"]
        state = rpc(settings, **base, track_id=track, record_arm=True, monitor_mode="on")
        assert state["record_arm"] and state["monitor_mode"] == "on", state
        state = rpc(settings, **base, track_id=track, record_arm=False, monitor_mode="auto")
        assert not state["record_arm"] and state["monitor_mode"] == "auto", state
    # The test project can have tracks already armed by its template or earlier edits.
    for track in rpc("project_get", **base)["tracks"]:
        if track["record_arm"] and track["id"] != target:
            rpc(settings, **base, track_id=track["id"], record_arm=False)
    rpc(settings, **owner, record_arm=False, monitor_mode="auto")
    empty = rpc("launcher_slot_get", **slot)
    assert empty["clip_id"] is None and not empty["recording"] and not empty["recording_queued"], empty
    rpc("launcher_slot_record", **slot, action="start", error="arm it with track_recording_set")
    rpc("launcher_slot_record", **slot, action="finish", error="start recording before finishing")
    rpc(settings, **owner, record_arm=True, monitor_mode="invalid", error="monitor_mode must be")
    assert not rpc("track_get", **owner)["record_arm"]
    assert rpc(settings, **owner, monitor_mode="on")["monitor_mode"] == "on"
    track = rpc(settings, **owner, record_arm=True, monitor_mode="off")
    assert track["record_arm"] and track["monitor_mode"] == "off"
    assert rpc("track_get", **owner)["record_arm"] and rpc("track_get", **owner)["monitor_mode"] == "off"

    arranger = lambda: rpc("clips_list", **owner)["items"]
    transport = lambda: rpc("transport_get", **base)
    read_slot = lambda: rpc("launcher_slot_get", **slot)
    record = lambda action: rpc("transport_record", **base, action=action)
    if launcher_takes:
        read_settings = lambda: rpc("recording_settings_get", **base)
        set_settings = lambda **changes: rpc("recording_settings_set", **base, **changes)
        initial = read_settings()
        changes = {"launcher_record_as_takes": True, "take_length_beats": 2,
                   "punch_in": True, "punch_out": True, "arranger_overdub": False,
                   "launcher_overdub": True}
        try:
            rpc("recording_settings_set", project_id="stale", take_length_beats=2, error="active project changed")
            set_settings(error="Provide at least one recording setting")
            set_settings(launcher_record_as_takes=not initial["launcher_record_as_takes"],
                         take_length_beats=0, error="take_length_beats must be between")
            assert read_settings() == initial
            assert set_settings(**changes) == dict(initial, **changes) == read_settings()
            assert set_settings(punch_in=False, punch_out=False) == dict(initial, **changes) | {
                "punch_in": False, "punch_out": False}
            rpc("transport_play", **base, position_beat=recording_beat)
            queued = rpc("launcher_slot_record", **slot, action="start")
            assert queued["recording_queued"] or queued["recording"], queued
            active = await_state(read_slot, lambda state: state["recording"])
            locator = dict(slot, clip_id=active["clip_id"])
            time.sleep(3.2)  # More than three two-beat cycles at 120 BPM.
            rpc("launcher_slot_record", **slot, action="finish")
            finished = await_state(read_slot, lambda state: not state["recording"] and state["playing"])
            assert finished["clip_id"] == active["clip_id"], finished
            rpc("transport_stop", **base)
            expected = recorded_comp_signature(rpc, locator, project_directory)
            rpc("project_undo", **base, expected_label="Recording")
            assert read_slot() == empty
            rpc("project_redo", **base, expected_label="Recording")
            locator = dict(slot, clip_id=read_slot()["clip_id"])
            assert recorded_comp_signature(rpc, locator, project_directory) == expected
        finally:
            rpc("transport_stop", **base)
            rpc(settings, **owner, record_arm=False)
            set_settings(**{key: initial[key] for key in changes})
        print("LAUNCHER_TAKES_OK settings, multiple recorded takes, media signal, Undo and Redo", flush=True)
        return scene, expected

    try:
        rpc("transport_stop", **base)
        rpc("transport_seek", **base, position_beat=recording_beat)
        armed = record("arm")
        assert armed["record_enabled"] and not armed["recording"] and not armed["playing"], armed
        for undo in (True, False):
            if not undo:
                rpc("transport_play", **base, position_beat=recording_beat)
            started = record("start")
            assert started["playing_on_engine"] and started["record_enabled"], started
            await_state(transport, lambda state: state["recording"])
            time.sleep(0.7)
            stopped = record("stop")
            assert stopped["playing"] and not stopped["record_enabled"], stopped
            await_state(transport, lambda state: not state["recording"])
            rpc("transport_stop", **base)
            clips = arranger()
            assert len(clips) == 1, clips
            signature = recording_signature(rpc, {**owner, "clip_id": clips[0]["id"]}, project_directory)
            assert recording_beat <= signature[0] < recording_beat + 1, signature
            if undo:
                rpc("project_undo", **base, expected_label="Recording")
                assert arranger() == []
        for undo in (True, False):
            rpc("transport_seek", **base, position_beat=recording_beat)
            queued = rpc("launcher_slot_record", **slot, action="start")
            assert queued["recording_queued"] or queued["recording"], queued
            if not transport()["playing_on_engine"]:
                rpc("transport_play", **base, position_beat=recording_beat)
            active = await_state(read_slot, lambda state: state["recording"])
            assert active["clip_id"] is not None
            active_transport = await_state(transport, lambda state: state["recording"])
            assert not active_transport["record_enabled"], active_transport
            time.sleep(0.5)
            rpc("launcher_slot_record", **slot, action="finish")
            finished = await_state(read_slot, lambda state: not state["recording"] and state["playing"])
            assert finished["clip_id"] == active["clip_id"] and not finished["recording_queued"], finished
            result = recording_signature(rpc, {**slot, "clip_id": finished["clip_id"]}, project_directory)
            rpc("transport_stop", **base)
            if undo:
                rpc("project_undo", **base, expected_label="Recording")
                assert read_slot() == empty
        rpc("launcher_slot_record", **slot, action="start", error="empty Launcher slot")
    finally:
        rpc("transport_stop", **base)
        rpc(settings, **owner, record_arm=False)
    print("RECORDING_OK arm and monitoring, Arranger and Launcher Undo, Launcher queue and playback, signal in both WAVs")
    return scene, signature, result


def check_recording_persistence(rpc, track, expected, project_directory):
    scene, arranger, launcher = expected
    owner = {"track_id": track}
    assert not rpc("track_get", **owner)["record_arm"]
    assert rpc("track_get", **owner)["monitor_mode"] == "off"
    clips = rpc("clips_list", **owner)["items"]
    assert len(clips) == 1
    assert recording_signature(rpc, {**owner, "clip_id": clips[0]["id"]}, project_directory) == arranger
    slot = {**owner, "scene_index": scene}
    clip = rpc("launcher_slot_get", **slot)
    assert recording_signature(rpc, {**slot, "clip_id": clip["clip_id"]}, project_directory) == launcher
    print("RECORDING_REOPEN_OK monitoring, Arranger and Launcher takes, recorded media")


def recorded_comp_signature(rpc, locator, project_directory):
    comp = rpc("clip_comp_get", **locator)
    assert len(comp["takes"]) >= 2, comp
    takes, regions = comp_signature(comp)
    media = {}
    for take in takes:
        assert take["events"], take
        for event in take["events"]:
            path = Path(event["path"])
            if path not in media:
                media[path] = recording_media_peak(path, project_directory)
            event["path"] = path.name
    return takes, regions, {path.name: peak for path, peak in media.items()}


def test_track_structure_and_routing(rpc, base):
    def add(name, kind="audio", **options):
        return rpc("track_add", **base, name=name, kind=kind, **options)

    source = add("Routing Source", "instrument")
    bus = add("Routing Bus")
    target = add("Routing Input")
    send_target = add("Routing Return", "effect")
    other_return = add("Routing Other Return", "effect")
    clip = rpc("clip_add_notes", **base, track_id=source["id"], name="Routing Notes", start_beat=1,
               length_beats=2, notes=[{"key": 60, "start_beat": 0, "length_beats": 1}])
    rpc("device_add_native", **base, track_id=source["id"], device_name="Polymer")
    point = rpc("automation_set_point", **base, track_id=source["id"], mixer_parameter="volume", beat=1, value=0.4)
    assert rpc("track_move", **base, track_id=target["id"], destination_index=bus["index"])["index"] == bus["index"]
    assert rpc("track_move", **base, track_id=target["id"], destination_index=target["index"])["index"] == target["index"]
    assert rpc("track_move", **base, track_id=other_return["id"], destination_index=send_target["index"])["index"] == send_target["index"]
    group = rpc("track_group", **base, track_ids=[bus["id"], source["id"]], name="Routing Group")
    assert group["track_ids"] == [source["id"], bus["id"]] and group["index"] == source["index"]
    assert rpc("track_get", track_id=source["id"])["group_id"] == group["id"]
    assert rpc("track_get", track_id=source["id"])["devices"][0]["name"] == "Polymer"
    assert rpc("clip_get", track_id=source["id"], clip_id=clip["id"])["events"][0]["key"] == 60
    points = rpc("automation_get_points", track_id=source["id"], lane_id=point["lane_id"])["points"]
    assert len(points) == 1 and math.isclose(points[0]["value"], 0.4, abs_tol=1e-6), points
    assert rpc("track_update", **base, track_id=group["id"], solo=True)["solo"]
    assert rpc("track_get", track_id=group["id"])["solo"]
    assert not rpc("track_update", **base, track_id=group["id"], solo=False)["solo"]
    assert rpc("track_update", **base, track_id=source["id"], solo=True)["solo"]
    assert not rpc("track_update", **base, track_id=source["id"], solo=False)["solo"]

    def routing(track):
        return rpc("track_routing_get", track_id=track["id"])

    def route(track, direction, route_id, **expected):
        return rpc("track_routing_set", **base, track_id=track["id"], direction=direction, route_id=route_id, **expected)

    assert any(item["track_id"] == bus["id"] for item in routing(source)["outputs"])
    assert route(source, "output", bus["id"])["output"]["track_id"] == bus["id"]
    post_fader = f"{source['id']}/post_fader"
    assert any(item["route_id"] == post_fader for item in routing(target)["inputs"])
    assert route(target, "input", post_fader)["input"]["route_id"] == post_fader
    route(target, "output", source["id"], error="feedback")
    assert route(target, "input", "none")["input"]["kind"] == "none"
    assert route(target, "input", f"{bus['id']}/pre_fader")["input"]["track_id"] == bus["id"]
    hardware = [item for item in routing(target)["inputs"] if item["kind"] == "hardware"]
    if hardware:
        selected = route(target, "input", hardware[0]["route_id"])["input"]
        assert selected["name"] == hardware[0]["name"], (selected, hardware[0])
        assert route(target, "input", f"{bus['id']}/pre_fader")["input"]["track_id"] == bus["id"]
        print(f"HARDWARE_INPUT_OK {hardware[0]['name']}")
    hardware_outputs = [item for item in routing(target)["outputs"] if item["kind"] == "hardware"]
    if hardware_outputs:
        selected = route(target, "output", hardware_outputs[0]["route_id"])["output"]
        assert selected["name"] == hardware_outputs[0]["name"], (selected, hardware_outputs[0])
        print(f"HARDWARE_OUTPUT_OK {hardware_outputs[0]['name']}")
    assert route(target, "output", "none")["output"]["kind"] == "none"
    master = next(item for item in rpc("project_get")["tracks"] if item["kind"] == "master")
    assert route(target, "output", master["id"])["output"]["track_id"] == master["id"]

    result = rpc("track_update", **base, track_id=group["id"],
                 send={"target_track_id": send_target["id"], "amount_db": -14, "mode": "pre"})
    send = next(item for item in result["sends"] if item["target_track_id"] == send_target["id"])
    assert abs(send["amount_db"] + 14) < 0.00001 and send["mode"] == "pre"

    nested = add("Routing Nested", "group", group_id=group["id"])
    rpc("track_move", **base, track_id=group["id"], destination_group_id=nested["id"], error="descendants")
    temporary = add("Routing Temporary", group_id=nested["id"])
    assert rpc("track_move", **base, track_id=other_return["id"], destination_group_id=nested["id"])["group_id"] == nested["id"]
    rpc("track_delete", **base, track_id=nested["id"], error="group_contents")
    assert rpc("track_delete", **base, track_id=nested["id"], group_contents="keep")["deleted"]
    assert rpc("track_get", track_id=other_return["id"])["group_id"] == group["id"]
    assert rpc("track_get", track_id=temporary["id"])["group_id"] == group["id"]
    assert rpc("track_move", **base, track_id=temporary["id"], destination_group_id="root")["group_id"] is None
    assert rpc("track_delete", **base, track_id=temporary["id"])["deleted"]
    discard = add("Routing Discard", "group")
    child = add("Routing Child To Delete", group_id=discard["id"])
    assert rpc("track_delete", **base, track_id=discard["id"], group_contents="delete")["deleted"]
    rpc("track_get", track_id=child["id"], error="No track matches")
    print("TRACK_STRUCTURE_OK order, grouping, solo, routing, sends and deletion")


def check_restored_routing(rpc, tracks):
    source = rpc("track_routing_get", track_id=tracks["Routing Source"])
    assert source["output"]["track_id"] == tracks["Routing Bus"]
    target = rpc("track_routing_get", track_id=tracks["Routing Input"])
    assert target["input"]["track_id"] == tracks["Routing Bus"]
    group = rpc("track_get", track_id=tracks["Routing Group"])
    send = next(item for item in group["sends"] if item["target_track_id"] == tracks["Routing Return"])
    assert abs(send["amount_db"] + 14) < 0.00001 and send["mode"] == "pre"


def test_asset_search_and_export(rpc, base, out, name, wav, preset, audio, group):
    rpc("project_save", **base, error="project_save_as")
    rpc("project_collect_and_save", **base, error="project_save_as")
    assert rpc("sample_search", query="agent bridge unknown file 972fa", limit=1)["total"] == 0
    scope = {"roots": [str(out), str(wav.parent)], "query": wav.stem.upper(), "limit": 1}
    found = rpc("sample_search", **scope)
    assert found["total"] == 1 and Path(found["items"][0]["path"]) == wav
    assert rpc("sample_search", **scope, offset=1)["items"] == []
    if preset:
        preset = preset.resolve()
        found = rpc("preset_search", query=preset.stem.upper(), roots=[str(preset.parent)])
        assert any(Path(item["path"]) == preset for item in found["items"])

    saved = Path(rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
    assert saved.is_file() and Path(rpc("project_get")["path"]) == saved

    def export(folder, **options):
        job = rpc("project_export_audio", **base, output_dir=str(folder), **options)
        deadline = time.monotonic() + 90
        while job["status"] == "running" and time.monotonic() < deadline:
            time.sleep(0.25)
            job = rpc("project_export_status", export_id=job["export_id"])
        assert job["status"] == "completed", job
        return job

    mix_folder = out / "Mix"
    mix = export(mix_folder, end_beat=2)
    assert Path(mix["files"][0]["path"]) == mix_folder / "Mixdown.wav"
    with wave.open(mix["files"][0]["path"], "rb") as source:
        assert (source.getframerate(), source.getsampwidth()) == (48000, 3)
        assert abs(source.getnframes() - 48000) <= 512, source.getparams()
        frames = source.readframes(source.getnframes())
        assert max(abs(int.from_bytes(frames[offset:offset + 3], "little", signed=True))
                   for offset in range(0, len(frames), 3)) > 10000
    rpc("project_export_audio", **base, output_dir=str(mix_folder), end_beat=2, error="new export directory")

    stems = export(out / "Stems", mode="stems", track_ids=[audio, group], start_beat=0.5,
                   end_beat=1.5, sample_rate=44100, bit_depth=16)
    assert [item["track_id"] for item in stems["files"]] == [audio, group]
    for item in stems["files"]:
        with wave.open(item["path"], "rb") as source:
            assert (source.getframerate(), source.getsampwidth()) == (44100, 2)
            assert abs(source.getnframes() - 22050) <= 512, source.getparams()
            if item["track_id"] == audio:
                samples = struct.iter_unpack("<h", source.readframes(22050))
                assert max(abs(value) for value, in samples) > 100
    print("PROJECT_EXPORT_OK asset search, mixdown and stems")
    return saved


def test_arrangement_sections(rpc, base, wav):
    group = rpc("track_add", **base, kind="group", name="Section Group")["id"]
    keys = rpc("track_add", **base, group_id=group, kind="instrument", name="Section Notes")["id"]
    audio = rpc("track_add", **base, group_id=group, kind="audio", name="Section Audio")["id"]
    other = rpc("track_add", **base, kind="instrument", name="Other Section Track")["id"]
    notes = [{"key": 60, "start_beat": 3, "length_beats": 1}]
    clip = rpc("clip_add_notes", **base, track_id=keys, name="Section Melody",
               start_beat=62, length_beats=12, notes=notes)
    imported = rpc("clip_import_audio", **base, track_id=audio, start_beat=68, path=str(wav))
    rpc("clip_add_notes", **base, track_id=other, name="Unselected",
        start_beat=82, length_beats=8, notes=notes)
    pan = rpc("automation_set_point", **base, track_id=keys, mixer_parameter="pan", beat=63, value=0.2)
    lane = {"track_id": keys, "lane_id": pan["lane_id"]}
    rpc("automation_set_point", **base, **lane, beat=66, value=0.45, curve=0.2)
    rpc("automation_set_point", **base, **lane, beat=70, value=0.9)
    rpc("automation_set_point", **base, **lane, beat=74, value=0.8)
    route = rpc("automation_create_relative_route", **base, track_id=keys, mixer_parameter="volume", mode="additive")
    rpc("automation_set_point", **base, track_id=keys, clip_id=clip["id"],
        mixer_parameter="volume", mode="additive", beat=4, relative_value=0.27)
    for beat, label in ((64, "Section Start"), (72, "Section End"), (104, "Destination End")):
        rpc("cue_add", **base, name=label, beat=beat)

    def clips(track_id):
        return rpc("clips_list", track_id=track_id)["items"]

    def geometry(track_id):
        return [(clip["start_beat"], clip["length_beats"]) for clip in clips(track_id)]

    def cues():
        return {(cue["name"], cue["beat"]) for cue in rpc("project_get")["cues"]}

    def pan_curve():
        return [{key: value for key, value in point.items() if key != "id"}
                for point in rpc("automation_get_points", **lane)["points"]]

    def edit(tool, **arguments):
        return {"tool": tool, "arguments": arguments}

    source = {"start_beat": 64, "end_beat": 72}
    scoped = dict(source, track_ids=[group, keys])
    rpc("arrangement_duplicate_section", **base, **scoped, destination_beat=69, error="must be disjoint")
    copy = rpc("arrangement_duplicate_section", **base, **scoped, destination_beat=80)
    assert copy["track_ids"] == [group, keys, audio] and copy["destination_end_beat"] == 88
    assert geometry(keys) == [(62, 12), (80, 8)]
    assert geometry(audio) == [(68, imported["length_beats"]), (84, imported["length_beats"])]
    assert geometry(other) == [(82, 8)] and ("Section Start", 80) not in cues()
    copy_clip = clips(keys)[1]
    assert copy_clip["play_start_beat"] == 2
    assert rpc("clip_get", track_id=keys, clip_id=copy_clip["id"])["events"][0]["key"] == 60
    assert rpc("clip_get", track_id=audio, clip_id=clips(audio)[1]["id"])["events"][0]["sample_rate"] == 48_000
    relative = rpc("automation_get_points", track_id=keys, clip_id=copy_clip["id"], mode="additive",
                   lane_id=route["lane_id"])["points"]
    assert relative[0]["beat"] == 4 and math.isclose(relative[0]["relative_value"], 0.27, abs_tol=1e-6)
    points = pan_curve()
    assert any(point["beat"] == 82 and math.isclose(point["value"], 0.45, abs_tol=1e-6)
               and math.isclose(point["curve"], 0.2, abs_tol=1e-6) for point in points)
    rpc("arrangement_move_section", **base, **scoped, destination_beat=80, error="already contains")

    previous_cues = cues()
    moved = rpc("project_edit_batch", **base, label="Arrange Sections", operations=[
        edit("arrangement_move_section", **source, destination_beat=96),
        edit("arrangement_duplicate_section", start_beat=96, end_beat=104, destination_beat=112,
             track_ids=[group]),
        edit("track_update", track_id=keys, name="Moved Section Notes"),
    ])
    assert len(moved["results"]) == 3
    assert geometry(keys) == [(62, 2), (72, 2), (80, 8), (96, 8), (112, 8)]
    assert geometry(audio) == [(84, imported["length_beats"]), (100, imported["length_beats"]),
                               (116, imported["length_beats"])]
    assert cues() == previous_cues - {("Section Start", 64)} | {("Section Start", 96)}
    assert rpc("track_get", track_id=keys)["name"] == "Moved Section Notes"
    rpc("project_undo", **base, expected_label="Wrong Undo label", error="latest Undo step")
    assert rpc("project_undo", **base, expected_label=moved["undo_label"])["undone"]
    assert geometry(keys) == [(62, 12), (80, 8)]
    assert geometry(audio) == [(68, imported["length_beats"]), (84, imported["length_beats"])]
    assert cues() == previous_cues and rpc("track_get", track_id=keys)["name"] == "Section Notes"
    assert pan_curve() == points

    rpc("project_edit_batch", **base, label="Reject Section Batch", operations=[
        edit("arrangement_duplicate_section", **scoped, destination_beat=128),
        edit("arrangement_move_section", **scoped, destination_beat=128),
    ], error="Operation 1 (arrangement_move_section)")
    assert geometry(keys) == [(62, 12), (80, 8)] and cues() == previous_cues
    assert pan_curve() == points
    rpc("project_undo", **base, expected_label="Agent: Reject Section Batch", error="latest Undo step")
    noop = rpc("project_edit_batch", **base, label="No Change", operations=[
        edit("track_update", track_id=keys, name="Section Notes"),
    ])
    assert noop["undo_label"] is None
    print("ARRANGEMENT_SECTION_OK group=true audio=true notes=true automation=true cues=true undo=true rollback=true")


def test_ripple_edits(rpc, base, wav):
    group = rpc("track_add", **base, kind="group", name="Ripple Group")["id"]
    keys = rpc("track_add", **base, group_id=group, kind="instrument", name="Ripple Notes")["id"]
    audio = rpc("track_add", **base, kind="audio", name="Ripple Audio")["id"]
    effect = rpc("track_add", **base, kind="effect", name="Ripple Return")["id"]
    for beat, length, label in ((160, 4, "Intro"), (174, 8, "Bridge"), (200, 2, "Outro")):
        clip = rpc("clip_add_notes", **base, track_id=keys, name=label, start_beat=beat, length_beats=length,
                   notes=[{"key": 60, "start_beat": 0.5, "length_beats": 1}])
        if label == "Intro":
            intro = clip["id"]
    imported = rpc("clip_import_audio", **base, track_id=audio, start_beat=190, path=str(wav))
    route = rpc("automation_create_relative_route", **base, track_id=keys, mixer_parameter="volume", mode="additive")
    rpc("automation_set_point", **base, track_id=keys, clip_id=intro, mixer_parameter="volume",
        mode="additive", beat=1, relative_value=0.25)
    lanes = {}
    for track in (keys, effect):
        for beat, value in ((161, 0.25), (163, 0.5), (178, 0.75), (200, 0.9)):
            lanes[track] = rpc("automation_set_point", **base, track_id=track, mixer_parameter="pan",
                               beat=beat, value=value)["lane_id"]
    for beat, label in ((160, "Ripple Start"), (164, "Ripple End"), (176, "Ripple Boundary"), (182, "Ripple Later")):
        rpc("cue_add", **base, name=label, beat=beat)

    def clips(track):
        return rpc("clips_list", track_id=track)["items"]

    def geometry():
        return [(clip["name"], clip["start_beat"], clip["length_beats"], clip["play_start_beat"])
                for clip in clips(keys)]

    def cues():
        return {(cue["name"], cue["beat"]) for cue in rpc("project_get")["cues"]}

    def pan_positions(track):
        return {point["beat"] for point in rpc("automation_get_points", track_id=track,
                                                lane_id=lanes[track])["points"]}

    def undo(result):
        assert rpc("project_undo", **base, expected_label=result["undo_label"])["undone"]

    original, original_cues = geometry(), cues()
    source = {"start_beat": 160, "end_beat": 164}
    rpc("arrangement_insert_time", **base, start_beat=176, end_beat=176, error="at least 1/960")
    inserted = rpc("arrangement_insert_section", **base, **source, destination_beat=176)
    assert inserted["shift_beats"] == 4 and inserted["edit_beat"] == 176
    assert geometry() == [("Intro", 160, 4, 0), ("Bridge", 174, 2, 0), ("Intro", 176, 4, 0),
                          ("Bridge", 180, 6, 2), ("Outro", 204, 2, 0)]
    assert clips(audio)[0]["start_beat"] == 194
    copied = rpc("automation_get_points", track_id=keys, clip_id=clips(keys)[2]["id"],
                 lane_id=route["lane_id"], mode="additive")["points"]
    assert copied[0]["beat"] == 1 and math.isclose(copied[0]["relative_value"], 0.25, abs_tol=1e-6)
    for track in (keys, effect):
        assert {177, 179, 182, 204} <= pan_positions(track) and 178 not in pan_positions(track)
    assert cues() == original_cues - {("Ripple Boundary", 176), ("Ripple Later", 182)} | {
        ("Ripple Start", 176), ("Ripple Boundary", 180), ("Ripple Later", 186)}

    removed = rpc("arrangement_remove_section", **base, start_beat=176, end_beat=180)
    assert removed["shift_beats"] == -4
    assert geometry() == [("Intro", 160, 4, 0), ("Bridge", 174, 2, 0), ("Bridge", 176, 6, 2), ("Outro", 200, 2, 0)]
    assert clips(audio)[0]["start_beat"] == 190 and cues() == original_cues
    for track in (keys, effect):
        assert {161, 163, 178, 200} <= pan_positions(track)
    undo(removed)
    undo(inserted)
    assert geometry() == original and cues() == original_cues
    restored_audio = clips(audio)[0]
    assert restored_audio["start_beat"] == 190 and restored_audio["length_beats"] == imported["length_beats"]

    trimmed = rpc("arrangement_remove_section", **base, start_beat=176, end_beat=178)
    assert geometry() == [("Intro", 160, 4, 0), ("Bridge", 174, 2, 0), ("Bridge", 176, 4, 4), ("Outro", 198, 2, 0)]
    assert ("Ripple Boundary", 176) not in cues() and ("Ripple Later", 180) in cues()
    undo(trimmed)

    before_source = rpc("arrangement_insert_section", **base, **source, destination_beat=156)
    assert geometry()[:2] == [("Intro", 156, 4, 0), ("Intro", 164, 4, 0)]
    undo(before_source)
    inside_source = rpc("arrangement_insert_section", **base, **source, destination_beat=162)
    assert geometry()[:4] == [("Intro", 160, 2, 0), ("Intro", 162, 2, 0),
                              ("Intro", 164, 2, 2), ("Intro", 166, 2, 2)]
    undo(inside_source)

    silence = {"tool": "arrangement_insert_time", "arguments": {"start_beat": 176, "end_beat": 180}}
    invalid = {"tool": "arrangement_remove_section", "arguments": {"start_beat": 184, "end_beat": 182}}
    rpc("project_edit_batch", **base, operations=[silence, invalid], error="Operation 1")
    assert geometry() == original and cues() == original_cues
    pull = {"tool": "arrangement_remove_section", "arguments": {"start_beat": 176, "end_beat": 178}}
    batch = rpc("project_edit_batch", **base, label="Ripple Two Beats", operations=[silence, pull])
    assert clips(audio)[0]["start_beat"] == 192 and ("Ripple Boundary", 178) in cues()
    undo(batch)
    assert geometry() == original and cues() == original_cues and clips(audio)[0]["start_beat"] == 190
    print("RIPPLE_EDITS_OK insert, silence, remove, boundary clips and cues, automation, Undo and rollback")


def test_scoped_ripple_edits(rpc, base, wav):
    def track(name, kind="instrument", group=None):
        parent = {"group_id": group} if group else {}
        return rpc("track_add", **base, **parent, name=name, kind=kind)["id"]

    parent = track("Scoped Parent", "group")
    branch = track("Scoped Branch", "group", parent)
    nested = track("Scoped Nested", "group", branch)
    keys = track("Scoped Keys", group=nested)
    effect = track("Scoped Return", "effect", nested)
    neighbor = track("Scoped Sibling", group=parent)
    other = track("Scoped Unselected")
    audio = track("Scoped Audio", "audio")
    master = next(track["id"] for track in rpc("project_get")["tracks"] if track["kind"] == "master")
    for track_id in (keys, neighbor, other):
        for beat, length, label in ((240, 4, "Source"), (250, 8, "Boundary"), (270, 2, "Later")):
            rpc("clip_add_notes", **base, track_id=track_id, name=label, start_beat=beat, length_beats=length,
                notes=[{"key": 60, "start_beat": 0.5, "length_beats": 1}])
    rpc("clip_import_audio", **base, track_id=audio, start_beat=270, path=str(wav))
    lanes = {}
    for track_id in (parent, branch, keys, effect, neighbor, other, master):
        for beat, value in ((241, 0.2), (243, 0.4), (254, 0.6), (270, 0.8)):
            lanes[track_id] = rpc("automation_set_point", **base, track_id=track_id, mixer_parameter="pan",
                                  beat=beat, value=value)["lane_id"]
    for beat, name in ((240, "Scoped Source"), (252, "Scoped Boundary"), (270, "Scoped Later")):
        rpc("cue_add", **base, name=name, beat=beat)

    def clips(track_id):
        return rpc("clips_list", track_id=track_id)["items"]

    def geometry(track_id):
        return [(clip["start_beat"], clip["length_beats"], clip["play_start_beat"]) for clip in clips(track_id)]

    def points(track_id):
        return [(point["beat"], point["value"], point["curve"]) for point in rpc(
            "automation_get_points", track_id=track_id, lane_id=lanes[track_id])["points"]]

    def unchanged_tracks():
        return (geometry(neighbor), geometry(other), rpc("project_get")["cues"],
                [points(track_id) for track_id in (parent, neighbor, other)])

    def undo(edit):
        assert rpc("project_undo", **base, expected_label=edit["undo_label"])["undone"]

    original = geometry(keys)
    original_audio = geometry(audio)
    references = unchanged_tracks()
    original_master = points(master)
    watched = (branch, keys, effect)
    original_curves = [points(track_id) for track_id in watched]
    scope = {"track_ids": [keys, branch, audio, keys]}
    inserted = rpc("arrangement_insert_section", **base, **scope, start_beat=240, end_beat=244, destination_beat=252)
    assert inserted["track_ids"] == [branch, nested, keys, effect, audio]
    assert geometry(keys) == [(240, 4, 0), (250, 2, 0), (252, 4, 0), (256, 6, 2), (274, 2, 0)]
    assert clips(audio)[0]["start_beat"] == 274
    for track_id in watched:
        assert {253, 255, 258, 274} <= {beat for beat, _, _ in points(track_id)}
    assert unchanged_tracks() == references and points(master) == original_master

    removed = rpc("arrangement_remove_section", **base, **scope, start_beat=252, end_beat=256)
    assert removed["track_ids"] == inserted["track_ids"]
    assert geometry(keys) == [(240, 4, 0), (250, 2, 0), (252, 6, 2), (270, 2, 0)]
    assert geometry(audio) == original_audio and unchanged_tracks() == references
    undo(removed)
    undo(inserted)
    assert geometry(keys) == original and [points(track_id) for track_id in watched] == original_curves

    rpc("arrangement_remove_section", **base, start_beat=252, end_beat=254, track_ids=[], error="at least one track")
    blank = {"tool": "arrangement_insert_time",
             "arguments": {"start_beat": 252, "end_beat": 256, "track_ids": [keys]}}
    invalid = {"tool": "arrangement_remove_section",
               "arguments": {"start_beat": 252, "end_beat": 254, "track_ids": [branch, "missing"]}}
    rpc("project_edit_batch", **base, label="Reject Scoped Ripple", operations=[blank, invalid], error="Operation 1")
    assert geometry(keys) == original and [points(track_id) for track_id in watched] == original_curves

    pull = {"tool": "arrangement_remove_section",
            "arguments": {"start_beat": 252, "end_beat": 254, "track_ids": [keys]}}
    batch = rpc("project_edit_batch", **base, label="Ripple One Track", operations=[blank, pull])
    assert geometry(keys)[-1][0] == 272 and geometry(audio) == original_audio
    assert [points(track_id) for track_id in (branch, effect)] == [original_curves[0], original_curves[2]]
    undo(batch)
    master_edit = rpc("arrangement_insert_time", **base, start_beat=252, end_beat=256, track_ids=[master])
    assert {258, 274} <= {beat for beat, _, _ in points(master)}
    assert geometry(keys) == original and unchanged_tracks() == references
    undo(master_edit)
    assert points(master) == original_master
    print("SCOPED_RIPPLE_OK nested groups, returns, multiple tracks, untouched siblings and cues, Undo and rollback")


def test_ripple_move(rpc, base, wav):
    group = rpc("track_add", **base, name="Ripple Move Group", kind="group")["id"]
    keys = rpc("track_add", **base, group_id=group, name="Ripple Move Notes", kind="instrument")["id"]
    other = rpc("track_add", **base, name="Ripple Move Reference", kind="instrument")["id"]
    audio = rpc("track_add", **base, name="Ripple Move Audio", kind="audio")["id"]
    for track in (keys, other):
        for label, beat, length in (("Earlier target", 304, 4), ("Source", 310, 6),
                                    ("Middle", 320, 2), ("Later target", 330, 8), ("Tail", 340, 2)):
            note = {"key": 62, "start_beat": 3 if label == "Source" else 0.5, "length_beats": 1}
            clip = rpc("clip_add_notes", **base, track_id=track, name=label, start_beat=beat,
                       length_beats=length, notes=[note])
            if label == "Source" and track == keys:
                source_clip = clip["id"]
    rpc("clip_import_audio", **base, track_id=audio, start_beat=314, path=str(wav))
    rpc("clip_import_audio", **base, track_id=audio, start_beat=340, path=str(wav))
    route = rpc("automation_create_relative_route", **base, track_id=keys, mixer_parameter="volume", mode="additive")
    rpc("automation_set_point", **base, track_id=keys, clip_id=source_clip, mixer_parameter="volume",
        mode="additive", beat=4, relative_value=0.25)
    for beat, value in ((305, 0.3), (313, 0.35), (317, 0.45), (322, 0.5), (333, 0.75), (340, 0.8)):
        pan = rpc("automation_set_point", **base, track_id=keys, mixer_parameter="pan", beat=beat, value=value)
    markers = {"Move start": 312, "Move inside": 313, "Move end": 318, "Move target": 332}
    for label, beat in markers.items():
        rpc("cue_add", **base, name=label, beat=beat)

    def clips(track):
        return rpc("clips_list", track_id=track)["items"]

    def geometry(track):
        return [(clip["name"], clip["start_beat"], clip["length_beats"], clip["play_start_beat"])
                for clip in clips(track)]

    def curve():
        return [(point["beat"], point["value"], point["curve"]) for point in rpc(
            "automation_get_points", track_id=keys, lane_id=pan["lane_id"])["points"]]

    def cue_positions():
        return {cue["name"]: cue["beat"] for cue in rpc("project_get")["cues"] if cue["name"] in markers}

    def undo(result):
        assert rpc("project_undo", **base, expected_label=result["undo_label"])["undone"]

    span = {"start_beat": 312, "end_beat": 318}
    scope = dict(span, track_ids=[keys, group, audio])
    tool = "arrangement_ripple_move_section"
    original, reference, original_audio, original_curve = geometry(keys), geometry(other), geometry(audio), curve()
    rpc(tool, **base, **scope, destination_beat=314, error="outside the source")
    for edge in (312, 318):
        same = rpc(tool, **base, **scope, destination_beat=edge)
        assert same["undo_label"] is None and same["final_start_beat"] == 312
    assert geometry(keys) == original and curve() == original_curve

    later = rpc(tool, **base, **scope, destination_beat=332)
    assert later["track_ids"] == [group, keys, audio]
    assert (later["final_start_beat"], later["final_end_beat"]) == (326, 332)
    assert geometry(keys) == [("Earlier target", 304, 4, 0), ("Source", 310, 2, 0), ("Middle", 314, 2, 0),
                              ("Later target", 324, 2, 0), ("Source", 326, 4, 2),
                              ("Later target", 332, 6, 2), ("Tail", 340, 2, 0)]
    assert geometry(other) == reference and cue_positions() == markers
    assert [clip["start_beat"] for clip in clips(audio)] == [328, 340]
    moved_clip = clips(keys)[4]["id"]
    assert rpc("clip_get", track_id=keys, clip_id=moved_clip)["events"][0]["key"] == 62
    relative = rpc("automation_get_points", track_id=keys, clip_id=moved_clip,
                   lane_id=route["lane_id"], mode="additive")["points"][0]
    assert relative["beat"] == 4 and math.isclose(relative["relative_value"], 0.25, abs_tol=1e-6)
    assert {(327, 0.35), (331, 0.45), (316, 0.5)} <= {(beat, value) for beat, value, _ in curve()}
    undo(later)
    assert geometry(keys) == original and geometry(audio) == original_audio and curve() == original_curve

    earlier = {"tool": tool, "arguments": dict(scope, destination_beat=306)}
    rename = {"tool": "track_update", "arguments": {"track_id": keys, "name": "Moved Earlier"}}
    batch = rpc("project_edit_batch", **base, label="Move Section Earlier", operations=[earlier, rename])
    assert batch["results"][0]["final_start_beat"] == 306 and batch["results"][0]["final_end_beat"] == 312
    assert geometry(keys) == [("Earlier target", 304, 2, 0), ("Source", 306, 4, 2), ("Earlier target", 312, 2, 2),
                              ("Source", 316, 2, 0), ("Middle", 320, 2, 0),
                              ("Later target", 330, 8, 0), ("Tail", 340, 2, 0)]
    assert [clip["start_beat"] for clip in clips(audio)] == [308, 340]
    assert {(307, 0.35), (311, 0.45), (322, 0.5)} <= {(beat, value) for beat, value, _ in curve()}
    assert geometry(other) == reference and cue_positions() == markers
    assert rpc("track_get", track_id=keys)["name"] == "Moved Earlier"
    undo(batch)
    assert rpc("track_get", track_id=keys)["name"] == "Ripple Move Notes"

    invalid = {"tool": tool, "arguments": dict(scope, destination_beat=314)}
    rpc("project_edit_batch", **base, label="Abort Ripple Move", operations=[earlier, invalid], error="Operation 1")
    assert geometry(keys) == original and geometry(audio) == original_audio
    assert curve() == original_curve and geometry(other) == reference and cue_positions() == markers

    whole = rpc(tool, **base, **span, destination_beat=332)
    assert cue_positions() == {"Move start": 326, "Move inside": 327, "Move end": 312, "Move target": 332}
    undo(whole)
    assert geometry(other) == reference and cue_positions() == markers
    print("RIPPLE_MOVE_OK earlier and later, occupied destinations, scoped clips and automation, cues, Undo and rollback")


def test_cue_sections(rpc, base):
    group = rpc("track_add", **base, name="Cue Sections Group", kind="group")["id"]
    keys = rpc("track_add", **base, name="Cue Sections Notes", kind="instrument", group_id=group)["id"]
    reference = rpc("track_add", **base, name="Cue Sections Reference", kind="instrument")["id"]
    names = ["Intro", "Strophe", "Refrain", "Outro"]
    for index, name in enumerate(names):
        beat = 400 + index * 4
        for track in (keys, reference):
            rpc("clip_add_notes", **base, track_id=track, name=name, start_beat=beat,
                length_beats=4, notes=[{"key": 60 + index, "start_beat": 0.5, "length_beats": 1}])
        rpc("cue_add", **base, name=name, beat=beat)
    twin = rpc("cue_add", **base, name="INTRO", beat=400)

    def sections():
        return {section["name"]: section for section in rpc("arrangement_list_sections", **base)["sections"]
                if section["start_beat"] >= 400}

    def positions():
        return {name: section["start_beat"] for name, section in sections().items()}

    def clips(track):
        return [clip["name"] for clip in rpc("clips_list", track_id=track)["items"]]

    def undo(result):
        assert rpc("project_undo", **base, expected_label=result["undo_label"])["undone"]

    tool = "arrangement_ripple_move_section"
    original = sections()
    original_positions = positions()
    assert original["INTRO"]["start_cue_id"] == twin["id"] and original["Intro"]["end_beat"] == 404
    assert original["INTRO"]["end_beat"] == 404 and original["Outro"]["end_beat"] == 416
    assert original["Strophe"]["end_cue_id"] == original["Refrain"]["start_cue_id"]
    assert original["Outro"]["end_cue_id"] is None
    rpc(tool, **base, start_cue="intro", destination_cue="Outro", error="Several cue markers")
    rpc(tool, **base, start_cue="Missing Cue", destination_cue="Outro", error="No cue matches")
    rpc(tool, **base, start_beat=404, start_cue="Strophe", end_beat=408, destination_beat=416, error="not both")
    rpc(tool, **base, start_cue="Refrain", end_beat=412, end_cue="Outro", destination_beat=400, error="not both")
    rpc(tool, **base, start_beat=404, destination_cue="Outro", error="end_beat must be a number")
    rpc(tool, **base, start_cue="Strophe", destination_cue="Outro", destination_beat=416, error="not both")
    assert clips(keys) == names and positions() == original_positions

    move = rpc(tool, **base, start_cue="refrain", destination_cue=original["Strophe"]["start_cue_id"])
    assert (move["start_beat"], move["end_beat"], move["destination_beat"], move["final_start_beat"]) == (408, 412, 404, 404)
    assert clips(keys) == clips(reference) == ["Intro", "Refrain", "Strophe", "Outro"]
    assert positions() == dict(original_positions, Refrain=404, Strophe=408)
    undo(move)
    assert clips(keys) == names and positions() == original_positions

    current = sections()
    tail = rpc(tool, **base, start_cue=current["Outro"]["start_cue_id"],
               destination_cue=current["Intro"]["start_cue_id"], track_ids=[group])
    assert tail["track_ids"] == [group, keys] and (tail["end_beat"], tail["final_end_beat"]) == (416, 404)
    assert clips(keys) == ["Outro", "Intro", "Strophe", "Refrain"]
    assert clips(reference) == names and positions() == original_positions
    undo(tail)

    current = sections()
    mixed = rpc(tool, **base, start_beat=404, end_cue=current["Refrain"]["start_cue_id"],
                destination_cue="Outro", track_ids=[keys])
    assert mixed["final_start_beat"] == 408 and clips(keys) == ["Intro", "Refrain", "Strophe", "Outro"]
    undo(mixed)

    intro_id = sections()["Intro"]["start_cue_id"]
    operations = [
        {"tool": tool, "arguments": {"start_cue": "Refrain", "destination_cue": "Strophe"}},
        {"tool": tool, "arguments": {"start_cue": "Strophe", "destination_cue": intro_id}},
    ]
    batch = rpc("project_edit_batch", **base, label="Rearrange Named Sections", operations=operations)
    assert batch["results"][1]["start_beat"] == 408 and clips(keys) == ["Strophe", "Intro", "Refrain", "Outro"]
    undo(batch)
    assert clips(keys) == clips(reference) == names and positions() == original_positions

    copy_tool = "arrangement_insert_section"
    remove_tool = "arrangement_remove_section"
    duplicate = rpc(copy_tool, **base, start_cue="Refrain")
    assert (duplicate["start_beat"], duplicate["end_beat"], duplicate["edit_beat"], duplicate["shift_beats"]) == (
        408, 412, 412, 4)
    doubled = ["Intro", "Strophe", "Refrain", "Refrain", "Outro"]
    assert clips(keys) == clips(reference) == doubled
    copied_sections = rpc("arrangement_list_sections", **base)["sections"]
    refrains = [section for section in copied_sections if section["name"] == "Refrain"]
    assert [(cue["start_beat"], cue["end_beat"]) for cue in refrains] == [(408, 412), (412, 416)]
    assert positions()["Outro"] == 416
    rpc(remove_tool, **base, start_cue="Refrain", error="Several cue markers")
    removed = rpc(remove_tool, **base, start_cue=refrains[1]["start_cue_id"])
    assert (removed["start_beat"], removed["end_beat"], removed["shift_beats"]) == (412, 416, -4)
    assert clips(keys) == clips(reference) == names and positions() == original_positions
    undo(removed)
    assert clips(keys) == doubled
    undo(duplicate)
    assert clips(keys) == clips(reference) == names and positions() == original_positions

    current = sections()
    scoped_copy = {"tool": copy_tool, "arguments": {
        "start_beat": 400, "end_cue": "Strophe", "destination_cue": current["Outro"]["start_cue_id"],
        "track_ids": [keys, group],
    }}
    scoped_remove = {"tool": remove_tool, "arguments": {
        "start_cue": "Refrain", "end_cue": "Outro", "track_ids": [group],
    }}
    pair = rpc("project_edit_batch", **base, label="Duplicate and Remove Named Sections",
               operations=[scoped_copy, scoped_remove])
    assert pair["results"][0]["track_ids"] == [group, keys] and pair["results"][0]["edit_beat"] == 412
    assert pair["results"][1]["start_beat"] == 408 and pair["results"][1]["end_beat"] == 412
    assert clips(keys) == ["Intro", "Strophe", "Intro", "Outro"]
    assert clips(reference) == names and positions() == original_positions
    undo(pair)
    assert clips(keys) == clips(reference) == names and positions() == original_positions
    invalid_remove = {"tool": remove_tool, "arguments": {"start_cue": "Missing Cue"}}
    rpc("project_edit_batch", **base, label="Abort Named Copy",
        operations=[scoped_copy, invalid_remove], error="Operation 1")
    assert clips(keys) == clips(reference) == names and positions() == original_positions
    rpc(copy_tool, **base, start_beat=400, end_cue="Strophe", error="destination_beat must be a number")
    rpc(copy_tool, **base, start_cue="Refrain", destination_cue="Outro", destination_beat=412, error="not both")
    rpc(remove_tool, **base, start_cue="Refrain", end_cue="Outro", end_beat=412, error="not both")

    rpc("cue_add", **base, name="Fin", beat=420)
    assert sections()["Fin"]["end_beat"] is None
    rpc(tool, **base, start_cue="Fin", destination_cue="Outro", error="no later Arranger clip end")
    explicit = rpc(tool, **base, start_cue="Fin", end_beat=424, destination_beat=424)
    assert explicit["end_beat"] == 424 and explicit["undo_label"] is None
    print("CUE_SECTIONS_OK boundaries, names and IDs, scoped and global moves, duplicates, removals, batch and Undo")


def test_cue_reorder(rpc, base, wav):
    group = rpc("track_add", **base, name="Cue Reorder Group", kind="group")["id"]
    nested = rpc("track_add", **base, name="Cue Reorder Nested", kind="group", group_id=group)["id"]
    keys = rpc("track_add", **base, name="Cue Reorder Notes", kind="instrument", group_id=nested)["id"]
    effect = rpc("track_add", **base, name="Cue Reorder Return", kind="effect", group_id=nested)["id"]
    audio = rpc("track_add", **base, name="Cue Reorder Audio", kind="audio")["id"]
    reference = rpc("track_add", **base, name="Cue Reorder Reference", kind="instrument")["id"]
    blocks = [("Count-in", 436, 4), ("Reorder Intro", 440, 4), ("Verse", 444, 6), ("Bridge", 450, 3),
              ("Chorus", 453, 8), ("Reorder Outro", 461, 4), ("Postroll", 465, 3)]
    for index, (name, beat, length) in enumerate(blocks):
        clip = rpc("clip_add_notes", **base, track_id=keys, name=name, start_beat=beat, length_beats=length,
                   notes=[{"key": 60 + index, "start_beat": 0.5, "length_beats": 1}])
        rpc("cue_add", **base, name=name, beat=beat)
        if name == "Chorus":
            chorus_clip = clip["id"]
    alias = rpc("cue_add", **base, name="Reorder Intro Alias", beat=440)
    tail = rpc("cue_add", **base, name="Chorus", beat=469)
    for beat in (454, 461):
        rpc("clip_import_audio", **base, track_id=audio, start_beat=beat, path=str(wav))
    rpc("clip_add_notes", **base, track_id=reference, name="Reference Span", start_beat=442, length_beats=26,
        notes=[{"key": 53, "start_beat": 8, "length_beats": 2}])
    route = rpc("automation_create_relative_route", **base, track_id=keys, mixer_parameter="volume", mode="additive")
    rpc("automation_set_point", **base, track_id=keys, clip_id=chorus_clip,
        mixer_parameter="volume", mode="additive", beat=2, relative_value=0.25)
    for index, (_, beat, _) in enumerate(blocks):
        pan = rpc("automation_set_point", **base, track_id=keys, mixer_parameter="pan",
                  beat=beat + 0.5, value=(index + 1) / 10)
    for beat, value in ((440.5, 0.33), (453.5, 0.77), (461.5, 0.9)):
        return_pan = rpc("automation_set_point", **base, track_id=effect, mixer_parameter="pan",
                         beat=beat, value=value)
        reference_pan = rpc("automation_set_point", **base, track_id=reference, mixer_parameter="pan",
                            beat=beat, value=value)

    def sections():
        return [section for section in rpc("arrangement_list_sections", **base)["sections"]
                if section["start_beat"] >= 436]

    def cue_positions(sections):
        return {(cue["name"], cue["start_beat"]) for cue in sections}

    def clips(track_id):
        return rpc("clips_list", track_id=track_id)["items"]

    def geometry():
        return [(clip["name"], clip["start_beat"], clip["length_beats"]) for clip in clips(keys)]

    def pan_curve():
        return [(point["beat"], point["value"], point["curve"]) for point in rpc(
            "automation_get_points", track_id=keys, lane_id=pan["lane_id"])["points"]]

    def undo(edit):
        assert rpc("project_undo", **base, expected_label=edit["undo_label"])["undone"]

    tool = "arrangement_reorder_sections"
    original_cues = cue_positions(sections())
    original_curve = pan_curve()
    chorus_id = next(cue["start_cue_id"] for cue in sections() if cue["start_beat"] == 453)
    rpc(tool, **base, order=["Only one"], error="No cue matches")
    rpc(tool, **base, order=["Reorder Intro"], error="at least two")
    rpc(tool, **base, order=["Reorder Intro", "Chorus"], error="Several cue markers")
    rpc(tool, **base, order=["Reorder Intro", alias["id"]], error="only once")
    rpc(tool, **base, order=["Reorder Intro", tail["id"]], error="no later Arranger clip end")
    same = rpc(tool, **base, order=["Reorder Intro", "Verse", chorus_id, "Reorder Outro"])
    assert same["moves"] == 0 and same["undo_label"] is None and geometry() == blocks

    order = [chorus_id, "Reorder Outro", "Reorder Intro", "Verse"]
    reordered = rpc(tool, **base, order=order)
    assert (reordered["start_beat"], reordered["end_beat"]) == (440, 465) and reordered["moves"] > 1
    expected = [("Count-in", 436, 4), ("Chorus", 440, 8), ("Reorder Outro", 448, 4), ("Bridge", 452, 3),
                ("Reorder Intro", 455, 4), ("Verse", 459, 6), ("Postroll", 465, 3)]
    assert geometry() == expected
    assert [clip["start_beat"] for clip in clips(audio)] == [441, 448]
    assert reordered["sections"] == [section for section in sections() if 440 <= section["start_beat"] < 465]
    assert cue_positions(sections()) == {(name, beat) for name, beat, _ in expected} | {
        ("Reorder Intro Alias", 455), ("Chorus", 469)}
    clip = next(clip for clip in clips(keys) if clip["name"] == "Chorus")
    assert rpc("clip_get", track_id=keys, clip_id=clip["id"])["events"][0]["key"] == 64
    relative = rpc("automation_get_points", track_id=keys, clip_id=clip["id"], lane_id=route["lane_id"],
                   mode="additive")["points"][0]
    assert relative["beat"] == 2 and math.isclose(relative["relative_value"], 0.25, abs_tol=1e-6)
    assert {(440.5, 0.5), (448.5, 0.6), (452.5, 0.4), (455.5, 0.2), (459.5, 0.3)} <= {
        (beat, value) for beat, value, _ in pan_curve()}
    undo(reordered)
    assert geometry() == blocks and cue_positions(sections()) == original_cues and pan_curve() == original_curve
    assert [clip["start_beat"] for clip in clips(audio)] == [454, 461]

    order[0] = next(cue["start_cue_id"] for cue in sections() if cue["start_beat"] == 453)
    operations = [
        {"tool": tool, "arguments": {"order": order}},
        {"tool": "track_update", "arguments": {"track_id": "missing", "name": "Invalid"}},
    ]
    rpc("project_edit_batch", **base, label="Abort Cue Reorder", operations=operations, error="Operation 1")
    assert geometry() == blocks and cue_positions(sections()) == original_cues and pan_curve() == original_curve

    scoped_cues = rpc("project_get", **base)["cues"]
    source_ids = {(cue["name"], cue["beat"]): cue["id"] for cue in scoped_cues}
    reference_clips = clips(reference)
    reference_points = rpc("automation_get_points", track_id=reference, lane_id=reference_pan["lane_id"])["points"]
    return_points = rpc("automation_get_points", track_id=effect, lane_id=return_pan["lane_id"])["points"]
    order[0] = source_ids[("Chorus", 453)]
    rpc(tool, **base, order=order, track_ids=[], error="at least one track")
    rpc(tool, **base, order=order, track_ids=[keys, "missing"], error="No track matches")
    scoped_args = {"order": order, "track_ids": [keys, group, audio, nested]}
    scoped = rpc(tool, **base, **scoped_args)
    assert scoped["track_ids"] == [group, nested, keys, effect, audio] and scoped["moves"] > 1
    assert geometry() == expected and [clip["start_beat"] for clip in clips(audio)] == [441, 448]
    assert rpc("project_get", **base)["cues"] == scoped_cues
    assert clips(reference) == reference_clips
    assert rpc("automation_get_points", track_id=reference, lane_id=reference_pan["lane_id"])["points"] == reference_points
    assert {(point["beat"], point["value"]) for point in rpc(
        "automation_get_points", track_id=effect, lane_id=return_pan["lane_id"])["points"]} >= {
        (440.5, 0.77), (448.5, 0.9), (455.5, 0.33)}
    starts = {name: start for name, start, _ in blocks}
    starts["Reorder Intro Alias"] = 440
    for placement in scoped["sections"]:
        source = starts[placement["name"]]
        assert placement["source_start_beat"] == source
        assert placement["source_cue_id"] == source_ids[(placement["name"], source)]
    assert [(item["name"], item["start_beat"], item["end_beat"]) for item in scoped["sections"]
            if item["name"] != "Reorder Intro Alias"] == [
        (name, beat, beat + length) for name, beat, length in expected[1:-1]]
    undo(scoped)
    assert geometry() == blocks and [clip["start_beat"] for clip in clips(audio)] == [454, 461]
    assert pan_curve() == original_curve and rpc("project_get", **base)["cues"] == scoped_cues
    points = rpc("automation_get_points", track_id=effect, lane_id=return_pan["lane_id"])["points"]
    assert [(p["beat"], p["value"]) for p in points] == [(p["beat"], p["value"]) for p in return_points]

    operations[0]["arguments"] = scoped_args
    rpc("project_edit_batch", **base, label="Abort Scoped Cue Reorder", operations=operations, error="Operation 1")
    assert geometry() == blocks and pan_curve() == original_curve and rpc("project_get", **base)["cues"] == scoped_cues
    assert clips(reference) == reference_clips

    rpc("clip_add_notes", **base, track_id=keys, name="Last Phrase", start_beat=469, length_beats=4,
        notes=[{"key": 67, "start_beat": 0.5, "length_beats": 1}])
    last = next(cue for cue in sections() if cue["start_beat"] == 469)
    assert last["end_beat"] == 473 and last["end_cue_id"] is None
    last_edit = rpc(tool, **base, order=[last["start_cue_id"], "Postroll"])
    assert last_edit["end_beat"] == 473 and geometry()[-2:] == [("Last Phrase", 465, 4), ("Postroll", 469, 3)]
    undo(last_edit)
    assert geometry() == [*blocks, ("Last Phrase", 469, 4)] and cue_positions(sections()) == original_cues
    print("CUE_REORDER_OK global and track scope, nested groups, untouched tracks and cues, Undo and rollback")


def test_project_workflows(rpc, base, out, name, wait_for_project):
    keys = rpc("track_add", **base, kind="instrument", name="Keys/Lead")["id"]
    owner = dict(base, track_id=keys)
    scene = rpc("scene_add", **base, name="Bridge Launch")["scene_index"]
    slot = dict(owner, scene_index=scene)
    note = {"key": 60, "start_beat": 0, "length_beats": 2,
            "expressions": {"pitch": [{"beat": 0, "value": 0, "interpolation": "hold"},
                                      {"beat": 0.5, "value": 1, "bend": 0.3}],
                            "pressure": [{"beat": 0, "value": 0.6}]}}
    arranger = rpc("clip_add_notes", **owner, start_beat=0, name="Arranged", length_beats=8, notes=[note])
    launcher = rpc("clip_add_notes", **slot, name="Launched", length_beats=8, notes=[note])
    for locator, clip in ((owner, arranger), (slot, launcher)):
        source = dict(locator, clip_id=clip["id"])
        event, = rpc("clip_get", **source)["events"]
        address = dict(source, note_id=event["id"])
        curves = rpc("clip_note_expressions_get", **address)["expressions"]
        assert abs(curves["pitch"]["points"][1]["value"] - 1) < 0.001, curves
        assert curves["pitch"]["points"][0]["interpolation"] == "hold"
        assert abs(curves["pressure"]["points"][0]["value"] - 0.6) < 0.001
        rpc("clip_edit_notes", **source, updates=[{"note_id": event["id"], "expressions": {"pressure": []}}])
        updated = rpc("clip_note_expressions_get", **address)["expressions"]
        assert updated["pitch"] == curves["pitch"] and updated["pressure"]["point_count"] == 0
        rpc("project_undo", **base, expected_label="Agent: Edit Clip Notes")
        assert rpc("clip_note_expressions_get", **address)["expressions"] == curves

    original = rpc("launcher_slot_settings_get", **slot)
    rpc("launcher_slot_settings_set", **slot, clip_id="stale", launch_quantization="off", error="No clip matches")
    settings = rpc("launcher_slot_settings_set", **slot, clip_id=launcher["id"], launch_quantization="off",
                   quantize_to_loop=not original["quantize_to_loop"])
    assert settings["launch_quantization"] == "off"
    assert settings["quantize_to_loop"] != original["quantize_to_loop"]
    rpc("project_undo", **base, expected_label="Agent: Edit Launcher Settings")
    assert rpc("launcher_slot_settings_get", **slot) == original
    rpc("project_redo", **base, expected_label="Redo Agent: Edit Launcher Settings")
    assert rpc("launcher_slot_settings_get", **slot) == settings

    def wait_for_playing(expected):
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline:
            if rpc("launcher_slot_get", **slot)["playing"] == expected:
                return
            time.sleep(0.1)
        raise AssertionError(f"Expected Launcher playing={expected}")

    activate_test_engine(rpc, base)
    rpc("clip_update", **slot, clip_id=launcher["id"], loop_enabled=True)
    rpc("transport_play", **base)
    try:
        rpc("launcher_slot_launch", **slot)
        wait_for_playing(True)
        rpc("launcher_track_stop", **owner, immediate=True)
        wait_for_playing(False)
        rpc("launcher_slot_launch", **slot)
        wait_for_playing(True)
        rpc("launcher_track_stop", **owner)
        wait_for_playing(False)
        rpc("launcher_slot_launch", **slot)
        wait_for_playing(True)
        rpc("launcher_track_return_to_arranger", **owner)
        wait_for_playing(False)
    finally:
        rpc("transport_stop", **base)

    groove = rpc("groove_set", **base, enabled=True, shuffle_percent=30, accent_percent=25, accent_phase_percent=40)
    assert groove["enabled"]
    assert all(abs(groove[key] - value) < 0.1 for key, value in
               [("shuffle_percent", 30), ("accent_percent", 25), ("accent_phase_percent", 40)]), groove
    assert rpc("groove_get", **base) == groove
    snapshot = rpc("project_snapshot", **base, track_ids=[keys], detail="production", item_limit=1)
    track, = snapshot["tracks"]
    assert snapshot["track_count"] == 1 and track["id"] == keys
    assert track["arranger_clips"][0]["id"] == arranger["id"]
    assert track["arranger_clips"][0]["events"][0]["key"] == 60
    assert rpc("project_snapshot", **base, track_ids=[keys], track_offset=1)["tracks"] == []

    layer_device = rpc("device_add_native", **owner, device_name="Instrument Layer")["id"]
    first = rpc("device_chain_add", **owner, device_id=layer_device, name="First")
    second = rpc("device_chain_add", **owner, device_id=layer_device, name="Second")
    layer = dict(owner, chain_id=second["id"])
    updated = rpc("device_layer_update", **layer, name="Moved", volume_db=-6, pan=0.25, mute=True)
    assert updated["name"] == "Moved" and updated["mute"] and abs(updated["volume_db"] + 6) < 0.01
    assert rpc("device_layer_move", **layer, index=0)["index"] == 0
    nested = rpc("device_add_native", **owner, chain_id=first["id"], device_name="Sampler")["id"]
    assert rpc("device_delete", **owner, device_id=nested)["deleted"]
    rpc("project_undo", **base, expected_label="Agent: Delete Device")
    assert rpc("device_layer_delete", **layer)["deleted"]
    rpc("project_undo", **base, expected_label="Agent: Delete Device Layer")
    device, = rpc("device_chain_list", **owner)["chain"]["devices"]
    restored_layers = {item["name"]: item for item in device["chains"]}
    assert rpc("device_layer_get", **owner, chain_id=restored_layers["Moved"]["id"])["mute"]
    restored_sampler, = restored_layers["First"]["devices"]

    wav = out / f"{name} resource.wav"
    with wave.open(str(wav), "wb") as output:
        output.setparams((1, 2, 48000, 0, "NONE", "not compressed"))
        output.writeframes(b"\x00\x00" * 24000)
    sampler = dict(owner, device_id=restored_sampler["id"])
    resource, = rpc("device_resources_get", **sampler)["samplers"]
    sampler["resource_id"] = resource["resource_id"]
    loaded = rpc("device_sampler_load", **sampler, path=str(wav), root_key=61)
    assert loaded["mode"] == "single" and loaded["sample"]["root_key"] == 61
    multi = rpc("device_sampler_load", **sampler, zones=[{"path": str(wav), "low_key": 45, "high_key": 71}])
    assert multi["mode"] == "multisample" and multi["zones"][0]["low_key"] == 45

    audio = rpc("track_add", **base, kind="audio", name="Two Events")["id"]
    audio_owner = dict(base, track_id=audio)
    audio_clip = rpc("clip_import_audio", **audio_owner, path=str(wav), start_beat=0)["id"]
    audio_source = dict(audio_owner, clip_id=audio_clip)
    rpc("clip_update", **audio_source, loop_start_beat=0, loop_length_beats=4)
    rpc("clip_append_audio_event", **audio_source, path=str(wav), start_beat=2)
    assert rpc("clip_get", **audio_source)["event_count"] == 2

    original_path = rpc("project_get")["path"]
    copy = out / f"{name} Copy" / "Backup.bwproject"
    copied = rpc("project_save_copy", **base, path=str(copy))
    assert copy.is_file() and copied["media_files"] >= 1
    assert rpc("project_get")["path"] == original_path
    archive = out / f"{name}.dawproject"
    assert rpc("project_export_dawproject", **base, path=str(archive))["embedded_files"] >= 1
    original_tracks = rpc("project_get")["tracks"]
    assert rpc("project_import_dawproject", **base, path=str(archive))["imported"]
    imported_tracks = rpc("project_get")["tracks"]
    assert len(imported_tracks) > len(original_tracks)
    assert {item["id"] for item in original_tracks} <= {item["id"] for item in imported_tracks}
    rpc("project_undo", **base, expected_label="Agent: Import DAWproject")
    assert [item["name"] for item in rpc("project_get")["tracks"]] == [item["name"] for item in original_tracks]
    assert rpc("project_open", path=str(copy))["opened"]
    reopened = wait_for_project(lambda result: result["path"] == str(copy))
    restored, = [track for track in reopened["tracks"] if track["name"] == "Two Events"]
    scope = {"project_id": reopened["project_id"], "track_id": restored["id"]}
    restored_clip, = rpc("clips_list", **scope)["items"]
    assert rpc("clip_get", **scope, clip_id=restored_clip["id"])["event_count"] == 2
    print("PROJECT_WORKFLOWS_OK launcher, note expressions, Groove, device layers, Sampler, snapshot and project files",
          flush=True)


def test_clip_and_automation_authoring(rpc, base, out, name, wait_for_project):
    keys = rpc("track_add", **base, kind="instrument", name="Copy Source")["id"]
    owner = dict(base, track_id=keys)
    scene = rpc("scene_add", **base, name="Copy Destination")["scene_index"]
    note = {"key": 60, "start_beat": 1, "length_beats": 0.5}
    source = rpc("clip_add_notes", **owner, start_beat=8, name="Source Notes", length_beats=4, notes=[note])
    locator = dict(owner, clip_id=source["id"])
    curve = [{"beat": 0, "value": 0.25, "interpolation": "hold"}, {"beat": 2, "value": 0.75}]
    rpc("automation_replace_points", **locator, mixer_parameter="pan", points=curve)
    copy = rpc("clip_duplicate", **locator, destination_scene_index=scene)
    slot = dict(owner, scene_index=scene)
    assert copy["id"] != source["id"] and copy["length_beats"] == source["length_beats"]
    event, = rpc("clip_get", **slot, clip_id=copy["id"])["events"]
    assert event["key"] == 60 and event["start_beat"] == 1
    lane, = rpc("automation_list", **owner)["lanes"]
    copy_scope = dict(slot, clip_id=copy["id"], lane_id=lane["id"])
    assert [point["value"] for point in rpc("automation_get_points", **copy_scope)["points"]] == [0.25, 0.75]
    rpc("clip_duplicate", **locator, destination_scene_index=scene, error="occupied")
    rpc("project_undo", **base, expected_label="Agent: Duplicate Clip")
    assert rpc("launcher_slot_get", **slot)["clip_id"] is None
    rpc("project_redo", **base, expected_label="Redo Agent: Duplicate Clip")
    assert rpc("launcher_slot_get", **slot)["clip_id"]
    assert rpc("clip_get", **locator)["events"][0]["key"] == 60

    wav = out / f"{name} Loop.wav"
    with wave.open(str(wav), "wb") as output:
        output.setparams((1, 2, 48000, 0, "NONE", "not compressed"))
        output.writeframes(b"\x00\x00" * 24000)
    audio_source = rpc("track_add", **base, kind="audio", name="Copy Audio Source")["id"]
    audio_destination = rpc("track_add", **base, kind="audio", name="Copy Audio Destination")["id"]
    recording = rpc("clip_import_audio", **base, track_id=audio_source, start_beat=4, path=str(wav))
    copied_audio = rpc("clip_duplicate", **base, track_id=audio_source, clip_id=recording["id"],
                       destination_track_id=audio_destination, destination_scene_index=scene)
    clip_data = rpc("clip_get", **base, track_id=audio_destination, clip_id=copied_audio["id"], scene_index=scene)
    audio_event, = clip_data["events"]
    assert clip_data["length_beats"] == recording["length_beats"] and audio_event["start_beat"] == 0

    lane_target = dict(owner, mixer_parameter="volume")
    free = rpc("automation_replace_points", **lane_target, points=[{"beat": 4, "value": 0.5}])
    lane_scope = dict(owner, lane_id=free["lane_id"])
    clip = rpc("automation_clip_create", **lane_scope, start_beat=16, length_beats=4, points=curve)
    scope = dict(lane_scope, automation_clip_id=clip["id"])
    assert clip["start_beat"] == 16 and clip["point_count"] == 2
    rpc("automation_clip_create", **lane_scope, start_beat=17, length_beats=4, points=curve, error="overlaps")
    rpc("automation_replace_points", **scope, points=curve[::-1], error="increase")
    assert rpc("automation_get_points", **scope)["point_count"] == 2
    assert rpc("automation_replace_points", **lane_scope, points=[])["point_count"] == 0
    assert rpc("automation_get_points", **scope)["point_count"] == 2
    rpc("automation_replace_points", **scope, points=[{"beat": 1, "value": 0.125}])
    point, = rpc("automation_get_points", **scope)["points"]
    assert point["beat"] == 1 and point["value"] == 0.125
    rpc("automation_clip_delete", **scope)
    rpc("project_undo", **base, expected_label="Agent: Delete Automation Clip")
    volume = next(item for item in rpc("automation_list", **owner)["lanes"] if item["parameter_name"] == "Volume")
    assert len(volume["automation_clips"]) == 1 and volume["automation_clips"][0]["point_count"] == 1
    saved = rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"]
    assert rpc("project_reload", **base)["reloaded"]
    reopened = wait_for_project(lambda result: result["path"] == saved and result["project_id"] != base["project_id"])
    restored_track = next(track for track in reopened["tracks"] if track["name"] == "Copy Source")
    restored = {"project_id": reopened["project_id"], "track_id": restored_track["id"]}
    volume = next(item for item in rpc("automation_list", **restored)["lanes"] if item["parameter_name"] == "Volume")
    persisted, = volume["automation_clips"]
    assert persisted["start_beat"] == 16 and persisted["point_count"] == 1
    assert rpc("launcher_slot_get", **restored, scene_index=scene)["clip_id"]
    print("CLIP_AUTOMATION_AUTHORING_OK note and audio copy, linked automation, replace, clear, Undo/Redo and reopen",
          flush=True)


def test_drum_sampler(rpc, base, out, name, wait_for_project):
    track_name = "Pad and Sampler Fixture"
    track = rpc("track_add", **base, kind="instrument", name=track_name)["id"]
    owner = dict(base, track_id=track)
    machine = rpc("device_add_native", **owner, device_name="Drum Machine")
    drum = dict(owner, device_id=machine["id"])
    empty, = rpc("device_drum_pads_list", **drum, key=36)["pads"]
    assert empty["chain_id"] is None
    pad = rpc("device_drum_pad_set", **drum, key=36, name="Kick")
    assert pad["created"] and pad["key"] == 36 and pad["name"] == "Kick", pad
    repeated = rpc("device_drum_pad_set", **drum, key=36, name="Kick Layer")
    assert not repeated["created"] and repeated["chain_id"] == pad["chain_id"] and repeated["name"] == "Kick Layer"
    rpc("project_undo", **base, expected_label="Agent: Set Drum Pad")
    restored, = rpc("device_drum_pads_list", **drum, key=36)["pads"]
    assert restored["name"] == "Kick"
    rpc("project_redo", **base, expected_label="Redo Agent: Set Drum Pad")
    all_pads = rpc("device_drum_pads_list", **drum, include_empty=True)["pads"]
    assert len(all_pads) == 128 and all_pads[36]["name"] == "Kick Layer"
    sampler = rpc("device_add_native", **owner, chain_id=pad["chain_id"], device_name="Sampler")
    drum_pad, = rpc("device_drum_pads_list", **drum)["pads"]
    assert drum_pad["device_count"] == 1
    sampler_address = dict(owner, device_id=sampler["id"])

    wav = out / f"{name} Wave.wav"
    make_audio(wav)
    resource, = rpc("device_resources_get", **sampler_address)["samplers"]
    address = dict(sampler_address, resource_id=resource["resource_id"])
    rpc("device_sampler_load", **address, path=str(wav))
    keys = {"sample_start_seconds": 0.1, "sample_end_seconds": 0.85, "loop_start_seconds": 0.25,
            "loop_end_seconds": 0.75, "loop_crossfade_seconds": 0.05, "gain_db": -6.0,
            "detune_semitones": 1.25, "root_key": 40, "loop_mode": "ping_pong"}
    current, = rpc("device_resources_get", **sampler_address)["samplers"]
    assert "textures" in current["playback_mode_choices"], current
    updated = rpc("device_sampler_update", **address, playback_mode="textures", settings=keys)
    assert updated["playback_mode"] == "textures", updated
    for field, value in keys.items():
        actual = updated["sample"][field]
        assert (math.isclose(actual, value, abs_tol=1e-6) if isinstance(value, float) else actual == value), updated
    rpc("device_sampler_update", **address, settings={"sample_start_seconds": 0.95}, error="must be earlier")
    rpc("device_sampler_update", **address, playback_mode="unknown", settings={"gain_db": -15},
        error="Choose playback_mode")
    unchanged, = rpc("device_resources_get", **sampler_address)["samplers"]
    assert unchanged == updated
    rpc("project_undo", **base, expected_label="Agent: Edit Sampler")
    before, = rpc("device_resources_get", **sampler_address)["samplers"]
    assert before == current
    rpc("project_redo", **base, expected_label="Redo Agent: Edit Sampler")
    redone, = rpc("device_resources_get", **sampler_address)["samplers"]
    assert redone == updated
    rpc("clip_add_notes", **owner, name="Pad Trigger", start_beat=0, length_beats=4,
        notes=[{"key": 36, "start_beat": 0, "length_beats": 3, "velocity": 1}])
    saved = rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"]
    activate_test_engine(rpc, base)
    rms = routing_rms(rpc, base, owner)[track]
    assert rms is not None and rms > -65, rms

    multi = rpc("device_sampler_load", **address, zones=[
        {"path": str(wav), "low_key": 0, "high_key": 60},
        {"path": str(wav), "low_key": 61, "high_key": 127},
    ])
    edited_zones = rpc("device_sampler_update", **address, zone_index=1,
                       settings={"gain_db": -9, "loop_mode": "loop"})
    assert edited_zones["zones"][0] == multi["zones"][0]
    assert edited_zones["zones"][1]["sample"]["gain_db"] == -9
    assert edited_zones["zones"][1]["sample"]["loop_mode"] == "loop"
    assert rpc("project_reload", **base)["reloaded"]
    reopened = wait_for_project(lambda result: result["path"] == saved and result["project_id"] != base["project_id"])
    track = next(item for item in reopened["tracks"] if item["name"] == track_name)
    owner = dict(project_id=reopened["project_id"], track_id=track["id"])
    machine, = rpc("device_chain_list", **owner)["chain"]["devices"]
    pad, = rpc("device_drum_pads_list", **owner, device_id=machine["id"])["pads"]
    chain = next(item for item in machine["chains"] if item["id"] == pad["chain_id"])
    sampler, = chain["devices"]
    restored, = rpc("device_resources_get", **owner, device_id=sampler["id"])["samplers"]
    assert pad["name"] == "Kick Layer" and restored["playback_mode"] == edited_zones["playback_mode"]
    assert restored["zones"] == edited_zones["zones"]
    print("DRUM_SAMPLER_OK pad chains, rendered audio, sample and zone settings, Undo/Redo and reopen", flush=True)


def test_hosted_project_copy(rpc, base, out, name, plugin_name, parameter_name, wait_for_project):
    """Copy immediately after a hosted edit, before the engine's dirty notification."""
    activate_test_engine(rpc, base)
    fixture = next(item for item in rpc("plugin_catalog", query=plugin_name, format="vst3")["items"]
                   if item["name"] == plugin_name)
    track_name = "Hosted Copy Fixture"
    track = rpc("track_add", **base, kind="audio", name=track_name)
    owner = dict(base, track_id=track["id"])
    device = rpc("device_add_plugin", **owner, format="vst3", plugin_id=fixture["plugin_id"])

    def read_parameter(address):
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            state = rpc("device_parameters", **address)
            if state["load_state"] == "loaded":
                return next(p for p in state["parameters"] if p["name"] == parameter_name)
            time.sleep(0.1)
        raise AssertionError(state)

    address = dict(owner, device_id=device["id"])
    original = read_parameter(address)
    value = 0.37 if original["value"] > 0.5 else 0.71
    rpc("device_parameter_set", **address, parameter_id=original["parameter_id"], kind="double", value=value)
    copy = out / f"{name} Hosted Copy" / "Backup.bwproject"
    assert rpc("project_save_copy", **base, path=str(copy))["path"] == str(copy)
    assert rpc("project_get")["project_id"] == base["project_id"]
    assert rpc("project_open", path=str(copy))["opened"]
    reopened = wait_for_project(lambda result: result["path"] == str(copy))
    restored = {"project_id": reopened["project_id"]}
    activate_test_engine(rpc, restored)
    copied_track, = [track for track in reopened["tracks"] if track["name"] == track_name]
    copied_owner = dict(restored, track_id=copied_track["id"])
    copied_device, = rpc("device_chain_list", **copied_owner)["chain"]["devices"]
    readback = read_parameter(dict(copied_owner, device_id=copied_device["id"]))
    assert abs(readback["value"] - value) < 0.015, readback
    print(f"HOSTED_PROJECT_COPY_OK {plugin_name} {parameter_name} survived immediate copy and reopen", flush=True)


def test_pending_undo(rpc, base, out, name):
    def history():
        return rpc("project_history_get", **base)

    def undo():
        step = history()["undo"]["id"]
        rpc("project_undo", **base, expected_step_id=step)
        assert history()["redo"]["id"] == step
        return step

    track = rpc("track_add", **base, kind="instrument", name="Undo probe")["id"]
    owner = dict(base, track_id=track)
    clip = dict(track_id=track, name="Probe", start_beat=0, length_beats=4,
                notes=[dict(key=60, start_beat=0, length_beats=1)])
    rpc("clip_add_notes", **base, **clip)
    step = undo()
    assert rpc("clips_list", **owner)["total"] == 0
    before = history()
    # Only the second insertion overlaps. The first must be rolled back without consuming Redo.
    insert = dict(tool="clip_add_notes", arguments=clip)
    rpc("project_edit_batch", **base, operations=[insert, insert], error="Operation 1 (clip_add_notes):")
    assert rpc("clips_list", **owner)["total"] == 0
    assert history() == before
    rpc("project_redo", **base, expected_step_id=step)
    restored, = rpc("clips_list", **owner)["items"]
    note, = rpc("clip_get", **owner, clip_id=restored["id"])["events"]
    assert note["key"] == 60
    print("CLIP_BATCH_ROLLBACK_OK", flush=True)

    catalog = rpc("grid_module_catalog", query="Sine")["items"]
    sine = next(item["module_uuid"] for item in catalog if item["name"] == "Sine")
    patch = rpc("grid_create", **owner, device_type="poly", empty=True,
                operations=[dict(op="add_module", ref="$osc", module_uuid=sine, x=0, y=0)])
    locator = dict(owner, device_id=patch["device_id"])
    move = dict(op="move_module", module_id=patch["module_ids"]["$osc"], x=5, y=2)
    original = rpc("grid_get", **locator)
    rpc("grid_edit", **locator, operations=[move])
    changed = rpc("grid_get", **locator)
    assert changed["modules"][0]["x"] == 5
    step = undo()
    assert rpc("grid_get", **locator) == original
    before = history()
    rpc("grid_edit", **locator, operations=[move, dict(op="add_module", ref="$other", module_uuid=sine, x=5, y=2)],
        error="overlaps")
    assert rpc("grid_get", **locator) == original
    assert history() == before
    rpc("project_redo", **base, expected_step_id=step)
    assert rpc("grid_get", **locator) == changed
    print("GRID_ROLLBACK_OK", flush=True)

    path = out / (name + ".bwpreset")
    saved = rpc("device_save_preset", **locator, path=str(path))
    assert saved["saved"] and saved["size_bytes"] == path.stat().st_size > 0
    assert rpc("preset_get", path=str(path))["name"] == name
    print("PRESET_WRITER_OK", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--client", type=Path, required=True, help="Packaged client/bitwig_agent.py")
    parser.add_argument("--endpoint", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True, help="Existing folder for the generated test project")
    standalone = parser.add_mutually_exclusive_group()
    standalone.add_argument("--project-workflows-only", action="store_true",
                            help="Verify Launcher settings, note expressions, project snapshot and interchange")
    standalone.add_argument("--hosted-copy-only", action="store_true",
                            help="Verify a native project copy captures an immediately preceding VST3 edit")
    standalone.add_argument("--clip-automation-authoring-only", action="store_true",
                            help="Verify copying into the Launcher and bulk automation authoring")
    standalone.add_argument("--undo-only", action="store_true",
                            help="Verify clip and Grid rollback, Undo/Redo and the native preset writer")
    standalone.add_argument("--drum-sampler-only", action="store_true",
                            help="Verify Drum Machine pads and single-sample and multisample zone settings")
    standalone.add_argument("--recording-only", action="store_true", help="Verify recording in its own project")
    standalone.add_argument("--launcher-takes-only", action="store_true", help="Verify native recording settings and Launcher comp takes")
    standalone.add_argument("--clip-render-only", action="store_true", help="Verify bounce, consolidate and Slice in Place")
    standalone.add_argument("--instrument-slice-only", action="store_true", help="Verify slicing to native instruments")
    standalone.add_argument("--event-repeats-only", action="store_true", help="Verify the Repeats operator and Slice at Repeats")
    standalone.add_argument("--event-operators-only", action="store_true", help="Verify native Event Operators and bypass")
    standalone.add_argument("--audio-expressions-only", action="store_true", help="Verify audio expression curve edits")
    standalone.add_argument("--audio-fades-only", action="store_true", help="Verify native clip and event fades")
    standalone.add_argument("--audio-transforms-only", action="store_true", help="Verify Slip, Reverse, Normalize and Scale")
    standalone.add_argument("--audio-comping-only", action="store_true", help="Verify audio take lanes and comp regions")
    standalone.add_argument("--meters-only", action="store_true", help="Verify live meters and mix analysis in their own project")
    standalone.add_argument("--presets-only", action="store_true", help="Verify native preset save and reload")
    standalone.add_argument("--grid-samples-only", action="store_true", help="Verify grid sample assignment and persistence")
    standalone.add_argument("--grid-modulation-only", action="store_true", help="Verify Grid modulation, rendering and persistence")
    standalone.add_argument("--device-slots-only", action="store_true",
                            help="Verify switching slot modules in Polymer, Filter+ and Sweep")
    standalone.add_argument("--plugins-only", action="store_true", help="Verify hosted CLAP and VST3 plug-ins")
    standalone.add_argument("--plugin-routing-only", action="store_true", help="Verify plug-in output and sidechain routing")
    standalone.add_argument("--native-sidechain-only", action="store_true", help="Verify native device and modulator sidechains")
    standalone.add_argument("--launcher-landmarks-only", action="store_true", help="Verify scene, slot and cue edits")
    standalone.add_argument("--cue-meter-only", action="store_true", help="Verify cue navigation and timeline time signatures")
    standalone.add_argument("--history-only", action="store_true", help="Verify guarded Undo and Redo through native project history")
    standalone.add_argument("--project-key-only", action="store_true", help="Verify the global transport key, Undo/Redo and reopening")
    standalone.add_argument("--tempo-only", action="store_true", help="Verify Arranger tempo automation and its native time map")
    standalone.add_argument("--modulator-grid-only", action="store_true",
                            help="Verify native modulators on Polymer Grid modules, reload and analysis extras")
    standalone.add_argument("--tempo-from-audio-only", action="store_true", help="Verify extracting Arranger tempo from audio beat markers")
    parser.add_argument("--plugin-routing-format", choices=("clap", "vst3"), default="clap",
                        help="Polarity-SC-Dark format for the plug-in routing signal test")
    parser.add_argument("--plugin-name", default="Polarity-RES", help="Exact name of the test plug-in, indexed in both formats")
    parser.add_argument("--plugin-parameter", default="Mix", help="Continuous parameter shared by the plug-in formats")
    parser.add_argument("--preset", type=Path, help="Existing .bwpreset fixture for the native preset-load check")
    parser.add_argument("--media-preset", type=Path, help="Poly Grid .bwpreset with embedded samples for --presets-only")
    parser.add_argument("--relative", type=Path, help="Bitwig 5 project with additive and multiplicative Volume points in Launcher scene 1 on Inst 1")
    args = parser.parse_args()
    command = [sys.executable, str(args.client.resolve()), "--endpoint", str(args.endpoint.resolve())]

    def rpc(method, *, error=None, **params):
        result = subprocess.run([*command, "call", method, "--args", json.dumps(params)],
                                encoding="utf-8", capture_output=True, timeout=65)
        if error:
            assert result.returncode == 1 and error in result.stderr, (method, result.stderr)
            return None
        assert result.returncode == 0, (method, result.stderr)
        return json.loads(result.stdout)

    def wait_for_project(matches):
        deadline = time.monotonic() + 6
        while time.monotonic() < deadline:
            state = rpc("project_get")
            if matches(state):
                return state
            time.sleep(0.1)
        raise AssertionError("Bitwig did not activate the expected project tab")

    name = f"Agent Smoke {uuid4().hex[:8]}"
    before = rpc("bridge_status")["project_id"]
    assert rpc("project_new", name=name)["opened"]
    project = wait_for_project(lambda state: state["project_id"] != before)
    base = {"project_id": project["project_id"]}
    rpc("project_update", project_id="stale", tempo_bpm=127, error="active project changed")
    settings = rpc("project_update", **base, tempo_bpm=120, numerator=7, denominator=8, title=name)
    assert settings["tempo_bpm"] == 120 and settings["time_signature"] == [7, 8]
    assert rpc("project_get")["metadata"]["title"] == name
    if args.undo_only:
        test_pending_undo(rpc, base, args.out.resolve(), name)
        assert rpc("project_close", **base, save=False)["closed"]
        return
    if args.project_workflows_only:
        test_project_workflows(rpc, base, args.out.resolve(), name, wait_for_project)
        return
    if args.hosted_copy_only:
        test_hosted_project_copy(rpc, base, args.out.resolve(), name, args.plugin_name,
                                 args.plugin_parameter, wait_for_project)
        return
    if args.clip_automation_authoring_only:
        test_clip_and_automation_authoring(rpc, base, args.out.resolve(), name, wait_for_project)
        return
    if args.drum_sampler_only:
        test_drum_sampler(rpc, base, args.out.resolve(), name, wait_for_project)
        return
    if args.audio_comping_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected, scene = test_audio_comping(mcp, base, out, name)
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        reopened = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        track, = [item for item in reopened["tracks"] if item["name"] == "Audio Comp"]
        owner = {"project_id": reopened["project_id"], "track_id": track["id"]}
        arranger, = mcp("clips_list", **owner)["items"]
        launcher = mcp("launcher_slot_get", **owner, scene_index=scene)["clip_id"]
        assert comp_signature(mcp("clip_comp_get", **owner, clip_id=arranger["id"])) == expected[0]
        assert comp_signature(mcp("clip_comp_get", **owner, clip_id=launcher, scene_index=scene)) == expected[1]
        print("AUDIO_COMPING_REOPEN_OK take source lanes, order, geometry and gain", flush=True)
        return
    if args.audio_transforms_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected, scene = test_audio_transforms(mcp, base, out / f"{name} Transform Source.wav")
        test_audio_reverse_render(mcp, base, out, name)
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        reopened = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        track, = [item for item in reopened["tracks"] if item["name"] == "Audio Transforms"]
        owner = {"project_id": reopened["project_id"], "track_id": track["id"]}
        arranger, = mcp("clips_list", **owner)["items"]
        launcher = mcp("launcher_slot_get", **owner, scene_index=scene)["clip_id"]
        assert audio_clip_signature(mcp, dict(owner, clip_id=arranger["id"])) == expected[0]
        assert audio_clip_signature(mcp, dict(owner, clip_id=launcher, scene_index=scene)) == expected[1]
        print("AUDIO_TRANSFORMS_REOPEN_OK geometry, source offsets and normalization", flush=True)
        return
    if args.audio_fades_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        wav = out / f"{name} Source.wav"
        expected, scene = test_audio_fades(mcp, base, wav)
        test_crossfade_playback(mcp, base, out, name, wav)
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        track, = [item for item in restored["tracks"] if item["name"] == "Audio Fades"]
        owner = {"project_id": restored["project_id"], "track_id": track["id"]}
        assert fade_fixture_state(mcp, owner, scene) == expected
        print("AUDIO_FADES_REOPEN_OK clip and event fade lengths, shapes and curvature", flush=True)
        return
    if args.audio_expressions_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        wav = out / f"{name} Source.wav"
        expected, scene = test_audio_expressions(mcp, base, wav)
        test_audio_expression_playback(mcp, base, wav, out)
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        track, = [item for item in restored["tracks"] if item["name"] == "Audio Expressions"]
        owner = {"project_id": restored["project_id"], "track_id": track["id"]}
        arranger, = mcp("clips_list", **owner)["items"]
        launcher_id = mcp("launcher_slot_get", **owner, scene_index=scene)["clip_id"]
        assert audio_clip_signature(mcp, dict(owner, clip_id=arranger["id"])) == expected[0]
        assert audio_clip_signature(mcp, dict(owner, clip_id=launcher_id, scene_index=scene)) == expected[1]
        print("AUDIO_EXPRESSIONS_REOPEN_OK Arranger and Launcher points retained", flush=True)
        return
    if args.event_operators_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected = test_event_operators(mcp, base, out / f"{name} Source.wav")
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        check_event_operators_reopen(mcp, {"project_id": restored["project_id"]}, restored, expected)
        test_mcp(command, restored["project_id"])
        print("EVENT_OPERATORS_REOPEN_OK configured values retained while bypassed", flush=True)
        return
    if args.event_repeats_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected = test_event_repeats(mcp, base, out / f"{name} Source.wav")
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        current = {"project_id": restored["project_id"]}
        tracks = {track["name"]: track["id"] for track in restored["tracks"]}
        for name, (placement, geometry) in expected.items():
            check_event_repeats_reopen(mcp, current, tracks[name], placement, geometry)
        test_mcp(command, restored["project_id"])
        print("EVENT_REPEATS_REOPEN_OK independent notes and audio events", flush=True)
        return
    if args.instrument_slice_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        wav = out / f"{name} Slice Source.wav"
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected = test_instrument_slice(mcp, base, wav)
        pulse = out / f"{name} Quick Slice Source.wav"
        make_tempo_audio(pulse, 120)
        sampler_type, samplers = test_sliced_sampler(mcp, base, out, pulse)
        mcp("project_collect_and_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        current = {"project_id": restored["project_id"]}
        check_instrument_slice_reopen(mcp, current, restored, expected)
        check_sliced_sampler_reopen(mcp, current, restored, sampler_type, samplers, out)
        test_mcp(command, restored["project_id"])
        print("SLICE_TO_INSTRUMENT_REOPEN_OK devices, trigger notes and audible renders", flush=True)
        return
    if args.clip_render_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        wav = out / f"{name} Source.wav"
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected = test_clip_render(mcp, base, wav)
        launcher = test_launcher_clip_bounce(mcp, base, wav)
        new_tracks = test_bounce_to_new_tracks(mcp, base, wav)
        sliced = test_clip_slice(mcp, base, wav)
        sliced_events = test_audio_event_slice(mcp, base, wav)
        repeats = test_event_repeats(mcp, base, wav)
        mcp("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        current = {"project_id": restored["project_id"]}
        assert new_tracks.keys() <= {track["name"] for track in restored["tracks"]}
        for track in restored["tracks"]:
            if track["name"] in repeats:
                check_event_repeats_reopen(mcp, current, track["id"], *repeats[track["name"]])
            if track["name"] in sliced_events:
                check_audio_event_slice_reopen(mcp, current, track["id"], sliced_events[track["name"]])
            if track["name"] in sliced:
                clips = mcp("clips_list", **current, track_id=track["id"])["items"]
                assert [(clip["start_beat"], clip["length_beats"], clip["kind"])
                        for clip in clips] == sliced[track["name"]]
            for beat, scene in new_tracks.get(track["name"], []):
                locator = dict(current, track_id=track["id"])
                if scene is None:
                    arranger = mcp("clips_list", **locator)["items"]
                    clip_id, = (clip["id"] for clip in arranger if clip["start_beat"] == beat)
                else:
                    locator["scene_index"] = scene
                    clip_id = mcp("launcher_slot_get", **locator)["clip_id"]
                rendered = mcp("clip_get", **locator, clip_id=clip_id)
                assert rendered["kind"] == "audio"
                event, = rendered["events"]
                path = Path(event["path"])
                assert path.is_relative_to(copy), path
                require_bounce_signal(path, wav)
            for scene, kind in launcher.get(track["name"], {}).items():
                locator = dict(current, track_id=track["id"], scene_index=scene)
                slot = mcp("launcher_slot_get", **locator)
                if kind is None:
                    assert slot["clip_id"] is None
                    continue
                clip = mcp("clip_get", **locator, clip_id=slot["clip_id"])
                assert clip["kind"] == kind
                if kind == "audio":
                    event, = clip["events"]
                    path = Path(event["path"])
                    assert path.is_relative_to(copy), path
                    require_bounce_signal(path, wav)
            if track["name"] not in expected:
                continue
            clips = mcp("clips_list", **current, track_id=track["id"])["items"]
            assert [(clip["start_beat"], clip["length_beats"], clip["kind"])
                    for clip in clips] == expected[track["name"]]
            for clip in clips:
                event, = mcp("clip_get", **current, track_id=track["id"], clip_id=clip["id"])["events"]
                path = Path(event["path"])
                assert path.is_relative_to(copy), path
                require_bounce_signal(path, wav)
        test_mcp(command, restored["project_id"])
        print("CLIP_RENDER_REOPEN_OK clips and rendered project media", flush=True)
        return
    if args.tempo_from_audio_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        wav = out / f"{name} Tempo.wav"
        timing = test_tempo_from_audio(mcp, base, wav)
        range_timing = test_tempo_from_audio_range(mcp, base, wav)
        multi_timing = test_tempo_from_audio_tracks(mcp, base, wav)
        selected_timing = test_tempo_from_selected_clips(mcp, base, wav)
        detected_timing, detected_clips = test_tempo_detection(mcp, base, out, wav)
        variable_timing, variable_clip = test_internal_tempo_changes(mcp, base, out, wav)
        expected, ramp_timing, ramp_clips = test_tempo_ramps(mcp, base, out, wav)
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        current = {"project_id": restored["project_id"]}
        assert tempo_signature(mcp, current) == expected
        assert mcp("arrangement_tempo_list", **current, at_beat=22)["effective"] == timing
        assert mcp("arrangement_tempo_list", **current, at_beat=61)["effective"] == range_timing
        assert mcp("arrangement_tempo_list", **current, at_beat=94.5)["effective"] == multi_timing
        assert mcp("arrangement_tempo_list", **current, at_beat=127)["effective"] == selected_timing
        assert mcp("arrangement_tempo_list", **current, at_beat=195)["effective"] == detected_timing
        assert mcp("arrangement_tempo_list", **current, at_beat=331)["effective"] == variable_timing
        assert mcp("arrangement_tempo_list", **current, at_beat=464)["effective"] == ramp_timing
        for track_name, start, expected_clip in zip(("Detected Tempo A", "Detected Tempo B", "Variable Tempo Source",
                                                     "Increasing Tempo Source", "Decreasing Tempo Source"),
                                                    (150, 190, 300, 440, 530), (*detected_clips, variable_clip, *ramp_clips)):
            track_id = next(track["id"] for track in restored["tracks"] if track["name"] == track_name)
            clips = mcp("clips_list", **current, track_id=track_id)["items"]
            clip_id = next(clip["id"] for clip in clips if clip["start_beat"] == start)
            assert audio_clip_signature(mcp, dict(current, track_id=track_id, clip_id=clip_id)) == expected_clip
        test_mcp(command, restored["project_id"])
        print("TEMPO_FROM_AUDIO_REOPEN_OK tempo points and native playback time", flush=True)
        return
    if args.tempo_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        expected, ramp_midpoint, clip_points = test_arrangement_tempo(mcp, base)
        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        current = {"project_id": restored["project_id"]}
        assert tempo_signature(mcp, current) == expected
        assert mcp("arrangement_tempo_list", **current, at_beat=12)["effective"] == ramp_midpoint
        reopened = mcp("arrangement_tempo_list", **current, at_beat=34)
        assert math.isclose(reopened["effective"]["bpm"], 90, abs_tol=1e-6)
        assert tempo_signature(mcp, current, automation_clip_id=reopened["automation_clips"][0]["id"]) == clip_points
        test_mcp(command, restored["project_id"])
        print("ARRANGEMENT_TEMPO_REOPEN_OK BPM points, ramp shapes and elapsed seconds", flush=True)
        return
    if args.project_key_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        scales = mcp("project_scale_catalog")
        assert scales["root_notes"][6] == "F#" and len(scales["scales"]) == 23, scales
        assert {"scale": "Minor", "intervals": [0, 2, 3, 5, 7, 8, 10]} in scales["scales"], scales
        initial = mcp("project_update", **base, key_signature={"root_pitch_class": 0, "scale": "Major"})["key_signature"]
        assert initial["root_note"] == "C" and initial["scale"] == "Major", initial
        track = mcp("track_add", **base, kind="instrument", name="Key Signature Fixture")["id"]
        clip = mcp("clip_add_notes", **base, track_id=track, start_beat=0, length_beats=4,
                   name="Unchanged pitches", notes=[{"key": 66, "start_beat": 0, "length_beats": 1}])["id"]
        before = mcp("clip_get", **base, track_id=track, clip_id=clip)
        mcp("project_update", **base, tempo_bpm=133, key_signature={"root_pitch_class": 6, "scale": "typo"},
            error="Choose a named Bitwig scale")
        state = mcp("project_get", **base)
        assert state["key_signature"] == initial and state["tempo_bpm"] == 120, state
        key = mcp("project_update", **base, key_signature={"root_pitch_class": 6, "scale": "minor"})["key_signature"]
        assert key == {"root_pitch_class": 6, "root_note": "F#", "scale": "Minor", "interval_mask": 1453}, key
        assert mcp("project_get", **base)["key_signature"] == key
        assert mcp("clip_get", **base, track_id=track, clip_id=clip) == before
        step = mcp("project_history_get", **base)["undo"]
        assert step["label"].endswith("Agent: Edit Project"), step
        mcp("project_undo", **base, expected_step_id=step["id"])
        assert mcp("project_get", **base)["key_signature"] == initial
        mcp("project_redo", **base, expected_step_id=step["id"])
        assert mcp("project_get", **base)["key_signature"] == key
        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        assert restored["key_signature"] == key
        print("PROJECT_KEY_OK native scale catalog, F# Minor, unchanged MIDI, Undo/Redo and reopen", flush=True)
        return
    if args.history_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        expected = test_project_history(mcp, base)
        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        assert [cue["name"] for cue in restored["cues"]] == expected
        test_mcp(command, restored["project_id"])
        print("PROJECT_HISTORY_REOPEN_OK saved state after branching from Undo", flush=True)
        return
    if args.cue_meter_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        test_cue_transport(mcp, base)
        expected = test_arrangement_meter(mcp, base)
        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        current = {"project_id": restored["project_id"]}
        assert meter_signature(mcp, current) == expected
        for beat, signature in expected[1]:
            assert mcp("arrangement_meter_list", **current, at_beat=beat)["effective"]["signature"] == signature
        test_mcp(command, restored["project_id"])
        print("ARRANGEMENT_METER_REOPEN_OK base and timeline signature details", flush=True)
        return
    if args.launcher_landmarks_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        wav = out / f"{name}.wav"
        make_audio(wav)
        expected = test_launcher_landmarks(mcp, base, wav)
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        assert launcher_landmarks_snapshot(mcp, restored) == expected
        test_mcp(command, restored["project_id"])
        print("LAUNCHER_LANDMARKS_REOPEN_OK scene and cue metadata, clip contents, automation and stop button", flush=True)
        return
    if args.modulator_grid_only:
        out = args.out.resolve()
        rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))
        expected = test_modulator_grid(rpc, base, out)
        rpc("project_save", **base)
        reloaded, owner = check_modulator_grid_reload(rpc, base, expected)
        test_analysis_extras(rpc, reloaded, owner, out)
        closed = rpc("project_close", **reloaded, save=True)
        assert closed["closed"] and closed["previous_project_id"] == reloaded["project_id"], closed
        print("PROJECT_CLOSE_OK saved and closed without a prompt", flush=True)
        return
    if args.native_sidechain_only:
        out = args.out.resolve()
        saved = Path(rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        test_native_sidechains(rpc, base, out)
        test_note_sidechains(rpc, base)
        rpc("project_save", **base)
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert rpc("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        check_native_sidechain_reopen(rpc, restored)
        activate_test_engine(rpc, {"project_id": restored["project_id"]})
        check_note_sidechain_reopen(rpc, restored)
        test_mcp(command, restored["project_id"])
        print("NATIVE_SIDECHAIN_REOPEN_OK device and modulator routes and Tool mapping")
        return
    if args.plugin_routing_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        expected = test_plugin_routing(mcp, base, out, args.plugin_routing_format)
        assert Path(mcp("project_save", **base)["path"]) == saved
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        check_plugin_routing_reopen(mcp, {"project_id": restored["project_id"]}, expected)
        print(f"PLUGIN_ROUTING_SMOKE_OK {saved}", flush=True)
        return
    if args.plugins_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        fixtures = test_plugins(mcp, base, out, args.plugin_name, args.plugin_parameter)
        assert Path(mcp("project_save", **base)["path"]) == saved
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        check_plugins_reopen(mcp, {"project_id": restored["project_id"]}, fixtures, args.plugin_parameter)
        print(f"PLUGINS_SMOKE_OK {saved}", flush=True)
        return
    if args.grid_modulation_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        peak = test_grid_modulation(mcp, base)
        assert Path(mcp("project_save", **base)["path"]) == saved
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        check_grid_modulation_reopen(mcp, {"project_id": restored["project_id"]}, peak)
        print(f"GRID_MODULATION_SMOKE_OK {saved}", flush=True)
        return
    if args.device_slots_only:
        def mcp(tool, **kwargs):
            return mcp_call(command, tool, **kwargs)

        out = args.out.resolve()
        saved = Path(mcp("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        wav = out / f"{name} Tone.wav"
        make_audio(wav, seconds=2, frequency=220, peak=12000)
        result = test_polymer_slots(mcp, base)
        effects = test_effect_slots(mcp, base, wav)
        assert Path(mcp("project_save", **base)["path"]) == saved
        copy = out / f"{name} Copy"
        shutil.copytree(saved.parent, copy)
        assert mcp("project_open", path=str(copy / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(copy / saved.name))
        check_polymer_slots_reopen(mcp, {"project_id": restored["project_id"]}, *result)
        check_effect_slots_reopen(mcp, {"project_id": restored["project_id"]}, effects)
        print(f"DEVICE_SLOTS_SMOKE_OK {saved}", flush=True)
        return
    if args.grid_samples_only:
        out = args.out.resolve()
        saved = Path(rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        source = test_grid_samples(command, base, out)
        assert Path(rpc("project_save", **base)["path"]) == saved
        reopened = out / f"{name} Copy"
        shutil.copytree(saved.parent, reopened)
        assert rpc("project_open", path=str(reopened / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(reopened / saved.name))
        check_grid_sample_reopen(command, {"project_id": restored["project_id"]}, source)
        print(f"GRID_SAMPLES_SMOKE_OK {saved}", flush=True)
        return
    if args.presets_only:
        out = args.out.resolve()
        saved = rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"]
        test_preset_save(command, base, out, args.media_preset)
        rpc("project_save", **base)
        print(f"PRESETS_SMOKE_OK {saved}", flush=True)
        return
    if args.meters_only:
        out = args.out.resolve()
        saved = rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"]
        activate_test_engine(rpc, base)  # an earlier test tab may still hold the engine
        test_live_meters(command, base, out)
        test_mix_analysis(command, base)
        rpc("project_save", **base)
        print(f"METERS_SMOKE_OK {saved}", flush=True)
        return
    if args.recording_only or args.launcher_takes_only:
        out = args.out.resolve()
        wav = out / f"{name}.wav"
        make_audio(wav)
        saved = Path(rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"))["path"])
        if args.launcher_takes_only:
            rpc("project_update", **base, numerator=4, denominator=4)
        expected = test_recording(command, base, wav, saved.parent, launcher_takes=args.launcher_takes_only)
        assert Path(rpc("project_save", **base)["path"]) == saved
        reopened = out / f"{name} Copy"
        shutil.copytree(saved.parent, reopened)
        assert rpc("project_open", path=str(reopened / saved.name))["opened"]
        restored = wait_for_project(lambda state: state["path"] == str(reopened / saved.name))
        target = next(track["id"] for track in restored["tracks"] if track["name"] == "Recording Target")
        if args.launcher_takes_only:
            scene, signature = expected
            slot = {"track_id": target, "scene_index": scene}
            clip_id = rpc("launcher_slot_get", **slot)["clip_id"]
            assert recorded_comp_signature(rpc, dict(slot, clip_id=clip_id), reopened) == signature
            print(f"LAUNCHER_TAKES_REOPEN_OK {saved}", flush=True)
        else:
            check_recording_persistence(rpc, target, expected, reopened)
            print(f"RECORDING_SMOKE_OK {saved}", flush=True)
        return
    test_transport(rpc, base)

    group = rpc("track_add", **base, name="Music", kind="group")
    keys = rpc("track_add", **base, name="Keys", kind="instrument", group_id=group["id"])["id"]
    audio = rpc("track_add", **base, name="Audio", kind="audio")["id"]
    effect = rpc("track_add", **base, name="Space", kind="effect")["id"]
    assert rpc("track_get", track_id=keys)["group_id"] == group["id"]
    send = next(send for send in rpc("track_get", track_id=audio)["sends"] if send["target"] == "Space")
    track = rpc("track_update", **base, track_id=audio, volume_db=-9, pan_percent=12,
                send={"index": send["index"], "amount_db": -18})
    assert abs(track["volume_db"] + 9) < 0.001 and track["pan_percent"] == 12
    assert abs(rpc("track_get", track_id=audio)["sends"][send["index"]]["amount_db"] + 18) < 0.001
    assert rpc("track_get", track_id=effect)["kind"] == "effect"

    assert any(item["name"] == "Polymer" for item in rpc("device_catalog", query="polymer")["items"])
    device = rpc("device_add_native", **base, track_id=keys, device_name="Polymer")
    target = {"track_id": keys, "device_id": device["id"]}
    params = rpc("device_parameters", **target)["parameters"]
    assert any(item["parameter_id"] == "OUTPUT" for item in params)
    rpc("device_parameter_set", **base, **target, parameter_id="OUTPUT", kind="double", value=0.42)
    assert abs(rpc("device_parameter_get", **target, parameter_id="OUTPUT", kind="double")["value"] - 0.42) < 0.001
    assert rpc("device_update", **base, **target, name="Test Polymer")["name"] == "Test Polymer"

    note = {"key": 62, "start_beat": 0.5, "length_beats": 1.25, "channel": 1, "velocity": 0.77}
    spec = {"name": "Chords", "length_beats": 4, "notes": [note]}
    clip = rpc("clip_add_notes", **base, track_id=keys, start_beat=4, **spec)
    locator = {"track_id": keys, "clip_id": clip["id"]}
    assert clip["start_beat"] == 4
    rpc("clip_add_notes", **base, track_id=keys, start_beat=4, **spec, error="overlaps")
    original = rpc("clip_get", **locator)["events"][0]
    assert original["channel"] == 1 and original["start_beat"] == 0.5
    rpc("clip_edit_notes", **base, **locator, append=[dict(note, key=65, start_beat=2)],
        updates=[{"note_id": original["id"], "mute": True, "velocity": 0.71}])
    notes = rpc("clip_get", **locator)["events"]
    assert [note["key"] for note in notes] == [62, 65] and notes[0]["mute"]
    assert abs(notes[0]["velocity"] - 0.71) < 0.001
    assert rpc("clip_update", **base, **locator, name="Variation")["name"] == "Variation"
    scene = rpc("scene_add", **base, name="Launcher")["scene_index"]
    launcher = rpc("clip_add_notes", **base, track_id=keys, scene_index=scene, **spec)
    assert rpc("clip_get", track_id=keys, clip_id=launcher["id"], scene_index=scene)["event_count"] == 1
    duplicate = rpc("track_duplicate", **base, track_id=keys)
    copied = rpc("clips_list", track_id=duplicate["id"])["items"]
    assert [clip["name"] for clip in copied] == ["Variation"]
    assert rpc("track_get", track_id=duplicate["id"])["devices"][0]["name"] == "Test Polymer"
    rpc("track_update", **base, track_id=duplicate["id"], name="Keys Copy")

    out = args.out.resolve()
    wav = out / f"{name}.wav"
    make_audio(wav)
    imported = rpc("clip_import_audio", **base, track_id=audio, start_beat=0, path=str(wav))
    event = rpc("clip_get", track_id=audio, clip_id=imported["id"])["events"][0]
    assert event["sample_rate"] == 48_000 and event["source_seconds"] == 1.0 and event["warp_mode"] == "raw"
    saved = test_asset_search_and_export(rpc, base, out, name, wav, args.preset, audio, group["id"])
    test_arrangement_sections(rpc, base, wav)
    test_ripple_edits(rpc, base, wav)
    test_scoped_ripple_edits(rpc, base, wav)
    test_ripple_move(rpc, base, wav)
    test_cue_sections(rpc, base)
    test_cue_reorder(rpc, base, wav)
    test_track_structure_and_routing(rpc, base)
    test_automation(rpc, base, audio, keys, clip, launcher, scene, imported, device["id"])
    test_fresh_relative_routes(rpc, base)
    expected_absolute = test_absolute_migration(rpc, base)
    test_device_chains(rpc, base, args.preset)
    expected_grid = test_grid(rpc, base, out)
    test_clip_lifecycle(rpc, base, wav)
    test_clip_edits(rpc, base, wav, args.preset)
    expected_audio = test_audio_events(rpc, base, wav, command)
    test_mcp(command, base["project_id"])
    assert Path(rpc("project_save", **base)["path"]) == saved
    assert saved.is_file() and saved.stat().st_size > 0
    result = rpc("project_collect_and_save", **base)
    assert Path(result["path"]) == saved and result["collect_external"] and not result["collect_packaged"]
    event = rpc("clip_get", track_id=audio, clip_id=imported["id"])["events"][0]
    collected = Path(event["path"])
    assert collected.is_relative_to(saved.parent) and collected.read_bytes() == wav.read_bytes()
    print("PROJECT_SAVE_OK save and external media collection")
    rpc("project_save_as", **base, path=str(out / f"{name}.bwproject"), error="new project filename")
    reopened = out / f"{name} Copy"
    shutil.copytree(saved.parent, reopened)
    assert rpc("project_new", name="Open Checkpoint")["opened"]
    checkpoint = wait_for_project(lambda state: state["project_id"] != base["project_id"])
    assert rpc("project_open", path=str(reopened / saved.name))["opened"]
    restored = wait_for_project(lambda state: state["project_id"] != checkpoint["project_id"]
                                and state["metadata"].get("title") == name)
    assert any(cue["name"] == "MCP Cue" for cue in restored["cues"])
    restored_audio = next(track for track in restored["tracks"] if track["name"] == "Audio")
    restored_clips = rpc("clips_list", track_id=restored_audio["id"])
    assert restored_clips["total"] == 1
    audio_event = rpc("clip_get", track_id=restored_audio["id"], clip_id=restored_clips["items"][0]["id"])["events"][0]
    assert Path(audio_event["path"]).is_relative_to(reopened)
    edited = {track["name"]: track["id"] for track in restored["tracks"]}
    check_restored_routing(rpc, edited)
    check_restored_automation(rpc, edited)
    check_restored_fresh_relative(rpc, edited["Fresh Relative"])
    check_migrated_absolute(rpc, edited["Migrated Absolute"], expected_absolute)
    check_device_chains(rpc, edited["Nested Modulation"], args.preset)
    check_grid_persistence(rpc, edited["Grid Bridge"], expected_grid)
    check_restored_clip_lifecycle(rpc, edited["Clip Lifecycle"])
    check_audio_event_persistence(rpc, edited["Audio Events"], expected_audio)
    split_notes = [clip for clip in rpc("clips_list", track_id=edited["Edit Target"])["items"]
                   if clip["name"] == "Surgery"]
    assert [(clip["start_beat"], clip["length_beats"]) for clip in split_notes] == [(8.5, 1), (9.5, 4.5)]
    split_audio = rpc("clips_list", track_id=edited["Audio Edit Target"])["items"]
    assert [(clip["start_beat"], clip["length_beats"]) for clip in split_audio] == [(4.25, 0.5), (4.75, 0.75)]
    if args.preset:
        assert rpc("track_get", track_id=edited["Edit Source"])["devices"]
    test_project_tabs(rpc, saved, reopened / saved.name)
    if args.relative:
        test_relative_automation(rpc, wait_for_project, args.relative, out)
    print(f"LIVE_SMOKE_OK {saved}")


if __name__ == "__main__":
    main()
