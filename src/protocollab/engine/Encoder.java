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
import java.util.TreeSet;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.*;

/**
 * Runs a definition: walks the frame steps for each frame of values and records
 * what every role drives on every line. Then resolves the bus (open-drain wired-AND,
 * push-pull with conflict detection) into the waveform that is actually on the wire.
 *
 * Also handles: bit stuffing, computed fields (parity, checksums, CAN CRC-15), simulated
 * I2C chips, clock stretching, and arbitration between transmitters that start a frame
 * at the same time (the one that sends a 1 while the bus shows 0 lets go).
 *
 * The encoder knows the intent; the {@link Decoder} only ever sees the resolved lines.
 */
public final class Encoder {

    /** Hard limits so a valid-but-huge definition cannot hang the app. */
    public static final long MAX_SIM_NS = 60L * 1000000000L;
    public static final int MAX_BITS = 2000000;

    /** Reserved Send-box names for multi-transmitter buses. */
    public static final String FROM = "FROM";
    public static final String WITH = "WITH";

    public static final class EncodeException extends Exception {

        private static final long serialVersionUID = 1L;

        public EncodeException(String m) {
            super(m);
        }
    }

    private final ProtocolDef def;
    private final long bit;
    private final Simulation sim;
    private final int[][] state; // [role][line] RELEASE/DRIVE0/DRIVE1
    private long t;
    private int bits;
    private Map<String, List<Long>> given;
    private Map<String, Integer> used;
    private Map<String, List<Long>> sent;
    /** Fields in the order they were sent: {name, value, width}; used by CRC-15. */
    private List<long[]> ordered;
    private List<String> orderedNames;
    /** Simulated slave chips, or null. Shared by all frames of a run. */
    private I2cBus bus;
    /** Current pass and pass count of each enclosing repeat, innermost last. */
    private final List<int[]> loops = new ArrayList<int[]>();
    /** Set when the frame ended with a condition that the next frame continues (repeated START). */
    private boolean noGap;
    /** Role sending the current frame (multi-transmitter buses), or -1 for the definition's own roles. */
    private int txRole = -1;
    private int primaryTx = -1;
    // bit stuffing
    private int runBit = -1;
    private int runLen;

    private Encoder(ProtocolDef def) {
        this.def = def;
        this.bit = def.bitTimeNs();
        this.sim = new Simulation(def);
        this.state = new int[def.roles.size()][def.lines.size()];
        this.primaryTx = def.transmitters.isEmpty() ? -1 : def.roles.indexOf(def.transmitters.get(0));
        initIdle();
    }

    /**
     * @param frames one map per frame: value name -> values in the order they are sent
     */
    public static Simulation encode(ProtocolDef def, List<Map<String, List<Long>>> frames)
            throws EncodeException {
        Encoder e = new Encoder(def);
        e.bus = I2cBus.from(def);
        e.sim.devices = e.bus;
        e.sim.sourceFrames = frames;
        e.run(frames);
        return e.sim;
    }

    private void initIdle() {
        for (int r = 0; r < def.roles.size(); r++) {
            for (int l = 0; l < def.lines.size(); l++) {
                LineDef ld = def.lines.get(l);
                boolean owner = def.roles.get(r).equals(ld.owner);
                int s = (owner && ld.drive == Drive.PUSHPULL) ? (ld.idle == 1 ? DRIVE1 : DRIVE0) : RELEASE;
                state[r][l] = s;
                sim.drives[r][l] = new Signal(def.roles.get(r) + "." + ld.name, show(s));
            }
        }
    }

    private void run(List<Map<String, List<Long>>> frames) throws EncodeException {
        t = bit; // one bit time of idle before the first frame
        for (int i = 0; i < frames.size(); i++) {
            // frames marked WITH=PREV start together with the one before them: they compete
            int j = i + 1;
            while (j < frames.size() && frames.get(j).containsKey(WITH)) {
                j++;
            }
            if (j - i > 1) {
                group(frames.subList(i, j));
                i = j - 1;
            } else {
                encodeFrame(frames.get(i));
            }
        }
        t += bit;
        sim.endTime = t;
        resolve();
        Carrier.apply(sim);
    }

    static long mask(int width) {
        return width >= 64 ? -1L : (1L << width) - 1;
    }

    /** One frame on this encoder's own tracks. */
    private void encodeFrame(Map<String, List<Long>> f) throws EncodeException {
        given = f;
        used = new HashMap<String, Integer>();
        sent = new HashMap<String, List<Long>>();
        ordered = new ArrayList<long[]>();
        orderedNames = new ArrayList<String>();
        noGap = false;
        runBit = -1;
        runLen = 0;
        ones = 0;
        txRole = -1;
        List<Long> from = f.get(FROM);
        if (from != null && !from.isEmpty() && from.get(0) < def.transmitters.size()) {
            txRole = def.roles.indexOf(def.transmitters.get(from.get(0).intValue()));
        }
        steps(def.frame);
        if (!noGap) {
            t += Math.round(def.frameGap * bit);
        }
    }

    // ------------------------------------------------------------ arbitration

    /**
     * Frames that start at the same moment. Each is encoded on its own; then, wherever one
     * transmitter lets the line go high while another pulls it low, the first has lost: it
     * stops driving for the rest of its frame. The winners' tracks are merged into this run.
     */
    private void group(List<Map<String, List<Long>>> members) throws EncodeException {
        long t0 = t;
        int n = members.size();
        // pass 1: who wins? (no chips involved, so a losing frame cannot change their state)
        Encoder[] sub = encodeMembers(members, t0, new boolean[n]);
        long[] lostAt = losses(sub, t0, false);
        // pass 2: the same again, with the simulated chips answering the winner(s)
        boolean[] withBus = new boolean[n];
        for (int k = 0; k < n; k++) {
            withBus[k] = bus != null && lostAt[k] == Long.MAX_VALUE;
        }
        sub = encodeMembers(members, t0, withBus);
        lostAt = losses(sub, t0, true);
        TreeSet<Long> times = changeTimes(sub, t0);
        long groupEnd = t0;
        for (int k = 0; k < n; k++) {
            groupEnd = Math.max(groupEnd, lostAt[k] != Long.MAX_VALUE ? lostAt[k] : sub[k].t);
        }
        // merge: per role and line, a dominant (0) drive from any member still sending wins
        for (int r = 0; r < def.roles.size(); r++) {
            for (int l = 0; l < def.lines.size(); l++) {
                for (long tm : times) {
                    int lvl = RELEASE;
                    for (int k = 0; k < n; k++) {
                        if (tm >= lostAt[k]) {
                            continue; // a member that lost drives nothing any more
                        }
                        int st = sub[k].sim.drives[r][l].levelAt(tm);
                        if (st == 0) {
                            lvl = DRIVE0;
                        } else if (st == 1 && lvl == RELEASE) {
                            lvl = DRIVE1;
                        }
                    }
                    t = tm;
                    drive(r, l, lvl);
                }
            }
        }
        for (int k = 0; k < n; k++) {
            bits = Math.max(bits, sub[k].bits);
            if (lostAt[k] == Long.MAX_VALUE) {
                sim.stuffBits += sub[k].sim.stuffBits; // the losers' attempts are sent again below
            }
        }
        t = groupEnd; // each member's end already includes its gap after the frame
        // the losers try again as soon as the bus is free, as real controllers do
        for (int k = 0; k < n; k++) {
            if (lostAt[k] != Long.MAX_VALUE) {
                Map<String, List<Long>> retry = new java.util.LinkedHashMap<String, List<Long>>(members.get(k));
                retry.remove(WITH);
                encodeFrame(retry);
            }
        }
    }

    private Encoder[] encodeMembers(List<Map<String, List<Long>>> members, long t0, boolean[] withBus)
            throws EncodeException {
        Encoder[] sub = new Encoder[members.size()];
        for (int k = 0; k < sub.length; k++) {
            sub[k] = new Encoder(def);
            sub[k].bus = withBus[k] ? bus : null;
            sub[k].t = t0;
            sub[k].bits = bits;
            sub[k].encodeFrame(members.get(k));
        }
        return sub;
    }

    private TreeSet<Long> changeTimes(Encoder[] sub, long t0) {
        TreeSet<Long> times = new TreeSet<Long>();
        for (Encoder e : sub) {
            for (Signal[] row : e.sim.drives) {
                for (Signal s : row) {
                    for (int i = 0; i < s.size(); i++) {
                        if (s.timeAt(i) >= t0) {
                            times.add(s.timeAt(i));
                        }
                    }
                }
            }
        }
        return times;
    }

    /**
     * When does each member lose? A transmitter that lets a line go high (sends a 1) while another
     * still sending pulls it low has lost; it notices and stops driving.
     */
    private long[] losses(Encoder[] sub, long t0, boolean record) {
        int n = sub.length;
        int[] tx = new int[n];
        for (int k = 0; k < n; k++) {
            tx[k] = sub[k].txRole >= 0 ? sub[k].txRole : Math.max(0, primaryTx);
        }
        long[] lostAt = new long[n];
        java.util.Arrays.fill(lostAt, Long.MAX_VALUE);
        for (long tm : changeTimes(sub, t0)) {
            for (int l = 0; l < def.lines.size(); l++) {
                for (int a = 0; a < n; a++) {
                    if (lostAt[a] != Long.MAX_VALUE || tm >= sub[a].t || !touches(sub[a], tx[a], l, tm)) {
                        continue;
                    }
                    if (sub[a].sim.drives[tx[a]][l].levelAt(tm) == 0) {
                        continue;
                    }
                    for (int b = 0; b < n; b++) {
                        if (b != a && lostAt[b] > tm && tm < sub[b].t
                                && sub[b].sim.drives[tx[b]][l].levelAt(tm) == 0) {
                            lostAt[a] = tm;
                            if (record) {
                                sim.arbitration.add(new Simulation.Loss(def.roles.get(tx[a]), def.roles.get(tx[b]),
                                        def.lines.get(l).name, tm));
                            }
                            break;
                        }
                    }
                }
            }
        }
        return lostAt;
    }

    /** True if role r of an encoder is taking part on line l at this moment (it drove it during the frame). */
    private static boolean touches(Encoder e, int r, int l, long tm) {
        Signal s = e.sim.drives[r][l];
        return s.size() > 1 && s.timeAt(1) <= tm;
    }

    private static int show(int s) {
        return s == RELEASE ? Simulation.RELEASED_LEVEL : s;
    }

    private static final int RELEASE = Simulation.RELEASE;
    private static final int DRIVE0 = Simulation.DRIVE0;
    private static final int DRIVE1 = Simulation.DRIVE1;

    /** The role index for a "by": the frame's transmitter stands in for the default one. */
    private int role(String by) {
        int r = def.roles.indexOf(by);
        if (txRole >= 0 && r == primaryTx) {
            return txRole;
        }
        return r;
    }

    // ------------------------------------------------------------ steps

    private void steps(List<Step> list) throws EncodeException {
        for (Step s : list) {
            if (s instanceof SetStep) {
                set((SetStep) s);
            } else if (s instanceof CondStep) {
                CondStep cs0 = (CondStep) s;
                int idx = 0;
                if (cs0.valueName != null) {
                    Long v = take(cs0.valueName);
                    if (v != null && v >= 0 && v < cs0.choices.size()) {
                        idx = v.intValue();
                    }
                }
                String name = cs0.choices.get(idx);
                if (cs0.valueName != null) {
                    List<Long> sv = sent.get(cs0.valueName);
                    if (sv == null) {
                        sv = new ArrayList<Long>();
                        sent.put(cs0.valueName, sv);
                    }
                    sv.add((long) idx); // a switch later in the frame can choose by it
                }
                Condition c = def.conditions.get(name);
                resetRun();
                for (Step cs : c.steps) {
                    set((SetStep) cs);
                }
                noGap = c.followedBy != null;
                if (bus != null) {
                    bus.condition(name);
                }
            } else if (s instanceof ProtocolDef.SwitchStep) {
                ProtocolDef.SwitchStep sw = (ProtocolDef.SwitchStep) s;
                List<Long> v = sent.get(sw.on);
                Long key = v == null || v.isEmpty() ? null : v.get(v.size() - 1);
                steps(key != null && sw.cases.containsKey(key) ? sw.cases.get(key) : sw.otherwise);
            } else if (s instanceof FieldStep) {
                field((FieldStep) s);
            } else if (s instanceof RepeatStep) {
                repeat((RepeatStep) s);
            }
        }
    }

    private void set(SetStep s) throws EncodeException {
        int r = role(s.by);
        int l = def.lineIndex(s.line);
        level(r, l, s.to, true);
        for (Map.Entry<String, Integer> w : s.with.entrySet()) {
            level(r, def.lineIndex(w.getKey()), w.getValue(), true);
        }
        ones = 0;
        advance(Math.round(s.hold * bit));
        if (def.encoding.stuffAfter > 0 && s.stuff) {
            pushBit(s.to, r, l);
        } else {
            resetRun();
        }
    }

    private void resetRun() {
        runBit = -1;
        runLen = 0;
    }

    /**
     * Counts equal bits for stuffing; after stuffAfter of them, sends one opposite bit.
     * Stuff bits count towards the next run, as in CAN.
     */
    private void pushBit(int v, int r, int l) throws EncodeException {
        if (v == runBit) {
            runLen++;
        } else {
            runBit = v;
            runLen = 1;
        }
        if (runLen >= def.encoding.stuffAfter) {
            level(r, l, 1 - v, true);
            advance(bit);
            sim.stuffBits++;
            runBit = 1 - v;
            runLen = 1;
        }
    }

    private void field(FieldStep f) throws EncodeException {
        long[] values = new long[f.lanes.size()];
        for (int i = 0; i < f.lanes.size(); i++) {
            Lane lane = f.lanes.get(i);
            long v;
            if (f.compute != Compute.NONE) {
                v = compute(f.compute, f.over, sent, ordered, orderedNames) & mask(f.width);
                Long override = take(lane.name);
                if (override != null) {
                    v = override; // lets a lesson send a deliberately wrong parity/checksum
                }
            } else {
                Long g = take(lane.name);
                if (g == null && bus != null) {
                    g = bus.respond(lane.name);
                }
                if (g == null && lane.lastValue != null && lastPass()) {
                    g = lane.lastValue;
                }
                v = g != null ? g : lane.defaultValue;
            }
            values[i] = mask(v, f.width);
            if (bus != null) {
                bus.observe(lane.name, values[i]);
            }
            List<Long> s = sent.get(lane.name);
            if (s == null) {
                s = new ArrayList<Long>();
                sent.put(lane.name, s);
            }
            s.add(values[i]);
            ordered.add(new long[]{values[i], f.width, f.msbFirst ? 1 : 0});
            orderedNames.add(lane.name);
        }
        boolean clocked = def.encoding.type == EncodingType.CLOCKED;
        int clk = clocked ? def.lineIndex(def.encoding.clock) : -1;
        int clkRole = clocked ? role(def.encoding.clockBy) : -1;
        int inactive = def.encoding.sampleRising ? 0 : 1;
        long half = bit / 2;
        long stretchNs = 0;
        int stretchRole = -1;
        if (clocked && f.stretchParam != null) {
            ProtocolDef.Param p = def.params.get(f.stretchParam);
            List<Long> g = given.get(f.stretchParam);
            long us = g != null && !g.isEmpty() ? g.get(0) : p != null ? p.defaultValue : 0;
            stretchNs = Math.max(0, us) * 1000L;
            stretchRole = def.roles.indexOf(f.stretchBy);
        }
        boolean stuffing = def.encoding.stuffAfter > 0 && f.stuff;
        if (!stuffing) {
            resetRun();
        }

        if (def.encoding.type == EncodingType.NRZI) {
            for (int b = 0; b < f.width; b++) {
                int pos = f.msbFirst ? f.width - 1 - b : b;
                nrziBit(f, (int) ((values[0] >>> pos) & 1L), false);
                if (++bits > MAX_BITS) {
                    throw new EncodeException("too many bits (limit " + MAX_BITS + ")");
                }
            }
            return;
        }
        if (def.encoding.type == EncodingType.MANCHESTER || def.encoding.type == EncodingType.PULSE
                || def.encoding.type == EncodingType.PULSE_DISTANCE) {
            for (int b = 0; b < f.width; b++) {
                int pos = f.msbFirst ? f.width - 1 - b : b;
                if (def.encoding.type == EncodingType.PULSE_DISTANCE) {
                    Lane lane = f.lanes.get(0);
                    int l = def.lineIndex(lane.line);
                    int v = (int) ((values[0] >>> pos) & 1L);
                    int a = def.encoding.pulseActive;
                    level(role(lane.by), l, a, true);
                    advance(Math.round(def.encoding.mark * bit));
                    level(role(lane.by), l, 1 - a, false);
                    advance(Math.round((v == 1 ? def.encoding.spaceOne : def.encoding.spaceZero) * bit));
                } else if (def.encoding.type == EncodingType.MANCHESTER) {
                    manchesterBit(f, values, pos);
                } else {
                    pulseBit(f, values, pos);
                }
                if (++bits > MAX_BITS) {
                    throw new EncodeException("too many bits (limit " + MAX_BITS + ")");
                }
            }
            return;
        }
        for (int b = 0; b < f.width; b++) {
            int pos = f.msbFirst ? f.width - 1 - b : b;
            if (clocked) {
                level(clkRole, clk, inactive, false);
            }
            for (int i = 0; i < f.lanes.size(); i++) {
                Lane lane = f.lanes.get(i);
                int v = (int) ((values[i] >>> pos) & 1L);
                level(role(lane.by), def.lineIndex(lane.line), v, true);
            }
            if (clocked) {
                advance(half);
                if (b == 0 && stretchNs > 0 && stretchRole >= 0) {
                    // the slave holds the clock low; the master lets go and has to wait for it
                    level(stretchRole, clk, 0, false);
                    level(clkRole, clk, 1 - inactive, false);
                    advance(stretchNs);
                    level(stretchRole, clk, 1, false);
                } else {
                    level(clkRole, clk, 1 - inactive, false);
                }
                advance(bit - half);
                level(clkRole, clk, def.encoding.clockAfterBit, false);
            } else {
                advance(bit);
                if (stuffing) {
                    Lane lane = f.lanes.get(0);
                    pushBit((int) ((values[0] >>> pos) & 1L), role(lane.by), def.lineIndex(lane.line));
                }
            }
            if (++bits > MAX_BITS) {
                throw new EncodeException("too many bits (limit " + MAX_BITS + ")");
            }
        }
    }

    /** 1s in a row, for NRZI bit stuffing. */
    private int ones;

    /** NRZI: a 0 changes the line, a 1 keeps it. After stuffOnes 1s, a 0 is stuffed in. */
    private void nrziBit(FieldStep f, int v, boolean stuffBit) throws EncodeException {
        Lane lane = f.lanes.get(0);
        int r = role(lane.by);
        int l = def.lineIndex(lane.line);
        int now = sim.drives[r][l].levelAt(t);
        if (now != 0 && now != 1) {
            now = def.lines.get(l).idle;
        }
        int lvl = v == 1 ? now : 1 - now;
        level(r, l, lvl, true);
        if (def.encoding.minus != null) {
            level(r, def.lineIndex(def.encoding.minus), 1 - lvl, true);
        }
        advance(bit);
        if (stuffBit) {
            sim.stuffBits++;
            ones = 0;
            return;
        }
        ones = v == 1 ? ones + 1 : 0;
        if (def.encoding.stuffOnes > 0 && f.stuff && ones >= def.encoding.stuffOnes) {
            nrziBit(f, 0, true);
        }
    }

    /** Manchester: two half bits with a transition in the middle; the direction of the transition is the bit. */
    private void manchesterBit(FieldStep f, long[] values, int pos) throws EncodeException {
        boolean thomas = def.encoding.thomas;
        for (int half = 0; half < 2; half++) {
            for (int i = 0; i < f.lanes.size(); i++) {
                Lane lane = f.lanes.get(i);
                int v = (int) ((values[i] >>> pos) & 1L);
                // IEEE 802.3: a 1 goes low -> high, a 0 high -> low. Thomas: the other way round.
                int first = thomas ? v : 1 - v;
                level(role(lane.by), def.lineIndex(lane.line), half == 0 ? first : 1 - first, true);
            }
            advance(half == 0 ? bit / 2 : bit - bit / 2);
        }
    }

    /**
     * Pulse encoding: every bit slot starts with a pulse at the active level; a long pulse is one
     * value and a short pulse the other. With "slotBy" (1-Wire) that role starts every slot with a
     * short pulse, and the field's sender stretches it when its bit needs the long pulse.
     */
    private void pulseBit(FieldStep f, long[] values, int pos) throws EncodeException {
        ProtocolDef.Encoding e = def.encoding;
        Lane lane = f.lanes.get(0);
        int l = def.lineIndex(lane.line);
        int v = (int) ((values[0] >>> pos) & 1L);
        int a = e.pulseActive;
        long len = Math.round((v == 1 ? e.pulseOne : e.pulseZero) * bit);
        int sender = role(lane.by);
        int starter = e.slotBy != null ? role(e.slotBy) : sender;
        long start = t;
        if (starter == sender) {
            level(sender, l, a, true);
            advance(len);
            level(sender, l, 1 - a, false);
        } else {
            long short_ = Math.round(Math.min(e.pulseOne, e.pulseZero) * bit);
            level(starter, l, a, true);
            if (len > short_) {
                level(sender, l, a, false);
            }
            advance(short_);
            level(starter, l, 1 - a, false);
            if (len > short_) {
                advance(len - short_);
                level(sender, l, 1 - a, false);
            }
        }
        advance(start + bit - t);
    }

    private void repeat(RepeatStep r) throws EncodeException {
        int n;
        if (r.count >= 0) {
            n = r.count;
        } else if (r.countFrom != null && def.params.containsKey(r.countFrom)) {
            ProtocolDef.Param p = def.params.get(r.countFrom);
            Long g = take(r.countFrom);
            n = (int) Math.min(p.max, g != null ? g : p.defaultValue);
        } else if (r.countFrom != null) {
            List<Long> v = sent.get(r.countFrom);
            n = v == null || v.isEmpty() ? 0 : (int) Math.min(4096, v.get(v.size() - 1));
        } else {
            n = 0;
            for (String name : valueNames(r.steps, new ArrayList<String>())) {
                List<Long> g = given.get(name);
                int remaining = g == null ? 0 : g.size() - (used.containsKey(name) ? used.get(name) : 0);
                n = Math.max(n, remaining);
            }
        }
        if (r.countMax > 0) {
            n = Math.min(n, r.countMax);
        }
        int[] pass = {0, n};
        loops.add(pass);
        try {
            for (int i = 0; i < n; i++) {
                pass[0] = i;
                steps(r.steps);
            }
        } finally {
            loops.remove(loops.size() - 1);
        }
    }

    /** True on the last pass of the innermost repeat. */
    private boolean lastPass() {
        if (loops.isEmpty()) {
            return false;
        }
        int[] p = loops.get(loops.size() - 1);
        return p[0] == p[1] - 1;
    }

    private static List<String> valueNames(List<Step> steps, List<String> out) {
        for (Step s : steps) {
            if (s instanceof FieldStep && ((FieldStep) s).compute == Compute.NONE) {
                for (Lane l : ((FieldStep) s).lanes) {
                    out.add(l.name);
                }
            } else if (s instanceof RepeatStep) {
                valueNames(((RepeatStep) s).steps, out);
            } else if (s instanceof ProtocolDef.SwitchStep) {
                for (List<Step> c : ((ProtocolDef.SwitchStep) s).cases.values()) {
                    valueNames(c, out);
                }
                valueNames(((ProtocolDef.SwitchStep) s).otherwise, out);
            }
        }
        return out;
    }

    private Long take(String name) {
        List<Long> g = given.get(name);
        int u = used.containsKey(name) ? used.get(name) : 0;
        if (g == null || u >= g.size()) {
            return null;
        }
        used.put(name, u + 1);
        return g.get(u);
    }

    // ------------------------------------------------------------ driving

    /**
     * Role r puts a level on line l. For open-drain lines a 1 means "let go".
     * With takeOver, every other role lets go of the line first (bus hand-over).
     */
    private void level(int r, int l, int v, boolean takeOver) {
        LineDef ld = def.lines.get(l);
        if (takeOver) {
            for (int o = 0; o < state.length; o++) {
                if (o != r) {
                    drive(o, l, RELEASE);
                }
            }
        }
        if (ld.drive == Drive.OPENDRAIN) {
            drive(r, l, v == 0 ? DRIVE0 : RELEASE);
        } else {
            drive(r, l, v == 0 ? DRIVE0 : DRIVE1);
        }
    }

    private void drive(int r, int l, int s) {
        if (state[r][l] != s) {
            state[r][l] = s;
            sim.drives[r][l].set(t, show(s));
        }
    }

    private void advance(long dt) throws EncodeException {
        t += dt;
        if (t > MAX_SIM_NS) {
            throw new EncodeException("the simulation would be longer than 60 seconds; use fewer values or a higher bit rate");
        }
    }

    // ------------------------------------------------------------ bus resolution

    private void resolve() {
        for (int l = 0; l < def.lines.size(); l++) {
            LineDef ld = def.lines.get(l);
            // merge all change times of all roles on this line
            List<Long> times = new ArrayList<Long>();
            for (int r = 0; r < def.roles.size(); r++) {
                Signal d = sim.drives[r][l];
                for (int i = 0; i < d.size(); i++) {
                    times.add(d.timeAt(i));
                }
            }
            java.util.Collections.sort(times);
            Signal out = null;
            Simulation.Conflict open = null;
            long last = -1;
            for (long tm : times) {
                if (tm == last) {
                    continue;
                }
                last = tm;
                int lvl = resolveAt(ld, l, tm);
                if (out == null) {
                    out = new Signal(ld.name, lvl);
                } else {
                    out.set(tm, lvl);
                }
                if (lvl == Signal.X && open == null) {
                    open = new Simulation.Conflict(ld.name, tm);
                    sim.conflicts.add(open);
                } else if (lvl != Signal.X && open != null) {
                    open.to = tm;
                    open = null;
                }
            }
            if (open != null) {
                open.to = t;
            }
            sim.lines.add(out);
        }
    }

    private int resolveAt(LineDef ld, int l, long tm) {
        boolean any0 = false;
        boolean any1 = false;
        for (int r = 0; r < def.roles.size(); r++) {
            int s = sim.drives[r][l].levelAt(tm);
            if (s == 0) {
                any0 = true;
            } else if (s == 1) {
                any1 = true;
            }
        }
        if (ld.drive == Drive.OPENDRAIN) {
            return any0 ? 0 : 1; // wired-AND with pull-up
        }
        if (any0 && any1) {
            return Signal.X;
        }
        if (any0) {
            return 0;
        }
        if (any1) {
            return 1;
        }
        return ld.idle; // nobody drives: show the idle level
    }

    // ------------------------------------------------------------ computed fields

    public static long compute(Compute c, List<String> over, Map<String, List<Long>> values) {
        return compute(c, over, values, null, null);
    }

    /**
     * @param ordered fields in the order sent, {value, width}; with orderedNames, used by CRC-15
     */
    public static long compute(Compute c, List<String> over, Map<String, List<Long>> values,
            List<long[]> ordered, List<String> orderedNames) {
        if (c == Compute.CRC5_USB || c == Compute.CRC16_USB) {
            // reflected CRCs over the bits in the order they went on the wire
            boolean five = c == Compute.CRC5_USB;
            int crc = five ? 0x1F : 0xFFFF;
            int poly = five ? 0x14 : 0xA001;
            if (ordered != null) {
                for (int i = 0; i < ordered.size(); i++) {
                    if (!over.contains(orderedNames.get(i))) {
                        continue;
                    }
                    long v = ordered.get(i)[0];
                    int w = (int) ordered.get(i)[1];
                    boolean msb = ordered.get(i).length < 3 || ordered.get(i)[2] == 1;
                    for (int k = 0; k < w; k++) {
                        int b = msb ? w - 1 - k : k;
                        int in = (int) ((v >>> b) & 1);
                        int x = (crc ^ in) & 1;
                        crc >>>= 1;
                        if (x != 0) {
                            crc ^= poly;
                        }
                    }
                }
            }
            return crc ^ (five ? 0x1F : 0xFFFF);
        }
        if (c == Compute.CRC15_CAN) {
            int crc = 0;
            if (ordered != null) {
                for (int i = 0; i < ordered.size(); i++) {
                    if (!over.contains(orderedNames.get(i))) {
                        continue;
                    }
                    long v = ordered.get(i)[0];
                    int w = (int) ordered.get(i)[1];
                    for (int b = w - 1; b >= 0; b--) {
                        int in = (int) ((v >>> b) & 1);
                        int next = in ^ ((crc >> 14) & 1);
                        crc = (crc << 1) & 0x7FFF;
                        if (next != 0) {
                            crc ^= 0x4599;
                        }
                    }
                }
            }
            return crc;
        }
        List<Long> all = new ArrayList<Long>();
        for (String n : over) {
            List<Long> v = values.get(n);
            if (v != null) {
                all.addAll(v);
            }
        }
        switch (c) {
            case INVERT:
                return all.isEmpty() ? 0 : ~all.get(all.size() - 1);
            case PARITY_EVEN:
            case PARITY_ODD: {
                int ones = 0;
                for (long v : all) {
                    ones += Long.bitCount(v);
                }
                int p = ones & 1;
                return c == Compute.PARITY_EVEN ? p : 1 - p;
            }
            case SUM8: {
                long s = 0;
                for (long v : all) {
                    s += v;
                }
                return s & 0xFF;
            }
            case XOR8: {
                long x = 0;
                for (long v : all) {
                    x ^= v;
                }
                return x & 0xFF;
            }
            case CRC8: {
                int crc = 0;
                for (long v : all) {
                    crc ^= (int) (v & 0xFF);
                    for (int i = 0; i < 8; i++) {
                        crc = (crc & 0x80) != 0 ? ((crc << 1) ^ 0x07) & 0xFF : (crc << 1) & 0xFF;
                    }
                }
                return crc;
            }
            default:
                return 0;
        }
    }

    static long mask(long v, int width) {
        return width >= 64 ? v : v & ((1L << width) - 1);
    }
}
