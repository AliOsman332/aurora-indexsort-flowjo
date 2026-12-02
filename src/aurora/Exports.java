package aurora;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** File exports: FCS with appended well channels, and a CSV event-to-well table. Never overwrites. */
final class Exports {
    static final String[] WELL_CHANNELS = {"WELL_ID", "WELL_ROW", "WELL_COLUMN"};

    static byte[] text(Map<String, String> k, char sep) {
        StringBuilder s = new StringBuilder().append(sep);
        for (Map.Entry<String, String> e : k.entrySet())
            s.append(FcsFile.escape(e.getKey(), sep)).append(sep).append(FcsFile.escape(e.getValue(), sep)).append(sep);
        return s.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static OutputStream createNew(File dst) throws IOException {
        return Files.newOutputStream(dst.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    /**
     * Writes a new FCS with WELL_ID (1=A1 … 96=H12), WELL_ROW (1–8) and WELL_COLUMN (1–12) appended.
     * Events that were not index-sorted get 0 in all three. The original event bytes are copied
     * unchanged.
     */
    static void wellFcs(SortData d, int base, File dst) throws IOException {
        FcsFile f = d.fcs;
        int p = f.parameterCount;
        FcsFile.require(f.dataType == 'F', "Export supports 32-bit float FCS only");
        for (int e : d.indexed)
            FcsFile.require(d.wellIndex(e, base) >= 0, "SPR position " + d.positions[e] + " is not a valid well with numbering " + base + " = A1");
        for (String n : WELL_CHANNELS) FcsFile.require(f.parameter(n) < 0, "File already has a " + n + " channel");
        Map<String, String> k = new LinkedHashMap<String, String>(f.keywords);
        for (String z : new String[]{"$BEGINANALYSIS", "$ENDANALYSIS", "$BEGINSTEXT", "$ENDSTEXT", "$NEXTDATA"}) {
            String v = FcsFile.get(k, z);
            FcsFile.require(v == null || v.isEmpty() || Long.parseLong(v) == 0, "FCS files with extra segments (" + z + ") are not supported for export");
        }
        char sep = f.delimiter;
        k.put("$PAR", "" + (p + 3));
        k.put("$FIL", dst.getName());
        if (k.containsKey("GUID")) k.put("GUID", UUID.randomUUID().toString());
        if (k.containsKey("TUBENAME")) k.put("TUBENAME", k.get("TUBENAME") + " (well indexed)");
        int[] ranges = {97, 9, 13};
        for (int j = 0; j < 3; j++) {
            int n = p + j + 1;
            String pre = "$P" + n;
            k.put(pre + "N", WELL_CHANNELS[j]);
            k.put(pre + "S", WELL_CHANNELS[j]);
            k.put(pre + "B", "32");
            k.put(pre + "E", "0,0");
            k.put(pre + "R", "" + ranges[j]);
            k.put("P" + n + "DISPLAY", "LIN");
        }
        k.put("AURORA_WELL_ID_CONVENTION", "1=A1; 12=A12; 13=B1; row-major; 0=not index-sorted");
        k.put("AURORA_SPR_POSITION_BASE", "" + base);
        k.put("AURORA_SPR_FILE", d.spr.file.getName());
        k.put("$BEGINDATA", "000000000000");
        k.put("$ENDDATA", "000000000000");
        byte[] outText = text(k, sep);
        long ds = FcsFile.HEADER_LENGTH + outText.length;
        long de = ds + 4L * (p + 3) * f.eventCount - 1;
        k.put("$BEGINDATA", String.format(Locale.ROOT, "%012d", ds));
        k.put("$ENDDATA", String.format(Locale.ROOT, "%012d", de));
        outText = text(k, sep);
        FcsFile.require(ds == FcsFile.HEADER_LENGTH + outText.length, "Unexpected TEXT length change");
        // Offsets above 99,999,999 don't fit the 8-character header fields; FCS 3.1 then uses 0 and the keywords.
        boolean fits = de <= 99_999_999L;
        String header = String.format(Locale.ROOT, "%-6s    %8d%8d%8d%8d%8d%8d", f.version, FcsFile.HEADER_LENGTH, ds - 1,
                fits ? ds : 0, fits ? de : 0, 0, 0);
        boolean created = false;
        Path path = dst.toPath();
        try (RandomAccessFile in = new RandomAccessFile(f.file, "r")) {
            OutputStream raw = createNew(dst);
            created = true;
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(raw, 1 << 16))) {
                out.write(header.getBytes(StandardCharsets.US_ASCII));
                out.write(outText);
                in.seek(f.dataStart);
                byte[] ev = new byte[p * 4];
                for (int i = 0; i < f.eventCount; i++) {
                    in.readFully(ev);
                    out.write(ev);
                    int q = d.wellIndex(i, base);
                    int[] vals = q < 0 ? new int[]{0, 0, 0} : new int[]{q + 1, q / 12 + 1, q % 12 + 1};
                    for (int val : vals) {
                        int bits = Float.floatToIntBits(val);
                        out.writeInt(f.littleEndian ? Integer.reverseBytes(bits) : bits);
                    }
                }
                out.write("00000000".getBytes(StandardCharsets.US_ASCII)); // CRC not calculated
            }
        } catch (IOException | RuntimeException e) {
            if (created) Files.deleteIfExists(path);
            throw e;
        }
    }

    static String csv(String s) {
        return s.matches(".*[\",\\n\\r].*") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    /** One row per index-sorted event in sort order, with every raw parameter value. */
    static void csvTable(SortData d, int base, File dst) throws IOException {
        FcsFile f = d.fcs;
        OutputStream raw = createNew(dst); // fails if the file exists
        try (Writer w = new BufferedWriter(new OutputStreamWriter(raw, StandardCharsets.UTF_8))) {
            w.write("Sort_Order,Well,Row,Column,SPR_Position,FCS_Event,SEQUENCE");
            for (int j = 0; j < f.parameterCount; j++) w.write("," + csv(f.labels[j]));
            w.write("\n");
            for (int e : d.indexed) {
                int q = d.wellIndex(e, base);
                w.write(d.sortOrder[e] + "," + d.well(e, base) + "," + (q < 0 ? "" : "" + (char) ('A' + q / 12)) + ","
                        + (q < 0 ? "" : "" + (q % 12 + 1)) + "," + d.positions[e] + "," + (e + 1) + "," + d.sequence[e]);
                for (int j = 0; j < f.parameterCount; j++) w.write("," + f.values[j][e]);
                w.write("\n");
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(dst.toPath());
            throw e;
        }
    }
}
