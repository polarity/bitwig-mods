"""Regenerate the portable demo descriptors from the bundled WAVs and native indexer."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile


def analyze(indexer, demo):
    with tempfile.TemporaryDirectory() as work:
        result = subprocess.run(
            [indexer.resolve(), Path(work) / "demo.sqlite", "configure", "map"],
            env={k: v for k, v in os.environ.items() if not k.startswith("SAMPLE_CLUSTERS_")},
            input=str(demo.resolve()).encode().hex() + "\n", text=True, capture_output=True, check=True)
    rows = {}
    for line in result.stdout.splitlines():
        fields = line.split("\t")
        if fields[0] != "POINT":
            continue
        name = Path(bytes.fromhex(fields[1]).decode()).name
        if not fields[12] or not fields[11]:
            raise ValueError(f"No native analysis for {name}")
        # Keep the measured data, excluding absolute paths and local timestamps.
        facts = ";".join(item for item in fields[13].split(";") if not item.startswith("modified="))
        rows[name] = "\t".join([name, fields[5], fields[6], fields[11], fields[12], facts])
    if not rows or rows.keys() != {file.name for file in demo.glob("*.wav")}:
        raise ValueError("Incomplete demo analysis")
    (demo / "analysis.tsv").write_text("".join(rows[key] + "\n" for key in sorted(rows)), encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("indexer", type=Path)
    analyze(parser.parse_args().indexer, Path(__file__).resolve().parents[1] / "package/demo")
