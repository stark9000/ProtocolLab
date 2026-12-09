/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.json;

/** A syntax or decoding problem in a JSON file, with its location. */
public class JsonException extends Exception {

        private static final long serialVersionUID = 1L;

    public final int line;
    public final int col;
    public final String detail;

    public JsonException(int line, int col, String detail) {
        super((line > 0 ? "line " + line + ", column " + col + ": " : "") + detail);
        this.line = line;
        this.col = col;
        this.detail = detail;
    }
}
