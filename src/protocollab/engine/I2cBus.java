/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import protocollab.model.ProtocolDef;

/**
 * Simulated I2C slave chips. The encoder asks the bus what the slaves would answer
 * (ACK or NACK, read data) and tells it what the master sent, so a wrong address gives a
 * real NACK and an EEPROM really returns what was written to it.
 *
 * Works with definitions that use the field names ADDR, RW, ACK, DATA, DACK and RDATA.
 */
public final class I2cBus {

    /** One chip on the bus. */
    abstract static class Chip {
        final int address;
        final String label;

        Chip(int address, String label) {
            this.address = address;
            this.label = label;
        }

        /** A data byte written by the master; first = the first byte after the address. */
        abstract String write(int b, boolean first);

        abstract int read();

        abstract String kind();

        /** Short description of the chip's state, for the About tab. */
        abstract String state();

        String name() {
            return String.format(Locale.ROOT, "%s at 0x%02X", label.isEmpty() ? kind() : label, address);
        }
    }

    /** 24C02: 256-byte EEPROM. The first byte written sets the address pointer. */
    static final class Eeprom extends Chip {
        final int[] mem = new int[256];
        int ptr;

        Eeprom(int address, String label, List<Long> init) {
            super(address, label);
            java.util.Arrays.fill(mem, 0xFF);
            for (int i = 0; i < init.size() && i < 256; i++) {
                mem[i] = init.get(i).intValue() & 0xFF;
            }
        }

        @Override
        String write(int b, boolean first) {
            if (first) {
                ptr = b & 0xFF;
                return String.format(Locale.ROOT, "%s: address pointer set to 0x%02X", name(), ptr);
            }
            mem[ptr] = b & 0xFF;
            String s = String.format(Locale.ROOT, "%s: wrote 0x%02X%s to address 0x%02X", name(), b, chr(b), ptr);
            ptr = (ptr + 1) & 0xFF;
            return s;
        }

        @Override
        int read() {
            int v = mem[ptr];
            ptr = (ptr + 1) & 0xFF;
            return v;
        }

        @Override
        String kind() {
            return "24C02 EEPROM";
        }

        @Override
        String state() {
            StringBuilder sb = new StringBuilder(name() + ", pointer 0x" + String.format("%02X", ptr)
                    + " (rows of FF bytes are hidden)\n");
            for (int row = 0; row < 32; row++) {
                boolean blank = true;
                for (int c = 0; c < 8; c++) {
                    blank &= mem[row * 8 + c] == 0xFF;
                }
                if (blank && row > 0) {
                    continue;
                }
                sb.append(String.format(Locale.ROOT, "  %02X: ", row * 8));
                StringBuilder ascii = new StringBuilder();
                for (int c = 0; c < 8; c++) {
                    int v = mem[row * 8 + c];
                    sb.append(String.format(Locale.ROOT, "%02X ", v));
                    ascii.append(v >= 0x20 && v < 0x7F ? (char) v : '.');
                }
                sb.append(' ').append(ascii).append('\n');
            }
            return sb.toString();
        }
    }

    /** PCF8574: 8-bit port. Writing sets the pins, reading returns them. */
    static final class Pcf8574 extends Chip {
        int port = 0xFF;

        Pcf8574(int address, String label, List<Long> init) {
            super(address, label);
            if (!init.isEmpty()) {
                port = init.get(0).intValue() & 0xFF;
            }
        }

        @Override
        String write(int b, boolean first) {
            port = b & 0xFF;
            return String.format(Locale.ROOT, "%s: pins set to %s", name(), bits(port));
        }

        @Override
        int read() {
            return port;
        }

        @Override
        String kind() {
            return "PCF8574 port expander";
        }

        @Override
        String state() {
            return name() + ": pins P7..P0 = " + bits(port) + "\n";
        }
    }

    /** LM75 temperature sensor: register 0 holds the temperature, MSB first (0x19 0x80 = 25.5 C). */
    static final class Lm75 extends Chip {
        int ptr;
        int idx;
        final int[][] regs = {{0x19, 0x80}, {0x00}, {0x4B, 0x00}, {0x50, 0x00}};

        Lm75(int address, String label, List<Long> init) {
            super(address, label);
            if (init.size() >= 2) {
                regs[0] = new int[]{init.get(0).intValue() & 0xFF, init.get(1).intValue() & 0xFF};
            }
        }

        @Override
        String write(int b, boolean first) {
            if (first) {
                ptr = b & 3;
                idx = 0;
                return String.format(Locale.ROOT, "%s: register pointer set to %d", name(), ptr);
            }
            return name() + ": write to register ignored in this model";
        }

        @Override
        int read() {
            int[] r = regs[ptr];
            return r[idx++ % r.length];
        }

        @Override
        String kind() {
            return "LM75 temperature sensor";
        }

        @Override
        String state() {
            double t = ((byte) regs[0][0]) + (regs[0][1] >> 7) * 0.5;
            return name() + String.format(Locale.ROOT, ": temperature %.1f °C (0x%02X 0x%02X)\n", t, regs[0][0], regs[0][1]);
        }
    }

    private final List<Chip> chips = new ArrayList<Chip>();
    private final List<String> log = new ArrayList<String>();
    private int addr = -1;
    private int rw;
    private Chip selected;
    private boolean firstWrite;

    private I2cBus() {
    }

    /** Builds the bus for a definition, or returns null if it lists no devices. */
    public static I2cBus from(ProtocolDef def) {
        if (def.devices.isEmpty()) {
            return null;
        }
        I2cBus bus = new I2cBus();
        for (ProtocolDef.DeviceDef d : def.devices) {
            int a = (int) d.address;
            if ("eeprom24c02".equals(d.type)) {
                bus.chips.add(new Eeprom(a, d.label, d.data));
            } else if ("pcf8574".equals(d.type)) {
                bus.chips.add(new Pcf8574(a, d.label, d.data));
            } else if ("lm75".equals(d.type)) {
                bus.chips.add(new Lm75(a, d.label, d.data));
            }
        }
        return bus;
    }

    /** START, repeated START and STOP all end the current addressing. */
    void condition(String name) {
        selected = null;
        addr = -1;
    }

    /** What the master put on the wire. */
    void observe(String name, long value) {
        if ("ADDR".equals(name)) {
            addr = (int) value;
        } else if ("RW".equals(name)) {
            rw = (int) value;
            selected = null;
            for (Chip c : chips) {
                if (c.address == addr) {
                    selected = c;
                }
            }
            firstWrite = true;
            log.add(selected != null
                    ? String.format(Locale.ROOT, "%s answers: %s", selected.name(), rw == 1 ? "read" : "write")
                    : String.format(Locale.ROOT, "nobody at 0x%02X: the address is not acknowledged", addr));
        } else if ("DATA".equals(name) && selected != null && rw == 0) {
            log.add(selected.write((int) value, firstWrite));
            firstWrite = false;
        }
    }

    /** What a slave answers for a slave-driven value, or null if the bus has no opinion. */
    Long respond(String name) {
        if ("ACK".equals(name) || "DACK".equals(name)) {
            return selected != null ? 0L : 1L; // nobody pulls SDA low -> the pull-up gives a NACK
        }
        if ("RDATA".equals(name)) {
            if (selected == null) {
                return 0xFFL; // nobody drives: all ones
            }
            int v = selected.read();
            log.add(String.format(Locale.ROOT, "%s: sends 0x%02X%s", selected.name(), v, chr(v)));
            return (long) v;
        }
        return null;
    }

    public List<String> log() {
        return log;
    }

    /** Device list with their final state, for the About tab. */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        for (Chip c : chips) {
            sb.append(c.state());
        }
        return sb.toString();
    }

    static String chr(int v) {
        return v >= 0x20 && v < 0x7F ? " '" + (char) v + "'" : "";
    }

    static String bits(int v) {
        StringBuilder b = new StringBuilder();
        for (int i = 7; i >= 0; i--) {
            b.append((v >> i) & 1);
        }
        return b.toString();
    }
}
