# Aurora IndexSort Viewer for FlowJo

A FlowJo v10 plugin that shows **which 96-well plate well each index-sorted event went to** on a
Cytek Aurora CS. Hover a dot on the plot to see its well; hover or click a well to find its event.

It joins the sort FCS file to the SpectroFlo CS sort result (`.SPR`, XML) by the `SEQUENCE`
parameter: each `SortLocationResult` in the SPR lists the `SEQUENCE` value(s) of the event(s) sorted
into a plate `Position`. It does not guess from event order.

![Viewer: hover shows the well](docs/viewer-hover.png)

*Screenshots use synthetic test data.*

## Download and install

1. Download [`release/AuroraIndexSortViewer.jar`](release/AuroraIndexSortViewer.jar) (click it, then the download button).
2. Quit FlowJo. Remove any older `AuroraIndexSortViewer.jar` from your plugins folder (don't keep two versions).
3. Copy the new JAR into your FlowJo plugins folder.
4. If FlowJo doesn't scan that folder yet: **FlowJo → Preferences → Diagnostics → Scan for plugins**, and choose the folder.
5. Restart FlowJo, select the original sort FCS sample, then **Workspace → Plugins → Aurora IndexSort Viewer**.

It also runs on its own: `java -jar AuroraIndexSortViewer.jar [original.fcs]`.

## Finding the SPR file

The viewer looks for the SPR automatically in:

- the FCS file's folder and its subfolders (2 levels),
- the folder one level up and its subfolders (so `Experiment/FCS/` + `Experiment/SPR/` works),
- every folder you pointed it to before.

An SPR is used automatically when it names this FCS and all its events are in it, when its
`SEQUENCE` values match the FCS exactly (so a **renamed FCS still works**), or when it passes the
same-tube check below. If two different SPRs both fit, you're asked.

### Parent files and the same-tube check

You can open the SPR on the **parent FCS** (the file with every acquired event) to see the sorted
cells among all the others. `SEQUENCE` values are event counters, so a parent file contains the
`SEQUENCE` numbers of every sort, from any tube. Matching numbers alone can't tell tubes apart, and
0.3 accepted tube 1's SPR on tube 2's parent.

From 0.4 the viewer finds the index-sort FCS the SPR was written for (the file named inside the SPR,
searched near the SPR, near the open file, and in remembered folders). It then compares that file's
events with the open file's events that have the same `SEQUENCE`:

- **Same tube** (≥ 90% of sorted events have identical scatter values): used, shown as "✓ same tube".
- **Different tube**: refused ("Wrong tube"), and listed as "✗ DIFFERENT TUBE" in the SPR list.
- **Sort FCS not found**: you're asked to **Locate sort FCS…**, or to use the SPR anyway (then the
  window shows "⚠ TUBE NOT VERIFIED"). Such an SPR is never picked automatically.

![Wrong tube](docs/wrong-tube-dialog.png)

If nothing fits, a dialog opens:

![Locate SPR dialog](docs/locate-spr-dialog.png)

- **Choose SPR file…** – pick the `.SPR` yourself. If it was written for a different file name, or
  some of its events are missing, you're shown the counts and asked to confirm.
- **Search a folder…** – pick a folder; it and its subfolders (4 levels) are searched.

Either way the folder is **remembered**, so next time it's found automatically. Use
**File → Change SPR file…** to switch SPR in an open viewer, and **File → Forget remembered SPR
folders** to reset the list.

## Using the viewer

| Action | Result |
|---|---|
| Hover a dot | Well, sort order, FCS event, SEQUENCE and values; the well lights up on the plate |
| Hover a well | Its event(s) are ringed on the plot |
| Click a dot / well | Select it; click again to cycle overlapping events |
| ← / → | Step through the sorted events in sort order |
| Esc | Clear the selection |
| Scroll | Zoom both axes around the cursor (Shift: X only, Alt/Option: Y only) |
| Drag a box | Zoom into it |
| Right-drag or Shift+drag | Pan |
| Double-click | Fit data |
| **T** buttons | Linear, log, logicle (T/M/W/A) or arcsinh per axis; Fit data, Full range, Customize axis |
| ⇄ | Swap X and Y |
| Well labels | Label every visible dot with its well |
| Background | For a parent file: show all events, none, or a gated population in grey behind the sorted cells |
| Sorted cells in gate only | With a population selected: hide sorted cells outside the gate (otherwise they're open circles, and their wells are pale on the plate) |
| SPR numbering | `0 = A1` (default, matched the real files) or `1 = A1`. Confirm against SpectroFlo |

Your axis choices, transforms, dot size and other display options are remembered between sessions.

### Gated populations

Three ways to get your FlowJo gates into the viewer:

0. **From the saved FlowJo workspace (easiest):** when a parent file opens, the viewer looks for a
   saved `.wsp` that contains it: in the file's folder, one folder up (2 levels), and in folders
   you picked before. Every gate of that sample is listed under **Background** as
   `FlowJo: Lymphocytes`, `FlowJo:    CD4+`, … Pick one: the grey events become that population
   and the X/Y axes switch to the axes that gate was drawn on. If the workspace is somewhere else,
   use **Background → Read gates from a FlowJo workspace…** (remembered). **Save the workspace in
   FlowJo first**: unsaved gates aren't in the file.
   - Polygon, rectangle (including quadrants), and ellipse gates are applied, through all parent
     gates. Boolean (and/or/not) gates are listed but can't be applied.
   - Gates on linear axes (FSC/SSC) are exact. Gates on biexponential axes use an approximation of
     FlowJo's biex, so cells exactly on a curved edge can differ. If the count differs from FlowJo's,
     the entry shows both, e.g. `(7031; FlowJo 7039 events)`.
1. **From FlowJo (automatic):** select the gated population (e.g. *Lymphocytes / CD4+*) and run the
   plugin. If FlowJo tells the plugin the population is gated, you're asked *Show the sorted cells
   over the gated population?* Answer yes: FlowJo exports the population's events to the plugin, the
   viewer opens on the parent file with that population as the background, and the X/Y axes default
   to the gate's axes. The membership is FlowJo's own (exact). The axes come from the matching gate in
   the saved workspace (matched by name and event count); without a workspace, from what FlowJo
   passes to the plugin. (A copy of that is saved as `aurora-indexsort-last-query.xml` in the system
   temp folder, to help fix any layout the plugin doesn't expect.) You can still change the axes. FlowJo adds an "Aurora IndexSort Viewer" node
   under the population, which you can delete. *This route uses parts of the FlowJo plugin interface
   that could not be tested outside FlowJo; if it doesn't appear, use route 2.*
2. **From an exported FCS (always works):** in FlowJo, export the population as FCS with the
   `SEQUENCE` parameter included, then in the viewer choose **Background → Load gated population…**
   (or **File → Load gated population**). Load as many as you like and switch between them.

A population exported from another tube is refused (its values don't match the open file).

![Background list with FlowJo gates](docs/background-list.png)

### Exports (File menu, never overwrite an existing file)

- **Export FCS + wells…** – a new FCS with `WELL_ID` (1=A1 … 12=A12, 13=B1 … 96=H12; 0 = not
  index-sorted), `WELL_ROW` (1–8) and `WELL_COLUMN` (1–12) appended. Original event bytes are copied
  unchanged. Import it into FlowJo to gate on wells in native plots.
- **Export well table (CSV)…** – one row per sorted event in sort order: well, row, column, SPR
  position, FCS event, SEQUENCE and every raw parameter value.
- **Save plot as PNG…** – the current plot at 2× resolution.

## What's new in 0.5.0

- **Gates read from the saved FlowJo workspace** (.wsp): found automatically, listed under
  Background, applied to the parent file, with FlowJo's count shown when it differs.
- **Gate axes fixed**: choosing a gate (or running the plugin from a gated population) uses that
  gate's own X/Y axes. 0.4 could pick the first ancestor gate (often FSC/SSC) instead.

## What's new in 0.4.0

- **Same-tube check**: an SPR from another tube can no longer be applied to a parent file (see above).
  Opening a parent now picks the right tube's SPR automatically when its sort FCS is nearby.
- **Gated populations** as background, from FlowJo directly or from an exported FCS, with the gate's
  axes as default. Sorted cells outside the gate are drawn as open circles or hidden.
- Window shows whether the tube was verified.

## What's new in 0.3.0 (compared with 0.2)

- **Manual SPR locating**: choose an SPR file or a folder to search, remembered for next time;
  automatic search now also covers subfolders, the parent folder and remembered folders; renamed FCS
  files are matched by `SEQUENCE`; duplicate SPR copies aren't treated as conflicts; **File → Change SPR file…**.
- **Faster**: bulk FCS reading (one read instead of one system call per value), column storage
  (half the memory), transformed values cached per axis so zoom/pan don't recompute them, and a
  logicle solver about 4× faster than 0.2's bisection with the same result (max difference 4e-16).
  A 1,000,000-event file reads in about 0.1–0.25 s.
- Loading runs off the FlowJo UI thread.
- Hovering a plate well rings its events; ← / → step through sort order; double-click fits; pan by
  right-drag or Shift+drag; swap axes; minor log ticks and 10ⁿ tick labels.
- FCS files that also contain non-sorted events now open (shown in grey) instead of failing.
- FCS TEXT with escaped delimiters is read correctly (0.2 refused these files) and written correctly on export.
- New CSV and PNG exports; FCS export writes the optional CRC field and handles files over 100 MB.
- Settings remembered between sessions.
- Readable source, a build script and automated tests.

## Build from source

Needs a JDK 9 or newer (output is Java 8 bytecode, which FlowJo v10 accepts).

```sh
./build.sh          # -> dist/AuroraIndexSortViewer.jar
./test.sh           # build + 64 headless tests on synthetic Aurora-like data
xvfb-run ./test.sh gui   # also drive the real window with java.awt.Robot (22 checks, writes docs/*.png)
```

`build.sh` compiles against small **compile-only stubs** of the FlowJo plugin API in `stubs/`
(the same five types 0.2 used). They are not packaged into the JAR; FlowJo supplies the real
classes at runtime. To compile against FlowJo's own library instead:

```sh
FLOWJO_JAR=/path/to/FlowJo/plugin-library.jar ./build.sh
```

### Source layout

| File | Purpose |
|---|---|
| `src/aurora/AuroraIndexSortPlugin.java` | FlowJo `PopulationPluginInterface` adapter; opens the viewer for the selected sample |
| `src/aurora/Loader.java` | Open flow: background loading, SPR auto-detection, manual file/folder dialogs |
| `src/aurora/SprLocator.java` | Folder search and SPR ranking |
| `src/aurora/FcsFile.java` / `SprFile.java` | FCS 3.x and SPR readers |
| `src/aurora/SortData.java` | FCS ↔ SPR join by SEQUENCE |
| `src/aurora/Axis.java` | Transforms (linear/log/logicle/arcsinh), ticks, zoom |
| `src/aurora/Viewer.java` | Window, plot and plate |
| `src/aurora/Workspace.java` | Reads gates and transforms from a FlowJo .wsp and applies them |
| `src/aurora/TubeCheck.java` / `Population.java` / `FlowJoQuery.java` | Same-tube check, gated populations, FlowJo population query |
| `src/aurora/Exports.java` | FCS + wells and CSV exports |
| `src/aurora/Settings.java` | Remembered folders and display options |
| `test/` | Synthetic data generator, headless tests, GUI test, and the 0.2 JAR for regression checks |

## Supported files and limits

- Original Cytek Aurora CS FCS 3.x, list mode, 32-bit float, single data
  set, with a `SEQUENCE` parameter; up to 100 million values.
- SPR as written by SpectroFlo CS; 96-well plates only.
- Well assignments are recorded index-sort events, not proof of physical deposition.
- The viewer does not read FlowJo workspace gates, compensation or transforms; its logicle is the
  Parks/Moore T, M, W, A form and isn't guaranteed to match FlowJo pixel-for-pixel.
- FlowJo's plugin API has no documented hook for hover labels in FlowJo's own graph windows, so the
  viewer opens its own window. The FCS + wells export is the way to get wells into native plots.

## Testing status

- Automated: 64 headless tests (FCS/SPR parsing, SPR search incl. sibling, remembered, renamed and
  ambiguous cases, same-tube check on two synthetic tubes, gated populations, FlowJo query parsing,
  workspace gates (polygon, nested rectangle on biex axes, ellipse) checked against independent counts,
  exports byte-for-byte, transforms, 1M-event performance) and a regression check that the current
  version gives the identical event → position mapping and values as the 0.2 JAR. 22 GUI checks drive
  the real window under Xvfb (hover, plate click, arrow keys, zoom, pan, locate dialog, remembered
  folder, gated population with gate axes, wrong-tube refusal, workspace gates and their axes, PNG).
- The workspace reader was built from FlowJo 10's documented Gating-ML layout and tested on a
  synthetic workspace; it hasn't seen one of your real `.wsp` files yet.
- All tests use synthetic files that mimic the real layout; real Aurora files were not available.
  The same-tube check assumes the index-sort FCS events have the same scatter values as the same
  `SEQUENCE` events in the parent file (they are the same acquisition).
- 0.3 was confirmed working in FlowJo by the user. 0.4's whole-sample route is unchanged; the
  gated-population-from-FlowJo route is **not tested inside FlowJo**.
