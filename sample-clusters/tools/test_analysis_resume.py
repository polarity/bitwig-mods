"""Exercise durable pause, restart and Windows host-exit recovery without Bitwig.

All databases and audio fixtures are created under a fresh --out directory.
Only the selected indexer/analyzer binaries are executed; no installed library is opened.
"""
import argparse
import ctypes
from ctypes import wintypes
import hashlib
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import sys
import time


def children(pid):
    class Entry(ctypes.Structure):
        _fields_ = [("size", wintypes.DWORD), ("usage", wintypes.DWORD),
                    ("pid", wintypes.DWORD), ("heap", ctypes.c_size_t),
                    ("module", wintypes.DWORD), ("threads", wintypes.DWORD),
                    ("parent", wintypes.DWORD), ("priority", wintypes.LONG),
                    ("flags", wintypes.DWORD), ("name", wintypes.WCHAR * 260)]
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.CreateToolhelp32Snapshot.restype = wintypes.HANDLE
    kernel.Process32FirstW.argtypes = [wintypes.HANDLE, ctypes.POINTER(Entry)]
    kernel.Process32NextW.argtypes = [wintypes.HANDLE, ctypes.POINTER(Entry)]
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    handle = kernel.CreateToolhelp32Snapshot(2, 0)
    if handle == wintypes.HANDLE(-1).value:
        raise ctypes.WinError(ctypes.get_last_error())
    entry = Entry()
    entry.size = ctypes.sizeof(entry)
    found = []
    try:
        valid = kernel.Process32FirstW(handle, ctypes.byref(entry))
        while valid:
            if entry.parent == pid:
                found.append(entry.pid)
            valid = kernel.Process32NextW(handle, ctypes.byref(entry))
    finally:
        kernel.CloseHandle(handle)
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("indexer", "analyzer", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    if os.name != "nt":
        parser.error("The host-exit check targets the Windows package")
    args.out.mkdir(parents=True, exist_ok=False)
    source = Path(__file__).resolve().parents[1] / "package/demo/Kick 1.wav"
    samples = args.out / "samples"
    samples.mkdir()
    for i in range(130):
        (samples / f"{i:03}.wav").write_bytes(source.read_bytes())
    env = {**os.environ, "SAMPLE_CLUSTERS_ANALYZER": str(args.analyzer.resolve()),
           "SAMPLE_CLUSTERS_HOST_PID": str(os.getpid())}

    def run(db, command, extra=None, input=None):
        result = subprocess.run([args.indexer, db, command, "map"], env={**env, **(extra or {})},
                                input=input, text=True, capture_output=True, timeout=90)
        assert result.returncode == 0, result.stderr
        return result.stdout

    def prepare(name):
        db = args.out / name
        run(db, "configure", {"SAMPLE_CLUSTERS_ANALYZER": "none"},
            str(samples.resolve()).encode().hex() + "\n")
        return db

    def snapshot(db):
        return run(db, "snapshot")

    def fingerprints(db):
        with sqlite3.connect(db) as connection:
            return {p: hashlib.sha256(text.encode()).hexdigest()
                    for p, text in connection.execute("SELECT path,payload FROM audio_analysis")}

    paused = prepare("paused.sqlite")
    signal = args.out / "manual.pause"
    process = subprocess.Popen([args.indexer, paused, "analyze", "map"],
                               env={**env, "SAMPLE_CLUSTERS_PAUSE_FILE": str(signal.resolve())},
                               stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    captured = []
    try:
        for line in process.stdout:
            captured.append(line)
            if line.startswith("PROGRESS\tNATIVE\t64\t130\tAUDIO"):
                signal.write_text("pause", encoding="utf-8")
                break
        assert signal.exists(), "First completed batch was not observed"
        rest, error = process.communicate(timeout=30)
        captured.append(rest)
        assert process.returncode == 0, error
        assert "ANALYSIS_RUN\tpaused\tnative" in "".join(captured)
    finally:
        if process.poll() is None:
            process.kill()
            process.wait()
    before = fingerprints(paused)
    assert 64 <= len(before) < 130, f"Expected a durable partial native pass, got {len(before)}"
    assert "ANALYSIS_RUN\tpaused\tnative" in snapshot(paused)
    resumed = run(paused, "resume")
    assert f"\tAUDIO\t{len(before)}" in resumed
    after = fingerprints(paused)
    assert len(after) == 130 and all(after[p] == digest for p, digest in before.items())
    assert "PROGRESS\tNATIVE" not in run(paused, "resume")

    # Simulate a stale running marker left by a crash; snapshots must recover intent.
    with sqlite3.connect(paused) as connection:
        connection.execute("UPDATE analysis_run SET state='running',phase='native',signal=?", (str(signal),))
    assert "ANALYSIS_RUN\tpaused\tnative" in snapshot(paused)
    signal.unlink()
    assert "ANALYSIS_RUN\tinterrupted\tnative" in snapshot(paused)
    assert "PROGRESS\tNATIVE" not in run(paused, "resume")

    # A disposable process stands in for Bitwig, never the real host.
    crashed = prepare("host-exit.sqlite")
    host = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(120)"],
                            creationflags=0x08000000)
    worker = subprocess.Popen([args.indexer, crashed, "analyze", "map"],
                              env={**env, "SAMPLE_CLUSTERS_HOST_PID": str(host.pid)},
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    kernel.OpenProcess.restype = wintypes.HANDLE
    kernel.WaitForSingleObject.argtypes = [wintypes.HANDLE, wintypes.DWORD]
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    child_handle = None
    try:
        for line in worker.stdout:
            if line.startswith("PROGRESS\tNATIVE\t0\t130"):
                break
        deadline = time.monotonic() + 10
        while time.monotonic() < deadline and worker.poll() is None:
            owned = children(worker.pid)
            if owned:
                child_handle = kernel.OpenProcess(0x00100000, False, owned[0])
                if child_handle:
                    break
            time.sleep(0.02)
        assert child_handle, "No owned analyzer process was observed"
        host.terminate()
        host.wait(timeout=5)
        output, error = worker.communicate(timeout=30)
        assert worker.returncode == 0, error
        assert "ANALYSIS_RUN\tinterrupted\tnative" in output
        assert kernel.WaitForSingleObject(child_handle, 3000) == 0, "Analyzer outlived its host"
        assert "ANALYSIS_RUN\tinterrupted\tnative" in snapshot(crashed)
        run(crashed, "resume")
        assert len(fingerprints(crashed)) == 130
    finally:
        if child_handle:
            kernel.CloseHandle(child_handle)
        for owned in (worker, host):
            if owned.poll() is None:
                owned.kill()
                owned.wait()
    report = {"manual_pause_saved": len(before), "resumed_total": len(after),
              "completed_payloads_unchanged": True, "manual_pause_survives_restart": True,
              "stale_running_state_recovered": True, "host_exit_reaped_analyzer": True}
    (args.out / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
