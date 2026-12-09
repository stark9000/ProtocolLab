/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The rules between USB packets, checked like a protocol analyzer does after decoding:
 * <ul>
 * <li>SETUP: then DATA0 (8 bytes) from the host, then ACK from the device.</li>
 * <li>OUT: then DATA0/DATA1 from the host, then ACK, NAK, STALL or NYET from the device.</li>
 * <li>IN: then DATA0/DATA1 from the device and ACK from the host, or NAK / STALL from the device.</li>
 * <li>SOF stands alone. A handshake or data packet without its token is out of place.</li>
 * <li>Data toggle: each endpoint and direction alternates DATA0 / DATA1 after every ACKed packet;
 * SETUP always resets it (its data is DATA0, the next one DATA1). A packet with the wrong toggle
 * is a resend of one that was already received: it is ACKed but its data is thrown away.</li>
 * </ul>
 * Who sent a packet (host or device) is taken from which side drove the wires, as an analyzer
 * sitting between the two would know.
 */
public final class UsbRules {

    private UsbRules() {
    }

    static final int OUT = 0x1;
    static final int IN = 0x9;
    static final int SOF = 0x5;
    static final int SETUP = 0xD;
    static final int DATA0 = 0x3;
    static final int DATA1 = 0xB;
    static final int ACK = 0x2;
    static final int NAK = 0xA;
    static final int STALL = 0xE;
    static final int NYET = 0x6;

    static String name(int pid) {
        switch (pid) {
            case OUT: return "OUT";
            case IN: return "IN";
            case SOF: return "SOF";
            case SETUP: return "SETUP";
            case DATA0: return "DATA0";
            case DATA1: return "DATA1";
            case ACK: return "ACK";
            case NAK: return "NAK";
            case STALL: return "STALL";
            case NYET: return "NYET";
            default: return String.format("PID 0x%X", pid);
        }
    }

    public static void check(Simulation sim, List<Item> frames) {
        sim.ruleLog.clear();
        // transaction state
        int token = -1;        // the token of the transaction in progress
        String target = "";
        int stage = 0;         // 0 = waiting for a token, 1 = token seen, 2 = data seen
        int dataPid = -1;
        String key = "";
        Map<String, Integer> toggle = new HashMap<String, Integer>(); // next expected DATA PID per endpoint+direction
        StringBuilder story = new StringBuilder();
        int n = 0;
        for (Item f : frames) {
            Long pidL = value(f, "PID");
            if (pidL == null || f.error != null && pidL == null) {
                continue;
            }
            int pid = (int) (long) pidL;
            String who = sender(sim, f);
            String problem = null;
            String note;
            boolean isToken = pid == OUT || pid == IN || pid == SETUP;
            boolean isData = pid == DATA0 || pid == DATA1;
            boolean isHs = pid == ACK || pid == NAK || pid == STALL || pid == NYET;
            if (stage != 0 && (isToken || pid == SOF)) {
                close(sim, story, "unfinished: " + name(token) + " to " + target + " got no "
                        + (stage == 1 ? "data or handshake" : "handshake"));
                stage = 0;
            }
            if (isToken) {
                token = pid;
                Long a = value(f, "ADDR");
                Long e = value(f, "ENDP");
                target = (a == null ? "?" : a) + "/" + (e == null ? "?" : e);
                key = target + (pid == IN ? " in" : " out");
                if (pid == SETUP) {
                    toggle.put(target + " out", DATA0);
                    toggle.put(target + " in", DATA1);
                }
                if (!"host".equals(who) && who != null) {
                    problem = "only the host sends tokens";
                }
                stage = 1;
                story.setLength(0);
                story.append(++n).append(". ").append(name(pid)).append(" to address/endpoint ").append(target).append(": ");
                note = name(pid) + " token: the host starts a transaction with device " + target.replace("/", ", endpoint ") + ".";
            } else if (pid == SOF) {
                note = "Start of frame: the host sends one every millisecond; it needs no answer.";
                sim.ruleLog.add((++n) + ". SOF " + (value(f, "FRAMENO") == null ? "" : "frame " + value(f, "FRAMENO")));
            } else if (isData) {
                if (stage != 1) {
                    problem = "a data packet must come right after an OUT, SETUP or IN token";
                    note = "";
                } else {
                    String wantFrom = token == IN ? "device" : "host";
                    if (who != null && !wantFrom.equals(who)) {
                        problem = "after " + name(token) + " the data comes from the " + wantFrom;
                    }
                    if (token == SETUP && pid != DATA0) {
                        problem = "the data of a SETUP is always DATA0";
                    }
                    int nb = count(f, "DATA");
                    if (token == SETUP && nb != 8) {
                        problem = "the data of a SETUP is always 8 bytes (got " + nb + ")";
                    }
                    Integer want = toggle.get(key);
                    String tnote = "";
                    if (want != null && want != pid && problem == null) {
                        tnote = " Expected " + name(want) + ": with the wrong toggle the receiver takes this as a resend"
                                + " of a packet it already has, ACKs it and throws the data away.";
                        story.append("(toggle should be ").append(name(want)).append(") ");
                    }
                    dataPid = pid;
                    stage = 2;
                    story.append(name(pid)).append(" ").append(nb).append(" byte(s) from ").append(wantFrom).append(", ");
                    note = name(pid) + " from the " + wantFrom + " (" + nb + " bytes) for the " + name(token) + "." + tnote;
                }
            } else if (isHs) {
                if (stage == 0) {
                    problem = "a handshake must answer a token or a data packet";
                    note = "";
                } else if (stage == 1 && token != IN) {
                    problem = "after " + name(token) + " the host sends a data packet before any handshake";
                    note = "";
                } else {
                    // who should answer: after IN+DATA the host; after OUT/SETUP data, or IN with no data, the device
                    String wantFrom = token == IN && stage == 2 ? "host" : "device";
                    if (who != null && !wantFrom.equals(who)) {
                        problem = "this handshake comes from the " + wantFrom;
                    }
                    if ("host".equals(wantFrom) && pid != ACK) {
                        problem = "the host only answers with ACK (it may also say nothing)";
                    }
                    if (token == SETUP && pid != ACK && problem == null) {
                        problem = "a device must ACK every SETUP; it may not NAK or STALL it";
                    }
                    if (pid == ACK && stage == 2) {
                        Integer want = toggle.get(key);
                        int sent = dataPid;
                        if (want == null || want == sent) {
                            toggle.put(key, sent == DATA0 ? DATA1 : DATA0); // received: flip
                        }
                    }
                    String meaning = pid == ACK ? "received fine" : pid == NAK ? "busy, try again later"
                            : pid == STALL ? "this endpoint has stopped (an error, or a request it does not know)"
                            : "got the data but has no room for more yet";
                    note = name(pid) + " from the " + wantFrom + ": " + meaning + ". The transaction is complete.";
                    story.append(name(pid)).append(" from ").append(wantFrom);
                    close(sim, story, null);
                    stage = 0;
                }
                if (stage == 0 && problem != null && story.length() == 0) {
                    sim.ruleLog.add((++n) + ". " + name(pid) + ": " + problem);
                }
            } else {
                note = "";
            }
            if (problem != null) {
                f.error = problem;
                f.label = f.label + " - ERROR: " + problem;
            }
            String text = (note == null || note.isEmpty() ? "" : note) + (who != null ? " (Sent by the " + who + ".)" : "");
            if (!text.isEmpty()) {
                f.caption = (f.caption == null || f.caption.isEmpty() ? "" : f.caption + " ") + text.trim();
            }
        }
        if (stage != 0) {
            close(sim, story, "unfinished: " + name(token) + " to " + target + " got no "
                    + (stage == 1 ? "data or handshake" : "handshake"));
        }
    }

    private static void close(Simulation sim, StringBuilder story, String trouble) {
        if (story.length() == 0) {
            return;
        }
        String s = story.toString().trim();
        if (s.endsWith(",")) {
            s = s.substring(0, s.length() - 1);
        }
        sim.ruleLog.add(s + (trouble == null ? "" : " - " + trouble));
        story.setLength(0);
    }

    static Long value(Item f, String name) {
        for (Item c : f.children) {
            if (c.kind == Item.Kind.FIELD && name.equals(c.name)) {
                return c.values.get(name);
            }
        }
        return null;
    }

    static int count(Item f, String name) {
        int n = 0;
        for (Item c : f.children) {
            n += c.kind == Item.Kind.FIELD && name.equals(c.name) ? 1 : 0;
        }
        return n;
    }

    /** "host" or "device": the role that drove the lines at the packet's first edge, or null. */
    static String sender(Simulation sim, Item f) {
        if (sim.drives == null) {
            return null;
        }
        long t = f.t0 + Math.max(1, sim.def.bitTimeNs() / 2);
        for (int r = 0; r < sim.def.roles.size(); r++) {
            for (int l = 0; l < sim.def.lines.size(); l++) {
                Signal d = sim.drives[r][l];
                if (d != null) {
                    int v = d.levelAt(t);
                    if (v == 0 || v == 1) {
                        return sim.def.roles.get(r);
                    }
                }
            }
        }
        return null;
    }
}
