/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.Electrical;

/**
 * Things that go wrong on a real bench, injected between the encoder and the receiver:
 * <ul>
 * <li>glitch: one line flips for a short time (a spike from a motor, a bad probe)</li>
 * <li>stuck: a line is held at 0 or 1 (a short, a dead chip holding SDA low)</li>
 * <li>noise: many short random glitches on a line</li>
 * <li>no pull-up: the pull-up resistor is missing, so open-drain lines float up slowly through leakage</li>
 * <li>clock error: the receiver's clock runs fast or slow (UART baud mismatch)</li>
 * </ul>
 * plus the logic analyzer's sample rate, which can be too slow to see short pulses.
 *
 * Order: encoder &rarr; {@link #applyWire} &rarr; electrical model (with {@link #electrical})
 * &rarr; {@link #applyReceiver} &rarr; decoder (on {@link Simulation#receiverLines()},
 * up to {@link Simulation#receiverEnd()}) &rarr; {@link #toWireTime}.
 */
public final class Faults {

    public enum Kind {
        GLITCH("Glitch"), STUCK("Stuck line"), NOISE("Noise"), NO_PULLUP("No pull-up"), CLOCK_ERROR("Receiver clock error");

        public final String label;

        Kind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }

        public static Kind parse(String s) {
            for (Kind k : values()) {
                if (k.name().equalsIgnoreCase(s.replace(' ', '_').replace('-', '_'))) {
                    return k;
                }
            }
            if ("nopullup".equalsIgnoreCase(s)) {
                return NO_PULLUP;
            }
            if ("clock".equalsIgnoreCase(s) || "clockerror".equalsIgnoreCase(s)) {
                return CLOCK_ERROR;
            }
            return null;
        }
    }

    /** Pull-up value used for a "missing" pull-up: only leakage and the probe pull the line up. */
    public static final double LEAKAGE_OHMS = 2e6;

    public static final class Fault {
        public Kind kind;
        /** Line name (glitch, stuck, noise). */
        public String line;
        /** Start time in ns. */
        public long at;
        /** Length in ns (glitch width, how long a line is stuck: 0 = to the end, noise pulse width). */
        public long width;
        /** Stuck level, 0 or 1. */
        public int level;
        /** Noise: number of pulses. Clock error: percent (+ fast, - slow). */
        public double amount;
        public long seed = 1;
        public boolean enabled = true;
        /** Lessons can hide a fault so the learner has to find it from the waveform. */
        public boolean hidden;

        public Fault(Kind kind) {
            this.kind = kind;
        }

        public Fault copy() {
            Fault f = new Fault(kind);
            f.line = line;
            f.at = at;
            f.width = width;
            f.level = level;
            f.amount = amount;
            f.seed = seed;
            f.enabled = enabled;
            f.hidden = hidden;
            return f;
        }

        public String describe() {
            switch (kind) {
                case GLITCH:
                    return "Glitch on " + line + " at " + ns(at) + " for " + ns(width);
                case STUCK:
                    return line + " stuck at " + level + " from " + ns(at) + (width > 0 ? " for " + ns(width) : " on");
                case NOISE:
                    return "Noise on " + line + ": " + (int) amount + " pulses of " + ns(width);
                case NO_PULLUP:
                    return "No pull-up resistor (open-drain lines float up through leakage)";
                default:
                    return "Receiver clock " + (amount >= 0 ? "+" : "") + trim(amount) + " % "
                            + (amount >= 0 ? "fast" : "slow");
            }
        }
    }

    public final List<Fault> list = new ArrayList<Fault>();
    /** Logic-analyzer sample period in ns, 0 = off (the receiver sees the wire exactly). */
    public long sampleNs;

    public Faults copy() {
        Faults f = new Faults();
        for (Fault x : list) {
            f.list.add(x.copy());
        }
        f.sampleNs = sampleNs;
        return f;
    }

    public boolean active() {
        if (sampleNs > 0) {
            return true;
        }
        for (Fault f : list) {
            if (f.enabled) {
                return true;
            }
        }
        return false;
    }

    public boolean has(Kind k) {
        for (Fault f : list) {
            if (f.enabled && f.kind == k) {
                return true;
            }
        }
        return false;
    }

    /** Electrical values with the faults that change them, or el itself when none do. */
    public Electrical electrical(Electrical el) {
        if (el == null || !has(Kind.NO_PULLUP)) {
            return el;
        }
        Electrical e = el.copy();
        e.pullupOhms = LEAKAGE_OHMS;
        return e;
    }

    /** Where the wire faults hit, worked out once so a closed-loop model (CAN) and the scope agree. */
    public static final class WireSpans {
        /** Per line index: {from, to, mode}; mode 0/1 = forced to that level, 2 = inverted. */
        public final java.util.Map<Integer, List<long[]>> byLine = new java.util.TreeMap<Integer, List<long[]>>();
        final List<Simulation.FaultMark> marks = new ArrayList<Simulation.FaultMark>();

        public boolean isEmpty() {
            return byLine.isEmpty();
        }

        /** The level of a line at time t after the faults, given the level it would have had. */
        public int levelAt(int line, long t, int level) {
            List<long[]> l = byLine.get(line);
            return l == null ? level : levelWith(level, l, t);
        }
    }

    /** Works out the fault spans for a wire that lasts until end (noise is spread over that time). */
    public WireSpans spans(ProtocolDef def, long end) {
        WireSpans w = new WireSpans();
        for (Fault f : list) {
            if (!f.enabled) {
                continue;
            }
            int li = f.line == null ? -1 : def.lineIndex(f.line);
            if (li < 0) {
                continue;
            }
            List<long[]> spans = new ArrayList<long[]>(); // {from, to, mode}; mode 0/1 = force, 2 = invert
            switch (f.kind) {
                case GLITCH:
                    spans.add(new long[]{f.at, f.at + Math.max(1, f.width), 2});
                    break;
                case STUCK: {
                    long to = f.width > 0 ? f.at + f.width : Long.MAX_VALUE;
                    spans.add(new long[]{f.at, to, f.level});
                    break;
                }
                case NOISE: {
                    Random r = new Random(f.seed * 7919 + li);
                    long e = Math.max(1, end);
                    int n = (int) Math.max(0, Math.min(10000, f.amount));
                    long wd = Math.max(1, f.width);
                    List<Long> starts = new ArrayList<Long>();
                    for (int k = 0; k < n; k++) {
                        starts.add((long) (r.nextDouble() * e));
                    }
                    java.util.Collections.sort(starts);
                    long last = -1;
                    for (long t : starts) {
                        if (t <= last) {
                            continue; // overlapping pulses merge
                        }
                        spans.add(new long[]{t, t + wd, 2});
                        last = t + wd;
                    }
                    break;
                }
                default:
                    break;
            }
            if (spans.isEmpty()) {
                continue;
            }
            List<long[]> all = w.byLine.get(li);
            if (all == null) {
                all = new ArrayList<long[]>();
                w.byLine.put(li, all);
            }
            all.addAll(spans);
            if (!f.hidden) { // a hidden fault gets no marks: the learner has to find it
                for (long[] sp : spans) {
                    w.marks.add(new Simulation.FaultMark(li, sp[0], sp[1],
                            f.kind == Kind.STUCK ? "stuck " + f.level : f.kind == Kind.NOISE ? "" : "glitch"));
                }
            }
        }
        return w;
    }

    /** Glitches, stuck lines and noise: changes sim.lines (the wire itself). */
    public void applyWire(Simulation sim) {
        applyWire(sim, spans(sim.def, sim.endTime));
    }

    /** Applies spans worked out earlier. */
    public static void applyWire(Simulation sim, WireSpans w) {
        for (java.util.Map.Entry<Integer, List<long[]>> e : w.byLine.entrySet()) {
            sim.lines.set(e.getKey(), rewrite(sim.lines.get(e.getKey()), e.getValue()));
        }
        for (Simulation.FaultMark m : w.marks) {
            long to = Math.min(m.to, Math.max(sim.endTime, m.from + 1));
            sim.faultMarks.add(new Simulation.FaultMark(m.line, m.from, to, m.label));
        }
    }

    /** True if a fault changes the wire itself (not only the receiver). */
    public boolean hasWireFault() {
        return has(Kind.GLITCH) || has(Kind.STUCK) || has(Kind.NOISE);
    }

    /** Receiver clock error and logic-analyzer sampling: fills sim.captured. Call after the electrical model. */
    public void applyReceiver(Simulation sim) {
        double pct = 0;
        for (Fault f : list) {
            if (f.enabled && f.kind == Kind.CLOCK_ERROR) {
                pct += f.amount;
            }
        }
        sim.clockScale = 1 + pct / 100.0;
        sim.sampleNs = sampleNs;
        sim.captured.clear();
        if (sampleNs <= 0 && pct == 0) {
            return;
        }
        for (Signal s : sim.analogLines()) {
            Signal c = s;
            if (sampleNs > 0) {
                c = sample(c, sampleNs, sim.endTime);
            }
            if (pct != 0) {
                c = scale(c, sim.clockScale);
            }
            sim.captured.add(c);
        }
    }

    /** Puts decoded times back on the wire's time axis (they were counted by the receiver's clock). */
    public static void toWireTime(Simulation sim, List<Item> frames) {
        if (sim.clockScale == 1) {
            return;
        }
        for (Item it : frames) {
            rescale(it, 1 / sim.clockScale);
        }
    }

    private static void rescale(Item it, double k) {
        it.t0 = Math.round(it.t0 * k);
        it.t1 = Math.round(it.t1 * k);
        if (it.sampleT >= 0) {
            it.sampleT = Math.round(it.sampleT * k);
        }
        for (Item c : it.children) {
            rescale(c, k);
        }
    }

    // ------------------------------------------------------------ signal helpers

    /** A copy of s with the spans forced (mode 0/1) or inverted (mode 2). Spans may overlap; later ones win. */
    static Signal rewrite(Signal s, List<long[]> spans) {
        java.util.TreeSet<Long> times = new java.util.TreeSet<Long>();
        for (int i = 0; i < s.size(); i++) {
            times.add(s.timeAt(i));
        }
        for (long[] sp : spans) {
            times.add(Math.max(0, sp[0]));
            if (sp[1] != Long.MAX_VALUE) {
                times.add(sp[1]);
            }
        }
        Signal out = new Signal(s.name, levelWith(s, spans, 0));
        for (long t : times) {
            out.set(t, levelWith(s, spans, t));
        }
        return out;
    }

    private static int levelWith(Signal s, List<long[]> spans, long t) {
        return levelWith(s.levelAt(t), spans, t);
    }

    static int levelWith(int v, List<long[]> spans, long t) {
        for (long[] sp : spans) {
            if (t >= sp[0] && t < sp[1]) {
                if (sp[2] == 2) {
                    v = v == Signal.X ? Signal.X : 1 - v;
                } else {
                    v = (int) sp[2];
                }
            }
        }
        return v;
    }

    /** What a logic analyzer sampling every period ns records: each level holds until the next sample. */
    public static Signal sample(Signal s, long period, long end) {
        Signal out = new Signal(s.name, s.levelAt(0));
        long n = end / period + 1;
        if (n > 2_000_000) {
            period = Math.max(period, end / 2_000_000);
            n = end / period + 1;
        }
        for (long k = 1; k <= n; k++) {
            long t = k * period;
            out.set(t, s.levelAt(t));
        }
        return out;
    }

    static Signal scale(Signal s, double k) {
        Signal out = new Signal(s.name, s.levelAtIndex(0));
        for (int i = 1; i < s.size(); i++) {
            out.set(Math.round(s.timeAt(i) * k), s.levelAtIndex(i));
        }
        return out;
    }

    public static String ns(long t) {
        if (t >= 1_000_000) {
            return trim(t / 1e6) + " ms";
        }
        if (t >= 1000) {
            return trim(t / 1e3) + " µs";
        }
        return t + " ns";
    }

    /** "4 MHz" -> 250 ns, "Off" -> 0, unreadable text -> -1. A bare number means MHz. */
    public static long parseRate(String s) {
        String t = s.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty() || t.startsWith("off")) {
            return 0;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9]*\\.?[0-9]+)\\s*(ghz|mhz|khz|hz)?").matcher(t);
        if (!m.matches()) {
            return -1;
        }
        double v = Double.parseDouble(m.group(1));
        String u = m.group(2) == null ? "mhz" : m.group(2);
        double hz = v * (u.equals("ghz") ? 1e9 : u.equals("mhz") ? 1e6 : u.equals("khz") ? 1e3 : 1);
        if (hz < 100 || hz > 10e9) {
            return -1;
        }
        return Math.max(1, Math.round(1e9 / hz));
    }

    public static String trimNum(double v) {
        return trim(v);
    }

    static String trim(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.3f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }
}
