/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * A signature line that Protocol Lab writes at the top of every definition it saves:
 * <pre>// Protocol Lab signature: 3f2a...</pre>
 * It is a hash of the rest of the file mixed with a key inside the app. When the file is
 * opened again and the hash does not match, the file was changed outside Protocol Lab (in a
 * text editor, by another program, or damaged), and the app says so.
 *
 * This is tamper evidence, not security: the key ships inside the app, so someone determined
 * can sign a file themselves. It is meant to catch accidental and casual edits.
 */
public final class Signature {

    public enum State {
        /** Signed by Protocol Lab and unchanged since. */
        OK,
        /** Signed, but changed since it was signed. */
        MODIFIED,
        /** No signature line: written by hand or by another program. */
        UNSIGNED
    }

    public static final String PREFIX = "// Protocol Lab signature: ";
    private static final String KEY = "digimetz-protocol-lab/definition-signature/v1";

    private Signature() {
    }

    /** The text with a fresh signature line at the top (an old one is replaced). */
    public static String sign(String text) {
        String body = body(text);
        return PREFIX + hash(body) + "\n" + body;
    }

    public static State check(String text) {
        if (text == null) {
            return State.UNSIGNED;
        }
        String sig = null;
        for (String line : normalize(text).split("\n", -1)) {
            if (line.startsWith(PREFIX)) {
                sig = line.substring(PREFIX.length()).trim();
                break;
            }
        }
        if (sig == null) {
            return State.UNSIGNED;
        }
        return sig.equalsIgnoreCase(hash(body(text))) ? State.OK : State.MODIFIED;
    }

    /** What the user should be told, or null when the file is fine. */
    public static String message(State s) {
        switch (s) {
            case MODIFIED:
                return "This file was changed outside Protocol Lab after it was saved (its signature does not match). "
                        + "It is still checked like any other file; save it again from the designer to sign it.";
            case UNSIGNED:
                return "This file was not saved by Protocol Lab (it has no signature): written by hand or by another program. "
                        + "That is fine; save it from the designer to sign it.";
            default:
                return null;
        }
    }

    /** The file without its signature line, with \n line ends. */
    static String body(String text) {
        String t = normalize(text);
        if (t.startsWith("﻿")) {
            t = t.substring(1);
        }
        StringBuilder sb = new StringBuilder();
        String[] lines = t.split("\n", -1);
        boolean first = true;
        for (String line : lines) {
            if (line.startsWith(PREFIX)) {
                continue;
            }
            if (!first) {
                sb.append('\n');
            }
            sb.append(line);
            first = false;
        }
        return sb.toString();
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    static String hash(String body) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(KEY.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            byte[] h = md.digest(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", h[i] & 0xFF));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
