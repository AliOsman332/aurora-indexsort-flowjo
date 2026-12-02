package aurora;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.NodeList;

/**
 * Reads what FlowJo passes to the plugin about the selected population: whether it is gated, the
 * population name, and the X/Y parameters of its gate. The XML is read defensively (FlowJo's exact
 * layout isn't documented); when anything is missing the plugin falls back to the whole sample.
 */
final class FlowJoQuery {
    boolean gated;
    String population;
    String[] axes;

    /** Gets XML text from FlowJo's SElement without depending on its (undocumented) methods. */
    static String xmlOf(Object element) {
        if (element == null) return null;
        for (String m : new String[]{"toXML", "toXMLString", "getXML", "asXML", "toString"}) {
            try {
                Object o = element.getClass().getMethod(m).invoke(element);
                if (o instanceof String && ((String) o).trim().startsWith("<")) return ((String) o).trim();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static String local(String tag) {
        int i = tag.indexOf(':');
        return i >= 0 ? tag.substring(i + 1) : tag;
    }

    static String attr(Element e, String name) {
        NamedNodeMap a = e.getAttributes();
        for (int i = 0; i < a.getLength(); i++)
            if (local(a.item(i).getNodeName()).equalsIgnoreCase(name)) return a.item(i).getNodeValue();
        return null;
    }

    static FlowJoQuery parse(String xml) {
        FlowJoQuery q = new FlowJoQuery();
        if (xml == null) return q;
        Document doc;
        try {
            DocumentBuilderFactory fac = DocumentBuilderFactory.newInstance();
            fac.setNamespaceAware(false); // prefixes may be undeclared in a fragment
            fac.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            fac.setExpandEntityReferences(false);
            doc = fac.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return q;
        }
        NodeList all = doc.getElementsByTagName("*");
        Element lastGate = null;
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            String n = local(e.getTagName());
            if (n.matches("(?i)(Rectangle|Polygon|Ellipsoid|Ellipse|Curly|Quadrant|Range|Spider)Gate|Quadrant")) lastGate = e;
            if (n.equalsIgnoreCase("Population") && attr(e, "name") != null) q.population = attr(e, "name");
        }
        if (lastGate == null) return q;
        q.gated = true;
        List<String> dims = new ArrayList<String>();
        NodeList inner = lastGate.getElementsByTagName("*");
        for (int i = 0; i < inner.getLength(); i++) {
            Element e = (Element) inner.item(i);
            String n = local(e.getTagName());
            if (n.equalsIgnoreCase("fcs-dimension") || n.equalsIgnoreCase("dimension") || n.equalsIgnoreCase("parameter")) {
                String name = attr(e, "name");
                if (name == null) name = attr(e, "parameter");
                if (name != null && !name.isEmpty() && !dims.contains(name)) dims.add(name);
            }
        }
        if (!dims.isEmpty()) q.axes = dims.toArray(new String[0]);
        return q;
    }
}
