/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import protocollab.engine.HandWire;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.Drive;

/**
 * Send view where the learner is the transmitter: one big switch per line, and a
 * "Next slot" button that moves time on. Every change is decoded straight away.
 */
public final class HandPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    public interface Listener {
        /** The wire changed: run the decoder on {@link HandPanel#wire()}. */
        void handChanged();
    }

    private final Listener listener;
    private HandWire wire;
    private final JPanel switches = new JPanel(new GridBagLayout());
    private final List<LevelSwitch> sw = new ArrayList<LevelSwitch>();
    private final JLabel slotInfo = new JLabel();
    private final JSpinner slotSpin = new JSpinner(new SpinnerNumberModel(104.167, 0.01, 1e6, 1.0));
    private final JSpinner repeatSpin = new JSpinner(new SpinnerNumberModel(1, 1, 64, 1));
    private final JTextArea script = new JTextArea(3, 20);
    private final JLabel scriptErr = new JLabel(" ");
    private final JLabel hint = new JLabel(" ");
    private final JButton undoBtn;
    private boolean loading;

    public HandPanel(Listener l) {
        super(new BorderLayout(0, 6));
        this.listener = l;
        JLabel intro = new JLabel("<html><div style='width:" + protocollab.ui.Theme.cssPx(330) + "px'>You are the transmitter. Set each line, then press "
                + "<b>Next slot</b> to move time on. The decoder reads your wire live.<br>"
                + "<font color='#8B949E'>Keys: 1, 2, 3 ... flip a line, Space = next slot, Backspace = undo.</font></div></html>");
        add(intro, BorderLayout.NORTH);

        JPanel mid = new JPanel(new BorderLayout(0, 6));
        switches.setOpaque(false);
        mid.add(switches, BorderLayout.NORTH);

        JPanel slotBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton next = new ToolButton("Next slot", Theme.icon("play", 16), "Finish this time slot and start the next (Space)", true);
        next.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                next();
            }
        });
        slotBar.add(next);
        slotBar.add(new JLabel("×"));
        repeatSpin.setPreferredSize(new Dimension(52, 26));
        repeatSpin.setToolTipText("How many slots Next slot adds (to hold a level for several bits)");
        slotBar.add(repeatSpin);
        undoBtn = new ToolButton("Undo", Theme.icon("back", 16), "Take back the last slot (Backspace)", false);
        undoBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                undo();
            }
        });
        slotBar.add(undoBtn);
        JButton clear = new ToolButton("Clear", Theme.icon("delete", 16), "Start again from an idle bus", false);
        clear.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (wire != null) {
                    wire.clear();
                    changed(true);
                }
            }
        });
        slotBar.add(clear);
        JPanel slotRow = new JPanel(new BorderLayout(0, 2));
        slotRow.add(slotBar, BorderLayout.NORTH);
        JPanel lenRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        lenRow.add(new JLabel("Slot length (µs)"));
        slotSpin.setPreferredSize(new Dimension(100, 26));
        slotSpin.setToolTipText("How long one slot lasts. It starts at one bit time (half a bit for clocked buses).");
        slotSpin.addChangeListener(new javax.swing.event.ChangeListener() {
            @Override
            public void stateChanged(javax.swing.event.ChangeEvent e) {
                if (wire != null && !loading) {
                    wire.slotNs = Math.max(1, Math.round(((Number) slotSpin.getValue()).doubleValue() * 1000));
                    changed(false);
                }
            }
        });
        lenRow.add(slotSpin);
        slotInfo.setForeground(Theme.TEXT_DIM);
        lenRow.add(slotInfo);
        slotRow.add(lenRow, BorderLayout.CENTER);
        hint.setForeground(Theme.WARN);
        slotRow.add(hint, BorderLayout.SOUTH);
        JPanel slotWrap = new JPanel(new BorderLayout());
        slotWrap.add(slotRow, BorderLayout.NORTH);
        mid.add(slotWrap, BorderLayout.CENTER);

        JPanel sc = new JPanel(new BorderLayout(0, 2));
        JPanel scHead = new JPanel(new BorderLayout());
        JLabel scl = new JLabel("Script");
        scl.setForeground(Theme.TEXT_DIM);
        scHead.add(scl, BorderLayout.WEST);
        JButton apply = new ToolButton("Load script", Theme.icon("reload", 16),
                "Replace the wire by this script: LINE=0 / LINE=1 sets a line, | ends a slot, |3 makes it three slots", false);
        apply.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                loadScript(script.getText());
            }
        });
        scHead.add(apply, BorderLayout.EAST);
        sc.add(scHead, BorderLayout.NORTH);
        script.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        script.setLineWrap(true);
        sc.add(new JScrollPane(script), BorderLayout.CENTER);
        scriptErr.setForeground(Theme.ERROR);
        sc.add(scriptErr, BorderLayout.SOUTH);
        mid.add(sc, BorderLayout.SOUTH);
        add(mid, BorderLayout.CENTER);

        bind("SPACE", "next", new Runnable() {
            @Override
            public void run() {
                next();
            }
        });
        bind("BACK_SPACE", "undo", new Runnable() {
            @Override
            public void run() {
                undo();
            }
        });
        for (int k = 1; k <= 9; k++) {
            final int pos = k - 1;
            bind(String.valueOf(k), "flip" + k, new Runnable() {
                @Override
                public void run() {
                    if (pos < sw.size()) {
                        flip(sw.get(pos).line); // the k-th switch shown (carrier lines have none)
                    }
                }
            });
        }
    }

    private void bind(String key, String name, final Runnable r) {
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        if (r != null) {
            getActionMap().put(name, new AbstractAction() {
                private static final long serialVersionUID = 1L;

                /** Only while this view is on screen, and never while typing in a text field. */
                @Override
                public boolean isEnabled() {
                    java.awt.Component fo = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                    return HandPanel.this.isShowing() && wire != null && !(fo instanceof javax.swing.text.JTextComponent)
                            && !(fo instanceof javax.swing.AbstractButton);
                }

                @Override
                public void actionPerformed(ActionEvent e) {
                    r.run();
                }
            });
        }
    }

    /** Shows the lines of a protocol; keeps the current wire if it is for the same protocol. */
    public void load(ProtocolDef def) {
        if (def == null) {
            wire = null;
            switches.removeAll();
            sw.clear();
            revalidate();
            repaint();
            return;
        }
        if (wire == null || wire.def != def) {
            String old = wire != null && wire.def.name.equals(def.name) ? wire.script() : null;
            wire = new HandWire(def);
            if (old != null) {
                wire.load(old);
            }
        }
        switches.removeAll();
        sw.clear();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.insets = new Insets(3, 0, 3, 8);
        c.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < def.lines.size(); i++) {
            ProtocolDef.LineDef ld = def.lines.get(i);
            if (ld.carrierOf != null) {
                continue; // made from another line (IR LED carrier): not switched by hand
            }
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            JLabel key = new JLabel(String.valueOf(sw.size() + 1));
            key.setForeground(Theme.TEXT_DIM);
            key.setToolTipText("Press " + (sw.size() + 1) + " to flip " + ld.name);
            switches.add(key, c);
            c.gridx = 1;
            JLabel name = new JLabel(ld.name);
            name.setFont(name.getFont().deriveFont(Font.BOLD, 14f));
            name.setForeground(color(ld));
            name.setPreferredSize(new Dimension(58, 24));
            switches.add(name, c);
            c.gridx = 2;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            LevelSwitch s = new LevelSwitch(i, ld);
            sw.add(s);
            switches.add(s, c);
            c.gridy++;
        }
        loading = true;
        slotSpin.setValue(wire.slotNs / 1000.0);
        loading = false;
        refresh();
        revalidate();
        repaint();
    }

    private static Color color(ProtocolDef.LineDef ld) {
        try {
            return ld.color != null ? Color.decode(ld.color) : Theme.TEXT;
        } catch (NumberFormatException e) {
            return Theme.TEXT;
        }
    }

    public HandWire wire() {
        return wire;
    }

    /** Replaces the wire by a script (lessons use this). Returns an error, or null. */
    public String loadScript(String s) {
        if (wire == null) {
            return "no protocol";
        }
        String err = wire.load(s);
        scriptErr.setText(err == null ? " " : err);
        changed(err == null);
        return err;
    }

    /** Like loadScript, but without telling the listener (the caller runs afterwards). */
    public String loadQuiet(String s) {
        if (wire == null) {
            return "no protocol";
        }
        String err = wire.load(s);
        script.setText(err == null ? wire.script() : s);
        scriptErr.setText(err == null ? " " : err);
        refresh();
        return err;
    }

    public void flip(int line) {
        if (wire == null || line >= wire.def.lines.size()) {
            return;
        }
        wire.toggle(line);
        changed(true);
    }

    public void next() {
        if (wire == null) {
            return;
        }
        wire.next(((Number) repeatSpin.getValue()).intValue());
        changed(true);
    }

    public void undo() {
        if (wire != null && wire.undo()) {
            changed(true);
        }
    }

    private void changed(boolean writeScript) {
        if (writeScript) {
            script.setText(wire.script());
            scriptErr.setText(" ");
        }
        refresh();
        listener.handChanged();
    }

    private void refresh() {
        for (LevelSwitch s : sw) {
            s.repaint();
        }
        if (wire != null) {
            int slots = wire.size() - 3;
            double bits = (double) wire.slotNs * slots / wire.def.bitTimeNs();
            slotInfo.setText(" slot " + (slots + 1) + "  (" + String.format(java.util.Locale.ROOT, "%.1f", bits) + " bit times)");
            undoBtn.setEnabled(wire.size() > 3);
            hint.setText(stuffHint());
        }
    }

    /**
     * Bit stuffing help (CAN): after the given number of equal bits inside a frame the next bit must be
     * the opposite one. Counted over the finished slots, from the last start of frame.
     */
    private String stuffHint() {
        int after = wire.def.encoding.stuffAfter;
        if (after <= 0 || wire.def.lines.size() != 1) {
            return " ";
        }
        int now = wire.now();
        // find the start of the frame: the first dominant slot after a long recessive stretch
        int start = -1;
        int rec = 0;
        for (int k = 0; k < now; k++) {
            int v = wire.levelIn(k, 0);
            if (v == 0 && (start < 0 || rec >= 10)) {
                start = k;
            }
            rec = v == 1 ? rec + 1 : 0;
        }
        if (start < 0 || rec >= 7) {
            return " ";
        }
        int run = 0;
        int last = -1;
        for (int k = start; k < now; k++) {
            int v = wire.levelIn(k, 0);
            if (run == after) {
                run = 1; // that slot was a stuff bit
                last = v;
                continue;
            }
            run = v == last ? run + 1 : 1;
            last = v;
        }
        if (run == after) {
            int need = 1 - last;
            return "<html>" + after + " equal bits in a row: this slot must be a <b>stuff bit</b> = " + need
                    + (wire.level(0) == need ? " \u2713" : " (set it to " + need + ")")
                    + "<br><font color='#8B949E'>(only from SOF to the end of the CRC)</font></html>";
        }
        return " ";
    }

    /** A big two-position switch showing the level of one line in the slot being edited. */
    private final class LevelSwitch extends JComponent {

        private static final long serialVersionUID = 1L;
        private final int line;
        private final ProtocolDef.LineDef ld;

        LevelSwitch(int line, ProtocolDef.LineDef ld) {
            this.line = line;
            this.ld = ld;
            setPreferredSize(new Dimension(220, 34));
            setMinimumSize(new Dimension(160, 34));
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            setToolTipText(ld.drive == Drive.OPENDRAIN
                    ? "Open-drain: you can pull " + ld.name + " low, or let go and the pull-up brings it high"
                    : "Push-pull: you drive " + ld.name + " high or low");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (wire == null) {
                        return;
                    }
                    int want = e.getX() < getWidth() / 2 ? 0 : 1;
                    if (wire.level(LevelSwitch.this.line) != want) {
                        flip(LevelSwitch.this.line);
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            int lvl = wire == null ? ld.idle : wire.level(line);
            g.setColor(Theme.RAISED);
            g.fillRoundRect(0, 0, w - 1, h - 1, h, h);
            int half = (w - 1) / 2;
            Color col = color(ld);
            g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 70));
            if (lvl == 0) {
                g.fillRoundRect(0, 0, half + h / 2, h - 1, h, h);
            } else {
                g.fillRoundRect(half - h / 2, 0, w - 1 - half + h / 2, h - 1, h, h);
            }
            g.setColor(Theme.BORDER);
            g.drawRoundRect(0, 0, w - 1, h - 1, h, h);
            boolean od = ld.drive == Drive.OPENDRAIN;
            String lo = od ? "0  pull low" : "0  LOW";
            String hi = od ? "1  let go" : "1  HIGH";
            g.setFont(getFont().deriveFont(Font.BOLD, 12f));
            java.awt.FontMetrics fm = g.getFontMetrics();
            g.setColor(lvl == 0 ? Theme.TEXT : Theme.TEXT_DIM);
            g.drawString(lo, half / 2 - fm.stringWidth(lo) / 2 + 6, h / 2 + fm.getAscent() / 2 - 2);
            g.setColor(lvl == 1 ? Theme.TEXT : Theme.TEXT_DIM);
            g.drawString(hi, half + half / 2 - fm.stringWidth(hi) / 2, h / 2 + fm.getAscent() / 2 - 2);
            g.dispose();
        }
    }
}
