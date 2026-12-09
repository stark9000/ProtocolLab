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

/** Something the decoder found on the wire: a frame, condition, level, field or single bit. */
public final class Item {

    public enum Kind {
        FRAME, COND, SET, FIELD, BIT
    }

    public final Kind kind;
    public String name;
    public long t0;
    public long t1;
    /** For bits: the moment the bit was sampled; -1 otherwise. */
    public long sampleT = -1;
    /** Decoded values: lane value name -> value (fields), or line -> level (bits). */
    public final Map<String, Long> values = new LinkedHashMap<String, Long>();
    public String label = "";
    public String caption = "";
    public String error;
    public final List<Item> children = new ArrayList<Item>();
    /** Left out of the frame's one-line summary (the bits of a joined repeat). */
    public boolean quiet;
    /** Only a summary of other items (a joined value): not drawn as a box of its own on the scope. */
    public boolean summaryOnly;
    /** Index of the frame this item belongs to (0-based). */
    public int frame;

    public Item(Kind kind, String name, long t0) {
        this.kind = kind;
        this.name = name;
        this.t0 = t0;
        this.t1 = t0;
    }

    public boolean hasError() {
        if (error != null) {
            return true;
        }
        for (Item c : children) {
            if (c.hasError()) {
                return true;
            }
        }
        return false;
    }

    /** All items of this kind in this subtree, in time order. */
    public void collect(Kind k, List<Item> out) {
        if (kind == k) {
            out.add(this);
        }
        for (Item c : children) {
            c.collect(k, out);
        }
    }
}
