# Sample Clusters

Prerelease dev.48 for Windows x64 and Apple Silicon. Built against Bitwig Studio
6.1.7 on Windows and tested on macOS with Bitwig Studio 6.1.10. Requires Patchbay
0.36.0-dev.17 with **Framework: Browser** 0.4.0-dev.1 and **Framework: Settings**.

[Download the mod ZIP](https://github.com/polarity/bitwig-mods/releases/download/sample-clusters-v0.1.0-dev.48/sample-clusters-0.1.0-dev.48.zip)
or add `polarity/bitwig-mods` under **Sources → Mods** in Patchbay Launcher,
refresh **Mods**, and install **Browser: Sample Clusters**. For manual import,
keep the ZIP intact and use **Mods → Add Mod…** in Patchbay.

The same ZIP includes both [native builds](native/README.md#apple-silicon-build).
The 20 bundled examples include analysis data so the map works on first launch.
Select **Settings → Mods → Browser → Browser view → Sample Clusters**.
Choose **Standard** to switch back. The first analysis can take a while for large libraries.
Updating from earlier tester builds can require fresh analysis because the
bundled analyzer bytes changed. Manual corrections are retained.

Sample Clusters indexes selected folders and shows the samples in Bitwig's
right-hand Browser panel. Click a point to preview it through Bitwig's cue
player, or enable **Scrubbing** to preview points under the pointer. Drag a
point into the project with the left button. **Map**, **List** and **Pack Generator**
share the player. The arrow beside the view tabs opens the same live browser in
a resizable native window; its return arrow or Close returns it to the dock.

## Browser and Pack Generator

The implementation follows [the editable FigCraft specification](design/sample-clusters-gui.figcraft).
The wide layout uses a filter sidebar; the compact layout opens filters in a
responsive one-to-four-column overlay. Search, filters, selected sample, similarity reference and map viewport
survive switching Map / List. Expanded and docked packs use the same slot objects,
recipe, Keep state and player; expanding does not generate another pack.

**List** shows original samples in a scrollable table. Click a row to audition,
Ctrl+click to make it the similarity reference, or drag it into Bitwig. Click a
header to sort ascending and again to reverse. Numeric fields sort numerically;
missing values stay last in both directions. Similarity starts descending and
Exit similar restores the browse sort. The reference stays above the table while
the selected result and player change independently.

**Columns…** supports searching, optional columns, Apply, Restore defaults and
cancel through Close, Escape or an outside click. Filename stays visible. Drag
headers to reorder and their right edges to resize. Column visibility, order,
widths, sort and favorites are saved in the mod's settings. Horizontal arrows
expose columns that do not fit the dock. Analysis values come from the cached
analyzer payload; unavailable fields, including tags and date added, show **—**.
Library and Folder identify indexed roots and original file locations.

The fixed player follows the auditioned file. Play / pause, Stop, loop, seek and
cue gain use Bitwig's cue player. Waveforms are decoded asynchronously for formats
supported by Java Sound; otherwise the measured analyzer peak envelope is used.
If neither source is available, the player explicitly reports that limitation.
Manual metadata correction remains accessible through **Correct sample…**.

**Pack Generator** starts with eight drum slots (C1–G1) and six instrument / FX
slots. Open **Recipe…** to adjust role counts, source folder, sample type, tonal
root, format and duplicate policy. Changes stay pending until Generate; Cancel,
Close, Escape or an outside click discards them. The tonal root applies to tonal
instrument roles. Eligibility uses audio predictions and explicit corrections.
Names never supply musical labels.
The current analyzer has one Hat category, shared by the open and closed hat
slots; their role labels do not imply an additional open/closed classifier.

- **Generate pack** draws fresh eligible original files.
- **Similar pack** ranks replacements against each current slot, retaining roles
  and constraints. A slot without compatible analysis reports the reason.
- **Randomize** draws without similarity ranking and retains the same recipe.
- **Keep** protects a slot in all three modes. Duplicate files are avoided when
  the eligible pool permits it. Missing candidates leave an explicit unfilled slot.
- Click a pad or row to audition. Keep and Create are separate targets. Drag the
  filename, pad or row to use the original file.
- **Create Drum Machine** creates a new instrument track and one Sampler on each
  displayed drum pad. All requested drum slots must be filled. Each instrument
  row's **+ Sampler** creates a new track with that original file. These actions
  use one native Undo transaction and cancel partial changes on failure. Existing
  tracks and devices are retained. Generating again never updates created tracks.

The central pack area scrolls at shorter heights and uses fewer drum columns at
narrower widths. Row surfaces retain the specified 24 px surface inside a 32 px
hit target. The separate FigCraft page **Device sample swap · Later** remains a
future concept outside this initial browser / Pack Generator implementation.

See [implementation and acceptance](docs/gui-implementation.md) for specification
anchors, checks and host-validation scope.

## Index sample folders

1. Import the tester ZIP through **Mods → Add Mod…** in Patchbay. Enable the
   mod and its frameworks, then click **Load**.
2. In Bitwig, choose **Settings → Mods → Browser → Browser view → Sample
   Clusters**. To return to Bitwig's browser, choose **Standard** there.
3. Choose **Folders… → Add Folders…**, select your sample folders and click
   **Scan Folders**. The scan includes subfolders and reads WAV, AIFF and FLAC.
   The overview shows a sparse selection of the full index. Every visible point
   can be auditioned and dragged into the project. Scroll to zoom around the
   pointer and reveal more samples. Right-drag anywhere on the map to pan.
   **Fit** restores the overview. With no folders selected, the map uses the 20 bundled demo sounds.
   Their measured audio features are included, so the map works before the first scan.
   Nearby dots can overlap at overview scale. Zoom in to separate them.
4. Use **Rescan** after adding, changing or removing files on disk.
   An unchanged analyzed file keeps its metadata when its size and timestamp match.
   An unavailable folder keeps its previous results and shows a warning.
   Decode failures are counted separately from usable samples.
5. To stop indexing a folder, select it in **Folders…**, click **Remove** and
   apply with **Scan Folders**. This changes the index. Sample files stay on disk.

The index runs in a separate Rust process. The previous map remains available
while a scan is running. During folder discovery, the status shows how many
audio files it has found. During processing, the status shows completed and
total files, a progress bar and an estimated time remaining based on the
observed processing rate and remaining work. File size and cached entries
affect the estimate. The status shows **Saving index…** during the commit.
The two subsequent phases are named separately: **1/2 Audio analysis** and
**2/2 Loop analysis (all categories)**. Each phase shows how many saved results it reuses.
The remaining-time estimate applies only to the named phase; phase 1 explicitly
states that loop analysis follows. A fully cached phase reports **complete**
instead of appearing to start a new scan. Phase 2's additional runtime cannot
be estimated reliably until phase 1 has identified its eligible loops.
Dev.46 uses one shared loop pass for every category supported by the bundled
model. It retains all 29 excerpt scores, including None, and excerpt descriptors.
Later decision-rule updates reuse these scores without decoding or model runs.
This does not guarantee recognition of every instrument; uncertain results stay
Other. Existing positive drum decisions are reused. Older Other loop decisions
need a one-time extraction upgrade because previous versions discarded the
individual category scores. Completed full-file analysis remains cached.

SQLite stores the folder list, file paths, timestamps, sizes, frame counts,
channel counts, sample rates and acoustic descriptors in `library.sqlite`
under Sample Clusters' Patchbay data folder. The acoustic scan commits separately;
native analysis saves each validated batch. The indexer skips symlinks and verified
AppleDouble metadata sidecars inside selected folders.
The bundled analyzer also reads MP3, OGG, M4A and WMA through its own or
Windows system codecs. It can recover audio the built-in decoder cannot read.

The analyzer uses half of the computer's logical processors (2 to 8 workers),
leaving headroom for Bitwig's audio engine. A batch holds about 16 files per
worker (64 to 256). Its time limit grows with the number of files and their
total audio length, up to 15 minutes, so long loops and stems are no longer cut
off by a fixed limit. If a batch times out or crashes, completed results are saved
and unfinished files are retried individually with a limit based on their own
length. A file that still fails keeps its identity and any usable acoustic data,
but receives no invented native prediction. The status reports how many files
have unavailable native analysis, and details are retained in the cache and mod
log. These failures are cached for the same file/model revision instead of
stalling every rescan. Files that failed under the earlier fixed 15-second limit
are analyzed once more. The transient pass uses the same worker count and
length-based limit and retains incomplete-analysis reasons.

**Correct sample…** saves the correction and applies it to the loaded map. It no
longer re-reads the whole index.

Completed batches survive closing Bitwig. An interrupted unfinished batch may
need repeating; the remainder resumes on the next opening. Dev.43 retains the
public dev.42 analyzer/model bytes, so it does not invalidate completed results.

### Pause and resume

The scan control changes from **Rescan** to **Pause** while analysis is running.
**Pausing…** remains visible until completed results are saved and the worker
stops. The control then becomes **Resume**. A deliberate pause stays paused
across browser reopenings and Bitwig restarts.

After a Bitwig shutdown or crash, an interrupted run resumes automatically the
next time Sample Clusters opens. Saved file results determine what remains;
no offset into a possibly changed filename list is used. Unchanged audio/model
revisions retain their results and explicit corrections. An unfinished batch
may repeat, but completed batches are not analyzed again. Stage counters show
the remaining work for the resumed stage.

Folder discovery may repeat after interruption. Acoustic decoding now commits
in chunks of up to 64 files, and native/transient results keep their existing
batch checkpoints. Completed acoustic data is reused on the resumed scan.
Before resuming a native stage, known file revisions are checked; a mismatch
returns to folder scanning without discarding valid unchanged analysis.
Use Rescan to discover files added since the last inventory.

On Windows, workers monitor the owning Bitwig process and stop their analyzer
when it exits, including after a crash. A shutdown hook requests interruption
and provides a bounded cleanup fallback. A per-library OS lock prevents two
new workers from scanning the same database simultaneously. No analyzer/model
revision changes are involved in this feature.

Pause, resume and host-exit recovery are checked with disposable processes and
test databases. These checks do not start Bitwig or touch the installed library.
Native browser acceptance remains a separate check after importing the tester.

## Find samples by sound

Dev.20 includes an independent C++ analyzer built from AFEC, the public Sononym
1.0 ancestor, with corrected FFT normalization. **Sononym is not required at
runtime.** The package contains its analyzer, model files and OpenMP runtime.
The normal source build uses public AFEC weights; the local comparison build uses
explicitly supplied current Sononym weights copied into the package. Those model
sets produce different classifications. See the [standalone engine contract](docs/sononym-engine.md)
for provenance, measured agreement and remaining codec differences.

Dev.42 ships the public AFEC models and supersedes the private dev.40/41 tester
packages. The build verifies public model bytes against the pinned upstream
commit. Switching from the private models invalidates their audio and transient
analysis caches, so one full analysis is required. Manual corrections are retained.
The drum-loop pass and cached Bass inference remain enabled with the public models.

**Automatic classification must use audio only.** Filenames and folders supply
no category, Loop/One-shot or note/key hints and no training labels. They remain
available for file identity, display and explicit text search. Manual corrections
remain independent user choices.

The first opening starts analysis automatically if the index lacks the required
standalone results. Your previous map stays available during the scan. **Rescan**
reuses unchanged audio and retries files whose content or engine/model revision
changed. If the bundled analyzer is unavailable, cached predictions remain usable; unclassified
sounds remain Other. There is no filename-based fallback.

Dev.22 identifies the analyzer and both model files by SHA-256 content, rather
than their installation paths or extraction timestamps. Reinstalling identical
analysis files, or updating only the map UI, keeps the existing analysis valid.
See [cache compatibility](docs/sononym-engine.md#cache-compatibility) for the
older timestamp-based cache format.

Choose a map view above the dots. Colors always show the predicted category;
changing the view does not change classification or rerun audio analysis.

| View | Position |
| --- | --- |
| **Character** (default) | X: dark to bright. Y: low to high noisiness. |
| **Length** | X: dark to bright. Y: short to long. Duration is logarithmic from 10 ms to 1000 seconds. |
| **Sound cloud** | A direct PCA projection of standardized acoustic descriptors. Nearby points have similar projected features; neither axis has fixed musical units. Two dimensions cannot preserve every acoustic distance. |

In either axis view, click **X** or **Y** to cycle between Brightness, Length,
Noisiness and Harmonicity. Higher Y values appear above. Grid labels describe
the measured descriptor scale; percentages are normalized analyzer scores,
not percentages of spectral energy. Values outside the duration range are
saturated by the existing analysis format. Missing descriptors use the
bottom/right rail marked **?**. Filters keep the coordinates and fixed scales.
**Find similar** retains these measured coordinates in axis views; in Sound
cloud it displays a local ranking around the reference. Changing views resets
zoom and exits that local ranking. The selected view and axes are remembered.

The native cloud uses five spectral features, brightness, harmonicity,
noisiness and log duration. It excludes category probabilities, filenames and
folder names. PCA places every sample directly rather than interpolating among
category landmarks, which previously produced artificial spokes. The basis is
fitted to the complete available library before filtering and may change when
the library changes. Legacy-only libraries use their older acoustic vectors;
when both formats exist, provisional legacy samples use Brightness / Length
coordinates until native results become available. They supply no invented
Noisiness or Harmonicity scores.

Zooming reveals more individual samples. The overview samples densely populated
regions more heavily while keeping smaller groups discoverable. Identical
descriptors can overlap; the map does not add filename-derived coordinate jitter.

- Open **Filters** to select **Loop**, **One-shot** or
  **Uncertain**, plus a **Category**, **Note / tonic**, and **Mode**.
  The choices combine with each other, the length range, search and **Similar**.
  The **Drums** category includes kicks, snares, claps, hats, cymbals and percussion.
- To find lead sounds on D, choose **Leads** and **D**. To find D Phrygian
  loops, choose **Loop**, **D**, and **Phrygian**. A note or tonic matches
  across octaves. Adding a mode requires an audio-detected or manually corrected key.
- Close **Filters** to return to the compact map. The button shows the number of
  active choices. **Reset** clears all button filters and keeps the query
  and similarity reference. **Clear all** resets the entire search. Changing the
  query or filters keeps the map position and zoom. Use **Fit** to see all
  matches if none are in the current view.
- Enter a category such as `Snares`, `Kicks`, `Hats`, `Claps` or `Bass` in
  **Search** to filter by the predicted category. Enter any other text to
  search filenames. Use `name:snare` to search for the literal filename text.
- Enter `Loops` or `One-shots` to filter by sample type. Put the type first
  to combine it with a category or name, for example `One-shots Snares` or
  `Loops name:break`. Enter `Uncertain` to find analyzed files whose type
  could not be determined. Hover a point to see its type beside its filename.
- Click a dot to preview it. **Scrubbing** is off by default. When enabled,
  moving near a dot previews it, and changing dots stops the previous sound.
  Hold **Shift** to scrub temporarily. Releasing Shift leaves the current
  preview playing. **Stop** ends the preview.
- **Ctrl+click** a dot to find sounds like it. A regular click pins that dot
  for the **Find similar** button below the map. Hovering continues to preview
  sounds while the pinned reference stays fixed. The ring marks the reference
  at its original screen position. The map places up to 96 sound matches
  around it inside the current view, with stronger matches generally closer.
  **Exit similar**
  returns to the previous map position and zoom, keeping search and filters.
  Keep or enter a type or category filter to narrow the results. Without
  an explicit type filter, matching types get a ranking boost.
- To fix metadata, click the dot and open **Correct sample**. Set its type,
  category, note or tonic, and mode independently. For example, choose **Loop**
  and **Drums**, then **Save corrections**. The corrections apply to search and
  filters and survive restarts and rescans. To use the detected value again,
  select **Auto** for that field. Explicit corrections take precedence for that
  file. They never train from its filename or replace other automatic predictions.
- Recent selections leave a connected trail, with subtle lines and fading rings.
  The five most recent distinct samples stay in the history row, newest on the
  left; right arrows and progressively faded buttons indicate older selections.
  Narrow docks show numbered history buttons with filenames in their tooltips.
  Point information appears after 1.5 seconds of stationary hover and disappears
  when the pointer moves. It includes the sample type and omits unavailable fields.
  Axis descriptions and X ticks sit in separate bands outside the plot.
  Click a history entry to return to its point and
  preview it again. If the current search hides that sample, the map clears
  the search when returning to it.

The bundled analyzer supplies primary Loop/One-shot and category predictions, including all
28 category subtypes. Primary categories drive filters and dot colors. Full
secondary predictions and analysis descriptors are retained in the local cache.
Dev.40 adds a conservative audio-only second pass for loops whose primary
category is Other. It analyzes up to eight transient excerpts from the first
12 seconds and assigns Drums only when their predictions agree strongly.
Tonal and ambiguous results stay Other; existing categories and manual
corrections retain precedence. This is a broad Drums label, not a kick/snare
classification of the whole loop. The first opening backfills these results;
the original full-file analysis is reused and completed batches are cached.
Dev.41 also exposes strong cached Bass predictions for Other loops when low
pitch register, pitch periodicity and harmonicity support the model. This uses
existing descriptors immediately and retains the dev.40 transient cache; it
does not start another audio-analysis pass on an unchanged, completed library.
This cache-only behavior assumes the analyzer/model bytes stay identical;
the dev.42 switch to public models requires fresh analysis as described above.
See [loop category inference](docs/sononym-engine.md#loop-category-inference)
for the decision rules, codec limits and validation scope.
A stable note can come from the audio estimate. No complete key or mode is
inferred from a filename. Existing acoustic analysis and explicit corrections can
supply additional tonal metadata where available.

## Analysis documentation

- [Standalone engine contract](docs/sononym-engine.md): current implementation,
  setup, cache behavior, name invariance and validation.
- [Historical dev.18 comparison](docs/sononym-comparison.md): the measured problems
  in the superseded classifier and the initial WAV compatibility fix.

## Build and scope

When changing the demo WAVs or the analyzer, regenerate the bundled measurements
from the repository root with `python3 sample-clusters/tools/analyze_demo.py /path/to/sample-clusters-indexer`.
Use the public analyzer and its adjacent models. The script runs against an isolated
database and keeps relative filenames and audio descriptors in `package/demo/analysis.tsv`.
Run `tools/test_sample_clusters.py` with `--jdk-bin` and `--package` to check the
demo positions both in the source tree and in the finished ZIP.

Use the [local release builder](../docs/releasing.md#local-build) with
`--mod sample-clusters`, stock Windows Bitwig 6.1.7 and the framework versions
above. The builder needs Cargo and the Windows x64 MSVC target. It builds the
Rust indexer with its locked dependencies, builds the native analyzer, and includes
executables, models, source snapshot and dependency notices. Native prerequisites
and the explicit local model option are documented in [native build instructions](native/README.md).
`--sample-clusters-models <directory>` selects local model inputs for a private
comparison package; omitting it selects public AFEC weights. No installed Sononym
program is discovered by the runtime.

## Validation

The standalone backend matched Sononym's full type/category lists for all 174
initial reference files. On 1,000 additional files, all type lists and 999 category
lists matched. These results use the explicitly supplied current models, not the
older public weights. They measure agreement, not human judgment of correctness.
See the [engine validation scope](docs/sononym-engine.md#validation) for the MP3
outlier, integration checks and the distinction between public and local models.
Browser and Pack Generator acceptance uses the normal Patchbay profile and the
existing analyzed library. See [GUI implementation checks](docs/gui-implementation.md#host-acceptance)
for the tested interactions and native window regression checks.

The dev.2 indexer tests cover initial and repeated scans, changed files, a
truncated WAV, overlapping roots, unavailable folders, failed configuration,
paging and snapshot reads during an uncommitted write. The codec smoke test
indexed WAV, AIFF and FLAC and reused all three entries on rescan. The tester
ZIP passed Patchbay import, checksums and offline preparation on Windows
Bitwig 6.1.7.

Robert confirmed working preview audio and drag-and-drop in dev.1. Dev.2 uses
the same cue and drag paths for the original indexed files.
