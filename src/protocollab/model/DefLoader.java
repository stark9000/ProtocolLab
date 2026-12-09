/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.model;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import protocollab.json.Json;
import protocollab.json.JsonException;
import protocollab.json.JsonParser;
import protocollab.model.ProtocolDef.*;

/**
 * Turns a JSON tree into a {@link ProtocolDef}, checking types strictly.
 *
 * Strict means: no text where a number is expected, no decimals where a whole
 * number is expected, required names must be present, and unknown names are
 * reported (with a "did you mean" hint) instead of being silently ignored.
 * All problems are collected, not just the first one.
 */
public final class DefLoader {

    /** Result of a load: the definition (null if unusable) plus all problems. */
    public static final class Result {
        public ProtocolDef def;
        public final List<Problem> problems = new ArrayList<Problem>();

        public boolean ok() {
            if (def == null) {
                return false;
            }
            for (Problem p : problems) {
                if (p.level == Problem.Level.ERROR) {
                    return false;
                }
            }
            return true;
        }
    }

    static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,31}");
    static final int MAX_LINES = 16;
    static final int MAX_ROLES = 8;
    static final int MAX_STEPS = 500;
    static final int MAX_REPEAT = 4096;

    private final Result result = new Result();
    private int totalSteps;

    private DefLoader() {
    }

    // ------------------------------------------------------------ entry points

    public static Result loadFile(File f) {
        try {
            return load(JsonParser.parseFile(f));
        } catch (JsonException e) {
            return fail(e.line, e.col, e.detail);
        } catch (IOException e) {
            return fail(0, 0, "cannot read file: " + e.getMessage());
        }
    }

    public static Result loadStream(InputStream in) {
        try {
            return load(JsonParser.parseStream(in));
        } catch (JsonException e) {
            return fail(e.line, e.col, e.detail);
        } catch (IOException e) {
            return fail(0, 0, "cannot read: " + e.getMessage());
        }
    }

    public static Result loadText(String text) {
        try {
            return load(JsonParser.parse(text));
        } catch (JsonException e) {
            return fail(e.line, e.col, e.detail);
        }
    }

    private static Result fail(int line, int col, String msg) {
        Result r = new Result();
        r.problems.add(new Problem(Problem.Level.ERROR, line, col, msg));
        return r;
    }

    public static Result load(Json.Node root) {
        DefLoader l = new DefLoader();
        l.result.def = l.root(root);
        if (l.result.def != null) {
            Validator.validate(l.result.def, l.result.problems);
        }
        return l.result;
    }

    // ------------------------------------------------------------ sections

    private ProtocolDef root(Json.Node node) {
        Obj o = obj(node, "the definition");
        if (o == null) {
            return null;
        }
        o.allow("formatVersion", "name", "description", "example", "roles", "lines", "timing",
                "encoding", "electrical", "params", "devices", "transmitters", "conditions", "frame", "errors", "macros", "rules");
        ProtocolDef d = new ProtocolDef();

        Long ver = o.integer("formatVersion", true, 1, 1000);
        if (ver != null && ver > ProtocolDef.FORMAT_VERSION) {
            error(o.get("formatVersion"), "this file needs a newer version of Protocol Lab (format "
                    + ver + ", this app reads up to " + ProtocolDef.FORMAT_VERSION + ")");
        }
        d.name = o.text("name", true, 1, 40);
        String desc = o.text("description", false, 0, 2000);
        if (desc != null) {
            d.description = desc;
        }
        String ex = o.text("example", false, 0, 4000);
        if (ex != null) {
            d.example = ex;
        }

        Json.Arr roles = o.array("roles", true, 1, MAX_ROLES);
        if (roles != null) {
            for (Json.Node r : roles.items()) {
                String s = textValue(r, "a role");
                if (s != null && checkName(r, s, "role") && !d.roles.contains(s)) {
                    d.roles.add(s);
                } else if (s != null && d.roles.contains(s)) {
                    error(r, "role \"" + s + "\" is listed twice");
                }
            }
        }

        Json.Arr lines = o.array("lines", true, 1, MAX_LINES);
        if (lines != null) {
            for (Json.Node ln : lines.items()) {
                LineDef ld = line(ln, d);
                if (ld != null) {
                    if (d.line(ld.name) != null) {
                        error(ln, "line \"" + ld.name + "\" is defined twice");
                    } else {
                        d.lines.add(ld);
                    }
                }
            }
        }

        Obj timing = o.object("timing", true);
        if (timing != null) {
            timing.allow("bitRate", "frameGap");
            Double br = timing.decimal("bitRate", true, 1, 1e9);
            if (br != null) {
                d.bitRate = br;
            }
            Double gap = timing.decimal("frameGap", false, 0, 1000);
            if (gap != null) {
                d.frameGap = gap;
            }
        }

        Obj enc = o.object("encoding", true);
        if (enc != null) {
            encoding(enc, d);
        }

        Obj el = o.object("electrical", false);
        if (el != null) {
            el.allow("supply", "pullup", "capacitance", "driveOhms", "vih", "vil");
            Double v;
            if ((v = el.decimal("supply", false, 0.1, 48)) != null) {
                d.electrical.supply = v;
            }
            if ((v = el.decimal("pullup", false, 10, 10e6)) != null) {
                d.electrical.pullupOhms = v;
            }
            if ((v = el.decimal("capacitance", false, 0.1, 100000)) != null) {
                d.electrical.capacitancePf = v;
            }
            if ((v = el.decimal("driveOhms", false, 1, 100000)) != null) {
                d.electrical.driveOhms = v;
            }
            if ((v = el.decimal("vih", false, 0.05, 0.95)) != null) {
                d.electrical.vih = v;
            }
            if ((v = el.decimal("vil", false, 0.05, 0.95)) != null) {
                d.electrical.vil = v;
            }
            if (d.electrical.vil >= d.electrical.vih) {
                error(el.raw, "\"vil\" must be lower than \"vih\" (they are fractions of the supply, e.g. 0.3 and 0.7)");
            }
        }

        Obj params = o.object("params", false);
        if (params != null) {
            for (Map.Entry<String, Json.Node> e : params.raw.members().entrySet()) {
                Obj po = obj(e.getValue(), "param \"" + e.getKey() + "\"");
                if (po == null || !checkName(e.getValue(), e.getKey(), "param")) {
                    continue;
                }
                po.allow("default", "max", "caption");
                Param p = new Param();
                p.name = e.getKey();
                Long mx = po.integer("max", false, 1, 4096);
                if (mx != null) {
                    p.max = mx;
                }
                Long dv = po.integer("default", false, 0, 4096);
                if (dv != null) {
                    p.defaultValue = dv;
                }
                String cap = po.text("caption", false, 0, 300);
                if (cap != null) {
                    p.caption = cap;
                }
                d.params.put(p.name, p);
            }
        }
        d.errorModel = o.choice("errors", false, "can");
        d.rules = o.choice("rules", false, "usb");
        Obj mac = o.object("macros", false);
        if (mac != null) {
            for (Map.Entry<String, Json.Node> e : mac.raw.members().entrySet()) {
                if (!(e.getValue() instanceof Json.Str)) {
                    error(e.getValue(), "a macro is the name of a built-in shorthand, like \"onewireSearch\"");
                    continue;
                }
                String id = ((Json.Str) e.getValue()).value;
                if (!protocollab.engine.Macros.exists(id)) {
                    error(e.getValue(), "unknown macro \"" + id + "\" (known: " + protocollab.engine.Macros.NAMES + ")");
                    continue;
                }
                d.macros.put(e.getKey(), id);
            }
        }
        Json.Arr tx = o.array("transmitters", false, 2, MAX_ROLES);
        if (tx != null) {
            for (Json.Node tn : tx.items()) {
                String n = textValue(tn, "a role");
                if (n != null) {
                    d.transmitters.add(n);
                }
            }
        }
        Json.Arr devs = o.array("devices", false, 0, 16);
        if (devs != null) {
            for (Json.Node dn : devs.items()) {
                Obj dv = obj(dn, "a device");
                if (dv == null) {
                    continue;
                }
                dv.allow("type", "address", "name", "data");
                DeviceDef dd = new DeviceDef();
                dd.type = dv.choice("type", true, "eeprom24c02", "pcf8574", "lm75");
                Long a = dv.value("address", true);
                dd.address = a != null ? a : 0;
                String lb = dv.text("name", false, 0, 60);
                dd.label = lb != null ? lb : "";
                Json.Node data = dv.get("data");
                if (data instanceof Json.Str) {
                    for (char ch : ((Json.Str) data).value.toCharArray()) {
                        dd.data.add((long) (ch & 0xFF));
                    }
                } else if (data instanceof Json.Arr) {
                    for (Json.Node b : ((Json.Arr) data).items()) {
                        Long v = b instanceof Json.Str ? parseValue(((Json.Str) b).value)
                                : b instanceof Json.Num ? Long.valueOf(((Json.Num) b).value.longValue()) : null;
                        if (v == null || v < 0 || v > 255) {
                            error(b, "device data must be bytes (0-255, \"0x41\" or \"'A'\")");
                        } else {
                            dd.data.add(v);
                        }
                    }
                } else if (data != null) {
                    error(data, "\"data\" must be text or a list of bytes");
                }
                if (dd.type != null) {
                    d.devices.add(dd);
                }
            }
        }

        Obj conds = o.object("conditions", false);
        if (conds != null) {
            for (Map.Entry<String, Json.Node> e : conds.raw.members().entrySet()) {
                Obj c = obj(e.getValue(), "condition \"" + e.getKey() + "\"");
                if (c == null || !checkName(e.getValue(), e.getKey(), "condition")) {
                    continue;
                }
                c.allow("caption", "steps", "followedBy");
                Condition cd = new Condition();
                cd.name = e.getKey();
                cd.followedBy = c.name("followedBy", false, "condition");
                String cap = c.text("caption", false, 0, 500);
                if (cap != null) {
                    cd.caption = cap;
                }
                Json.Arr steps = c.array("steps", true, 1, 32);
                if (steps != null) {
                    for (Json.Node sn : steps.items()) {
                        Step s = step(sn, d, 0);
                        if (s instanceof SetStep) {
                            cd.steps.add(s);
                        } else if (s != null) {
                            error(sn, "a condition may only contain \"set\" steps");
                        }
                    }
                }
                d.conditions.put(cd.name, cd);
            }
        }

        Json.Arr frame = o.array("frame", true, 1, MAX_STEPS);
        if (frame != null) {
            for (Json.Node sn : frame.items()) {
                Step s = step(sn, d, 0);
                if (s != null) {
                    d.frame.add(s);
                }
            }
        }
        return d;
    }

    private LineDef line(Json.Node node, ProtocolDef d) {
        Obj o = obj(node, "a line");
        if (o == null) {
            return null;
        }
        o.allow("name", "drive", "idle", "owner", "color", "carrier");
        LineDef l = new LineDef();
        l.name = o.name("name", true, "line");
        if (l.name == null) {
            return null;
        }
        String drv = o.choice("drive", false, "pushpull", "opendrain");
        if ("opendrain".equals(drv)) {
            l.drive = Drive.OPENDRAIN;
        }
        Long idle = o.integer("idle", false, 0, 1);
        if (idle != null) {
            l.idle = idle.intValue();
        }
        l.owner = o.name("owner", false, "role");
        String col = o.text("color", false, 7, 7);
        if (col != null) {
            if (!col.matches("#[0-9A-Fa-f]{6}")) {
                error(o.get("color"), "color must look like \"#33CC66\"");
            } else {
                l.color = col;
            }
        }
        Obj car = o.object("carrier", false);
        if (car != null) {
            car.allow("of", "hz", "when");
            l.carrierOf = car.name("of", true, "line");
            Double hz = car.decimal("hz", true, 100, 10e6);
            l.carrierHz = hz == null ? 38000 : hz;
            Long w = car.integer("when", false, 0, 1);
            l.carrierWhen = w == null ? 0 : w.intValue();
        }
        return l;
    }

    private void encoding(Obj o, ProtocolDef d) {
        o.allow("type", "clock", "clockBy", "sampleEdge", "clockAfterBit", "stuffAfter", "convention",
                "active", "one", "zero", "sampleAt", "slotBy", "mark", "minus", "stuffOnes");
        Long st = o.integer("stuffAfter", false, 0, 16);
        if (st != null) {
            d.encoding.stuffAfter = st.intValue();
        }
        String t = o.choice("type", true, "nrz", "clocked", "manchester", "pulse", "pulseDistance", "nrzi");
        Encoding e = d.encoding;
        if ("clocked".equals(t)) {
            e.type = EncodingType.CLOCKED;
            e.clock = o.name("clock", true, "line");
            e.clockBy = o.name("clockBy", false, "role");
            String edge = o.choice("sampleEdge", false, "rising", "falling");
            e.sampleRising = !"falling".equals(edge);
            Long after = o.integer("clockAfterBit", false, 0, 1);
            e.clockAfterBit = after != null ? after.intValue() : (e.sampleRising ? 0 : 1);
        } else if ("nrzi".equals(t)) {
            e.type = EncodingType.NRZI;
            e.minus = o.name("minus", false, "line");
            Long so = o.integer("stuffOnes", false, 1, 64);
            e.stuffOnes = so == null ? 0 : so.intValue();
        } else if ("pulseDistance".equals(t)) {
            e.type = EncodingType.PULSE_DISTANCE;
            Long act = o.integer("active", false, 0, 1);
            e.pulseActive = act == null ? 1 : act.intValue();
            Double mk = o.decimal("mark", true, 0.1, 100);
            Double zero = o.decimal("zero", true, 0.1, 100);
            Double one = o.decimal("one", true, 0.1, 100);
            e.mark = mk == null ? 1 : mk;
            e.spaceZero = zero == null ? 1 : zero;
            e.spaceOne = one == null ? 3 : one;
            if (zero != null && one != null && Math.abs(one - zero) < 0.5) {
                error(o.get("one"), "the spaces for a 1 and a 0 must differ by at least half a bit time");
            }
        } else if ("manchester".equals(t)) {
            e.type = EncodingType.MANCHESTER;
            e.thomas = "thomas".equals(o.choice("convention", false, "ieee", "thomas"));
        } else if ("pulse".equals(t)) {
            e.type = EncodingType.PULSE;
            Long act = o.integer("active", false, 0, 1);
            e.pulseActive = act == null ? 1 : act.intValue();
            Double one = o.decimal("one", true, 0.01, 0.99);
            Double zero = o.decimal("zero", true, 0.01, 0.99);
            Double at = o.decimal("sampleAt", true, 0.01, 0.99);
            e.pulseOne = one == null ? 0.64 : one;
            e.pulseZero = zero == null ? 0.32 : zero;
            e.sampleAt = at == null ? 0.5 : at;
            e.slotBy = o.name("slotBy", false, "role");
            if (one != null && zero != null && at != null) {
                double lo = Math.min(one, zero);
                double hi = Math.max(one, zero);
                if (Math.abs(one - zero) < 0.05) {
                    error(o.get("one"), "\"one\" and \"zero\" must differ clearly, or a receiver cannot tell them apart");
                } else if (at <= lo || at >= hi) {
                    error(o.get("sampleAt"), "\"sampleAt\" must lie between the two pulse lengths ("
                            + fmt(lo) + " and " + fmt(hi) + "), where a 1 and a 0 look different");
                }
            }
        } else if ("nrz".equals(t)) {
            e.type = EncodingType.NRZ;
            for (String k : new String[]{"clock", "clockBy", "sampleEdge", "clockAfterBit"}) {
                if (o.has(k)) {
                    warn(o.get(k), "\"" + k + "\" is only used by clocked encodings and is ignored here");
                }
            }
        }
    }

    // ------------------------------------------------------------ steps

    private Step step(Json.Node node, ProtocolDef d, int depth) {
        if (++totalSteps > 5000) {
            if (totalSteps == 5001) {
                error(node, "too many steps in this definition (limit 5000)");
            }
            return null;
        }
        Obj o = obj(node, "a step");
        if (o == null) {
            return null;
        }
        List<String> kinds = new ArrayList<String>();
        for (String k : new String[]{"set", "cond", "field", "repeat", "switch"}) {
            if (o.has(k)) {
                kinds.add(k);
            }
        }
        if (kinds.size() != 1) {
            error(node, kinds.isEmpty()
                    ? "a step needs one of \"set\", \"cond\", \"field\", \"repeat\" or \"switch\""
                    : "a step can only be one kind, but has " + kinds);
            return null;
        }
        String kind = kinds.get(0);
        Step s;
        if (kind.equals("set")) {
            o.allow("set", "to", "hold", "by", "label", "caption", "stuff", "with");
            SetStep st = new SetStep();
            st.line = o.name("set", true, "line");
            Long to = o.integer("to", true, 0, 1);
            st.to = to != null ? to.intValue() : 0;
            Double h = o.decimal("hold", true, 0.02, 1000);
            st.hold = h != null ? h : 1;
            st.by = o.name("by", false, "role");
            String lb = o.text("label", false, 0, 40);
            st.label = lb != null ? lb : "";
            Obj wi = o.object("with", false);
            if (wi != null) {
                for (Map.Entry<String, Json.Node> e : wi.raw.members().entrySet()) {
                    Long lv = e.getValue() instanceof Json.Num ? parseValue(((Json.Num) e.getValue()).raw) : null;
                    if (lv == null || (lv != 0 && lv != 1)) {
                        error(e.getValue(), "\"with\" sets other lines to 0 or 1, like { \"DM\": 1 }");
                        continue;
                    }
                    st.with.put(e.getKey(), lv.intValue());
                }
            }
            s = st;
        } else if (kind.equals("cond")) {
            o.allow("cond", "name", "caption", "stuff");
            CondStep cs = new CondStep();
            Json.Node cn = o.get("cond");
            if (cn instanceof Json.Arr) {
                Json.Arr ca = (Json.Arr) cn;
                if (ca.size() < 1 || ca.size() > 8) {
                    error(cn, "a list of conditions needs 1 to 8 names");
                }
                for (Json.Node x : ca.items()) {
                    String n = textValue(x, "a condition name");
                    if (n != null && checkName(x, n, "condition")) {
                        cs.choices.add(n);
                    }
                }
                cs.valueName = o.name("name", ca.size() > 1, "value");
            } else {
                String n = o.name("cond", true, "condition");
                if (n != null) {
                    cs.choices.add(n);
                }
                if (o.has("name")) {
                    warn(o.get("name"), "\"name\" is only needed when \"cond\" is a list of choices");
                }
            }
            cs.name = cs.choices.isEmpty() ? null : cs.choices.get(0);
            s = cs;
        } else if (kind.equals("field")) {
            o.allow("field", "width", "order", "line", "by", "default", "last", "lanes",
                    "compute", "over", "meaning", "caption", "stuff", "stretch", "stretchBy");
            FieldStep f = new FieldStep();
            f.name = o.name("field", true, "field");
            Long w = o.integer("width", true, 1, 64);
            f.width = w != null ? w.intValue() : 8;
            String ord = o.choice("order", false, "msb", "lsb");
            f.msbFirst = !"lsb".equals(ord);
            if (o.has("lanes")) {
                if (o.has("line") || o.has("by") || o.has("default") || o.has("last")) {
                    error(node, "use either \"line\"/\"by\"/\"default\" or \"lanes\", not both");
                }
                Json.Arr lanes = o.array("lanes", true, 1, MAX_LINES);
                if (lanes != null) {
                    for (Json.Node ln : lanes.items()) {
                        Obj lo = obj(ln, "a lane");
                        if (lo == null) {
                            continue;
                        }
                        lo.allow("name", "line", "by", "default", "last");
                        Lane lane = new Lane();
                        lane.name = lo.name("name", true, "value");
                        lane.line = lo.name("line", true, "line");
                        lane.by = lo.name("by", false, "role");
                        Long dv = lo.value("default", false);
                        lane.defaultValue = dv != null ? dv : 0;
                        lane.lastValue = lo.value("last", false);
                        f.lanes.add(lane);
                    }
                }
            } else {
                Lane lane = new Lane();
                lane.name = f.name;
                lane.line = o.name("line", true, "line");
                lane.by = o.name("by", false, "role");
                Long dv = o.value("default", false);
                lane.defaultValue = dv != null ? dv : 0;
                lane.lastValue = o.value("last", false);
                f.lanes.add(lane);
            }
            f.stretchParam = o.name("stretch", false, "param");
            f.stretchBy = o.name("stretchBy", false, "role");
            String comp = o.choice("compute", false, "parityEven", "parityOdd", "sum8", "xor8", "crc8", "crc15can", "invert",
                    "crc5usb", "crc16usb");
            if (comp != null) {
                f.compute = comp.equals("parityEven") ? Compute.PARITY_EVEN
                        : comp.equals("parityOdd") ? Compute.PARITY_ODD
                        : comp.equals("sum8") ? Compute.SUM8
                        : comp.equals("xor8") ? Compute.XOR8
                        : comp.equals("crc15can") ? Compute.CRC15_CAN
                        : comp.equals("invert") ? Compute.INVERT
                        : comp.equals("crc5usb") ? Compute.CRC5_USB
                        : comp.equals("crc16usb") ? Compute.CRC16_USB : Compute.CRC8;
                Json.Arr over = o.array("over", true, 1, 32);
                if (over != null) {
                    for (Json.Node on : over.items()) {
                        String n = textValue(on, "a field name");
                        if (n != null) {
                            f.over.add(n);
                        }
                    }
                }
            } else if (o.has("over")) {
                error(o.get("over"), "\"over\" is only used together with \"compute\"");
            }
            Obj mean = o.object("meaning", false);
            if (mean != null) {
                for (Map.Entry<String, Json.Node> e : mean.raw.members().entrySet()) {
                    Long k = parseValue(e.getKey());
                    String v = textValue(e.getValue(), "a meaning");
                    if (k == null) {
                        error(e.getValue(), "meaning key \"" + e.getKey() + "\" is not a value (use e.g. \"0\" or \"0x1F\")");
                    } else if (v != null) {
                        f.meaning.put(k, v);
                    }
                }
            }
            s = f;
        } else if (kind.equals("switch")) {
            o.allow("switch", "cases", "else", "caption");
            SwitchStep sw = new SwitchStep();
            sw.on = o.name("switch", true, "field");
            if (depth >= 4) {
                error(node, "steps are nested too deeply (limit 4)");
                return null;
            }
            Obj cases = o.object("cases", true);
            if (cases != null) {
                for (Map.Entry<String, Json.Node> e : cases.raw.members().entrySet()) {
                    Long k = parseValue(e.getKey());
                    if (k == null) {
                        error(e.getValue(), "case \"" + e.getKey() + "\" is not a value (use e.g. \"0\" or \"0x1F\")");
                        continue;
                    }
                    if (!(e.getValue() instanceof Json.Arr)) {
                        error(e.getValue(), "each case must be a list of steps [ ... ]");
                        continue;
                    }
                    List<Step> list = new ArrayList<Step>();
                    for (Json.Node sn : ((Json.Arr) e.getValue()).items()) {
                        Step c = step(sn, d, depth + 1);
                        if (c != null) {
                            list.add(c);
                        }
                    }
                    sw.cases.put(k, list);
                }
            }
            Json.Arr els = o.array("else", false, 0, MAX_STEPS);
            if (els != null) {
                for (Json.Node sn : els.items()) {
                    Step c = step(sn, d, depth + 1);
                    if (c != null) {
                        sw.otherwise.add(c);
                    }
                }
            }
            s = sw;
        } else {
            o.allow("repeat", "count", "countFrom", "countMax", "until", "steps", "caption", "join", "tail");
            Long cm = o.integer("countMax", false, 1, MAX_REPEAT);
            RepeatStep r = new RepeatStep();
            r.name = o.name("repeat", true, "repeat");
            Json.Node cn = o.get("count");
            boolean hasFrom = o.has("countFrom");
            if (cn != null && hasFrom) {
                error(node, "use either \"count\" or \"countFrom\", not both");
            }
            if (cn instanceof Json.Str && "auto".equals(((Json.Str) cn).value)) {
                r.auto = true;
            } else if (cn != null) {
                Long c = o.integer("count", true, 1, MAX_REPEAT);
                r.count = c != null ? c.intValue() : 1;
            } else if (hasFrom) {
                r.countFrom = o.name("countFrom", true, "field or param");
            } else {
                error(node, "a repeat needs \"count\" (a number or \"auto\") or \"countFrom\"");
            }
            r.countMax = cm != null ? cm.intValue() : 0;
            Long tl = o.integer("tail", false, 1, 512);
            r.tail = tl == null ? 0 : tl.intValue();
            Obj jn = o.object("join", false);
            if (jn != null) {
                jn.allow("field", "as");
                r.joinField = jn.name("field", true, "field");
                r.joinAs = jn.name("as", true, "name");
            }
            Json.Arr until = o.array("until", false, 1, 8);
            if (until != null) {
                for (Json.Node un : until.items()) {
                    String n = textValue(un, "a condition name");
                    if (n != null) {
                        r.until.add(n);
                    }
                }
            }
            if (depth >= 4) {
                error(node, "repeats are nested too deeply (limit 4)");
                return null;
            }
            Json.Arr steps = o.array("steps", true, 1, MAX_STEPS);
            if (steps != null) {
                for (Json.Node sn : steps.items()) {
                    Step c = step(sn, d, depth + 1);
                    if (c != null) {
                        r.steps.add(c);
                    }
                }
            }
            s = r;
        }
        String cap = o.text("caption", false, 0, 500);
        if (cap != null) {
            s.caption = cap;
        }
        Json.Node stf = o.get("stuff");
        if (stf instanceof Json.Bool) {
            s.stuff = ((Json.Bool) stf).value;
        } else if (stf != null) {
            error(stf, "\"stuff\" must be true or false");
        }
        s.srcLine = node.line;
        s.srcCol = node.col;
        return s;
    }

    // ------------------------------------------------------------ value helpers

    /** Parses 42, 0x2A, 0b101010 or 'A'. Returns null if not a value. */
    public static Long parseValue(String s) {
        if (s == null) {
            return null;
        }
        s = s.trim().replace("_", "");
        try {
            if (s.length() == 3 && s.charAt(0) == '\'' && s.charAt(2) == '\'') {
                return (long) s.charAt(1);
            }
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return s.length() > 2 && s.length() <= 18 ? Long.parseUnsignedLong(s.substring(2), 16) : null;
            }
            if (s.startsWith("0b") || s.startsWith("0B")) {
                return s.length() > 2 && s.length() <= 66 ? Long.parseUnsignedLong(s.substring(2), 2) : null;
            }
            if (s.matches("[0-9]{1,19}")) {
                return Long.parseLong(s);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return null;
    }

    private boolean checkName(Json.Node at, String s, String what) {
        if (!NAME.matcher(s).matches()) {
            error(at, what + " name \"" + printable(s) + "\" is not allowed: use letters, digits and _, "
                    + "starting with a letter, up to 32 characters");
            return false;
        }
        return true;
    }

    private String textValue(Json.Node n, String what) {
        if (n instanceof Json.Str) {
            return ((Json.Str) n).value;
        }
        error(n, what + " must be text in double quotes, found " + n.typeName());
        return null;
    }

    private Obj obj(Json.Node n, String what) {
        if (n instanceof Json.Obj) {
            return new Obj((Json.Obj) n);
        }
        error(n, what + " must be an object { ... }, found " + n.typeName());
        return null;
    }

    void error(Json.Node at, String msg) {
        result.problems.add(new Problem(Problem.Level.ERROR, at.line, at.col, msg));
    }

    void warn(Json.Node at, String msg) {
        result.problems.add(new Problem(Problem.Level.WARNING, at.line, at.col, msg));
    }

    static String printable(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c < 0x20 || c == 0x7F || (c >= 0x80 && !Character.isLetterOrDigit(c))) {
                sb.append(String.format("\\u%04X", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = Character.toLowerCase(a.charAt(i - 1)) == Character.toLowerCase(b.charAt(j - 1)) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    // ------------------------------------------------------------ strict object reader

    /** Wraps a JSON object; tracks which names were used so unknown names can be reported. */
    private final class Obj {
        final Json.Obj raw;
        final Set<String> allowed = new HashSet<String>();

        Obj(Json.Obj raw) {
            this.raw = raw;
        }

        void allow(String... names) {
            allowed.addAll(Arrays.asList(names));
            for (String k : raw.members().keySet()) {
                if (!allowed.contains(k)) {
                    String best = null;
                    int bestD = 3;
                    for (String a : allowed) {
                        int dd = distance(k, a);
                        if (dd < bestD) {
                            bestD = dd;
                            best = a;
                        }
                    }
                    error(raw.get(k), "unknown name \"" + printable(k) + "\""
                            + (best != null ? " - did you mean \"" + best + "\"?" : ""));
                }
            }
        }

        boolean has(String k) {
            return raw.has(k);
        }

        Json.Node get(String k) {
            return raw.get(k);
        }

        private Json.Node need(String k, boolean required) {
            Json.Node n = raw.get(k);
            if (n == null && required) {
                error(raw, "\"" + k + "\" is required here");
            }
            return n;
        }

        String text(String k, boolean required, int minLen, int maxLen) {
            Json.Node n = need(k, required);
            if (n == null) {
                return null;
            }
            if (!(n instanceof Json.Str)) {
                error(n, "\"" + k + "\" must be text in double quotes, found " + n.typeName());
                return null;
            }
            String s = ((Json.Str) n).value;
            if (s.length() < minLen || s.length() > maxLen) {
                error(n, "\"" + k + "\" must be " + (minLen == maxLen ? minLen + " characters"
                        : minLen + " to " + maxLen + " characters") + " long");
                return null;
            }
            for (char c : s.toCharArray()) {
                if (c < 0x20 && c != '\n' && c != '\t') {
                    error(n, "\"" + k + "\" contains an unreadable control character");
                    return null;
                }
            }
            return s;
        }

        String name(String k, boolean required, String what) {
            String s = text(k, required, 1, 64);
            if (s == null) {
                return null;
            }
            return checkName(raw.get(k), s, what) ? s : null;
        }

        String choice(String k, boolean required, String... options) {
            String s = text(k, required, 0, 64);
            if (s == null) {
                return null;
            }
            for (String opt : options) {
                if (opt.equals(s)) {
                    return s;
                }
            }
            error(raw.get(k), "\"" + k + "\" must be one of " + Arrays.toString(options)
                    + ", found \"" + printable(s) + "\"");
            return null;
        }

        Long integer(String k, boolean required, long min, long max) {
            Json.Node n = need(k, required);
            if (n == null) {
                return null;
            }
            if (!(n instanceof Json.Num)) {
                error(n, "\"" + k + "\" must be a whole number, found " + n.typeName()
                        + (n instanceof Json.Str ? " (remove the quotes)" : ""));
                return null;
            }
            BigDecimal v = ((Json.Num) n).value;
            if (v.stripTrailingZeros().scale() > 0) {
                error(n, "\"" + k + "\" must be a whole number, found " + ((Json.Num) n).raw);
                return null;
            }
            if (v.compareTo(BigDecimal.valueOf(min)) < 0 || v.compareTo(BigDecimal.valueOf(max)) > 0) {
                error(n, "\"" + k + "\" must be between " + min + " and " + max + ", found " + ((Json.Num) n).raw);
                return null;
            }
            return v.longValue();
        }

        Double decimal(String k, boolean required, double min, double max) {
            Json.Node n = need(k, required);
            if (n == null) {
                return null;
            }
            if (!(n instanceof Json.Num)) {
                error(n, "\"" + k + "\" must be a number, found " + n.typeName()
                        + (n instanceof Json.Str ? " (remove the quotes)" : ""));
                return null;
            }
            double v = ((Json.Num) n).value.doubleValue();
            if (v < min || v > max || Double.isNaN(v)) {
                error(n, "\"" + k + "\" must be between " + fmt(min) + " and " + fmt(max)
                        + ", found " + ((Json.Num) n).raw);
                return null;
            }
            return v;
        }

        /** A bit value: a whole number, or text like "0x41", "0b0101" or "'A'". */
        Long value(String k, boolean required) {
            Json.Node n = need(k, required);
            if (n == null) {
                return null;
            }
            if (n instanceof Json.Str) {
                Long v = parseValue(((Json.Str) n).value);
                if (v == null) {
                    error(n, "\"" + k + "\" is not a value: use 65, \"0x41\", \"0b01000001\" or \"'A'\"");
                }
                return v;
            }
            return integer(k, required, 0, Long.MAX_VALUE);
        }

        Json.Arr array(String k, boolean required, int minSize, int maxSize) {
            Json.Node n = need(k, required);
            if (n == null) {
                return null;
            }
            if (!(n instanceof Json.Arr)) {
                error(n, "\"" + k + "\" must be a list [ ... ], found " + n.typeName());
                return null;
            }
            Json.Arr a = (Json.Arr) n;
            if (a.size() < minSize || a.size() > maxSize) {
                error(n, "\"" + k + "\" must have " + minSize + " to " + maxSize + " entries, found " + a.size());
                return null;
            }
            return a;
        }

        Obj object(String k, boolean required) {
            Json.Node n = need(k, required);
            if (n == null) {
                return null;
            }
            return obj(n, "\"" + k + "\"");
        }
    }

    static String fmt(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) {
            return String.valueOf((long) d);
        }
        return String.valueOf(d);
    }
}
