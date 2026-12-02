package aurora;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal, strict reader for list-mode FCS 3.x files as written by the Cytek Aurora CS.
 *
 * <p>Values are stored column-major ({@code values[parameter][event]}) as floats, which halves
 * memory compared with the v0.2 {@code double[event][parameter]} layout and lets the axis
 * transforms cache one array per parameter. The DATA segment is read with one bulk read rather
 * than one {@code readInt()} system call per value.
 */
final class FcsFile {
    static final int HEADER_LENGTH = 58;

    final File file;
    final String version;
    final char delimiter;
    /** All TEXT keywords, upper-cased keys, original order. */
    final Map<String, String> keywords;
    final long textStart, textEnd, dataStart, dataEnd;
    final boolean littleEndian;
    final char dataType;
    final int parameterCount, eventCount;
    final String[] names, labels;
    final double[] ranges;
    final boolean[] linear;
    final float[][] values;
    final int sequenceParameter;

    private FcsFile(File file, String version, char delimiter, Map<String, String> keywords,
                    long textStart, long textEnd, long dataStart, long dataEnd, boolean littleEndian,
                    char dataType, String[] names, String[] labels, double[] ranges, boolean[] linear,
                    float[][] values, int sequenceParameter) {
        this.file = file;
        this.version = version;
        this.delimiter = delimiter;
        this.keywords = keywords;
        this.textStart = textStart;
        this.textEnd = textEnd;
        this.dataStart = dataStart;
        this.dataEnd = dataEnd;
        this.littleEndian = littleEndian;
        this.dataType = dataType;
        this.parameterCount = names.length;
        this.eventCount = values.length == 0 ? 0 : values[0].length;
        this.names = names;
        this.labels = labels;
        this.ranges = ranges;
        this.linear = linear;
        this.values = values;
        this.sequenceParameter = sequenceParameter;
    }

    static void require(boolean ok, String message) throws IOException {
        if (!ok) throw new IOException(message);
    }

    static String ascii(byte[] b, int from, int to) {
        return new String(b, from, to - from, StandardCharsets.US_ASCII).trim();
    }

    static long headerOffset(byte[] header, int from) {
        String s = ascii(header, from, from + 8);
        return s.isEmpty() ? 0 : Long.parseLong(s);
    }

    /**
     * Splits an FCS TEXT segment into alternating keyword/value tokens. A doubled delimiter inside
     * a keyword or value is an escaped literal delimiter (FCS 3.1 section 3.2.9). v0.2 rejected
     * such files outright.
     */
    static List<String> splitText(String text) throws IOException {
        require(text.length() > 1, "Empty FCS TEXT segment");
        char d = text.charAt(0);
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == d) {
                if (i + 1 < text.length() && text.charAt(i + 1) == d) {
                    cur.append(d);
                    i++;
                } else {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** Escapes a keyword or value for writing: doubles the delimiter. */
    static String escape(String s, char delimiter) {
        String d = String.valueOf(delimiter);
        return s.replace(d, d + d);
    }

    static Map<String, String> parseKeywords(String text) throws IOException {
        List<String> tokens = splitText(text);
        Map<String, String> k = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < tokens.size(); i += 2) {
            String key = tokens.get(i);
            require(!key.isEmpty(), "Malformed FCS TEXT segment (empty keyword)");
            k.put(key.toUpperCase(Locale.ROOT), tokens.get(i + 1));
        }
        return k;
    }

    static String get(Map<String, String> k, String key) {
        String v = k.get(key);
        return v == null ? null : v.trim();
    }

    static FcsFile read(File f) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            long length = in.length();
            require(length > HEADER_LENGTH, "Not an FCS file: " + f.getName());
            byte[] h = new byte[HEADER_LENGTH];
            in.readFully(h);
            String version = ascii(h, 0, 6);
            require(version.startsWith("FCS3"), "Only FCS 3.x files are supported (found \"" + version + "\")");
            long ts = headerOffset(h, 10), te = headerOffset(h, 18);
            require(ts >= HEADER_LENGTH && te > ts && te - ts < 50_000_000L && te < length, "Invalid TEXT offsets");
            byte[] txt = new byte[(int) (te - ts + 1)];
            in.seek(ts);
            in.readFully(txt);
            String text = new String(txt, StandardCharsets.UTF_8);
            Map<String, String> k = parseKeywords(text);

            require("L".equalsIgnoreCase(get(k, "$MODE")), "Only list-mode FCS is supported");
            String dt = get(k, "$DATATYPE");
            require("F".equalsIgnoreCase(dt) || "D".equalsIgnoreCase(dt), "Only float/double FCS data is supported ($DATATYPE=" + dt + ")");
            char dataType = Character.toUpperCase(dt.charAt(0));
            int bytes = dataType == 'F' ? 4 : 8;
            String next = get(k, "$NEXTDATA");
            require(next == null || Long.parseLong(next) == 0, "Multi-dataset FCS files are not supported");
            int p = Integer.parseInt(get(k, "$PAR")), n = Integer.parseInt(get(k, "$TOT"));
            require(p > 0 && p < 2048 && n >= 0 && (long) p * n <= 100_000_000L, "Unsupported FCS dimensions: " + p + " parameters x " + n + " events");
            String order = get(k, "$BYTEORD");
            boolean little;
            if ("1,2,3,4".equals(order) || "1,2,3,4,5,6,7,8".equals(order)) little = true;
            else if ("4,3,2,1".equals(order) || "8,7,6,5,4,3,2,1".equals(order)) little = false;
            else throw new IOException("Unsupported $BYTEORD " + order);

            String[] names = new String[p], labels = new String[p];
            double[] ranges = new double[p];
            boolean[] linear = new boolean[p];
            int seq = -1;
            for (int i = 0; i < p; i++) {
                String pre = "$P" + (i + 1);
                String bits = get(k, pre + "B");
                require(String.valueOf(bytes * 8).equals(bits), "Parameter " + (i + 1) + " has " + bits + " bits; expected " + bytes * 8);
                names[i] = get(k, pre + "N");
                require(names[i] != null && !names[i].isEmpty(), "Missing name for parameter " + (i + 1));
                String r = get(k, pre + "R");
                ranges[i] = r == null ? 262144 : Double.parseDouble(r);
                String display = get(k, "P" + (i + 1) + "DISPLAY");
                linear[i] = "LIN".equalsIgnoreCase(display)
                        || (display == null && names[i].matches("(?i)(FSC|SSC).*|Time|SEQUENCE|Event.*"));
                String stain = get(k, pre + "S");
                labels[i] = stain == null || stain.isEmpty() || stain.equals(names[i]) ? names[i] : stain + " (" + names[i] + ")";
                if ("SEQUENCE".equalsIgnoreCase(names[i])) seq = i;
            }

            long ds = headerOffset(h, 26), de = headerOffset(h, 34);
            if (ds == 0 && get(k, "$BEGINDATA") != null) ds = Long.parseLong(get(k, "$BEGINDATA"));
            if (de == 0 && get(k, "$ENDDATA") != null) de = Long.parseLong(get(k, "$ENDDATA"));
            long need = (long) bytes * p * n;
            require(ds > te && de >= ds + need - 1 && ds + need <= length, "Invalid DATA offsets (file truncated?)");

            float[][] values = new float[p][n];
            FileChannel ch = in.getChannel();
            ByteBuffer buf = ByteBuffer.allocate((int) Math.min(need, 8L << 20) / (bytes * p) * (bytes * p) + bytes * p);
            buf.order(little ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
            long pos = ds;
            int event = 0;
            while (event < n) {
                buf.clear();
                int events = Math.min(n - event, buf.capacity() / (bytes * p));
                buf.limit(events * bytes * p);
                while (buf.hasRemaining()) {
                    int r = ch.read(buf, pos);
                    require(r > 0, "Unexpected end of FCS DATA");
                    pos += r;
                }
                buf.flip();
                for (int e = 0; e < events; e++, event++)
                    for (int j = 0; j < p; j++)
                        values[j][event] = dataType == 'F' ? buf.getFloat() : (float) buf.getDouble();
            }
            return new FcsFile(f, version, text.charAt(0), k, ts, te, ds, de, little, dataType,
                    names, labels, ranges, linear, values, seq);
        } catch (NumberFormatException e) {
            throw new IOException("Malformed number in FCS metadata: " + e.getMessage(), e);
        }
    }

    int parameter(String name) {
        for (int i = 0; i < names.length; i++) if (names[i].equalsIgnoreCase(name)) return i;
        return -1;
    }
}
