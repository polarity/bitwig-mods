"""Compare local read-only database snapshots; Sononym is a reference, not ground truth.

Requires duckdb (tested with 1.3.2). No samples, labels or features leave this machine.
Run ClassificationSnapshot first: category predictions live in Java, not SQLite.
"""

import argparse
import collections
from contextlib import closing
import csv
import json
import ntpath
import sqlite3
from pathlib import Path

import duckdb


# Only compare categories that have a defensible counterpart in our current taxonomy.
CATEGORIES = {
    "Perc Kicks": "KICK", "Perc Snares": "SNARE", "Perc Claps": "CLAP",
    "Perc Hats & Shakers": "HAT", "Perc Cymbal Crashes": "CYMBAL",
    "Perc Cymbal Rides": "CYMBAL", "Tone Bass & LowKeys": "BASS",
    "Tone Leads & MidHiKeys": "LEAD", "Tone Pads & Textures": "PAD",
    **dict.fromkeys(["Perc Bongos & Congas", "Perc Metal Hits", "Perc Snips & Snaps",
                     "Perc Toms", "Perc Vibraslap & Guiro", "Perc Wood Hits"], "PERCUSSION"),
    **dict.fromkeys(["XFX Breaks & Smashes", "XFX Cracks & Rustle", "XFX Explosions & Shots",
                     "XFX Nature & Athmospheric", "XFX Noise & Distortion",
                     "XFX Sweeps & Lasers", "XFX Whooshes & Whips"], "FX"),
}


def key(path):
    return ntpath.normcase(ntpath.normpath(path))


def histogram(values):
    return dict(collections.Counter(values).most_common())


def compare(sononym, clusters, predictions, root):
    with duckdb.connect(str(sononym), read_only=True) as db:
        cursor = db.execute("""SELECT filename, status, file_size_R, modtime,
            classes_VS, categories_VS, category_strengths_VR FROM assets""")
        columns = [column[0] for column in cursor.description]
        assets = [dict(zip(columns, row)) for row in cursor.fetchall()]
    with closing(sqlite3.connect(clusters.resolve().as_uri() + "?mode=ro", uri=True)) as db:
        db.row_factory = sqlite3.Row
        files = {key(row["path"]): dict(row) for row in db.execute(
            "SELECT path,size,modified_ns,error,sample_form FROM files")}
    with predictions.open(encoding="utf-8-sig", newline="") as stream:
        predicted = {}
        for row in csv.DictReader(stream, delimiter="\t"):
            path = bytes.fromhex(row["path_hex"]).decode("utf-8")
            normalized = key(path)
            if normalized in predicted:
                raise ValueError(f"Duplicate prediction: {path}")
            predicted[normalized] = row
    by_path = {}
    for asset in assets:
        normalized = key(ntpath.join(root, asset["filename"]))
        if normalized in by_path:
            raise ValueError(f"Duplicate Sononym path after normalization: {asset['filename']}")
        by_path[normalized] = asset
    common = files.keys() & by_path.keys()
    same = set()
    different = collections.Counter()
    for path in common:
        a, b = by_path[path], files[path]
        if a["status"] != "succeeded":
            different["sononym_failed"] += 1
        elif a["file_size_R"] != b["size"]:
            different["size_mismatch"] += 1
        elif a["modtime"] != b["modified_ns"] // 1_000_000_000:
            different["mtime_mismatch"] += 1
        elif b["error"] is not None:
            different["clusters_failed"] += 1
        elif path not in predicted:
            different["prediction_missing"] += 1
        else:
            same.add(path)

    matrix, forms, errors, rows = collections.Counter(), collections.Counter(), collections.Counter(), []
    all_category_forms, all_category_predictions = collections.Counter(), collections.Counter()
    multi_match = known_forms = form_match = both_shots = unmapped = 0
    seeds = collections.Counter()
    for path in sorted(same):
        a, p = by_path[path], predicted[path]
        classes, categories = a["classes_VS"] or [], a["categories_VS"] or []
        sononym_form = {"Loop": "LOOP", "OneShot": "ONE_SHOT"}.get(classes[0] if classes else "")
        if categories:
            all_category_forms[(categories[0], p["form"])] += 1
            all_category_predictions[(categories[0], p["category"])] += 1
        forms[(sononym_form, p["form"])] += 1
        if p["form"] in ("LOOP", "ONE_SHOT") and sononym_form:
            known_forms += 1
            form_match += p["form"] == sononym_form
        if sononym_form != "ONE_SHOT" or p["form"] != "ONE_SHOT":
            continue
        both_shots += 1
        mapped = CATEGORIES.get(categories[0]) if categories else None
        if mapped is None:
            unmapped += 1
            continue
        matrix[(mapped, p["category"])] += 1
        seeds[(mapped, p["seed_category"])] += 1
        any_match = p["category"] in {CATEGORIES.get(category) for category in categories}
        multi_match += any_match
        rows.append({"path": files[path]["path"], "sononym_category": categories[0],
                     "mapped_category": mapped, "clusters_category": p["category"],
                     "seed_category": p["seed_category"], "any_category_match": any_match})
    for path in common:
        if files[path]["error"] and by_path[path]["status"] == "succeeded":
            errors[files[path]["error"]] += 1
    categories = sorted({a for a, _ in matrix})
    scores = []
    for category in categories:
        total = sum(n for (a, _), n in matrix.items() if a == category)
        correct = matrix[category, category]
        assigned = sum(n for (_, b), n in matrix.items() if b == category)
        scores.append({"category": category, "sononym_count": total, "agreement": correct,
                       "agreement_rate": correct / total, "clusters_assigned": assigned,
                       "precision_against_reference": correct / assigned if assigned else None,
                       "top_clusters": dict(collections.Counter({b: n for (a, b), n in matrix.items()
                                                                if a == category}).most_common(5))})
    result = {
        "definition": "Agreement against Sononym primary predictions, not audible accuracy.",
        "inputs": {"sononym": str(sononym), "clusters": str(clusters),
                   "predictions": str(predictions), "root": root},
        "category_mapping": CATEGORIES,
        "sononym_total": len(assets), "sononym_success": sum(a["status"] == "succeeded" for a in assets),
        "clusters_total": len(files), "clusters_success": sum(not f["error"] for f in files.values()),
        "path_overlap": len(common), "sononym_only": len(by_path.keys() - files.keys()),
        "clusters_only": len(files.keys() - by_path.keys()), "version_exclusions": dict(different),
        "same_revision_analyzed_both": len(same), "known_form_comparisons": known_forms,
        "form_agreement": form_match, "form_agreement_rate": form_match / known_forms if known_forms else None,
        "forms": [{"sononym": a, "clusters": b, "count": n}
                  for (a, b), n in sorted(forms.items(), key=lambda item: str(item[0]))],
        "both_primary_one_shot": both_shots, "unmapped_one_shots": unmapped,
        "category_comparisons": sum(matrix.values()),
        "category_agreement": sum(n for (a, b), n in matrix.items() if a == b),
        "any_category_agreement": multi_match, "categories": scores,
        "confusion": [{"sononym": a, "clusters": b, "count": n}
                      for (a, b), n in matrix.most_common()],
        "seed_agreement": sum(n for (a, b), n in seeds.items() if a == b),
        "all_category_forms": [{"sononym": a, "clusters": b, "count": n}
                               for (a, b), n in sorted(all_category_forms.items())],
        "all_category_predictions": [{"sononym": a, "clusters": b, "count": n}
                                     for (a, b), n in sorted(all_category_predictions.items())],
        "recoverable_decode_errors": dict(errors),
        "sononym_only_extensions": histogram(ntpath.splitext(by_path[p]["filename"])[1].lower()
                                             for p in by_path.keys() - files.keys()),
    }
    return result, rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sononym", required=True, type=Path)
    parser.add_argument("--clusters", required=True, type=Path)
    parser.add_argument("--predictions", required=True, type=Path)
    parser.add_argument("--root", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    result, rows = compare(args.sononym, args.clusters, args.predictions, args.root)
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "comparison.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    with (args.output / "category-review.tsv").open("w", encoding="utf-8", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]) if rows else ["path"], delimiter="\t")
        writer.writeheader()
        writer.writerows(rows)
    print(json.dumps({k: v for k, v in result.items() if k not in ("inputs", "category_mapping", "confusion")}, indent=2))


if __name__ == "__main__":
    main()
