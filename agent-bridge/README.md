# Project: Agent Bridge

Prerelease **0.1.0-dev.75** built against Bitwig Studio **6.1.7 on Windows x64** and Patchbay
**0.36.0-dev.17**. The mod connects a local CLI and MCP clients to the active
Bitwig project through the native document model.

See the [coverage inventory](COVERAGE.md) for individual capabilities,
verification and remaining work.

## Install and connect

1. In Patchbay, open **Mods → Add Mod…** and import the Agent Bridge ZIP. Enable
   **Project: Agent Bridge**, then click **Load** to start Bitwig.
2. Open a Bitwig project. On the same machine, paste the prompt below into
   Codex Desktop, Codex CLI or Claude Code with local shell access.

### Copy-and-paste setup prompt

~~~text
Set up the installed Patchbay Agent Bridge for Bitwig Studio as a local MCP
server named bitwig-agent-bridge. Bitwig is running through Patchbay on this
machine. Please do the setup for the agent I am using.

Find agent-bridge/client/bitwig_agent.py and its sibling tools.json in the
Patchbay Launcher installs under %LOCALAPPDATA%\PatchbayLauncher\installs,
on macOS under ~/Library/Application Support/PatchbayLauncher/installs,
or in my Patchbay installation. If needed, extract the client folder from
the same Agent Bridge release ZIP into a persistent user folder. Use Python
3.10 or newer and register the script's mcp subcommand as a stdio server.
For Codex use codex mcp add. For Claude Code use claude mcp add --scope user
--transport stdio. Keep unrelated MCP settings intact.

Let the script read the port and token from its default endpoint.json. For
a portable install, use --endpoint with the install's
config/mods/agent-bridge/endpoint.json before the mcp subcommand. Keep the
token out of the chat and the agent configuration.

Verify with the read-only bridge_status command. Use MCP if the server is
available in this session, or the same script's call bridge_status command
if the agent needs a fresh session to load the registration. Tell me whether
Bitwig is reachable and whether to open a new agent session.
~~~

Once connected, try asking the agent to list the tracks in the active project.
With registration complete, use the same Patchbay launch whenever you need
the bridge. The client picks up the current connection details automatically.

### Manual setup

Use the installed `client` directory or extract it from the matching release
ZIP to a persistent directory. The CLI and the MCP server use Python 3.10 or
newer and its standard library. Point `$agent` to `client\bitwig_agent.py`.

~~~powershell
$agent = 'C:/tools/agent-bridge/client/bitwig_agent.py'
python $agent call project_get
python $agent tools
codex mcp add bitwig-agent-bridge -- python $agent mcp
claude mcp add --scope user --transport stdio bitwig-agent-bridge -- python $agent mcp
~~~

Use the MCP registration for your client and start a fresh agent session.
See [Codex MCP setup](https://developers.openai.com/codex/mcp) or
[Claude Code MCP setup](https://code.claude.com/docs/en/mcp) for client options.
For a CLI operation with arguments, save a UTF-8 JSON object and pass its path
with `--args-file`, or pass the JSON object directly with `--args`.
When upgrading, replace the mod and the extracted client together, then start
a new Bitwig and MCP client session to pick up the new tools.

The bridge listens on an ephemeral loopback port. The client reads
the following file for this
session's port and connection token. Leave that file in your user settings.

- macOS — `~/Library/Application Support/BML/mods/agent-bridge/endpoint.json`
- Windows — `%LOCALAPPDATA%\BML\mods\agent-bridge\endpoint.json`
- Linux — `${XDG_CONFIG_HOME:-~/.config}/bml/mods/agent-bridge/endpoint.json`

For portable Patchbay, point `--endpoint` or `BITWIG_AGENT_ENDPOINT` at
`config\mods\agent-bridge\endpoint.json` under the portable install.

## Music production profile

The bundled Markdown profile defines the agent's workflow for requests such as
"Make me a track". The MCP client reads
`client/production-profile.md` beside `bitwig_agent.py` at startup. It sends
that text in the MCP initialization response, each successful new project result
and the first successful project read if no new project has been created in the
session. The `project_new` description points to the attached profile. The CLI
and native editing tools work independently of the profile.

Edit the Markdown file or copy it to another project to reuse the workflow.
To keep a custom profile outside the install directory, set the path in your
MCP server command. To disable the profile, remove the bundled file or use
the disable flag. Restart the MCP client after making changes.

~~~powershell
python $agent --production-profile 'C:/Profiles/dub-techno.md' mcp
python $agent --no-production-profile mcp
~~~

## Production Wiki

The Production Wiki is a user-owned directory of Markdown files. Its
`README.md` holds short reusable lessons and links to detailed feedback for
individual tracks. Keep the wiki outside the mod directory so its contents
survive client updates.

By default the MCP client looks for:

`%USERPROFILE%\Documents\Bitwig Studio\Agent Bridge\Production Wiki\README.md`

MCP sends the index alongside the production profile at initialization and
refreshes it when the agent first reads a project or creates a new one. The
agent can follow the index links for details, record the user's feedback
alongside the edits and verification for that track, and summarize lessons for
future productions in the index. Keep rules about tool and instrument choices
in the production profile. A missing default wiki is treated as empty.

To use a different directory or turn the wiki off independently of the profile:

~~~powershell
python $agent --production-wiki 'C:/Music/Production Wiki' mcp
python $agent --no-production-wiki mcp
~~~

## Project tools

Use `project_snapshot` for a paged overview. Pass `track_ids` to select
tracks, `detail: "clips"` to include Arranger and Launcher clips, or
`detail: "production"` to add short event previews, top-level devices and
automation lane summaries. The returned IDs work with the dedicated tools.
The result reports counts so additional detail can be fetched when needed.

| Area | Read | Write |
| --- | --- | --- |
| Project | Saved path, tempo, meter, global key, metadata, track hierarchy, cue markers, scene count and export status | New project tab, open, save, Save As, Collect and Save, export WAV mixdowns and stems, edit tempo, meter, global key, title, artist, comment and cue markers |
| Transport and tabs | Playback state, position, Arranger loop, open project tabs and audio-engine state | Play, stop, seek, set the Arranger loop, and select a project tab |
| User interface | Visible Bitwig windows and Dashboard pages, focus and blocking dialogs | |
| Library | Search for local presets and samples by filename | Load a `.bwpreset` into a device chain or import a WAV into a clip |
| Tracks | Track hierarchy and positions, mixer, solo, audio inputs and outputs and sends | Add, move, group, duplicate and delete tracks, set audio routing, solo, mute, volume, pan and send levels and modes |
| Clips | Arranger positions, Launcher slots and playback state, loop settings, MIDI notes and audio events | Create, duplicate and delete note or audio clips, set clip play start and loop boundaries, move, trim and split Arranger clips, and edit individual notes |
| Audio events | Source offset, event and clip fades, gain points and stretch markers | Move, trim, split, duplicate and delete events, set fades, mute, gain and warp mode, and replace the stretch map |
| Arrangement edits | Cue-defined sections, clip and automation positions, and the tempo map | Reorder cue-defined sections, move or duplicate sections, insert or remove time, apply an audio clip's tempo curve, and group edits into one Undo step |
| Automation | Parameter lanes, free track points and absolute, additive or multiplicative clip curves | Create lanes and relative modulation routes, and set, move or delete points on native curves |
| Scenes and slots | IDs, order, names and colors, plus slot contents, playback and stop button state | Add, edit, move, duplicate, delete and launch scenes, launch individual clips and set stop buttons |
| Devices | Stock device catalog, ordered nested device chains, direct native parameters with display text and enum choices, Grid-module panel controls of Polymer, Filter+ and Sweep, modulators and their parameters | Add layers, insert devices or load a local `.bwpreset` into a chain, move devices on the same track, edit names, activation, bypass and supported parameters, add, configure and delete modulators and map them to device, Grid-module or mixer parameters |
| [Drum Machine pads](#drum-machine-pads) | Pad keys, names, chain IDs and device counts | Create or rename a pad and populate its chain with devices |
| [Sampler resources](#sampler-resources) | Loaded samples, multisample zones, regions, gain, tuning and available playback modes | Load local samples, edit a single sample or one zone, and switch the device playback mode |
| Grid | Stock module catalog, live modules, geometry, input and output ports, cables and scalar parameters, slot modules of Polymer, Filter+ and Sweep and their choices | Create Poly Grid, FX Grid or Note Grid, add, move or remove modules, rewire cables, set module parameters and switch the slot modules of Polymer, Filter+ and Sweep |
| Modulators | Stock modulator catalog, installed modulators, outputs and parameter mappings | Add native modulators to tracks or devices and create, update or delete direct modulation mappings |

Try asking the agent to create a project, add a Polymer track, put four bars of
D minor chords in the Arranger, read the notes back and save to a new path.

- Call `project_get` to obtain the active project and track IDs. Edits require
  that `project_id`. After changing tabs or reopening, get fresh IDs. Objects
  are scoped to the running bridge and active project.
- Timeline positions are zero-based quarter-note beats. Note positions are
  clip-local. MIDI channels are 0–15 and note velocities are 0–1.
- New clips require an empty launcher slot or an unoccupied Arranger range.
  Clip aliases can share note edits. Native colors use Bitwig's palette.
- `clip_move`, `clip_trim` and `clip_split` operate on Arranger audio and note
  clips. Move can use an empty range on another compatible track. Track
  automation outside the clip stays in place. Trim keeps the underlying clip
  contents and shifts the playback offset when trimming from the left.
- `clip_bounce`, `clip_bounce_in_place` and `clip_consolidate` take a list of
  `{"track_id": "...", "clip_id": "..."}` clip locators from `clips_list`.
  Each returns the resulting clips and their source IDs. For a Launcher
  bounce, use `clips_list` with `view: "launcher"` and include the zero-based
  `scene_index` in every locator. Use one view per bounce.
  `clip_bounce` keeps the original clips and creates one audio track for
  each source track. The new clips retain their Arranger positions or
  Launcher scene indices. The result includes the new tracks and maps
  both tracks and clips back to their sources.
  `clip_bounce_in_place` replaces the clips on their original tracks.
  Both bounce operations require a connected audio engine. The default
  `bounce_point` is `pre_fx`. Set it to `pre_fader` or `post_fader` to use
  another render tap. Read the rendered media path with `clip_get` on
  the replacement. If a long render returns `bitwig_pending`, re-read the
  project before retrying. Bitwig may render an initial pass ahead of the
  loop in a bounced Launcher clip. The result includes the new play and
  loop offsets.
  In the Arranger, Consolidate combines the selected span on each track
  into one editable clip and keeps the intervening gaps. If a span contains
  an unselected clip, the request is rejected. Each operation across all
  selected clips is one Undo step. Consolidate is also available in
  `project_edit_batch`.
- `clip_slice_in_place` splits selected Arranger clips with Bitwig's native
  Slice in Place. Supply `clips` with `track_id` and `clip_id` for each source.
  Choose a musical grid for audio or notes, or set `mode` to `beat_markers`
  or `onsets` for audio. The default is straight eighth notes. The result
  lists the clips in each source range, including the original clip when
  there are no interior cut points. Each request uses one Undo step if it
  makes an edit, and can be included in `project_edit_batch`.
- To slice within a clip, use `clip_edit_audio_events` with
  `{"op": "slice", "event_id": "...", "mode": "eighth"}`. This splits only the
  specified event in the Arranger or Launcher. The grid and returned
  cut positions use clip-local beats. Audio can also be sliced at
  `beat_markers` or `onsets`. The result includes the cut positions and the
  event IDs in playback order. The edit participates in Undo and batch
  rollback like the other audio-event operations.
- Use `clip_event_repeats_get` to read Repeats on a note or audio event in
  either view. In `clip_edit_event_repeats`, `op: "set"` changes the curve
  and the repeat mode. `count` with `rate: 4` produces four hits across the
  event, and `division` with `rate: 4` uses quarter notes. `off` disables
  Repeats. `op: "slice"` uses Bitwig's Slice at Repeats to turn active
  retriggers into editable events and returns their IDs. Events with
  Repeats off are returned unchanged. The edit supports batch rollback.
- `clip_event_operators_get` reads Chance, Occurrence, Recurrence and
  Repeats together. Use `clip_edit_event_operators` to edit their settings
  or toggle their individual `enabled` flags while retaining the settings.
  Chance uses a probability from 0 to 1. Occurrence conditions based on
  the previous key or channel apply to notes. Recurrence takes one to
  eight booleans in loop order, with `true` for a playing step. Bitwig treats
  a one-step cycle as neutral and the Bridge returns `[true]` for it. Repeat
  Fade is a normalized 0 to 1 audio-event control. All the edits can share
  one Undo step.
- `clip_slice_to_instrument` takes selected clips from the Arranger or
  Launcher and creates a Drum Machine or Sampler track with mapped slices
  and trigger notes. Supply `target: "drum_machine"` or
  `target: "multisample"`. For Launcher clips, include `scene_index` in each
  locator. Source clips stay in the project. `source_mode: "raw"` slices the
  original audio. `source_mode: "bounce"` renders audio or notes through the
  connected audio engine first and accepts `bounce_point`. Choose a grid,
  `audio_events`, `beat_markers` or `onsets`. `max_slices` limits the total
  number of slices to build. The result provides the track, devices and
  trigger clips.
- `clip_slice_to_sliced_sampler` uses Bitwig's quick sliced-Sampler command
  on one Arranger or Launcher clip. Supply `track_id` and `clip_id`, plus
  `scene_index` for Launcher. Bitwig renders the clip using its default
  settings and creates a new instrument track with the sliced sample in
  Sampler. The source clip stays in the project. The tool returns the
  track and the device once Bitwig has inserted the Sampler.
- `clip_edit_notes` works in both views. Pass IDs from `clip_get` to update the
  key, channel, start, length, velocity, release velocity or mute of individual
  notes. Use `delete_note_ids` to remove only specified notes. Moves and resizes
  that would collide with another note on the same key and channel are rejected.
- `device_load_preset` takes an absolute path to a local `.bwpreset`. Bitwig
  appends its devices to the selected track and the bridge returns their live IDs.
- Model edits use Bitwig Undo. Save As reports the actual saved path, which may
  be inside Bitwig's automatically created project folder.
- Audio import uses raw WAV events. The bridge exposes WAV metadata and event structure.

## Arrangement sections and Undo

Use `arrangement_move_section` or `arrangement_duplicate_section` with
`start_beat`, `end_beat` and `destination_beat`. The start is inclusive and the
end is exclusive. The destination must be empty on the affected tracks and
disjoint from the source. Material stays on its original tracks with its
relative offsets and gaps. Moving leaves the source time range in place.

Omit `track_ids` to include the whole Arranger and its cue markers. Pass track
IDs to work on a subset. A group selection includes its children. Bitwig
slices clips at the range boundaries and carries their playback offsets,
clip automation and track automation. It may add boundary automation points
to join the existing envelopes.

### Ripple edits

- `arrangement_insert_section` copies `[start_beat, end_beat)` to
  `destination_beat` and shifts the material at and after the destination
  to the right by the section length. Source positions refer to the Arranger
  before insertion. Inserting inside the source divides the copied material
  at the insertion point.
- `arrangement_insert_time` makes a gap at `start_beat` with a length of
  `end_beat - start_beat`.
- `arrangement_remove_section` removes `[start_beat, end_beat)` and pulls
  later material left. Material at `end_beat` moves to `start_beat`.
- `arrangement_ripple_move_section` moves `[start_beat, end_beat)` to an
  insertion point on the original timeline. It opens space at the destination
  and closes the source gap. Moving beats 16–24 to beat 40 puts the section at
  beats 32–40. An earlier insertion point stays at its requested beat.
  Read `final_start_beat` and `final_end_beat` for the final range.
  Either source edge is a no-op. Destinations inside the source are invalid.

Pass `track_ids` to limit any ripple edit to specific tracks or groups. A
selected group includes its nested tracks and returns. A track listed both
directly and through a group is edited once. The response lists the affected
track IDs. Scoped edits leave other tracks and global cue markers in place.
Omit `track_ids` to edit the whole Arranger, including cue markers.

Clips that cross an edit boundary are sliced and automation on the affected
tracks follows the time edit. Each edit has one Undo step and can run as part
of a batch.

### Cue-defined sections

`arrangement_list_sections` lists cue names, IDs and beat ranges in timeline
order. Each cue starts a section that ends at the next strictly later cue.
The final cue uses the last Arranger clip end if it is later than the cue.
Otherwise the list returns a null end and an edit needs an explicit end.

Cue references accept IDs or exact names with case ignored. Use a cue ID for
repeated names. Supply `end_cue` or `end_beat` to override the inferred end.
Each boundary accepts a cue reference or a beat coordinate.

- For `arrangement_ripple_move_section`, pass `start_cue: "Refrain"` and
  `destination_cue: "Strophe"` to move Refrain before Strophe.
- For `arrangement_insert_section`, pass `start_cue: "Refrain"` to duplicate
  the section immediately after itself. Supply `destination_cue` or
  `destination_beat` to insert the copy elsewhere.
- For `arrangement_remove_section`, pass `start_cue: "Strophe"` to remove
  the section and pull the following material left.
- For `arrangement_reorder_sections`, pass `order: ["Intro", "Refrain", "Strophe"]`
  with 2–64 cue names or IDs. Each chosen section fills one of the original
  selected positions in the new sequence. Omitted sections retain their place
  in the sequence and may shift in time to fit sections of different lengths.
  The default scope is the whole Arranger, and the result gives the final beat
  ranges and cue IDs in the reordered span. Pass `track_ids` to limit the edit
  to those tracks. Selecting a group includes its nested tracks and returns.
  Cue markers and unselected tracks stay at their original positions. The
  scoped result lists the affected track IDs and gives each section's new beat
  range along with its source cue ID and original beat. Either scope reorders
  the sections in one Undo step.

Project-wide edits move, duplicate or remove the cue markers inside the source
range with the section. The end cue belongs to the following section.
Track-scoped edits use the cues as time references. Re-read the section list
after a project-wide edit or Undo to pick up the current cue IDs.

Read the `cues` list in `project_get` for cue positions in beat order and
Inspector comments. Use `cue_update` with a `cue_id` to change its name,
color, beat or comment. An empty comment clears it. Use `cue_delete` with
the marker ID to remove that marker while preserving Arranger material.

Use `cue_transport` with a `cue_id` or `direction` (`next` or `previous`).
`jump` moves immediately and preserves the current playback state.
`launch` starts at the cue when stopped and uses project launch
quantization when already playing. Check `transport_get.pending_jump_beat`
for a queued transition and `position_beat` for the actual playhead.

### Arranger tempo and meter

Use `arrangement_tempo_list` to read the master Tempo lane in BPM. The
optional `at_beat` returns the mapped Arranger tempo and Bitwig's elapsed
time at that beat in seconds. Use `arrangement_tempo_edit` to `set` a point
with `beat` and `bpm`. Set `interpolation` to `hold` for steps or `linear`
for straight ramps. Use the returned point ID to
`move` or `delete` it. A new lane whose first write is after beat zero
preserves the original tempo with a Hold point at zero. Pass an existing
`automation_clip_id` to read or edit that clip's points in clip-local beats.
Use `create_clip` with `start_beat` and `length_beats` to add an Arranger
tempo clip, or `delete_clip` with its ID to remove it. Read the lane after
creating a clip to discover Bitwig's seeded points, including any return
point at the end of the clip. Deleting the clip can leave a return point
on the lane if Bitwig needs it to preserve the following tempo. An edit
at an existing beat keeps that point's interpolation unless supplied.

The `at_beat` query always uses the global Arranger position. The native
time map uses Hold steps and straight ramps. A stored nonzero bend can
affect the lane's evaluated BPM without changing playback timing, so the
tool accepts only zero for `curve`.

Use `arrangement_tempo_from_audio` with `project_id`. Pass `track_id` and
`clip_id` from `clips_list` for one whole Arranger clip. For a time
selection, pass `start_beat` and `end_beat` in zero-based Arranger beats
with either one `track_id` or an ordered array of `track_ids`. To choose
individual clips across tracks, send a `clips` array whose entries each
contain the clip's `track_id` and `clip_id`. Each chosen clip must play
unmuted stretched audio with a beat-marker map. The range runs from the
earliest chosen clip start to the latest chosen clip end.

On overlapping beats, the first listed source with stretched audio
supplies the tempo. A source is a clip in `clips` or a track in
`track_ids`. The next eligible source can take over as soon as that
audio ends. The response lists contributing `clip_ids` in the order they
enter the tempo map and echoes explicit picks as `selected_clip_ids`.
Bitwig's **Apply Tempo Curve to Arranger** uses the existing beat
markers. Use `clip_audio_event_get` to read those markers.
Bitwig replaces master Tempo automation within the returned `start_beat`
and `end_beat`, including any tempo clips in that range, and preserves the
tempo outside it. Bitwig can interpolate between selected clips across
gaps, even if unselected audio occupies those gaps. Call
`arrangement_tempo_list` to inspect the resulting
curve. Bitwig can write two points at the same beat to represent a tempo
jump. Use a point ID to move or delete one of them. The transfer is one
Undo step and can be included in `project_edit_batch`.

Use `arrangement_tempo_detect_from_audio` with `project_id` and the same
`clips` array to analyze audio events that lack usable markers. Bitwig
analyzes the local audio signal and reuses existing stretched beat-marker
maps. The bridge checks Bitwig's detected transients for sustained changes
of pulse within a source. Abrupt changes use transition markers. When the
beat intervals support a gradual trend, the bridge fits linear BPM
segments in Arranger beat coordinates and writes native tempo ramps.
Beat markers still follow the audio transients. The bridge can recover
the ramp from those markers on another detection call, including when a
clip is trimmed or an overlapping clip takes precedence over part of it.
It uses the native estimate when the transients give ambiguous evidence.
Pass `min_bpm` and `max_bpm` to narrow its search from the default
80–160 BPM. The action writes
the detected markers and the common master tempo map in one Undo step
after all sources are ready. A result lists new markers by event under
`detected_events`. An undetectable source aborts the edit.

Bitwig's Preserve Sample Position behavior can adjust an analyzed audio
event's length in beats. Analysis runs before the document edit and uses
the original clip order for overlap priority.

`arrangement_meter_list` returns the base meter and the changes in beat
order. Pass `at_beat` to read the effective meter at a zero-based quarter-note
beat. Use `arrangement_meter_edit` with `action` set to `add`, `update`,
`delete` or `set_base`. Updates and deletions use the `signature_id` from
the list. Fields omitted on add inherit the signature at the destination.
Fields omitted on update retain the marker's existing values.
After Undo, list the markers again to resolve IDs for restored events.

Bitwig initializes a meter lane with a marker at beat zero. That marker
is listed alongside the other changes. Once a lane exists, edit its marker
at beat zero to change the effective meter there. `set_base` edits the
project's base setting separately.

Pass a one-item `numerator_groups` array for a simple meter or separate
groups for an additive meter. For example, `[3, 2, 3]` with denominator
`8` sets a grouped 8/8 signature. `ticks` uses Bitwig's signature tick
rate. Bitwig may reject a denominator and tick-rate combination.

### Undo and batches

`project_edit_batch` takes 1–64 operations in order. Each operation has a
`tool` name and an `arguments` object. Pass the active `project_id` once
and an optional `label` for Bitwig's Undo menu. The tool schema lists the
supported edits, including section, cue, scene, clip, note, track and automation changes.
Later operations see the changes made by earlier ones. If an operation fails,
the bridge rolls back the batch and reports the failing operation.

Device and modulation edits can be batched too: `device_add_native`,
`device_update`, `device_parameter_set`, `modulator_add`, `modulator_delete`,
`modulator_parameter_set`, `modulation_set`, `modulation_delete`,
`native_sidechain_set` and `track_routing_set`. A string argument of the form
`"$N.field"` is replaced with a field of operation N's result, with dots for
nested fields and list indices (`"$1.outputs.0.id"`). This adds a modulator,
maps it and sets a filter in one Undo step:

```json
{"project_id": "…", "label": "Pad Motion", "operations": [
  {"tool": "modulator_add", "arguments": {"track_id": "…", "device_id": "<Polymer>", "modulator_name": "LFO"}},
  {"tool": "modulator_parameter_set", "arguments": {"track_id": "…", "device_id": "<Polymer>",
    "modulator_id": "$0.id", "parameter_id": "TIMEBASE", "value": "Quarter note"}},
  {"tool": "modulation_set", "arguments": {"track_id": "…", "device_id": "<Polymer>",
    "modulator_id": "$0.id", "target_module_id": "<filter module>", "parameter_id": "Cutoff Frequency", "depth": 0.2}},
  {"tool": "device_parameter_set", "arguments": {"track_id": "…", "device_id": "<EQ-5>",
    "parameter_id": "TYPE1", "kind": "enum", "value": "Low-shelf"}}]}
```

Use `project_history_get` to read the next Undo and Redo steps with their
native labels and session IDs. Pass `expected_step_id` to `project_undo`
or `project_redo` to target that exact step when successive edits have the
same label. Both tools also accept `expected_label`, and check both guards
when both are supplied. A batch or ripple edit's `undo_label` can be used as
`expected_label` with `project_undo`. Edits with no document change return
a null Undo label. Read the history again after making or reversing an edit.

## Transport and project tabs

Use `groove_get` and `groove_set` for the project's global Groove switch,
shuffle, accent amount and accent phase. All numeric values are percentages.

Use `transport_get` to read the playhead, playback start, playing and recording
state, and Arranger loop. The `playing_on_engine` field reports playback on the
audio engine. Play and Stop wait for the engine to acknowledge the state change.
Use `transport_play` with an optional `position_beat`, `transport_stop` to stop,
and `transport_seek` to reposition while playing or stopped. Repeating Stop
while stopped keeps the current position. During playback, read `transport_get`
to follow a seek and subsequent playhead movement.

Use `transport_set_loop` with `start_beat`, `end_beat` and/or `enabled`. A new
start by itself keeps the loop length. The minimum range is 0.25 beats. All
positions are zero-based quarter-note beats in the Arranger.

Use `project_reload` to confirm that the saved file opens: it saves the
project, closes its tab without Bitwig's save prompt and opens the same
`.bwproject` again. The result has a new `project_id` and `tab_id`, the
`previous_project_id`, `loaded_at`, `load_ms` and the file's modification
time, so a fresh load from disk is unambiguous. The old `project_id` is then
rejected. Pass `save: false` to discard unsaved changes and load the last saved
state. If Bitwig crashes while opening, the call ends with `bridge_unavailable`
or `timeout`; if it opens with a dialog, such as missing media, `ui_status`
reports it.

```json
{"tool": "project_reload", "arguments": {"project_id": "…"}}
→ {"reloaded": true, "saved": true, "project_id": "<new>", "previous_project_id": "<old>",
   "tab_id": "…", "loaded_at": "2026-11-24T21:14:03Z", "load_ms": 2140, "path": "…\\Fathom Drift.bwproject"}
```

`project_close` closes the active tab the same way. It requires `save`: `true`
saves to the existing file first, `false` discards unsaved changes.

Use `project_list_tabs` to get each open tab's `tab_id`, title, saved path,
selection state and audio-engine connection. `project_select_tab` uses Bitwig's
normal tab selection and returns the `project_id` to use for further edits.
Tab IDs stay valid for as long as those tabs stay open in the running session.
Re-read tracks and clips after switching to refresh their IDs.

Use `project_scale_catalog` for the native Scale dropdown choices. Set
`project_update.key_signature` with `root_pitch_class` (C = 0) and `scale`
from the catalog. For F-sharp minor, use
`{"root_pitch_class": 6, "scale": "Minor"}`. The edit changes the global
transport controls in one Undo step. `project_get.key_signature` returns
the saved base key, including its interval mask. Existing notes retain
their pitches.

`audio_engine_status` reports `connected`, `connecting` or `not_connected`
for the selected project. Play and export require a connected audio engine.
Set `activate_engine: true` in `project_select_tab` to connect it, including
when the tab is already selected. The call waits for Bitwig to report
`connected`. Bitwig may move the engine from another open project.

## Mix analysis

Call `track_meters_get` during playback for the native Mix view's per-channel
Peak and display-scaled RMS values in dB, one stereo Peak Hold value and the
overload flag. Omit `track_id` to read the full mixer, including group buses,
effect returns and the master. Silence is represented by JSON null.

`track_peak_hold_reset` requests a reset on the connected audio engine for
one channel strip. Read the meter again to see the result. An active signal
can immediately set a new hold value. The reset affects the live meter state.

Use `project_analyze_audio` to measure a range of the Arranger in a saved
project with a connected engine. Pass `start_beat` and `end_beat` in zero-based
quarter-note beats. The defaults are beat 0 and the last Arranger clip end.
Use `mode: "mixdown"` for the master or `mode: "stems"` with optional
`track_ids` for post-fader channels. Poll `project_audio_analysis_status`
with the returned `analysis_id`.

The native render runs as a 48 kHz floating-point WAV in a hidden folder named
`.agent-bridge-mix-<number>` next to the saved `.bwproject` file. The dot
prefix and the hidden attribute keep it out of Bitwig's browser. The render
never becomes part of the project, so Collect and Save does not copy it. The
bridge reads each result and then deletes the whole folder, whether the
measurement succeeds, fails or is cancelled. Bitwig's sample analysis can hold
a fresh render open for a moment after the export, so the bridge retries the
deletion for up to ten seconds. `completed` and `failed` are final: by the time
the status reports either one, the folder is gone. A `completed` status always
includes `tracks` with one entry per rendered track. A `failed` status has a
`message` and no `tracks`.

Each measurement first removes leftover `.agent-bridge-mix-*` folders in the
project folder, for example after Bitwig crashed during a render. When the
bridge starts, it removes the `agent-bridge-mix-*` folders that builds up to
0.1.0-dev.64 left in Bitwig's temporary directory (`%TEMP%\bitwig` on Windows).
It deletes only folders with these prefixes.

A stereo render needs about 384 KB per second and track. For example, 240
seconds with twelve stems need about 1.1 GB. Before rendering, the bridge
estimates the space from the range and the tempo map. If the project drive
lacks the space, it rejects the request with `insufficient_space`, the folder,
the estimate and the free space. If the drive fills during the render, the job
fails with the same details. The report includes
sample Peak and unweighted RMS in dBFS, the number of samples with magnitude
above full scale, and mono or stereo integrated LUFS using
[ITU-R BS.1770-5](https://www.itu.int/rec/R-REC-BS.1770-5-202311-I).
Silent levels and gated loudness without a qualifying complete block are null.

Every measurement also reports `true_peak_dbtp` per channel and for the track:
the peak of a 4× oversampled signal through a 64-tap windowed-sinc
interpolator, in the manner of BS.1770 Annex 2. It is never below the sample
peak.

Pass `render_dir` with an existing absolute folder to render on another drive,
for example when the project drive or `C:` is nearly full. Set the environment
variable `BITWIG_AGENT_RENDER_DIR` before starting Bitwig to change the default
for every measurement. The status reports the `render_dir` that was used, and
the hidden render folder is removed from it as described above.

Optional measurements:

| Argument | Result per track |
| --- | --- |
| `bands: "octave"` | Ten octave bands from 31.5 Hz to 16 kHz in `bands`, each with `rms_dbfs`, `relative_db` to the full-band RMS and `energy_share` |
| `bands: [{"name": "kick body", "low_hz": 40, "high_hz": 90}, …]` | Up to 32 custom bands with fourth-order Butterworth edges |
| `fundamental: true` or `{"min_hz": 30, "max_hz": 400}` | `fundamental` with `hz`, Bitwig note name (C3 = key 60), `key`, `cents` and `confidence`, estimated with YIN on the loudest frames |
| `timeline: {"resolution_ms": 20}` | `timeline` with `rms_db` and `peak_db` series from the start of the range, at most 4000 points |

For example, compare the kick body, the detector band and the bass per stem:

```json
{"tool": "project_analyze_audio", "arguments": {"project_id": "…", "mode": "stems",
  "track_ids": ["<kick>", "<bass>"], "start_beat": 64, "end_beat": 80, "render_dir": "D:\\Renders",
  "bands": [{"name": "sub", "low_hz": 30, "high_hz": 60}, {"name": "body", "low_hz": 60, "high_hz": 120},
            {"name": "detector", "low_hz": 45, "high_hz": 390}], "fundamental": true}}
```

To see what an Audio Sidechain modulator does, pass `sidechain` with the ducked
track, the host device (for example Tool) and the modulator. This requires
`mode: "stems"`; the bridge adds the trigger track (the modulator's current
sidechain source) and the ducked track to the render. The status then has a
`sidechain` object with:

| Field | Meaning |
| --- | --- |
| `detector_db` | Estimated detector curve: the trigger stem filtered with the detector's Low Cut and High Cut, rectified (Peak) or squared (RMS), and smoothed with Rise and Fall as one-pole time constants. Bitwig's internal detector is not exposed, so `detector_estimated` is `true`. |
| `follower_rms_db` | Measured RMS of the ducked track's post-fader render |
| `ducking_db` | `follower_rms_db` relative to its 95th-percentile level: the measured dip, which matches the gain reduction for sustained parts |
| `onsets_seconds` | Trigger onsets from the detector curve |
| `summary` | `trigger_count`, `max_ducking_db`, `median_ducking_at_trigger_db` and `median_recovery_ms` (onset until the dip is within 1 dB again) |

All series start at `start_beat` and use `resolution_ms` (default 5 ms). The
object also repeats the detector settings and the modulator's mappings.

```json
{"tool": "project_analyze_audio", "arguments": {"project_id": "…", "mode": "stems",
  "track_ids": ["<pad>"], "start_beat": 32, "end_beat": 40,
  "sidechain": {"track_id": "<pad>", "device_id": "<Tool>", "modulator_id": "<Audio Sidechain>", "resolution_ms": 5}}}
```

## Recording and monitoring

Use `track_recording_set` to set `record_arm` and `monitor_mode` (`off`,
`auto` or `on`) by track ID on an audio, hybrid or instrument track.
`track_get` and the tracks in `project_get` report both fields. Bitwig
applies these session controls outside its project Undo history.

For the Arranger, seek while stopped, arm the input tracks, then call
`transport_record` with `action: "start"`. Use `"arm"` to enable the Arranger
record button while stopped. Start enables recording and confirms engine
playback, including during a count-in. `transport_get` separates the
Arranger record button (`record_enabled`) from project-wide recording
activity (`recording`). Call `transport_record` with `"stop"` to disable
Arranger recording and keep playback running. Use `transport_stop` to
stop playback too. Re-read transport and clips as the engine finalizes a take.

For the Launcher, call `launcher_slot_record` with `"start"`, the armed
track ID and the zero-based scene index of an empty slot. Start playback with
`transport_play` if the slot is queued while stopped. Poll `launcher_slot_get`
for `recording_queued` and `recording`. Call `launcher_slot_record` with
`"finish"` from the active recording state to transition to playback at
Bitwig's launch boundary. Inspect the resulting clip through `clip_get`.
Recording creates Bitwig's native Recording Undo step.

Use `recording_settings_get` to read the active project's recording options.
`recording_settings_set` accepts a project ID and any of `punch_in`,
`punch_out`, `arranger_overdub`, `launcher_overdub`,
`launcher_record_as_takes` or `take_length_beats`. For an Arranger punch,
set the loop boundaries with `transport_set_loop`. For Launcher audio
comping, enable `launcher_record_as_takes` and set the length of each take in
quarter-note beats before recording into an empty Launcher slot. Use
`launcher_slot_record` to start and finish, then inspect the take lanes and
comp regions with `clip_comp_get`.

## Window and dialog status

Call `ui_status` with no arguments to see visible Bitwig windows and
in-window surfaces. It works before a project opens. Dashboard entries include
`dashboard_page`, such as `projects` or `settings`, and refer to their project
window with `parent_id`. `focused_window_id` points to the focused window
when Bitwig has focus.

`blocked_by_dialog` reports whether a detected modal dialog is blocking
the interface. If true, `blocking_dialog` includes the title when available
and distinguishes built-in Bitwig dialogs from native Windows dialogs.
Use the status to decide whether to ask the user to handle a dialog.

The response includes `ui_snapshot`, `snapshot_at` and `snapshot_age_ms`
so agents can tell a recent observation from a stale one. Bitwig model
reads wait briefly for the UI queue. The Windows check reads the Bitwig
process's visible windows independently. When the snapshot is stale or
unavailable and there is no detected dialog, `blocked_by_dialog` is null.
`bridge_busy` reports a separate bridge request in progress. Windows hosted
in a separate plug-in process are outside this tool's scope.

## Library, saving and export

- `project_save_copy` creates a new native project folder with media and
  captured plug-in state while keeping the active project path. Supply an
  absolute `.bwproject` path inside the new folder.
- `project_export_dawproject` writes a new archive with media.
  `project_import_dawproject` appends a local archive in one Undo step.
  Embedded media and external media beside the archive are supported.

Use `preset_search` or `sample_search` with a case-insensitive `query` on the
filename stem. Omit `query` to browse. By default the tools scan local Bitwig
library directories. Supply `roots` to search specific absolute directories.
Page with `offset` and `limit`, and pass returned paths to `device_load_preset`
or, for WAV samples, `clip_import_audio`. These searches cover files on disk.
Browser tags and assets stored only inside package archives are outside that scope.

Use `device_save_preset` with the device and track IDs to save the selected
device and its nested chains. Pass a new absolute `.bwpreset` path within an
existing directory. Bitwig uses the filename stem as the preset name. Creator,
category, space-separated tags and description can be set on the saved file.
The source device keeps its settings and metadata.

`embed_external` and `embed_packaged` enable Bitwig's optional media collection.
Bitwig carries existing embedded samples into the new preset. Call `preset_get`
to read metadata and see which media references have embedded entries. Use
`device_load_preset` to load the resulting file into a track or nested chain.

Get the active project's `project_id` and `path` from `project_get`. Use
`project_save` for the existing file and `project_save_as` for a new file.
`project_collect_and_save` uses Bitwig's native media collection and saves to
the current path. It collects external media by default. Set `collect_packaged`
to `true` to include referenced package media and `collect_external` to `false`
to skip external media.

Use `project_export_audio` on a saved project with the audio engine connected.
Choose an absolute `output_dir` that does not exist yet and whose parent exists.
`mode: "mixdown"` writes the master to `Mixdown.wav`. `mode: "stems"` writes
post-fader WAVs for the given `track_ids` in order, or for the top-level tracks
and returns when no IDs are supplied. The default range starts at beat zero and
ends at the final Arranger clip. Specify `end_beat` for empty arrangements or to
include effect tails. Sample rate defaults to 48 kHz and bit depth to 24-bit PCM.
Poll `project_export_status` with the returned `export_id` until it reports
`completed` or `failed`. A failed render may leave partial files in the export
folder.

## Track structure and audio routing

`track_routing_get` and `track_routing_set` list every possible input and
output. Pass `verbose: false` for the current input, output and sends only.
`routing_overview` lists every track's current output, its parent group and
the expected destination (the immediate parent group, or Master for top-level
tracks). `output_matches_parent` and `mismatch_count` flag tracks that bypass
their group:

```json
{"tool": "routing_overview", "arguments": {"project_id": "…"}}
→ {"master_track_id": "…", "mismatch_count": 1, "tracks": [{"track_id": "…", "name": "Chord Stab",
   "parent_id": "<Music>", "output": {"route_id": "…", "name": "Master", "track_id": "<Master>"},
   "expected_output_track_id": "<Music>", "output_matches_parent": false}, …]}
```

Use `track_move` with a zero-based final `destination_index`. Main tracks and
returns each have their own sibling list. Omit `destination_group_id` to stay
in the current group, pass `root` for the top level, or pass a group track ID.
Omitting the index appends to that list. `track_group` creates a group around
selected sibling main tracks and keeps their order. Use `track_move` to move a
return into a group. Moved tracks retain their IDs and contents.

`track_delete` removes a track through Bitwig's native delete operation. For a
group, use `group_contents: "keep"` to promote its children and returns to the
parent, or `"delete"` to remove the entire group. Either choice removes the
group's own devices and automation. Keeping children moves them in an Undo
step before the native deletion. Use `solo` in `track_update` to toggle a track
or group, and read the resulting state with `track_get`.

Use `track_routing_get` to read the selected input and output and the available
audio routes. Pass a returned `route_id` and `direction` to `track_routing_set`.
Inputs on audio-capable tracks include available hardware ports and compatible
pre- and post-fader track taps. Outputs include compatible track and group
destinations, configured hardware ports and Bitwig's default output. Use
`none` to clear a route. Bitwig's feedback checks filter the choices. Existing
routes outside the audio choices can appear with `kind: "other"`.

Use `track_update` with `send` to set `amount_db`, `mode` (`auto`, `pre` or
`post`), or both. Identify the send by `target_track_id` from the track's
`sends` list, or by its current `index`. Send slots come from Bitwig's returns
and depend on the current group hierarchy.

## Clip copies, playback and scenes

To copy an Arranger clip into an empty Launcher slot, call `clip_duplicate`
with its Arranger `clip_id` and `destination_scene_index`. Supply
`destination_track_id` for a compatible destination on another track.
For a copy within the Launcher, include the source `scene_index`.

- `launcher_track_stop` stops Launcher playback on a single track, with
  optional immediate timing. `launcher_track_return_to_arranger` switches
  the track back to Arranger playback.
- `launcher_slot_settings_get` returns the regular launch settings and their
  native choices. Use `launcher_slot_settings_set` with the clip ID to edit
  launch quantization, mode, loop reference and Next Action in one Undo step.
- `clip_note_expressions_get` reads an individual MIDI note's gain, pan,
  pitch, timbre and pressure curves. Supply an `expressions` object on a note
  in `clip_add_notes` or `clip_edit_notes` to replace named curves. Point
  beats are relative to the note. An empty point array clears that curve.

Use `clip_duplicate` with the source clip ID. In the Arranger, supply the
destination `start_beat`. In the Launcher, supply the source `scene_index`
and `destination_scene_index`. Either view accepts an optional compatible
`destination_track_id`. Choose a range or slot free of clips and automation clips.
Copies have independent note and audio event contents and retain the source's
visible length, loop and play start. Bitwig copies automation to compatible
parameters. Audio events continue to reference the same source files.

Use `clip_update` with `play_start_beat`, `loop_enabled`, `loop_start_beat`
or `loop_length_beats`. The beat values are clip-local. A loop-start edit
keeps the current loop length unless you supply a new one. Use `clip_delete`
with the source clip ID and, for Launcher clips, its current scene index.
Deletion also clears associated clip automation. Free track automation has
its own lane and editing tools.

Use `scene_list` to resolve a scene ID or index and `scene_update` to rename
or recolor it. `scene_move` places the whole scene at its zero-based final
`destination_index`. `scene_duplicate` inserts a native copy after the
source by default, or at the supplied final index. Both operations carry
the Launcher slots and their automation. `scene_delete` removes the scene
and its contents. Scene IDs stay usable when a scene is reordered. Refresh
IDs for restored scenes and clips after undoing a deletion.

`scene_launch` triggers the whole scene with Bitwig's launch settings.
Use `launcher_slot_launch` to trigger just one clip. Pass its optional
`clip_id` to guard against a changed slot. Check `playing` in
`launcher_slot_get` or `playback_queued` in `clip_get` while launch
quantization is pending. Use `launcher_slot_set_stop_button` on an empty
slot to control whether launching that scene stops an active clip on its track.

## Audio events, fades and stretch

`clip_append_audio_event` inserts a local WAV in a free range of an existing
audio clip. Use clip-local beats and include `scene_index` for a Launcher clip.

Use `clip_get` to find an audio clip's event IDs. It also reports the clip and
event fades and each event's source offset in seconds. Call `clip_audio_event_get`
with an event ID to see the Gain, Pan, Pitch and Formant curves and warp markers. For
Launcher clips, pass `scene_index` with either tool.

Use `clip_edit_audio_events` with up to 128 ordered operations on one clip.
The call is one Undo step and rolls back if any operation fails. It can also
run inside `project_edit_batch`. Clip-local positions and fade lengths are
in quarter-note beats.

| Operation | Arguments |
| --- | --- |
| `move` | `event_id` and a free `start_beat` |
| `trim` | `event_id` and `start_beat` and/or `end_beat` inside the current event. A left trim preserves source alignment. |
| `split` | `event_id` and an interior `beat`. Use `ref` to assign an alias to the right event. |
| `duplicate` | `event_id`, a free `start_beat` and optional `ref` for the copy |
| `delete` | `event_id` |
| `slip` | `event_id` and the desired `source_start_seconds` in the file. Clip-local geometry stays fixed. |
| `reverse` | `event_id` and optional `reversed`. Omit the flag to toggle and mirror the event's expressions. |
| `scale_content` | `event_ids` and a positive `factor`. Use `keep_positions: false` to scale spacing from the first selected start. |
| `expression_point_add` | `event_id`, `expression`, event-local `beat` and `value`, with optional `spread`, `interpolation` or `bend` |
| `expression_point_update` | `event_id`, `expression`, `point_id` and at least one point property to edit |
| `expression_point_delete` | `event_id`, `expression` and `point_id` from `clip_audio_event_get` |
| `set_properties` | `event_id` and event fade properties, `mute`, `warp_mode` or `gain_db`. A gain value replaces the event's gain expression with a constant level. |
| `set_warp_markers` | `event_id` and the complete `markers` array. Include at least two anchors with increasing `beat` and `source_seconds`. |
| `set_clip_fades` | One or more fade properties on the parent clip |
| `apply_fades` | `event_ids` and `mode` equal to `reset`, `auto_fade` or `auto_crossfade` |

An alias begins with `$` and can be used as an `event_id` later in the same
call. Warp beats are positions in the event's source mapping. Preserve
the other anchors when inserting, moving or removing markers, and choose
a stretching mode to use the map for playback. Page through dense maps
using `warp_offset` and `warp_limit` when reading. Re-read the clip after
Undo or reopening for the current event IDs.

Expression names are `gain`, `pan`, `pitch` and `formant`. Gain uses
dB, with `null` for silence. Pan uses -100 to 100 percent. Pitch and
Formant use semitones. Expression points include a `spread` from 0 to 1
as a fraction of the native range, `hold` or `linear` interpolation
and a `bend` from -1 to 1. Moving a point into an occupied beat fails
and rolls back the call. The curve's `active` flag describes whether
the current warp mode uses the stored curve in playback. Gain points
are also returned in the existing `gain_points` field.

The three length properties are `fade_in_beats`, `fade_out_beats` and
`pre_fade_beats`. Use either `fade_in_beats` or `pre_fade_beats` when
editing the left edge. A pre-fade extends before the original start. The
returned `fade_in_beats` is signed, with a negative value for a pre-fade.
Use `fade_in_curve` and `fade_out_curve` for Bitwig's 0 to 2 curvature
values, or `fade_in_shape` and `fade_out_shape` to choose `slope` or
`s_curve`. Bitwig bounds fade times using the native clip or event
geometry. The edit returns the applied values.

Use `clip_apply_fades` to run Reset Fades, Auto-Fade or Auto-Crossfade on
selected audio clips, with the same `mode` values. Automatic fades use
the current fade duration preference. Auto-Crossfade uses pre-fades and
pairs nearby selected items according to Bitwig's timeline adjacency.
Launcher clips can have fades, and crossfades between events can take
place within a Launcher clip.

Use `clip_normalize_audio_events` with `event_ids` in one clip. Bitwig
measures the source peak within each event's playback range and replaces
that event's Gain curve with a single normalization point. The response
reports the measured peak and applied gain. Silent ranges keep their
existing curve. The tool checks the active project and its edit history
again before applying all changes in one Undo step.

## Audio comping

Use `clip_comp_get` to inspect an Arranger or Launcher audio clip's take
lanes and regions. A take reports its placement and source start as
separate beat positions, along with the audio events in its source lane.
Region and take placements are on the clip's content timeline. Supply
`scene_index` for a Launcher clip, including when it is the source of
`copy_take`.

`clip_comp_edit` applies ordered operations in one Undo step.

| Operation | Behavior |
| --- | --- |
| `initialize` | Make the clip's original audio the first take. |
| `copy_take` | Copy an existing audio clip's composite audio as another take. Supply `source` with `track_id`, `clip_id` and optional `scene_index`. |
| `store_composite` | Capture the current composite as a take in the same clip. |
| `update_take` | Change the take's `name` or slide it to a new clip-local `start_beat`. |
| `move_take` | Reorder a take using its final zero-based `index`. |
| `fold_take` | Apply Fold to Takes using the supplied `length_beats`. |
| `delete_take` | Remove the take and its assigned comp regions. |
| `set_region` | Select `take_id` for `start_beat` through `end_beat`, replacing the covered portion of existing regions. |
| `update_region` | Change a region's take, bounds, `offset_beats` or `gain`. Gain is 0 to 2 in Bitwig's native scale, with 1 at unity. |
| `delete_region` | Remove a region from the composite. |

Re-read the comp after Undo, reopening or an edit that overlaps existing
regions. Native overlap handling can split a region and assign new IDs.

## Device chains and modulation

Use `device_delete` for a root or nested device and `device_layer_get`,
`device_layer_update`, `device_layer_move` and `device_layer_delete` for
parallel layers. Get the device and chain IDs with `device_chain_list`.
`device_resources_get` lists Sampler and Convolution resources with their IDs.
`device_convolution_load` takes an installed impulse's package identity and
relative resource path.

Use `device_chain_list` to get a track's root chain, its devices in order, and
each device's child chains, including fixed slots such as FX and Note FX.
Use `device_chain_add` to create a layer in a parallel container such as
Instrument Layer. Pass the chain's ID as `chain_id` to `device_add_native`,
`device_add_plugin` or `device_load_preset`. With no chain ID, they use the
track's root chain. Device and automation parameter tools accept IDs of
nested devices.

Use `device_move` with the zero-based **final** index. Omit
`destination_chain_id` to reorder within the current chain. Specify another
chain on the same track to move the device there.

For an LFO on Ladder's filter, add `LFO` with `modulator_add` on the Ladder
device. Get `FREQUENCY` from `device_parameters`, then pass that ID, the
modulator ID and `depth: 0.25` to `modulation_set` on the same device. Depth
is a signed fraction of the target's native range. Use `output_id` from
`modulator_list` for a source with multiple outputs. Repeating the same
mapping updates its depth. Use `modulation_delete` with the route ID to remove it.

Omit `device_id` to use the track's modulator grid. For a different target
device in the source's native modulation scope, pass `target_device_id`.
Supported modulation targets are continuous parameters exposed by
Bitwig-native devices, Grid modules of those devices and the track mixer.

### Drum Machine pads

1. Find the Drum Machine's `device_id` with `device_chain_list`.
2. Call `device_drum_pads_list` with the track and device IDs. It returns
   pads with a chain by default. Pass a MIDI `key` from 0 to 127 to inspect one
   pad, or use `include_empty: true` to list all 128 keys. A pad without a
   chain returns `chain_id: null`.
3. Call `device_drum_pad_set` with the same IDs, the active `project_id`,
   a MIDI key and an optional name. For example, use `key: 36` and
   `name: "Kick"`. Calling it again for key 36 edits that pad.
4. Pass the returned `chain_id` to `device_add_native`, `device_add_plugin`
   or `device_load_preset`. To load a sample, insert a Sampler and use the
   returned Sampler `device_id` for its resource calls.

### Sampler resources

Use `device_resources_get` to find the Sampler's `resource_id`, current
sample settings and `playback_mode_choices` when the device exposes them.
`device_sampler_load` takes an absolute local path for a single sample or
a list of zones with key and velocity ranges.

`device_sampler_update` takes the project, track, device and resource IDs.
Place sample edits under `settings`. For a multisample, also pass the
zero-based `zone_index` returned by `device_resources_get`. The top-level
`playback_mode` applies to the device and can be set on its own or in the
same Undo step as sample edits.

For example, add the following arguments to the ID fields to set a loop on
a single loaded sample at least one second long.

```json
{
  "playback_mode": "textures",
  "settings": {
    "sample_start_seconds": 0.1,
    "sample_end_seconds": 0.9,
    "loop_start_seconds": 0.25,
    "loop_end_seconds": 0.75,
    "loop_crossfade_seconds": 0.05,
    "loop_mode": "ping_pong",
    "gain_db": -6,
    "detune_semitones": 1.25,
    "root_key": 40
  }
}
```

Sample and loop positions are measured from the start of the source file.
Crossfade is a duration in seconds. Loop modes are `off`, `loop` and
`ping_pong`. Read the returned settings to confirm the edit.

### Device parameter values and enum choices

`device_parameters` reports each native continuous control's normalized
`value` together with Bitwig's `display` text, `native_unit`, `native_value`
and the native range (`native_min`, `native_max`). Enums report the native
`value`, its zero-based `index`, the `display` text and all `choices`, for
example EQ-5 `TYPE1`, Delay-4 beat times, Delay+ `STEPS` and `UNIT`, or Reverb
`SHAPE`. `device_parameter_set` accepts a choice label for an enum:

```json
{"tool": "device_parameter_set", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<EQ-5>",
  "parameter_id": "TYPE1", "kind": "enum", "value": "Low-shelf"}}
```

### Panel controls of Polymer, Filter+ and Sweep

These devices are Grids internally. Their Cutoff, Resonance, Drive, envelope
and oscillator controls belong to Grid modules, so their direct
`parameters` only contain controls such as Output, Pitch and Timebase. For
these devices, `device_parameters` also returns `module_parameters`, grouped by
`module_id` and module name, in the same format as `grid_get`. Pass
`include_modules: true` to get them for Poly Grid or FX Grid too.

Address a module control with `module_id` and its parameter ID. This works with
`device_parameter_get`, `device_parameter_set`, the automation tools and, as
`target_module_id`, with `modulation_set`. `kind` can be omitted. Continuous
values accept a `unit`:

```json
{"tool": "device_parameter_set", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Filter+>",
  "module_id": "<filter module>", "parameter_id": "Cutoff Frequency", "value": 800, "unit": "hertz"}}
{"tool": "automation_set_point", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "module_id": "<filter module>", "parameter_id": "Cutoff Frequency", "beat": 32, "value": 0.4}}
```

### Native modulators on Grid modules

A native modulator on Polymer, Filter+ or Sweep can modulate a control inside
the device's Grid, as when dragging it onto a Polymer knob in the UI. Pass
`target_module_id` with a parameter ID from `grid_get` or `module_parameters`.
If only one module of the target device exposes the requested ID or display
name, `modulation_set` resolves it without `target_module_id`. If several do
and exactly one of them sits in a panel slot, the slot module wins, so
`Cutoff Frequency` on a default Polymer targets the filter slot (Low-pass MG)
rather than its fixed High-pass. Otherwise the error lists the candidate
modules. No Grid modules are added, so the
device keeps its fixed layout.

```json
{"tool": "modulator_add", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "modulator_name": "Random"}}
{"tool": "modulation_set", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "modulator_id": "<Random>", "target_module_id": "<filter module>", "parameter_id": "Cutoff Frequency", "depth": 0.3}}
```

The route then appears in `modulator_list` with `target_module_id` and in
`grid_get.modulation_routes` with `source_modulator_id`. The same mapping is
available inside `grid_edit` as `set_modulation` with `source_modulator_id`.
Each mapping is one Undo step.

### Modulator parameters and removal

`modulator_parameters_get` lists a modulator's parameters, for example LFO
Rate, Timebase, Shape, Phase and Retrigger, or Random Rate, Smooth, trigger
mode and polarity. Each entry has `parameter_id`, `kind`, the normalized
`value`, `display`, `native_unit` and `native_value`, and `choices` for enums.
`modulator_parameter_set` writes one parameter in one Undo step. Use a
normalized value, a value with `unit`, a choice label or a Boolean.
`parameter_id` may also be the display name. Random's `RATE` has no native
unit, so set it normalized and choose its scale with `TIMEBASE` (Hertz, a note
value, or Hold).

```json
{"tool": "modulator_parameter_set", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "modulator_id": "<Random>", "parameter_id": "TIMEBASE", "value": "8th note"}}
{"tool": "modulator_parameter_set", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "modulator_id": "<Random>", "parameter_id": "RATE", "value": 0.4}}
```

`modulator_delete` removes a modulator together with all of its mappings in one
Undo step and reports `removed_route_count`. `modulation_delete` removes a
single mapping and keeps the modulator.

```json
{"tool": "modulator_delete", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "modulator_id": "<LFO>"}}
```

### Hosted plug-ins

`device_export_vst3_preset` writes the hosted plug-in's current state to a new
`.vstpreset` file with the audio engine connected.

Use `plugin_catalog` to search Bitwig's scanned CLAP and VST3 entries by name or
ID. Pass its exact `format` and `plugin_id` to `device_add_plugin`. Use a
zero-based `index` to insert at a specific position. Insertion creates one
project Undo step labelled `Agent: Add Plug-in`.

The inserted instance and `device_parameters` report Bitwig's `load_state`.
Connect the audio engine if needed and wait for `loaded` before writing a
parameter. Use a `parameter_id` from that instance, `kind: "double"` and a
normalized value between 0 and 1. Plug-in parameter edits use the hosted
plug-in's native Undo label. Use the same parameter selector with the
automation tools. `device_save_preset` and `device_load_preset` use Bitwig's
native state capture and restore.

Use `plugin_routing_get` for a loaded plug-in's output buses and assigned
chains. If the plug-in declares a sidechain input, the result includes its
current route and sources that pass Bitwig's feedback checks.
`plugin_routing_edit` applies its ordered changes in one Undo step.

| Operation | Arguments |
| --- | --- |
| `set_sidechain` | `route_id` from the sidechain's `inputs`. Use `none` to clear the assignment. |
| `add_output` | `bus_id` from `output_buses` |
| `add_missing_outputs` | Creates one chain per unassigned output bus. |
| `set_output` | `chain_id` and `bus_id`. Retains the chain and its devices while assigning it to another available bus. |
| `remove_output` | `chain_id`. Removes the chain and its devices. |

Use `device_chain_list` to edit devices on each output chain. Route a
receiving track or plug-in sidechain from a chain's Pre Fader or Post Fader
tap. These routes have `kind: "plugin_output"` in the source list.

## Native sidechains

Call `native_sidechain_get` with a track and native device, such as Compressor+,
to discover its external inputs and eligible sources. For an Audio Sidechain
or Note Sidechain modulator, supply the `modulator_id` returned by
`modulator_add` or `modulator_list` along with its host. Omit `device_id` for a
track modulator.

Each input's `signal` is `audio` or `notes`. A note input, such as those of Note
Sidechain and Note Receiver, lists the note sources from Bitwig's routing menu:

| `kind` | `route_id` | Source |
| --- | --- | --- |
| `track` | `<track>/notes` | Notes after the track's devices |
| `device_output` | `<device>/notes` | Note output of a device, including devices in nested chains |

Note inputs don't accept audio routes, and audio inputs don't accept note routes.

Choose a `route_id` from the selector's `routing.inputs` and pass it to
`native_sidechain_set`. Use `none` to restore the default input. Pass
`input_id` when the target exposes more than one sidechain input. Bitwig
checks for feedback, and an assignment is one Undo step.

For Audio Sidechain, the result also includes a `detector` object. Pass some
or all of its fields to `native_sidechain_set`. Low Cut and High Cut use
hertz, Rise and Fall use milliseconds, and `mode` is `peak` or `rms`.
Use a detector-only request to retain the current source. Including both
`route_id` and `detector` applies the changes in one Undo step.

For volume ducking, put Audio Sidechain on Tool, select the trigger track's
Pre Fader or Post Fader tap, and tune the detector for that signal. Use
`modulation_set` with negative depth to map the output to Tool's `VOLUME`.
Measure the resulting dips with the `sidechain` option of
`project_analyze_audio` (see [Mix analysis](#mix-analysis)).

Pass `verbose: false` to `native_sidechain_get` or `native_sidechain_set` to
omit the list of eligible sources and keep only each input's current route.

## Grid patches

Use `grid_module_catalog` to find stock module UUIDs. Use `grid_get` with a track
ID and a device ID from `device_chain_list` to read a live patch, including
patches loaded from projects or presets. It returns module positions and sizes
in Grid cells, port IDs, signal cables, editable scalar parameters and
modulation routes. Each continuous parameter has the normalized `value`,
Bitwig's `display` text (for example `1.20 kHz`, `100 %` or `350 ms`), and its
value in the native display unit as `native_value` with `native_unit`,
`native_min` and `native_max`. Enums have `choices` and `display`. Routes
from the device's own native modulators into its modules carry
`source_modulator_id` instead of `source_module_id`. Modules such as Modulator Out expose a list of
`modulation_outputs`, and `modulation_routes` identifies each source output,
target parameter and normalized depth.
Sampler modules also report their resource mode and the local file and audio
metadata for a single sample when available.

`grid_create` inserts Poly Grid (`poly`), FX Grid (`fx`) or Note Grid (`note`)
on a track. Pass `chain_id` for a nested device chain. Set `empty: true` to
start on an empty canvas. The optional `operations` array builds the patch in
the same Undo step as device creation.

`grid_edit` applies up to 128 operations to one patch in one Undo step. If an
operation fails, Bitwig rolls the entire call back. The same operations work
inside `grid_create`.

| Operation | Arguments |
| --- | --- |
| `add_module` | `module_uuid`, cell coordinates `x` and `y`, and a unique alias such as `ref: "$osc"` |
| `move_module` | `module_id`, `x` and `y`. Choose a position clear of other modules. |
| `remove_module` | `module_id`. Bitwig's native deletion can connect neighboring modules automatically. |
| `connect` | `from` output and `to` input. Each has `module_id` and `port_id`. Set `replace: true` to replace an occupied input. |
| `disconnect` | `to` with the destination `module_id` and `port_id` |
| `set_parameter` | `module_id`, `parameter_id` and `value`. Use 0–1 for continuous controls, a Boolean for switches, or a zero-based index or label from `choices`. With `unit` (`hertz`, `milliseconds`, `seconds`, `percent`, `semitones`, `decibel` and the other units of the extension API), `value` is in that unit; values outside the native range are rejected. |
| `set_modulation` | `source_module_id` (a Grid module) or `source_modulator_id` (a native modulator of this device), `parameter_id`, signed normalized `depth` from −1 to 1, and one of `target_module_id` or `target_device_id`. Pass `output_id` when the source has several modulation outputs. |
| `delete_modulation` | `route_id` from `modulation_routes`. |
| `set_sample` | `module_id` and an absolute local audio file `path`. Replaces the Grid Sampler's resource with one sample. |
| `clear_sample` | `module_id`. Removes the Grid Sampler's current resource. |

Use an alias in a module ID field to reference a module added earlier in the same
call. The response includes the updated graph and the surviving aliases in
`module_ids`. A full Polymer graph is large. Pass `response: "changed"` for only
the modules, cables and routes that the operations touched, or
`response: "summary"` for counts and the changed module and route IDs. Removed
modules are listed in `removed_module_ids`.

```json
{"tool": "grid_edit", "arguments": {"project_id": "…", "track_id": "…", "device_id": "<Polymer>",
  "response": "changed", "operations": [
    {"op": "set_parameter", "module_id": "<filter module>", "parameter_id": "Cutoff Frequency", "value": 650, "unit": "hertz"},
    {"op": "set_parameter", "module_id": "<amp envelope>", "parameter_id": "Decay", "value": 180, "unit": "milliseconds"}]}}
``` After undoing a deletion or reopening the project, re-read the
patch to get its current module IDs. Save with the existing project tools.
For a portable preset, use `device_save_preset` with `embed_external`.
Use continuous module parameter IDs from `grid_get`, or native device
parameter IDs from `device_parameters`. Bitwig validates the target scope.
A Modulator Out can target a Grid module or a device in the Grid's FX chain.
Multisample zone editing and editing Via mappings remain open.

### Slots in Polymer, Filter+ and Sweep

Polymer, Filter+ and Sweep find their swappable modules by position in the
module list. Switch these modules with `device_slot_set`, which calls the
replacement the devices' slot menus use. Bitwig keeps the slot's position,
canvas cell and compatible cables, converts what it can of the settings and
records the change as its own Undo step. `grid_edit` rejects removing the
built-in modules of these devices, because removal shifts the positions and
leaves the panel showing the wrong module. Build patches that need additional
modules in Poly Grid or FX Grid.

| Device | Slots |
| --- | --- |
| Polymer | `oscillator`, `filter`, `amp_envelope`, `filter_envelope` |
| Filter+ | `filter`, `shaper` |
| Sweep | `filter_a`, `filter_b`, `shaper` |

1. Call `device_slots_get` with the track ID and the device ID. Each slot lists
   its current module and the menu's `choices` with category, name and
   `module_uuid`.
2. Call `device_slot_set` with `slot` and a `module_uuid` from that slot's
   choices. The response lists the updated slots. The replaced module gets a
   new module ID.

A slot with `layout_error` holds a module of another kind, usually after an
earlier `grid_edit` removed and re-added modules. Undo that edit or start from
a fresh device. `device_slot_set` refuses such a slot.

## Automation

- `automation_clip_create` writes a standalone Arranger automation clip and
  its points in one Undo step. Choose a mixer parameter, device parameter or
  existing lane ID. The destination range must be free. Point beats are
  relative to the new clip.
- `automation_replace_points` replaces all points in one free track curve
  or one automation clip. Send an empty array to clear that curve. Existing
  automation clips on the track are preserved when replacing free points.
- `automation_clip_delete` removes one standalone Arranger automation clip.
  Use the lane and clip IDs from `automation_list`.

1. Call `automation_list` with a track ID to get its lane IDs and automation
   clips. Existing standalone automation clips have their own IDs.
2. Use `automation_get_points` with a lane ID. For a clip curve, add its
   `automation_clip_id` or pass its source audio or note `clip_id`. Include
   `scene_index` when targeting a Launcher source clip. Use `offset` and
   `limit` to page through dense curves.
3. Use `automation_set_point` to insert a point or update one at the same
   beat. To target a parameter directly, pass `mixer_parameter` (`volume`,
   `pan`, `mute`, or `send` with a `send_index`) or the
   `device_id`, `parameter_id` and `kind` from the device tools. A lane and
   a matching automation clip are created when needed.
4. Use a point ID and the same curve selector with `automation_move_point`
   or `automation_delete_point`. Moving preserves the point's value and
   curvature and rejects a destination that already has a point.

Track automation uses zero-based song beats. Clip automation uses the clip
content's beats. Use `play_start_beat` from the clip listing to locate the
first beat that plays in a trimmed clip. Point values are normalized to
0–1 in the parameter's range. Continuous points can use hold or linear
interpolation and an outgoing curve. Setting a value preserves the point's
existing shape unless shape fields are supplied.

Clip aliases share their native point data. Bitwig can create or recreate
hold points at the edges of gaps between Arranger automation clips to maintain
the track curve. Deleting the last point in an automation clip can leave a
default point that Bitwig adds to keep the clip playable.

### Relative clip automation

Bitwig 6 migrates additive and multiplicative automation from Bitwig 5 projects
to routed native Macro controls. `automation_list` identifies compatible
routes with a `mode` of `additive` or `multiplicative` and returns the underlying
`parameter_name`. Select the matching lane and a clip. All four point tools
accept `mode` as an optional check on the selected lane. When setting a point
by mixer or device parameter, specify `mode` to select its relative lane.

Use `relative_value` in place of `value` for an additive offset from −0.5 to +0.5
of the parameter range or a multiplicative factor from 0 to 1. For example,
`relative_value: -0.2` offsets by −20% of the parameter range in additive mode.
`relative_value: 0.5` scales to half in multiplicative mode. Relative reads
include both `relative_value` and the normalized `value` used by the older tools.

Use `automation_create_relative_route` to set up a continuous mixer or
native-device parameter in a fresh project. Pass the parameter
selector and `mode`, then pass the returned `lane_id` and a clip selector to
`automation_set_point`. Use the tool again for the other mode if needed.
Repeating a setup returns the existing lane. Both modes can target the same
parameter. The multiplier scales the base and additive offset together.

Additive setup can coexist with existing absolute automation. Multiplicative
setup transfers the current base value and any existing absolute track and clip
curves to a native `/Abs` Macro in one Undo step. The default multiplier is 1.
Use the returned `base_lane_id` to read the transferred curves and refresh
automation clip and point IDs. These reads use the Macro's normalized range.
When setting an absolute point by mixer or device parameter, keep using that
parameter's normalized range. The bridge converts the value and returns the
point on the base lane.

## Development

Use `tools/build_releases.py --mod agent-bridge` with the stock Windows 6.1.7 JAR,
the matching Patchbay bundle and JDK 25.0.4.1. The build verifies import,
checksums, hook resolution and prepared helper linkage. See the repository's
[release guide](../docs/releasing.md#local-build).

The startup hook starts the local listener and the window-status sampler.
Project requests resolve the active
tab on Bitwig's application thread, and native model operations run on the
selected project's document thread. Agent clients share the schemas packaged
with the CLI in `client/tools.json`.

## Validation

### Undo and preset compatibility

On Windows x64 with Patchbay 0.36.0-dev.17, dev.72 and dev.73 passed offline
preparation for 6.1.7 and 6.1.10. On 6.1.10 both passed live MIDI clip and
Poly Grid edits, Undo, Redo and rollback. Use dev.73 for native preset saving
on 6.1.10. It also passed the preset write and readback check.

Run [live_smoke.py](test/live_smoke.py) with the packaged client, the running
bridge endpoint and an existing output directory.

```powershell
python agent-bridge/test/live_smoke.py --client $agent --endpoint $endpoint --out $out --undo-only
```

The test undoes a clip insertion, fails the second insertion in a batch,
then redoes the original step by ID. It repeats the history check with a
Grid move followed by a conflicting module insertion. It leaves a unique
`.bwpreset` in the output directory and closes its test tab on success.

### Drum Machine and Sampler smoke test

Run [live_smoke.py](test/live_smoke.py) with the packaged client, the live
endpoint and an existing output directory.

```powershell
python agent-bridge/test/live_smoke.py --client $agent --endpoint $endpoint --out $out --drum-sampler-only
```

The test creates its own project, generates a WAV and renders a note through
the pad's nested Sampler. It verifies pad chains, Undo/Redo, Sampler values,
invalid-input rejection, isolation between multisample zones and reopening.
The dev.71 run passed on Windows Bitwig 6.1.7 with Patchbay 0.36.0-dev.17 and
printed `DRUM_SAMPLER_OK`. See [coverage](COVERAGE.md#devices-automation-and-interface)
for the tested scope.

### Other smoke tests

- `--project-workflows-only` exercises Launcher controls, note curves, Groove,
  device layers, Sampler loading, snapshots, audio-event insertion,
  DAWproject interchange and native project copies.
- `--hosted-copy-only` checks that a VST3 parameter edit made immediately
  before copying a project survives reopening. The default fixture is
  Polarity-RES with its Mix parameter. Pass `--plugin-name` and
  `--plugin-parameter` to choose another installed VST3 with a continuous
  parameter.
- `--clip-automation-authoring-only` checks Arranger-to-Launcher copies,
  attached automation, bulk point replacement, standalone automation clips,
  Undo/Redo and reopening.

The Windows 6.1.7 build passed Patchbay preparation and the live smoke test
with the packaged client. The test covers track automation, automation in
Arranger and Launcher clips, point edits and collision rejection, and
automation persistence after reopening. It also checks clip and note edits,
preset loading, and tool discovery through MCP. The fresh-project test creates
both relative modes in either order on mixer and native-device parameters and
checks idempotence. It checks migration of free track points and Arranger and
Launcher curves, along with point shape, clip timing and persistence on reopen.
The optional Bitwig 5 test also covers migrated Launcher curves.
The device test creates Instrument Layer chains, populates Polymer's FX slot,
moves devices, loads a preset into a nested chain and verifies device- and
track-level LFO mappings to Ladder's filter before and after reopening.
The clip test covers independent clip copies, loop and play-start settings,
audio references, clip automation, scene moves and actual Launcher playback.
The project test searches for local files, saves to the existing path, collects
an external WAV and checks its reference after reopening the copied project
folder. It renders a master mix and selected track and group stems and checks
their WAV format and signal. Connect the audio engine to the smoke test project
for the export checks.
The track test reorders main tracks and returns, moves them between groups and
checks that their IDs, clips, devices and automation survive the move. It tests
solo, both group deletion modes, feedback rejection and saving internal routes
and sends. When the active driver exposes hardware ports, it tests switching
the input and output to a listed port.
The transport test checks playback on the engine, seeking while stopped and
playing, and playhead wraparound inside a short Arranger loop. It verifies the
loop range after reopening and checks tab selection, stable tab IDs, stale
project ID rejection and per-project audio-engine state.
The arrangement test copies a group time range with note and audio clips,
track automation and relative clip automation. It checks range boundaries,
collision rejection, cue markers, one-step Undo and rollback of a failed batch.
The ripple test inserts a copied section and blank time, removes an interval
and verifies the shifted positions of clips, automation and cue markers. It
also checks both edits in one Undo step and the rollback of a failed batch.
The scoped ripple test checks nested groups, selected tracks, group returns,
master automation and preservation of unselected tracks and cue markers.
The ripple move test moves a section earlier and later into occupied ranges,
checks the new positions and automation, and verifies one-step Undo and
rollback of a failed batch.
The cue section test checks marker names and IDs, same-beat markers, bounds
for the last section, and named ripple moves, copies and removals on selected
tracks or the whole Arranger. It checks undo and rollback for mixed batches.
The cue reorder test checks variable section lengths, omitted sections and
same-beat markers, along with preserved audio, notes and automation. It
checks the last section's inferred boundary and verifies that scoped edits
include nested tracks and return automation while preserving unselected
material and cue markers. Both scopes are checked for one-step Undo and
batch rollback.

The Grid test creates all three Grid device types, constructs a playable
Poly Grid patch in a nested chain, and checks module placement, cabling, scalar
controls, one-step Undo and rollback. It renders an Arranger note to an audible
stem and compares the graph after saving and reopening the project.

The slot test (`--device-slots-only`) adds a stock Polymer, switches its
oscillator to Wavetable and checks the module position, unchanged neighbors,
cables, rejected removal and wrong-slot modules, Undo and Redo, a rendered note
and the slot after reopening. It switches every slot of Polymer, Filter+ and
Sweep, checks positions and module counts, and renders Filter+ and Sweep on
an audio clip.

The audio event test uses MCP in the Arranger and Launcher to check source
alignment, geometry, fades, gain and warp edits. It verifies one-step Undo,
rollback, overlapping-target rejection and the graph of audio events after
saving and reopening.

The modulator test (`--modulator-grid-only`) adds a fresh Polymer and checks
its module parameters, display values and unit writes, compact Grid replies,
Random on the filter Cutoff via `target_module_id` and via the display name,
the Random Rate, enum choice labels, a Grid-module mapping from
`grid_edit`, modulator deletion with Undo and Redo, a batch with result
references, EQ-5 enum choices and the compact routing tools. It saves, calls
`project_reload` and confirms the new project ID, the absence of blocking
dialogs, and the mapping, depth and Rate by readback. It then renders the Polymer
and a trigger track with an Audio Sidechain on Tool in a custom `render_dir`
and checks true peak, octave bands, the fundamental, the timeline and the
measured ducking, and closes the project with `project_close`.

Run [test/live_smoke.py](test/live_smoke.py) with `--client <script>`,
`--endpoint <endpoint.json>` and `--out <existing directory>`. It creates its own
project tab and writes test files to the chosen output directory. Pass
`--grid-samples-only` to verify Grid Sampler assignment, audio output, Undo,
reopening and preset sample collection. Pass `--grid-modulation-only` to verify
internal and nested FX mappings, signal changes, Undo, rollback and reopening. Pass
`--plugins-only` to check CLAP and VST3 insertion, parameter edits and Undo,
automation, preset state and project reopening. This test uses Polarity-RES
and its Mix control in both formats. Pass `--plugin-name` and
`--plugin-parameter` to select another matching fixture. Pass
`--plugin-routing-only` to test output buses with Handy Drums Jazz Standard
VST3 and sidechain audio with Polarity-SC-Dark. The default sidechain format
is CLAP. Pass `--plugin-routing-format vst3` to verify the VST3 build. Pass
`--native-sidechain-only` to check Compressor+, track and device Audio
Sidechain modulators, Note Sidechain and Note Receiver sources, rendered Tool
ducking, invalid source rejection, Undo and project reopening. Pass
`--presets-only` to test native preset creation and reload. Add
`--media-preset <file.bwpreset>` with a sample-backed Poly Grid preset to
verify embedded media. Pass
`--meters-only` in a separate test session for live meters and Arranger range
measurements. It also checks that no analysis folder remains in the project folder
or in `%TEMP%itwig` after a completed measurement and after a render that fails
because the test locks its output file. It checks that stale folders are swept
and look-alike names kept, and that an oversized range fails with
`insufficient_space` before rendering. Put `--out` on a drive with free space. Pass `--recording-only` in a separate test session to check Arranger and Launcher
recording, monitoring, signal in the recorded WAVs, native Undo and reopening.
Pass `--launcher-takes-only` to check recording option updates and recording
multiple Launcher comp takes, including media signal, Undo/Redo and reopening.
The separate project keeps native recording and automation writes away from
the arrangement regression fixtures. Pass
`--preset <file.bwpreset>` to include the preset loading and persistence checks.
Pass `--tempo-from-audio-only` to verify master Tempo automation from a
warped clip, time selections on one or more tracks, and an explicit
selection of clips across tracks. The tests check elapsed time between
markers, partial clip boundaries, gaps, overlap priority, resumed audio,
exclusion of unselected clips, surrounding tempo, Undo/Redo, batch
rollback and reopening. The same run checks detection of two different
tempos from raw WAVs, a 96-to-144 BPM change inside one raw WAV, rising and
falling tempo ramps, silence rejection, and reuse of manual markers.
The ramp test checks the native beat-to-seconds map, overlap priority,
trim offsets, Undo/Redo and persistence.
Pass `--relative <file.bwproject>` to test relative automation with a saved
Bitwig 5 project folder. Use a default `Inst 1` track with one positive additive
Volume point at zero-based beat 1 and one multiplicative Volume point below
unity at beat 2 in Launcher scene 1.
