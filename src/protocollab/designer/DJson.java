/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.designer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import protocollab.json.Json;
import protocollab.json.JsonWriter;

/**
 * A mutable JSON tree for the designer: objects are {@link Obj} (ordered keys), arrays are
 * {@code List<Object>}, strings are String, numbers are {@link Num} (keeping their text),
 * true/false are Boolean. The strict parser's tree is read-only, so the designer edits this one
 * and writes it back to text, which the normal loader then checks.
 */
public final class DJson {

    private DJson() {
    }

    /** An object with keys in order. */
    public static final class Obj {
        public final LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();

        public Object get(String k) {
            return m.get(k);
        }

        public String str(String k) {
            Object v = m.get(k);
            return v == null ? null : v instanceof Num ? ((Num) v).raw : String.valueOf(v);
        }

        /** Sets a value; null or "" removes the key. Keeps the key's place if it already exists. */
        public void set(String k, Object v) {
            if (v == null || (v instanceof String && ((String) v).isEmpty())) {
                m.remove(k);
            } else {
                m.put(k, v);
            }
        }

        @SuppressWarnings("unchecked")
        public List<Object> list(String k, boolean create) {
            Object v = m.get(k);
            if (v instanceof List) {
                return (List<Object>) v;
            }
            if (!create) {
                return null;
            }
            List<Object> l = new ArrayList<Object>();
            m.put(k, l);
            return l;
        }

        public Obj obj(String k, boolean create) {
            Object v = m.get(k);
            if (v instanceof Obj) {
                return (Obj) v;
            }
            if (!create) {
                return null;
            }
            Obj o = new Obj();
            m.put(k, o);
            return o;
        }
    }

    /** A number, kept exactly as written. */
    public static final class Num {
        public final String raw;

        public Num(String raw) {
            this.raw = raw;
        }

        @Override
        public String toString() {
            return raw;
        }
    }

    /** "12" or "0.5" as a number; anything else stays text (the loader reads "0x2A" and 'A' from text). */
    public static Object value(String text) {
        String t = text.trim();
        if (t.isEmpty()) {
            return null;
        }
        if (t.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")) {
            return new Num(t);
        }
        return t;
    }

    // ------------------------------------------------------------ from the strict parser's tree

    public static Object from(Json.Node n) {
        if (n instanceof Json.Obj) {
            Obj o = new Obj();
            for (Map.Entry<String, Json.Node> e : ((Json.Obj) n).members().entrySet()) {
                o.m.put(e.getKey(), from(e.getValue()));
            }
            return o;
        }
        if (n instanceof Json.Arr) {
            List<Object> l = new ArrayList<Object>();
            for (Json.Node c : ((Json.Arr) n).items()) {
                l.add(from(c));
            }
            return l;
        }
        if (n instanceof Json.Str) {
            return ((Json.Str) n).value;
        }
        if (n instanceof Json.Num) {
            return new Num(((Json.Num) n).raw);
        }
        if (n instanceof Json.Bool) {
            return ((Json.Bool) n).value;
        }
        return null;
    }

    public static Object copy(Object v) {
        if (v instanceof Obj) {
            Obj o = new Obj();
            for (Map.Entry<String, Object> e : ((Obj) v).m.entrySet()) {
                o.m.put(e.getKey(), copy(e.getValue()));
            }
            return o;
        }
        if (v instanceof List) {
            List<Object> l = new ArrayList<Object>();
            for (Object c : (List<?>) v) {
                l.add(copy(c));
            }
            return l;
        }
        return v;
    }

    // ------------------------------------------------------------ writing, with line numbers per object

    /** Text plus, for every object and list, the lines it covers (1-based, inclusive). */
    public static final class Written {
        public final String text;
        public final IdentityHashMap<Object, int[]> spans;

        Written(String text, IdentityHashMap<Object, int[]> spans) {
            this.text = text;
            this.spans = spans;
        }

        /** The smallest object or list that covers this line, or null. */
        public Object at(int line) {
            Object best = null;
            int bestLen = Integer.MAX_VALUE;
            for (Map.Entry<Object, int[]> e : spans.entrySet()) {
                int[] s = e.getValue();
                if (line >= s[0] && line <= s[1] && s[1] - s[0] < bestLen) {
                    best = e.getKey();
                    bestLen = s[1] - s[0];
                }
            }
            return best;
        }
    }

    public static Written write(Object root, String header) {
        StringBuilder sb = new StringBuilder();
        if (header != null) {
            sb.append(header).append('\n');
        }
        IdentityHashMap<Object, int[]> spans = new IdentityHashMap<Object, int[]>();
        int[] line = {1 + (header == null ? 0 : count(header) + 1)};
        write(root, sb, 0, spans, line);
        sb.append('\n');
        return new Written(sb.toString(), spans);
    }

    private static int count(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    private static void nl(StringBuilder sb, int[] line, int indent) {
        sb.append('\n');
        line[0]++;
        for (int i = 0; i < indent; i++) {
            sb.append("  ");
        }
    }

    private static void write(Object v, StringBuilder sb, int indent, IdentityHashMap<Object, int[]> spans, int[] line) {
        if (v instanceof Obj) {
            Obj o = (Obj) v;
            int start = line[0];
            if (o.m.isEmpty()) {
                sb.append("{}");
            } else if (simple(o)) {
                // small objects of plain values stay on one line, like hand-written definitions
                sb.append("{ ");
                int i = 0;
                for (Map.Entry<String, Object> e : o.m.entrySet()) {
                    JsonWriter.quote(e.getKey(), sb);
                    sb.append(": ");
                    write(e.getValue(), sb, indent + 1, spans, line);
                    if (++i < o.m.size()) {
                        sb.append(", ");
                    }
                }
                sb.append(" }");
            } else {
                sb.append('{');
                int i = 0;
                for (Map.Entry<String, Object> e : o.m.entrySet()) {
                    nl(sb, line, indent + 1);
                    JsonWriter.quote(e.getKey(), sb);
                    sb.append(": ");
                    write(e.getValue(), sb, indent + 1, spans, line);
                    if (++i < o.m.size()) {
                        sb.append(',');
                    }
                }
                nl(sb, line, indent);
                sb.append('}');
            }
            spans.put(o, new int[]{start, line[0]});
        } else if (v instanceof List) {
            List<?> l = (List<?>) v;
            int start = line[0];
            boolean flat = true;
            for (Object c : l) {
                flat &= !(c instanceof Obj) && !(c instanceof List);
            }
            if (l.isEmpty()) {
                sb.append("[]");
            } else if (flat) {
                sb.append('[');
                for (int i = 0; i < l.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    write(l.get(i), sb, indent + 1, spans, line);
                }
                sb.append(']');
            } else {
                sb.append('[');
                for (int i = 0; i < l.size(); i++) {
                    nl(sb, line, indent + 1);
                    write(l.get(i), sb, indent + 1, spans, line);
                    if (i + 1 < l.size()) {
                        sb.append(',');
                    }
                }
                nl(sb, line, indent);
                sb.append(']');
            }
            spans.put(l, new int[]{start, line[0]});
        } else if (v instanceof String) {
            JsonWriter.quote((String) v, sb);
        } else if (v instanceof Num) {
            sb.append(((Num) v).raw);
        } else if (v instanceof Boolean) {
            sb.append(v.toString());
        } else {
            sb.append("null");
        }
    }

    /** Few plain values and short: written on one line. */
    private static boolean simple(Obj o) {
        if (o.m.size() > 6) {
            return false;
        }
        int len = 0;
        for (Map.Entry<String, Object> e : o.m.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Obj || (v instanceof List && !((List<?>) v).isEmpty())) {
                return false;
            }
            len += e.getKey().length() + String.valueOf(v).length() + 6;
            if (v instanceof String && ((String) v).length() > 40) {
                return false;
            }
        }
        return len < 110;
    }

    /** Is this number text a valid decimal? */
    public static boolean isNumber(String s) {
        try {
            new BigDecimal(s.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
