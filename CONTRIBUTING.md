# Contributing

Thanks for helping! Bug reports from real instruments and files are the most useful contribution.

## Reporting a problem

Open an [issue](../../issues/new/choose) and include:

- plugin version (title bar of the viewer), FlowJo version, SpectroFlo CS version, operating system;
- what you did, what you expected, and what happened (screenshots help);
- for FlowJo-route problems, the file `aurora-indexsort-last-query.xml` from your system temp folder.

**Don't attach patient or unpublished data.** If a file is needed to reproduce the problem, share a
small, non-sensitive one, or describe its structure (an `.SPR` is XML and can be shared with
sequence numbers changed).

## Changing the code

1. Fork, create a branch, make the change.
2. `./test.sh` must pass. Run `xvfb-run ./test.sh gui` (or `./test.sh gui` on a desktop) for UI changes.
3. Add a test for the behaviour you changed. Test data is generated in `test/aurora/TestData.java`;
   never commit real experiment files.
4. Keep the code Java 8 compatible (`build.sh` compiles with `--release 8`). Don't add runtime
   dependencies: the plugin is a single JAR loaded into FlowJo.
5. Add a line under *Unreleased* in `CHANGELOG.md` and open a pull request.

## Releasing (maintainers)

1. Bump `VERSION` in `src/aurora/Viewer.java`, the version in `CITATION.cff`, and the changelog.
2. Push to `main`, then create a GitHub release with tag `vX.Y.Z`. The *release* workflow builds,
   tests and attaches `AuroraIndexSortViewer.jar`.
