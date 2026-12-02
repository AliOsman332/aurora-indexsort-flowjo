package aurora;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads gates from a saved FlowJo v10 workspace (.wsp, XML) and applies them to the open FCS.
 *
 * <p>Gate coordinates in the workspace are raw parameter values; FlowJo draws gate edges as straight
 * lines on the displayed (transformed) axes. Membership is therefore tested on axes transformed with
 * the sample's transforms from the workspace. Linear axes are exact. FlowJo's biexponential is
 * approximated with a logicle of the same top, decades and width, so events right on the edge of a
 * gate drawn on a biexponential axis can differ; each population shows FlowJo's own count next to
 * the computed count so any difference is visible.
 */
final class Workspace {
    final File file;

    Workspace(File file) {
        this.file = file;
    }

    // ------------------------------------------------------------------ model

    interface Transform {
        double apply(double v);
    }

    static final Transform LINEAR = new Transform() {
        public double apply(double v) {
            return v;
        }
    };

    abstract static class Gate {
        String[] dims;
        boolean inside = true;

        abstract boolean contains(double[] p);
    }

    static final class RectGate extends Gate {
        double[] min, max;

        boolean contains(double[] p) {
            for (int i = 0; i < p.length; i++) {
                if (!Double.isNaN(min[i]) && p[i] < min[i]) return false;
                if (!Double.isNaN(max[i]) && p[i] >= max[i]) return false;
            }
            return true;
        }
    }

    static final class PolyGate extends Gate {
        double[] xs, ys;

        boolean contains(double[] p) {
            boolean in = false;
            double x = p[0], y = p[1];
            for (int i = 0, j = xs.length - 1; i < xs.length; j = i++)
                if ((ys[i] > y) != (ys[j] > y) && x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]) in = !in;
            return in;
        }
    }

    /** Ellipse from its centre and two semi-axis vectors (in transformed coordinates). */
    static final class EllipseGate extends Gate {
        double cx, cy, ax, ay, bx, by;
        /** Raw edge points from the workspace: the ends of the two axes, in any order. */
        double[][] edge;

        boolean contains(double[] p) {
            double dx = p[0] - cx, dy = p[1] - cy;
            double det = ax * by - ay * bx;
            if (det == 0) return false;
            double u = (dx * by - dy * bx) / det, v = (ax * dy - ay * dx) / det;
            return u * u + v * v <= 1;
        }
    }

    static final class Pop {
        final String name, path;
        final int flowJoCount;
        final int depth;
        final Pop parent;
        Gate gate;
        String unsupported;
        final List<Pop> children = new ArrayList<Pop>();

        Pop(String name, Pop parent, int count) {
            this.name = name;
            this.parent = parent;
            this.path = parent == null ? name : parent.path + "/" + name;
            this.depth = parent == null ? 0 : parent.depth + 1;
            this.flowJoCount = count;
        }

        boolean usable() {
            return unsupported == null && (parent == null || parent.usable());
        }

        String[] axes() {
            return gate == null ? null : gate.dims;
        }
    }

    static final class Sample {
        final String uri, name;
        final List<Pop> populations = new ArrayList<Pop>();
        final Map<String, Transform> transforms = new HashMap<String, Transform>();

        Sample(String uri, String name) {
            this.uri = uri;
            this.name = name;
        }

        List<Pop> all() {
            List<Pop> out = new ArrayList<Pop>();
            Deque<Pop> stack = new ArrayDeque<Pop>();
            for (int i = populations.size() - 1; i >= 0; i--) stack.push(populations.get(i));
            while (!stack.isEmpty()) {
                Pop p = stack.pop();
                out.add(p);
                for (int i = p.children.size() - 1; i >= 0; i--) stack.push(p.children.get(i));
            }
            return out;
        }
    }

    final List<Sample> samples = new ArrayList<Sample>();

    // ------------------------------------------------------------------ parsing

    static String local(String tag) {
        return FlowJoQuery.local(tag);
    }

    static String attr(Element e, String name) {
        return FlowJoQuery.attr(e, name);
    }

    static List<Element> kids(Element e, String localName) {
        List<Element> out = new ArrayList<Element>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && (localName == null || local(n.getNodeName()).equals(localName))) out.add((Element) n);
        return out;
    }

    static Element kid(Element e, String localName) {
        List<Element> k = kids(e, localName);
        return k.isEmpty() ? null : k.get(0);
    }

    static List<Element> descendants(Element e, String localName) {
        List<Element> out = new ArrayList<Element>();
        NodeList all = e.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++)
            if (local(all.item(i).getNodeName()).equals(localName)) out.add((Element) all.item(i));
        return out;
    }

    static double num(String s) {
        if (s == null || s.trim().isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    static String baseName(String uri) {
        if (uri == null) return "";
        String s = uri.replace('\\', '/');
        try {
            s = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception ignored) {
        }
        return s.substring(s.lastIndexOf('/') + 1);
    }

    /** Parameter name as in the FCS: FlowJo prefixes compensated channels with "Comp-". */
    static String param(String name) {
        return name == null ? null : name.replaceFirst("^(?i)Comp-", "");
    }

    static Workspace read(File f) throws IOException {
        Element root;
        try {
            DocumentBuilderFactory fac = DocumentBuilderFactory.newInstance();
            fac.setNamespaceAware(false);
            fac.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            fac.setExpandEntityReferences(false);
            root = fac.newDocumentBuilder().parse(f).getDocumentElement();
        } catch (Exception e) {
            throw new IOException(f.getName() + " is not a readable FlowJo workspace: " + e.getMessage(), e);
        }
        Workspace w = new Workspace(f);
        for (Element s : descendants(root, "Sample")) {
            Element ds = kid(s, "DataSet");
            Element node = kid(s, "SampleNode");
            if (ds == null || node == null) continue;
            Sample sample = new Sample(attr(ds, "uri"), attr(node, "name"));
            Element tr = kid(s, "Transformations");
            if (tr != null) for (Element t : kids(tr, null)) readTransform(t, sample);
            Element subs = kid(node, "Subpopulations");
            if (subs != null) readPops(subs, null, sample.populations);
            w.samples.add(sample);
        }
        return w;
    }

    static void readTransform(Element t, Sample s) {
        Element p = null;
        for (Element e : descendants(t, "parameter")) p = e;
        if (p == null) for (Element e : descendants(t, "fcs-dimension")) p = e;
        String name = p == null ? null : param(attr(p, "name"));
        if (name == null) return;
        String kind = local(t.getTagName()).toLowerCase(Locale.ROOT);
        Transform tf = null;
        if (kind.equals("linear")) tf = LINEAR;
        else if (kind.equals("log")) {
            final double offset = Math.max(1e-9, nz(num(attr(t, "offset")), 1));
            tf = new Transform() {
                public double apply(double v) {
                    return Math.log10(Math.max(v, offset));
                }
            };
        } else if (kind.equals("biex") || kind.equals("logicle") || kind.equals("hyperlog")) {
            double top = nz(num(attr(t, "maxRange")), nz(num(attr(t, "T")), 262144));
            double m = nz(num(attr(t, "pos")), nz(num(attr(t, "M")), 4.5));
            double a = Math.max(0, nz(num(attr(t, "neg")), nz(num(attr(t, "A")), 0)));
            double wv = num(attr(t, "W"));
            if (Double.isNaN(wv)) {
                double width = Math.abs(nz(num(attr(t, "width")), -10));
                wv = 0.5 * Math.log10(Math.max(1, width));
            }
            wv = Math.max(0, Math.min(wv, m / 2));
            a = Math.min(a, Math.max(0, m - 2 * wv));
            final Axis.Logicle lg = new Axis.Logicle(top, m, wv, a);
            tf = new Transform() {
                public double apply(double v) {
                    return lg.scale(v);
                }
            };
        } else if (kind.equals("fasinh") || kind.equals("arcsinh") || kind.equals("asinh")) {
            double top = nz(num(attr(t, "T")), nz(num(attr(t, "maxRange")), 262144));
            double m = nz(num(attr(t, "M")), 4.5);
            final double cof = top / Math.sinh(m * Math.log(10));
            tf = new Transform() {
                public double apply(double v) {
                    return Axis.asinh(v / cof);
                }
            };
        }
        if (tf != null) s.transforms.put(name, tf);
    }

    static double nz(double v, double def) {
        return Double.isNaN(v) ? def : v;
    }

    static void readPops(Element subs, Pop parent, List<Pop> into) {
        for (Element e : kids(subs, null)) {
            String tag = local(e.getTagName());
            boolean bool = tag.equals("AndNode") || tag.equals("OrNode") || tag.equals("NotNode");
            if (!tag.equals("Population") && !bool) continue;
            Pop p = new Pop(attr(e, "name") == null ? tag : attr(e, "name"), parent, (int) nz(num(attr(e, "count")), -1));
            if (bool) p.unsupported = "Boolean gate";
            else {
                Element g = kid(e, "Gate");
                Element shape = g == null ? null : kids(g, null).isEmpty() ? null : kids(g, null).get(0);
                if (shape == null) p.unsupported = "No gate";
                else try {
                    p.gate = readGate(shape);
                } catch (Exception ex) {
                    p.unsupported = local(shape.getTagName()) + " not supported";
                }
            }
            into.add(p);
            Element sub = kid(e, "Subpopulations");
            if (sub != null) readPops(sub, p, p.children);
        }
    }

    static Gate readGate(Element shape) throws IOException {
        String type = local(shape.getTagName());
        List<Element> dimEls = kids(shape, "dimension");
        String[] dims = new String[dimEls.size()];
        for (int i = 0; i < dims.length; i++) {
            Element fd = null;
            for (Element x : descendants(dimEls.get(i), "fcs-dimension")) fd = x;
            if (fd == null) for (Element x : descendants(dimEls.get(i), "parameter")) fd = x;
            dims[i] = fd == null ? null : param(attr(fd, "name"));
            FcsFile.require(dims[i] != null, "gate dimension without a name");
        }
        Gate gate;
        if (type.equals("RectangleGate")) {
            RectGate r = new RectGate();
            r.min = new double[dims.length];
            r.max = new double[dims.length];
            for (int i = 0; i < dims.length; i++) {
                r.min[i] = num(attr(dimEls.get(i), "min"));
                r.max[i] = num(attr(dimEls.get(i), "max"));
            }
            gate = r;
        } else if (type.equals("PolygonGate")) {
            FcsFile.require(dims.length == 2, "polygon needs 2 dimensions");
            List<Element> vs = kids(shape, "vertex");
            FcsFile.require(vs.size() >= 3, "polygon needs 3 vertices");
            PolyGate p = new PolyGate();
            p.xs = new double[vs.size()];
            p.ys = new double[vs.size()];
            for (int i = 0; i < vs.size(); i++) {
                double[] c = coords(vs.get(i));
                p.xs[i] = c[0];
                p.ys[i] = c[1];
            }
            gate = p;
        } else if (type.equals("EllipsoidGate")) {
            FcsFile.require(dims.length == 2, "ellipse needs 2 dimensions");
            Element edge = kid(shape, "edge");
            List<Element> vs = edge == null ? new ArrayList<Element>() : kids(edge, "vertex");
            FcsFile.require(vs.size() == 4, "ellipse without 4 edge points");
            EllipseGate el = new EllipseGate();
            el.edge = new double[4][];
            for (int i = 0; i < 4; i++) el.edge[i] = coords(vs.get(i));
            gate = el;
        } else throw new IOException(type + " not supported");
        gate.dims = dims;
        gate.inside = !"0".equals(attr(shape, "eventsInside"));
        return gate;
    }

    static double[] coords(Element vertex) throws IOException {
        List<Element> c = kids(vertex, "coordinate");
        FcsFile.require(c.size() >= 2, "vertex without 2 coordinates");
        return new double[]{num(attr(c.get(0), "value")), num(attr(c.get(1), "value"))};
    }

    // ------------------------------------------------------------------ matching and applying

    Sample sampleFor(File fcs) {
        Sample byName = null;
        for (Sample s : samples) {
            try {
                if (s.uri != null && new File(new URI(s.uri)).getAbsoluteFile().equals(fcs.getAbsoluteFile())) return s;
            } catch (Exception ignored) {
            }
            if (byName == null && (baseName(s.uri).equalsIgnoreCase(fcs.getName()) || fcs.getName().equalsIgnoreCase(s.name))) byName = s;
        }
        return byName;
    }

    /** Workspaces near the FCS (its folder and parent, 2 levels) or in remembered folders that contain it. */
    static List<File> findFor(File fcs) {
        Set<File> roots = new LinkedHashSet<File>();
        File d = fcs.getAbsoluteFile().getParentFile();
        roots.add(d);
        if (d != null && d.getParentFile() != null && d.getParentFile().getParentFile() != null) roots.add(d.getParentFile());
        File last = Settings.folder("lastWspDir");
        if (last != null) roots.add(last);
        roots.addAll(Settings.sprFolders());
        List<File> out = new ArrayList<File>();
        Map<File, Integer> visited = new HashMap<File, Integer>();
        for (File r : roots) {
            for (File f : files(r, 2, visited, ".wsp")) if (!out.contains(f)) out.add(f);
        }
        List<File> matching = new ArrayList<File>();
        for (File f : out) {
            if (f.length() > 200L << 20) continue;
            try {
                if (read(f).sampleFor(fcs) != null) matching.add(f);
            } catch (Exception ignored) {
            }
        }
        // most recently saved first
        java.util.Collections.sort(matching, new java.util.Comparator<File>() {
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return matching;
    }

    static List<File> files(File root, int depth, Map<File, Integer> visited, String ext) {
        List<File> out = new ArrayList<File>();
        if (root == null || !root.isDirectory()) return out;
        Deque<Object[]> q = new ArrayDeque<Object[]>();
        q.add(new Object[]{root, 0});
        while (!q.isEmpty() && visited.size() < SprLocator.MAX_DIRECTORIES) {
            Object[] it = q.poll();
            File dir = ((File) it[0]).getAbsoluteFile();
            int level = (Integer) it[1];
            Integer before = visited.get(dir);
            if (before != null && before >= depth - level) continue;
            visited.put(dir, depth - level);
            File[] list = dir.listFiles();
            if (list == null) continue;
            for (File f : list) {
                if (f.isFile() && !f.getName().startsWith(".") && f.getName().toLowerCase(Locale.ROOT).endsWith(ext)) out.add(f);
                else if (level < depth && f.isDirectory() && !f.getName().startsWith(".")) q.add(new Object[]{f, level + 1});
            }
        }
        return out;
    }

    /** Membership of every event in {@code pop} (ancestors applied), or an exception if a gate can't be applied. */
    static boolean[] apply(FcsFile fcs, Sample s, Pop pop) throws IOException {
        if (pop == null) {
            boolean[] all = new boolean[fcs.eventCount];
            java.util.Arrays.fill(all, true);
            return all;
        }
        FcsFile.require(pop.unsupported == null, pop.path + ": " + pop.unsupported);
        boolean[] parent = apply(fcs, s, pop.parent);
        Gate g = pop.gate;
        int n = g.dims.length;
        int[] idx = new int[n];
        Transform[] tf = new Transform[n];
        for (int i = 0; i < n; i++) {
            idx[i] = fcs.parameter(g.dims[i]);
            FcsFile.require(idx[i] >= 0, pop.path + ": parameter " + g.dims[i] + " is not in " + fcs.file.getName());
            Transform t = s.transforms.get(g.dims[i]);
            tf[i] = t == null ? LINEAR : t;
        }
        Gate tg = transformed(g, tf);
        boolean[] out = new boolean[fcs.eventCount];
        double[] p = new double[n];
        for (int e = 0; e < out.length; e++) {
            if (!parent[e]) continue;
            for (int i = 0; i < n; i++) p[i] = tf[i].apply(fcs.values[idx[i]][e]);
            out[e] = tg.contains(p) == g.inside;
        }
        return out;
    }

    /** The same gate with its coordinates mapped onto the display axes. */
    static Gate transformed(Gate g, Transform[] tf) {
        if (g instanceof RectGate) {
            RectGate r = (RectGate) g, o = new RectGate();
            o.min = new double[r.min.length];
            o.max = new double[r.max.length];
            for (int i = 0; i < r.min.length; i++) {
                o.min[i] = Double.isNaN(r.min[i]) ? Double.NaN : tf[i].apply(r.min[i]);
                o.max[i] = Double.isNaN(r.max[i]) ? Double.NaN : tf[i].apply(r.max[i]);
            }
            return o;
        }
        if (g instanceof PolyGate) {
            PolyGate p = (PolyGate) g, o = new PolyGate();
            o.xs = new double[p.xs.length];
            o.ys = new double[p.ys.length];
            for (int i = 0; i < p.xs.length; i++) {
                o.xs[i] = tf[0].apply(p.xs[i]);
                o.ys[i] = tf[1].apply(p.ys[i]);
            }
            return o;
        }
        EllipseGate e = (EllipseGate) g, o = new EllipseGate();
        double[][] q = new double[4][2];
        for (int i = 0; i < 4; i++) {
            q[i][0] = tf[0].apply(e.edge[i][0]);
            q[i][1] = tf[1].apply(e.edge[i][1]);
        }
        o.cx = (q[0][0] + q[1][0] + q[2][0] + q[3][0]) / 4;
        o.cy = (q[0][1] + q[1][1] + q[2][1] + q[3][1]) / 4;
        // point 0's partner is the point opposite it through the centre
        int partner = 1;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 1; i < 4; i++) {
            double d = Math.hypot(q[0][0] + q[i][0] - 2 * o.cx, q[0][1] + q[i][1] - 2 * o.cy);
            if (d < best) {
                best = d;
                partner = i;
            }
        }
        int r1 = -1, r2 = -1;
        for (int i = 1; i < 4; i++) if (i != partner) {
            if (r1 < 0) r1 = i;
            else r2 = i;
        }
        o.ax = (q[0][0] - q[partner][0]) / 2;
        o.ay = (q[0][1] - q[partner][1]) / 2;
        o.bx = (q[r1][0] - q[r2][0]) / 2;
        o.by = (q[r1][1] - q[r2][1]) / 2;
        return o;
    }

    /** Population object for the viewer, with FlowJo's count kept for comparison. */
    static Population population(FcsFile fcs, Sample s, Pop pop, File wsp) throws IOException {
        boolean[] m = apply(fcs, s, pop);
        int n = 0;
        for (boolean b : m) if (b) n++;
        Population p = new Population(pop.path, wsp, m, n);
        p.gateAxes = pop.axes();
        p.flowJoCount = pop.flowJoCount;
        return p;
    }
}
