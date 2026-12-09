/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.model;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import protocollab.model.ProtocolDef.*;

/**
 * Semantic checks on a loaded definition: everything that is valid JSON but
 * would not make sense, plus filling in defaults (who drives what).
 */
public final class Validator {

    private final ProtocolDef d;
    private final List<Problem> out;
    /** Value names seen so far, in frame order (for compute/countFrom references). */
    private final Set<String> seen = new HashSet<String>();
    private final Set<String> groups = new HashSet<String>();

    private Validator(ProtocolDef d, List<Problem> out) {
        this.d = d;
        this.out = out;
    }

    public static void validate(ProtocolDef d, List<Problem> out) {
        new Validator(d, out).run();
    }

    private void run() {
        if (d.roles.isEmpty() || d.lines.isEmpty()) {
            return; // loader already reported it
        }
        String first = d.roles.get(0);
        for (LineDef l : d.lines) {
            if (l.drive == Drive.OPENDRAIN && l.idle != 1) {
                err(0, 0, "line " + l.name + " is open-drain, so it idles high (the pull-up); set \"idle\": 1");
            }
            if (l.owner == null) {
                l.owner = first;
            } else if (!d.roles.contains(l.owner)) {
                err(0, 0, "line " + l.name + ": owner \"" + l.owner + "\" is not one of the roles " + d.roles);
            }
        }
        if ("can".equals(d.errorModel)) {
            if (d.lines.size() != 1 || d.encoding.type != EncodingType.NRZ || d.encoding.stuffAfter != 5) {
                err(0, 0, "\"errors\": \"can\" needs one bus line, NRZ encoding and \"stuffAfter\": 5, like CAN");
            }
            if (d.roles.size() < 2) {
                err(0, 0, "\"errors\": \"can\" needs a role for the receivers (the last role)");
            }
        }
        for (ProtocolDef.LineDef ld : d.lines) {
            if (ld.carrierOf != null && (d.lineIndex(ld.carrierOf) < 0 || ld.carrierOf.equals(ld.name))) {
                err(0, 0, "line " + ld.name + ": \"carrier\" \"of\" must name another line");
            }
        }
        Encoding e = d.encoding;
        if (e.type == EncodingType.NRZI && e.minus != null && d.lineIndex(e.minus) < 0) {
            err(0, 0, "encoding \"minus\": \"" + e.minus + "\" is not one of the lines");
        }
        if (e.type == EncodingType.PULSE && e.slotBy != null && !d.roles.contains(e.slotBy)) {
            err(0, 0, "encoding \"slotBy\": \"" + e.slotBy + "\" is not one of the roles " + d.roles);
        }
        if (e.type == EncodingType.CLOCKED && e.clock != null) {
            LineDef cl = d.line(e.clock);
            if (cl == null) {
                err(0, 0, "encoding clock line \"" + e.clock + "\" is not defined in \"lines\"");
            } else {
                if (e.clockBy == null) {
                    e.clockBy = cl.owner;
                } else if (!d.roles.contains(e.clockBy)) {
                    err(0, 0, "encoding clockBy \"" + e.clockBy + "\" is not one of the roles " + d.roles);
                }
                if (cl.drive == Drive.OPENDRAIN && e.clockAfterBit == 1 && !e.sampleRising) {
                    warn(0, 0, "clock rests high between bits on an open-drain line; check this is intended");
                }
            }
        }

        for (Condition c : d.conditions.values()) {
            for (Step s : c.steps) {
                checkSet((SetStep) s);
            }
            if (c.followedBy != null && !d.conditions.containsKey(c.followedBy)) {
                err(0, 0, "condition " + c.name + ": followedBy \"" + c.followedBy + "\" is not defined in \"conditions\"");
            }
        }
        for (ProtocolDef.DeviceDef dv : d.devices) {
            if (dv.address < 0 || dv.address > 0x7F) {
                err(0, 0, "device " + dv.type + ": an I2C address must be 0x00 to 0x7F");
            }
        }

        if (!d.frame.isEmpty()) {
            Step s0 = d.frame.get(0);
            SetStep firstSet = null;
            if (s0 instanceof SetStep) {
                firstSet = (SetStep) s0;
            } else if (s0 instanceof CondStep) {
                Condition c = d.conditions.get(((CondStep) s0).name);
                if (c != null && !c.steps.isEmpty()) {
                    firstSet = (SetStep) c.steps.get(0);
                }
            }
            if (firstSet == null) {
                err(s0.srcLine, s0.srcCol, "the frame must begin with a \"set\" or a \"cond\" step, "
                        + "so the decoder can find where a frame starts");
            } else {
                LineDef l = d.line(firstSet.line);
                if (l != null && l.idle == firstSet.to) {
                    err(firstSet.srcLine, firstSet.srcCol, "the first step of a frame must move line "
                            + l.name + " away from its idle level (" + l.idle + "), "
                            + "otherwise a frame start cannot be seen on the wire");
                }
            }
        }
        steps(d.frame);
        for (String t : d.transmitters) {
            if (!d.roles.contains(t)) {
                err(0, 0, "transmitter \"" + t + "\" is not one of the roles " + d.roles);
            }
        }
        if (d.encoding.stuffAfter > 0 && d.encoding.type != EncodingType.NRZ) {
            err(0, 0, "bit stuffing (stuffAfter) is only supported with \"nrz\" encoding");
        }
        for (String p : d.params.keySet()) {
            if (seen.contains(p)) {
                err(0, 0, "param \"" + p + "\" has the same name as a field");
            }
        }
    }

    /** The step after the list being checked, when that list is a switch case. */
    private Step following;

    private void steps(List<Step> list) {
        for (int i = 0; i < list.size(); i++) {
            Step s = list.get(i);
            if (s instanceof SetStep) {
                checkSet((SetStep) s);
            } else if (s instanceof CondStep) {
                for (String c : ((CondStep) s).choices) {
                    if (!d.conditions.containsKey(c)) {
                        err(s.srcLine, s.srcCol, "condition \"" + c + "\" is not defined in \"conditions\"");
                    }
                }
                String vn = ((CondStep) s).valueName;
                if (vn != null) {
                    seen.add(vn);
                }
            } else if (s instanceof ProtocolDef.SwitchStep) {
                ProtocolDef.SwitchStep sw = (ProtocolDef.SwitchStep) s;
                if (sw.on != null && !seen.contains(sw.on)) {
                    err(s.srcLine, s.srcCol, "switch \"" + sw.on + "\" must name a field that comes earlier in the frame");
                }
                // each case is a separate path: the same field name in two cases is fine
                Set<String> before = new HashSet<String>(groups);
                Set<String> after = new HashSet<String>(groups);
                // a repeat at the end of a case is followed by the step after the switch
                Step keep = following;
                following = i + 1 < list.size() ? list.get(i + 1) : keep;
                for (List<Step> c : sw.cases.values()) {
                    groups.clear();
                    groups.addAll(before);
                    steps(c);
                    after.addAll(groups);
                }
                groups.clear();
                groups.addAll(before);
                steps(sw.otherwise);
                following = keep;
                groups.addAll(after);
            } else if (s instanceof FieldStep) {
                checkField((FieldStep) s);
            } else if (s instanceof RepeatStep) {
                RepeatStep r = (RepeatStep) s;
                boolean param = r.countFrom != null && d.params.containsKey(r.countFrom);
                if (r.countFrom != null && !param && !seen.contains(r.countFrom)) {
                    err(s.srcLine, s.srcCol, "countFrom \"" + r.countFrom
                            + "\" must name a field that comes earlier in the frame, or a param");
                }
                if (param && r.until.isEmpty()) {
                    err(s.srcLine, s.srcCol, "countFrom a param (\"" + r.countFrom + "\") is not on the wire, so the "
                            + "repeat also needs \"until\": the decoder stops at those conditions");
                }
                for (String u : r.until) {
                    if (!d.conditions.containsKey(u)) {
                        err(s.srcLine, s.srcCol, "until \"" + u + "\" is not defined in \"conditions\"");
                    }
                }
                if (r.auto && r.until.isEmpty()) {
                    Step nx = i + 1 < list.size() ? list.get(i + 1) : following;
                    if (!(nx instanceof CondStep)) {
                        err(s.srcLine, s.srcCol, "\"count\": \"auto\" must be followed by a \"cond\" step "
                                + "(such as STOP), so the decoder can tell when the repeat ends");
                    }
                }
                steps(r.steps);
            }
        }
    }

    private void checkSet(SetStep s) {
        if (d.encoding.stuffAfter > 0 && s.stuff && s.hold != 1) {
            err(s.srcLine, s.srcCol, "with bit stuffing, a stuffed \"set\" must hold exactly 1 bit; "
                    + "add \"stuff\": false for longer fixed parts (like an end-of-frame)");
        }
        if (s.line != null && d.line(s.line) == null) {
            err(s.srcLine, s.srcCol, "line \"" + s.line + "\" is not defined in \"lines\"");
        }
        if (s.by == null) {
            LineDef l = s.line != null ? d.line(s.line) : null;
            s.by = l != null ? l.owner : d.roles.get(0);
        } else if (!d.roles.contains(s.by)) {
            err(s.srcLine, s.srcCol, "\"by\": \"" + s.by + "\" is not one of the roles " + d.roles);
        }
    }

    private void checkField(FieldStep f) {
        if (f.stretchParam != null) {
            if (!d.params.containsKey(f.stretchParam)) {
                err(f.srcLine, f.srcCol, "stretch \"" + f.stretchParam + "\" must name a param (its value is the stretch time in microseconds)");
            }
            if (d.encoding.type != EncodingType.CLOCKED) {
                err(f.srcLine, f.srcCol, "clock stretching needs a clocked encoding");
            }
            if (f.stretchBy == null || !d.roles.contains(f.stretchBy)) {
                err(f.srcLine, f.srcCol, "\"stretchBy\" must name the role that holds the clock low");
            }
        }
        if (d.encoding.stuffAfter > 0 && f.stuff && f.lanes.size() > 1) {
            err(f.srcLine, f.srcCol, "bit stuffing works with single-lane fields only");
        }
        if (f.name != null && !groups.add(f.name)) {
            warn(f.srcLine, f.srcCol, "field \"" + f.name + "\" appears more than once; values will be shared by name");
        }
        Set<String> linesHere = new HashSet<String>();
        for (Lane lane : f.lanes) {
            LineDef l = lane.line != null ? d.line(lane.line) : null;
            if (lane.line != null && l == null) {
                err(f.srcLine, f.srcCol, "line \"" + lane.line + "\" is not defined in \"lines\"");
            }
            if (lane.line != null && !linesHere.add(lane.line)) {
                err(f.srcLine, f.srcCol, "line \"" + lane.line + "\" is used by two lanes of the same field");
            }
            if (d.encoding.type == EncodingType.CLOCKED && lane.line != null
                    && lane.line.equals(d.encoding.clock)) {
                err(f.srcLine, f.srcCol, "field \"" + f.name + "\" sends data on the clock line " + lane.line);
            }
            if (lane.by == null) {
                lane.by = l != null ? l.owner : d.roles.get(0);
            } else if (!d.roles.contains(lane.by)) {
                err(f.srcLine, f.srcCol, "\"by\": \"" + lane.by + "\" is not one of the roles " + d.roles);
            }
            if (!fits(lane.defaultValue, f.width)) {
                err(f.srcLine, f.srcCol, "default value " + lane.defaultValue + " does not fit in "
                        + f.width + " bits");
            }
        }
        if (f.compute != Compute.NONE) {
            if (f.lanes.size() != 1) {
                err(f.srcLine, f.srcCol, "a computed field must have exactly one lane");
            }
            boolean parity = f.compute == Compute.PARITY_EVEN || f.compute == Compute.PARITY_ODD;
            if (parity && f.width != 1) {
                err(f.srcLine, f.srcCol, "a parity field must be 1 bit wide");
            }
            if (f.compute == Compute.CRC15_CAN) {
                if (f.width != 15) {
                    err(f.srcLine, f.srcCol, "crc15can needs a 15-bit field");
                }
            } else if (f.compute == Compute.CRC5_USB) {
                if (f.width != 5) {
                    err(f.srcLine, f.srcCol, "crc5usb needs a 5-bit field");
                }
            } else if (f.compute == Compute.CRC16_USB) {
                if (f.width != 16) {
                    err(f.srcLine, f.srcCol, "crc16usb needs a 16-bit field");
                }
            } else if (f.compute == Compute.INVERT) {
                if (f.over.size() != 1) {
                    err(f.srcLine, f.srcCol, "invert works on exactly one field, like \"over\": [\"PID\"]");
                }
            } else if (!parity && f.width != 8) {
                err(f.srcLine, f.srcCol, f.compute.name().toLowerCase() + " needs an 8-bit field");
            }
            for (String o : f.over) {
                if (!seen.contains(o)) {
                    err(f.srcLine, f.srcCol, "\"over\" names \"" + o
                            + "\", which must be a field that comes earlier in the frame");
                }
            }
        }
        for (Long k : f.meaning.keySet()) {
            if (!fits(k, f.width)) {
                err(f.srcLine, f.srcCol, "meaning value " + k + " does not fit in " + f.width + " bits");
            }
        }
        for (Lane lane : f.lanes) {
            if (lane.name != null) {
                seen.add(lane.name);
            }
        }
    }

    static boolean fits(long v, int width) {
        return width >= 64 || (v >= 0 && v < (1L << width));
    }

    private void err(int line, int col, String m) {
        out.add(new Problem(Problem.Level.ERROR, line, col, m));
    }

    private void warn(int line, int col, String m) {
        out.add(new Problem(Problem.Level.WARNING, line, col, m));
    }
}
