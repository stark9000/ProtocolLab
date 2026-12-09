/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Send-box shorthands that a definition can switch on with {@code "macros": { "SEARCH": "onewireSearch" }}.
 * A line like {@code SEARCH=0x...,0x...} is expanded into ordinary frames before encoding.
 */
public final class Macros {

    public static final List<String> NAMES = new ArrayList<String>();

    static {
        NAMES.add("onewireSearch");
    }

    private Macros() {
    }

    public static boolean exists(String id) {
        return NAMES.contains(id);
    }

    /** Expands the argument text into Send-box lines. Returns an error, or null. */
    public static String expand(String id, String arg, List<String> out) {
        if ("onewireSearch".equals(id)) {
            return onewireSearch(arg, out);
        }
        return "unknown macro " + id;
    }

    /**
     * 1-Wire Search ROM (Maxim application note 187). The argument lists the 64-bit ROM codes of the
     * devices on the bus. Every pass is one frame: reset, Search ROM (0xF0), then for each of the 64
     * bits: the devices send the bit and its complement (wired-AND: any 0 wins), and the master writes
     * the direction it takes. Devices whose bit differs drop out until the next reset. Where both
     * values exist (both reads 0, a discrepancy) the master takes 0 first and 1 on a later pass, so one
     * pass finds one device and the search ends when no discrepancy is left to try.
     */
    static String onewireSearch(String arg, List<String> out) {
        List<Long> devs = new ArrayList<Long>();
        for (String p : arg.split("[,\\s]+")) {
            if (p.isEmpty()) {
                continue;
            }
            String h = p.toLowerCase().startsWith("0x") ? p.substring(2) : p;
            try {
                if (!h.matches("[0-9a-fA-F]{1,16}")) {
                    throw new NumberFormatException();
                }
                long v = Long.parseUnsignedLong(h, 16);
                if (devs.contains(v)) {
                    return "the ROM code " + p + " is listed twice (every 1-Wire device has its own)";
                }
                devs.add(v);
            } catch (NumberFormatException e) {
                return "\"" + p + "\" is not a 64-bit ROM code in hex, like 0x7C000004F2A63128";
            }
        }
        if (devs.isEmpty()) {
            return "give the ROM codes of the devices on the bus, like SEARCH=0x7C000004F2A63128,0x2B000004F2BB0628";
        }
        if (devs.size() > 8) {
            return "at most 8 devices";
        }
        int lastDiscrepancy = -1;
        long prev = 0;
        for (int pass = 0; pass < 64; pass++) {
            List<Long> in = new ArrayList<Long>(devs);
            int lastZero = -1;
            long rom = 0;
            StringBuilder bit = new StringBuilder();
            StringBuilder cmp = new StringBuilder();
            StringBuilder dir = new StringBuilder();
            for (int b = 0; b < 64; b++) {
                int idBit = 1;
                int cmpBit = 1;
                for (long d : in) {
                    if (((d >>> b) & 1) == 0) {
                        idBit = 0; // someone sends 0 as the bit
                    } else {
                        cmpBit = 0; // someone sends 0 as the complement
                    }
                }
                int dirBit;
                if (idBit != cmpBit) {
                    dirBit = idBit; // everyone agrees
                } else {
                    if (b < lastDiscrepancy) {
                        dirBit = (int) ((prev >>> b) & 1);
                    } else {
                        dirBit = b == lastDiscrepancy ? 1 : 0;
                    }
                    if (dirBit == 0) {
                        lastZero = b;
                    }
                }
                List<Long> stay = new ArrayList<Long>();
                for (long d : in) {
                    if (((d >>> b) & 1) == dirBit) {
                        stay.add(d);
                    }
                }
                in = stay;
                rom |= ((long) dirBit) << b;
                bit.append(b == 0 ? "" : ",").append(idBit);
                cmp.append(b == 0 ? "" : ",").append(cmpBit);
                dir.append(b == 0 ? "" : ",").append(dirBit);
            }
            out.add("ROM=0xF0 BIT=" + bit + " CMP=" + cmp + " DIR=" + dir);
            prev = rom;
            lastDiscrepancy = lastZero;
            if (lastDiscrepancy < 0) {
                return null;
            }
        }
        return null;
    }

    /** Dallas/Maxim CRC-8 (polynomial x^8 + x^5 + x^4 + 1), as in 1-Wire ROM codes. */
    public static int crc8maxim(long rom, int bytes) {
        int crc = 0;
        for (int i = 0; i < bytes; i++) {
            int in = (int) ((rom >>> (8 * i)) & 0xFF);
            for (int b = 0; b < 8; b++) {
                int mix = (crc ^ in) & 1;
                crc >>= 1;
                if (mix != 0) {
                    crc ^= 0x8C;
                }
                in >>= 1;
            }
        }
        return crc;
    }
}
