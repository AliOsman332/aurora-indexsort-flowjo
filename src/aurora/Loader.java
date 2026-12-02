package aurora;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileFilter;

/**
 * Opening flow: pick the FCS (if FlowJo didn't give one), read it off the UI thread, find its SPR
 * automatically, and fall back to letting the user pick the SPR file or a folder to search.
 * Folders the user picks are remembered and searched automatically next time.
 */
final class Loader {
    private Loader() {
    }

    /** Entry point used by FlowJo and by {@code java -jar}. Must be called on the EDT. */
    static void open(File fcs, Component parent, Viewer replace) {
        if (fcs == null || !fcs.isFile()) {
            fcs = chooseFile(parent, "Choose the original Aurora CS sort FCS", "fcs", Settings.folder("lastFcsDir"));
            if (fcs == null) return;
        }
        Settings.folder("lastFcsDir", fcs.getAbsoluteFile().getParentFile());
        final File file = fcs;
        busy(parent, true);
        new SwingWorker<Object[], Void>() {
            protected Object[] doInBackground() throws Exception {
                FcsFile f = FcsFile.read(file);
                if (f.sequenceParameter < 0)
                    throw new Exception(file.getName() + " has no SEQUENCE parameter.\nOpen the original FCS written by SpectroFlo CS (not an exported or concatenated copy).");
                SprLocator.Result r = SprLocator.search(f, SprLocator.automaticScope(file, Settings.sprFolders()));
                return new Object[]{f, r};
            }

            protected void done() {
                busy(parent, false);
                try {
                    Object[] o = get();
                    FcsFile f = (FcsFile) o[0];
                    SprLocator.Result r = (SprLocator.Result) o[1];
                    if (r.chosen != null) show(f, r.chosen.spr, parent, replace);
                    else resolve(f, r, parent, replace, null);
                } catch (Exception e) {
                    error(parent, "Cannot open " + file.getName(), e);
                }
            }
        }.execute();
    }

    /** "Change SPR…" from an open viewer: re-run the search and always ask. */
    static void changeSpr(final Viewer viewer) {
        final FcsFile f = viewer.d.fcs;
        busy(viewer, true);
        new SwingWorker<SprLocator.Result, Void>() {
            protected SprLocator.Result doInBackground() {
                return SprLocator.search(f, SprLocator.automaticScope(f.file, Settings.sprFolders()));
            }

            protected void done() {
                busy(viewer, false);
                try {
                    resolve(f, get(), viewer, viewer, "Choose which SPR file to use for " + f.file.getName() + ".");
                } catch (Exception e) {
                    error(viewer, "SPR search failed", e);
                }
            }
        }.execute();
    }

    static void show(FcsFile f, SprFile spr, Component parent, Viewer replace) {
        try {
            SortData d = SortData.join(f, spr);
            Viewer v = new Viewer(d);
            if (replace != null) {
                Rectangle b = replace.getBounds();
                int state = replace.getExtendedState();
                replace.dispose();
                v.setBounds(b);
                v.setExtendedState(state);
            }
            v.setVisible(true);
        } catch (Exception e) {
            error(parent, "Cannot match " + f.file.getName() + " to " + spr.file.getName(), e);
        }
    }

    /** Manual SPR selection dialog: candidate list + "Choose SPR file…" + "Search a folder…". */
    static void resolve(final FcsFile f, final SprLocator.Result r, final Component parent, final Viewer replace, String headline) {
        StringBuilder msg = new StringBuilder("<html><body style='width:520px'>");
        if (headline != null) msg.append(headline);
        else if (r.candidates.isEmpty())
            msg.append("<b>No SPR file was found for ").append(esc(f.file.getName())).append(".</b>");
        else
            msg.append("<b>More than one SPR could belong to ").append(esc(f.file.getName())).append(", or none matched exactly.</b>");
        msg.append("<br><br>Searched ").append(r.sprFilesSeen).append(" SPR file(s) in:");
        for (int i = 0; i < r.searched.size() && i < 6; i++) msg.append("<br>&nbsp;&nbsp;• ").append(esc(r.searched.get(i).getPath()));
        if (r.searched.size() > 6) msg.append("<br>&nbsp;&nbsp;• … and ").append(r.searched.size() - 6).append(" more");
        msg.append(r.candidates.isEmpty() ? "<br><br>Choose the SPR file yourself, or pick a folder to search (subfolders included)."
                : "<br><br>Pick an SPR below, choose the SPR file yourself, or pick a folder to search (subfolders included).");
        msg.append(" The folder is remembered and searched automatically next time.</body></html>");

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel(msg.toString()), BorderLayout.NORTH);
        final JList<SprLocator.Candidate> list = new JList<SprLocator.Candidate>(r.candidates.toArray(new SprLocator.Candidate[0]));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        if (!r.candidates.isEmpty()) {
            list.setSelectedIndex(0);
            JScrollPane sp = new JScrollPane(list);
            sp.setPreferredSize(new Dimension(640, Math.min(160, 26 + 20 * r.candidates.size())));
            sp.setBorder(BorderFactory.createTitledBorder("SPR files with matching SEQUENCE values"));
            panel.add(sp, BorderLayout.CENTER);
        }
        List<String> options = new ArrayList<String>();
        if (!r.candidates.isEmpty()) options.add("Use selected");
        options.add("Choose SPR file…");
        options.add("Search a folder…");
        options.add("Cancel");
        int choice = JOptionPane.showOptionDialog(parent, panel, "Aurora IndexSort — locate SPR", JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options.toArray(), options.get(0));
        if (choice < 0) return;
        String picked = options.get(choice);
        if (picked.equals("Use selected")) {
            SprLocator.Candidate c = list.getSelectedValue();
            if (c != null && confirm(parent, c)) {
                Settings.rememberSprFolder(c.spr.file.getAbsoluteFile().getParentFile());
                show(f, c.spr, parent, replace);
            } else resolve(f, r, parent, replace, headline);
        } else if (picked.equals("Choose SPR file…")) {
            File start = Settings.folder("lastSprDir");
            if (start == null) start = f.file.getAbsoluteFile().getParentFile();
            File s = chooseFile(parent, "Choose the SPR file for " + f.file.getName(), "spr", start);
            if (s == null) {
                resolve(f, r, parent, replace, headline);
                return;
            }
            File dir = s.getAbsoluteFile().getParentFile();
            Settings.folder("lastSprDir", dir);
            try {
                SprLocator.Candidate c = new SprLocator.Candidate(SprFile.read(s), f);
                if (c.matched == 0) {
                    JOptionPane.showMessageDialog(parent, "<html><body style='width:420px'>" + esc(s.getName()) + " was written for "
                            + esc(c.spr.fcsName) + " and none of its " + c.spr.size() + " events are in " + esc(f.file.getName())
                            + ".<br>Choose a different SPR.</body></html>", "Wrong SPR", JOptionPane.WARNING_MESSAGE);
                    resolve(f, r, parent, replace, headline);
                } else if (confirm(parent, c)) {
                    Settings.rememberSprFolder(dir);
                    show(f, c.spr, parent, replace);
                } else resolve(f, r, parent, replace, headline);
            } catch (Exception e) {
                error(parent, "Cannot read " + s.getName(), e);
                resolve(f, r, parent, replace, headline);
            }
        } else if (picked.equals("Search a folder…")) {
            File start = Settings.folder("lastSprDir");
            if (start == null) start = f.file.getAbsoluteFile().getParentFile();
            final File dir = chooseFolder(parent, "Choose a folder to search for SPR files (subfolders included)", start);
            if (dir == null) {
                resolve(f, r, parent, replace, headline);
                return;
            }
            Settings.folder("lastSprDir", dir);
            Settings.rememberSprFolder(dir);
            busy(parent, true);
            new SwingWorker<SprLocator.Result, Void>() {
                protected SprLocator.Result doInBackground() {
                    List<Object[]> scope = new ArrayList<Object[]>();
                    scope.add(new Object[]{dir, 4});
                    return SprLocator.search(f, scope);
                }

                protected void done() {
                    busy(parent, false);
                    try {
                        SprLocator.Result found = get();
                        if (found.chosen != null) show(f, found.chosen.spr, parent, replace);
                        else resolve(f, found, parent, replace, found.candidates.isEmpty()
                                ? "<b>No SPR for " + esc(f.file.getName()) + " in " + esc(dir.getName()) + ".</b>" : null);
                    } catch (InterruptedException | ExecutionException e) {
                        error(parent, "Folder search failed", e);
                    }
                }
            }.execute();
        }
    }

    /** Ask before using an SPR that is not a clean match. */
    static boolean confirm(Component parent, SprLocator.Candidate c) {
        if (c.nameMatches && c.complete()) return true;
        String why = (c.nameMatches ? "" : "It was written for <b>" + esc(c.spr.fcsName) + "</b>, not this file.<br>")
                + c.matched + " of its " + c.spr.size() + " sorted events are in this FCS"
                + (c.complete() ? " (all of them)." : ". Missing events will not appear.");
        return JOptionPane.showConfirmDialog(parent, "<html><body style='width:420px'>Use " + esc(c.spr.file.getName()) + "?<br><br>"
                + why + "</body></html>", "Check SPR", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }

    static File chooseFile(Component parent, String title, final String ext, File dir) {
        JFileChooser c = new JFileChooser(dir);
        c.setDialogTitle(title);
        c.setFileFilter(new FileFilter() {
            public boolean accept(File f) {
                return f.isDirectory() || f.getName().toLowerCase(Locale.ROOT).endsWith("." + ext);
            }

            public String getDescription() {
                return ext.toUpperCase(Locale.ROOT) + " files";
            }
        });
        return c.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION ? c.getSelectedFile() : null;
    }

    static File chooseFolder(Component parent, String title, File dir) {
        JFileChooser c = new JFileChooser(dir);
        c.setDialogTitle(title);
        c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        c.setAcceptAllFileFilterUsed(false);
        c.setApproveButtonText("Search");
        if (c.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return null;
        File f = c.getSelectedFile();
        return f != null && f.isDirectory() ? f : f != null ? f.getParentFile() : null;
    }

    static void busy(Component c, boolean on) {
        Component root = c == null ? null : SwingUtilities.getRoot(c);
        if (root != null) root.setCursor(on ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : null);
    }

    static void error(Component parent, String title, Throwable e) {
        while ((e instanceof ExecutionException || e.getCause() != null && e.getMessage() == null) && e.getCause() != null) e = e.getCause();
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        JOptionPane.showMessageDialog(parent, m, "Aurora IndexSort — " + title, JOptionPane.ERROR_MESSAGE);
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
