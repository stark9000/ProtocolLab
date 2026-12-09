/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import protocollab.io.Capture;
import protocollab.io.CaptureRun;
import protocollab.model.ProtocolDef;

/**
 * The Send tab while a recording is loaded: where it came from, which recorded channel is which
 * line of the protocol (or a fixed level), which lines are upside down, and a hint when the
 * recording does not decode.
 */
public final class CapturePanel extends JPanel {

    private static final long serialVersionUID = 1L;

    /** What the panel asks of the main window. */
    public interface Listener {

        void mappingChanged();

        void importAnother();

        void closeCapture();
    }

    private final Listener listener;
    private final JLabel title = new JLabel();
    private final JLabel info = new JLabel();
    private final JPanel rows = new JPanel(new GridBagLayout());
    private final JLabel hint = new JLabel();
    private CaptureRun run;
    private ProtocolDef def;
    private boolean filling;

    public CapturePanel(Listener l) {
        super(new BorderLayout(0, 8));
        this.listener = l;
        setBorder(BorderFactory.createEmptyBorder(6, 2, 4, 2));
        JPanel top = new JPanel(new BorderLayout(0, 2));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 13f));
        title.setIcon(Theme.icon("import", 16));
        info.setForeground(Theme.TEXT_DIM);
        top.add(title, BorderLayout.NORTH);
        top.add(info, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        JPanel mid = new JPanel(new BorderLayout(0, 6));
        JPanel stack = new JPanel(new BorderLayout(0, 6));
        JLabel head = new JLabel(Theme.wrapAt(330, "Which recorded channel is which line? Tick <b>upside down</b> for a "
                + "line that is low when it should be high (an IR receiver's output, a line seen through an inverter)."));
        head.setForeground(Theme.TEXT_DIM);
        // everything stacked at the top; the space below stays empty
        stack.add(head, BorderLayout.NORTH);
        stack.add(rows, BorderLayout.CENTER);
        hint.setForeground(Theme.WARN);
        stack.add(hint, BorderLayout.SOUTH);
        mid.add(stack, BorderLayout.NORTH);
        add(mid, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton another = new JButton("Import another...", Theme.icon("import", 16));
        another.setToolTipText("Open a different recording (.vcd or .csv)");
        another.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                listener.importAnother();
            }
        });
        JButton close = new JButton("Close recording", Theme.icon("delete", 16));
        close.setToolTipText("Go back to sending your own frames");
        close.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                listener.closeCapture();
            }
        });
        buttons.add(another);
        buttons.add(close);
        add(buttons, BorderLayout.SOUTH);
    }

    public CaptureRun run() {
        return run;
    }

    /** Shows a recording against a protocol (again, if the protocol changed). */
    public void show(CaptureRun r, ProtocolDef d) {
        if (r == run && d == def) {
            return;
        }
        run = r;
        def = d;
        if (d == null) {
            title.setText(r.capture.source);
            info.setText("Pick a protocol that has no errors to decode it.");
            rows.removeAll();
            return;
        }
        r.fit(d);
        Capture c = r.capture;
        title.setText(c.source);
        StringBuilder sb = new StringBuilder("<html>").append(Theme.esc(c.format)).append(": ").append(Theme.esc(c.summary()));
        for (String n : c.notes) {
            sb.append("<br>").append(Theme.esc(n));
        }
        info.setText(sb.append("</html>").toString());
        fillRows();
        setHint(null);
    }

    /** Forgets the recording. */
    public void clear() {
        run = null;
        def = null;
        rows.removeAll();
        setHint(null);
    }

    public ProtocolDef def() {
        return def;
    }

    private void fillRows() {
        filling = true;
        rows.removeAll();
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = 0;
        g.insets = new Insets(2, 0, 2, 6);
        g.anchor = GridBagConstraints.WEST;
        List<String> choices = new ArrayList<String>();
        StringBuilder volts = new StringBuilder();
        for (Capture.Channel ch : run.capture.channels) {
            choices.add(ch.name + "  (" + ch.edges() + (ch.edges() == 1 ? " change" : " changes")
                    + (Double.isNaN(ch.threshold) ? "" : ", volts") + ")");
            if (!Double.isNaN(ch.threshold)) {
                volts.append(String.format(java.util.Locale.ROOT, "%s was recorded in volts: high above %.2f V, low below. ",
                        ch.name, ch.threshold));
            }
        }
        choices.add("not recorded: always high");
        choices.add("not recorded: always low");
        int n = run.capture.channels.size();
        for (int i = 0; i < def.lines.size(); i++) {
            final int line = i;
            ProtocolDef.LineDef ld = def.lines.get(i);
            JLabel name = new JLabel(ld.name);
            name.setFont(name.getFont().deriveFont(Font.BOLD));
            Color c = ScopePanel.lineColor(ld, i);
            name.setForeground(c);
            if (ld.carrierOf != null) {
                name.setToolTipText("Carrier line: usually not recorded (a receiver gives the " + ld.carrierOf + " line)");
            }
            g.gridx = 0;
            g.weightx = 0;
            g.fill = GridBagConstraints.NONE;
            rows.add(name, g);
            final JComboBox<String> box = new JComboBox<String>(choices.toArray(new String[0]));
            int ch = run.channelFor[i];
            box.setSelectedIndex(ch >= 0 ? ch : ch == CaptureRun.ALWAYS_HIGH ? n : n + 1);
            box.setToolTipText(volts.length() > 0 ? volts.toString().trim() : "The recorded channel for " + ld.name);
            box.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    int k = box.getSelectedIndex();
                    int nn = run.capture.channels.size();
                    run.channelFor[line] = k < nn ? k : k == nn ? CaptureRun.ALWAYS_HIGH : CaptureRun.ALWAYS_LOW;
                    changed();
                }
            });
            g.gridx = 1;
            g.weightx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            rows.add(box, g);
            final JCheckBox inv = new JCheckBox("upside down", run.invert[i]);
            inv.setToolTipText("Swap high and low on " + ld.name);
            inv.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    run.invert[line] = inv.isSelected();
                    changed();
                }
            });
            g.gridx = 2;
            g.weightx = 0;
            g.fill = GridBagConstraints.NONE;
            rows.add(inv, g);
            g.gridy++;
        }
        filling = false;
        rows.revalidate();
        rows.repaint();
    }

    private void changed() {
        if (!filling) {
            listener.mappingChanged();
        }
    }

    /** A warning under the channels (null = none). */
    public void setHint(String text) {
        hint.setText(text == null ? "" : Theme.wrapAt(330, Theme.esc(text)));
        hint.setIcon(text == null ? null : Theme.icon("warning", 16));
    }
}
