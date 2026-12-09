/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Draws the digimetz Protocol Lab icon set with plain Java2D and writes PNG files.
 * Not part of the app: run it once whenever the icons change.
 *
 *   javac IconGen.java
 *   java IconGen ../src/protocollab/icons ../app.ico
 *
 * Every icon is drawn on a 24 x 24 grid and scaled, so all sizes share one design.
 * The PNGs can also be edited or replaced by hand in any image editor.
 */
public class IconGen {

    static final Color FG = new Color(0xC9D1D9);
    static final Color MUTED = new Color(0x8B949E);
    static final Color GREEN = new Color(0x4CC38A);
    static final Color BLUE = new Color(0x4FC3F7);
    static final Color YELLOW = new Color(0xFFD54F);
    static final Color RED = new Color(0xFF6B6B);
    static final Color AMBER = new Color(0xFFB74D);
    static final Color DARK = new Color(0x1B1E23);

    interface Painter {
        void paint(Graphics2D g);
    }

    public static void main(String[] args) throws IOException {
        File out = new File(args.length > 0 ? args[0] : "icons");
        out.mkdirs();
        int[] ui = {16, 20, 24, 32};
        icon(out, "open", ui, IconGen::open);
        icon(out, "reload", ui, IconGen::reload);
        icon(out, "run", ui, IconGen::run);
        icon(out, "first", ui, IconGen::first);
        icon(out, "back", ui, IconGen::back);
        icon(out, "step", ui, IconGen::step);
        icon(out, "play", ui, IconGen::play);
        icon(out, "pause", ui, IconGen::pause);
        icon(out, "last", ui, IconGen::last);
        icon(out, "fit", ui, IconGen::fit);
        icon(out, "export", ui, IconGen::export);
        icon(out, "import", ui, IconGen::importCapture);
        icon(out, "speed", ui, IconGen::speed);
        icon(out, "send", ui, IconGen::send);
        icon(out, "definition", ui, IconGen::definition);
        icon(out, "about", ui, IconGen::about);
        icon(out, "error", ui, IconGen::error);
        icon(out, "warning", ui, IconGen::warning);
        icon(out, "breakpoint", ui, IconGen::breakpoint);
        icon(out, "continue", ui, IconGen::cont);
        icon(out, "add", ui, IconGen::add);
        icon(out, "duplicate", ui, IconGen::duplicate);
        icon(out, "delete", ui, IconGen::delete);
        icon(out, "up", ui, IconGen::up);
        icon(out, "down", ui, IconGen::down);
        icon(out, "table", ui, IconGen::table);
        icon(out, "text", ui, IconGen::text);
        icon(out, "learn", ui, IconGen::learn);
        icon(out, "check", ui, IconGen::check);
        icon(out, "target", ui, IconGen::target);
        icon(out, "badge", ui, IconGen::badge);
        icon(out, "lock", ui, IconGen::lock);
        icon(out, "hand", ui, IconGen::hand);
        icon(out, "fault", ui, IconGen::fault);
        icon(out, "probe", ui, IconGen::probe);
        int[] app = {16, 20, 24, 32, 40, 48, 64, 128, 256};
        List<byte[]> ico = new ArrayList<byte[]>();
        List<Integer> icoSizes = new ArrayList<Integer>();
        for (int s : app) {
            BufferedImage img = render(s, IconGen::app);
            ImageIO.write(img, "png", new File(out, "app_" + s + ".png"));
            if (s == 16 || s == 24 || s == 32 || s == 48 || s == 64 || s == 128 || s == 256) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                ImageIO.write(img, "png", b);
                ico.add(b.toByteArray());
                icoSizes.add(s);
            }
        }
        File icoFile = new File(args.length > 1 ? args[1] : "app.ico");
        writeIco(icoFile, ico, icoSizes);
        System.out.println("app icon written to " + icoFile.getCanonicalPath());
        System.out.println("icons written to " + out.getCanonicalPath());
    }

    static void icon(File dir, String name, int[] sizes, Painter p) throws IOException {
        for (int s : sizes) {
            ImageIO.write(render(s, p), "png", new File(dir, name + "_" + s + ".png"));
        }
    }

    /** Draws at 4x and scales down in steps for clean edges at small sizes. */
    static BufferedImage render(int size, Painter p) {
        int big = size * 4;
        BufferedImage img = new BufferedImage(big, big, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.scale(big / 24.0, big / 24.0);
        p.paint(g);
        g.dispose();
        BufferedImage cur = img;
        int w = big;
        while (w > size) {
            w = Math.max(size, w / 2);
            BufferedImage next = new BufferedImage(w, w, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = next.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.drawImage(cur, 0, 0, w, w, null);
            g2.dispose();
            cur = next;
        }
        return cur;
    }

    static BasicStroke stroke(float w) {
        return new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    static GeneralPath poly(double... xy) {
        GeneralPath p = new GeneralPath();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        return p;
    }

    // ------------------------------------------------------------ icons

    static void open(Graphics2D g) {
        GeneralPath back = poly(3, 6.5, 3, 18.5, 19, 18.5, 19, 8.5, 11, 8.5, 9, 6, 4, 6);
        back.closePath();
        g.setColor(new Color(0x5A4A2A));
        g.fill(back);
        GeneralPath front = poly(3, 18.5, 6, 10.5, 22, 10.5, 19, 18.5);
        front.closePath();
        g.setColor(AMBER);
        g.fill(front);
        g.setStroke(stroke(1.4f));
        g.setColor(AMBER.darker());
        g.draw(front);
    }

    static void reload(Graphics2D g) {
        g.setColor(BLUE);
        g.setStroke(stroke(2.2f));
        g.draw(new Arc2D.Double(4.5, 4.5, 15, 15, 60, 290, Arc2D.OPEN));
        g.fill(poly(19.5, 2.5, 20.5, 10, 13.5, 7.5));
    }

    static void run(Graphics2D g) {
        g.setColor(GREEN);
        g.fill(new Ellipse2D.Double(2, 2, 20, 20));
        g.setColor(DARK);
        GeneralPath t = poly(9.5, 7, 17.5, 12, 9.5, 17);
        t.closePath();
        g.fill(t);
    }

    static void first(Graphics2D g) {
        g.setColor(FG);
        g.fill(new RoundRectangle2D.Double(5, 5.5, 2.6, 13, 1.2, 1.2));
        GeneralPath t = poly(19, 5.5, 9.5, 12, 19, 18.5);
        t.closePath();
        g.fill(t);
    }

    static void back(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2.8f));
        g.draw(poly(15, 5, 8, 12, 15, 19));
    }

    static void step(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2.8f));
        g.draw(poly(9, 5, 16, 12, 9, 19));
    }

    static void play(Graphics2D g) {
        g.setColor(GREEN);
        GeneralPath t = poly(7, 4.5, 19.5, 12, 7, 19.5);
        t.closePath();
        g.setStroke(stroke(1.5f));
        g.fill(t);
        g.draw(t);
    }

    static void pause(Graphics2D g) {
        g.setColor(YELLOW);
        g.fill(new RoundRectangle2D.Double(6, 5, 4, 14, 1.5, 1.5));
        g.fill(new RoundRectangle2D.Double(14, 5, 4, 14, 1.5, 1.5));
    }

    static void last(Graphics2D g) {
        g.setColor(FG);
        GeneralPath t = poly(5, 5.5, 14.5, 12, 5, 18.5);
        t.closePath();
        g.fill(t);
        g.fill(new RoundRectangle2D.Double(16.4, 5.5, 2.6, 13, 1.2, 1.2));
    }

    static void fit(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2f));
        g.draw(poly(4, 9, 4, 4, 9, 4));
        g.draw(poly(15, 4, 20, 4, 20, 9));
        g.draw(poly(20, 15, 20, 20, 15, 20));
        g.draw(poly(9, 20, 4, 20, 4, 15));
        g.setColor(YELLOW);
        g.setStroke(stroke(1.6f));
        g.draw(poly(7, 15, 9.5, 15, 9.5, 9, 14.5, 9, 14.5, 15, 17, 15));
    }

    static void export(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2f));
        g.draw(poly(4, 14, 4, 20, 20, 20, 20, 14));
        g.setColor(BLUE);
        g.setStroke(stroke(2.2f));
        g.draw(new Line2D.Double(12, 3.5, 12, 14.5));
        g.draw(poly(7.5, 10.5, 12, 15, 16.5, 10.5));
    }

    /** A recorded square wave, with an arrow bringing it in. */
    static void importCapture(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(1.8f));
        g.draw(new java.awt.geom.RoundRectangle2D.Double(8.5, 4, 12.5, 16, 3, 3));
        g.setColor(GREEN);
        g.setStroke(stroke(1.8f));
        g.draw(poly(10.5, 15.5, 12.5, 15.5, 12.5, 8.5, 15.5, 8.5, 15.5, 15.5, 17.5, 15.5, 17.5, 8.5, 19, 8.5));
        g.setColor(BLUE);
        g.setStroke(stroke(2.2f));
        g.draw(new Line2D.Double(2.5, 12, 9.5, 12));
        g.draw(poly(6.5, 8.5, 10, 12, 6.5, 15.5));
    }

    static void speed(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2f));
        g.draw(new Arc2D.Double(3, 5, 18, 18, 0, 180, Arc2D.OPEN));
        g.setStroke(stroke(1.4f));
        for (int a = 0; a <= 180; a += 45) {
            double r = Math.toRadians(a);
            g.draw(new Line2D.Double(12 + 7 * Math.cos(r), 14 - 7 * Math.sin(r),
                    12 + 9 * Math.cos(r), 14 - 9 * Math.sin(r)));
        }
        g.setColor(YELLOW);
        g.setStroke(stroke(2.2f));
        g.draw(new Line2D.Double(12, 14, 17, 8.5));
        g.fill(new Ellipse2D.Double(10, 12, 4, 4));
    }

    static void send(Graphics2D g) {
        GeneralPath p = poly(3, 11, 21, 3.5, 14, 21, 11, 13.5);
        p.closePath();
        g.setColor(BLUE);
        g.fill(p);
        g.setColor(new Color(0x2B6E8F));
        g.fill(poly(11, 13.5, 21, 3.5, 13, 17));
    }

    static void definition(Graphics2D g) {
        GeneralPath page = poly(5, 2.5, 14.5, 2.5, 19.5, 7.5, 19.5, 21.5, 5, 21.5);
        page.closePath();
        g.setColor(new Color(0x2D333B));
        g.fill(page);
        g.setColor(FG);
        g.setStroke(stroke(1.4f));
        g.draw(page);
        g.draw(poly(14.5, 2.5, 14.5, 7.5, 19.5, 7.5));
        g.setColor(YELLOW);
        g.setStroke(stroke(1.6f));
        g.draw(poly(10.5, 10, 9, 10, 8.5, 10.5, 8.5, 13, 7.5, 14, 8.5, 15, 8.5, 17.5, 9, 18, 10.5, 18));
        g.draw(poly(14, 10, 15.5, 10, 16, 10.5, 16, 13, 17, 14, 16, 15, 16, 17.5, 15.5, 18, 14, 18));
    }

    static void about(Graphics2D g) {
        g.setColor(BLUE);
        g.setStroke(stroke(2f));
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        g.fill(new Ellipse2D.Double(10.6, 6.3, 2.8, 2.8));
        g.setStroke(stroke(2.6f));
        g.draw(new Line2D.Double(12, 11.5, 12, 17));
    }

    static void error(Graphics2D g) {
        g.setColor(RED);
        g.fill(new Ellipse2D.Double(2, 2, 20, 20));
        g.setColor(DARK);
        g.setStroke(stroke(2.8f));
        g.draw(new Line2D.Double(12, 6.5, 12, 13));
        g.fill(new Ellipse2D.Double(10.4, 15.4, 3.2, 3.2));
    }

    static void warning(Graphics2D g) {
        GeneralPath t = poly(12, 2.5, 22, 20.5, 2, 20.5);
        t.closePath();
        g.setColor(AMBER);
        g.setStroke(stroke(1.6f));
        g.fill(t);
        g.draw(t);
        g.setColor(DARK);
        g.setStroke(stroke(2.6f));
        g.draw(new Line2D.Double(12, 8.5, 12, 13.5));
        g.fill(new Ellipse2D.Double(10.5, 15.5, 3, 3));
    }

    static void breakpoint(Graphics2D g) {
        g.setColor(RED);
        g.fill(new Ellipse2D.Double(4, 4, 16, 16));
        g.setColor(new Color(255, 255, 255, 90));
        g.fill(new Ellipse2D.Double(7.5, 6.5, 5, 4));
    }

    /** Run to the next breakpoint: play triangle that stops at a red dot. */
    static void cont(Graphics2D g) {
        g.setColor(GREEN);
        GeneralPath t = poly(3, 5, 13, 12, 3, 19);
        t.closePath();
        g.fill(t);
        g.setColor(RED);
        g.fill(new Ellipse2D.Double(13.5, 7, 10, 10));
    }

    static void add(Graphics2D g) {
        g.setColor(GREEN);
        g.setStroke(stroke(2.6f));
        g.draw(new Line2D.Double(12, 5, 12, 19));
        g.draw(new Line2D.Double(5, 12, 19, 12));
    }

    /** Hand-drive: a square-wave step drawn by a pointing finger. */
    static void hand(Graphics2D g) {
        g.setColor(YELLOW);
        g.setStroke(stroke(2f));
        g.draw(poly(2, 9, 6, 9, 6, 3, 11, 3, 11, 9));
        g.setColor(FG);
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        p.moveTo(13, 22);
        p.lineTo(11, 16);
        p.lineTo(13, 15);
        p.lineTo(14.5, 17);
        p.lineTo(14.5, 8.5);
        p.quadTo(16, 7, 17.5, 8.5);
        p.lineTo(17.5, 13);
        p.lineTo(21, 14);
        p.quadTo(22.5, 15, 22, 17);
        p.lineTo(21, 22);
        p.closePath();
        g.fill(p);
    }

    /** Fault: a lightning bolt over a broken line. */
    static void fault(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2f));
        g.draw(new Line2D.Double(2, 18, 8, 18));
        g.draw(new Line2D.Double(16, 18, 22, 18));
        g.setColor(AMBER);
        g.fill(poly(13, 2, 6, 13, 11, 13, 9, 22, 18, 9, 13, 9, 15, 2));
    }

    /** Probe: a logic-analyzer probe with sample ticks. */
    static void probe(Graphics2D g) {
        g.setColor(BLUE);
        g.setStroke(stroke(2f));
        g.draw(poly(2, 14, 6, 14, 6, 6, 12, 6, 12, 14, 14, 14));
        g.setColor(FG);
        for (int x = 3; x <= 13; x += 3) {
            g.fill(new Ellipse2D.Double(x - 1, 19, 2.2, 2.2));
        }
        g.setColor(YELLOW);
        g.setStroke(stroke(2.4f));
        g.draw(new Line2D.Double(15, 21, 21, 4));
        g.fill(new Ellipse2D.Double(19, 2, 4, 4));
    }

    static void duplicate(Graphics2D g) {
        g.setStroke(stroke(1.8f));
        g.setColor(MUTED);
        g.draw(new RoundRectangle2D.Double(3.5, 3.5, 12, 12, 3, 3));
        g.setColor(new Color(0x2D333B));
        g.fill(new RoundRectangle2D.Double(8.5, 8.5, 12, 12, 3, 3));
        g.setColor(FG);
        g.draw(new RoundRectangle2D.Double(8.5, 8.5, 12, 12, 3, 3));
    }

    static void delete(Graphics2D g) {
        g.setColor(RED);
        g.setStroke(stroke(2.6f));
        g.draw(new Line2D.Double(6, 6, 18, 18));
        g.draw(new Line2D.Double(18, 6, 6, 18));
    }

    static void up(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2.6f));
        g.draw(poly(5, 15, 12, 8, 19, 15));
    }

    static void down(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2.6f));
        g.draw(poly(5, 9, 12, 16, 19, 9));
    }

    static void table(Graphics2D g) {
        g.setColor(new Color(0x2D333B));
        g.fill(new RoundRectangle2D.Double(3, 4, 18, 16, 3, 3));
        g.setColor(BLUE);
        g.fill(new RoundRectangle2D.Double(3, 4, 18, 5, 3, 3));
        g.setColor(FG);
        g.setStroke(stroke(1.4f));
        g.draw(new RoundRectangle2D.Double(3, 4, 18, 16, 3, 3));
        g.draw(new Line2D.Double(3, 14.5, 21, 14.5));
        g.draw(new Line2D.Double(9, 9, 9, 20));
        g.draw(new Line2D.Double(15, 9, 15, 20));
    }

    static void text(Graphics2D g) {
        g.setColor(FG);
        g.setStroke(stroke(2f));
        g.draw(new Line2D.Double(4, 6, 20, 6));
        g.draw(new Line2D.Double(4, 10.5, 16, 10.5));
        g.draw(new Line2D.Double(4, 15, 20, 15));
        g.setColor(YELLOW);
        g.draw(new Line2D.Double(4, 19.5, 12, 19.5));
    }

    /** Learn: a trophy cup. */
    static void learn(Graphics2D g) {
        g.setColor(YELLOW);
        GeneralPath cup = new GeneralPath();
        cup.moveTo(6, 3.5);
        cup.lineTo(18, 3.5);
        cup.lineTo(17.5, 9);
        cup.curveTo(17, 13, 14.5, 14.5, 12, 14.5);
        cup.curveTo(9.5, 14.5, 7, 13, 6.5, 9);
        cup.closePath();
        g.fill(cup);
        g.setStroke(stroke(1.8f));
        g.draw(new Arc2D.Double(2.5, 4.5, 6, 6, 90, 180, Arc2D.OPEN));
        g.draw(new Arc2D.Double(15.5, 4.5, 6, 6, 270, 180, Arc2D.OPEN));
        g.fill(new RoundRectangle2D.Double(10.5, 14, 3, 4, 1, 1));
        g.fill(new RoundRectangle2D.Double(7, 18, 10, 3, 1.5, 1.5));
        g.setColor(new Color(255, 255, 255, 120));
        g.fill(new Ellipse2D.Double(8.5, 5.5, 2.5, 4));
    }

    static void check(Graphics2D g) {
        g.setColor(GREEN);
        g.fill(new Ellipse2D.Double(2, 2, 20, 20));
        g.setColor(DARK);
        g.setStroke(stroke(2.8f));
        g.draw(poly(7, 12.5, 10.5, 16, 17, 8.5));
    }

    static void target(Graphics2D g) {
        g.setStroke(stroke(2f));
        g.setColor(YELLOW);
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        g.draw(new Ellipse2D.Double(7.5, 7.5, 9, 9));
        g.fill(new Ellipse2D.Double(10.5, 10.5, 3, 3));
    }

    /** Badge: a rosette with ribbons. */
    static void badge(Graphics2D g) {
        g.setColor(RED);
        g.fill(poly(7, 13, 4, 22, 8, 20, 10, 23, 12, 15));
        g.setColor(BLUE);
        g.fill(poly(17, 13, 20, 22, 16, 20, 14, 23, 12, 15));
        GeneralPath seal = new GeneralPath();
        for (int k = 0; k < 24; k++) {
            double r = k % 2 == 0 ? 8.5 : 7.2;
            double a = k * Math.PI / 12;
            double x = 12 + r * Math.cos(a);
            double y = 9.5 + r * Math.sin(a);
            if (k == 0) {
                seal.moveTo(x, y);
            } else {
                seal.lineTo(x, y);
            }
        }
        seal.closePath();
        g.setColor(YELLOW);
        g.fill(seal);
        g.setColor(DARK);
        g.setStroke(stroke(1.6f));
        g.draw(poly(9, 9.5, 11, 11.5, 15, 7.5));
    }

    static void lock(Graphics2D g) {
        g.setColor(MUTED);
        g.setStroke(stroke(2.2f));
        g.draw(new Arc2D.Double(7.5, 3.5, 9, 10, 0, 180, Arc2D.OPEN));
        g.draw(new Line2D.Double(7.5, 8.5, 7.5, 11));
        g.draw(new Line2D.Double(16.5, 8.5, 16.5, 11));
        g.fill(new RoundRectangle2D.Double(5, 10.5, 14, 10.5, 3, 3));
        g.setColor(DARK);
        g.fill(new Ellipse2D.Double(10.5, 13.5, 3, 3));
    }

    /** App icon: a square-wave pulse train with a sample dot, on the scope background. */
    static void app(Graphics2D g) {
        g.setColor(DARK);
        g.fill(new RoundRectangle2D.Double(0.5, 0.5, 23, 23, 6, 6));
        g.setColor(new Color(0x3A414B));
        g.setStroke(new BasicStroke(0.5f));
        g.draw(new RoundRectangle2D.Double(0.75, 0.75, 22.5, 22.5, 6, 6));
        g.setColor(new Color(0x2A2F37));
        g.setStroke(new BasicStroke(0.4f));
        for (int x = 6; x < 24; x += 6) {
            g.draw(new Line2D.Double(x, 3, x, 21));
        }
        // clock-like trace
        g.setColor(new Color(0x8B949E));
        g.setStroke(stroke(1.3f));
        g.draw(poly(3, 18, 5, 18, 5, 14.5, 8, 14.5, 8, 18, 11, 18, 11, 14.5, 14, 14.5, 14, 18, 17, 18,
                17, 14.5, 20, 14.5, 20, 18, 21, 18));
        // data trace
        g.setColor(YELLOW);
        g.setStroke(stroke(2f));
        g.draw(poly(3, 6, 6.5, 6, 6.5, 11, 12.5, 11, 12.5, 6, 18.5, 6, 18.5, 11, 21, 11));
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(14.2, 4.7, 2.6, 2.6));
    }

    // ------------------------------------------------------------ .ico with PNG entries (Windows Vista+)

    static void writeIco(File f, List<byte[]> pngs, List<Integer> sizes) throws IOException {
        DataOutputStream o = new DataOutputStream(new FileOutputStream(f));
        try {
            o.write(le16(0));
            o.write(le16(1));
            o.write(le16(pngs.size()));
            int offset = 6 + 16 * pngs.size();
            for (int i = 0; i < pngs.size(); i++) {
                int s = sizes.get(i);
                o.writeByte(s >= 256 ? 0 : s);
                o.writeByte(s >= 256 ? 0 : s);
                o.writeByte(0);
                o.writeByte(0);
                o.write(le16(1));
                o.write(le16(32));
                o.write(le32(pngs.get(i).length));
                o.write(le32(offset));
                offset += pngs.get(i).length;
            }
            for (byte[] p : pngs) {
                o.write(p);
            }
        } finally {
            o.close();
        }
    }

    static byte[] le16(int v) {
        return new byte[]{(byte) v, (byte) (v >> 8)};
    }

    static byte[] le32(int v) {
        return new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)};
    }
}
