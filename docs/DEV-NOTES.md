# Development notes

Status: verified findings from mod development. See
[Recipe Lab validation](recipe-lab-validation.md) for complete host checks.

## Agent Bridge field remapping on Bitwig 6.1.10 � 2026-12-15

- Agent Bridge dev.71 failed in `PendingUndo.<clinit>` with `NoSuchFieldException: dhd.iMb` during clip and Grid edits. The installed Patchbay copy stayed on dev.71 because the earlier dev.72 test used a separate loader directory.
- The [published dev.72 ZIP](https://github.com/polarity/bitwig-mods/releases/tag/agent-bridge-v0.1.0-dev.72) writes the flag directly. In the prepared helper, `javap -p -c` shows `dhb.iMb:Z` on 6.1.7 and `dhd.pHP:Z` on 6.1.10.
- The remaining string lookup was in [NativePresetFiles.WriteTask](../agent-bridge/src/com/bitwig/mods/agentbridge/NativePresetFiles.java). Offline preparation accepted dev.72 even though the writer still looked for `Bqk` on `FBs`. In dev.73 the direct read registers `a3u.Bqk` in `uses.tsv` and resolves to `FBs.KvU` on 6.1.10. Check the prepared class for a public Exception field and exercise the writer in the host.
- [Live checks](../agent-bridge/README.md#undo-and-preset-compatibility) used separate fresh projects with only Agent Bridge enabled on Windows 6.1.10. The published dev.72 passed the clip and Grid portion. Dev.73 also saved and read back a Poly Grid preset. No live 6.1.7 run or forced native writer failure was performed.

## Dettato disappears from the audio clip menu — 2026-12-14

- On Windows Bitwig 6.1.10 with Patchbay 0.36.0-dev.17, Dettato dev.3 failed in the menu visibility predicate. BitwigStudio.log reported `NoSuchFieldException: dhd.iMb` during `ClipConversion` initialization.
- Patchbay remapped the 6.1.7 class but could not translate a field name passed as a string to `findVarHandle`. In [ClipConversion.java](../dettato-audio-to-midi/src/com/bitwig/mods/dettato/ClipConversion.java), dev.4 writes `pending.iMb` directly after rollback so Patchbay can translate the reference and grant access.
- Offline import and preparation passed on Windows 6.1.7 and 6.1.10 using the 6.1.10 runtime and icons. On 6.1.10, check the prepared helper with `javap -p -c` for `putfield dhd.pHP:Z` and the replacement class for `public boolean pHP`. Both checks and class initialization passed. Menu visibility and rollback still need a live test.
- [Agent Bridge dev.72](../agent-bridge/src/com/bitwig/mods/agentbridge/PendingUndo.java) and [Recipe Lab dev.25](../recipe-lab/src/com/bitwig/mods/recipelab/PendingUndo.java) had the same reflective lookup in their predecessors. Both now use the direct field write. Each passed 6.1.7 preparation and Recipe Lab passed its packaged tests. On 6.1.10, all three ZIPs prepared together with five dependencies. Both PendingUndo classes and ClipConversion initialized successfully and emitted the same mapped field write. For the subsequent Agent Bridge host checks, see [Undo and preset compatibility](../agent-bridge/README.md#undo-and-preset-compatibility). Recipe Lab rollback still needs a host check.

## Native module parameter list loses stream types — 2026-12-03

- Context: Random FX Cuts, Windows Bitwig 6.1.7 SDK / JDK 25, `NativeFx.atom`.
- Symptom: javac reported `aH_()` unavailable on Object and Object not convertible to xdh.
- Cause: the SDK returns a raw list; chaining raw stream operations did not establish the inferred xdh type.
- Fix: use an explicit typed ArrayList and instanceof pattern in a loop.
- Validation: the next mod-kit build compiled and passed all 241 packaged checks plus ten negative mutations, import/checksums and isolated preparation.
- Path: `recipe-lab/src/com/bitwig/mods/recipelab/NativeFx.java`.

## Factory FX defaults exceed the seeded recipe bounds — 2026-12-03

- Context: inspecting native device instances before defining Random FX Cuts parameter ranges.
- Finding: default Filter+ has 60% resonance and +8 dB Heat drive; Flanger feedback is about 82.2%.
- Fix: explicitly set Filter+ resonance to 18%, disable cutoff modulation and set Heat drive to 0 dB; constrain scheduled Flanger feedback to 5–45%. The owned Chain provides -6 dB wet gain/headroom inside the selection.
- Validation: Agent Bridge readback of real nested factory devices; pure seeded-plan checks verify finite bounded settings, whole-pool coverage and deterministic schedules. Host signal validation is recorded separately as it progresses.
- Paths: `NativeFx.java`, `RandomFxPlan.java`, `RandomFxPlanTest.java` under `recipe-lab/`.

## Serial Chain uses a named native slot — 2026-12-03

- Context: first Random FX Cuts Live host run on an audio Time-tool range.
- Symptom: `Unexpected serial FX container layout` before automation creation.
- Cause: checking only `sgH.gru()` misses the Chain's named `utt.iUU()` slot bank.
- Fix: resolve both primary and named slots, deduplicate native chain identities and require exactly one chain, following Agent Bridge's DeviceChains traversal.
- Validation: the failed insertion transaction restored the original root Tool and zero automation lanes; both Undo and Redo remained empty. Successful rebuilt host validation is recorded in the validation log.
- Path: `recipe-lab/src/com/bitwig/mods/recipelab/NativeFx.java`.

## Schedule report used the shorter recipe scroll limit — 2026-12-03

- Context: Random FX Cuts includes a generated schedule before the recipe in its JSON view.
- Symptom: source inspection found that scrolling still counted only recipe lines; long schedules could not be fully reached.
- Cause: drawing and scrolling constructed different view content; a shared last report could also outlive recipe selection or a failed new run.
- Fix: share `viewedContent()` for drawing/scrolling, clear reports on reload and before a new FX run, capture the recipe family for asynchronous status formatting.
- Validation: code inspection and successful compilation; native scrolling verification is recorded separately in the host log.
- Paths: `LabPanel.java`, `RecipeExecutor.java`, `RunStatus.java`; two packaged cancellation-status regressions cover FX wording and cleanup failure precedence.

## Random FX validation follow-up — 2026-12-03

- Named-slot correction passes real Live, In Place and New Track runs. A new packaged contract rejects both the actual earlier broken helper and a removed-traversal mutation; the full suite now has 244 checks and eleven rejected mutations.
- Both injected partial-placement failures restore original clip/event, Tool/sidechain and routing snapshots, retain the exact precommit Undo/Redo tokens, then resolve the reconstructed Chain and remove all 22 owned lanes during recovery.
- Independent WAV inspection confirms finite stereo float32 output for both print modes. See `docs/recipe-lab-validation.md` for measured levels, evidence paths and remaining host cases.

## Long JSON wheel interaction remains unconfirmed — 2026-12-03

- Context: final normal dev.21 Schedule / JSON view after Hybrid In Place.
- Observation: automation-injected vertical wheel gestures in both directions, with and without explicit panel focus, did not visibly move the view. Horizontal input also did not move it; dismissing the host update notification exposed the Back button but did not change this observation.
- Cause: unknown. The shared content-length calculation is corrected and compiles; this observation does not establish whether native event delivery or the panel handler is responsible.
- Status: open host UI issue. Do not claim wheel scrolling through long reports passed. The complete JSON remains available in the retained `renders/*.schedule.json` file; recipe execution, WAV placement and recovery checks passed independently.
- Next check: inspect delivered dLn wheel events on the native panel before changing scroll math; compare the working JournalPanel event path.
- Path: `recipe-lab/src/com/bitwig/mods/recipelab/LabPanel.java`.

## Preset chooser window and child output — 2026-12-03

- Context: first Apply Preset host build on Windows Bitwig 6.1.7.
- Symptom: the chooser never appeared. The host-launched javaw child had two threads and no window; a standalone java probe reached `JFileChooser.showOpenDialog` but exposed no named top-level window.
- Cause: the first child startup hang is not established. The modal chooser used an invisible Swing owner; waiting for process exit before draining output also allowed a pipe deadlock.
- Fix: embed the chooser in a named modeless JFrame, dispose/exit on approval or cancel, and drain bounded child output concurrently with the process wait.
- Validation: the rebuilt host child exposes the named window (71 threads); selecting `Nested Space.bwpreset` closes it and updates the panel filename. No project edits occur during file selection.
- Paths: `PresetDialogMain.java`, `PresetPicker.java` under `recipe-lab/src/com/bitwig/mods/recipelab/`.

## File presets have no live-device backlink — 2026-12-03

- Context: first Apply Preset Go with a valid native Chain containing Tool and Chorus.
- Symptom: preflight incorrectly rejected the audio FX preset. Complete project/routing/clip/device/history snapshots remained identical.
- Cause: `jTE.Bqk()` is a save-time live-device backlink; reading a file leaves it null. The serialized device tree is `jTE.SQL()` (`nNB` / native `JCt`).
- Fix: validate the serialized root and nested `nNB` models, audio-to-audio kinds and native UUID there; validate the real loaded `utt` tree separately after insertion.
- Validation: corrected package compiles/imports/prepares. A bytecode regression rejects the actual earlier helper and a backlink mutation. Native acceptance of the corrected build is recorded separately.
- Paths: `NativePreset.java`, `tools/recipe_lab_preset_contracts.py`.

## Audio-engine shutdown wait during preset preflight testing — 2026-12-03

- Observation: closing the unchanged disposable fixture after the failed preflight produced an engine EOF/disconnect, then `project_close` returned `bitwig_pending`. Bitwig remained on its native plug-in shutdown wait.
- Cause: unknown; no causal link to the preset failure is established.
- Recovery: used the native **Stop Waiting** control, waited for controller shutdown and verified every Bitwig Studio process exited before restarting through Patchbay. No fixture changes were saved.
- Evidence: `F:/Temp/recipe-lab-live-2026-12-03/preset-second-host.log`; this is an observed host issue, not a passed shutdown check.

## Preset host verification after serialized-root correction — 2026-12-03

- Native Chain/Tool/Chorus now passes Live, audio In Place/New Track and Hybrid note In Place. Owned containers/lanes disappear on successful print; originals and following notes remain. Three Live or four print Undo steps restore the original snapshot.
- The actual previous helper is rejected by the new serialized-root contract. Final offline suite: 259 checks and 12 rejected mutations; reference import/checksum/preparation passes.
- Separate QA: delayed preflight causes zero document edits even after the late worker; delayed insertion success leaves a disabled Chain and cannot print or add automation.
- Both injected partial-placement failures roll back original clips, routing, destination and mute edits with exact precommit history tokens. The owned Chain's current enabled value changes from on at render start to off after rollback; recovery removes its one owned lane and retains it disabled.
- Corrected normal and QA fixture closure succeeds without the earlier engine shutdown wait. This does not establish that wait's cause.
- Evidence: `preset-dev22-evidence.json`, `preset-dev22-qa-evidence.json` and corresponding host logs under `F:/Temp/recipe-lab-live-2026-12-03/`; detailed scope in `docs/recipe-lab-validation.md`.

## Explicit JSON paging bypasses unresolved wheel delivery — 2026-12-03

- Context: long recipe/report inspection after the dev.21 wheel issue.
- Fix: fixed Previous page, Next page and Back controls use the same content and scroll offset as drawing; navigation remains visible at every offset.
- Validation: final normal dev.22 reaches the last closing brace of the 234-line Rhythm JSON, disables Next at the end, moves backward and returns to the library. No recipe executes during navigation.
- Remaining issue: injected wheel-up still has no visible effect and does not produce the handler's first-event diagnostic. Delivery to this panel is not established; do not claim wheel scrolling passed.
- Path: `recipe-lab/src/com/bitwig/mods/recipelab/LabPanel.java`.

## Preset copy failures could leave partial files — 2026-12-03

- Context: dev.23 offline fault tests for inputs changing after the size check and output write/close failure.
- Cause: the previous implementation created its destination before the bounded read and had no failure cleanup.
- Fix: validate the read first, retain CREATE_NEW collision protection, remove only a destination successfully opened by this copy, and attach cleanup errors to the primary error.
- Validation: 23 file/policy assertions cover exactly 16 MiB, oversized/empty/growing/shrinking/read-failing inputs, partial writes, close failure, and an existing destination that must remain unchanged. Deterministic streams model after-stat races. An executed cleanup-removal mutation fails specifically at `Partial write cleaned up`.
- Paths: `PresetFiles.java`, `PresetPolicy.java`, `PresetIoTest.java`, `tools/test_recipe_lab.py`.

## Chooser initial paths crossed a Windows codepage boundary — 2026-12-03

- Symptom: the new real-child-JVM test returned a damaged `Hall mit Größe 日本語.bwpreset` path; Windows path validation rejected replacement question marks. This occurred before the encoding fix; the host was not involved.
- Cause: this Windows runtime uses Cp1252 for native/JNU encoding. The previous initial-path command argument was plain Unicode, whereas only the response was encoded.
- Fix: Base64/UTF-8 for the initial path too, decoded inside the standalone chooser. Extract the bounded process lifecycle into `PresetProcess` for host-free tests.
- Additional audit finding: a child producing more than the read limit could fill its pipe while the parent waited for exit. The reader now kills over-limit children immediately rather than waiting for the interaction timeout.
- Validation: 26 IPC assertions with real child JVMs, run against both the build JDK and Bitwig's bundled runtime. Includes Unicode/space paths, Cancel, crash, malformed/duplicate response, flood, timeout, interruption, process exit, invalid UTF-8/Base64, wrong extension and missing executable. No desktop dialog is opened by these tests.
- Paths: `PresetProcess.java`, `PresetPicker.java`, `PresetDialogMain.java`, `PresetProcessTest.java`.

## Text paging could skip rows or retain an invalid offset — 2026-12-03

- Cause: the old page step had a 120-unit minimum even for a shorter viewport; drawing did not clamp an existing offset after content shrink or window growth.
- Fix: share `TextPages` metrics with native drawing/navigation, clamp offsets on draw and advance by the effective viewport without skipping rows.
- Validation: 1,781 assertions across empty/short/234-line texts, short/large viewports, fractional scaling, content shrink, window growth, last-page termination and every line's reachability. Native wheel input remains unresolved; these are offset-policy tests, not new host UI acceptance.
- Paths: `TextPages.java`, `TextPagesTest.java`, `LabPanel.java`.

## Explicit UTF-8 is required for Python documentation maintenance — 2026-12-03

- Context: moving the new development-note entries to the end of this file with Python on Windows.
- Symptom: headings and the Unicode fixture name became mojibake in the subsequent readback.
- Cause: `Path.read_text()` used the native Cp1252 default, then the script wrote that decoded text as UTF-8.
- Fix: restored the affected file's original UTF-8 text and use `encoding="utf-8"` explicitly for both reads and writes.
- Validation: German/Japanese fixture text and headings read back correctly; the repository whitespace check passes. The executable mutation fixture's separate checked-exception compile correction is documented in the dev.23 validation section.
