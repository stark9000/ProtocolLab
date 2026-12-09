/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.designer;

import java.util.ArrayList;
import java.util.List;

/** What the designer shows for each kind of thing in a definition: the keys, how to edit them, and help. */
final class Schema {

    private Schema() {
    }

    enum Kind {
        TEXT, AREA, INT, DECIMAL, VALUE, CHOICE, NUMCHOICE, BOOL, ROLE, LINE, COND, NAMES, CONDLIST, MEANING, COLOR,
        COUNT, VALUES, LEVELS
    }

    static final class F {
        final String key;
        final String label;
        final Kind kind;
        final String[] options;
        final String help;
        /** Changing this field changes which other fields apply: rebuild the form. */
        boolean rebuild;

        F(String key, String label, Kind kind, String help, String... options) {
            this.key = key;
            this.label = label;
            this.kind = kind;
            this.help = help;
            this.options = options;
        }

        F rebuild() {
            rebuild = true;
            return this;
        }
    }

    static List<F> list(F... f) {
        List<F> l = new ArrayList<F>();
        for (F x : f) {
            l.add(x);
        }
        return l;
    }

    static final List<F> PROTOCOL = list(
            new F("name", "Name", Kind.TEXT, "Shown in the protocol list (up to 40 characters)."),
            new F("description", "Description", Kind.AREA, "Shown in the About tab: what the protocol is and how it works."),
            new F("example", "Example", Kind.AREA, "What the Send box starts with. One line per frame, like ADDR=0x20 DATA=1,2. # starts a comment."),
            new F("errors", "Error model", Kind.CHOICE, "\"can\" adds CAN error frames, error counters and resending (needs CAN-like settings).", "", "can"));

    static final List<F> ROLES = list(
            new F("roles", "Roles", Kind.NAMES, "Everyone who can drive a line, separated by commas, e.g. master, slave."),
            new F("transmitters", "Transmitters", Kind.NAMES, "Optional: roles that can each start a frame (multi-master, arbitration), e.g. nodeA, nodeB. The Send box then accepts FROM= and WITH=PREV."));

    static final List<F> TIMING = list(
            new F("timing.bitRate", "Bit rate (bit/s)", Kind.DECIMAL, "Bits per second, e.g. 9600 or 100000."),
            new F("timing.frameGap", "Gap between frames (bits)", Kind.DECIMAL, "Idle time after each frame, in bit times."),
            new F("encoding.type", "Encoding", Kind.CHOICE, "nrz: fixed bit times (UART). clocked: a clock line (SPI, I2C). manchester: an edge in every bit. pulse: pulse length is the bit (1-Wire, WS2812). pulseDistance: the space after each mark is the bit (NEC infrared). nrzi: a 0 changes the line, a 1 keeps it (USB).",
                    "nrz", "clocked", "manchester", "pulse", "pulseDistance", "nrzi").rebuild());

    static List<F> encoding(String type) {
        if ("clocked".equals(type)) {
            return list(
                    new F("encoding.clock", "Clock line", Kind.LINE, "The line that carries the clock."),
                    new F("encoding.clockBy", "Clock driven by", Kind.ROLE, "The role that makes the clock."),
                    new F("encoding.sampleEdge", "Read data on", Kind.CHOICE, "The clock edge on which receivers read the data.", "", "rising", "falling"),
                    new F("encoding.clockAfterBit", "Clock after each bit", Kind.NUMCHOICE, "Where the clock rests between bits (0 or 1). SPI mode 2/3 and similar rest at 1.", "", "0", "1"));
        }
        if ("manchester".equals(type)) {
            return list(new F("encoding.convention", "Convention", Kind.CHOICE, "ieee: low-to-high = 1. thomas: high-to-low = 1.", "", "ieee", "thomas"));
        }
        if ("nrzi".equals(type)) {
            return list(
                    new F("encoding.minus", "Opposite line", Kind.LINE, "Optional: a line that always carries the opposite level (USB D-)."),
                    new F("encoding.stuffOnes", "Stuff a 0 after", Kind.INT, "Optional: after this many 1s in a row a 0 is put in (USB: 6)."));
        }
        if ("pulseDistance".equals(type)) {
            return list(
                    new F("encoding.active", "Mark level", Kind.NUMCHOICE, "The level of the mark (the burst) before every space: 0 for an IR receiver's output.", "", "0", "1"),
                    new F("encoding.mark", "Mark length", Kind.DECIMAL, "In bit times. NEC: 1 (562.5 us when the bit rate is 1777.78)."),
                    new F("encoding.zero", "Space for a 0", Kind.DECIMAL, "In bit times. NEC: 1."),
                    new F("encoding.one", "Space for a 1", Kind.DECIMAL, "In bit times. NEC: 3."));
        }
        if ("pulse".equals(type)) {
            return list(
                    new F("encoding.active", "Pulse level", Kind.NUMCHOICE, "The level of the pulse at the start of every bit: 1 (WS2812) or 0 (1-Wire).", "", "1", "0"),
                    new F("encoding.one", "Pulse for a 1", Kind.DECIMAL, "Pulse length for a 1, as a part of the bit time (0.01 to 0.99)."),
                    new F("encoding.zero", "Pulse for a 0", Kind.DECIMAL, "Pulse length for a 0, as a part of the bit time."),
                    new F("encoding.sampleAt", "Look at", Kind.DECIMAL, "Where the receiver looks, as a part of the bit time. Must lie between the two pulse lengths."),
                    new F("encoding.slotBy", "Slot started by", Kind.ROLE, "Optional: a role that starts every slot with the short pulse (the 1-Wire master in read slots)."));
        }
        return list(new F("encoding.stuffAfter", "Bit stuffing after", Kind.INT, "Optional: after this many equal bits an opposite stuff bit is inserted (CAN: 5). Empty = none."));
    }

    static final List<F> ELECTRICAL = list(
            new F("electrical.supply", "Supply (V)", Kind.DECIMAL, "Supply voltage, e.g. 3.3 or 5."),
            new F("electrical.pullup", "Pull-up (ohm)", Kind.DECIMAL, "Pull-up resistor of open-drain lines, e.g. 4700."),
            new F("electrical.capacitance", "Line capacitance (pF)", Kind.DECIMAL, "Capacitance of each line, e.g. 50."),
            new F("electrical.driveOhms", "Driver resistance (ohm)", Kind.DECIMAL, "Output resistance of a driver, e.g. 50."),
            new F("electrical.vih", "VIH (part of supply)", Kind.DECIMAL, "Input reads 1 above this part of the supply, e.g. 0.7."),
            new F("electrical.vil", "VIL (part of supply)", Kind.DECIMAL, "Input reads 0 below this part of the supply, e.g. 0.3."));

    static final List<F> LINE = list(
            new F("name", "Name", Kind.TEXT, "Line name, e.g. SDA. Letters, digits and _."),
            new F("drive", "Drive", Kind.CHOICE, "pushpull: driven high and low. opendrain: only pulled low, a pull-up makes the 1 (I2C, 1-Wire, CAN).", "", "pushpull", "opendrain"),
            new F("idle", "Idle level", Kind.NUMCHOICE, "The level when nobody sends. Open-drain lines idle at 1.", "", "1", "0"),
            new F("owner", "Owner", Kind.ROLE, "The role that holds the line when idle."),
            new F("color", "Colour", Kind.COLOR, "Trace colour on the scope, like #FFD54F."),
            new F("carrier.of", "Carrier of line", Kind.LINE, "Optional (infrared): this line is an LED flashing at the carrier frequency while that other line is at the level below."),
            new F("carrier.hz", "Carrier (Hz)", Kind.DECIMAL, "e.g. 38000."),
            new F("carrier.when", "Flashing while it is", Kind.NUMCHOICE, "The level of the other line during which the LED flashes.", "", "0", "1"));

    static final List<F> CONDITION = list(
            new F("caption", "Caption", Kind.AREA, "Shown when the learner steps onto this condition."),
            new F("followedBy", "Always followed by", Kind.COND, "Optional: the condition that always comes right after this one (a repeated START hands over to START)."));

    static final List<F> SET = list(
            new F("set", "Line", Kind.LINE, "The line to set."),
            new F("to", "Level", Kind.NUMCHOICE, "0 or 1.", "0", "1"),
            new F("hold", "Hold (bits)", Kind.DECIMAL, "How long, in bit times (0.02 to 1000)."),
            new F("by", "By", Kind.ROLE, "Who drives it. Empty = the line's owner."),
            new F("with", "Other lines at once", Kind.LEVELS, "Optional: more lines set at the same moment, like DM = 0 (USB end of packet: both low)."),
            new F("label", "Label", Kind.TEXT, "Short name on the scope, e.g. Start."),
            new F("caption", "Caption", Kind.AREA, "Explanation shown while stepping."),
            new F("stuff", "Counts for bit stuffing", Kind.BOOL, "Only with bit stuffing: false for the unstuffed tail of a frame."));

    static final List<F> CONDSTEP = list(
            new F("cond", "Condition", Kind.CONDLIST, "A condition name, or several separated by commas: the decoder picks the one on the wire (STOP, RESTART)."),
            new F("name", "Value name", Kind.TEXT, "With several conditions: the Send box name that chooses one, e.g. END (END=RESTART)."),
            new F("caption", "Caption", Kind.AREA, "Explanation shown while stepping."));

    static List<F> field(boolean lanes) {
        List<F> l = list(
                new F("field", "Name", Kind.TEXT, "The name used in the Send box, e.g. DATA."),
                new F("width", "Width (bits)", Kind.INT, "1 to 64."),
                new F("order", "Bit order", Kind.CHOICE, "msb: most significant bit first. lsb: least significant first (UART).", "", "msb", "lsb"));
        if (!lanes) {
            l.add(new F("line", "Line", Kind.LINE, "The line the bits go on."));
            l.add(new F("by", "By", Kind.ROLE, "Who sends these bits. Empty = the line's owner."));
            l.add(new F("default", "Default value", Kind.VALUE, "Used when the Send box does not give one, e.g. 0 or 0xFF."));
            l.add(new F("last", "Value on the last repeat", Kind.VALUE, "Optional: inside a repeat, the value for the last time round (I2C NACK after the last byte)."));
        }
        l.add(new F("compute", "Computed as", Kind.CHOICE, "Optional: the value is worked out from other fields, and checked by the receiver.",
                "", "parityEven", "parityOdd", "sum8", "xor8", "crc8", "crc15can", "invert", "crc5usb", "crc16usb"));
        l.add(new F("over", "Computed over", Kind.NAMES, "The fields the computed value covers, e.g. LEN, DATA."));
        l.add(new F("meaning", "Meanings", Kind.MEANING, "Names for values, like 0 = ACK; 1 = NACK."));
        l.add(new F("caption", "Caption", Kind.AREA, "Explanation shown while stepping."));
        l.add(new F("stretch", "Clock stretch param", Kind.TEXT, "Optional (clocked): a param whose value (µs) the slave holds the clock low before this field."));
        l.add(new F("stretchBy", "Stretched by", Kind.ROLE, "The role that stretches the clock."));
        l.add(new F("stuff", "Counts for bit stuffing", Kind.BOOL, "Only with bit stuffing."));
        return l;
    }

    static final List<F> LANE = list(
            new F("name", "Name", Kind.TEXT, "The value name in the Send box, e.g. MOSI."),
            new F("line", "Line", Kind.LINE, "The line this lane uses."),
            new F("by", "By", Kind.ROLE, "Who sends on it."),
            new F("default", "Default value", Kind.VALUE, "Used when not given."),
            new F("last", "Value on the last repeat", Kind.VALUE, "Optional."));

    static final List<F> REPEAT = list(
            new F("repeat", "Name", Kind.TEXT, "A name for this repeated part, e.g. data."),
            new F("count", "Count", Kind.COUNT, "A number, or auto: as many times as the Send box gives values (must be followed by a condition)."),
            new F("countFrom", "Count from", Kind.TEXT, "Instead of count: a field (DLC) or param whose value says how many."),
            new F("countMax", "At most", Kind.INT, "Optional limit for countFrom, e.g. 8."),
            new F("tail", "Bits after it", Kind.INT, "Optional, with until: how many bits still come before the until condition (USB: the 16-bit CRC before EOP)."),
            new F("until", "Until", Kind.NAMES, "Optional: conditions that end the repeat, e.g. STOP, RESTART."),
            new F("caption", "Caption", Kind.AREA, "Explanation."));

    static final List<F> SWITCH = list(
            new F("switch", "On field", Kind.TEXT, "A field sent earlier; its value picks the case, e.g. IDE."),
            new F("caption", "Caption", Kind.AREA, "Explanation."));

    static final List<F> PARAM = list(
            new F("default", "Default", Kind.INT, "Value when the Send box does not give one."),
            new F("max", "Maximum", Kind.INT, "Largest allowed value."),
            new F("caption", "Caption", Kind.TEXT, "What it means, shown in the Send help."));

    static final List<F> DEVICE = list(
            new F("type", "Chip", Kind.CHOICE, "A simulated I2C chip.", "eeprom24c02", "pcf8574", "lm75"),
            new F("address", "Address", Kind.VALUE, "7-bit I2C address, e.g. 0x50."),
            new F("name", "Name", Kind.TEXT, "Shown in the chips list."),
            new F("data", "Starting data", Kind.VALUES, "Text in quotes like \"Hello\", or values like 0x01, 0x02."));
}
