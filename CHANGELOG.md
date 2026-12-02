# Changelog

All notable changes. Versions follow [semantic versioning](https://semver.org/).

## [Unreleased]

## [0.5.0] – 2026-12-02
### Added
- Gates read from the saved FlowJo workspace (`.wsp`): found automatically, listed under
  *Background*, applied to the open file (polygon, rectangle/quadrant, ellipse, through parent gates).
  FlowJo's own count is shown when it differs.
- Synthetic example files in `examples/`; MIT license; contributing guide, issue templates,
  citation file; release workflow that attaches the JAR.
### Fixed
- Choosing a gate, or running from a gated population, now uses that gate's own X/Y axes instead
  of an ancestor gate's (often FSC/SSC).

## [0.4.0] – 2026-12-02
### Added
- Same-tube check: an SPR is verified against its own index-sort FCS before use on another file.
  An SPR from a different tube is refused. A tube's all-events file picks its own SPR automatically.
- Gated populations as background, from FlowJo (run on a gated population) or from an exported
  population FCS. Sorted cells outside the gate are drawn open or hidden.

## [0.3.0] – 2026-12-02
### Added
- Choose the SPR file, or a folder to search, when it isn't found. Folders are remembered.
- Wider automatic SPR search (subfolders, parent folder, remembered folders); renamed FCS files are
  matched by SEQUENCE.
- Hover a well to ring its cell; ← / → through sort order; pan; double-click to fit; swap axes.
- All events of a tube shown in grey behind sorted cells.
- CSV and PNG exports; settings remembered between sessions.
### Changed
- Much faster loading and transforms; loading off the FlowJo UI thread.
- FCS text with escaped delimiters is read and written correctly.

## [0.2.0]
- Resizable window and plate, FlowJo-style T-button axes (linear/log/logicle/arcsinh), zoom,
  well labels, FCS + wells export.

## [0.1.0]
- First version: hover a sorted cell to see its well.
