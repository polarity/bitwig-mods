"""Compare a saved Sononym JSONL reference to our standalone SQLite output.

This is a read-only development oracle check, never a runtime classification path.
Paths match audio identities only. No path-derived labels or model fitting occurs.
"""
import argparse
import json
import ntpath
from pathlib import Path
import sqlite3


def key(path):
    return ntpath.normcase(ntpath.normpath(path))


def compare(reference, standalone):
    expected = {}
    for line in reference.read_text(encoding="utf-8-sig").splitlines():
        value = json.loads(line)["descriptors"]
        path = key(value["filename"])
        if path in expected:
            raise ValueError(f"Duplicate reference identity: {path}")
        expected[path] = value
    counts = dict(rows=0, status=0, type_top1=0, category_top1=0, type_all=0, category_all=0)
    differences, returned = [], set()
    with sqlite3.connect(standalone.resolve().as_uri() + "?mode=ro", uri=True) as db:
        db.row_factory = sqlite3.Row
        for row in db.execute("SELECT filename,status,classes_VS,categories_VS FROM assets"):
            path = key(row["filename"])
            if path in returned or path not in expected:
                raise ValueError(f"Duplicate or unexpected result: {path}")
            returned.add(path)
            target = expected[path]
            counts["rows"] += 1
            counts["status"] += row["status"] == target["status"]
            for field, prefix in [("classes_VS", "type"), ("categories_VS", "category")]:
                actual = json.loads(row[field]) if row[field] is not None else []
                wanted = target[field] or []
                counts[prefix + "_top1"] += actual[:1] == wanted[:1]
                counts[prefix + "_all"] += actual == wanted
                if actual != wanted:
                    differences.append(dict(path=row["filename"], field=field,
                                            standalone=actual, reference=wanted))
    if returned != expected.keys():
        raise ValueError(f"Missing {len(expected.keys() - returned)} reference files")
    return dict(counts=counts, differences=differences,
                definition="Agreement with a saved reference, not human-verified accuracy")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference", required=True, type=Path)
    parser.add_argument("--standalone", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    result = compare(args.reference, args.standalone)
    args.out.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result["counts"]))
