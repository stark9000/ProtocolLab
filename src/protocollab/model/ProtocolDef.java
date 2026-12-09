/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A protocol definition: plain data, no behaviour.
 * Loaded from a .json file by {@link DefLoader}; run by the engine; read by the decoder.
 */
public final class ProtocolDef {

    public static final int FORMAT_VERSION = 1;

    public String name;
    public String description = "";
    /** Example of what to send, shown in the Send box when the protocol is opened. */
    public String example = "";
    public final List<String> roles = new ArrayList<String>();
    public final List<LineDef> lines = new ArrayList<LineDef>();
    public double bitRate;
    /** Idle time between frames, in bit times. */
    public double frameGap = 2;
    public Encoding encoding = new Encoding();
    public Electrical electrical = new Electrical();
    public final Map<String, Condition> conditions = new LinkedHashMap<String, Condition>();
    public final List<Step> frame = new ArrayList<Step>();
    /** Values the Send box can set that never appear on the wire, e.g. how many bytes to read. */
    public final Map<String, Param> params = new LinkedHashMap<String, Param>();
    /** Simulated slave chips on the bus (I2C EEPROM, port expander, sensor...). */
    public final List<DeviceDef> devices = new ArrayList<DeviceDef>();
    /**
     * Roles that can send a frame (multi-master buses). The first is the default; the Send box
     * picks another with FROM=..., and WITH=PREV starts a frame together with the previous one
     * so they compete (arbitration).
     */
    public final List<String> transmitters = new ArrayList<String>();
    /** Send-box shorthands that expand into frames, e.g. SEARCH -> onewireSearch (see engine.Macros). */
    public final java.util.Map<String, String> macros = new java.util.LinkedHashMap<String, String>();
    /** "can": error frames, error counters and retransmission (see engine.CanErrors); null = none. */
    public String errorModel;
    /** "usb": check the order of packets in transactions and the data toggle (see engine.UsbRules); null = none. */
    public String rules;

    public LineDef line(String n) {
        for (LineDef l : lines) {
            if (l.name.equals(n)) {
                return l;
            }
        }
        return null;
    }

    public int lineIndex(String n) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).name.equals(n)) {
                return i;
            }
        }
        return -1;
    }

    /** Bit time in nanoseconds (the engine's tick). */
    public long bitTimeNs() {
        return Math.max(2, Math.round(1e9 / bitRate));
    }

    // ------------------------------------------------------------------ parts

    public enum Drive {
        PUSHPULL, OPENDRAIN
    }

    public static final class LineDef {
        public String name;
        public Drive drive = Drive.PUSHPULL;
        public int idle = 1;
        /** Role that holds this line at its idle level when nobody else drives it. */
        public String owner;
        public String color;
        /**
         * Optional: this line is the carrier-modulated copy of another line (an IR LED): while
         * {@link #carrierOf} is at {@link #carrierWhen} it toggles at {@link #carrierHz}, otherwise it is 0.
         */
        public String carrierOf;
        public double carrierHz;
        public int carrierWhen;
    }

    public enum EncodingType {
        /** Fixed bit times, no clock line (UART style). */
        NRZ,
        /** Data sampled on edges of a clock line (SPI, I2C style). */
        CLOCKED,
        /** Every bit has a transition in its middle; the direction is the bit (IEEE 802.3 or G.E. Thomas). */
        MANCHESTER,
        /** Every bit is a pulse at the start of its time slot; its length is the bit (1-Wire, WS2812). */
        PULSE,
        /** Every bit is a mark of fixed length and a space whose length is the bit (NEC infrared). */
        PULSE_DISTANCE,
        /** A 0 changes the level, a 1 keeps it (USB); optionally sent on two opposite lines (D+ and D-). */
        NRZI
    }

    public static final class Encoding {
        public EncodingType type = EncodingType.NRZ;
        public String clock;
        public String clockBy;
        public boolean sampleRising = true;
        /** Level the clock returns to at the end of each bit cell. */
        public int clockAfterBit = 0;
        /**
         * Bit stuffing (NRZ only): after this many equal bits the sender inserts one opposite bit,
         * so receivers always see edges to stay in step. 0 = off. CAN uses 5.
         */
        public int stuffAfter = 0;
        /** Manchester: false = IEEE 802.3 (1 = low to high), true = G.E. Thomas (1 = high to low). */
        public boolean thomas;
        /** Pulse: the level of the pulse at the start of each slot. */
        public int pulseActive = 1;
        /** Pulse: how long the pulse lasts for a 1 and for a 0, as a fraction of the slot. */
        public double pulseOne = 0.64;
        public double pulseZero = 0.32;
        /** Pulse: where in the slot the receiver looks, as a fraction of the slot. */
        public double sampleAt = 0.5;
        /** Pulse: the role that starts every slot (the 1-Wire master), or null = the field's own sender. */
        public String slotBy;
        /** Pulse distance: mark length, and the space lengths for a 0 and a 1, in bit times (units). */
        public double mark = 1;
        public double spaceZero = 1;
        public double spaceOne = 3;
        /** NRZI: the line that always carries the opposite level (USB D-), or null. */
        public String minus;
        /** NRZI: after this many 1s a 0 is stuffed in (USB: 6); 0 = none. */
        public int stuffOnes;
    }

    /**
     * Simple electrical model of the bus: an RC circuit per line.
     * Rising edges on open-drain lines charge through the pull-up resistor; everything
     * else charges or discharges through the driver's output resistance.
     */
    public static final class Electrical {
        /** Supply voltage, volts. */
        public double supply = 3.3;
        /** Pull-up resistor on open-drain lines, ohms. */
        public double pullupOhms = 4700;
        /** Capacitance of each line (wiring + inputs), picofarads. */
        public double capacitancePf = 50;
        /** Output resistance of a driver, ohms. */
        public double driveOhms = 50;
        /** Input thresholds as a fraction of the supply: above vih reads 1, below vil reads 0. */
        public double vih = 0.7;
        public double vil = 0.3;

        public Electrical copy() {
            Electrical e = new Electrical();
            e.supply = supply;
            e.pullupOhms = pullupOhms;
            e.capacitancePf = capacitancePf;
            e.driveOhms = driveOhms;
            e.vih = vih;
            e.vil = vil;
            return e;
        }
    }

    public static final class Param {
        public String name;
        public long defaultValue = 1;
        public long max = 256;
        public String caption = "";
    }

    public static final class DeviceDef {
        /** eeprom24c02, pcf8574 or lm75. */
        public String type;
        public long address;
        public String label = "";
        /** Initial memory contents (EEPROM) or register bytes. */
        public final List<Long> data = new ArrayList<Long>();
    }

    public static final class Condition {
        public String name;
        public String caption = "";
        /**
         * A condition that must come right after this one for it to count. Used by the
         * decoder to tell a repeated START apart from an ordinary 1 bit.
         */
        public String followedBy;
        public final List<Step> steps = new ArrayList<Step>();
    }

    /** Base of every frame step; remembers where it was defined in the file. */
    public static abstract class Step {
        public int srcLine;
        public int srcCol;
        public String caption = "";
        /** With bit stuffing on: false marks the fixed-form tail of a frame that is not stuffed. */
        public boolean stuff = true;
    }

    /** Drive one line to a level and hold it for a time (in bit times). */
    public static final class SetStep extends Step {
        public String line;
        public int to;
        public double hold;
        public String by;
        public String label = "";
        /** Other lines set at the same moment (USB: D+ and D- together), line -> level. */
        public final java.util.Map<String, Integer> with = new java.util.LinkedHashMap<String, Integer>();
    }

    /** Insert a named condition such as START or STOP. */
    public static final class CondStep extends Step {
        /** The first (default) choice. */
        public String name;
        /** All conditions allowed here, e.g. STOP or RESTART; the first is the default. */
        public final List<String> choices = new ArrayList<String>();
        /** Name under which the Send box picks a choice, e.g. END=RESTART; null if there is only one. */
        public String valueName;
    }

    /** One lane of a field: which line carries the bits, and who drives them. */
    public static final class Lane {
        /** Name of the value carried by this lane. */
        public String name;
        public String line;
        public String by;
        public long defaultValue;
        /** Value used on the last pass of the enclosing repeat when nothing is given (e.g. master NACK). */
        public Long lastValue;
    }

    public enum Compute {
        NONE, PARITY_EVEN, PARITY_ODD, SUM8, XOR8, CRC8,
        /** Every bit of the (one) listed field flipped: NEC sends the address and command inverted as a check. */
        INVERT,
        /** USB token CRC-5 (x^5 + x^2 + 1, init 11111, inverted), over the bits in the order sent. */
        CRC5_USB,
        /** USB data CRC-16 (x^16 + x^15 + x^2 + 1, init all ones, inverted), over the bits in the order sent. */
        CRC16_USB,
        /** CAN CRC-15 (polynomial 0x4599) over the bits of the listed fields, in the order sent. */
        CRC15_CAN
    }

    /** A group of bits sent on one or more lanes at the same time. */
    public static final class FieldStep extends Step {
        public String name;
        public int width;
        public boolean msbFirst = true;
        public final List<Lane> lanes = new ArrayList<Lane>();
        public Compute compute = Compute.NONE;
        public final List<String> over = new ArrayList<String>();
        public final Map<Long, String> meaning = new LinkedHashMap<Long, String>();
        /** Clock stretching: before this field's first clock pulse, this role may hold the clock low. */
        public String stretchParam;
        public String stretchBy;
    }

    /** Steps chosen by the value of an earlier field, e.g. read or write after the R/W bit. */
    public static final class SwitchStep extends Step {
        public String on;
        public final Map<Long, List<Step>> cases = new LinkedHashMap<Long, List<Step>>();
        public final List<Step> otherwise = new ArrayList<Step>();
    }

    public static final class RepeatStep extends Step {
        /** Stop before any of these conditions (checked before every pass). */
        public final List<String> until = new ArrayList<String>();
        public String name;
        /** Fixed count, or -1. */
        public int count = -1;
        /** Take the count from an earlier field's value, or null. */
        public String countFrom;
        /** Repeat as many times as values are supplied; decoder stops at the following condition. */
        public boolean auto;
        /** Never more passes than this (e.g. CAN: DLC 9-15 still means 8 bytes). 0 = no cap. */
        public int countMax;
        /**
         * Bits that still follow the repeat before its "until" condition (USB: the 16-bit CRC before
         * EOP). The decoder stops when the condition is that far ahead.
         */
        public int tail;
        /** Optional: the 1-bit field whose values, one per pass (first pass = bit 0), make one number... */
        public String joinField;
        /** ...shown under this name (1-Wire ROM search: the DIR bits are the ROM code found). */
        public String joinAs;
        public final List<Step> steps = new ArrayList<Step>();
    }
}
