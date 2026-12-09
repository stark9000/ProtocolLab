/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.Arrays;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.Drive;
import protocollab.model.ProtocolDef.Electrical;

/**
 * Electrical view of the bus: turns the ideal digital edges into RC curves, and
 * works out what a receiver with input thresholds actually reads.
 *
 * Model per line: a capacitor C charged towards a target voltage through a resistor.
 *  - driven low (either line type):     target 0 V,      R = driver resistance
 *  - driven high (push-pull):           target supply,   R = driver resistance
 *  - released (open-drain, pulled up):  target supply,   R = pull-up resistor
 *  - conflict (two push-pull drivers):  target supply/2, R = driver resistance
 * v(t) = target + (v0 - target) * e^(-(t - t0) / tau),  tau = R * C.
 *
 * The receiver has hysteresis like a Schmitt-trigger input: it reads 1 once the voltage
 * rises above VIH, 0 once it falls below VIL, and keeps the old value in between.
 * So a weak pull-up at a high bit rate really does produce wrong bits.
 */
public final class Analog {

    /** Voltage of one line as a list of RC segments. */
    public static final class Trace {
        long[] t0 = new long[16];
        double[] v0 = new double[16];
        double[] target = new double[16];
        double[] tauNs = new double[16];
        int size;
        public final double supply;

        Trace(double supply) {
            this.supply = supply;
        }

        void add(long t, double v, double tgt, double tau) {
            if (size == t0.length) {
                t0 = Arrays.copyOf(t0, size * 2);
                v0 = Arrays.copyOf(v0, size * 2);
                target = Arrays.copyOf(target, size * 2);
                tauNs = Arrays.copyOf(tauNs, size * 2);
            }
            t0[size] = t;
            v0[size] = v;
            target[size] = tgt;
            tauNs[size] = tau;
            size++;
        }

        public int size() {
            return size;
        }

        public long startOf(int i) {
            return t0[i];
        }

        public double tauOf(int i) {
            return tauNs[i];
        }

        int indexAt(long t) {
            int i = Arrays.binarySearch(t0, 0, size, t);
            return i >= 0 ? i : Math.max(0, -i - 2);
        }

        /** Voltage at time t (ns). */
        public double voltageAt(long t) {
            return voltageIn(indexAt(t), t);
        }

        public double voltageIn(int i, long t) {
            double dt = t - t0[i];
            if (dt <= 0) {
                return v0[i];
            }
            if (tauNs[i] <= 0) {
                return target[i];
            }
            return target[i] + (v0[i] - target[i]) * Math.exp(-dt / tauNs[i]);
        }
    }

    private Analog() {
    }

    public static double tauNs(double ohms, double pf) {
        return ohms * pf / 1000.0; // ohm * pF = ps; / 1000 = ns
    }

    /**
     * Fills sim.analog and sim.seen. Decode sim.seen to get what a real receiver reads.
     */
    public static void apply(Simulation sim, Electrical el) {
        ProtocolDef def = sim.def;
        sim.analog.clear();
        sim.seen.clear();
        sim.electrical = el;
        double vcc = el.supply;
        double vih = el.vih * vcc;
        double vil = el.vil * vcc;
        for (int i = 0; i < def.lines.size(); i++) {
            ProtocolDef.LineDef ld = def.lines.get(i);
            Signal d = sim.lines.get(i);
            Trace tr = new Trace(vcc);
            int lvl0 = d.levelAtIndex(0);
            double v = lvl0 == 1 ? vcc : lvl0 == 0 ? 0 : vcc / 2;
            Signal seen = new Signal(ld.name, lvl0 == Signal.X ? Signal.X : lvl0);
            int state = lvl0 == Signal.X ? (ld.idle) : lvl0;
            for (int k = 0; k < d.size(); k++) {
                long t = d.timeAt(k);
                int lvl = d.levelAtIndex(k);
                if (k > 0) {
                    v = tr.voltageIn(tr.size - 1, t);
                }
                double target;
                double tau;
                if (lvl == Signal.X) {
                    target = vcc / 2;
                    tau = tauNs(el.driveOhms, el.capacitancePf);
                } else if (lvl == 0) {
                    target = 0;
                    tau = tauNs(el.driveOhms, el.capacitancePf);
                } else {
                    target = vcc;
                    tau = ld.drive == Drive.OPENDRAIN ? tauNs(el.pullupOhms, el.capacitancePf)
                            : tauNs(el.driveOhms, el.capacitancePf);
                }
                tr.add(t, v, target, tau);

                // what the receiver reads during this segment
                long tEnd = k + 1 < d.size() ? d.timeAt(k + 1) : Long.MAX_VALUE;
                if (lvl == Signal.X) {
                    seen.set(t, Signal.X);
                    continue;
                }
                if (seen.levelAt(t) == Signal.X) {
                    // leaving a conflict: settle by threshold from here
                    state = v >= vih ? 1 : v <= vil ? 0 : state;
                    seen.set(t, state);
                }
                double th = state == 0 ? vih : vil;
                boolean wouldCross = state == 0 ? target > th : target < th;
                if (!wouldCross) {
                    continue;
                }
                long tc;
                if ((state == 0 && v >= th) || (state == 1 && v <= th)) {
                    tc = t;
                } else {
                    double ratio = (v - target) / (th - target);
                    tc = t + (long) Math.ceil(tau * Math.log(ratio));
                }
                if (tc < tEnd) {
                    state = 1 - state;
                    seen.set(Math.max(t, tc), state);
                }
            }
            sim.analog.add(tr);
            sim.seen.add(seen);
        }
    }
}
