/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.json;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON tree for Protocol Lab.
 * Every node remembers the line and column where it started, so the
 * loader and validator can point users at the exact spot of a problem.
 */
public final class Json {

    private Json() {
    }

    /** Base class of all JSON values. */
    public static abstract class Node {
        public final int line;
        public final int col;

        protected Node(int line, int col) {
            this.line = line;
            this.col = col;
        }

        public abstract String typeName();

        public String where() {
            return "line " + line + ", column " + col;
        }
    }

    public static final class Obj extends Node {
        private final Map<String, Node> members = new LinkedHashMap<String, Node>();

        public Obj(int line, int col) {
            super(line, col);
        }

        /** Returns false if the key already existed (duplicate key). */
        public boolean put(String key, Node value) {
            if (members.containsKey(key)) {
                return false;
            }
            members.put(key, value);
            return true;
        }

        public Node get(String key) {
            return members.get(key);
        }

        public boolean has(String key) {
            return members.containsKey(key);
        }

        public Map<String, Node> members() {
            return Collections.unmodifiableMap(members);
        }

        @Override
        public String typeName() {
            return "object";
        }
    }

    public static final class Arr extends Node {
        private final List<Node> items = new ArrayList<Node>();

        public Arr(int line, int col) {
            super(line, col);
        }

        public void add(Node n) {
            items.add(n);
        }

        public List<Node> items() {
            return Collections.unmodifiableList(items);
        }

        public int size() {
            return items.size();
        }

        @Override
        public String typeName() {
            return "array";
        }
    }

    public static final class Str extends Node {
        public final String value;

        public Str(int line, int col, String value) {
            super(line, col);
            this.value = value;
        }

        @Override
        public String typeName() {
            return "text";
        }
    }

    public static final class Num extends Node {
        /** Exact text as written in the file, e.g. "8" or "0.5". */
        public final String raw;
        public final BigDecimal value;

        public Num(int line, int col, String raw, BigDecimal value) {
            super(line, col);
            this.raw = raw;
            this.value = value;
        }

        @Override
        public String typeName() {
            return "number";
        }
    }

    public static final class Bool extends Node {
        public final boolean value;

        public Bool(int line, int col, boolean value) {
            super(line, col);
            this.value = value;
        }

        @Override
        public String typeName() {
            return "true/false";
        }
    }

    public static final class Null extends Node {
        public Null(int line, int col) {
            super(line, col);
        }

        @Override
        public String typeName() {
            return "null";
        }
    }
}
