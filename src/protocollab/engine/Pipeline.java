/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import protocollab.model.ProtocolDef.Electrical;

/** Everything between "what went on the wire" and "what the receiver decoded", in one place. */
public final class Pipeline {

    private Pipeline() {
    }

    /**
     * Applies faults to the wire (running the CAN error model first when the protocol has one and
     * something can go wrong), runs the electrical model (forced on when a fault needs it), applies
     * the receiver clock and logic-analyzer sampling, and decodes.
     *
     * @param el electrical values, or null for ideal edges
     * @param faults faults to inject, or null
     */
    public static List<Item> process(Simulation s, Electrical el, Faults faults, Decoder.NumberFormat nf) {
        boolean can = CanErrors.applies(s, faults);
        Faults.WireSpans spans = faults != null ? faults.spans(s.def, s.endTime) : null;
        if (can) {
            try {
                CanErrors.run(s, spans != null ? spans : new Faults().spans(s.def, s.endTime));
            } catch (Encoder.EncodeException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }
        if (faults != null) {
            Faults.applyWire(s, spans);
            if (el == null && faults.has(Faults.Kind.NO_PULLUP)) {
                el = s.def.electrical.copy(); // a missing pull-up only shows in the electrical model
            }
            el = faults.electrical(el);
        }
        if (el != null) {
            Analog.apply(s, el);
        }
        if (faults != null) {
            faults.applyReceiver(s);
        }
        List<Item> f;
        if (s.errorSpans.isEmpty()) {
            f = Decoder.decode(s.def, s.receiverLines(), s.receiverEnd(), nf, s);
        } else {
            // error frames cut the wire into pieces: decode each piece on its own, so a frame that was
            // destroyed by an error flag ends there (as a receiver would see it) instead of running on
            f = new ArrayList<Item>();
            long from = 0;
            List<long[]> cuts = new ArrayList<long[]>(s.errorSpans);
            cuts.add(new long[]{s.endTime, s.endTime});
            for (long[] cut : cuts) {
                long a = Math.round(from * s.clockScale);
                long b = Math.round(cut[0] * s.clockScale);
                if (b > a) {
                    List<long[]> idle = new ArrayList<long[]>();
                    idle.add(new long[]{0, a, 1});
                    idle.add(new long[]{b, Long.MAX_VALUE, 1});
                    List<Signal> view = new ArrayList<Signal>();
                    for (Signal l : s.receiverLines()) {
                        view.add(Faults.rewrite(l, idle));
                    }
                    List<Item> part = Decoder.decode(s.def, view, b, nf, s);
                    if (cut[1] > cut[0] && !part.isEmpty()) {
                        Item last = part.get(part.size() - 1);
                        last.t1 = Math.min(last.t1, b);
                        if (last.error != null && last.error.startsWith("the waveform end")) {
                            String old = last.error;
                            last.error = "destroyed by the error flag that follows ("
                                    + old.replace("the waveform ends ", "it stops ").replace("the waveform ended ", "it stopped ") + ")";
                            last.label = last.label.replace(old, last.error);
                            last.caption = last.caption.replace(old, last.error);
                        }
                    }
                    f.addAll(part);
                }
                from = cut[1];
            }
        }
        Faults.toWireTime(s, f);
        if ("usb".equals(s.def.rules)) {
            UsbRules.check(s, f);
        }
        if (!s.errorFrames.isEmpty()) {
            f = new ArrayList<Item>(f);
            f.addAll(s.errorFrames);
            Collections.sort(f, new Comparator<Item>() {
                @Override
                public int compare(Item a, Item b) {
                    return Long.compare(a.t0, b.t0);
                }
            });
            for (int i = 0; i < f.size(); i++) {
                number(f.get(i), i);
            }
        }
        return f;
    }

    private static void number(Item it, int frame) {
        if (it.kind == Item.Kind.FRAME && it.name.startsWith("Frame ")) {
            it.name = "Frame " + (frame + 1);
        }
        it.frame = frame;
        for (Item c : it.children) {
            number(c, frame);
        }
    }
}
