"""Synthetic checks for alignment, exclusions, abstentions and secondary categories."""

import csv
from contextlib import closing
import sqlite3
import tempfile
import unittest
from pathlib import Path

import duckdb
from compare_sononym import compare


class ComparisonTest(unittest.TestCase):
    def test_comparison_keeps_unknowns_and_excludes_changed_files(self):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            sononym, clusters, predictions = [folder / name for name in ("s.db", "c.sqlite", "p.tsv")]
            with duckdb.connect(str(sononym)) as db:
                db.execute("""CREATE TABLE assets(filename VARCHAR, status VARCHAR,
                    file_size_R INTEGER, modtime INTEGER, classes_VS VARCHAR[],
                    categories_VS VARCHAR[], category_strengths_VR FLOAT[])""")
                for name, size, category in [("kick", 10, ["Perc Kicks"]),
                                             ("snare", 10, ["Perc Snares", "Perc Claps"]),
                                             ("unknown", 10, ["Perc Kicks"]),
                                             ("changed", 11, ["Perc Kicks"])]:
                    db.execute("INSERT INTO assets VALUES (?, 'succeeded', ?, 1, ['OneShot'], ?, [])",
                               [name + ".wav", size, category])
            with closing(sqlite3.connect(clusters)) as db, db:
                db.execute("""CREATE TABLE files(path TEXT, size INTEGER, modified_ns INTEGER,
                            error TEXT, sample_form INTEGER)""")
                for name in ("kick", "snare", "unknown", "changed"):
                    db.execute("INSERT INTO files VALUES (?,10,1000000000,NULL,1)",
                               [f"D:\\samples\\{name}.wav"])
            with predictions.open("w", newline="", encoding="utf-8") as stream:
                writer = csv.writer(stream, delimiter="\t")
                writer.writerow(["path_hex", "seed_category", "category", "form"])
                for name, category in [("kick", "KICK"), ("snare", "CLAP"),
                                       ("unknown", "OTHER"), ("changed", "KICK")]:
                    writer.writerow([f"D:\\SAMPLES\\{name}.wav".encode().hex(), "OTHER", category, "ONE_SHOT"])
            result, rows = compare(sononym, clusters, predictions, "D:/samples")
            self.assertEqual(result["path_overlap"], 4)
            self.assertEqual(result["version_exclusions"], {"size_mismatch": 1})
            self.assertEqual(result["category_comparisons"], 3)
            self.assertEqual(result["category_agreement"], 1)
            self.assertEqual(result["any_category_agreement"], 2)
            self.assertEqual(result["known_form_comparisons"], 3)
            self.assertEqual(len(rows), 3)


if __name__ == "__main__":
    unittest.main()
