# Aurora IndexSort Viewer for FlowJo

[![build](https://github.com/AliOsman332/aurora-indexsort-flowjo/actions/workflows/build.yml/badge.svg)](https://github.com/AliOsman332/aurora-indexsort-flowjo/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**See which well of the 96-well plate every index-sorted cell went to, inside FlowJo.**

If you index-sort single cells on a **Cytek Aurora CS**, SpectroFlo CS saves which event went to
which well in a `.SPR` file next to your `.fcs`. FlowJo can't read that file. This plugin can: hover
any sorted cell on a plot to see its well, or click a well to find its cell, overlaid on all events
of the tube or on any gate from your FlowJo workspace.

![Hover a sorted cell to see its well](docs/viewer-workspace-gates.png)

*All screenshots and example files use synthetic data.*

## Features

- **Cell ↔ well in both directions.** Hover a dot: its well lights up on the plate. Hover or click a
  well: its cell is ringed on the plot. Step through the sort order with ← / →.
- **Finds the SPR file for you**: next to the FCS, in sub- and parent folders, or in folders you
  picked before. Or choose the file or a folder yourself.
- **Whole-tube context.** Open the SPR on the tube's all-events FCS to see sorted cells among every
  other event.
- **Your FlowJo gates.** Gates from the saved FlowJo workspace (`.wsp`) are listed automatically.
  Pick one to show only that population, on the gate's own X/Y axes.
- **Wrong-tube protection.** An SPR from another tube is refused, not silently mis-mapped.
- **FlowJo-style axes**: linear, log, logicle (biexponential) and arcsinh, with zoom, pan, fit and
  custom ranges.
- **Exports**: a new FCS with `WELL_ID`, `WELL_ROW` and `WELL_COLUMN` channels for gating wells in
  native FlowJo plots, a CSV of cell → well with all values, and a PNG of the plot.
- Read-only: your original files and workspace are never changed.

## Quick start

1. **Download** `AuroraIndexSortViewer.jar` from the [latest release](https://github.com/AliOsman332/aurora-indexsort-flowjo/releases/latest)
   (or from [`release/`](release/) in this repository).
2. **Install**: quit FlowJo, put the JAR in your FlowJo plugins folder, and remove any older
   version of it. If FlowJo doesn't scan that folder yet: **Preferences → Diagnostics → Scan for
   plugins**, and choose the folder. Restart FlowJo.
3. **Run**: select a sample (or a gated population) in the workspace, then
   **Workspace → Plugins → Aurora IndexSort Viewer**.

**Requirements:** FlowJo v10 (Java 8 or newer, as bundled with FlowJo); the original files from
SpectroFlo CS. Pure Java, so it runs wherever FlowJo does (used by the author on macOS). It also runs without FlowJo:
`java -jar AuroraIndexSortViewer.jar [file.fcs]`.

**Try it without your own data:** open [`examples/Demo_Tube1_AllEvents.fcs`](examples/) (in FlowJo
or with `java -jar`). It finds its SPR and `Demo.wsp` automatically. Try the Background list, and
apply `Demo_Tube2_Plate.SPR` by hand to see the wrong-tube check.

## Workflow

```
Aurora CS index sort (SpectroFlo CS)
  ├── Plate_001.fcs   index-sorted cells, with a SEQUENCE parameter
  ├── Plate_001.SPR   which SEQUENCE went to which well
  └── (optional) the tube's all-events FCS
          │
FlowJo: add the FCS, gate as usual, save the workspace
          │
Run the plugin on the sample or a gated population
          │
Hover cells / click wells · pick a gate as background · export wells
```

1. **Keep the files SpectroFlo CS wrote.** The `.SPR` must stay next to its `.fcs` (or one folder
   up or down). Don't rename the `.SPR`. Renaming the `.fcs` is fine.
2. **Open the index-sort FCS** to see just the sorted cells, or the tube's **all-events FCS** to see
   them among everything else.
3. **Pick a background** in the *Background* list: all events, none, any gate from the saved
   workspace, or a population FCS exported from FlowJo. Choosing a gate switches the plot to that
   gate's axes. Sorted cells outside the gate become open circles (or hide them with *Sorted cells
   in gate only*).
4. **Check the numbering.** SPR positions are 0-based by default (`0 = A1`), which matched the
   files this was developed with. If your first cell should be in A1 but shows in A2, switch
   *SPR numbering* to `1 = A1`.

### How cells are matched to wells

Each `SortLocationResult` in the SPR lists the `SEQUENCE` value(s) of the event(s) sorted into a
plate `Position`. The plugin joins on that value, never on event order. `SEQUENCE` numbers are
event counters, so an all-events file contains the numbers from every sort. When an SPR is used on
a file other than its own, the plugin finds the SPR's own index-sort FCS and checks that the cells
with the same `SEQUENCE` have identical scatter values. A different tube is refused. Details:
[docs/FILE-FORMATS.md](docs/FILE-FORMATS.md).

## Using the viewer

| Action | Result |
|---|---|
| Hover a dot | Well, sort order, event, SEQUENCE and values; the well lights up |
| Hover / click a well | Its cell is ringed / selected (click again to cycle if several) |
| ← / →, Esc | Next / previous cell in sort order; clear selection |
| Scroll | Zoom around the cursor (Shift: X only, Alt/Option: Y only) |
| Drag a box · right-drag or Shift+drag · double-click | Zoom in · pan · fit |
| **T** buttons | Linear, log, logicle or arcsinh per axis; fit, full range, custom T/M/W/A |
| ⇄ | Swap X and Y |
| Background | All events, none, FlowJo gates, or a loaded population |
| File menu | Open FCS, change SPR, load population or workspace, exports |

Axis choices, transforms and display options are remembered between sessions.

<details>
<summary>More screenshots</summary>

![Background list with FlowJo gates](docs/background-list.png)
![SPR not found](docs/locate-spr-dialog.png)
![Wrong tube](docs/wrong-tube-dialog.png)
![Well labels](docs/viewer-labels.png)

</details>

### Getting your gates in

- **Saved workspace (easiest).** The `.wsp` that contains the file is found next to the FCS, one
  folder up, or in folders you used before. Otherwise use *Background → Read gates from a FlowJo
  workspace…*. Save the workspace in FlowJo first: unsaved gates aren't in the file. Polygon,
  rectangle/quadrant and ellipse gates are applied through all their parent gates. Boolean gates
  are listed but can't be applied. Gates on linear axes are exact. On biexponential axes FlowJo's
  scaling is approximated, so a cell exactly on a curved edge can differ. If a count differs from
  FlowJo's, both are shown.
- **Run from a gated population.** Select the population in FlowJo and run the plugin. FlowJo hands
  over that population's exact events. FlowJo adds an "Aurora IndexSort Viewer" node under it,
  which you can delete.
- **Exported population FCS.** Export the population from FlowJo as FCS, including the `SEQUENCE`
  parameter, then *Background → Load exported population FCS…*.

### Exports (never overwrite existing files)

- **FCS + wells**: your FCS with `WELL_ID` (1 = A1 … 12 = A12, 13 = B1 … 96 = H12, 0 = not sorted),
  `WELL_ROW` (1–8) and `WELL_COLUMN` (1–12) added. Original event data is copied byte for byte. Gate
  on these in any native FlowJo plot.
- **Well table (CSV)**: one row per sorted cell in sort order: well, row, column, SPR position, FCS
  event, SEQUENCE and every parameter.
- **Plot as PNG** at 2× resolution.

## FAQ

**The plugin doesn't appear in FlowJo.** Check the JAR is in the folder set under *Preferences →
Diagnostics*, that only one version is there, and restart FlowJo.

**"No SPR file was found."** Choose the `.SPR` yourself or a folder to search. That folder is
remembered for next time.

**"Wrong tube."** The SPR was written for another tube's sort. Use the SPR from the same tube.

**"Tube not verified."** The SPR's own index-sort FCS (named inside the SPR) wasn't found near
either file. Use *Locate sort FCS…* to point to it.

**My gates aren't listed.** Save the workspace in FlowJo, then use *Read gates from a FlowJo
workspace…* if it isn't next to the FCS.

**Cells are one well off.** Switch *SPR numbering* between `0 = A1` and `1 = A1`, and confirm with
SpectroFlo CS.

**Does it support 384-well plates?** Not yet. Only 96-well plates are supported.

## Limitations

- Original Aurora CS list-mode FCS 3.x (32-bit float) with a `SEQUENCE` parameter; 96-well plates.
- The viewer draws its own plot window. FlowJo's plugin interface has no hook for hover labels in
  FlowJo's own graphs. Use the FCS + wells export to gate wells in native plots.
- Transforms are FlowJo-style, not pixel-identical to FlowJo.
- Well assignments are the recorded sort events, not proof that a cell landed in the well.
- Developed and tested against synthetic files modelled on real Aurora CS output, and used on real
  data by the author. Please [report](../../issues/new/choose) files that don't work.

## Building from source

Needs a JDK 9 or newer. The output is Java 8 bytecode.

```sh
./build.sh                  # → dist/AuroraIndexSortViewer.jar
./test.sh                   # build + headless tests on synthetic data
xvfb-run ./test.sh gui      # also drive the real window (or run on a desktop without xvfb-run)
./test.sh examples          # regenerate the synthetic files in examples/
```

`build.sh` compiles against small compile-only stubs of the FlowJo plugin API (`stubs/`). They are
not packaged; FlowJo supplies the real classes. To compile against FlowJo's own library:
`FLOWJO_JAR=/path/to/flowjo-plugin-library.jar ./build.sh`.

| Source | Purpose |
|---|---|
| `AuroraIndexSortPlugin.java` | FlowJo plugin entry point |
| `Loader.java`, `SprLocator.java`, `TubeCheck.java` | Opening, SPR search, same-tube check |
| `FcsFile.java`, `SprFile.java`, `SortData.java` | File readers and the SEQUENCE join |
| `Workspace.java`, `Population.java`, `FlowJoQuery.java` | FlowJo gates and populations |
| `Viewer.java`, `Axis.java` | Window, plot, plate, transforms |
| `Exports.java`, `Settings.java` | Exports; remembered settings |

See [CONTRIBUTING.md](CONTRIBUTING.md) and the [changelog](CHANGELOG.md).

## Citing

If this plugin helps your work, please cite it. GitHub's *Cite this repository* button uses
[CITATION.cff](CITATION.cff).

## License and trademarks

[MIT](LICENSE). This project is not affiliated with or endorsed by Cytek Biosciences or BD
Biosciences. Aurora, SpectroFlo and Cytek are trademarks of Cytek Biosciences; FlowJo is a trademark
of Becton, Dickinson and Company. For research use only.
