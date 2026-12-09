/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.Arrays;

/**
 * A digital waveform stored as a list of edges: (time, level) pairs, time in ns.
 * Level 0 or 1; {@link #X} marks a conflict (two push-pull drivers disagree).
 * The level of the first entry holds from time 0.
 */
public final class Signal {

    public static final int X = 2;

    private long[] times = new long[64];
    private byte[] levels = new byte[64];
    private int size;
    public final String name;

    public Signal(String name, int initialLevel) {
        this.name = name;
        times[0] = 0;
        levels[0] = (byte) initialLevel;
        size = 1;
    }

    /** Records a level from time t on. Times must not go backwards. */
    public void set(long t, int level) {
        if (t < times[size - 1]) {
            throw new IllegalArgumentException("time went backwards on " + name);
        }
        if (levels[size - 1] == level) {
            return;
        }
        if (t == times[size - 1]) {
            levels[size - 1] = (byte) level;
            // merging may make it equal to the previous entry
            if (size > 1 && levels[size - 2] == level) {
                size--;
            }
            return;
        }
        if (size == times.length) {
            times = Arrays.copyOf(times, size * 2);
            levels = Arrays.copyOf(levels, size * 2);
        }
        times[size] = t;
        levels[size] = (byte) level;
        size++;
    }

    public int size() {
        return size;
    }

    public long timeAt(int i) {
        return times[i];
    }

    public int levelAtIndex(int i) {
        return levels[i];
    }

    /** Index of the entry in force at time t. */
    public int indexAt(long t) {
        int i = Arrays.binarySearch(times, 0, size, t);
        if (i >= 0) {
            return i;
        }
        return Math.max(0, -i - 2);
    }

    public int levelAt(long t) {
        return levels[indexAt(t)];
    }

    /**
     * First time strictly after t where the signal changes to the given level,
     * or -1 if there is none before limit.
     */
    public long nextEdgeTo(long t, int level, long limit) {
        int i = indexAt(t) + 1;
        for (; i < size; i++) {
            if (times[i] > limit) {
                return -1;
            }
            if (times[i] > t && levels[i] == level) {
                return times[i];
            }
        }
        return -1;
    }

    /** Like nextEdgeTo, but also accepts an edge exactly at t. */
    public long edgeToAtOrAfter(long t, int level, long limit) {
        int i = indexAt(t);
        if (times[i] == t && levels[i] == level && i > 0) {
            return t;
        }
        return nextEdgeTo(t, level, limit);
    }

    public long lastTime() {
        return times[size - 1];
    }
}
