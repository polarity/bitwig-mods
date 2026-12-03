# Recipe Lab

Status: Product contract and FigCraft specification. Implementation started on 2026-12-03; see [current implementation and validation](../recipe-lab/README.md). Planned behavior below must not be read as a claim of implemented support.

Purpose: Turn repeatable production edits into editable, context-aware recipes.
Working name: **Recipe Lab**; naming and visual direction remain open for review.

## Contents

- [Scope and feasibility](#scope-and-feasibility)
- [Architecture](#architecture)
- [Technical feasibility review](#technical-feasibility-review)
- [Context and execution](#context-and-execution)
- [Output modes](#output-modes)
- [In Place signal-path review](#in-place-signal-path-review)
- [Recipe library](#recipe-library)
- [Reverse reverb example](#reverse-reverb-example)
- [Offline WAV processing](recipe-lab-audio.md)
- [Text recipe format](#text-recipe-format)
- [Authoring and recording](#authoring-and-recording)
- [Design specification](#design-specification)
- [Implementation gates](#implementation-gates)

## Scope and feasibility

Implementation scope confirmed on 2026-12-03: **only the native Recipe Lab side
pane**. The Arranger, transport and tracks in FigCraft are host context and are
not reimplemented. Sweep and Low Pass Rhythm now have native Live, In Place and New Track operations,
with pre-existing-FX insertion, a custom In Place render junction, completed-WAV
validation and coordinated source-edit/recipe-cleanup commits. Full asynchronous
single-step Undo for effect recipes and the remaining recipes remain planned. Reverse Reverb now has a
New Track adapter with isolated post-fader capture, completed-WAV tail analysis
and a separate reversed lead-in; the original source is preserved. Drum Recut has
a bounded In Place/New Track adapter with completed-WAV grid processing and a
native pattern picker. Random FX Cuts adds stored seeds, bounded native effect
settings, a retained JSON schedule and all three output modes; see its
[implementation limits](../recipe-lab/README.md#random-fx-cuts). Apply Preset now
has a bounded native-only adapter with a real local file chooser, detached
preflight and scoped owned Chain; plug-in/media dependency resolution remains
planned. See [its limits](../recipe-lab/README.md#apply-preset).
In Place recuts pre-FX input so retained processing runs
once; New Track recuts post-fader audio on a neutral sibling. The [implementation
README](../recipe-lab/README.md) owns supported instrument/routing limits; the
[live validation record](recipe-lab-validation.md) distinguishes measured behavior
from remaining acceptance work.

Confirmed brief: a library of reusable actions for selected audio/note clips or
time ranges; device insertion, automation, bounce and placement; text authoring
by people and AI; an editable FigCraft concept before implementation.

Agreed architecture: a Patchbay mod with native Bitwig operations, a deterministic
recipe executor, and text recipes plus a sidebar. See [Architecture](#architecture)
for responsibilities, Agent Bridge reuse and the remaining packaging decision.

| Capability | Repository evidence | Remaining proof |
| --- | --- | --- |
| Create tracks, devices and parameter automation | [Agent Bridge](../agent-bridge/README.md#project-tools), [coverage](../agent-bridge/COVERAGE.md), DE/AT areas | Validate the composed recipe with supported stock devices |
| Bounce clips to new audio tracks | Agent Bridge `clip_bounce`, AU-09 | Include silent tail, exact tap and selection boundaries in this workflow |
| Reverse audio and set fades | AU-07 / AU-05 | Coverage is partial; live render, Undo and reopen need proof |
| Read the user's active clip/time selection | Existing selection consumers and native 6.1.7 accessors; see [review](#clip-and-time-tool-selection) | Recipe-specific context adapter, active selection-kind handling and focus-change validation; Agent Bridge UI-01 still has no public selection-read tool |
| Host a compact native panel | Production Logger already adds an independent browser-side tab; see [review](#right-sidebar) | Recipe-specific widget, profile/layout compatibility and custom styling need live validation |
| One Undo across rendering and cleanup | PR-05 covers some grouped edits | Async bounce cannot be assumed to join one native transaction |
| Record arbitrary user actions | No general semantic recorder established | Later, supported operations only; do not promise complete DAW recording |

This is technically plausible as a mod. A device alone is a poor primary host
for document-level edits. The design is a target, not a claim that Patchbay
already exposes every needed UI surface.

External reference: [Ghost Producer](https://morsbeats.com/products/ghost-producer)
describes authored effect workflows using stock Live effects, including reverse
reverb, and editable devices left in the set. This proposal develops independent
Bitwig workflows; effect names do not specify Mors Beats' internal algorithms.
Patchbay's [SDK](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/README.md)
and [framework rules](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/frameworks.md)
require framework use where an integration exists.

## Architecture

Confirmed direction: three layers separate reusable native editing capabilities,
workflow execution and recipe authoring/presentation. Operation names, internal
types and module packaging below are proposals, not existing public interfaces.

```mermaid
flowchart TD
    Files[Versioned YAML / JSON recipes] --> Executor[Recipe executor]
    Sidebar[Recipe Lab sidebar] --> Executor
    Executor --> Operations[Native Bitwig operations]
    Bridge[Agent Bridge requests] --> Operations
    Operations --> Bitwig[Bitwig document model and native jobs]
    Author[Human or AI author] --> Files
```

The Bridge arrow describes the intended reuse boundary; the current Bridge has
not been migrated to a shared module. Local recipe execution needs neither an
AI service nor an MCP round trip back into Bitwig.

### Native Bitwig operations

Use the same approach as [Agent Bridge](../agent-bridge/README.md#project-tools):
call Bitwig's internal Java document functions and native render/edit jobs from
the Patchbay mod. This layer owns version-specific class/member bindings,
native object resolution, UI-thread document access and job-completion handling.
Use Patchbay's frameworks for the surfaces they cover. Recipes never name
obfuscated Bitwig classes or implement their own mouse/keyboard replay.

Proposed operation families include:

| Family | Example responsibilities |
| --- | --- |
| Selection/context | Read clip or Time-Tool context; resolve project/window ownership and source interval |
| Devices/presets | Insert an owned device, configure its filter mode, resolve/load nested FX presets, remove owned devices |
| Parameters/automation | Resolve stable parameter aliases, set typed values/units, write curves and stepped bypass boundaries |
| Clips/audio | Split at selection edges, reverse/slice audio, set fades, replace selected material or mute the corresponding source pieces |
| Rendering | Resolve an explicit signal junction, start a native job, observe completion and read back rendered media |

Optional [offline WAV adapters](recipe-lab-audio.md#executor-integration) extend
the operation registry with file analysis/transforms. They run as workers under
the same executor; native document edits remain inside Bitwig. Backend/tool
selection does not add another workflow engine or alter the three-layer design.

Keep the operation registry typed and capability-aware: reject unsupported device
bindings, render taps or track topologies before edits where possible. Native
operations return structured results such as affected object references, media
references, completion state and errors. References belong to the current project
and session; recipe files store symbolic references to step results instead.
File access, heavy inspection and waiting must not block Bitwig's UI thread.

### Recipe executor

The executor interprets the allowlisted steps and owns their order, dependencies,
parameters and supported output modes. It does not interpret natural-language
instructions while editing a project or expose arbitrary Java/shell execution.

Its proposed lifecycle is:

1. Parse and validate the schema, operation names, types and step references.
2. Read and freeze source context, parameter values, selected mode and any seed.
3. Build a plan; check capabilities, dependencies and the intended signal path.
4. Execute steps in dependency order, explicitly waiting for native async jobs.
5. Verify the prepared result and commit the mode-specific source changes.
6. Remove owned temporary work, retain recovery information and report success.

Live keeps its editable devices/automation. In Place and New Track follow
[Output modes](#output-modes), including the mandatory removal of recipe FX after
a successful print. The [In Place signal-path review](#in-place-signal-path-review)
defines the rendering constraint; a generic output finisher must not assume that
Pre-Fader plus device deletion avoids double processing.

The executor is a state machine across renders, not one assumed synchronous
transaction. It owns the run journal, source before-images, safe cancellation,
error reporting and recovery rules in RL-05 through RL-07. Never blindly retry
an uncertain pending render or promise a single Undo step without verification.

### Text recipes and sidebar

The versioned [text recipe format](#text-recipe-format) declares identity,
compatible inputs, parameter definitions, supported modes, steps, result checks
and cleanup/source policies. Store beat-based patterns, explicit time units,
seed values and preset references as data. Stable aliases such as
`stock.filter_plus` resolve through the native adapter.

The sidebar lists recipes, displays the captured context, offers meaningful
parameters/modes and submits a run request to the executor. It displays the
executor's plan, progress and errors; it does not duplicate editing logic.
The Source Editor presents the same recipe definition the executor consumes.
Human and AI authors use the same schema and validation path.

A new recipe normally requires only a text file when all required operations
already exist. A genuinely new capability requires a deliberate native-layer
extension and its own validation. A semantic recorder, if added later, produces
the same recipe format; it is another authoring input rather than another engine.

### Reuse and delivery boundary

Agent Bridge handles external individual requests; Recipe Lab composes local
saved workflows. Reuse suitable Bridge editing/rendering primitives rather than
building a second independent Bitwig backend or routing local recipe steps
through the MCP/JSON transport. Preserve existing Bridge behavior and contracts.

Open implementation decision: extract a shared Java operations library, or
initially reuse bounded components behind an adapter before extracting the
common module. Choose after inspecting dependency/lifecycle boundaries. This
concept does not authorize an Agent Bridge refactor or packaging changes.

Later validation should exercise the recipe parser/planner without a live
project where possible, then verify native adapters and complete workflows in
disposable live material. A text recipe, a valid plan and a successful native
operation are separate evidence levels; none alone establishes a correct sound.

## Technical feasibility review

Status: Initial offline source and installed-JAR review on 2026-12-02. Native
implementation and targeted live checks followed on 2026-12-03; see the
[validation record](recipe-lab-validation.md) for what is now proven and what
remains open. The original review itself did not modify Bitwig.

### Right sidebar

**Finding: technically feasible, with an existing independent-tab precedent in
this repository.** [ProductionLoggerPanels.java](../production-logger/src/com/bitwig/mods/productionlogger/ProductionLoggerPanels.java)
registers a `bml.panels.LayoutPolicy`, locates the side-panel tab group containing
the Browser panel and adds a `ProductionLoggerPanelNode`. That node supplies its
own native panel widget, label, icon, bottom-bar button and toggle behavior.
See [ProductionLoggerPanelNode.java](../production-logger/src/com/bitwig/mods/productionlogger/ProductionLoggerPanelNode.java)
and the [user-facing description](../production-logger/README.md#project-journal).
The mod targets Windows Bitwig 6.1.7 and requires Panel Management Framework
0.3.0-dev.8 or later. This review inspected its source, not a fresh live run.

Recommended proposal: use the same framework-mediated layout integration to
offer a **Recipe Lab tab alongside Browser, Project, Studio and Mappings**.
Opening it shows Recipe Lab in the side group's existing space; the other tabs
remain available. This is a whole-window production tool, not a track device.
It does not imply a second column visible simultaneously with the Browser.

Two distinct framework routes must not be confused:

- `Panels.view(...).content(...)` alone normally adds a lower-panel tab; it does
  not automatically create a right-side tab. A layout policy plus a native side
  node is the existing local precedent.
- Browser Framework `View.content(...)` can replace the Browser's content with a
  custom widget. [SampleClusters.java](../sample-clusters/src/com/bitwig/mods/sampleclusters/SampleClusters.java)
  already uses it, but the framework chooses one browser view through Settings.
  It is a workable alternative with a different switching workflow, rather than
  the recommended independent Recipe Lab tab.

The tab follows the host layout: mods such as Choose Sides can move that group
left, and some profiles combine Inspector and Browser. The implementation must
detect unsupported/custom layouts and provide an explicit fallback. The mockup's
416 px width and exact colors remain a design target; custom native painting is
possible, but resize, DPI, theme and keyboard behavior need a later live check.

### Clip and Time-Tool selection

**Finding: native access is technically feasible.** Selected document objects,
their bounds and a time-selection interval are represented separately. A usable
adapter must inspect the selection kind and editor context, not merely read two
numbers or the currently visible clip.

Evidence inspected:

- [ExternalAudioEditor.java](../external-audio-editor/src/com/bitwig/mods/externalaudio/ExternalAudioEditor.java)
  reads the Clip Inspector's selected objects with `clips.Scv().bJ_()` and reads
  again on click. This is an existing concrete clip-selection consumer, distinct
  from listing every clip in the project.
- Patchbay Actions and Menus exposes `ActionContext.selection()` for selection
  context menus, including `arranger_clip` and `arranger_clip_time_selection`.
  Its toolbar/shortcut invocation does not guarantee that payload. A sidebar
  button therefore needs its own context adapter rather than assuming it will
  receive a menu's selection automatically.
- Upstream `drag-selection-follows-content` distinguishes selected events' bounds
  from time-selection bounds. Its 6.1.4 model `iGx` maps to `YLc` in 6.1.7.
  Offline inspection confirmed the inherited time getters `Bqk()` / `scr()` and
  separate item-bound getters `jzF()` / `gIs()` on `jMW`. `GRp.MgQ()` (inherited
  from `hAB`) exposes selected objects; `bju.unz()` exposes the underlying
  selection. These are native Java model access paths, not mouse coordinates.
- Upstream `add-automation-points` already observes range changes, activation and
  lane context for automation time selections. This supports the watcher pattern;
  it does not by itself prove an Arranger clip-lane adapter or safe focus handoff.

Live implementation correction, 2026-12-03: an explicit Arranger Time-tool
selection is exposed through `bju.unz()` as the separate `hmr` lane/range model,
not the clip `YLc` model. The adapter verifies its identity against
`YLc.S1Z()`, reads its `scr()` / `ZRB()` bounds and selected clip lanes, and
checks the handler kind. `YLc.Wtv()` can be null when no clips are selected;
its cached bounds are not proof of an explicit Time-tool source. Dev.4 passed
the live 5–7-beat partial-range test after this correction. See
[the validation record](recipe-lab-validation.md).

The installed stock Windows JAR matched Patchbay's 6.1.7 target SHA-256. Its
6.1.4-to-6.1.7 map confirmed `iGx â†’ YLc`, `big â†’ bju`, `ICh â†’ GRp` and
`aYp â†’ aZJ`; `javap` confirmed the relevant native signatures. Obfuscated names
are version-specific research identifiers, not a proposed public recipe API.

Proposed context handling: retain the last valid **source editor** per project
and window while the user operates Recipe Lab. Update from genuine source
selection changes; do not treat Recipe Lab's own controls as a new source.
Distinguish an explicit time selection from bounds accompanying a clip selection.
Capture object identity, source tracks, view and interval together on the UI
thread; revalidate on Run. Clear on project close/change and on explicit source
deselection. Reject ambiguous tracks and wrong editor kinds rather than silently
using an old selection. Do not copy upstream process-global range variables as
the multi-window ownership model.

Live checks cover audio/note clip sources, a partial Time-tool range, sidebar
focus, multi-track/disjoint rejection and project reload. The subsequent
[window checks](recipe-lab-validation.md#dual-display-ownership-and-project-tabs)
cover separate Arranger/mixer Lab cards, changing mixer focus during preparation
and switching project tabs during Live and New Track runs. Captured runs stay
with the original document; a tab switch does not cancel them.

Remaining acceptance includes silence-only ranges, all deselection routes,
source deletion, reverse-direction drags, source-project closure and concurrent
runs from arbitrary Arranger-capable windows. Compact-window scrolling has an
[open usability finding](recipe-lab-validation.md#small-window-finding).
Arranger and clip-editor time coordinates must remain distinct; V1's single-track
Arranger scope avoids implicit conversions. The adapter should return the
observed context without editing it. See [results](recipe-lab-validation.md).

## Context and execution

| ID | Proposed behavior |
| --- | --- |
| RL-01 | Show the current project, source track, selection kind, interval and duration. An explicit time range takes priority over clip bounds. V1 accepts exactly one Arranger source track and one contiguous range; ambiguous, multi-track or Launcher contexts explain why Run is unavailable. A selected note clip is rendered through its instrument before audio-only operations. |
| RL-02 | Refresh context while idle. At Run, resolve and freeze project identity, document revision, source IDs, boundaries, tempo map and parameters. Revalidate before the first edit. Switching projects or changing the source invalidates the plan; never retarget an in-flight job to the new selection. |
| RL-03 | Recipe cards explain compatible inputs and output. Run performs validation and executes directly when compatible. The optional Steps view explains devices, automation and rendering before the user runs it. Validation is not an audio audition. |
| RL-04 | Offer Live, In Place and New Track according to the recipe capability matrix. Never silently substitute a mode. Live retains editable devices and automation; In Place replaces only the selected interval with rendered audio; New Track renders to a new track and mutes only the matching source interval after verification. Reverse Reverb is New Track only and preserves the source entrance. |
| RL-05 | Progress reflects real completed operations and render state; no fabricated percentage. Prevent duplicate runs. Cancel waits for a safe boundary, stops subsequent steps, and reports any artifacts that remain. |
| RL-06 | Create tagged temporary objects and retain a run journal. Verify render completion, readable non-empty audio, expected duration and final placement before deleting temporary devices/tracks owned by that run. Never delete existing source devices. Failure retains recoverable media and offers Retry only after state inspection. |
| RL-07 | Advertise one-step Undo only after it is proven across async rendering. Otherwise a verified result-revert action restores journaled source content, splits and mute state and removes run-owned artifacts, with conflict detection if anything changed afterwards. Retain the necessary source before-images for In Place and New Track. Never issue an arbitrary number of native Undo commands. Render files can remain on disk after project undo. |
| RL-08 | Timing uses quarter-note beats, including under meter changes. Bars convert using the local meter map. Automation curves use normalized positions in [0,1] mapped to the frozen interval, with explicit interpolation and parameter units. Milliseconds/seconds remain explicit for acoustic decay and fades. A tempo map controls beat-to-second rendering. Existing WAV output does not regenerate automatically after later tempo edits; a future re-run can. |
| RL-09 | No hidden randomness. Randomized recipes store a seed. A repeated run uses fresh object IDs but the same settings, source bounds and seed; plugin randomness can still prevent sample-identical audio. |

## Output modes

Confirmed scope: select clips by clicking or mark a range with the Time Tool,
choose a recipe, then choose a supported output mode. Device effects are
track-scoped: the adapter must confine their audible influence to the selected
interval rather than pretending a Bitwig device belongs to an individual clip.
V1 retains the single Arranger track restriction. Several clips on that track
may be processed when they form one explicitly defined range; disjoint selections
require a later explicit per-clip policy and must not silently include the gaps.

| Mode | Required outcome |
| --- | --- |
| Live | Insert the owned FX chain and write native automation. Keep both editable. Owned effects are bypassed before the interval, active within it, and bypassed at its end. Preserve existing source devices and automation. |
| In Place | Render the chosen interval with the recipe's devices and automation. Split crossing clips at both boundaries and replace only that span with audio, using hybrid-track behavior where needed. Original notes/audio before and after the span continue. Commit the replacement only after media and placement checks succeed. |
| New Track | Render onto a new audio track at the same time position. Split crossing source clips at the interval boundaries and mute only the source pieces represented by the result, after verification. Content outside the selection stays untouched. |

**Reverse Reverb exception:** New Track means a wet reversed lead-in ending at
the selection start. The original source entrance stays audible; muting it would
remove the sound the lead-in anticipates. Muting material after the source range
is a temporary render-isolation operation, never a permanent project edit.

**Render boundaries:** use exact selection length for hard FX cuts. Recipes with
reverb or delay can declare a tail policy; a later user-facing control can choose
Trim to Selection or Keep Tail. Tail overlap with subsequent source material must
be explicit. A muted source interval never silently expands into later clips.

**Signal path:** specify the render tap and bake each stage exactly once. An
In Place print on a hybrid track must not pass through already-baked source FX
or the recipe chain again. Preserve instrument behavior for later notes. This
routing contract has an [offline feasibility review](#in-place-signal-path-review)
and still requires a live audio check. Recipe capability alone does not establish
compatibility with every source track topology.

A successful print removes only run-owned temporary devices, automation and
working tracks after checking the result. Existing source FX remain. Record
source edits and recovery references before replacing/muting material. A failed
render does not commit source replacement or source muting.

## In Place signal-path review

Status: Initial offline review on 2026-12-02; native Sweep implementation and
targeted live checks followed on 2026-12-03. See the [validation record](recipe-lab-validation.md). Confirmed instruction:
**remove every Recipe Lab effect and its owned automation after a successful
In Place print**. This cleanup is mandatory, not an optional CPU-saving mode.
Keep the original instrument and existing user effects needed by later material.

### What hybrid playback does

Bitwig supports replacing note material with rendered audio while other note
clips continue on the same hybrid track. Its device chain remains; ordinary
instruments pass incoming audio through. A hybrid track is therefore a suitable
container, but is not a general mechanism for skipping effects already baked
into a WAV. Grid and unusual device/routing configurations require explicit
compatibility checks. Sources: [Bounce and hybrid tracks](https://www.bitwig.com/userguide/latest/bouncing_to_audio/)
and [Grid thru behavior](https://www.bitwig.com/userguide/latest/special_connections/).

The official source definitions distinguish Pre-FX (instrument output),
Pre-Fader (after the device chain), Post-Fader (also includes track gain) and
Custom (an internal signal junction). See [Bounce source points](https://www.bitwig.com/userguide/latest/bouncing_to_audio/).
For audio clips, Pre-FX consolidates the audio rather than printing subsequent
track FX; see [Clip Functions](https://www.bitwig.com/userguide/latest/clip_menu_functions/).

### Why deleting only the recipe can be insufficient

Let `S` be the source/instrument output, `R` the recipe processing and `E` the
existing track FX. If the track is `S -> E -> R` and a Pre-Fader bounce prints
`R(E(S))`, deleting `R` leaves playback through `E` again: `E(R(E(S)))`.
With an existing -6 dB Tool, the retained Tool can attenuate an already-attenuated
print by another 6 dB. Nonlinear effects, delays and reverb change more than gain.
Post-Fader can additionally bake track gain, which playback applies again.

These are signal-flow deductions, not a measured live result. The existing
`test_clip_render` checks native render taps, replacement media and history; it
does not establish a null match after recipe cleanup with retained existing FX.

### Proposed clean path

For a compatible ordinary source chain, place the owned recipe **immediately
after the source instrument and before existing audio FX** (for an audio source,
before the retained FX). Use that same processing stage for all three modes.

```text
Before:  source/instrument -> recipe -> existing FX -> track fader
Print:   source/instrument -> recipe -> [render here]
After:   printed audio -------------> existing FX -> track fader
Later:   original notes -> instrument -> existing FX -> track fader
```

Render the source plus recipe once, excluding retained downstream FX and fader.
Remove the owned recipe devices and automation after verification; insert the
printed clip only within the selection. Existing downstream FX then process
the print once, and remain available to subsequent original notes. This can
preserve the intended Live signal path without bypass automation on user FX.
Do not silently move a recipe from after existing FX to before them when changing
mode: effect order changes the sound. This common insertion stage is a proposal
requiring review, not a previously agreed device-order preference.

Native feasibility evidence in the stock Windows 6.1.7 JAR:

- `PKG(SMn, double, double, ee, File)` accepts an explicit render junction.
  `ZIS.Gef(rll)` uses that junction when present, otherwise the track render tap.
- `rll.beI(PiT)` resolves Custom through `PiT.Zzg().n1g()`; `bjq.n1g()` can return
  a device output. A device-specific render tap is therefore a concrete native
  path rather than an invented public API.
- `EmB` / `ZIS.beI(OaR)` builds and places an ordinary rendered audio clip.
  The inspected replacement path does not establish a per-clip downstream-FX
  skip mechanism; do not rely on one.
- [NativeClipRender.java](../agent-bridge/src/com/bitwig/mods/agentbridge/NativeClipRender.java)
  currently exposes only `pre_fx`, `pre_fader` and `post_fader`. Its existing
  native In Place job replaces source clips before the bridge completion
  readback. A verified render followed by coordinated source replacement and
  recipe removal needs a dedicated finishing path; a later cleanup callback
  alone must not expose an audible intermediate state.

The installed JAR matched Patchbay's 6.1.7 target hash. `javap` verified the
explicit-junction constructor, render-source selection and native replacement
path. No classes were extracted or modified. A temporary working-track render
using captured Pre-FX source plus only the recipe is another proposed route;
its output would likewise return before retained source FX. It also needs live
validation and must reproduce automation timing and source state.

### Limits and later acceptance checks

Do not promise universal compatibility. Audio FX before the primary instrument,
nonstandard audio-thru, multi-output instruments, Grid routing, sidechains,
feedback, notes crossing selection edges, release tails and existing shared
automation can require a different render plan or an unavailable In Place state.
Never delete user FX or bypass them globally to conceal a doubled print.

Render to a working result first, verify it, then coordinate source replacement
and owned-device/automation removal as one final edit where the native document
transaction permits it. Preserve recovery data. Do not equate render completion
with atomic audible cleanup or one-step Undo without testing those separately.

Later live validation should use disposable material in Robert's normal
Patchbay setup, with no implementation changes needed merely to inspect the
existing behavior. Compare a deterministic reference render and the finished
In Place playback, including a non-unity source fader and an existing Tool/EQ,
then a time-varying/nonlinear retained FX example. Check: no doubled gain/FX,
recipe devices and owned automation removed, existing device identities/order
preserved, matching selection boundaries, later MIDI still playing, no transient
double pass during commit, and Undo/Redo plus save/reopen. The complete comparison
has not been run; this review establishes a source-backed design, not an audio
equivalence measurement.

## Recipe library

The following six recipes reflect Robert's requested first library. Additional
ideas below are candidates, not an implementation commitment. UI names and mode
labels are English; recipe definitions use stable machine-readable identifiers.

| Recipe | Live | In Place | New Track | Input / core behavior |
| --- | --- | --- | --- | --- |
| Sweep | Yes | Yes | Yes | Audio or note source; Filter+ SVF Bandpass, Cutoff 30 Hz to 2000 Hz across the selection, then bypass |
| Reverse Reverb | No | No | Yes | Isolate source, render wet reverb including its tail, reverse wet audio, align before the source entrance |
| Low Pass Rhythm | Yes | Yes | Yes | Filter+ low-pass with a tempo-synced automation pattern; store several named patterns |
| Drum Recut | No | Yes | Yes | Audio loop; grid slices reordered/repeated/rested into a break pattern; optional per-slice reverse |
| Random FX Cuts | Yes | Yes | Yes | Short passages with seeded random filter, reverb, chorus, bitcrusher or flanger choices/settings |
| Apply Preset | Yes | Yes | Yes | Load a user-selected Bitwig FX preset, including nested chains, and restrict it to the selection |

### Sweep

Insert an owned Filter+, select its SVF Bandpass and automate Cutoff from
30 Hz at the selection start to 2000 Hz at the end. Write explicit stepped
bypass automation: bypassed before the selection, active at its start, bypassed
at its end. Do not interpolate a bypass toggle. Keep the final cutoff endpoint
even though the device is bypassed immediately afterwards.

Proposed curve default: a perceptually even sweep in log-frequency space;
interpolation remains an explicit recipe setting. Do not automate someone else's
Filter+ or overwrite an existing parameter lane. If several source clips share
the selected span, use one range-scoped effect chain rather than one unnecessary
Filter+ per clip. On printed output, include the automation in the render and
remove the owned temporary chain after successful verification.

### Low Pass Rhythm

Implemented in dev.15 with the three named patterns and all three output modes;
see [supported behavior](../recipe-lab/README.md#low-pass-rhythm) and
[host checks](recipe-lab-validation.md#low-pass-rhythm--dev15). The native picker
opens a page inside the sidebar; the prototype uses an overlay. Depth, swing
and custom pattern editing below remain proposals.

Use Filter+ low-pass with named, editable musical patterns such as Eighth Pulse,
Offbeat and Two-Bar Accent. Pattern steps carry beat offsets and cutoff values,
with optional depth, swing and phase. The pattern repeats at its musical rate
and clips to the selection; extending the selection does not stretch an eighth
note into a quarter note. Reset/open the cutoff and bypass at the boundary as
declared. A library may contain many patterns under this one recipe.

### Drum Recut

Implemented subset in dev.19: audio clips on tracks without instruments,
constant tempo, full four-beat factory-pattern cycles, up to 60 seconds/4096
slices. Broken Beat, Stutter & Rest and Reverse Fill are reproducible mappings;
JSON supplies grid, fades and mappings. The native picker is a sidebar page.
Seeded variation, partial-cycle behavior and broader source support below remain
proposals. Native In Place prints before retained track FX, while New Track
rearranges post-fader captured audio. The [implementation README](../recipe-lab/README.md#drum-recut)
owns the exact signal-path and routing limitations.

Slice the selected audio at the requested beat grid (for example 1/16), preserving
source offsets, tempo and total selection length. A named pattern maps output
slots to source slices, repetitions or rests; optional reverse belongs to the
slice. Offer an explicit seed when varying the arrangement. Use short boundary
fades to reduce clicks without erasing transients. In Place commits the recut
render inside the selected span; New Track prints it and mutes that source span.
Live is omitted because this version's deliverable is rearranged audio, not an
inserted automated effect chain.

### Random FX Cuts

Choose effects and bounded settings from an allowed pool: filter, reverb, chorus,
bitcrusher and flanger. The selected musical cut grid controls effect changes;
the seed reproduces the choices. Store the generated schedule with the recipe/run
so Live and rendered modes use the same cuts. Constrain output gain, feedback,
wet mix and unstable settings. Hard cuts use trimmed tails by default. A future
variation action changes the seed explicitly, not on every Run.

### Apply Preset

Choose a local `.bwpreset` containing Bitwig effects, including nested devices.
Load it into an owned FX container and automate the container's bypass around
the selection. Resolve dependencies and verify that it is an FX preset before
edits; report missing plug-ins/media and incompatible instrument presets.
Preserve nested routing, modulators and parameter relationships rather than
flattening the preset. The preset's internal behavior remains its own; Apply
Preset does not invent extra automation unless the recipe declares bindings.

### Additional recipe candidates

Delay Throw (phrase-end echoes), Freeze Texture (a sustained sound from a short
source), Transition Out (progressively transform a phrase ending), and Fill
Generator (build a transition from the final half-bar/bar). These remain optional
future ideas. Tail policy and the meaningful output modes must be declared per
candidate before it is added to the library.

## Reverse reverb example

Confirmed workflow: **Reverse Reverb**, audio or note source, **New Track only**.
The bounded dev.17 implementation and its constant-tempo/selection-length limits
are documented in the [implementation README](../recipe-lab/README.md#reverse-reverb).
The native report is a sidebar page; frozen-source 60 s retry and pausing before
placement by opening a report remain prototype behavior. A JSON-budget retry in
the implementation recaptures the current source.
The earlier Reverse Bloom design is replaced by this forward-source workflow.

1. Capture the selected source into an isolated working area using a declared
   render tap. For note material, include the instrument's sound. Do not include
   later source events: silence everything after the selected interval in that
   working area, while allowing effect state to decay.
2. Apply reverb at 100% wet and render the forward source plus its complete tail.
   Do not reverse the source first. A clip-bound bounce alone may truncate the
   tail, so rendering must continue into silence beyond the source boundary.
3. Analyze the completed wet WAV using the [tail analysis contract](recipe-lab-audio.md#tail-analysis-contract).
   Measure per-channel RMS and peak after source input ends, scan the full
   bounded render for late reflections, then validate a terminal quiet suffix.
   Use explicit hold time, safety margin and maximum tail length. Do not stop at
   the first quiet gap or gate the audio. Unresolved/budget-limited results stay
   available for review and do not commit automatically. Numeric defaults live
   in the [measurement table](recipe-lab-audio.md#proposed-measurement-defaults).
4. Reverse the wet render and place it on a new audio track with its **end at the
   selection start**. Default lead-in length is the detected wet render length;
   a later explicit buildup-length option can trim it. Apply short edge fades.
5. Verify the media and placement before removing owned temporary work. Keep the
   original selected sound and all later source material audible and unchanged.

Block if there is not enough room before beat zero; offer a shorter explicitly
chosen buildup or another anchor rather than shifting the project silently.
Reject missing media or unsupported render dependencies. Note that instrument
release may contribute to the wet tail even though later note events are excluded.

## Text recipe format

Proposed full YAML schema. The initial implementation uses a deliberately smaller,
strict JSON contracts in [Sweep](../recipe-lab/package/recipes/sweep.json),
[Low Pass Rhythm](../recipe-lab/package/recipes/low-pass-rhythm.json) and
[Reverse Reverb](../recipe-lab/package/recipes/reverse-reverb.json).
YAML parsing and the wider operation vocabulary remain planned.
The executor uses an allowlist, validates types and references, and rejects
unknown operations before edits. No shell, eval or arbitrary filesystem actions.
Friendly aliases resolve to versioned native device/parameter identities through
the adapter; displayed parameter labels alone are insufficient.

```yaml
schema: recipe-lab/1
id: polarity.sweep
version: 1
name: Sweep
context:
  view: arranger
  source_tracks: 1
  accepts: [audio_clip, note_clip, time_range]
outputs:
  supported: [live, in_place, new_track]
  default: live
  source_policy:
    live: keep
    in_place: replace_selected_range
    new_track: mute_selected_range_after_checks
steps:
  - id: filter
    op: device.insert_owned
    device: stock.filter_plus
    settings: {filter: svf_bandpass}
  - op: parameter.automate
    target: filter.cutoff
    unit: hz
    interval: "$context.selection"
    points: [{at: 0, value: 30}, {at: 1, value: 2000}]
    curve: log_frequency
  - op: device.scope_to_range
    target: filter
    interval: "$context.selection"
    outside: bypassed
    boundary: stepped
finish:
  op: output.commit
  mode: "$run.output"
  trim: selection
  prevent_double_processing: true
  cleanup: owned_temporary_objects_after_checks
```

`output.commit` is proposed shared finishing behavior, not an existing API.
Reverse Reverb declares `supported: [new_track]`, `placement: before_selection`
and `source_policy: keep`; its steps are forward wet render with offline tail analysis,
reverse audio and align the result end. Pattern recipes additionally serialize
named step arrays, rhythmic unit, phase and seed where relevant. Apply Preset
stores the preset reference and dependency checks.

Automation recipes additionally declare a parameter binding and points such as
`[{at: 0, value: 180}, {at: 1, value: 12000}]`, with `unit: hz` and an explicit
curve. The validator checks the device parameter range before execution.

## Authoring and recording

First release proposal: Browse â†’ choose recipe â†’ choose a supported mode â†’ adjust musical controls â†’ Run.
An expanded editor offers Steps, Source and Validate. Validation reports syntax,
available operations, dependencies, context compatibility and the planned output;
it cannot establish musical quality without rendering and listening.

AI can create or revise these files and run acceptance scenarios through the
same executor and bridge. Tests use disposable projects, compare resulting
tracks/devices/automation/timing and reopen saved output. Audio inspection checks
silence, clipping and duration; Robert reviews whether it sounds right.

Later recording captures supported semantic operations, replaces concrete IDs
with source/output references, and offers explicit absolute vs relative timing.
Unsupported operations pause recording and are shown as gaps. Render waits,
device bindings and context requirements need review before a recording becomes
a reusable recipe. Mouse/keyboard replay is not the proposed storage format.

Start with Sweep to prove selection, device configuration, cutoff and bypass
automation; then prove its three output modes and hybrid-track continuation.
Reverse Reverb proves isolation, bounded WAV rendering, offline tail analysis
and lead-in placement. The [offline audio specification](recipe-lab-audio.md)
owns measurement rules, tool candidates and worker behavior.
The other four requested recipes build on those contracts.

## Design specification

Native design: [Recipe Lab FigCraft](design/recipe-lab.figcraft).
Review preview: [Ready state](design/recipe-lab-ready.png).

Visual proposal: ink background, acid lime primary action, hot pink selection,
violet secondary accents, flat squared surfaces, Inter and Liberation Mono.
Coarse grid 32 px; fine grid 8 px; 16 px internal rhythm. Full context screens
1440 × 896, with a 416 px right panel. The host arrangement is a schematic,
not an exact Bitwig screenshot or a promise to reskin Bitwig.

The prototype has six selectable recipes and 15 supported recipe/mode states,
plus shared Running, Result, Missing Selection and Interrupted screens. The
Source Editor follows the selected recipe; its Back control returns to the
same recipe and mode. Mode controls explain source replacement/muting before
Run. Result illustrations distinguish Live automation, In Place audio on a
hybrid track, ordinary New Track output with muted source, and Reverse Reverb's
lead-in with the original entrance kept.

Low Pass Rhythm offers Eighth Pulse, Offbeat and Two-Bar Accent in a linked
picker. Random FX Cuts toggles two example seeds. Apply Preset offers three
illustrative nested FX preset names. Actual numeric editing, full pattern
creation, real filesystem browsing, validation and execution are not implemented;
validation and timed job completion are prototype simulations only.

### Design review evidence

Updated and verified in the live FigCraft app on 2026-12-02. The following are
native frame IDs; a dash means that the mode is intentionally unavailable.

| Recipe | Live | In Place | New Track |
| --- | --- | --- | --- |
| Sweep | 266 | 1836 | 2144 |
| Reverse Reverb | — | — | 2452 |
| Low Pass Rhythm | 2756 | 3064 | 3372 |
| Drum Recut | — | 3680 | 3986 |
| Random FX Cuts | 4292 | 4600 | 4908 |
| Apply Preset | 5216 | 5524 | 5832 |

Shared frame IDs: Running `557`, Result `832`, Missing Selection `1131`,
Interrupted `1405`, Source Editor `1676`, validation overlay `1691`, pattern
picker `6141`, preset picker `6154`. Behavior spec frames `1697` and `6183`
contain the shared rules and recipe capability matrix; `6426` documents offline
WAV review and tail-limit recovery. The [offline prototype states](#offline-wav-prototype)
are part of the same native document.

Library/source navigation was clicked through for all six recipes and all 15
supported mode states, including Source Editor / validation overlay / Back.
Pattern/preset pickers and seeded variation controls were also clicked. Current
offline processing paths and their actual checks are recorded below; waveform,
render and analysis fixtures are simulations. No recipe was executed in Bitwig.

Visually inspected all six recipe panels, all six source excerpts and the four
distinct result illustrations. Native bounds checks found no screen/panel grid
violations: 1440 × 896 screens on the 32 px grid; sidebar `1024, 0, 416, 896`;
library `32, 224, 352, 288` with 8 px row gaps; Run at `32, 800, 352, 48`.
Every recipe/mode screen retains native 32 px and 8 px grids. Grids are hidden
in presentation. No missing fonts were reported.

| Component main / set | Linked instances |
| --- | ---: |
| Host / Arrangement schematic | 19 |
| Offline review / Waveform canvas | 6 |
| Header / Recipe Lab | 25 |
| Captured context | 25 |
| Recipe row / Compact (Default / Selected) | 96 |
| Mode / Segment (Default / Selected) | 41 |
| Button / Primary | 20 |
| Button / Secondary | 30 |
| Recipe card / Library (missing-selection state) | 1 |

Review exports include [Sweep / Live](design/recipe-lab-ready.png),
[Reverse Reverb](design/recipe-lab-reverse-reverb.png),
[Low Pass Rhythm](design/recipe-lab-low-pass-rhythm.png),
[Drum Recut](design/recipe-lab-drum-recut.png),
[Random FX Cuts](design/recipe-lab-random-fx-cuts.png) and
[Apply Preset](design/recipe-lab-apply-preset.png). Result examples:
[Live](design/recipe-lab-result-live.png),
[In Place](design/recipe-lab-result-in-place.png),
[New Track](design/recipe-lab-result.png) and
[Reverse Reverb lead-in](design/recipe-lab-result-reverse-reverb.png).

The current review opens the Reverse Reverb flow. Its example selection is
34.1.1–35.1.1, leaving room before the source for the longer lead-in. The waveform
review canvas and lead-in drawing are explicitly schematic. This task changes
only specification and design artifacts.

### Offline WAV prototype

The agreed Go workflow continues automatically after successful checks. Live
skips WAV processing. Printed modes enter WAV Check; Reverse Reverb additionally
scans the full rendered tail, prepares a trimmed/faded/reversed copy and checks
that derived WAV. A brief Verified state demonstrates the boundary before
automatic output; it is not a mandatory confirmation dialog. Place Now can
finish earlier. Opening its report pauses output; Close Report resumes it.
Returning to the recipe before commit retains the working WAV and source.

| State | Native frame | Behavior |
| --- | --- | --- |
| WAV Check | `6207` | Read completed WAV; check format/rate/channels/duration and finite samples; reject invalid output |
| Tail Analysis | `6240` | Independent-channel RMS/peak, full horizon, hold and safety margin; no first-gap cutoff |
| Maximum Tail Reached | `6273` | Keep working WAV; no automatic commit; report, explicit longer-budget render or return |
| Verified Output | `6310` | Checks passed; automatically continue to chosen output unless report inspection pauses it |
| Prepare Output | `6347` | Trim/fade/reverse a derived copy, preserve the original bounce, then verify the result |
| Invalid WAV | `6380` | Block output; retain source and working WAV; report and return |
| Detailed WAV Report | `6415` | Per-channel values, analyzed budget, last activity, terminal quiet and unresolved/resolved status |

The prototype's first Reverse Reverb fixture has a 30 s tail budget, last
activity at +29.90 s and only 100 ms of terminal quiet against a 500 ms hold.
It remains in the limit state. Render with 60 s Tail explicitly re-renders the
same frozen source; the second fixture has activity at +32.80 s and 27.20 s of
terminal quiet. Both are illustrative fixtures, not measured output. Measurement
rules and proposed numeric defaults live in [the offline audio specification](recipe-lab-audio.md).

Actual click-through checks: Reverse Reverb reached WAV Check, Tail Analysis and
the stopped limit state; its report opened/closed and Keep WAV / Back returned
to the same recipe. The 60 s retry traversed render, check, analysis, preparation
and verified output; opening the report held output beyond the prototype timer,
and closing it resumed automatic placement without an additional Place click.
Successful Sweep In Place passed WAV Check and continued automatically to Result.
Sweep New Track's checked return path, Live's WAV-stage bypass, invalid-WAV
report/return and inspection cancellation/recovery were also exercised.

All six new review screens and the report overlay were rendered and visually
inspected. Main bounds are 1440 × 896 on the 32 px grid; review sidebar bounds
are `1024, 0, 416, 896`, measurement cards `32, 448, 352, 192`. Each new screen
and the report retain native 32 px / 8 px grids. No missing fonts were reported.
Shared waveform canvas, header, context and button instances remain linked.

Review exports: [WAV Check](design/recipe-lab-wav-check.png),
[Tail Analysis](design/recipe-lab-tail-analysis.png),
[Maximum Tail Reached](design/recipe-lab-tail-limit.png),
[Verified Output](design/recipe-lab-wav-ready.png),
[Prepare Output](design/recipe-lab-wav-prepare.png),
[Invalid WAV](design/recipe-lab-wav-invalid.png),
[WAV Report](design/recipe-lab-wav-report.png).

## Implementation gates

1. Agree on the panel concept, recipe vocabulary and first two workflows.
2. Validate the source-backed selection and sidebar integration paths against
   Robert's normal Patchbay setup, particularly focus handoff and layout profiles.
3. Build a minimal typed executor and Sweep; check Filter+ mode, cutoff/bypass
   boundaries, Undo and persistence. Prove all three output modes, hybrid-track
   continuation and absence of double processing, including tempo/meter changes.
4. Prove Reverse Reverb with an impulse and a musical audio/note selection;
   inspect tails, alignment, render tap, latency, cancel, failure and reopen.
5. Add text import/export and AI-assisted recipe authoring. Add semantic
   recording only after the operation registry and recovery behavior stabilize.

The original concept-only restriction was lifted by the implementation request
on 2026-12-03. See the [implementation README](../recipe-lab/README.md) for the
development package and actual verification. Live integration, UI fidelity,
rendering and asynchronous Undo must pass their respective gates before being
reported as accepted.
