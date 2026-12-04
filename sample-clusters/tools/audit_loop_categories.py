"""Exercise the loop pass on an isolated subset of an existing native cache.

Never writes the source database. Existing tonal predictions are controls, not
human ground truth. --examples may contain explicit, listener-labeled paths;
paths locate files only and never supply classification features or labels.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import random
import sqlite3
import subprocess
import time


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("database", "indexer", "analyzer", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--limit", type=int, default=128)
    parser.add_argument("--examples", type=Path,
                        help="JSON list of {path, expected} from explicit listener judgments")
    args = parser.parse_args()
    if args.limit < 2:
        parser.error("--limit must be at least 2")
    args.out.mkdir(parents=True, exist_ok=True)
    target = args.out / "audit.sqlite"
    if target.exists():
        parser.error("Use a fresh --out directory")
    env = {**os.environ, "SAMPLE_CLUSTERS_ANALYZER": str(args.analyzer.resolve())}
    subprocess.run([args.indexer, target, "snapshot", "map"], env=env,
                   check=True, stdout=subprocess.DEVNULL)
    source = sqlite3.connect(args.database.resolve().as_uri() + "?mode=ro", uri=True)
    source.row_factory = sqlite3.Row
    # Sampling order is reproducible and is not a musical label or runtime feature.
    groups = {}
    for category in ("OTHER", "BASS", "LEAD", "PAD", "VOICE"):
        rows = [r[0] for r in source.execute("SELECT f.path FROM files f "
                                            "JOIN audio_analysis a ON a.path=f.path "
                                            "AND a.size=f.size AND a.modified_ns=f.modified_ns "
                                            "WHERE a.form=2 AND a.category=? ORDER BY f.path", (category,))]
        random.Random(40).shuffle(rows)
        groups[category] = rows
    selected = []
    count = max(1, args.limit // 2)
    selected.extend((row, "uncategorized", None) for row in groups["OTHER"][:count])
    controls = [row for category in ("BASS", "LEAD", "PAD", "VOICE") for row in groups[category]]
    random.Random(41).shuffle(controls)
    selected.extend((row, "native_tonal_control", None) for row in controls[:args.limit-count])
    if args.examples:
        for item in json.loads(args.examples.read_text(encoding="utf-8")):
            row = source.execute("SELECT f.*,a.engine_key,a.payload,a.category,a.form,a.note,a.features "
                                 "FROM files f JOIN audio_analysis a ON a.path=f.path WHERE f.path=?",
                                 (item["path"],)).fetchone()
            if row is None:
                raise ValueError(f"Example absent from source cache: {item['path']}")
            selected.append((row, "reported_example", item["expected"]))
    db = sqlite3.connect(target)
    identities = {}
    for row, group, expected in selected:
        if isinstance(row, str):
            row = source.execute("SELECT f.*,a.engine_key,a.payload,a.category,a.form,a.note,a.features "
                                 "FROM files f JOIN audio_analysis a ON a.path=f.path WHERE f.path=?",
                                 (row,)).fetchone()
        path = row["path"]
        if not Path(path).is_file() or path in identities:
            continue
        file_columns = [r[1] for r in db.execute("PRAGMA table_info(files)")]
        db.execute(f"INSERT INTO files ({','.join(file_columns)}) VALUES ({','.join('?' for _ in file_columns)})",
                   [row[name] for name in file_columns])
        # Blindly test tonal controls too: only the isolated derived category is cleared.
        db.execute("INSERT INTO audio_analysis VALUES(?,?,?,?,?,?,?,?,?)",
                   (path,row["size"],row["modified_ns"],row["engine_key"],row["payload"],
                    "OTHER",2,row["note"],row["features"]))
        identities[path] = dict(group=group, expected=expected, original=row["category"],
                                payload_sha256=hashlib.sha256(row["payload"].encode()).hexdigest())
    db.commit()
    started = time.monotonic()
    first = subprocess.run([args.indexer,target,"analyze","map"],env=env,check=True,
                           capture_output=True,text=True)
    (args.out/"first.log").write_text(first.stdout,encoding="utf-8")
    second = subprocess.run([args.indexer,target,"analyze","map"],env=env,check=True,
                            capture_output=True,text=True)
    assert "PROGRESS\tNATIVE" not in second.stdout, "Unchanged analysis was not cached"
    # Snapshot categories include current decisions and the cached full-file Bass projection.
    projected = {}
    for line in second.stdout.splitlines():
        if line.startswith("POINT\t"):
            fields = line.split("\t")
            projected[bytes.fromhex(fields[1]).decode("utf-8")] = fields[11]
    results = []
    for path, category, detail in db.execute("SELECT path,category,evidence FROM loop_analysis ORDER BY path"):
        record = identities[path]
        payload = db.execute("SELECT payload FROM audio_analysis WHERE path=?",(path,)).fetchone()[0]
        assert hashlib.sha256(payload.encode()).hexdigest() == record["payload_sha256"]
        results.append(dict(path=path,**record,predicted=projected[path],evidence=json.loads(detail)))
    assert len(results) == len(identities), "Not all candidates produced a cached decision"
    summary = dict(total=len(results), seconds=round(time.monotonic()-started,2),cache_reused=True,
                   native_payloads_unchanged=True, groups={})
    for group in sorted({r["group"] for r in results}):
        subset=[r for r in results if r["group"]==group]
        summary["groups"][group]=dict(total=len(subset),drums=sum(r["predicted"]=="DRUMS" for r in subset),
                                    unavailable=sum(r["evidence"]["error"] is not None for r in subset))
    report=dict(summary=summary,results=results,
                limitation="Tonal controls are native predictions, not human labels. No library-wide accuracy claim.")
    (args.out/"report.json").write_text(json.dumps(report,indent=2),encoding="utf-8")
    print(json.dumps(summary,indent=2))


if __name__ == "__main__":
    main()
