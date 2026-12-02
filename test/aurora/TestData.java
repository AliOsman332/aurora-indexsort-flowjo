package aurora;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Writes synthetic Aurora-CS-like FCS 3.1 + SPR pairs for tests. The layout mirrors what the v0.2
 * conversation found in real files: an FCS with a SEQUENCE parameter and an XML SPR whose
 * SortLocationResult/DataIndices/int values are SEQUENCE values and Position is a zero-based well.
 */
final class TestData {
    /** When false, no keyword value contains the delimiter (v0.2 could not read escaped delimiters). */
    static boolean escapedValue = true;
    static final String[] NAMES = {"Time", "SEQUENCE", "FSC-A", "SSC-A", "BV421-A", "BV650-A", "FITC-A", "PE-A"};
    static final String[] STAINS = {null, null, null, null, "CCR7", "CD4", "CD8", "S313"};

    /** Inner-60-well layout B2..G11 (zero-based positions), like the real Plate_001 sort. */
    static int[] inner60() {
        int[] p = new int[60];
        int k = 0;
        for (int r = 1; r <= 6; r++) for (int c = 1; c <= 10; c++) p[k++] = r * 12 + c;
        return p;
    }

    /**
     * Writes an FCS with {@code sorted.length + extra} events. The first {@code sorted.length}
     * SEQUENCE values are returned; extra events get other SEQUENCE values (not index-sorted).
     */
    static long[] writeFcs(File f, int sorted, int extra, long seed, char delim, boolean little) throws IOException {
        Random rnd = new Random(seed);
        int n = sorted + extra, p = NAMES.length;
        long[] seq = new long[sorted];
        float[][] v = new float[n][p];
        long s = 18000 + rnd.nextInt(500);
        int extraLeft = extra, sortedLeft = sorted, k = 0;
        for (int i = 0; i < n; i++) {
            s += 1 + rnd.nextInt(Math.max(1, Math.min(3000, 15_000_000 / n))); // SEQUENCE must stay below 2^24 (float32)
            boolean isSorted = sortedLeft > 0 && (extraLeft == 0 || rnd.nextInt(n) < sorted);
            if (isSorted) {
                seq[k++] = s;
                sortedLeft--;
            } else extraLeft--;
            v[i][0] = i * 0.37f;
            v[i][1] = s;
            v[i][2] = 40000 + rnd.nextInt(60000);
            v[i][3] = 10000 + rnd.nextInt(40000);
            for (int j = 4; j < p; j++) v[i][j] = (float) (Math.exp(rnd.nextGaussian() * 2 + 6) * (rnd.nextInt(5) == 0 ? -0.2 : 1));
        }
        writeRows(f, v, delim, little);
        return seq;
    }

    /** A whole acquisition ("parent" file): SEQUENCE 1..n consecutive, random measurements. */
    static float[][] tube(int n, long seed) {
        Random rnd = new Random(seed);
        int p = NAMES.length;
        float[][] v = new float[n][p];
        for (int i = 0; i < n; i++) {
            v[i][0] = i * 0.37f;
            v[i][1] = i + 1;
            v[i][2] = 40000 + rnd.nextInt(60000);
            v[i][3] = 10000 + rnd.nextInt(40000);
            for (int j = 4; j < p; j++) v[i][j] = (float) (Math.exp(rnd.nextGaussian() * 2 + 6) * (rnd.nextInt(5) == 0 ? -0.2 : 1));
        }
        return v;
    }

    static float[][] rows(float[][] all, int[] which) {
        float[][] out = new float[which.length][];
        for (int i = 0; i < which.length; i++) out[i] = all[which[i]];
        return out;
    }

    static long[] seqs(float[][] rows) {
        long[] s = new long[rows.length];
        for (int i = 0; i < s.length; i++) s[i] = (long) rows[i][1];
        return s;
    }

    static void writeRows(File f, float[][] v, char delim, boolean little) throws IOException {
        int n = v.length, p = NAMES.length;
        Map<String, String> k2 = new LinkedHashMap<String, String>();
        k2.put("$BEGINANALYSIS", "0");
        k2.put("$ENDANALYSIS", "0");
        k2.put("$BEGINSTEXT", "0");
        k2.put("$ENDSTEXT", "0");
        k2.put("$BEGINDATA", "000000000000");
        k2.put("$ENDDATA", "000000000000");
        k2.put("$BYTEORD", little ? "1,2,3,4" : "4,3,2,1");
        k2.put("$DATATYPE", "F");
        k2.put("$MODE", "L");
        k2.put("$NEXTDATA", "0");
        k2.put("$PAR", "" + p);
        k2.put("$TOT", "" + n);
        k2.put("$CYT", "Aurora CS");
        k2.put("$FIL", f.getName());
        k2.put("TUBENAME", f.getName().replaceFirst("\\.fcs$", ""));
        k2.put("GUID", "00000000-0000-0000-0000-000000000001");
        k2.put("$COM", escapedValue ? "contains delimiter " + delim + " inside a value" : "plain comment");
        for (int j = 0; j < p; j++) {
            String pre = "$P" + (j + 1);
            k2.put(pre + "N", NAMES[j]);
            if (STAINS[j] != null) k2.put(pre + "S", STAINS[j]);
            k2.put(pre + "B", "32");
            k2.put(pre + "E", "0,0");
            k2.put(pre + "R", j < 2 ? "16777216" : "4194304");
            k2.put("P" + (j + 1) + "DISPLAY", j < 4 ? "LIN" : "LOG");
        }
        byte[] text = Exports.text(k2, delim);
        long ds = 58 + text.length, de = ds + 4L * p * n - 1;
        k2.put("$BEGINDATA", String.format(Locale.ROOT, "%012d", ds));
        k2.put("$ENDDATA", String.format(Locale.ROOT, "%012d", de));
        text = Exports.text(k2, delim);
        String header = String.format(Locale.ROOT, "%-6s    %8d%8d%8d%8d%8d%8d", "FCS3.1", 58, ds - 1, ds, de, 0, 0);
        ByteBuffer b = ByteBuffer.allocate(4 * p * n).order(little ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        for (float[] row : v) for (float x : row) b.putFloat(x);
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(header.getBytes(StandardCharsets.US_ASCII));
            out.write(text);
            out.write(b.array());
            out.write("00000000".getBytes(StandardCharsets.US_ASCII));
        }
    }

    static void writeSpr(File f, String fcsWindowsPath, long[] seq, int[] positions) throws IOException {
        StringBuilder x = new StringBuilder();
        x.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        x.append("<SortResult xmlns:i=\"http://www.w3.org/2001/XMLSchema-instance\" xmlns=\"http://schemas.datacontract.org/2004/07/Cytek.Sort\">\n");
        x.append("  <FcsFileInfo>\n    <Path>").append(fcsWindowsPath).append("</Path>\n  </FcsFileInfo>\n");
        x.append("  <SortLocationResults>\n");
        for (int i = 0; i < seq.length; i++) {
            x.append("    <SortLocationResult>\n      <DataIndices xmlns:a=\"http://schemas.microsoft.com/2003/10/Serialization/Arrays\">\n");
            x.append("        <a:int>").append(seq[i]).append("</a:int>\n      </DataIndices>\n");
            x.append("      <Position>").append(positions[i]).append("</Position>\n    </SortLocationResult>\n");
        }
        x.append("  </SortLocationResults>\n</SortResult>\n");
        Files.write(f.toPath(), x.toString().getBytes(StandardCharsets.UTF_8));
    }

    static byte[] bytes(File f) throws IOException {
        return Files.readAllBytes(f.toPath());
    }

    static byte[] slice(byte[] b, long from, int len) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(b, (int) from, len);
        return o.toByteArray();
    }
}
