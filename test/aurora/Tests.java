package aurora;

import java.io.File;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Headless tests on synthetic Aurora-like data. Run with {@code ./test.sh}.
 * Optional system property {@code legacy.jar} points at the v0.2 JAR for a regression comparison.
 */
public final class Tests {
    static int passed, failed;

    static void check(boolean ok, String name) {
        if (ok) {
            passed++;
            System.out.println("PASS  " + name);
        } else {
            failed++;
            System.out.println("FAIL  " + name);
        }
    }

    static File dir(File root, String path) {
        File d = new File(root, path);
        d.mkdirs();
        return d;
    }

    static List<Object[]> scope(File fcs) {
        return SprLocator.automaticScope(fcs, Settings.sprFolders());
    }

    public static void main(String[] args) throws Exception {
        Settings.clearSprFolders();
        File root = Files.createTempDirectory("aurora-test").toFile();
        int[] inner = TestData.inner60();

        // --- Plate_001 (39 events) and Elute 2 (21 events) in one folder, like the real experiment
        File sort = dir(root, "Sort");
        File plate = new File(sort, "Plate_001.fcs"), elute = new File(sort, "Elute 2.fcs");
        long[] s1 = TestData.writeFcs(plate, 39, 0, 1, '|', true);
        long[] s2 = TestData.writeFcs(elute, 21, 0, 2, '/', true);
        int[] p1 = Arrays.copyOfRange(inner, 0, 39), p2 = Arrays.copyOfRange(inner, 39, 60);
        TestData.writeSpr(new File(sort, "Plate_001.SPR"), "C:\\CytekbioExport\\Experiments\\Sort\\Plate_001.fcs", s1, p1);
        TestData.writeSpr(new File(sort, "Elute 2.SPR"), "C:\\CytekbioExport\\Experiments\\Sort\\Elute 2.fcs", s2, p2);

        FcsFile f1 = FcsFile.read(plate);
        check(f1.eventCount == 39 && f1.parameterCount == 8 && f1.sequenceParameter == 1, "FCS read: dimensions and SEQUENCE");
        check(f1.keywords.get("$COM").equals("contains delimiter | inside a value"), "FCS read: escaped delimiter in TEXT value");
        check(f1.labels[5].equals("CD4 (BV650-A)"), "FCS read: stain labels");
        check(!f1.linear[5] && f1.linear[2], "FCS read: default linear/logicle per parameter");

        SprLocator.Result r1 = SprLocator.search(f1, scope(plate));
        check(r1.chosen != null && r1.chosen.spr.file.getName().equals("Plate_001.SPR"), "Locate: SPR next to FCS (two SPRs in folder)");
        SortData d1 = SortData.join(f1, r1.chosen.spr);
        check(d1.indexed.length == 39 && d1.sprMissing == 0, "Join: 39/39 matched");
        int first = d1.indexed[0];
        check(d1.well(first, 0).equals("B2") && d1.sortOrder[first] == 1, "Join: first sorted event -> B2, sort #1 (0 = A1)");
        check(d1.well(first, 1).equals("B1"), "Join: numbering 1 = A1 shifts wells");
        FcsFile f2 = FcsFile.read(elute);
        SprLocator.Result r2 = SprLocator.search(f2, scope(elute));
        check(r2.chosen != null && r2.chosen.spr.file.getName().equals("Elute 2.SPR"), "Locate: second run picks its own SPR");
        check(f2.delimiter == '/', "FCS read: '/' delimiter");

        // --- regression vs v0.2 (same mapping)
        String legacy = System.getProperty("legacy.jar");
        if (legacy != null && new File(legacy).isFile()) {
            File legacyDir = dir(root, "Legacy");
            File lf = new File(legacyDir, "Plate_001.fcs");
            TestData.escapedValue = false;
            long[] ls = TestData.writeFcs(lf, 39, 0, 1, '|', true);
            TestData.escapedValue = true;
            TestData.writeSpr(new File(legacyDir, "Plate_001.SPR"), "C:\\Plate_001.fcs", ls, p1);
            SortData dl = SortData.load(lf, new File(legacyDir, "Plate_001.SPR"));
            FcsFile fl = dl.fcs;
            try (URLClassLoader cl = new URLClassLoader(new URL[]{new File(legacy).toURI().toURL()}, null)) {
                Class<?> c = cl.loadClass("aurora.SortData");
                Object old = c.getMethod("load", File.class, File.class).invoke(null, lf, new File(legacyDir, "Plate_001.SPR"));
                long[] oldSeq = (long[]) field(c, "seq").get(old);
                int[] oldPos = (int[]) field(c, "positions").get(old);
                boolean same = oldSeq.length == dl.eventCount();
                for (int i = 0; same && i < oldSeq.length; i++)
                    same = oldSeq[i] == dl.sequence[i] && oldPos[i] == dl.positions[i];
                check(same, "Regression: v0.2 and v0.3 give identical event->position mapping");
                double[][] oldVals = (double[][]) field(c, "values").get(old);
                boolean vals = true;
                for (int i = 0; i < oldVals.length; i++)
                    for (int j = 0; j < oldVals[i].length; j++) vals &= (float) oldVals[i][j] == fl.values[j][i];
                check(vals, "Regression: v0.2 and v0.3 read identical parameter values");
            }
        } else System.out.println("SKIP  regression vs v0.2 (no -Dlegacy.jar)");

        // --- SPR kept in a sibling folder ("../SPR") is found via the parent folder
        File exp = dir(root, "Exp2");
        File fcsDir = dir(exp, "FCS"), sprDir = dir(exp, "SPR");
        File fcsB = new File(fcsDir, "Plate_002.fcs");
        long[] sB = TestData.writeFcs(fcsB, 30, 0, 3, '|', false);
        TestData.writeSpr(new File(sprDir, "Plate_002.SPR"), "D:\\Data\\Plate_002.fcs", sB, Arrays.copyOf(inner, 30));
        FcsFile fB = FcsFile.read(fcsB);
        SprLocator.Result rB = SprLocator.search(fB, scope(fcsB));
        check(rB.chosen != null, "Locate: SPR in sibling folder found automatically (big-endian FCS)");

        // --- SPR far away: not found automatically; found after the user picks that folder once
        File far = dir(root, "Elsewhere/deep/archive/SPRs"); // Elsewhere/deep is also within reach of the parent-folder scan
        File lone = dir(root, "Lonely/run");
        File fcsC = new File(lone, "Plate_003.fcs");
        long[] sC = TestData.writeFcs(fcsC, 12, 0, 4, '|', true);
        TestData.writeSpr(new File(far, "Plate_003.SPR"), "C:\\x\\Plate_003.fcs", sC, Arrays.copyOf(inner, 12));
        FcsFile fC = FcsFile.read(fcsC);
        SprLocator.Result rC = SprLocator.search(fC, scope(fcsC));
        check(rC.chosen == null && rC.candidates.isEmpty(), "Locate: distant SPR not found automatically (manual dialog would open)");
        List<Object[]> manual = new ArrayList<Object[]>();
        manual.add(new Object[]{new File(root, "Elsewhere"), 4});
        SprLocator.Result rC2 = SprLocator.search(fC, manual);
        check(rC2.chosen != null, "Locate: 'Search a folder…' finds SPR 3 levels down");
        Settings.rememberSprFolder(new File(root, "Elsewhere"));
        SprLocator.Result rC3 = SprLocator.search(fC, scope(fcsC));
        check(rC3.chosen != null, "Locate: remembered folder is searched automatically next time");
        Settings.clearSprFolders();

        // --- renamed FCS: found by SEQUENCE set
        File renamed = new File(sort, "renamed copy.fcs");
        Files.copy(plate.toPath(), renamed.toPath());
        FcsFile fR = FcsFile.read(renamed);
        SprLocator.Result rR = SprLocator.search(fR, scope(renamed));
        check(rR.chosen != null && !rR.chosen.nameMatches && rR.chosen.exact(), "Locate: renamed FCS matched by SEQUENCE values");

        // --- ambiguous: two different SPRs claim the same FCS
        File amb = dir(root, "Ambiguous");
        File fcsD = new File(amb, "Plate_004.fcs");
        long[] sD = TestData.writeFcs(fcsD, 10, 0, 5, '|', true);
        TestData.writeSpr(new File(amb, "Plate_004.SPR"), "C:\\Plate_004.fcs", sD, Arrays.copyOf(inner, 10));
        TestData.writeSpr(new File(amb, "Plate_004 (rerun).SPR"), "C:\\Plate_004.fcs", sD, Arrays.copyOfRange(inner, 10, 20));
        SprLocator.Result rD = SprLocator.search(FcsFile.read(fcsD), scope(fcsD));
        check(rD.chosen == null && rD.candidates.size() == 2, "Locate: two conflicting SPRs -> user is asked");
        // identical copy in a subfolder is not treated as a conflict
        File amb2 = dir(root, "Dupes");
        File fcsE = new File(amb2, "Plate_005.fcs");
        long[] sE = TestData.writeFcs(fcsE, 10, 0, 6, '|', true);
        TestData.writeSpr(new File(amb2, "Plate_005.SPR"), "C:\\Plate_005.fcs", sE, Arrays.copyOf(inner, 10));
        TestData.writeSpr(new File(dir(amb2, "backup"), "Plate_005.SPR"), "C:\\Plate_005.fcs", sE, Arrays.copyOf(inner, 10));
        check(SprLocator.search(FcsFile.read(fcsE), scope(fcsE)).chosen != null, "Locate: identical backup copy is not a conflict");

        // --- FCS with extra events that were not index-sorted
        File mixed = dir(root, "Mixed");
        File fcsM = new File(mixed, "AllEvents.fcs");
        long[] sM = TestData.writeFcs(fcsM, 25, 5000, 7, '|', true);
        TestData.writeSpr(new File(mixed, "AllEvents.SPR"), "C:\\AllEvents.fcs", sM, Arrays.copyOf(inner, 25));
        FcsFile fM = FcsFile.read(fcsM);
        SprLocator.Result rM = SprLocator.search(fM, scope(fcsM));
        SortData dM = rM.chosen == null ? null : SortData.join(fM, rM.chosen.spr);
        check(dM != null && dM.indexed.length == 25 && dM.eventCount() == 5025, "Join: FCS with 5000 non-sorted events (shown grey)");

        // --- wrong SPR is rejected
        boolean rejected = false;
        try {
            SortData.join(fM, SprFile.read(new File(sort, "Plate_001.SPR")));
        } catch (Exception e) {
            rejected = e.getMessage().contains("different sort");
        }
        check(rejected, "Join: SPR from another sort is rejected");

        // --- FCS + wells export
        File out = new File(root, "Plate_001_Wells.fcs");
        Exports.wellFcs(d1, 0, out);
        FcsFile fx = FcsFile.read(out);
        boolean same = fx.eventCount == f1.eventCount && fx.parameterCount == f1.parameterCount + 3;
        for (int j = 0; same && j < f1.parameterCount; j++)
            for (int i = 0; i < f1.eventCount; i++) same &= Float.floatToIntBits(fx.values[j][i]) == Float.floatToIntBits(f1.values[j][i]);
        check(same, "Export FCS: original values preserved bit-for-bit");
        byte[] ob = TestData.bytes(plate), nb = TestData.bytes(out);
        boolean bytesSame = true;
        int p = f1.parameterCount;
        for (int i = 0; i < f1.eventCount; i++)
            bytesSame &= Arrays.equals(TestData.slice(ob, f1.dataStart + 4L * p * i, 4 * p), TestData.slice(nb, fx.dataStart + 4L * (p + 3) * i, 4 * p));
        check(bytesSame, "Export FCS: original event bytes copied unchanged");
        int wid = fx.parameter("WELL_ID"), wr = fx.parameter("WELL_ROW"), wc = fx.parameter("WELL_COLUMN");
        check(fx.values[wid][first] == 14 && fx.values[wr][first] == 2 && fx.values[wc][first] == 2, "Export FCS: B2 -> WELL_ID 14, row 2, column 2");
        check(fx.keywords.get("$COM").equals(f1.keywords.get("$COM")), "Export FCS: escaped delimiter round-trips");
        boolean noOverwrite = false;
        try {
            Exports.wellFcs(d1, 0, out);
        } catch (java.nio.file.FileAlreadyExistsException e) {
            noOverwrite = out.length() > 0;
        }
        check(noOverwrite, "Export FCS: refuses to overwrite an existing file");
        File outM = new File(root, "AllEvents_Wells.fcs");
        Exports.wellFcs(dM, 0, outM);
        FcsFile fxM = FcsFile.read(outM);
        int zeros = 0;
        for (float v : fxM.values[fxM.parameter("WELL_ID")]) if (v == 0) zeros++;
        check(zeros == 5000, "Export FCS: non-sorted events get WELL_ID 0");

        // --- CSV
        File csv = new File(root, "Plate_001_Wells.csv");
        Exports.csvTable(d1, 0, csv);
        List<String> lines = Files.readAllLines(csv.toPath());
        check(lines.size() == 40 && lines.get(1).startsWith("1,B2,B,2,13,"), "Export CSV: header + 39 rows in sort order");

        // --- Axis
        Axis ax = new Axis(f1, 5);
        boolean round = true;
        for (double v : new double[]{-500, -10, 0, 1, 100, 1e4, 1e5, 4e6}) round &= Math.abs(ax.inv(ax.tr(v)) - v) <= 1e-6 * Math.max(1, Math.abs(v));
        check(round, "Axis: logicle forward/inverse round trip");
        Axis.Logicle lg = new Axis.Logicle(262144, 4.5, 0.5, 0);
        double worst = 0;
        java.util.Random rr = new java.util.Random(9);
        for (int i = 0; i < 200000; i++) {
            double v = (rr.nextDouble() * 2 - 1) * Math.pow(10, rr.nextDouble() * 6.5 - 1);
            worst = Math.max(worst, Math.abs(lg.scale(v) - lg.bisect(v)));
        }
        check(worst < 1e-12, "Axis: fast logicle equals v0.2 bisection (max diff " + worst + ")");
        double[] t1 = ax.transformed();
        ax.zoom(0.5, 0.5);
        check(ax.transformed() == t1, "Axis: zoom reuses cached transform");
        ax.mode = Axis.Mode.ASINH;
        check(ax.transformed() != t1, "Axis: transform change recomputes cache");

        // --- plugin URI handling
        File spaced = new File(sort, "Elute 2.fcs");
        check(spaced.equals(AuroraIndexSortPlugin.sampleFile(spaced.toURI().toString())), "Plugin: file: URI with spaces");
        check(spaced.equals(AuroraIndexSortPlugin.sampleFile(spaced.getPath())), "Plugin: plain path");
        check(spaced.getAbsoluteFile().equals(AuroraIndexSortPlugin.sampleFile(spaced.getAbsolutePath().replace(" ", "%20")).getAbsoluteFile()), "Plugin: %-encoded path");
        check(AuroraIndexSortPlugin.sampleFile(null) == null, "Plugin: missing URI -> chooser");

        // --- v0.4: same-tube check for parent files (all events) ---------------------------------
        File tubes = dir(root, "Tubes");
        float[][] tube1 = TestData.tube(20000, 11), tube2 = TestData.tube(20000, 12);
        File parent1 = new File(tubes, "Tube1.fcs"), parent2 = new File(tubes, "Tube2.fcs");
        TestData.writeRows(parent1, tube1, '|', true);
        TestData.writeRows(parent2, tube2, '|', true);
        java.util.Random pick = new java.util.Random(3);
        int[] w1 = new int[30], w2 = new int[30];
        for (int i = 0; i < 30; i++) {
            w1[i] = 500 + i * 600 + pick.nextInt(500);
            w2[i] = 300 + i * 600 + pick.nextInt(500);
        }
        float[][] sort1 = TestData.rows(tube1, w1), sort2 = TestData.rows(tube2, w2);
        TestData.writeRows(new File(tubes, "Tube1_Plate.fcs"), sort1, '|', true);
        TestData.writeRows(new File(tubes, "Tube2_Plate.fcs"), sort2, '|', true);
        File spr1 = new File(tubes, "Tube1_Plate.SPR"), spr2 = new File(tubes, "Tube2_Plate.SPR");
        TestData.writeSpr(spr1, "C:\\Exp\\Tube1_Plate.fcs", TestData.seqs(sort1), Arrays.copyOf(inner, 30));
        TestData.writeSpr(spr2, "C:\\Exp\\Tube2_Plate.fcs", TestData.seqs(sort2), Arrays.copyOfRange(inner, 30, 60));
        FcsFile fp1 = FcsFile.read(parent1), fp2 = FcsFile.read(parent2);
        SprLocator.Candidate wrong = new SprLocator.Candidate(SprFile.read(spr1), fp2);
        check(wrong.complete(), "Tube check: tube 1 SPR 'matches' every SEQUENCE of tube 2's parent (the v0.3 problem)");
        check(TubeCheck.check(fp2, SprFile.read(spr1)).status == TubeCheck.Status.MISMATCH, "Tube check: tube 1 SPR on tube 2 parent is refused");
        check(TubeCheck.check(fp1, SprFile.read(spr1)).status == TubeCheck.Status.VERIFIED, "Tube check: tube 1 SPR on tube 1 parent is verified");
        check(TubeCheck.check(FcsFile.read(new File(tubes, "Tube1_Plate.fcs")), SprFile.read(spr1)).status == TubeCheck.Status.VERIFIED,
                "Tube check: SPR on its own sort FCS is verified");
        SprLocator.Result rt1 = SprLocator.search(fp1, scope(parent1)), rt2 = SprLocator.search(fp2, scope(parent2));
        check(rt1.chosen != null && rt1.chosen.spr.file.equals(spr1), "Locate: tube 1 parent picks tube 1 SPR automatically");
        check(rt2.chosen != null && rt2.chosen.spr.file.equals(spr2), "Locate: tube 2 parent picks tube 2 SPR automatically");
        boolean flagged = false;
        for (SprLocator.Candidate c : rt2.candidates) if (c.spr.file.equals(spr1)) flagged = c.status() == TubeCheck.Status.MISMATCH;
        check(flagged, "Locate: tube 1 SPR is listed as DIFFERENT TUBE for tube 2");
        File iso = dir(root, "Isolated/run");
        File isoParent = new File(iso, "Tube1.fcs");
        Files.copy(parent1.toPath(), isoParent.toPath());
        Files.copy(spr1.toPath(), new File(iso, "Tube1_Plate.SPR").toPath());
        FcsFile fiso = FcsFile.read(isoParent);
        check(TubeCheck.check(fiso, SprFile.read(new File(iso, "Tube1_Plate.SPR"))).status == TubeCheck.Status.UNVERIFIED,
                "Tube check: without the sort FCS the SPR is 'not verified'");
        check(SprLocator.search(fiso, scope(isoParent)).chosen == null, "Locate: unverified SPR is not used automatically");
        check(TubeCheck.check(fiso, SprFile.read(new File(iso, "Tube1_Plate.SPR")), new File(tubes, "Tube1_Plate.fcs")).status
                == TubeCheck.Status.VERIFIED, "Tube check: 'Locate sort FCS…' verifies it");

        // --- v0.4: gated population exported from FlowJo ------------------------------------------
        List<Integer> lymph = new ArrayList<Integer>();
        for (int i = 0; i < tube1.length; i++) if (tube1[i][2] > 70000 && tube1[i][3] < 30000) lymph.add(i);
        int[] li = new int[lymph.size()];
        for (int i = 0; i < li.length; i++) li[i] = lymph.get(i);
        File popFile = new File(tubes, "Tube1_Lymphocytes.fcs");
        TestData.writeRows(popFile, TestData.rows(tube1, li), '/', false);
        Population pop = Population.fromFile(fp1, popFile, null);
        boolean members = pop.count == li.length;
        for (int i : li) members &= pop.member[i];
        check(members && pop.name.equals("Tube1_Lymphocytes"), "Population: exported gate maps to parent events by SEQUENCE (" + pop.count + " events)");
        boolean popRefused = false;
        try {
            Population.fromFile(fp2, popFile, null);
        } catch (Exception e) {
            popRefused = e.getMessage().contains("another tube");
        }
        check(popRefused, "Population: a gate exported from tube 1 is refused on tube 2");

        // --- v0.4: FlowJo population query
        String gml = "<Population name=\"Lymphocytes\"><Gate><gating:PolygonGate gating:id=\"g1\">"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"FSC-A\"/></gating:dimension>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"SSC-A\"/></gating:dimension>"
                + "<gating:vertex/></gating:PolygonGate></Gate></Population>";
        FlowJoQuery q = FlowJoQuery.parse(gml);
        check(q.gated && "Lymphocytes".equals(q.population) && q.axes != null && q.axes[0].equals("FSC-A") && q.axes[1].equals("SSC-A"),
                "FlowJo query: gate, population name and X/Y axes read");
        Object fake = new Object() {
            public String toString() {
                return "<Sample uri=\"file:/x.fcs\"/>";
            }
        };
        check(!FlowJoQuery.parse(FlowJoQuery.xmlOf(fake)).gated, "FlowJo query: ungated sample -> whole-sample viewer");
        check(!FlowJoQuery.parse("not xml").gated, "FlowJo query: unreadable query -> whole-sample viewer");

        // --- v0.5: gates read from a FlowJo workspace --------------------------------------------
        int nL = 0, nC = 0, nB = 0;
        boolean[] expL = new boolean[tube1.length], expC = new boolean[tube1.length], expB = new boolean[tube1.length];
        for (int i = 0; i < tube1.length; i++) {
            float[] r = tube1[i];
            expL[i] = TestData.inLymph(r[2], r[3]);
            expC[i] = expL[i] && r[5] >= 300 && r[6] < 2000;
            expB[i] = expC[i] && Math.hypot(r[2] - 70000, r[3] - 30000) <= TestData.BLOB_R;
            if (expL[i]) nL++;
            if (expC[i]) nC++;
            if (expB[i]) nB++;
        }
        File wspFile = new File(tubes, "Experiment.wsp");
        TestData.writeWsp(wspFile, parent1, tube1.length, nL, nC, nB);
        Workspace ws = Workspace.read(wspFile);
        Workspace.Sample smp = ws.sampleFor(parent1);
        check(smp != null && smp.all().size() == 4, "Workspace: sample found, 4 populations listed");
        check(Workspace.findFor(parent1).contains(wspFile.getAbsoluteFile()) || Workspace.findFor(parent1).contains(wspFile), "Workspace: found automatically next to the FCS");
        check(Workspace.findFor(parent2).isEmpty(), "Workspace: not offered for a file it doesn't contain");
        Workspace.Pop wpL = smp.all().get(0), wpC = smp.all().get(1), wpB = smp.all().get(2), wpN = smp.all().get(3);
        Population pl = Workspace.population(fp1, smp, wpL, wspFile), pc = Workspace.population(fp1, smp, wpC, wspFile),
                pb = Workspace.population(fp1, smp, wpB, wspFile);
        check(Arrays.equals(pl.member, expL) && pl.count == pl.flowJoCount, "Workspace gate: polygon (Lymphocytes) = exact (" + pl.count + ")");
        check(Arrays.equals(pc.member, expC) && pc.count == pc.flowJoCount, "Workspace gate: rectangle on biex axes, nested (CD4+) = exact (" + pc.count + ")");
        check(Arrays.equals(pb.member, expB) && pb.count == pb.flowJoCount, "Workspace gate: ellipse (Blob) = exact (" + pb.count + ")");
        check(pc.gateAxes != null && pc.gateAxes[0].equals("BV650-A") && pc.gateAxes[1].equals("FITC-A"), "Workspace gate: CD4+ axes are BV650-A vs FITC-A ('Comp-' removed)");
        check(!wpN.usable(), "Workspace: Boolean gate listed as not applicable");
        File moved = dir(root, "Moved");
        File movedFcs = new File(moved, "Tube1.fcs");
        Files.copy(parent1.toPath(), movedFcs.toPath());
        check(ws.sampleFor(movedFcs) != null, "Workspace: sample matched by file name after the FCS moved");
        // FlowJo route: exported CD4+ population is matched to the workspace gate → its axes
        List<Integer> cd4 = new ArrayList<Integer>();
        for (int i = 0; i < expC.length; i++) if (expC[i]) cd4.add(i);
        int[] ci = new int[cd4.size()];
        for (int i = 0; i < ci.length; i++) ci[i] = cd4.get(i);
        File cd4File = new File(tubes, "export_CD4.fcs");
        TestData.writeRows(cd4File, TestData.rows(tube1, ci), '|', true);
        Population exported = Population.fromFile(fp1, cd4File, "CD4+");
        Workspace.Pop matched = Viewer.matchPopulation(smp, exported);
        check(matched == wpC && matched.axes()[0].equals("BV650-A"), "Gate axes: population from FlowJo matched to CD4+ gate in the workspace");
        // query with the target nested under its ancestor gates
        String nested = "<Population name=\"Lymphocytes\"><Gate><gating:PolygonGate>" + "<gating:dimension><data-type:fcs-dimension data-type:name=\"FSC-A\"/></gating:dimension>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"SSC-A\"/></gating:dimension></gating:PolygonGate></Gate>"
                + "<Subpopulations><Population name=\"CD4+\"><Gate><gating:RectangleGate>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"BV650-A\"/></gating:dimension>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"FITC-A\"/></gating:dimension></gating:RectangleGate></Gate></Population></Subpopulations></Population>";
        FlowJoQuery nq = FlowJoQuery.parse(nested);
        check("CD4+".equals(nq.population) && nq.axes != null && nq.axes[0].equals("BV650-A"), "FlowJo query: target gate's axes, not the parent's FSC/SSC");
        String flat = "<Query><Population name=\"CD4+\" depth=\"2\"><Gate><gating:RectangleGate>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"BV650-A\"/></gating:dimension>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"FITC-A\"/></gating:dimension></gating:RectangleGate></Gate></Population>"
                + "<Population name=\"Lymphocytes\"><Gate><gating:PolygonGate>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"FSC-A\"/></gating:dimension>"
                + "<gating:dimension><data-type:fcs-dimension data-type:name=\"SSC-A\"/></gating:dimension></gating:PolygonGate></Gate></Population></Query>";
        FlowJoQuery fq = FlowJoQuery.parse(flat);
        check(fq.gated, "FlowJo query: flat ancestor list still recognised as gated (axes then come from the workspace match)");

        // --- performance: 1,000,000 events x 8 parameters
        File big = new File(root, "Big.fcs");
        long[] sBig = TestData.writeFcs(big, 96, 999_904, 8, '|', true);
        TestData.writeSpr(new File(root, "Big.SPR"), "C:\\Big.fcs", sBig, fill96());
        long t0 = System.nanoTime();
        FcsFile fBig = FcsFile.read(big);
        long t1n = System.nanoTime();
        Axis bx = new Axis(fBig, 5);
        bx.transformed();
        long t2 = System.nanoTime();
        System.out.printf("INFO  1M-event FCS read in %d ms; logicle transform of 1M events in %d ms (cached afterwards)%n",
                (t1n - t0) / 1_000_000, (t2 - t1n) / 1_000_000);
        check(SortData.join(fBig, SprFile.read(new File(root, "Big.SPR"))).indexed.length == 96, "Performance: 1M-event file loads and joins");

        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed");
        System.out.println("Test data: " + root);
        if (failed > 0) System.exit(1);
    }

    static int[] fill96() {
        int[] p = new int[96];
        for (int i = 0; i < 96; i++) p[i] = i;
        return p;
    }

    static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
