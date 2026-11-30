# Production Logger

Production Logger records timestamped Bitwig project and Grid edits to a live journal,
Markdown and JSONL. Version **0.1.0-dev.21** targets Bitwig Studio **6.1.7** with
Patchbay **0.36.0-dev.17** on Windows, macOS and Linux.

## Project journal

Click the **Production Logger** icon in the bottom-right panel bar alongside Browser, Project, Studio
and Mappings. **Show Production Logger** in Bitwig's Commander (`Ctrl+Enter`) toggles the same tab.
The journal uses the side panel's full height and shows the latest entries at the top. Scroll
for older entries and use the arrows to switch takes. **Start** and **Stop** control recording.
**Show Log** reveals the selected take's Markdown file.

Use **Add Note** to write a comment during or after a take. Click an entry to attach the note
to it, or Shift-click a second entry to include everything in between. Click the selection
again to clear it. Without a selection, the note applies to the take as a whole. Write in
the journal's text field, then click **Save Note** to add the note or **Cancel** to discard
the draft.

Select a saved note to edit it or delete it with confirmation. The journal, JSONL and Markdown show the updated text or omit the deleted note. Editing or deleting a note also removes its previous revision events from the selected take.

## Record a take

1. Import the ZIP in Patchbay, enable **Project: Production Logger**, then start Bitwig with **Load**. When updating,
   check that Patchbay shows the new version and relaunch Bitwig to load it.
2. Open a project and run **Start Production Logger** in Bitwig's Commander (`Ctrl+Enter`). The session follows that project.
3. Edit the project. Run **Add Production Marker** to insert a time reference you can call out in the video.
4. Run **Stop Production Logger**. When the files are saved, the session folder opens in the system file manager.
   If the file manager cannot start, Bitwig shows the folder path in a notification.

The recording actions are in **Settings → Shortcuts → Production Logger**. Every start creates a new
session and resets its timecode to zero. A marker can be used to align it with a separate video.

Saved projects keep takes under `Tutorial Logs/<project name>/` next to the `.bwproject` file.
Keep that folder with the project when moving or copying it. **Save As** to a different file name
starts a separate project journal. A running take belongs to the file it started with. For an
unsaved project, recording starts under `mods/production-logger/recordings` in the
active Patchbay settings directory. If the project is saved before Stop, the completed take
is moved or copied into its project folder. The journal copies older recordings from Patchbay's
settings when their recorded project path matches the current file. The original files stay in
the archive as a backup and **Show Log** reveals the project copy.

When switching from Tutorial Log, disable the old mod before enabling Production Logger.
The new mod uses the existing project journal and shortcut IDs. It recovers archived takes from
the old mod's settings when the recording identifies the current project.

## Session files

- `events.jsonl` contains one UTF-8 JSON object per event with `schema`, `session_id`, `sequence`,
  `type`, `elapsed_ms`, UTC `timestamp`, and `summary`. Events include session-local object IDs
  and before/after values where applicable. Beat positions are zero-based quarter notes.
- `session.md` contains the same activity as a readable timecoded list.
- `grid-start.json` and `grid-stop.json` contain the Grid graphs at the two recording boundaries.
  The start and stop events reference their respective files.

A `session_comment` stores the note as `comment` and its optional `range` as inclusive event
sequences and timecodes in milliseconds. Notes added to a finished take use its final timecode
and include the actual entry time in `added_at`. A `device_preset_saved` event exposes the saved
`.bwpreset` as `preset.path`, which the Agent Bridge can pass to `device_load_preset`.

Each snapshot contains the session ID, capture time and all Grid devices found in the project's
tracks and device chains. It records device type and placement, module type UUIDs, canvas positions,
ports, signal cables, scalar parameter values, outgoing module modulation mappings, and sample
resource references. Comment and Label modules also include their text. `grid.id` and `module.id`
match the corresponding objects in `events.jsonl`.
They identify a live object within the take. The type UUID identifies which module to instantiate.
Snapshots include a local path for single samples when Bitwig exposes one. Audio data, multisample
zone contents and module-specific data outside these fields require the source project or preset.

## Recorded edits

| Area | Changes |
| --- | --- |
| Tracks | Add, remove, rename, reorder, group, activate, mute, change volume or pan. |
| Arranger and Launcher | Add, remove, move and edit clips. Values include position or scene, length, play and loop bounds, mute and audio clip fades. |
| Transport | Enable or disable the Arranger loop, move it or resize it. The log includes the start and end beats. |
| Notes | Add, remove and edit notes. Values include pitch, duration, clip-local position, velocity, release velocity, channel, mute and the Chance, Repeats, Occurrence and Recurrence Operators. |
| Devices | Add, remove, move, activate, bypass or rename devices, including nested chains. Bitwig parameter edits include display values, including controls backed by internal modules such as Polymer's filter. VST3 and CLAP parameters exposed to Bitwig use normalized values. Content edits include Convolution impulse responses and sample references exposed by native Sampler components. |
| Presets | Save a device preset in Bitwig during a take. The log includes the preset name, device type and absolute path after the save succeeds. |
| Modulators | Add, remove, move, rename, activate and edit track or device modulators. Entries identify each modulator and its host and distinguish its controls and mappings from device parameter edits. |
| Grid | Add, remove or move modules, edit cables, change continuous or discrete module parameters, and commit text in Comment or Label modules. |
| History | Undo and Redo include the observed changes for the areas above. Nearby edits to the same Grid control, module position or device parameter are grouped. |

Capture follows the project selected at the start. Project snapshots at the recording boundaries
cover the Grid graph. Plug-in settings reach the log through the host parameter interface. Plug-in
private controls, mouse and keyboard gestures without a recorded model change, automation curves,
note expression and edits to audio events inside a clip are outside this build's coverage.

## Live check

The previous Tutorial Log build was tested on Windows Bitwig 6.1.7 and Patchbay
0.36.0-dev.16. The live check captured track
and device edits, Arranger audio and note clip moves, a clip move undone with Ctrl+Z,
note edits in the Arranger and Launcher, Polymer's filter cutoff, and a VST3 threshold.
Grid edits and project edits appeared together in the same take.
