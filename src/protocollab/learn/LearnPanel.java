/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Timer;
import protocollab.ui.Theme;
import protocollab.ui.ToolButton;

/**
 * The Learn tab: your level and XP, badges, and the lesson map. Each lesson unlocks
 * the next one. Starting a lesson opens the lesson player docked above the tabs, so the
 * Send, Scope and other tabs stay usable during the lesson.
 */
public final class LearnPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final List<Lesson> lessons;
    private final Progress progress;
    private final LessonPlayer player;
    private final LessonHost host;
    private final JLabel levelLabel = new JLabel();
    private final XpBar xpBar = new XpBar();
    private final JLabel badgeLabel = new JLabel();
    private final MapView map = new MapView();

    public LearnPanel(LessonHost host, Overlay overlay, Progress progress, List<Lesson> lessons) {
        super(new BorderLayout());
        this.host = host;
        this.progress = progress;
        this.lessons = lessons;
        Sound.setEnabled(progress.sounds());
        this.player = new LessonPlayer(host, overlay, progress, new LessonPlayer.Listener() {
            @Override
            public void closed() {
                LearnPanel.this.host.showPlayer(false);
                refresh();
            }

            @Override
            public void finished(Lesson lesson, int stars) {
                checkAllDone();
                refresh();
            }

            @Override
            public void nextLesson(Lesson after) {
                int i = LearnPanel.this.lessons.indexOf(after);
                if (i >= 0 && i + 1 < LearnPanel.this.lessons.size()) {
                    start(LearnPanel.this.lessons.get(i + 1));
                } else {
                    player.close();
                }
            }
        });

        JPanel head = new JPanel(new BorderLayout(0, 4));
        head.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));
        levelLabel.setFont(levelLabel.getFont().deriveFont(Font.BOLD, 16f));
        levelLabel.setForeground(Color.WHITE);
        levelLabel.setIcon(Theme.icon("learn", 32));
        levelLabel.setIconTextGap(10);
        head.add(levelLabel, BorderLayout.NORTH);
        head.add(xpBar, BorderLayout.CENTER);
        JPanel row = new JPanel(new BorderLayout());
        badgeLabel.setForeground(Theme.TEXT_DIM);
        badgeLabel.setIcon(Theme.icon("badge", 20));
        row.add(badgeLabel, BorderLayout.WEST);
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        final JCheckBox snd = new JCheckBox("Sounds", progress.sounds());
        snd.setFocusable(false);
        snd.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                LearnPanel.this.progress.setSounds(snd.isSelected());
                Sound.setEnabled(snd.isSelected());
            }
        });
        opts.add(snd);
        JButton reset = new ToolButton("", Theme.icon("reload", 16), "Reset all progress", false);
        reset.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (JOptionPane.showConfirmDialog(LearnPanel.this, "Reset all stars, XP and badges?",
                        "Reset progress", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                    LearnPanel.this.progress.reset();
                    refresh();
                }
            }
        });
        opts.add(reset);
        row.add(opts, BorderLayout.EAST);
        head.add(row, BorderLayout.SOUTH);
        add(head, BorderLayout.NORTH);

        JScrollPane sp = new JScrollPane(map, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER));
        sp.getVerticalScrollBar().setUnitIncrement(24);
        add(sp, BorderLayout.CENTER);
        refresh();
    }

    public LessonPlayer player() {
        return player;
    }

    public List<Lesson> lessons() {
        return lessons;
    }

    public void start(Lesson l) {
        host.showPlayer(true);
        player.start(l);
    }

    boolean unlocked(int i) {
        return i == 0 || progress.completed(lessons.get(i - 1).id);
    }

    private void checkAllDone() {
        for (Lesson l : lessons) {
            if (!progress.completed(l.id)) {
                return;
            }
        }
        progress.addBadge("bus-hero");
    }

    public void refresh() {
        levelLabel.setText("Level " + progress.level() + "   ·   " + progress.xp() + " XP");
        xpBar.repaint();
        int stars = 0;
        for (Lesson l : lessons) {
            stars += progress.stars(l.id);
        }
        badgeLabel.setText(progress.badges().size() + " badge" + (progress.badges().size() == 1 ? "" : "s")
                + "   ·   " + stars + " / " + lessons.size() * 3 + " stars");
        StringBuilder tip = new StringBuilder("<html>");
        for (Lesson l : lessons) {
            if (l.badge != null && progress.badges().contains(l.badge.id)) {
                tip.append("<b>").append(Theme.esc(l.badge.name)).append("</b>: ").append(Theme.esc(l.badge.text)).append("<br>");
            }
        }
        if (progress.badges().contains("bus-hero")) {
            tip.append("<b>Bus Hero</b>: finished every lesson<br>");
        }
        badgeLabel.setToolTipText(tip.length() > 6 ? tip.append("</html>").toString() : "Finish lessons to earn badges");
        map.revalidate();
        map.repaint();
    }

    /** XP progress inside the current level. */
    final class XpBar extends JComponent {
        private static final long serialVersionUID = 1L;

        XpBar() {
            setPreferredSize(new Dimension(300, 28));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            g.setColor(Theme.HOVER);
            g.fillRoundRect(0, 14, w, 10, 10, 10);
            int fill = (int) (w * progress.xpInLevel() / (double) Progress.XP_PER_LEVEL);
            g.setColor(Theme.ACCENT);
            g.fillRoundRect(0, 14, Math.max(10, fill), 10, 10, 10);
            g.setFont(getFont().deriveFont(10f));
            String s = progress.xpInLevel() + " / " + Progress.XP_PER_LEVEL + " to level " + (progress.level() + 1);
            g.setColor(Theme.TEXT_DIM);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(s, w - fm.stringWidth(s), 10);
            g.dispose();
        }
    }

    /** The lesson path: one node per lesson, zig-zagging down, with stars and locks. */
    final class MapView extends JComponent {
        private static final long serialVersionUID = 1L;
        static final int ROW = 96;
        static final int R = 27;
        private int hover = -1;
        private final Timer pulse;

        MapView() {
            setOpaque(true);
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    int h = nodeAt(e.getX(), e.getY());
                    if (h != hover) {
                        hover = h;
                        setCursor(java.awt.Cursor.getPredefinedCursor(h >= 0 && unlocked(h)
                                ? java.awt.Cursor.HAND_CURSOR : java.awt.Cursor.DEFAULT_CURSOR));
                        repaint();
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = -1;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    int i = nodeAt(e.getX(), e.getY());
                    if (i >= 0 && unlocked(i)) {
                        start(lessons.get(i));
                    }
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            pulse = new Timer(60, new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (isShowing()) {
                        repaint();
                    }
                }
            });
            pulse.start();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(360, 30 + lessons.size() * ROW);
        }

        int nodeX(int i) {
            return i % 2 == 0 ? 52 : 92;
        }

        int nodeY(int i) {
            return 46 + i * ROW;
        }

        int nodeAt(int x, int y) {
            for (int i = 0; i < lessons.size(); i++) {
                int dx = x - nodeX(i);
                int dy = y - nodeY(i);
                if (dx * dx + dy * dy <= (R + 4) * (R + 4) || (y > nodeY(i) - R && y < nodeY(i) + R + 22
                        && x > nodeX(i) + R && x < getWidth() - 10)) {
                    return i;
                }
            }
            return -1;
        }

        /** The lesson to do next: the first unlocked one without stars. */
        int nextUp() {
            for (int i = 0; i < lessons.size(); i++) {
                if (unlocked(i) && !progress.completed(lessons.get(i).id)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Theme.BG);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{1f, 10f}, 0f));
            for (int i = 0; i + 1 < lessons.size(); i++) {
                g.setColor(progress.completed(lessons.get(i).id) ? Theme.ACCENT : Theme.HOVER);
                g.drawLine(nodeX(i), nodeY(i) + R + 20, nodeX(i + 1), nodeY(i + 1) - R - 6);
            }
            int next = nextUp();
            double t = System.currentTimeMillis() / 1000.0;
            Font titleF = getFont().deriveFont(Font.BOLD, 13.5f);
            Font subF = getFont().deriveFont(11.5f);
            Font numF = getFont().deriveFont(Font.BOLD, 18f);
            for (int i = 0; i < lessons.size(); i++) {
                Lesson l = lessons.get(i);
                int x = nodeX(i);
                int y = nodeY(i);
                boolean open = unlocked(i);
                int stars = progress.stars(l.id);
                if (i == next) {
                    float a = (float) (0.5 + 0.5 * Math.sin(t * 3));
                    g.setStroke(new BasicStroke(3f));
                    g.setColor(new Color(255, 213, 79, (int) (60 + 120 * a)));
                    int rr = R + 5 + (int) (3 * a);
                    g.drawOval(x - rr, y - rr, 2 * rr, 2 * rr);
                }
                Color fill = !open ? new Color(0x2A2F37) : stars > 0 ? new Color(0x2E6B4F) : new Color(0x3A3320);
                g.setColor(fill);
                g.fillOval(x - R, y - R, 2 * R, 2 * R);
                g.setStroke(new BasicStroke(i == hover && open ? 3f : 2f));
                g.setColor(!open ? Theme.BORDER : stars > 0 ? Theme.OK : Theme.ACCENT);
                g.drawOval(x - R, y - R, 2 * R, 2 * R);
                if (!open) {
                    javax.swing.Icon lock = Theme.icon("lock", 24);
                    if (lock != null) {
                        lock.paintIcon(this, g, x - 12, y - 12);
                    }
                } else {
                    g.setFont(numF);
                    g.setColor(stars > 0 ? Color.WHITE : Theme.ACCENT);
                    String n = String.valueOf(i + 1);
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString(n, x - fm.stringWidth(n) / 2, y + 7);
                }
                for (int s = 0; s < 3; s++) {
                    java.awt.geom.GeneralPath st = LessonPlayer.StarRow.star(x - 16 + s * 16, y + R + 10, 6.5);
                    g.setColor(s < stars ? Theme.ACCENT : open ? Theme.HOVER : new Color(0x2A2F37));
                    g.fill(st);
                }
                int tx = x + R + 14;
                g.setFont(titleF);
                g.setColor(!open ? Theme.TEXT_DIM : i == hover ? Color.WHITE : Theme.TEXT);
                g.drawString(l.title, tx, y - 3);
                g.setFont(subF);
                g.setColor(Theme.TEXT_DIM);
                String sub = !open ? "Finish lesson " + i + " to unlock" : l.subtitle;
                g.drawString(clip(g, sub, getWidth() - tx - 10), tx, y + 14);
                if (open && l.timed && progress.bestTime(l.id) > 0) {
                    g.drawString("best " + LessonPlayer.secs(progress.bestTime(l.id)), tx, y + 29);
                } else if (i == next) {
                    g.setColor(Theme.ACCENT);
                    g.drawString("▶ start here", tx, y + 29);
                }
            }
            g.dispose();
        }

        private String clip(Graphics2D g, String s, int w) {
            FontMetrics fm = g.getFontMetrics();
            if (fm.stringWidth(s) <= w) {
                return s;
            }
            while (s.length() > 3 && fm.stringWidth(s + "...") > w) {
                s = s.substring(0, s.length() - 1);
            }
            return s + "...";
        }
    }
}
