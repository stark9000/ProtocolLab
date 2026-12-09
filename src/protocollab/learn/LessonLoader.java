/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import protocollab.json.Json;
import protocollab.json.JsonException;
import protocollab.json.JsonParser;
import protocollab.model.Problem;

/**
 * Reads lesson files with the same strict JSON parser as protocol definitions:
 * wrong types, unknown names and missing values are all reported with their line.
 */
public final class LessonLoader {

    public static final String[] BUILTIN = {
        "01_scope.json", "02_uart.json", "03_parity.json", "04_mystery.json", "05_spi.json",
        "06_i2c_ack.json", "07_pullup.json", "08_breakpoints.json", "09_design.json", "10_i2c_read.json", "11_can.json",
        "12_be_the_uart.json", "13_i2c_by_hand.json", "14_fault_finder.json", "15_can_errors.json", "16_line_codes.json", "17_ir_remote.json", "18_usb.json"
    };

    public static final class Result {
        public Lesson lesson;
        public final List<Problem> problems = new ArrayList<Problem>();

        public boolean ok() {
            return lesson != null && problems.isEmpty();
        }
    }

    private final Result r = new Result();

    private LessonLoader() {
    }

    public static List<Lesson> loadBuiltins(List<String> errors) {
        List<Lesson> out = new ArrayList<Lesson>();
        for (String f : BUILTIN) {
            InputStream in = protocollab.Res.stream("/protocollab/lessons/" + f);
            if (in == null) {
                errors.add(f + ": missing");
                continue;
            }
            Result res;
            try {
                res = load(JsonParser.parseStream(in));
            } catch (JsonException e) {
                errors.add(f + ": " + e.getMessage());
                continue;
            } catch (IOException e) {
                errors.add(f + ": " + e.getMessage());
                continue;
            } finally {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
            for (Problem p : res.problems) {
                errors.add(f + ": " + p);
            }
            if (res.ok()) {
                out.add(res.lesson);
            }
        }
        return out;
    }

    public static Result loadText(String text) {
        try {
            return load(JsonParser.parse(text));
        } catch (JsonException e) {
            Result res = new Result();
            res.problems.add(new Problem(Problem.Level.ERROR, e.line, e.col, e.detail));
            return res;
        }
    }

    public static Result load(Json.Node root) {
        LessonLoader l = new LessonLoader();
        l.r.lesson = l.lesson(root);
        return l.r;
    }

    // ------------------------------------------------------------ sections

    private Lesson lesson(Json.Node n) {
        Json.Obj o = obj(n, "the lesson", "formatVersion", "id", "title", "subtitle", "xp", "badge",
                "timed", "vars", "steps");
        if (o == null) {
            return null;
        }
        Lesson les = new Lesson();
        integer(o, "formatVersion", true, 1, 1);
        les.id = text(o, "id", true);
        les.title = text(o, "title", true);
        String sub = text(o, "subtitle", false);
        if (sub != null) {
            les.subtitle = sub;
        }
        Long xp = integer(o, "xp", false, 0, 10000);
        if (xp != null) {
            les.xp = xp.intValue();
        }
        Boolean timed = bool(o, "timed");
        les.timed = timed != null && timed;
        Json.Node b = o.get("badge");
        if (b != null) {
            Json.Obj bo = obj(b, "badge", "id", "name", "text");
            if (bo != null) {
                les.badge = new Lesson.Badge();
                les.badge.id = text(bo, "id", true);
                les.badge.name = text(bo, "name", true);
                String t = text(bo, "text", false);
                if (t != null) {
                    les.badge.text = t;
                }
            }
        }
        Json.Node vars = o.get("vars");
        if (vars != null) {
            Json.Obj vo = obj(vars, "vars");
            if (vo != null) {
                for (Map.Entry<String, Json.Node> e : vo.members().entrySet()) {
                    Json.Obj range = obj(e.getValue(), "var " + e.getKey(), "min", "max");
                    if (range != null) {
                        Long lo = integer(range, "min", true, 0, 1L << 32);
                        Long hi = integer(range, "max", true, 0, 1L << 32);
                        if (lo != null && hi != null) {
                            if (hi < lo) {
                                err(range, "max must not be smaller than min");
                            } else {
                                les.vars.put(e.getKey(), new int[]{lo.intValue(), hi.intValue()});
                            }
                        }
                    }
                }
            }
        }
        Json.Node steps = o.get("steps");
        if (!(steps instanceof Json.Arr) || ((Json.Arr) steps).size() == 0) {
            err(steps != null ? steps : o, "\"steps\" must be a non-empty list");
        } else {
            for (Json.Node sn : ((Json.Arr) steps).items()) {
                Lesson.Step st = step(sn);
                if (st != null) {
                    les.steps.add(st);
                }
            }
        }
        return les;
    }

    private Lesson.Step step(Json.Node n) {
        Json.Obj o = obj(n, "a step", "title", "text", "setup", "spotlight", "task");
        if (o == null) {
            return null;
        }
        Lesson.Step s = new Lesson.Step();
        String t = text(o, "title", false);
        if (t != null) {
            s.title = t;
        }
        t = text(o, "text", false);
        if (t != null) {
            s.text = t;
        }
        s.spotlight = choice(o, "spotlight", false, TARGETS);
        if (o.get("setup") != null) {
            s.setup = setup(o.get("setup"));
        }
        if (o.get("task") != null) {
            s.task = task(o.get("task"));
        }
        if (s.text.isEmpty() && s.task == null) {
            err(o, "a step needs \"text\" or a \"task\"");
        }
        return s;
    }

    static final String[] TARGETS = {
        "run", "step", "back", "first", "last", "play", "continue", "speed", "granularity",
        "send", "scope", "table", "caption", "protocol", "tab:Send", "tab:Definition",
        "tab:Scope", "tab:Breaks", "tab:About", "tab:Learn", "hand", "view:hand", "faults", "sampler"
    };

    private Lesson.Setup setup(Json.Node n) {
        Json.Obj o = obj(n, "setup", "protocol", "send", "run", "granularity", "step", "show",
                "electrical", "hideDecoded", "clearBreakpoints", "tab", "faults", "clearFaults", "sampleRate",
                "view", "hand");
        if (o == null) {
            return null;
        }
        Lesson.Setup s = new Lesson.Setup();
        s.protocol = text(o, "protocol", false);
        s.send = text(o, "send", false);
        Boolean b = bool(o, "run");
        s.run = b != null && b;
        s.granularity = choice(o, "granularity", false, "bit", "field", "frame");
        Json.Node st = o.get("step");
        if (st instanceof Json.Str) {
            s.stepTo = choice(o, "step", false, "start", "end");
        } else if (st != null) {
            Json.Obj so = obj(st, "step", "field", "frame");
            if (so != null) {
                s.stepTo = "part";
                s.stepField = text(so, "field", true);
                Long f = integer(so, "frame", false, 1, 10000);
                s.stepFrame = f == null ? 1 : f.intValue();
            }
        }
        Json.Node show = o.get("show");
        if (show != null) {
            Json.Obj so = obj(show, "show", "voltages", "realEdges", "busShapes", "clockNumbers", "markers", "drivers");
            if (so != null) {
                for (String k : so.members().keySet()) {
                    Boolean v = bool(so, k);
                    if (v != null) {
                        s.show.put(k, v);
                    }
                }
            }
        }
        Json.Node el = o.get("electrical");
        if (el != null) {
            Json.Obj eo = obj(el, "electrical", "reset", "pullup", "capacitance");
            if (eo != null) {
                Boolean reset = bool(eo, "reset");
                s.resetElectrical = reset != null && reset;
                s.pullup = number(eo, "pullup", 10, 10e6);
                s.capacitance = number(eo, "capacitance", 1, 100000);
            }
        }
        s.hideDecoded = bool(o, "hideDecoded");
        b = bool(o, "clearBreakpoints");
        s.clearBreakpoints = b != null && b;
        s.tab = choice(o, "tab", false, "Send", "Definition", "Scope", "Breaks", "About", "Learn");
        b = bool(o, "clearFaults");
        s.clearFaults = b != null && b;
        s.sampleNs = rate(o, "sampleRate");
        s.view = choice(o, "view", false, "text", "frames", "hand");
        s.hand = text(o, "hand", false);
        Json.Node fl = o.get("faults");
        if (fl != null) {
            if (!(fl instanceof Json.Arr)) {
                err(fl, "\"faults\" must be a list of faults [ { ... } ]");
            } else {
                for (Json.Node fn : ((Json.Arr) fl).items()) {
                    Lesson.FaultSpec f = fault(fn);
                    if (f != null) {
                        s.faults.add(f);
                    }
                }
            }
        }
        return s;
    }

    private Long rate(Json.Obj o, String k) {
        String r = text(o, k, false);
        if (r == null) {
            return null;
        }
        long ns = protocollab.engine.Faults.parseRate(r);
        if (ns < 0) {
            err(o.get(k), "\"" + k + "\" must be like \"4 MHz\", \"500 kHz\" or \"off\"");
            return null;
        }
        return ns;
    }

    private Lesson.FaultSpec fault(Json.Node n) {
        Json.Obj o = obj(n, "a fault", "kind", "line", "at", "width", "atBit", "widthBit", "level", "amount", "seed", "hidden");
        if (o == null) {
            return null;
        }
        Lesson.FaultSpec f = new Lesson.FaultSpec();
        String k = choice(o, "kind", true, "glitch", "stuck", "noise", "noPullup", "clockError");
        if (k == null) {
            return null;
        }
        f.kind = "noPullup".equals(k) ? protocollab.engine.Faults.Kind.NO_PULLUP
                : "clockError".equals(k) ? protocollab.engine.Faults.Kind.CLOCK_ERROR
                : protocollab.engine.Faults.Kind.valueOf(k.toUpperCase(java.util.Locale.ROOT));
        f.line = text(o, "line", false);
        boolean onLine = f.kind == protocollab.engine.Faults.Kind.GLITCH || f.kind == protocollab.engine.Faults.Kind.STUCK
                || f.kind == protocollab.engine.Faults.Kind.NOISE;
        if (onLine && f.line == null) {
            err(o, "a " + k + " fault needs \"line\"");
        }
        boolean us = o.get("at") != null || o.get("width") != null;
        boolean bits = o.get("atBit") != null || o.get("widthBit") != null;
        if (us && bits) {
            err(o, "give times either in microseconds (\"at\", \"width\") or in bit times (\"atBit\", \"widthBit\"), not both");
        }
        f.inBits = bits;
        Double at = number(o, bits ? "atBit" : "at", 0, 1e9);
        Double w = number(o, bits ? "widthBit" : "width", 0, 1e9);
        f.at = at == null ? 0 : at;
        f.width = w == null ? 0 : w;
        Long lv = integer(o, "level", false, 0, 1);
        f.level = lv == null ? 0 : lv.intValue();
        Double am = number(o, "amount", -50, 10000);
        f.amount = am == null ? (f.kind == protocollab.engine.Faults.Kind.NOISE ? 10 : 5) : am;
        Long sd = integer(o, "seed", false, 0, Integer.MAX_VALUE);
        f.seed = sd == null ? 1 : sd;
        Boolean h = bool(o, "hidden");
        f.hidden = h != null && h;
        return f;
    }

    private Lesson.Task task(Json.Node n) {
        if (!(n instanceof Json.Obj)) {
            err(n, "a task must be an object { ... }");
            return null;
        }
        Json.Obj raw = (Json.Obj) n;
        String type = raw.get("type") instanceof Json.Str ? ((Json.Str) raw.get("type")).value : null;
        String[] common = {"type", "hint", "explain", "done"};
        String[] extra;
        if ("press".equals(type)) {
            extra = new String[]{"button"};
        } else if ("reach".equals(type)) {
            extra = new String[]{"field", "frame", "nack"};
        } else if ("decoded".equals(type)) {
            extra = new String[]{"checks", "show"};
        } else if ("quiz".equals(type)) {
            extra = new String[]{"question", "options", "answer"};
        } else if ("answer".equals(type)) {
            extra = new String[]{"question", "expect"};
        } else {
            err(n, "task \"type\" must be one of press, reach, decoded, quiz, answer");
            return null;
        }
        String[] all = Arrays.copyOf(common, common.length + extra.length);
        System.arraycopy(extra, 0, all, common.length, extra.length);
        Json.Obj o = obj(n, "a task", all);
        Lesson.Task t = new Lesson.Task();
        String h = text(o, "hint", false);
        if (h != null) {
            t.hint = h;
        }
        String ex = text(o, "explain", false);
        if (ex != null) {
            t.explain = ex;
        }
        String done = text(o, "done", false);
        if (done != null) {
            t.doneText = done;
        }
        if ("press".equals(type)) {
            t.type = Lesson.TaskType.PRESS;
            t.button = choice(o, "button", true, "run", "step", "back", "first", "last", "play", "continue");
        } else if ("reach".equals(type)) {
            t.type = Lesson.TaskType.REACH;
            t.field = text(o, "field", false);
            Long f = integer(o, "frame", false, 1, 10000);
            t.frame = f == null ? 0 : f.intValue();
            Boolean nk = bool(o, "nack");
            t.nack = nk != null && nk;
            if (t.field == null && !t.nack) {
                err(o, "a reach task needs \"field\" or \"nack\": true");
            }
        } else if ("decoded".equals(type)) {
            t.type = Lesson.TaskType.DECODED;
            Json.Node cs = o.get("checks");
            if (!(cs instanceof Json.Arr) || ((Json.Arr) cs).size() == 0) {
                err(cs != null ? cs : o, "\"checks\" must be a non-empty list");
            } else {
                for (Json.Node cn : ((Json.Arr) cs).items()) {
                    Json.Obj co = obj(cn, "a check", "frames", "noErrors", "anyError", "nack", "field", "equals", "frame",
                            "errorFrames", "node", "state");
                    if (co == null) {
                        continue;
                    }
                    Lesson.Check c = new Lesson.Check();
                    Long fr = integer(co, "frames", false, 0, 100000);
                    c.frames = fr == null ? null : fr.intValue();
                    Boolean x = bool(co, "noErrors");
                    c.noErrors = x != null && x;
                    x = bool(co, "anyError");
                    c.anyError = x != null && x;
                    x = bool(co, "nack");
                    c.nack = x != null && x;
                    c.field = text(co, "field", false);
                    c.equals = text(co, "equals", false);
                    Long cf = integer(co, "frame", false, 1, 100000);
                    c.frame = cf == null ? 0 : cf.intValue();
                    Long ef = integer(co, "errorFrames", false, 1, 100000);
                    c.errorFrames = ef == null ? null : ef.intValue();
                    c.node = text(co, "node", false);
                    c.state = choice(co, "state", false, "active", "passive", "busOff");
                    if ((c.node == null) != (c.state == null)) {
                        err(co, "\"node\" and \"state\" go together, like \"node\": \"nodeA\", \"state\": \"busOff\"");
                    }
                    if (c.field != null && c.equals == null) {
                        err(co, "a check with \"field\" also needs \"equals\"");
                    }
                    t.checks.add(c);
                }
            }
            Json.Node show = o.get("show");
            if (show != null) {
                Json.Obj so = obj(show, "show", "send", "pullup", "capacitance", "hand", "sampleRate", "clearFaults", "faults");
                if (so != null) {
                    Json.Node sf = so.get("faults");
                    if (sf instanceof Json.Arr) {
                        for (Json.Node fn : ((Json.Arr) sf).items()) {
                            Lesson.FaultSpec fs = fault(fn);
                            if (fs != null) {
                                t.showFaults.add(fs);
                            }
                        }
                    } else if (sf != null) {
                        err(sf, "\"faults\" must be a list of faults [ { ... } ]");
                    }
                    t.showHand = text(so, "hand", false);
                    t.showSampleNs = rate(so, "sampleRate");
                    Boolean cf = bool(so, "clearFaults");
                    t.showClearFaults = cf != null && cf;
                    t.showSend = text(so, "send", false);
                    t.showPullup = number(so, "pullup", 10, 10e6);
                    t.showCapacitance = number(so, "capacitance", 1, 100000);
                }
            }
        } else if ("quiz".equals(type)) {
            t.type = Lesson.TaskType.QUIZ;
            t.question = text(o, "question", true);
            Json.Node opts = o.get("options");
            if (!(opts instanceof Json.Arr) || ((Json.Arr) opts).size() < 2 || ((Json.Arr) opts).size() > 6) {
                err(opts != null ? opts : o, "\"options\" must be a list of 2 to 6 answers");
            } else {
                for (Json.Node on : ((Json.Arr) opts).items()) {
                    if (on instanceof Json.Str) {
                        t.options.add(((Json.Str) on).value);
                    } else {
                        err(on, "each option must be text");
                    }
                }
            }
            Long a = integer(o, "answer", true, 1, 6);
            t.answer = a == null ? 1 : a.intValue();
            if (t.answer > t.options.size() && !t.options.isEmpty()) {
                err(o.get("answer"), "\"answer\" is the number of the right option (1 to " + t.options.size() + ")");
            }
        } else {
            t.type = Lesson.TaskType.ANSWER;
            t.question = text(o, "question", true);
            t.expect = text(o, "expect", true);
        }
        return t;
    }

    // ------------------------------------------------------------ strict helpers

    private Json.Obj obj(Json.Node n, String what, String... allowed) {
        if (!(n instanceof Json.Obj)) {
            err(n, what + " must be an object { ... }");
            return null;
        }
        Json.Obj o = (Json.Obj) n;
        if (allowed.length > 0) {
            Set<String> ok = new HashSet<String>(Arrays.asList(allowed));
            for (String k : o.members().keySet()) {
                if (!ok.contains(k)) {
                    err(o.get(k), "unknown name \"" + k + "\" in " + what + " (allowed: " + Arrays.toString(allowed) + ")");
                }
            }
        }
        return o;
    }

    private String text(Json.Obj o, String k, boolean required) {
        if (o == null) {
            return null;
        }
        Json.Node n = o.get(k);
        if (n == null) {
            if (required) {
                err(o, "\"" + k + "\" is required here");
            }
            return null;
        }
        if (!(n instanceof Json.Str)) {
            err(n, "\"" + k + "\" must be text in double quotes, found " + n.typeName());
            return null;
        }
        String s = ((Json.Str) n).value;
        if (s.length() > 4000) {
            err(n, "\"" + k + "\" is too long (limit 4000 characters)");
            return null;
        }
        return s;
    }

    private String choice(Json.Obj o, String k, boolean required, String... options) {
        String s = text(o, k, required);
        if (s == null) {
            return null;
        }
        for (String opt : options) {
            if (opt.equals(s)) {
                return s;
            }
        }
        err(o.get(k), "\"" + k + "\" must be one of " + Arrays.toString(options));
        return null;
    }

    private Long integer(Json.Obj o, String k, boolean required, long min, long max) {
        if (o == null) {
            return null;
        }
        Json.Node n = o.get(k);
        if (n == null) {
            if (required) {
                err(o, "\"" + k + "\" is required here");
            }
            return null;
        }
        if (!(n instanceof Json.Num) || ((Json.Num) n).value.stripTrailingZeros().scale() > 0) {
            err(n, "\"" + k + "\" must be a whole number");
            return null;
        }
        long v = ((Json.Num) n).value.longValue();
        if (v < min || v > max) {
            err(n, "\"" + k + "\" must be between " + min + " and " + max);
            return null;
        }
        return v;
    }

    private Double number(Json.Obj o, String k, double min, double max) {
        if (o == null || o.get(k) == null) {
            return null;
        }
        Json.Node n = o.get(k);
        if (!(n instanceof Json.Num)) {
            err(n, "\"" + k + "\" must be a number");
            return null;
        }
        double v = ((Json.Num) n).value.doubleValue();
        if (v < min || v > max) {
            err(n, "\"" + k + "\" must be between " + min + " and " + max);
            return null;
        }
        return v;
    }

    private Boolean bool(Json.Obj o, String k) {
        if (o == null || o.get(k) == null) {
            return null;
        }
        Json.Node n = o.get(k);
        if (!(n instanceof Json.Bool)) {
            err(n, "\"" + k + "\" must be true or false");
            return null;
        }
        return ((Json.Bool) n).value;
    }

    private void err(Json.Node at, String m) {
        r.problems.add(new Problem(Problem.Level.ERROR, at == null ? 0 : at.line, at == null ? 0 : at.col, m));
    }
}
