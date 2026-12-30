# Piano Roll: Step Sequencer

Tester build. Enable Framework: Piano Roll and Framework: Notifications, which ship with Patchbay.

Open a MIDI clip in the Detail Editor and click **Show Steps** below Drum/Hybrid. Click a step to add or remove a note. Start on an empty step and drag across the grid to draw more notes in one undo step. Select **Velocity**, **Offset**, **Length**, **Repeat**, **Pitch**, or **Chance** in the footer and drag an occupied step vertically to adjust that value. Press Escape to cancel the gesture.

The header switches between **16** and **32** steps per page and cycles through **1/16**, **1/8** and **1/32** notes. New notes are at most a sixteenth long and fit within their step and clip. **Follow** turns pages during playback and waits for an active gesture to finish. Changing page with the header arrows switches Follow off. The grid and Follow settings are remembered.

Pitch and pad names sit next to the Detail Editor's mode buttons. Use the arrows below the names to browse pitches or pads. The playhead highlights the current column and outlines its set steps. The bright fill shows velocity. A thin line marks a held note in a later cell. A number marks several notes starting in the same cell. These cells are protected from clicks that would ambiguously delete a note or cut a held note.

Right-drag or Shift-left-drag across the grid to erase steps. A red outline previews each step to be removed. Release to erase them in one undo step, or press Escape to cancel. The eraser skips continuation cells and cells with multiple note starts.

Vertical marks show repeats. The Repeat tab edits the number of divisions of the note, with **Off** for one hit. Editing a note with a tempo-based repeat rate switches that note to count-based repeats. The Chance tab shows the probability as a percentage and fill height. Both tabs edit Bitwig's native note operators.

Offset moves the note start within its step while preserving note length. Length changes the duration. Both use quarter-step increments relative to the original value. Pitch transposes the note by semitones and moves it to the corresponding row. Each gesture is one undo step. Edits that would move into or extend an overlap on the same pitch and MIDI channel are refused.

## Lane Loops

The number and arrow next to each row name control the selected clip directly.
Drag the number right or up to add steps, or left or down to remove steps.
The number and dimmed steps preview the change. Release to rewrite the clip in
one Undo step. Click the arrow to reverse that row's playback.

The initial pattern spans the clip's current loop, or the playable clip for
an unlooped clip. Lane lengths count from the start of the pattern across
pages. Use the header arrows to edit later pages. Pick the grid resolution
before the first lane edit. Notes beyond a shortened lane's end reappear when
you lengthen it again.

**Full Cycle** plays until the active lanes align. Click to switch to
**16 Beats**, **32 Beats**, or **Pattern Length** to reset at a fixed boundary.
If the common cycle exceeds the render window, playback resets at the pattern
length. If expanding a clip to play the full cycle would overlap another
Arranger clip, the sequencer switches to **Pattern Length**.

Bitwig plays the generated MIDI notes immediately. Their onset offsets,
velocities, operators and note expressions travel with them. Use the Step
Sequencer to edit the pattern after setting a lane length or direction.

Thanks to [Lordress and RESS-SQ](https://github.com/lordress/bitwig-mods/tree/main/ress-sq) for the adjustable grid and playhead-follow ideas.

Download this mod’s ZIP from the [release page](https://github.com/polarity/bitwig-mods/releases). In Patchbay, choose **Mods → Add Mod…** and select the ZIP. Enable the mod and click **Load**.
