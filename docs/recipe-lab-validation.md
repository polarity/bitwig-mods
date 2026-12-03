# Recipe Lab live validation

Status: Targeted development checks passed on 2026-12-03. This is not full release
acceptance. [Recipe Lab README](../recipe-lab/README.md) defines implemented scope;
[the concept](recipe-lab.md) defines the wider planned product.

Latest addition: [Random FX Cuts dev.21](#random-fx-cuts-dev21--2026-12-03).

## Initial Live-only environment and installation

Windows Bitwig Studio 6.1.7, JDK 25 build toolchain, Patchbay 0.36.0-dev.17.
Recipe Lab **0.1.0-dev.4** was imported and enabled through the existing Patchbay
window, alongside the normal 50-mod selection. No separate Bitwig profile or
second instance was used. Bitwig processes exited before the update restart.
Only the disposable Recipe Lab Acceptance project was edited.

The dev.4 ZIP passed its 21 packaged recipe/planning checks, import, checksum,
availability and offline preparation. SHA-256:
`11eb6d75bde2ea09831b75e59a4e8e4ccac343f22e1eb6cda6d6350b1a31a4a7`.

## Sidebar and selection

| Check | Observed result |
| --- | --- |
| Native hosting | Show Recipe Lab works through Commander; only a native side-panel tab is added. |
| Recipe inspection | View steps / JSON opens the installed recipe text; Back returns to the library with the source context retained. |
| Width | Narrow default width clips long labels with ellipses; dragging the native divider to about 540 physical pixels makes all mode labels readable at the tested UI scale. |
| Clip selection | A note clip at beats 4–8 supplies that exact source interval. Clicking Go in the sidebar retains the source. |
| Explicit Time-tool selection | Beats 5–7 within a longer audio clip produce a `TIME RANGE` context on the correct track; Go processes 5–7, not the clip's complete bounds. |
| Multi-track range | A range across both note and audio tracks disables Go and displays `Select one source track.` |
| Disjoint clips | Two note clips at 4–8 and 12–16 disable Go and display `Select one contiguous range.` |
| Project reopen | The side tab remains available; selection is cleared rather than retaining source objects from the old document. |

Dev.3 exposed a Time-tool bug: the clip selection's effective handler can be
null when the actual focused selection is the separate native lane/time model.
Dev.4 reads both native selection types. The successful Time-tool run above
is the live regression check, not merely an offline signature check.

## Sweep, history and persistence

- Note-clip run: Filter+ / SVF / Band-pass, 65 cutoff points over beats 4–8,
  and Boolean On/Off points `(0, off), (4, on), (8, off)`.
- Audio Time-tool run in dev.4: 65 cutoff points over beats 5–7, with On/Off
  points `(0, off), (5, on), (7, off)`. Cutoff starts at 30 Hz; the endpoint's
  normalized value corresponds to 2000 Hz in the SVF's logarithmic domain.
- Three guarded Undo steps remove automation, undo the native module conversion,
  then remove the owned Filter+. The source clip remains. Three Redo steps
  restore the device and both automation lanes. This passed for both runs.
- Changing project tempo from 110 to 137 BPM leaves the audio run's cutoff
  endpoints at beats 5 and 7. Tempo was restored to 110 BPM.
- Saving and reloading preserves Filter+, both automation lanes and their point
  counts. The original audio clip remains unmuted at beat zero with its original
  length of approximately 14.666667 beats.

History labels are `Recipe Lab: Insert Sweep`, native `Convert Module`, then
`Recipe Lab: Automate Sweep`. One-step Undo is **not** implemented.

## Rendered audio comparison

A deterministic stereo PCM test WAV contains tones at 80, 250, 1000 and 4000 Hz.
It was rendered as an audio-track stem before and after the Time-tool Sweep,
using the same project at 110 BPM, range 0–16 beats, 48 kHz, float32.
Both files contain 418,753 frames. The selection is beats 5–7.

| Measurement | Result |
| --- | --- |
| Maximum absolute sample difference inside selection | 0.318305 |
| Selection RMS, dry / processed | 0.117894 / 0.081290 |
| Maximum difference before selection, excluding a 10 ms boundary guard | **0.0** |
| Maximum difference after selection, excluding a 10 ms boundary guard | **0.0** |
| Difference above 1e-6 near the boundaries | Begins about 1.25 ms before start; ends about 4.71 ms after end |

The outside regions are bit-identical with that boundary guard. Bitwig's native
device switching smooths the boundary transition; do not describe the result
as a sample-exact hard switch at the two automation beats. This was an offline
sample comparison of Bitwig renders, not a listening assessment.

Local evidence is under `F:/Temp/recipe-lab-live-2026-12-03/`: the native test
project in `Recipe Lab Acceptance/`, source WAV, dry and processed stems, and
`audio-comparison.json`. These generated files are not repository assets.

## Initial Live-only remaining acceptance (historical)

Not established by the initial dev.4 checks (printed-mode results follow below):
In Place/New Track and their signal paths,
tail processing, other recipes, consolidated asynchronous Undo, automatic
failed-job cleanup, cancellation/timeout fault injection, reversed range drags,
Launcher and multiple-window ownership, short-window scrolling, additional
display scales, and full musical listening acceptance. The initial adapter
still inserts at the root-chain end. The UI uses Bitwig's host font and has
not undergone a complete FigCraft visual-fidelity review.


## Sweep printed modes — 2026-12-03

Scope: normal Windows Bitwig 6.1.7 profile, Patchbay 0.36.0-dev.17. Initial
printed-mode runtime checks used dev.5. Final package checks and follow-up
runtime results are recorded below. This does not establish support for all
instrument, routing or sidechain configurations.

Fixture: `F:/Temp/recipe-lab-live-2026-12-03/Sweep Print Acceptance/` with
Polymer + a retained -12 dB Tool, notes at beats 0–12, and two deterministic
80/250/1000/4000 Hz audio tracks, each with a retained -12 dB Tool. Printed
range 4–8 beats at 110 BPM; native float32/48 kHz WAVs.

| Check | Observed result |
| --- | --- |
| In Place / notes | Instrument track becomes hybrid; notes 0–4, audio 4–8, notes 8–12. Later note clip offset remains 8; later notes render audibly. |
| In Place / audio | Original fragments remain at 0–4 and 8–14.666667; verified audio replaces only 4–8. |
| Cleanup, both modes | Owned Filter+ and both cutoff/on-off lanes absent; pre-existing Tool retained at -12 dB. |
| New Track / audio | Empty-device audio track at 0 dB/center, output Master. Audio at 4–8. Only original fragment 4–8 muted; both neighboring fragments unmuted. |
| New Track / notes | A subsequent run on the hybrid track's 8–12 note clip creates a new audio track and mutes that note clip. |
| Undo / Redo | Last commit restores the unsplit/unmuted source and editable Sweep + two lanes; Redo restores printed placement and cleanup. Tested for both output modes. |
| Save / reopen | Hybrid type, clip boundaries, printed files, muted source fragments and zero owned automation lanes persist. All retained Tool gains read -12 dB after reload. |

### Signal-path measurement

The raw post-fader New Track WAV has **-12.00000034 dB** RMS relative to the raw
In Place custom-tap WAV; maximum error against a single -12 dB scaling is
**6.05e-7**. The retained Tool is therefore baked into New Track exactly once
and excluded from the In Place print.

After replay through the retained Tool, In Place and New Track output renders
match within **5.22e-7** maximum absolute sample difference in beats 4.1–7.9;
RMS ratio is **-0.00000032 dB**. The selected original New Track source fragment
renders a **0.0** peak. These checks detect a duplicated -12 dB stage or an
unmuted parallel source. They are numerical comparisons, not listening acceptance.

A four-beat native print contains 104,572 frames versus a theoretical 104,727.27
at 110 BPM. Native clips keep 4–8 beat placement. Do not promise sample-exact
render duration or nulling against an independently exported Live run. The
post-selection deterministic source fragment also differs from the unsplit
reference by about a sample after native splitting (same RMS within 0.000004 dB;
maximum sample difference 0.017672); the pre-selection fragment matches exactly.
Polymer's free-running oscillator also prevents exact comparison of independent
instrument renders. No claim of bit-identical outside audio is made for printed modes.

Local evidence: `print-dry`, `print-in-place`, `print-sweep-reference`,
`audio-print-dry`, `audio-in-place`, `audio-print-reference`, `audio-new-track`,
and `sweep-print-comparison.json`
under the fixture parent directory; original native print WAVs in
`C:/Users/polarity/AppData/Local/BML/mods/recipe-lab/renders/`.

### Printed-mode limits and remaining checks

In Place is conservatively limited to audio and Polymer first in the root chain
with empty nested slots; other instruments and overlapping automation clips
are refused. New Track refuses active or automated sends. Nested-group routing and native render cancellation were subsequently checked
below. Sidechain and multiple-window follow-up is recorded in
[the dedicated checks](#sidechains-and-multiple-windows--2026-12-03).
Tail analysis and other recipes remain unimplemented.
Timeout and failed-cleanup follow-up is recorded in [the fault-injection checks](#timeout-and-cleanup-fault-injection--2026-12-03).
Full asynchronous single-step Undo remains open. See the [README](../recipe-lab/README.md)
for recovery and sample collection requirements.


### Final dev.8 package and runtime follow-up

`dist/recipe-lab-0.1.0-dev.8.zip`, SHA256
`2f0e64f8cf4692588abfc0b14da81b65b9ed7ef0a979ba13d31277b163f1b236`.
Packaged checks: 22 recipe/planning assertions plus nine WAV cases (valid float
media, duration/NaN expectation, truncation, non-finite samples, wrong encoding,
wrong sample rate and RIFF length). ZIP CRC, import/checksums/availability and
isolated loader preparation passed. Installed through the normal Patchbay UI;
50-mod startup completed with a single normal Bitwig instance.

A Tool inserted into Polymer's nested FX slot caused In Place to reject before
any recipe edit: the existing Undo token was unchanged and no owned automation
was added. Undo removed this test-only nested Tool. In Place at beats 0–4 then
passed with Polymer first, produced an audio clip at exactly 0–4 and retained
only Polymer + the original Tool, with no owned automation lanes. This also
checks the beat-zero path and the final WAV container verification.

The final dev.8 New Track follow-up at beats 0–4 also passed: a new 0 dB/center
track with no devices, one audio clip at 0–4, selected source fragment muted,
later source retained and no owned automation left on the source. The disposable
acceptance project was saved after the checks. Initial signal-path measurements
above remain from dev.5; dev.8 follow-up verifies the final placement/cleanup and
preflight behavior, not a second complete numerical audio comparison.


## Recovery and nested routing — 2026-12-03

Fixture: `Recipe Lab Recovery and Routing/` in the same local evidence parent.
Normal dev.8 installation first, with dev.10 follow-up recorded below.

### Engine-off preflight

With the new project's engine not connected, New Track rejected before device
insertion. The source retained its sole original Tool, no automation was added
and the exact existing Undo step remained `Agent: Change Track Routing`.
The engine was then activated normally for the following checks.

### Two nested groups

Source Tool -12 dB -> Inner Tool -6 dB -> Outer Tool -6 dB -> Master. Explicit
parent routing was set and read back for each child. New Track at beats 0–4
created its destination inside Inner and routed its output to Inner, at 0 dB
and center. Original source 0–4 was muted, later source retained. Recipe Filter+
and automation were removed from the source; original Tool remained.

The Master mixdown relative to the raw post-fader print measured
**-11.999439 dB** RMS over beats 0.1–3.8, matching one pass through both -6 dB
group effects. The group effects were neither baked twice nor bypassed.
This is a numerical level check with native render/clip differences; not a
sample-exact null or a general sidechain/routing certification. Evidence:
`group-dry-mix/`, `group-sweep-mix/` and `group-routing-comparison.json`.

### Native cancellation

A Polymer note clip at beats 0–2048 was selected, New Track started, and Cancel
clicked in Bitwig's visible `Recipe Lab: Bounce Sweep` progress notification.
After native completion the source remained one unmuted note clip of 2048 beats,
no destination track existed for the cancelled run, both recipe automation
lanes were absent, and the owned Filter+ was disabled. The executor released
Go. A partial WAV of 47,969,214 bytes remained for inspection.

Dev.8 exposed a blank native cancellation error in the footer. The follow-up
uses the native progress Cancel callback (`Arq.iMb`) to distinguish cancellation
from failure, reports a clear Cancelled status after cleanup, and retains full
worker failure context rather than stripping the error's useful wrapper.
Preparation timeouts now execute on the document queue, so timeout completion
cannot race an automation edit already running on that queue. There is no
claim of injected 30-second timeout coverage.


### Follow-up package

`dist/recipe-lab-0.1.0-dev.10.zip`, SHA256
`eafdf8a9d0b503792cbb0e9220b9bc2149f98e2386567f8f19cdb02996b470e3`.
The packaged helper passed 22 planning, nine WAV and eight cancellation/status
regression checks, ZIP CRC/readme consistency and isolated loader preparation.
The status tests cover blank and control-character native details, wrapped
cancellation, cleanup failure, and preserving actionable worker error context.


### Installed dev.10 cancellation and retry

Installed through the normal Patchbay profile with one Bitwig instance. Native
Cancel during the 2048-beat Polymer print displayed
`Cancelled / originals kept; Filter+ disabled.` after completion; the log
recorded cancellation without a failure stack. The original clip stayed whole
and unmuted, no destination track was committed, and owned automation was
removed. Polymer and the existing Reverb remained enabled; the cancelled run's
Filter+ remained disabled for inspection/Undo.

A subsequent New Track run on beats 0–4 succeeded in the same project. Its new
track contains one audio clip at exactly 0–4; only source 0–4 is muted, with
source 4–2048 unmuted. No recipe automation remains. Device IDs and enabled
states match the pre-retry chain exactly, including the original Reverb and
the disabled devices retained from earlier cancellations. The disposable
project was saved after the successful retry.

## Timeout and cleanup fault injection — 2026-12-03

### Deterministic timeout checks

The packaged `RunRecoveryTest` exercises the production async boundary with a
manually drained timer and document queue. Both preparation and state-capture
timeouts wait for the document queue. A callback delivered after timeout cannot
edit; a timeout enqueued during a successful synchronous commit cannot change
that result. State timeout enters failure cleanup, and the recovered future
stays pending until cleanup finishes. Timer/document dispatch rejection and a
callback assertion complete exceptionally instead of stranding the executor.

### Deterministic cleanup-failure checks

Inject RuntimeException, AssertionError and LinkageError into cleanup of a
wrapped cancellation. The original cancellation, cleanup cause and explicit
Undo warning survive; the recovered future completes. Ordinary WAV errors keep
their path while displaying the cleanup warning first. A rejected cleanup
dispatch and a failing diagnostic logger also complete with diagnostics.
Successful runs never invoke failure cleanup. All 28 recovery assertions pass,
alongside 22 planning, nine WAV and eight status assertions: **67 total**.

The check exposed two dev.10 gaps: suppressed cleanup exceptions could be added
to an async wrapper hidden by status unwrapping, and an AssertionError or rejected
cleanup dispatch could leave the recovery future pending. `RunRecovery` now
attaches a typed cleanup diagnostic to the primary error and always completes
these failure paths. This tests scheduling/error propagation, not native model
rollback; native host evidence is recorded separately below.

### Packages and isolation

Normal package: `dist/recipe-lab-0.1.0-dev.11.zip`, SHA256
`bc0c4f78879a97a346c14b7349ff8d93c8c9b2c1c08d343c8b27c52a811a6952`.
All 67 packaged assertions and isolated loader preparation passed.

Host probe: `recipe-lab-0.1.0-dev.11-qa.1.zip`, SHA256
`c53c63872a4636b73f639306330d2eaa0a9e1c7fa352a8604acb198f3354b11b`.
Generated from a separate workspace by
[`stage_recipe_lab_fault_probe.py`](../tools/stage_recipe_lab_fault_probe.py).
It delays actual native callbacks by 32 seconds without changing the 30-second
timeouts, or throws after the first owned-lane deletion inside the native cleanup
transaction. The normal ZIP excludes `FaultInjection.class` and its switches.

### Native preparation timeout

Normal Patchbay profile, one Bitwig instance, disposable `Recipe Lab Fault
Injection` project copied from the recovery fixture. Audio source `Routing
Source / -12 dB`, Time-tool selection beats 4–8, In Place. The probe withheld
actual module-completion notification for 32 seconds. During the wait Go was
disabled, the inserted Filter+ disabled, and no automation existed. At 30 seconds
the footer reported preparation timeout and Go became available. After the
logged late callback at 32 seconds, both original clip snapshots still matched
exactly, no automation existed, and Filter+ remained disabled. Native Undo of
Convert Module then Insert Sweep restored the original Tool-only chain.

### Native state-capture timeout

Tested separately for **In Place and New Track** on the same 4–8 audio range,
restoring baseline between runs. Each native render completed and passed WAV
verification, then its actual captured-state notification was held for 32
seconds. The 30-second timeout removed both owned lanes and disabled Filter+.
No original clip was split, replaced or newly muted; New Track added no track
(seven pre-existing tracks remained). The logged late state callbacks made no
changes. The footer reported timeout and retained WAV, and Go was available.
Original Tool identity/enabled state remained intact. The In Place WAV was
`sweep-c2cfb590-bc1e-4408-9d93-c6ef822fe6cd.wav` in the preserved renders folder.

### Native partial-cleanup failure and Undo recovery

The probe failed New Track before rendering, then threw AssertionError **after
the first owned lane was removed inside failure cleanup's transaction**. The
native pending-Undo rollback restored both lanes; the owned device and original
Tool remained, all original clip snapshots matched, and no output track was
added. The failed cleanup left no stray Undo step: latest Undo was still
`Recipe Lab: Automate Sweep`. Footer displayed `Cleanup failed; inspect Undo.`
before the original print-error detail; Go was available. The log retained the
primary error and suppressed cleanup cause. Undo Automate, Convert Module and
Insert restored the exact baseline device-chain snapshot and zero lanes.

This verifies rollback of a partially executed **cleanup** transaction; placement
rollback follow-up is recorded in the later section below. A
cleanup failure cannot promise the recipe effects were disabled or removed;
inspect/Undo is required before playback or another print.

Host evidence under `F:/Temp/recipe-lab-live-2026-12-03/`:
`fault-injection-host-evidence.json`, `fault-injection-host.log`, and saved
`Recipe Lab Fault Injection/Recipe Lab Fault Injection/Recipe Lab Fault Injection.bwproject`.
The test-project baseline was restored and saved after fault testing.

### Normal dev.11 follow-up

Restored the normal dev.11 package through Patchbay and restarted with one
Bitwig instance (50-mod preparation: 53.588 seconds). Removed the probe control
file. In Place at 4–8 succeeded, placed one rendered 4–8 clip and left only the
original Tool with zero owned lanes. Undo restored the source/preparation.
A subsequent New Track run at 4–8 also succeeded: one new 4–8 audio clip,
source 4–8 muted, later source from beat 8 unmuted, original Tool retained and
zero owned lanes. The disposable project was saved with this successful print.
Evidence: `fault-injection-final-smoke.json` in the same local evidence parent.

## Final placement rollback — 2026-12-03

### Reproduced dev.11 ownership regression

The probe threw immediately after In Place inserted audio at beats 9–11 inside
an existing audio clip, after splitting/removing its selected fragment and
deleting the owned Filter+/lanes. Native rollback restored the original clips
exactly, but reconstructed the deleted device, lanes and points with new Java
identities. The old-reference cleanup then silently skipped those replacements,
leaving both recipe lanes. The failed placement left no committed Undo step.
Evidence: `placement-dev11-regression.json` and `.log` under the existing local
evidence parent. This was an actual host regression, not a simulated model.

### Ownership correction and package checks

Dev.12 resolves the restored processor synchronously immediately after a failed
commit transaction returns. Every original root device must retain identity and
order; exactly one extra native Filter+ must occupy the recipe insertion slot.
Exactly one current lane must address its cutoff atom and one its enabled atom.
Cleanup uses these restored objects. Failure to resolve ownership becomes an
explicit cleanup/Undo warning. The whole render is not rolled back; the verified
WAV remains available and recipe preparation still has separate Undo steps.

Eleven ownership checks reject missing/extra/reordered devices, invalid slots,
original-device reuse and equal-looking replacements. All **78** packaged
checks and isolated loader preparation passed. Production package
`dist/recipe-lab-0.1.0-dev.12.zip`, SHA256
`ea0baca422666250731cf4cb09fc487fd755a4cbdcae624a0a6377c87e86a410`.
ZIP CRC and README consistency passed; no fault-probe class is packaged.

The fixed host probe is `dev.12-qa.1`, SHA256
`ec3035fd5a04295a7f65571ff6f41d2d8cbde4ce46ab92ded2b9644c067ab3bb`.
It delays captured-state notification and failure cleanup by 15 seconds each,
allowing read-only snapshots before commit and after rollback before cleanup.

### Native placement failure checks

Single normal-profile Bitwig instance, disposable `Recipe Lab Placement
Rollback` fixture; selection **9–11** inside a larger clip. All four checks
passed with the fixed probe:

| Source / mode | Injected failure point | Rollback result |
| --- | --- | --- |
| Audio / In Place | After source splitting/removal, recipe deletion and rendered-clip insertion | Original clip IDs, content, offsets, fades, mute states and bounds restored; no printed clip remains. |
| Polymer / In Place | After the same edits plus instrument-to-hybrid conversion | Track returns to instrument; original note contents, retained Polymer/Reverb and prior disabled devices remain. |
| Audio / New Track | After creating/routing a sibling and inserting the rendered clip | New track/clip disappear; original hierarchy/output routing remains. |
| Audio / New Track | After splitting the source and muting the first selected fragment | Splits/mute and destination track/clip all disappear; original clips are unchanged. |

Each precommit snapshot was compared to the post-rollback snapshot **before
failure cleanup**. Project/track structure, source clips and full bridge clip
details, retained device parameters and routing matched exactly. Reconstructed
owned device/lane/point identities were normalized for comparison; their lane
names, modes and all 65 cutoff plus three on/off point values/times/curves
matched. The owned device's instantaneous enabled readback was excluded because
native deletion Undo reconstructs its stored disabled value while automation
readback depends on engine evaluation. Retained devices were not reassigned.
The failed placement did not create an Undo step (same precommit Undo token).

After the deliberately delayed failure-cleanup dispatch, every case had zero
owned lanes and the restored recipe Filter+ disabled. Originals stayed intact;
existing devices stayed enabled/disabled as before. Four further native Undo
steps (failure cleanup, automation, module conversion, insertion) restored the
**exact full baseline snapshot**, with no identity normalization. The failed
print WAVs remain for inspection; file creation is outside document Undo.

Evidence in `F:/Temp/recipe-lab-live-2026-12-03/`:
`placement-dev12-host-evidence.json`, `placement-dev12-host.log`, and saved
`Recipe Lab Placement Rollback/Recipe Lab Placement Rollback.bwproject`.
The fixture was saved after restoring its baseline.

### Normal dev.12 follow-up

Restored normal dev.12 through Patchbay; one Bitwig instance, normal 50-mod
profile (preparation 53.926 seconds). Removed the probe control file. A regular
In Place run at beats 9–11 succeeded immediately, with one rendered two-beat
clip, no owned Filter+ or lanes and the original Tool retained. The test copy
was saved with this successful print. Evidence: `placement-dev12-normal-smoke.json`.

## Source edits during module preparation — 2026-12-03

### Shared source guard

Dev.12 checked the project and owned-device presence before writing automation,
but Live lacked the source-clip/root-chain check that printed modes performed
later. Dev.13 uses `NativeSource` fingerprints for both preparation and print
verification, with `PreparationGuard` checking affected clip signatures and
exact root-device identities/order before any automation write. User source
edits remain intact; a refused preparation retains its disabled inserted device
without automation or rendering. A later selection alone does not retarget the
captured operation.

Fingerprints cover clip geometry, offsets, loop and mute data, basic note
contents, and audio-event file/time/duration/mute/source offset/reverse/warp mode
and warp markers. They do not serialize every native expression, fade, device
parameter, external file content or routing property. This is a bounded source
guard, not detection of every possible project edit.

Ten preparation checks exercise unchanged state, copied immutable snapshots,
missing/moved/muted/overlapping clip signatures and removed/added/reordered or
replaced device identities. All **88** packaged checks, ZIP CRC/README consistency
and isolated loader preparation passed. Production package
`dist/recipe-lab-0.1.0-dev.13.zip`, SHA256
`3e5b6172316545a502087b702e0e9ceed4632b5999340fd8019efe95c2ace342`.
It excludes fault-probe code. Host probe `dev.13-qa.1`, SHA256
`77978210dab728611b68ad4fa9292fd7613468869a83d07bc5129f787ebdc542`,
holds the actual module-completion notification for 15 seconds (`edit-prepare`),
leaving the native 30-second timeout unchanged.

### Native preparation edit checks

Normal Patchbay profile, one Bitwig instance, disposable `Recipe Lab Source
Edits` copy. Start Sweep on audio track `Routing Source / -12 dB`, Time-tool
range **12–13**, with the module notification held for 15 seconds.

| Change during preparation | Result |
| --- | --- |
| Live: move the affected source clip from beat 11 to 16 | Stops with source-changed status, zero owned lanes, inserted Filter+ disabled. User move persists and remains the exact top Undo token. |
| New Track: add an enabled Tool after the retained Tool | Stops with chain-changed status, zero owned lanes, no output track and unchanged source clips. Added user device persists; its Undo token remains on top. |
| Live: change Time-tool selection to another instrument track at 9–11 | Succeeds on the originally captured audio track at 12–13: 65 cutoff points and on/off automation. Full newly selected track snapshot remains identical, including clips, devices/parameters, lanes and routing. |

Undoing the user edit plus two preparation steps restored the exact baseline
for each refused run. Three recipe Undo steps restored it after the successful
selection-change run. No automatic Undo swallowed or reverted the intervening
edit. The fixture was restored and saved. Evidence under the existing local
evidence parent: `source-edits-dev13-host-evidence.json`,
`source-edits-dev13-host.log`, and
`Recipe Lab Source Edits/Recipe Lab Source Edits.bwproject`.

These are representative clip-move/device-insertion/selection tests; this is
not exhaustive coverage of every Bitwig edit or multiple-window ownership.

### Normal dev.13 follow-up

Restored normal dev.13 through Patchbay with one Bitwig instance and the normal
50-mod profile (preparation 52.999 seconds). Removed the probe control file and
temporary QA package from `dist`. Regular In Place at beats 12–13 produced one
one-beat audio clip, removed the recipe Filter+ and lanes, and retained the
original Tool. Four guarded native Undo steps restored the exact baseline clips,
device chain and empty automation lanes. A regular New Track run at 12–13 then
created one neutral sibling in the same nested group with the same output, muted
only the selected source fragment, left the following fragment audible, and
removed owned effects/automation. The test copy was saved with this successful
New Track print. Evidence: `source-edits-dev13-normal-smoke.json`.

## Sidechains and multiple windows — 2026-12-03

### Incoming sidechain audio comparison

Disposable saved `Recipe Lab Sidechain Windows` copy, normal dev.13, one Bitwig
instance. On `Routing Source / -12 dB`, retain Tool -12 dB and add Audio Sidechain
mapped to its Volume at -0.45. Trigger: the existing audio print on a separate
track, pre-fader, at beats 4–8. Detector: Peak, 20 Hz–18 kHz, Rise 1 ms, Fall
50 ms. The mapped dry source is 0.720639 dB quieter than the unmapped control,
confirming an active detector rather than just a saved routing label.

Render the same 4–8 Sweep as Live, In Place and New Track; compare 48 kHz float32
stems, trimming 2400 frames from each edge to exclude native start/stop buffers.
In Place differs from Live by +0.006261 dB RMS (correlation 0.999252); New Track
by +0.006190 dB (correlation 0.999514). In Place retains the original Tool,
modulator, mapping and route. New Track retains that original configuration on
the source while the empty destination plays its baked result; no owned Filter+
or lanes remain. This is representative Audio Sidechain/Tool validation, not a
sample-exact null or certification of every detector/plugin/routing topology.

### Outgoing trigger regression and guard

Reverse the routing: another track's Audio Sidechain/Tool follows the source
post-fader. In dev.13, New Track leaves the selector pointing to the muted
original. The follower becomes +0.761874 dB louder than the Live Sweep reference;
its samples exactly match a zero-depth mapping control. This confirms loss of
the trigger, not double processing of the destination print. Explicit recipe
Undo restores the original source and routing.

Dev.14 refuses New Track when a persistent native audio input selector resolves
to the source's pre/post-fader or device output tap. It scans document selectors,
including disabled consumers, before any recipe insertion and rechecks before
rendering and placement. Live/In Place remain available; the mod never silently
retargets a user's input to a different tap. Native host follow-up is recorded
below. Existing dev.13 evidence and WAVs remain under
`F:/Temp/recipe-lab-live-2026-12-03/`: `sidechain-dev13-evidence.json`,
`sidechain-audio-comparison.json`, and `sc-input-*` / `sc-output-*` directories.

### Native guard follow-up

Dev.14 QA, normal 50-mod profile (preparation 53.465 seconds), one Bitwig
instance. Existing post-fader and pre-fader Audio Sidechain consumers both
refuse New Track before insertion. The full source snapshot and native history
remain unchanged for the post-fader refusal; the pre-fader refusal also leaves
the exact history token unchanged. With no consumer selected initially, start
New Track with the module notification held 15 seconds, then route the follower
to the source. The repeated guard stops before bounce/placement, preserves the
new user route and all source clips, removes owned automation and retains only
the disabled recipe device. Explicitly undoing cleanup, automation, the test
route and two preparation steps restores the source chain. This specifically
tests an intervening route edit on another track, outside source fingerprints.

### Dual-display ownership and project tabs

Switch the normal profile temporarily from Single Display (Large), 125%, to
Dual Display (Studio): one Arranger/detail window and one mixer/device window.
Open Recipe Lab independently in both. The mixer panel reports No Source;
choosing a different mixer track does not adopt the first window's Time-tool
range. The Arranger panel retains its original source at beats 4–8. Start Live
with the 15-second preparation hold and change mixer focus/track before the
callback: only the captured Arranger source receives 65 cutoff and three on/off
points. The other track's complete snapshot remains identical; three native
Undo steps remove the recipe.

Open a second saved project in another tab. The Lab card in that project starts
with No Source and independent mode/status. Start Live in the first project,
switch tabs during the preparation hold, wait past delivery, then return: the
recipe completes on the original project only. Repeat with New Track: the
original project receives one 4–8 print in a neutral sibling with the same
parent/output, selected source fragments muted and owned effects/lanes removed.
The second project's full eight-track snapshots and empty Undo history remain
unchanged in both cases. Four recipe Undo steps restore the original print
source baseline. Tab switching does **not** cancel a captured run; each native
project view remains bound to its document. Bridge IDs are renewed on project
activation, so comparisons normalize only session-scoped IDs, preserving audio
file names, musical data, parameter values and routing structure.

Evidence: `sidechain-windows-dev14-host-evidence.json` and
`sidechain-windows-dev14-host.log` in the same local evidence directory.
These are representative Dual Display (Studio), focus and tab-switch checks;
closing the source project during a callback, arbitrary custom display profiles,
concurrent runs from two Arranger-capable windows and third-party plugin
sidechains remain unverified.

### Small-window finding

At 125% scaling, the 2048×1152 Arranger window clips the Go button below its
panel; the 1536×864 mixer window clips the output controls as well. Wheel input
in both directions did not move the Lab contents in these checks. Maximizing
the Arranger window to 2560×1440 exposed Go and was used for the execution tests.
This is an open compact-window scrolling/accessibility issue, separate from the
verified source/document ownership. No compact-window usability pass is claimed.

### Normal dev.14 follow-up and package

Restored Single Display (Large), 125%, and normal dev.14 through Patchbay; one
Bitwig instance, normal 50-mod profile (preparation 53.196 seconds). Removed the
probe control file and temporary QA package from `dist`. The regular build
accepts incoming Audio Sidechain/Tool New Track at 4–8, creates one neutral
same-parent/output print, and removes owned effects/lanes while retaining the
original sidechain route. Four guarded recipe Undo steps restore the source.

A disabled outgoing Audio Sidechain/Tool consumer still refuses New Track with
the exact full source snapshot and history unchanged. Re-enable the follower
and choose In Place: the original track receives one unmuted 4–8 audio print,
keeps Tool and the follower's post-fader route, and has no owned device/lanes.
The follower remains 0.523703 dB quieter than a zero-depth mapping control,
confirming its trigger survives. Its RMS differs from the earlier Live Sweep
reference by +0.238171 dB (correlation 0.999979); no exact outgoing detector
equivalence is claimed. The temporary zero-depth control was undone, the -0.45
mapping confirmed, and the fixture saved with this successful In Place print.

Normal package: `dist/recipe-lab-0.1.0-dev.14.zip`, SHA256
`03824effa42cb1aa83340d630e63aae03b09012436c3bc095765b6ad3e3f80c5`.
All 88 packaged checks, import/checksums/availability, isolated loader preparation,
ZIP CRC and embedded README consistency passed. The normal helper has no fault
probe class. The separate dev.14-qa.1 host artifact used above has SHA256
`ca36c25475387ee716cc90c969e2cec865a11ef573a913400c1c4229e3d0c8f0`.
Additional evidence: `sidechain-dev14-normal-smoke.json`,
`sidechain-dev14-in-place-comparison.json`, and `sc-output-dev14-in-place*` WAVs.


## Low Pass Rhythm / dev.15

Checked on 2026-12-03 in Windows Bitwig 6.1.7 through normal Patchbay
0.36.0-dev.17, one instance and the existing 50-mod profile. Preparation took
55.635 seconds. The host was already closed before importing normal dev.15.
Only a saved copy of the previous disposable fixture was changed:
`F:/Temp/recipe-lab-live-2026-12-03/Recipe Lab Rhythm/Recipe Lab Rhythm.bwproject`.

### Native patterns and recipe switching

The library exposes Low Pass Rhythm and its Eighth Pulse, Offbeat and Two-Bar
Accent picker. Selection returns to the recipe with the chosen label. The
native picker uses a page inside the sidebar; FigCraft depicts an overlay.
Custom editing, depth and swing remain unimplemented. FigCraft layer 3048's
Development annotation records the implemented behavior and native picker
presentation; it was read back and saved in `docs/design/recipe-lab.figcraft`.

Eighth Pulse Live on audio beats 11–12 creates five cutoff knots at 11,
11.375, 11.5, 11.875 and 12, alternating 5000 and 180 Hz, ending at 20000 Hz.
Native parameter inspection confirms SVF **Low-pass**, rather than a renamed
bandpass. The three on/off knots scope the device to the selected interval.
Offbeat Live on the same interval creates four knots at 11, 11.5, 11.875 and
12: held 180 Hz, opening 5000 Hz, closing 180 Hz, then the end reset.
Two-Bar Accent Live on Polymer beats 4–12 creates 33 cutoff knots and three
on/off knots, including the varying accents and boundary reset. Each Live test
was removed using its three guarded native Undo steps.

Switching back to Sweep loads its separate JSON and confirms SVF **Band-pass**
with 65 cutoff knots and three on/off knots. Its three preparation steps were
undone before saving the successful printed fixture.

### In Place and New Track

Two-Bar Accent In Place on Polymer beats 4–12 produces one unmuted eight-beat
print and converts the track to hybrid. The original note clip continues
unmuted from beat 12 with its play offset preserved. The new Low Pass Rhythm
processor and both owned lanes are absent after commit. Polymer, Reverb and
the two pre-existing disabled Sweep devices retain their IDs and order.

Audio In Place at 11–12 replaces exactly that fragment, keeps the surrounding
clips and the retained Tool, and leaves no owned device or automation lanes.

New Track on a separate audio source's beats 1–3 creates one two-beat print at
beat 1, on a device-free, automation-free audio track at 0 dB/center. Its parent
and output both remain the original Inner group. Only the original 1–3 fragment
is muted; 0–1 and 3–4 remain unmuted. The source also has no owned device/lanes.
Existing routing restrictions apply to this recipe unchanged.

Independent WAV inspection confirms stereo 48 kHz float32, finite non-silent
samples, and 209299 / 26026 / 52208 frames respectively for hybrid In Place,
audio In Place and New Track. Native duration rounding is within the existing
2048-frame tolerance; clip spans retain the exact musical selection. This is
not a sample-exact Live/print equivalence or listening comparison. Timeout,
placement-failure and sidechain fault cases were not reinjected for dev.15;
the shared implementation's earlier host evidence and packaged checks remain
applicable. The compact-window accessibility issue above remains open.

### Package and evidence

`dist/recipe-lab-0.1.0-dev.15.zip`, SHA256
`babb74de88d4985d0577caa1281a7a3414af6882e7305315cfcac4d1ec695821`.
All 124 packaged checks passed: 22 Sweep planning, 36 rhythm contract/planning,
nine WAV, eight status, 28 recovery, 11 ownership and 10 preparation guards.
Import, checksums, availability, isolated loader preparation, ZIP CRC, embedded
README and rhythm JSON consistency passed. The normal helper has no fault probe.
Normal dev.15 remains installed through Patchbay.

Local evidence next to the fixture: `rhythm-dev15-native-checks.json` and
`rhythm-dev15-wave-checks.json`. Reverse Reverb is the next requested recipe;
no reverb rendering, tail analysis or reversed placement was implemented in dev.15.

## Reverse Reverb / dev.17

Targeted checks on 2026-12-03 used the same Windows Bitwig 6.1.7 installation,
Patchbay 0.36.0-dev.17 and normal 50-mod profile. All Bitwig processes exited
before the update restart; normal preparation took 70.704 seconds. The only
edited project was the disposable saved copy
`F:/Temp/recipe-lab-live-2026-12-03/Recipe Lab Reverse/Recipe Lab Reverse.bwproject`.
The earlier Rhythm fixture was preserved.

### Audio and note-source placement

Reverse Reverb accepts New Track only. An audio Time-tool range at beats
11–11.2888889 produced a 38,763-frame reversed stereo WAV at 48 kHz, lasting
0.8075625 seconds. Its RAW clip starts at 9.519468307495117 and lasts
1.4805316925048828 beats: it ends exactly at beat 11. The device-free output
track is at 0 dB/center, inside the original Inner group and routed to Inner.
Original source clip-list and device-tree snapshots are identical before and
after. The muted temporary Reverb track is absent after commit.

A one-beat note fragment at beats 12–13 on the existing Polymer hybrid track
produced 76,582 frames / 1.5954583333333334 seconds. The output starts at
9.074993133544922 and lasts 2.925006866455078 beats, ending exactly at 12.
Its neutral, device-free top-level track routes to Master, matching its source.
The original note/audio clip spans, mute states, offsets and complete device
tree remain identical. Preparing this fixture included splitting the long
note clip at beat 13 before taking the recipe's before-snapshot.

Independent Python inspection confirmed finite, non-silent stereo float32
samples. Every output sample equals the corresponding reversed wet-prefix
sample with the specified 5 ms fades, after float32 rounding: maximum error
0.0 for both outputs. Channels retain their order; both endpoints are zero.
The native event's `reversed: false` is intentional: its referenced WAV is
already reversed offline. Original wet files remain intact and their SHA256
values match the persisted reports. These checks do not constitute a listening
comparison or sample-exact equivalence against an independently built effect.

### Tail limit and silent-source stops

With a temporary 1-second tail budget and -100 dBFS RMS/peak thresholds,
the audio fixture reached `TAIL_LIMIT`, with zero terminal quiet frames.
There was no reversed output or destination track. A separate muted source
range returned `SILENT` and likewise produced no destination or reversed WAV.
Both retained their source/wet WAVs, reports, and a muted working track with
its owned Reverb disabled. The original source snapshots remained unchanged.
These two host checks ran in the intermediate dev.16 build; their unchanged
analysis/recovery paths are packaged in dev.17. Guarded Undo removed the test
working tracks before restoring the default JSON and restarting dev.17.

The worker's synthetic checks cover a reflection after a gap longer than the
hold time, opposite-phase stereo, one-channel peak-only activity, RMS-only
activity, final partial-window activity, smooth decay, quiet nonzero noise,
silence and changed-file rejection. The whole rendered horizon is scanned;
no finite budget can establish that a reflection cannot occur later.

### Placement cleanup, Undo and boundary stop

The first native placement attempt exposed incorrect internal track-removal
overloads: `beI(PiT, boolean)` and `beI(sJU, boolean)` access unrelated lists.
Their exceptions rolled back the pending destination track and preserved the
original source, then left muted, disabled owned work for recovery. Inspection
of Bitwig's own delete action established the required paired calls:
`owner.Gef((sJU) work)` removes ordering membership and
`owner.Gef((sJU) work, true)` removes persistent track ownership.
dev.17 uses that pair and checks that the working track is absent.

Undo of `Place Reverse Reverb` removes the destination and restores the muted
working track, including its enabled captured Reverb state. Redo removes that
work again and restores one destination. Preparation and final placement are
separate native Undo steps, not one asynchronous undo operation.
Running on source beats 0–4 refuses with the insufficient-room message before
rendering; project and Undo/Redo snapshots are unchanged.

### Package, design and remaining checks

The final ZIP is `dist/recipe-lab-0.1.0-dev.17.zip`, SHA256
`1549dab200307db66d7b2c6541b6b8a4fcd8aab3289bfc1943536c1053b4450f`.
All 159 packaged checks pass: 22 Sweep, 36 rhythm, nine WAV, 35 reverse,
eight status, 28 recovery, 11 ownership and 10 preparation checks. Import,
checksums, availability and isolated loader preparation pass. ZIP CRC,
embedded README/three recipe files and absence of the fault-probe class were
checked. The final documentation-only rebuild has the same helper SHA256 as
the running installed helper:
`893ca1d2dca6fbc9559942ca0220ff37dc3dee40ba8636679b17cf392f517b15`.

FigCraft Development annotations on layers 2452 and 2744 were updated, read
back and saved in `docs/design/recipe-lab.figcraft`. They distinguish native
JSON settings/report pages from proposed numeric controls, frozen-source retry
and review-before-placement behavior. No mock Arranger is part of the mod.

Current adapter limits: constant project tempo, selection up to 60 seconds,
fixed factory Reverb at 100% wet, JSON settings rather than numeric UI controls.
The first capture stops at the selected boundary, including existing source
processing only inside that interval; instrument/user-effect release beyond
that boundary is not included. The isolated Reverb then receives only that
bounded audio, so subsequent original events cannot feed it. Failed/limited
work remains muted and disabled for inspection rather than being auto-deleted.
Retry captures the current source afresh. Compact-window scrolling remains open.

At the end of the dev.17 implementation pass, Reverse-specific native cancellation/timeout injection, failed recovery cleanup,
project closure, tempo-automation rejection, sidechain equivalence, concurrent
windows and saved-project reload are not acceptance-tested in this pass.
Earlier filter-recipe host tests and shared pure guards do not replace those
Reverse-specific checks. No full release acceptance is claimed.

Local evidence: `reverse-dev17-native-checks.json`,
`reverse-dev17-wave-checks.json`, `reverse-initial-placement-rollback.json`
and the retained per-render `.report.txt` files under the fixture parent and
installed `recipe-lab/renders` directory.

## Reverse Reverb fault checks / dev.18

Status: targeted follow-up to dev.17 on 2026-12-03. These checks use the normal
Bitwig 6.1.7 profile, one Bitwig instance, and disposable
`F:/Temp/recipe-lab-live-2026-12-03/Reverse Fault Checks/Reverse Fault Checks/Reverse Fault Checks.bwproject`.
The saved dev.17 audio/note results reopen and are preserved in this copy.
`tools/stage_recipe_lab_fault_probe.py` adds probes only to separate temporary
workspaces. The first QA package was dev.17-qa.1, SHA256
`5ea9c496af51afa1514795becc64e2934a73a019a1e39ebb02d819517bc5c7ce`;
normal 50-mod preparation took 56.603 seconds.

### Captured-state timeout

On the one-beat Polymer source clip at beats 12–13, captured-state delivery was
held for 32 seconds. The real 30-second timeout fired first. Failure recovery
left one muted working track with its owned Reverb disabled; it committed no
destination track. The late callback was delivered and still created no output.
All nine original non-group/non-master tracks retained identical clip-list,
device-tree, mixer and routing snapshots. Two guarded native Undo steps removed
recovery and preparation before the next test.

### Analysis-worker timeout and report ownership

The worker was held for 32 seconds after the wet bounce. Its real 30-second
timeout released the executor after recovery, leaving muted, disabled work.
After the worker finished, there was still no destination and all original
track snapshots matched. dev.17 nevertheless allowed that expired worker to
publish its report directly to the shared panel field. Code inspection found
that it could consequently replace a subsequent run's report.

dev.18 publishes reports through the original run's document queue and
`RunRecovery.ifPending`, the same guard used by final placement. A worker that
notices completion after analysis retains its disk report and stops before
reverse preparation. Two additional queue checks verify that an expired report
cannot overwrite the current panel and that a fresh report still publishes.
This does not forcibly interrupt a worker or discard diagnostic files.

### Partial placement rollback

The probe threw after the destination was populated and after the first
working-track ordering-list removal, before persistent ownership removal.
The final transaction rolled back the destination and restored the working
track. Recovery rebound the unique owned track and disabled its Reverb.
Only that muted work remained; all nine original track snapshots matched.
No failed final-placement Undo step was committed. Undoing recovery and
preparation restored the pre-run track structure.

### Failed error cleanup

The same partial placement fault was followed by an AssertionError after
recovery disabled Reverb inside its transaction. That recovery transaction
also rolled back. The panel explicitly showed `Cleanup failed; inspect Undo`;
the executor was released rather than remaining busy. There was no destination,
and all nine original track snapshots still matched. The one retained working
track remained muted, with its Reverb enabled because recovery had rolled back.
One guarded Undo of preparation removed it. A failed cleanup cannot promise
that the owned processor is disabled. The baseline was saved after these tests.

Initial evidence: `reverse-faults-dev17-host-evidence.json` under the fixture
parent. Final package and follow-up checks are recorded below.

### Native report-guard verification

dev.18-qa.1, SHA256
`bc26ae37a9c562236d30478c2b049fe587ca82cadbe9bfcee3133521176156d9`,
repeated the 32-second analysis hold with the real timeout. Normal 50-mod
preparation took 55.444 seconds. After late delivery, all original track
snapshots still matched, work was muted with disabled Reverb, and no output
track existed. The panel retained its inactive tail-budget row: the expired
report did not publish. The late diagnostic file
`reverse-43d0151b-d7de-49ac-a9b6-5de97fc263be-wet.wav.report.txt` remains on disk
with `Output: not prepared`; no corresponding reversed WAV exists.
The before/after report-guard race is covered by queue tests; an overlapping
second native run during that two-second late-delivery gap was not injected.

### Dual-display focus and project-tab ownership

Dual Display (Studio), 125%, creates separate Arranger and mixer panels.
The mixer reports No Source while the Arranger retains the one-beat note clip
at 12–13. With the Arranger maximized, Reverse Reverb starts there and holds
captured-state delivery for 15 seconds. Selecting the different Routing Source
audio track in the mixer during that hold leaves its Lab panel at No Source.
The captured note source receives one new neutral, device-free destination:
start 9.056659698486328, length 2.943340301513672 beats, ending exactly at 12.
All nine original track snapshots match; no temporary working track remains.
Two guarded Undo steps restore the original structure.

A second run holds state in the same way, then activates the separate Recipe
Lab Acceptance project tab before delivery. The original source project still
receives exactly one new destination, starting 9.038326263427734 and lasting
2.9616737365722656 beats, again ending at 12. Its original tracks remain
unchanged. Both original tracks and the empty Undo/Redo history in Acceptance
remain unchanged. Comparisons normalize renewed bridge IDs and resolve group
and route IDs to their track labels/indexes, preserving clip geometry, device
trees, audio names and routing structure. Undo restores the source baseline.
Neither project is closed during a pending callback in these checks.

Single Display (Large), 125%, was restored afterward. These are representative
Studio-profile/focus/tab checks, not acceptance for concurrent recipes in two
Arranger-capable windows or arbitrary display profiles. Compact-window scrolling,
source-project closure, native render cancellation and tempo-automation rejection
remain untested for Reverse Reverb. The unchanged sidechain capture path has
not received a dedicated Reverse comparison or listening test.

### Final package

`dist/recipe-lab-0.1.0-dev.18.zip`, SHA256
`648e541eabfd1238b6b68154ee77e66999e610b65f2511021949154c6a4e6491`.
The helper SHA256 is
`9bb97fd65eb2520003fad2674d9381ca393bd158e5669123758fd6e3af96d8eb`.
All 161 packaged checks pass, including 30 recovery checks. Import, checksums,
availability and isolated preparation passed. The two QA ZIPs and probe control
file are temporary; host evidence is retained under the fixture parent as
`reverse-faults-dev17-host-evidence.json`, `reverse-faults-dev17-host.log`,
`reverse-faults-dev18-host-evidence.json` and `reverse-faults-dev18-qa-host.log`.
Final ZIP CRC, embedded README and all three recipes match their repository
sources; its helper contains no FaultInjection class. The installed normal
helper matches the final ZIP hash. Temporary QA ZIP copies were removed from
`dist/`, and `renders/qa-case.txt` was removed before the normal restart.

Normal dev.18 was restored through Patchbay and started in Single Display
(Large), 125%, with the usual 50 mods (53.698 seconds preparation). A regular
12–13 note-clip run produced a 76,582-frame / 1.5954583333333334-second RAW WAV
on one neutral, device-free destination ending exactly at beat 12. All nine
original track snapshots matched and no working track remained. The native
report page displayed RESOLVED and the new output path, confirming that current
reports still publish after the guard change. Both native Undo steps were
removed and the fixture baseline saved. Normal dev.18 remains installed.
Evidence: `reverse-dev18-normal-smoke.json`; rendered file
`reverse-d0e395f9-5e8e-4dbc-93ec-11b3531a7f22-reversed.wav` and its retained
wet report in the installed renders directory.

## Offline native regression checks

Status: integrated and verified on 2026-12-03. No runtime code, installed mod or
host profile was changed for this follow-up. `tools/test_recipe_lab.py` now runs
`tools/recipe_lab_native_contracts.py` on the **finished packaged helper** before
its Java tests. The existing release builder calls that entry point, so these
checks automatically fail build preflight rather than relying on a separate
manual command.

Twelve bounded contracts inspect javap bytecode and lambda bootstrap targets:
the exact ordered `GJy.Gef(sJU)` / `Gef(sJU, true)` pair; placement before
owned-work removal within the transaction callback; the single guarded report
sink reached through document dispatch and pending-run checks; the stop before
reverse preparation after expired analysis; captured-state timeout and pending
callback protection; and the attached failure recovery. Constant-pool matches
alone do not satisfy these checks. Synthetic lambda ordinal numbers are not
hardcoded. The parser fails closed when the expected adapter shape is missing
or overloaded.

Six negative disassembly mutations must be rejected for their specific reason:
the two incorrect native delete overloads observed during development, a false
persistent-removal flag, an unguarded report callback, removal of the analysis
completion check, and an unguarded captured-state callback. These are checker
fixtures, not execution of modified bytecode in Bitwig. Independently, the real
published local dev.17 ZIP was disassembled and rejected with
`report-single-sink`, reproducing the late-report regression boundary.

Normal dev.18 passed **173 contracts/Java checks plus six negative mutations**.
A fresh isolated build through `tools/build_releases.py` also passed all of
them, package import, checksums, availability and offline preparation. Its
helper SHA256 remains
`9bb97fd65eb2520003fad2674d9381ca393bd158e5669123758fd6e3af96d8eb`,
matching the installed runtime. The documentation-only verification ZIP is at
`F:/Temp/recipe-lab-live-2026-12-03/offline-contract-build/recipe-lab-0.1.0-dev.18.zip`
with SHA256
`d4bad96a590830c3631ac0eeec4900a9b9c772f7b730be78fe0099f08701017e`.
The earlier ZIP in `dist/` and its recorded hash remain unchanged.

These are intentionally version-specific regression tripwires for Windows
6.1.7, not a bytecode verifier or proof of native transactional behavior. They
do not replace live Undo reconstruction, render cancellation, project closure,
window-focus/concurrent-run checks or routing/sidechain/audio comparisons.

## Drum Recut dev.19

Status: targeted offline and native checks passed on 2026-12-03, Windows Bitwig
6.1.7 / Patchbay 0.36.0-dev.17, normal profile and 50 enabled mods. Only the
disposable `F:/Temp/recipe-lab-live-2026-12-03/Recipe Lab Recut/Recipe Lab Recut/Recipe Lab Recut.bwproject`
was edited. Single Display (Large), maximized 2560×1410, 125% was used; the
previously recorded small-window clipping limitation remains unresolved.

The packaged suite passes **207 contracts/Java checks plus six rejected negative
mutations**: the prior 173 checks plus 34 new recut checks. The new tests cover
strict recipe contracts, complete-cycle and resource limits, every sample of
reordering/repetition/rests/reversal over multiple cycles at fractional BPM,
stereo channel order, mono, fades, short native exports, exact duration and
input/output file protection. Release preflight also passes package import,
checksums, availability and offline preparation.

| Native check | Observed result |
| --- | --- |
| Pattern picker | Broken Beat, Stutter & Rest and Reverse Fill are selectable and all three render successfully. |
| In Place, selected clip 4–8 | One RAW clip replaces exactly that span; surrounding clips, existing Tool and other original track snapshots are preserved. No recipe device or automation is inserted. |
| New Track, selected clip 4–8 | One device-free, 0 dB/center-pan destination is added inside the original nested group with the same output. Only the selected source clip is muted; every other original track snapshot is unchanged. |
| Incoming sidechain | The retained Tool contains an Audio Sidechain modulating Volume at depth -0.45, in addition to its static -12 dB gain. New Track captures that processed signal; In Place captures pre-FX and retains Tool. |
| Outgoing sidechain | New Track refuses the original source with downstream consumers before any project or history change. The successful New Track runs use a duplicated source without those consumers. |
| Time Tool, partial clips 6–10 | In Place splits the 4–8 and 9–11 clips at beats 6 and 10, replaces exactly 6–10, and preserves the 4–6 and 10–11 fragments and offsets. |
| Undo / Redo | Each complete run is one native Undo step. Both modes restore their normalized pre-run project/track snapshots; Redo reconstructs the result. The partial-clip run also restores its complete baseline in one Undo. |
| Save / reload | After Redo of the partial-range result, a real close/reopen through `project_reload` loads a new project ID in 765 ms. Normalized project/track snapshots match, and the 6–10 RAW event retains its WAV, exact length and enabled original Tool. |
| Refused context | A one-beat audio clip is refused for an incomplete four-beat cycle. A four-beat note clip on an instrument-bearing hybrid track is refused for unsupported input. Both leave history unchanged. |

At 110 BPM, every four-beat output contains exactly **104,727 stereo frames** at
48 kHz float32 (2.1818125 seconds). Independent Python verification compares all
209,454 samples per output against the native source WAV and JSON slice mapping,
including the 3 ms fades, rests and reverse slots. Seven initial/final outputs
match exactly. The bypassed post-fader source WAV is byte-identical to the
pre-FX source WAV. With Tool enabled, its incoming sidechain adds dynamic
attenuation: the broken-pattern post/pre RMS difference is -15.147736 dB,
not a static -12 dB null test. No extra recipe gain compensation is applied.

The initial host checks used helper SHA256
`971bed2c426327049b3bd7a4d5e121ba23df80a49aa48a8edfbf68c5a36ca277`.
The final build only corrects the recut success message to say one native Undo
step; In Place, New Track, Reverse Fill and partial-range checks were repeated
with the final helper. Final normal-profile preparation took 54.156 seconds.
Installed helper SHA256:
`bdac18471472bfc21210840b379f64939ed9359acc2ae1f97afe33568e356dfb`.
Final ZIP CRC, embedded README and all four recipe files match their repository
sources; its helper matches the installed runtime and contains no fault probe.
Final `dist/recipe-lab-0.1.0-dev.19.zip` SHA256:
`4171b8d42b5675b4e6e8870bb8b0361f8c18a4017c14ce7262643c7f8e84e46b`.

Evidence under `F:/Temp/recipe-lab-live-2026-12-03/`: `recut-dev19-host-evidence.json`,
`recut-dev19-final-complete.json`, `check-recut-wavs.py` and
`recut-dev19-wav-checks.json` and `recut-dev19-disk-reload.json`; referenced source/output WAVs remain in the mod's
preserved renders directory. FigCraft development annotations on frames 3680,
3986 and sidebar parameters 3972 document this bounded implementation and its
differences from the broader prototype; the document was saved and read back.

At this checkpoint, Recut-specific timeout/cancel, failed-placement fault injection, document closure
and concurrent/multiple-window execution remained unverified in the host; see the
[dev.20 follow-up](#drum-recut-recovery-dev20) for timeout/cancel/placement results. Existing
filter/reverse fault tests and packaged bytecode contracts are not evidence for
those new adapter paths. Musical audition on representative drum loops, custom
pattern editing, partial cycles and random seed/variation also remain open.

## Drum Recut recovery dev.20

Status: targeted development checks on 2026-12-03, same Windows 6.1.7 / Patchbay
0.36.0-dev.17 normal installation and 50-mod profile. The separate disposable
`F:/Temp/recipe-lab-live-2026-12-03/Recut Fault Checks/Recut Fault Checks/Recut Fault Checks.bwproject`
contains the previous recut result and incoming Audio Sidechain/Tool processing.
Time Tool selects beats 4–8 on its independent audio source, crossing an existing
4–6 clip and part of the 6–10 recut clip. Rollback must undo the split at beat 8,
restore the original four-beat audio event and its source/warp/offset data, and
retain the untouched 8–10 continuation. A prior clip-name edit and its undone
successor deliberately leave both Undo and Redo populated before the probes.

Production changes are limited to a volatile cross-thread native cancellation
flag and specific status messages: Recut cancellation says originals are kept
and WAVs retained; worker timeout names the timed-out recipe. The old generic
status incorrectly claimed Filter+ was disabled even though Recut creates none.
The 30-second limit and existing transaction/rollback behavior are unchanged.

### Timeout

The QA-only `recut-worker-path` and `recut-worker-audio` probes delay their real
workers by 32 seconds against the unchanged 30-second timeout, in each output
mode. A late path worker cannot start native rendering; a late audio worker may
finish its unique unreferenced WAV but cannot place it. The timeout footer stays
visible and Go becomes available again. No source clip is replaced or muted,
no destination track remains, and original content and history are preserved.
Worker timeouts do not abort an engine-owned native render: native cancellation
continues to wait for the real completion callback before releasing the run.

### Native cancellation

The QA-only `recut-cancel` probe invokes the **same native progress Cancel handler**
immediately after starting capture, for In Place and New Track. This tests the
native handler and real engine callback, not a physical notification-button
click. In both runs the engine callback reports `success=true` after cancellation;
the explicit cancelled flag correctly wins this race, prevents WAV processing /
placement and displays `Cancelled / originals kept; WAVs retained.` The project
and both pre-existing history entries remain unchanged; Go is released.

### Failed placement and Undo rollback

Five synchronous failures are injected inside the final native transaction:

| Probe | In Place | New Track |
| --- | --- | --- |
| Before adding audio | After splitting/removing selected fragments | After creating/routing the destination |
| Inside the shared audio placement helper | After the populated RAW clip is added to the timeline | After the populated RAW clip is added to the new timeline |
| After the first source mute | Not applicable | After destination population and the first selected original fragment is muted |

All five roll back automatically through `PendingUndo.cancel()`. Snapshots of
all ten original non-group/master tracks include complete clip/event data;
the two source Tools additionally include parameters and modulation routes.
Normalized content matches the original baseline after each failure. Original
device identities/order and routing match; the newly created target is removed,
all source splits/deletions/mutes are reversed, and **both original Undo and Redo
IDs and labels remain exactly unchanged**. No user Undo is needed to recover.
Each failure is followed by another accepted Go invocation without a restart.

### Offline regression coverage

Normal dev.20 passes **218 contracts/Java checks and ten rejected mutations**:
two added status checks plus nine packaged Recut bytecode contracts extend the
previous suite. The four additional negative mutations remove the worker
timeout, pending callback guard, volatile cancellation flag or native placement
transaction. The new checker also guards cancel-before-worker ordering,
placement-before-source-muting and success-after-transaction. It follows actual
packaged method/lambda targets. The real dev.19 helper is rejected at
`recut-native-cancel` because its cancellation flag was not volatile; this is a
visibility regression boundary, not evidence that a lost cancellation was
reproduced in dev.19. These contracts remain bounded to this native adapter.

QA dev.20-qa.1 helper SHA256:
`cb602cb3c778e73fa10522f79bac6f05c1978f0697321ed7616f27a34be27cc5`.
Its normal-profile preparation took 52.958 seconds. Probes exist only in the
staged temporary workspace created by `tools/stage_recipe_lab_fault_probe.py`.
Normal helper SHA256:
`4fa73812741124d6d5e74dcdb8ac12582eba089e035448890b36bd3b622e2768`.
Normal ZIP SHA256:
`8eb6d615257a90c45757907734df52a4a53a59ef46772bf36604f96f2244756a`.

Normal dev.20 was restored through Patchbay after every Bitwig process exited;
normal-profile preparation took 53.085 seconds. Both In Place and New Track
then completed regular 4–8 runs with one Undo step each. Their Undo restores
the complete original project/track/event/Tool snapshots. The fixture baseline
was saved and normal dev.20 remains installed. Its helper matches the ZIP;
CRC, embedded README and all four recipe files match their repository sources,
and the helper contains no FaultInjection class. The temporary QA ZIP was removed
from `dist/` and `renders/qa-case.txt` was removed before the normal restart.

Evidence is retained under `F:/Temp/recipe-lab-live-2026-12-03/` in
`recut-dev20-fault-evidence.json`, `recut-dev20-qa-host.log`,
`check-recut-fault-evidence.py` and `recut-dev20-fault-summary.json`. The independent
evidence checker confirms all eleven complete-content/history comparisons.
Regular smoke snapshots are retained in `recut-dev20-normal-smoke.json`.
Document closure,
engine failure without a callback, physical notification-click timing and
concurrent/multiple-window Recut runs remain outside these targeted checks.

## Random FX Cuts dev.21 — 2026-12-03

Windows Bitwig 6.1.7 / Patchbay dev.17, normal profile with 50 selected mods.
The disposable grouped routing fixture has a retained -12 dB Tool with incoming
Audio Sidechain on the tested source. The Time-tool range 4–8 crosses two source
clips and ends inside the second. New Track uses the copy without outgoing
sidechain consumers. The original fixture remains saved separately.

### Live and stored variations

Seed 42 creates an owned serial Chain before the existing Tool, with Filter+,
Reverb, Chorus, Bit-8 and Flanger. Native readback confirms -6 dB Chain wet gain,
100% mix, 22 owned track lanes and the stored eight-cut schedule. Child on/off
lanes have ten points (zero, eight cut starts and the end); root on/off has
0/off, 4/on and 8/off. Continuous parameters use hold interpolation. The plan
includes all five effects on this range. Live leaves original clips unchanged;
one Undo removes preparation and restores the complete baseline snapshot.

Seed 73 is selectable through the native picker and produces another schedule.
Its owned Chain, five children and 22 lanes survive save/reload of the separate
Random FX Persistence fixture. Schedule reproducibility concerns choices and
settings, not sample-identical native modulation or reverb DSP.

### In Place and New Track

In Place replaces only 4–8 with one four-beat native audio clip. The remaining
8–10 source fragment retains its two-beat play offset. The owned Chain and all
22 lanes are removed; the original Tool, its sidechain route and later clips
remain. Undo of commit restores the editable preparation; Redo produces the
same normalized project/clip/parameter snapshots. Undo of commit and preparation
restores the complete baseline.

New Track produces an empty-device neutral sibling routed to the same parent
Inner group. Only the two selected source fragments are muted; the later 8–10
fragment remains active. The source retains only its original Tool and no owned
automation. Two Undo steps restore the complete original snapshot.

Independent WAV parsing confirms stereo 48 kHz float32, finite nonzero samples,
104572 frames for each 4-beat print (155 frames below the rounded expected
length, within the shared 2048-frame native allowance). In Place measures
-30.4424 dBFS RMS / -16.4187 dBFS sample peak; New Track measures -43.8380 /
-29.0372 dBFS. The difference includes the retained Tool/incoming sidechain;
this is not a sample-null comparison or a general loudness guarantee.

### Regression findings and offline checks

The first host attempt failed before automation because the Chain's named slot
was omitted. Native pending Undo restored original devices/clips and both empty
history entries. The corrected resolver traverses primary and named slots with
identity deduplication. A packaged-bytecode tripwire rejects the actual earlier
broken helper at `fx-named-chain-slots` and rejects its negative mutation.
See [development notes](DEV-NOTES.md) for this, the raw SDK list compilation
failure, factory defaults and the report-scroll correction.

The current suite passes **244 contracts/Java checks and eleven rejected
mutations**, including 23 deterministic schedule/schema cases, two FX status
regressions and the named-slot contract. Import/checksum/availability and isolated
preparation pass. Evidence: `random-dev21-evidence.json`,
`check-random-wavs.py` and `random-dev21-wav-checks.json` under
`F:/Temp/recipe-lab-live-2026-12-03/`.

### Injected final-placement failures

A separate staged dev.21-qa.1 helper injects two failures: In Place immediately
after adding rendered audio, and New Track after destination creation, audio
population and the first original fragment mute. Each commit rolls back before
recovery. Complete original clip/event, Tool parameter/modulator, device-order
and routing snapshots match the baseline in both cases; the temporary target,
splits/deletions and mute are reversed. Both precommit Undo/Redo tokens remain
exactly unchanged immediately after rollback.

The disabled/reconstructed owned Chain and its 22 lanes are resolved by native
atom identity after deletion Undo. Delayed failure cleanup succeeds: all owned
lanes are removed and the retained Chain is disabled, with originals unchanged.
The failure remains visible, Go is released, and another run can start. Owned
readback enabled flags can differ while engine automation settles; original
content comparisons explicitly exclude owned device state. This does not claim
the entire failed run leaves history unchanged: preparation and failure cleanup
are separate native Undo steps.

QA helper SHA256: `ffe0047a9145ece7a43f747ce794970fbf52f61a11e27616535f1df4d4ae3914`.
Normal-profile QA preparation: 54.804 seconds. Evidence:
`random-dev21-qa-evidence.json` and `random-dev21-qa-host.log` in the same folder.
These are placement/ownership checks; FX-specific file-worker timeout,
physical render cancellation, closed-document and simultaneous-window runs
remain untested. The broader shared filter/print recovery tests above are not
silently counted as new Random FX host cases. Apply Preset remains planned.

### Final normal package and Hybrid smoke

Normal dev.21 was restored through Patchbay after every Bitwig process exited;
normal-profile preparation took 54.782 seconds. The helper and packaged README
match the installed bytes; all five recipe JSON files match repository sources,
ZIP CRC passes and no FaultInjection class or qa-case switch remains.
Normal helper SHA256:
`7e651a8bbfd970a30d29fb70ae7e6e4231b16e1bb9fc9740aa30da3e483effc4`.
ZIP SHA256:
`81eb3ba8dcd0b38902ed405df72d5613f393e51d2e4d6cd5e96462af717a63fb`.

The final normal build additionally processes a clicked 12–13 note clip on a
Hybrid track with Polymer plus three retained FX. In Place replaces that one
beat with audio, removes only the new Random FX Chain/lanes, keeps all four
original devices and leaves the following note clip starting at 13 intact.
Two Undo steps restore the complete original project snapshot, then the fixture
baseline is saved. `random-dev21-final-smoke.json` retains the evidence. The
normal package remains installed; Apply Preset is still unavailable.

Schedule / JSON shows the retained schedule and recipe in the final build.
Long-view wheel scrolling did not visibly respond to injected UI gestures and
remains an open host UI issue; see development notes. The complete schedule is
available on disk. No claim of successful full-report scrolling is made.

## Apply Preset dev.22 — 2026-12-03

### Native execution and ownership

Windows Bitwig 6.1.7, normal Patchbay profile with 50 enabled mods. A local
native Chain preset contains a Tool trimmed to -6 dB followed by Chorus.
The named standalone chooser appears from the host, accepts the file and
returns its name to the panel. Literal absolute paths plus Reload are also
tested through the preserved recipe resource in `%LOCALAPPDATA%/BML/mods/recipe-lab/recipes/`.

- Live on a 4–8 Time-tool range loads the three preset devices inside one
  owned outer Chain. On/off points are exactly 0/off, 4/on, 8/off. Three Undo
  steps restore the original complete project snapshot.
- Audio In Place replaces 4–8 across two original clips and preserves the
  unselected 8–10 continuation. Only the original Tool remains; no owned
  automation lane remains. Four Undo steps restore the baseline.
- New Track creates a neutral audio sibling in the same group, keeps the
  original routing and mutes only the 4–6 and 6–8 source fragments. The 8–10
  continuation stays unmuted; owned FX are removed. Four Undo steps restore
  the baseline.
- Hybrid In Place replaces the clicked 12–13 note clip with audio, keeps
  Polymer and all three original FX, and leaves following notes at 13 intact.
- A Polymer instrument preset is rejected before edits; complete before/after
  project, clip, device, routing and history snapshots match.

Independent float32 WAV checks: audio In Place peak 0.188533/RMS 0.037344;
New Track peak 0.043509/RMS 0.007991; Hybrid In Place peak 0.138894/RMS
0.044128. All samples are finite. These are signal-presence checks, not a
null-test proof of every nested modulator or sidechain topology.

Evidence: `F:/Temp/recipe-lab-live-2026-12-03/preset-dev22-evidence.json`,
`preset-third-host.log` and the retained `polarity.preset-*.wav` files in the
mod's renders resource. The tested normal helper SHA256 is
`2d60124a4a1fc1ba25b9211b4f35074631bc72d43101659dafaae68bac0f6e51`.

### Offline regression and open acceptance

The suite passes 259 checks and rejects 12 mutations. The new serialized-root
contract also rejects the actual earlier helper that read the null live-device
backlink. Input-copy checks cover immutable unique copies and missing/empty
files. Import/checksum/offline preparation passes for the reference build.

Save/reload, chooser cancellation, simultaneous windows and media/plugin
rejection are not counted as passed here until separately recorded below.
The first failed-preflight host had an audio-engine shutdown wait; it was
recovered through Bitwig's Stop Waiting control. The corrected host closed the
same disposable fixture normally. Cause of the earlier wait remains unknown.

### Preset preflight timeout

The separate dev.22-qa.1 host build holds the preflight worker for 32 seconds.
The production timeout stops at 30 seconds with the explicit no-project-edits
message. After the late worker is logged, complete baseline and after snapshots
(including Undo/Redo) still match; no owned Chain or automation is inserted.

### Preset native-loading timeout

With New Track selected, the QA build delays native insertion completion for
32 seconds. After the 30-second timeout and logged late callback, the original
project snapshot is unchanged after excluding the one retained owned Chain.
That Chain contains the loaded preset but is disabled; there are zero owned
automation lanes and no destination track, source mute or print commit.
Two native Undo steps remove the load and container. This tests a late success
callback, not a genuine missing-plug-in engine failure.

### Preset partial In Place rollback

The QA probe throws after inserting the bounced audio inside the final native
transaction. Before recovery, the exact precommit Undo/Redo tokens remain;
original clips, devices and routing are restored. The only snapshot difference
is the owned Chain's current enabled value (on at the render start before
commit, off after rollback). Recovery resolves the reconstructed nested Chain,
removes its one owned on/off lane and leaves it disabled. Excluding that
retained owned container, the complete original project snapshot matches.
The failed commit adds no history step; WAV and input copies remain on disk.

### Preset partial New Track rollback

The second placement probe throws after destination creation/audio placement
and the first source mute. Before recovery, no destination track or source
mute survives; original project data and exact precommit Undo/Redo tokens are
restored. Again, only the owned Chain's current on/off value changes to off.
Recovery removes its one owned lane and keeps the reconstructed Chain disabled.
After excluding that retained container, the original project snapshot matches.

QA evidence: `preset-dev22-qa-evidence.json` and `preset-dev22-qa-host.log` in
`F:/Temp/recipe-lab-live-2026-12-03/`. These cover delayed success callbacks and
the two injected placement failures. Actual missing-media/plugin loading,
closed-document/concurrent-window preset runs and physical render cancellation
remain untested. The normal package must be restored after the QA probes.

### Final normal package, reload and navigation

Normal dev.22 was restored through Patchbay after every Bitwig Studio process
exited. The installed helper and README match the final ZIP. All six packaged
recipe files match repository text; the preserved Apply Preset resource is
restored to its original parameter placeholder. ZIP CRC passes, and neither
the FaultInjection class nor the qa-case switch remains in the normal setup.
Helper SHA256: `6a628a2591ef75163ab1c9fcd15c460dbd6bda6c8d9ef8976399e5f07181d965`.
ZIP SHA256: `73ff698ffee13c0b25cc081f33e881e455bfeb8bc4457453cc8ac9384024c87b`.

The final helper additionally passes chooser Cancel with the previous filename
retained, then a Live run, Save As and reload of a separate disposable project.
The loaded Chain still contains Tool/Chorus, Tool gain remains -6 dB, and the
outer automation points remain exactly 0/off, 4/on and 8/off. This fixture is
`F:/Temp/recipe-lab-live-2026-12-03/Preset Live Reload/Preset Live Reload.bwproject`.
The original fixture is reopened unchanged afterward.

The 234-line Low Pass Rhythm recipe is navigable to its final closing brace
through Next page; Next disables at the end. Previous page moves backward and
the fixed Back button returns to the library. Wheel-up input does not move the
view and produces no first-wheel diagnostic message in this run. Explicit
paging passes; native wheel delivery remains unresolved.

## Offline hardening dev.23 — 2026-12-03

Scope: no live Bitwig edits, restart or package installation in this pass.
The normal dev.22 helper remains installed with SHA256
`6a628a2591ef75163ab1c9fcd15c460dbd6bda6c8d9ef8976399e5f07181d965`.
Dev.23 builds/imports/checksums/prepares in an isolated offline loader workspace.

### Preset files and acceptance policy

23 new assertions cover the exact 16 MiB boundary, oversized inputs, directory
refusal, empty/growing/shrinking/read-
failing streams, partial writes, close failure and CREATE_NEW collisions.
After-stat races use deterministic streams, not timing-sensitive filesystem
threads. Only output created by that copy is removed; existing files survive.
The existing 14 preset-plan/path checks also verify unique immutable copies.
The shared device policy accepts 64 native audio FX and rejects 65, empty
trees, media references, nested non-native devices and non-audio-FX kinds.
This verifies policy decisions; actual serialized/native tree extraction still
needs the existing host fixtures.

### Chooser subprocess communication

26 IPC assertions run with real child JVMs against both Temurin JDK 25.0.4.1
and Bitwig's bundled Zulu runtime. They cover Unicode/space paths, Cancel,
nonzero exit, malformed/duplicate response, over-limit output, timeout,
interruption, child termination, invalid UTF-8/Base64, wrong extension and a
missing executable. The tests open no Swing window and need no user input.

The first Unicode test failed before the argument-encoding fix: this Windows
environment uses native/JNU Cp1252. The chooser now receives its initial path
as Base64/UTF-8 too. Overflow output kills the child immediately instead of
leaving a full pipe until the ten-minute interaction timeout. Tests use short
deadlines without changing that production timeout.

### Native guards and text navigation

Six packaged preset contracts check serialized-root access, pending preflight
and native-load callbacks, native-load timeout, shared device policy and media
refusal. Three additional binding contracts check the parent/child encoding
and native panel's use of the tested paging helper. Each has a negative mutation.
These are bounded regression tripwires, not proof of native queue behavior.

1,781 paging assertions cover all rows of empty/short/234-line text, small/large
viewports, fractional scaling, content shrink, window growth, page termination
and previous/next bounds. They found skipped rows from the former minimum page
step and stale offsets after resize/content change. Native wheel delivery stays
open; no new native UI/audio acceptance is claimed for dev.23.

The complete suite passes. In addition to 20 rejected bytecode mutations,
three executed source mutations fail specifically for missing partial-copy
cleanup, skipped rows and stale offsets. Build/test entry point:
`tools/test_recipe_lab.py`; it runs automatically during package preflight.
The first cleanup mutation fixture did not compile because its replacement no
longer threw IOException; using a non-deleting IOException-capable file query
made it executable, after which the intended cleanup assertion rejected it.
The exact delivered ZIP passes a repeat run recorded in
`F:/Temp/recipe-lab-offline-dev23/final-checks.log`; no child test JVM remains.

Dev.23 helper SHA256:
`184445c2a22c9643ed007a2e2805e0813fb9a4509a55c737371c710b0bf9387d`.
Tester ZIP SHA256:
`c2dba9e5808dad523565f50b6a9df5c1d43c350ee68a314ad02c14264fd4d4f6`.
Native chooser interaction and the refactored adapter/paging integration remain
to be checked in Bitwig before treating dev.23 as host-accepted.
