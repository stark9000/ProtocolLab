/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.json;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;

/**
 * Strict, hand-rolled JSON parser.
 *
 * - Strict UTF-8: bad bytes are reported with their position, never replaced.
 * - Standard JSON syntax only, plus // line comments and block comments.
 * - No leniency: no single quotes, no unquoted keys, no trailing commas.
 * - Duplicate keys are errors.
 * - Limits on file size and nesting depth, so hostile files cannot hang or crash the app.
 */
public final class JsonParser {

    public static final int DEFAULT_MAX_BYTES = 2 * 1024 * 1024;
    public static final int DEFAULT_MAX_DEPTH = 64;

    private final String src;
    private final int maxDepth;
    private int pos;
    private int line = 1;
    private int col = 1;

    private JsonParser(String src, int maxDepth) {
        this.src = src;
        this.maxDepth = maxDepth;
    }

    // ------------------------------------------------------------ entry points

    public static Json.Node parse(String text) throws JsonException {
        return parse(text, DEFAULT_MAX_DEPTH);
    }

    public static Json.Node parse(String text, int maxDepth) throws JsonException {
        JsonParser p = new JsonParser(text, maxDepth);
        p.skipBom();
        p.skipSpace();
        if (p.atEnd()) {
            throw p.error("the file is empty");
        }
        Json.Node root = p.value(0);
        p.skipSpace();
        if (!p.atEnd()) {
            throw p.error("unexpected text after the end of the document");
        }
        return root;
    }

    public static Json.Node parseFile(File f) throws JsonException, IOException {
        if (f.length() > DEFAULT_MAX_BYTES) {
            throw new JsonException(0, 0, "file is too large (" + f.length()
                    + " bytes, limit " + DEFAULT_MAX_BYTES + ")");
        }
        InputStream in = new FileInputStream(f);
        try {
            return parse(decodeUtf8(readAll(in, DEFAULT_MAX_BYTES)));
        } finally {
            in.close();
        }
    }

    public static Json.Node parseStream(InputStream in) throws JsonException, IOException {
        return parse(decodeUtf8(readAll(in, DEFAULT_MAX_BYTES)));
    }

    static byte[] readAll(InputStream in, int limit) throws IOException, JsonException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > limit) {
                throw new JsonException(0, 0, "file is too large (limit " + limit + " bytes)");
            }
        }
        return out.toByteArray();
    }

    /** Decodes UTF-8 strictly, reporting the line/column of the first bad byte. */
    public static String decodeUtf8(byte[] bytes) throws JsonException {
        CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer bb = ByteBuffer.wrap(bytes);
        CharBuffer cb = CharBuffer.allocate(bytes.length + 1);
        try {
            java.nio.charset.CoderResult r = dec.decode(bb, cb, true);
            if (r.isError()) {
                r.throwException();
            }
            dec.flush(cb);
        } catch (MalformedInputException e) {
            throw badByte(bytes, bb.position());
        } catch (CharacterCodingException e) {
            throw badByte(bytes, bb.position());
        }
        cb.flip();
        return cb.toString();
    }

    private static JsonException badByte(byte[] bytes, int offset) {
        int ln = 1;
        int c = 1;
        for (int i = 0; i < offset && i < bytes.length; i++) {
            if (bytes[i] == '\n') {
                ln++;
                c = 1;
            } else if ((bytes[i] & 0xC0) != 0x80) {
                c++;
            }
        }
        int b = offset < bytes.length ? bytes[offset] & 0xFF : 0;
        return new JsonException(ln, c, String.format(
                "the file is not valid UTF-8 (bad byte 0x%02X)", b));
    }

    // ------------------------------------------------------------ grammar

    private Json.Node value(int depth) throws JsonException {
        if (depth > maxDepth) {
            throw error("nesting is too deep (limit " + maxDepth + " levels)");
        }
        skipSpace();
        if (atEnd()) {
            throw error("unexpected end of file, expected a value");
        }
        char c = peek();
        int l = line;
        int cl = col;
        switch (c) {
            case '{':
                return object(depth);
            case '[':
                return array(depth);
            case '"':
                return new Json.Str(l, cl, string());
            case 't':
                word("true");
                return new Json.Bool(l, cl, true);
            case 'f':
                word("false");
                return new Json.Bool(l, cl, false);
            case 'n':
                word("null");
                return new Json.Null(l, cl);
            default:
                if (c == '-' || (c >= '0' && c <= '9')) {
                    return number();
                }
                if (c == '\'') {
                    throw error("use double quotes \" for text, not single quotes");
                }
                throw error("unexpected character " + describe(c) + ", expected a value");
        }
    }

    private Json.Obj object(int depth) throws JsonException {
        Json.Obj obj = new Json.Obj(line, col);
        next(); // {
        skipSpace();
        if (peekIs('}')) {
            next();
            return obj;
        }
        while (true) {
            skipSpace();
            if (atEnd()) {
                throw error("unexpected end of file inside an object, expected \"name\"");
            }
            if (peek() != '"') {
                if (peek() == '}') {
                    throw error("trailing comma before } is not allowed");
                }
                throw error("expected a quoted \"name\", found " + describe(peek()));
            }
            int kl = line;
            int kc = col;
            String key = string();
            skipSpace();
            expect(':', "expected : after the name \"" + key + "\"");
            Json.Node v = value(depth + 1);
            if (!obj.put(key, v)) {
                throw new JsonException(kl, kc, "the name \"" + key + "\" appears twice in the same object");
            }
            skipSpace();
            if (atEnd()) {
                throw error("unexpected end of file, expected , or }");
            }
            char c = next();
            if (c == '}') {
                return obj;
            }
            if (c != ',') {
                throw errorPrev("expected , or } but found " + describe(c));
            }
        }
    }

    private Json.Arr array(int depth) throws JsonException {
        Json.Arr arr = new Json.Arr(line, col);
        next(); // [
        skipSpace();
        if (peekIs(']')) {
            next();
            return arr;
        }
        while (true) {
            skipSpace();
            if (peekIs(']')) {
                throw error("trailing comma before ] is not allowed");
            }
            arr.add(value(depth + 1));
            skipSpace();
            if (atEnd()) {
                throw error("unexpected end of file, expected , or ]");
            }
            char c = next();
            if (c == ']') {
                return arr;
            }
            if (c != ',') {
                throw errorPrev("expected , or ] but found " + describe(c));
            }
        }
    }

    private String string() throws JsonException {
        next(); // opening quote
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (atEnd()) {
                throw error("text is not closed, missing \"");
            }
            char c = next();
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\n' || c == '\r') {
                throw errorPrev("text is not closed before the end of the line");
            }
            if (c < 0x20) {
                throw errorPrev("control character " + describe(c) + " is not allowed inside text (use an escape like \\t)");
            }
            if (c == '\\') {
                if (atEnd()) {
                    throw error("unfinished escape sequence");
                }
                char e = next();
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u': sb.append(unicodeEscape()); break;
                    default:
                        throw errorPrev("unknown escape \\" + e);
                }
            } else {
                sb.append(c);
            }
        }
    }

    private char unicodeEscape() throws JsonException {
        int v = 0;
        for (int i = 0; i < 4; i++) {
            if (atEnd()) {
                throw error("unfinished \\u escape, expected 4 hex digits");
            }
            char h = next();
            int d = Character.digit(h, 16);
            if (d < 0) {
                throw errorPrev("bad hex digit " + describe(h) + " in \\u escape");
            }
            v = v * 16 + d;
        }
        return (char) v;
    }

    private Json.Num number() throws JsonException {
        int l = line;
        int cl = col;
        int start = pos;
        if (peekIs('-')) {
            next();
        }
        if (atEnd() || !isDigit(peek())) {
            throw error("expected a digit");
        }
        if (peek() == '0') {
            next();
            if (!atEnd() && isDigit(peek())) {
                throw error("numbers must not start with 0 (write hex values as text, e.g. \"0x41\")");
            }
            if (!atEnd() && (peek() == 'x' || peek() == 'X')) {
                throw error("hex numbers must be written as text, e.g. \"0x41\"");
            }
        } else {
            while (!atEnd() && isDigit(peek())) {
                next();
            }
        }
        if (peekIs('.')) {
            next();
            if (atEnd() || !isDigit(peek())) {
                throw error("expected a digit after the decimal point");
            }
            while (!atEnd() && isDigit(peek())) {
                next();
            }
        }
        if (peekIs('e') || peekIs('E')) {
            next();
            if (peekIs('+') || peekIs('-')) {
                next();
            }
            if (atEnd() || !isDigit(peek())) {
                throw error("expected a digit in the exponent");
            }
            while (!atEnd() && isDigit(peek())) {
                next();
            }
        }
        String raw = src.substring(start, pos);
        if (raw.length() > 40) {
            throw new JsonException(l, cl, "number is too long");
        }
        return new Json.Num(l, cl, raw, new BigDecimal(raw));
    }

    private void word(String w) throws JsonException {
        for (int i = 0; i < w.length(); i++) {
            if (atEnd() || peek() != w.charAt(i)) {
                throw error("unknown word, expected " + w + " (text values need double quotes)");
            }
            next();
        }
        if (!atEnd() && Character.isLetterOrDigit(peek())) {
            throw error("unknown word, expected " + w);
        }
    }

    // ------------------------------------------------------------ whitespace & comments

    private void skipBom() {
        if (!atEnd() && peek() == '﻿') {
            pos++;
        }
    }

    private void skipSpace() throws JsonException {
        while (!atEnd()) {
            char c = peek();
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                next();
            } else if (c == '/' && pos + 1 < src.length() && src.charAt(pos + 1) == '/') {
                while (!atEnd() && peek() != '\n') {
                    next();
                }
            } else if (c == '/' && pos + 1 < src.length() && src.charAt(pos + 1) == '*') {
                int l = line;
                int cl = col;
                next();
                next();
                boolean closed = false;
                while (!atEnd()) {
                    if (peek() == '*' && pos + 1 < src.length() && src.charAt(pos + 1) == '/') {
                        next();
                        next();
                        closed = true;
                        break;
                    }
                    next();
                }
                if (!closed) {
                    throw new JsonException(l, cl, "comment is not closed, missing */");
                }
            } else {
                return;
            }
        }
    }

    // ------------------------------------------------------------ low level

    private boolean atEnd() {
        return pos >= src.length();
    }

    private char peek() {
        return src.charAt(pos);
    }

    private boolean peekIs(char c) {
        return !atEnd() && src.charAt(pos) == c;
    }

    private char next() {
        char c = src.charAt(pos++);
        if (c == '\n') {
            line++;
            col = 1;
        } else {
            col++;
        }
        return c;
    }

    private void expect(char c, String msg) throws JsonException {
        if (atEnd() || peek() != c) {
            throw error(msg);
        }
        next();
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private JsonException error(String msg) {
        return new JsonException(line, col, msg);
    }

    /** Error pointing at the character just consumed. */
    private JsonException errorPrev(String msg) {
        return new JsonException(line, Math.max(1, col - 1), msg);
    }

    private static String describe(char c) {
        if (c < 0x20 || c == 0x7F) {
            return String.format("U+%04X", (int) c);
        }
        return "'" + c + "'";
    }
}
