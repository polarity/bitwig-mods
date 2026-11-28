# Multi Bus EQ

Document status: Development candidate. Windows 6.1.7 host checks are recorded under Validation; full release acceptance is pending.

Tester version: **0.1.0-dev.20**.

Edit existing native EQ-5 devices from across a Bitwig project in one window.
Each connected device appears in the sidebar. Other EQ curves and live spectra remain visible
behind the active curve. Audio stays on its original track.

## Use

1. Update the `multi-bus-eq` package in Patchbay and enable **Mixer: Multi Bus EQ**.
2. Click **Multi EQ** at the right of Bitwig's bottom bar to open the editor
   for that project or bring its open window forward. **Show Multi Bus EQ**
   is also available in the Commander and can be assigned a shortcut.
3. Open **EQs…** and click an existing EQ-5 to connect it. Click again to
   disconnect it. The list includes tracks, groups, returns, Master and nested
   EQ-5s. The track name, device name and position distinguish devices, including
   multiple EQs on the same track. This view never creates or deletes devices.
4. Select a row under **Connected EQs** to edit its native band points.
   **Shift-drag** makes fine edits. Bypass and the Output knob in the editor
   header control the selected device. Linked devices show the partner's output.
   The black graph fills the available area and resizes with the window.

In **EQs...**, each row has a **Curve** switch for the background response and
a **Spectrum** switch for the live analyzer. Selecting the EQ enables both
controls. The active EQ response stays editable. The shaded area shows the
signal entering each EQ. The line shows its output. Both follow the track
color shown in the sidebar, with gray for a missing or black color. Selecting
an EQ makes its spectrum brighter. **Bypass EQ** toggles the active device.

The **Dim** dial in the top toolbar attenuates background spectra. At 0% they
have the same brightness as the selected spectrum. At 100% they are hidden.
The default is 25%. Both input fills and output outlines follow this setting.
The selected spectrum keeps its full brightness when switching EQs.
The display preference is saved locally when the dial is released.

**Resolution** and **Speed** in the top toolbar apply to every connected EQ-5,
including devices with their spectrum hidden. **Mixed** means the current
devices have different settings. Choose Small, Medium, Large or Huge for the
FFT (1024, 2048, 4096 or 8192 samples). Drag the Speed dial for a continuous
peak decay from Freeze (0 dB/s) to Very fast (24 dB/s), or open the adjacent
menu for the five native speeds. Freeze holds peaks. The native inspector
shows the closest moving preset for intermediate rates. Multi Bus EQ stores
the exact rate with the connection and restores it with the project. Removing
the connection releases this override. Releasing the dial commits one Undo step.

Opening **EQs…** refreshes the device list. Reopen it after inserting or moving
an EQ in Bitwig. The graph monitors its connected devices without periodically
searching the project. When restoring saved connections, the mod checks their
saved tracks first and can search other tracks for a moved device by UUID.
The graph requests a repaint every 16 ms, targeting about 60 updates per second
for the selected spectrum and 30 for background spectra. These are scheduling
targets, not measured host frame rates. Cached projections, simplified paths
and a 2 ms background sampling budget limit work during heavy frames.
Fully dimmed background spectra skip projection. Background EQ responses
remain cached at 10 updates per second. Connected-device maintenance runs
separately every 500 ms. Dragging
the selected EQ still uses Bitwig's native curve and band handles.
Instructions and the status line are plain text, without button behavior.
There are no separate Connect, Disconnect, Refresh or Scale controls.

## Inverse pairs

Open **Inverse Links…**, choose a connected EQ as the source, then choose its
partner. This copies the source curve into that partner with opposite
band and output gains. Frequency, Q, filter type, band enable, global amount and
frequency shift match. Further edits to either partner update the other.
Both sidebar rows show a pair marker.

Use **Unlink** beside a pair in **Inverse Links…** to release it without restoring old values.
Each EQ has one inverse partner. Choosing a new partner replaces its previous
pair. Disconnecting either EQ also releases the pair and leaves both devices intact.
Initial linking and subsequent parameter edits use native document changes.

Bell and shelf bands support inverse pairs. Enabled cut/notch filters must be
disabled or changed first: their response has no finite inverse in EQ-5.
Changing a linked EQ to an unsupported filter pauses synchronization and displays
an explanation. Bypass, analyzer display and modulation/automation assignments
are independent. Inversion follows the stored parameter values, not audio-rate
modulation or automation playback.

Connections, per-EQ visibility and pair identities are stored in the project.
Pair listeners belong to the document and continue with the Multi Bus EQ window
closed. Opening a saved project restores them without opening this window.
Missing devices are never matched by name or chain position. Remove a missing
tab in **EQs...** and select its replacement explicitly. Window geometry is a
personal Patchbay setting. Projects from dev.1–5 migrate by their device UUIDs.
After saving with dev.6, keep using dev.6 or newer (connection payload format 2).

## Implementation and limits

- Only native **EQ-5** is supported. EQ+, hosted plug-ins and other EQ types need
  their own native UI/parameter adapter and are not listed.
- Native EQ panels, response sampling, FFT readouts and spectrum mapping come
  from the installed Bitwig JAR. The package includes no copied Bitwig device or
  DSP implementation. It never separates an already summed master signal.
- Up to 128 selected EQs. New copies have new identities and are not selected
  automatically. Track selection, audio routing and device ordering are untouched.
- SDK reference: Windows Bitwig 6.1.4. Runtime target: Windows 6.1.7 through
  Patchbay's version maps. Requires Actions and Menus 0.9.0-dev.4, included in
  Patchbay 0.36.0-dev.17.
- Window lifecycle follows shaboogen's
  [Selected Tracks View](https://github.com/shaboogen-dev/Mods/tree/main/selected-tracks-view)
  and All Lanes View patterns, under the included [MIT license](LICENSE).

## Validation

The build runs 49 assertions covering connections, identities, inverse pairs and analyzer speed recall. Package checks
verify six project-specific storage hooks, post-attachment pair initialization,
dialog content, generic container hit testing and pixel dimensions. The native contract workflow runs 57 assertions
against the actual prepared project schema, native unity-response kernel,
flexible graph sizing, track color fallback, inverse gain mapping, native Bell/Shelf/Notch types,
FFT sizes and analyzer decay rates.
See the [release guide](../docs/releasing.md#multi-bus-eq) for commands.

In Bitwig 6.1.7, changing the shared resolution to Large and dragging the speed
dial updated two connected EQs. A single Undo restored the previous speed and
Redo reapplied the change. At 0.08 dB/s the 125 Hz peak remained visible after
the test tone moved to 650 Hz and fell quickly when switched to Very fast.
Both connected EQs recalled Large and 0.08 dB/s after saving and restarting Bitwig.

In the dev.15 Windows 6.1.7 host check, a 125 Hz track and a 4 kHz track
showed simultaneous shaded inputs and outlined outputs. Recoloring the low
track to purple updated its sidebar stripe, editor header and live spectrum.
Both spectra stayed visible when switching to the high track.

Dev.5 Windows 6.1.7 host checks covered floating/docked graph resizing, two
colored live spectra, independent spectrum selection with saved recall, band
dragging and a background 125-to-250 Hz test-tone change.
Dev.7 live Windows 6.1.7 checks verified the black graph, readable status text,
window growth from 1330×805 to 2560×1410, colored spectra and independent spectrum
hiding without parameter changes. Existing EQ selection toggled tabs without
changing device chains, including two EQs on the same track.

Inverse checks covered all 28 paired parameters, native bell/low-shelf/high-shelf
types, band activation, Q, global amount/shift and opposite band/output gains.
Native graph drags in both directions, linking and unlinking were checked with
Undo/Redo. Edits also worked with the editor closed. A saved pair restored after
a full Bitwig restart and responded to parameter changes before the editor was
opened, including Undo/Redo. Tests used a separate scratch project with Master
muted; no music project was changed.

These checks found and fixed native parameter-path resolution, Undo replay
feedback and pair binding before the project was attached to its object manager.

Before publishing, verify every native filter type, band enable/bypass, numeric
and Shift-drag edits, automation and audio neutrality. Pair creation between
two devices on the same track and missing-device recovery still need host checks. Check two
projects at once and repeated editor open/close for lifecycle cleanup.
