# Polarity's Bitwig Mods

## Getting started

- **Use the launcher.** On Windows and macOS, install Patchbay in the
  unofficial Patchbay Launcher, then open **Mods** or **Devices** to pick
  what to add. The launcher handles updates for Patchbay, mods, and devices.
  [Download Patchbay Launcher](https://github.com/arius77R/patchbay-launcher/releases)
- **Install manually.** Patchbay Mod Loader patches Bitwig at startup and
  includes the frameworks that mods and devices use. Pick a release that
  supports your Bitwig version and follow `INSTALL.md` in the ZIP.
  [Download Patchbay](https://github.com/shaboogen-dev/Patchbay/releases)

  - Get mod ZIPs from [Patchbay Mods](https://github.com/shaboogen-dev/Mods/releases).
  - Get Polarity's mod ZIPs from [Bitwig Mods](https://github.com/polarity/bitwig-mods/releases).
  - Get Polarity's devices and modulators from [Bitwig Devices](https://github.com/polarity/bitwig-devices#install).

## What's in this repo

My mods add tools and shortcuts to Bitwig Studio's piano roll, inspector, and
pop-up browser.

| Mod | What it adds |
| --- | --- |
| [Piano Roll: Scale Fold](scale-fold/README.md) | A compact note grid that shows every pitch in the current scale. |
| [Piano Roll: Step Sequencer](step-sequencer/README.md) | A 16- or 32-step grid for drawing steps and editing note parameters, with optional playhead follow. |
| [Piano Roll: Note Intervals](note-intervals/README.md) | Assign shortcuts to transpose or duplicate selected notes at intervals. |
| [Piano Roll: Chord Tools](chord-tools/README.md) | Assign shortcuts for chord inversions, voicings, and chord quality. |
| [Inspector: Repitch Transpose](repitch-transpose/README.md) | Semitone controls for a single Repitch audio event in the Inspector. |
| [Inspector: Shape Amounts](shape-amounts/README.md) | Edit one modulation source's existing amounts with a signed curve. [Release 0.1.0](https://github.com/polarity/bitwig-mods/releases/tag/shape-amounts-v0.1.0). |
| [Inspector: External Audio Editor](external-audio-editor/README.md) | Open an audio clip or event's original sample in a configurable external editor. |
| [Audio Clip: Scalpel Stem Separation](scalpel-stems/README.md) | Split songs and drum loops into audio tracks from the arranger menu. [Prerelease 0.1.0-dev.6](https://github.com/polarity/bitwig-mods/releases/tag/scalpel-stems-v0.1.0-dev.6). |
| [Arranger: Dettato Audio to MIDI](dettato-audio-to-midi/README.md) | Transcribe an Arranger audio clip into editable instrument and drum note tracks. [Prerelease 0.1.0-dev.4](https://github.com/polarity/bitwig-mods/releases/tag/dettato-audio-to-midi-v0.1.0-dev.4). |
| [Browser: Remember Live Preview](popup-live-preview/README.md) | A saved Live Preview choice or a fixed starting state for the Pop-up Browser. |
| [Browser: Sample Clusters](sample-clusters/README.md) | Browse samples by sound on a map or sortable list, find similar sounds, and generate starter packs. [Windows x64 and Apple Silicon prerelease 0.1.0-dev.48](https://github.com/polarity/bitwig-mods/releases/tag/sample-clusters-v0.1.0-dev.48). |
| [Devices: Lock States](lock-states/README.md) | Project-saved native-device states with note assignments, note labels, flexible chain recall and shared parent ownership. [Release 0.1.0](https://github.com/polarity/bitwig-mods/releases/tag/lock-states-v0.1.0). |
| [Project: Agent Bridge](agent-bridge/README.md) | Local CLI and MCP tools for reading and editing the active project. [Prerelease 0.1.0-dev.74](https://github.com/polarity/bitwig-mods/releases/tag/agent-bridge-v0.1.0-dev.74). |
| [Project: Recipe Lab](recipe-lab/README.md) | Apply production recipes to an Arranger selection from a native side panel. [Prerelease 0.1.0-dev.26](https://github.com/polarity/bitwig-mods/releases/tag/recipe-lab-v0.1.0-dev.26). |
| [Production Logger](production-logger/README.md) | Live project journal with timestamped track, clip, note, device, transport loop and Grid edits stored alongside the project. [Prerelease 0.1.0-dev.21](https://github.com/polarity/bitwig-mods/releases/tag/production-logger-v0.1.0-dev.21). |
| [Mixer: Multi Bus EQ](multi-bus-eq/README.md) | Edit native EQ-5 devices in one window, compare colored spectra and link inverse curves. [Prerelease 0.1.0-dev.14](https://github.com/polarity/bitwig-mods/releases/tag/multi-bus-eq-v0.1.0-dev.14). |

## Install

For manual setup, grab the individual mod ZIPs from [Releases](https://github.com/polarity/bitwig-mods/releases). In Patchbay, use **Mods → Add Mod…**, pick the ZIPs, enable the mods, and click **Load**. Step Sequencer also needs **Framework: Piano Roll**.

The piano roll tester builds passed import and offline preparation with [Patchbay 0.36.0-dev.14](https://github.com/shaboogen-dev/Patchbay/releases/tag/0.36.0-dev.14) and Bitwig Studio 6.1.3 on Windows x64. Repitch Transpose targets Bitwig Studio 6.1.7 on Windows x64 and needs **Framework: Inspector**. See the [release guide](docs/releasing.md) for build and upgrade details.

## Publishing and forks

Follow the [shared Patchbay Launcher manifest](docs/patchbay-launcher.md#mods)
for ZIP names, release assets, and adding a fork as a source.

## Devices

My native devices and modulators live in [bitwig-devices](https://github.com/polarity/bitwig-devices). Patchbay loads them through **Framework: Nitro Devices** (`custom-device-registrar`). To make your own, start with [Bitwig Device Blueprints](https://github.com/polarity/bitwig-devices-blueprint).

The mods were originally contributed to [shaboogen-dev/Mods](https://github.com/shaboogen-dev/Mods/commit/8a773ee3537fe9a873584f8c27f054bac21ca4f0). See [LICENSE](LICENSE).
