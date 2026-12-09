/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Area;
import java.awt.geom.GeneralPath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.ToolTipManager;
import protocollab.engine.Analog;
import protocollab.engine.Item;
import protocollab.engine.Signal;
import protocollab.engine.Simulation;
import protocollab.model.ProtocolDef;

/**
 * The scope. Draws, per line: the voltage (RC curves from the electrical model, or ideal
 * edges), thresholds, sample points, datasheet-style bit shapes, clock pulse numbers and
 * who is driving it. On top: decoded blocks, START/STOP and ACK markers, the stepping
 * cursor and two measurement cursors.
 *
 * Mouse: wheel = zoom, drag = pan, double-click = fit, click = select, right-click = cursors.
 */
public final class ScopePanel extends JComponent implements javax.swing.Scrollable {

    private static final long serialVersionUID = 1L;

    public interface Listener {
        void itemClicked(Item item);

        /** Breakpoint menu for a right-click; item may be null. Return null for no menu. */
        javax.swing.JPopupMenu breakMenuFor(Item item, long t);
    }

    /** What to draw. All of it can be switched on and off from the Scope tab. */
    public static final class Options {
        public boolean voltages = true;
        public boolean realEdges = true;
        public boolean busShapes = false;
        public boolean clockNumbers = true;
        public boolean markers = true;
        public boolean drivers = false;
        /** Mystery challenges: decoded values are shown as "?". */
        public boolean hideDecoded = false;
    }

    static final Color BG = Theme.BG;
    static final Color GRID = new Color(0x2A2F37);
    static final Color AXIS_TEXT = new Color(0x8A93A0);
    static final Color GUTTER = Theme.PANEL;
    static final Color FIELD_FILL = new Color(0x2E5C8A);
    static final Color COND_FILL = new Color(0x6A4C93);
    static final Color SET_FILL = new Color(0x4A5260);
    static final Color ERR_FILL = new Color(0xB03A3A);
    static final Color CURSOR = Theme.ACCENT;
    static final Color CUR_A = new Color(0x4DD0E1);
    static final Color CUR_B = new Color(0xF06292);
    static final Color[] PALETTE = {
        new Color(0x4FC3F7), new Color(0xFFD54F), new Color(0x81C784), new Color(0xBA68C8),
        new Color(0xFFB74D), new Color(0xE57373), new Color(0x4DB6AC), new Color(0xE0E0E0)
    };
    static final Color[] ROLE_COLORS = {
        new Color(0x42A5F5), new Color(0xEF5350), new Color(0x66BB6A), new Color(0xFFA726)
    };

    static final int GUTTER_W = 104;
    static final int TOP = 6;
    static final int DECODE_H = 24;
    static final int BITS_H = 18;
    static final int LINE_H = 58;
    static final int NUM_H = 13;
    static final int BAND_H = 11;
    static final int SUB_H = 24;
    static final int AXIS_H = 22;

    private final Options opt = new Options();
    private Simulation sim;
    private final List<Item> top = new ArrayList<Item>();
    private final List<Item> bits = new ArrayList<Item>();
    private final Map<Item, Integer> clockNo = new IdentityHashMap<Item, Integer>();
    private final Map<String, int[]> laneLines = new HashMap<String, int[]>();
    private long viewStart;
    private double nsPerPx = 100;
    private long cursorT = -1;
    private Item highlight;
    private long curA = -1;
    private List<Long> breakMarks = new ArrayList<Long>();
    private long curB = -1;
    private Listener listener;
    private int dragX = -1;
    private long dragStart;
    private boolean dragged;

    // layout, recomputed in layout()
    private int[] lineY = new int[0];
    private int[] numY = new int[0];
    private int[] extraY = new int[0];
    private int linesTop;
    private int linesBottom;

    public ScopePanel() {
        setOpaque(true);
        setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        ToolTipManager.sharedInstance().registerComponent(this);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    popup(e);
                    return;
                }
                dragX = e.getX();
                dragStart = viewStart;
                dragged = false;
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    popup(e);
                }
                dragX = -1;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragX >= 0) {
                    dragged = Math.abs(e.getX() - dragX) > 2;
                    viewStart = clampStart(dragStart - (long) ((e.getX() - dragX) * nsPerPx));
                    userView = true;
                    repaint();
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (dragged || e.getButton() != MouseEvent.BUTTON1) {
                    return;
                }
                if (e.getClickCount() == 2) {
                    fit();
                    return;
                }
                Item it = itemAt(e.getX(), e.getY());
                if (it != null && listener != null) {
                    listener.itemClicked(it);
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                zoomAt(e.getX(), e.getWheelRotation() < 0 ? 1 / 1.25 : 1.25);
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addMouseWheelListener(m);
    }

    public Options options() {
        return opt;
    }

    public void optionsChanged() {
        relayout();
        repaint();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setData(Simulation sim, List<Item> frames) {
        boolean sameEnd = this.sim != null && sim != null && this.sim.endTime == sim.endTime
                && this.sim.def == sim.def;
        // hand-drive: the wire grows a slot at a time; keep the zoom the learner chose
        boolean keepView = follow && this.sim != null && sim != null && this.sim.def == sim.def;
        this.sim = sim;
        top.clear();
        bits.clear();
        clockNo.clear();
        laneLines.clear();
        if (sim != null) {
            collectLanes(sim.def.frame);
        }
        if (frames != null) {
            for (Item f : frames) {
                int n = 0;
                for (Item c : f.children) {
                    if (c.summaryOnly) {
                        continue;
                    }
                    top.add(c);
                    if (c.kind == Item.Kind.COND) {
                        n = 0;
                        bits.addAll(c.children);
                    } else if (c.kind == Item.Kind.FIELD) {
                        for (Item b : c.children) {
                            bits.add(b);
                            clockNo.put(b, ++n);
                        }
                    }
                }
            }
        }
        cursorT = -1;
        highlight = null;
        if (!sameEnd) {
            curA = -1;
            curB = -1;
        }
        relayout();
        if (keepView && userView) {
            repaint();
        } else if (follow && sim != null) {
            // until the learner zooms or pans, show the whole wire, at least 12 bit times
            int w = Math.max(100, getWidth() - GUTTER_W - 10);
            nsPerPx = Math.max(0.05, Math.max(sim.endTime, 12 * sim.def.bitTimeNs()) / (double) w);
            viewStart = 0;
            repaint();
        } else if (!sameEnd) {
            fit();
        } else {
            repaint();
        }
    }

    private void collectLanes(List<ProtocolDef.Step> steps) {
        for (ProtocolDef.Step s : steps) {
            if (s instanceof ProtocolDef.FieldStep) {
                ProtocolDef.FieldStep f = (ProtocolDef.FieldStep) s;
                for (ProtocolDef.Lane l : f.lanes) {
                    laneLines.put(f.name + "/" + l.name, new int[]{sim.def.lineIndex(l.line), f.width, f.lanes.size()});
                }
            } else if (s instanceof ProtocolDef.RepeatStep) {
                collectLanes(((ProtocolDef.RepeatStep) s).steps);
            }
        }
    }

    private boolean clocked() {
        return sim != null && sim.def.encoding.type == ProtocolDef.EncodingType.CLOCKED;
    }

    private boolean multiRole() {
        return sim != null && sim.def.roles.size() > 1;
    }

    private boolean analog() {
        return opt.realEdges && sim != null && !sim.analog.isEmpty();
    }

    private void relayout() {
        int n = sim == null ? 0 : sim.def.lines.size();
        lineY = new int[n];
        numY = new int[n];
        extraY = new int[n];
        int y = TOP + DECODE_H + BITS_H;
        linesTop = y;
        int clk = clocked() ? sim.def.lineIndex(sim.def.encoding.clock) : -1;
        for (int i = 0; i < n; i++) {
            lineY[i] = y;
            y += LINE_H;
            numY[i] = y;
            if (opt.clockNumbers && i == clk) {
                y += NUM_H;
            }
            extraY[i] = y;
            if (multiRole()) {
                y += opt.drivers ? SUB_H * sim.def.roles.size() + 4 : BAND_H;
            }
        }
        linesBottom = y;
        int readout = curA >= 0 && curB >= 0 && sim != null ? 12 + 15 * ((sim.def.lines.size() + 2) / 2 + 1) : 0;
        setPreferredSize(new Dimension(900, y + AXIS_H + 6 + readout));
        revalidate();
    }

    /** -1 shows everything bright; otherwise everything after t is dimmed. */
    public void setCursor(long t, Item hi) {
        cursorT = t;
        highlight = hi;
        repaint();
    }

    public void fit() {
        userView = false;
        if (sim == null) {
            repaint();
            return;
        }
        int w = Math.max(100, getWidth() - GUTTER_W - 10);
        nsPerPx = Math.max(0.05, sim.endTime / (double) w);
        viewStart = 0;
        repaint();
    }

    /**
     * A picture of the scope: as it is on screen, or the whole run across at least 1600 pixels.
     * The view on screen is left as it was.
     */
    public java.awt.image.BufferedImage snapshot(boolean wholeRun) {
        int ow = getWidth();
        int oh = getHeight();
        long vs = viewStart;
        double npp = nsPerPx;
        boolean uv = userView;
        int w = wholeRun ? Math.max(ow, 1600) : Math.max(1, ow);
        int h = Math.max(1, oh);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            if (wholeRun) {
                setSize(w, h);
                if (sim != null) {
                    nsPerPx = Math.max(0.05, sim.endTime / (double) Math.max(100, w - GUTTER_W - 10));
                    viewStart = 0;
                }
            }
            g.setColor(getBackground());
            g.fillRect(0, 0, w, h);
            paint(g);
        } finally {
            g.dispose();
            if (wholeRun) {
                setSize(ow, oh);
                viewStart = vs;
                nsPerPx = npp;
                userView = uv;
                repaint();
            }
        }
        return img;
    }

    /** Make sure an item is on screen; zoom in if it would be too small to see. */
    public void reveal(Item it, int minPx) {
        if (sim == null || it == null) {
            return;
        }
        int w = Math.max(100, getWidth() - GUTTER_W - 10);
        long span = Math.max(1, it.t1 - it.t0);
        if (span / nsPerPx < minPx) {
            nsPerPx = Math.max(0.05, span / (double) minPx);
        }
        long visEnd = viewStart + (long) (w * nsPerPx);
        if (it.t0 < viewStart || it.t1 > visEnd) {
            viewStart = clampStart((it.t0 + it.t1) / 2 - (long) (w * nsPerPx / 2));
        }
        repaint();
    }

    private void zoomAt(int x, double f) {
        userView = true;
        if (sim == null) {
            return;
        }
        long tAt = timeAt(x);
        int w = Math.max(100, getWidth() - GUTTER_W - 10);
        nsPerPx = Math.max(0.05, Math.min(nsPerPx * f, sim.endTime / (double) w * 2));
        viewStart = clampStart(tAt - (long) ((x - GUTTER_W) * nsPerPx));
        repaint();
    }

    // ------------------------------------------------------------ view, for the scroll bar

    private final List<Runnable> viewListeners = new ArrayList<Runnable>();
    private long lastStart = Long.MIN_VALUE;
    private double lastScale = -1;
    private int lastW = -1;
    private long lastEnd = -1;

    /** Called (later, on the event thread) whenever the visible part of the wire changes. */
    public void addViewListener(Runnable r) {
        viewListeners.add(r);
    }

    private void notifyView() {
        long end = sim == null ? -1 : sim.endTime;
        if (viewStart != lastStart || nsPerPx != lastScale || getWidth() != lastW || end != lastEnd) {
            lastStart = viewStart;
            lastScale = nsPerPx;
            lastW = getWidth();
            lastEnd = end;
            javax.swing.SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    for (Runnable r : viewListeners) {
                        r.run();
                    }
                }
            });
        }
    }

    /** First visible time (ns). */
    public long viewStart() {
        return viewStart;
    }

    /** How much time (ns) the scope shows across its width. */
    public long viewSpan() {
        return (long) (Math.max(1, getWidth() - GUTTER_W) * nsPerPx);
    }

    /** Length of the whole run (ns), or 0. */
    public long totalTime() {
        return sim == null ? 0 : sim.endTime;
    }

    /** Scrolls so that the view starts at t (keeps the zoom). */
    public void scrollTo(long t) {
        long s = clampStart(t);
        if (s != viewStart) {
            viewStart = s;
            repaint();
        }
    }

    private long clampStart(long s) {
        if (sim == null) {
            return 0;
        }
        return Math.max(-(long) (20 * nsPerPx), Math.min(s, sim.endTime));
    }

    private long timeAt(int x) {
        return viewStart + (long) ((x - GUTTER_W) * nsPerPx);
    }

    private int xOf(long t) {
        double x = GUTTER_W + (t - viewStart) / nsPerPx;
        return (int) Math.max(-10000, Math.min(100000, Math.round(x)));
    }

    private int hiY(int i) {
        return lineY[i] + 12;
    }

    private int loY(int i) {
        return lineY[i] + LINE_H - 12;
    }

    private double supply() {
        return sim.electrical != null ? sim.electrical.supply : sim.def.electrical.supply;
    }

    private int vY(int i, double v) {
        double f = Math.max(-0.1, Math.min(1.1, v / supply()));
        return (int) Math.round(loY(i) - f * (loY(i) - hiY(i)));
    }

    // ------------------------------------------------------------ painting

    @Override
    protected void paintComponent(Graphics g0) {
        notifyView();
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont());
        int w = getWidth();
        int h = getHeight();
        g.setColor(BG);
        g.fillRect(0, 0, w, h);
        if (sim == null) {
            g.setColor(AXIS_TEXT);
            g.drawString("Choose a protocol and press Run.", GUTTER_W + 20, 40);
            g.dispose();
            return;
        }
        long visStart = timeAt(GUTTER_W);
        long visEnd = timeAt(w);
        int axisY = linesBottom + 4;

        Shape clip = g.getClip();
        g.clipRect(GUTTER_W, 0, w - GUTTER_W, h);
        drawGrid(g, visStart, visEnd, axisY);
        if (opt.markers) {
            drawMarkers(g, visStart, visEnd);
        }
        if (highlight != null) {
            g.setColor(new Color(255, 213, 79, 38));
            int x0 = xOf(highlight.t0);
            g.fillRect(x0, 0, Math.max(2, xOf(highlight.t1) - x0), linesBottom);
        }
        drawDecodeLane(g, TOP, visStart, visEnd);
        drawBitsLane(g, TOP + DECODE_H, visStart, visEnd);
        for (int i = 0; i < lineY.length; i++) {
            if (opt.voltages) {
                drawThresholds(g, i);
            }
            drawLine(g, i, visStart, visEnd);
            if (multiRole()) {
                if (opt.drivers) {
                    drawDriverTraces(g, i, visStart, visEnd);
                } else {
                    drawBand(g, i, visStart, visEnd);
                }
            }
        }
        if (opt.clockNumbers && clocked()) {
            drawClockNumbers(g);
        }
        drawSamples(g);
        drawFaultMarks(g, visStart, visEnd);
        drawCapture(g, visStart, visEnd);
        drawNowSlot(g, axisY);
        if (cursorT >= 0) {
            int cx = xOf(cursorT);
            g.setColor(new Color(0, 0, 0, 150));
            g.fillRect(Math.max(GUTTER_W, cx), 0, w, axisY);
            g.setColor(CURSOR);
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(cx, 0, cx, axisY);
        }
        drawMeasureCursors(g, axisY);
        drawArbitration(g, axisY);
        for (long t : breakMarks) {
            int x = xOf(t);
            g.setColor(Theme.ERROR);
            g.fillOval(x - 5, axisY - 5, 10, 10);
            g.setColor(new Color(255, 107, 107, 70));
            g.drawLine(x, TOP, x, axisY - 5);
        }
        g.setClip(clip);
        drawGutter(g, h);
        if (curA >= 0 && curB >= 0) {
            drawReadout(g, axisY + AXIS_H);
        }
        g.dispose();
    }

    private void drawGrid(Graphics2D g, long visStart, long visEnd, int axisY) {
        double step = niceStep(nsPerPx * 90);
        long first = (long) (Math.floor(visStart / step) * step);
        for (double t = first; t <= visEnd; t += step) {
            int x = xOf((long) t);
            g.setColor(GRID);
            g.drawLine(x, 0, x, axisY);
            g.setColor(AXIS_TEXT);
            g.drawString(MainFrame.fmtTime((long) t), x + 3, axisY + 15);
        }
        g.setColor(GRID);
        g.drawLine(GUTTER_W, axisY, getWidth(), axisY);
    }

    static double niceStep(double raw) {
        double p = Math.pow(10, Math.floor(Math.log10(Math.max(raw, 1e-3))));
        double n = raw / p;
        double m = n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10;
        return m * p;
    }

    /** START/STOP boxes and ACK/NACK shading, like datasheet timing diagrams. */
    private void drawMarkers(Graphics2D g, long visStart, long visEnd) {
        FontMetrics fm = g.getFontMetrics();
        for (Item it : top) {
            if (it.t1 < visStart || it.t0 > visEnd) {
                continue;
            }
            int x0 = xOf(it.t0);
            int x1 = xOf(it.t1);
            if (it.kind == Item.Kind.COND && x1 - x0 >= 4) {
                g.setColor(new Color(255, 107, 107, 28));
                g.fillRoundRect(x0, linesTop - 2, x1 - x0, linesBottom - linesTop, 8, 8);
                g.setColor(new Color(0xFF6B6B));
                g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 3f}, 0f));
                g.drawRoundRect(x0, linesTop - 2, x1 - x0, linesBottom - linesTop, 8, 8);
                g.setStroke(new BasicStroke(1f));
                if (fm.stringWidth(it.name) < x1 - x0 + 30) {
                    g.drawString(it.name, (x0 + x1 - fm.stringWidth(it.name)) / 2, linesBottom - 4);
                }
            } else if (it.kind == Item.Kind.FIELD && it.label != null) {
                boolean nack = it.label.contains("NACK");
                boolean ack = !nack && it.label.contains("ACK");
                if ((ack || nack) && x1 - x0 >= 2) {
                    g.setColor(ack ? new Color(76, 195, 138, 40) : new Color(255, 107, 107, 50));
                    g.fillRect(x0, linesTop, x1 - x0, linesBottom - linesTop);
                }
            }
        }
    }

    private void drawDecodeLane(Graphics2D g, int y, long visStart, long visEnd) {
        FontMetrics fm = g.getFontMetrics();
        for (Item it : top) {
            if (it.t1 < visStart || it.t0 > visEnd) {
                continue;
            }
            int x0 = xOf(it.t0) + 1;
            int x1 = xOf(it.t1) - 1;
            if (x1 - x0 < 1) {
                continue;
            }
            Color c = it.hasError() ? ERR_FILL : it.kind == Item.Kind.FIELD ? FIELD_FILL
                    : it.kind == Item.Kind.COND ? COND_FILL : SET_FILL;
            g.setColor(c);
            g.fill(hexagon(x0, y + 2, x1, y + DECODE_H - 3, 7));
            String s = opt.hideDecoded && it.kind == Item.Kind.FIELD ? it.name + " = ?" : it.label;
            if (fm.stringWidth(s) > x1 - x0 - 12) {
                s = it.name;
            }
            int tw = fm.stringWidth(s);
            if (tw <= x1 - x0 - 12) {
                int left = Math.max(x0 + 6, GUTTER_W + 4);
                int right = Math.min(x1 - 6, getWidth() - 4);
                int sx = Math.max(left, Math.min((x0 + x1 - tw) / 2, right - tw));
                if (sx + tw <= x1 - 4) {
                    g.setColor(Color.WHITE);
                    g.drawString(s, sx, y + DECODE_H - 8);
                }
            }
        }
    }

    static GeneralPath hexagon(int x0, int y0, int x1, int y1, int slant) {
        int s = Math.max(0, Math.min(slant, (x1 - x0) / 3));
        int ym = (y0 + y1) / 2;
        GeneralPath p = new GeneralPath();
        p.moveTo(x0, ym);
        p.lineTo(x0 + s, y0);
        p.lineTo(x1 - s, y0);
        p.lineTo(x1, ym);
        p.lineTo(x1 - s, y1);
        p.lineTo(x0 + s, y1);
        p.closePath();
        return p;
    }

    private void drawBitsLane(Graphics2D g, int y, long visStart, long visEnd) {
        FontMetrics fm = g.getFontMetrics();
        for (Item it : bits) {
            if (it.kind != Item.Kind.BIT || it.t1 < visStart || it.t0 > visEnd) {
                continue;
            }
            int x0 = xOf(it.t0);
            int x1 = xOf(it.t1);
            if (x1 - x0 < 8) {
                continue;
            }
            boolean stuffBit = it.name.endsWith("[stuff]");
            g.setColor(it.error != null ? ERR_FILL : stuffBit ? new Color(0x5B3F7A) : new Color(0x30363F));
            g.fillRect(x0 + 1, y + 2, x1 - x0 - 2, BITS_H - 4);
            String s = it.label;
            if (fm.stringWidth(s) < x1 - x0 - 2) {
                g.setColor(new Color(0xC8D0DA));
                g.drawString(s, (x0 + x1 - fm.stringWidth(s)) / 2, y + BITS_H - 5);
            }
        }
    }

    Color lineColor(int i) {
        return lineColor(sim.def.lines.get(i), i);
    }

    /** The colour a line is drawn in (its own, or one from the palette). */
    static Color lineColor(protocollab.model.ProtocolDef.LineDef ld, int i) {
        if (ld.color != null) {
            try {
                return Color.decode(ld.color);
            } catch (NumberFormatException e) {
                // fall back to the palette
            }
        }
        return PALETTE[i % PALETTE.length];
    }

    private void drawThresholds(Graphics2D g, int i) {
        if (!analog()) {
            return;
        }
        ProtocolDef.Electrical el = sim.electrical;
        int yh = vY(i, el.vih * el.supply);
        int yl = vY(i, el.vil * el.supply);
        g.setColor(new Color(255, 255, 255, 10));
        g.fillRect(GUTTER_W, yh, getWidth(), yl - yh);
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{3f, 4f}, 0f));
        g.setColor(new Color(0x4A5260));
        g.drawLine(GUTTER_W, yh, getWidth(), yh);
        g.drawLine(GUTTER_W, yl, getWidth(), yl);
        g.setStroke(new BasicStroke(1f));
    }

    /** Bit cells of field lanes that run on line i, for the datasheet-style view. */
    private static final class Cell {
        final Item bit;
        final long value;

        Cell(Item bit, long value) {
            this.bit = bit;
            this.value = value;
        }
    }

    private List<Cell> cellsOn(int i, long visStart, long visEnd) {
        List<Cell> out = new ArrayList<Cell>();
        for (Item b : bits) {
            if (b.kind != Item.Kind.BIT || b.t1 < visStart || b.t0 > visEnd) {
                continue;
            }
            String field = fieldOf(b);
            for (String lane : b.values.keySet()) {
                int[] li = laneLines.get(field + "/" + lane);
                if (li != null && li[0] == i) {
                    out.add(new Cell(b, b.values.get(lane)));
                }
            }
        }
        return out;
    }

    private void drawLine(Graphics2D g, int i, long visStart, long visEnd) {
        Color col = lineColor(i);
        g.setColor(new Color(0x262B33));
        g.drawLine(GUTTER_W, loY(i) + 6, getWidth(), loY(i) + 6);
        List<Cell> cells = opt.busShapes ? cellsOn(i, visStart, visEnd) : new ArrayList<Cell>();
        Shape clip = g.getClip();
        if (!cells.isEmpty()) {
            Area outside = new Area(new Rectangle(GUTTER_W, lineY[i], getWidth(), LINE_H));
            for (Cell c : cells) {
                int x0 = xOf(c.bit.t0);
                outside.subtract(new Area(new Rectangle(x0, lineY[i], Math.max(1, xOf(c.bit.t1) - x0), LINE_H)));
            }
            Area keep = new Area(clip != null ? clip : new Rectangle(0, 0, getWidth(), getHeight()));
            keep.intersect(outside);
            g.setClip(keep);
        }
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(col);
        if (analog()) {
            drawAnalog(g, i, visStart, visEnd);
        } else {
            drawDigital(g, i, visStart, visEnd);
        }
        g.setClip(clip);
        if (!cells.isEmpty()) {
            drawBusShapes(g, i, cells, col);
        }
        g.setStroke(new BasicStroke(1f));
    }

    private void drawDigital(Graphics2D g, int i, long visStart, long visEnd) {
        Signal s = sim.lines.get(i);
        int idx = s.indexAt(Math.max(0, visStart));
        int prevY = -1;
        Color col = g.getColor();
        for (int k = idx; k < s.size(); k++) {
            long t0 = s.timeAt(k);
            long t1 = k + 1 < s.size() ? s.timeAt(k + 1) : sim.endTime;
            if (t0 > visEnd) {
                break;
            }
            int x0 = xOf(Math.max(t0, visStart - (long) nsPerPx));
            int x1 = xOf(Math.min(t1, visEnd + (long) nsPerPx));
            int lvl = s.levelAtIndex(k);
            if (lvl == Signal.X) {
                g.setColor(new Color(0xE53935));
                g.fillRect(x0, hiY(i), Math.max(1, x1 - x0), loY(i) - hiY(i));
                g.setColor(col);
                prevY = -1;
                continue;
            }
            int yy = lvl == 1 ? hiY(i) : loY(i);
            if (prevY >= 0 && prevY != yy) {
                g.drawLine(x0, prevY, x0, yy);
            }
            g.drawLine(x0, yy, x1, yy);
            prevY = yy;
        }
    }

    /** RC curves: sampled densely right after each edge, where the curve bends. */
    private void drawAnalog(Graphics2D g, int i, long visStart, long visEnd) {
        Analog.Trace tr = sim.analog.get(i);
        Signal d = sim.lines.get(i);
        GeneralPath p = new GeneralPath();
        boolean started = false;
        long from = Math.max(0, visStart - (long) (2 * nsPerPx));
        long to = Math.min(sim.endTime, visEnd + (long) (2 * nsPerPx));
        int k = 0;
        while (k + 1 < tr.size() && tr.startOf(k + 1) <= from) {
            k++;
        }
        for (; k < tr.size(); k++) {
            long s0 = Math.max(tr.startOf(k), from);
            long s1 = Math.min(k + 1 < tr.size() ? tr.startOf(k + 1) : sim.endTime, to);
            if (s0 > to) {
                break;
            }
            if (s1 < s0) {
                continue;
            }
            double tau = Math.max(0.001, tr.tauOf(k));
            List<Long> ts = new ArrayList<Long>();
            ts.add(s0);
            double[] f = {0.05, 0.12, 0.25, 0.4, 0.6, 0.85, 1.1, 1.5, 2, 2.6, 3.4, 4.5, 6};
            for (double ff : f) {
                long t = tr.startOf(k) + (long) (ff * tau);
                if (t > s0 && t < s1) {
                    ts.add(t);
                }
            }
            double stepNs = 3 * nsPerPx;
            for (double t = s0 + stepNs; t < s1; t += stepNs) {
                ts.add((long) t);
            }
            ts.add(s1);
            java.util.Collections.sort(ts);
            for (long t : ts) {
                int x = xOf(t);
                int y = vY(i, tr.voltageIn(k, t));
                if (!started) {
                    p.moveTo(x, y);
                    started = true;
                } else {
                    p.lineTo(x, y);
                }
            }
        }
        g.draw(p);
        // conflicts stay visible in red
        for (Simulation.Conflict c : sim.conflicts) {
            if (c.line.equals(d.name) && c.to >= visStart && c.from <= visEnd) {
                g.setColor(new Color(229, 57, 53, 120));
                int x0 = xOf(c.from);
                g.fillRect(x0, hiY(i), Math.max(2, xOf(c.to) - x0), loY(i) - hiY(i));
            }
        }
    }

    private void drawBusShapes(Graphics2D g, int i, List<Cell> cells, Color col) {
        FontMetrics fm = g.getFontMetrics();
        Font bold = getFont().deriveFont(Font.BOLD);
        for (Cell c : cells) {
            int x0 = xOf(c.bit.t0);
            int x1 = xOf(c.bit.t1);
            if (x1 - x0 < 3) {
                continue;
            }
            GeneralPath hex = hexagon(x0, hiY(i), x1, loY(i), 6);
            g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 34));
            g.fill(hex);
            g.setColor(col);
            g.setStroke(new BasicStroke(1.6f));
            g.draw(hex);
            String name = shortName(c.bit);
            String val = String.valueOf(c.value);
            int mid = (x0 + x1) / 2;
            if (fm.stringWidth(name) < x1 - x0 - 8) {
                g.setColor(new Color(0xC8D0DA));
                g.setFont(getFont());
                g.drawString(name, mid - fm.stringWidth(name) / 2, hiY(i) + 13);
                g.setFont(bold);
                g.setColor(Color.WHITE);
                g.drawString(val, mid - g.getFontMetrics().stringWidth(val) / 2, loY(i) - 4);
                g.setFont(getFont());
            } else if (x1 - x0 > 10) {
                g.setFont(bold);
                g.setColor(Color.WHITE);
                g.drawString(val, mid - g.getFontMetrics().stringWidth(val) / 2, (hiY(i) + loY(i)) / 2 + 4);
                g.setFont(getFont());
            }
        }
    }

    /** "ADDR[6]" -> "A6", "RW[0]" -> "RW", "DATA[7]" -> "D7", stuff bits -> "S". */
    private String shortName(Item bit) {
        if (bit.name.endsWith("[stuff]")) {
            return "S";
        }
        String field = fieldOf(bit);
        String pos = bit.name.substring(bit.name.indexOf('[') + 1, bit.name.length() - 1);
        int width = 1;
        int lanes = 1;
        for (String lane : bit.values.keySet()) {
            int[] li = laneLines.get(field + "/" + lane);
            if (li != null) {
                width = li[1];
                lanes = li[2];
            }
        }
        if (width == 1) {
            return field.length() <= 4 ? field : field.substring(0, 4);
        }
        return (lanes > 1 ? "" : field.substring(0, 1)) + pos;
    }

    private static String fieldOf(Item bit) {
        int b = bit.name.indexOf('[');
        return b < 0 ? bit.name : bit.name.substring(0, b);
    }

    /** Thin bar under a line: which role is actively driving it at each moment. */
    private void drawBand(Graphics2D g, int i, long visStart, long visEnd) {
        int by = extraY[i] + 2;
        for (int r = 0; r < sim.def.roles.size(); r++) {
            Signal d = sim.drives[r][i];
            Color c = ROLE_COLORS[r % ROLE_COLORS.length];
            int idx = d.indexAt(Math.max(0, visStart));
            for (int k = idx; k < d.size(); k++) {
                long t0 = d.timeAt(k);
                long t1 = k + 1 < d.size() ? d.timeAt(k + 1) : sim.endTime;
                if (t0 > visEnd) {
                    break;
                }
                int lvl = d.levelAtIndex(k);
                if (lvl == Simulation.RELEASED_LEVEL) {
                    continue;
                }
                int x0 = xOf(Math.max(t0, visStart));
                int x1 = xOf(Math.min(t1, visEnd));
                g.setColor(lvl == 0 ? c : c.darker().darker());
                g.fillRect(x0, by, Math.max(1, x1 - x0), BAND_H - 5);
            }
        }
    }

    /** One small trace per role: what that role is doing to the line (the wired-AND inputs). */
    private void drawDriverTraces(Graphics2D g, int i, long visStart, long visEnd) {
        boolean od = sim.def.lines.get(i).drive == ProtocolDef.Drive.OPENDRAIN;
        for (int r = 0; r < sim.def.roles.size(); r++) {
            int y0 = extraY[i] + 2 + r * SUB_H;
            int hi = y0 + 5;
            int lo = y0 + SUB_H - 6;
            int mid = (hi + lo) / 2;
            Signal d = sim.drives[r][i];
            Color c = ROLE_COLORS[r % ROLE_COLORS.length];
            int idx = d.indexAt(Math.max(0, visStart));
            int prevY = -1;
            for (int k = idx; k < d.size(); k++) {
                long t0 = d.timeAt(k);
                long t1 = k + 1 < d.size() ? d.timeAt(k + 1) : sim.endTime;
                if (t0 > visEnd) {
                    break;
                }
                int x0 = xOf(Math.max(t0, visStart - (long) nsPerPx));
                int x1 = xOf(Math.min(t1, visEnd + (long) nsPerPx));
                int lvl = d.levelAtIndex(k);
                int yy;
                if (lvl == Simulation.RELEASED_LEVEL) {
                    yy = od ? hi : mid;
                    g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{3f, 3f}, 0f));
                    g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 110));
                } else {
                    yy = lvl == 1 ? hi : lo;
                    g.setStroke(new BasicStroke(1.8f));
                    g.setColor(c);
                }
                if (prevY >= 0 && prevY != yy) {
                    g.drawLine(x0, prevY, x0, yy);
                }
                g.drawLine(x0, yy, x1, yy);
                prevY = yy;
            }
            g.setStroke(new BasicStroke(1f));
        }
    }

    private void drawClockNumbers(Graphics2D g) {
        int clk = sim.def.lineIndex(sim.def.encoding.clock);
        if (clk < 0) {
            return;
        }
        FontMetrics fm = g.getFontMetrics();
        int y = numY[clk] + 10;
        int lastX = -1000;
        for (Item b : bits) {
            Integer n = clockNo.get(b);
            if (n == null || b.sampleT < 0) {
                continue;
            }
            int x = xOf(b.sampleT);
            String s = String.valueOf(n);
            if (x - lastX < fm.stringWidth(s) + 6 || x < GUTTER_W || x > getWidth()) {
                continue;
            }
            g.setColor(AXIS_TEXT);
            g.drawString(s, x - fm.stringWidth(s) / 2, y);
            lastX = x;
        }
    }

    private void drawSamples(Graphics2D g) {
        for (Item b : bits) {
            if (b.kind != Item.Kind.BIT || b.sampleT < 0) {
                continue;
            }
            int x = xOf(b.sampleT);
            if (x < GUTTER_W || x > getWidth() || xOf(b.t1) - xOf(b.t0) < 14) {
                continue;
            }
            String field = fieldOf(b);
            for (String lane : b.values.keySet()) {
                int[] li = laneLines.get(field + "/" + lane);
                if (li == null || li[0] < 0) {
                    continue;
                }
                int i = li[0];
                if (opt.busShapes) {
                    continue;
                }
                int yy = analog() ? vY(i, sim.analog.get(i).voltageAt(b.sampleT))
                        : (b.values.get(lane) == 1 ? hiY(i) : loY(i));
                g.setColor(Color.WHITE);
                g.fillOval(x - 3, yy - 3, 6, 6);
            }
        }
    }

    // ------------------------------------------------------------ hands-on overlays

    private long nowFrom = -1;
    private long nowTo = -1;

    private boolean follow;
    /** The learner zoomed or panned: hand-drive mode keeps that view. */
    private boolean userView;

    /** Hand-drive mode: keep the zoom between runs and scroll along with the "now" slot. */
    public void setFollow(boolean f) {
        follow = f;
        userView = false;
    }

    /** Hand-drive: the time slot being edited, drawn as a green band; -1 to hide. */
    public void setNowSlot(long from, long to) {
        nowFrom = from;
        nowTo = to;
        if (follow && from >= 0 && sim != null) {
            int w = Math.max(100, getWidth() - GUTTER_W - 10);
            long visEnd = viewStart + (long) (w * nsPerPx);
            if (to + (to - from) > visEnd || from < viewStart) {
                viewStart = clampStart(to - (long) (w * nsPerPx * 0.8));
            }
        }
        repaint();
    }

    private void drawNowSlot(Graphics2D g, int axisY) {
        if (nowFrom < 0) {
            return;
        }
        int x0 = xOf(nowFrom);
        int x1 = Math.max(x0 + 3, xOf(nowTo));
        g.setColor(new Color(76, 195, 138, 40));
        g.fillRect(x0, TOP, x1 - x0, axisY - TOP);
        g.setColor(Theme.OK);
        g.setStroke(new BasicStroke(2f));
        g.drawLine(x0, TOP, x0, axisY);
        g.setStroke(new BasicStroke(1f));
        g.setFont(getFont().deriveFont(Font.BOLD, 11f));
        g.drawString("now", x0 + 4, axisY - 4);
        g.setFont(getFont());
    }

    /** Injected faults: a red hatch over the part of the line they changed. */
    private void drawFaultMarks(Graphics2D g, long visStart, long visEnd) {
        if (sim.faultMarks.isEmpty()) {
            return;
        }
        Color fill = new Color(255, 107, 107, 55);
        for (Simulation.FaultMark m : sim.faultMarks) {
            if (m.to < visStart || m.from > visEnd || m.line >= lineY.length) {
                continue;
            }
            int x0 = xOf(m.from);
            int x1 = Math.max(x0 + 2, xOf(Math.min(m.to, sim.endTime)));
            int y0 = lineY[m.line] + 2;
            int y1 = loY(m.line) + 4;
            g.setColor(fill);
            g.fillRect(x0, y0, x1 - x0, y1 - y0);
            g.setColor(Theme.ERROR);
            g.drawLine(x0, y0, x1, y0);
            if (!m.label.isEmpty()) {
                // a small down-pointing flag above the fault, then its name
                int cx = (x0 + x1) / 2;
                g.fillPolygon(new int[]{cx - 4, cx + 4, cx}, new int[]{y0 - 1, y0 - 1, y0 + 5}, 3);
                g.setFont(getFont().deriveFont(Font.BOLD, 10f));
                g.drawString(m.label, Math.max(x0 + 2, cx + 6), y0 + 10);
                g.setFont(getFont());
            }
        }
    }

    /**
     * Logic-analyzer capture: what the receiver works from, drawn as a dashed cyan trace under the
     * real line, with sample ticks when they are far enough apart to see.
     */
    private void drawCapture(Graphics2D g, long visStart, long visEnd) {
        if (sim.captured.isEmpty() || sim.clockScale != 1 || sim.sampleNs <= 0) {
            return;
        }
        Color cap = new Color(0x4FC3F7);
        float[] dash = {4f, 3f};
        double pxPerSample = sim.sampleNs / nsPerPx;
        for (int i = 0; i < lineY.length && i < sim.captured.size(); i++) {
            Signal s = sim.captured.get(i);
            int hi = hiY(i) + 5;
            int lo = loY(i) + 3;
            g.setColor(cap);
            g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, dash, 0f));
            int idx = s.indexAt(Math.max(0, visStart));
            int prevY = -1;
            for (int k = idx; k < s.size(); k++) {
                long t0 = s.timeAt(k);
                long t1 = k + 1 < s.size() ? s.timeAt(k + 1) : sim.endTime;
                if (t0 > visEnd) {
                    break;
                }
                int x0 = xOf(Math.max(t0, visStart - (long) nsPerPx));
                int x1 = xOf(Math.min(t1, visEnd + (long) nsPerPx));
                int lvl = s.levelAtIndex(k);
                int yy = lvl == 1 ? hi : lo;
                if (prevY >= 0 && prevY != yy) {
                    g.drawLine(x0, prevY, x0, yy);
                }
                g.drawLine(x0, yy, x1, yy);
                prevY = yy;
            }
            g.setStroke(new BasicStroke(1f));
            if (pxPerSample >= 5) {
                g.setColor(new Color(79, 195, 247, 150));
                long k0 = Math.max(1, visStart / sim.sampleNs);
                for (long k = k0; k * sim.sampleNs <= Math.min(visEnd, sim.endTime); k++) {
                    int x = xOf(k * sim.sampleNs);
                    g.drawLine(x, loY(i) + 6, x, loY(i) + 10);
                }
            }
        }
    }

    /** Where a transmitter lost arbitration: it sent a 1 but saw a 0, and let go of the bus. */
    private void drawArbitration(Graphics2D g, int axisY) {
        FontMetrics fm = g.getFontMetrics();
        for (Simulation.Loss l : sim.arbitration) {
            int x = xOf(l.time);
            if (x < GUTTER_W || x > getWidth()) {
                continue;
            }
            g.setColor(new Color(0xFF8A65));
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 4f}, 0f));
            g.drawLine(x, linesTop - 2, x, axisY);
            g.setStroke(new BasicStroke(1f));
            String s = l.loser + " loses arbitration";
            int w = fm.stringWidth(s) + 10;
            g.fillRoundRect(x + 4, linesTop, w, 16, 8, 8);
            g.setColor(BG);
            g.drawString(s, x + 9, linesTop + 12);
        }
    }

    private void drawMeasureCursors(Graphics2D g, int axisY) {
        long[] cs = {curA, curB};
        Color[] cc = {CUR_A, CUR_B};
        String[] nm = {"A", "B"};
        for (int k = 0; k < 2; k++) {
            if (cs[k] < 0) {
                continue;
            }
            int x = xOf(cs[k]);
            g.setColor(cc[k]);
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{5f, 4f}, 0f));
            g.drawLine(x, TOP, x, axisY);
            g.setStroke(new BasicStroke(1f));
            g.fillRoundRect(x - 7, axisY - 15, 14, 14, 4, 4);
            g.setColor(BG);
            g.drawString(nm[k], x - 3, axisY - 4);
        }
    }

    private void drawReadout(Graphics2D g, int top) {
        long a = Math.min(curA, curB);
        long b = Math.max(curA, curB);
        long dt = b - a;
        List<String> rows = new ArrayList<String>();
        rows.add("Δt " + MainFrame.fmtTime(dt) + (dt > 0 ? "    1/Δt " + fmtFreq(1e9 / dt) : ""));
        for (int i = 0; i < sim.lines.size(); i++) {
            Signal s = sim.lines.get(i);
            int rises = 0;
            long high = 0;
            int idx = s.indexAt(a);
            long t = a;
            while (t < b) {
                long next = idx + 1 < s.size() ? Math.min(b, s.timeAt(idx + 1)) : b;
                if (s.levelAtIndex(idx) == 1) {
                    high += next - t;
                }
                t = next;
                idx++;
                if (idx >= s.size()) {
                    break;
                }
                if (s.timeAt(idx) <= b && s.levelAtIndex(idx) == 1) {
                    rises++;
                }
            }
            String row = s.name + ": " + rises + " rising edge" + (rises == 1 ? "" : "s")
                    + (dt > 0 ? String.format(java.util.Locale.ROOT, ", high %.0f%%", 100.0 * high / dt) : "");
            if (rises > 1 && dt > 0) {
                row += ", ~" + fmtFreq(rises * 1e9 / dt);
            }
            rows.add(row);
        }
        // rows: first the time difference, then two lines per row
        int x0 = GUTTER_W + 8;
        int y = top + 14;
        g.setColor(Theme.PANEL);
        g.fillRect(0, top, getWidth(), getHeight() - top);
        g.setColor(Theme.BORDER);
        g.drawLine(0, top, getWidth(), top);
        g.setColor(AXIS_TEXT);
        g.drawString("A \u2192 B", 8, y);
        g.setColor(Color.WHITE);
        g.drawString(rows.get(0), x0, y);
        int colW = Math.max(260, (getWidth() - x0) / 2);
        for (int k = 1; k < rows.size(); k++) {
            int col = (k - 1) % 2;
            int row = (k - 1) / 2;
            g.setColor(lineColor(k - 1));
            g.drawString(rows.get(k), x0 + col * colW, y + 15 * (row + 1));
        }
    }

    static String fmtFreq(double hz) {
        if (hz >= 1e6) {
            return String.format(java.util.Locale.ROOT, "%.3g MHz", hz / 1e6);
        }
        if (hz >= 1e3) {
            return String.format(java.util.Locale.ROOT, "%.3g kHz", hz / 1e3);
        }
        return String.format(java.util.Locale.ROOT, "%.3g Hz", hz);
    }

    private void drawGutter(Graphics2D g, int h) {
        g.setColor(GUTTER);
        g.fillRect(0, 0, GUTTER_W, h);
        g.setColor(AXIS_TEXT);
        g.setFont(getFont());
        g.drawString("decoded", 8, TOP + DECODE_H - 8);
        g.drawString("bits", 8, TOP + DECODE_H + BITS_H - 5);
        Font big = getFont().deriveFont(Font.BOLD, 13f);
        Font small = getFont().deriveFont(10f);
        boolean volts = opt.voltages && analog();
        for (int i = 0; i < lineY.length; i++) {
            ProtocolDef.LineDef ld = sim.def.lines.get(i);
            g.setFont(big);
            g.setColor(lineColor(i));
            g.drawString(ld.name, 8, lineY[i] + 24);
            g.setFont(small);
            g.setColor(AXIS_TEXT);
            g.drawString(ld.drive == ProtocolDef.Drive.OPENDRAIN ? "open-drain" : "push-pull", 8, lineY[i] + 38);
            FontMetrics fm = g.getFontMetrics();
            String hiTxt = volts ? "HI " + fmtV(supply()) : "HI";
            String loTxt = volts ? "LO 0V" : "LO";
            g.drawString(hiTxt, GUTTER_W - 6 - fm.stringWidth(hiTxt), hiY(i) + 4);
            g.drawString(loTxt, GUTTER_W - 6 - fm.stringWidth(loTxt), loY(i) + 4);
            if (volts) {
                ProtocolDef.Electrical el = sim.electrical;
                g.setColor(new Color(0x6B7686));
                String a = "VIH";
                String b = "VIL";
                g.drawString(a, GUTTER_W + 4, vY(i, el.vih * el.supply) - 2);
                g.drawString(b, GUTTER_W + 4, vY(i, el.vil * el.supply) + 10);
            }
            if (multiRole()) {
                if (opt.drivers) {
                    for (int r = 0; r < sim.def.roles.size(); r++) {
                        g.setColor(ROLE_COLORS[r % ROLE_COLORS.length]);
                        g.drawString("from " + sim.def.roles.get(r), 14, extraY[i] + 2 + r * SUB_H + 15);
                    }
                } else {
                    int x = 8;
                    for (int r = 0; r < sim.def.roles.size(); r++) {
                        g.setColor(ROLE_COLORS[r % ROLE_COLORS.length]);
                        g.fillRect(x, extraY[i] + 2, 6, 6);
                        x += 9;
                    }
                }
            }
        }
        if (opt.clockNumbers && clocked()) {
            int clk = sim.def.lineIndex(sim.def.encoding.clock);
            if (clk >= 0) {
                g.setFont(small);
                g.setColor(AXIS_TEXT);
                g.drawString("clock #", 14, numY[clk] + 10);
            }
        }
        g.setFont(getFont());
    }

    static String fmtV(double v) {
        return (v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v)) + "V";
    }

    // ------------------------------------------------------------ interaction

    private void popup(final MouseEvent e) {
        if (sim == null || e.getX() < GUTTER_W) {
            return;
        }
        final long t = timeAt(e.getX());
        Item under = null;
        for (Item it : top) {
            if (t >= it.t0 && t < it.t1) {
                under = it;
                break;
            }
        }
        JPopupMenu m = listener != null ? listener.breakMenuFor(under, t) : null;
        if (m == null) {
            m = new JPopupMenu();
        } else {
            m.addSeparator();
        }
        JMenuItem a = new JMenuItem("Set cursor A here (" + MainFrame.fmtTime(t) + ")");
        a.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                curA = t;
                relayout();
                repaint();
            }
        });
        JMenuItem b = new JMenuItem("Set cursor B here");
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                curB = t;
                relayout();
                repaint();
            }
        });
        JMenuItem c = new JMenuItem("Clear cursors");
        c.setEnabled(curA >= 0 || curB >= 0);
        c.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                curA = -1;
                curB = -1;
                relayout();
                repaint();
            }
        });
        m.add(a);
        m.add(b);
        m.addSeparator();
        m.add(c);
        m.show(this, e.getX(), e.getY());
    }

    /** Times where breakpoints are, drawn as red dots on the time axis. */
    public void setBreakMarks(List<Long> marks) {
        breakMarks = marks;
        repaint();
    }

    /** For tests and screenshots. */
    public void setMeasureCursors(long a, long b) {
        curA = a;
        curB = b;
        relayout();
        repaint();
    }

    private Item itemAt(int x, int y) {
        if (x < GUTTER_W) {
            return null;
        }
        long t = timeAt(x);
        if (y >= TOP && y < TOP + DECODE_H) {
            for (Item it : top) {
                if (t >= it.t0 && t < it.t1) {
                    return it;
                }
            }
        }
        if (y >= TOP + DECODE_H && y < TOP + DECODE_H + BITS_H) {
            for (Item it : bits) {
                if (t >= it.t0 && t < it.t1) {
                    return it;
                }
            }
        }
        return null;
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        if (sim == null || e.getX() < GUTTER_W) {
            return null;
        }
        Item it = itemAt(e.getX(), e.getY());
        if (it != null && opt.hideDecoded && it.kind != Item.Kind.BIT) {
            return "Hidden in this challenge: read the bits!";
        }
        if (it != null) {
            String cap = it.caption;
            if (it.error != null) {
                cap = "ERROR: " + it.error + "  |  " + cap;
            }
            return "<html><div style='width:320px'>" + escape(cap) + "</div></html>";
        }
        long t = timeAt(e.getX());
        if (t < 0 || t > sim.endTime) {
            return null;
        }
        StringBuilder sb = new StringBuilder("<html><b>" + MainFrame.fmtTime(t) + "</b><table cellpadding=1>");
        List<Signal> seen = sim.receiverLines();
        for (int i = 0; i < sim.lines.size(); i++) {
            int lvl = seen.get(i).levelAt(t);
            sb.append("<tr><td><b>").append(escape(sim.def.lines.get(i).name)).append("</b></td><td>")
                    .append(lvl == Signal.X ? "CONFLICT" : lvl == 1 ? "HIGH" : "LOW").append("</td>");
            if (!sim.analog.isEmpty()) {
                sb.append("<td>").append(String.format(java.util.Locale.ROOT, "%.2f V",
                        sim.analog.get(i).voltageAt(t))).append("</td>");
            }
            sb.append("<td>").append(escape(driverText(i, t))).append("</td></tr>");
        }
        sb.append("</table></html>");
        return sb.toString();
    }

    private String driverText(int i, long t) {
        List<String> low = new ArrayList<String>();
        List<String> high = new ArrayList<String>();
        for (int r = 0; r < sim.def.roles.size(); r++) {
            int s = sim.drives[r][i].levelAt(t);
            if (s == 0) {
                low.add(sim.def.roles.get(r));
            } else if (s == 1) {
                high.add(sim.def.roles.get(r));
            }
        }
        if (!low.isEmpty() && !high.isEmpty()) {
            return low + " low vs " + high + " high";
        }
        if (!low.isEmpty()) {
            return "pulled low by " + join(low);
        }
        if (!high.isEmpty()) {
            return "driven high by " + join(high);
        }
        return sim.def.lines.get(i).drive == ProtocolDef.Drive.OPENDRAIN ? "released, pull-up holds it high" : "not driven";
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            sb.append(sb.length() > 0 ? ", " : "").append(s);
        }
        return sb.toString();
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // the scope is always as wide as the window shows it: zooming is done inside, not by scrolling sideways

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) {
        return 16;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
        return r.height;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() instanceof javax.swing.JViewport && getParent().getHeight() > getPreferredSize().height;
    }
}
