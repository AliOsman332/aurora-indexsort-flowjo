package aurora;

import java.io.File;
import java.net.URI;
import java.net.URLDecoder;
import java.util.List;
import javax.swing.Icon;
import com.treestar.lib.PluginHelper;
import com.treestar.lib.core.ExportFileTypes;
import com.treestar.lib.core.ExternalAlgorithmResults;
import com.treestar.lib.core.PopulationPluginInterface;
import com.treestar.lib.xml.SElement;

/**
 * FlowJo v10 adapter. Selecting the plugin on a sample opens the read-only viewer for that
 * sample's FCS file; nothing is added to the workspace.
 */
public final class AuroraIndexSortPlugin implements PopulationPluginInterface {
    public AuroraIndexSortPlugin() {
    }

    public String getName() {
        return "Aurora IndexSort Viewer";
    }

    public String getVersion() {
        return Viewer.VERSION;
    }

    public Icon getIcon() {
        return null;
    }

    /** Converts FlowJo's sample URI (file:/…, plain path, or %-encoded path) to a File, or null. */
    static File sampleFile(String s) {
        if (s == null || s.trim().isEmpty()) return null;
        s = s.trim();
        try {
            URI u = new URI(s);
            if ("file".equalsIgnoreCase(u.getScheme())) return new File(u);
        } catch (Exception ignored) {
        }
        File f = new File(s);
        if (f.isFile()) return f;
        try {
            String decoded = URLDecoder.decode(s.replace("+", "%2B").replaceFirst("^file:(//)?", ""), "UTF-8");
            File g = new File(decoded);
            if (g.isFile()) return g;
        } catch (Exception ignored) {
        }
        return f;
    }

    public boolean promptForOptions(SElement query, List<String> parameters) {
        File file = null;
        try {
            file = sampleFile(PluginHelper.getSampleURI(query));
        } catch (Throwable ignored) {
            // fall back to a file chooser
        }
        Viewer.launch(file);
        // Viewer-only action: do not create a calculation node or change the workspace.
        return false;
    }

    public ExportFileTypes useExportFileType() {
        return ExportFileTypes.NONE;
    }

    public List<String> getParameters() {
        return null;
    }

    public ExternalAlgorithmResults invokeAlgorithm(SElement q, File f, File out) {
        return new ExternalAlgorithmResults();
    }

    public SElement getElement() {
        return new SElement("AuroraIndexSortPlugin");
    }

    public void setElement(SElement e) {
    }
}
