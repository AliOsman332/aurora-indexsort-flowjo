# Example files (synthetic)

These files are **generated** (`./test.sh examples`) and contain no real data. They mimic an Aurora
CS index sort of two tubes so you can try the plugin without your own files.

| File | What it is |
|---|---|
| `Demo_Tube1_AllEvents.fcs` | All 20,000 events of tube 1 |
| `Demo_Tube1_Plate.fcs` / `.SPR` | 40 index-sorted cells of tube 1 (wells B2–E11) and the sort result |
| `Demo_Tube2_AllEvents.fcs` | All events of tube 2 |
| `Demo_Tube2_Plate.fcs` / `.SPR` | 20 index-sorted cells of tube 2 |
| `Demo.wsp` | FlowJo workspace with gates for tube 1: Lymphocytes → CD4+ → Blob, plus a Boolean gate |

Things to try:

1. Open `Demo_Tube1_AllEvents.fcs`. The SPR and the workspace are found automatically. In
   *Background*, choose `FlowJo: CD4+`: the axes switch to CD4 vs CD8.
2. Open `Demo_Tube2_AllEvents.fcs`, then *File → Change SPR file…* and pick `Demo_Tube1_Plate.SPR`:
   it is refused as a different tube.
3. Open `Demo_Tube1_Plate.fcs` to see only the sorted cells.
