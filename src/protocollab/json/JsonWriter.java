/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.json;

import java.util.Map;

/**
 * Deterministic JSON writer: same tree in, byte-identical text out.
 * Keys keep their order, indentation is fixed, numbers keep their original text.
 * This makes files diff cleanly and makes a canonical form possible for signing.
 */
public final class JsonWriter {

    private JsonWriter() {
    }

    public static String write(Json.Node n) {
        StringBuilder sb = new StringBuilder();
        write(n, sb, 0);
        sb.append('\n');
        return sb.toString();
    }

    private static void write(Json.Node n, StringBuilder sb, int indent) {
        if (n instanceof Json.Obj) {
            Map<String, Json.Node> m = ((Json.Obj) n).members();
            if (m.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append("{\n");
            int i = 0;
            for (Map.Entry<String, Json.Node> e : m.entrySet()) {
                pad(sb, indent + 1);
                quote(e.getKey(), sb);
                sb.append(": ");
                write(e.getValue(), sb, indent + 1);
                if (++i < m.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            pad(sb, indent);
            sb.append('}');
        } else if (n instanceof Json.Arr) {
            Json.Arr a = (Json.Arr) n;
            if (a.size() == 0) {
                sb.append("[]");
                return;
            }
            boolean simple = true;
            for (Json.Node c : a.items()) {
                if (c instanceof Json.Obj || c instanceof Json.Arr) {
                    simple = false;
                    break;
                }
            }
            if (simple) {
                sb.append('[');
                for (int i = 0; i < a.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    write(a.items().get(i), sb, indent);
                }
                sb.append(']');
                return;
            }
            sb.append("[\n");
            for (int i = 0; i < a.size(); i++) {
                pad(sb, indent + 1);
                write(a.items().get(i), sb, indent + 1);
                if (i + 1 < a.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            pad(sb, indent);
            sb.append(']');
        } else if (n instanceof Json.Str) {
            quote(((Json.Str) n).value, sb);
        } else if (n instanceof Json.Num) {
            sb.append(((Json.Num) n).raw);
        } else if (n instanceof Json.Bool) {
            sb.append(((Json.Bool) n).value ? "true" : "false");
        } else {
            sb.append("null");
        }
    }

    private static void pad(StringBuilder sb, int indent) {
        for (int i = 0; i < indent; i++) {
            sb.append("  ");
        }
    }

    public static void quote(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}
