/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.border.EmptyBorder;

/** Flat toolbar button: transparent until hovered, rounded highlight, optional accent fill. */
public final class ToolButton extends JButton {

    private static final long serialVersionUID = 1L;

    private final boolean accent;

    public ToolButton(String text, Icon icon, String tip, boolean accent) {
        super(text, icon);
        this.accent = accent;
        setToolTipText(tip);
        setFocusable(false);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setOpaque(false);
        setForeground(accent ? Theme.BG : Theme.TEXT);
        setIconTextGap(6);
        boolean iconOnly = text == null || text.isEmpty();
        setBorder(new EmptyBorder(iconOnly ? new Insets(5, 6, 5, 6) : new Insets(5, 9, 5, 11)));
        if (accent) {
            setFont(getFont().deriveFont(java.awt.Font.BOLD));
        }
    }

    @Override
    public void setEnabled(boolean b) {
        super.setEnabled(b);
        if (accent) {
            setForeground(b ? Theme.BG : Theme.TEXT_DIM);
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color fill = null;
        if (accent && !isEnabled()) {
            fill = Theme.HOVER;
        } else if (accent) {
            fill = getModel().isPressed() ? Theme.ACCENT.darker()
                    : getModel().isRollover() ? Theme.ACCENT.brighter() : Theme.ACCENT;
        } else if (getModel().isPressed()) {
            fill = Theme.PRESSED;
        } else if (getModel().isRollover() && isEnabled()) {
            fill = Theme.HOVER;
        }
        if (fill != null) {
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
        }
        g2.dispose();
        super.paintComponent(g);
    }
}
