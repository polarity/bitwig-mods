# Arranger: Dettato Audio to MIDI

Tester build for Bitwig Studio 6.1.7 on Windows x64, Linux x64 and macOS 12+
(Apple silicon and Intel). Linux requires glibc 2.28 or newer for PyTorch. Requires Patchbay
0.36.0-dev.17, **Framework: Actions and Menus** 0.9.0-dev.4 or newer and
**Helper: Audio Analysis** 0.1.0-dev.4 or newer.

## Use

1. Install and enable the mod and its dependencies in Patchbay.
2. Right-click one Arranger audio clip and choose **Audio to MIDI with Dettato**.
3. Confirm the first-run setup. Patchbay downloads portable Python, CPU PyTorch,
   Dettato 2.0.1 and its model weights into the mod's per-user data folder.
4. Each detected instrument and drum part appears on its own instrument track
   below the source. Add an instrument to hear the notes. One Undo removes the
   new tracks.

Bitwig renders the selected Arranger range at 48 kHz before track effects.
Trims, clip loops and stretch are reflected in the render. The note clips have
the same Arranger start and duration as the source. Timing follows the project
tempo without quantizing. Transcription runs locally and offline after setup.
The notification centre shows the job and can cancel Python processing.

Dettato estimates instrument labels and note timing. Dense or synth-heavy
material can produce mistakes. CPU runtime depends on the length of the clip.
See the [Dettato project](https://github.com/kobimusic/dettato) for model details.
