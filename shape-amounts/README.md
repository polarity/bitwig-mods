# Inspector: Shape Amounts

Version `0.1.0` targets Bitwig Studio 6.1.7 on Windows x64 with Patchbay 0.36.0-dev.17.

Use Shape Amounts to edit the depths of one modulation source's existing mappings with a shared curve.

## Use

1. Open the Inspector's modulation view by source. Click **Shape Amounts** beneath the source's mapping handle. The editor opens with the current amounts.
2. Drag the square curve points. The end points move vertically. Interior points move in both directions. Double-click the graph to add a point or double-click an interior point to delete it.
3. Drag a diamond or the curve between points to bend that segment. **Straighten** creates a single straight segment between the current start and end amounts. Bitwig updates the amounts as you drag and groups each drag that changes amounts into one Undo step.

The orange dots show the sampled amounts in Inspector order. The first and last targets sit at the ends of the graph. Click a dot to see the target's name and native Amount readout. For a single target, drag its left-hand point. The graph uses signed percentages of each target's allowed Inspector depth. Bitwig may show the corresponding native value in parameter-specific units.

To make a falling ramp, straighten the curve and drag its endpoints to `+100%` and `0%`. Pulling the middle of that segment down to `+25%` makes the quadratic curve `100 × (1 − x)²`. With ten targets it starts at about `100%`, `79%`, and `60%`.

Each editor holds its target order while open. If the target list changes, close and reopen Shape Amounts to use the new order. The auxiliary-source rows describe participation in another source's mappings. Shape Amounts edits the primary mappings with an Amount field under the selected source.

## Save and reopen

Bitwig saves the sampled amounts in its standard mappings. When you open the editor again, it builds a piecewise-linear curve through those amounts. The control points and bends belong to the open editor. A bent segment affects the saved amounts when it contains a target between its endpoints. **Straighten** gives you a single segment spanning every target.

## Bitwig 6.1.7 integration

The Inspector's device, Grid module and modulator views build their by-source rows directly with `com.bitwig.flt.widget.core.device.pls`. The Inspector Framework's block callback covers blocks built by its section hooks. The source rows bypass that builder. Shape Amounts replaces the header factory call inside `pls` and includes the original `Mpr` header and mapping handle. The `Pyd` widget with the literal “Modulation Sources” builds a separate device diagnostic table.

The adapter reads `ssE.cCV()`, the same native array that supplies the editable target rows. It uses the signed limits and `pZK.Bqk()` property bound in `RTM`, Bitwig's Amount widget. In the Windows 6.1.7 JAR, the fully qualified `com.bitwig.flt.document.core.master.device.YxJ` declares the persisted amount of a `dr2` route. The property setter calls the native `YIK` path.

The native `aTi` curve view is bound through an `nwS` widget model and a `QjP` curve document. The `rkd` evaluator has a transfer mode with a separate `x = 1` endpoint. Its editing model owns point movement and curve history. Shape Amounts uses an Inspector widget with fixed sample positions, independent curve points and one mapping transaction per gesture. Bitwig's own transfer-function controls continue to own the separate mapping property that changes how modulation is processed.

## Validation

Build the ZIP with [the release builder](../docs/releasing.md#local-build) and `--mod shape-amounts`. The offline checks cover the native Inspector graph size, curve sampling and control-point edits, the native mapping property, and Patchbay package preparation. Interaction tests send synthetic drag and click events through the editor's native callbacks. Robert confirmed point dragging in dev.4 and double-click creation and deletion of interior points in dev.5. Version 0.1.0 carries forward the dev.5 implementation.

With approval for a host test, use an isolated Patchbay profile and a disposable project copy. Map one Grid source to ten Allpass Delay Time parameters and give the targets distinct labels. Compare their actual Inspector order and readouts with the ten sample dots. Check open without changes, adding and removing points, two-axis dragging, segment bends, one Undo and Redo per drag, negative amounts, the single-target gesture, and save and reopen in a fresh Bitwig process. Also check a source outside Grid. Restore the previous test profile and project state after the run. The release workflow is in [Build and verify release ZIPs](../docs/releasing.md#release-workflow).
