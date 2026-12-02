# Sample Clusters GUI implementation

Status: Browser and initial Pack Generator implemented; acceptance evidence is
recorded below. The source of design intent is `../design/sample-clusters-gui.figcraft`.

Purpose: Map the editable specification to code and distinguish implemented
behavior, measured data and the explicitly deferred device-swap concept.

## Specification anchors

| FigCraft layer | Implementation |
| --- | --- |
| 372, 4905 — wide and docked map | `SampleMap.SampleUi`: header, navigation, filters, fixed player and map projection |
| 1200, 1739 — library and similarity list | `SampleColumns` plus virtual rows and a fixed reference strip |
| 3322, 3432 — column chooser | Draft visibility, search, Apply, defaults, cancellation; persistent order and widths |
| 5710 — browser behavior | Shared search, selection, filtering, similarity and cue preview |
| 5800, 8375 — Pack Generator | `SamplePack`: role recipe, Keep, eligibility, generation modes and missing candidates |
| 8555, 8886, 9217 — compact pack states | Same live pack in the dock; adaptive drum columns and central scrolling |
| 8464 — recipe overlay | Independent recipe draft committed only by Generate |
| 9576, 9579 — row controls | 24 px painted surface inset by 4 px in a 32 px hit target |
| 6601 — create Drum Machine | `PackInsertion`: new track, explicit pad notes, Samplers, native Undo and failure cancellation |
| 5748, 8417 — create Sampler | New role-named instrument track with one original sample |
| 8443, 9564 — expand / dock | `SampleBrowserHost`: reparent the same live widget into one native window |
| 8204 — device sample swap | Explicitly marked Later in the specification; remains deferred |

Native Bitwig typography and scaling are retained. The dock uses an overlay for
filters and recipe rather than compressing the wide sidebar. Data and waveforms
are measured, so sample names, counts, scores and plotted shapes naturally differ
from the illustrative mockups. Similarity is a monotonic distance score, not a
calibrated probability. Unsupported analysis fields remain missing and sort last.

## Data contract

The indexer's `POINT` rows retain their first thirteen fields. An optional
fourteenth field contains semicolon-separated measured scalar facts and an
optional comma-separated peak envelope. Old snapshots remain readable. The new
projection and corrections preserve `SampleFacts`; no analysis revision changed.
Column state and favorites use Patchbay's persistent mod settings. Pack contents,
selection and playback live in the browser instance shared with its native window.

## Automated checks

- `SampleBrowserCheck`: exact duration filtering, fact preservation, missing-last
  numeric sorting, browse-sort restoration, table persistence, measured display,
  role eligibility, uniqueness, pad notes, recipe draft independence, Keep across
  generation modes, MIDI pad capacity, measured MIDI-note octaves, persistence
  during similarity browsing, readable similarity scores, schema compatibility
  AIFF extension aliases and filename invariance (48 assertions).
- Existing `GalaxyMapCheck` and `GalaxyFeedbackCheck`: map projection, fixed
  scales, combined filters, feedback and pinned similarity behavior.
- Rust indexer: existing cache / scanning / codec / feedback tests plus appended
  file-fact protocol validation. Native analyzer integration is opt-in.
- Release builder: mod-kit finish, package checksums, released Patchbay import
  and offline preparation on stock Windows Bitwig Studio 6.1.7.

## Host acceptance

Live acceptance uses stock Bitwig Studio 6.1.7, the normal Patchbay dev.17
profile with 49 enabled mods, and the existing 139,753-sample library. No
separate QA profile or replacement library is used. GUI tests are distinct from
offline preparation; they do not establish subjective classification quality.

Observed in dev.26 / dev.27: compact and wide layouts, the original-file list,
fixed similarity reference, measured WAV waveform and native audition, complete
14-slot generation, Keep across Randomize and Similar pack, recipe cancellation,
native Sampler track creation and a Drum Machine containing eight Samplers.
One native Undo removed the created Sampler track; Redo restored it. The saved
acceptance project reopened with both the kit and the Sampler track intact.
The expanded window now opens and closes back into the dock with the same pack.

Dev.33 additionally verified real keyboard input in both native search editors,
filtered column choices, Escape returning to the list while keeping the expanded
window open, numeric header sorting, column width / order changes, Apply and
scrolling. Native cue gain changed to the displayed dB value, seeking moved the
playhead, and looping near the end restarted at the beginning. Search remains
shared when switching Map / List. The native window has a 640 × 640 logical-unit
minimum; compact overlays scroll their central choices while retaining actions.

Native window regressions have durable packaged-bytecode checks: protected
dialog setup stays in the subclass, the dialog implements the owning-project
interface, and docking uses native close before content disposal.
Search editors receive direct bounds rather than staying at 0 × 0 inside a
hidden scroll frame; focus leaves an editor before it is hidden. Packaged checks
cover the direct editor contract and Escape forwarding in the expanded window.

Final dev.34 acceptance reopened the saved project in the normal profile and
generated a complete 14 / 14 pack from the existing 139,753-sample library.
Only one Bitwig Studio instance was running. The installed package's 166 files
match the release ZIP byte for byte; ZIP CRC and released-loader preparation pass.
The final ZIP SHA-256 is
`d2ba915b0a90a852d7df4cf10266aedb6d259913258c81325c73767f61c473fc`.
The reviewed native screenshot is stored locally at
`F:/Temp/sample-clusters-gui-final34e/sample-clusters-pack.png`.
