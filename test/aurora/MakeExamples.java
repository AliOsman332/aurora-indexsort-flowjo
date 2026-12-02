package aurora;

import java.io.File;
import java.util.Arrays;

/**
 * Writes the synthetic demo files in examples/ (no real data). Run: ./test.sh examples
 * Two "tubes", each with an all-events file, an index-sort file and its SPR, plus a FlowJo
 * workspace with gates for tube 1.
 */
public final class MakeExamples {
    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "examples");
        out.mkdirs();
        int[] inner = TestData.inner60();
        for (int tube = 1; tube <= 2; tube++) {
            float[][] all = TestData.tube(20000, 100 + tube);
            String base = "Demo_Tube" + tube;
            TestData.writeRows(new File(out, base + "_AllEvents.fcs"), all, '|', true);
            int n = tube == 1 ? 40 : 20;
            int[] picked = new int[n];
            for (int i = 0; i < n; i++) picked[i] = 250 + i * (19000 / n) + (i * 37) % 200;
            float[][] sorted = TestData.rows(all, picked);
            TestData.writeRows(new File(out, base + "_Plate.fcs"), sorted, '|', true);
            int[] wells = tube == 1 ? Arrays.copyOf(inner, 40) : Arrays.copyOfRange(inner, 40, 60);
            TestData.writeSpr(new File(out, base + "_Plate.SPR"), "C:\\CytekbioExport\\Experiments\\Demo\\" + base + "_Plate.fcs",
                    TestData.seqs(sorted), wells);
            if (tube == 1) {
                int nL = 0, nC = 0, nB = 0;
                for (float[] r : all) {
                    boolean l = TestData.inLymph(r[2], r[3]), c = l && r[5] >= 300 && r[6] < 2000;
                    if (l) nL++;
                    if (c) nC++;
                    if (c && Math.hypot(r[2] - 70000, r[3] - 30000) <= TestData.BLOB_R) nB++;
                }
                TestData.writeWsp(new File(out, "Demo.wsp"), "file:Demo_Tube1_AllEvents.fcs", "Demo_Tube1_AllEvents.fcs", all.length, nL, nC, nB);
            }
        }
        System.out.println("Wrote demo files to " + out.getAbsolutePath());
    }
}
