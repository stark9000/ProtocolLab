/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import protocollab.engine.Item;

/**
 * A row of LEDs showing the colours a WS2812-style frame set (fields named R, G and B). It is
 * hidden for protocols without colour fields.
 */
public final class LedStrip extends JComponent {

    private static final long serialVersionUID = 1L;
    private final List<Color> leds = new ArrayList<Color>();

    public LedStrip() {
        setVisible(false);
        setToolTipText("The colours the LEDs show after the reset (latch) at the end of the last frame");
    }

    /** Takes the LED colours from the last decoded frame that has R, G and B fields. */
    public void setFrames(List<Item> frames) {
        leds.clear();
        if (frames != null) {
            for (int i = frames.size() - 1; i >= 0 && leds.isEmpty(); i--) {
                collect(frames.get(i), leds);
            }
        }
        setVisible(!leds.isEmpty());
        revalidate();
        repaint();
    }

    public int count() {
        return leds.size();
    }

    public Color led(int i) {
        return leds.get(i);
    }

    static void collect(Item frame, List<Color> out) {
        List<Item> flat = new ArrayList<Item>();
        flatten(frame, flat);
        Long r = null;
        Long g = null;
        Long b = null;
        for (Item c : flat) {
            if (c.kind != Item.Kind.FIELD) {
                continue;
            }
            if ("R".equals(c.name)) {
                r = c.values.get("R");
            } else if ("G".equals(c.name)) {
                g = c.values.get("G");
            } else if ("B".equals(c.name)) {
                b = c.values.get("B");
            }
            if (r != null && g != null && b != null) {
                out.add(new Color((int) (r & 255), (int) (g & 255), (int) (b & 255)));
                r = null;
                g = null;
                b = null;
            }
        }
    }

    private static void flatten(Item it, List<Item> out) {
        for (Item c : it.children) {
            if (c.kind == Item.Kind.FIELD) {
                out.add(c);
            } else {
                flatten(c, out);
            }
        }
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, leds.isEmpty() ? 0 : 40);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont().deriveFont(Font.BOLD, 11f));
        g.setColor(Theme.TEXT_DIM);
        g.drawString("LEDs", 0, 24);
        int x = 40;
        int d = 22;
        int step = Math.max(26, Math.min(40, (getWidth() - 50) / Math.max(1, leds.size())));
        for (int i = 0; i < leds.size(); i++) {
            Color c = leds.get(i);
            int cx = x + i * step + d / 2;
            int cy = 20;
            // glow, brighter for brighter colours
            float bright = (c.getRed() + c.getGreen() + c.getBlue()) / 765f;
            if (bright > 0.02f) {
                Color glow = new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) (40 + 120 * bright));
                g.setPaint(new RadialGradientPaint(cx, cy, d, new float[]{0f, 1f},
                        new Color[]{glow, new Color(c.getRed(), c.getGreen(), c.getBlue(), 0)}));
                g.fill(new Ellipse2D.Double(cx - d, cy - d, 2 * d, 2 * d));
            }
            g.setColor(bright > 0.02f ? c : new Color(0x30363D));
            g.fill(new Ellipse2D.Double(cx - d / 2.0, cy - d / 2.0, d, d));
            g.setColor(new Color(255, 255, 255, 60));
            g.draw(new Ellipse2D.Double(cx - d / 2.0, cy - d / 2.0, d, d));
            if (x + (i + 1) * step > getWidth() - 10 && i + 1 < leds.size()) {
                g.setColor(Theme.TEXT_DIM);
                g.drawString("+" + (leds.size() - i - 1), cx + d, 24);
                break;
            }
        }
        g.dispose();
    }
}
