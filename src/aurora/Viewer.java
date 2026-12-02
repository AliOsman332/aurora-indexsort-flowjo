package aurora;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/** The viewer window: scatter plot of the sort FCS linked to a 96-well plate map. */
public final class Viewer extends JFrame {
    static final String VERSION = "0.5.0";

    static final Color DOT = new Color(27, 41, 76, 215);
    static final Color BACKGROUND_DOT = new Color(150, 156, 165);
    static final Color HIGHLIGHT = new Color(218, 117, 15);
    static final Color LABEL = new Color(20, 73, 105);

    final SortData d;
    final JComboBox<String> x, y, base;
    final JLabel status = new JLabel(), files = new JLabel();
    final Plot plot;
    final Plate plate;
    final JSplitPane split;
    final JPanel right;
    final Axis[] axesX, axesY;
    final JToggleButton showPlate = new JToggleButton("Plate", true), labels = new JToggleButton("Well labels"),
            square = new JToggleButton("Square", true), onlyInPop = new JToggleButton("Sorted cells in gate only");
    /** Background: 0 = all events, 1 = none, 2.. = populations, last = "Load population…". */
    final JComboBox<String> backgroundBox = new JComboBox<String>();
    final JLabel backgroundLabel = new JLabel("Background");
    final JSpinner dots = new JSpinner(new SpinnerNumberModel(5, 2, 16, 1));
    /** Selected / hovered FCS event (-1 for none); hovered plate well (-1 for none). */
    int selected = -1, hover = -1, hoverWell = -1, divider = 800;

    /** Opens the viewer for an FCS (or asks for one). Safe to call from any thread. */
    public static void launch(final File f) {
        Runnable r = new Runnable() {
            public void run() {
                Loader.open(f, null, null);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    public Viewer(SortData data) {
        super("Aurora IndexSort Viewer " + VERSION + " — " + data.fcs.file.getName());
        d = data;
        FcsFile f = d.fcs;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        axesX = new Axis[f.parameterCount];
        axesY = new Axis[f.parameterCount];
        for (int i = 0; i < f.parameterCount; i++) {
            axesX[i] = restoreAxis(new Axis(f, i), "X");
            axesY[i] = restoreAxis(new Axis(f, i), "Y");
        }
        x = new JComboBox<String>(f.labels);
        y = new JComboBox<String>(f.labels);
        x.setMaximumRowCount(24);
        y.setMaximumRowCount(24);
        x.setSelectedIndex(firstParameter(Settings.get("xParam", "BV650-A"), 0));
        y.setSelectedIndex(firstParameter(Settings.get("yParam", "FITC-A"), Math.min(1, f.parameterCount - 1)));
        base = new JComboBox<String>(new String[]{"0 = A1", "1 = A1"});
        base.setSelectedIndex(Settings.getInt("base", 0) == 1 ? 1 : 0);
        dots.setValue(Math.max(2, Math.min(16, Settings.getInt("dotSize", 5))));
        labels.setSelected(Settings.getBool("labels", false));
        square.setSelected(Settings.getBool("square", true));
        boolean hasBackground = d.indexed.length < d.eventCount();
        backgroundBox.setVisible(hasBackground);
        backgroundLabel.setVisible(hasBackground);
        onlyInPop.setVisible(false);
        plot = new Plot();
        plate = new Plate();

        setJMenuBar(menus());

        JPanel top = new JPanel(new GridLayout(0, 1));
        JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 3));
        line.add(new JLabel("X"));
        line.add(x);
        line.add(tip(button("T", new Runnable() {
            public void run() {
                menu(true);
            }
        }), "X-axis transform and range"));
        line.add(new JLabel("Y"));
        line.add(y);
        line.add(tip(button("T", new Runnable() {
            public void run() {
                menu(false);
            }
        }), "Y-axis transform and range"));
        line.add(tip(button("⇄", new Runnable() {
            public void run() {
                int xi = x.getSelectedIndex();
                x.setSelectedIndex(y.getSelectedIndex());
                y.setSelectedIndex(xi);
            }
        }), "Swap X and Y"));
        top.add(line);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 3));
        tools.add(tip(button("Fit data", new Runnable() {
            public void run() {
                fit();
            }
        }), "Fit all events (double-click the plot does the same)"));
        tools.add(button("Full range", new Runnable() {
            public void run() {
                ax().full();
                ay().full();
                refresh();
            }
        }));
        tools.add(button("+", new Runnable() {
            public void run() {
                zoom(0.7);
            }
        }));
        tools.add(button("−", new Runnable() {
            public void run() {
                zoom(1 / 0.7);
            }
        }));
        tools.add(square);
        tools.add(labels);
        tools.add(new JLabel("Dot size"));
        tools.add(dots);
        tools.add(showPlate);
        top.add(tools);
        if (hasBackground) {
            JPanel bg = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 3));
            bg.add(backgroundLabel);
            bg.add(tip(backgroundBox, "Grey background events: all events, none, or a gated population exported from FlowJo"));
            bg.add(tip(onlyInPop, "Hide sorted cells that are outside the selected population (otherwise drawn as open circles)"));
            top.add(bg);
        }
        add(top, BorderLayout.NORTH);

        right = new JPanel(new BorderLayout(4, 5));
        right.setBorder(BorderFactory.createEmptyBorder(10, 8, 10, 8));
        JLabel pl = new JLabel("96-well plate", SwingConstants.CENTER);
        pl.setFont(pl.getFont().deriveFont(Font.BOLD, 15));
        right.add(pl, BorderLayout.NORTH);
        right.add(plate, BorderLayout.CENTER);
        JPanel footer = new JPanel(new GridLayout(0, 1, 0, 4));
        footer.add(new JLabel(d.indexed.length + " indexed events • click a well", SwingConstants.CENTER));
        JPanel bn = new JPanel(new FlowLayout(FlowLayout.CENTER, 3, 0));
        bn.add(new JLabel("SPR numbering"));
        bn.add(base);
        footer.add(bn);
        footer.add(new JLabel("Confirm A1 convention in SpectroFlo", SwingConstants.CENTER));
        right.add(footer, BorderLayout.SOUTH);
        right.setMinimumSize(new Dimension(170, 0));
        plot.setMinimumSize(new Dimension(220, 180));
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, plot, right);
        split.setContinuousLayout(true);
        split.setResizeWeight(1);
        split.setOneTouchExpandable(true);
        split.setDividerSize(9);
        add(split, BorderLayout.CENTER);

        JPanel south = new JPanel(new GridLayout(0, 1));
        status.setBorder(BorderFactory.createEmptyBorder(5, 10, 2, 10));
        files.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
        files.setForeground(Color.GRAY);
        files.setText(sourceText());
        files.setToolTipText("<html>FCS: " + Loader.esc(d.fcs.file.getPath()) + "<br>SPR: " + Loader.esc(d.spr.file.getPath())
                + (d.check == null ? "" : "<br>" + Loader.esc(d.check.message)) + "</html>");
        if (d.check != null && d.check.status != TubeCheck.Status.VERIFIED) files.setForeground(new Color(170, 60, 0));
        south.add(status);
        south.add(files);
        add(south, BorderLayout.SOUTH);

        ActionListener change = new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                hover = -1;
                saveView();
                refresh();
            }
        };
        x.addActionListener(change);
        y.addActionListener(change);
        base.addActionListener(change);
        labels.addActionListener(change);
        square.addActionListener(change);
        onlyInPop.addActionListener(change);
        lastBackground = d.populations.isEmpty() ? ALL : d.populations.get(d.populations.size() - 1);
        rebuildBackgroundBox(lastBackground);
        backgroundBox.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                backgroundChanged();
            }
        });
        if (!d.populations.isEmpty()) applyGateAxes(d.populations.get(d.populations.size() - 1));
        findWorkspace();
        dots.addChangeListener(new javax.swing.event.ChangeListener() {
            public void stateChanged(javax.swing.event.ChangeEvent e) {
                saveView();
                refresh();
            }
        });
        showPlate.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                togglePlate();
            }
        });
        keys();
        setMinimumSize(new Dimension(860, 460));
        setSize(1160, 820);
        setLocationByPlatform(true);
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                split.setDividerLocation(Math.max(220, split.getWidth() - 300));
            }
        });
        refresh();
    }

    String sourceText() {
        String s = "FCS: " + d.fcs.file.getName() + "   •   SPR: " + d.spr.file.getName() + "   •   "
                + d.indexed.length + " indexed / " + d.eventCount() + " events";
        if (d.sprMissing > 0) s += "   •   ⚠ " + d.sprMissing + " SPR events not in this FCS";
        if (workspace != null) s += "   •   gates: " + workspace.file.getName();
        if (d.check != null)
            s += d.check.status == TubeCheck.Status.VERIFIED ? "   •   ✓ same tube" : "   •   ⚠ TUBE NOT VERIFIED";
        return s;
    }

    int firstParameter(String name, int fallback) {
        int i = d.fcs.parameter(name);
        return i >= 0 ? i : fallback;
    }

    // ---------------------------------------------------------------- menus & keys

    JMenuBar menus() {
        JMenuBar bar = new JMenuBar();
        int mod = Toolkit.getDefaultToolkit().getMenuShortcutKeyMask();
        JMenu file = new JMenu("File");
        file.add(item("Open FCS…", KeyStroke.getKeyStroke(KeyEvent.VK_O, mod), new Runnable() {
            public void run() {
                Loader.open(null, Viewer.this, null);
            }
        }));
        file.add(item("Change SPR file…", null, new Runnable() {
            public void run() {
                Loader.changeSpr(Viewer.this);
            }
        }));
        file.add(item("Load gated population (FlowJo export)…", null, new Runnable() {
            public void run() {
                loadPopulation();
            }
        }));
        file.add(item("Read gates from a FlowJo workspace…", null, new Runnable() {
            public void run() {
                chooseWorkspace();
            }
        }));
        file.addSeparator();
        file.add(item("Export FCS + wells…", KeyStroke.getKeyStroke(KeyEvent.VK_E, mod), new Runnable() {
            public void run() {
                exportFcs();
            }
        }));
        file.add(item("Export well table (CSV)…", null, new Runnable() {
            public void run() {
                exportCsv();
            }
        }));
        file.add(item("Save plot as PNG…", KeyStroke.getKeyStroke(KeyEvent.VK_S, mod), new Runnable() {
            public void run() {
                savePng();
            }
        }));
        file.addSeparator();
        file.add(item("Forget remembered SPR folders", null, new Runnable() {
            public void run() {
                List<File> list = Settings.sprFolders();
                Settings.clearSprFolders();
                JOptionPane.showMessageDialog(Viewer.this, list.isEmpty() ? "No folders were remembered."
                        : "Forgot " + list.size() + " folder(s). SPRs are still found next to the FCS.");
            }
        }));
        file.add(item("Close", KeyStroke.getKeyStroke(KeyEvent.VK_W, mod), new Runnable() {
            public void run() {
                dispose();
            }
        }));
        bar.add(file);
        JMenu help = new JMenu("Help");
        help.add(item("Mouse & keyboard…", null, new Runnable() {
            public void run() {
                JOptionPane.showMessageDialog(Viewer.this, "<html><body style='width:400px'>"
                        + "<b>Hover</b> a dot: its well is highlighted on the plate.<br>"
                        + "<b>Hover</b> a well: its event(s) are ringed on the plot.<br>"
                        + "<b>Click</b> a dot or a well to select it; click again to cycle overlapping events.<br>"
                        + "<b>← / →</b> step through sorted events in sort order. <b>Esc</b> clears the selection.<br><br>"
                        + "<b>Scroll</b>: zoom both axes around the cursor. <b>Shift</b>+scroll: X only. <b>Alt/Option</b>+scroll: Y only.<br>"
                        + "<b>Drag</b> a box: zoom in. <b>Right-drag</b> or <b>Shift+drag</b>: pan. <b>Double-click</b>: fit data.<br><br>"
                        + "SPR files are found automatically next to the FCS, one folder up, and in folders you picked before."
                        + " Use File → Change SPR file… to pick another.</body></html>", "Aurora IndexSort " + VERSION, JOptionPane.PLAIN_MESSAGE);
            }
        }));
        help.add(item("Documentation and bug reports (GitHub)…", null, new Runnable() {
            public void run() {
                String url = "https://github.com/AliOsman332/aurora-indexsort-flowjo";
                try {
                    java.awt.Desktop.getDesktop().browse(new java.net.URI(url));
                } catch (Throwable t) {
                    JOptionPane.showMessageDialog(Viewer.this, url, "Aurora IndexSort " + VERSION, JOptionPane.PLAIN_MESSAGE);
                }
            }
        }));
        bar.add(help);
        return bar;
    }

    JMenuItem item(String name, KeyStroke key, final Runnable r) {
        JMenuItem i = new JMenuItem(name);
        if (key != null) i.setAccelerator(key);
        i.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
        return i;
    }

    void keys() {
        JComponent root = getRootPane();
        bind(root, "LEFT", "prev", new Runnable() {
            public void run() {
                step(-1);
            }
        });
        bind(root, "RIGHT", "next", new Runnable() {
            public void run() {
                step(1);
            }
        });
        bind(root, "ESCAPE", "clear", new Runnable() {
            public void run() {
                selected = -1;
                refresh();
            }
        });
    }

    void bind(JComponent c, String key, String name, final Runnable r) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        c.getActionMap().put(name, new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    /** Moves the selection to the next/previous index-sorted event in SPR order. */
    void step(int dir) {
        int n = d.indexed.length;
        if (n == 0) return;
        int at = -1;
        for (int i = 0; i < n; i++) if (d.indexed[i] == selected) at = i;
        at = at < 0 ? (dir > 0 ? 0 : n - 1) : (at + dir + n) % n;
        selected = d.indexed[at];
        hover = -1;
        refresh();
    }

    // ---------------------------------------------------------------- settings

    Axis restoreAxis(Axis a, String which) {
        String s = Settings.get("axis" + which + "." + d.fcs.names[a.parameter], null);
        if (s == null) return a;
        try {
            String[] p = s.split("\\|");
            Axis t = new Axis(d.fcs, a.parameter);
            t.mode = Axis.Mode.valueOf(p[0]);
            t.t = Double.parseDouble(p[1]);
            t.m = Double.parseDouble(p[2]);
            t.w = Double.parseDouble(p[3]);
            t.a = Double.parseDouble(p[4]);
            t.cofactor = Double.parseDouble(p[5]);
            t.lo = Double.parseDouble(p[6]);
            t.hi = Double.parseDouble(p[7]);
            t.validate();
            a.copyFrom(t);
        } catch (Exception ignored) {
            // stale or invalid settings: keep defaults
        }
        return a;
    }

    void saveAxis(Axis a, String which) {
        Settings.put("axis" + which + "." + d.fcs.names[a.parameter],
                a.mode + "|" + a.t + "|" + a.m + "|" + a.w + "|" + a.a + "|" + a.cofactor + "|" + a.lo + "|" + a.hi);
    }

    void saveView() {
        Settings.put("xParam", d.fcs.names[x.getSelectedIndex()]);
        Settings.put("yParam", d.fcs.names[y.getSelectedIndex()]);
        Settings.put("base", "" + base.getSelectedIndex());
        Settings.put("dotSize", "" + dots.getValue());
        Settings.put("labels", "" + labels.isSelected());
        Settings.put("square", "" + square.isSelected());
    }

    @Override
    public void dispose() {
        try {
            saveAxis(ax(), "X");
            saveAxis(ay(), "Y");
            saveView();
        } catch (Exception ignored) {
        }
        super.dispose();
    }

    // ---------------------------------------------------------------- actions

    static JButton button(String s, final Runnable r) {
        JButton b = new JButton(s);
        b.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
        return b;
    }

    static <T extends JComponent> T tip(T c, String tip) {
        c.setToolTipText(tip);
        return c;
    }

    Axis ax() {
        return axesX[x.getSelectedIndex()];
    }

    Axis ay() {
        return axesY[y.getSelectedIndex()];
    }

    int numbering() {
        return base.getSelectedIndex();
    }

    void fit() {
        int[] events = fitEvents();
        ax().fit(events);
        ay().fit(events);
        refresh();
    }

    // ---------------------------------------------------------------- background / populations

    /** Entries behind the Background list: ALL, NONE, Population, Workspace.Pop, LOAD_FCS, LOAD_WSP. */
    final List<Object> bgItems = new ArrayList<Object>();
    static final String ALL = "All events", NONE = "None", LOAD_FCS = "Load exported population FCS…",
            LOAD_WSP = "Read gates from a FlowJo workspace…";
    /** The FlowJo workspace in use and this file's sample in it (null until found). */
    Workspace workspace;
    Workspace.Sample wsSample;
    final java.util.Map<Workspace.Pop, Population> wsComputed = new java.util.HashMap<Workspace.Pop, Population>();

    Population activePopulation() {
        int k = backgroundBox.getSelectedIndex();
        Object o = k >= 0 && k < bgItems.size() ? bgItems.get(k) : null;
        if (o instanceof Population) return (Population) o;
        if (o instanceof Workspace.Pop) return wsComputed.get(o);
        return null;
    }

    boolean showBackground() {
        return d.indexed.length < d.eventCount() && bgItems.indexOf(NONE) != backgroundBox.getSelectedIndex();
    }

    /** Sorted cell is inside the active population (true when none is active). */
    boolean inGate(int event) {
        Population p = activePopulation();
        return p == null || p.member[event];
    }

    boolean sortedShown(int event) {
        return !onlyInPop.isSelected() || inGate(event);
    }

    /** Events to fit: background events in view plus shown sorted cells; null = every event. */
    int[] fitEvents() {
        Population p = activePopulation();
        if (showBackground() && p == null) return null;
        List<Integer> out = new ArrayList<Integer>();
        if (showBackground()) for (int i = 0; i < p.member.length; i++) if (p.member[i] && !d.isIndexed(i)) out.add(i);
        for (int e : d.indexed) if (sortedShown(e)) out.add(e);
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a.length == 0 ? d.indexed : a;
    }

    static String popLabel(Population p) {
        String s = p.name + " (" + p.count;
        if (p.flowJoCount >= 0 && p.flowJoCount != p.count) s += "; FlowJo " + p.flowJoCount;
        return s + " events)";
    }

    /** Rebuilds the Background list and selects {@code select} (an entry object), or ALL. */
    void rebuildBackgroundBox(Object select) {
        ActionListener[] ls = backgroundBox.getActionListeners();
        for (ActionListener l : ls) backgroundBox.removeActionListener(l);
        backgroundBox.removeAllItems();
        bgItems.clear();
        bgItems.add(ALL);
        bgItems.add(NONE);
        bgItems.addAll(d.populations);
        if (wsSample != null) for (Workspace.Pop p : wsSample.all()) bgItems.add(p);
        bgItems.add(LOAD_FCS);
        bgItems.add(LOAD_WSP);
        for (Object o : bgItems) {
            if (o instanceof Population) backgroundBox.addItem("Gate: " + popLabel((Population) o));
            else if (o instanceof Workspace.Pop) {
                Workspace.Pop p = (Workspace.Pop) o;
                StringBuilder ind = new StringBuilder();
                for (int i = 0; i < p.depth; i++) ind.append("   ");
                backgroundBox.addItem("FlowJo: " + ind + p.name + (p.flowJoCount >= 0 ? " (" + p.flowJoCount + ")" : "")
                        + (p.usable() ? "" : " — can't apply"));
            } else backgroundBox.addItem(o.toString());
        }
        int k = select == null ? 0 : bgItems.indexOf(select);
        backgroundBox.setSelectedIndex(k < 0 ? 0 : k);
        for (ActionListener l : ls) backgroundBox.addActionListener(l);
        onlyInPop.setVisible(activePopulation() != null);
    }

    Object lastBackground = ALL;

    void backgroundChanged() {
        int k = backgroundBox.getSelectedIndex();
        Object o = k >= 0 && k < bgItems.size() ? bgItems.get(k) : ALL;
        if (o == LOAD_FCS) {
            loadPopulation();
            return;
        }
        if (o == LOAD_WSP) {
            chooseWorkspace();
            return;
        }
        if (o instanceof Workspace.Pop && !wsComputed.containsKey(o)) {
            Workspace.Pop wp = (Workspace.Pop) o;
            Loader.busy(this, true);
            try {
                wsComputed.put(wp, Workspace.population(d.fcs, wsSample, wp, workspace.file));
            } catch (Exception e) {
                Loader.error(this, "Cannot apply FlowJo gate " + wp.path, e);
                rebuildBackgroundBox(lastBackground);
                refresh();
                return;
            } finally {
                Loader.busy(this, false);
            }
        }
        lastBackground = o;
        Population p = activePopulation();
        onlyInPop.setVisible(p != null);
        if (p != null) applyGateAxes(p);
        hover = -1;
        refresh();
    }

    void applyGateAxes(Population p) {
        if (p.gateAxes == null || p.gateAxes.length < 1) return;
        int xi = d.fcs.parameter(p.gateAxes[0]), yi = p.gateAxes.length > 1 ? d.fcs.parameter(p.gateAxes[1]) : -1;
        if (xi >= 0) x.setSelectedIndex(xi);
        if (yi >= 0) y.setSelectedIndex(yi);
    }

    /** Uses a workspace: lists its gates for this file. Returns false if the file isn't in it. */
    boolean useWorkspace(Workspace w) {
        Workspace.Sample s = w.sampleFor(d.fcs.file);
        if (s == null) return false;
        workspace = w;
        wsSample = s;
        wsComputed.clear();
        // a population handed over by FlowJo: take its axes from the matching workspace gate
        for (Population p : d.populations) {
            Workspace.Pop m = matchPopulation(s, p);
            if (m != null && m.axes() != null) p.gateAxes = m.axes();
        }
        return true;
    }

    /**
     * The workspace population that a FlowJo-exported population came from: same name (if known),
     * and the same number of events (within 0.5%). Returns null if unsure.
     */
    static Workspace.Pop matchPopulation(Workspace.Sample s, Population p) {
        Workspace.Pop best = null;
        int matches = 0;
        for (Workspace.Pop w : s.all()) {
            if (w.flowJoCount < 0 || Math.abs(w.flowJoCount - p.count) > Math.max(2, p.count * 0.005)) continue;
            boolean nameOk = p.name == null || p.name.equals(w.name) || p.name.endsWith("/" + w.name) || p.name.equals("Gated population");
            if (!nameOk) continue;
            if (best == null || Math.abs(w.flowJoCount - p.count) < Math.abs(best.flowJoCount - p.count)) best = w;
            matches++;
        }
        return matches == 1 || (best != null && best.flowJoCount == p.count) ? best : null;
    }

    /** Looks for a saved FlowJo workspace containing this file (after the window opens). */
    void findWorkspace() {
        if (d.indexed.length >= d.eventCount()) return; // index-sort-only file: nothing to gate
        new javax.swing.SwingWorker<Workspace, Void>() {
            protected Workspace doInBackground() throws Exception {
                for (File f : Workspace.findFor(d.fcs.file)) return Workspace.read(f);
                return null;
            }

            protected void done() {
                try {
                    Workspace w = get();
                    if (w != null && useWorkspace(w)) {
                        Object keep = lastBackground;
                        rebuildBackgroundBox(keep);
                        Population p = activePopulation();
                        if (p != null) applyGateAxes(p);
                        files.setText(sourceText());
                        refresh();
                    }
                } catch (Exception ignored) {
                    // no workspace: the list keeps "Read gates from a FlowJo workspace…"
                }
            }
        }.execute();
    }

    void chooseWorkspace() {
        File start = Settings.folder("lastWspDir");
        File f = Loader.chooseFile(this, "Choose the saved FlowJo workspace (.wsp) that contains " + d.fcs.file.getName(), "wsp",
                start != null ? start : d.fcs.file.getAbsoluteFile().getParentFile());
        if (f == null) {
            rebuildBackgroundBox(lastBackground);
            refresh();
            return;
        }
        Settings.folder("lastWspDir", f.getAbsoluteFile().getParentFile());
        try {
            Workspace w = Workspace.read(f);
            if (!useWorkspace(w)) {
                JOptionPane.showMessageDialog(this, f.getName() + " has no sample for " + d.fcs.file.getName()
                        + ".\nSave the workspace in FlowJo after adding this file, then try again.", "Not in this workspace", JOptionPane.WARNING_MESSAGE);
                rebuildBackgroundBox(lastBackground);
            } else {
                rebuildBackgroundBox(lastBackground);
                files.setText(sourceText());
                if (wsSample.all().isEmpty())
                    JOptionPane.showMessageDialog(this, "The workspace has no gates for " + d.fcs.file.getName() + " yet. Save it in FlowJo after gating.");
                else backgroundBox.showPopup();
            }
        } catch (Exception e) {
            rebuildBackgroundBox(lastBackground);
            Loader.error(this, "Cannot read " + f.getName(), e);
        }
        refresh();
    }

    /** Background → Load exported population FCS: an FCS exported by FlowJo for one gate, matched by SEQUENCE. */
    void loadPopulation() {
        File start = Settings.folder("lastPopulationDir");
        final File f = Loader.chooseFile(this, "Choose the FCS FlowJo exported for a gated population (include SEQUENCE)", "fcs",
                start != null ? start : d.fcs.file.getAbsoluteFile().getParentFile());
        if (f == null) {
            rebuildBackgroundBox(lastBackground);
            refresh();
            return;
        }
        Settings.folder("lastPopulationDir", f.getAbsoluteFile().getParentFile());
        Loader.busy(this, true);
        new javax.swing.SwingWorker<Population, Void>() {
            protected Population doInBackground() throws Exception {
                return Population.fromFile(d.fcs, f, null);
            }

            protected void done() {
                Loader.busy(Viewer.this, false);
                try {
                    Population p = get();
                    if (wsSample != null) {
                        Workspace.Pop m = matchPopulation(wsSample, p);
                        if (m != null && m.axes() != null) p.gateAxes = m.axes();
                    }
                    d.populations.add(p);
                    rebuildBackgroundBox(p);
                    backgroundChanged();
                } catch (Exception e) {
                    rebuildBackgroundBox(lastBackground);
                    Loader.error(Viewer.this, "Cannot use " + f.getName(), e);
                    refresh();
                }
            }
        }.execute();
    }

    void zoom(double f) {
        ax().zoom(0.5, f);
        ay().zoom(0.5, f);
        refresh();
    }

    void togglePlate() {
        if (!showPlate.isSelected()) {
            divider = split.getDividerLocation();
            right.setVisible(false);
            split.setDividerSize(0);
            split.setDividerLocation(1.0);
        } else {
            right.setVisible(true);
            split.setDividerSize(9);
            split.setDividerLocation(Math.min(divider, Math.max(220, split.getWidth() - 175)));
        }
        split.revalidate();
        refresh();
    }

    void menu(final boolean isX) {
        final Axis a = isX ? ax() : ay();
        JPopupMenu menu = new JPopupMenu();
        for (final Axis.Mode mode : Axis.Mode.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.label, a.mode == mode);
            item.addActionListener(new ActionListener() {
                public void actionPerformed(ActionEvent e) {
                    a.mode = mode;
                    a.full();
                    refresh();
                }
            });
            menu.add(item);
        }
        menu.addSeparator();
        menu.add(item("Fit data", null, new Runnable() {
            public void run() {
                a.fit(fitEvents());
                refresh();
            }
        }));
        menu.add(item("Full range", null, new Runnable() {
            public void run() {
                a.full();
                refresh();
            }
        }));
        menu.add(item("Customize axis…", null, new Runnable() {
            public void run() {
                customize(a, isX);
            }
        }));
        JComboBox<?> anchor = isX ? x : y;
        menu.show(anchor, 0, anchor.getHeight());
    }

    void customize(final Axis a, boolean isX) {
        final JComboBox<Axis.Mode> mode = new JComboBox<Axis.Mode>(Axis.Mode.values());
        mode.setSelectedItem(a.mode);
        final JTextField min = new JTextField(fmt(a.lo)), max = new JTextField(fmt(a.hi)), top = new JTextField(fmt(a.t)),
                m = new JTextField("" + a.m), w = new JTextField("" + a.w), neg = new JTextField("" + a.a),
                cof = new JTextField("" + a.cofactor);
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 5));
        String[] names = {"Transform", "Minimum (raw)", "Maximum (raw)", "T: top of scale", "M: positive decades",
                "W: linear width (decades)", "A: extra negative decades", "Arcsinh cofactor"};
        JComponent[] fields = {mode, min, max, top, m, w, neg, cof};
        for (int i = 0; i < names.length; i++) {
            p.add(new JLabel(names[i]));
            p.add(fields[i]);
        }
        JButton full = button("Use full transform range", new Runnable() {
            public void run() {
                try {
                    Axis tmp = new Axis(d.fcs, a.parameter);
                    tmp.mode = (Axis.Mode) mode.getSelectedItem();
                    tmp.t = parse(top);
                    tmp.m = parse(m);
                    tmp.w = parse(w);
                    tmp.a = parse(neg);
                    tmp.cofactor = parse(cof);
                    if (tmp.t <= 0 || tmp.m <= 0 || tmp.m > 12 || tmp.w < 0 || 2 * tmp.w > tmp.m || tmp.a < 0
                            || tmp.a > tmp.m - 2 * tmp.w || tmp.cofactor <= 0)
                        throw new IllegalArgumentException("Invalid transform parameters");
                    tmp.full();
                    tmp.validate();
                    min.setText(fmt(tmp.lo));
                    max.setText(fmt(tmp.hi));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(Viewer.this, ex.getMessage());
                }
            }
        });
        p.add(full);
        p.add(new JLabel("Raw limits are independent."));
        while (JOptionPane.showConfirmDialog(this, p, (isX ? "X" : "Y") + " — Customize axis", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                Axis tmp = new Axis(d.fcs, a.parameter);
                tmp.mode = (Axis.Mode) mode.getSelectedItem();
                tmp.t = parse(top);
                tmp.m = parse(m);
                tmp.w = parse(w);
                tmp.a = parse(neg);
                tmp.cofactor = parse(cof);
                tmp.lo = parse(min);
                tmp.hi = parse(max);
                tmp.validate();
                a.copyFrom(tmp);
                refresh();
                break;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Check settings", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    static double parse(JTextField f) {
        return Double.parseDouble(f.getText().trim().replace("−", "-"));
    }

    static String fmt(double v) {
        return Double.toString(v);
    }

    static String tick(double v) {
        if (v == 0) return "0";
        if (Math.abs(v) >= 1000 || Math.abs(v) < 0.01) {
            double power = Math.log10(Math.abs(v));
            if (Math.abs(power - Math.rint(power)) < 1e-7) return (v < 0 ? "−" : "") + "10" + superscript((int) Math.rint(power));
            return String.format(Locale.ROOT, "%.2g", v);
        }
        return String.format(Locale.ROOT, "%.3g", v).replaceAll("(\\.[0-9]*?)0+$", "$1").replaceAll("\\.$", "");
    }

    static String superscript(int n) {
        String digits = "⁰¹²³⁴⁵⁶⁷⁸⁹";
        StringBuilder s = new StringBuilder();
        for (char c : Integer.toString(n).toCharArray()) s.append(c == '-' ? '⁻' : digits.charAt(c - '0'));
        return s.toString();
    }

    String info(int i) {
        return "Well " + d.well(i, numbering()) + (d.isIndexed(i) ? " | sort #" + d.sortOrder[i] : " | not index-sorted")
                + " | event " + (i + 1) + " | SEQUENCE " + d.sequence[i]
                + (activePopulation() == null ? "" : inGate(i) ? " | in gate" : " | OUTSIDE gate");
    }

    String value(int event, int parameter) {
        return String.format(Locale.ROOT, "%.6g", d.fcs.values[parameter][event]);
    }

    void refresh() {
        int active = hover >= 0 ? hover : selected;
        String s;
        if (active >= 0)
            s = info(active) + " | " + d.fcs.labels[x.getSelectedIndex()] + ": " + value(active, x.getSelectedIndex())
                    + " | " + d.fcs.labels[y.getSelectedIndex()] + ": " + value(active, y.getSelectedIndex());
        else if (hoverWell >= 0)
            s = "Well " + SortData.wellName(hoverWell) + ": " + eventsInWell(hoverWell).size() + " indexed event(s)";
        else
            s = "Hover: well • Scroll: zoom • Drag: zoom box • Right/Shift-drag: pan • Double-click: fit • ←/→: step through sort order";
        status.setText(s);
        plot.repaint();
        plate.repaint();
    }

    List<Integer> eventsInWell(int well) {
        List<Integer> out = new ArrayList<Integer>();
        for (int e : d.indexed) if (d.wellIndex(e, numbering()) == well) out.add(e);
        return out;
    }

    File chooseSave(String title, String suffix, String ext) {
        File dir = d.fcs.file.getAbsoluteFile().getParentFile();
        File last = Settings.folder("lastExportDir");
        JFileChooser c = new JFileChooser(last != null ? last : dir);
        c.setDialogTitle(title);
        c.setSelectedFile(new File(last != null ? last : dir, d.fcs.file.getName().replaceFirst("(?i)\\.fcs$", "") + suffix + "." + ext));
        if (c.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        File f = c.getSelectedFile();
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith("." + ext)) f = new File(f.getPath() + "." + ext);
        Settings.folder("lastExportDir", f.getAbsoluteFile().getParentFile());
        if (f.exists()) {
            JOptionPane.showMessageDialog(this, f.getName() + " already exists. Choose a new name; existing files are never overwritten.",
                    "File exists", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return f;
    }

    void exportFcs() {
        File f = chooseSave("Export FCS with well channels", "_Wells", "fcs");
        if (f == null) return;
        try {
            Exports.wellFcs(d, numbering(), f);
            JOptionPane.showMessageDialog(this, "Saved " + f.getName()
                    + "\nImport it in FlowJo and gate on WELL_ID (1=A1 … 96=H12; 0 = not index-sorted), WELL_ROW or WELL_COLUMN.");
        } catch (Exception ex) {
            Loader.error(this, "Export failed", ex);
        }
    }

    void exportCsv() {
        File f = chooseSave("Export event-to-well table", "_Wells", "csv");
        if (f == null) return;
        try {
            Exports.csvTable(d, numbering(), f);
            JOptionPane.showMessageDialog(this, "Saved " + f.getName() + " (" + d.indexed.length + " rows, sort order).");
        } catch (Exception ex) {
            Loader.error(this, "Export failed", ex);
        }
    }

    void savePng() {
        File f = chooseSave("Save plot as PNG", "_" + d.fcs.names[x.getSelectedIndex()] + "_vs_" + d.fcs.names[y.getSelectedIndex()], "png");
        if (f == null) return;
        try {
            writePng(plot, f, 2);
        } catch (Exception ex) {
            Loader.error(this, "Save failed", ex);
        }
    }

    static void writePng(JComponent c, File f, int scale) throws IOException {
        BufferedImage img = new BufferedImage(Math.max(1, c.getWidth() * scale), Math.max(1, c.getHeight() * scale), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(scale, scale);
        c.paint(g);
        g.dispose();
        if (!ImageIO.write(img, "png", f)) throw new IOException("PNG writer unavailable");
    }

    // ---------------------------------------------------------------- plate

    final class Plate extends JPanel {
        int left, top, step;

        Plate() {
            setBackground(Color.WHITE);
            setToolTipText("");
            MouseAdapter m = new MouseAdapter() {
                public void mouseClicked(MouseEvent e) {
                    int k = wellAt(e);
                    if (k < 0) return;
                    List<Integer> in = eventsInWell(k);
                    if (in.isEmpty()) return;
                    int at = in.indexOf(selected);
                    selected = in.get((at + 1) % in.size());
                    hover = -1;
                    refresh();
                }

                public void mouseMoved(MouseEvent e) {
                    int k = wellAt(e);
                    if (k != hoverWell) {
                        hoverWell = k;
                        refresh();
                    }
                }

                public void mouseExited(MouseEvent e) {
                    hoverWell = -1;
                    refresh();
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        int wellAt(MouseEvent e) {
            if (step < 1 || e.getX() < left || e.getY() < top) return -1;
            int c = (e.getX() - left) / step, r = (e.getY() - top) / step;
            return c < 12 && r < 8 ? r * 12 + c : -1;
        }

        public String getToolTipText(MouseEvent e) {
            int k = wellAt(e);
            if (k < 0) return null;
            StringBuilder s = new StringBuilder("<html><b>" + SortData.wellName(k) + "</b>");
            List<Integer> in = eventsInWell(k);
            if (in.isEmpty()) s.append("<br>empty");
            for (int i : in) s.append("<br>").append(info(i));
            return s.append("</html>").toString();
        }

        protected void paintComponent(Graphics gg) {
            super.paintComponent(gg);
            Graphics2D g = (Graphics2D) gg.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            step = Math.max(1, Math.min((getWidth() - 24) / 12, (getHeight() - 28) / 8));
            left = Math.max(16, (getWidth() - 12 * step) / 2);
            top = 22;
            int rad = Math.max(1, step / 2 - 2);
            g.setFont(new Font("SansSerif", Font.PLAIN, Math.max(8, Math.min(12, step / 2))));
            for (int c = 0; c < 12; c++) {
                String z = "" + (c + 1);
                g.setColor(Color.DARK_GRAY);
                g.drawString(z, left + c * step + step / 2 - g.getFontMetrics().stringWidth(z) / 2, top - 5);
            }
            int[] count = new int[96], inGateCount = new int[96];
            for (int e : d.indexed) {
                int k = d.wellIndex(e, numbering());
                if (k >= 0) {
                    count[k]++;
                    if (inGate(e)) inGateCount[k]++;
                }
            }
            int active = hover >= 0 ? hover : selected;
            int activeWell = active >= 0 ? d.wellIndex(active, numbering()) : -1;
            for (int r = 0; r < 8; r++) {
                g.setColor(Color.DARK_GRAY);
                g.drawString("" + (char) ('A' + r), left - 14, top + r * step + step / 2 + 4);
                for (int c = 0; c < 12; c++) {
                    int k = r * 12 + c, cx = left + c * step + step / 2, cy = top + r * step + step / 2;
                    boolean on = k == activeWell, hovered = k == hoverWell;
                    g.setColor(on ? new Color(255, 180, 58) : inGateCount[k] > 0 ? new Color(110, 188, 166) : count[k] > 0 ? new Color(205, 230, 222) : new Color(233, 236, 239));
                    g.fillOval(cx - rad, cy - rad, 2 * rad, 2 * rad);
                    g.setColor(on ? new Color(165, 91, 5) : hovered ? HIGHLIGHT : new Color(155, 163, 170));
                    g.setStroke(new BasicStroke(hovered ? 2.5f : 1f));
                    g.drawOval(cx - rad, cy - rad, 2 * rad, 2 * rad);
                    if (count[k] > 0 && step >= 17) {
                        String s = "" + count[k];
                        g.setColor(Color.DARK_GRAY);
                        g.drawString(s, cx - g.getFontMetrics().stringWidth(s) / 2, cy + 4);
                    }
                }
            }
            g.dispose();
        }
    }

    // ---------------------------------------------------------------- plot

    final class Plot extends JPanel {
        /** Screen positions of indexed events (parallel to d.indexed); MIN_VALUE when off-plot. */
        int[] px, py;
        Rectangle area = new Rectangle();
        Point drag = null, end = null, panFrom = null;
        boolean panning;

        Plot() {
            setBackground(Color.WHITE);
            setToolTipText("");
            MouseAdapter a = new MouseAdapter() {
                public void mouseMoved(MouseEvent e) {
                    int[] h = hits(e);
                    int i = h.length > 0 ? h[0] : -1;
                    if (i != hover) {
                        hover = i;
                        refresh();
                    }
                    if (h.length > 1) {
                        StringBuilder s = new StringBuilder("Overlapping events — click to cycle: ");
                        for (int k : h) s.append(d.well(k, numbering())).append(" ");
                        status.setText(s.toString());
                    }
                }

                public void mouseExited(MouseEvent e) {
                    hover = -1;
                    refresh();
                }

                public void mousePressed(MouseEvent e) {
                    if (!area.contains(e.getPoint())) return;
                    if (SwingUtilities.isRightMouseButton(e) || SwingUtilities.isMiddleMouseButton(e)
                            || (SwingUtilities.isLeftMouseButton(e) && e.isShiftDown())) {
                        panning = true;
                        panFrom = e.getPoint();
                    } else if (SwingUtilities.isLeftMouseButton(e)) {
                        drag = e.getPoint();
                        end = drag;
                    }
                }

                public void mouseDragged(MouseEvent e) {
                    if (panning && panFrom != null) {
                        ax().pan(-(e.getX() - panFrom.x) / (double) area.width);
                        ay().pan((e.getY() - panFrom.y) / (double) area.height);
                        panFrom = e.getPoint();
                        hover = -1;
                        refresh();
                    } else if (drag != null) {
                        end = e.getPoint();
                        repaint();
                    }
                }

                public void mouseReleased(MouseEvent e) {
                    if (panning) {
                        panning = false;
                        panFrom = null;
                        return;
                    }
                    if (drag == null) return;
                    Point p = drag, q = e.getPoint();
                    drag = end = null;
                    if (Math.abs(p.x - q.x) > 8 && Math.abs(p.y - q.y) > 8) {
                        ax().span(clamp((Math.min(p.x, q.x) - area.x) / (double) area.width), clamp((Math.max(p.x, q.x) - area.x) / (double) area.width));
                        ay().span(clamp((area.y + area.height - Math.max(p.y, q.y)) / (double) area.height),
                                clamp((area.y + area.height - Math.min(p.y, q.y)) / (double) area.height));
                        hover = -1;
                        refresh();
                    } else if (e.getClickCount() == 2) {
                        fit();
                    } else {
                        int[] h = hits(e);
                        if (h.length == 0) selected = -1;
                        else {
                            int next = 0;
                            for (int i = 0; i < h.length; i++) if (h[i] == selected) next = (i + 1) % h.length;
                            selected = h[next];
                        }
                        hover = -1;
                        refresh();
                    }
                }

                public void mouseWheelMoved(MouseWheelEvent e) {
                    if (!area.contains(e.getPoint())) return;
                    double f = Math.pow(1.23, e.getPreciseWheelRotation());
                    boolean alt = e.isAltDown() || (e.getModifiersEx() & InputEvent.ALT_DOWN_MASK) != 0;
                    if (!alt) ax().zoom((e.getX() - area.x) / (double) area.width, f);
                    if (!e.isShiftDown()) ay().zoom((area.y + area.height - e.getY()) / (double) area.height, f);
                    hover = -1;
                    refresh();
                }
            };
            addMouseListener(a);
            addMouseMotionListener(a);
            addMouseWheelListener(a);
        }

        double clamp(double v) {
            return Math.max(0, Math.min(1, v));
        }

        /** Indexed events under the cursor, nearest first. */
        int[] hits(MouseEvent e) {
            if (px == null || !area.contains(e.getPoint())) return new int[0];
            final int mx = e.getX(), my = e.getY();
            List<Integer> h = new ArrayList<Integer>();
            double radius = Math.max(6, (Integer) dots.getValue() / 2 + 3);
            for (int j = 0; j < px.length; j++)
                if (px[j] != Integer.MIN_VALUE && Math.hypot(px[j] - mx, py[j] - my) <= radius) h.add(j);
            h.sort(new Comparator<Integer>() {
                public int compare(Integer a, Integer b) {
                    return Double.compare(Math.hypot(px[a] - mx, py[a] - my), Math.hypot(px[b] - mx, py[b] - my));
                }
            });
            int[] out = new int[h.size()];
            for (int i = 0; i < out.length; i++) out[i] = d.indexed[h.get(i)];
            return out;
        }

        public String getToolTipText(MouseEvent e) {
            int[] h = hits(e);
            if (h.length == 0) return null;
            StringBuilder s = new StringBuilder("<html>");
            if (h.length > 1) s.append("<i>Overlapping events — click to cycle</i><br>");
            for (int i : h)
                s.append("<b>").append(info(i)).append("</b><br>X: ").append(value(i, x.getSelectedIndex()))
                        .append(" | Y: ").append(value(i, y.getSelectedIndex())).append("<br>");
            return s.append("</html>").toString();
        }

        int slot(int event) {
            for (int j = 0; j < d.indexed.length; j++) if (d.indexed[j] == event) return j;
            return -1;
        }

        protected void paintComponent(Graphics gg) {
            super.paintComponent(gg);
            Graphics2D g = (Graphics2D) gg.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth() - 105, h = getHeight() - 94;
            if (w < 10 || h < 10) {
                px = null;
                g.dispose();
                return;
            }
            if (square.isSelected()) {
                int s = Math.min(w, h);
                area = new Rectangle(79 + (w - s) / 2, 28 + (h - s) / 2, s, s);
            } else area = new Rectangle(79, 28, w, h);
            int l = area.x, t = area.y, r = l + area.width, b = t + area.height;
            Axis X = ax(), Y = ay();
            g.setFont(new Font("SansSerif", Font.PLAIN, 12));

            // axes and ticks
            g.setColor(Color.GRAY);
            for (double v : X.minorTicks()) {
                int a = l + (int) Math.round(X.frac(v) * area.width);
                g.drawLine(a, b, a, b + 3);
            }
            for (double v : Y.minorTicks()) {
                int a = b - (int) Math.round(Y.frac(v) * area.height);
                g.drawLine(l - 3, a, l, a);
            }
            g.setColor(Color.BLACK);
            g.drawRect(l, t, area.width, area.height);
            for (double v : X.ticks()) {
                int a = l + (int) Math.round(X.frac(v) * area.width);
                g.drawLine(a, b, a, b + 6);
                String s = tick(v);
                g.drawString(s, a - g.getFontMetrics().stringWidth(s) / 2, b + 20);
            }
            for (double v : Y.ticks()) {
                int a = b - (int) Math.round(Y.frac(v) * area.height);
                g.drawLine(l - 6, a, l, a);
                String s = tick(v);
                g.drawString(s, l - 9 - g.getFontMetrics().stringWidth(s), a + 4);
            }
            g.setFont(new Font("SansSerif", Font.BOLD, 12));
            String xl = d.fcs.labels[x.getSelectedIndex()] + "  [" + X.mode.label + "]";
            g.drawString(xl, l + (area.width - g.getFontMetrics().stringWidth(xl)) / 2, b + 43);
            String yl = d.fcs.labels[y.getSelectedIndex()] + "  [" + Y.mode.label + "]";
            Graphics2D gr = (Graphics2D) g.create();
            gr.rotate(-Math.PI / 2);
            gr.drawString(yl, -t - (area.height + gr.getFontMetrics().stringWidth(yl)) / 2, l - 63);
            gr.dispose();
            g.setFont(new Font("SansSerif", Font.PLAIN, 12));

            double[] tx = X.transformed(), ty = Y.transformed();
            double xl0 = X.tr(X.lo), xw = X.tr(X.hi) - xl0, yl0 = Y.tr(Y.lo), yw = Y.tr(Y.hi) - yl0;
            Shape clip = g.getClip();
            g.clip(area);

            // events that were not index-sorted: one pass into a raster (fast for large files)
            int background = 0;
            boolean[] mask = activePopulation() == null ? null : activePopulation().member;
            if (showBackground()) {
                BufferedImage img = new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_ARGB);
                int[] px2 = ((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData();
                int argb = BACKGROUND_DOT.getRGB();
                for (int i = 0; i < tx.length; i++) {
                    if (d.isIndexed(i) || (mask != null && !mask[i])) continue;
                    double fx = (tx[i] - xl0) / xw, fy = (ty[i] - yl0) / yw;
                    if (!(fx >= 0 && fx <= 1 && fy >= 0 && fy <= 1)) continue;
                    background++;
                    int cx = (int) (fx * (area.width - 1)), cy = area.height - 1 - (int) (fy * (area.height - 1));
                    for (int dy = 0; dy < 2; dy++)
                        for (int dx = 0; dx < 2; dx++) {
                            int xx = cx + dx, yy = cy - dy;
                            if (xx < area.width && yy >= 0) px2[yy * area.width + xx] = argb;
                        }
                }
                g.drawImage(img, l, t, null);
            }

            // index-sorted events
            int n = d.indexed.length, sz = (Integer) dots.getValue(), visible = 0;
            px = new int[n];
            py = new int[n];
            Arrays.fill(px, Integer.MIN_VALUE);
            g.setColor(DOT);
            for (int j = 0; j < n; j++) {
                int i = d.indexed[j];
                if (!sortedShown(i)) continue;
                double xx = (tx[i] - xl0) / xw, yy = (ty[i] - yl0) / yw;
                if (!(xx >= 0 && xx <= 1 && yy >= 0 && yy <= 1)) continue;
                visible++;
                px[j] = l + (int) Math.round(xx * area.width);
                py[j] = b - (int) Math.round(yy * area.height);
                if (inGate(i)) g.fillOval(px[j] - sz / 2, py[j] - sz / 2, sz, sz);
                else {
                    g.setStroke(new BasicStroke(1.5f));
                    g.drawOval(px[j] - sz / 2, py[j] - sz / 2, sz, sz);
                }
            }
            if (labels.isSelected()) {
                g.setColor(LABEL);
                for (int j = 0; j < n; j++)
                    if (px[j] != Integer.MIN_VALUE) g.drawString(d.well(d.indexed[j], numbering()), px[j] + 4, py[j] - 4);
            }

            // events in the hovered plate well
            if (hoverWell >= 0) {
                g.setColor(HIGHLIGHT);
                g.setStroke(new BasicStroke(2));
                for (int j = 0; j < n; j++)
                    if (px[j] != Integer.MIN_VALUE && d.wellIndex(d.indexed[j], numbering()) == hoverWell)
                        g.drawOval(px[j] - 9, py[j] - 9, 18, 18);
            }

            int active = hover >= 0 ? hover : selected;
            int js = active >= 0 ? slot(active) : -1;
            if (js >= 0 && px[js] != Integer.MIN_VALUE) {
                g.setColor(HIGHLIGHT);
                g.setStroke(new BasicStroke(2));
                g.drawOval(px[js] - 8, py[js] - 8, 16, 16);
                g.fillOval(px[js] - 3, py[js] - 3, 6, 6);
                String s = d.well(active, numbering());
                g.setFont(new Font("SansSerif", Font.BOLD, 13));
                int sw = g.getFontMetrics().stringWidth(s);
                int xx = Math.max(l + 3, Math.min(px[js] + 10, r - sw - 3)), yy = Math.max(t + 14, py[js] - 10);
                g.setColor(Color.WHITE);
                g.fillRect(xx - 2, yy - 12, sw + 4, 15);
                g.setColor(new Color(150, 72, 0));
                g.drawString(s, xx, yy);
                g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            }
            if (drag != null && end != null) {
                int dx = Math.min(drag.x, end.x), dy = Math.min(drag.y, end.y), dw = Math.abs(drag.x - end.x), dh = Math.abs(drag.y - end.y);
                g.setColor(new Color(40, 100, 180, 40));
                g.fillRect(dx, dy, dw, dh);
                g.setColor(new Color(40, 100, 180));
                g.drawRect(dx, dy, dw, dh);
            }
            g.setClip(clip);
            g.setColor(Color.DARK_GRAY);
            String count = visible + "/" + n + " sorted cells shown";
            Population pop = activePopulation();
            if (pop != null) {
                int in = 0;
                for (int e : d.indexed) if (pop.member[e]) in++;
                count += " • " + in + "/" + n + " in gate " + pop.name.substring(pop.name.lastIndexOf('/') + 1) + (onlyInPop.isSelected() ? "" : " (open = outside)");
            }
            if (showBackground()) count += " • " + background + " grey";
            if (js >= 0 && px[js] == Integer.MIN_VALUE) count += " • selected event is outside the view (Fit data)";
            g.drawString(count, l, t - 9);
            g.dispose();
        }
    }

    public static void main(String[] args) {
        launch(args.length == 0 ? null : new File(args[0]));
    }
}
