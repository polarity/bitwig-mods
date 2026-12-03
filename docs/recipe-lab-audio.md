# Recipe Lab offline audio processing

Status: Reverse Reverb dev.17 implements the completed-WAV tail worker and
float32 trim/fade/reverse path described below. Defaults are now packaged in
`recipe-lab/package/recipes/reverse-reverb.json`; they remain adjustable recipe
settings rather than acoustic constants. See [implementation limits](../recipe-lab/README.md#reverse-reverb)
and [native validation](recipe-lab-validation.md). Drum Recut dev.19 adds bounded
grid reorder/repeat/rest/reverse processing of a completed WAV, exact output
frame counts and per-slice fades; see [its implementation contract](../recipe-lab/README.md#drum-recut).
Random FX Cuts generates a deterministic offline JSON schedule, then applies
native devices/automation. Its printed WAVs use the shared format/duration check;
it does not run tail analysis or append tails. See
[its implementation contract](../recipe-lab/README.md#random-fx-cuts).
Other offline tool families
and the richer prototype controls remain proposals.

Purpose: Analyze and optionally transform recipe bounces before committing them
to the Bitwig project. [Recipe Lab](recipe-lab.md) owns the application concept,
output modes, source-preservation rules and executor architecture.

## Contents

- [Tail analysis contract](#tail-analysis-contract)
- [Proposed measurement defaults](#proposed-measurement-defaults)
- [Offline operation families](#offline-operation-families)
- [Candidate tools](#candidate-tools)
- [Executor integration](#executor-integration)
- [Prototype presentation](#prototype-presentation)
- [Later validation](#later-validation)

## Tail analysis contract

Confirmed direction: analyze the completed bounced WAV with RMS, sample peak,
a hold time and a maximum tail length. Account for late reflections, rather than
cutting at the first detected quiet interval. Detect practical quietness, not a
mathematical proof that a reverb has reached exact zero.

| ID | Required behavior |
| --- | --- |
| WA-01 | Render the isolated forward wet source through the selected source duration plus a bounded tail budget. Source events after the selection are silenced only in the working area. Wait for the render to finish and the file to become readable before analysis. V1 analyzes a completed file; dynamic stopping of a running Bitwig render is not assumed. |
| WA-02 | Validate the WAV and decode finite PCM samples. Measure RMS and absolute sample peak per channel over short windows. Keep stereo/multichannel measurements separate; do not sum channels before testing quietness. Silence maps to negative infinity dBFS without a numerical error. |
| WA-03 | Start tail-end evaluation after the known end of source input in file/sample coordinates. A window is active if any channel exceeds its RMS OR peak threshold. Both tests must be quiet on all channels for a window to count as quiet. Thresholds, window and hop sizes are explicit parameters. |
| WA-04 | Scan the entire remaining rendered horizon, even after a quiet interval meets the hold time. Every later active window invalidates an earlier candidate end. Base the final cutoff on the last active window, followed by at least the required terminal quiet duration. An echo after a long gap must remain in the result. |
| WA-05 | Retain a short safety margin beyond the final active window and apply the declared edge fade to a derived output. Do not remove internal quiet gaps, gate the tail, or alter the original bounce during detection. Reverse only after the retained forward render has been prepared. |
| WA-06 | If the available horizon ends without enough terminal quiet, return a tail-limit/unresolved result and retain the working WAV. Do not label it fully decayed or commit a silently truncated result. A larger budget or an explicit user choice can resolve it. No finite horizon can exclude reflections beyond its end. |
| WA-07 | Report the analyzed horizon, last active frame, quiet duration, proposed kept interval, per-channel RMS/peak summaries and completion status. All-silent output is a distinct result for the recipe to handle; it must not masquerade as a useful reverse-reverb print. |

The maximum tail budget is measured **after source input ends**, not from the
beginning of a long selected phrase. Store the source-end offset supplied by the
render plan; account for native render offsets/latency when converting project
beats to file frames. Do not infer this position from a filename or file length.

This detects activity within the rendered horizon. Freeze, feedback, sustained
noise or a very long sparse echo can prevent a resolved result. Near-threshold
material requires listening; a passing detector does not establish musical
quality. Measure before any optional gain normalization, which changes the level
relative to the thresholds.

## Proposed measurement defaults

These are the initial packaged settings, not established acoustic constants.

| Parameter | Proposed initial value |
| --- | --- |
| RMS window | 40 ms |
| Hop | 10 ms; include the final partial window |
| RMS quiet threshold | -60 dBFS |
| Sample-peak quiet threshold | -50 dBFS, independently adjustable |
| Minimum terminal quiet / hold | 500 ms after the final active window |
| Retained safety margin | 100 ms beyond the final active window |
| Edge fade | 5 ms, bounded by the retained audio length |
| Maximum tail budget | 30 s after the source-input end |

Different RMS and peak thresholds allow for crest factor while detecting short
reflections that a windowed RMS average could hide. Peak here means sample peak;
true-peak analysis, if requested for output validation, is a separate measurement.
Check quiet duration in sample frames, not by blindly counting overlapping
windows. Clamp all trim/fade intervals to the available file range.

The hold duration is evidence that the file's final suffix is quiet, not a rule
to insert 500 ms of silence into every result. The kept safety margin is separate.
If the file ends too soon to validate the suffix, report the limit instead of
inventing a completed decay. Future recipe presets may specify other thresholds
and budgets through the same analysis contract.

## Offline operation families

These names describe proposed typed operations, not implemented tools or APIs.

| Family | Useful checks or edits |
| --- | --- |
| `audio.inspect` | Readability, codec/sample format, sample rate, channels, frame count, expected duration and finite samples |
| `audio.measure` | Per-channel peak/RMS, unexpected silence, DC offset, near-full-scale/flat-top indicators; optional loudness/true peak |
| `audio.tail.analyze` | WA-01 through WA-07; return a report and suggested kept range without editing audio |
| `audio.trim`, `audio.fade`, `audio.reverse` | Prepare a reverse-reverb lead-in or apply recipe-declared boundaries and edge fades |
| `audio.slice`, `audio.reorder` | Grid-based drum recuts with explicit slice order, repetitions, rests and optional reverse |
| `audio.gain` | Explicit gain adjustment or normalization when requested by the recipe; no automatic tonal/loudness change as a hidden repair |
| `audio.convert` | Required format/channel/sample-rate conversion, with explicit policy and preserved timeline mapping |
| `audio.compare` | Duration/alignment checks, difference/null and correlation checks for suitable deterministic references |

A sample peak near full scale is a diagnostic, not proof of clipping. Lossy
effects, random/time-varying processing, resampling and intentional changes can
make a null test inappropriate. Reports must state the comparison's scope.
Preserve sample rate, channels and float precision unless a recipe explicitly
requires conversion. Avoid cumulative dithering or silent downmixing.

## Candidate tools

Primary documentation checked on 2026-12-02. These are candidates, not installed
or selected dependencies for Recipe Lab.

| Tool | Proposed role | Boundary |
| --- | --- | --- |
| ffprobe | Structured stream/container metadata for format and duration checks | Validate decoded frame counts separately where exact editing boundaries matter |
| FFmpeg | Channel statistics and common file transforms such as reverse, trim and fades | The executor must configure the measurement windows and enforce the complete tail contract |
| SoundFile / libsndfile with NumPy | Blockwise WAV I/O plus custom per-channel calculations and sample-accurate editing | Suitable for a prototype or optional worker; runtime/package choice remains open |
| Small local analysis worker | Implement the exact RMS/peak/hold/late-reflection rule behind a stable operation | Could use Java or another packaged runtime; language is not decided by this concept |

[ffprobe](https://ffmpeg.org/ffprobe.html) supports machine-readable output.
[FFmpeg filters](https://ffmpeg.org/ffmpeg-filters.html) include `astats`,
`silencedetect`, `atrim`, `afade` and `areverse`; reverse buffers the clip, so
bounded inputs matter. `silencedetect` alone does not define our RMS/peak or
last-reflection policy. [SoundFile](https://python-soundfile.readthedocs.io/en/0.13.1/)
provides audio I/O including blockwise access and represents samples as arrays.

Prefer one small, testable analysis backend and a limited transformation toolset
initially. Reuse suitable existing native Bitwig operations when they already
meet the contract. Do not make every workstation install a collection of tools
merely to run the initial recipes; dependency packaging is a later decision.

## Executor integration

The agreed three-layer architecture remains. Native document operations stay
inside Bitwig; optional offline file operations run through typed adapters under
the same recipe executor. A helper process is a worker, not a second workflow
engine. Recipes declare operations and parameters, not arbitrary shell commands.

The processing path is:

```text
Native bounce -> completed working WAV -> inspect/measure
             -> optional declared transforms -> verify derived WAV
             -> final Bitwig placement/replacement -> owned cleanup
```

Heavy file work runs outside Bitwig's UI thread. A job carries run identity,
input identity/hash, operation version, parameters and a distinct output path.
Keep the original bounce until the derived output is verified. Reports include
frame counts and any offset/duration mapping required for final placement.

Workers return completion, output/report references and structured failures.
Missing tools, timeouts, cancellation or invalid output prevent final source
replacement/muting. Re-read state before a retry. Preserve recovery references;
apply Recipe Lab's existing source-preservation and cleanup rules. Helpers may
inspect or transform temporary WAVs, but never directly edit the Bitwig project.

## Prototype presentation

The [native FigCraft prototype](design/recipe-lab.figcraft) presents WAV Check,
Tail Analysis, Maximum Tail Reached, Prepare Output, Verified Output and Invalid
WAV states with a detailed report. Normal successful runs continue automatically;
the unresolved/invalid states stop without replacement or muting. Viewing the
verified output's report pauses placement until the report closes. Retain the
working WAV on return or interruption.

The tail-limit fixture offers an explicit 30 s to 60 s re-render and re-analysis
of the same frozen source. Increasing the budget does not reinterpret an already
short WAV as a longer observation. Timers, waveforms and numeric results are
illustrative. [Design review evidence](recipe-lab.md#offline-wav-prototype) owns
frame IDs, exports and actual prototype validation; this document owns WA rules.

## Later validation

Use controlled WAV fixtures: smooth decay, an isolated late reflection after a
gap longer than the hold time, a short high peak with low window RMS, activity
only in one channel, opposite-phase stereo, silence, non-finite float samples,
noise floor and an active tail at the budget end. Cover source/render offsets,
long selections, a partial final window and differing sample rates.

Check that no late activity inside the horizon is discarded, measurements do
not cancel channels, sample boundaries/fades are correct, the input file stays
intact and limit/unresolved states block automatic commit. Inspect the prepared
reverse-reverb result by listening as well as by data checks. The packaged ReverseAudioTest covers late reflections, channel separation,
short peaks, silence, non-finite data, a partial final window, mono, exact reverse
frames/channel order, input identity, edge fades and unresolved-output refusal.
Additional device-specific listening and sample-rate coverage remain future work.
