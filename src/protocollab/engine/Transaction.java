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
import protocollab.model.DefLoader;
import protocollab.model.ProtocolDef;
import protocollab.model.ProtocolDef.*;

/**
 * Parses the "what to send" text into frames of values.
 *
 * One line = one frame:      ADDR=0x20 DATA=0x55,0xAA
 * Text for each byte:        DATA="Hi"   (one value per character)
 * One frame per character:   text: Hello
 * Comments start with #.
 */
public final class Transaction {

    public final List<Map<String, List<Long>>> frames = new ArrayList<Map<String, List<Long>>>();
    public final List<String> errors = new ArrayList<String>();

    private Transaction() {
    }

    public static Transaction parse(ProtocolDef def, String text) {
        Transaction tr = new Transaction();
        Map<String, Integer> widths = new LinkedHashMap<String, Integer>();
        collectWidths(def.frame, widths);
        String firstName = widths.isEmpty() ? null : widths.keySet().iterator().next();
        String[] rows = text.split("\r?\n", -1);
        if (rows.length > 10000) {
            tr.errors.add("too many lines (limit 10000)");
            return tr;
        }
        for (int r = 0; r < rows.length; r++) {
            String row = stripComment(rows[r]).trim();
            int ln = r + 1;
            if (row.isEmpty()) {
                continue;
            }
            if (row.toLowerCase().startsWith("text:")) {
                String s = row.substring(5);
                if (s.startsWith(" ")) {
                    s = s.substring(1);
                }
                if (firstName == null) {
                    tr.errors.add("line " + ln + ": this protocol has no data field for text");
                    continue;
                }
                for (char c : s.toCharArray()) {
                    if (!fits(c, widths.get(firstName))) {
                        tr.errors.add("line " + ln + ": character '" + c + "' does not fit in "
                                + widths.get(firstName) + " bits");
                        break;
                    }
                    Map<String, List<Long>> f = new LinkedHashMap<String, List<Long>>();
                    List<Long> v = new ArrayList<Long>();
                    v.add((long) c);
                    f.put(firstName, v);
                    tr.frames.add(f);
                }
                continue;
            }
            int eqm = row.indexOf('=');
            if (eqm > 0 && def.macros.containsKey(row.substring(0, eqm).trim().toUpperCase())) {
                // a shorthand: expand it into ordinary Send-box lines and parse those
                String name = row.substring(0, eqm).trim().toUpperCase();
                List<String> lines = new ArrayList<String>();
                String err = Macros.expand(def.macros.get(name), row.substring(eqm + 1).trim(), lines);
                if (err != null) {
                    tr.errors.add("line " + ln + ": " + name + ": " + err);
                    continue;
                }
                StringBuilder sb = new StringBuilder();
                for (String l : lines) {
                    sb.append(l).append('\n');
                }
                Transaction sub = parse(def, sb.toString());
                for (String e : sub.errors) {
                    tr.errors.add("line " + ln + " (" + name + "): " + e);
                }
                tr.frames.addAll(sub.frames);
                continue;
            }
            Map<String, List<Long>> f = new LinkedHashMap<String, List<Long>>();
            for (String tok : tokens(row)) {
                int eq = tok.indexOf('=');
                if (eq <= 0) {
                    tr.errors.add("line " + ln + ": \"" + tok + "\" should look like NAME=value");
                    continue;
                }
                String name = tok.substring(0, eq).trim();
                String rhs = tok.substring(eq + 1).trim();
                Integer w = widths.get(name);
                if (w == null && !isChoice(def, name) && !def.params.containsKey(name) && !reserved(def, name)) {
                    tr.errors.add("line " + ln + ": unknown name \"" + name + "\"; this protocol uses "
                            + names(def));
                    continue;
                }
                List<Long> vals = f.get(name);
                if (vals == null) {
                    vals = new ArrayList<Long>();
                    f.put(name, vals);
                }
                if (w != null && rhs.length() >= 2 && rhs.startsWith("\"") && rhs.endsWith("\"")) {
                    for (char c : rhs.substring(1, rhs.length() - 1).toCharArray()) {
                        vals.add((long) c);
                    }
                    continue;
                }
                for (String part : rhs.split(",")) {
                    String err = value(def, name, part.trim(), vals);
                    if (err != null) {
                        tr.errors.add("line " + ln + ": " + err);
                    }
                }
                if (vals.size() > 4096) {
                    tr.errors.add("line " + ln + ": too many values for " + name + " (limit 4096)");
                }
            }
            tr.frames.add(f);
        }
        if (tr.frames.size() > 2000) {
            tr.errors.add("too many frames (limit 2000)");
        }
        return tr;
    }

    /** A field value given by its meaning: the meaning text, or its first word (SETUP for "SETUP token"). */
    static Long byMeaning(List<Step> steps, String name, String part) {
        for (Step s : steps) {
            if (s instanceof FieldStep) {
                FieldStep f = (FieldStep) s;
                for (Lane l : f.lanes) {
                    if (name.equals(l.name)) {
                        for (Map.Entry<Long, String> e : f.meaning.entrySet()) {
                            String m = e.getValue().trim();
                            String w = m.split("[\\s(:,]+")[0];
                            if (m.equalsIgnoreCase(part) || w.equalsIgnoreCase(part)) {
                                return e.getKey();
                            }
                        }
                    }
                }
            } else if (s instanceof RepeatStep) {
                Long v = byMeaning(((RepeatStep) s).steps, name, part);
                if (v != null) {
                    return v;
                }
            } else if (s instanceof ProtocolDef.SwitchStep) {
                for (List<Step> c : ((ProtocolDef.SwitchStep) s).cases.values()) {
                    Long v = byMeaning(c, name, part);
                    if (v != null) {
                        return v;
                    }
                }
                Long v = byMeaning(((ProtocolDef.SwitchStep) s).otherwise, name, part);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    private static void collectWidths(List<Step> steps, Map<String, Integer> out) {
        for (Step s : steps) {
            if (s instanceof FieldStep) {
                for (Lane l : ((FieldStep) s).lanes) {
                    if (l.name != null && !out.containsKey(l.name)) {
                        out.put(l.name, ((FieldStep) s).width);
                    }
                }
            } else if (s instanceof RepeatStep) {
                collectWidths(((RepeatStep) s).steps, out);
            } else if (s instanceof ProtocolDef.SwitchStep) {
                for (List<Step> c : ((ProtocolDef.SwitchStep) s).cases.values()) {
                    collectWidths(c, out);
                }
                collectWidths(((ProtocolDef.SwitchStep) s).otherwise, out);
            }
        }
    }

    /** Condition choices that the Send box can pick, e.g. END -> [STOP, RESTART]. */
    public static Map<String, List<String>> choices(ProtocolDef def) {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        collectChoices(def.frame, out);
        return out;
    }

    private static void collectChoices(List<Step> steps, Map<String, List<String>> out) {
        for (Step s : steps) {
            if (s instanceof ProtocolDef.CondStep && ((ProtocolDef.CondStep) s).valueName != null) {
                out.put(((ProtocolDef.CondStep) s).valueName, ((ProtocolDef.CondStep) s).choices);
            } else if (s instanceof RepeatStep) {
                collectChoices(((RepeatStep) s).steps, out);
            } else if (s instanceof ProtocolDef.SwitchStep) {
                for (List<Step> c : ((ProtocolDef.SwitchStep) s).cases.values()) {
                    collectChoices(c, out);
                }
                collectChoices(((ProtocolDef.SwitchStep) s).otherwise, out);
            }
        }
    }

    private static boolean isChoice(ProtocolDef def, String name) {
        return choices(def).containsKey(name);
    }

    /**
     * Checks one value for a name and adds it to out. Handles field values (with their bit
     * width), condition choices (END=RESTART) and params (READ=4). Returns an error or null.
     */
    /** FROM and WITH exist on buses with more than one transmitter. */
    static boolean reserved(ProtocolDef def, String name) {
        return def.transmitters.size() > 1 && (Encoder.FROM.equals(name) || Encoder.WITH.equals(name));
    }

    static String value(ProtocolDef def, String name, String part, List<Long> out) {
        if (reserved(def, name)) {
            if (Encoder.FROM.equals(name)) {
                for (int i = 0; i < def.transmitters.size(); i++) {
                    if (def.transmitters.get(i).equalsIgnoreCase(part)) {
                        out.add((long) i);
                        return null;
                    }
                }
                return "FROM=" + part + ": choose one of " + def.transmitters;
            }
            if ("PREV".equalsIgnoreCase(part)) {
                out.add(1L);
                return null;
            }
            return "WITH=" + part + ": the only choice is WITH=PREV (start together with the frame before)";
        }
        List<String> ch = choices(def).get(name);
        if (ch != null) {
            for (int i = 0; i < ch.size(); i++) {
                if (ch.get(i).equalsIgnoreCase(part)) {
                    out.add((long) i);
                    return null;
                }
            }
            if (part.matches("[0-9]+") && Integer.parseInt(part) < ch.size()) {
                out.add(Long.parseLong(part)); // the number of the choice also works
                return null;
            }
            return name + "=" + part + ": choose one of " + ch;
        }
        Long v = DefLoader.parseValue(part);
        if (v == null) {
            v = byMeaning(def.frame, name, part); // PID=SETUP: a value by the name it has in "meaning"
        }
        if (v == null) {
            return "\"" + part + "\" is not a value (use 65, 0x41, 0b01000001 or 'A')";
        }
        ProtocolDef.Param p = def.params.get(name);
        if (p != null) {
            if (v > p.max) {
                return name + "=" + part + " is too big (at most " + p.max + ")";
            }
            out.add(v);
            return null;
        }
        Map<String, Integer> widths = new LinkedHashMap<String, Integer>();
        collectWidths(def.frame, widths);
        Integer w = widths.get(name);
        if (w == null) {
            return "unknown name \"" + name + "\"";
        }
        if (!fits(v, w)) {
            return name + "=" + part + " does not fit in " + w + " bit" + (w == 1 ? "" : "s");
        }
        out.add(v);
        return null;
    }

    /**
     * Splits the Send text into frames of raw value text (NAME -> "0x55,0xAA"), for the
     * frame table. "text:" lines become one frame per character; comments are dropped.
     */
    public static List<Map<String, String>> rawFrames(ProtocolDef def, String text) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        List<String> names = names(def);
        String first = names.isEmpty() ? null : names.get(0);
        for (String row : text.split("\r?\n", -1)) {
            row = stripComment(row).trim();
            if (row.isEmpty()) {
                continue;
            }
            if (row.toLowerCase().startsWith("text:")) {
                String s = row.substring(5);
                if (s.startsWith(" ")) {
                    s = s.substring(1);
                }
                for (char c : s.toCharArray()) {
                    Map<String, String> f = new LinkedHashMap<String, String>();
                    if (first != null) {
                        f.put(first, c == '\'' ? "39" : "'" + c + "'");
                    }
                    out.add(f);
                }
                continue;
            }
            Map<String, String> f = new LinkedHashMap<String, String>();
            for (String tok : tokens(row)) {
                int eq = tok.indexOf('=');
                if (eq > 0) {
                    String n = tok.substring(0, eq).trim();
                    String v = tok.substring(eq + 1).trim();
                    String old = f.get(n);
                    f.put(n, old == null || old.isEmpty() ? v : old + "," + v);
                }
            }
            out.add(f);
        }
        return out;
    }

    /** Writes frames of raw value text back as Send text, one line per frame. */
    public static String toText(List<Map<String, String>> frames, List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, String> f : frames) {
            StringBuilder line = new StringBuilder();
            for (String n : names) {
                String v = f.get(n);
                if (v != null && !v.trim().isEmpty()) {
                    line.append(line.length() > 0 ? " " : "").append(n).append('=').append(v.trim());
                }
            }
            for (Map.Entry<String, String> e : f.entrySet()) {
                if (!names.contains(e.getKey()) && e.getValue() != null && !e.getValue().trim().isEmpty()) {
                    line.append(line.length() > 0 ? " " : "").append(e.getKey()).append('=').append(e.getValue().trim());
                }
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** Checks one table cell; returns an error message or null. */
    public static String checkCell(ProtocolDef def, String name, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        raw = raw.trim();
        if (width(def, name) > 0 && raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return null;
        }
        List<Long> sink = new ArrayList<Long>();
        for (String part : raw.split(",")) {
            String err = value(def, name, part.trim(), sink);
            if (err != null) {
                return err;
            }
        }
        return null;
    }

    public static int width(ProtocolDef def, String name) {
        Map<String, Integer> widths = new LinkedHashMap<String, Integer>();
        collectWidths(def.frame, widths);
        Integer w = widths.get(name);
        return w == null ? 0 : w;
    }

    /** Value names a user can set: fields, condition choices and params. */
    public static List<String> names(ProtocolDef def) {
        Map<String, Integer> w = new LinkedHashMap<String, Integer>();
        collectWidths(def.frame, w);
        List<String> out = new ArrayList<String>(w.keySet());
        out.addAll(choices(def).keySet());
        out.addAll(def.params.keySet());
        if (def.transmitters.size() > 1) {
            out.add(Encoder.FROM);
            out.add(Encoder.WITH);
        }
        return out;
    }

    /** One-line help per name, e.g. "END: STOP or RESTART". */
    public static String describe(ProtocolDef def, String name) {
        if (reserved(def, name)) {
            return Encoder.FROM.equals(name)
                    ? "FROM: who sends the frame: " + join(def.transmitters) + " (default " + def.transmitters.get(0) + ")"
                    : "WITH=PREV: start at the same moment as the frame before, so the two compete (arbitration)";
        }
        List<String> ch = choices(def).get(name);
        if (ch != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < ch.size(); i++) {
                sb.append(i == 0 ? "" : i == ch.size() - 1 ? " or " : ", ").append(ch.get(i));
            }
            return name + ": " + sb + " (default " + ch.get(0) + ")";
        }
        ProtocolDef.Param p = def.params.get(name);
        if (p != null) {
            return name + ": " + (p.caption.isEmpty() ? "a count" : p.caption) + " (default " + p.defaultValue + ")";
        }
        int w = width(def, name);
        return name + ": " + w + " bit" + (w == 1 ? "" : "s");
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            sb.append(i == 0 ? "" : i == l.size() - 1 ? " or " : ", ").append(l.get(i));
        }
        return sb.toString();
    }

    private static boolean fits(long v, int w) {
        return w >= 64 || (v >= 0 && v < (1L << w));
    }

    private static String stripComment(String s) {
        boolean inQ = false;
        boolean inC = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && !inC) {
                inQ = !inQ;
            } else if (c == '\'' && !inQ) {
                inC = !inC;
            } else if (c == '#' && !inQ && !inC) {
                return s.substring(0, i);
            }
        }
        return s;
    }

    /** Splits on spaces, keeping "quoted text" and 'c' together. */
    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        boolean inQ = false;
        boolean inC = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && !inC) {
                inQ = !inQ;
            } else if (c == '\'' && !inQ) {
                inC = !inC;
            }
            if (Character.isWhitespace(c) && !inQ && !inC) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }
}
