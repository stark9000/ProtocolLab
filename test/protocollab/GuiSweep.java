/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JRadioButton;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.ListModel;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * GUI sweep: opens the real windows and walks through everything a user can see, at the user's
 * screen size (1366 x 768):
 * <ul>
 * <li>every built-in protocol, run, on every tab;</li>
 * <li>every lesson, step by step, solved with "Show me" (as a learner who asks for help everywhere);</li>
 * <li>the designer with every item of a protocol selected;</li>
 * <li>the fault dialog for every kind of fault, the chips dialog, the signature warning.</li>
 * </ul>
 * On every screen it collects all visible text (labels, buttons, tabs, tooltips, tables, lists,
 * trees, combo boxes, lesson text) and checks it:
 * <ul>
 * <li>FAIL: a character the component's font cannot draw (it would show as a box);</li>
 * <li>FAIL: markup or placeholders that leaked through ("**", "${", "\\u", "null", "NaN");</li>
 * <li>FAIL: an exception anywhere in the GUI;</li>
 * <li>FAIL: a lesson step that "Show me" cannot solve, or a lesson that does not finish;</li>
 * <li>WARN: a label or button too narrow for its text (Swing cuts it off with "...").</li>
 * </ul>
 * Screenshots go to build/gui-sweep/ with an index.html to look through them, and the findings to
 * build/gui-sweep/report.txt. Run it in NetBeans with Run File (it needs a screen, not headless).
 * Fonts differ between Windows and Linux, so run it on the machine that matters.
 */
public final class GuiSweep {

    private static final File OUT = new File("build/gui-sweep");
    private static final List<String> fails = new ArrayList<String>();
    private static final List<String> warns = new ArrayList<String>();
    private static final Set<String> seenProblems = new LinkedHashSet<String>();
    private static final Map<Character, String> nonAscii = new TreeMap<Character, String>();
    private static final List<String[]> shots = new ArrayList<String[]>();
    private static int texts;
    private static String where = "";
    private static JFrame main;

    private GuiSweep() {
    }

    public static void main(String[] args) throws Exception {
        OUT.mkdirs();
        // exceptions anywhere in the GUI count as failures
        Toolkit.getDefaultToolkit().getSystemEventQueue().push(new EventQueue() {
            @Override
            protected void dispatchEvent(AWTEvent event) {
                try {
                    super.dispatchEvent(event);
                } catch (Throwable t) {
                    fail("exception in the GUI: " + t + " at " + (t.getStackTrace().length > 0 ? t.getStackTrace()[0] : "?"));
                }
            }
        });
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread th, Throwable t) {
                fail("exception in thread " + th.getName() + ": " + t);
            }
        });
        // a fresh learner: progress is kept elsewhere, in the user's preferences
        System.setProperty("protocollab.test", "true");
        ProtocolLab.main(new String[0]);
        settle(2500);
        for (Frame f : Frame.getFrames()) {
            if (f instanceof JFrame && f.isVisible() && !(f instanceof protocollab.designer.DesignerFrame)) {
                main = (JFrame) f;
            }
        }
        if (main == null) {
            System.out.println("FAIL  the main window did not open");
            System.exit(1);
        }
        edt(new Runnable() {
            @Override
            public void run() {
                main.setSize(1366, 768);
                main.setLocation(0, 0);
            }
        });
        settle(800);

        // -Dguisweep.only=protocols,lessons,designer,dialogs runs only those parts
        String only = "," + System.getProperty("guisweep.only", "protocols,lessons,designer,dialogs") + ",";
        if (only.contains(",protocols,")) {
            System.out.println("GuiSweep: protocols");
            protocols();
        }
        if (only.contains(",lessons,")) {
            System.out.println("GuiSweep: lessons");
            lessons();
        }
        if (only.contains(",designer,")) {
            System.out.println("GuiSweep: designer");
            designer();
        }
        if (only.contains(",dialogs,")) {
            System.out.println("GuiSweep: dialogs and recordings");
            dialogs();
        }

        report();
        System.exit(fails.isEmpty() ? 0 : 1);
    }

    // ------------------------------------------------------------ protocols

    static void protocols() throws Exception {
        final JComboBox<?> box = find(main, JComboBox.class, null);
        final JTabbedPane tabs = find(main, JTabbedPane.class, null);
        int n = box.getItemCount();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            edt(new Runnable() {
                @Override
                public void run() {
                    box.setSelectedIndex(idx);
                }
            });
            settle(500);
            final String name = String.valueOf(box.getItemAt(i));
            click(main, "Run");
            settle(1200);
            for (int t = 0; t < tabs.getTabCount(); t++) {
                final int ti = t;
                edt(new Runnable() {
                    @Override
                    public void run() {
                        tabs.setSelectedIndex(ti);
                    }
                });
                settle(250);
                String tab = tabs.getTitleAt(t).isEmpty() ? "About" : tabs.getTitleAt(t);
                where = "protocol \"" + name + "\", tab " + tab;
                checkWindow(main);
                if (t == 1 || tab.equals("About")) {
                    shot(main, "protocol_" + i + "_" + tab, where);
                }
            }
            edt(new Runnable() {
                @Override
                public void run() {
                    tabs.setSelectedIndex(1);
                }
            });
        }
    }

    // ------------------------------------------------------------ lessons

    static void lessons() throws Exception {
        final JTabbedPane tabs = find(main, JTabbedPane.class, null);
        edt(new Runnable() {
            @Override
            public void run() {
                tabs.setSelectedIndex(0);
            }
        });
        settle(500);
        where = "lesson map";
        checkWindow(main);
        shot(main, "lesson_map", where);
        final protocollab.learn.LearnPanel lp = find(main, protocollab.learn.LearnPanel.class, null);
        List<protocollab.learn.Lesson> all = lp.lessons();
        for (int li = 0; li < all.size(); li++) {
            final protocollab.learn.Lesson les = all.get(li);
            edt(new Runnable() {
                @Override
                public void run() {
                    tabs.setSelectedIndex(0);
                    lp.start(les);
                }
            });
            settle(1500);
            boolean finished = false;
            for (int s = 0; s < les.steps.size() + 2; s++) {
                where = "lesson " + (li + 1) + " \"" + les.title + "\", step " + (s + 1);
                checkWindow(main);
                checkLessonBody(lp.player());
                shot(main, "lesson_" + (li + 1) + "_step_" + (s + 1), where);
                final AbstractButton next = nextButton(lp.player());
                if (next == null) {
                    finished = true; // the result panel replaced the step panel
                    break;
                }
                final AbstractButton show = find(lp.player(), AbstractButton.class, "Show me");
                final List<JRadioButton> options = new ArrayList<JRadioButton>();
                for (Component c : all(lp.player())) {
                    if (c instanceof JRadioButton && c.isShowing()) {
                        options.add((JRadioButton) c);
                    }
                }
                if (s < les.steps.size() && les.steps.get(s).task != null && !options.isEmpty()) {
                    // a wrong answer first, so the "Not quite" message is checked too
                    final int wrong = les.steps.get(s).task.answer == 1 ? 1 : 0;
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            options.get(wrong).setSelected(true);
                            next.doClick(0);
                        }
                    });
                    settle(900);
                    where = "lesson " + (li + 1) + " \"" + les.title + "\", step " + (s + 1) + " wrong answer";
                    checkWindow(main);
                    shot(main, "lesson_" + (li + 1) + "_step_" + (s + 1) + "_wrong", where);
                }
                if (s < les.steps.size() && les.steps.get(s).task != null) {
                    if (show != null && show.isEnabled()) {
                        edt(new Runnable() {
                            @Override
                            public void run() {
                                show.doClick(0);
                            }
                        });
                        settle(2000);
                        where = "lesson " + (li + 1) + " \"" + les.title + "\", step " + (s + 1) + " after Show me";
                        checkWindow(main);
                        checkLessonBody(lp.player());
                        shot(main, "lesson_" + (li + 1) + "_step_" + (s + 1) + "_solved", where);
                    }
                }
                if (!next.isEnabled()) {
                    fail(where + ": \"Next\" stays disabled after Show me (the step cannot be solved)");
                    break;
                }
                edt(new Runnable() {
                    @Override
                    public void run() {
                        next.doClick(0);
                    }
                });
                settle(s + 1 >= les.steps.size() ? 2500 : 1200);
            }
            where = "lesson " + (li + 1) + " \"" + les.title + "\", result";
            if (!finished && nextButton(lp.player()) == null) {
                finished = true;
            }
            if (!finished) {
                fail(where + ": the lesson did not finish");
            } else {
                checkWindow(main);
                shot(main, "lesson_" + (li + 1) + "_result", where);
            }
            // back to the map
            closeLesson(lp);
        }
        where = "lesson map after all lessons";
        edt(new Runnable() {
            @Override
            public void run() {
                tabs.setSelectedIndex(0);
            }
        });
        settle(600);
        checkWindow(main);
        shot(main, "lesson_map_done", where);
    }

    /** The player's Next button: it reads "Next", "Check" or "Finish". */
    static AbstractButton nextButton(Component player) {
        for (Component c : all((Container) player)) {
            if (c instanceof AbstractButton && c.isShowing()) {
                String t = ((AbstractButton) c).getText();
                if ("Next".equals(t) || "Check".equals(t) || "Finish".equals(t)) {
                    return (AbstractButton) c;
                }
            }
        }
        return null;
    }

    static void closeLesson(final protocollab.learn.LearnPanel lp) throws Exception {
        edt(new Runnable() {
            @Override
            public void run() {
                if (lp.player().isActive()) {
                    lp.player().close();
                }
            }
        });
        settle(600);
    }

    static void checkLessonBody(Component player) {
        for (Component c : all((Container) player)) {
            if (c instanceof JEditorPane && c.isShowing()) {
                JEditorPane ep = (JEditorPane) c;
                try {
                    String t = ep.getDocument().getText(0, ep.getDocument().getLength());
                    checkText(t, ep.getFont(), "lesson text");
                    if (t.contains("**") || t.contains("`")) {
                        fail(where + ": lesson text shows raw markup: " + snippet(t, t.contains("**") ? "**" : "`"));
                    }
                } catch (Exception e) {
                    fail(where + ": lesson text could not be read: " + e);
                }
            }
        }
    }

    // ------------------------------------------------------------ designer

    static void designer() throws Exception {
        final JComboBox<?> box = find(main, JComboBox.class, null);
        // the most varied definitions: CAN (switch, transmitters), USB (nrzi, with), I2C bus (devices, params)
        String[] wanted = {"CAN", "USB full", "I2C bus", "1-Wire", "NEC"};
        for (final String w : wanted) {
            edt(new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < box.getItemCount(); i++) {
                        if (String.valueOf(box.getItemAt(i)).startsWith(w)) {
                            box.setSelectedIndex(i);
                            return;
                        }
                    }
                }
            });
            settle(500);
            for (Window win : Window.getWindows()) {
                if (win instanceof protocollab.designer.DesignerFrame) {
                    win.dispose();
                }
            }
            click(main, "Design");
            settle(1500);
            final JFrame d = designerWindow();
            if (d == null) {
                fail("the designer did not open for " + w);
                continue;
            }
            edt(new Runnable() {
                @Override
                public void run() {
                    d.setSize(1366, 768);
                    d.setLocation(0, 0);
                }
            });
            settle(800);
            final JTree tree = find(d, JTree.class, null);
            int rows = tree.getRowCount();
            for (int r = 0; r < rows; r++) {
                final int row = r;
                edt(new Runnable() {
                    @Override
                    public void run() {
                        tree.setSelectionRow(row);
                    }
                });
                settle(150);
                where = "designer (" + w + "), tree row " + (r + 1);
                checkWindow(d);
                if (r < 4 || r % 7 == 0) {
                    shot(d, "designer_" + w.replace(' ', '_') + "_" + (r + 1), where);
                }
            }
            edt(new Runnable() {
                @Override
                public void run() {
                    d.dispose();
                }
            });
        }
    }

    static JFrame designerWindow() {
        for (Window w : Window.getWindows()) {
            if (w instanceof protocollab.designer.DesignerFrame && w.isVisible()) {
                return (JFrame) w;
            }
        }
        return null;
    }

    // ------------------------------------------------------------ dialogs

    static void dialogs() throws Exception {
        final JComboBox<?> box = find(main, JComboBox.class, null);
        final JTabbedPane tabs = find(main, JTabbedPane.class, null);
        // fault dialog, for every kind of fault
        edt(new Runnable() {
            @Override
            public void run() {
                box.setSelectedIndex(0);
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    if ("Scope".equals(tabs.getTitleAt(i))) {
                        tabs.setSelectedIndex(i);
                    }
                }
            }
        });
        settle(600);
        for (int k = 0; k < protocollab.engine.Faults.Kind.values().length; k++) {
            final int kind = k;
            openDialog(main, "Inject a fault: glitch, stuck line, noise, no pull-up, clock error");
            settle(800);
            final JDialog dlg = visibleDialog();
            if (dlg == null) {
                fail("the fault dialog did not open");
                break;
            }
            edt(new Runnable() {
                @Override
                public void run() {
                    for (Component c : all(dlg.getContentPane())) {
                        if (c instanceof JComboBox && ((JComboBox<?>) c).getItemCount() == protocollab.engine.Faults.Kind.values().length) {
                            ((JComboBox<?>) c).setSelectedIndex(kind);
                        }
                    }
                }
            });
            settle(400);
            where = "fault dialog, " + protocollab.engine.Faults.Kind.values()[k];
            checkWindow(dlg);
            shot(dlg, "dialog_fault_" + k, where);
            closeDialog(dlg, "Cancel");
        }
        // chips dialog (I2C bus)
        edt(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < box.getItemCount(); i++) {
                    if (String.valueOf(box.getItemAt(i)).startsWith("I2C bus")) {
                        box.setSelectedIndex(i);
                    }
                }
                tabs.setSelectedIndex(1);
            }
        });
        settle(800);
        openDialogByText(main, "Chips...");
        settle(900);
        JDialog chips = visibleDialog();
        if (chips == null) {
            fail("the chips dialog did not open");
        } else {
            where = "chips dialog";
            checkWindow(chips);
            shot(chips, "dialog_chips", where);
            closeDialog(chips, "Cancel");
        }
        // About dialog (version, sponsor, licence)
        openDialog(main, "About " + ProtocolLab.APP_NAME + ": version, sponsor and licence");
        settle(900);
        JDialog about = visibleDialog();
        if (about == null) {
            fail("the About dialog did not open");
        } else {
            where = "About dialog";
            checkWindow(about);
            boolean sponsor = false;
            for (Component c : all(about.getContentPane())) {
                sponsor |= c instanceof JLabel && ProtocolLab.SPONSOR.equals(((JLabel) c).getText());
            }
            if (!sponsor) {
                fail("the About dialog does not show \"" + ProtocolLab.SPONSOR + "\"");
            }
            shot(about, "dialog_about", where);
            closeDialog(about, "Close");
        }
        // every sample recording, imported and decoded with its protocol
        String[][] recs = {{"I2C write", "i2c_write_saleae_logic2.csv"}, {"UART 8N1", "uart_9600_pulseview.csv"},
            {"SPI mode 0", "spi_flash_id_pulseview.vcd"}, {"NEC", "nec_ir_receiver_saleae_logic1.csv"},
            {"UART 8N1", "uart_9600_analog_volts.csv"}};
        final File capDir = Res.folder("examples/captures");
        for (final String[] r : recs) {
            if (capDir == null) {
                fail("examples/captures not found");
                break;
            }
            edt(new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < box.getItemCount(); i++) {
                        if (String.valueOf(box.getItemAt(i)).startsWith(r[0])) {
                            box.setSelectedIndex(i);
                            break;
                        }
                    }
                }
            });
            settle(700);
            edt(new Runnable() {
                @Override
                public void run() {
                    ((protocollab.ui.MainFrame) main).importRecording(new File(capDir, r[1]));
                }
            });
            settle(2500);
            where = "recording " + r[1];
            checkWindow(main);
            shot(main, "recording_" + r[1].replaceAll("\\..*", ""), where);
            final String[] st = new String[1];
            edt(new Runnable() {
                @Override
                public void run() {
                    for (Component c : all(main.getContentPane())) {
                        if (c instanceof JLabel && c.isShowing() && ((JLabel) c).getText() != null
                                && ((JLabel) c).getText().contains("frame(s) decoded")) {
                            st[0] = ((JLabel) c).getText();
                        }
                    }
                }
            });
            if (st[0] == null || !st[0].contains(", 0 with errors") || st[0].startsWith("0 frame")) {
                fail(where + ": did not decode cleanly (" + st[0] + ")");
            }
        }
        System.out.println("GuiSweep: recordings done");
        click(main, "Close recording");
        settle(800);
        System.out.println("GuiSweep: signature warning");

        // signature warning: a signed definition changed by hand
        File f = new File(OUT, "changed_outside.json");
        String t = new String(java.nio.file.Files.readAllBytes(new File("src/protocollab/defs/uart_8n1.json").toPath()), "UTF-8");
        java.nio.file.Files.write(f.toPath(), t.replace("9600", "19200").getBytes("UTF-8"));
        final File ff = f;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    SwingUtilities.invokeAndWait(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Class<?> ec = Class.forName("protocollab.ui.MainFrame$Entry");
                                java.lang.reflect.Constructor<?> c = ec.getDeclaredConstructor();
                                c.setAccessible(true);
                                Object e = c.newInstance();
                                java.lang.reflect.Field fl = ec.getDeclaredField("file");
                                fl.setAccessible(true);
                                fl.set(e, ff);
                                java.lang.reflect.Method m = main.getClass().getDeclaredMethod("fill", ec);
                                m.setAccessible(true);
                                m.invoke(main, e);
                            } catch (Exception ex) {
                                fail("signature dialog: " + ex);
                            }
                        }
                    });
                } catch (Exception ex) {
                    // the dialog is modal: invokeAndWait returns when it is closed
                }
            }
        }).start();
        settle(1200);
        JDialog sig = visibleDialog();
        if (sig == null) {
            fail("the \"changed outside the app\" warning did not appear");
        } else {
            where = "signature warning";
            checkWindow(sig);
            shot(sig, "dialog_signature", where);
            closeDialog(sig, "OK");
        }
    }

    static void openDialog(final Container c, final String tooltip) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    SwingUtilities.invokeAndWait(new Runnable() {
                        @Override
                        public void run() {
                            for (Component x : all(c)) {
                                if (x instanceof AbstractButton && tooltip.equals(((AbstractButton) x).getToolTipText())) {
                                    ((AbstractButton) x).doClick(0);
                                    return;
                                }
                            }
                            fail("no button with the tooltip \"" + tooltip + "\"");
                        }
                    });
                } catch (Exception e) {
                    // modal dialog closed
                }
            }
        }).start();
    }

    static void openDialogByText(final Container c, final String text) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    SwingUtilities.invokeAndWait(new Runnable() {
                        @Override
                        public void run() {
                            AbstractButton b = find(c, AbstractButton.class, text);
                            if (b == null) {
                                fail("no button \"" + text + "\"");
                            } else {
                                b.doClick(0);
                            }
                        }
                    });
                } catch (Exception e) {
                    // modal dialog closed
                }
            }
        }).start();
    }

    static JDialog visibleDialog() {
        for (Window w : Window.getWindows()) {
            if (w instanceof JDialog && w.isVisible()) {
                return (JDialog) w;
            }
        }
        return null;
    }

    static void closeDialog(final JDialog d, final String button) throws Exception {
        edt(new Runnable() {
            @Override
            public void run() {
                AbstractButton b = find(d, AbstractButton.class, button);
                if (b != null) {
                    b.doClick(0);
                } else {
                    d.dispose();
                }
            }
        });
        settle(500);
    }

    // ------------------------------------------------------------ checking text

    static void checkWindow(final Window w) throws Exception {
        edt(new Runnable() {
            @Override
            public void run() {
                checkComponents(w instanceof JFrame ? ((JFrame) w).getRootPane() : w instanceof JDialog ? ((JDialog) w).getRootPane() : w);
            }
        });
    }

    static void checkComponents(Container root) {
        for (Component c : all(root)) {
            if (!c.isShowing()) {
                continue;
            }
            Font f = c.getFont();
            if (c instanceof JComponent) {
                String tip = ((JComponent) c).getToolTipText();
                if (tip != null) {
                    checkText(tip, f, "tooltip");
                }
            }
            if (c instanceof JLabel) {
                JLabel l = (JLabel) c;
                checkText(l.getText(), f, "label");
                clipped(c, l.getText());
                hiddenBelow(c, l.getText());
            } else if (c instanceof AbstractButton) {
                AbstractButton b = (AbstractButton) c;
                checkText(b.getText(), f, "button");
                clipped(c, b.getText());
                hiddenBelow(c, b.getText());
            } else if (c instanceof JTabbedPane) {
                JTabbedPane t = (JTabbedPane) c;
                for (int i = 0; i < t.getTabCount(); i++) {
                    checkText(t.getTitleAt(i), f, "tab");
                    checkText(t.getToolTipTextAt(i), f, "tab tooltip");
                }
            } else if (c instanceof JTable) {
                JTable t = (JTable) c;
                for (int col = 0; col < t.getColumnCount(); col++) {
                    checkText(t.getColumnName(col), f, "table header");
                }
                for (int r = 0; r < Math.min(t.getRowCount(), 200); r++) {
                    for (int col = 0; col < t.getColumnCount(); col++) {
                        Object v = t.getValueAt(r, col);
                        Component rc = t.prepareRenderer(t.getCellRenderer(r, col), r, col);
                        String s = rc instanceof JLabel ? ((JLabel) rc).getText() : v == null ? null : v.toString();
                        checkText(s, rc.getFont(), "table cell");
                    }
                }
            } else if (c instanceof JList) {
                JList<?> l = (JList<?>) c;
                ListModel<?> m = l.getModel();
                for (int i = 0; i < Math.min(m.getSize(), 200); i++) {
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Component rc = ((javax.swing.ListCellRenderer) l.getCellRenderer())
                            .getListCellRendererComponent(l, m.getElementAt(i), i, false, false);
                    if (rc instanceof JLabel) {
                        checkText(((JLabel) rc).getText(), rc.getFont(), "list item");
                    }
                }
            } else if (c instanceof JTree) {
                JTree t = (JTree) c;
                for (int r = 0; r < t.getRowCount(); r++) {
                    Object node = t.getPathForRow(r).getLastPathComponent();
                    Component rc = t.getCellRenderer().getTreeCellRendererComponent(t, node, false, false, false, r, false);
                    if (rc instanceof JLabel) {
                        checkText(((JLabel) rc).getText(), rc.getFont(), "tree item");
                    }
                }
            } else if (c instanceof JComboBox) {
                JComboBox<?> cb = (JComboBox<?>) c;
                for (int i = 0; i < cb.getItemCount(); i++) {
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Component rc = ((javax.swing.ListCellRenderer) cb.getRenderer())
                            .getListCellRendererComponent(new JList<Object>(), cb.getItemAt(i), i, false, false);
                    String s = rc instanceof JLabel ? ((JLabel) rc).getText() : String.valueOf(cb.getItemAt(i));
                    checkText(s, f, "combo item");
                }
            } else if (c instanceof JTextComponent && !(c instanceof JEditorPane)) {
                checkText(((JTextComponent) c).getText(), f, "text");
            }
        }
    }

    /** Checks one piece of text: characters the font can draw, and leftovers that should not be visible. */
    static void checkText(String raw, Font f, String kind) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        texts++;
        String t = raw.startsWith("<html>") ? plain(raw) : raw;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch > 126 && !nonAscii.containsKey(ch)) {
                nonAscii.put(ch, where + " (" + kind + ")");
            }
        }
        if (f != null) {
            int bad = f.canDisplayUpTo(t);
            if (bad >= 0) {
                char ch = t.charAt(bad);
                problem(true, "the font " + f.getFontName() + " cannot draw '" + ch + "' (U+" + String.format("%04X", (int) ch)
                        + ") in a " + kind + ": " + snippet(t, String.valueOf(ch)));
            }
        }
        String[] leaks = {"${", "\\u", "**", "&amp;amp;", "&lt;b&gt;"};
        for (String l : leaks) {
            if (t.contains(l)) {
                problem(true, "a " + kind + " shows a leftover \"" + l + "\": " + snippet(t, l));
            }
        }
        if (t.matches("(?s).*\\b(null|NaN|Infinity)\\b.*")) {
            problem(true, "a " + kind + " shows null/NaN: " + snippet(t, t.contains("null") ? "null" : "NaN"));
        }
    }

    /** Text that is partly hidden at the bottom because its container is too short (and cannot scroll). */
    static void hiddenBelow(Component c, String text) {
        if (text == null || text.trim().isEmpty() || c.getHeight() <= 4) {
            return;
        }
        if (SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c) != null) {
            return;
        }
        java.awt.Rectangle vis = ((JComponent) c).getVisibleRect();
        if (vis.height > 0 && vis.height < c.getHeight() - 3) {
            problem(true, "text partly hidden (" + vis.height + " of " + c.getHeight() + " px high visible): \""
                    + shorten(text.startsWith("<html>") ? plain(text) : text) + "\"");
        }
    }

    /** A label or button that is narrower than its text: Swing cuts it with "...". */
    static void clipped(Component c, String text) {
        if (text == null || text.isEmpty() || c.getWidth() <= 0) {
            return;
        }
        // HTML without a fixed width wraps to whatever width it gets
        if (text.startsWith("<html>") && !text.contains("width:")) {
            return;
        }
        // text inside a scroll pane may be wider than what is on screen: that is what the scroll bar is for
        if (SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c) != null
                && SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c).getParent() instanceof javax.swing.JScrollPane
                && ((javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c).getParent())
                        .getHorizontalScrollBarPolicy() != javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            return;
        }
        int need = c.getPreferredSize().width;
        if (need > c.getWidth() + 2) {
            problem(!text.startsWith("<html>") ? false : true, "text cut off (" + c.getWidth() + " px wide, needs " + need + "): \""
                    + shorten(text.startsWith("<html>") ? plain(text) : text) + "\"");
        }
    }

    static String plain(String html) {
        String s = html.replaceAll("(?is)<br\\s*/?>", " ").replaceAll("(?s)<[^>]*>", "");
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&nbsp;", " ").replace("&#39;", "'")
                .replace("&amp;", "&");
        return s;
    }

    static String snippet(String t, String at) {
        int i = Math.max(0, t.indexOf(at));
        int a = Math.max(0, i - 40);
        int b = Math.min(t.length(), i + 40);
        return "\"" + (a > 0 ? "..." : "") + t.substring(a, b).replace('\n', ' ') + (b < t.length() ? "..." : "") + "\"";
    }

    static String shorten(String t) {
        return t.length() > 80 ? t.substring(0, 77) + "..." : t;
    }

    static void problem(boolean isFail, String msg) {
        // the same problem on many screens is reported once, with the first place it was seen
        String key = (isFail ? "F" : "W") + msg;
        if (!seenProblems.add(key)) {
            return;
        }
        if (isFail) {
            fail(where + ": " + msg);
        } else {
            synchronized (warns) {
                warns.add(where + ": " + msg);
            }
        }
    }

    static void fail(String msg) {
        synchronized (fails) {
            fails.add(msg);
        }
    }

    // ------------------------------------------------------------ screenshots and report

    static void shot(final Window w, final String name, final String caption) throws Exception {
        edt(new Runnable() {
            @Override
            public void run() {
                try {
                    BufferedImage img = new BufferedImage(Math.max(1, w.getWidth()), Math.max(1, w.getHeight()), BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = img.createGraphics();
                    if (w instanceof JFrame) {
                        ((JFrame) w).getRootPane().paint(g);
                    } else if (w instanceof JDialog) {
                        ((JDialog) w).getRootPane().paint(g);
                    } else {
                        w.paint(g);
                    }
                    g.dispose();
                    String file = String.format("%03d_%s.png", shots.size() + 1, name.replaceAll("[^A-Za-z0-9_]+", "_"));
                    ImageIO.write(img, "png", new File(OUT, file));
                    shots.add(new String[]{file, caption});
                } catch (Exception e) {
                    fail("screenshot " + name + ": " + e);
                }
            }
        });
    }

    static void report() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("GUI sweep: ").append(shots.size()).append(" screens, ").append(texts).append(" texts checked\n\n");
        for (String f : fails) {
            sb.append("FAIL  ").append(f).append('\n');
        }
        for (String w : warns) {
            sb.append("WARN  ").append(w).append('\n');
        }
        sb.append("\nCharacters above ASCII used in the GUI (first place seen):\n");
        Font dialog = new Font(Font.DIALOG, Font.PLAIN, 12);
        for (Map.Entry<Character, String> e : nonAscii.entrySet()) {
            char ch = e.getKey();
            sb.append(String.format("  %s U+%04X %s  %s%n", ch, (int) ch, dialog.canDisplay(ch) ? "" : "(Dialog font cannot draw it)",
                    e.getValue()));
        }
        sb.append('\n').append(fails.size()).append(" failed, ").append(warns.size()).append(" warnings\n");
        PrintWriter pw = new PrintWriter(new File(OUT, "report.txt"), "UTF-8");
        pw.print(sb);
        pw.close();
        System.out.print(sb);
        // a page to look through the screenshots
        StringBuilder h = new StringBuilder("<!DOCTYPE html><html><head><meta charset='utf-8'><title>GUI sweep</title>"
                + "<style>body{background:#0d1117;color:#c9d1d9;font-family:sans-serif;margin:20px}"
                + "figure{display:inline-block;margin:8px;width:440px;vertical-align:top}img{width:440px;border:1px solid #30363d}"
                + "figcaption{font-size:12px;margin-top:4px}.f{color:#ff6b6b}.w{color:#e3b341}</style></head><body>");
        h.append("<h1>GUI sweep</h1><p>").append(shots.size()).append(" screens, ").append(texts).append(" texts, ")
                .append(fails.size()).append(" failed, ").append(warns.size()).append(" warnings. Details in report.txt.</p>");
        for (String f : fails) {
            h.append("<div class='f'>FAIL ").append(esc(f)).append("</div>");
        }
        for (String w : warns) {
            h.append("<div class='w'>WARN ").append(esc(w)).append("</div>");
        }
        for (String[] s : shots) {
            h.append("<figure><a href='").append(s[0]).append("'><img src='").append(s[0]).append("'></a><figcaption>")
                    .append(esc(s[1])).append("</figcaption></figure>");
        }
        h.append("</body></html>");
        PrintWriter hw = new PrintWriter(new File(OUT, "index.html"), "UTF-8");
        hw.print(h);
        hw.close();
        System.out.println("Screenshots and index.html in " + OUT.getAbsolutePath());
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ------------------------------------------------------------ helpers

    static void edt(Runnable r) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeAndWait(r);
        }
    }

    static void settle(long ms) throws Exception {
        Thread.sleep(ms);
        edt(new Runnable() {
            @Override
            public void run() {
            }
        });
    }

    static void click(final Container c, final String text) throws Exception {
        edt(new Runnable() {
            @Override
            public void run() {
                AbstractButton b = find(c, AbstractButton.class, text);
                if (b == null) {
                    fail("no button \"" + text + "\" (" + where + ")");
                } else {
                    b.doClick(0);
                }
            }
        });
    }

    static List<Component> all(Container c) {
        List<Component> l = new ArrayList<Component>();
        for (Component x : c.getComponents()) {
            l.add(x);
            if (x instanceof Container) {
                l.addAll(all((Container) x));
            }
        }
        return l;
    }

    @SuppressWarnings("unchecked")
    static <T> T find(Container c, Class<T> cl, String text) {
        for (Component x : all(c)) {
            if (cl.isInstance(x) && (text == null || x instanceof AbstractButton && text.equals(((AbstractButton) x).getText()))
                    && (text == null || x.isShowing())) {
                return (T) x;
            }
        }
        return null;
    }

}
