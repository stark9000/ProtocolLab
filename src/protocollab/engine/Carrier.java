/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.LineDef;

/**
 * Carrier lines: an infrared LED does not just switch on, it flashes at 38 kHz (or so) while it is
 * "on", and the receiver module turns those bursts back into a plain signal. A line with
 * {@code "carrier": { "of": "OUT", "hz": 38000, "when": 0 }} is drawn as that flashing LED: it toggles
 * while OUT is at the "when" level and is 0 otherwise. The decoder reads OUT, like a real receiver.
 */
public final class Carrier {

    private Carrier() {
    }

    public static void apply(Simulation sim) {
        ProtocolDef def = sim.def;
        for (int i = 0; i < def.lines.size() && i < sim.lines.size(); i++) {
            LineDef ld = def.lines.get(i);
            if (ld.carrierOf == null) {
                continue;
            }
            int src = def.lineIndex(ld.carrierOf);
            if (src < 0 || src >= sim.lines.size()) {
                continue;
            }
            Signal s = sim.lines.get(src);
            long half = Math.max(1, Math.round(1e9 / ld.carrierHz / 2));
            Signal out = new Signal(ld.name, 0);
            for (int k = 0; k < s.size(); k++) {
                if (s.levelAtIndex(k) != ld.carrierWhen) {
                    continue;
                }
                long from = s.timeAt(k);
                long to = k + 1 < s.size() ? s.timeAt(k + 1) : sim.endTime;
                int lvl = 1;
                for (long t = from; t < to; t += half) {
                    out.set(t, lvl);
                    lvl = 1 - lvl;
                }
                out.set(to, 0);
            }
            sim.lines.set(i, out);
            int owner = ld.owner != null ? def.roles.indexOf(ld.owner) : 0;
            for (int r = 0; r < def.roles.size(); r++) {
                Signal d = new Signal(def.roles.get(r) + "." + ld.name, Simulation.RELEASED_LEVEL);
                if (r == Math.max(0, owner)) {
                    for (int k = 0; k < out.size(); k++) {
                        d.set(out.timeAt(k), out.levelAtIndex(k));
                    }
                }
                sim.drives[r][i] = d;
            }
        }
    }
}
