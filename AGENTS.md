# Polarity's Bitwig Mods

This repository develops Polarity's application mods for Bitwig Studio. Authors maintain their mods in their own repositories and distribute packages that [Patchbay Mod Loader](https://github.com/shaboogen-dev/Patchbay) can load.

| Task | Start here |
| --- | --- |
| Work on context-aware production recipes and their sidebar | [Recipe Lab](recipe-lab/README.md) for implementation and validation; [concept](docs/recipe-lab.md) for the full scope and FigCraft specification. |
| Develop or change a mod | [Patchbay SDK guide](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/README.md) for the mod kit and frameworks. Use [shaboogen-dev/Mods](https://github.com/shaboogen-dev/Mods) for working examples and package layout. |
| Place a hook, read Bitwig's code, or build Inspector widgets the frameworks lack | [Mod development notes](docs/mod-development.md): pitfalls and working patterns found in this repository. |
| Diagnose a Recipe Lab build or runtime failure | [Development notes](docs/DEV-NOTES.md) for verified causes and fixes; [host validation](docs/recipe-lab-validation.md) for measured coverage. |
| Design or troubleshoot a native mod window | [Window layout and host checks](docs/mod-development.md#design-and-test-a-resizable-mod-window) for control grouping, spacing, resize behavior and package regressions. |
| Work on an existing mod | [Scale Fold](scale-fold/README.md), [Step Sequencer](step-sequencer/README.md), [Note Intervals](note-intervals/README.md), [Chord Tools](chord-tools/README.md), [Repitch Transpose](repitch-transpose/README.md), [Shape Amounts](shape-amounts/README.md), [External Audio Editor](external-audio-editor/README.md), [Scalpel Stem Separation](scalpel-stems/README.md), [Dettato Audio to MIDI](dettato-audio-to-midi/README.md), [Remember Live Preview](popup-live-preview/README.md), [Lock States](lock-states/README.md), or [Multi Bus EQ](multi-bus-eq/README.md). Each mod directory contains its own `mod.json`, `build.json`, and `src/`. |
| Work on the local project CLI or MCP bridge | [Agent Bridge](agent-bridge/README.md). |
| Work on the sample map and browser interaction | [Sample Clusters](sample-clusters/README.md). |
| Work on the project tutorial recorder | [Production Logger](production-logger/README.md). |
| Build or verify release ZIPs | [Release guide](docs/releasing.md) and [local build script](tools/build_releases.py). |
| Publish mods for Patchbay Launcher or configure a fork | Follow the [shared packaging manifest](docs/patchbay-launcher.md#mods). |
| Install native devices or modulators | [Polarity's Bitwig Devices](https://github.com/polarity/bitwig-devices#install). Patchbay registers these through **Framework: Nitro Devices** (`custom-device-registrar`). |
| Develop a native Bitwig device | [Bitwig Device Blueprints agent guide](https://github.com/polarity/bitwig-devices-blueprint/blob/main/AGENTS.md) for a working example and the build workflow. |

For documentation changes, follow the shared documentation standard at `F:/GitHub/coding.defaults/documentation-standard.md` when available. This table is the documentation index.

For music production, reuse the running Agent Bridge and verify the requested
changes with a representative check. Use the current shell for tests. If a
test needs a separate visible launch shell, run it as a one-shot command
(`cmd /c`) and close any test shell you opened once the run finishes.

For live Bitwig tests, use Robert's normal installation and profile through
Patchbay. Verify that every running Bitwig Studio instance has exited cleanly
before restarting it. Keep a single Bitwig instance and launch it through
Patchbay instead of opening a separate terminal or QA profile. Preserve any
unsaved work when closing the running instance.

Maintain the shared launcher manifest in this repository and copy it verbatim
to `docs/patchbay-launcher.md` in [bitwig-devices](https://github.com/polarity/bitwig-devices)
when updating it.
