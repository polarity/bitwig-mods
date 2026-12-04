# Sample Clusters versus Sononym

Status: Historical baseline of dev.18, measured on 2026-12-01. The filename-seeded
classifier described here has been removed. The current implementation bundles an independent source-built audio engine;
see [Standalone engine contract](sononym-engine.md).

Purpose: Compare the two cached analyses of `D:/SampleCollections`, identify useful
changes, and separate agreement with another classifier from audible correctness.

## Findings

Sample type detection is much closer to Sononym than instrument classification.
The current classifier rejects too many sounds as `Other`, especially tonal
sounds. Simply relaxing its rejection threshold increases category coverage but
reduces agreement among the categories it actually assigns.

| Check | Result | Interpretation |
| --- | --- | --- |
| Same cached file revision analyzed by both | 132,106 | Relative Windows paths, size and whole-second modification time agree |
| Loop/One-shot agreement, when Sample Clusters decides | 105,971 / 110,895 = 95.6% | Excludes 21,211 uncertain predictions |
| Sample Clusters type coverage on the shared set | 110,895 / 132,106 = 83.9% | The 95.6% figure is conditional on a decision |
| Matching type across the entire shared set | 105,971 / 132,106 = 80.2% | Includes uncertain predictions in the denominator |
| Primary category agreement, both primarily One-shot | 23,235 / 69,561 = 33.4% | Includes `Other` as non-matching; comparable category mapping only |
| `Other` on that category set | 41,986 / 69,561 = 60.4% | Abstention is the largest source of disagreement |
| Agreement when our classifier assigns a category | 23,235 / 27,575 = 84.3% | Conditional agreement, not human-verified precision |
| Match to any Sononym category | 23,827 / 69,561 = 34.3% | Secondary categories explain only a small part of the gap |

![Category agreement and abstentions](media/sononym-agreement.png)

The figure compares samples that both tools primarily call One-shot. This is a
selected subset: it contains only 344 Sononym pads. Looking beyond that type
restriction is essential for assessing tonal sounds.

### Pads and textures

Sononym has 3,663 primary `Pads & Textures` entries. Of these, 3,460 have matching
analyzed file revisions in Sample Clusters, including Sononym's mixed class cases.

| Our category on these 3,460 entries | Count |
| --- | ---: |
| Pad | 476 |
| Other | 2,777 |
| Lead | 171 |
| FX | 22 |
| Bass | 14 |

Our type detector calls 1,454 of these Loop, 358 One-shot and 1,648 Uncertain.
Repeated modulation in a sustained sound and a repeating musical phrase need
separate evaluation. The disagreement alone does not establish which detector is
correct. For this use case, however, both category abstention and type filtering
can hide useful pads.

## Scope, sources and limitations

The reference was the open Sononym 1.6.15 `SampleCollections` library. Sononym was
closed normally, its DuckDB database copied, and Sononym reopened to the same
library and selection. Its source database was not edited. The running Bitwig
instance and its live index were left intact; SQLite's backup API supplied a
consistent local snapshot.

| Database population | Sononym | Sample Clusters dev.18 |
| --- | ---: | ---: |
| Stored file entries | 140,983 | 143,673 |
| Successful analysis | 140,873 | 132,537 |
| Error entries | 110 | 11,136 |

There are 138,139 common paths. Of these, 5,924 fail in Sample Clusters but succeed
in Sononym, 109 fail in Sononym, and 132,106 succeed in both with matching size and
timestamp. There were no size or timestamp mismatches among successful common
entries. These are cached revisions, not a new verification of every audio file
against Sononym's analysis date.

Of Sononym's 2,844 unmatched paths, 1,558 no longer exist on disk. The remaining
1,286 are OGG, MP3, M4A or AAC files outside our current discovery formats. Sample
Clusters has 5,534 paths absent from Sononym. Its error count includes 5,168
AppleDouble `._` metadata sidecars and four empty files. Consequently, the raw
error totals are not equivalent measures of audio-decoder quality.

The category comparison uses Sononym's **first** class and category as its primary
prediction. Both tools must primarily predict One-shot. Of 73,978 shared One-shot
entries, 4,417 have no defensible primary counterpart in our taxonomy and are
excluded from the 69,561-category denominator. Unknown/Other is not removed.

Explicit mappings are in [compare_sononym.py](../tools/compare_sononym.py): crashes
and rides become Cymbal; the compatible percussion subtypes become Percussion;
the seven XFX categories become FX. Voices, bells, high keys, stabs, vinyl scratches
and percussive zaps are excluded rather than forced into misleading categories.
These are broad approximations: `Leads & MidHiKeys`, for example, is wider than Lead.
Sononym may contain manual corrections that this database export cannot distinguish.

The Java export was rerun against the **installed** dev.18 `helper.jar`, not just a
Python reimplementation. Its 132,537 prediction rows were byte-identical to the
source-compiled export (SHA-256
`4371c209f50084c2a2e4a6b77eb30d83ea1ded7d1de9477d2e3343f1ecd7c6fa`). The export uses
the production classifier, path hints and persisted feedback; it omits only map
projection. No Sononym labels were imported into training or the live database.

There is no listening-based ground truth, blind relevance review, held-out
training corpus, neighbor-ranking comparison or measured semantic-search score in
this study. A Sononym disagreement can be caused by either tool or the taxonomy.

## Classifier experiments

These exploratory experiments reused our existing path-derived training labels
and cached 38-dimensional acoustic features. They did not train on Sononym labels.
The same corpus was used to inspect results; these are not held-out estimates.

| Variant | Category agreement / all comparable One-shots | Category coverage | Agreement when a category is assigned |
| --- | ---: | ---: | ---: |
| Current: 192 examples, up to 9 profiles, original margin | 33.4% | 39.6% | 84.3% |
| 1,536 examples, up to 48 profiles | 30.9% | 37.1% | 83.3% |
| Original profiles, relaxed margin | 49.3% | 67.7% | 72.8% |
| More profiles and relaxed margin | 51.9% | 70.2% | 74.0% |

The denser variant changes profile count from `clamp(n/8,1,9)` to
`clamp(n/12,1,48)`. The relaxed margin changes `alternative <= best*1.5 + .008`
to `alternative <= best*1.15 + .002`. Feedback overrides remain active.

None of these variants was adopted. The higher headline agreement is bought with
more confident disagreements. Acoustic features remain only eight broad spectrum
bands, their early/late changes, a short envelope and global descriptors. Training
also depends on sometimes noisy filename/folder labels. More prototypes alone
does not remedy those limitations.

## Implemented WAV compatibility fix

Ordinary PCM/IEEE-float WAV files from several packs have extra vendor bytes in
their `fmt` chunks. Symphonia 0.6.1 rejects many of these chunk lengths before
reading audio. The indexer now retries these two specific errors through a bounded,
read-only virtual header. It preserves the core PCM/float format, skips surplus
format bytes and adjusts virtual lengths; it never rewrites audio files.

The fallback accepts only consistent mono/stereo PCM or float headers, with at
most 1 MiB of preceding/header data. It rejects truncated RIFF containers,
inconsistent block alignment/byte rate and unrelated/compressed formats. Previously
cached errors in these two groups are retried on Rescan; successful audio stays cached.

Full scan of the copied index with the release indexer:

- 3,804 files recovered: 2,680 PCM and 1,124 float WAVs.
- Successful analysis increased from 132,537 to 136,341; errors fell to 7,332.
- All 132,537 previously successful rows retained identical feature bytes, frame
  counts, rate, type and tonal data. Feedback remained identical.
- The first scan took 26.55 seconds on this machine, including cached files and
  snapshot export. A subsequent scan took 2.95 seconds and reused all 143,673 entries.
  These are warm local runs, not a cold-disk throughput benchmark.
- Ten Rust integration tests pass, including identical acoustic features for
  canonical and padded PCM/float WAVs, cached-error recovery, and malformed/truncated
  rejection. Clippy passes with warnings denied. The synthetic comparison test
  checks file-version exclusion, Windows path normalization, abstentions and
  secondary-category agreement.

The fix is in source and the tested standalone release executable. It has not
been packaged into a new tester ZIP or installed into the running Bitwig session.
AIFF chunk errors, compressed WAV codecs and additional discovery formats remain
separate work. The baseline category numbers above describe dev.18 before recovery;
adding newly decoded training examples can change later category predictions.

## Reproduce and inspect

Local evidence is outside the checkout at
`F:/Temp/sample-clusters-sononym-2026-12-01/sononym-2026-12-01/`:
`sononym.db`, original `library.sqlite`, `snapshot.tsv`, installed/source predictions,
baseline and candidate `comparison.json` files, per-file `category-review.tsv`, and
the separate recovery-validation index and scan outputs. The TSV contains every
comparable file, including matches, for further listening review. Do not commit
these private database copies, per-file paths, installed helper JARs or samples.

Use a consistent SQLite backup and a Sononym copy made while its library is closed.
Never query the exclusively locked live DuckDB file or change either live index to
prepare this benchmark. To reproduce the historical baseline, use the matching dev.18 source/exporter
(the archived compiled exporter remains with the local evidence). The current
exporter supports native-engine snapshots and is not a dev.18 reproduction.
The exporter is compiled alongside `Galaxy`, `Sound`,
`SoundMap`, `Filters`, `Pitch` and `SampleFeedback`; the installed helper can be
first on the Java classpath to check the exact deployed classifier.

```powershell
<indexer> <copied-library.sqlite> snapshot map > snapshot.tsv
javac -d <classes> <the-six-production-source-files> sample-clusters/tools/ClassificationSnapshot.java
java -cp '<installed-helper.jar>;<classes>' com.bitwig.mods.sampleclusters.ClassificationSnapshot snapshot.tsv predictions.tsv
python -m pip install duckdb==1.3.2
python sample-clusters/tools/compare_sononym.py --sononym <copied-sononym.db> --clusters <copied-library.sqlite> --predictions predictions.tsv --root D:/SampleCollections --output <results>
python -m unittest discover -s sample-clusters/tools -p test_compare_sononym.py
```

Use PowerShell 7 or a binary subprocess redirect to keep UTF-8 output. The tool
opens both databases read-only and writes results only to the requested output.
It targets the inspected Sononym 1.6 DuckDB schema and fails if required fields
change. For the optional figure, install matplotlib and run
`plot_comparison.py <results/comparison.json> <output.png>`.
