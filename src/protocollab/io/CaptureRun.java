/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.io;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import protocollab.engine.Signal;
import protocollab.engine.Simulation;
import protocollab.model.ProtocolDef;

/**
 * Puts a recorded capture on the lines of a protocol so the normal decoder can read it: which
 * channel is which line, whether a line is inverted (an IR receiver's output is low while the
 * light is on), and which part of the recording to use.
 */
public final class CaptureRun {

    /** Channel index for "this line is not recorded, keep it high". */
    public static final int ALWAYS_HIGH = -2;
    /** Channel index for "this line is not recorded, keep it low". */
    public static final int ALWAYS_LOW = -3;

    public final Capture capture;
    /** For each line of the protocol: channel index, ALWAYS_HIGH or ALWAYS_LOW. */
    public int[] channelFor;
    public boolean[] invert;
    /** Part of the recording to use (ns from its start). */
    public long from;
    public long to;
    /** The protocol the mapping was made for. */
    private String forDef;

    public CaptureRun(Capture capture) {
        this.capture = capture;
        this.from = 0;
        this.to = capture.endNs;
    }

    /** Makes sure the mapping fits this protocol: kept if it was made for it, else matched again. */
    public void fit(ProtocolDef def) {
        String key = def.name + "|" + def.lines.size();
        if (key.equals(forDef) && channelFor != null && channelFor.length == def.lines.size()) {
            return;
        }
        forDef = key;
        channelFor = autoMatch(capture, def);
        invert = new boolean[def.lines.size()];
    }

    // ------------------------------------------------------------ matching

    /** Usual names for the same wire, first one is the line's role. */
    private static final String[][] ALIASES = {
        {"SCL", "SCK", "CLK", "CLOCK", "SCLK", "SPC"},
        {"SCK", "SCL", "CLK", "CLOCK", "SCLK", "SPC"},
        {"SDA", "DATA", "SDIO", "DAT"},
        {"MOSI", "COPI", "SDO", "DOUT", "DIN", "SI", "SDI", "TXD"},
        {"MISO", "CIPO", "SDI", "DIN", "DOUT", "SO", "SDO", "RXD"},
        {"CS", "SS", "NSS", "CSN", "NCS", "SSN", "CE", "EN"},
        {"TX", "TXD", "RX", "RXD", "UART", "SERIAL", "DATA"},
        {"RX", "RXD", "TX", "TXD", "UART", "SERIAL", "DATA"},
        {"CAN", "CANRX", "CAN_RX", "RXCAN", "CANH", "CAN_H"},
        {"DP", "D+", "DPLUS", "USB_DP", "USBDP"},
        {"DM", "D-", "DMINUS", "USB_DM", "USBDM"},
        {"DQ", "1W", "ONEWIRE", "1WIRE", "OW", "DATA"},
        {"IR", "IRRX", "IR_RX", "RECEIVER", "REMOTE", "DATA"},
        {"OUT", "IR", "IRRX", "IR_RX", "RECEIVER", "REMOTE", "TSOP", "VS1838", "DATA"},
        {"DIN", "DATA", "DI", "LED", "WS2812", "NEOPIXEL"}};

    static int[] autoMatch(Capture cap, ProtocolDef def) {
        int n = def.lines.size();
        int[] map = new int[n];
        Arrays.fill(map, Integer.MIN_VALUE);
        boolean[] used = new boolean[cap.channels.size()];
        // 1. same name
        for (int i = 0; i < n; i++) {
            int c = find(cap, used, def.lines.get(i).name);
            if (c >= 0) {
                map[i] = c;
                used[c] = true;
            }
        }
        // 2. usual names for the same wire
        for (int i = 0; i < n; i++) {
            if (map[i] != Integer.MIN_VALUE) {
                continue;
            }
            String ln = norm(def.lines.get(i).name);
            for (String[] a : ALIASES) {
                if (!norm(a[0]).equals(ln)) {
                    continue;
                }
                for (int k = 1; k < a.length && map[i] == Integer.MIN_VALUE; k++) {
                    int c = find(cap, used, a[k]);
                    if (c >= 0) {
                        map[i] = c;
                        used[c] = true;
                    }
                }
            }
        }
        // 3. the remaining channels in order, busiest first among equals is not needed: order is what users expect
        // (lines that carry the data first: a carrier line, like an IR LED's 38 kHz, is rarely recorded)
        for (int pass = 0; pass < 4; pass++) {
            for (int i = 0; i < n; i++) {
                boolean carrier = def.lines.get(i).carrierOf != null;
                if (map[i] != Integer.MIN_VALUE || carrier != (pass >= 2)) {
                    continue;
                }
                for (int c = 0; c < cap.channels.size(); c++) {
                    // first pass: channels that change; second: any
                    if (!used[c] && (pass % 2 == 1 || cap.channels.get(c).edges() > 0)) {
                        map[i] = c;
                        used[c] = true;
                        break;
                    }
                }
            }
        }
        for (int i = 0; i < n; i++) {
            if (map[i] == Integer.MIN_VALUE) {
                map[i] = def.lines.get(i).idle == 0 ? ALWAYS_LOW : ALWAYS_HIGH;
            }
        }
        return map;
    }

    private static int find(Capture cap, boolean[] used, String name) {
        String want = norm(name);
        for (int c = 0; c < cap.channels.size(); c++) {
            if (used[c]) {
                continue;
            }
            String cn = norm(cap.channels.get(c).name);
            // "SDA", "I2C_SDA", "bus.SDA", "SDA (D1)"
            if (cn.equals(want) || cn.endsWith("." + want) || cn.endsWith("_" + want) || cn.startsWith(want + "(")) {
                return c;
            }
        }
        return -1;
    }

    private static String norm(String s) {
        return s.trim().toUpperCase(Locale.ROOT).replace(" ", "");
    }

    // ------------------------------------------------------------ building the run

    /** The recording on the protocol's lines, from 'from' to 'to', starting at time 0. */
    public Simulation toSimulation(ProtocolDef def) {
        fit(def);
        Simulation sim = new Simulation(def);
        long a = Math.max(0, Math.min(from, capture.endNs));
        long b = Math.max(a + 1, Math.min(to, capture.endNs));
        for (int i = 0; i < def.lines.size(); i++) {
            ProtocolDef.LineDef ld = def.lines.get(i);
            int c = channelFor[i];
            Signal s;
            if (c < 0) {
                s = new Signal(ld.name, c == ALWAYS_LOW ? 0 : 1);
            } else {
                Signal src = capture.channels.get(c).signal;
                int k = src.indexAt(a);
                s = new Signal(ld.name, lv(src.levelAtIndex(Math.max(0, k)), invert[i]));
                for (int j = Math.max(0, k) + 1; j < src.size() && src.timeAt(j) < b; j++) {
                    s.set(src.timeAt(j) - a, lv(src.levelAtIndex(j), invert[i]));
                }
            }
            sim.lines.add(s);
            // nobody is known to drive anything: the drivers bar stays empty
            for (int r = 0; r < def.roles.size(); r++) {
                sim.drives[r][i] = new Signal(def.roles.get(r) + "." + ld.name, Simulation.RELEASED_LEVEL);
            }
        }
        sim.endTime = b - a;
        sim.recorded = true;
        // a clocked bus runs at whatever clock the master picked: time its steps by the recording
        String clock = def.encoding.clock;
        if (clock != null && !clock.isEmpty() && def.lineIndex(clock) >= 0) {
            double r = measuredBitRate(def);
            if (r > 0) {
                sim.bitNsOverride = Math.max(1, Math.round(1e9 / r));
            }
        }
        return sim;
    }

    private static int lv(int l, boolean inv) {
        if (l != 0 && l != 1) {
            return l;
        }
        return inv ? 1 - l : l;
    }

    /** Name of what a line is connected to, for messages. */
    public String channelName(int line) {
        int c = channelFor[line];
        return c == ALWAYS_HIGH ? "always high" : c == ALWAYS_LOW ? "always low" : capture.channels.get(c).name;
    }

    // ------------------------------------------------------------ hints

    /**
     * Bit rate the recording seems to use on the line that carries the bits, from the shortest pulses;
     * 0 if it cannot tell (too few edges). For clocked buses this is the clock rate.
     */
    public double measuredBitRate(ProtocolDef def) {
        fit(def);
        List<Long> widths = new ArrayList<Long>();
        int best = -1;
        int bestEdges = -1;
        for (int i = 0; i < channelFor.length; i++) {
            int c = channelFor[i];
            if (c >= 0 && def.lines.get(i).carrierOf == null && capture.channels.get(c).edges() > bestEdges) {
                bestEdges = capture.channels.get(c).edges();
                best = c;
            }
        }
        String clock = def.encoding.clock;
        if (clock != null && def.lineIndex(clock) >= 0 && channelFor[def.lineIndex(clock)] >= 0) {
            best = channelFor[def.lineIndex(clock)];
        }
        if (best < 0) {
            return 0;
        }
        Signal s = capture.channels.get(best).signal;
        for (int i = 1; i + 1 < s.size(); i++) {
            long d = s.timeAt(i + 1) - s.timeAt(i);
            if (d > 0) {
                widths.add(d);
            }
        }
        if (widths.size() < 6) {
            return 0;
        }
        java.util.Collections.sort(widths);
        // the shortest pulses are one bit (or half a clock period); take a low percentile to skip glitches
        long w = widths.get(Math.min(widths.size() - 1, widths.size() / 20));
        // pulses close to it, averaged, for a steadier number
        double sum = 0;
        int n = 0;
        for (long x : widths) {
            if (x <= w * 1.4) {
                sum += x;
                n++;
            }
        }
        double bit = sum / n;
        boolean clocked = clock != null && !clock.isEmpty() && def.lineIndex(clock) >= 0;
        return clocked ? 1e9 / (2 * bit) : 1e9 / bit;
    }

    /**
     * A warning when the recording did not decode cleanly and its speed is far from the protocol's
     * bit rate, or null. Only for protocols that time their bits (a clock line sets its own pace).
     */
    public String rateWarning(ProtocolDef def, List<protocollab.engine.Item> decoded) {
        boolean clean = !decoded.isEmpty();
        for (protocollab.engine.Item it : decoded) {
            clean &= !it.hasError();
        }
        if (clean) {
            return null;
        }
        String clock = def.encoding.clock;
        if (clock != null && !clock.isEmpty() && def.lineIndex(clock) >= 0) {
            return null;
        }
        // only where the shortest pulse is one bit (or half a bit): plain serial and Manchester;
        // pulse-width codes (IR, 1-Wire, WS2812) and carriers make short pulses on purpose
        String type = def.encoding.type.name();
        boolean manchester = type.equals("MANCHESTER");
        if (!type.equals("NRZ") && !manchester) {
            return null;
        }
        double m = measuredBitRate(def);
        if (m <= 0 || def.bitRate <= 0) {
            return null;
        }
        if (manchester) {
            m /= 2; // the shortest pulse is half a bit
        }
        double ratio = m / def.bitRate;
        // a byte of all ones or zeros has no short pulses: only a recording much faster than the setting is surely wrong,
        // and a slower one only when it is clearly slower everywhere
        if (ratio > 0.8 && ratio < 1.25) {
            return null;
        }
        return String.format(Locale.ROOT, "The recording looks like about %s bit/s, but %s is set to %s bit/s. "
                + "Change bitRate in the Definition tab (or pick a matching protocol) to decode it.",
                nice(m), def.name, nice(def.bitRate));
    }

    /** Rounds a measured rate to a common value when it is close (9600, 115200, 100 k, 400 k...). */
    public static String nice(double r) {
        double[] common = {300, 1200, 2400, 4800, 9600, 14400, 19200, 31250, 38400, 57600, 74880, 115200, 230400, 250000,
            460800, 500000, 921600, 1000000, 100000, 400000, 125000, 1500000, 2000000, 12000000, 480000000};
        for (double c : common) {
            if (Math.abs(r - c) / c < 0.04) {
                r = c;
                break;
            }
        }
        if (r >= 1e6 && r % 1e6 == 0) {
            return (long) (r / 1e6) + " M";
        }
        return String.valueOf(Math.round(r));
    }
}
