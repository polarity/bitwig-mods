# Standalone audio engine and Sononym comparison

Status: Implemented dev.20 standalone backend; Windows offline validation on
2026-12-01. Live Bitwig acceptance remains pending. Supersedes the rejected dev.19
integration, which invoked an installed Sononym Crawler.

Purpose: Reuse the actual audio-analysis/classification algorithm family without
requiring a Sononym installation, and document measured compatibility precisely.

## Pause and resume implementation (dev.45)

Status: Includes the source implementation first prepared as unbuilt dev.44.
Offline validation uses disposable processes and databases, not Robert's live
Bitwig or installed library. Native browser acceptance remains pending.

`analysis_control.rs` records a singleton `analysis_run` row with state
(`idle`, `running`, `paused`, `interrupted`), phase (`scan`, `native`, `transients`)
and the active run's unique signal-file path. Each worker owns a per-database
OS file lock. A stale running state with no lock owner is reported as interrupted;
a persisted manual pause signal instead reports paused, even if the worker died
before acknowledging it. A deliberate pause is not resumed automatically.

The browser sends `pause` through the owned signal file. The native process
supervisor polls it alongside its deadlines, terminates/reaps the analyzer and
returns a distinct stop reason. Valid full-file results and complete original-file
transient decisions are committed before returning a paused snapshot. Missing
results from a pause are left pending, rather than cached as timeout/decode errors
or negative classifications. Ordinary timeout handling remains separate.

The new CLI `resume` command uses the recorded phase and revision-keyed caches.
An incomplete folder/acoustic phase repeats discovery but reuses committed
descriptors. Acoustic scanning now commits up to 64 files at a time; it links
processed files without pruning unseen existing membership until the entire
folder is finished. A stop rolls back only the active chunk. Before resuming
a native phase, known filesystem revisions are checked; changes trigger an
inventory refresh. Native and transient phases process only remaining valid
candidates. Original model hashes, native payload semantics and explicit feedback
are preserved. Extraction and decision revisions are tracked separately in dev.46.

`ANALYSIS_RUN` accompanies snapshots. The same browser header control is Rescan,
Pause/Pausing or Resume depending on the worker state. Loading a paused library
does not launch work; loading an interrupted library automatically resumes it.
If another worker holds the OS lock, the header reports Running and cannot start
a duplicate worker. Error recovery reloads the durable state for the next action.

The Windows worker holds a synchronization handle for the exact owning Bitwig
process passed by `SampleLibrary`, avoiding PID-reuse ambiguity. Host exit is
distinct from manual pause and is detected during decoding and child execution.
A JVM shutdown hook requests interruption, allows three seconds to save state,
and then terminates only its owned process tree if necessary. After an abrupt
exit, the OS releases the library lock and the next browser opening derives the
remaining work from committed results. An unfinished chunk may repeat.

`tools/test_analysis_resume.py` checks a pause after the first native batch,
restart/resume without changing completed payloads, stale running markers,
preserved manual pause intent and host exit while a real analyzer child is
running. It uses synthetic file collections and a disposable host process.
Rust contracts also cover reading snapshots during an external write and
folder membership reconciliation. Compact/expanded native header behavior
still requires live acceptance.

## Phase-aware progress

Dev.45 appends the phase (`AUDIO` or `LOOPS`) and the count of valid reused
results to `PROGRESS NATIVE` messages. Completed, wholly cached phases use
`PROGRESS CACHED`; they do not launch the analyzer. The browser labels them
**1/2 Audio analysis** and **2/2 Loop analysis (all categories)**. Phase transitions reset
the ETA clock, and ETA text explicitly says **left in this phase**. Phase 1
also says **Loop analysis follows**, because phase 2's eligible population
cannot be known fully until the first classifier finishes. The progress bar
is per phase, not a fabricated whole-job time estimate.

Reuse counts include compatible completed decisions (including cached failures),
not stale results from different models or file revisions. Timeouts and decode
failures remain separately visible in the final issue count. Resuming the same
library/model inputs keeps the completed full-file and loop caches; these UI
changes do not change analyzer/model hashes. Dev.46 adds the extraction upgrade
described below. `PROGRESS RECLASSIFY` reports cached decision updates separately
as requiring no audio analysis.

## Public model package

Dev.42 uses the public models from the pinned AFEC revision and supersedes the
private dev.40/41 comparison testers. Both model files are verified against
upstream Git contents, including Git LFS hashes when applicable, before the
default build may label them `afec-public`. Explicit private model inputs remain
an opt-in development facility; they are not used in dev.42.

Model SHA-256 values:

- `OneShot-Categories.model`: `d7268a84027c364f7861826fb99dbdac87c993643dcc51afc1033d60e7d6c6b0`
- `OneShot-vs-Loops.model`: `c6835168fc05f82d25f11455f23ff3842bc7b7c083ce6555608cba55f2070e66`

Changing from the private comparison weights requires one full native analysis
and regeneration of transient evidence. The existing content-based engine key
handles this; old model results must not be relabeled as public-model results.
Explicit user corrections are independent and preserved. The historical private-model measurements below do
not establish recognition quality with the public weights.

A fresh-analysis check of 320 existing originals with dev.42/public weights
recognized all 24 reported upright-bass examples and 9/11 reported drum examples.
Of 64 samples previously labeled Drums by the private-model transient pass,
56 received a drum-family category with the public models; seven became Other
and one received another category. This measures a model-change regression set,
not human precision/recall. The second run reused all public-model results and
reported zero pending analysis. Evidence is local at
`E:/CodexTemp/sample-clusters-public42/report.json`. Native integration tests,
including tonal/mixed controls, also pass with these public models. Native
browser acceptance of dev.42 remains pending.

## Audio-only contract

Category, Loop/One-shot and note detection use decoded audio only. File/folder text
never supplies features, labels, type fallbacks or note/key overrides. Paths are
retained for identity, opening files, display and explicit text search. Container
extensions may select decoders. Explicit user corrections apply to that file;
they do not overwrite other native predictions. Description search is out of scope.

## Loop category inference

Status: Dev.46 stores full excerpt signatures in one shared pass for all model
categories. Native full-file payloads, models and explicit corrections are unchanged.

`loop_analysis` stores `loop-signatures-v2` evidence: all 29 raw nonnegative
category scores per excerpt, their canonical `category_ids` order, excerpt offset,
duration and kind, available pitch/timbre descriptors, and failure details. The
first class is None (`OTHER`); it remains part of normalization. Up to eight
180 ms attack excerpts are selected from the first 12 seconds as described below.
When fewer than four attacks are available, four nonoverlapping context windows
of up to 500 ms are sampled across that prefix instead. No filename or folder
text contributes to classification.

`loop_decisions` stores the derived category separately, keyed by source identity,
engine, extraction revision and `loop-consensus-v1` decision revision. Changing
only the decision revision recomputes labels from stored signatures in bounded
transactions without decoding audio or running AFEC. Changing extraction,
source contents/metadata or models can still require audio work. New model
classes require a compatible new model; retaining scores cannot add classes that
the existing model does not know.

The existing broad percussion consensus remains the first gate. Other classes
require at least four complete signatures, mean winning weight >= 0.65 (>= 0.75
for effects), mean runner-up <= 0.20 and mean None <= 0.20. At least 75% of
excerpts need winning weight >= 0.55, a margin >= 0.20 over every alternative,
and None <= 0.25. Non-percussion predictions also require mean drum weight
<= 0.25. These conservative engineering gates are not calibrated accuracy
estimates. Ambiguous mixtures remain Other. The cached full-file Bass projection
below remains available when excerpt consensus is inconclusive.

Migration reuses compatible positive `transients-v1` Drums decisions without
repeating their extraction. Those retained legacy rows do not acquire full
signatures retroactively. Legacy negative/unknown rows require one extraction
upgrade: their old three-way summaries cannot recover the discarded 29 scores.
There is no separate Bass, Pad or other category audio pass. Completed compatible
full-file analysis remains untouched. Pause, crash recovery and per-batch commits
apply to this shared pass.

Offline validation covers complete signatures, mixed/None rejection, legacy
positive reuse, one-time negative backfill, and decision revision updates without
native execution or evidence mutation. On a disposable copy of 320 cached
originals, all 24 reported bass examples projected to Bass and 9/11 reported drum
examples to Drums; these are diagnostic examples, not human precision/recall.
Blind native tonal controls still frequently remain Other or disagree with their
original model labels. Broader recognition quality remains a separate task.

### Historical drum-only inference (dev.40–45)

Status: Dev.40 adds a transient pass; dev.41 adds a cached Bass projection. Native
AFEC predictions and the historical Sononym agreement checks below remain intact.

AFEC calculates a category signature for loops but deliberately clears the
category list when its type list contains only Loop. Its category model was
designed for one-shots. In the local 139,753-file library, 37,156 native Loop
predictions had category Other before this change. Whole-loop scores for several
reported drum examples strongly favor None, so simply removing the empty-list
guard or renormalizing the remaining tiny scores is not a reliable fix.

The second pass considers only native Loop + Other results from the current
engine. It decodes at most the first 12 seconds, selects the higher-energy channel
over the entire prefix, and finds positive rises in 5 ms RMS envelopes. It picks
at most eight rises, separated by more than 120 ms and at least 12% of the maximum
rise. Each excerpt starts 5 ms before the rise and lasts up to 180 ms; excerpts
shorter than 100 ms are excluded. The same bundled one-shot model analyzes the
temporary PCM WAV excerpts. Paths and numeric temporary names identify inputs
only; no text supplies evidence.

The pinned model's nonnegative category scores are normalized per excerpt.
Drum evidence includes the physical percussion classes, excluding Vinyl
Scratches and Zaps & Blips. A strong excerpt needs drum evidence >= 0.65,
tonal/voice evidence <= 0.20 and None evidence <= 0.25. At least four excerpts
must be available; >= 75% must be strong, with mean drum evidence >= 0.70,
mean tonal/voice <= 0.15 and mean None <= 0.20. Only this consensus adds Drums.
All other decisions leave the existing category unchanged. These are conservative
engineering gates, not calibrated loop probabilities or measured accuracy targets.

`loop_analysis` stores the decision, per-event evidence, decoding limitations,
source size/mtime, engine content key and `transients-v1` revision. Original
`audio_analysis` payloads, categories, type, note, acoustic vectors and similarity
remain unchanged. Snapshot output overlays a valid Drums inference only on native
Loop + Other. Explicit user corrections still take precedence in the browser.
The initial upgrade automatically processes existing eligible native results
without reanalyzing original audio through AFEC. Batches of 32 original files
commit independently, and an unchanged rescan reuses positive and negative
decisions. Changes to source metadata, analyzer/models or inference revision
invalidate the corresponding evidence. Previous map contents remain visible
while processing, with existing native-analysis progress reporting.

The excerpt decoder currently supports mono/stereo WAV, AIFF and FLAC up to
192 kHz, including the existing extended-WAV-header retry. Unsupported formats,
decoder failures, silence, too few transients, ambiguous, tonal and mixed content
remain Other. Decoder limitations are retained in evidence; an unchanged
unsupported input is not retried until the pass revision or source/engine changes.
No additional runtime dependency or model download is required. Dense mixtures,
unusual timbres and long files whose drums begin after 12 seconds can still be
missed. A human-labeled drum/tonal/mixed benchmark remains outstanding.

Use `tools/audit_loop_categories.py --help` to test an isolated cache subset.
It opens the source library read-only, preserves original payloads, tests the
new pass blindly on native tonal controls, and verifies second-run cache reuse.
Its controls are model predictions, not human ground truth; reports must not be
presented as library-wide precision or recall.

Initial offline check on 2026-12-02 used 139 unchanged cached originals with
the previously installed model bytes: 11 reported examples (including duplicate
basenames at distinct paths), 64 randomly selected Other loops, and 64 native
tonal/voice controls. The pass added Drums to 9/11 reported examples and 28/64
Other loops. In a deliberately blind test that cleared the controls' categories
in the test database, 2/64 controls also passed; one control and three Other
files had excerpt-decoder limitations. These are diagnostic counts, not human
accuracy labels. Production leaves all existing non-Other categories intact.
Original analyzer payloads were unchanged and the second run reused every
decision. Evidence remains local at
`E:/CodexTemp/sample-clusters-loop40/audit-preserved-release/report.json`.

Portable tests cover consensus, insufficient events, silence and invalid/model
non-drum scores. Native integration additionally checks repeated tonal and mixed
audio, contradictory names, cache backfill/reuse, revision invalidation, unchanged
original payloads, and manual correction precedence. Robert confirmed that
dev.40 identifies most drum examples in the native browser after the full pass;
some drum loops remain Other. Offline package preparation is a separate check.

### Cached Bass projection

Dev.41 examines the original cached full-file signature only for native Loop +
Other after applying a valid positive transient decision. A Bass label requires
the pinned Bass & LowKeys score to represent at least 0.65 of the sum of all 29
nonnegative finite category weights, **including None**. The cached pitch-register
estimate must be MIDI 20–52, overall `pitch_confidence_R` >= 0.65 and harmonicity
>= 0.55. A moving bass line need not have a confident single base note; the
separate base-note confidence does not veto it. These are engineering gates,
not calibrated probabilities. They do not distinguish upright from synth bass.

This is a snapshot projection: no new model invocation, audio decoding, database
rewrite or transient revision bump occurs. `transients-v1` evidence and all
original analyzer bytes are retained. Completed unchanged libraries have no new
pending analysis. Existing native categories, positive Drums decisions and manual
corrections retain precedence. Residual low Bass scores under a dominant None
class are never renormalized into a category by excluding None.

A read-only-source audit on 2026-12-02 copied 184 records into an isolated test
database. The new snapshot returned Bass for 23/24 reported upright-bass examples
(12 supplied basenames at two distinct source locations), including all 12 from
the 160dB collection shown in the screenshot. The remaining duplicate stayed
Other under the conservative model-strength gate. All 64 cached drum decisions
and 96 existing native Bass/Lead/Pad/Voice categories were preserved. Native
payloads and transient-cache rows were byte-for-byte unchanged and pending work
was zero. These controls are previous model decisions, not a human-labeled
accuracy benchmark. Evidence: `E:/CodexTemp/sample-clusters-bass41/report.json`.
Adapter tests cover names, None dominance, register/periodicity/harmonicity
gates, scale-invariant score normalization, positive drum precedence, existing
categories and explicit corrections. Dev.41 native browser acceptance is pending.

The reported `Breaks 03-03` variant remains Other because only four of its eight
excerpt scores meet the strong-drum gate. This update does not loosen that gate
or special-case the file identity.

## Independent implementation

The analyzer is built from [AFEC](https://github.com/emuell/AFEC), revision
`55f17e32ef602cc324a2da84926d38e14216bbb2`. AFEC was forked from Sononym 1.0 and is
GPL-3.0-or-later. It is an actual source ancestor, not a reconstruction based on
sample names. Our separate GPL analyzer is built from that source plus the
recorded [patch](../native/afec.patch). Build instructions, the GPL license and
source input hashes are under [native](../native/README.md).

The pipeline resamples to 44.1 kHz, uses 2048-sample FFT frames with a 1024-sample
hop, extracts spectral, temporal, pitch and rhythm descriptors, and assembles
1680 classifier inputs in a 48 by 35 layout. Model normalizers and outlier limits
transform those inputs. Five bagged LightGBM models produce each classifier's
scores. Category selection remains the source algorithm; no thresholds were
fitted to this library's reference predictions.

A consequential compatibility difference was isolated in Aubio's FFT backend.
The portable Ooura path and IPP path have different normalization. The unmodified
portable analyzer gave different YIN-fast pitch/confidence values, which changed
classifier inputs. Our compiled FFT wrapper matches the IPP scaling using Ooura:
forward gain 1/2, inverse gain 1/N. It requires no Intel or Sononym runtime.
For the first two tonal demo fixtures, maximum pitch differences against Sononym
fell to approximately 1.4e-12 Hz and confidence differences to 1.8e-15.

The algorithm and the trained model data are separate build inputs:

| Model profile | Build input | Comparison with Sononym 1.6.15 on 174 references |
| --- | --- | --- |
| Public default | AFEC's public pretrained models | 172 primary types, 148 primary categories match; 161 full type lists, 119 full category lists match |
| Explicit local comparison | Current Sononym model data, copied into the package at build time | 174 full type lists and 174 full category lists match |

The local model inputs are loaded by our independently compiled classifier. The
Sononym executable is neither bundled nor invoked. The local package can analyze
new files after the original Sononym installation and model directory are removed.
No runtime import from Sononym's database or precomputed classification list occurs.
Current model data is not relabeled as public AFEC data, and is not stored in Git.
The local comparison ZIP is a private experiment, not a public release of those
weights. Public source builds use the older public models unless an explicit model
directory is supplied. Each package records model/executable SHA-256 hashes and
source provenance in `indexer/analyzer/provenance.json`.

## Runtime, cache and codecs

The Rust indexer resolves `analyzer/sample-clusters-analyzer.exe` beside itself,
with adjacent `Models` and the MSVC OpenMP runtime. There is no discovery of
`Program Files/Sononym`, and no fallback to the original Crawler.
`SAMPLE_CLUSTERS_ANALYZER` can explicitly select our standalone build, or `none`
for tests. See [runtime setup](../native/README.md#runtime).

The existing acoustic scan is followed by classification in batches sized to the
worker count (see below), outside Bitwig's UI/audio threads. The source-built analyzer writes a
scratch SQLite descriptor database. The indexer retains every high-level descriptor
as JSON in the separate `audio_analysis` table, validates the path set and file
revisions, and stores the primary type/category/note plus map vector. Decoder
errors remain explicit. An unexpected or duplicate result, invalid schema,
changed input or omission after a successful process exit rejects the current
result transaction. Previously committed batches remain intact.

The analyzer runs with `--jobs` set to half the logical processors, clamped to
2–8, and batches of 16 files per worker, clamped to 64–256. Each run's deadline is
30 s plus 1.5 s per file and 0.25 s per second of audio, divided by the workers in
use and capped at 15 minutes. Audio length comes from the acoustic scan; files it
could not decode are estimated from their size at 128 kbit/s. On timeout
or process failure, it kills and reaps the child, reads committed scratch results,
validates and saves them, then retries missing files individually with a
deadline of 15 s plus the same per-file and per-second allowance. A cached failure
from the earlier fixed 15-second retry deadline is not final and is analyzed once
more. Each retry commits and reports progress independently. Files
that still fail receive a cached failed-status payload with no fabricated category,
type, note or native features. The snapshot reports a native-analysis issue count;
the browser appends it to the status. Stderr is captured outside a pipe to avoid
deadlock, and a process guard terminates the child on ordinary early returns.

The transient pass uses the same supervisor, worker count and length-based
deadline, retains completed excerpt
evidence, and caches an explicit reason for original files with missing excerpts.
Those files cannot receive Drums from incomplete evidence. Decoder/timeout failures
are cached at the current file/model and transient revision; an unchanged ordinary
rescan does not automatically retry them.

Native results now commit after each validated batch and individual recovery,
rather than at the end of the entire scan. The preceding acoustic scan commits
separately. After interruption only unfinished work is pending. Progress is reported
after each commit, and the previous map stays available during processing. No native
binary/model bytes or descriptor semantics changed, so existing compatible successes
remain valid. Before dev.43 the full native pass was one transaction; closing the
blocked dev.42 run rolled back its uncommitted public-model results while preserving
the previous private-model cache and user corrections.

### Cache compatibility

Dev.22 cache validity includes input byte size and nanosecond timestamp, plus
an extraction-adapter namespace and SHA-256 content hashes of the analyzer and
both models. Installation paths and extraction timestamps are excluded.
Identical reinstallation and map-only changes preserve validity; changing any
analyzer/model bytes invalidates old analysis, even at the same size and timestamp.
Source sample revision checks still use size/mtime, not a full audio-file hash.

Dev.20/21 used a `afec-standalone-sqlite-v1` path/size/mtime key. Patchbay assigns
fresh timestamps on import, so even byte-identical packages incorrectly caused
full reanalysis. Dev.22 uses `afec-standalone-sqlite-v2`. An old key alone cannot
prove which binary/model contents produced it; do not blindly promote arbitrary
legacy results. A legacy cache may be migrated after independently verifying
its original engine/model bytes against the new installation, with a database
backup and preserved file revisions, predictions and user feedback. Otherwise
one initial analysis is required. This library's dev.20 cache was migrated with
that explicit verification during the local repair; subsequent identical
installs require no further migration.
The dev.19 `sononym_analysis` cache is left untouched for preservation, but is no
longer used to supply current predictions. `scan`/`configure` populate the new cache;
`snapshot` reports pending work; `analyze` processes an existing inventory without
discovering folders. Use a copy of the index for experiments.

The decoder supports WAV, AIFF, FLAC, OGG and the available Windows Media Foundation
formats, including MP3, AAC, M4A and WMA. It does not inherit Sononym's entire codec
stack. Verified AppleDouble sidecars are skipped by binary signature. Successful
native analysis can recover metadata when the Rust acoustic decoder failed.
Source audio and Sononym's library are never modified.

## Display and similarity limits

All 28 category subtypes have explicit filter/color mappings; broader Drums,
Percussion, Cymbals and FX groups remain available. Full secondary lists/scores
stay in the cache; filtering uses the primary prediction plus the bounded
[loop inference](#loop-category-inference) and explicit corrections. The current
map projection uses the acoustic features described in the
[browser README](../README.md#find-samples-by-sound). Projection and similarity weighting remain our own code;
category agreement does not establish identical Sononym nearest-neighbor rankings.
Legacy and native vectors are not compared as if they shared a feature space.
A confident audio base-note estimate supplies a pitch class. No complete musical
mode is fabricated; explicit corrections remain available.

## Validation

These are local agreement checks, not a human-labeled accuracy benchmark or a
proof of identity for every possible audio file.

- Initial set: 174 unchanged files spanning all 28 primary categories plus
  None/loop, six files per group. With explicit current models and corrected FFT,
  all 174 full type lists and all 174 full category lists match Sononym 1.6.15.
- Additional holdout: 1,000 different files, selected deterministically after
  excluding those 174. At least 20 files from each of the 29 groups, with the
  remaining files selected across the library. Successful cached source revisions,
  durations 0.05 to 30 seconds; 978 WAV, 14 AIFF/AIF, three MP3, three OGG and two
  FLAC. All 1,000 full type lists and 999 full category lists match. Selection
  paths are identities only and never enter feature extraction.
- The one category outlier is an MP3 shaker. The standalone decoder reads
  approximately 0.685 seconds at 44.1 kHz; Sononym reads 0.016 seconds at 48 kHz.
  The resulting categories are Guiro versus Hats/Shakers. Decoder compatibility
  remains a real limit; copying the classifier alone cannot make different decoded
  audio identical. No filename exception was added to hide this mismatch.
- Through the Rust cache/snapshot integration, the 174 reference type/category
  lists also match. Tests set an invalid legacy Sononym executable path and an
  empty ProgramFiles location while using only the standalone package components.
- The optional native integration test verifies identical audio under conflicting
  Unicode category/type/key paths, cache reuse, model revision invalidation, and a
  reference cymbal pitch-confidence value that detects the FFT scaling regression.
- Portable Rust tests cover persistence, migrations, decoding and descriptor
  validation. Java checks verify metadata invariance and explicit corrections.

Run portable checks:

```powershell
cargo test --locked --manifest-path sample-clusters/indexer/Cargo.toml
cargo clippy --locked --manifest-path sample-clusters/indexer/Cargo.toml --all-targets -- -D warnings
```

Run the independent native check after building the analyzer:

```powershell
$env:SAMPLE_CLUSTERS_TEST_ANALYZER = (Resolve-Path sample-clusters/native/target/analyzer/sample-clusters-analyzer.exe)
cargo test --locked --manifest-path sample-clusters/indexer/Cargo.toml -- --include-ignored
```

Use [compare_standalone.py](../tools/compare_standalone.py) to compare saved
reference JSONL against a standalone high-level SQLite database. Raw snapshots
and audio paths stay under the local scratch directory; no audio upload is used.
