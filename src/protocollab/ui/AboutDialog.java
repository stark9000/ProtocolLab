/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URI;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import protocollab.ProtocolLab;

/**
 * About Protocol Lab: name, version, the sponsor (with a link), copyright and licence. The NOTICE
 * file asks anyone who shares a copy or a changed version to keep the sponsor line here.
 */
public final class AboutDialog extends JDialog {

    private static final long serialVersionUID = 1L;

    public AboutDialog(Window owner) {
        super(owner, "About " + ProtocolLab.APP_NAME, ModalityType.APPLICATION_MODAL);
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(22, 30, 16, 30));

        JLabel icon = new JLabel(Theme.icon("app", 64));
        p.add(center(icon));
        p.add(Box.createVerticalStrut(10));
        JLabel name = new JLabel(ProtocolLab.APP_NAME);
        name.setFont(name.getFont().deriveFont(Font.BOLD, 22f));
        p.add(center(name));
        JLabel ver = new JLabel("Version " + ProtocolLab.VERSION);
        ver.setForeground(Theme.TEXT_DIM);
        p.add(center(ver));
        p.add(Box.createVerticalStrut(6));
        JLabel desc = new JLabel(ProtocolLab.DESCRIPTION);
        p.add(center(desc));

        p.add(Box.createVerticalStrut(18));
        JLabel sponsor = new JLabel(ProtocolLab.SPONSOR);
        sponsor.setFont(sponsor.getFont().deriveFont(Font.BOLD, 17f));
        sponsor.setForeground(Theme.ACCENT);
        p.add(center(sponsor));
        p.add(center(link(ProtocolLab.SPONSOR_URL.replaceFirst("^https?://", ""), ProtocolLab.SPONSOR_URL)));

        p.add(Box.createVerticalStrut(18));
        p.add(center(new JLabel(ProtocolLab.COPYRIGHT)));
        p.add(center(new JLabel(ProtocolLab.LICENSE)));
        JLabel keep = new JLabel("See the LICENSE and NOTICE files; copies must keep the sponsor line.");
        keep.setForeground(Theme.TEXT_DIM);
        p.add(center(keep));
        p.add(Box.createVerticalStrut(8));
        JLabel tm = new JLabel("\"digimetz\" is a trade name of its owner; the licence gives no right to use it.");
        tm.setForeground(Theme.TEXT_DIM);
        tm.setFont(tm.getFont().deriveFont(11f));
        p.add(center(tm));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
        JButton ok = new JButton("Close");
        ok.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });
        buttons.add(ok);
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        JPanel root = new JPanel(new BorderLayout());
        root.add(p, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    private static JPanel center(JComponent c) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 1));
        row.setOpaque(false);
        row.add(c);
        return row;
    }

    /** A label that opens a web page (errors are ignored: no browser, no network). */
    static JLabel link(String text, final String url) {
        final JLabel l = new JLabel("<html><u>" + Theme.esc(text) + "</u></html>");
        l.setForeground(new java.awt.Color(0x4FC3F7));
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(url);
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                browse(url);
            }
        });
        return l;
    }

    static void browse(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            }
        } catch (Exception ignored) {
            // no browser here: nothing to do
        }
    }

    public static void show(Window owner) {
        new AboutDialog(owner).setVisible(true);
    }
}
