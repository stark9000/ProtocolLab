/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JRadioButton;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import protocollab.learn.LearnPanel;
import protocollab.learn.Lesson;
import protocollab.learn.LessonPlayer;
import protocollab.ui.MainFrame;
import protocollab.ui.Theme;

/**
 * Plays the lessons by itself, full screen, like a person would: a drawn mouse
 * pointer glides to the buttons, reads each step, picks the right quiz answers,
 * asks "Show me" for the tasks and goes on to the next lesson. Made for screen
 * recording.
 *
 * Run: java -cp ProtocolLab.jar:build/test/classes protocollab.AutoPlay [from]
 * [to] [speed] [full|window] [sound|mute] With no arguments (NetBeans' Run
 * File) it asks: first and last lesson, speed, full screen, sound. e.g.
 * AutoPlay 1 18 1.0 full sound (every lesson at a person's pace) Esc stops it.
 * It keeps its own progress (your own stars are never touched) and starts each
 * run with none. Keep your hands off the mouse while it plays.
 */
public final class AutoPlay {

    final MainFrame fr;
    final double speed;
    final Pointer pointer = new Pointer();
    volatile boolean stop;

    AutoPlay(MainFrame fr, double speed) {
        this.fr = fr;
        this.speed = speed;
    }

    public static void main(String[] a) throws Exception {
        if (a.length == 0 && !java.awt.GraphicsEnvironment.isHeadless()) {
            a = ask();
            if (a == null) {
                return;
            }
        }
        int from = a.length > 0 ? Integer.parseInt(a[0]) : 1;
        int to = a.length > 1 ? Integer.parseInt(a[1]) : 99;
        double speed = a.length > 2 ? Double.parseDouble(a[2]) : 1.5;
        boolean full = !(a.length > 3 && a[3].equalsIgnoreCase("window"));
        boolean sound = !(a.length > 4 && a[4].equalsIgnoreCase("mute"));
        MainFrame f = open(full, "autoplay", sound);
        AutoPlay p = new AutoPlay(f, speed);
        p.play(from, to);
    }

    /**
     * Starts the app for a recording: its own, empty progress (under the given
     * name), smooth text, full screen without a title bar (or a 1366 x 768
     * window).
     */
    static MainFrame open(final boolean full, String progressName, final boolean sound) throws Exception {
        String node = "digimetz/protocollab/" + progressName;
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node(node);
        prefs.removeNode();
        java.util.prefs.Preferences.userRoot().node(node).putBoolean("sounds", sound);
        System.setProperty(protocollab.learn.Progress.NODE_PROPERTY, node);
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        final MainFrame[] f = new MainFrame[1];
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                Theme.install();
                protocollab.learn.Sound.setEnabled(sound);
                f[0] = new MainFrame();
                if (full) {
                    f[0].setUndecorated(true);
                    f[0].setExtendedState(JFrame.MAXIMIZED_BOTH);
                } else {
                    f[0].setSize(1366, 768);
                    f[0].setLocation(0, 0);
                }
                f[0].setVisible(true);
            }
        });
        Thread.sleep(1500);
        return f[0];
    }

    /**
     * A small window to pick what to record (when started without arguments).
     */
    static String[] ask() throws Exception {
        final List<Lesson> lessons = protocollab.learn.LessonLoader.loadBuiltins(new ArrayList<String>());
        String[] names = new String[lessons.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = (i + 1) + "  " + lessons.get(i).title;
        }
        final javax.swing.JComboBox<String> from = new javax.swing.JComboBox<String>(names);
        final javax.swing.JComboBox<String> to = new javax.swing.JComboBox<String>(names);
        to.setSelectedIndex(names.length - 1);
        from.addActionListener(e -> {
            if (to.getSelectedIndex() < from.getSelectedIndex()) {
                to.setSelectedIndex(from.getSelectedIndex());
            }
        });
        to.addActionListener(e -> {
            if (to.getSelectedIndex() < from.getSelectedIndex()) {
                from.setSelectedIndex(to.getSelectedIndex());
            }
        });
        javax.swing.JSpinner speed = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(1.5, 0.5, 20.0, 0.5));
        javax.swing.JCheckBox full = new javax.swing.JCheckBox("Full screen (else a 1366 x 768 window)", true);
        javax.swing.JCheckBox sound = new javax.swing.JCheckBox("Sound", true);
        javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.GridLayout(0, 2, 8, 6));
        Object[][] rows = {{"Start at lesson", from}, {"Stop after lesson", to}, {"Speed (1 = a person's pace)", speed},
        {"", full}, {"", sound}};
        for (Object[] r : rows) {
            p.add(new javax.swing.JLabel((String) r[0]));
            p.add((Component) r[1]);
        }
        p.add(new javax.swing.JLabel(" "));
        p.add(new javax.swing.JLabel("Esc stops the recording."));
        int ok = javax.swing.JOptionPane.showConfirmDialog(null, p, "Protocol Lab AutoPlay",
                javax.swing.JOptionPane.OK_CANCEL_OPTION, javax.swing.JOptionPane.PLAIN_MESSAGE);
        if (ok != javax.swing.JOptionPane.OK_OPTION) {
            return null;
        }
        return new String[]{String.valueOf(from.getSelectedIndex() + 1), String.valueOf(to.getSelectedIndex() + 1),
            String.valueOf(speed.getValue()), full.isSelected() ? "full" : "window", sound.isSelected() ? "sound" : "mute"};
    }

    // ================================================================== the play-through
    void play(int from, int to) throws Exception {
        install();
        LearnPanel lp = fr.learnPanel();
        List<Lesson> all = lp.lessons();
        to = Math.min(to, all.size());
        for (int n = from; n <= to && !stop; n++) {
            playLesson(lp, all.get(n - 1), n, n == to);
        }
        pause(1200);
        say(ProtocolLab.APP_NAME + ": " + ProtocolLab.DESCRIPTION.replace(".", "") + ". " + ProtocolLab.SPONSOR
                + " (digimetz.com).", 5000);
        say(null, 0);
        pause(800);
        System.exit(0);
    }

    /**
     * Puts the pointer on the window, hides the real one, and makes Esc stop.
     */
    void install() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            pointer.install(fr);
            hideRealCursor(fr);
            fr.getRootPane().registerKeyboardAction(e -> stop = true, javax.swing.KeyStroke.getKeyStroke("ESCAPE"),
                    JComponent.WHEN_IN_FOCUSED_WINDOW);
        });
        pointer.jumpTo(center(fr.getContentPane()));
    }

    void playLesson(LearnPanel lp, Lesson les, int number, boolean last) throws Exception {
        System.out.println("AutoPlay: lesson " + number + " " + les.title);
        // from the lesson map: the Learn tab, then the lesson
        Component learnTab = tabComponent("Learn");
        if (learnTab != null) {
            glideTo(learnTab, null);
            pause(250);
            pointer.click();
        }
        SwingUtilities.invokeAndWait(() -> {
            fr.showTab("Learn");
            if (lp.player().isActive()) {
                lp.player().close();
            }
        });
        pause(900);
        SwingUtilities.invokeAndWait(() -> lp.start(les));
        pause(1200);
        LessonPlayer pl = lp.player();
        for (int guard = 0; guard < les.steps.size() + 3 && !stop; guard++) {
            AbstractButton next = nextButton(pl);
            if (next == null) {
                break; // the result screen
            }
            readStep(pl);
            int s = currentStep(pl, les);
            Lesson.Task t = s >= 0 && s < les.steps.size() ? les.steps.get(s).task : null;
            if (t != null && t.type == Lesson.TaskType.QUIZ) {
                List<JRadioButton> opts = options(pl);
                // answers are numbered from 1 in the lesson files
                if (t.answer >= 1 && t.answer <= opts.size()) {
                    JRadioButton right = opts.get(t.answer - 1);
                    glideTo(right, new Point(10, right.getHeight() / 2));
                    pause(400);
                    pointer.click();
                    SwingUtilities.invokeAndWait(() -> right.setSelected(true));
                    pause(500);
                }
                next = nextButton(pl); // "Check"
                clickButton(next);
                pause(Math.max(2500, textOf(pl).length() * 12));
            } else if (t != null) {
                AbstractButton show = find(pl, "Show me");
                if (show != null && show.isEnabled()) {
                    clickButton(show);
                    // wait for the task to be solved (Show me may play the scope)
                    long end = System.currentTimeMillis() + 20000;
                    while (System.currentTimeMillis() < end && !stop && !nextButton(pl).isEnabled()) {
                        Thread.sleep(200);
                    }
                    pause(2200);
                }
            }
            next = nextButton(pl);
            if (next == null) {
                break;
            }
            if (!next.isEnabled()) {
                System.out.println("AutoPlay: lesson " + number + " stuck at a step");
                return;
            }
            clickButton(next);
            pause(900);
        }
        // the result screen: stars, then on to the next lesson (or the map after the last one)
        pause(3200);
        AbstractButton go = last ? find(pl, "Map") : find(pl, "Next lesson");
        if (go != null) {
            clickButton(go);
            pause(900);
        }
    }

    /**
     * Reads the step's text at reading speed.
     */
    void readStep(LessonPlayer pl) throws Exception {
        String text = textOf(pl);
        pause(Math.max(2000, Math.min(9000, text.length() * 42)));
    }

    static String textOf(Container pl) throws Exception {
        final String[] t = {""};
        SwingUtilities.invokeAndWait(() -> {
            for (Component c : all(pl)) {
                if (c instanceof JEditorPane && c.isShowing()) {
                    try {
                        javax.swing.text.Document d = ((JEditorPane) c).getDocument();
                        t[0] = d.getText(0, d.getLength()).trim();
                    } catch (Exception ignored) {
                        // no text
                    }
                }
            }
        });
        return t[0];
    }

    /**
     * Which step the player shows (0-based).
     */
    static int currentStep(LessonPlayer pl, Lesson les) throws Exception {
        final int[] r = {-1};
        SwingUtilities.invokeAndWait(() -> r[0] = pl.stepIndex());
        return r[0];
    }

    static List<JRadioButton> options(Container pl) throws Exception {
        final List<JRadioButton> out = new ArrayList<JRadioButton>();
        SwingUtilities.invokeAndWait(() -> {
            for (Component c : all(pl)) {
                if (c instanceof JRadioButton && c.isShowing()) {
                    out.add((JRadioButton) c);
                }
            }
        });
        return out;
    }

    /**
     * The player's Next button: it reads "Next", "Check" or "Finish".
     */
    static AbstractButton nextButton(Container pl) {
        for (Component c : all(pl)) {
            if (c instanceof AbstractButton && c.isShowing()) {
                String t = ((AbstractButton) c).getText();
                if ("Next".equals(t) || "Check".equals(t) || "Finish".equals(t)) {
                    return (AbstractButton) c;
                }
            }
        }
        return null;
    }

    Component tabComponent(String name) {
        javax.swing.JTabbedPane tabs = fr.tabs();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            Component c = tabs.getComponentAt(i);
            if (c != null && name.equals(c.getName())) {
                java.awt.Rectangle r = tabs.getBoundsAt(i);
                if (r == null) {
                    return null;
                }
                return new TabSpot(tabs, r);
            }
        }
        return null;
    }

    /**
     * A tab's rectangle, as a component the pointer can glide to.
     */
    static final class TabSpot extends Component {

        private static final long serialVersionUID = 1L;
        final Component tabs;
        final java.awt.Rectangle r;

        TabSpot(Component tabs, java.awt.Rectangle r) {
            this.tabs = tabs;
            this.r = r;
        }
    }

    // ================================================================== small actions
    void clickButton(AbstractButton b) throws Exception {
        if (b == null || stop) {
            return;
        }
        glideTo(b, null);
        pause(300);
        pointer.click();
        SwingUtilities.invokeAndWait(() -> b.doClick(0));
    }

    /**
     * Clicks a toolbar button (by its target name, such as "run" or "play").
     */
    void clickTarget(String name) throws Exception {
        JComponent c = fr.target(name);
        if (c instanceof AbstractButton) {
            clickButton((AbstractButton) c);
        }
    }

    void say(String text, long ms) throws Exception {
        pointer.caption(text);
        if (text != null) {
            pause(ms);
        }
    }

    static AbstractButton find(Container c, String text) {
        for (Component k : all(c)) {
            if (k instanceof AbstractButton && k.isShowing() && text.equals(((AbstractButton) k).getText())) {
                return (AbstractButton) k;
            }
        }
        return null;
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

    // ================================================================== the pointer's movement
    /**
     * Glides the pointer to a component's centre, or to a point inside it.
     */
    void glideTo(Component c, Point inside) throws Exception {
        final Point[] target = new Point[1];
        SwingUtilities.invokeAndWait(() -> {
            if (c instanceof TabSpot) {
                TabSpot t = (TabSpot) c;
                Point p = new Point(t.r.x + t.r.width / 2, t.r.y + t.r.height / 2);
                SwingUtilities.convertPointToScreen(p, t.tabs);
                target[0] = p;
                return;
            }
            if (!c.isShowing()) {
                return;
            }
            Point p = inside != null ? new Point(inside) : new Point(c.getWidth() / 2, c.getHeight() / 2);
            SwingUtilities.convertPointToScreen(p, c);
            target[0] = p;
        });
        if (target[0] != null) {
            pointer.glide(target[0], speed);
        }
    }

    static Point center(Component c) {
        Point p = new Point(c.getWidth() / 2, c.getHeight() / 2);
        SwingUtilities.convertPointToScreen(p, c);
        return p;
    }

    void pause(long ms) throws InterruptedException {
        if (stop) {
            System.exit(0);
        }
        Thread.sleep(Math.max(1, (long) (ms / speed)));
    }

    static void hideRealCursor(Window w) {
        BufferedImage blank = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        w.setCursor(w.getToolkit().createCustomCursor(blank, new Point(0, 0), "none"));
    }

    /**
     * The drawn mouse pointer: painted on the glass pane of the window in
     * front, with a ring when it clicks, a caption bubble, and the promo
     * overlays (title card, lower third, black fade).
     */
    static final class Pointer extends JComponent {

        private static final long serialVersionUID = 1L;
        volatile Point at = new Point(0, 0);
        private volatile long clickAt;
        private volatile String caption;
        volatile String[] title;
        volatile String[] lower;
        volatile long titleAt;
        volatile long lowerAt;
        volatile boolean arrowHidden;
        private volatile double blackFrom;
        private volatile double blackTo;
        private volatile long blackAt;
        private volatile long blackMs = 1;
        private RootPaneContainer host;

        Pointer() {
            setOpaque(false);
        }

        void install(RootPaneContainer w) {
            if (host != null && host != w) {
                host.getGlassPane().setVisible(false);
            }
            host = w;
            w.setGlassPane(this);
            setVisible(true);
        }

        void jumpTo(Point p) {
            at = new Point(p);
            repaintSoon();
        }

        void glide(Point to, double speed) throws InterruptedException {
            Point from = new Point(at);
            double dist = from.distance(to);
            long ms = (long) ((280 + dist * 0.55) / speed);
            int steps = Math.max(8, (int) (ms / 16));
            // a gentle arc, like a hand, not a ruler
            double bend = Math.min(60, dist * 0.12) * (from.x < to.x ? 1 : -1);
            double nx = -(to.y - from.y) / Math.max(1, dist);
            double ny = (to.x - from.x) / Math.max(1, dist);
            for (int i = 1; i <= steps; i++) {
                double t = (double) i / steps;
                double e = t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
                double arc = Math.sin(Math.PI * e) * bend;
                at = new Point((int) Math.round(from.x + (to.x - from.x) * e + nx * arc),
                        (int) Math.round(from.y + (to.y - from.y) * e + ny * arc));
                repaintSoon();
                Thread.sleep(16);
            }
            at = new Point(to);
            repaintSoon();
        }

        void click() {
            clickAt = System.currentTimeMillis();
            animate(450);
        }

        void caption(String text) {
            caption = text;
            repaintSoon();
        }

        /**
         * A big centred title card (first line large, the rest smaller; "*text"
         * in the accent colour); null fades it out.
         */
        void title(String... lines) {
            boolean showing = title != null;
            title = lines == null || lines.length == 0 ? null : lines;
            if (!showing) {
                titleAt = System.currentTimeMillis();
            }
        }

        /**
         * A lower-third caption (big line, small line); null clears it.
         */
        void lower(String big, String small) {
            lower = big == null ? null : new String[]{big, small};
            lowerAt = System.currentTimeMillis();
        }

        /**
         * Fades the whole screen to black (1) or back (0) over ms.
         */
        void black(double to, long ms) {
            blackFrom = blackLevel();
            blackTo = to;
            blackAt = System.currentTimeMillis();
            blackMs = Math.max(1, ms);
        }

        double blackLevel() {
            double k = Math.min(1, (System.currentTimeMillis() - blackAt) / (double) blackMs);
            return blackFrom + (blackTo - blackFrom) * k;
        }

        private void animate(final long ms) {
            new Thread(() -> {
                long end = System.currentTimeMillis() + ms;
                while (System.currentTimeMillis() < end) {
                    repaintSoon();
                    try {
                        Thread.sleep(16);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                repaintSoon();
            }).start();
        }

        private void repaintSoon() {
            SwingUtilities.invokeLater(this::repaint);
        }

        @Override
        public boolean contains(int x, int y) {
            return false; // never takes the mouse: events go to the app
        }

        private static Font font(int style, float size) {
            return new Font(Font.DIALOG, style, 12).deriveFont(size);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (!isShowing()) {
                return;
            }
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Point p = new Point(at);
            SwingUtilities.convertPointFromScreen(p, this);
            long now = System.currentTimeMillis();
            if (!arrowHidden) {
                double ct = (now - clickAt) / 450.0;
                if (ct >= 0 && ct < 1) {
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) (0.6 * (1 - ct))));
                    g.setColor(Theme.ACCENT);
                    g.setStroke(new BasicStroke(3f));
                    double r = 8 + ct * 22;
                    g.draw(new java.awt.geom.Ellipse2D.Double(p.x - r, p.y - r, r * 2, r * 2));
                    g.setComposite(AlphaComposite.SrcOver);
                }
                Path2D arrow = new Path2D.Double();
                arrow.moveTo(0, 0);
                arrow.lineTo(0, 21);
                arrow.lineTo(5, 16.5);
                arrow.lineTo(8.5, 24.5);
                arrow.lineTo(12, 23);
                arrow.lineTo(8.5, 15);
                arrow.lineTo(15, 15);
                arrow.closePath();
                g.translate(p.x, p.y);
                g.setColor(new Color(0, 0, 0, 70));
                g.translate(1.5, 2);
                g.fill(arrow);
                g.translate(-1.5, -2);
                g.setColor(Color.WHITE);
                g.fill(arrow);
                g.setColor(new Color(0x1F2328));
                g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(arrow);
                g.translate(-p.x, -p.y);
                String cap = caption;
                if (cap != null) {
                    drawCaption(g, cap);
                }
            }
            promo(g, now);
            g.dispose();
        }

        /**
         * The promo overlays: lower third, title card, black fade (drawn over
         * everything).
         */
        private void promo(Graphics2D g, long now) {
            String[] lw = lower;
            if (lw != null) {
                float a = (float) Math.min(1, (now - lowerAt) / 350.0);
                int slide = (int) ((1 - a) * 30);
                Font bf = font(Font.BOLD, 34);
                Font sf = font(Font.PLAIN, 19);
                FontMetrics bm = g.getFontMetrics(bf);
                FontMetrics sm = g.getFontMetrics(sf);
                int w = Math.max(bm.stringWidth(lw[0]), lw[1] == null ? 0 : sm.stringWidth(lw[1])) + 56;
                int h = lw[1] == null ? 70 : 100;
                int x = (getWidth() - w) / 2;
                int y = getHeight() - h - 120 + slide;
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                g.setColor(new Color(10, 14, 20, 225));
                g.fillRoundRect(x, y, w, h, 22, 22);
                g.setColor(Theme.ACCENT);
                g.fillRoundRect(x, y + h - 5, w, 5, 5, 5);
                g.setFont(bf);
                g.setColor(Color.WHITE);
                g.drawString(lw[0], x + (w - bm.stringWidth(lw[0])) / 2, y + 46);
                if (lw[1] != null) {
                    g.setFont(sf);
                    g.setColor(new Color(0xC9D1D9));
                    g.drawString(lw[1], x + (w - sm.stringWidth(lw[1])) / 2, y + 80);
                }
                g.setComposite(AlphaComposite.SrcOver);
            }
            String[] tl = title;
            if (tl != null) {
                float a = (float) Math.min(1, (now - titleAt) / 500.0);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a * 0.6f));
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                Font big = font(Font.BOLD, 54);
                Font small = font(Font.PLAIN, 26);
                FontMetrics bm = g.getFontMetrics(big);
                FontMetrics sm = g.getFontMetrics(small);
                int total = bm.getHeight() + (tl.length - 1) * (sm.getHeight() + 10);
                int y = (getHeight() - total) / 2 + bm.getAscent() - (int) ((1 - a) * 20);
                g.setFont(big);
                g.setColor(Color.WHITE);
                g.drawString(tl[0], (getWidth() - bm.stringWidth(tl[0])) / 2, y);
                y += bm.getDescent() + 26;
                for (int i = 1; i < tl.length; i++) {
                    String line = tl[i];
                    boolean accent = line.startsWith("*");
                    if (accent) {
                        line = line.substring(1);
                    }
                    g.setFont(accent ? font(Font.BOLD, 28) : small);
                    FontMetrics m = g.getFontMetrics();
                    g.setColor(accent ? Theme.ACCENT : new Color(0xE6EDF3));
                    y += m.getAscent();
                    g.drawString(line, (getWidth() - m.stringWidth(line)) / 2, y);
                    y += m.getDescent() + 10;
                }
                g.setComposite(AlphaComposite.SrcOver);
            }
            double b = blackLevel();
            if (b > 0.001) {
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.min(1, b)));
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setComposite(AlphaComposite.SrcOver);
            }
        }

        /**
         * A caption at the bottom of the screen, in a speech bubble.
         */
        private void drawCaption(Graphics2D g, String text) {
            Font f = font(Font.PLAIN, 18);
            FontMetrics fm = g.getFontMetrics(f);
            int maxW = Math.min(860, getWidth() - 160);
            List<String> lines = new ArrayList<String>();
            StringBuilder line = new StringBuilder();
            for (String w : text.split(" ")) {
                String t = line.length() == 0 ? w : line + " " + w;
                if (fm.stringWidth(t) > maxW && line.length() > 0) {
                    lines.add(line.toString());
                    line = new StringBuilder(w);
                } else {
                    line = new StringBuilder(t);
                }
            }
            if (line.length() > 0) {
                lines.add(line.toString());
            }
            int widest = 0;
            for (String l : lines) {
                widest = Math.max(widest, fm.stringWidth(l));
            }
            int bw = widest + 40;
            int bh = 24 + lines.size() * fm.getHeight();
            int bx = (getWidth() - bw) / 2;
            int by = getHeight() - bh - 70;
            g.setColor(new Color(0, 0, 0, 80));
            g.fillRoundRect(bx + 2, by + 4, bw, bh, 18, 18);
            g.setColor(new Color(0x22262D));
            g.fillRoundRect(bx, by, bw, bh, 18, 18);
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(1.6f));
            g.drawRoundRect(bx, by, bw, bh, 18, 18);
            g.setFont(f);
            g.setColor(new Color(0xE6EDF3));
            int y = by + 12 + fm.getAscent();
            for (String l : lines) {
                g.drawString(l, bx + 20, y);
                y += fm.getHeight();
            }
        }
    }
}
