# Recipe Lab icon exploration

Status: A / Patch recipe selected by Robert and integrated in development package
0.1.0-dev.24. Live Bitwig rendering remains unverified.

Purpose: Give Recipe Lab its own compact mark for repeatable production workflows.

Open [the editable FigCraft document](recipe-lab-icon.figcraft) or
[the review board](recipe-lab-icon-review.png). These are independent original
vector drawings, built with native FigCraft components through its CLI.

| Option | Meaning | SVG | Component main | Linked instances |
| --- | --- | --- | --- | --- |
| A / Patch recipe (selected) | Captured input, ordered processing, result; three modules connected in sequence | [patch-recipe.svg](patch-recipe.svg) | 26 | 5 |
| B / Recipe card | Saved, editable production steps | [recipe-card.svg](recipe-card.svg) | 31 | 4 |
| C / Signal lab | Audio transformation and experimentation | [signal-lab.svg](signal-lab.svg) | 37 | 4 |

The review frame is **2**; option cards are **6**, **11**, **16**; the sidebar
size study is **21**. Masters use a transparent 24 × 24 canvas, a single
`#E6EAED` foreground and no font dependencies. Each option has linked 16, 24,
32 and 96 px examples; A also appears at 16 px in a schematic tab.
The document uses Consolas for labels. Review surfaces follow a 32 px coarse
grid and 8 px fine grid, with 16 px card gutters.

Verified: CLI save and reopen, native component links, missing-font report,
SVG/PNG exports and visual inspection of the review board including its 16/24 px
examples. PNG assets are transparent 192 × 192 exports. The sidebar study is a
static illustration, not a native Bitwig screenshot or interactive prototype.

The runtime asset is `recipe-lab/package/icons/recipe-lab.svg`: the same paths
and 24-unit viewBox as `patch-recipe.svg`, with 19 x 19 intrinsic dimensions
for Framework: Panels and black fills/strokes for Bitwig theme tinting.
`lab_icon` is a packaged file resource, registered by `RecipeLabPanels` through
`Panels.bitwigPanel(...).icon("lab_icon").scale(false)`. The sidebar node uses
the framework-generated name `bml-panel-icons/recipe-lab/lab_icon.svg`.
The existing sidebar placement and scale behavior are retained.

The dev.24 build passed the existing packaged Recipe Lab checks, loader import,
checksums, resource availability and Windows 6.1.7 offline preparation with
Patchbay 0.36.0-dev.17. The finished ZIP contains the SVG and its file-resource
declaration; its helper uses the matching Panels icon name and registration.
Live theme tinting and native Bitwig rendering remain unverified.
