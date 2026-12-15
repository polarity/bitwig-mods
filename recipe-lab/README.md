# Recipe Lab

Prerelease dev.26 targets Windows Bitwig Studio 6.1.7 and adds macOS preset picker support. Sweep and Low Pass Rhythm
support Live, In Place and New Track. Reverse Reverb supports New Track only;
Drum Recut supports In Place and New Track. Random FX Cuts and Apply Preset
support all three modes, within the limits below.
See [live validation](../docs/recipe-lab-validation.md)
for the tested package versions and remaining acceptance checks, and
[the product contract](../docs/recipe-lab.md) for future recipes.

Recipe Lab adds a native right side-panel tab using Patchbay's Panels framework.
The tab uses Polarity's own Patch recipe icon: three connected modules for input,
processing and result. The packaged monochrome SVG follows Bitwig's theme tint.
The Arranger, transport and device editor in FigCraft are host context only.
Open **Show Recipe Lab**, select an Arranger clip or a contiguous Time-tool range
on one track, choose a recipe and an output mode, then press Go.

## Filter recipes and output modes

All modes insert an owned Filter+ directly after the last root-chain instrument,
or first on an audio track, before retained audio effects. Its existing filter
slot is replaced through the native module-file operation with SVF bandpass for Sweep.
Cutoff moves logarithmically from 30 to 2000 Hz over the captured beat range;
on/off automation bypasses the recipe outside it. Existing fixed grids are not
structurally edited.

| Mode | Result |
| --- | --- |
| Live | Keep the editable owned device and its cutoff/on-off automation. |
| In Place | Render exactly at the owned recipe device output, excluding downstream user effects and mixer gain. Validate the WAV, split only at the selected boundaries, replace the inside fragments, and convert an instrument track to hybrid. Remove the owned device and both owned automation lanes in the same commit. Later notes and retained user effects remain. |
| New Track | Render the source post-fader, including its devices, gain and pan. Place the verified audio at the captured start on an empty, neutral audio track in the same parent group with the same output route. Mute only the selected source fragments and remove the temporary recipe device/lanes. |

In Place currently supports audio tracks and **Polymer first in the root chain,
with empty nested FX/Note FX slots**. Other instruments, Grid instruments,
pre-instrument processing and overlapping automation clips are refused before
insertion; use New Track where its checks allow it. New Track currently requires
inactive, unautomated sends because return-track sound is not included in its
print. It also refuses existing audio inputs/sidechains fed by the source's
track or device taps, including muted/disabled consumers: muting the original
would silence their trigger. This check repeats before rendering and commit.
Incoming sidechains on retained effects stay live with In Place and are baked
once with New Track; the tested Audio Sidechain/Tool case is recorded in validation.
Selections must be shorter than one hour. Launcher, disjoint ranges and
multiple source tracks are not supported.

## Rendering, verification and recovery

Native Bitwig rendering produces a unique 48 kHz mono/stereo float32 WAV. A
worker checks its container/chunk bounds, format, non-empty complete frames,
finite samples and duration (up to 2048 frames of native buffer rounding).
Silence is valid; these filter recipes do not run tail analysis. The native generated clip
retains exact beat placement and render metadata. Native render/clip playback
can differ by samples; sample-exact equivalence is not promised.

Source clips are not replaced or muted until the completed WAV passes checks.
Before commit, recheck project identity, source clip stamps, root device-chain
ownership, musical duration and the Undo token captured before verification.
The owned processor state is captured before deletion for Undo. State capture
has a 30-second timeout and late callbacks cannot commit after it. Preparation
and capture timeouts run on the document queue, serialized with native edits.

All modes freeze a source fingerprint before asynchronous module replacement.
Before writing automation, recheck affected clip geometry/mute/loop/note data,
audio source/offset/reverse/warp data and exact root-device identities/order.
A changed source stops with its edits intact, no recipe automation or render,
and the inserted Filter+ retained disabled. Selection changes alone keep the
original captured target. This is not a fingerprint of every native clip
expression, device parameter or routing property.

A failed synchronous commit rolls back through the same pending-Undo path as
Agent Bridge. A failed print attempts to remove owned automation and disable
its retained recipe device; the original clips remain. Use Cancel in Bitwig's
native bounce progress notification to stop rendering. Cleanup waits for native
completion; the sidebar then shows an explicit Cancelled state and permits a
fresh run. The disabled device and any partial WAV remain available for inspection.
Inspect native Undo if
cleanup itself fails. Cleanup failures are attached to the original error and
shown before the primary failure details; a failed document dispatch or cleanup
assertion also releases the executor with an Undo warning. WAV files are retained for recovery and referenced by
successful project clips. They live in the mod's preserved `renders` resource;
**collect and save project samples before moving a project**. Do not delete
referenced WAVs.

The complete run uses multiple native Undo steps: insert, slot replacement,
automation, then coordinated placement/source edit/cleanup. Undoing the last
commit restores the source and temporary editable recipe; further Undo steps
remove preparation. The operation is not one asynchronous Undo transaction.

A failed final placement can reconstruct deleted recipe objects during native
rollback. The executor resolves those replacements synchronously before failure
cleanup: every original root device must retain its identity and order, with
exactly one Filter+ in the recipe insertion slot and exactly one lane bound to
each owned parameter. Ambiguous recovery refuses cleanup and displays the Undo
warning. Existing devices are never identified by display name alone.

## Low Pass Rhythm

Choose **Eighth Pulse**, **Offbeat**, or **Two-Bar Accent** in the panel's Pattern
page. Patterns repeat in quarter-note beats from the selection start; the last
cycle truncates at its end. They do not stretch to fit. The eight-beat accent
pattern represents two bars in 4/4. SVF lowpass closes to 180 Hz, with open
frequencies varying from 2000 to 10000 Hz. The cutoff resets to 20000 Hz and
the owned processor bypasses at the end. All three output modes use the same
rendering, cleanup and routing guards described above.

Custom pattern editing, depth and swing controls remain future work; the
installed JSON is editable. Plans above 8192 cutoff points are refused before
insertion. Native beat-rounding collisions also refuse before insertion.

## Reverse Reverb

New Track only: the original source and later material remain audible and
unchanged. Capture the selected source post-fader (including its existing FX,
gain and pan; excluding group/return processing), then render that isolated
recording through stock Reverb at 100% wet using its factory settings. A muted,
uniquely named temporary audio track contains no later source events. The wet
render uses its explicit device-output tap and a bounded tail after input ends.

A Java worker validates the completed WAV, scans per-channel 40 ms RMS/peak
windows with 10 ms hops across the full remaining horizon, and requires a
500 ms quiet suffix after the last active window. Defaults are -60 dBFS RMS,
-50 dBFS peak, 100 ms kept margin, 5 ms edge fades and a 30 s tail budget.
Late reflections invalidate earlier quiet gaps. Silence and a tail still active
at the limit stop without placement. The **Tail analysis / View report** button
shows the measured horizon, last activity, channel summaries, paths and SHA256.
A `.report.txt` beside the wet WAV retains this report on disk.

After resolution, reverse a separate float32 WAV without changing channel order
or removing internal gaps. Place it on an empty neutral track in the same parent
and output route, ending exactly at the source entrance. Commit placement and
working-track removal together. Original clips are never split or muted.
Not enough room before beat zero stops the recipe. No automatic shortening.

This first adapter supports constant project tempo and selections up to 60 s;
the JSON tail budget is bounded to 60 s. Tempo automation is refused. Reverb uses its factory settings at fixed 100% wet. Numeric tail settings live
in `recipes/reverse-reverb.json`, without dedicated sliders. To extend a limited run, edit the budget, reload and run
again: this captures the current source afresh, unlike FigCraft's frozen-source
retry prototype. There is no automatic truncated-tail acceptance.

Failures retain the working WAVs and, if already created, the muted working
track with its owned Reverb disabled. Inspect the tail report or native Undo.
Cleanup failures display the existing Undo warning. Source/document/history
checks run across asynchronous stages; original devices are never inserted or
removed by this recipe. Successful deletion captures temporary device state for
Undo first. Source capture, temporary preparation and final placement are not
one asynchronous Undo transaction. Keep referenced output WAVs with the project.

## Drum Recut

Select audio on a track without an instrument. Choose Broken Beat (reorder),
Stutter & Rest (repeat/drop slots) or Reverse Fill (reverse the final four slots).
The installed data-only `recipes/drum-recut.json` declares the slice mappings.
Factory patterns have sixteen quarter-beat slots, repeat every four beats from
selection start, and use 3 ms fades at each slice edge. Select complete pattern
cycles, up to 60 seconds / 4096 slices, at constant project tempo. Numeric grid,
fades and mappings are editable in JSON; random variation/seed UI and partial
cycles remain planned. Rounding each absolute beat boundary prevents clock drift.

In Place captures **pre-FX**, recuts a separate verified WAV, then replaces only
the selected span. Existing track effects, gain, pan and automation process the
recut once; no recipe devices or lanes are inserted. New Track instead captures
**post-fader**, including retained track processing, then recuts that sound onto
a neutral device-free sibling with the original parent/output, muting only the
selected source fragments. Thus time-dependent retained FX are reapplied to
reordered input In Place, while New Track rearranges their already printed sound.
New Track inherits the existing inactive-send and outgoing-source-consumer guards.

Native export/WAV processing finish before any source edit. Original and recut
WAVs use unique paths and remain on disk. A native export ending slightly early
within WaveCheck's 2048-frame tolerance is zero-padded at missing source endpoints;
output duration is exact, with no last-sample repeat or time stretch. Final
placement and source replacement/muting share one native transaction and one
Undo step. Failures before commit leave the source untouched; a failed commit
uses the existing pending Undo rollback. Worker completion after its 30-second
timeout cannot place audio. Native render cancellation waits for engine completion.
Timeout and cancellation keep the originals and retain any working WAVs; their
status does not claim that a Filter+ was disabled, since Recut creates none.

## Random FX Cuts

Choose a stored **Seed 42** or **Seed 73** variation. The packaged recipe switches
between Filter+, Reverb, Chorus, Bit-8 and Flanger every 0.5 quarter-note beats,
up to 128 cuts. The final cut truncates at the selection end. The same seed,
pool and grid generate the same choices and bounded settings in every output
mode; this is schedule reproducibility, not a promise of sample-identical native
modulation or reverb renders.

An owned serial Chain sits before retained user FX. Hold automation enables one
child effect per cut, with the whole Chain bypassed outside the captured range.
Inside it, Chain gain is -6 dB for headroom; this is not a peak limiter.
Filter+ uses its factory lowpass with 18% resonance and 0 dB Heat drive. Wet mix,
reverb time and Flanger feedback are bounded. Bypass gates effect output; no
independent DSP state reset between cuts is promised. Printed audio ends at the
selection boundary and does not append a reverb tail.

Live keeps editable devices and automation. In Place taps the owned Chain before
retained user processing; New Track prints post-fader and mutes only the selected
source fragments. Both print modes remove the owned container and all its
automation in the placement commit, using the instrument/routing guards above.
Preparation is one native Undo step; printing adds a second commit step.

The generated schedule is retained as `renders/random-<uuid>.schedule.json`
before native edits and is visible under **Schedule / JSON** after insertion.
Edit `recipes/random-fx-cuts.json` and reload to change the pool, grid or stored
seeds. Allowed grids are 0.125, 0.25, 0.5, 1 or 2 beats; executable code and
unsupported parameters are rejected. Schedule files from failed runs may remain
for inspection.

## Apply Preset

Choose a local `.bwpreset` through **Choose local native FX preset**. The chooser
runs in a separate desktop JVM; Bitwig remains headless. Cancel keeps the previous
selection. File selection is session-local. A recipe may instead declare an
absolute `preset` path; **Reload recipe** selects that path again.

The initial adapter accepts **native audio effects only**, including nested
Chains, modulators and their parameter relationships, up to 64 devices and a
16 MiB input file. Instrument/note presets, plug-ins and all media references
(including embedded media) are refused. General plug-in/media dependency
resolution remains planned. A unique copy in `renders/preset-<uuid>.bwpreset`
is inspected before any project edits and retained for recovery.

Native file insertion loads that copy into a disabled owned Chain before
retained track FX. After completion, recheck source clips/root-device identities
and loaded native device type/count, then automate only the outer Chain's
on/off at the captured boundaries. The preset's internal gain, enabled state,
modulation and nested routing remain its own. There is no automatic loudness
normalization, randomization or appended tail.

Live keeps editable nested devices and bypass automation. In Place taps the
outer Chain before retained user FX; New Track prints post-fader and mutes only
selected source fragments. Both print modes remove the outer Chain, its nested
preset and the owned on/off lane during placement. Existing instrument/routing
guards apply. Insert container, native preset load, scope automation and print
commit are separate native Undo steps.

Preflight and native loading each have a 30-second bound. A failed/expired
preflight makes no project edits. A loading failure leaves the owned container
disabled. A late native insertion may finish inside that disabled container;
its expired callback cannot activate automation or begin printing. Source edits
during loading stop execution with those edits intact. Failed print recovery
uses the same strict Chain ownership resolution as Random FX Cuts.

JSON/report views offer fixed **Previous page**, **Next page** and **Back**
controls. Full content is shared between drawing and navigation. Wheel delivery
is separately diagnosed; explicit paging does not depend on it.

Dev.22 host validation covers the nested Chain fixture in all three modes,
Hybrid note In Place, complete native Undo restoration and instrument-preset
rejection without edits. The packaged regression also rejects the earlier
nullable preset backlink implementation. See the validation log for measured
audio, timeout/recovery probes and remaining acceptance cases.

Dev.23 hardens the offline boundaries. Input copies validate a bounded read
before creating their destination and remove partial output on write/close
failure. Existing files are protected with CREATE_NEW. The chooser's initial
path uses Base64/UTF-8 as well as its response, avoiding Windows native-codepage
loss. Its bounded output reader terminates flooding children immediately;
timeout and interrupted waits also stop the child process. The production
interaction timeout remains ten minutes.

Serialized and loaded device trees share the tested 1–64 native-audio-FX policy;
native extraction and actual audio still require host checks. JSON page offsets
clamp after content/window changes and page steps cannot skip rows in a short
viewport. This does not resolve native wheel delivery. Dev.23 is verified offline;
the recorded native acceptance above remains scoped to dev.22.

## Recipes and build checks

Sweep, Low Pass Rhythm, Reverse Reverb, Drum Recut and Random FX Cuts execute.
Apply Preset also executes within its native-only preflight limits. View steps/JSON and Reload recipe
access the installed data-only `recipes/sweep.json`, `recipes/low-pass-rhythm.json`
or `recipes/reverse-reverb.json` / `recipes/drum-recut.json` /
`recipes/random-fx-cuts.json` / `recipes/apply-preset.json`. File reads run outside the UI thread;
strict schema/operation validation rejects executable code and unsupported values.
The native executor is a typed allowlist, not a general scripting engine.

Use the [release workflow](../docs/releasing.md), `--mod recipe-lab`, stock
Windows Bitwig 6.1.7, JDK 25 and Patchbay 0.36.0-dev.17. Build preflight runs
22 Sweep and 36 rhythm contract/planning checks, nine WAV validation checks and twelve status/cancellation
regression checks, reverse-tail/media/contract checks, plus 30 timeout/recovery, 11 rollback-ownership and 10 preparation-guard checks
against the packaged helper, plus 34 recut contract/sample tests and 23 seeded FX
schedule/schema checks and 14 preset contract/path/staging checks, then package
import, checksums, availability and offline preparation.
The finished helper also passes 12 Reverse adapter bytecode contracts and six
negative mutation checks before the pure tests. They inspect resolved native
track-removal overloads/order, transaction placement, guarded report publication,
expired-worker termination, captured-state timeout and pending-callback recovery.
The checker follows packaged lambda bootstrap targets rather than source text
or compiler-generated lambda numbering. It is intentionally bounded to the
Windows 6.1.7 adapter; native Undo, focus, routing/audio behavior and source
closure still require host tests. Pre-dev.18 packages can be rejected by these
new checks even if their historical pure tests passed.
Nine additional Recut bytecode contracts and four negative mutations guard
the 30-second worker timeout, pending document callbacks, native cancel handler,
transactional placement and the ordering of source muting and success completion.
One additional packaged FX contract guards the named-slot traversal required by
native Chain; its negative mutation and the actual earlier broken helper are
rejected. It is a regression tripwire, not a substitute for host device and Undo
checks.
Dev.23 adds 23 file/policy assertions, 26 real-child IPC assertions (also run
against Bitwig's bundled JVM when available), and 1,781 paging assertions.
Six preset adapter contracts and three IPC/paging binding contracts reject nine
bytecode mutations. Three executed source mutations separately prove detection
of missing partial-file cleanup, skipped short-viewport rows and stale offsets.
`tools/test_recipe_lab.py` repeats the packaged checks with `--package`,
`--bitwig-bin` and `--jdk-bin`. Live evidence and untested cases are maintained in
[the validation record](../docs/recipe-lab-validation.md).


### Host fault probe

`tools/stage_recipe_lab_fault_probe.py <new-temporary-directory>` copies the
current mod and build tools into a separate test workspace. Build there with
the usual release command; its version receives a `-qa.1` suffix and is a host-test artifact.
Only that copy adds a probe reading `renders/qa-case.txt`: `prepare` delays
native module completion by 32 seconds, `capture` delays captured state by
32 seconds, and `cleanup` fails the print then throws after removing the first
owned automation lane inside the native cleanup transaction. `none` disables
injection. `place-in-place` throws after In Place inserts its rendered clip;
`place-new-track` throws after the new track is routed and populated;
`place-muted` throws after the first original fragment is muted. Placement probes
hold captured-state delivery and failure-cleanup dispatch for 15 seconds each,
allowing read-only comparison immediately before commit and after rollback.
Native timeouts remain 30 seconds. Restore the normal package after
testing. Production ZIPs contain neither the probe class nor its switches.
`edit-prepare` holds the module-completion callback for 15 seconds to test edits
and selection changes before recipe automation begins.

Reverse-specific modes: `reverse-capture` holds captured-state delivery for
32 seconds; `reverse-worker` holds the analysis worker for 32 seconds.
`reverse-hold` holds captured state for 15 seconds for focus/tab tests.
`reverse-place` throws after destination placement and the first working-track
removal, inside the final transaction. `reverse-cleanup` adds a second failure
after recovery disables Reverb, inside that recovery transaction. Recovery
failure is reported explicitly; the original muted working track may retain an
enabled Reverb until inspected or undone. Late worker reports use the same
document-queue pending-run guard as placement; completed disk reports may remain
available after timeout, but expired work cannot replace a newer panel report.

Recut-specific modes: `recut-worker-path` and `recut-worker-audio` hold the
respective worker for 32 seconds against its unchanged 30-second timeout.
`recut-cancel` invokes the same native progress Cancel handler immediately after
render start, then observes the real engine completion callback. It is an
automatic cancellation probe, not a physical click on the notification.
`recut-place-before-audio` throws after source removal or destination creation;
`recut-place-audio` throws inside the shared placement helper after adding the
audio clip; `recut-place-muted` throws after the first original fragment is muted.
All placement probes throw inside the final native transaction.

Preset-specific modes: `preset-preflight` holds the immutable-input worker for
32 seconds; `preset-load` holds native insertion completion for 32 seconds.
Each exceeds its production 30-second bound. The shared `place-in-place` and
`place-muted` probes also exercise preset-container ownership after rollback.
