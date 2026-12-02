package aurora;

import java.io.File;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JOptionPane;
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

    /** A gated-population request between promptForOptions and invokeAlgorithm. */
    private static final class Request {
        final File parent;
        final String name;
        final String[] axes;
        final long created = System.currentTimeMillis();

        Request(File parent, String name, String[] axes) {
            this.parent = parent;
            this.name = name;
            this.axes = axes;
        }
    }

    private static Request pending;
    private List<String> exportParameters;

    public boolean promptForOptions(SElement query, List<String> parameters) {
        File file = null;
        try {
            file = sampleFile(PluginHelper.getSampleURI(query));
        } catch (Throwable ignored) {
            // fall back to a file chooser
        }
        FlowJoQuery q = new FlowJoQuery();
        try {
            String xml = FlowJoQuery.xmlOf(query);
            FlowJoQuery.saveForDiagnosis(xml);
            q = FlowJoQuery.parse(xml);
        } catch (Throwable ignored) {
        }
        boolean hasSequence = false;
        if (parameters != null) for (String p : parameters) hasSequence |= p != null && p.trim().equalsIgnoreCase("SEQUENCE");
        if (file != null && file.isFile() && q.gated && hasSequence) {
            String name = q.population == null ? "this population" : "\"" + q.population + "\"";
            String axes = q.axes == null ? "" : "<br>Plot axes will default to the gate's axes: " + Loader.esc(String.join(" vs ", q.axes)) + ".";
            String[] options = {"Show " + (q.population == null ? "population" : q.population), "All events", "Cancel"};
            int k = JOptionPane.showOptionDialog(null, "<html><body style='width:420px'>Show the sorted cells over the gated population "
                            + Loader.esc(name) + "?" + axes + "<br><br>FlowJo adds an \"Aurora IndexSort Viewer\" node under the population;"
                            + " you can delete it.</body></html>", "Aurora IndexSort Viewer", JOptionPane.DEFAULT_OPTION,
                    JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
            if (k == 0) {
                exportParameters = new ArrayList<String>(parameters);
                pending = new Request(file, q.population == null ? "Gated population" : q.population, q.axes);
                return true; // FlowJo exports the population's events to an FCS and calls invokeAlgorithm
            }
            if (k != 1) return false;
        }
        Viewer.launch(file);
        // Viewer-only action: do not create a calculation node or change the workspace.
        return false;
    }

    public ExportFileTypes useExportFileType() {
        return ExportFileTypes.FCS;
    }

    public List<String> getParameters() {
        return exportParameters;
    }

    public ExternalAlgorithmResults invokeAlgorithm(SElement q, File populationFcs, File out) {
        Request r = pending;
        pending = null;
        // Only open a window right after the user asked; FlowJo also re-runs plugins when a workspace is recalculated.
        if (r == null || System.currentTimeMillis() - r.created > 10 * 60 * 1000L || populationFcs == null || !populationFcs.isFile())
            return new ExternalAlgorithmResults();
        try {
            File copy = File.createTempFile("aurora-population-", ".fcs");
            copy.deleteOnExit();
            Files.copy(populationFcs.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Loader.pendingPopulation = new Population.Pending(r.parent, copy, r.name, r.axes);
        } catch (Exception e) {
            Loader.pendingPopulation = null;
        }
        Viewer.launch(r.parent);
        return new ExternalAlgorithmResults();
    }

    public SElement getElement() {
        return new SElement("AuroraIndexSortPlugin");
    }

    public void setElement(SElement e) {
    }
}
