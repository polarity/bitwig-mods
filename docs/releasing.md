# Build and verify release ZIPs

## Release workflow

1. [Build the mod ZIP locally](#local-build) and give the ZIP to Robert. The builder verifies Patchbay import and offline preparation for the reference build.
2. Robert installs the ZIP through Patchbay and tests the mod in Bitwig. If a fix is needed, rebuild and send the updated ZIP for another test.
3. After Robert confirms the build in Bitwig, check the
   [shared Patchbay Launcher manifest](patchbay-launcher.md#mods) and publish that
   ZIP as an asset on the GitHub release.
4. Draft a short English Discord announcement that explains what the mod does and links to the GitHub release.

## Local build

Build the tester ZIPs on Windows x64 with Python 3, JDK 25.0.4.1, and the extracted [Patchbay 0.36.0-dev.14 Windows bundle](https://github.com/shaboogen-dev/Patchbay/releases/tag/0.36.0-dev.14). Check out the [matching Patchbay source tag](https://github.com/shaboogen-dev/Patchbay/tree/0.36.0-dev.14) for the SDK builder.

From the repository root, run the command with your own paths. The default builds Scale Fold and Step Sequencer. Point `--bitwig-bin` at stock Bitwig Studio 6.1.3 for these two mods.

~~~powershell
python tools/build_releases.py --patchbay-source C:/work/Patchbay --patchbay-release C:/work/BML-0.36.0-dev.14-windows --bitwig-bin "C:/Program Files/Bitwig Studio/bin" --jdk-bin C:/work/jdk-25.0.4.1/bin
~~~

To build Repitch Transpose, pass `--mod repitch-transpose` and point `--bitwig-bin` at stock Bitwig Studio 6.1.7. The bundle must contain Inspector Framework 0.3.0-dev.2.

To build Shape Amounts, pass `--mod shape-amounts` and use stock Bitwig Studio 6.1.7 on Windows with Patchbay 0.36.0-dev.17. See [offline and host checks](../shape-amounts/README.md#validation).

To build Remember Live Preview, pass `--mod popup-live-preview` and use stock Bitwig Studio 6.1.4 with Patchbay 0.36.0-dev.16 and Settings Framework 1.0.0. Keep its 6.1.4 reference build so the supplied maps can translate it to Windows and macOS 6.1.7. Verify both runtime builds when changing Bitwig references.

To build External Audio Editor, pass `--mod external-audio-editor` and use stock
Bitwig Studio 6.1.4 with Patchbay 0.36.0-dev.16. Keep its 6.1.4 reference build
so the supplied maps can translate it to Windows and macOS 6.1.7. Verify package
availability and offline preparation on both targets after changing Bitwig
references. Its build file pins Inspector, Settings and Notifications.
Run the standalone command/source tests with JDK 21+
by compiling `EditorCommand.java`, `SourceFiles.java` and `test/EditorCommandTest.java`
from the mod directory into a temporary class directory, then run
`com.bitwig.mods.externalaudio.EditorCommandTest`. On Windows, compile
`test/EditorProbe.cs` as an executable with the .NET C# compiler and pass its full
path to the test to also verify a real process receives an unchanged sample path.

For External Audio Editor dialog changes, also compile `DialogProcess.java` and
`test/DialogProcessTest.java` into a temporary class directory. Extract the built
`helper.jar` from the ZIP. Run `com.bitwig.mods.externalaudio.DialogProcessTest`
with Bitwig's bundled Java, `-Djava.awt.headless=true`, and arguments `<helper.jar>
<existing-editor-executable>`. Click **Save** in the child dialog and expect
`DIALOG_PROCESS_TEST_OK save parent=headless`. Repeat with `cancel` as the third
argument and close the dialog. It must report `cancel parent=headless`. Bitwig's
headless process must never create an AWT/Swing window itself.

To build Note Intervals or Chord Tools, pass `--mod note-intervals` or `--mod chord-tools`, respectively. Use stock Bitwig Studio 6.1.4 and the [Patchbay 0.36.0-dev.16 Windows bundle](https://github.com/shaboogen-dev/Patchbay/releases/tag/0.36.0-dev.16). Keep the 6.1.4 reference build so the supplied maps can translate both mods to Windows and macOS 6.1.7. Verify package availability, helper references, and offline preparation for both targets after changing Bitwig references. Preserve action IDs when porting so assigned shortcuts carry over. Each mod declares its framework versions in its build file. [Note Intervals](../note-intervals/build.json) · [Chord Tools](../chord-tools/build.json)

After building, the builder imports the new ZIPs with the bundle's released loader into an isolated folder, verifies their checksums and availability, and runs Patchbay's offline preparation together with the frameworks each `build.json` pins. A failure prints the preparation log without the passed verifications, reports `PREFLIGHT_FAILED` and stops before any ZIP reaches its final path. Preparation needs Bitwig's `jre` folder next to `bin`; for a bare folder of reference JARs, pass `--verification-runtime <Bitwig jre folder>`. Only the reference build named in `built_against` is prepared. To check a finished ZIP against another Bitwig version or platform, run [check_package.py](../tools/check_package.py) with `--package` (repeatable), `--patchbay-release`, `--jdk-bin`, `--bitwig-bin`, the matching `--map-directory` and a fresh `--out`.

The builder creates one versioned tester ZIP per mod directly in `dist/`. It
copies the verified bytes into a file created in the output directory so the ZIP
inherits that directory's Windows permissions. Use `--out` for isolated
verification builds. Before handing off a tester ZIP, open the exact file in
`dist/` under the desktop Windows account and verify its contents. Use
**Mods → Add Mod…** in Patchbay to import the ZIP.

For Agent Bridge, pass `--mod agent-bridge` and use stock Windows Bitwig
6.1.7 with Patchbay 0.36.0-dev.17. The ZIP includes its Python CLI and stdio
MCP server under `client/`. See the [Agent Bridge setup](../agent-bridge/README.md#install-and-connect)
and [live smoke tests](../agent-bridge/README.md#validation).
For pad chains and Sampler settings, use the [Drum Machine and Sampler smoke test](../agent-bridge/README.md#drum-machine-and-sampler-smoke-test).

For Production Logger, pass `--mod production-logger` and use stock Windows Bitwig
6.1.7 with Patchbay 0.36.0-dev.17. Run the package check against the matching
macOS and Linux Bitwig 6.1.7 JARs, resources and map packs before release.
The target fixtures must include `resources/icons/panel_items/TunerHistory.svg`
from each platform's installer. Dev.21 passed import, checksum and offline
preparation on all three Bitwig 6.1.7 builds. See the
[recorder setup and output](../production-logger/README.md) for the live workflow.

### Recipe Lab

Recipe Lab's initial Windows 6.1.7 development package builds with `--mod recipe-lab`
and Patchbay 0.36.0-dev.17. Its build runs the packaged JSON/range-planning and WAV validation tests
and isolated loader preparation. This does not establish sidebar or Sweep host
acceptance; see [Recipe Lab validation](../recipe-lab/README.md#recipes-and-build-checks).

### Multi Bus EQ

Build with `--mod multi-bus-eq`, the Windows Bitwig 6.1.4 SDK reference and
Patchbay 0.36.0-dev.17 (Actions and Menus 0.9.0-dev.4). The build runs the
connection identity/recall tests and imports/prepares the package offline.
To run the packaged UI checks on an existing ZIP, use
`python tools/test_multi_bus_eq.py --package <zip> --jdk-bin <jdk-bin> --bitwig-bin <6.1.4-bin>`.
The bounded-sidebar check rejects dev.10, the graph preferred-size check rejects
dev.12, and the published dev.14 passes both. See the
[window layout and host checks](mod-development.md#design-and-test-a-resizable-mod-window)
for the corresponding visual and interaction tests.
Run `tools/check_multi_bus_eq.py` with the package, SDK reference, matching
map directory and a fresh `--out` plus `--native-contracts` to check actual
project-schema registration and the native neutral response kernel.
Use `--companion-package <lock-states.zip>` for the shared-storage regression,
or `--selection-from <Patchbay session.json>` to include the exact enabled
installed mod set. The latter copies those package folders into the isolated
check and substitutes the new Multi Bus EQ ZIP; it does not alter the install.
Use `tools/check_package.py` separately against the target Windows 6.1.7
JAR whose checksum matches its map pack. Both checks are offline; native
panel interaction, project reopening, Undo/Redo and audio acceptance require the mod's
[host checklist](../multi-bus-eq/README.md#validation).

### Dettato Audio to MIDI

Use `--mod dettato-audio-to-midi` with Windows Bitwig 6.1.7, Patchbay
0.36.0-dev.17 and `--dependency-package <audio-analysis-runtime-0.1.0-dev.4.zip>`.
The required helper is available from the
[Patchbay Mods tester release](https://github.com/shaboogen-dev/Mods/releases/tag/tester-2026-11-14).
The build checks installation, checksums and offline preparation. See the
[Arranger test](../dettato-audio-to-midi/test/arranger_timing.py) for the live
trim and stretch fixture.

Dev.2 passed the live test on Windows Bitwig 6.1.7 at 120 BPM. In both cases
the generated note clip matched the source clip's Arranger start and length.
The left-trimmed clip returned only MIDI note 64, at beat 7.0396 (expected 7).
The clip with a 2× stretch returned MIDI note 60 at beat 13.9426 (expected 14).
The test used a preinstalled CPU environment with Dettato 2.0.1.
One Undo removed the stretch conversion and Redo restored it.

Dev.3 uses Bitwig's mapped native velocity setter and picks PyTorch for the
host platform. The same ZIP passed import, checksum and offline preparation
with Patchbay 0.36.0-dev.17 and the original Bitwig 6.1.7 JARs for Windows,
macOS and Linux. The Python 3.12 binary dependencies resolved for Linux x64 and
macOS on Apple silicon and Intel. Live conversion on macOS and Linux remains
to be verified.

### Scalpel Stem Separation

Use `--mod scalpel-stems` with stock Windows Bitwig 6.1.4, JDK 25.0.4.1 and
[Patchbay 0.36.0-dev.16](https://github.com/shaboogen-dev/Patchbay/releases/tag/0.36.0-dev.16)
for its Actions and Menus 0.8.0-dev.1 build dependency.
Pass `--dependency-package <audio-analysis-runtime-0.1.0-dev.4.zip>` with the
[released helper ZIP](https://github.com/shaboogen-dev/Mods/releases/tag/tester-2026-11-14).
Use the same option with `check_package.py` when checking other Bitwig builds.
Install the helper first for a manual tester install.

Dev.4 lowers the Actions and Menus requirement to 0.8.0-dev.1. Patchbay
0.36.0-dev.16 rejected dev.3 with that framework. The same isolated
installation accepted dev.4 as an update and returned `PREPARE_OK` on
Windows 6.1.7. Dev.4 also passed the Windows 6.1.4 reference preflight.

Dev.5 adds optional GPU acceleration with the same framework requirement.
The Windows 6.1.4 reference preflight and a live Windows 6.1.7 session used
Patchbay 0.36.0-dev.16. The 2.75 GB CUDA PyTorch wheel was installed into a
temporary test runtime. Bitwig verified it on an RTX 5080 and imported the ten
combined stems with both models running on CUDA. A missing CUDA DLL in that
runtime exercised a fresh CPU worker and the seven-track drum import. The
installed Windows CUDA files occupied 4.42 GB. Native CUDA on Linux and MPS on
macOS still need live validation.

Dev.6 adds CUDA folder selection. With the installed Patchbay 0.36.0-dev.16 and
Bitwig 6.1.7 on Windows, the live setup downloaded and unpacked PyTorch in a
folder with spaces on F: and saved the package path. Both models used that
installation for the combined import. With the selected installation
temporarily unavailable, Bitwig imported seven drum tracks using the existing
CPU runtime. The Windows Bitwig 6.1.4 reference preflight also passed.

The dev.2 ZIP passed import, checksums, availability and `PREPARE_OK` against
Windows 6.1.4 and against the official Windows, macOS and Linux 6.1.7 JARs and
Patchbay maps. The macOS and Linux checks ran with a Windows verification JRE
and the matching stock icon resources.

For the worker smoke test, use the provisioned environment's Python and
set `PYTHONPATH` to the Helper: Audio Analysis package's `engine` directory.
Run `scalpel-stems/test/smoke_worker.py --engine <packaged scalpel_stems.py> --runtime <v1 directory>`.
The fixture runs all three actions' worker modes with the actual models,
checks stem order, frame counts and drum reconstruction, and checks reuse of
the song cache and a renamed copy of the drum input. For CUDA, prepend the
installed CUDA package directory to `PYTHONPATH` and add
`--accelerator cuda --song-device cuda --drum-device cuda`. For Apple Silicon,
use `--accelerator mps --song-device mps` and `PYTORCH_ENABLE_MPS_FALLBACK=1`.
Leaving the expected devices at their CPU defaults checks the no-GPU path.

Windows live testing with portable Patchbay 0.36.0-dev.17 and Bitwig 6.1.7
covered all three arranger imports at 2.1.1.00, one-step Undo, cancellation
during MDX23C inference and retry after cancellation.

The dev.2 clean setup test on 2026-11-20 started with an empty portable mod
runtime. Bitwig downloaded Python, the CPU packages and both models. All
model file SHA-256 digests matched the bundle manifest. Setup completed in
237 seconds and the combined action added ten tracks. **Collect and Save**
with **Collect files outside the project folder** copied all ten generated
WAVs into the project's `samples/` folder with matching SHA-256 digests.
The project reopened in stock Bitwig after a process restart with the mod
cache temporarily moved aside. The project panel listed all stem WAVs, and
its Missing and External filters were empty. Native macOS and Linux live
tests remain release checks.

### Lock States prototype

The first published version is 0.1.0, retaining dev.16's implementation after
Robert's acceptance. The heading remains stable for existing links. Current
release scope and the platform validation matrix live in
[Lock States](../lock-states/README.md#compatibility-and-validation).

Use `--mod lock-states` with stock Windows Bitwig 6.1.4, JDK 25.0.4.1 and Patchbay
0.36.0-dev.16. Its build pins Inspector, Actions and Menus, Notifications and Piano Roll.
The release builder automatically runs a mandatory preflight on the newly built
ZIP's actual helper JAR: 258 core assertions and 51
headless canaries using the real Windows 6.1.4 native range/controller classes.
These cover native Boolean switches, descending/sparse choices including Octave's
`0, -1, -2`, full 32-bit integer ranges and exact discrete readback. The SDK compile JAR is reused
to compile the typed native tests; the mod kit translates their references.
It also imports and transforms that ZIP with the released loader and runs 180
native document/sequence assertions: per-instance storage, observers, native Undo/
Redo deltas, binary serialization, cloning and restoration in a second process;
note binding metadata, native conditional-note fields, HOLD encoding, descending
indexed/full-width integer points and baseline sentinel/manual-edit detection.
Dev.5 additionally tests flexible matching, per-state layouts, same-type device
replacement, child/owner copies, parent ownership, serialized identities and
identity rollback. Legacy positional snapshots must migrate against their
unchanged original tree before chain edits; the tests verify refusal to guess.
Dev.6 tests individual note assignment codecs, chord conflict refusal, event
ordering, baseline behavior, compatible surviving parameters and playback flags.
Native document canaries compile against a signatures-only copy of the prepared
helper with SDK aliases restored; execution uses the actual prepared helper.
Dev.7 exercises the actual native note-condition guard with ordinary default notes,
all occurrence modes, recurrence periods 2..8 and Chance. Enabled switches with
neutral values and disabled operators with retained values must accept assignment;
effective conditional operators must refuse with an operator-specific message.
Dev.8 adds native Boolean points to the automation encoder; both initial switch
defaults test Off/On events, held values and serialized/cloned baseline sentinels.
The added canary fails against the actual dev.7 helper with Unsupported native
automation range, reproducing the assignment failure before any project edits.
Dev.9 tests the production lane/arrangement-clip insertion path on a native track,
including source-note metadata, clip timing, reuse, serialization and cleanup.
It reproduces the old deferred-placeholder error, then verifies persistent lanes
created without automatic editor selection. The bare
track fixture supplies one editor-mode flag through a strict test proxy. Complete
UI/Undo/audio operation and launcher insertion remain live acceptance checks.
Dev.10 additionally invokes Bitwig's actual end-event arrangement repair via
test-only reflection; the method name comes from the typed reference's modkit
access metadata. It verifies the resulting HOLD boundary points, sequential note
assignment/lane reuse, two-state native envelopes, track roundtrip, manual-point
protection and managed-lane recognition. Since dev.13 the lanes are no longer hidden.
The document probe registers the real core schemas in isolation; it needs no
Nitro resources. The probes open no application, complete project or audio engine
and are not shipped. A live project save/reopen remains a separate acceptance check.
Any failure reports `PREFLIGHT_FAILED` and stops before the ZIP reaches its final
output path or `READY` is printed. Passing reports the tested helper's SHA-256.

Run `tools/test_lock_states.py --jdk-bin <JDK/bin> --bitwig-bin <stock-6.1.4-bin>`
to test core source during development. Add `--package <mod.zip>` to exercise a
compiled package; also add `--modkit-jar <BML/modkit/bml-modkit.jar>` to run the
native reference canaries; this also requires `--patchbay-release <BML>` for the
released loader/frameworks and reference map. An optional `--compile-jar` reuses an existing SDK
compile JAR. Without it the test runner creates one in its temporary directory.

Run `tools/check_lock_states.py`
with `--package`, `--patchbay-release`, `--jdk-bin`, `--bitwig-bin`,
`--map-directory` and a fresh `--out` to test the released importer, checksums,
availability and offline preparation without touching the user's installation.
It uses the shared [package check](../tools/check_package.py) and adds the Lock States tests.
This package checker also runs the 258 packaged-core assertions before import.
For Windows 6.1.4, add `--modkit-jar` (and optionally `--compile-jar`) to repeat
the native document/process-restart canaries after preparation.
For target-platform JARs on another host OS, also pass `--verification-runtime`
pointing to that host's Bitwig JRE; the checker stages an isolated verification
installation. This verifies Java compatibility, not execution on the target OS.

Negative validation: the earlier range preflight reproduced dev.2's real Octave
descriptor failure against its packaged helper. The native document gate also
rejects a package without the schema-registration hook. Current regressions cover
tested matching, range and persistence semantics, not arbitrary UI/engine failures.

Publish only after Robert accepts the current development build. Record that
acceptance separately from the detailed live checklist, which is not fully
completed for 0.1.0. Note binding uses generated native automation. Audible timing,
complete clip workflows and project reopening require live tests; offline
preparation does not validate them. Morphing remains unimplemented.

### Step Sequencer and Scale Fold preflight

Use `--mod step-sequencer` for the Step Sequencer candidate. Dev.7 was built
against stock Windows Bitwig 6.1.3 with Patchbay 0.36.0-dev.17 and Framework:
Piano Roll 0.2.0-dev.1.

Compile [StepGrid.java](../step-sequencer/src/com/bitwig/mods/stepsequencer/StepGrid.java)
and [StepGridTest.java](../step-sequencer/test/StepGridTest.java) with JDK 21 or
newer into a temporary class directory. Run
`com.bitwig.mods.stepsequencer.StepGridTest` to check drawing length, partial
pages, playhead boundaries, held notes, ambiguous cells and stroke interpolation
in all six layouts.

Dev.7 passed import, checksum and offline preparation alongside Scale Fold
dev.4 on Windows 6.1.3 and 6.1.7, macOS 6.1.7 and Linux 6.1.7. The
Step Sequencer and Piano Roll framework references matched all 24 released
Patchbay map packs across Bitwig 6.0, 6.0.11, 6.1 through 6.1.4 and 6.1.7.
The map check covers the packaged helper references and manifest targets.
The Windows 6.1.7 live check opened all six layouts in a four-bar Arranger
clip, drew five 1/32 notes in a single stroke and removed them with one Undo.
Follow advanced the page during looped playback. Manual navigation disabled
Follow, and Drum/Hybrid reopened from the sequencer. The package awaits
Robert's acceptance before publication.

Dev.8 moves pitch and pad labels into the Detail Editor's left sidebar.
It passed the Windows 6.1.3 build preflight and offline preparation
alongside Scale Fold on Windows, macOS and Linux 6.1.7. Live layout
verification is pending. Check row alignment when resizing the Detail Editor
and switching between 16 and 32 steps, and check both row-scroll arrows.

Dev.9 adds Lane Loops. Compile and run
[`LaneLoopsTest`](../step-sequencer/test/LaneLoopsTest.java) alongside
`StepGridTest` to check the common period, fixed cycles, reverse playback,
note boundaries and settings encoding. Both tests passed against the packaged
helper. Dev.9 passed the Windows 6.1.3 build preflight and offline preparation
with Scale Fold on Windows, macOS and Linux 6.1.7. Its helper references matched
all 24 Patchbay 0.36.0-dev.17 map packs.

On Windows 6.1.7, the packaged build produced a 15-bar Arranger copy for
16- and 15-step lanes. Adding a step kept its length, Undo reverted the
direction and generated notes together, and reopening the saved project
restored the lane lengths and pattern. During development, the Launcher check
also covered independent playheads, fixed loop length and Bake. The package
awaits Robert's acceptance before publication.

Dev.10 exposes lane length and direction on the selected clip. Windows
6.1.7 checks covered a two-page pattern with shortened and restored steps,
reverse playback and Undo, Arranger collision fallback, and a 60-beat
Launcher loop with its stop marker at 16.1.1. Both standalone tests passed
against the packaged helper. The ZIP passed the Windows 6.1.3 build preflight
and offline preparation with Scale Fold on Windows, macOS and Linux 6.1.7.
Its references matched all 24 Patchbay 0.36.0-dev.17 map packs. The tester ZIP
is directly in `dist` and was opened under Robert's desktop Windows account.

The release builder checks the compiled helpers for Bitwig's generic widget child-removal call. The old Step Sequencer hook used that call to move the Drum/Hybrid button and could leave it without a parent during layout. A matching call reports `PREFLIGHT_FAILED` with the method reference and stops the build before the ZIPs reach their final paths.

The check uses the method name and descriptor for the Bitwig build named in `built_against`. If that reference changes, verify the corresponding native method before adding its signature in [the build script](../tools/build_releases.py). The check covers this removal call. Patchbay offline preparation and a live Detail Editor test remain part of the release workflow.

## Installing or replacing tester builds

Leave the individual release packages zipped for import. GitHub's automatically generated **Source code** archive does not include the compiled helper JARs. If Patchbay offers to replace an existing copy, accept. If you installed a source folder under a different name, move it out of Patchbay's `mods` directory first.

The Scale Fold and Step Sequencer ZIPs passed import and offline preparation together on Bitwig Studio 6.1.3 Windows x64.
