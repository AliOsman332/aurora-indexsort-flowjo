package aurora;

import java.awt.Frame;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;

/** Drives the real Swing window with java.awt.Robot (run under xvfb-run). Writes screenshots to args[0]. */
public final class GuiTest {
    static int passed, failed;

    static void check(boolean ok, String name) {
        if (ok) passed++;
        else failed++;
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static <T> T onEdt(final java.util.concurrent.Callable<T> c) throws Exception {
        final AtomicReference<T> out = new AtomicReference<T>();
        final AtomicReference<Exception> err = new AtomicReference<Exception>();
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                try {
                    out.set(c.call());
                } catch (Exception e) {
                    err.set(e);
                }
            }
        });
        if (err.get() != null) throw err.get();
        return out.get();
    }

    static Viewer waitForViewer(Viewer not, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            for (Frame f : Frame.getFrames()) if (f instanceof Viewer && f != not && f.isShowing()) return (Viewer) f;
            Thread.sleep(100);
        }
        return null;
    }

    static JDialog waitForDialog(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            for (Window w : Window.getWindows()) if (w instanceof JDialog && w.isShowing()) return (JDialog) w;
            Thread.sleep(100);
        }
        return null;
    }

    static void shot(Robot robot, Window w, File out) throws Exception {
        robot.waitForIdle();
        Thread.sleep(400);
        Rectangle b = w.getBounds();
        ImageIO.write(robot.createScreenCapture(b), "png", out);
    }

    static String text(java.awt.Container c) {
        StringBuilder s = new StringBuilder();
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof javax.swing.JLabel) s.append(((javax.swing.JLabel) k).getText()).append(' ');
            if (k instanceof javax.swing.JOptionPane) s.append(((javax.swing.JOptionPane) k).getMessage()).append(' ');
            if (k instanceof java.awt.Container) s.append(text((java.awt.Container) k));
        }
        return s.toString();
    }

    static javax.swing.AbstractButton find(java.awt.Container c, String text) {
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof javax.swing.AbstractButton && text.equals(((javax.swing.AbstractButton) k).getText()))
                return (javax.swing.AbstractButton) k;
            if (k instanceof java.awt.Container) {
                javax.swing.AbstractButton b = find((java.awt.Container) k, text);
                if (b != null) return b;
            }
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        File docs = new File(args.length > 0 ? args[0] : "docs");
        docs.mkdirs();
        Settings.clearSprFolders();
        File root = Files.createTempDirectory("aurora-gui").toFile();
        File sort = new File(root, "Sort");
        sort.mkdirs();
        int[] inner = TestData.inner60();
        File plate = new File(sort, "Plate_001.fcs");
        long[] s1 = TestData.writeFcs(plate, 39, 0, 1, '|', true);
        TestData.writeSpr(new File(sort, "Plate_001.SPR"), "C:\\Sort\\Plate_001.fcs", s1, Arrays.copyOf(inner, 39));
        Robot robot = new Robot();
        robot.setAutoDelay(30);

        // 1) Auto-detected SPR through the same entry point FlowJo uses
        Viewer.launch(plate);
        final Viewer v = waitForViewer(null, 10000);
        check(v != null, "Open: viewer opens with auto-detected SPR");
        if (v == null) System.exit(1);
        onEdt(() -> {
            v.setBounds(0, 0, 1200, 820);
            v.split.setDividerLocation(880);
            v.dots.setValue(7);
            return null;
        });
        robot.waitForIdle();
        Thread.sleep(500);

        // 2) hover the first sorted event
        Point p = onEdt(() -> {
            int j = 0;
            Point o = v.plot.getLocationOnScreen();
            return v.plot.px[j] == Integer.MIN_VALUE ? null : new Point(o.x + v.plot.px[j], o.y + v.plot.py[j]);
        });
        check(p != null, "Plot: first sorted event is drawn");
        robot.mouseMove(p.x, p.y);
        robot.waitForIdle();
        Thread.sleep(300);
        String st = onEdt(() -> v.status.getText());
        check(st.startsWith("Well B2 | sort #1"), "Hover: status shows 'Well B2 | sort #1' (" + st.substring(0, Math.min(40, st.length())) + "…)");
        shot(robot, v, new File(docs, "viewer-hover.png"));

        // 3) click plate well C5 → selects its event
        Point w = onEdt(() -> {
            Point o = v.plate.getLocationOnScreen();
            int k = 2 * 12 + 4;
            return new Point(o.x + v.plate.left + (k % 12) * v.plate.step + v.plate.step / 2, o.y + v.plate.top + (k / 12) * v.plate.step + v.plate.step / 2);
        });
        robot.mouseMove(w.x, w.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.waitForIdle();
        Thread.sleep(200);
        String sel = onEdt(() -> v.selected < 0 ? "none" : v.d.well(v.selected, 0));
        check("C5".equals(sel), "Plate: clicking C5 selects its event (" + sel + ")");
        int hw = onEdt(() -> v.hoverWell);
        check(hw == 2 * 12 + 4, "Plate: hovering a well highlights it for the plot");

        // 4) arrow keys walk the sort order
        int before = onEdt(() -> v.d.sortOrder[v.selected]);
        robot.keyPress(KeyEvent.VK_RIGHT);
        robot.keyRelease(KeyEvent.VK_RIGHT);
        robot.waitForIdle();
        Thread.sleep(200);
        int after = onEdt(() -> v.d.sortOrder[v.selected]);
        check(after == before % 39 + 1, "Keys: → moves to next sort order (" + before + " → " + after + ")");

        // 5) scroll zoom and drag-box zoom change the axis range
        double[] r0 = onEdt(() -> new double[]{v.ax().lo, v.ax().hi});
        Point c = onEdt(() -> {
            Point o = v.plot.getLocationOnScreen();
            return new Point(o.x + v.plot.area.x + v.plot.area.width / 2, o.y + v.plot.area.y + v.plot.area.height / 2);
        });
        robot.mouseMove(c.x, c.y);
        robot.mouseWheel(-3);
        robot.waitForIdle();
        Thread.sleep(200);
        double[] r1 = onEdt(() -> new double[]{v.ax().lo, v.ax().hi});
        check(r1[1] - r1[0] < r0[1] - r0[0] || r1[0] != r0[0], "Zoom: scroll wheel zooms in");
        robot.mouseMove(c.x - 120, c.y - 120);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseMove(c.x - 60, c.y - 60);
        robot.mouseMove(c.x + 80, c.y + 80);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.waitForIdle();
        Thread.sleep(200);
        double[] r2 = onEdt(() -> new double[]{v.ax().lo, v.ax().hi});
        check(r2[0] > r1[0] && r2[1] < r1[1], "Zoom: drag a box zooms in");
        // pan with right-drag
        robot.mouseMove(c.x, c.y);
        robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
        robot.mouseMove(c.x + 50, c.y);
        robot.mouseMove(c.x + 100, c.y);
        robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
        robot.waitForIdle();
        Thread.sleep(200);
        double[] r3 = onEdt(() -> new double[]{v.ax().lo, v.ax().hi});
        check(r3[0] < r2[0] && r3[1] < r2[1], "Pan: right-drag moves the view");
        onEdt(() -> {
            v.fit();
            v.labels.setSelected(true);
            v.refresh();
            return null;
        });
        robot.mouseMove(w.x, w.y);
        shot(robot, v, new File(docs, "viewer-labels.png"));
        onEdt(() -> {
            v.labels.setSelected(false);
            v.dispose();
            return null;
        });

        // 6) SPR stored somewhere else: manual dialog, then remembered
        File far = new File(root, "Elsewhere/2026/SPR files");
        far.mkdirs();
        File lone = new File(root, "Lonely");
        lone.mkdirs();
        File fcsC = new File(lone, "Plate_003.fcs");
        long[] sC = TestData.writeFcs(fcsC, 20, 0, 4, '|', true);
        TestData.writeSpr(new File(far, "Plate_003.SPR"), "C:\\x\\Plate_003.fcs", sC, Arrays.copyOf(inner, 20));
        Viewer.launch(fcsC);
        JDialog dlg = waitForDialog(10000);
        check(dlg != null && dlg.getTitle().contains("locate SPR"), "Manual: 'locate SPR' dialog appears when nothing is found");
        if (dlg != null) {
            shot(robot, dlg, new File(docs, "locate-spr-dialog.png"));
            final JDialog fd = dlg;
            onEdt(() -> {
                javax.swing.AbstractButton cancel = find(fd.getContentPane(), "Cancel");
                cancel.doClick();
                return null;
            });
        }
        Thread.sleep(500);
        // simulate the user's folder choice, then reopen: found automatically
        Settings.rememberSprFolder(new File(root, "Elsewhere"));
        Viewer.launch(fcsC);
        Viewer v2 = waitForViewer(null, 10000);
        check(v2 != null && v2.d.spr.file.getName().equals("Plate_003.SPR"), "Manual: folder remembered → next open is automatic");
        if (v2 != null) onEdt(() -> {
            v2.dispose();
            return null;
        });

        // 7) FCS with non-sorted events shown grey
        File mixed = new File(root, "Mixed");
        mixed.mkdirs();
        File fcsM = new File(mixed, "Plate_007.fcs");
        long[] sM = TestData.writeFcs(fcsM, 48, 20000, 7, '|', true);
        TestData.writeSpr(new File(mixed, "Plate_007.SPR"), "C:\\Plate_007.fcs", sM, Arrays.copyOf(inner, 48));
        Viewer.launch(fcsM);
        final Viewer v3 = waitForViewer(null, 10000);
        if (v3 == null) for (Window win : Window.getWindows()) if (win.isShowing() && win instanceof JDialog) {
            JDialog jd = (JDialog) win;
            System.out.println("DIALOG " + jd.getTitle() + ": " + text(jd.getContentPane()));
        }
        check(v3 != null && v3.showAll.isVisible(), "Mixed: viewer opens with 'Unsorted events' toggle");
        if (v3 != null) {
            onEdt(() -> {
                v3.setBounds(0, 0, 1200, 820);
                v3.split.setDividerLocation(880);
                v3.dots.setValue(7);
                v3.selected = v3.d.indexed[5];
                v3.fit();
                return null;
            });
            robot.mouseMove(5, 5);
            shot(robot, v3, new File(docs, "viewer-unsorted-grey.png"));
            File png = new File(root, "plot.png");
            onEdt(() -> {
                Viewer.writePng(v3.plot, png, 2);
                return null;
            });
            check(png.length() > 1000, "Save plot as PNG writes an image");
            onEdt(() -> {
                v3.dispose();
                return null;
            });
        }
        Settings.clearSprFolders();
        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed (GUI)");
        System.exit(failed > 0 ? 1 : 0);
    }
}
