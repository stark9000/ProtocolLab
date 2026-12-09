/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import javax.swing.JComponent;
import javax.swing.Timer;

/**
 * Glass pane for lessons: dims the window around a spotlighted part, and plays
 * small celebrations (confetti, floating "+XP" text, a big centre message).
 *
 * It has no mouse listeners, so clicks go straight through to the app below:
 * the learner can press the spotlighted button.
 */
public final class Overlay extends JComponent {

    private static final long serialVersionUID = 1L;

    private static final Color[] CONFETTI = {
        new Color(0xFFD54F), new Color(0x4CC38A), new Color(0x4FC3F7),
        new Color(0xFF6B6B), new Color(0xBA68C8), new Color(0xFFB74D)
    };

    private Rectangle spot;
    private String spotLabel;
    private final List<Particle> particles = new ArrayList<Particle>();
    private final List<Floater> floaters = new ArrayList<Floater>();
    private String banner;
    private String bannerSub;
    private long bannerStart;
    private long start = System.currentTimeMillis();
    private final Random rnd = new Random();
    private final Timer timer;

    private static final class Particle {
        double x, y, vx, vy, rot, vr;
        Color c;
        int life;
    }

    private static final class Floater {
        String text;
        Color color;
        double x, y;
        int life;
    }

    public Overlay() {
        setOpaque(false);
        timer = new Timer(30, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                tick();
            }
        });
    }

    /** Points at a part of the window; null removes the spotlight. */
    public void spotlight(Rectangle r, String label) {
        spot = r == null ? null : new Rectangle(r.x - 5, r.y - 5, r.width + 10, r.height + 10);
        spotLabel = label;
        start = System.currentTimeMillis();
        update();
    }

    public void confetti(Point at, int count) {
        for (int i = 0; i < count; i++) {
            Particle p = new Particle();
            p.x = at.x;
            p.y = at.y;
            double a = -Math.PI / 2 + (rnd.nextDouble() - 0.5) * 2.2;
            double v = 4 + rnd.nextDouble() * 7;
            p.vx = Math.cos(a) * v;
            p.vy = Math.sin(a) * v;
            p.rot = rnd.nextDouble() * Math.PI;
            p.vr = (rnd.nextDouble() - 0.5) * 0.5;
            p.c = CONFETTI[rnd.nextInt(CONFETTI.length)];
            p.life = 45 + rnd.nextInt(30);
            particles.add(p);
        }
        update();
    }

    public void floatText(String text, Point at, Color color) {
        Floater f = new Floater();
        f.text = text;
        f.color = color;
        f.x = at.x;
        f.y = at.y;
        f.life = 50;
        floaters.add(f);
        update();
    }

    /** A big centred message for a moment, e.g. "Lesson complete!". */
    public void banner(String text, String sub) {
        banner = text;
        bannerSub = sub;
        bannerStart = System.currentTimeMillis();
        update();
    }

    private void update() {
        boolean busy = spot != null || !particles.isEmpty() || !floaters.isEmpty() || banner != null;
        setVisible(busy);
        if (busy && !timer.isRunning()) {
            timer.start();
        } else if (!busy) {
            timer.stop();
        }
        repaint();
    }

    private void tick() {
        for (Iterator<Particle> it = particles.iterator(); it.hasNext();) {
            Particle p = it.next();
            p.x += p.vx;
            p.y += p.vy;
            p.vy += 0.35;
            p.vx *= 0.98;
            p.rot += p.vr;
            if (--p.life <= 0) {
                it.remove();
            }
        }
        for (Iterator<Floater> it = floaters.iterator(); it.hasNext();) {
            Floater f = it.next();
            f.y -= 1.2;
            if (--f.life <= 0) {
                it.remove();
            }
        }
        if (banner != null && System.currentTimeMillis() - bannerStart > 1800) {
            banner = null;
        }
        update();
    }

    @Override
    public boolean contains(int x, int y) {
        return false; // never take mouse events: clicks go through to the app
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (spot != null) {
            Area dim = new Area(new Rectangle(0, 0, getWidth(), getHeight()));
            RoundRectangle2D hole = new RoundRectangle2D.Double(spot.x, spot.y, spot.width, spot.height, 14, 14);
            dim.subtract(new Area(hole));
            g.setColor(new Color(0, 0, 0, 120));
            g.fill(dim);
            double t = (System.currentTimeMillis() - start) / 1000.0;
            float pulse = (float) (0.5 + 0.5 * Math.sin(t * 4));
            g.setColor(new Color(255, 213, 79, (int) (120 + 135 * pulse)));
            g.setStroke(new BasicStroke(2.5f + pulse * 1.5f));
            g.draw(hole);
            if (spotLabel != null && !spotLabel.isEmpty()) {
                g.setFont(getFont().deriveFont(Font.BOLD, 13f));
                FontMetrics fm = g.getFontMetrics();
                int w = fm.stringWidth(spotLabel) + 18;
                int x = Math.max(6, Math.min(getWidth() - w - 6, spot.x + spot.width / 2 - w / 2));
                int below = spot.y + spot.height + 10;
                int y = below + 26 < getHeight() ? below : spot.y - 36;
                int bob = (int) (3 * Math.sin(t * 5));
                g.setColor(new Color(0xFFD54F));
                g.fillRoundRect(x, y + bob, w, 26, 13, 13);
                g.setColor(new Color(0x1B1E23));
                g.drawString(spotLabel, x + 9, y + bob + 18);
            }
        }
        for (Particle p : particles) {
            Graphics2D pg = (Graphics2D) g.create();
            pg.translate(p.x, p.y);
            pg.rotate(p.rot);
            pg.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, p.life / 20f)));
            pg.setColor(p.c);
            pg.fillRect(-4, -2, 8, 4);
            pg.dispose();
        }
        g.setFont(getFont().deriveFont(Font.BOLD, 16f));
        for (Floater f : floaters) {
            Graphics2D fg = (Graphics2D) g.create();
            fg.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, f.life / 20f)));
            fg.setColor(Color.BLACK);
            fg.drawString(f.text, (int) f.x + 1, (int) f.y + 1);
            fg.setColor(f.color);
            fg.drawString(f.text, (int) f.x, (int) f.y);
            fg.dispose();
        }
        if (banner != null) {
            long age = System.currentTimeMillis() - bannerStart;
            float a = age < 200 ? age / 200f : age > 1400 ? Math.max(0, (1800 - age) / 400f) : 1f;
            float scale = age < 200 ? 0.7f + 0.3f * (age / 200f) : 1f;
            Graphics2D bg = (Graphics2D) g.create();
            bg.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            bg.setFont(getFont().deriveFont(Font.BOLD, 34f * scale));
            FontMetrics fm = bg.getFontMetrics();
            int w = Math.max(fm.stringWidth(banner), 200) + 60;
            int h = bannerSub != null ? 100 : 70;
            int x = (getWidth() - w) / 2;
            int y = getHeight() / 2 - h / 2 - 40;
            bg.setColor(new Color(20, 23, 28, 235));
            bg.fillRoundRect(x, y, w, h, 20, 20);
            bg.setColor(new Color(0xFFD54F));
            bg.setStroke(new BasicStroke(2f));
            bg.drawRoundRect(x, y, w, h, 20, 20);
            bg.drawString(banner, (getWidth() - fm.stringWidth(banner)) / 2, y + 48);
            if (bannerSub != null) {
                bg.setFont(getFont().deriveFont(Font.PLAIN, 15f));
                FontMetrics f2 = bg.getFontMetrics();
                bg.setColor(new Color(0xD7DCE2));
                bg.drawString(bannerSub, (getWidth() - f2.stringWidth(bannerSub)) / 2, y + 80);
            }
            bg.dispose();
        }
        g.dispose();
    }
}
