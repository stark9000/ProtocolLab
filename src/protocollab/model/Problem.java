/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.model;

/** One problem found while loading or validating a definition. */
public final class Problem {

    public enum Level {
        ERROR, WARNING
    }

    public final Level level;
    public final int line;
    public final int col;
    public final String message;

    public Problem(Level level, int line, int col, String message) {
        this.level = level;
        this.line = line;
        this.col = col;
        this.message = message;
    }

    @Override
    public String toString() {
        String where = line > 0 ? "line " + line + ", col " + col + ": " : "";
        return (level == Level.ERROR ? "Error: " : "Warning: ") + where + message;
    }
}
