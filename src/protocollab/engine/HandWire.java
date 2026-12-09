/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.Drive;
import protocollab.model.ProtocolDef.LineDef;

/**
 * Hand-drive mode: the learner is the transmitter. Time is cut into equal slots; in each
 * slot every line has a level the learner chose. The decoder then reads the result exactly
 * as it reads the encoder's output, so a hand-made frame decodes (or fails) for real.
 *
 * Script form, used by lessons and for copy/paste: tokens split by spaces. NAME=0 or NAME=1
 * sets a line; "|" ends a slot (levels carry over into the next one); "|3" ends a slot and
 * repeats it three times in total. Example (UART 0x55, LSB first):
 * <pre>TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 |</pre>
 */
public final class HandWire {

    public final ProtocolDef def;
    /** Length of one slot in ns. */
    public long slotNs;
    /** levels.get(k)[line]: the level in slot k. The last entry is the slot being edited ("now"). */
    private final List<int[]> slots = new ArrayList<int[]>();

    public HandWire(ProtocolDef def) {
        this.def = def;
        this.slotNs = defaultSlot(def);
        clear();
    }

    /** One bit time for UART-style protocols, half a bit for clocked and Manchester, an eighth for pulse codes. */
    public static long defaultSlot(ProtocolDef def) {
        long bit = def.bitTimeNs();
        switch (def.encoding.type) {
            case CLOCKED:
            case MANCHESTER:
                return Math.max(1, bit / 2);
            case PULSE:
                return Math.max(1, bit / 8);
            case PULSE_DISTANCE:
                return bit;
            default:
                return bit;
        }
    }

    /** Back to idle: two idle slots, then the slot being edited. */
    public void clear() {
        slots.clear();
        int[] idle = new int[def.lines.size()];
        for (int i = 0; i < idle.length; i++) {
            idle[i] = def.lines.get(i).idle;
        }
        slots.add(idle.clone());
        slots.add(idle.clone());
        slots.add(idle.clone());
    }

    public int size() {
        return slots.size();
    }

    /** Index of the slot being edited. */
    public int now() {
        return slots.size() - 1;
    }

    public int level(int line) {
        return slots.get(now())[line];
    }

    public int levelIn(int slot, int line) {
        return slots.get(slot)[line];
    }

    public void set(int line, int level) {
        slots.get(now())[line] = level;
    }

    public void toggle(int line) {
        set(line, 1 - level(line));
    }

    /** Finishes the current slot; the next one starts with the same levels. */
    public void next(int times) {
        for (int k = 0; k < times; k++) {
            slots.add(slots.get(now()).clone());
        }
    }

    /** Removes the slot being edited (the one before becomes editable). Never removes the idle slots. */
    public boolean undo() {
        if (slots.size() <= 3) {
            return false;
        }
        slots.remove(slots.size() - 1);
        return true;
    }

    public long nowTime() {
        return now() * slotNs;
    }

    /** Slots where a simulated I2C chip pulls SDA low (its ACK), or null if this bus has no chips. */
    private boolean[] chipPulls() {
        if (def.devices.isEmpty() || def.encoding.clock == null || def.lines.size() != 2) {
            return null;
        }
        int scl = def.lineIndex(def.encoding.clock);
        int sdaI = 1 - scl;
        if (scl < 0) {
            return null;
        }
        java.util.Set<Long> addrs = new java.util.HashSet<Long>();
        for (ProtocolDef.DeviceDef d : def.devices) {
            addrs.add(d.address);
        }
        int ns = slots.size();
        boolean[] pull = new boolean[ns];
        boolean listening = false;
        boolean acking = false;
        boolean waitAck = false;
        boolean ackRise = false;
        boolean match = false;
        int rw = 0;
        int bits = 0;
        int val = 0;
        int byteIdx = 0;
        int prevSda = slots.get(0)[sdaI];
        for (int k = 1; k < ns; k++) {
            pull[k] = acking;
            int sclPrev = slots.get(k - 1)[scl];
            int sclNow = slots.get(k)[scl];
            int sda = slots.get(k)[sdaI] & (acking ? 0 : 1);
            if (sclPrev == 1 && sclNow == 1 && !acking) {
                if (prevSda == 1 && sda == 0) { // START (or repeated START)
                    listening = true;
                    bits = 0;
                    val = 0;
                    byteIdx = 0;
                    waitAck = false;
                    ackRise = false;
                } else if (prevSda == 0 && sda == 1) { // STOP
                    listening = false;
                }
            }
            if (listening && sclPrev == 0 && sclNow == 1) {
                if (waitAck) {
                    ackRise = true;
                } else if (bits < 8) {
                    val = (val << 1) | sda;
                    bits++;
                }
            }
            if (listening && sclPrev == 1 && sclNow == 0) {
                if (bits == 8 && !waitAck) {
                    if (byteIdx == 0) {
                        match = addrs.contains((long) (val >> 1));
                        rw = val & 1;
                    }
                    // a chip ACKs its address, and every byte written to it
                    acking = match && (byteIdx == 0 || rw == 0);
                    waitAck = true;
                } else if (waitAck && ackRise) {
                    acking = false;
                    waitAck = false;
                    ackRise = false;
                    bits = 0;
                    val = 0;
                    byteIdx++;
                }
            }
            prevSda = sda;
        }
        return pull;
    }

    /** The wire as a simulation: the first role drives everything the learner set; chips answer with ACKs. */
    public Simulation build() {
        Simulation sim = new Simulation(def);
        int n = def.lines.size();
        boolean[] chip = chipPulls();
        int sdaLine = chip == null ? -1 : 1 - def.lineIndex(def.encoding.clock);
        int slaveRole = def.roles.indexOf("slave") >= 0 ? def.roles.indexOf("slave") : def.roles.size() - 1;
        // after the slot being edited, hold its levels for two more slots so the decoder sees the end
        long end = (slots.size() + 2) * slotNs;
        for (int i = 0; i < n; i++) {
            LineDef ld = def.lines.get(i);
            Signal s = new Signal(ld.name, slots.get(0)[i]);
            for (int k = 1; k < slots.size(); k++) {
                s.set(k * slotNs, i == sdaLine && chip[k] ? 0 : slots.get(k)[i]);
            }
            sim.lines.add(s);
            for (int r = 0; r < def.roles.size(); r++) {
                Signal d = new Signal(def.roles.get(r) + "." + ld.name, Simulation.RELEASED_LEVEL);
                if (r == 0) {
                    for (int k = 0; k < slots.size(); k++) {
                        int v = slots.get(k)[i];
                        int shown = v == 0 ? 0 : ld.drive == Drive.OPENDRAIN ? Simulation.RELEASED_LEVEL : 1;
                        d.set(k * slotNs, shown);
                    }
                }
                if (r == slaveRole && i == sdaLine && r != 0) {
                    for (int k = 0; k < slots.size(); k++) {
                        d.set(k * slotNs, chip[k] ? 0 : Simulation.RELEASED_LEVEL);
                    }
                }
                sim.drives[r][i] = d;
            }
        }
        sim.endTime = end;
        Carrier.apply(sim);
        return sim;
    }

    // ------------------------------------------------------------ script

    /** Writes the slots after the two idle ones as a script; only changes are written. */
    public String script() {
        StringBuilder sb = new StringBuilder();
        int[] prev = slots.get(1);
        int run = 0;
        String pending = null;
        for (int k = 2; k < slots.size(); k++) {
            StringBuilder slot = new StringBuilder();
            int[] cur = slots.get(k);
            for (int i = 0; i < cur.length; i++) {
                if (cur[i] != prev[i]) {
                    slot.append(def.lines.get(i).name).append('=').append(cur[i]).append(' ');
                }
            }
            if (k == slots.size() - 1) {
                // the slot being edited: write its changes, without closing it
                if (pending != null) {
                    flush(sb, pending, run);
                    pending = null;
                }
                sb.append(slot);
                break;
            }
            String s = slot.toString();
            if (pending != null && s.isEmpty() && run > 0) {
                run++;
            } else {
                if (pending != null) {
                    flush(sb, pending, run);
                }
                pending = s;
                run = 1;
            }
            prev = cur;
        }
        if (pending != null) {
            flush(sb, pending, run);
        }
        return sb.toString().trim();
    }

    private static void flush(StringBuilder sb, String slot, int run) {
        sb.append(slot).append(run > 1 ? "|" + run + " " : "| ");
    }

    /** Replaces everything after the idle slots by a script. Returns an error message, or null. */
    public String load(String script) {
        clear();
        if (script == null) {
            return null;
        }
        for (String tok : script.trim().split("\\s+")) {
            if (tok.isEmpty()) {
                continue;
            }
            if (tok.startsWith("|")) {
                int times = 1;
                if (tok.length() > 1) {
                    try {
                        times = Integer.parseInt(tok.substring(1));
                    } catch (NumberFormatException e) {
                        return "\"" + tok + "\": after | put the number of slots, like |3";
                    }
                    if (times < 1 || times > 10000) {
                        return "\"" + tok + "\": the count must be 1 to 10000";
                    }
                }
                next(times);
                continue;
            }
            int eq = tok.indexOf('=');
            if (eq <= 0) {
                return "\"" + tok + "\": write LINE=0, LINE=1 or | (next slot)";
            }
            String name = tok.substring(0, eq);
            int li = def.lineIndex(name);
            if (li < 0) {
                List<String> names = new ArrayList<String>();
                for (LineDef ld : def.lines) {
                    names.add(ld.name);
                }
                return "\"" + name + "\" is not a line of " + def.name + " (lines: " + names + ")";
            }
            String v = tok.substring(eq + 1);
            if (!v.equals("0") && !v.equals("1")) {
                return "\"" + tok + "\": a line can only be 0 or 1";
            }
            set(li, Integer.parseInt(v));
            if (slots.size() > 200000) {
                return "the script is too long";
            }
        }
        return null;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int[] s : slots) {
            sb.append(Arrays.toString(s));
        }
        return sb.toString();
    }
}
