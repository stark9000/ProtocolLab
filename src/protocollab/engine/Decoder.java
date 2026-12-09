/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.*;

/**
 * Reads the resolved lines and works out what happened, like a logic analyzer.
 *
 * It never looks at what the encoder intended: it uses the definition to know what
 * to expect, and the waveform to see what really happened. That is what makes
 * faults, conflicts and mistakes visible.
 */
public final class Decoder {

    private final ProtocolDef def;
    private final List<Signal> lines;
    private final long bit;
    private final long half;
    private final long end;
    private final int[] expected;
    private Map<String, List<Long>> values;
    /** 1s in a row, for NRZI bit stuffing. */
    private int nrziOnes;
    private int frameIndex;
    private final NumberFormat fmt;
    // bit stuffing
    private final int stuffAfter;
    private int runBit = -1;
    private int runLen;
    private int stuffSeen;
    /** Fields in the order received, {value, width}, and their names: for CRC-15. */
    private List<long[]> ordered = new ArrayList<long[]>();
    private List<String> orderedNames = new ArrayList<String>();
    /** How long a slave may hold the clock low (clock stretching), ns. */
    private final long stretchMax;

    /** How decoded values are written in labels and captions. */
    public enum NumberFormat {
        HEX("Hex"), DEC("Decimal"), BIN("Binary"), ASCII("ASCII");
        final String label;

        NumberFormat(String l) {
            label = l;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Thrown inside a frame when decoding cannot continue. */
    private static final class Abort extends Exception {

        private static final long serialVersionUID = 1L;
        final long at;

        Abort(String m, long at) {
            super(m);
            this.at = at;
        }
    }

    /** Decoding a recording of real wires (see Simulation.recorded). */
    private final boolean recorded;

    private Decoder(ProtocolDef def, List<Signal> lines, long end, NumberFormat fmt, Simulation sim) {
        this.fmt = fmt;
        this.def = def;
        this.lines = lines;
        this.recorded = sim != null && sim.recorded;
        this.bit = sim != null && sim.bitNsOverride > 0 ? sim.bitNsOverride : def.bitTimeNs();
        this.half = bit / 2;
        this.end = end;
        this.expected = new int[def.lines.size()];
        this.stuffAfter = def.encoding.stuffAfter;
        long sm = 0;
        for (ProtocolDef.Param p : def.params.values()) {
            sm = Math.max(sm, usesForStretch(def.frame, p.name) ? p.max * 1000L : 0);
        }
        this.stretchMax = sm;
    }

    public static List<Item> decode(ProtocolDef def, List<Signal> lines, long end) {
        return decode(def, lines, end, NumberFormat.HEX);
    }

    public static List<Item> decode(ProtocolDef def, List<Signal> lines, long end, NumberFormat fmt) {
        return new Decoder(def, lines, end, fmt, null).run();
    }

    /** Decodes with what the run knows about itself (a real recording, a measured bit time). */
    public static List<Item> decode(ProtocolDef def, List<Signal> lines, long end, NumberFormat fmt, Simulation sim) {
        return new Decoder(def, lines, end, fmt, sim).run();
    }

    private List<Item> run() {
        List<Item> frames = new ArrayList<Item>();
        SetStep sync = syncStep();
        if (sync == null) {
            return frames;
        }
        Signal syncSig = lines.get(def.lineIndex(sync.line));
        long cursor = 0;
        while (frames.size() < 100000) {
            long ts = syncSig.edgeToAtOrAfter(cursor, sync.to, end);
            if (ts < 0 || ts == 0) {
                break;
            }
            for (int i = 0; i < expected.length; i++) {
                // a carrier line (IR LED) flashes on its own: the receiver never checks it
                expected[i] = def.lines.get(i).carrierOf != null ? -1 : lines.get(i).levelAt(ts - 1);
            }
            Item frame = new Item(Item.Kind.FRAME, "Frame " + (frameIndex + 1), ts);
            frame.frame = frameIndex;
            values = new HashMap<String, List<Long>>();
            ordered = new ArrayList<long[]>();
            orderedNames = new ArrayList<String>();
            runBit = -1;
            runLen = 0;
            long[] cur = {ts};
            try {
                steps(def.frame, cur, frame);
            } catch (Abort a) {
                frame.error = a.getMessage();
                cur[0] = Math.max(cur[0], a.at);
            }
            frame.t1 = cur[0];
            frame.label = summary(frame);
            frame.caption = def.name + ", frame " + (frameIndex + 1) + ": " + frame.label;
            frames.add(frame);
            frameIndex++;
            cursor = Math.max(cur[0], ts + 1);
            // A repeated START hands straight over to the next frame. Slow (RC) edges make the decoder's
            // position run a little late, so look for the next frame from halfway through that condition,
            // where the line is guaranteed to still be idle, instead of from its end.
            Item lastPart = frame.children.isEmpty() ? null : frame.children.get(frame.children.size() - 1);
            if (frame.error == null && lastPart != null && lastPart.kind == Item.Kind.COND) {
                Condition lc = def.conditions.get(lastPart.name);
                if (lc != null && lc.followedBy != null) {
                    cursor = Math.max(ts + 1, lastPart.t0 + (lastPart.t1 - lastPart.t0) / 2);
                }
            }
        }
        return frames;
    }

    private SetStep syncStep() {
        if (def.frame.isEmpty()) {
            return null;
        }
        Step s = def.frame.get(0);
        if (s instanceof SetStep) {
            return (SetStep) s;
        }
        if (s instanceof CondStep) {
            Condition c = def.conditions.get(((CondStep) s).name);
            if (c != null && !c.steps.isEmpty()) {
                return (SetStep) c.steps.get(0);
            }
        }
        return null;
    }

    // ------------------------------------------------------------ steps

    private void steps(List<Step> list, long[] cur, Item parent) throws Abort {
        steps(list, cur, parent, null);
    }

    /** @param after the step that follows this list in the enclosing list (for repeats at the end) */
    private void steps(List<Step> list, long[] cur, Item parent, Step after) throws Abort {
        for (int i = 0; i < list.size(); i++) {
            Step s = list.get(i);
            if (s instanceof SetStep) {
                parent.children.add(set((SetStep) s, cur));
            } else if (s instanceof CondStep) {
                CondStep cs = (CondStep) s;
                Condition chosen = def.conditions.get(cs.name);
                if (cs.choices.size() > 1) {
                    // pick the alternative that is really on the wire (e.g. STOP or repeated START)
                    for (String c : cs.choices) {
                        Condition cand = def.conditions.get(c);
                        if (matches(cand, cur[0])) {
                            chosen = cand;
                            break;
                        }
                    }
                }
                Item ci = cond(chosen, cur);
                if (cs.valueName != null) {
                    long cv = cs.choices.indexOf(chosen.name);
                    ci.values.put(cs.valueName, cv);
                    List<Long> vl = values.get(cs.valueName);
                    if (vl == null) {
                        vl = new ArrayList<Long>();
                        values.put(cs.valueName, vl);
                    }
                    vl.add(cv);
                }
                parent.children.add(ci);
            } else if (s instanceof ProtocolDef.SwitchStep) {
                ProtocolDef.SwitchStep sw = (ProtocolDef.SwitchStep) s;
                List<Long> v = values.get(sw.on);
                Long key = v == null || v.isEmpty() ? null : v.get(v.size() - 1);
                List<Step> chosen = key != null && sw.cases.containsKey(key) ? sw.cases.get(key) : sw.otherwise;
                // a following step after the switch is what a repeat inside it may stop at
                steps(chosen, cur, parent, i + 1 < list.size() ? list.get(i + 1) : null);
            } else if (s instanceof FieldStep) {
                parent.children.add(field((FieldStep) s, cur));
            } else if (s instanceof RepeatStep) {
                Step next = i + 1 < list.size() ? list.get(i + 1) : after;
                repeat((RepeatStep) s, next, cur, parent);
            }
        }
    }

    private Item set(SetStep s, long[] cur) throws Abort {
        int li = def.lineIndex(s.line);
        long hold = Math.round(s.hold * bit);
        Item it = new Item(Item.Kind.SET, s.label.isEmpty() ? s.line + "=" + s.to : s.label, cur[0]);
        it.frame = frameIndex;
        expected[li] = s.to;
        for (Map.Entry<String, Integer> w : s.with.entrySet()) {
            int wi = def.lineIndex(w.getKey());
            if (wi >= 0) {
                expected[wi] = w.getValue();
            }
        }
        nrziOnes = 0;
        cur[0] = stepStart(li, s.to, cur[0]);
        it.t0 = cur[0];
        long mid = cur[0] + hold / 2;
        if (mid > end) {
            throw new Abort("the waveform ends in the middle of " + it.name, end);
        }
        it.sampleT = mid;
        String wrong = checkAll(mid);
        if (wrong != null && recorded && def.encoding.type == EncodingType.CLOCKED && checkAll(justAfter(cur[0], hold)) == null) {
            // on a real clocked bus the other lines may change any time after this edge (I2C data
            // changes soon after SCL falls): right at the edge they were as expected
            wrong = null;
        }
        if (wrong != null) {
            it.error = "expected " + wrong;
        }
        it.values.put(s.line, (long) lines.get(li).levelAt(mid));
        cur[0] += hold;
        it.t1 = cur[0];
        it.label = it.name;
        if (stuffAfter > 0 && s.stuff) {
            Item stuff = countBit(s.to, li, cur, s.line);
            if (stuff != null) {
                it.t1 = cur[0];
                it.caption = stuff.caption;
                if (stuff.error != null) {
                    it.error = stuff.error;
                }
            }
        } else {
            runBit = -1;
            runLen = 0;
        }
        String base = s.line + " " + (s.to == 1 ? (isOD(li) ? "released (pulled high)" : "high")
                : "low") + " for " + fmtBits(s.hold) + ", by " + s.by + ".";
        it.caption = (s.caption.isEmpty() ? "" : s.caption + " ") + base;
        return it;
    }

    private Item cond(Condition c, long[] cur) throws Abort {
        Item it = new Item(Item.Kind.COND, c.name, cur[0]);
        it.frame = frameIndex;
        for (Step s : c.steps) {
            Item si = set((SetStep) s, cur);
            si.caption = c.name + ", step " + (it.children.size() + 1) + " of " + c.steps.size()
                    + ": " + si.caption;
            it.children.add(si);
        }
        it.t1 = cur[0];
        it.label = c.name;
        it.caption = c.caption.isEmpty() ? c.name + " condition." : c.caption;
        if (it.hasError()) {
            it.error = c.name + " does not look right on the wire";
        }
        return it;
    }

    private Item field(FieldStep f, long[] cur) throws Abort {
        Item it = new Item(Item.Kind.FIELD, f.name, cur[0]);
        it.frame = frameIndex;
        boolean clocked = def.encoding.type == EncodingType.CLOCKED;
        int clk = clocked ? def.lineIndex(def.encoding.clock) : -1;
        int active = def.encoding.sampleRising ? 1 : 0;
        boolean stuffing = stuffAfter > 0 && f.stuff && !clocked;
        if (!stuffing) {
            runBit = -1;
            runLen = 0;
        }
        long[] v = new long[f.lanes.size()];
        int[] laneIdx = new int[f.lanes.size()];
        for (int i = 0; i < laneIdx.length; i++) {
            laneIdx[i] = def.lineIndex(f.lanes.get(i).line);
        }
        for (int b = 0; b < f.width; b++) {
            int pos = f.msbFirst ? f.width - 1 - b : b;
            long sample;
            long t0;
            long t1;
            long firstHalf = -1;
            EncodingType et = def.encoding.type;
            if (et == EncodingType.MANCHESTER) {
                // self-clocking: find the transition in the middle of the bit and line up on it
                long mid = cur[0] + half;
                long e = nearestEdge(lines.get(laneIdx[0]), mid - bit / 4, mid + bit / 4, mid);
                if (e >= 0) {
                    mid = e;
                }
                sample = mid + bit / 4;
                firstHalf = mid - bit / 4;
                t0 = mid - half;
                t1 = mid + (bit - half);
            } else if (et == EncodingType.NRZI) {
                sample = cur[0] + half;
                firstHalf = cur[0] - half; // the previous bit's sample: no change since then = 1
                t0 = cur[0];
                t1 = cur[0] + bit;
            } else if (et == EncodingType.PULSE_DISTANCE) {
                int act = def.encoding.pulseActive;
                Signal pl = lines.get(laneIdx[0]);
                long st = pl.levelAt(cur[0]) == act ? cur[0] : pl.edgeToAtOrAfter(cur[0] - bit / 4, act, cur[0] + 2 * bit);
                if (st < 0) {
                    throw new Abort("no mark on " + f.lanes.get(0).line + " for " + f.name + " bit " + pos, cur[0] + bit);
                }
                long me = pl.nextEdgeTo(st, 1 - act, st + Math.round((def.encoding.mark + 1) * bit));
                if (me < 0) {
                    throw new Abort("the mark for " + f.name + " bit " + pos + " does not end", st + bit);
                }
                // decided just after the short space would have ended: inside the next mark if the
                // space was short, still in the space if it was long
                double lo = Math.min(def.encoding.spaceZero, def.encoding.spaceOne);
                double hi = Math.max(def.encoding.spaceZero, def.encoding.spaceOne);
                sample = me + Math.round((lo + Math.min(def.encoding.mark, hi - lo) / 2) * bit);
                long nx = pl.nextEdgeTo(me, act, me + Math.round((Math.max(def.encoding.spaceOne, def.encoding.spaceZero) + 1) * bit));
                t0 = st;
                t1 = nx >= 0 ? nx : me + Math.round(def.encoding.spaceOne * bit);
            } else if (et == EncodingType.PULSE) {
                int act = def.encoding.pulseActive;
                long st = lines.get(laneIdx[0]).edgeToAtOrAfter(cur[0] - bit / 4, act, cur[0] + bit);
                if (st < 0) {
                    throw new Abort("no pulse on " + f.lanes.get(0).line + " for " + f.name + " bit " + pos, cur[0] + bit);
                }
                sample = st + Math.round(def.encoding.sampleAt * bit);
                t0 = st;
                t1 = st + bit;
            } else if (clocked) {
                // a real master may pause between bytes (its program is busy): give a recording more room
                long limit = cur[0] + (recorded ? 64 : 3) * bit + (b == 0 && f.stretchParam != null ? stretchMax : 0);
                sample = lines.get(clk).nextEdgeTo(cur[0], active, limit);
                if (sample < 0) {
                    throw new Abort("no " + (active == 1 ? "rising" : "falling") + " clock edge on "
                            + def.encoding.clock + " for " + f.name + " bit " + pos, limit);
                }
                t0 = sample - half;
                t1 = sample + (bit - half);
            } else {
                sample = cur[0] + half;
                t0 = cur[0];
                t1 = cur[0] + bit;
            }
            if (t1 > end + bit) {
                throw new Abort("the waveform ends in the middle of " + f.name, end);
            }
            Item bi = new Item(Item.Kind.BIT, f.name + "[" + pos + "]", t0);
            bi.frame = frameIndex;
            bi.t1 = t1;
            bi.sampleT = sample;
            StringBuilder lbl = new StringBuilder();
            StringBuilder cap = new StringBuilder();
            for (int i = 0; i < f.lanes.size(); i++) {
                Lane lane = f.lanes.get(i);
                int lvl = lines.get(laneIdx[i]).levelAt(sample);
                if (lvl == Signal.X) {
                    bi.error = "conflict on " + lane.line + ": two drivers disagree";
                    lvl = 0;
                }
                int lineLevel = lvl;
                if (et == EncodingType.NRZI) {
                    lvl = lines.get(laneIdx[i]).levelAt(firstHalf) == lvl ? 1 : 0;
                    int mi = def.encoding.minus == null ? -1 : def.lineIndex(def.encoding.minus);
                    if (mi >= 0 && lines.get(mi).levelAt(sample) == lineLevel) {
                        bi.error = lane.line + " and " + def.encoding.minus + " are both " + lineLevel
                                + " (" + (lineLevel == 0 ? "SE0: a single-ended zero" : "SE1") + ") inside the data";
                    }
                    if (mi >= 0) {
                        expected[mi] = 1 - lineLevel;
                    }
                } else if (et == EncodingType.MANCHESTER) {
                    int first = lines.get(laneIdx[i]).levelAt(firstHalf);
                    if (first == lvl) {
                        bi.error = "no transition in the middle of the bit on " + lane.line + " (Manchester violation)";
                    }
                    lvl = def.encoding.thomas ? 1 - lvl : lvl;
                } else if (et == EncodingType.PULSE_DISTANCE) {
                    // still in the space at the decision point = the long space
                    boolean longSpace = lvl != def.encoding.pulseActive;
                    lvl = longSpace == (def.encoding.spaceOne > def.encoding.spaceZero) ? 1 : 0;
                    lineLevel = def.encoding.pulseActive; // the next mark starts where this bit ends
                } else if (et == EncodingType.PULSE) {
                    boolean longPulse = lvl == def.encoding.pulseActive;
                    lvl = longPulse == (def.encoding.pulseOne > def.encoding.pulseZero) ? 1 : 0;
                    lineLevel = 1 - def.encoding.pulseActive; // the slot ends at the resting level
                }
                v[i] |= ((long) lvl) << pos;
                expected[laneIdx[i]] = lineLevel;
                bi.values.put(lane.name, (long) lvl);
                if (i > 0) {
                    lbl.append('/');
                    cap.append(", ");
                }
                lbl.append(lvl);
                cap.append(lane.line).append(" = ").append(lvl).append(" (by ").append(lane.by).append(')');
            }
            if (clocked) {
                expected[clk] = def.encoding.clockAfterBit;
            }
            bi.label = lbl.toString();
            bi.caption = f.name + " bit " + pos + " (" + (b + 1) + " of " + f.width + ", "
                    + (f.msbFirst ? "MSB" : "LSB") + " first): " + cap + ". "
                    + (clocked ? "Sampled on the " + (active == 1 ? "rising" : "falling") + " edge of "
                    + def.encoding.clock + "."
                    : et == EncodingType.MANCHESTER ? "Read from the direction of the transition in the middle of the bit ("
                    + (def.encoding.thomas ? "high to low" : "low to high") + " = 1); the receiver keeps in step with that transition."
                    : et == EncodingType.NRZI ? "NRZI: no change since the last bit = 1, a change = 0."
                    : et == EncodingType.PULSE_DISTANCE ? "Read from the length of the space after the mark (a "
                    + (def.encoding.spaceOne > def.encoding.spaceZero ? "long" : "short") + " space = 1)."
                    : et == EncodingType.PULSE ? "Read from the length of the pulse at the start of the slot (a "
                    + (def.encoding.pulseOne > def.encoding.pulseZero ? "long" : "short") + " pulse = 1), looked at "
                    + Math.round(def.encoding.sampleAt * 100) + " % into the slot."
                    : "Sampled in the middle of the bit time.");
            long late = clocked ? sample - (cur[0] + half) : 0;
            if (clocked && late > bit / 4 && f.stretchBy != null) {
                bi.caption += " The clock was held low for " + fmtNs(late) + " first: the " + f.stretchBy
                        + " was stretching the clock to get more time, and the master had to wait.";
                bi.t0 = cur[0];
            }
            it.children.add(bi);
            cur[0] = t1;
            if (et == EncodingType.NRZI && def.encoding.stuffOnes > 0 && f.stuff) {
                int bv = (int) bi.values.get(f.lanes.get(0).name).longValue();
                nrziOnes = bv == 1 ? nrziOnes + 1 : 0;
                if (nrziOnes >= def.encoding.stuffOnes) {
                    nrziOnes = 0;
                    Signal sl = lines.get(laneIdx[0]);
                    long ss = cur[0] + half;
                    if (ss > end) {
                        throw new Abort("the waveform ends where a stuff bit should be", end);
                    }
                    Item st = new Item(Item.Kind.BIT, f.name + "[stuff]", cur[0]);
                    st.frame = frameIndex;
                    st.t1 = cur[0] + bit;
                    st.sampleT = ss;
                    boolean changed = sl.levelAt(ss) != sl.levelAt(cur[0] - half);
                    st.values.put(f.lanes.get(0).name, changed ? 0L : 1L);
                    st.label = "s";
                    st.caption = "Stuff bit: after " + def.encoding.stuffOnes + " ones in a row (" + def.encoding.stuffOnes
                            + " bits without a change) the sender puts in a 0, so the line changes and the receiver"
                            + " stays in step. It is not part of the data and is thrown away.";
                    if (!changed) {
                        st.error = "stuff error: " + (def.encoding.stuffOnes + 1) + " ones in a row";
                    }
                    expected[laneIdx[0]] = sl.levelAt(ss);
                    int mi = def.encoding.minus == null ? -1 : def.lineIndex(def.encoding.minus);
                    if (mi >= 0) {
                        expected[mi] = 1 - sl.levelAt(ss);
                    }
                    it.children.add(st);
                    cur[0] += bit;
                }
            }
            if (stuffing) {
                Item stuff = countBit((int) bi.values.get(f.lanes.get(0).name).longValue(), laneIdx[0], cur,
                        f.lanes.get(0).line);
                if (stuff != null) {
                    stuff.name = f.name + "[stuff]";
                    stuff.values.put(f.lanes.get(0).name, stuff.values.remove("_"));
                    it.children.add(stuff);
                }
            }
        }
        it.t1 = cur[0];
        StringBuilder lbl = new StringBuilder();
        for (int i = 0; i < f.lanes.size(); i++) {
            Lane lane = f.lanes.get(i);
            it.values.put(lane.name, v[i]);
            List<Long> l = values.get(lane.name);
            if (l == null) {
                l = new ArrayList<Long>();
                values.put(lane.name, l);
            }
            if (f.compute == Compute.NONE) {
                l.add(v[i]);
                ordered.add(new long[]{v[i], f.width, f.msbFirst ? 1 : 0});
                orderedNames.add(lane.name);
            }
            if (i > 0) {
                lbl.append("  ");
            }
            if (f.lanes.size() > 1) {
                lbl.append(lane.name).append('=');
            }
            lbl.append(formatValue(v[i], f.width, fmt));
            String m = f.meaning.get(v[i]);
            if (m != null) {
                lbl.append(' ').append(m);
            }
        }
        if (f.compute != Compute.NONE) {
            long want = Encoder.compute(f.compute, f.over, values, ordered, orderedNames) & Encoder.mask(f.width);
            if (want != v[0]) {
                it.error = f.name + " is wrong: for the data received it should be "
                        + formatValue(want, f.width, fmt) + ", but " + formatValue(v[0], f.width, fmt) + " was sent";
            }
            values.get(f.lanes.get(0).name).add(v[0]);
            ordered.add(new long[]{v[0], f.width, f.msbFirst ? 1 : 0});
            orderedNames.add(f.lanes.get(0).name);
        }
        it.label = (f.lanes.size() == 1 ? f.name + "=" : "") + lbl;
        StringBuilder cap = new StringBuilder();
        if (!f.caption.isEmpty()) {
            cap.append(f.caption).append(' ');
        }
        cap.append(f.name).append(": ").append(lbl).append(" (").append(f.width).append(" bit")
                .append(f.width == 1 ? "" : "s").append(f.width > 1 ? (f.msbFirst ? ", MSB first" : ", LSB first") : "")
                .append(").");
        it.caption = cap.toString();
        return it;
    }

    private void repeat(RepeatStep r, Step next, long[] cur, Item parent) throws Abort {
        int n = Integer.MAX_VALUE;
        if (r.count >= 0) {
            n = r.count;
        } else if (r.countFrom != null && !def.params.containsKey(r.countFrom)) {
            List<Long> v = values.get(r.countFrom);
            n = v == null || v.isEmpty() ? 0 : (int) Math.min(4096, v.get(v.size() - 1));
        }
        if (r.countMax > 0) {
            n = Math.min(n, r.countMax);
        }
        // a param count is not on the wire: such repeats end at their "until" conditions
        List<Condition> stops = new java.util.ArrayList<Condition>();
        for (String u : r.until) {
            stops.add(def.conditions.get(u));
        }
        if (stops.isEmpty() && r.auto && next instanceof CondStep) {
            for (String c : ((CondStep) next).choices) {
                stops.add(def.conditions.get(c));
            }
        }
        int childStart = parent.children.size();
        List<Long> jv = r.joinField == null ? null : values.get(r.joinField);
        int joinStart = jv == null ? 0 : jv.size();
        try {
            repeatPasses(r, n, stops, cur, parent);
        } finally {
            if (r.joinField != null) {
                join(r, parent, childStart, joinStart);
            }
        }
    }

    /** A repeat with "join": one number from the joined field's bits, and its bits left out of the summary. */
    private void join(RepeatStep r, Item parent, int childStart, int joinStart) {
        List<Long> jv = values.get(r.joinField);
        if (jv == null || jv.size() <= joinStart || parent.children.size() <= childStart) {
            return;
        }
        long v = 0;
        int nb = 0;
        for (int i = joinStart; i < jv.size() && nb < 64; i++, nb++) {
            v |= (jv.get(i) & 1L) << nb;
        }
        for (int i = childStart; i < parent.children.size(); i++) {
            parent.children.get(i).quiet = true;
        }
        Item first = parent.children.get(childStart);
        Item last = parent.children.get(parent.children.size() - 1);
        Item it = new Item(Item.Kind.FIELD, r.joinAs, first.t0);
        it.t1 = last.t1;
        it.frame = frameIndex;
        it.summaryOnly = true;
        it.values.put(r.joinAs, v);
        String hex = String.format("0x%0" + ((nb + 3) / 4) + "X", v);
        it.label = r.joinAs + "=" + hex;
        it.caption = r.joinAs + " is made of the " + nb + " " + r.joinField + " bits of \"" + r.name
                + "\", the first one as bit 0: " + hex + ".";
        parent.children.add(it);
        List<Long> l = values.get(r.joinAs);
        if (l == null) {
            l = new ArrayList<Long>();
            values.put(r.joinAs, l);
        }
        l.add(v);
    }

    private void repeatPasses(RepeatStep r, int n, List<Condition> stops, long[] cur, Item parent) throws Abort {
        for (int i = 0; i < n && i < 4096; i++) {
            for (Condition stop : stops) {
                if (r.tail > 0) {
                    // the stop condition comes after "tail" more bits (and maybe a few stuff bits)
                    int extra = def.encoding.stuffOnes > 0 ? r.tail / def.encoding.stuffOnes + 1
                            : def.encoding.stuffAfter > 0 ? r.tail / (def.encoding.stuffAfter - 1) + 1 : 0;
                    for (int k = r.tail; k <= r.tail + extra; k++) {
                        if (matches(stop, cur[0] + k * bit)) {
                            return;
                        }
                    }
                } else if (matches(stop, cur[0])) {
                    return;
                }
            }
            if (cur[0] >= end) {
                throw new Abort("the waveform ended inside repeat \"" + r.name + "\"", end);
            }
            long before = cur[0];
            steps(r.steps, cur, parent);
            if (cur[0] == before) {
                return;
            }
        }
    }

    /**
     * Counts equal bits for stuffing. After stuffAfter equal bits the next bit must be the
     * opposite: it is read, checked and skipped. Returns that stuff bit as an item, or null.
     */
    private Item countBit(int v, int li, long[] cur, String lineName) throws Abort {
        if (v == runBit) {
            runLen++;
        } else {
            runBit = v;
            runLen = 1;
        }
        if (runLen < stuffAfter) {
            return null;
        }
        long sample = cur[0] + half;
        if (sample > end) {
            throw new Abort("the waveform ends where a stuff bit should be", end);
        }
        int lvl = lines.get(li).levelAt(sample);
        Item st = new Item(Item.Kind.BIT, "stuff", cur[0]);
        st.frame = frameIndex;
        st.t1 = cur[0] + bit;
        st.sampleT = sample;
        st.values.put("_", (long) lvl);
        st.label = "s" + lvl;
        stuffSeen++;
        if (lvl == v) {
            st.error = "stuff error: " + (stuffAfter + 1) + " equal bits in a row. After " + stuffAfter
                    + " equal bits the sender must insert an opposite bit, so a receiver would reject this frame";
            st.caption = st.error + ".";
        } else {
            st.caption = "Stuff bit: after " + stuffAfter + " " + v + "s in a row the sender inserted a " + lvl
                    + " on " + lineName + ". It carries no data; it gives every receiver an edge to stay in step. "
                    + "The receiver removes it.";
        }
        expected[li] = lvl;
        cur[0] += bit;
        runBit = lvl;
        runLen = 1;
        return st;
    }

    private static boolean usesForStretch(List<Step> steps, String param) {
        for (Step s : steps) {
            if (s instanceof FieldStep && param.equals(((FieldStep) s).stretchParam)) {
                return true;
            }
            if (s instanceof RepeatStep && usesForStretch(((RepeatStep) s).steps, param)) {
                return true;
            }
            if (s instanceof ProtocolDef.SwitchStep) {
                for (List<Step> c : ((ProtocolDef.SwitchStep) s).cases.values()) {
                    if (usesForStretch(c, param)) {
                        return true;
                    }
                }
                if (usesForStretch(((ProtocolDef.SwitchStep) s).otherwise, param)) {
                    return true;
                }
            }
        }
        return false;
    }

    static String fmtNs(long ns) {
        if (ns >= 1000000) {
            return String.format(java.util.Locale.ROOT, "%.2f ms", ns / 1e6);
        }
        if (ns >= 1000) {
            return String.format(java.util.Locale.ROOT, "%.1f \u00B5s", ns / 1e3);
        }
        return ns + " ns";
    }

    /** The edge on s between from and to that is closest to target, or -1. */
    private static long nearestEdge(Signal s, long from, long to, long target) {
        long best = -1;
        for (int i = Math.max(1, s.indexAt(from)); i < s.size(); i++) {
            long t = s.timeAt(i);
            if (t > to) {
                break;
            }
            if (t >= from && (best < 0 || Math.abs(t - target) < Math.abs(best - target))) {
                best = t;
            }
        }
        return best;
    }

    /** Would this condition match the wire starting at time t? (no side effects) */
    private boolean matches(Condition c, long t) {
        return matches(c, t, expected.clone(), 0);
    }

    /**
     * Where a set step really starts. On a clocked bus nothing is tied to a bit-time grid, so a
     * hand-driven or slow waveform may make its change a little later than the decoder's position:
     * the step starts at that change, if it comes before the next clock edge that would read data
     * (and within two bit times). Fixed-rate (NRZ) protocols stay on their grid.
     */
    private long stepStart(int li, int to, long t) {
        if (def.encoding.type != EncodingType.CLOCKED || li < 0) {
            return t;
        }
        Signal l = lines.get(li);
        if (l.levelAt(t) == to) {
            return t;
        }
        long limit = t + 2 * bit;
        int clk = def.lineIndex(def.encoding.clock);
        if (clk >= 0 && clk != li) {
            long data = lines.get(clk).nextEdgeTo(t, def.encoding.sampleRising ? 1 : 0, limit);
            if (data >= 0) {
                limit = data;
            }
        }
        long e = l.nextEdgeTo(t, to, limit);
        return e < 0 ? t : e;
    }

    /** A moment just after a step's edge: 1 % of a bit (at least 1 ns, at most a quarter of the hold). */
    private long justAfter(long t, long hold) {
        return t + Math.max(1, Math.min(hold / 4, bit / 100));
    }

    private boolean matches(Condition c, long t, int[] exp, int depth) {
        for (Step s : c.steps) {
            SetStep st = (SetStep) s;
            long hold = Math.round(st.hold * bit);
            exp[def.lineIndex(st.line)] = st.to;
            for (Map.Entry<String, Integer> w : st.with.entrySet()) {
                if (def.lineIndex(w.getKey()) >= 0) {
                    exp[def.lineIndex(w.getKey())] = w.getValue();
                }
            }
            t = stepStart(def.lineIndex(st.line), st.to, t);
            long mid = t + hold / 2;
            if (mid > end) {
                return false;
            }
            long early = recorded && def.encoding.type == EncodingType.CLOCKED ? justAfter(t, hold) : -1;
            for (int i = 0; i < exp.length; i++) {
                if (exp[i] >= 0 && lines.get(i).levelAt(mid) != exp[i]
                        && (early < 0 || lines.get(i).levelAt(early) != exp[i])) {
                    return false;
                }
            }
            t += hold;
        }
        if (c.followedBy != null && depth < 3) {
            Condition f = def.conditions.get(c.followedBy);
            return f != null && matches(f, t, exp, depth + 1);
        }
        return true;
    }

    /** Checks all lines against what we expect at time t; returns a description of the first mismatch. */
    private String checkAll(long t) {
        for (int i = 0; i < expected.length; i++) {
            int lvl = lines.get(i).levelAt(t);
            if (expected[i] >= 0 && lvl != expected[i]) {
                return def.lines.get(i).name + "=" + expected[i] + " but found "
                        + (lvl == Signal.X ? "a conflict" : String.valueOf(lvl));
            }
        }
        return null;
    }

    // ------------------------------------------------------------ text helpers

    private boolean isOD(int li) {
        return def.lines.get(li).drive == Drive.OPENDRAIN;
    }

    private static String summary(Item frame) {
        StringBuilder sb = new StringBuilder();
        for (Item c : frame.children) {
            if (c.kind == Item.Kind.FIELD && !c.quiet) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(c.label);
                if (c.error != null) {
                    sb.append(" (wrong)");
                }
            }
        }
        if (sb.length() == 0) {
            // no data fields (an NEC repeat code, a bare START/STOP): name the conditions instead
            for (Item c : frame.children) {
                if (c.kind == Item.Kind.COND) {
                    sb.append(sb.length() > 0 ? " " : "").append(c.name);
                }
            }
        }
        if (frame.error != null) {
            sb.append(sb.length() > 0 ? " - " : "").append("ERROR: ").append(frame.error);
        }
        return sb.toString();
    }

    public static String formatValue(long v, int width) {
        return formatValue(v, width, NumberFormat.HEX);
    }

    public static String formatValue(long v, int width, NumberFormat fmt) {
        if (width == 1) {
            return String.valueOf(v);
        }
        if (fmt == NumberFormat.DEC) {
            return String.valueOf(v);
        }
        if (fmt == NumberFormat.BIN) {
            StringBuilder b = new StringBuilder("0b");
            for (int i = width - 1; i >= 0; i--) {
                b.append((v >>> i) & 1);
            }
            return b.toString();
        }
        if (fmt == NumberFormat.ASCII && v >= 0x20 && v < 0x7F) {
            return "'" + (char) v + "'";
        }
        int digits = (width + 3) / 4;
        String hex = String.format("0x%0" + digits + "X", v);
        if (width == 8 && v >= 0x20 && v < 0x7F) {
            hex += " '" + (char) v + "'";
        }
        return hex;
    }

    static String fmtBits(double b) {
        String s = b == Math.rint(b) ? String.valueOf((long) b) : String.valueOf(b);
        return s + (b == 1 ? " bit time" : " bit times");
    }
}
