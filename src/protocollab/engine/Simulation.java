/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.List;
import protocollab.model.ProtocolDef;

/** Output of the encoder + bus resolver: what each role drove, and what the wire did. */
public final class Simulation {

    /** Drive states a role can put on a line. */
    public static final int RELEASE = -1;
    public static final int DRIVE0 = 0;
    public static final int DRIVE1 = 1;

    public final ProtocolDef def;
    /** Resolved level of each line, in the order of def.lines. */
    public final List<Signal> lines = new ArrayList<Signal>();
    /** drives[role][line]: what each role was doing on each line (as Signal levels 0/1, or 3 = released). */
    public final Signal[][] drives;
    public final List<Conflict> conflicts = new ArrayList<Conflict>();
    /** Filled by {@link Analog#apply}: voltage of each line, and what a receiver reads from it. */
    public final List<Analog.Trace> analog = new ArrayList<Analog.Trace>();
    public final List<Signal> seen = new ArrayList<Signal>();
    public protocollab.model.ProtocolDef.Electrical electrical;
    /** Simulated slave chips and what they did, or null if the protocol has none. */
    public I2cBus devices;
    /** How many stuff bits the transmitter inserted. */
    public int stuffBits;
    /** Who lost arbitration, to whom, and when. */
    public final List<Loss> arbitration = new ArrayList<Loss>();

    /** A transmitter that sent a 1 while another pulled the line to 0, and so stopped. */
    public static final class Loss {
        public final String loser;
        public final String winner;
        public final String line;
        public final long time;

        public Loss(String loser, String winner, String line, long time) {
            this.loser = loser;
            this.winner = winner;
            this.line = line;
            this.time = time;
        }
    }
    public long endTime;
    /** What the Send box asked for, frame by frame (set by the encoder). */
    public List<java.util.Map<String, List<Long>>> sourceFrames;
    /** CAN error model: the nodes' error counters after the run, and what happened (empty when it did not run). */
    public final List<CanErrors.Node> canNodes = new ArrayList<CanErrors.Node>();
    public final List<String> canLog = new ArrayList<String>();
    /** Notes from a protocol rule checker (USB transactions), for the About tab. */
    public final List<String> ruleLog = new ArrayList<String>();
    /** CAN error model: error frames as decoded items, and the wire spans they cover (hidden from the frame decoder). */
    public final List<Item> errorFrames = new ArrayList<Item>();
    public final List<long[]> errorSpans = new ArrayList<long[]>();
    /** Filled by {@link Faults}: the wire after injected faults is in {@link #lines}; these mark where they hit. */
    public final List<FaultMark> faultMarks = new ArrayList<FaultMark>();
    /**
     * What the receiver finally works from when it is not the plain wire: the wire as seen through
     * a receiver whose clock runs off, and/or as captured by a logic analyzer at a fixed sample rate.
     */
    public final List<Signal> captured = new ArrayList<Signal>();
    /** Logic-analyzer sample period in ns (0 = no sampling). */
    public long sampleNs;
    /** Receiver clock: 1.05 means it runs 5 % fast, so to it every bit looks 5 % longer. */
    public double clockScale = 1;
    /** A recording of real wires (imported): clocked buses get a real bus's timing tolerance. */
    public boolean recorded;
    /** Bit time measured from a recording (ns), used instead of the definition's; 0 = the definition's. */
    public long bitNsOverride;

    /** A place on one line where an injected fault changed the wire. */
    public static final class FaultMark {
        public final int line;
        public final long from;
        public final long to;
        public final String label;

        public FaultMark(int line, long from, long to, String label) {
            this.line = line;
            this.from = from;
            this.to = to;
            this.label = label;
        }
    }

    public static final int RELEASED_LEVEL = 3;

    public Simulation(ProtocolDef def) {
        this.def = def;
        this.drives = new Signal[def.roles.size()][def.lines.size()];
    }

    /**
     * The lines a receiver reads: the logic-analyzer capture / receiver-clock view if there is one,
     * else the threshold view if the electrical model ran, else the ideal lines.
     */
    public List<Signal> receiverLines() {
        if (!captured.isEmpty()) {
            return captured;
        }
        return seen.isEmpty() ? lines : seen;
    }

    /** The lines after the electrical model but before sampling. */
    public List<Signal> analogLines() {
        return seen.isEmpty() ? lines : seen;
    }

    /** End time as the receiver's clock counts it. */
    public long receiverEnd() {
        return (long) Math.ceil(endTime * clockScale);
    }

    public Signal line(String name) {
        int i = def.lineIndex(name);
        return i < 0 ? null : lines.get(i);
    }

    /** Two push-pull drivers fighting over one line. */
    public static final class Conflict {
        public final String line;
        public final long from;
        public long to;

        public Conflict(String line, long from) {
            this.line = line;
            this.from = from;
            this.to = from;
        }
    }
}
