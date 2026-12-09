/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.List;

/**
 * A place where stepping or Play should stop.
 *
 * Breakpoints are matched against decoded items, i.e. against what is really on the
 * wire. "Break on NACK" therefore stops at a real NACK, whatever was typed in.
 */
public final class Breakpoint {

    public enum Kind {
        ANY_ERROR("Any error"),
        NACK("NACK (no acknowledge)"),
        FIELD_EQUALS("Field has a value"),
        CONDITION("Condition (START, STOP...)"),
        FRAME("Start of frame number"),
        TIME("Time reached"),
        PART("This exact part");

        public final String label;

        Kind(String l) {
            label = l;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public final Kind kind;
    /** Field or value name (FIELD_EQUALS), condition name (CONDITION). */
    public final String name;
    /** Value (FIELD_EQUALS), frame number 1.. (FRAME), time in ns (TIME). */
    public final long value;
    /** For PART: frame index and index among the frame's top-level parts. */
    public final int partFrame;
    public final int partIndex;
    public boolean enabled = true;

    private Breakpoint(Kind kind, String name, long value, int partFrame, int partIndex) {
        this.kind = kind;
        this.name = name;
        this.value = value;
        this.partFrame = partFrame;
        this.partIndex = partIndex;
    }

    public static Breakpoint anyError() {
        return new Breakpoint(Kind.ANY_ERROR, null, 0, -1, -1);
    }

    public static Breakpoint nack() {
        return new Breakpoint(Kind.NACK, null, 0, -1, -1);
    }

    public static Breakpoint fieldEquals(String name, long value) {
        return new Breakpoint(Kind.FIELD_EQUALS, name, value, -1, -1);
    }

    public static Breakpoint condition(String name) {
        return new Breakpoint(Kind.CONDITION, name, 0, -1, -1);
    }

    public static Breakpoint frame(int number) {
        return new Breakpoint(Kind.FRAME, null, number, -1, -1);
    }

    public static Breakpoint time(long ns) {
        return new Breakpoint(Kind.TIME, null, ns, -1, -1);
    }

    public static Breakpoint part(int frame, int index, String label) {
        return new Breakpoint(Kind.PART, label, 0, frame, index);
    }

    /** Short text for lists and messages. */
    public String describe(Decoder.NumberFormat fmt) {
        switch (kind) {
            case ANY_ERROR:
                return "Any error";
            case NACK:
                return "Any NACK";
            case FIELD_EQUALS:
                return name + " = " + Decoder.formatValue(value, value > 0xFF ? 16 : 8, fmt);
            case CONDITION:
                return "Condition " + name;
            case FRAME:
                return "Start of frame " + value;
            case TIME:
                return "Time reaches " + protocollabTime(value);
            default:
                return "Frame " + (partFrame + 1) + ": " + name;
        }
    }

    private static String protocollabTime(long ns) {
        if (ns >= 1000000) {
            return (ns / 1000) / 1000.0 + " ms";
        }
        if (ns >= 1000) {
            return ns / 1000.0 + " µs";
        }
        return ns + " ns";
    }

    /**
     * Does this breakpoint fire for a part of the waveform?
     *
     * @param part   a top-level part of a frame (field, condition, level), or a frame
     * @param frames all decoded frames, used to find a part's position
     */
    public boolean matches(Item part, List<Item> frames) {
        if (!enabled) {
            return false;
        }
        if (part.kind == Item.Kind.FRAME) {
            if (kind == Kind.FRAME) {
                return part.frame == value - 1;
            }
            if (kind == Kind.TIME) {
                return value >= part.t0 && value < part.t1;
            }
            for (Item c : part.children) {
                if (matches(c, frames)) {
                    return true;
                }
            }
            return false;
        }
        switch (kind) {
            case ANY_ERROR:
                return part.hasError();
            case NACK:
                return part.kind == Item.Kind.FIELD && part.label != null && part.label.contains("NACK");
            case FIELD_EQUALS:
                if (part.kind != Item.Kind.FIELD) {
                    return false;
                }
                Long v = part.values.get(name);
                if (v == null && part.name.equals(name) && part.values.size() == 1) {
                    v = part.values.values().iterator().next();
                }
                return v != null && v == value;
            case CONDITION:
                return part.kind == Item.Kind.COND && part.name.equalsIgnoreCase(name);
            case FRAME:
                return part.frame == value - 1 && isFirstPart(part, frames);
            case TIME:
                return value >= part.t0 && value < part.t1;
            default:
                return part.frame == partFrame && indexInFrame(part, frames) == partIndex;
        }
    }

    public static int indexInFrame(Item part, List<Item> frames) {
        if (part.frame < 0 || part.frame >= frames.size()) {
            return -1;
        }
        List<Item> ch = frames.get(part.frame).children;
        for (int i = 0; i < ch.size(); i++) {
            if (ch.get(i) == part) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isFirstPart(Item part, List<Item> frames) {
        return indexInFrame(part, frames) == 0;
    }
}
