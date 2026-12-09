/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import protocollab.model.ProtocolDef;

/**
 * CAN error handling, bit by bit: every node watches the bus while it sends or receives,
 * and the first one to see something wrong destroys the frame with an error flag.
 *
 * <ul>
 * <li>The sender reads back every bit. Sent recessive but saw dominant inside the arbitration
 * field: it lost arbitration (not an error) and becomes a receiver. Anywhere else: bit error.
 * No dominant bit in the ACK slot: ACK error.</li>
 * <li>Receivers check stuffing (6 equal bits = stuff error), the CRC (CRC error, flagged after the
 * ACK delimiter) and the fixed recessive bits (form error). If the CRC is right they pull the ACK
 * slot dominant.</li>
 * <li>Error flag: 6 dominant bits from an error-active node, 6 recessive bits from an error-passive
 * one. Other nodes see the 6 dominant bits as a stuff error and add their own flag. Then 8
 * recessive delimiter bits, 3 intermission bits, and for an error-passive sender 8 more
 * (suspend transmission). Then the sender tries again.</li>
 * <li>Counters (simplified ISO 11898-1): sender error TEC += 8 (not for an ACK error while
 * error-passive when nobody else sent a dominant bit); receiver error REC += 1; every 8 dominant
 * bits after an error flag +8 for everyone; a good frame TEC -= 1, REC -= 1 (above 127 back to 120).
 * TEC or REC 128 and more = error passive, TEC over 255 = bus off: the node stops sending.</li>
 * </ul>
 *
 * Wire faults are evaluated at each bit's sample point. The frame decoder still reads the wire
 * on its own; only the error-frame parts are hidden from it (they are reported as error frames).
 */
public final class CanErrors {

    public static final class Node {
        public final String name;
        public int tec;
        public int rec;
        public boolean busOff;

        Node(String name) {
            this.name = name;
        }

        /** 0 = error active, 1 = error passive, 2 = bus off. */
        public int state() {
            return busOff || tec > 255 ? 2 : (tec >= 128 || rec >= 128) ? 1 : 0;
        }

        public String stateText() {
            return STATES[state()];
        }

        boolean passive() {
            return state() >= 1;
        }
    }

    public static final String[] STATES = {"error active", "error passive", "bus off"};
    public static final String[] STATE_KEYS = {"active", "passive", "busOff"};
    /** A frame is given up after this many attempts (a real controller would keep trying). */
    static final int MAX_ATTEMPTS = 24;
    static final int MAX_BITS = 400000;

    private final Simulation sim;
    private final ProtocolDef def;
    private final Faults.WireSpans spans;
    private final long bit;
    private final int recvRole;
    private final Map<String, Node> nodes = new LinkedHashMap<String, Node>();
    // the whole run, one entry per bit: bus level and what each role drives (0 dominant, 1 recessive)
    private final ByteList bus = new ByteList();
    private final ByteList[] drive;

    private CanErrors(Simulation sim, Faults.WireSpans spans) {
        this.sim = sim;
        this.def = sim.def;
        this.spans = spans;
        this.bit = def.bitTimeNs();
        this.recvRole = def.roles.size() - 1;
        drive = new ByteList[def.roles.size()];
        for (int r = 0; r < drive.length; r++) {
            drive[r] = new ByteList();
        }
        for (String r : def.roles) {
            nodes.put(r, new Node(r));
        }
    }

    /** Does the CAN error model have anything to do for this run? */
    public static boolean applies(Simulation sim, Faults f) {
        if (!"can".equals(sim.def.errorModel) || sim.sourceFrames == null || sim.sourceFrames.isEmpty()) {
            return false;
        }
        if (f != null && f.hasWireFault()) {
            return true;
        }
        for (Map<String, List<Long>> fr : sim.sourceFrames) {
            List<Long> a = fr.get("ACK");
            if (a != null && !a.isEmpty() && a.get(0) == 1) {
                return true; // nobody acknowledges: ACK errors
            }
        }
        return false;
    }

    /** Re-runs the bus with error handling; replaces sim's lines, drives and end time. */
    public static void run(Simulation sim, Faults.WireSpans spans) throws Encoder.EncodeException {
        new CanErrors(sim, spans).go();
    }

    // ------------------------------------------------------------ one frame as the sender means it

    private static final class Tx {
        int role;
        String node;
        byte[] bits;     // stuffed bits SOF..EOF as sent (ACK slot recessive)
        int ackIdx;
        boolean wantAck;
        int arbEnd;      // first bit index after the arbitration field
        String text;
    }

    private Tx prepare(Map<String, List<Long>> frame) throws Encoder.EncodeException {
        Map<String, List<Long>> one = new LinkedHashMap<String, List<Long>>(frame);
        one.remove(Encoder.WITH);
        List<Map<String, List<Long>>> l = new ArrayList<Map<String, List<Long>>>();
        l.add(one);
        Simulation s = Encoder.encode(def, l);
        List<Item> dec = Decoder.decode(def, s.lines, s.endTime);
        if (dec.isEmpty()) {
            throw new Encoder.EncodeException("CAN error model: could not read back a frame");
        }
        Item f = dec.get(0);
        Tx tx = new Tx();
        List<Long> from = frame.get(Encoder.FROM);
        tx.role = def.transmitters.isEmpty() ? 0 : def.roles.indexOf(def.transmitters.get(
                from != null && !from.isEmpty() && from.get(0) < def.transmitters.size() ? from.get(0).intValue() : 0));
        tx.node = def.roles.get(tx.role);
        int n = (int) Math.round((double) (f.t1 - f.t0) / bit);
        tx.bits = new byte[n];
        long ackT = -1;
        for (Item c : f.children) {
            if ("ACK".equals(c.name)) {
                ackT = c.t0;
            }
        }
        for (int k = 0; k < n; k++) {
            long t = f.t0 + k * bit + bit / 2;
            tx.bits[k] = (byte) (s.drives[tx.role][0].levelAt(t) == 0 ? 0 : 1);
        }
        tx.ackIdx = ackT < 0 ? -1 : (int) Math.round((double) (ackT - f.t0) / bit);
        tx.wantAck = ackT >= 0 && s.drives[recvRole][0].levelAt(ackT + bit / 2) == 0;
        if (tx.ackIdx >= 0) {
            tx.bits[tx.ackIdx] = 1;
        }
        // the arbitration field: SOF, ID and RTR (standard, destuffed bits 0-12) or up to the
        // extended RTR bit (bits 0-32). A recessive bit read back as dominant there is lost arbitration.
        int run = 0;
        int last = -1;
        int di = 0;
        int pos12 = n - 1;
        int pos32 = n - 1;
        int ide = 0;
        for (int k = 0; k < n; k++) {
            int v = tx.bits[k];
            if (run == 5) {
                run = 1;
                last = v;
                continue; // stuff bit
            }
            run = v == last ? run + 1 : 1;
            last = v;
            if (di == 12) {
                pos12 = k;
            } else if (di == 13) {
                ide = v;
            } else if (di == 32) {
                pos32 = k;
            }
            di++;
        }
        tx.arbEnd = (ide == 1 ? pos32 : pos12) + 1;
        tx.text = f.label;
        return tx;
    }

    // ------------------------------------------------------------ the run

    private void go() throws Encoder.EncodeException {
        sim.canLog.clear();
        sim.canNodes.clear();
        sim.errorFrames.clear();
        sim.errorSpans.clear();
        sim.arbitration.clear();
        sim.stuffBits = 0;
        idle(1);
        List<Tx> queue = new ArrayList<Tx>();
        for (Map<String, List<Long>> fr : sim.sourceFrames) {
            queue.add(prepare(fr));
        }
        boolean together = false;
        for (Map<String, List<Long>> fr : sim.sourceFrames) {
            together |= fr.containsKey(Encoder.WITH);
        }
        if (together) {
            sim.canLog.add("Note: with the error model running, frames marked WITH=PREV are sent one after the other.");
        }
        stopped:
        for (int qi = 0; qi < queue.size(); qi++) {
            Tx tx = queue.get(qi);
            Node sender = nodes.get(tx.node);
            for (int attempt = 1; ; attempt++) {
                if (sender.busOff && !recover(sender)) {
                    sim.canLog.add(at(bus.size()) + ": " + tx.node + " is bus off and the bus never goes quiet, so frame "
                            + (qi + 1) + " (" + tx.text + ") is not sent.");
                    break;
                }
                if (attempt > MAX_ATTEMPTS) {
                    sim.canLog.add(at(bus.size()) + ": the simulation gives up frame " + (qi + 1) + " after "
                            + MAX_ATTEMPTS + " tries (a real controller would keep trying).");
                    break;
                }
                if (!waitForIdle(tx)) {
                    sim.canLog.add(at(bus.size()) + ": the bus never becomes free again, so nothing more can be sent.");
                    break stopped;
                }
                if (bus.size() > MAX_BITS) {
                    sim.canLog.add("Stopped: the run got too long.");
                    break stopped;
                }
                if (attempt(tx, qi, sender)) {
                    break;
                }
            }
        }
        idle(1);
        build();
        for (Node n : nodes.values()) {
            if (def.roles.indexOf(n.name) >= 0) {
                sim.canNodes.add(n);
            }
        }
    }

    /** Waits for 11 recessive bits in a row (bus idle), counting dominant bits after an error. */
    private boolean waitForIdle(Tx tx) {
        int rec = 0;
        int waited = 0;
        // the bits already in place at the end (intermission etc.) count too
        for (int k = bus.size() - 1; k >= 0 && rec < 11 && bus.get(k) == 1; k--) {
            rec++;
        }
        if (rec >= 11 || bus.size() <= 1) {
            return true;
        }
        rec = 0;
        while (rec < 11) {
            if (++waited > 20000) {
                return false;
            }
            int v = wire(bus.size(), 1);
            push(v, null);
            rec = v == 1 ? rec + 1 : 0;
        }
        return true;
    }

    /** Appends one bit. drives: per role 0/1, or null for all released. */
    private void push(int busLevel, int[] drives) {
        bus.add((byte) busLevel);
        for (int r = 0; r < drive.length; r++) {
            drive[r].add((byte) (drives == null ? 1 : drives[r]));
        }
    }

    private void idle(int n) {
        for (int k = 0; k < n; k++) {
            push(wire(bus.size(), 1), null);
        }
    }

    /** The bus at global bit g, when the drivers together put level on it: faults are applied at the sample point. */
    private int wire(int g, int level) {
        return spans.levelAt(0, g * bit + bit / 2, level);
    }

    /** One try at sending a frame. Returns true if it went through. */
    private boolean attempt(Tx tx, int qi, Node sender) {
        int g0 = bus.size();
        int nb = tx.bits.length;
        int recv = recvRole;
        // who is listening: every node but the sender that is not bus off
        List<Node> receivers = new ArrayList<Node>();
        for (Node n : nodes.values()) {
            if (n != sender && !n.busOff) {
                receivers.add(n);
            }
        }
        boolean recvPresent = !receivers.isEmpty();
        boolean recvPassive = true;
        for (Node n : receivers) {
            recvPassive &= n.passive();
        }
        boolean sPassive = sender.passive();
        int T = nb + 40;
        byte[] b = new byte[T];
        byte[] sOut = new byte[T];
        byte[] rOut = new byte[T];
        int sErrAt = -1;
        int rErrAt = -1;
        int lostAt = -1;
        String sErr = "";
        String rErr = "";
        // receiver state
        int phase = 0;
        int runVal = -1;
        int runLen = 0;
        int total = -1;
        int eof = 0;
        int rAckAt = -1;
        boolean crcOk = false;
        boolean rAckOk = false;
        boolean rDone = false;
        List<Integer> d = new ArrayList<Integer>();
        int end = T;
        for (int t = 0; t < T; t++) {
            int s;
            if (sErrAt >= 0) {
                int k = t - sErrAt - 1;
                s = k >= 0 && k < 6 && !sPassive ? 0 : 1;
            } else if (lostAt >= 0) {
                s = 1;
            } else {
                s = t < nb ? tx.bits[t] : 1;
            }
            int rx = 1;
            if (recvPresent) {
                if (rErrAt >= 0) {
                    int k = t - rErrAt - 1;
                    if (k >= 0 && k < 6 && !recvPassive) {
                        rx = 0;
                    }
                } else if (t == rAckAt && rAckOk) {
                    rx = 0;
                }
            }
            int v = wire(g0 + t, s & rx);
            b[t] = (byte) v;
            sOut[t] = (byte) s;
            rOut[t] = (byte) rx;
            if (sErrAt < 0 && lostAt < 0 && t < nb) { // the sender reads back what it sent
                if (t == tx.ackIdx) {
                    if (v == 1) {
                        sErrAt = t;
                        sErr = "ACK error: nobody pulled the ACK slot dominant";
                    }
                } else if (v != s) {
                    if (t < tx.arbEnd && s == 1) {
                        lostAt = t; // lost arbitration: not an error, it listens from now on
                    } else {
                        sErrAt = t;
                        sErr = "bit error: sent " + (s == 1 ? "recessive" : "dominant") + " but read "
                                + (v == 1 ? "recessive" : "dominant");
                    }
                }
            }
            if (recvPresent && rErrAt < 0 && !rDone) { // the receivers parse what they see
                if (phase == 0) {
                    if (runLen == 5) {
                        if (v == runVal) {
                            rErrAt = t;
                            rErr = "stuff error: 6 equal bits in a row";
                        } else {
                            runVal = v;
                            runLen = 1;
                            if (total > 0 && d.size() == total) {
                                phase = 1; // the stuff bit after the last CRC bit
                            }
                        }
                    } else {
                        runLen = v == runVal ? runLen + 1 : 1;
                        runVal = v;
                        d.add(v);
                        int nd = d.size();
                        if (nd == 19 && d.get(13) == 0) {
                            int dlc = (d.get(15) << 3) | (d.get(16) << 2) | (d.get(17) << 1) | d.get(18);
                            total = 19 + (d.get(12) == 1 ? 0 : Math.min(dlc, 8) * 8) + 15;
                        } else if (nd == 39 && d.get(13) == 1) {
                            int dlc = (d.get(35) << 3) | (d.get(36) << 2) | (d.get(37) << 1) | d.get(38);
                            total = 39 + (d.get(32) == 1 ? 0 : Math.min(dlc, 8) * 8) + 15;
                        }
                        if (total > 0 && nd == total) {
                            int calc = crc15(d, total - 15);
                            int got = 0;
                            for (int i = total - 15; i < total; i++) {
                                got = (got << 1) | d.get(i);
                            }
                            crcOk = calc == got;
                            phase = runLen == 5 ? 0 : 1;
                        }
                    }
                } else if (phase == 1) { // CRC delimiter
                    if (v == 0) {
                        rErrAt = t;
                        rErr = "form error: the CRC delimiter was dominant";
                    } else {
                        phase = 2;
                        rAckAt = t + 1;
                        rAckOk = crcOk && tx.wantAck;
                    }
                } else if (phase == 2) {
                    phase = 3; // ACK slot
                } else if (phase == 3) { // ACK delimiter; a CRC error is flagged right after it
                    if (!crcOk) {
                        rErrAt = t;
                        rErr = "CRC error: the CRC did not match";
                    } else if (v == 0) {
                        rErrAt = t;
                        rErr = "form error: the ACK delimiter was dominant";
                    } else {
                        phase = 4;
                        eof = 0;
                    }
                } else if (phase == 4) {
                    if (v == 0 && eof < 6) {
                        rErrAt = t;
                        rErr = "form error: a dominant bit in the end of frame";
                    } else if (++eof >= 7) {
                        rDone = true;
                    }
                }
            }
            if (sErrAt < 0 && rErrAt < 0 && t >= nb - 1 && (rDone || !recvPresent)) {
                end = t + 1;
                break;
            }
            if ((sErrAt >= 0 || rErrAt >= 0)
                    && t >= Math.max(sErrAt >= 0 ? sErrAt + 6 : 0, rErrAt >= 0 ? rErrAt + 6 : 0)) {
                end = t + 1;
                break;
            }
        }
        for (int t = 0; t < end; t++) {
            int[] dr = new int[drive.length];
            java.util.Arrays.fill(dr, 1);
            dr[tx.role] = sOut[t];
            dr[recv] = rOut[t];
            push(b[t], dr);
        }
        if (lostAt >= 0) {
            sim.canLog.add(at(g0 + lostAt) + ": " + tx.node + " sent a recessive bit in the arbitration field but read "
                    + "dominant, so it stopped (lost arbitration, no error) and listened.");
        }
        boolean anyErr = sErrAt >= 0 || rErrAt >= 0;
        if (!anyErr && lostAt < 0 && (!recvPresent || rDone)) {
            // the stuff bits that went out
            sim.stuffBits += countStuff(tx.bits, tx.ackIdx < 0 ? tx.bits.length : tx.ackIdx - 1);
            sender.tec = Math.max(0, sender.tec - 1);
            for (Node n : receivers) {
                n.rec = n.rec > 127 ? 120 : Math.max(0, n.rec - 1);
            }
            intermission(qi);
            return true;
        }
        if (!anyErr) {
            return false; // lost arbitration and nobody complained: just try again
        }
        // ---- error frame
        int flagStart = Math.min(sErrAt >= 0 ? sErrAt + 1 : Integer.MAX_VALUE, rErrAt >= 0 ? rErrAt + 1 : Integer.MAX_VALUE);
        int flagEnd = end; // local index after the last flag bit
        StringBuilder why = new StringBuilder();
        List<String> changes = new ArrayList<String>();
        int[] before = snapshot();
        if (sErrAt >= 0) {
            why.append(tx.node).append(" found a ").append(sErr);
            boolean ackExempt = sPassive && sErr.startsWith("ACK") && !dominantAfter(b, sErrAt, end);
            if (!ackExempt) {
                sender.tec += 8;
            } else {
                why.append(" (error passive, so its TEC stays the same)");
            }
        }
        if (rErrAt >= 0) {
            if (why.length() > 0) {
                why.append("; ");
            }
            why.append("the receivers found a ").append(rErr);
            for (Node n : receivers) {
                n.rec += 1;
            }
            if (lostAt >= 0) {
                sender.rec += 1; // it was listening too
            }
        }
        if (sErrAt >= 0 && rErrAt < 0 && sPassive) {
            why.append(" (a passive error flag is recessive, so the receivers did not notice it)");
        }
        int gFlag = g0 + flagStart;
        int gFlagEnd = g0 + flagEnd;
        // after the flags: wait for the bus to be recessive; every 8 dominant bits cost everyone 8 more
        int dom = 0;
        int guard = 0;
        while (true) {
            int v = wire(bus.size(), 1);
            if (v == 1) {
                break;
            }
            push(v, null);
            if (++dom % 8 == 0) {
                if (!sender.busOff) {
                    sender.tec += 8;
                }
                for (Node n : receivers) {
                    n.rec += 8;
                }
            }
            if (++guard > 4000) {
                break;
            }
        }
        if (dom > 0) {
            changes.add("the bus stayed dominant for " + dom + " more bits after the flag (+8 for every 8)");
        }
        int gDelim = bus.size();
        idle(8); // error delimiter
        int gIfs = bus.size();
        idle(3); // intermission
        int gSuspend = bus.size();
        boolean suspend = sender.passive() && !sender.busOff;
        if (suspend) {
            idle(8);
        }
        int gEnd = bus.size();
        for (Node n : nodes.values()) {
            if (n.tec > 255 && !n.busOff) {
                n.busOff = true;
            }
        }
        int[] after = snapshot();
        int idx = 0;
        for (Node n : nodes.values()) {
            int sb = stateOf(before[idx * 2], before[idx * 2 + 1], false);
            if (n.state() != sb) {
                changes.add(n.name + " is now " + n.stateText().toUpperCase(java.util.Locale.ROOT)
                        + " (TEC " + n.tec + ", REC " + n.rec + ")");
            }
            idx++;
        }
        // the error frame as decoded items
        Item ef = new Item(Item.Kind.FRAME, "Error frame", gFlag * bit);
        ef.t1 = gEnd * bit;
        ef.error = why.toString();
        ef.label = "ERROR FRAME: " + why;
        ef.caption = "Error frame. " + why + ". The frame is destroyed and " + tx.node
                + (sender.busOff ? " is bus off, so it will not send it again." : " sends it again.")
                + counters() + (changes.isEmpty() ? "" : " " + join(changes) + ".");
        ef.children.add(part("ERROR FLAG", gFlag, gFlagEnd, (sPassive && rErrAt < 0) || (recvPassive && sErrAt < 0)
                ? "Error flag: 6 bits. An error-active node sends them dominant, an error-passive one recessive. "
                + "Six equal dominant bits break the stuffing rule on purpose, so every node notices."
                : "Error flag: 6 dominant bits on purpose. That breaks the stuffing rule, so every other node "
                + "sees an error too and adds its own flag (so a flag can look up to 12 bits long).", ef));
        ef.children.get(0).error = "error flag";
        if (dom > 0) {
            ef.children.add(part("STILL DOMINANT", gFlagEnd, gDelim, "The bus stays dominant: every 8 dominant bits "
                    + "after an error flag cost each node 8 more on its counter.", ef));
        }
        ef.children.add(part("ERROR DELIM", gDelim, gIfs, "Error delimiter: 8 recessive bits.", ef));
        ef.children.add(part("IFS", gIfs, gSuspend, "Intermission: 3 recessive bits before anyone may send.", ef));
        if (suspend) {
            ef.children.add(part("SUSPEND", gSuspend, gEnd, "Suspend transmission: an error-passive sender waits "
                    + "8 more bits, so the other nodes get a chance to send first.", ef));
        }
        for (Node n : nodes.values()) {
            ef.values.put("TEC." + n.name, (long) n.tec);
            ef.values.put("REC." + n.name, (long) n.rec);
            ef.values.put("STATE." + n.name, (long) n.state());
        }
        sim.errorFrames.add(ef);
        sim.errorSpans.add(new long[]{gFlag * bit, gEnd * bit});
        sim.canLog.add(at(gFlag - 1) + ": error frame on frame " + (qi + 1) + " (" + tx.text + "): " + why + "."
                + counters() + (changes.isEmpty() ? "" : " " + join(changes) + "."));
        return false;
    }

    /** Recovery bits a bus-off node must see: 128 times 11 recessive bits in a row. */
    static final int RECOVERY_RUNS = 128;

    /**
     * Bus-off recovery: the node listens until it has seen 128 runs of 11 recessive bits, then
     * starts again as error active with both counters at 0. (Many controllers do this by
     * themselves; some wait for the software to ask.) Returns false if the bus never goes quiet.
     */
    private boolean recover(Node n) {
        int g0 = bus.size();
        int runs = 0;
        int rec = 0;
        int guard = 0;
        while (runs < RECOVERY_RUNS) {
            if (++guard > 200000) {
                return false;
            }
            int v = wire(bus.size(), 1);
            push(v, null);
            rec = v == 1 ? rec + 1 : 0;
            if (rec == 11) {
                runs++;
                rec = 0;
            }
        }
        n.busOff = false;
        n.tec = 0;
        n.rec = 0;
        int g1 = bus.size();
        Item it = new Item(Item.Kind.FRAME, "Bus off", g0 * bit);
        it.t1 = g1 * bit;
        it.label = n.name + " is bus off: it waits for 128 \u00D7 11 recessive bits, then starts again";
        it.caption = n.name + " sends nothing while it is bus off. After seeing the bus quiet for 128 \u00D7 11 bits ("
                + (g1 - g0) + " bits here) it comes back as error active, with TEC and REC at 0.";
        it.children.add(part("BUS OFF", g0, g1, it.caption, it));
        it.values.put("STATE." + n.name, 2L);
        sim.errorFrames.add(it);
        sim.errorSpans.add(new long[]{g0 * bit, g1 * bit});
        sim.canLog.add(at(g1) + ": " + n.name + " recovered from bus off after " + RECOVERY_RUNS
                + " \u00D7 11 recessive bits; TEC and REC are back to 0.");
        return true;
    }

    /**
     * The 3 intermission bits after a frame. A dominant bit in the first two means some node
     * needs more time (or a fault hit the bus): an overload frame follows, 6 dominant bits and
     * 8 recessive ones, with no error counted. Then intermission again.
     */
    private void intermission(int qi) {
        for (int round = 0; round < 3; round++) {
            boolean overload = false;
            for (int k = 0; k < 3; k++) {
                int v = wire(bus.size(), 1);
                push(v, null);
                if (v == 0 && k < 2) {
                    overload = true;
                    break;
                }
            }
            if (!overload) {
                return;
            }
            int gf = bus.size();
            for (int k = 0; k < 6; k++) {
                int[] dr = new int[drive.length];
                java.util.Arrays.fill(dr, 1);
                dr[recvRole] = 0;
                push(wire(bus.size(), 0), dr);
            }
            int gd = bus.size();
            idle(8);
            int ge = bus.size();
            Item it = new Item(Item.Kind.FRAME, "Overload frame", gf * bit);
            it.t1 = ge * bit;
            it.label = "OVERLOAD FRAME: a dominant bit in the intermission after frame " + (qi + 1);
            it.caption = "Overload frame: a node saw a dominant bit during the intermission (here a fault), so it "
                    + "sends 6 dominant bits to delay the next frame, then 8 recessive delimiter bits. It is not an "
                    + "error: no frame is destroyed and no counter changes.";
            it.children.add(part("OVERLOAD FLAG", gf, gd, "Overload flag: 6 dominant bits.", it));
            it.children.add(part("OVERLOAD DELIM", gd, ge, "Overload delimiter: 8 recessive bits.", it));
            sim.errorFrames.add(it);
            sim.errorSpans.add(new long[]{gf * bit, ge * bit});
            sim.canLog.add(at(gf - 1) + ": a dominant bit in the intermission after frame " + (qi + 1)
                    + ": overload frame (no error, the counters do not change).");
        }
    }

    private static Item part(String name, int g0, int g1, String caption, Item frame) {
        Item it = new Item(Item.Kind.COND, name, 0);
        it.label = name;
        it.caption = caption;
        it.t0 = g0;
        it.t1 = g1;
        return it;
    }

    private int[] snapshot() {
        int[] s = new int[nodes.size() * 2];
        int i = 0;
        for (Node n : nodes.values()) {
            s[i++] = n.tec;
            s[i++] = n.rec;
        }
        return s;
    }

    private static int stateOf(int tec, int rec, boolean busOff) {
        return busOff || tec > 255 ? 2 : (tec >= 128 || rec >= 128) ? 1 : 0;
    }

    private String counters() {
        StringBuilder sb = new StringBuilder(" Counters now:");
        for (Node n : nodes.values()) {
            sb.append(' ').append(n.name).append(" TEC ").append(n.tec).append(" REC ").append(n.rec).append(',');
        }
        sb.setLength(sb.length() - 1);
        return sb.append('.').toString();
    }

    private static boolean dominantAfter(byte[] b, int from, int end) {
        for (int k = from + 1; k <= from + 6 && k < end; k++) {
            if (b[k] == 0) {
                return true;
            }
        }
        return false;
    }

    private static int countStuff(byte[] bits, int upTo) {
        int run = 0;
        int last = -1;
        int n = 0;
        for (int k = 0; k < upTo; k++) {
            byte v = bits[k];
            if (run == 5) {
                n++;
                run = 1;
                last = v;
                continue;
            }
            run = v == last ? run + 1 : 1;
            last = v;
        }
        return n;
    }

    static int crc15(List<Integer> b, int n) {
        int crc = 0;
        for (int i = 0; i < n; i++) {
            int nxt = b.get(i) ^ ((crc >> 14) & 1);
            crc = (crc << 1) & 0x7FFF;
            if (nxt == 1) {
                crc ^= 0x4599;
            }
        }
        return crc;
    }

    private String at(int g) {
        long t = Math.max(0, g) * bit;
        return t >= 1000000 ? String.format(java.util.Locale.ROOT, "%.3f ms", t / 1e6)
                : String.format(java.util.Locale.ROOT, "%.1f µs", t / 1e3);
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(s);
        }
        return sb.toString();
    }

    /** Turns the bit lists into the simulation's signals (before the faults are drawn onto the wire). */
    private void build() {
        sim.lines.clear();
        String ln = def.lines.get(0).name;
        Signal w = new Signal(ln, 1);
        for (int g = 0; g < bus.size(); g++) {
            w.set(g * bit, driven(g));
        }
        sim.lines.add(w);
        for (int r = 0; r < drive.length; r++) {
            Signal s = new Signal(def.roles.get(r) + "." + ln, Simulation.RELEASED_LEVEL);
            for (int g = 0; g < drive[r].size(); g++) {
                s.set(g * bit, drive[r].get(g) == 0 ? 0 : Simulation.RELEASED_LEVEL);
            }
            sim.drives[r][0] = s;
        }
        sim.endTime = bus.size() * bit;
        // error-frame item times were bit numbers: turn them into ns
        for (Item ef : sim.errorFrames) {
            for (Item c : ef.children) {
                c.t0 *= bit;
                c.t1 *= bit;
            }
        }
    }

    /** The level the drivers put on the bus at bit g (faults are drawn onto the wire later). */
    private int driven(int g) {
        for (ByteList d : drive) {
            if (d.get(g) == 0) {
                return 0;
            }
        }
        return 1;
    }

    /** Growable byte array. */
    private static final class ByteList {
        byte[] a = new byte[1024];
        int n;

        void add(byte v) {
            if (n == a.length) {
                a = java.util.Arrays.copyOf(a, n * 2);
            }
            a[n++] = v;
        }

        byte get(int i) {
            return a[i];
        }

        int size() {
            return n;
        }
    }
}
