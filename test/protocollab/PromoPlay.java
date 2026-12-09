/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import protocollab.learn.Lesson;
import protocollab.ui.MainFrame;

/**
 * A promo / awareness video of Protocol Lab, played by the app itself, full
 * screen, to screen-record: real scenes with big captions over them, from a
 * hook to an end card with the link and the sponsor. Two lengths: short (about
 * 45 seconds, for Reels, Shorts and status) and full (about 1.5 minutes).
 *
 * The words on screen are in promo.txt next to this file: edit them freely.
 * Started without arguments it asks which scenes, the pace, sound and a wait
 * (and remembers them); with arguments: PromoPlay [short|full] [sound|mute]
 * [wait seconds], or PromoPlay custom
 * scenes=hook,scope,protocols,lessons,hand,faults,designer,capture,end pace=1.5
 * sound=true wait=5 Esc stops it. Your own progress is never touched (it keeps
 * its own, like AutoPlay).
 */
public final class PromoPlay {

    static final String[] SCENES = {"hook", "scope", "protocols", "lessons", "hand", "faults", "designer", "capture", "end"};
    static final String[] SCENE_NAMES = {"Opening question over black", "UART on the scope, stepped bit by bit",
        "Quick cuts: I2C, SPI, CAN, USB, IR, LED strip", "A lesson with a quiz", "Driving the wire by hand",
        "Faults and CAN error frames", "The protocol designer", "Importing a real recording", "End card: link and sponsor"};
    static final boolean[] FULL = {true, true, true, true, true, true, true, true, true};
    static final boolean[] SHORT = {true, true, true, true, false, true, false, true, true};

    /**
     * What to record.
     */
    static final class Options {

        boolean[] scenes = FULL.clone();
        boolean quick;
        boolean sound = true;
        boolean full = true;
        int wait = 5;
        double pace = 1.6;
    }

    private final AutoPlay ap;
    private final MainFrame fr;
    private final AutoPlay.Pointer pointer;
    private final Map<String, String> text;
    private javax.swing.Timer repaint;

    private PromoPlay(AutoPlay ap, Map<String, String> text) {
        this.ap = ap;
        this.fr = ap.fr;
        this.pointer = ap.pointer;
        this.text = text;
    }

    public static void main(String[] a) throws Exception {
        File realHome = new File(System.getProperty("user.home"));
        Options o;
        if (a.length == 0 && !java.awt.GraphicsEnvironment.isHeadless()) {
            o = ask(realHome);
            if (o == null) {
                return;
            }
        } else if (a[0].equalsIgnoreCase("custom")) {
            o = new Options();
            Arrays.fill(o.scenes, false);
            for (int i = 1; i < a.length; i++) {
                int eq = a[i].indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String k = a[i].substring(0, eq).toLowerCase();
                String v = a[i].substring(eq + 1);
                if (k.equals("scenes")) {
                    for (String sc : v.split(",")) {
                        int at = Arrays.asList(SCENES).indexOf(sc.trim().toLowerCase());
                        if (at >= 0) {
                            o.scenes[at] = true;
                        }
                    }
                } else if (k.equals("pace")) {
                    o.pace = Double.parseDouble(v);
                } else if (k.equals("sound")) {
                    o.sound = Boolean.parseBoolean(v);
                } else if (k.equals("wait")) {
                    o.wait = Integer.parseInt(v);
                } else if (k.equals("quick")) {
                    o.quick = Boolean.parseBoolean(v);
                } else if (k.equals("window")) {
                    o.full = !Boolean.parseBoolean(v);
                }
            }
        } else {
            o = new Options();
            boolean full = !a[0].equalsIgnoreCase("short");
            o.scenes = (full ? FULL : SHORT).clone();
            o.quick = !full;
            o.pace = full ? 1.6 : 2.6;
            o.sound = !(a.length > 1 && a[1].equalsIgnoreCase("mute"));
            o.wait = a.length > 2 ? Integer.parseInt(a[2]) : 5;
        }
        MainFrame f = AutoPlay.open(o.full, "promo", o.sound);
        AutoPlay ap = new AutoPlay(f, o.pace);
        new PromoPlay(ap, loadText()).play(o);
    }

    /**
     * The start window: a preset or your own mix of scenes, pace, sound and a
     * wait on black (remembered).
     */
    private static Options ask(File realHome) {
        File memo = new File(new File(realHome, ".protocollab"), "promo-last.properties");
        Properties last = new Properties();
        try (InputStream in = new java.io.FileInputStream(memo)) {
            last.load(in);
        } catch (Exception ignored) {
            // first time: the defaults
        }
        final javax.swing.JComboBox<String> preset = new javax.swing.JComboBox<String>(new String[]{
            "Full: about 1.5 minutes (YouTube, Facebook)", "Short: about 45 seconds (Reels, Shorts, status)",
            "My own mix (tick the scenes below)"});
        final javax.swing.JCheckBox[] scene = new javax.swing.JCheckBox[SCENES.length];
        javax.swing.JPanel scenes = new javax.swing.JPanel(new java.awt.GridLayout(0, 1, 0, 2));
        scenes.setBorder(javax.swing.BorderFactory.createTitledBorder("Scenes"));
        boolean[] lastScenes = FULL.clone();
        String ls = last.getProperty("scenes");
        if (ls != null) {
            for (int i = 0; i < SCENES.length; i++) {
                lastScenes[i] = ls.contains("," + SCENES[i] + ",");
            }
        }
        for (int i = 0; i < SCENES.length; i++) {
            scene[i] = new javax.swing.JCheckBox(SCENE_NAMES[i], lastScenes[i]);
            scenes.add(scene[i]);
        }
        final boolean[] syncing = {false};
        final javax.swing.JCheckBox quick = new javax.swing.JCheckBox("Quick timings (like the short one)",
                Boolean.parseBoolean(last.getProperty("quick", "false")));
        final javax.swing.JSpinner pace = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(
                Double.parseDouble(last.getProperty("pace", "1.6")), 0.5, 6.0, 0.2));
        preset.addActionListener(e -> {
            if (preset.getSelectedIndex() > 1) {
                return;
            }
            boolean[] pick = preset.getSelectedIndex() == 0 ? FULL : SHORT;
            syncing[0] = true;
            for (int i = 0; i < SCENES.length; i++) {
                scene[i].setSelected(pick[i]);
            }
            syncing[0] = false;
            quick.setSelected(preset.getSelectedIndex() == 1);
            pace.setValue(preset.getSelectedIndex() == 1 ? 2.6 : 1.6);
        });
        for (javax.swing.JCheckBox c : scene) {
            c.addActionListener(e -> {
                if (!syncing[0]) {
                    preset.setSelectedIndex(2);
                }
            });
        }
        int pi = Integer.parseInt(last.getProperty("preset", "0"));
        if (pi < 2) {
            preset.setSelectedIndex(pi);
        } else {
            preset.setSelectedIndex(2);
            for (int i = 0; i < SCENES.length; i++) {
                scene[i].setSelected(lastScenes[i]);
            }
        }
        javax.swing.JCheckBox sound = new javax.swing.JCheckBox("Sounds", Boolean.parseBoolean(last.getProperty("sound", "true")));
        javax.swing.JCheckBox full = new javax.swing.JCheckBox("Full screen (else a 1366 x 768 window)",
                Boolean.parseBoolean(last.getProperty("full", "true")));
        javax.swing.JSpinner wait = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(
                Integer.parseInt(last.getProperty("wait", "5")), 0, 60, 1));
        javax.swing.JPanel more = new javax.swing.JPanel(new java.awt.GridLayout(0, 2, 8, 4));
        more.setBorder(javax.swing.BorderFactory.createTitledBorder("Timing"));
        more.add(new javax.swing.JLabel("Pointer pace (1 = a person)"));
        more.add(pace);
        more.add(new javax.swing.JLabel("Black screen before it starts (s)"));
        more.add(wait);
        more.add(sound);
        more.add(quick);
        more.add(full);
        javax.swing.JPanel top = new javax.swing.JPanel(new java.awt.BorderLayout(8, 0));
        top.add(new javax.swing.JLabel("Video: "), java.awt.BorderLayout.WEST);
        top.add(preset, java.awt.BorderLayout.CENTER);
        javax.swing.JPanel root = new javax.swing.JPanel(new java.awt.BorderLayout(0, 10));
        root.add(top, java.awt.BorderLayout.NORTH);
        root.add(scenes, java.awt.BorderLayout.CENTER);
        javax.swing.JPanel bottom = new javax.swing.JPanel(new java.awt.BorderLayout(0, 6));
        bottom.add(more, java.awt.BorderLayout.CENTER);
        bottom.add(new javax.swing.JLabel("Start your recorder, then it fades in. Esc stops. The words are in promo.txt."),
                java.awt.BorderLayout.SOUTH);
        root.add(bottom, java.awt.BorderLayout.SOUTH);
        int ok = javax.swing.JOptionPane.showConfirmDialog(null, root, "Protocol Lab promo video",
                javax.swing.JOptionPane.OK_CANCEL_OPTION, javax.swing.JOptionPane.PLAIN_MESSAGE);
        if (ok != javax.swing.JOptionPane.OK_OPTION) {
            return null;
        }
        Options o = new Options();
        StringBuilder sc = new StringBuilder(",");
        for (int i = 0; i < SCENES.length; i++) {
            o.scenes[i] = scene[i].isSelected();
            if (o.scenes[i]) {
                sc.append(SCENES[i]).append(',');
            }
        }
        o.quick = quick.isSelected();
        o.sound = sound.isSelected();
        o.full = full.isSelected();
        o.wait = (Integer) wait.getValue();
        o.pace = ((Number) pace.getValue()).doubleValue();
        Properties p = new Properties();
        p.setProperty("preset", String.valueOf(preset.getSelectedIndex()));
        p.setProperty("scenes", sc.toString());
        p.setProperty("quick", String.valueOf(o.quick));
        p.setProperty("sound", String.valueOf(o.sound));
        p.setProperty("full", String.valueOf(o.full));
        p.setProperty("wait", String.valueOf(o.wait));
        p.setProperty("pace", String.valueOf(o.pace));
        memo.getParentFile().mkdirs();
        try (java.io.OutputStream out = new java.io.FileOutputStream(memo)) {
            p.store(out, "Protocol Lab promo video: the last choices");
        } catch (Exception ignored) {
            // not remembered; no harm
        }
        return o;
    }

    /**
     * promo.txt: name = text (next to this class, or the built-in words if it
     * is missing).
     */
    private static Map<String, String> loadText() {
        Map<String, String> m = new HashMap<String, String>();
        try (InputStream in = PromoPlay.class.getResourceAsStream("promo.txt")) {
            InputStream src = in;
            if (src == null) {
                File f = new File("test/protocollab/promo.txt");
                if (f.isFile()) {
                    src = new java.io.FileInputStream(f);
                }
            }
            if (src != null) {
                BufferedReader r = new BufferedReader(new InputStreamReader(src, StandardCharsets.UTF_8));
                for (String line; (line = r.readLine()) != null;) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int eq = line.indexOf('=');
                    if (eq > 0) {
                        m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                    }
                }
                if (src != in) {
                    src.close();
                }
            }
        } catch (Exception e) {
            System.out.println("PromoPlay: promo.txt not read (" + e + "), using the built-in words");
        }
        return m;
    }

    private String t(String key, String fallback) {
        String v = text.get(key);
        return v == null || v.isEmpty() ? fallback : v;
    }

    // ================================================================== the video
    private boolean on(Options o, String s) {
        return o.scenes[Arrays.asList(SCENES).indexOf(s)];
    }

    private void play(Options o) throws Exception {
        ap.install();
        SwingUtilities.invokeAndWait(() -> {
            fr.getRootPane().registerKeyboardAction(e -> System.exit(0), javax.swing.KeyStroke.getKeyStroke("ESCAPE"),
                    JComponent.WHEN_IN_FOCUSED_WINDOW);
            repaint = new javax.swing.Timer(16, e -> pointer.repaint()); // smooth fades and slides
            repaint.start();
        });
        pointer.arrowHidden = true;
        pointer.black(1, 1);
        setup("uart_8n1.json", "text: Hi", "bit", "text", null);
        sleep(o.wait * 1000L);
        boolean full = !o.quick;
        if (on(o, "hook")) {
            hook(full);
        }
        if (on(o, "scope")) {
            scope(full);
        }
        if (on(o, "protocols")) {
            protocols(full);
        }
        if (on(o, "lessons")) {
            lesson(full);
        }
        if (on(o, "hand")) {
            hand(full);
        }
        if (on(o, "faults")) {
            faults(full);
        }
        if (on(o, "designer")) {
            designer(full);
        }
        if (on(o, "capture")) {
            capture(full);
        }
        if (on(o, "end")) {
            endCard(full);
        } else {
            pointer.black(1, 1200);
            sleep(1500);
        }
        System.exit(0);
    }

    /**
     * "What does a byte look like on a wire?" over black, then the app fades
     * in.
     */
    private void hook(boolean full) throws Exception {
        pointer.title(t("hook1", "What does a byte look like on a wire?"));
        pointer.black(0.35, 800);
        sleep(full ? 2600 : 2000);
        pointer.title(t("hook1", "What does a byte look like on a wire?"), "*" + t("hook2", "Let's look."));
        sleep(full ? 2200 : 1600);
        pointer.title((String[]) null);
        pointer.black(0, 700);
        sleep(800);
    }

    /**
     * UART "Hi" on the scope: Run, back to the start, then Play steps through
     * it bit by bit.
     */
    private void scope(boolean full) throws Exception {
        pointer.black(0, 300);
        pointer.arrowHidden = false;
        setup("uart_8n1.json", "text: Hi", "bit", "text", null);
        sleep(600);
        ap.clickTarget("run");
        sleep(900);
        pointer.lower(t("scope", "See every bit"), t("scope2", "Step through the waveform, bit by bit, like a real scope"));
        ap.clickTarget("first");
        sleep(400);
        ap.clickTarget("play");
        sleep(full ? 6500 : 4200);
        ap.clickTarget("play"); // pause
        pointer.lower(null, null);
        sleep(300);
    }

    /**
     * Quick cuts through the built-in protocols, each run and fitted.
     */
    private void protocols(boolean full) throws Exception {
        String[][] cuts = {{"i2c_bus.json", null}, {"spi_mode0.json", null}, {"can.json", null}, {"usb_fs.json", null},
        {"nec_ir.json", null}, {"ws2812.json", null}};
        int n = full ? cuts.length : 4;
        pointer.arrowHidden = true;
        pointer.lower(t("protocols", "20 protocols built in"),
                t("protocols2", "UART, I2C, SPI, CAN, USB, 1-Wire, infrared, LED strips..."));
        for (int i = 0; i < n; i++) {
            pointer.black(1, 200);
            sleep(220);
            setup(cuts[i][0], cuts[i][1], "field", "text", null);
            sleep(500);
            SwingUtilities.invokeAndWait(() -> fr.pressButton("fit"));
            pointer.black(0, 250);
            sleep(full ? 1900 : 1400);
        }
        pointer.lower(null, null);
        pointer.arrowHidden = false;
    }

    /**
     * A lesson: its card, the quiz answered right, the step done.
     */
    private void lesson(boolean full) throws Exception {
        pointer.black(1, 250);
        sleep(260);
        final protocollab.learn.LearnPanel lp = fr.learnPanel();
        final Lesson les = lp.lessons().get(1); // "UART: the letter A"
        SwingUtilities.invokeAndWait(() -> {
            fr.showTab("Learn");
            lp.start(les);
        });
        sleep(900);
        pointer.black(0, 300);
        pointer.lower(t("lessons", "18 game-like lessons"), t("lessons2", "Stars, badges and quick questions"));
        // through the steps until the first quiz, then answer it
        for (int s = 0; s < les.steps.size(); s++) {
            Lesson.Task task = les.steps.get(s).task;
            if (task != null && task.type == Lesson.TaskType.QUIZ) {
                sleep(full ? 1400 : 900);
                List<javax.swing.JRadioButton> opts = AutoPlay.options(lp.player());
                if (task.answer >= 1 && task.answer <= opts.size()) {
                    javax.swing.JRadioButton right = opts.get(task.answer - 1);
                    ap.glideTo(right, new java.awt.Point(10, right.getHeight() / 2));
                    pointer.click();
                    SwingUtilities.invokeAndWait(() -> right.setSelected(true));
                    sleep(400);
                }
                ap.clickButton(AutoPlay.nextButton(lp.player()));
                sleep(full ? 3200 : 2400);
                break;
            }
            if (task != null) {
                AbstractButton show = AutoPlay.find(lp.player(), "Show me");
                if (show != null) {
                    ap.clickButton(show);
                    sleep(1500);
                }
            }
            AbstractButton next = AutoPlay.nextButton(lp.player());
            if (next == null) {
                break;
            }
            ap.clickButton(next);
            sleep(full ? 900 : 600);
        }
        pointer.lower(null, null);
        SwingUtilities.invokeAndWait(() -> {
            if (lp.player().isActive()) {
                lp.player().close();
            }
        });
    }

    /**
     * "Be the UART": the Hand view, slots clicked in, the decoder reading them
     * live.
     */
    private void hand(boolean full) throws Exception {
        pointer.black(1, 250);
        sleep(260);
        // 'K' (0x4B), LSB first after the start bit: 0 | 1 1 0 1 0 0 1 0 | 1
        setup("uart_8n1.json", null, "bit", "hand", "");
        SwingUtilities.invokeAndWait(() -> fr.showTab("Send"));
        pointer.black(0, 300);
        pointer.lower(t("hand", "Be the transmitter"), t("hand2", "Drive the wire yourself, slot by slot"));
        int[] bits = {0, 1, 1, 0, 1, 0, 0, 1, 0, 1, 1};
        AbstractButton nextSlot = AutoPlay.find(fr.getContentPane(), "Next slot");
        AbstractButton low = null;
        AbstractButton high = null;
        for (java.awt.Component c : AutoPlay.all(fr.getContentPane())) {
            if (c instanceof AbstractButton && c.isShowing()) {
                String s = ((AbstractButton) c).getText();
                if (s != null && s.contains("0") && s.toLowerCase().contains("low") && low == null) {
                    low = (AbstractButton) c;
                } else if (s != null && s.contains("1") && (s.toLowerCase().contains("high") || s.toLowerCase().contains("go"))
                        && high == null) {
                    high = (AbstractButton) c;
                }
            }
        }
        int n = full ? bits.length : 6;
        for (int i = 0; i < n && nextSlot != null; i++) {
            AbstractButton b = bits[i] == 0 ? low : high;
            if (b != null) {
                ap.clickButton(b);
            }
            sleep(250);
            ap.clickButton(nextSlot);
            sleep(full ? 350 : 250);
        }
        sleep(full ? 2200 : 1400);
        pointer.lower(null, null);
    }

    /**
     * CAN with a glitch: error frames, then a stuck line.
     */
    private void faults(boolean full) throws Exception {
        pointer.black(1, 250);
        sleep(260);
        pointer.arrowHidden = true;
        Lesson.FaultSpec g = new Lesson.FaultSpec();
        g.kind = protocollab.engine.Faults.Kind.GLITCH;
        g.line = "CAN";
        g.at = 30.25;
        g.width = 0.5;
        g.inBits = true;
        Lesson.Setup s = base("can.json", "ID=0x123 DLC=2 DATA=0x11,0x22\nID=0x124 DLC=1 DATA=0x33", "field", "text", null);
        s.clearFaults = true;
        s.faults.add(g);
        apply(s);
        SwingUtilities.invokeAndWait(() -> {
            fr.showTab("Scope");
            fr.pressButton("fit");
        });
        pointer.black(0, 300);
        pointer.lower(t("faults", "Break it on purpose"), t("faults2", "Glitches, noise, clock errors, CAN error frames"));
        sleep(full ? 5200 : 3800);
        pointer.lower(null, null);
        Lesson.Setup clean = base("can.json", null, "field", "text", null);
        clean.clearFaults = true;
        apply(clean);
        pointer.arrowHidden = false;
    }

    /**
     * The designer: opened from the toolbar, a few items picked in its tree.
     */
    private void designer(boolean full) throws Exception {
        pointer.black(1, 250);
        sleep(260);
        setup("i2c_write.json", null, "field", "text", null);
        pointer.black(0, 300);
        sleep(300);
        ap.clickTarget("definition");
        sleep(1500);
        final JFrame[] d = new JFrame[1];
        for (java.awt.Window w : java.awt.Window.getWindows()) {
            if (w instanceof protocollab.designer.DesignerFrame && w.isVisible()) {
                d[0] = (JFrame) w;
            }
        }
        if (d[0] == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            d[0].setBounds(fr.getBounds());
            pointer.install(d[0]);
            AutoPlay.hideRealCursor(d[0]);
        });
        pointer.lower(t("designer", "Design your own protocol"), t("designer2", "Fields, timing and checks, without writing code"));
        final javax.swing.JTree tree = (javax.swing.JTree) firstOf(d[0].getContentPane(), javax.swing.JTree.class);
        if (tree != null) {
            int[] rows = full ? new int[]{1, 3, 6, 9} : new int[]{1, 6};
            for (final int r : rows) {
                if (r >= tree.getRowCount()) {
                    continue;
                }
                java.awt.Rectangle b = tree.getRowBounds(r);
                ap.glideTo(tree, new java.awt.Point(b.x + 30, b.y + b.height / 2));
                pointer.click();
                SwingUtilities.invokeAndWait(() -> tree.setSelectionRow(r));
                sleep(full ? 1300 : 900);
            }
        }
        sleep(800);
        pointer.lower(null, null);
        pointer.black(1, 250);
        sleep(260);
        SwingUtilities.invokeAndWait(() -> {
            d[0].dispose();
            pointer.install(fr);
        });
        pointer.black(0, 250);
    }

    /**
     * A real SPI recording (a flash chip's ID) imported and decoded.
     */
    private void capture(boolean full) throws Exception {
        pointer.black(1, 250);
        sleep(260);
        setup("spi_mode0.json", null, "field", "text", null);
        File f = new File(sampleFolder(), "spi_flash_id_pulseview.vcd");
        pointer.black(0, 300);
        AbstractButton imp = fr.target("import") instanceof AbstractButton ? (AbstractButton) fr.target("import") : null;
        if (imp != null) {
            ap.glideTo(imp, null);
            pointer.click();
        }
        SwingUtilities.invokeAndWait(() -> fr.importRecording(f));
        sleep(1200);
        pointer.lower(t("capture", "Decode real recordings"), t("capture2", "VCD and CSV from PulseView, Saleae Logic and more"));
        sleep(full ? 4800 : 3400);
        pointer.lower(null, null);
    }

    private static File sampleFolder() {
        File f = protocollab.Res.folder("examples/captures");
        return f != null ? f : new File("examples/captures");
    }

    /**
     * The end card: the name, the promise, the link and the sponsor.
     */
    private void endCard(boolean full) throws Exception {
        pointer.arrowHidden = true;
        pointer.black(1, 350);
        sleep(380);
        setup("uart_8n1.json", "text: Hi", "bit", "text", null);
        pointer.black(0.15, 600);
        sleep(700);
        String n = t("end1", "Protocol Lab");
        String p = t("end2", "Learn and design digital protocols");
        pointer.title(n, p);
        sleep(full ? 2200 : 1300);
        pointer.title(n, p, "*" + t("end3", "Free and open source"), t("end4", "github.com/stark9000"));
        sleep(full ? 2800 : 1900);
        pointer.title(n, p, "*" + t("end3", "Free and open source"), t("end4", "github.com/stark9000"), " ",
                "*" + t("end5", ProtocolLab.SPONSOR), t("end6", "digimetz.com"));
        sleep(4500);
        pointer.black(1, 1500);
        sleep(1800);
    }

    // ================================================================== helpers
    /**
     * Switches protocol, what is sent, the step size and the Send view, and
     * runs it (as a lesson does).
     */
    private void setup(String protocol, String send, String granularity, String view, String hand) throws Exception {
        apply(base(protocol, send, granularity, view, hand));
    }

    private static Lesson.Setup base(String protocol, String send, String granularity, String view, String hand) {
        Lesson.Setup s = new Lesson.Setup();
        s.protocol = protocol;
        s.send = send;
        s.run = true;
        s.granularity = granularity;
        s.view = view;
        s.hand = hand;
        return s;
    }

    private void apply(final Lesson.Setup s) throws Exception {
        final Object lock = new Object();
        final boolean[] done = {false};
        SwingUtilities.invokeAndWait(() -> fr.applySetup(s, new HashMap<String, Long>(), () -> {
            synchronized (lock) {
                done[0] = true;
                lock.notifyAll();
            }
        }));
        long end = System.currentTimeMillis() + 8000;
        synchronized (lock) {
            while (!done[0] && System.currentTimeMillis() < end) {
                lock.wait(100);
            }
        }
        sleep(200);
    }

    private static java.awt.Component firstOf(java.awt.Container c, Class<?> cl) {
        for (java.awt.Component k : AutoPlay.all(c)) {
            if (cl.isInstance(k)) {
                return k;
            }
        }
        return null;
    }

    private static void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    static List<String> sceneList() {
        return new ArrayList<String>(Arrays.asList(SCENES));
    }
}
