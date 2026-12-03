# Recipe Lab

Status: Development implementation for Windows Bitwig Studio 6.1.7. Sweep and Low Pass Rhythm
support Live, In Place and New Track. Reverse Reverb supports New Track only. See [live validation](../docs/recipe-lab-validation.md)
for the tested package versions and remaining acceptance checks, and
[the product contract](../docs/recipe-lab.md) for future recipes.

Recipe Lab adds a native right side-panel tab using Patchbay's Panels framework.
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

## Recipes and build checks

Sweep, Low Pass Rhythm and Reverse Reverb execute. Drum Recut, Random FX Cuts
and Apply Preset remain planned. View steps/JSON and Reload recipe
access the installed data-only `recipes/sweep.json`, `recipes/low-pass-rhythm.json`
or `recipes/reverse-reverb.json`. File reads run outside the UI thread;
strict schema/operation validation rejects executable code and unsupported values.
The native executor is a typed allowlist, not a general scripting engine.

Use the [release workflow](../docs/releasing.md), `--mod recipe-lab`, stock
Windows Bitwig 6.1.7, JDK 25 and Patchbay 0.36.0-dev.17. Build preflight runs
22 Sweep and 36 rhythm contract/planning checks, nine WAV validation checks and eight status/cancellation
regression checks, reverse-tail/media/contract checks, plus 30 timeout/recovery, 11 rollback-ownership and 10 preparation-guard checks
against the packaged helper, then package import, checksums, availability and offline preparation.
The finished helper also passes 12 Reverse adapter bytecode contracts and six
negative mutation checks before the pure tests. They inspect resolved native
track-removal overloads/order, transaction placement, guarded report publication,
expired-worker termination, captured-state timeout and pending-callback recovery.
The checker follows packaged lambda bootstrap targets rather than source text
or compiler-generated lambda numbering. It is intentionally bounded to the
Windows 6.1.7 adapter; native Undo, focus, routing/audio behavior and source
closure still require host tests. Pre-dev.18 packages can be rejected by these
new checks even if their historical pure tests passed.
`tools/test_recipe_lab.py` repeats the packaged checks with `--package`,
`--bitwig-bin` and `--jdk-bin`. Live evidence and untested cases are maintained in
[the validation record](../docs/recipe-lab-validation.md).


### Host fault probe

`tools/stage_recipe_lab_fault_probe.py <new-temporary-directory>` copies the
current mod and build tools into a separate test workspace. Build there with
the usual release command; its `dev.18-qa.1` package is a host-test artifact.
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
