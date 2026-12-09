/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import protocollab.engine.Decoder;
import protocollab.engine.Encoder;
import protocollab.engine.Item;
import protocollab.engine.Signal;
import protocollab.engine.Simulation;
import protocollab.engine.Transaction;
import protocollab.json.Json;
import protocollab.json.JsonException;
import protocollab.json.JsonParser;
import protocollab.json.JsonWriter;
import protocollab.model.DefLoader;
import protocollab.model.Problem;
import protocollab.model.ProtocolDef;

/**
 * Headless self-test, no libraries needed. Run: java protocollab.SelfTest
 * Exit code 0 = all passed.
 */
public final class SelfTest {

    private static int pass;
    private static int fail;

    public static void main(String[] args) throws Exception {
        jsonTests();
        loaderTests();
        for (String f : ProtocolLab.BUILTINS) {
            ProtocolDef d = builtin(f);
            check(d != null, "built-in " + f + " loads without errors");
        }
        uartGolden();
        roundTrips();
        faultTests();
        electricalTests();
        breakpointTests();
        frameTableTests();
        lessonTests();
        i2cBusTests();
        canTests();
        stretchAndMultiMasterTests();
        handsOnTests();
        canErrorTests();
        lineCodeTests();
        designerTests();
        necTests();
        usbTests();
        signatureTests();
        captureTests();
        System.out.println();
        System.out.println(pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------ JSON

    static void jsonTests() throws Exception {
        bad("{\"a\": 1,}", 1, "trailing comma");
        bad("{'a': 1}", 1, "single quotes");
        bad("{\"a\": 1, \"a\": 2}", 1, "duplicate key");
        bad("{\"a\": 08}", 1, "leading zero");
        bad("{\"a\": 0x41}", 1, "hex number");
        bad("{\"a\": \"x\u0001y\"}", 1, "control char");
        bad("{\n  \"a\": tru\n}", 2, "bad word");
        bad("{\"a\": \"open}", 1, "unclosed text");
        bad("/* never closed", 1, "unclosed comment");
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            deep.append('[');
        }
        bad(deep.toString(), 1, "nesting limit");
        try {
            JsonParser.decodeUtf8(new byte[]{'{', '\n', '"', (byte) 0xC3, (byte) 0x28, '"'});
            check(false, "bad UTF-8 is rejected");
        } catch (JsonException e) {
            check(e.line == 2, "bad UTF-8 is rejected with its line (" + e.getMessage() + ")");
        }
        Json.Node n = JsonParser.parse("// comment\n{\"a\": [1, 2.5, \"t\\n\"], \"b\": {\"c\": true}}");
        String w1 = JsonWriter.write(n);
        String w2 = JsonWriter.write(JsonParser.parse(w1));
        check(w1.equals(w2), "writer output is stable (write, parse, write gives the same text)");
    }

    static void bad(String text, int line, String what) {
        try {
            JsonParser.parse(text);
            check(false, "JSON rejects " + what);
        } catch (JsonException e) {
            check(e.line == line, "JSON rejects " + what + " at line " + line + " (" + e.getMessage() + ")");
        }
    }

    // ------------------------------------------------------------ loader

    static final String GOOD_FIELD = "{\"field\": \"D\", \"width\": 8, \"line\": \"TX\"}";

    static String mini(String field) {
        return "{\"formatVersion\": 1, \"name\": \"t\", \"roles\": [\"tx\"],"
                + "\"lines\": [{\"name\": \"TX\", \"idle\": 1}],"
                + "\"timing\": {\"bitRate\": 9600}, \"encoding\": {\"type\": \"nrz\"},"
                + "\"frame\": [{\"set\": \"TX\", \"to\": 0, \"hold\": 1}, " + field + "]}";
    }

    static void loaderTests() {
        check(DefLoader.loadText(mini(GOOD_FIELD)).ok(), "minimal definition loads");
        expectProblem(mini("{\"field\": \"D\", \"width\": \"8\", \"line\": \"TX\"}"), "remove the quotes",
                "text in a number field is rejected");
        expectProblem(mini("{\"field\": \"D\", \"width\": 8.5, \"line\": \"TX\"}"), "whole number",
                "decimal in a whole-number field is rejected");
        expectProblem(mini("{\"field\": \"D\", \"line\": \"TX\"}"), "\"width\" is required",
                "missing required field is reported");
        expectProblem(mini("{\"field\": \"D\", \"widht\": 8, \"line\": \"TX\"}"), "did you mean \"width\"",
                "typo in a name gets a suggestion");
        expectProblem(mini("{\"field\": \"D\", \"width\": 9000, \"line\": \"TX\"}"), "between 1 and 64",
                "out-of-range width is rejected");
        expectProblem(mini("{\"field\": \"D\", \"width\": 8, \"line\": \"RX\"}"), "\"RX\" is not defined",
                "reference to an unknown line is rejected");
        expectProblem(mini("{\"field\": \"D\\u0007x\", \"width\": 8, \"line\": \"TX\"}"), "unreadable",
                "unreadable characters in a name are rejected");
        expectProblem(mini("{\"field\": \"P\", \"width\": 1, \"line\": \"TX\", \"compute\": \"parityEven\", \"over\": [\"Q\"]}"),
                "earlier in the frame", "compute over an unknown field is rejected");
        String od = mini(GOOD_FIELD).replace("{\"name\": \"TX\", \"idle\": 1}",
                "{\"name\": \"TX\", \"drive\": \"opendrain\", \"idle\": 0}");
        expectProblem(od, "idles high", "open-drain line idling low is rejected");
        DefLoader.Result many = DefLoader.loadText(mini("{\"field\": \"D\", \"width\": \"8\", \"widht\": 1, \"line\": \"RX\"}"));
        check(errors(many) >= 3, "all problems are collected, not only the first (" + errors(many) + " found)");
    }

    static int errors(DefLoader.Result r) {
        int n = 0;
        for (Problem p : r.problems) {
            if (p.level == Problem.Level.ERROR) {
                n++;
            }
        }
        return n;
    }

    static void expectProblem(String text, String fragment, String what) {
        DefLoader.Result r = DefLoader.loadText(text);
        boolean found = false;
        for (Problem p : r.problems) {
            if (p.message.contains(fragment)) {
                found = true;
            }
        }
        check(!r.ok() && found, what + (found ? "" : "  -> got " + r.problems));
    }

    // ------------------------------------------------------------ engine

    static ProtocolDef builtin(String file) {
        InputStream in = protocollab.Res.stream("/protocollab/defs/" + file);
        if (in == null) {
            System.out.println("missing resource " + file);
            return null;
        }
        DefLoader.Result r = DefLoader.loadStream(in);
        for (Problem p : r.problems) {
            System.out.println("  " + file + ": " + p);
        }
        return r.ok() ? r.def : null;
    }

    static List<Item> run(ProtocolDef d, String tx, Simulation[] simOut) throws Exception {
        Transaction t = Transaction.parse(d, tx);
        if (!t.errors.isEmpty()) {
            throw new IllegalStateException(t.errors.toString());
        }
        Simulation sim = Encoder.encode(d, t.frames);
        if (simOut != null) {
            simOut[0] = sim;
        }
        return Decoder.decode(d, sim.lines, sim.endTime);
    }

    static void uartGolden() throws Exception {
        ProtocolDef d = builtin("uart_8n1.json");
        Simulation[] s = new Simulation[1];
        List<Item> frames = run(d, "DATA=0x41", s);
        Signal tx = s[0].line("TX");
        long bit = d.bitTimeNs();
        long start = tx.nextEdgeTo(0, 0, Long.MAX_VALUE);
        int[] want = {0, 1, 0, 0, 0, 0, 0, 1, 0, 1}; // start, D0..D7 (LSB first), stop
        StringBuilder got = new StringBuilder();
        boolean ok = true;
        for (int i = 0; i < want.length; i++) {
            int lvl = tx.levelAt(start + i * bit + bit / 2);
            got.append(lvl);
            ok &= lvl == want[i];
        }
        check(ok, "UART 'A' (0x41) puts 0 10000010 1 on the wire (got " + got + ")");
        check(frames.size() == 1 && frames.get(0).label.contains("0x41"),
                "UART 'A' decodes back to 0x41 (" + (frames.isEmpty() ? "none" : frames.get(0).label) + ")");
    }

    static void roundTrips() throws Exception {
        Random rnd = new Random(1234);
        // UART 8N1 + 8E1
        for (String f : new String[]{"uart_8n1.json", "uart_8e1.json"}) {
            ProtocolDef d = builtin(f);
            StringBuilder tx = new StringBuilder();
            List<Long> sent = new ArrayList<Long>();
            for (int i = 0; i < 200; i++) {
                long v = rnd.nextInt(256);
                sent.add(v);
                tx.append("DATA=").append(v).append('\n');
            }
            List<Item> frames = run(d, tx.toString(), null);
            boolean ok = frames.size() == sent.size();
            for (int i = 0; ok && i < sent.size(); i++) {
                Item fi = field(frames.get(i), "DATA");
                ok = fi != null && fi.values.get("DATA").equals(sent.get(i)) && !frames.get(i).hasError();
            }
            check(ok, f + ": 200 random bytes survive encode -> wire -> decode");
        }
        // SPI: random lengths, both directions
        ProtocolDef spi = builtin("spi_mode0.json");
        boolean spiOk = true;
        for (int k = 0; k < 40 && spiOk; k++) {
            int n = 1 + rnd.nextInt(6);
            List<Long> mosi = new ArrayList<Long>();
            List<Long> miso = new ArrayList<Long>();
            StringBuilder a = new StringBuilder("MOSI=");
            StringBuilder b = new StringBuilder("MISO=");
            for (int i = 0; i < n; i++) {
                mosi.add((long) rnd.nextInt(256));
                miso.add((long) rnd.nextInt(256));
                a.append(i > 0 ? "," : "").append(mosi.get(i));
                b.append(i > 0 ? "," : "").append(miso.get(i));
            }
            List<Item> frames = run(spi, a + " " + b, null);
            List<Item> fields = new ArrayList<Item>();
            if (frames.size() == 1) {
                frames.get(0).collect(Item.Kind.FIELD, fields);
            }
            spiOk = frames.size() == 1 && fields.size() == n && !frames.get(0).hasError();
            for (int i = 0; spiOk && i < n; i++) {
                spiOk = fields.get(i).values.get("MOSI").equals(mosi.get(i))
                        && fields.get(i).values.get("MISO").equals(miso.get(i));
            }
            if (!spiOk) {
                System.out.println("  SPI case " + k + ": " + (frames.isEmpty() ? "no frames" : frames.get(0).label));
            }
        }
        check(spiOk, "SPI: 40 random transfers (1-6 bytes, full duplex) decode correctly");
        // I2C: random address and 0-5 data bytes
        ProtocolDef i2c = builtin("i2c_write.json");
        boolean i2cOk = true;
        for (int k = 0; k < 40 && i2cOk; k++) {
            int n = rnd.nextInt(6);
            long addr = rnd.nextInt(128);
            StringBuilder tx = new StringBuilder("ADDR=" + addr + " RW=0");
            List<Long> data = new ArrayList<Long>();
            for (int i = 0; i < n; i++) {
                data.add((long) rnd.nextInt(256));
                tx.append(i == 0 ? " DATA=" : ",").append(data.get(i));
            }
            List<Item> frames = run(i2c, tx.toString(), null);
            List<Item> fields = new ArrayList<Item>();
            if (frames.size() == 1) {
                frames.get(0).collect(Item.Kind.FIELD, fields);
            }
            // ADDR, RW, ACK, then (DATA, DACK) * n
            i2cOk = frames.size() == 1 && fields.size() == 3 + 2 * n && !frames.get(0).hasError()
                    && fields.get(0).values.get("ADDR") == addr;
            for (int i = 0; i2cOk && i < n; i++) {
                i2cOk = fields.get(3 + 2 * i).values.get("DATA").equals(data.get(i));
            }
            if (!i2cOk) {
                System.out.println("  I2C case " + k + " (" + tx + "): "
                        + (frames.isEmpty() ? "no frames" : frames.get(0).label));
            }
        }
        check(i2cOk, "I2C: 40 random writes (0-5 data bytes) decode correctly, STOP found every time");
        List<Item> two = run(i2c, "ADDR=0x20 DATA=1\nADDR=0x21 DATA=2,3", null);
        check(two.size() == 2, "I2C: two transactions in a row are both found");
    }

    static void faultTests() throws Exception {
        ProtocolDef i2c = builtin("i2c_write.json");
        List<Item> f = run(i2c, "ADDR=0x50 ACK=1", null);
        Item ack = field(f.get(0), "ACK");
        check(ack != null && ack.label.contains("NACK"), "I2C: slave not answering shows NACK ("
                + (ack == null ? "none" : ack.label) + ")");
        ProtocolDef e1 = builtin("uart_8e1.json");
        List<Item> p = run(e1, "DATA=0x41 PARITY=1", null);
        Item par = field(p.get(0), "PARITY");
        check(par != null && par.error != null, "UART 8E1: a deliberately wrong parity bit is caught ("
                + (par == null ? "none" : par.error) + ")");
        Transaction t = Transaction.parse(i2c, "ADDR=0x80");
        check(!t.errors.isEmpty(), "transaction: 0x80 does not fit a 7-bit address (" + t.errors + ")");
        t = Transaction.parse(i2c, "ADRR=5");
        check(!t.errors.isEmpty(), "transaction: unknown name is reported");
    }

    static void electricalTests() throws Exception {
        ProtocolDef i2c = builtin("i2c_write.json");
        String tx = "ADDR=0x20 DATA=0x55,0xAA,0x0F";
        Transaction t = Transaction.parse(i2c, tx);
        Simulation sim = Encoder.encode(i2c, t.frames);
        protocollab.engine.Analog.apply(sim, i2c.electrical);
        List<Item> ok = Decoder.decode(i2c, sim.receiverLines(), sim.endTime);
        check(ok.size() == 1 && !ok.get(0).hasError(),
                "I2C with a 4.7k pull-up and 200 pF at 100 kHz decodes correctly ("
                + (ok.isEmpty() ? "none" : ok.get(0).label) + ")");
        Signal sda = sim.line("SDA");
        long rise = sda.nextEdgeTo(0, 1, Long.MAX_VALUE);
        double v1 = sim.analog.get(i2c.lineIndex("SDA")).voltageAt(rise + 940);
        check(Math.abs(v1 - 3.3 * (1 - Math.exp(-1))) < 0.05,
                "open-drain rise follows the RC curve (63% of 3.3 V after one tau: " + String.format("%.2f", v1) + " V)");

        protocollab.model.ProtocolDef.Electrical weak = i2c.electrical.copy();
        weak.pullupOhms = 100000;
        weak.capacitancePf = 400;
        Simulation sim2 = Encoder.encode(i2c, t.frames);
        protocollab.engine.Analog.apply(sim2, weak);
        List<Item> bad = Decoder.decode(i2c, sim2.receiverLines(), sim2.endTime);
        boolean broken = bad.isEmpty() || bad.get(0).hasError()
                || !bad.get(0).label.equals(ok.get(0).label);
        check(broken, "a weak pull-up (100k, 400 pF) really breaks I2C at 100 kHz ("
                + (bad.isEmpty() ? "nothing decoded" : bad.get(0).label) + ")");

        ProtocolDef uart = builtin("uart_8n1.json");
        Simulation su = Encoder.encode(uart, Transaction.parse(uart, "text: Hello").frames);
        protocollab.engine.Analog.apply(su, uart.electrical);
        List<Item> fu = Decoder.decode(uart, su.receiverLines(), su.endTime);
        check(fu.size() == 5 && !fu.get(0).hasError(), "UART still decodes through the electrical model");
    }

    static void breakpointTests() throws Exception {
        ProtocolDef i2c = builtin("i2c_write.json");
        List<Item> fr = run(i2c, "ADDR=0x20 DATA=0x55,0xAA\nADDR=0x27 ACK=1", null);
        check(countHits(protocollab.engine.Breakpoint.nack(), fr) == 1, "breakpoint: any NACK hits exactly once");
        check(countHits(protocollab.engine.Breakpoint.fieldEquals("ADDR", 0x27), fr) == 1, "breakpoint: ADDR = 0x27 hits once");
        check(countHits(protocollab.engine.Breakpoint.fieldEquals("DATA", 0xAA), fr) == 1, "breakpoint: DATA = 0xAA hits once");
        check(countHits(protocollab.engine.Breakpoint.condition("STOP"), fr) == 2, "breakpoint: every STOP hits twice");
        check(countHits(protocollab.engine.Breakpoint.frame(2), fr) == 1, "breakpoint: start of frame 2 hits once");
        check(countHits(protocollab.engine.Breakpoint.anyError(), fr) == 0, "breakpoint: no errors in a clean run");
        protocollab.engine.Breakpoint p = protocollab.engine.Breakpoint.part(0, 3, "DATA");
        check(countHits(p, fr) == 1, "breakpoint: a specific part hits once");
        List<Item> again = run(i2c, "ADDR=0x20 DATA=0x55,0xAA\nADDR=0x27 ACK=1", null);
        check(countHits(p, again) == 1, "breakpoint: a part breakpoint still works after running again");
        p.enabled = false;
        check(countHits(p, fr) == 0, "breakpoint: a disabled breakpoint never hits");
        ProtocolDef e1 = builtin("uart_8e1.json");
        List<Item> pe = run(e1, "DATA='A'\nDATA='A' PARITY=1", null);
        check(countHits(protocollab.engine.Breakpoint.anyError(), pe) == 1, "breakpoint: any error stops at the wrong parity");
    }

    static int countHits(protocollab.engine.Breakpoint b, List<Item> frames) {
        int n = 0;
        for (Item f : frames) {
            for (Item c : f.children) {
                if (b.matches(c, frames)) {
                    n++;
                }
            }
        }
        return n;
    }

    static void frameTableTests() throws Exception {
        ProtocolDef i2c = builtin("i2c_write.json");
        String text = "ADDR=0x20 RW=0 DATA=0x55,0xAA   # comment\n\nADDR=0x27 ACK=1\n";
        List<Map<String, String>> rows = Transaction.rawFrames(i2c, text);
        check(rows.size() == 2 && "0x55,0xAA".equals(rows.get(0).get("DATA")),
                "frame table: text splits into rows (" + rows + ")");
        String back = Transaction.toText(rows, Transaction.names(i2c));
        List<Item> a = run(i2c, text, null);
        List<Item> b = run(i2c, back, null);
        check(a.size() == b.size() && a.get(0).label.equals(b.get(0).label) && a.get(1).label.equals(b.get(1).label),
                "frame table: rows written back as text send exactly the same frames");
        ProtocolDef uart = builtin("uart_8n1.json");
        List<Map<String, String>> hi = Transaction.rawFrames(uart, "text: Hi");
        check(hi.size() == 2 && "'H'".equals(hi.get(0).get("DATA")), "frame table: text: lines become one row per character");
        check(Transaction.checkCell(i2c, "ADDR", "0x80") != null && Transaction.checkCell(i2c, "ADDR", "0x7F") == null
                && Transaction.checkCell(i2c, "DATA", "0x1,zz") != null, "frame table: cells are checked (range and format)");
    }

    static List<Long> all(List<Item> frames, String name) {
        List<Long> out = new ArrayList<Long>();
        for (Item f : frames) {
            for (Item p : f.children) {
                Long v = p.values.get(name);
                if (p.kind == Item.Kind.FIELD && v != null) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    static void i2cBusTests() throws Exception {
        ProtocolDef bus = builtin("i2c_bus.json");
        check(bus != null, "i2c_bus.json loads (switch, choices, params, devices)");
        if (bus == null) {
            return;
        }
        List<Item> fr = decodeWith(bus, bus.example, bus.electrical);
        check(fr.size() == 2 && !fr.get(0).hasError() && !fr.get(1).hasError(),
                "I2C bus: write pointer + repeated START + read decodes cleanly (" + fr.size() + " frames)");
        check(fr.size() == 2 && "RESTART".equals(fr.get(0).children.get(fr.get(0).children.size() - 1).name),
                "I2C bus: the first segment ends with a repeated START, not a STOP");
        check(all(fr, "RDATA").equals(java.util.Arrays.asList((long) 'd', (long) 'i', (long) 'g', (long) 'i')),
                "I2C bus: the EEPROM returns its contents (" + all(fr, "RDATA") + ")");
        List<Long> mack = all(fr, "MACK");
        check(mack.equals(java.util.Arrays.asList(0L, 0L, 0L, 1L)),
                "I2C bus: the master ACKs each byte and NACKs the last (" + mack + ")");

        List<Item> wr = decodeWith(bus, "ADDR=0x50 RW=0 DATA=0x10,'H','i'\n"
                + "ADDR=0x50 RW=0 DATA=0x10 END=RESTART\nADDR=0x50 RW=1 READ=2", bus.electrical);
        check(all(wr, "RDATA").equals(java.util.Arrays.asList((long) 'H', (long) 'i')),
                "I2C bus: bytes written to the EEPROM read back the same (" + all(wr, "RDATA") + ")");
        List<Item> none = decodeWith(bus, "ADDR=0x33 RW=0 DATA=1", bus.electrical);
        Item ack = field(none.get(0), "ACK");
        check(ack != null && ack.label.contains("NACK"), "I2C bus: an address nobody has gets a real NACK, without typing ACK=1");
        List<Item> temp = decodeWith(bus, "ADDR=0x48 RW=0 DATA=0 END=RESTART\nADDR=0x48 RW=1 READ=2", bus.electrical);
        check(all(temp, "RDATA").equals(java.util.Arrays.asList(0x19L, 0x80L)),
                "I2C bus: the LM75 reports 25.5 C as 0x19 0x80 (" + all(temp, "RDATA") + ")");
        List<Item> port = decodeWith(bus, "ADDR=0x20 RW=0 DATA=0x5A\nADDR=0x20 RW=1 READ=1", bus.electrical);
        check(all(port, "RDATA").equals(java.util.Arrays.asList(0x5AL)),
                "I2C bus: the PCF8574 reads back the pins it was set to");
        Simulation s = Encoder.encode(bus, Transaction.parse(bus, bus.example).frames);
        check(s.devices != null && s.devices.log().size() >= 4 && s.devices.describe().contains("EEPROM at 0x50"),
                "I2C bus: the device log explains what each chip did");
        Random rnd = new Random(7);
        boolean ok = true;
        for (int k = 0; k < 30 && ok; k++) {
            int n = 1 + rnd.nextInt(4);
            int at = rnd.nextInt(200);
            StringBuilder data = new StringBuilder();
            List<Long> want = new ArrayList<Long>();
            for (int i = 0; i < n; i++) {
                long v = rnd.nextInt(256);
                want.add(v);
                data.append(',').append(v);
            }
            List<Item> r = decodeWith(bus, "ADDR=0x50 RW=0 DATA=" + at + data + "\n"
                    + "ADDR=0x50 RW=0 DATA=" + at + " END=RESTART\nADDR=0x50 RW=1 READ=" + n, bus.electrical);
            ok = r.size() == 3 && all(r, "RDATA").equals(want);
            for (Item f : r) {
                ok &= !f.hasError();
            }
            if (!ok) {
                System.out.println("  case " + k + ": " + all(r, "RDATA") + " want " + want);
            }
        }
        check(ok, "I2C bus: 30 random EEPROM write/read-back sessions match byte for byte");
        check(!Transaction.parse(bus, "ADDR=0x50 END=SOMETIMES").errors.isEmpty(),
                "I2C bus: END only accepts STOP or RESTART");
        check(!DefLoader.loadText(mini("{\"repeat\": \"r\", \"countFrom\": \"N\", \"steps\": [" + GOOD_FIELD + "]}")
                .replace("\"frame\":", "\"params\": {\"N\": {\"default\": 2}}, \"frame\":")).ok(),
                "a repeat counted by a param must say \"until\" (the decoder cannot see params)");
    }

    static void canTests() throws Exception {
        ProtocolDef can = builtin("can.json");
        check(can != null, "can.json loads (stuffing, CRC-15, extended/remote frames, transmitters)");
        if (can == null) {
            return;
        }
        Simulation s = Encoder.encode(can, Transaction.parse(can, can.example).frames);
        protocollab.engine.Analog.apply(s, can.electrical);
        List<Item> fr = Decoder.decode(can, s.receiverLines(), s.endTime);
        boolean clean = fr.size() == 3;
        for (Item f : fr) {
            clean &= !f.hasError();
        }
        check(clean, "CAN: the example decodes as 3 clean frames (" + fr.size() + ")");
        check(all(fr, "ID").equals(java.util.Arrays.asList(0x123L, 0x64L, 0x65L)),
                "CAN: arbitration - ID 0x64 beats 0x65, and the loser sends again afterwards (" + all(fr, "ID") + ")");
        check(s.arbitration.size() == 1 && s.arbitration.get(0).loser.equals("nodeA") && s.arbitration.get(0).winner.equals("nodeB"),
                "CAN: the loss is recorded: nodeA lost to nodeB");
        check(fr.size() > 0 && Long.valueOf(0x04B7).equals(field(fr.get(0), "CRC").values.get("CRC")),
                "CAN: CRC-15 of ID 0x123 [11 22] is 0x04B7 (checked against an independent implementation)");
        check(s.stuffBits == 6, "CAN: 6 stuff bits sent for these 3 frames (" + s.stuffBits + ")");
        // break one stuff bit on the wire: the receiver must notice
        List<Item> zeros = decodeWith(can, "ID=0 DLC=1 DATA=0", null);
        Item stuff = null;
        for (Item p : zeros.get(0).children) {
            for (Item b : p.children) {
                if (stuff == null && b.name.endsWith("[stuff]")) {
                    stuff = b;
                }
            }
        }
        check(stuff != null && stuff.error == null && stuff.caption.contains("Stuff bit"),
                "CAN: stuff bits show up as their own explained steps");
        if (stuff != null) {
            Simulation zs = Encoder.encode(can, Transaction.parse(can, "ID=0 DLC=1 DATA=0").frames);
            Signal orig = zs.lines.get(0);
            long a = stuff.t0;
            long b = stuff.t1;
            int prev = orig.levelAt(a - 1);
            // copy the wire, but make the stuff bit equal to the bits before it
            Signal fixed = new Signal("CAN", orig.levelAtIndex(0));
            for (int i = 1; i < orig.size(); i++) {
                long tm = orig.timeAt(i);
                if (tm < a) {
                    fixed.set(tm, orig.levelAtIndex(i));
                }
            }
            fixed.set(a, prev);
            fixed.set(b, orig.levelAt(b));
            for (int i = 1; i < orig.size(); i++) {
                long tm = orig.timeAt(i);
                if (tm > b) {
                    fixed.set(tm, orig.levelAtIndex(i));
                }
            }
            List<Signal> wire = new ArrayList<Signal>();
            wire.add(fixed);
            List<Item> bad = Decoder.decode(can, wire, zs.endTime);
            boolean caught = false;
            for (Item f : bad) {
                caught |= f.hasError();
            }
            check(caught, "CAN: a missing stuff bit (six equal bits) is caught as a stuff error");
        }
        List<Item> ext = decodeWith(can, "ID=0x1AB RTR=1 IDE=1 EID=0x2BCDE DLC=2 DATA=7,8", can.electrical);
        check(ext.size() == 1 && !ext.get(0).hasError() && Long.valueOf(0x2BCDE).equals(field(ext.get(0), "EID").values.get("EID"))
                && all(ext, "DATA").equals(java.util.Arrays.asList(7L, 8L)), "CAN: an extended 29-bit frame decodes");
        List<Item> rem = decodeWith(can, "ID=0x200 RTR=1 DLC=4", can.electrical);
        check(rem.size() == 1 && !rem.get(0).hasError() && all(rem, "DATA").isEmpty(),
                "CAN: a remote frame carries a DLC but no data bytes");
        List<Item> big = decodeWith(can, "ID=0x10 DLC=12 DATA=1,2,3", can.electrical);
        check(big.size() == 1 && all(big, "DATA").size() == 8 && !big.get(0).hasError(),
                "CAN: DLC 9-15 still means 8 data bytes");
        List<Item> nack = decodeWith(can, "ID=0x10 DLC=0 ACK=1", can.electrical);
        check(field(nack.get(0), "ACK").label.contains("NACK"), "CAN: no receiver means no ACK");
        Random rnd = new Random(42);
        boolean ok = true;
        for (int k = 0; k < 60 && ok; k++) {
            boolean extd = rnd.nextBoolean();
            long id = extd ? rnd.nextInt(1 << 11) : rnd.nextInt(1 << 11);
            long eid = rnd.nextInt(1 << 18);
            int n = rnd.nextInt(9);
            StringBuilder tx = new StringBuilder("ID=" + id + " DLC=" + n);
            if (extd) {
                tx.append(" IDE=1 RTR=1 EID=").append(eid);
            }
            List<Long> data = new ArrayList<Long>();
            for (int i = 0; i < n; i++) {
                data.add((long) rnd.nextInt(256));
                tx.append(i == 0 ? " DATA=" : ",").append(data.get(i));
            }
            List<Item> r = decodeWith(can, tx.toString(), can.electrical);
            ok = r.size() == 1 && !r.get(0).hasError() && all(r, "DATA").equals(data) && all(r, "ID").get(0) == id
                    && (!extd || field(r.get(0), "EID").values.get("EID") == eid);
            if (!ok) {
                System.out.println("  case " + k + " " + tx + " -> " + (r.isEmpty() ? "none" : r.get(0).label));
            }
        }
        check(ok, "CAN: 60 random standard/extended frames round-trip through stuffing, CRC and the electrical model");
    }

    static void stretchAndMultiMasterTests() throws Exception {
        ProtocolDef bus = builtin("i2c_bus.json");
        Simulation s = Encoder.encode(bus, Transaction.parse(bus, "ADDR=0x50 RW=0 DATA=0x00 END=RESTART STRETCH=150\n"
                + "ADDR=0x50 RW=1 READ=2 STRETCH=150").frames);
        protocollab.engine.Analog.apply(s, bus.electrical);
        List<Item> fr = Decoder.decode(bus, s.receiverLines(), s.endTime);
        boolean clean = fr.size() == 2;
        for (Item f : fr) {
            clean &= !f.hasError();
        }
        check(clean && all(fr, "RDATA").equals(java.util.Arrays.asList((long) 'd', (long) 'i')),
                "I2C: with 150 us clock stretching the transfer still decodes correctly");
        Signal scl = s.line("SCL");
        long longest = 0;
        for (int i = 0; i + 1 < scl.size(); i++) {
            if (scl.levelAtIndex(i) == 0) {
                longest = Math.max(longest, scl.timeAt(i + 1) - scl.timeAt(i));
            }
        }
        check(longest >= 150000, "I2C: the slave really holds SCL low for 150 us (" + longest / 1000 + " us)");
        boolean explained = false;
        for (Item f : fr) {
            for (Item p : f.children) {
                for (Item b : p.children) {
                    explained |= b.caption.contains("stretching");
                }
            }
        }
        check(explained, "I2C: the caption explains the stretched clock");
        List<Item> mm = decodeWith(bus, "ADDR=0x50 RW=0 DATA=1\nADDR=0x20 RW=0 DATA=0x5A FROM=master2 WITH=PREV", bus.electrical);
        Simulation ms = Encoder.encode(bus, Transaction.parse(bus, "ADDR=0x50 RW=0 DATA=1\nADDR=0x20 RW=0 DATA=0x5A FROM=master2 WITH=PREV").frames);
        boolean mclean = mm.size() == 2;
        for (Item f : mm) {
            mclean &= !f.hasError();
        }
        check(mclean && all(mm, "ADDR").equals(java.util.Arrays.asList(0x20L, 0x50L))
                && ms.arbitration.size() == 1 && ms.arbitration.get(0).winner.equals("master2"),
                "I2C: two masters start together; address 0x20 wins arbitration on SDA, 0x50 retries ("
                + all(mm, "ADDR") + ")");
        check(ms.devices.describe().contains("pins P7..P0 = 01011010"),
                "I2C: only the winning master's write reached the port expander first, then the retry went through");
    }

    /** Plays every lesson without a UI: each task must be solvable by "Show me" and not solved before. */
    static void lessonTests() throws Exception {
        List<String> errs = new ArrayList<String>();
        List<protocollab.learn.Lesson> lessons = protocollab.learn.LessonLoader.loadBuiltins(errs);
        for (String e : errs) {
            System.out.println("  " + e);
        }
        check(errs.isEmpty() && lessons.size() == protocollab.learn.LessonLoader.BUILTIN.length,
                "lessons: all " + lessons.size() + " lesson files load without problems");
        check(!protocollab.learn.LessonLoader.loadText("{\"formatVersion\": 1, \"id\": \"x\", \"title\": \"t\", "
                + "\"steps\": [{\"text\": \"a\", \"task\": {\"type\": \"quiz\", \"question\": \"q\", "
                + "\"options\": [\"a\", \"b\"], \"answer\": 5}}]}").ok(), "lessons: a quiz answer out of range is rejected");
        check(!protocollab.learn.LessonLoader.loadText("{\"formatVersion\": 1, \"id\": \"x\", \"title\": \"t\", "
                + "\"steps\": [{\"txet\": \"a\"}]}").ok(), "lessons: unknown names in a step are rejected");
        Map<String, Long> vars = new LinkedHashMap<String, Long>();
        vars.put("secret", 0x4BL);
        check(protocollab.learn.LessonPlayer.substitute("DATA=${secret} ${secret:hex} ${secret:char}", vars)
                .equals("DATA=75 0x4B 'K'"), "lessons: ${var} substitution in decimal, hex and char");
        for (protocollab.learn.Lesson les : lessons) {
            String proto = null;
            String send = null;
            protocollab.model.ProtocolDef.Electrical el = null;
            String hand = null; // hand script while the Send tab is in hand mode
            protocollab.engine.Faults fz = new protocollab.engine.Faults();
            Map<String, Long> v = new LinkedHashMap<String, Long>();
            for (Map.Entry<String, int[]> e : les.vars.entrySet()) {
                v.put(e.getKey(), (long) e.getValue()[0]);
            }
            boolean ok = true;
            String why = "";
            for (int si = 0; si < les.steps.size() && ok; si++) {
                protocollab.learn.Lesson.Step st = les.steps.get(si);
                ProtocolDef d = proto == null ? null : builtin(proto);
                if (st.setup != null) {
                    if (st.setup.protocol != null) {
                        proto = st.setup.protocol;
                        d = builtin(proto);
                        send = d.example;
                        el = d.electrical.copy();
                    }
                    if (st.setup.resetElectrical && d != null) {
                        el = d.electrical.copy();
                    }
                    if (st.setup.send != null) {
                        send = protocollab.learn.LessonPlayer.substitute(st.setup.send, v);
                    }
                    if (st.setup.protocol != null && hand != null) {
                        hand = ""; // a new protocol starts with an idle bus
                    }
                    if (st.setup.view != null) {
                        hand = "hand".equals(st.setup.view) ? (hand == null ? "" : hand) : null;
                    }
                    if (st.setup.hand != null) {
                        hand = protocollab.learn.LessonPlayer.substitute(st.setup.hand, v);
                    }
                    if (st.setup.clearFaults) {
                        fz.list.clear();
                    }
                    for (protocollab.learn.Lesson.FaultSpec fs : st.setup.faults) {
                        fz.list.add(fs.toFault(d));
                    }
                    if (st.setup.sampleNs != null) {
                        fz.sampleNs = st.setup.sampleNs;
                    }
                }
                protocollab.learn.Lesson.Task t = st.task;
                if (t == null || d == null) {
                    continue;
                }
                if (t.type == protocollab.learn.Lesson.TaskType.QUIZ) {
                    ok = t.answer >= 1 && t.answer <= t.options.size();
                    why = "quiz answer";
                } else if (t.type == protocollab.learn.Lesson.TaskType.REACH) {
                    List<Item> fr = decodeWith(d, send, el, hand, fz);
                    boolean found = false;
                    for (Item f : fr) {
                        for (Item part : f.children) {
                            found |= (t.frame == 0 || part.frame == t.frame - 1)
                                    && (t.field == null || t.field.equalsIgnoreCase(part.name))
                                    && (!t.nack || part.label.contains("NACK"));
                        }
                    }
                    ok = found;
                    why = "reach target not on the wire in step " + (si + 1);
                } else if (t.type == protocollab.learn.Lesson.TaskType.DECODED) {
                    List<Item> before = decodeWith(d, send, el, hand, fz);
                    if (protocollab.learn.LessonPlayer.checksHold(t.checks, before, v)) {
                        ok = false;
                        why = "step " + (si + 1) + " is already solved before the learner does anything";
                        break;
                    }
                    if (t.showPullup != null || t.showCapacitance != null) {
                        el = el.copy();
                        if (t.showPullup != null) {
                            el.pullupOhms = t.showPullup;
                        }
                        if (t.showCapacitance != null) {
                            el.capacitancePf = t.showCapacitance;
                        }
                    }
                    if (t.showSend != null) {
                        send = protocollab.learn.LessonPlayer.substitute(t.showSend, v);
                    }
                    if (t.showHand != null) {
                        hand = protocollab.learn.LessonPlayer.substitute(t.showHand, v);
                    }
                    if (t.showClearFaults) {
                        fz.list.clear();
                    }
                    for (protocollab.learn.Lesson.FaultSpec fs : t.showFaults) {
                        fz.list.add(fs.toFault(d));
                    }
                    if (t.showSampleNs != null) {
                        fz.sampleNs = t.showSampleNs;
                    }
                    ok = protocollab.learn.LessonPlayer.checksHold(t.checks, decodeWith(d, send, el, hand, fz), v);
                    why = "\"Show me\" does not solve step " + (si + 1);
                } else if (t.type == protocollab.learn.Lesson.TaskType.ANSWER) {
                    List<Item> fr = decodeWith(d, send, el, hand, fz);
                    Item df = fr.isEmpty() ? null : field(fr.get(0), "DATA");
                    ok = df != null && df.values.get("DATA").equals(
                            Long.valueOf(protocollab.learn.LessonPlayer.substitute(t.expect, v)));
                    why = "the answer does not match the waveform";
                }
            }
            check(ok, "lesson \"" + les.title + "\" plays through" + (ok ? "" : ": " + why));
        }
    }

    static List<Item> decodeWith(ProtocolDef d, String send, protocollab.model.ProtocolDef.Electrical el,
            String hand, protocollab.engine.Faults fz) throws Exception {
        if (hand != null) {
            protocollab.engine.HandWire hw = new protocollab.engine.HandWire(d);
            String err = hw.load(hand);
            if (err != null) {
                throw new IllegalStateException(err);
            }
            return protocollab.engine.Pipeline.process(hw.build(), el, fz.copy(), Decoder.NumberFormat.HEX);
        }
        Transaction t = Transaction.parse(d, send);
        if (!t.errors.isEmpty()) {
            throw new IllegalStateException(t.errors.toString());
        }
        return protocollab.engine.Pipeline.process(Encoder.encode(d, t.frames), el, fz.copy(), Decoder.NumberFormat.HEX);
    }

    static List<Item> decodeWith(ProtocolDef d, String send, protocollab.model.ProtocolDef.Electrical el) throws Exception {
        Transaction t = Transaction.parse(d, send);
        if (!t.errors.isEmpty()) {
            throw new IllegalStateException(t.errors.toString());
        }
        Simulation sim = Encoder.encode(d, t.frames);
        if (el != null) {
            protocollab.engine.Analog.apply(sim, el);
        }
        return Decoder.decode(d, sim.receiverLines(), sim.endTime);
    }

    // ------------------------------------------------------------ hands-on: faults, sampling, hand-drive

    static List<Item> runWith(ProtocolDef d, String tx, ProtocolDef.Electrical el, protocollab.engine.Faults f,
            Simulation[] out) throws Exception {
        Transaction t = Transaction.parse(d, tx);
        Simulation sim = Encoder.encode(d, t.frames);
        if (out != null) {
            out[0] = sim;
        }
        return protocollab.engine.Pipeline.process(sim, el, f, Decoder.NumberFormat.HEX);
    }

    static boolean anyError(List<Item> fr) {
        for (Item i : fr) {
            if (i.hasError()) {
                return true;
            }
        }
        return false;
    }

    static void handsOnTests() throws Exception {
        ProtocolDef uart = builtin("uart_8n1.json");
        ProtocolDef i2c = builtin("i2c_write.json");
        ProtocolDef spi = builtin("spi_mode0.json");
        protocollab.engine.Faults none = new protocollab.engine.Faults();
        List<Item> clean = runWith(uart, "DATA=0x55", null, none, null);
        check(clean.size() == 1 && !anyError(clean), "pipeline with no faults decodes like before");

        long bit = uart.bitTimeNs();
        // glitch in the middle of data bit 2 flips it
        protocollab.engine.Faults g = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault gl = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.GLITCH);
        gl.line = "TX";
        gl.at = bit + bit * 3 + bit / 2 - bit / 8;   // idle bit + start + d0,d1 -> middle of d2
        gl.width = bit / 4;
        g.list.add(gl);
        Simulation[] gs = new Simulation[1];
        List<Item> gfr = runWith(uart, "DATA=0x55", null, g, gs);
        Item gd = gfr.isEmpty() ? null : field(gfr.get(0), "DATA");
        check(gd != null && gd.values.get("DATA") == (0x55 ^ 0x04),
                "a glitch across a sample point flips that bit (0x55 -> " + (gd == null ? "?" : Long.toHexString(gd.values.get("DATA"))) + ")");
        check(gs[0].faultMarks.size() == 1, "the glitch is marked for the scope");

        // a glitch between sample points does nothing
        gl.at = bit + bit * 3 + bit - bit / 16;
        gl.width = bit / 16;
        List<Item> g2 = runWith(uart, "DATA=0x55", null, g, null);
        Item gd2 = g2.isEmpty() ? null : field(g2.get(0), "DATA");
        check(gd2 != null && gd2.values.get("DATA") == 0x55, "a short glitch between sample points is not seen");

        // receiver clock error: 3 % is fine, 8 % breaks UART
        protocollab.engine.Faults c3 = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault ce = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.CLOCK_ERROR);
        ce.amount = 3;
        c3.list.add(ce);
        List<Item> f3 = runWith(uart, "DATA=0x55\nDATA=0x0F", null, c3, null);
        check(f3.size() == 2 && !anyError(f3) && field(f3.get(1), "DATA").values.get("DATA") == 0x0F,
                "UART survives a 3 % receiver clock error");
        ce.amount = 8;
        List<Item> f8 = runWith(uart, "DATA=0x01\nDATA=0x80", null, c3, null);
        boolean wrong8 = anyError(f8) || f8.size() != 2 || field(f8.get(0), "DATA").values.get("DATA") != 0x01
                || field(f8.get(1), "DATA").values.get("DATA") != 0x80;
        check(wrong8, "UART breaks with an 8 % receiver clock error");
        boolean inTime = !f3.isEmpty() && f3.get(0).t1 <= Encoder.encode(uart, Transaction.parse(uart, "DATA=0x55\nDATA=0x0F").frames).endTime;
        check(inTime, "decoded times are put back on the wire's time axis");
        List<Item> spiClk = runWith(spi, "MOSI=0x5A MISO=0xA5", null, c3, null);
        check(!spiClk.isEmpty() && !anyError(spiClk), "a clocked bus (SPI) does not care about the receiver clock");

        // stuck SDA low: I2C cannot even START properly / no frame decodes cleanly
        protocollab.engine.Faults st = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault sk = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.STUCK);
        sk.line = "SDA";
        sk.level = 0;
        st.list.add(sk);
        List<Item> sfr = runWith(i2c, "ADDR=0x20 DATA=0x55", null, st, null);
        check(sfr.isEmpty() || anyError(sfr), "I2C with SDA stuck low does not decode cleanly");

        // missing pull-up: open-drain lines rise far too slowly
        protocollab.engine.Faults np = new protocollab.engine.Faults();
        np.list.add(new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.NO_PULLUP));
        Simulation[] ns = new Simulation[1];
        List<Item> nfr = runWith(i2c, "ADDR=0x20 DATA=0x55", null, np, ns);
        check(!ns[0].analog.isEmpty(), "a missing pull-up turns the electrical model on");
        check(nfr.isEmpty() || anyError(nfr), "I2C without a pull-up does not decode");
        List<Item> nu = runWith(uart, "DATA=0x55", null, np, null);
        check(nu.size() == 1 && !anyError(nu), "UART (push-pull) does not need a pull-up");

        // noise: many pulses break things, and the same seed gives the same result
        protocollab.engine.Faults nz = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault no = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.NOISE);
        no.line = "TX";
        no.amount = 40;
        no.width = bit / 3;
        nz.list.add(no);
        Simulation[] z1 = new Simulation[1];
        Simulation[] z2 = new Simulation[1];
        runWith(uart, "DATA=0x55\nDATA=0xAA", null, nz, z1);
        runWith(uart, "DATA=0x55\nDATA=0xAA", null, nz.copy(), z2);
        check(z1[0].lines.get(0).size() == z2[0].lines.get(0).size() && z1[0].lines.get(0).size() > 20,
                "noise is repeatable for the same seed");

        // logic analyzer sample rate
        protocollab.engine.Faults la = new protocollab.engine.Faults();
        la.sampleNs = 1000; // 1 MHz on 9600 baud: plenty
        List<Item> lfr = runWith(uart, "DATA=0x55", null, la, null);
        check(lfr.size() == 1 && !anyError(lfr) && field(lfr.get(0), "DATA").values.get("DATA") == 0x55,
                "UART decodes from a 1 MHz capture");
        la.sampleNs = 2000; // 500 kHz on 1 MHz SPI: too slow, clocks are lost
        List<Item> sfr2 = runWith(spi, "MOSI=0x5A MISO=0xA5", null, la, null);
        boolean spiWrong = sfr2.isEmpty() || anyError(sfr2) || field(sfr2.get(0), "BYTE") == null
                || field(sfr2.get(0), "BYTE").values.get("MOSI") != 0x5A;
        check(spiWrong, "SPI at 1 MHz is lost when captured at only 500 kHz");
        la.sampleNs = 50; // 20 MHz
        List<Item> sfr3 = runWith(spi, "MOSI=0x5A MISO=0xA5", null, la, null);
        check(!sfr3.isEmpty() && !anyError(sfr3) && field(sfr3.get(0), "BYTE").values.get("MOSI") == 0x5A,
                "SPI at 1 MHz decodes from a 20 MHz capture");

        // hand-drive: be the UART
        protocollab.engine.HandWire hw = new protocollab.engine.HandWire(uart);
        String err = hw.load("TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 |");
        check(err == null, "hand script loads" + (err == null ? "" : ": " + err));
        Simulation hs = hw.build();
        List<Item> hf = protocollab.engine.Pipeline.process(hs, null, null, Decoder.NumberFormat.HEX);
        check(hf.size() == 1 && !anyError(hf) && field(hf.get(0), "DATA").values.get("DATA") == 0x55,
                "a hand-driven UART frame decodes as 0x55");
        String sc = hw.script();
        protocollab.engine.HandWire hw2 = new protocollab.engine.HandWire(uart);
        hw2.load(sc);
        check(hw2.size() == hw.size() && hw2.toString().equals(hw.toString()), "hand script round-trips (" + sc + ")");
        check(hw.undo() && hw.size() == 12, "undo removes the slot being edited");
        check(hw.load("RX=1") != null && hw.load("TX=2") != null && hw.load("TX=1 |x") != null,
                "bad hand scripts are rejected with a message");
        // forgetting the stop bit: a framing error
        protocollab.engine.HandWire nostop = new protocollab.engine.HandWire(uart);
        nostop.load("TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 | TX=0 | TX=1 | TX=0 |2");
        List<Item> nf = protocollab.engine.Pipeline.process(nostop.build(), null, null, Decoder.NumberFormat.HEX);
        check(!nf.isEmpty() && anyError(nf), "a hand frame without its stop bit gives a framing error");

        // hand-drive I2C: START, address 0x20 write, ACK left high -> NACK
        protocollab.engine.HandWire h2 = new protocollab.engine.HandWire(i2c);
        StringBuilder s2 = new StringBuilder("SDA=0 | SCL=0 | ");
        int addrRw = 0x20 << 1;
        for (int b = 7; b >= 0; b--) {
            s2.append("SDA=").append((addrRw >> b) & 1).append(" | SCL=1 | SCL=0 | ");
        }
        s2.append("SDA=1 | SCL=1 | SCL=0 | SDA=0 | SCL=1 | SDA=1 |");
        String e2 = h2.load(s2.toString());
        List<Item> h2f = protocollab.engine.Pipeline.process(h2.build(), null, null, Decoder.NumberFormat.HEX);
        Item ad = h2f.isEmpty() ? null : field(h2f.get(0), "ADDR");
        Item ack = h2f.isEmpty() ? null : field(h2f.get(0), "ACK");
        check(e2 == null && ad != null && ad.values.get("ADDR") == 0x20 && ack != null && ack.values.get("ACK") == 1
                && !anyError(h2f), "a hand-driven I2C START + address + STOP decodes cleanly (0x20, NACK)");
        List<Item> h2a = protocollab.engine.Pipeline.process(h2.build(), i2c.electrical, null, Decoder.NumberFormat.HEX);
        Item ad2 = h2a.isEmpty() ? null : field(h2a.get(0), "ADDR");
        check(ad2 != null && ad2.values.get("ADDR") == 0x20, "the hand-driven I2C frame also decodes through the electrical model");
    }

    // ------------------------------------------------------------ CAN error frames and counters

    static protocollab.engine.Faults glitchAt(String line, long at, long width) {
        protocollab.engine.Faults f = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault g = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.GLITCH);
        g.line = line;
        g.at = at;
        g.width = width;
        f.list.add(g);
        return f;
    }

    static int countErrorFrames(List<Item> fr) {
        int n = 0;
        for (Item i : fr) {
            n += "Error frame".equals(i.name) ? 1 : 0;
        }
        return n;
    }

    static List<Item> goodFrames(List<Item> fr) {
        List<Item> g = new ArrayList<Item>();
        for (Item i : fr) {
            if (i.name.startsWith("Frame") && !i.hasError()) {
                g.add(i);
            }
        }
        return g;
    }

    static protocollab.engine.CanErrors.Node node(Simulation s, String n) {
        for (protocollab.engine.CanErrors.Node x : s.canNodes) {
            if (x.name.equals(n)) {
                return x;
            }
        }
        return null;
    }

    static void canErrorTests() throws Exception {
        ProtocolDef can = builtin("can.json");
        long bit = can.bitTimeNs();
        // 1. with a fault that never hits, the error model must give exactly the normal frames
        protocollab.engine.Faults never = glitchAt("CAN", 3_000_000_000L, 10);
        Random rnd = new Random(7);
        boolean same = true;
        String bad = "";
        for (int k = 0; k < 150 && same; k++) {
            StringBuilder tx = new StringBuilder();
            for (int f = 0; f < 3; f++) {
                int kind = rnd.nextInt(3);
                int n = rnd.nextInt(9);
                tx.append("ID=").append(rnd.nextInt(1 << 11)).append(" DLC=").append(n);
                if (kind == 1) {
                    tx.append(" IDE=1 RTR=1 EID=").append(rnd.nextInt(1 << 18));
                }
                if (kind == 2) {
                    tx.append(" RTR=1");
                } else {
                    for (int i = 0; i < n; i++) {
                        tx.append(i == 0 ? " DATA=" : ",").append(rnd.nextInt(256));
                    }
                }
                tx.append('\n');
            }
            List<Item> plain = runWith(can, tx.toString(), null, null, null);
            Simulation[] es = new Simulation[1];
            List<Item> withModel = runWith(can, tx.toString(), null, never.copy(), es);
            boolean eq = !es[0].canNodes.isEmpty() && plain.size() == withModel.size() && countErrorFrames(withModel) == 0;
            for (int i = 0; eq && i < plain.size(); i++) {
                eq = plain.get(i).label.equals(withModel.get(i).label) && !withModel.get(i).hasError();
            }
            if (!eq) {
                same = false;
                bad = tx.toString().replace('\n', '|') + " -> " + es[0].canLog;
            }
        }
        check(same, "CAN error model: 150 random runs (standard, extended, remote) give the normal frames when nothing goes wrong" + (same ? "" : ": " + bad));

        // 2. a glitch in the data field: one error frame, then the frame is sent again and arrives
        String two = "ID=0x123 DLC=2 DATA=0x11,0x22\nID=0x124 DLC=1 DATA=0x33";
        Simulation[] gs = new Simulation[1];
        List<Item> g = runWith(can, two, null, glitchAt("CAN", bit * 30 + bit / 4, bit / 2), gs);
        List<Item> good = goodFrames(g);
        check(countErrorFrames(g) == 1 && good.size() == 2 && field(good.get(0), "DATA") != null,
                "CAN: a glitch causes one error frame, then the frame is sent again (" + countErrorFrames(g) + " error frames, "
                + good.size() + " good)");
        protocollab.engine.CanErrors.Node a = node(gs[0], "nodeA");
        check(a != null && a.tec == 8 - 2 && node(gs[0], "receivers").rec == 0,
                "CAN: the sender's TEC went +8 for the error and -1 per good frame (TEC " + (a == null ? "?" : a.tec) + ")");
        Item ef = null;
        for (Item i : g) {
            if ("Error frame".equals(i.name)) {
                ef = i;
            }
        }
        check(ef != null && ef.children.size() >= 3 && ef.children.get(0).name.equals("ERROR FLAG")
                && ef.children.get(0).t1 - ef.children.get(0).t0 >= 6 * bit,
                "CAN: the error frame has a flag of at least 6 bits, a delimiter and intermission");

        // 3. nobody acknowledges: ACK errors until error passive, then the TEC stops rising
        Simulation[] ns = new Simulation[1];
        List<Item> na = runWith(can, "ID=0x10 DLC=1 DATA=0x55 ACK=1", null, null, ns);
        protocollab.engine.CanErrors.Node a2 = node(ns[0], "nodeA");
        check(a2 != null && a2.tec == 128 && a2.state() == 1 && countErrorFrames(na) >= 16,
                "CAN: without an ACK the sender goes error passive at TEC 128 and stays there (TEC "
                + (a2 == null ? "?" : a2.tec) + ", " + countErrorFrames(na) + " error frames)");

        // 4. a bus stuck dominant for 5 ms drives the sender to bus off; its next frame is not sent
        protocollab.engine.Faults st = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault sk = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.STUCK);
        sk.line = "CAN";
        sk.level = 0;
        sk.at = bit * 20;
        sk.width = 5_000_000;
        st.list.add(sk);
        Simulation[] ss = new Simulation[1];
        List<Item> sf = runWith(can, two, null, st, ss);
        protocollab.engine.CanErrors.Node a3 = node(ss[0], "nodeA");
        boolean wentOff = false;
        for (Item i : sf) {
            Long stt = i.values.get("STATE.nodeA");
            wentOff |= "Error frame".equals(i.name) && stt != null && stt == 2;
        }
        boolean recovered = false;
        for (String l : ss[0].canLog) {
            recovered |= l.contains("recovered from bus off");
        }
        check(a3 != null && wentOff && recovered && !a3.busOff && a3.tec <= 1 && goodFrames(sf).size() == 2,
                "CAN: a bus stuck dominant for 5 ms puts the sender in bus off; after 128 \u00D7 11 recessive bits it "
                + "recovers and sends both frames");
        // a dominant glitch in the intermission: overload frame, no error, no counter change
        Simulation[] os = new Simulation[1];
        Simulation[] plainS = new Simulation[1];
        runWith(can, two, null, null, plainS);
        long firstEnd = runWith(can, two, null, never.copy(), null).get(0).t1;
        List<Item> ov = runWith(can, two, null, glitchAt("CAN", firstEnd + bit / 4, bit / 2), os);
        int overloads = 0;
        for (Item i : ov) {
            overloads += "Overload frame".equals(i.name) ? 1 : 0;
        }
        check(overloads == 1 && countErrorFrames(ov) == 0 && goodFrames(ov).size() == 2 && node(os[0], "nodeA").tec == 0,
                "CAN: a dominant bit in the intermission gives an overload frame, without errors (" + overloads + " overload, "
                + countErrorFrames(ov) + " error frames)");

        // 5. a dominant glitch on a recessive ID bit is lost arbitration, not an error for the sender
        Simulation[] ls = new Simulation[1];
        // ID 0x7FF: the first ID bit (bit 2 on the bus: idle, SOF, ID10) is recessive
        List<Item> lf = runWith(can, "ID=0x7FF DLC=0", null, glitchAt("CAN", bit * 2 + bit / 4, bit / 2), ls);
        protocollab.engine.CanErrors.Node a4 = node(ls[0], "nodeA");
        boolean lostLogged = false;
        for (String l : ls[0].canLog) {
            lostLogged |= l.contains("lost arbitration");
        }
        check(lostLogged && a4 != null && a4.tec == 0 && goodFrames(lf).size() == 1,
                "CAN: a glitch in the ID makes the sender back off (lost arbitration), with no TEC penalty");

        // 6. hand mode on an I2C bus with chips: the chip at 0x50 answers the address with an ACK
        ProtocolDef bus = builtin("i2c_bus.json");
        protocollab.engine.HandWire hw = new protocollab.engine.HandWire(bus);
        StringBuilder sc = new StringBuilder("SDA=0 | SCL=0 | ");
        for (int b = 7; b >= 0; b--) {
            sc.append("SDA=").append(((0x50 << 1) >> b) & 1).append(" | SCL=1 | SCL=0 | ");
        }
        sc.append("SDA=1 | SCL=1 | SCL=0 | SDA=0 | SCL=1 | SDA=1 |");
        hw.load(sc.toString());
        List<Item> hf = protocollab.engine.Pipeline.process(hw.build(), null, null, Decoder.NumberFormat.HEX);
        Item hack = hf.isEmpty() ? null : field(hf.get(0), "ACK");
        check(hack != null && hack.values.get("ACK") == 0, "hand mode: a simulated chip at 0x50 ACKs its address");
        protocollab.engine.HandWire hw2 = new protocollab.engine.HandWire(bus);
        hw2.load(sc.toString().replace("SDA=1 | SCL=1 | SCL=0 | SDA=0 | SCL=1 | SDA=1 |", "").replaceFirst("SDA=1 \\| SCL=1", "SDA=0 | SCL=1")
                + "SDA=1 | SCL=1 | SCL=0 | SDA=0 | SCL=1 | SDA=1 |");
        List<Item> hf2 = protocollab.engine.Pipeline.process(hw2.build(), null, null, Decoder.NumberFormat.HEX);
        Item nack = hf2.isEmpty() ? null : field(hf2.get(0), "ACK");
        check(nack != null && nack.values.get("ACK") == 1, "hand mode: nobody answers address 0x10 (NACK)");

    }

    // ------------------------------------------------------------ SPI modes, Manchester, 1-Wire, WS2812

    static List<Long> longs(long... v) {
        List<Long> l = new ArrayList<Long>();
        for (long x : v) {
            l.add(x);
        }
        return l;
    }

    static void lineCodeTests() throws Exception {
        Random rnd = new Random(5);
        for (int m = 0; m <= 3; m++) {
            ProtocolDef spi = builtin("spi_mode" + m + ".json");
            boolean ok = true;
            for (int k = 0; k < 20 && ok; k++) {
                int n = 1 + rnd.nextInt(4);
                List<Long> mo = new ArrayList<Long>();
                List<Long> mi = new ArrayList<Long>();
                StringBuilder a = new StringBuilder("MOSI=");
                StringBuilder b = new StringBuilder(" MISO=");
                for (int i = 0; i < n; i++) {
                    mo.add((long) rnd.nextInt(256));
                    mi.add((long) rnd.nextInt(256));
                    a.append(i == 0 ? "" : ",").append(mo.get(i));
                    b.append(i == 0 ? "" : ",").append(mi.get(i));
                }
                List<Item> r = runWith(spi, a.toString() + b, spi.electrical, null, null);
                ok = r.size() == 1 && !r.get(0).hasError() && all(r, "MOSI").equals(mo) && all(r, "MISO").equals(mi);
            }
            Simulation[] s = new Simulation[1];
            runWith(spi, "MOSI=0xA5", null, null, s);
            Signal sck = s[0].line("SCK");
            int cpol = m >= 2 ? 1 : 0;
            // the first clock edge after CS falls: leading edge; CPHA=0 samples on it, CPHA=1 shifts data on it
            long csLow = s[0].line("CS").nextEdgeTo(0, 0, Long.MAX_VALUE);
            long lead = sck.nextEdgeTo(csLow, 1 - cpol, Long.MAX_VALUE);
            boolean idleOk = sck.levelAt(0) == cpol && sck.levelAt(s[0].endTime - 1) == cpol;
            check(ok && idleOk && lead > 0, "SPI mode " + m + ": clock idles " + cpol + ", 20 random transfers both ways round-trip");
        }

        ProtocolDef man = builtin("manchester.json");
        List<Item> mr = runWith(man, man.example, man.electrical, null, null);
        check(mr.size() == 1 && !mr.get(0).hasError() && all(mr, "DATA").equals(longs('H', 'i'))
                && all(mr, "PRE").equals(longs(0x55)), "Manchester: the example decodes (preamble, 'H', 'i', check byte)");
        // every bit has a mid-bit transition
        Simulation[] ms = new Simulation[1];
        runWith(man, "LEN=1 DATA=0x00", null, null, ms);
        long mb = man.bitTimeNs();
        Signal ml = ms[0].lines.get(0);
        check(ml.size() > 2 * 9, "Manchester: a byte of zeros still has an edge in every bit (" + (ml.size() - 1) + " edges)");
        // self-clocking: a 10 % clock error breaks UART but not Manchester
        protocollab.engine.Faults ce = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault c = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.CLOCK_ERROR);
        c.amount = 10;
        ce.list.add(c);
        List<Item> mc = runWith(man, "LEN=4 DATA=0x00,0xFF,0x0F,0x81", null, ce, null);
        check(mc.size() == 1 && !mc.get(0).hasError() && all(mc, "DATA").equals(longs(0x00, 0xFF, 0x0F, 0x81)),
                "Manchester keeps in step through a 10 % receiver clock error");
        List<Item> mg = runWith(man, "LEN=1 DATA=0x5A", null, glitchAt("LINE", mb * 12 + 3 * mb / 4 - mb / 16, mb / 8), null);
        check(!mg.isEmpty() && mg.get(0).hasError(), "Manchester: a glitch that removes a half-bit level is caught as a violation");

        ProtocolDef ow = builtin("onewire.json");
        List<Item> or = runWith(ow, "ROM=0xCC CMD=0xBE DATA=0x50,0x05,0x4B,0x46,0x7F,0xFF,0x0C,0x10,0x1C\nROM=0xCC CMD=0x44",
                ow.electrical, null, null);
        check(or.size() == 2 && !or.get(0).hasError() && !or.get(1).hasError()
                && all(or, "ROM").equals(longs(0xCC, 0xCC)) && all(or, "CMD").equals(longs(0xBE, 0x44))
                && all(or, "DATA").equals(longs(0x50, 0x05, 0x4B, 0x46, 0x7F, 0xFF, 0x0C, 0x10, 0x1C)),
                "1-Wire: reset, Skip ROM, Read Scratchpad with 9 bytes, then Convert T, through the electrical model");
        Simulation[] os = new Simulation[1];
        runWith(ow, "ROM=0xCC CMD=0xBE DATA=0x00", null, null, os);
        // in a read slot the master only makes the short pulse; the slave holds a 0 low
        long ob = ow.bitTimeNs();
        Signal masterDrive = os[0].drives[0][0];
        Signal slaveDrive = os[0].drives[1][0];
        long readSlot = -1;
        for (Item f : runWith(ow, "ROM=0xCC CMD=0xBE DATA=0x00", null, null, null)) {
            Item d = field(f, "DATA");
            readSlot = d == null ? -1 : d.children.get(0).t0;
        }
        check(readSlot > 0 && masterDrive.levelAt(readSlot + ob / 2) != 0 && slaveDrive.levelAt(readSlot + ob / 2) == 0,
                "1-Wire: in a read slot the master starts the slot and the device holds the line low for a 0");
        protocollab.engine.Faults np = new protocollab.engine.Faults();
        np.list.add(new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.NO_PULLUP));
        List<Item> onp = runWith(ow, "ROM=0xCC CMD=0x44", null, np, null);
        // Search ROM: three devices are found, one per pass, each with a valid CRC
        long[] roms = {0x83000004F2A63128L, 0x7B000004F2BB0628L, 0xC500000801B5C910L};
        List<Item> sr = runWith(ow, "SEARCH=0x83000004F2A63128,0x7B000004F2BB0628,0xC500000801B5C910", ow.electrical, null, null);
        java.util.Set<Long> found = new java.util.HashSet<Long>();
        boolean crcOk = true;
        for (Item f : sr) {
            for (Item fc : f.children) {
                if ("FOUND".equals(fc.name)) {
                    long v = fc.values.get("FOUND");
                    found.add(v);
                    crcOk &= protocollab.engine.Macros.crc8maxim(v, 7) == (int) (v >>> 56);
                }
            }
        }
        check(sr.size() == 3 && found.size() == 3 && found.contains(roms[0]) && found.contains(roms[1]) && found.contains(roms[2])
                && crcOk && !sr.get(0).hasError(), "1-Wire Search ROM finds all three devices, one per pass, with valid CRCs");
        // the first pass meets a discrepancy: a bit where BIT and CMP are both 0
        Item p0 = sr.get(0);
        List<Long> bits = new ArrayList<Long>();
        List<Long> cmps = new ArrayList<Long>();
        for (Item pc : p0.children) {
            if ("BIT".equals(pc.name)) {
                bits.add(pc.values.get("BIT"));
            } else if ("CMP".equals(pc.name)) {
                cmps.add(pc.values.get("CMP"));
            }
        }
        boolean disc = false;
        for (int i = 0; i < bits.size() && i < cmps.size(); i++) {
            disc |= bits.get(i) == 0 && cmps.get(i) == 0;
        }
        check(bits.size() == 64 && disc && !p0.label.contains("BIT="), "1-Wire search: 64 bit/complement/direction rounds, with a discrepancy, summed up as FOUND");
        List<Item> one = runWith(ow, "SEARCH=0x83000004F2A63128", null, null, null);
        check(one.size() == 1, "1-Wire search with one device takes one pass");
        Transaction badSearch = Transaction.parse(ow, "SEARCH=0xZZ");
        check(!badSearch.errors.isEmpty(), "a bad ROM code in SEARCH= is reported");
        check(onp.isEmpty() || onp.get(0).hasError(), "1-Wire without its pull-up does not work");

        ProtocolDef ws = builtin("ws2812.json");
        List<Item> wr = runWith(ws, ws.example, ws.electrical, null, null);
        check(wr.size() == 1 && !wr.get(0).hasError() && all(wr, "G").equals(longs(0, 255, 0))
                && all(wr, "R").equals(longs(255, 0, 0)) && all(wr, "B").equals(longs(0, 0, 255)),
                "WS2812: three LEDs (red, green, blue) decode from the pulse widths");
        Simulation[] wsim = new Simulation[1];
        runWith(ws, "G=0x80 R=0 B=0", null, null, wsim);
        Signal din = wsim[0].lines.get(0);
        long t1 = din.nextEdgeTo(0, 1, Long.MAX_VALUE);
        long hi1 = din.nextEdgeTo(t1, 0, Long.MAX_VALUE) - t1;
        long t2 = din.nextEdgeTo(t1 + 1, 1, Long.MAX_VALUE);
        long hi0 = din.nextEdgeTo(t2, 0, Long.MAX_VALUE) - t2;
        check(hi1 >= 750 && hi1 <= 900 && hi0 >= 350 && hi0 <= 450 && t2 - t1 >= 1250 && t2 - t1 <= 1275,
                "WS2812: a 1 is high ~0.8 us, a 0 ~0.4 us, every bit 1.25 us (" + hi1 + " / " + hi0 + " ns)");
        List<Item> wsl = runWith(ws, "G=1,2,3,4,5,6,7,8,9,10 R=0,0,0,0,0,0,0,0,0,0 B=255,255,255,255,255,255,255,255,255,255", null, null, null);
        check(wsl.size() == 1 && all(wsl, "G").size() == 10 && !wsl.get(0).hasError(), "WS2812: a strip of 10 LEDs");
        for (String f : new String[]{"spi_mode1.json", "manchester.json", "onewire.json", "ws2812.json"}) {
            ProtocolDef d = builtin(f);
            protocollab.engine.HandWire hw = new protocollab.engine.HandWire(d);
            check(hw.slotNs > 0 && hw.slotNs <= d.bitTimeNs(), "hand mode slot for " + f + " is " + hw.slotNs + " ns");
        }
    }

    // ------------------------------------------------------------ designer model (the window itself is tested by screenshots)

    static void designerTests() throws Exception {
        boolean same = true;
        String bad = "";
        for (String f : ProtocolLab.BUILTINS) {
            InputStream in = protocollab.Res.stream("/protocollab/defs/" + f);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                bo.write(buf, 0, n);
            }
            String text = JsonParser.decodeUtf8(bo.toByteArray());
            Object tree = protocollab.designer.DJson.from(JsonParser.parse(text));
            String out = protocollab.designer.DJson.write(tree, "// test").text;
            boolean eq = JsonWriter.write(JsonParser.parse(text)).equals(JsonWriter.write(JsonParser.parse(out)))
                    && DefLoader.loadText(out).ok();
            if (!eq) {
                same = false;
                bad = f;
            }
        }
        check(same, "designer: every built-in protocol survives the designer's JSON round trip unchanged" + (same ? "" : " (" + bad + ")"));
        protocollab.designer.DJson.Obj root = (protocollab.designer.DJson.Obj) protocollab.designer.DJson.from(
                JsonParser.parse(protocollab.designer.DesignerFrame.BLANK_TEXT));
        check(DefLoader.loadText(protocollab.designer.DJson.write(root, null).text).ok(), "designer: the New template is a valid protocol");
        // make a mistake in one step and check the problem points at that step
        java.util.List<Object> frame = root.list("frame", false);
        protocollab.designer.DJson.Obj field = (protocollab.designer.DJson.Obj) frame.get(1);
        field.set("width", new protocollab.designer.DJson.Num("99"));
        protocollab.designer.DJson.Written w = protocollab.designer.DJson.write(root, "// x");
        DefLoader.Result r = DefLoader.loadText(w.text);
        Problem p = r.problems.isEmpty() ? null : r.problems.get(0);
        check(!r.ok() && p != null && w.at(p.line) == field, "designer: a problem's line leads back to the step it is in");
        check(protocollab.designer.DJson.value("0x2A") instanceof String && protocollab.designer.DJson.value("12") instanceof protocollab.designer.DJson.Num
                && protocollab.designer.DJson.value("0.5") instanceof protocollab.designer.DJson.Num, "designer: typed values become numbers or text the loader understands");
    }

    // ------------------------------------------------------------ NEC infrared, LED strip

    static protocollab.engine.Faults glitchFree(double clockPct) {
        protocollab.engine.Faults f = new protocollab.engine.Faults();
        protocollab.engine.Faults.Fault c = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.CLOCK_ERROR);
        c.amount = clockPct;
        f.list.add(c);
        return f;
    }

    static void necTests() throws Exception {
        ProtocolDef nec = builtin("nec_ir.json");
        long u = nec.bitTimeNs();
        check(Math.abs(u - 562500) <= 1, "NEC: one unit is 562.5 us (" + u + " ns)");
        Simulation[] ns = new Simulation[1];
        List<Item> r = runWith(nec, nec.example, nec.electrical, null, ns);
        check(r.size() == 2 && !r.get(0).hasError() && !r.get(1).hasError()
                && all(r, "ADDR").equals(longs(0x00)) && all(r, "ADDR_INV").equals(longs(0xFF))
                && all(r, "CMD").equals(longs(0x45)) && all(r, "CMD_INV").equals(longs(0xBA))
                && r.get(1).label.contains("REPEAT"),
                "NEC: the example decodes (address 0x00, command 0x45 with their inverted copies, then a repeat code)");
        Signal out = ns[0].line("OUT");
        long lead = out.nextEdgeTo(0, 0, Long.MAX_VALUE);
        long leadEnd = out.nextEdgeTo(lead, 1, Long.MAX_VALUE);
        long firstMark = out.nextEdgeTo(leadEnd, 0, Long.MAX_VALUE);
        check(Math.abs(leadEnd - lead - 9_000_000) < 2000 && Math.abs(firstMark - leadEnd - 4_500_000) < 2000,
                "NEC: 9 ms leader burst and 4.5 ms space");
        // 0x45 LSB first: 1,0,1,0,0,0,1,0 -> the first command bit has a long space
        Item cmd = field(r.get(0), "CMD");
        Item b0 = cmd.children.get(0);
        check(b0.t1 - b0.t0 >= 2_200_000 && b0.t1 - b0.t0 <= 2_300_000 && cmd.children.get(1).t1 - cmd.children.get(1).t0 <= 1_200_000,
                "NEC: a 1 lasts 2.25 ms (burst + long space), a 0 1.125 ms");
        // the LED flashes at 38 kHz during the leader burst: about 9 ms * 38 kHz = 342 flashes
        Signal led = ns[0].line("LED");
        int edges = 0;
        for (int i = 0; i < led.size(); i++) {
            long t = led.timeAt(i);
            if (t >= lead && t < leadEnd) {
                edges++;
            }
        }
        check(edges >= 680 && edges <= 690 && led.levelAt(leadEnd + 1000) == 0, "NEC: the IR LED flashes at 38 kHz during bursts and is dark in the spaces (" + edges / 2 + " flashes in the leader)");
        List<Item> bad = runWith(nec, "ADDR=0x10 CMD=0x20 CMD_INV=0x00", null, null, null);
        check(!bad.isEmpty() && bad.get(0).hasError(), "NEC: a command whose inverted copy does not match is caught");
        List<Item> nr = runWith(nec, "KIND=1", null, null, null);
        check(nr.size() == 1 && nr.get(0).label.contains("REPEAT"), "NEC: KIND=1 (the choice's number) also sends a repeat code");
        protocollab.engine.HandWire hw = new protocollab.engine.HandWire(nec);
        check(hw.slotNs == u, "hand mode slot for NEC is one unit");
        // RC-5: Manchester at 36 kHz, 14 bits, toggle bit
        ProtocolDef rc5 = builtin("rc5_ir.json");
        Random rnd = new Random(11);
        boolean rcOk = true;
        for (int k = 0; k < 30 && rcOk; k++) {
            int ad = rnd.nextInt(32);
            int cm = rnd.nextInt(64);
            int tg = rnd.nextInt(2);
            List<Item> rr = runWith(rc5, "ADDR=" + ad + " CMD=" + cm + " T=" + tg, rc5.electrical, null, null);
            rcOk = rr.size() == 1 && !rr.get(0).hasError() && all(rr, "ADDR").equals(longs(ad)) && all(rr, "CMD").equals(longs(cm))
                    && all(rr, "T").equals(longs(tg));
        }
        check(rcOk, "RC-5: 30 random address/command/toggle messages decode");
        check(Math.abs(rc5.bitTimeNs() - 1_778_000) < 1000, "RC-5: one bit is 1.778 ms");
        List<Item> rcClk = runWith(rc5, "ADDR=5 CMD=33", null, glitchFree(10), null);
        check(rcClk.size() == 1 && !rcClk.get(0).hasError() && all(rcClk, "CMD").equals(longs(33)),
                "RC-5 (Manchester) still decodes with a 10 % receiver clock error");
        Simulation[] rs = new Simulation[1];
        runWith(rc5, "ADDR=0 CMD=0", null, null, rs);
        int rcEdges = 0;
        Signal rl = rs[0].line("LED");
        Signal ro = rs[0].line("OUT");
        long b1 = ro.nextEdgeTo(0, 0, Long.MAX_VALUE);
        long b1e = ro.nextEdgeTo(b1, 1, Long.MAX_VALUE);
        for (int i = 0; i < rl.size(); i++) {
            rcEdges += rl.timeAt(i) >= b1 && rl.timeAt(i) < b1e ? 1 : 0;
        }
        check(rcEdges >= 2 * 31 && rcEdges <= 2 * 33 + 2, "RC-5: a 889 us burst holds 32 flashes of the 36 kHz carrier (" + rcEdges / 2 + ")");
        // SIRC: pulse width, 40 kHz, command then address, LSB first
        ProtocolDef sirc = builtin("sirc_ir.json");
        boolean sOk = true;
        for (int k = 0; k < 30 && sOk; k++) {
            int cm = rnd.nextInt(128);
            int ad = rnd.nextInt(32);
            List<Item> sr = runWith(sirc, "CMD=" + cm + " ADDR=" + ad, sirc.electrical, null, null);
            sOk = sr.size() == 1 && !sr.get(0).hasError() && all(sr, "CMD").equals(longs(cm)) && all(sr, "ADDR").equals(longs(ad));
        }
        check(sOk, "Sony SIRC: 30 random command/address messages decode");
        Simulation[] ss = new Simulation[1];
        runWith(sirc, "CMD=1 ADDR=0", null, null, ss);
        Signal so = ss[0].line("OUT");
        long st = so.nextEdgeTo(0, 0, Long.MAX_VALUE);
        long stE = so.nextEdgeTo(st, 1, Long.MAX_VALUE);
        long bit0 = so.nextEdgeTo(stE, 0, Long.MAX_VALUE);
        long bit0e = so.nextEdgeTo(bit0, 1, Long.MAX_VALUE);
        long bit1 = so.nextEdgeTo(bit0e, 0, Long.MAX_VALUE);
        long bit1e = so.nextEdgeTo(bit1, 1, Long.MAX_VALUE);
        check(Math.abs(stE - st - 2_400_000) < 2000 && Math.abs(bit0 - stE - 600_000) < 2000
                && Math.abs(bit0e - bit0 - 1_200_000) < 2000 && Math.abs(bit1e - bit1 - 600_000) < 2000,
                "Sony SIRC: 2.4 ms start, 600 us gaps, a 1 is a 1.2 ms burst and a 0 a 600 us one");
        // LED strip reads the WS2812 colours
        ProtocolDef ws = builtin("ws2812.json");
        List<Item> wr = runWith(ws, ws.example, null, null, null);
        List<java.awt.Color> cols = new ArrayList<java.awt.Color>();
        for (Item f : wr) {
            protocollab.ui.LedStripAccess.collect(f, cols);
        }
        check(cols.size() == 3 && cols.get(0).equals(java.awt.Color.RED) && cols.get(1).equals(java.awt.Color.GREEN)
                && cols.get(2).equals(java.awt.Color.BLUE), "WS2812: the LED strip shows red, green, blue");
    }

    // ------------------------------------------------------------ USB full speed

    static void usbTests() throws Exception {
        ProtocolDef usb = builtin("usb_fs.json");
        Simulation[] us = new Simulation[1];
        List<Item> r = runWith(usb, usb.example, null, null, us);
        boolean clean = r.size() == 6;
        for (Item f : r) {
            clean &= !f.hasError();
        }
        check(clean, "USB: the GET_DESCRIPTOR example decodes as 6 clean packets (" + r.size() + ")");
        check(all(r, "CRC5").equals(longs(0x02, 0x02)), "USB: CRC-5 of address 0 endpoint 0 is 00010 (known value)");
        check(all(r, "CRC16").size() == 2 && all(r, "CRC16").get(0) == 0x94DD,
                "USB: CRC-16 of 80 06 00 01 00 00 40 00 is sent as DD 94 (known value; check value of the algorithm 0xB4C8 too)");
        check(Transaction.parse(usb, "PID=ACK").frames.get(0).get("PID").get(0) == 0x2, "USB: PID=ACK is understood by its name");
        // SYNC on the wire: KJKJKJKK = D+ 0 1 0 1 0 1 0 0
        long b = usb.bitTimeNs();
        long t0 = r.get(0).t0;
        StringBuilder sync = new StringBuilder();
        for (int k = 0; k < 8; k++) {
            sync.append(us[0].line("DP").levelAt(t0 + k * b + b / 2));
        }
        check(sync.toString().equals("01010100"), "USB: SYNC is KJKJKJKK on D+ (" + sync + ")");
        // D- is always the opposite of D+, except in the 2-bit SE0 of each end of packet
        Signal dp = us[0].line("DP");
        Signal dm = us[0].line("DM");
        long se0 = 0;
        long same = 0;
        for (long t = b / 2; t < us[0].endTime; t += b) {
            if (dp.levelAt(t) == dm.levelAt(t)) {
                same++;
                se0 += dp.levelAt(t) == 0 ? 1 : 0;
            }
        }
        check(same == se0 && se0 == 2 * 6, "USB: D- mirrors D+ except in the SE0 of each EOP (" + same + " bit times, 2 per packet)");
        // bit stuffing: 0xFF bytes need stuff bits and still decode
        Simulation[] fs = new Simulation[1];
        List<Item> ff = runWith(usb, "PID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=0xFF,0xFF,0xFF\nFROM=device PID=ACK", null, null, fs);
        check(fs[0].stuffBits >= 4 && ff.size() == 3 && !ff.get(1).hasError() && !ff.get(2).hasError() && all(ff, "DATA").equals(longs(0xFF, 0xFF, 0xFF)),
                "USB: three 0xFF bytes get " + fs[0].stuffBits + " stuff bits and decode back");
        // random data packets, 0..20 bytes, both directions
        Random rnd = new Random(21);
        boolean ok = true;
        for (int k = 0; k < 40 && ok; k++) {
            int n = rnd.nextInt(21);
            List<Long> d = new ArrayList<Long>();
            boolean dev = rnd.nextBoolean();
            StringBuilder tx = new StringBuilder(dev ? "PID=IN ADDR=2 ENDP=1\nFROM=device " : "PID=OUT ADDR=2 ENDP=1\n")
                    .append(rnd.nextBoolean() ? "PID=DATA0" : "PID=DATA1");
            for (int i = 0; i < n; i++) {
                d.add((long) rnd.nextInt(256));
                tx.append(i == 0 ? " DATA=" : ",").append(d.get(i));
            }
            tx.append(dev ? "\nPID=ACK" : "\nFROM=device PID=ACK");
            List<Item> rr = runWith(usb, tx.toString(), usb.electrical, null, null);
            ok = rr.size() == 3 && !rr.get(0).hasError() && !rr.get(1).hasError() && !rr.get(2).hasError() && all(rr, "DATA").equals(d);
            if (!ok) {
                System.out.println("  failed: " + tx);
            }
        }
        check(ok, "USB: 40 random data packets (0-20 bytes, host or device) decode through the electrical model");
        List<Item> tok = runWith(usb, "PID=OUT ADDR=0x15 ENDP=0xE", null, null, null);
        check(all(tok, "CRC5").equals(longs(0x1D)) && !tok.get(0).hasError(), "USB: CRC-5 of address 0x15 endpoint 0xE matches the USB CRC paper (10111 on the wire)");
        // transaction rules
        Simulation[] ts = new Simulation[1];
        runWith(usb, usb.example, null, null, ts);
        check(ts[0].ruleLog.size() == 2 && ts[0].ruleLog.get(0).contains("SETUP") && ts[0].ruleLog.get(0).contains("ACK from device")
                && ts[0].ruleLog.get(1).contains("ACK from host"),
                "USB rules: the example is two complete transactions (" + ts[0].ruleLog + ")");
        List<Item> lone = runWith(usb, "PID=ACK", null, null, null);
        check(lone.get(0).hasError(), "USB rules: a handshake without a transaction is an error");
        List<Item> s1 = runWith(usb, "PID=SETUP ADDR=0 ENDP=0\nPID=DATA1 DATA=1,2,3,4,5,6,7,8", null, null, null);
        check(s1.get(1).hasError() && s1.get(1).error.contains("DATA0"), "USB rules: the data of a SETUP must be DATA0");
        List<Item> dt = runWith(usb, "FROM=device PID=IN ADDR=1 ENDP=1", null, null, null);
        check(dt.get(0).hasError(), "USB rules: only the host sends tokens");
        Simulation[] tg = new Simulation[1];
        runWith(usb, "PID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=1\nFROM=device PID=ACK\nPID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=2\nFROM=device PID=ACK",
                null, null, tg);
        check(tg[0].ruleLog.size() == 2 && !tg[0].ruleLog.get(0).contains("toggle") && tg[0].ruleLog.get(1).contains("toggle should be DATA1"),
                "USB rules: the data toggle flips after an ACKed packet; a second DATA0 is noticed as a resend");
        Simulation[] nk = new Simulation[1];
        runWith(usb, "PID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=1\nFROM=device PID=NAK\nPID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=1\nFROM=device PID=ACK",
                null, null, nk);
        check(!nk[0].ruleLog.get(1).contains("toggle"), "USB rules: after a NAK the same DATA0 is sent again, correctly");
        List<Item> noHs = runWith(usb, "PID=IN ADDR=1 ENDP=1\nPID=SETUP ADDR=0 ENDP=0", null, null, null);
        boolean unfinished = false;
        Simulation[] nh = new Simulation[1];
        runWith(usb, "PID=IN ADDR=1 ENDP=1\nPID=SOF FRAMENO=5", null, null, nh);
        for (String l : nh[0].ruleLog) {
            unfinished |= l.contains("unfinished");
        }
        check(unfinished, "USB rules: a transaction without its handshake is reported as unfinished");
        // low speed, high speed, chirp
        for (String fname : new String[]{"usb_ls.json", "usb_hs.json", "usb_hs_chirp.json"}) {
            ProtocolDef d = builtin(fname);
            List<Item> ex = runWith(d, d.example, d.electrical, null, null);
            boolean ok2 = !ex.isEmpty();
            for (Item f : ex) {
                ok2 &= !f.hasError();
            }
            check(ok2, fname + ": the example decodes cleanly through the electrical model (" + ex.size() + " frames)");
        }
        ProtocolDef ls = builtin("usb_ls.json");
        Simulation[] lss = new Simulation[1];
        runWith(ls, "PID=ACK", null, null, lss);
        check(lss[0].line("DM").levelAt(0) == 1 && lss[0].line("DP").levelAt(0) == 0 && Math.abs(ls.bitTimeNs() - 667) <= 1,
                "USB low speed: idle J is D- high, one bit is 667 ns");
        ProtocolDef hs = builtin("usb_hs.json");
        Simulation[] hss = new Simulation[1];
        List<Item> hf = runWith(hs, "PID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=0xFF,0xFF,0x00\nFROM=device PID=ACK", null, null, hss);
        Signal hdp = hss[0].line("DP");
        Signal hdm = hss[0].line("DM");
        check(hdp.levelAt(0) == 0 && hdm.levelAt(0) == 0 && hdp.levelAt(hss[0].endTime - 1) == 0 && hdm.levelAt(hss[0].endTime - 1) == 0
                && !hf.get(1).hasError() && all(hf, "DATA").equals(longs(0xFF, 0xFF, 0x00)) && all(hf, "EOP").equals(longs(0xFE, 0xFE, 0xFE)),
                "USB high speed: SE0 idle, 32-bit SYNC, stuffed data, and the 01111111 end of packet");
        List<Item> hsBad = runWith(hs, "PID=IN ADDR=1 ENDP=1\nFROM=device PID=DATA1 DATA=1\nPID=NAK", null, null, null);
        check(hsBad.get(2).hasError(), "USB rules also apply at high speed (the host only answers ACK)");
        ProtocolDef ch = builtin("usb_hs_chirp.json");
        List<Item> cf = runWith(ch, "PAIRS=5", null, null, null);
        int ks = 0;
        for (Item c : cf.get(0).children) {
            ks += "HOSTK".equals(c.name) ? 1 : 0;
        }
        check(ks == 5, "USB chirp: the host's K-J pairs are counted (" + ks + ")");
        // a glitch in the data is caught by the CRC
        List<Item> g = runWith(usb, "PID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=0x12,0x34,0x56", null, null, null);
        long dStart = g.get(1).t0;
        List<Item> g2 = runWith(usb, "PID=OUT ADDR=1 ENDP=1\nPID=DATA0 DATA=0x12,0x34,0x56", null,
                glitchAt("DP", dStart + b * 22 + b / 4, b / 2), null);
        check(g2.size() >= 2 && g2.get(1).hasError(), "USB: a glitch on D+ inside the data is caught");
    }

    // ------------------------------------------------------------ signatures

    static void signatureTests() throws Exception {
        boolean allOk = true;
        String bad = "";
        for (String f : ProtocolLab.BUILTINS) {
            InputStream in = protocollab.Res.stream("/protocollab/defs/" + f);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                bo.write(buf, 0, n);
            }
            String text = JsonParser.decodeUtf8(bo.toByteArray());
            if (protocollab.model.Signature.check(text) != protocollab.model.Signature.State.OK) {
                allOk = false;
                bad += " " + f;
            }
        }
        check(allOk, "signature: every built-in definition is signed and unchanged" + (allOk ? "" : " (not:" + bad + ")"));
        String plain = "// my protocol\n{ \"formatVersion\": 1 }\n";
        check(protocollab.model.Signature.check(plain) == protocollab.model.Signature.State.UNSIGNED, "signature: a hand-written file is unsigned");
        String signed = protocollab.model.Signature.sign(plain);
        check(protocollab.model.Signature.check(signed) == protocollab.model.Signature.State.OK
                && signed.startsWith(protocollab.model.Signature.PREFIX) && signed.endsWith(plain),
                "signature: signing adds one line on top and the file checks out");
        check(protocollab.model.Signature.check(signed.replace("\n", "\r\n")) == protocollab.model.Signature.State.OK,
                "signature: Windows line ends do not count as a change");
        check(protocollab.model.Signature.check(signed.replace("\"formatVersion\": 1", "\"formatVersion\": 2"))
                == protocollab.model.Signature.State.MODIFIED, "signature: one changed character is noticed");
        check(protocollab.model.Signature.sign(signed).equals(signed), "signature: signing twice gives the same file");
        check(DefLoader.loadText(protocollab.model.Signature.sign(protocollab.designer.DesignerFrame.BLANK_TEXT)).ok(),
                "signature: a signed file still loads (the signature is a comment)");
    }

    static Item field(Item frame, String name) {
        List<Item> all = new ArrayList<Item>();
        frame.collect(Item.Kind.FIELD, all);
        for (Item i : all) {
            if (i.name.equals(name)) {
                return i;
            }
        }
        return null;
    }

    // ------------------------------------------------------------ recordings (import / export)

    static String summary(List<Item> l) {
        StringBuilder sb = new StringBuilder();
        for (Item i : l) {
            sb.append(i.label).append(i.hasError() ? "!" : "").append(" | ");
        }
        return sb.toString();
    }

    static List<Item> decodeCapture(ProtocolDef d, protocollab.io.Capture c) {
        protocollab.io.CaptureRun r = new protocollab.io.CaptureRun(c);
        return protocollab.engine.Pipeline.process(r.toSimulation(d), null, null, Decoder.NumberFormat.HEX);
    }

    static void captureTests() throws Exception {
        // every built-in protocol: its example, exported as VCD and as wire CSV, imports and decodes the same
        int same = 0;
        for (String f : ProtocolLab.BUILTINS) {
            ProtocolDef d = builtin(f);
            Simulation s = Encoder.encode(d, Transaction.parse(d, d.example).frames);
            String want = summary(protocollab.engine.Pipeline.process(s, null, null, Decoder.NumberFormat.HEX));
            String vcd = summary(decodeCapture(d, protocollab.io.CaptureReader.readText("x.vcd", protocollab.io.VcdWriter.toText(s), 0)));
            String csv = summary(decodeCapture(d, protocollab.io.CaptureReader.readText("x.csv", protocollab.io.CsvExport.wires(s), 0)));
            if (want.equals(vcd) && want.equals(csv)) {
                same++;
            } else {
                System.out.println("      " + f + "\n      want " + want + "\n      vcd  " + vcd + "\n      csv  " + csv);
            }
        }
        check(same == ProtocolLab.BUILTINS.length, "recordings: all " + ProtocolLab.BUILTINS.length
                + " built-in examples decode the same after VCD and CSV export and import");

        // VCD details: sigrok's one-line style, multi-character ids, a vector split into bits, x keeps the level, timescale
        String v = "$timescale 10 ns $end\n$scope module top $end\n$var wire 1 !! A $end\n$var wire 2 # BUS $end\n"
                + "$upscope $end\n$enddefinitions $end\n#0 1!! b10 #\n#5 0!! b01 #\n#7 x!!\n#9 1!!\n#12\n";
        protocollab.io.Capture c = protocollab.io.CaptureReader.readText("t.vcd", v, 0);
        protocollab.engine.Signal a = c.channel("A").signal;
        check(c.channels.size() == 3 && c.channel("BUS[1]") != null && c.channel("BUS[0]") != null
                && a.levelAt(0) == 1 && a.levelAt(50) == 0 && a.levelAt(80) == 0 && a.levelAt(90) == 1 && c.endNs == 120
                && c.channel("BUS[1]").signal.levelAt(0) == 1 && c.channel("BUS[1]").signal.levelAt(60) == 0,
                "recordings: VCD with sigrok-style lines, long ids, vectors, x and a 10 ns timescale");

        // CSV with no time column: needs a sample rate (from a comment, or given)
        String noTime = "D0,D1\n1,0\n1,0\n0,0\n0,1\n";
        boolean refused = false;
        try {
            protocollab.io.CaptureReader.readText("t.csv", noTime, 0);
        } catch (protocollab.io.CaptureReader.CaptureException e) {
            refused = e.getMessage().contains("no time column");
        }
        protocollab.io.Capture given = protocollab.io.CaptureReader.readText("t.csv", noTime, 1000);
        protocollab.io.Capture commented = protocollab.io.CaptureReader.readText("t.csv", "; Samplerate: 1 MHz\n" + noTime, 0);
        check(refused && given.channel("D0").signal.levelAt(1999) == 1 && given.channel("D0").signal.levelAt(2000) == 0
                && commented.sampleNs == 1000 && commented.endNs == 4000,
                "recordings: a CSV without a time column takes its sample rate from a comment or asks for it");

        // voltages become levels at the middle, with hysteresis against noise
        String volts = "Time [s],V\n0,0.1\n0.001,3.2\n0.002,1.70\n0.003,1.55\n0.004,0.2\n";
        protocollab.engine.Signal vs = protocollab.io.CaptureReader.readText("v.csv", volts, 0).channel("V").signal;
        check(vs.levelAt(0) == 0 && vs.levelAt(1500000) == 1 && vs.levelAt(3500000) == 1 && vs.levelAt(4000000) == 0,
                "recordings: an analog column is split at its middle, and small wobbles near it do not flip it");

        // the sample files in examples/captures, made by tools/make_sample_captures.py, each in a real tool's layout
        java.io.File dir = protocollab.Res.folder("examples/captures");
        if (dir != null) {
            String[][] t = {{"i2c_write_saleae_logic2.csv", "i2c_write.json", "ADDR=0x50, RW=0 write, ACK=0 ACK, DATA=0x00, DACK=0 ACK, DATA=0x41 'A', DACK=0 ACK | "},
                {"uart_9600_pulseview.csv", "uart_8n1.json", "DATA=0x48 'H' | DATA=0x69 'i' | DATA=0x21 '!' | DATA=0x0D | DATA=0x0A | "},
                {"spi_flash_id_pulseview.vcd", "spi_mode0.json", "MOSI=0x9F  MISO=0xFF, MOSI=0x00  MISO=0xEF, MOSI=0x00  MISO=0x40 '@', MOSI=0x00  MISO=0x18 | "},
                {"nec_ir_receiver_saleae_logic1.csv", "nec_ir.json", "ADDR=0x00, ADDR_INV=0xFF, CMD=0x45 'E', CMD_INV=0xBA | REPEAT | "}};
            for (String[] x : t) {
                String got = summary(decodeCapture(builtin(x[1]), protocollab.io.CaptureReader.read(new java.io.File(dir, x[0]), 0)));
                check(got.equals(x[2]), "recordings: sample " + x[0] + " decodes" + (got.equals(x[2]) ? "" : ": " + got));
            }
            List<Item> an = decodeCapture(builtin("uart_8n1.json"),
                    protocollab.io.CaptureReader.read(new java.io.File(dir, "uart_9600_analog_volts.csv"), 0));
            StringBuilder txt = new StringBuilder();
            for (Item i : an) {
                txt.append((char) (long) i.children.get(1).values.values().iterator().next());
            }
            check(txt.toString().equals("Hello from a real wire") && !summary(an).contains("!"),
                    "recordings: the noisy analog UART sample reads \"Hello from a real wire\"");
        } else {
            check(false, "recordings: examples/captures folder found");
        }

        // a recording at the wrong speed gets a hint with the measured rate; a clean decode gets none
        ProtocolDef uart = builtin("uart_8n1.json");
        double keep = uart.bitRate;
        uart.bitRate = 115200;
        Simulation fast = Encoder.encode(uart, Transaction.parse(uart, "text: Hello").frames);
        uart.bitRate = keep;
        protocollab.io.CaptureRun fr = new protocollab.io.CaptureRun(protocollab.io.CaptureReader.readText("f.vcd",
                protocollab.io.VcdWriter.toText(fast), 0));
        String hint = fr.rateWarning(uart, protocollab.engine.Pipeline.process(fr.toSimulation(uart), null, null, Decoder.NumberFormat.HEX));
        check(hint != null && hint.contains("115200") && hint.contains("9600"),
                "recordings: a 115200 bit/s recording decoded at 9600 gets a hint naming both rates");

        // channels are matched by name, by usual names (CLK -> SCK), and a carrier line is left for last
        protocollab.io.Capture spi = protocollab.io.CaptureReader.readText("s.csv",
                "Time [s],MISO,CLK,CS,MOSI\n0,1,0,1,0\n0.00001,0,1,0,1\n0.00002,1,0,1,0\n", 0);
        protocollab.io.CaptureRun sr = new protocollab.io.CaptureRun(spi);
        ProtocolDef s0 = builtin("spi_mode0.json");
        sr.fit(s0);
        boolean named = true;
        for (int i = 0; i < s0.lines.size(); i++) {
            String want = s0.lines.get(i).name.equals("SCK") ? "CLK" : s0.lines.get(i).name;
            named &= sr.channelName(i).equals(want);
        }
        protocollab.io.CaptureRun ir = new protocollab.io.CaptureRun(protocollab.io.CaptureReader.readText("i.csv",
                "Time [s],Channel 0\n0,1\n0.001,0\n0.002,1\n", 0));
        ProtocolDef nec = builtin("nec_ir.json");
        ir.fit(nec);
        check(named && ir.channelName(nec.lineIndex("OUT")).equals("Channel 0")
                && ir.channelFor[nec.lineIndex("LED")] == protocollab.io.CaptureRun.ALWAYS_LOW,
                "recordings: channels match lines by name and usual names; an IR recording lands on OUT, not the carrier");

        // exports: frames CSV has a row per frame and field; wire CSV starts with Saleae's header
        ProtocolDef i2c = builtin("i2c_write.json");
        Simulation is = Encoder.encode(i2c, Transaction.parse(i2c, "ADDR=0x20 DATA=0x55").frames);
        List<Item> fi = protocollab.engine.Pipeline.process(is, null, null, Decoder.NumberFormat.HEX);
        String fc = protocollab.io.CsvExport.frames(fi);
        String wc = protocollab.io.CsvExport.wires(is);
        check(fc.startsWith("Frame,Start [s],End [s],Kind,Name,Value,Values,Error") && fc.contains(",field,ADDR,ADDR=0x20,ADDR=32,")
                && wc.startsWith("Time [s],SCL,SDA\r\n0.000000000,1,1"),
                "exports: decoded frames CSV and Saleae-style wire CSV");
    }

    static void check(boolean ok, String what) {
        if (ok) {
            pass++;
            System.out.println("PASS  " + what);
        } else {
            fail++;
            System.out.println("FAIL  " + what);
        }
    }

    static Map<String, List<Long>> map() {
        return new LinkedHashMap<String, List<Long>>();
    }
}
