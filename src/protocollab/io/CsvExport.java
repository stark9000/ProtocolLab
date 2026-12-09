/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.io;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import protocollab.engine.Item;
import protocollab.engine.Signal;
import protocollab.engine.Simulation;

/**
 * CSV files for spreadsheets and other tools:
 * <ul>
 * <li>decoded frames: one row per frame and per part of it, like the table under the scope;</li>
 * <li>wire levels: one row per change, in the layout Saleae Logic uses ("Time [s]" then one column
 * per line), so it opens in a spreadsheet and imports back into Protocol Lab.</li>
 * </ul>
 */
public final class CsvExport {

    private CsvExport() {
    }

    public static String frames(List<Item> frames) {
        StringBuilder sb = new StringBuilder();
        sb.append("Frame,Start [s],End [s],Kind,Name,Value,Values,Error\r\n");
        for (Item f : frames) {
            row(sb, f, f);
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, Item it, Item frame) {
        sb.append(frame.frame + 1).append(',');
        sb.append(sec(it.t0)).append(',').append(sec(it.t1)).append(',');
        sb.append(it.kind.name().toLowerCase(Locale.ROOT)).append(',');
        sb.append(cell(it.name)).append(',');
        sb.append(cell(it.label)).append(',');
        StringBuilder vals = new StringBuilder();
        for (java.util.Map.Entry<String, Long> e : it.values.entrySet()) {
            if (vals.length() > 0) {
                vals.append(' ');
            }
            vals.append(e.getKey()).append('=').append(e.getValue());
        }
        sb.append(cell(vals.toString())).append(',');
        sb.append(cell(it.error == null ? "" : it.error)).append("\r\n");
        for (Item c : it.children) {
            if (c.kind != Item.Kind.BIT) {
                row(sb, c, frame);
            }
        }
    }

    /** The levels on the wire, one row per change (the receiver's view: after faults and sampling). */
    public static String wires(Simulation sim) {
        List<Signal> lines = sim.receiverLines();
        StringBuilder sb = new StringBuilder();
        sb.append("Time [s]");
        for (Signal s : lines) {
            sb.append(',').append(cell(baseName(s.name)));
        }
        sb.append("\r\n");
        int[] idx = new int[lines.size()];
        long t = 0;
        while (true) {
            sb.append(sec(t));
            for (int i = 0; i < lines.size(); i++) {
                Signal s = lines.get(i);
                while (idx[i] + 1 < s.size() && s.timeAt(idx[i] + 1) <= t) {
                    idx[i]++;
                }
                int l = s.levelAtIndex(idx[i]);
                sb.append(',').append(l == 0 ? '0' : '1');
            }
            sb.append("\r\n");
            long next = Long.MAX_VALUE;
            for (int i = 0; i < lines.size(); i++) {
                Signal s = lines.get(i);
                if (idx[i] + 1 < s.size()) {
                    next = Math.min(next, s.timeAt(idx[i] + 1));
                }
            }
            if (next == Long.MAX_VALUE) {
                break;
            }
            t = next;
        }
        // the final row holds the levels until the end of the run
        long end = Math.max(t + 1, sim.receiverEnd());
        sb.append(sec(end));
        for (int i = 0; i < lines.size(); i++) {
            int l = lines.get(i).levelAtIndex(lines.get(i).size() - 1);
            sb.append(',').append(l == 0 ? '0' : '1');
        }
        sb.append("\r\n");
        return sb.toString();
    }

    /** "master.SDA" -> "SDA" for views that carry a prefix. */
    private static String baseName(String n) {
        int d = n.lastIndexOf('.');
        return d >= 0 && d + 1 < n.length() ? n.substring(d + 1) : n;
    }

    static String sec(long ns) {
        return String.format(Locale.ROOT, "%.9f", ns / 1e9);
    }

    static String cell(String s) {
        if (s == null) {
            return "";
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return '"' + s.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + '"';
        }
        return s;
    }

    public static void write(String text, File f) throws IOException {
        Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8);
        try {
            w.write(text);
        } finally {
            w.close();
        }
    }
}
