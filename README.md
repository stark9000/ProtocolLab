# Protocol Lab

**Design a serial protocol as data, then watch it on a stepping scope.**

Protocol Lab is a desktop app that shows what a protocol really looks like on the wire. Twenty protocols are built in (UART, I2C, SPI, CAN, USB, 1-Wire, infrared, LED strips and more). All of them are written in one plain JSON definition format, so you can design your own. It also decodes real recordings from a logic analyzer.

Java 8, Swing, no external libraries.

![UART on the scope](screenshots/01-uart-scope.png)

## What you can do

- **Step through the wire** bit by bit, field by field or frame by frame, with a table and a caption that explain every step.
- **Use 20 built-in protocols:** UART, SPI (modes 0-3), I2C, CAN, USB (low, full and high speed), 1-Wire, Manchester, WS2812, NEC, RC-5 and Sony SIRC.
- **Learn with 18 game-style lessons:** stars, badges and quick questions, from reading the scope to CAN errors and USB packets.
- **Be the transmitter** in Hand mode: flip the lines yourself, one slot at a time, and watch the decoder react.
- **Break things on purpose** with glitches, stuck lines, noise, a missing pull-up, clock errors and logic-analyzer sample rate.
- **Design your own protocol** in the built-in designer, with live decoding while you edit.
- **Import real recordings** (VCD and CSV from PulseView, Saleae Logic and others) and decode them.
- **Export** the waveform as VCD, wire levels or decoded frames as CSV, and the scope as PNG.

## Screenshots

### I2C with simulated chips
Reads and writes against a 24C02 EEPROM, a PCF8574 and an LM75, with ACK and NACK shading.

![I2C](screenshots/02-i2c-eeprom-read-write.png)

### CAN arbitration
Two nodes start together; the lower ID wins and the other one backs off.

![CAN](screenshots/03-can-arbitration.png)

### USB full speed
SYNC, PID, tokens, data packets with CRC, handshakes, NRZI coding and bit stuffing on D+ and D-.

![USB](screenshots/04-usb-full-speed.png)

### WS2812 LED strip
Pulse-width bits on one line, with the resulting LED colours shown under the scope.

![WS2812](screenshots/05-ws2812-led-strip.png)

### NEC infrared remote
The remote's 38 kHz LED and the receiver's output, with the repeat code.

![NEC](screenshots/06-nec-infrared.png)

### Lessons
Each lesson highlights the right part of the window and waits for you to do the step.

| Lesson | Lesson map |
|---|---|
| ![Lesson](screenshots/07-learn-lesson.png) | ![Lesson map](screenshots/08-learn-map.png) |

### Protocol designer
Edit a protocol as a tree and a form, and see it run on a small scope as you change it.

![Designer](screenshots/09-protocol-designer.png)

## Run it

You need Java 8 or newer.

**NetBeans:** File → Open Project → choose the `ProtocolLab` folder, then Run. The main class is `protocollab.ProtocolLab`.

**Command line:**

```
javac -encoding UTF-8 -d out $(find src -name '*.java')
for d in defs lessons icons; do mkdir -p out/protocollab/$d; cp -r src/protocollab/$d/. out/protocollab/$d/; done
java -cp out protocollab.ProtocolLab
```

## Quick start

1. Pick a protocol at the top left, for example **UART 8N1**.
2. In the **Send** tab, type a frame such as `DATA=0x41`, or `text: Hi!` for one frame per character.
3. Press **Run** (or Ctrl+Enter), then use the step buttons to walk through the wire.
4. Open the **Learn** tab for the lessons, or press **Import** to decode a recording from your own logic analyzer.

Sample recordings are in `examples/captures`, and a sample custom protocol is in `examples/my_packet_link.json`.

The full reference (definition format, lessons format, version notes) is in [DOCS.md](DOCS.md).

## Licence

Copyright 2026 Saliya Ruchiranga. Development sponsored by [digimetz](https://digimetz.com).

Licensed under the Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
