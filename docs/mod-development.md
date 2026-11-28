# Mod development notes

Document status: Verified recurring fixes from developing the mods in this repository. Each note names where it was observed. Unless stated otherwise, that is Lock States on Bitwig Studio 6.1.4 for Windows.

Purpose: Shorten the path from an idea to a hook that works in Bitwig. The [Patchbay SDK guide](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/README.md) stays the authority for the mod kit, hooks and frameworks; this page adds only what that guide does not cover. Building and the preflight are in the [release guide](releasing.md).

## Contents

- [Prove that a hook runs before building on it](#prove-that-a-hook-runs-before-building-on-it)
- [Reach method arguments with REPLACE_CALL](#reach-method-arguments-with-replace_call)
- [Keep property hooks on the owning schema](#keep-property-hooks-on-the-owning-schema)
- [Disambiguate native dialog overloads](#disambiguate-native-dialog-overloads)
- [Design and test a resizable mod window](#design-and-test-a-resizable-mod-window)
- [Grow native graphs and overlay live spectra](#grow-native-graphs-and-overlay-live-spectra)
- [Separate device selection from device creation](#separate-device-selection-from-device-creation)
- [Read Bitwig's code from the JAR](#read-bitwigs-code-from-the-jar)
- [Inspector widgets the framework lacks](#inspector-widgets-the-framework-lacks)
- [Draw text inside notes](#draw-text-inside-notes)
- [Build numbers and failed preflights](#build-numbers-and-failed-preflights)
- [Keep scratch files out of the mod folder](#keep-scratch-files-out-of-the-mod-folder)

## Prove that a hook runs before building on it

The build and offline preparation check that a hook fits Bitwig's bytecode. They cannot tell whether Bitwig ever executes that code path in the situation you care about. Two Lock States attempts passed every check and did nothing in Bitwig:

- A hook on the note painter's note-name call. The piano roll draws that name only when a flag is set, and it is not set there.
- A hook on a lane-visibility method that was meant to hide automation lanes. The lanes stayed visible; the cause was never established, because the feature was dropped.

Before writing logic for a new hook, ship a build in which the hook only logs its first hit, then perform the action in Bitwig and look for the line:

~~~java
private static final Bml.Mod MOD = Bml.mod("my-mod");
private static final AtomicBoolean SEEN = new AtomicBoolean();

// first statement of the hook
if (SEEN.compareAndSet(false, true)) MOD.log("note-state-label reached");
~~~

`MOD.log` writes to Bitwig's log and the session's mod log ([`bml.api.Bml`](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/writing.md#bmlapibml)). Log once: painters and engine callbacks run thousands of times. Remove the probe when the hook is confirmed.

A missing line means the path is wrong, not the logic. Read the surrounding bytecode for a condition that guards the call, and pick a call that runs unconditionally.

## Reach method arguments with REPLACE_CALL

The SDK guide documents that a `WRAP_RETURN` hook must not take `@This` or `@Arg`. The same failure occurs with `BEFORE_RETURN` on long methods: Bitwig's code reuses the argument slots before the return, and preparation stops with

~~~text
DEEP_VERIFY_FAIL bro java.lang.VerifyError: Bad local variable type ... locals[1] is not assignable to reference type
~~~

Observed on the note painter `bro.cfM(SYo, Ibv, kPd, DDDDDIJJZZZZZ)V`. The SDK guide does not list this case for `BEFORE_RETURN`.

Use `REPLACE_CALL` hooks on calls inside the method instead. Each hook receives the call's receiver and arguments, which are exactly the values the method holds at that point. When one hook needs values from different points of the method, collect them across several hooks:

1. A hook on an early call stores the object being processed.
2. A hook on a later call stores further values, such as the computed rectangle.
3. A hook on the last suitable call does the work and clears the stored values.

Each hook makes the original call itself and returns its result. [NoteLabels.java](../lock-states/src/com/bitwig/mods/lockstates/NoteLabels.java) and the three `note-state-*` hooks in [LockStates.java](../lock-states/src/com/bitwig/mods/lockstates/LockStates.java) show the pattern. Static fields are enough when the method runs on one thread and does not re-enter, as painting does. Wrap the work in a `try`/`catch` so a failure never reaches Bitwig's code.

## Keep property hooks on the owning schema

Multi Bus EQ dev.1 and Lock States 0.1.0 both replaced virtual calls inside
Bitwig's shared string descriptor (`dfg` in the Windows 6.1.4 SDK). Each passed
offline preparation alone, but loading both stopped with `Unsafe REPLACE_INVOKE
overlap`. Patchbay 0.36.0-dev.17 cannot safely compose those virtual-call
replacements, even when the helpers check disjoint object types and field IDs.

Multi Bus EQ dev.2 intercepts the six string access/listener bridges on the
project schema (`Ljp`) instead. Ordinary fields still call the original typed
project dispatch. The custom field ID and serialized connection format stay
unchanged; Lock States keeps its existing device storage hooks.

Check combinations as well as individual packages. Multi Bus EQ's build guards
against returning its storage hooks to the shared descriptor.
`tools/check_multi_bus_eq.py --companion-package <lock-states.zip>` prepares
the two mods together; `--selection-from <Patchbay session.json>` copies the
exact installed `mod_ids` into an isolated test before substituting the new ZIP.
For dev.2, the Lock States combination passed on the Windows 6.1.4 reference
and the user's complete 45-mod selection passed on Windows 6.1.7. The normal
Bitwig start also succeeded with the installed dev.2 package. These startup
checks do not establish EQ GUI, audio or project-recall acceptance.

## Disambiguate native dialog overloads

On the Windows 6.1.4 reference, `dtX.IwV(dve)` attaches the dialog content,
but `dtX.IwV(dWb)` creates a Hide button in the supplied layout box. Passing
a `dWb` directly selects the latter at compile time. Multi Bus EQ dev.2 therefore
opened an empty floating window and showed only its header when docked.

Use `IwV((dve) root)` when the content is a layout box. The packaged-bytecode
check in `tools/test_multi_bus_eq.py` rejects the dev.2 call and requires the
content overload in dev.3 and later. Preparation alone cannot catch a valid but
incorrect overload; verify the displayed content in the host too.

For a manually positioned stack of native panels, use a generic container
(`dWc`), not a row/column (`dWb`) with its layout overridden. The latter's
mouse hit testing searches a sorted child cache populated by its own layout.
Skipping that layout can leave a visible graph whose band handles receive no
mouse events. Multi Bus EQ dev.4 uses generic bounds-based hit testing and
invalidates layout when the active panel changes. Its package check also
guards the stack's native superclass.

## Design and test a resizable mod window

Multi Bus EQ exposed two different layout failures in Windows Bitwig 6.1.7.
In dev.10 the scrollable list claimed most of the window and pushed Output
offscreen. Giving the sidebar explicit bounds recovered the editor. In dev.12
the editor header fit, but band 5 and the right-hand dB scale were still clipped.
The graph stack requested 650 × 300 logical units as its preferred size.
Dev.13 uses its minimum as its preferred size and lets the parent allocate the
remaining space. Inspect the rightmost handle and axis label when debugging
this symptom. A full black background can conceal an oversized child.

The following choices worked in this editor. Dimensions are examples in Bitwig
logical units and follow the host's UI scale. [Window layout](../multi-bus-eq/src/com/bitwig/mods/multibuseq/EqWindow.java) · [Row painting](../multi-bus-eq/src/com/bitwig/mods/multibuseq/FlatButton.java)

| Design question | Working example |
| --- | --- |
| Which controls change together? | Project-wide EQ selection and link management share the top bar. Device name, track color, Bypass and Output sit together above the selected graph. Switching rows updates that whole group. |
| What happens as the list grows? | The sidebar scrolls vertically within a fixed width of 180. An 8-unit gap separates it from the flexible editor. Names are shortened to the available width. A second line distinguishes multiple selected EQs on one track. |
| How much space belongs to a control? | The editor has 8 units of padding. Related actions in a row have a 6-unit gap. In the EQ picker the name takes the spare width, while Curve and Spectrum keep compact widths. Disconnected devices show both switches disabled. Instructions are plain text. |
| Where does a global entry point belong? | The bottom-bar button and Commander action open the same editor for the owning project. A second invocation raises the existing window. [Launcher hook](../multi-bus-eq/src/com/bitwig/mods/multibuseq/EqHooks.java) |

**Choose the test that can observe the failure**

| Symptom | First check | Evidence in Bitwig |
| --- | --- | --- |
| Startup fails only with other mods enabled | Prepare the actual ZIP together with the other mod or the saved selection. Inspect the first conflicting hook in the loader log. [Hook scope](#keep-property-hooks-on-the-owning-schema) | Launch with that selection and open the project. |
| Empty panel, inert handles or a clipped graph | Inspect the packaged helper for the content overload, hit-test container, pixel bounds and graph size policy. [Package preflight](../tools/test_multi_bus_eq.py) | Open at the normal size, maximize and restore. Check the same sidebar width, all five handles, both axes and header controls. Drag a handle near the right edge. For long lists, scroll to the last row and select it. |
| Only the selected analyzer appears to move | Check FFT ownership and the visible viewport used for projection. [Spectrum lifetime](#grow-native-graphs-and-overlay-live-spectra) | Feed two distinct tones, such as 125 Hz and 4 kHz. Change the background tone while the other EQ stays selected. Then hide just that spectrum and switch EQs. |
| Connecting a device changes the chain, or Undo changes its partner twice | Check device identity, native parameter paths and history replay. [Selection and history](#separate-device-selection-from-device-creation) | Use two EQs on one track. Compare the chain before and after connecting. For a linked drag, read both device values before, after, after one Undo and after Redo. Save, reopen, and edit a device before opening the mod window. |

For the sidebar regression, dev.13 was observed at 1330 × 805 and 2560 × 1410
with two connected EQs. The package preflight checks the compiled layout
structure. Painting, scrolling a long list and pointer hit testing need a host
observation. When adding a regression check, run it on an archived failing ZIP
and the known-good ZIP to confirm that it catches the intended failure.

## Grow native graphs and overlay live spectra

Native widget bounds (`dve.cfM(x, y, width, height)`) use device pixels. In a
custom container layout, pass `Sxo()` and `yiX()` to its children. `pvS()` and
`ASH()` convert to logical units and shrink the child again on HiDPI displays.
Multi Bus EQ dev.5 also gives the fresh graph, spectrum and their ancestors
flexible minimum/maximum size policies; changing only the outer container
leaves the stock device panel at its natural size. The package regression
checks the stack's pixel getters and rejects the logical getters.

The EQ-5 spectrum (`aTs` in the 6.1.4 reference) is a sibling of its combined
response plot (`aOV`), so discover it from the fresh device panel, not from the
plot. For background views, hold a balanced request on each distinct native
FFT readout (`WIj.iCS().cfM()` / `FzB()`); an offscreen widget's ordinary
visibility lifecycle does not keep its FFT running. Release the mod's requests
when disabled or closed, independently of the native widget's own requests.
Recheck the bound readouts after panel attachment and engine changes. Use the
visible panel's native spectrum sampler for all devices' FFT bins and translate
its coordinates to the sibling response plot. An offscreen panel may have stale
bounds after tab switches or resizing.

Suppress native spectrum paint only for views constructed by the mod when
drawing colored overlays yourself. Ordinary Bitwig EQ views must retain their
native analyzer paint and lifecycle.

Multi Bus EQ dev.16–19 requested explicit graph repaint only every 100 ms.
Its separate 50 ms foreground projection cache could therefore still appear
to animate at roughly 10 Hz. Dev.20 requests repaint every 16 ms, uses 15 ms
foreground and 30 ms background projection intervals, and keeps connection
maintenance on a separate 500 ms clock. Background EQ responses retain their
100 ms cache and fully dimmed spectra skip projection. Check both repaint
cadence and projection expiry when animation looks stepped. The package
preflight and native projection-cache assertions cover build and scheduling
contracts. Achieved frame rate and CPU load still require measurement in Bitwig.

If one track's spectrum disappears against black, compare its sidebar stripe
with the editor header. In the 6.1.4 SDK the header reads the resolved channel
color from `BDm()`. Using `PD3()` separately for overlays produced a different
color on some tracks. Share the resolved color and a visible gray fallback.
The stock EQ-5 assigns the native FILL graph style to its input analyzer and
LINE to its output. Use those roles across devices and draw all fills first.
Test a track color change while both tones are playing and switch the selected EQ.

## Separate device selection from device creation

Multi Bus EQ dev.1–5 treated a selected track with no explicit device choice as
an instruction to create EQ-5. A user trying to connect an existing EQ could
therefore append another device on every Connect. Dev.6 enumerates existing
EQ-5 instances and toggles bindings by device UUID, with no creation path in the
selection action. Track UUIDs remain metadata rather than uniqueness keys, so
multiple EQs on one track get independent tabs. Format 2 adds disjoint inverse
pairs and reads format 1 projects by their exact existing device identities.

For inverse filter validation, use the native `xtr` constants, not guessed
integer values: Bell is `fJR`, Low-shelf `nVd`, High-shelf `ucQ`, and Notch `iHb`
on the 6.1.4 reference. Their parameter IDs are not their enum ordinals. The
native contract tests check the supported/rejected types.

Resolve EQ parameters with `AxS.MRY("CONTENTS/" + id)`. The shorter IDs reported
by the Agent Bridge UI are not native preset paths; passing `ENABLE1` directly
returns no atom and prevents inverse pairing.

Native history restores both devices. Parameter listeners must skip callbacks
while `project.KiO().iCS()` is true (`dgR.GwM()` on Windows 6.1.7); otherwise
Undo of the initial copy mirrors the partner's intermediate old values back
into the source. Keep ordinary source/partner edits in the source's native
transaction so a complete drag remains one Undo step.

Project property deserialization can flush end-of-event tasks before the track
tree exists. Queueing with `asyncExec` can also execute during loading. Schedule
restored pair listeners after native object-manager attachment
(`g2L.cfM(Rzi)`), and skip refresh while `spd()` or `ULc()` is null. Track-tree
initialization alone is too early for owned device references. Test edits after
reopening a saved project before opening the editor: the editor's own refresh
can hide a failed document initialization.

For read-only text, use a painting `dve` with `MJ()` / `UZr()` implementations.
Structural `dWc` containers skip their own paint unless `iO_()` returns true;
this also applies to the black graph background. Let the window apply its own
DPI scaling. The current EQ editor places the graph stack directly in the body.

## Read Bitwig's code from the JAR

Do not extract `bitwig.jar` on Windows. Obfuscated class names differ only by case (`shO`, `sHo`), and the file system silently overwrites one with the other. Point the tools at the JAR:

~~~powershell
javap -c -p -cp "C:/Program Files/Bitwig Studio/bin/bitwig.jar" bro
~~~

To find classes by string constant, caller or subclass, use Patchbay's `jarsearch.py`, described under [Finding Bitwig names](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/writing.md#finding-bitwig-names). It searches the JAR in about a second and is the faster start than reading `javap` dumps.

## Inspector widgets the framework lacks

Inspector Framework 0.3.0-dev.2 (`bml.inspector.Rows`) has no button whose label changes, no row with two buttons and no clickable list. [Ui.java](../lock-states/src/com/bitwig/mods/lockstates/Ui.java) builds them from Bitwig's own widgets, which mix freely with framework rows inside `Rows.column`:

| Need | Solution |
| --- | --- |
| Button with a changing label or enabled state | `Ui.button` creates Bitwig's Inspector button and registers an updater. The view runs all updaters in its `refresh()`, before `Rows.refresh(context)`. |
| Two buttons in one row | `Ui.pair` puts both into a horizontal layout group that fills the width. |
| Directly clickable list | A fixed number of button slots, each wrapped in `Rows.when(context, () -> index < count(), …)`. Entries beyond the slots continue in a `Rows.choice`. The active entry carries a `●` prefix, because button colours are not available. |

Both Lock States panels use these: the `View` classes in [LockStates.java](../lock-states/src/com/bitwig/mods/lockstates/LockStates.java) and [NoteInspector.java](../lock-states/src/com/bitwig/mods/lockstates/NoteInspector.java). The widget classes are obfuscated Bitwig names from the 6.1.4 reference build. Other mods copy `Ui.java`; it is not a shared library.

## Draw text inside notes

Piano Roll Framework 0.2.0-dev.1 marks notes with stripes only. Text is drawn with the painter's own helper, which uses Bitwig's font, clips to the note and omits the text when the note is too narrow. [NoteLabels.java](../lock-states/src/com/bitwig/mods/lockstates/NoteLabels.java) calls it from the hooks described [above](#reach-method-arguments-with-replace_call).

The code runs for every painted note. Return after one cheap read for notes without data, and cache anything that needs decoding. Confirmed in the piano roll; the drum editor is unchecked.

## Build numbers and failed preflights

- The builder refuses to overwrite a ZIP with the same version. Raise the version in `mod.json` for every build a tester receives, and update the version mentions in the mod's README in the same step. Replace them by text, not by line number.
- The builder imports and prepares every ZIP offline. When preparation fails, the [package check](../tools/check_package.py) prints the whole preparation log except the passed verifications. The cause, a `PREPARE_FAILED` or `DEEP_VERIFY_FAIL` line, usually stands well above the last lines. The SDK guide lists the [usual causes](https://github.com/shaboogen-dev/Patchbay/blob/main/docs/sdk/building.md#when-something-fails).
- The builder checks only the reference build named in `built_against`. Other Bitwig versions and platforms need their own run, as the [release guide](releasing.md) describes per mod.

## Keep scratch files out of the mod folder

Bytecode dumps, extracted JARs and probe scripts belong in a temporary folder outside the repository. `lock-states/dev` grew to about 40,000 ignored files, and recursive searches and listings over the mod folder then ran into timeouts. Keep in the mod folder only what a later session needs, such as a script that reruns a check.
