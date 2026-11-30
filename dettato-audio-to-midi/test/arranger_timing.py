"""Prepare and verify the live timing test. Run the Dettato menu on both clips between stages."""

import argparse
import array
import json
import math
import subprocess
import sys
import time
import wave
from pathlib import Path


CASES = {
    "Trim test": (6, 3, 64, 1),
    "Stretch test": (12, 4, 60, 2),
}


def tone_file(path, duration, tones):
    rate = 48000
    samples = array.array("h", [0]) * round(rate * duration)
    length = round(rate * 0.36)
    for start, key in tones:
        pitch = 440 * 2 ** ((key - 69) / 12)
        offset = round(start * rate)
        for i in range(length):
            fade = min(1, i / 240, (length - 1 - i) / 600)
            samples[offset + i] = round(16000 * fade * math.sin(2 * math.pi * pitch * i / rate))
    with wave.open(str(path), "wb") as output:
        output.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        output.writeframes(samples.tobytes())


def prepare(rpc, out):
    before = rpc("project_get")["project_id"]
    rpc("project_new", name="Dettato Arranger Timing")
    for _ in range(40):
        project = rpc("project_get")
        if project["project_id"] != before:
            break
        time.sleep(0.25)
    else:
        raise RuntimeError("The test project did not open")
    base = dict(project_id=project["project_id"])
    rpc("project_update", **base, title="Dettato Arranger Timing", tempo_bpm=120, numerator=4, denominator=4)
    trim = out / "trim-source.wav"
    stretch = out / "stretch-source.wav"
    tone_file(trim, 4, [(0.30, 60), (1.50, 64), (2.70, 67)])
    tone_file(stretch, 2, [(0.50, 60)])
    for name, path, start in [("Trim test", trim, 4), ("Stretch test", stretch, 12)]:
        track = rpc("track_add", **base, name=name, kind="audio")
        owner = dict(base, track_id=track["id"])
        clip = rpc("clip_import_audio", **owner, name=name, start_beat=start, path=str(path))
        locator = dict(owner, clip_id=clip["id"])
        if name == "Trim test":
            result = rpc("clip_trim", **locator, start_beat=6, end_beat=9)
            assert result["play_start_beat"] == 2, result
        else:
            event, = rpc("clip_get", **locator)["events"]
            rpc("clip_edit_audio_events", **locator, operations=[
                dict(op="set_properties", event_id=event["id"], warp_mode="stretch"),
                dict(op="set_warp_markers", event_id=event["id"], markers=[
                    dict(beat=0, source_seconds=0), dict(beat=4, source_seconds=1)
                ]),
            ])
    rpc("project_save_as", **base, path=str(out / "Dettato Arranger Timing.bwproject"))
    print("Fixture ready. Right-click each clip and run Audio to MIDI with Dettato.")


def verify(rpc):
    project = rpc("project_get")
    assert project["metadata"]["title"] == "Dettato Arranger Timing"
    base = dict(project_id=project["project_id"])
    tracks = project["tracks"]
    for name, (start, length, key, expected_onset) in CASES.items():
        index = next(i for i, track in enumerate(tracks) if track["name"] == name)
        original, = rpc("clips_list", **base, track_id=tracks[index]["id"])["items"]
        assert (original["start_beat"], original["length_beats"]) == (start, length), original
        destination = tracks[index + 1]
        clip, = rpc("clips_list", **base, track_id=destination["id"])["items"]
        assert (clip["start_beat"], clip["length_beats"]) == (start, length), clip
        detail = rpc("clip_get", **base, track_id=destination["id"], clip_id=clip["id"])
        notes = [(event["key"], event["start_beat"]) for event in detail["events"]]
        assert len(notes) == 1 and notes[0][0] == key, notes
        # Dettato's note detector works in frames and the stretch algorithm can smear onsets.
        assert abs(notes[0][1] - expected_onset) < 0.16, notes
        print(f"{name}: key {key}, Arranger beat {start + notes[0][1]:.4f} (expected {start + expected_onset})")
    print("DETTATO_ARRANGER_TIMING_OK")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stage", choices=("prepare", "verify"))
    parser.add_argument("--endpoint", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    client = Path(__file__).resolve().parents[2] / "agent-bridge/package/client/bitwig_agent.py"

    def rpc(tool, **arguments):
        result = subprocess.run([sys.executable, str(client), "--endpoint", str(args.endpoint.resolve()),
                                 "call", tool, "--args", json.dumps(arguments)],
                                capture_output=True, encoding="utf-8", timeout=65)
        if result.returncode:
            raise RuntimeError(f"{tool}: {result.stderr.strip()}")
        return json.loads(result.stdout)

    if args.stage == "prepare":
        prepare(rpc, args.out.resolve())
    else:
        verify(rpc)


if __name__ == "__main__":
    main()
