/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.io;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import protocollab.engine.Signal;

/**
 * Reads logic analyzer recordings:
 * <ul>
 * <li>VCD (Value Change Dump, IEEE 1364): PulseView/sigrok, Saleae, GTKWave, Verilog simulators,
 * and Protocol Lab's own VCD export. Vectors are split into one channel per bit.</li>
 * <li>CSV with a time column (Saleae Logic 1 and 2, Protocol Lab's "wire levels" export): one row
 * per change or per sample, time in seconds unless the header says otherwise.</li>
 * <li>CSV without a time column (sigrok/PulseView): one row per sample; the sample rate comes from
 * a "; Samplerate: 1 MHz" comment, or the caller gives it.</li>
 * </ul>
 * Columns holding voltages instead of 0/1 are turned into levels at the middle between their lowest
 * and highest value, with a little hysteresis.
 */
public final class CaptureReader {

    /** Thrown with a message meant for the user. */
    public static final class CaptureException extends Exception {

        private static final long serialVersionUID = 1L;

        public CaptureException(String msg) {
            super(msg);
        }
    }

    /** Opens a file again for a second pass (CSV files are read twice: once to scan, once to build). */
    public interface Source {

        Reader open() throws IOException;
    }

    private CaptureReader() {
    }

    /** Reads a file; sampleNsIfUnknown is used for CSV files with no time column and no sample rate (0 = refuse). */
    public static Capture read(final File f, long sampleNsIfUnknown) throws IOException, CaptureException {
        Source src = new Source() {
            @Override
            public Reader open() throws IOException {
                return new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8);
            }
        };
        return read(f.getName(), src, sampleNsIfUnknown);
    }

    public static Capture readText(String name, final String text, long sampleNsIfUnknown) throws CaptureException {
        try {
            return read(name, new Source() {
                @Override
                public Reader open() {
                    return new StringReader(text);
                }
            }, sampleNsIfUnknown);
        } catch (IOException e) {
            throw new CaptureException(e.getMessage());
        }
    }

    public static Capture read(String name, Source src, long sampleNsIfUnknown) throws IOException, CaptureException {
        String first = firstContent(src);
        boolean vcd = name.toLowerCase(Locale.ROOT).endsWith(".vcd") || first.startsWith("$");
        Capture c = vcd ? readVcd(name, src) : readCsv(name, src, sampleNsIfUnknown);
        if (c.channels.isEmpty()) {
            throw new CaptureException("No channels found in " + name + ".");
        }
        return c;
    }

    private static String firstContent(Source src) throws IOException {
        BufferedReader r = new BufferedReader(src.open());
        try {
            String l;
            while ((l = r.readLine()) != null) {
                l = l.trim();
                if (l.startsWith("﻿")) {
                    l = l.substring(1);
                }
                if (!l.isEmpty()) {
                    return l;
                }
            }
            return "";
        } finally {
            r.close();
        }
    }

    // ------------------------------------------------------------ VCD

    private static final class VcdVar {
        final String name;
        final int width;
        final int[] channel;

        VcdVar(String name, int width) {
            this.name = name;
            this.width = width;
            this.channel = new int[width];
        }
    }

    private static Capture readVcd(String name, Source src) throws IOException, CaptureException {
        Capture cap = new Capture(name, "VCD");
        Tokens tk = new Tokens(src.open());
        try {
            double scaleNs = 1; // ns per VCD time unit
            Map<String, VcdVar> vars = new HashMap<String, VcdVar>();
            List<String> scope = new ArrayList<String>();
            List<int[]> pendingFirst = new ArrayList<int[]>();
            // header
            String t;
            boolean defsDone = false;
            while (!defsDone && (t = tk.next()) != null) {
                if (t.equals("$timescale")) {
                    StringBuilder sb = new StringBuilder();
                    String x;
                    while ((x = tk.next()) != null && !x.equals("$end")) {
                        sb.append(x);
                    }
                    scaleNs = timescale(sb.toString());
                } else if (t.equals("$scope")) {
                    tk.next(); // kind
                    String s = tk.next();
                    scope.add(s == null ? "" : s);
                    skipToEnd(tk);
                } else if (t.equals("$upscope")) {
                    if (!scope.isEmpty()) {
                        scope.remove(scope.size() - 1);
                    }
                    skipToEnd(tk);
                } else if (t.equals("$var")) {
                    List<String> parts = new ArrayList<String>();
                    String x;
                    while ((x = tk.next()) != null && !x.equals("$end")) {
                        parts.add(x);
                    }
                    if (parts.size() < 4) {
                        throw new CaptureException("A $var line in " + name + " is incomplete.");
                    }
                    String type = parts.get(0);
                    int width;
                    try {
                        width = Integer.parseInt(parts.get(1));
                    } catch (NumberFormatException e) {
                        throw new CaptureException("A $var in " + name + " has no width: " + parts);
                    }
                    if (type.equals("real") || type.equals("event") || type.equals("string") || width < 1 || width > 64) {
                        cap.notes.add("Skipped " + type + " variable " + parts.get(3));
                        continue;
                    }
                    String id = parts.get(2);
                    String vname = parts.get(3);
                    if (parts.size() > 4 && parts.get(4).startsWith("[")) {
                        vname += parts.get(4);
                    }
                    if (vars.containsKey(id)) {
                        continue; // the same wire seen from another scope
                    }
                    VcdVar v = new VcdVar(vname, width);
                    for (int b = 0; b < width; b++) {
                        String cname = width == 1 ? vname : vname + "[" + (width - 1 - b) + "]";
                        cname = unique(cap, cname, scope);
                        cap.channels.add(new Capture.Channel(cname, new Signal(cname, 1)));
                        v.channel[b] = cap.channels.size() - 1;
                        pendingFirst.add(new int[]{cap.channels.size() - 1});
                    }
                    vars.put(id, v);
                } else if (t.equals("$enddefinitions")) {
                    skipToEnd(tk);
                    defsDone = true;
                } else if (t.startsWith("$")) {
                    skipToEnd(tk);
                }
            }
            if (vars.isEmpty()) {
                throw new CaptureException("No 1-bit wires ($var) found in " + name + ".");
            }
            // values
            boolean[] seen = new boolean[cap.channels.size()];
            long now = 0;
            long first = Long.MIN_VALUE;
            long last = 0;
            List<long[]> changes = new ArrayList<long[]>(); // time units, channel, level
            while ((t = tk.next()) != null) {
                char c0 = t.charAt(0);
                if (c0 == '#') {
                    try {
                        now = Long.parseLong(t.substring(1));
                    } catch (NumberFormatException e) {
                        throw new CaptureException("Bad time stamp " + t + " in " + name + ".");
                    }
                    if (first == Long.MIN_VALUE) {
                        first = now;
                    }
                    last = Math.max(last, now);
                } else if (c0 == '$') {
                    // $dumpvars / $dumpon / $end around initial values: values inside count normally
                    if (t.equals("$comment")) {
                        skipToEnd(tk);
                    }
                } else if (c0 == 'b' || c0 == 'B') {
                    String id = tk.next();
                    VcdVar v = id == null ? null : vars.get(id);
                    if (v == null) {
                        continue;
                    }
                    String bits = t.substring(1);
                    for (int b = 0; b < v.width; b++) {
                        // left-extend with 0 (or x/z if the first given bit is x/z), as VCD says
                        int from = v.width - b - 1;
                        int pos = bits.length() - 1 - from;
                        char ch = pos >= 0 ? bits.charAt(pos)
                                : (bits.length() > 0 && "xXzZ".indexOf(bits.charAt(0)) >= 0 ? bits.charAt(0) : '0');
                        changes.add(new long[]{now, v.channel[b], level(ch)});
                    }
                } else if (c0 == 'r' || c0 == 'R' || c0 == 's' || c0 == 'S') {
                    tk.next(); // real / string values: not wires
                } else if ("01xXzZuUwWlLhH-".indexOf(c0) >= 0) {
                    String id = t.length() > 1 ? t.substring(1) : tk.next();
                    VcdVar v = id == null ? null : vars.get(id);
                    if (v == null) {
                        continue;
                    }
                    changes.add(new long[]{now, v.channel[v.width - 1], level(c0)});
                }
            }
            if (first == Long.MIN_VALUE) {
                first = 0;
            }
            // build: times from the first time stamp; x keeps the previous level, z reads as 1 (pulled up)
            int[] lvl = new int[cap.channels.size()];
            java.util.Arrays.fill(lvl, -1);
            List<Capture.Channel> chs = cap.channels;
            for (long[] ch : changes) {
                int i = (int) ch[1];
                int l = (int) ch[2];
                long tns = Math.round((ch[0] - first) * scaleNs);
                if (l < 0) {
                    continue; // x: unknown, keep what it was
                }
                Signal s = chs.get(i).signal;
                if (!seen[i]) {
                    seen[i] = true;
                    if (tns > 0) {
                        // its first level holds from the start
                        replaceInitial(chs, i, l);
                    } else {
                        replaceInitial(chs, i, l);
                        lvl[i] = l;
                        continue;
                    }
                }
                chs.get(i).signal.set(Math.max(tns, s.lastTime()), l);
                lvl[i] = l;
            }
            cap.endNs = Math.max(1, Math.round((last - first) * scaleNs));
            for (Capture.Channel ch : chs) {
                if (ch.signal.lastTime() >= cap.endNs) {
                    cap.endNs = ch.signal.lastTime() + 1;
                }
            }
            if (scaleNs >= 1) {
                cap.sampleNs = 0;
            }
            return cap;
        } finally {
            tk.close();
        }
    }

    /** Replaces a channel's (still empty) signal with one starting at the given level. */
    private static void replaceInitial(List<Capture.Channel> chs, int i, int level) {
        Capture.Channel old = chs.get(i);
        if (old.signal.size() == 1) {
            chs.set(i, new Capture.Channel(old.name, new Signal(old.name, level)));
        }
    }

    private static int level(char c) {
        switch (c) {
            case '0':
            case 'l':
            case 'L':
                return 0;
            case '1':
            case 'h':
            case 'H':
            case 'z':
            case 'Z':
                return 1;
            default:
                return -1;
        }
    }

    private static String unique(Capture cap, String name, List<String> scope) {
        if (cap.channel(name) == null) {
            return name;
        }
        String withScope = scope.isEmpty() ? name : scope.get(scope.size() - 1) + "." + name;
        if (cap.channel(withScope) == null) {
            return withScope;
        }
        int k = 2;
        while (cap.channel(name + "_" + k) != null) {
            k++;
        }
        return name + "_" + k;
    }

    /** "1ns", "10 us", "1 ps" -> nanoseconds per unit. */
    static double timescale(String s) throws CaptureException {
        s = s.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        int i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i))) {
            i++;
        }
        double n = i == 0 ? 1 : Double.parseDouble(s.substring(0, i));
        String u = s.substring(i);
        double unit;
        if (u.equals("s")) {
            unit = 1e9;
        } else if (u.equals("ms")) {
            unit = 1e6;
        } else if (u.equals("us")) {
            unit = 1e3;
        } else if (u.equals("ns")) {
            unit = 1;
        } else if (u.equals("ps")) {
            unit = 1e-3;
        } else if (u.equals("fs")) {
            unit = 1e-6;
        } else {
            throw new CaptureException("Unknown $timescale \"" + s + "\".");
        }
        return n * unit;
    }

    private static void skipToEnd(Tokens tk) throws IOException {
        String x;
        while ((x = tk.next()) != null && !x.equals("$end")) {
            // skip
        }
    }

    /** Whitespace-separated tokens, read as a stream (VCD files can be large). */
    private static final class Tokens {
        private final BufferedReader r;
        private String line = "";
        private int pos;

        Tokens(Reader in) {
            r = new BufferedReader(in, 1 << 16);
        }

        String next() throws IOException {
            while (true) {
                while (pos < line.length() && Character.isWhitespace(line.charAt(pos))) {
                    pos++;
                }
                if (pos < line.length()) {
                    int s = pos;
                    while (pos < line.length() && !Character.isWhitespace(line.charAt(pos))) {
                        pos++;
                    }
                    return line.substring(s, pos);
                }
                line = r.readLine();
                pos = 0;
                if (line == null) {
                    return null;
                }
            }
        }

        void close() throws IOException {
            r.close();
        }
    }

    // ------------------------------------------------------------ CSV

    private static Capture readCsv(String name, Source src, long sampleNsIfUnknown) throws IOException, CaptureException {
        // pass 1: comments, header, delimiter, which columns are logic or voltages
        BufferedReader r = new BufferedReader(src.open(), 1 << 16);
        List<String> comments = new ArrayList<String>();
        String[] header = null;
        char delim = ',';
        int rows = 0;
        double[] min = null;
        double[] max = null;
        boolean[] logic = null;
        try {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("﻿")) {
                    l = l.substring(1);
                }
                String tl = l.trim();
                if (tl.isEmpty()) {
                    continue;
                }
                if (tl.startsWith(";") || tl.startsWith("#") || tl.startsWith("//")) {
                    comments.add(tl.replaceFirst("^(;|#|//)\\s*", ""));
                    continue;
                }
                if (header == null) {
                    delim = tl.indexOf('\t') >= 0 ? '\t' : tl.indexOf(',') >= 0 ? ',' : tl.indexOf(';') >= 0 ? ';' : ',';
                    String[] cells = split(tl, delim);
                    if (isNumberRow(cells)) {
                        header = new String[cells.length];
                        for (int i = 0; i < cells.length; i++) {
                            header[i] = "D" + i;
                        }
                    } else {
                        header = cells;
                        continue;
                    }
                }
                String[] cells = split(tl, delim);
                if (min == null) {
                    min = new double[header.length];
                    max = new double[header.length];
                    logic = new boolean[header.length];
                    java.util.Arrays.fill(min, Double.MAX_VALUE);
                    java.util.Arrays.fill(max, -Double.MAX_VALUE);
                    java.util.Arrays.fill(logic, true);
                }
                for (int i = 0; i < Math.min(cells.length, header.length); i++) {
                    double v = number(cells[i]);
                    if (Double.isNaN(v)) {
                        continue;
                    }
                    min[i] = Math.min(min[i], v);
                    max[i] = Math.max(max[i], v);
                    if (v != 0 && v != 1) {
                        logic[i] = false;
                    }
                }
                rows++;
            }
        } finally {
            r.close();
        }
        if (header == null || rows == 0) {
            throw new CaptureException(name + " has no data rows.");
        }
        // which column is the time
        int timeCol = -1;
        double timeScale = 1e9; // ns per unit; seconds by default
        for (int i = 0; i < header.length; i++) {
            String h = header[i].toLowerCase(Locale.ROOT);
            if (h.startsWith("time") || h.equals("t") || h.startsWith("timestamp")) {
                timeCol = i;
                if (h.contains("[ms]") || h.contains("(ms)")) {
                    timeScale = 1e6;
                } else if (h.contains("[us]") || h.contains("(us)") || h.contains("µs")) {
                    timeScale = 1e3;
                } else if (h.contains("[ns]") || h.contains("(ns)")) {
                    timeScale = 1;
                }
                break;
            }
        }
        // sample rate from sigrok-style comments
        long sampleNs = 0;
        String fmt = "CSV";
        for (String c : comments) {
            String lc = c.toLowerCase(Locale.ROOT);
            if (lc.contains("sigrok") || lc.contains("pulseview")) {
                fmt = "sigrok CSV";
            }
            if (lc.startsWith("samplerate") || lc.startsWith("sample rate")) {
                double hz = rate(c.substring(c.indexOf(':') + 1));
                if (hz > 0) {
                    sampleNs = Math.max(1, Math.round(1e9 / hz));
                }
            }
        }
        if (header.length > 0 && header[0].toLowerCase(Locale.ROOT).startsWith("time [s]")) {
            fmt = "Saleae CSV";
        }
        if (timeCol < 0 && sampleNs == 0) {
            if (sampleNsIfUnknown <= 0) {
                throw new CaptureException(name + " has no time column and no sample rate. "
                        + "Say how often it was sampled, or export it again with a time column.");
            }
            sampleNs = sampleNsIfUnknown;
        }
        if (timeCol < 0 && "CSV".equals(fmt)) {
            fmt = "sigrok CSV";
        }
        Capture cap = new Capture(name, fmt);
        cap.sampleNs = timeCol < 0 ? sampleNs : 0;
        int[] colToCh = new int[header.length];
        double[] thr = new double[header.length];
        java.util.Arrays.fill(colToCh, -1);
        for (int i = 0; i < header.length; i++) {
            if (i == timeCol) {
                continue;
            }
            if (min[i] == Double.MAX_VALUE) {
                cap.notes.add("Skipped column \"" + header[i] + "\": no numbers in it");
                continue;
            }
            String cname = header[i].trim().isEmpty() ? "D" + i : header[i].trim();
            if (cap.channel(cname) != null) {
                cname = cname + "_" + i;
            }
            Capture.Channel ch = new Capture.Channel(cname, new Signal(cname, 1));
            if (!logic[i]) {
                if (max[i] - min[i] < 1e-9) {
                    cap.notes.add("Channel \"" + cname + "\" never changes");
                }
                thr[i] = (min[i] + max[i]) / 2;
                ch.threshold = thr[i];
            } else {
                thr[i] = Double.NaN;
            }
            cap.channels.add(ch);
            colToCh[i] = cap.channels.size() - 1;
        }
        // pass 2: levels
        r = new BufferedReader(src.open(), 1 << 16);
        boolean headerSeen = false;
        int[] lvl = new int[header.length];
        java.util.Arrays.fill(lvl, -1);
        double hyst[] = new double[header.length];
        for (int i = 0; i < header.length; i++) {
            hyst[i] = Double.isNaN(thr[i]) ? 0 : (max[i] - min[i]) * 0.05;
        }
        double t0 = Double.NaN;
        long row = 0;
        long lastNs = 0;
        try {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("﻿")) {
                    l = l.substring(1);
                }
                String tl = l.trim();
                if (tl.isEmpty() || tl.startsWith(";") || tl.startsWith("#") || tl.startsWith("//")) {
                    continue;
                }
                String[] cells = split(tl, delim);
                if (!headerSeen) {
                    headerSeen = true;
                    if (!isNumberRow(cells)) {
                        continue;
                    }
                }
                long tns;
                if (timeCol >= 0) {
                    double tv = timeCol < cells.length ? number(cells[timeCol]) : Double.NaN;
                    if (Double.isNaN(tv)) {
                        continue;
                    }
                    if (Double.isNaN(t0)) {
                        t0 = tv;
                    }
                    tns = Math.round((tv - t0) * timeScale);
                    if (tns < lastNs) {
                        throw new CaptureException("Time goes backwards in " + name + " near " + cells[timeCol] + ".");
                    }
                } else {
                    tns = row * sampleNs;
                }
                row++;
                lastNs = tns;
                for (int i = 0; i < Math.min(cells.length, header.length); i++) {
                    int ch = colToCh[i];
                    if (ch < 0) {
                        continue;
                    }
                    double v = number(cells[i]);
                    if (Double.isNaN(v)) {
                        continue;
                    }
                    int nl;
                    if (Double.isNaN(thr[i])) {
                        nl = v != 0 ? 1 : 0;
                    } else if (lvl[i] < 0) {
                        nl = v >= thr[i] ? 1 : 0;
                    } else {
                        nl = lvl[i] == 1 ? (v < thr[i] - hyst[i] ? 0 : 1) : (v > thr[i] + hyst[i] ? 1 : 0);
                    }
                    Capture.Channel c = cap.channels.get(ch);
                    if (lvl[i] < 0) {
                        cap.channels.set(ch, new Capture.Channel(c.name, new Signal(c.name, nl)));
                        cap.channels.get(ch).threshold = c.threshold;
                    } else if (nl != lvl[i]) {
                        c.signal.set(tns, nl);
                    }
                    lvl[i] = nl;
                }
            }
        } finally {
            r.close();
        }
        // the last row holds for one sample (or one gap between rows) more
        long tail = cap.sampleNs > 0 ? cap.sampleNs : 0;
        if (tail == 0) {
            long gap = 0;
            for (Capture.Channel c : cap.channels) {
                long sp = c.shortestPulse();
                if (sp > 0 && (gap == 0 || sp < gap)) {
                    gap = sp;
                }
            }
            tail = Math.max(1, gap);
        }
        cap.endNs = lastNs + tail;
        return cap;
    }

    private static boolean isNumberRow(String[] cells) {
        for (String c : cells) {
            if (!c.trim().isEmpty() && Double.isNaN(number(c))) {
                return false;
            }
        }
        return true;
    }

    private static String[] split(String line, char delim) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                q = !q;
            } else if (c == delim && !q) {
                out.add(sb.toString().trim());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        out.add(sb.toString().trim());
        return out.toArray(new String[0]);
    }

    /** A number, or NaN. Also reads true/false and high/low. */
    static double number(String s) {
        s = s.trim();
        if (s.isEmpty()) {
            return Double.NaN;
        }
        String l = s.toLowerCase(Locale.ROOT);
        if (l.equals("true") || l.equals("high") || l.equals("h")) {
            return 1;
        }
        if (l.equals("false") || l.equals("low") || l.equals("l")) {
            return 0;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** "1 MHz", "24MHz", "500 kHz", "1000000" -> Hz. */
    static double rate(String s) {
        s = s.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        double mul = 1;
        if (s.endsWith("ghz")) {
            mul = 1e9;
            s = s.substring(0, s.length() - 3);
        } else if (s.endsWith("mhz")) {
            mul = 1e6;
            s = s.substring(0, s.length() - 3);
        } else if (s.endsWith("khz")) {
            mul = 1e3;
            s = s.substring(0, s.length() - 3);
        } else if (s.endsWith("hz")) {
            s = s.substring(0, s.length() - 2);
        }
        try {
            return Double.parseDouble(s) * mul;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
