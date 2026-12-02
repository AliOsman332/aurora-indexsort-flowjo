# File formats

How SpectroFlo CS index-sort files are read. This was worked out from real Aurora CS output; Cytek
does not publish these formats, so details may vary between SpectroFlo CS versions. Please open an
issue if your files differ.

## Files from one index sort

| File | Content | Used |
|---|---|---|
| `.fcs` | FCS 3.x list mode, 32-bit float. Includes a `SEQUENCE` parameter: a per-acquisition event counter | yes |
| `.SPR` | XML sort result: which `SEQUENCE` went to which plate position | yes |
| `.SR` | Sort report (completed / incomplete positions) | no |
| `.SPGI` | Plate layout and selected positions | no |
| `.SCT` | Sort control template | no |

## SPR (sort result)

```xml
<SortResult ...>
  <FcsFileInfo>
    <Path>C:\...\Plate_001.fcs</Path>            <!-- the index-sort FCS this SPR belongs to -->
  </FcsFileInfo>
  ...
  <SortLocationResult>
    <DataIndices>
      <int>18400</int>                           <!-- SEQUENCE value(s) of the sorted event(s) -->
    </DataIndices>
    <Position>13</Position>                      <!-- plate position -->
  </SortLocationResult>
  ...
</SortResult>
```

- Elements are matched by local name, so XML namespaces don't matter.
- `Position` is row-major. In the files this was developed with it is **0-based**: 0 = A1, 11 = A12,
  12 = B1, 13 = B2 … 95 = H12. A 1-based setting is available in the viewer.
- Document order of `SortLocationResult` is reported as the sort order.

## Joining FCS and SPR

Events are joined on `SEQUENCE`, never on event order. `SEQUENCE` counts events within an
acquisition, so the all-events FCS of a tube contains the sorted cells' `SEQUENCE` values too, and
so does every other tube's. Before an SPR is used on a file other than the one named in
`FcsFileInfo/Path`, the viewer reads that named index-sort FCS and checks that its cells and the
target file's cells with the same `SEQUENCE` have identical scatter values (FSC/SSC channels). At
least 90% must agree, or the SPR is refused as belonging to a different tube.

## FlowJo workspace gates

Gates are read from the saved FlowJo 10 workspace (`.wsp`, Gating-ML 2.0 inside FlowJo's XML):
`Sample/DataSet@uri` identifies the file, `SampleNode/Subpopulations/Population` holds the gate tree,
and `Sample/Transformations` holds the axis transform for each parameter. Gate coordinates are raw
values; edges are straight on the transformed (display) axes, so gates are tested on transformed
axes. A `Comp-` prefix on parameter names is ignored.

## FCS + wells export

New channels appended to every event: `WELL_ID` (1 = A1 … 96 = H12, 0 = not index-sorted),
`WELL_ROW` (1–8), `WELL_COLUMN` (1–12). Added keywords: `AURORA_WELL_ID_CONVENTION`,
`AURORA_SPR_POSITION_BASE`, `AURORA_SPR_FILE`. Original event bytes are copied unchanged.
