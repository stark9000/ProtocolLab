/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.io;

import java.util.ArrayList;
import java.util.List;
import protocollab.engine.Signal;

/**
 * A recording of real wires, read from a logic analyzer's file (VCD or CSV). Each channel is a
 * list of level changes in nanoseconds from the start of the recording.
 */
public final class Capture {

    /** One recorded wire. */
    public static final class Channel {

        public final String name;
        public final Signal signal;
        /** Recorded as voltages; turned into levels with this threshold (volts). NaN for logic channels. */
        public double threshold = Double.NaN;

        public Channel(String name, Signal signal) {
            this.name = name;
            this.signal = signal;
        }

        /** Number of level changes. */
        public int edges() {
            return signal.size() - 1;
        }

        /** The shortest time the level stayed the same (ns), not counting the first and last stretch; -1 if unknown. */
        public long shortestPulse() {
            long best = -1;
            for (int i = 1; i + 1 < signal.size(); i++) {
                long d = signal.timeAt(i + 1) - signal.timeAt(i);
                if (d > 0 && (best < 0 || d < best)) {
                    best = d;
                }
            }
            return best;
        }
    }

    /** The file it came from (name only). */
    public final String source;
    /** "VCD", "Saleae CSV", "sigrok CSV", "CSV". */
    public final String format;
    public final List<Channel> channels = new ArrayList<Channel>();
    /** Length of the recording (ns). */
    public long endNs;
    /** Time between samples (ns) if the file says so; 0 if unknown. */
    public long sampleNs;
    /** Things worth telling the user (skipped columns, odd values). */
    public final List<String> notes = new ArrayList<String>();

    public Capture(String source, String format) {
        this.source = source;
        this.format = format;
    }

    public Channel channel(String name) {
        for (Channel c : channels) {
            if (c.name.equalsIgnoreCase(name)) {
                return c;
            }
        }
        return null;
    }

    /** "3 channels, 12.4 ms, 1 MHz" */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append(channels.size()).append(channels.size() == 1 ? " channel, " : " channels, ").append(fmtNs(endNs));
        if (sampleNs > 0) {
            sb.append(", sampled every ").append(fmtNs(sampleNs));
        }
        return sb.toString();
    }

    public static String fmtNs(long ns) {
        if (ns >= 1000000000L) {
            return trim(ns / 1e9) + " s";
        }
        if (ns >= 1000000) {
            return trim(ns / 1e6) + " ms";
        }
        if (ns >= 1000) {
            return trim(ns / 1e3) + " µs";
        }
        return ns + " ns";
    }

    private static String trim(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.3f", v);
        while (s.endsWith("0")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }
}
