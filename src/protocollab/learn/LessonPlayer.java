/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import javax.swing.text.View;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.geom.GeneralPath;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import protocollab.engine.Item;
import protocollab.model.DefLoader;
import protocollab.ui.Theme;
import protocollab.ui.ToolButton;

/**
 * Plays one lesson: shows each step, applies its setup, points at the right part of
 * the window, and waits for the task to be done. Tasks are checked from real app events
 * (what was decoded, which part was reached, which button was pressed).
 *
 * Scoring: 3 stars with no help, fewer for hints, "Show me" and wrong answers.
 */
public final class LessonPlayer extends JPanel implements LessonHost.Events {

    private static final long serialVersionUID = 1L;

    public interface Listener {
        void closed();

        /** Lesson finished; the player shows its own result card. */
        void finished(Lesson lesson, int stars);

        void nextLesson(Lesson after);
    }

    private final LessonHost host;
    private final Overlay overlay;
    private final Progress progress;
    private final Listener listener;

    private Lesson lesson;
    private int index;
    private boolean taskDone;
    private boolean armed;
    private boolean hintUsedHere;
    private int mistakes;
    private long startMs;
    private final Map<String, Long> vars = new LinkedHashMap<String, Long>();

    private final JLabel title = new JLabel();
    private final Dots dots = new Dots();
    private final JLabel stepTitle = new JLabel();
    private final JEditorPane body = new JEditorPane("text/html", "");
    private final JPanel taskBox = new JPanel();
    private final JLabel taskStatus = new JLabel();
    private final JLabel hintLabel = new JLabel();
    private final JButton hintBtn;
    private final JButton showBtn;
    private final JButton backBtn;
    private final JButton nextBtn;
    private final JLabel clock = new JLabel();
    private final Timer clockTimer;
    private ButtonGroup quizGroup;
    private final List<JRadioButton> quizButtons = new ArrayList<JRadioButton>();
    private JTextField answerField;
    private final JPanel stepPanel = new JPanel(new BorderLayout(0, 6));
    private final JPanel resultPanel = new JPanel();

    public LessonPlayer(LessonHost host, Overlay overlay, Progress progress, Listener listener) {
        super(new BorderLayout());
        this.host = host;
        this.overlay = overlay;
        this.progress = progress;
        this.listener = listener;
        host.addLessonEvents(this);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 2, 0, Theme.ACCENT),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        setBackground(Theme.RAISED);

        JPanel head = new JPanel(new BorderLayout(6, 0));
        head.setOpaque(false);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));
        title.setForeground(Theme.ACCENT);
        title.setIcon(Theme.icon("learn", 20));
        head.add(title, BorderLayout.CENTER);
        JPanel headRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        headRight.setOpaque(false);
        clock.setForeground(Theme.TEXT_DIM);
        headRight.add(clock);
        JButton close = new ToolButton("", Theme.icon("delete", 16), "Leave the lesson (progress in it is lost)", false);
        close.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                close();
            }
        });
        headRight.add(close);
        head.add(headRight, BorderLayout.EAST);
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.setOpaque(false);
        top.add(head, BorderLayout.NORTH);
        top.add(dots, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        stepPanel.setOpaque(false);
        stepTitle.setFont(stepTitle.getFont().deriveFont(Font.BOLD, 15f));
        stepTitle.setForeground(Color.WHITE);
        stepTitle.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        stepPanel.add(stepTitle, BorderLayout.NORTH);
        body.setEditable(false);
        body.setOpaque(false);
        body.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        body.setFont(body.getFont().deriveFont(13f));
        body.setForeground(Theme.TEXT);
        // as tall as the text, up to 130 px (then it scrolls), so short steps leave room below
        JScrollPane bodyScroll = new JScrollPane(body) {
            private static final long serialVersionUID = 1L;

            @Override
            public Dimension getPreferredSize() {
                int w = getWidth() > 0 ? getWidth() : 360;
                View v = body.getUI().getRootView(body);
                v.setSize(Math.max(100, w - 4), Integer.MAX_VALUE);
                int h = (int) Math.ceil(v.getPreferredSpan(View.Y_AXIS)) + 6;
                return new Dimension(360, Math.max(50, Math.min(130, h)));
            }
        };
        bodyScroll.setBorder(BorderFactory.createEmptyBorder());
        bodyScroll.setOpaque(false);
        bodyScroll.getViewport().setOpaque(false);
        JPanel mid = new JPanel(new BorderLayout(0, 6));
        mid.setOpaque(false);
        mid.add(bodyScroll, BorderLayout.CENTER);
        taskBox.setLayout(new BoxLayout(taskBox, BoxLayout.Y_AXIS));
        taskBox.setBackground(Theme.BG);
        taskBox.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        // the task box scrolls on its own if the card cannot grow enough (small screens, long answers)
        final JPanel midRef = mid;
        final JScrollPane taskScroll = new JScrollPane(taskBox, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            private static final long serialVersionUID = 1L;

            @Override
            public Dimension getPreferredSize() {
                Dimension d = taskBox.getPreferredSize();
                if (!taskBox.isVisible()) {
                    return new Dimension(d.width, 0);
                }
                if (measuring) {
                    return new Dimension(d.width, d.height + 2);
                }
                int room = midRef.getHeight() > 0 ? midRef.getHeight() - 56 : d.height;
                int h = Math.min(d.height + 2, Math.max(80, room));
                return new Dimension(d.width, h);
            }
        };
        taskScroll.setBorder(BorderFactory.createEmptyBorder());
        taskScroll.setOpaque(false);
        taskScroll.getViewport().setOpaque(false);
        taskScroll.getVerticalScrollBar().setUnitIncrement(16);
        taskScroll.getVerticalScrollBar().setUI(new protocollab.ui.DarkScrollBarUI());
        taskScroll.getVerticalScrollBar().setPreferredSize(new Dimension(8, 8));
        mid.add(taskScroll, BorderLayout.SOUTH);
        taskBox.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                rewrap();
            }
        });
        stepPanel.add(mid, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setOpaque(false);
        JPanel help = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        help.setOpaque(false);
        hintBtn = new ToolButton("Hint", Theme.icon("about", 16), "A clue (costs a little score)", false);
        showBtn = new ToolButton("Show me", Theme.icon("play", 16), "Do it for me and explain (costs more score)", false);
        help.add(hintBtn);
        help.add(showBtn);
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        nav.setOpaque(false);
        backBtn = new ToolButton("", Theme.icon("back", 16), "Previous step", false);
        nextBtn = new ToolButton("Next", Theme.icon("step", 16), "Next step", true);
        nav.add(backBtn);
        nav.add(nextBtn);
        buttons.add(help, BorderLayout.WEST);
        buttons.add(nav, BorderLayout.EAST);
        stepPanel.add(buttons, BorderLayout.SOUTH);
        add(stepPanel, BorderLayout.CENTER);

        resultPanel.setOpaque(false);
        resultPanel.setLayout(new BoxLayout(resultPanel, BoxLayout.Y_AXIS));

        hintBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                hint();
            }
        });
        showBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showMe();
            }
        });
        backBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (index > 0) {
                    showStep(index - 1, true);
                }
            }
        });
        nextBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                next();
            }
        });
        clockTimer = new Timer(500, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                updateClock();
            }
        });
    }

    /** The step shown (0-based). */
    public int stepIndex() {
        return index;
    }

    public boolean isActive() {
        return lesson != null;
    }

    // ------------------------------------------------------------ lesson flow

    public void start(Lesson les) {
        lesson = les;
        mistakes = 0;
        furthestDone = -1;
        vars.clear();
        Random rnd = new Random();
        for (Map.Entry<String, int[]> v : les.vars.entrySet()) {
            int lo = v.getValue()[0];
            int hi = v.getValue()[1];
            vars.put(v.getKey(), (long) (lo + rnd.nextInt(hi - lo + 1)));
        }
        title.setText(les.title);
        startMs = System.currentTimeMillis();
        clock.setText("");
        if (les.timed) {
            clockTimer.start();
        }
        remove(resultPanel);
        add(stepPanel, BorderLayout.CENTER);
        revalidate();
        repaint();
        showStep(0, false);
    }

    private void showStep(int i, boolean revisit) {
        index = i;
        final Lesson.Step st = lesson.steps.get(i);
        armed = false;
        taskDone = st.task == null || revisit && i <= furthestDone;
        hintUsedHere = false;
        dots.repaint();
        stepTitle.setText(st.title.isEmpty() ? " " : subst(st.title));
        body.setText(html(subst(st.text)));
        body.setCaretPosition(0);
        buildTask(st.task);
        backBtn.setEnabled(i > 0);
        updateButtons();
        overlay.spotlight(null, null);
        if (st.setup != null) {
            host.applySetup(st.setup, vars, new Runnable() {
                @Override
                public void run() {
                    armed = true;
                    pointAt(st);
                }
            });
        } else {
            armed = true;
            pointAt(st);
        }
    }

    private int furthestDone = -1;

    private void pointAt(final Lesson.Step st) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (lesson == null || lesson.steps.get(index) != st) {
                    return;
                }
                if (st.spotlight != null && !(taskDone && st.task != null)) {
                    overlay.spotlight(host.targetBounds(st.spotlight), spotLabel(st));
                } else {
                    overlay.spotlight(null, null);
                }
            }
        });
    }

    private static String spotLabel(Lesson.Step st) {
        if (st.task == null) {
            return "Look here";
        }
        switch (st.task.type) {
            case PRESS:
                return "Press here";
            case REACH:
                return "Step with this";
            default:
                return "Here";
        }
    }

    private void next() {
        Lesson.Step st = lesson.steps.get(index);
        if (!taskDone && st.task != null) {
            if (st.task.type == Lesson.TaskType.QUIZ || st.task.type == Lesson.TaskType.ANSWER) {
                checkAnswer();
            }
            return;
        }
        if (index + 1 < lesson.steps.size()) {
            showStep(index + 1, index + 1 <= furthestDone);
        } else {
            finish();
        }
    }

    private void finish() {
        overlay.spotlight(null, null);
        clockTimer.stop();
        long ms = System.currentTimeMillis() - startMs;
        int stars = mistakes == 0 ? 3 : mistakes <= 2 ? 2 : 1;
        int xp = progress.finish(lesson, stars, ms);
        boolean newBadge = lesson.badge != null && progress.addBadge(lesson.badge.id);
        Sound.fanfare();
        Point c = new Point(overlay.getWidth() / 2, overlay.getHeight() / 2 - 40);
        overlay.confetti(c, 120);
        overlay.banner("Lesson complete!", stars + (stars == 1 ? " star" : " stars") + (xp > 0 ? "  ·  +" + xp + " XP" : ""));
        showResult(stars, xp, newBadge, ms);
        listener.finished(lesson, stars);
    }

    private void showResult(int stars, int xp, boolean newBadge, long ms) {
        final Lesson done = lesson;
        resultPanel.removeAll();
        resultPanel.add(Box.createVerticalStrut(10));
        StarRow sr = new StarRow(stars);
        sr.setAlignmentX(Component.LEFT_ALIGNMENT);
        resultPanel.add(sr);
        resultPanel.add(Box.createVerticalStrut(8));
        resultPanel.add(line("<b>" + Theme.esc(done.title) + "</b> complete", Theme.TEXT));
        resultPanel.add(line(xp > 0 ? "+" + xp + " XP  (total " + progress.xp() + ", level " + progress.level() + ")"
                : "No new XP: you already had " + progress.stars(done.id) + " stars here. Replay for a better score!",
                xp > 0 ? Theme.ACCENT : Theme.TEXT_DIM));
        if (mistakes > 0) {
            resultPanel.add(line("Help used: " + mistakes + " point(s). Do it with no hints for 3 stars.", Theme.TEXT_DIM));
        }
        if (done.timed) {
            long best = progress.bestTime(done.id);
            resultPanel.add(line("Time: " + secs(ms) + (best == ms ? "  - new best!" : "  (best " + secs(best) + ")"),
                    best == ms ? Theme.OK : Theme.TEXT));
        }
        if (newBadge) {
            JLabel b = line("<b>New badge: " + Theme.esc(done.badge.name) + "</b><br>" + Theme.esc(done.badge.text), Theme.OK);
            b.setIcon(Theme.icon("badge", 32));
            resultPanel.add(Box.createVerticalStrut(6));
            resultPanel.add(b);
        }
        resultPanel.add(Box.createVerticalStrut(12));
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        btns.setOpaque(false);
        btns.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton nextL = new ToolButton("Next lesson", Theme.icon("step", 16), "Go on to the next lesson", true);
        nextL.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                listener.nextLesson(done);
            }
        });
        JButton again = new ToolButton("Replay", Theme.icon("reload", 16), "Play this lesson again", false);
        again.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                start(done);
            }
        });
        JButton map = new ToolButton("Map", Theme.icon("learn", 16), "Back to the lesson map", false);
        map.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                close();
            }
        });
        btns.add(nextL);
        btns.add(again);
        btns.add(map);
        resultPanel.add(btns);
        remove(stepPanel);
        add(resultPanel, BorderLayout.CENTER);
        revalidate();
        repaint();
        javax.swing.SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                fitCard();
            }
        });
    }

    private static JLabel line(String html, Color c) {
        JLabel l = new JLabel(Theme.wrapAt(330, html));
        l.setForeground(c);
        l.setFont(l.getFont().deriveFont(13f));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        return l;
    }

    public void close() {
        overlay.spotlight(null, null);
        clockTimer.stop();
        lesson = null;
        host.lessonClosed();
        listener.closed();
    }

    // ------------------------------------------------------------ tasks

    private void buildTask(Lesson.Task t) {
        taskBox.removeAll();
        quizButtons.clear();
        wrapButtons.clear();
        wrapLabels.clear();
        wrapLess.clear();
        wrappedAt = -1;
        answerField = null;
        hintLabel.setText("");
        taskBox.setVisible(t != null);
        if (t == null) {
            taskChanged();
            return;
        }
        taskStatus.setFont(taskStatus.getFont().deriveFont(Font.BOLD, 13f));
        taskStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        taskBox.add(taskStatus);
        if (t.type == Lesson.TaskType.QUIZ || t.type == Lesson.TaskType.ANSWER) {
            JLabel q = new JLabel();
            wrapped(q, Theme.esc(subst(t.question)), 8);
            q.setForeground(Theme.TEXT);
            q.setAlignmentX(Component.LEFT_ALIGNMENT);
            q.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
            taskBox.add(q);
        }
        if (t.type == Lesson.TaskType.QUIZ) {
            quizGroup = new ButtonGroup();
            for (String o : t.options) {
                JRadioButton rb = new JRadioButton();
                wrapped(rb, Theme.esc(subst(o)), 34);
                rb.setOpaque(false);
                rb.setFocusable(false);
                rb.setAlignmentX(Component.LEFT_ALIGNMENT);
                quizGroup.add(rb);
                quizButtons.add(rb);
                taskBox.add(rb);
            }
        } else if (t.type == Lesson.TaskType.ANSWER) {
            answerField = new JTextField(12);
            answerField.setMaximumSize(new Dimension(200, 28));
            answerField.setAlignmentX(Component.LEFT_ALIGNMENT);
            answerField.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    checkAnswer();
                }
            });
            taskBox.add(answerField);
        }
        hintLabel.setForeground(Theme.WARN);
        hintLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        taskBox.add(hintLabel);
        setStatus();
        taskChanged();
        taskBox.repaint();
        javax.swing.SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                rewrap();
            }
        });
    }

    private void setStatus() {
        Lesson.Step st = lesson.steps.get(index);
        if (st.task == null) {
            return;
        }
        if (taskDone) {
            taskStatus.setIcon(Theme.icon("check", 20));
            taskStatus.setForeground(Theme.OK);
            String expl = st.task.explain.isEmpty() ? "" : "<br><span style='font-weight:normal; color:#D7DCE2'>" + Theme.esc(subst(st.task.explain)) + "</span>";
            wrapped(taskStatus, Theme.esc(st.task.doneText) + expl, 8 + (taskStatus.getIcon() == null ? 0 : taskStatus.getIcon().getIconWidth() + taskStatus.getIconTextGap()));
        } else {
            taskStatus.setIcon(Theme.icon("target", 20));
            taskStatus.setForeground(Theme.ACCENT);
            String what;
            switch (st.task.type) {
                case PRESS:
                    what = "Your turn: press the highlighted button";
                    break;
                case REACH:
                    what = "Your turn: step to the part described above";
                    break;
                case DECODED:
                    what = "Your turn: make it happen, then press Run";
                    break;
                case QUIZ:
                    what = "Quick question";
                    break;
                default:
                    what = "Your answer";
            }
            wrapLabels.remove(taskStatus);
            taskStatus.setText(what);
        }
    }

    // ------------------------------------------------------------ text that wraps to the panel

    /** Wrapped text kept per component, so it can wrap again when the panel changes width. */
    private final java.util.Map<javax.swing.AbstractButton, String> wrapButtons = new java.util.IdentityHashMap<javax.swing.AbstractButton, String>();
    private final java.util.Map<JLabel, String> wrapLabels = new java.util.IdentityHashMap<JLabel, String>();
    private final java.util.Map<java.awt.Component, Integer> wrapLess = new java.util.IdentityHashMap<java.awt.Component, Integer>();
    private int wrappedAt = -1;

    /** Sets HTML text that wraps to the width of the task box; less = pixels taken by an icon or indent. */
    private void wrapped(java.awt.Component c, String html, int less) {
        wrapLess.put(c, less);
        if (c instanceof JLabel) {
            wrapLabels.put((JLabel) c, html);
            ((JLabel) c).setText(wrapHtml(html, less));
        } else {
            wrapButtons.put((javax.swing.AbstractButton) c, html);
            ((javax.swing.AbstractButton) c).setText(wrapHtml(html, less));
        }
    }

    private String wrapHtml(String html, int less) {
        int w = taskBox.getWidth() > 0 ? taskBox.getWidth() : getWidth() > 0 ? getWidth() - 30 : 330;
        Insets in = taskBox.getInsets();
        w = Math.max(160, w - in.left - in.right - less - 6);
        return Theme.wrapAt(w, html);
    }

    private void rewrap() {
        int w = taskBox.getWidth();
        if (w == wrappedAt || w <= 0) {
            return;
        }
        wrappedAt = w;
        for (java.util.Map.Entry<JLabel, String> e : wrapLabels.entrySet()) {
            e.getKey().setText(wrapHtml(e.getValue(), wrapLess.get(e.getKey())));
        }
        for (java.util.Map.Entry<javax.swing.AbstractButton, String> e : wrapButtons.entrySet()) {
            e.getKey().setText(wrapHtml(e.getValue(), wrapLess.get(e.getKey())));
        }
        taskChanged();
    }

    /** The task box changed size: lay it out again, and give the lesson card more room if it needs it. */
    /** True while fitCard asks how tall the card wants to be (the task box then reports its full height). */
    private boolean measuring;

    private void taskChanged() {
        taskBox.revalidate();
        javax.swing.SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                fitCard();
            }
        });
    }

    /** If the card sits in a split pane above the tabs, moves the divider so the card just fits (at most 70 %). */
    public void fitCard() {
        if (!(getParent() instanceof javax.swing.JSplitPane)) {
            return;
        }
        javax.swing.JSplitPane sp = (javax.swing.JSplitPane) getParent();
        if (sp.getTopComponent() != this || sp.getHeight() <= 0) {
            return;
        }
        measuring = true;
        int need;
        try {
            need = getPreferredSize().height + 4;
        } finally {
            measuring = false;
        }
        int most = (int) (sp.getHeight() * 0.7);
        int fit = Math.max(200, Math.min(need, most));
        if (Math.abs(sp.getDividerLocation() - fit) > 3) {
            sp.setDividerLocation(fit);
        }
    }

    private void updateButtons() {
        Lesson.Step st = lesson.steps.get(index);
        boolean waiting = st.task != null && !taskDone;
        boolean asks = st.task != null && (st.task.type == Lesson.TaskType.QUIZ || st.task.type == Lesson.TaskType.ANSWER);
        nextBtn.setEnabled(!waiting || asks);
        nextBtn.setText(waiting && asks ? "Check" : index + 1 == lesson.steps.size() ? "Finish" : "Next");
        hintBtn.setEnabled(waiting && !st.task.hint.isEmpty());
        showBtn.setEnabled(waiting);
    }

    private void taskCompleted() {
        if (taskDone) {
            return;
        }
        taskDone = true;
        furthestDone = Math.max(furthestDone, index);
        // an old "Not quite" or hint no longer applies
        wrapLabels.remove(hintLabel);
        hintLabel.setText("");
        overlay.spotlight(null, null);
        setStatus();
        updateButtons();
        Sound.ding();
        Point p = SwingUtilities.convertPoint(taskBox, taskBox.getWidth() / 2, 10, overlay);
        overlay.confetti(p, 35);
        overlay.floatText(lesson.steps.get(index).task.doneText, new Point(p.x - 30, p.y - 6), Theme.OK);
    }

    private void hint() {
        Lesson.Task t = lesson.steps.get(index).task;
        if (t == null || t.hint.isEmpty()) {
            return;
        }
        if (!hintUsedHere) {
            mistakes++;
            hintUsedHere = true;
        }
        wrapped(hintLabel, "Hint: " + Theme.esc(subst(t.hint)), 8);
        taskChanged();
    }

    private void showMe() {
        Lesson.Task t = lesson.steps.get(index).task;
        if (t == null || taskDone) {
            return;
        }
        mistakes += 2;
        switch (t.type) {
            case PRESS:
                host.pressButton(t.button);
                break;
            case REACH:
                host.goToPart(t.field, t.frame, t.nack);
                break;
            case DECODED:
                if (t.showPullup != null || t.showCapacitance != null) {
                    host.setPullup(t.showPullup, t.showCapacitance);
                }
                if (t.showSend != null) {
                    host.sendAndRun(subst(t.showSend));
                }
                if (t.showHand != null || t.showSampleNs != null || t.showClearFaults || !t.showFaults.isEmpty()) {
                    host.showHandsOn(t.showHand == null ? null : subst(t.showHand), t.showSampleNs, t.showClearFaults,
                            t.showFaults);
                }
                break;
            case QUIZ:
                quizButtons.get(t.answer - 1).setSelected(true);
                taskCompleted();
                break;
            default:
                if (answerField != null) {
                    answerField.setText(subst(t.expect));
                }
                taskCompleted();
        }
    }

    private void checkAnswer() {
        Lesson.Task t = lesson.steps.get(index).task;
        boolean right;
        if (t.type == Lesson.TaskType.QUIZ) {
            int sel = -1;
            for (int i = 0; i < quizButtons.size(); i++) {
                if (quizButtons.get(i).isSelected()) {
                    sel = i;
                }
            }
            if (sel < 0) {
                wrapLabels.remove(hintLabel);
                hintLabel.setText("Pick an answer first.");
                return;
            }
            right = sel == t.answer - 1;
        } else {
            right = sameValue(answerField.getText(), subst(t.expect));
        }
        if (right) {
            taskCompleted();
        } else {
            mistakes++;
            Sound.buzz();
            shake(taskBox);
            wrapped(hintLabel, "Not quite - try again." + (t.hint.isEmpty() ? "" : " " + Theme.esc(subst(t.hint))), 8);
            taskChanged();
        }
    }

    /** Compares answers in any number format: 65, 0x41, 0b01000001, 'A' or just A. */
    static boolean sameValue(String given, String expected) {
        Long a = parseLoose(given);
        Long b = parseLoose(expected);
        return a != null && a.equals(b);
    }

    static Long parseLoose(String s) {
        if (s == null) {
            return null;
        }
        s = s.trim();
        if (s.length() == 1 && !Character.isDigit(s.charAt(0))) {
            return (long) s.charAt(0);
        }
        return DefLoader.parseValue(s);
    }

    private void shake(final JComponent c) {
        // only the x is kept: the box may grow (a hint appears) and move up while it shakes
        final int baseX = c.getX();
        final int[] n = {0};
        final Timer t = new Timer(25, null);
        t.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                n[0]++;
                c.setLocation(baseX + (int) (Math.sin(n[0] * 1.6) * 6 * (1 - n[0] / 12.0)), c.getY());
                if (n[0] >= 12) {
                    t.stop();
                    c.revalidate();
                    if (c.getParent() != null) {
                        c.getParent().doLayout();
                    }
                }
            }
        });
        t.start();
    }

    // ------------------------------------------------------------ app events

    @Override
    public void decoded(List<Item> frames) {
        Lesson.Task t = current();
        if (t != null && t.type == Lesson.TaskType.DECODED && checksHold(t.checks, frames, vars)) {
            taskCompleted();
        }
    }

    @Override
    public void stepped(Item step, Item part) {
        Lesson.Task t = current();
        if (t == null || t.type != Lesson.TaskType.REACH || part == null) {
            return;
        }
        boolean frameOk = t.frame == 0 || part.frame == t.frame - 1;
        boolean nameOk = t.field == null || t.field.equalsIgnoreCase(part.name);
        boolean nackOk = !t.nack || (part.label != null && part.label.contains("NACK"));
        if (frameOk && nameOk && nackOk) {
            taskCompleted();
        }
    }

    @Override
    public void pressed(String button) {
        Lesson.Task t = current();
        if (t != null && t.type == Lesson.TaskType.PRESS && t.button.equals(button)) {
            taskCompleted();
        }
    }

    private Lesson.Task current() {
        if (lesson == null || !armed || taskDone || index >= lesson.steps.size()) {
            return null;
        }
        return lesson.steps.get(index).task;
    }

    /** True if every check holds for the decoded frames. */
    public static boolean checksHold(List<Lesson.Check> checks, List<Item> frames, Map<String, Long> vars) {
        for (Lesson.Check c : checks) {
            if (c.frames != null && frames.size() != c.frames) {
                return false;
            }
            boolean anyErr = false;
            boolean anyNack = false;
            for (Item f : frames) {
                anyErr |= f.hasError();
                for (Item p : f.children) {
                    anyNack |= p.kind == Item.Kind.FIELD && p.label != null && p.label.contains("NACK");
                }
            }
            if (c.noErrors && anyErr) {
                return false;
            }
            if (c.anyError && !anyErr) {
                return false;
            }
            if (c.nack && !anyNack) {
                return false;
            }
            int errorFrames = 0;
            long state = 0;
            boolean reached = false;
            int wantState = c.state == null ? -1 : java.util.Arrays.asList(protocollab.engine.CanErrors.STATE_KEYS).indexOf(c.state);
            for (Item f : frames) {
                if ("Error frame".equals(f.name)) {
                    errorFrames++;
                }
                Long st = c.node == null ? null : f.values.get("STATE." + c.node);
                if (st != null) {
                    state = st;
                    reached |= st == wantState;
                }
            }
            if (c.errorFrames != null && errorFrames < c.errorFrames) {
                return false;
            }
            // error passive and bus off count once reached (a node may recover later); active is checked at the end
            if (c.state != null && !(wantState > 0 ? reached : state == 0)) {
                return false;
            }
            if (c.field != null) {
                Long want = parseLoose(substitute(c.equals, vars));
                boolean found = false;
                for (Item f : frames) {
                    if (c.frame > 0 && f.frame != c.frame - 1) {
                        continue;
                    }
                    for (Item p : f.children) {
                        Long v = p.values.get(c.field);
                        if (p.kind == Item.Kind.FIELD && v != null && v.equals(want)) {
                            found = true;
                        }
                    }
                }
                if (!found) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------ text

    private String subst(String s) {
        return substitute(s, vars);
    }

    /** ${name} -> decimal, ${name:hex} -> 0x41, ${name:char} -> 'A'. */
    public static String substitute(String s, Map<String, Long> vars) {
        if (s == null || s.indexOf("${") < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            int a = s.indexOf("${", i);
            int b = a < 0 ? -1 : s.indexOf('}', a);
            if (a < 0 || b < 0) {
                sb.append(s.substring(i));
                break;
            }
            sb.append(s, i, a);
            String key = s.substring(a + 2, b);
            String fmt = "";
            int colon = key.indexOf(':');
            if (colon > 0) {
                fmt = key.substring(colon + 1);
                key = key.substring(0, colon);
            }
            Long v = vars.get(key);
            if (v == null) {
                sb.append(s, a, b + 1);
            } else if (fmt.equals("hex")) {
                sb.append(String.format("0x%02X", v));
            } else if (fmt.equals("char")) {
                sb.append('\'').append((char) v.longValue()).append('\'');
            } else {
                sb.append(v);
            }
            i = b + 1;
        }
        return sb.toString();
    }

    /** Lesson text to HTML: blank line = paragraph, `code`, **bold**. */
    static String html(String text) {
        String e = Theme.esc(text);
        e = e.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
        e = e.replaceAll("`(.+?)`", "<code style='color:#FFD54F'>$1</code>");
        e = e.replace("\n\n", "<p style='margin-top:6px'>").replace("\n", "<br>");
        return "<html><body style='font-family:Dialog;font-size:12.5pt;color:#D7DCE2;margin:0'>" + e + "</body></html>";
    }

    private void updateClock() {
        if (lesson != null && lesson.timed) {
            clock.setText(secs(System.currentTimeMillis() - startMs));
        }
    }

    static String secs(long ms) {
        return String.format(java.util.Locale.ROOT, "%.1f s", ms / 1000.0);
    }

    // ------------------------------------------------------------ small painted parts

    /** One dot per step: done, current, to come. */
    final class Dots extends JComponent {
        private static final long serialVersionUID = 1L;

        Dots() {
            setPreferredSize(new Dimension(300, 12));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (lesson == null) {
                return;
            }
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int n = lesson.steps.size();
            int w = getWidth();
            double seg = (w - 4) / (double) n;
            for (int i = 0; i < n; i++) {
                int x = (int) (2 + i * seg);
                int sw = (int) Math.max(4, seg - 4);
                g.setColor(i < index || (i == index && taskDone) ? Theme.OK : i == index ? Theme.ACCENT : Theme.HOVER);
                g.fillRoundRect(x, 3, sw, 6, 6, 6);
            }
            g.dispose();
        }
    }

    /** Three big stars, filled by score. */
    static final class StarRow extends JComponent {
        private static final long serialVersionUID = 1L;
        private final int stars;

        StarRow(int stars) {
            this.stars = stars;
            setPreferredSize(new Dimension(180, 54));
            setMaximumSize(new Dimension(180, 54));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (int i = 0; i < 3; i++) {
                GeneralPath p = star(28 + i * 58, 28, i == 1 ? 25 : 21);
                g.setColor(i < stars ? Theme.ACCENT : Theme.HOVER);
                g.fill(p);
                g.setStroke(new BasicStroke(1.5f));
                g.setColor(i < stars ? Theme.ACCENT.darker() : Theme.BORDER);
                g.draw(p);
            }
            g.dispose();
        }

        static GeneralPath star(double cx, double cy, double r) {
            GeneralPath p = new GeneralPath();
            for (int k = 0; k < 10; k++) {
                double rr = k % 2 == 0 ? r : r * 0.45;
                double a = -Math.PI / 2 + k * Math.PI / 5;
                double x = cx + rr * Math.cos(a);
                double y = cy + rr * Math.sin(a);
                if (k == 0) {
                    p.moveTo(x, y);
                } else {
                    p.lineTo(x, y);
                }
            }
            p.closePath();
            return p;
        }
    }
}
