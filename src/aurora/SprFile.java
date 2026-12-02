package aurora;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * A SpectroFlo CS sort result (.SPR, XML). Each {@code SortLocationResult} holds the FCS
 * {@code SEQUENCE} value(s) of the event(s) sorted into a plate {@code Position}. Entries are kept
 * in document order, which is reported as the sort order.
 */
final class SprFile {
    final File file;
    /** File name of the FCS this SPR was written for (from FcsFileInfo/Path). */
    final String fcsName;
    final long[] sequences;
    final int[] positions;
    final Map<Long, Integer> indexOf;

    private SprFile(File file, String fcsName, long[] sequences, int[] positions) {
        this.file = file;
        this.fcsName = fcsName;
        this.sequences = sequences;
        this.positions = positions;
        indexOf = new HashMap<Long, Integer>(sequences.length * 2);
        for (int i = 0; i < sequences.length; i++) indexOf.put(sequences[i], i);
    }

    int size() {
        return sequences.length;
    }

    static Element first(Element e, String name) throws IOException {
        NodeList x = e.getElementsByTagNameNS("*", name);
        FcsFile.require(x.getLength() > 0, "Missing XML element: " + name);
        return (Element) x.item(0);
    }

    static SprFile read(File f) throws IOException {
        Element root;
        try {
            DocumentBuilderFactory fac = DocumentBuilderFactory.newInstance();
            fac.setNamespaceAware(true);
            fac.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            fac.setFeature("http://xml.org/sax/features/external-general-entities", false);
            fac.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            fac.setXIncludeAware(false);
            fac.setExpandEntityReferences(false);
            root = fac.newDocumentBuilder().parse(f).getDocumentElement();
        } catch (Exception e) {
            throw new IOException(f.getName() + " is not a readable SPR (XML) file: " + e.getMessage(), e);
        }
        String path = first(first(root, "FcsFileInfo"), "Path").getTextContent().trim().replace('\\', '/');
        String fcsName = path.substring(path.lastIndexOf('/') + 1);
        List<long[]> rows = new ArrayList<long[]>();
        Map<Long, Integer> seen = new LinkedHashMap<Long, Integer>();
        NodeList loc = root.getElementsByTagNameNS("*", "SortLocationResult");
        for (int i = 0; i < loc.getLength(); i++) {
            Element e = (Element) loc.item(i);
            int pos = Integer.parseInt(first(e, "Position").getTextContent().trim());
            FcsFile.require(pos >= 0 && pos <= 96, "Position " + pos + " is outside a 96-well plate (only 96-well plates are supported)");
            NodeList ids = first(e, "DataIndices").getElementsByTagNameNS("*", "int");
            for (int j = 0; j < ids.getLength(); j++) {
                long id = Long.parseLong(ids.item(j).getTextContent().trim());
                FcsFile.require(seen.put(id, pos) == null, "Duplicate sequence " + id + " in " + f.getName());
                rows.add(new long[]{id, pos});
            }
        }
        FcsFile.require(!rows.isEmpty(), f.getName() + " has no indexed events");
        long[] seq = new long[rows.size()];
        int[] pos = new int[rows.size()];
        for (int i = 0; i < seq.length; i++) {
            seq[i] = rows.get(i)[0];
            pos[i] = (int) rows.get(i)[1];
        }
        return new SprFile(f, fcsName, seq, pos);
    }

    // ---- small cache so repeated folder scans don't re-parse unchanged files ----

    private static final class Cached {
        final long modified, length;
        final SprFile spr;
        final String error;

        Cached(long modified, long length, SprFile spr, String error) {
            this.modified = modified;
            this.length = length;
            this.spr = spr;
            this.error = error;
        }
    }

    private static final Map<String, Cached> CACHE = new HashMap<String, Cached>();

    /** Cached read; returns null for files that are not valid SPRs. */
    static synchronized SprFile readCached(File f) {
        String key = f.getAbsolutePath();
        Cached c = CACHE.get(key);
        if (c != null && c.modified == f.lastModified() && c.length == f.length()) return c.spr;
        SprFile spr = null;
        String err = null;
        try {
            spr = read(f);
        } catch (Exception e) {
            err = e.getMessage();
        }
        if (CACHE.size() > 2000) CACHE.clear();
        CACHE.put(key, new Cached(f.lastModified(), f.length(), spr, err));
        return spr;
    }
}
