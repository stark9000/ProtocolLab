# Protocol Lab — 0.18.0

**Sponsored by [digimetz](https://digimetz.com)**

Design a serial protocol as data, then watch it on a stepping scope. Twenty protocols are built in (UART, I2C, SPI, CAN, USB, 1-Wire, infrared, LED strips and more), all written in the same definition format that anyone can use to design their own. It also decodes real recordings from a logic analyzer.

Java 8, Swing, no external libraries. NetBeans Ant project.

## Open and run

1. NetBeans → File → Open Project → choose the `ProtocolLab` folder.
   `nbproject/build-impl.xml` is not included on purpose: NetBeans regenerates it when the project is opened.
2. Run the project (main class `protocollab.ProtocolLab`).
3. Self-test with no UI: in the **Test Packages** node, open `protocollab/SelfTest.java` and right-click → Run File.
   It runs 243 checks and should finish with `0 failed`.
   GUI test: `protocollab/GuiSweep.java`, Run File (takes a few minutes; don't touch the mouse while it runs).
   Videos: `protocollab/AutoPlay.java` and `protocollab/PromoPlay.java` (see "Recording videos" below). The tests live in the `test` folder, so they are not in the
   built jar.
4. After editing a built-in definition by hand, run `test/protocollab/SignDefinitions.java` (Run File) to sign it again,
   or the app will report it as changed outside Protocol Lab.

## Look and icons

- Dark theme built on Swing's own **Metal** look and feel with a custom colour theme (`ui/Theme.java`). No Nimbus, no libraries.
  Also custom: slim scrollbars (`DarkScrollBarUI`) and flat toolbar buttons (`ToolButton`).
- Icons are PNG files in `src/protocollab/icons/` (16, 20, 24 and 32 px), plus `app_16`…`app_256` for the window and taskbar.
  `app.ico` (16–256 px) is in the project root, for wrapping the jar into an exe.
- All icons are drawn by `tools/IconGen.java` (plain Java2D). To change them, edit and run:
  `javac IconGen.java` then `java IconGen ../src/protocollab/icons ../app.ico`. You can also replace any PNG by hand.

## Real recordings, exports, licence, videos (0.18.0)

Versions now follow semantic versioning: this is 0.18.0, tagged `v0.18.0`. The version in the About dialog
(`ProtocolLab.VERSION`) must match the tag.

- **Import a recording** (toolbar **Import**): a file from a logic analyzer is decoded with the protocol you pick.
  The Send tab gets a **Recording** view that shows which recorded channel is which line. It matches channels by
  name, then by usual names (CLK for SCK, Channel 0 for an IR receiver's OUT...), then in order. You can change any
  of them, tie a line that was not recorded high or low, or tick **upside down** for an inverted line.
  - **VCD** files from PulseView/sigrok, Saleae, GTKWave and Verilog simulators, and Protocol Lab's own export:
    any timescale, multi-character ids, vectors (split into one channel per bit), and sigrok's one-line style.
  - **CSV** files with a time column (Saleae Logic 1 and 2, or Protocol Lab's own "wire levels" export).
  - **CSV** files without a time column (sigrok/PulseView), one row per sample. The sample rate is taken from the
    `; Samplerate:` comment, or the app asks for it.
  - **Voltage columns** (analog exports) become levels at the middle between the lowest and highest value, with a
    little hysteresis so noise does not flip them.
  - Faults and breakpoints work on recordings too. The electrical model is off for recordings, because the real
    edges are already in the file.
- **Real buses are less tidy than Protocol Lab's own waveforms**, so a recording is decoded with:
  - the clock rate measured from the recording, not the definition's `bitRate`. An SPI flash clocked at 250 kHz
    decodes with the 1 MHz SPI definition.
  - room for pauses between bytes, since a real master's program can be busy between bytes.
  - on clocked buses, data may change any time after the clock edge, as I2C data does soon after SCL falls.

  Protocol Lab's own runs and the lessons are decoded exactly as strictly as before.
- **Speed hint:** when a UART-style or Manchester recording does not decode and its pulses suggest another bit rate,
  the Recording view says so ("looks like about 115200 bit/s, but UART 8N1 is set to 9600").
- **Sample recordings** in `examples/captures`, each in a real tool's layout:
  - `i2c_write_saleae_logic2.csv`: a write to an EEPROM at 0x50 (Saleae Logic 2, starts at a negative time);
  - `uart_9600_pulseview.csv`: "Hi!" on the third of four channels (sigrok CSV, 1 MHz, no time column);
  - `spi_flash_id_pulseview.vcd`: the JEDEC ID read of a W25Q128 flash, which answers EF 40 18 (sigrok VCD);
  - `nec_ir_receiver_saleae_logic1.csv`: a remote's button and its repeat code at an IR receiver's output
    (Saleae Logic 1);
  - `uart_9600_analog_volts.csv`: "Hello from a real wire" recorded as noisy voltages.

  They are made by `tools/make_sample_captures.py` (signals made there, with timing jitter, not by Protocol Lab's
  encoder). For your own, a cheap 8-channel USB logic analyzer with PulseView records them.
- **Export** (toolbar **Export**, which replaces the VCD button):
  - waveform as VCD;
  - wire levels as CSV, one row per change in Saleae's layout (opens in a spreadsheet, and imports back);
  - decoded frames and fields as CSV;
  - the scope as a PNG, either as on screen or the whole run.
- **Licence:** Apache License 2.0 with a NOTICE that keeps the "Sponsored by digimetz" credit (see "Licence" at the
  end). The app is now called "Protocol Lab" (the sponsor is credited, not part of the name).
  - The About dialog (the app icon at the right of the toolbar) shows the version, the sponsor with a link,
    copyright and licence.
  - The status bar has a small "Sponsored by digimetz" link that opens it.
  - Every source file starts with the licence header.
  - `build.xml` copies LICENSE and NOTICE into the jar's META-INF.
- **Recording videos** (Test Packages, Run File; full screen by default, Esc stops; each keeps its own progress, so
  your stars are not touched):
  - `AutoPlay` plays the lessons like a person would. A drawn pointer reads each step, picks the right quiz
    answers, uses "Show me" for tasks and goes on to the next lesson. A start window asks for the first and last
    lesson, speed, full screen and sound. With arguments: `AutoPlay 1 18 1.0 full sound`.
  - `PromoPlay` is a promo video with big captions over real scenes: the hook, the scope stepping, the protocols,
    a lesson, the hand view, faults, the designer, a real recording, and an end card with the link and the
    sponsor. There is a full version (about 1.5 minutes) and a short one (about 45 seconds), or your own mix of
    scenes. The words are in `test/protocollab/promo.txt`: edit them freely (put the project's GitHub address in
    `end4` once it has one).
- The "Press |< then Step" hint shows the toolbar icons; the scope has a scroll bar when zoomed (from 0.17).

## GUI sweep, scope scroll bar (0.17)

- **GUI sweep** (`test/protocollab/GuiSweep.java`, Run File; it needs a screen). It opens the real windows at
  1366 x 768 and goes through everything a user can see:
  - every built-in protocol on every tab;
  - every lesson, step by step: a wrong answer first, then "Show me", up to the result screen;
  - the designer for CAN, USB, I2C bus, 1-Wire and NEC, with every item selected;
  - the fault dialog for each kind of fault, the chips dialog, and the "changed outside the app" warning.

  It checks every label, button, tab, tooltip, table cell, list, tree and lesson text for:
  - characters the font cannot draw;
  - leftover markup (`**`, `${`, `\u`) and `null`/`NaN`;
  - text cut off at the side or the bottom;
  - exceptions;
  - steps that "Show me" cannot solve.

  Screenshots, `index.html` and `report.txt` go to `build/gui-sweep/`. Fonts differ between Windows and Linux,
  so run it on Windows too.
- **What the sweep found, now fixed:**
  - Quiz answers, hints and the "done" text were cut off on the right. Swing's HTML draws `width:300px`
    about 1.3 times wider, so it no longer uses fixed widths: text wraps to the panel's real width.
  - The "Not quite" hint after a wrong answer was cut off at the bottom: the shake animation put the box
    back at its old place.
  - In lessons 12 and 13 at 768 px high, the Hand panel's **Next slot / Undo / Clear** buttons were off
    screen. The lesson card now fits its content, the Hand panel scrolls, and a long task box scrolls by itself.
  - The result screen's buttons were partly hidden.
  - After "Show me", the old "Not quite" stayed under a solved quiz. The explanation is no longer all bold.
  - The fault list used the characters ☑/☐, which Windows fonts often lack. It now draws a real check box.
- **Scope scroll bar:** when you zoom in, a scroll bar under the scope shows where you are and moves along the
  run. It hides when everything fits.
- The "Press |< then Step" hint now shows the toolbar icons themselves.

## Signatures, tests moved (0.16)

- **"Changed outside the app" warning.** Every definition Protocol Lab saves (the designer's Save, and the
  built-ins) starts with a line `// Protocol Lab signature: ...`: a SHA-256 hash of the rest of the file mixed
  with a key inside the app. When a file is opened or reloaded and the hash does not match, the app shows a
  warning, adds it to the Definition tab's problem list and marks the protocol "(changed outside the app)".
  The designer warns too, and saving from it signs the file again. A file without a signature (written by hand)
  only gets a quiet note. Windows/Unix line ends do not count as a change.
  This is tamper evidence, not security: the key ships with the app.
- **Tests moved to Test Packages**: `SelfTest` (and its helper `LedStripAccess`) are now in `test/`, plus the
  developer tool `SignDefinitions`. They keep their packages, so they still reach package-private code.

## USB low speed, high speed, chirp, and transaction rules (0.15)

- **USB low speed** (`usb_ls.json`, 1.5 Mbit/s): J and K swapped (idle J = D- high, the pull-up is on D-),
  at most 8 data bytes. Example: a mouse answering IN with NAK, then with a 4-byte report.
- **USB high speed** (`usb_hs.json`, 480 Mbit/s): SE0 idle, 400 mV swing, 32-bit SYNC, and the end of
  packet as NRZ 01111111 (an intentional stuff error) instead of SE0. Example: a flash drive with DATA0,
  ACK and NYET. Time is counted in whole nanoseconds, so a bit shows as 2 ns instead of 2.083 ns.
- **USB high speed handshake** (`usb_hs_chirp.json`): bus reset (10 ms SE0), the device's chirp K, the
  host's K-J chirp pairs (`PAIRS=`), then the high speed SE0 idle.
- **Transaction rules** (`"rules": "usb"`, on in all three packet definitions), checked after decoding,
  as a protocol analyzer does: SETUP then DATA0 (8 bytes) then ACK from the device; OUT then data from the host
  then the device's handshake; IN then data from the device and ACK from the host, or NAK/STALL. Only the host
  sends tokens, the host only answers ACK, a SETUP can't be NAKed, and the DATA0/DATA1 toggle per endpoint is
  followed (a repeated toggle is noted as a resend). Broken rules make the packet red; the About tab lists
  every transaction. Lesson 18 has a new step on the three speeds.
- Format: NRZI fields honour `"stuff": false` (the high speed EOP); `"rules": "usb"`; bit rates up to 1 GHz
  and supplies down to 0.1 V.

## USB full speed (0.14)

- **USB 1.1 full speed packets** (`usb_fs.json`, 12 Mbit/s) on D+ and D-: SYNC, PID with its inverted
  copy, tokens (SETUP / IN / OUT with address, endpoint, CRC-5; SOF with frame number), data packets
  (DATA0 / DATA1 with CRC-16), handshakes (ACK / NAK / STALL / NYET), and EOP (SE0 + J).
  NRZI coding and bit stuffing after six 1s. The host or the device can send (`FROM=device`).
  The example is the start of enumeration: GET_DESCRIPTOR and the first 8 bytes of the answer.
  Checked against known values: CRC-5 of address 0 / endpoint 0 (00010), of 0x15 / 0xE (10111 on the
  wire), CRC-16 of the GET_DESCRIPTOR request (DD 94); D- mirrors D+ except in SE0; 40 random data
  packets of 0 to 20 bytes through the electrical model. New lesson 18, **USB packets**.
- New in the definition format:
  - `"encoding": { "type": "nrzi", "minus": "DM", "stuffOnes": 6 }`: a 0 changes the line, a 1 keeps it;
    an optional opposite line; a 0 stuffed in after that many 1s.
  - A set step can set other lines at the same moment: `"with": { "DM": 0 }`.
  - A repeat with `"until"` can have a `"tail"`: bits that still come before the condition (USB: the CRC-16
    before EOP), so data of any length is followed by a check field.
  - `"compute": "crc5usb"` and `"crc16usb"` (over the bits in the order they were sent).
  - Values can be given by their meaning in the Send box: `PID=SETUP`, `PID=ACK`.
  The designer knows all of these.

## 1-Wire Search ROM, RC-5 and Sony SIRC (0.13)

- **1-Wire Search ROM**: write `SEARCH=` and the ROM codes of the devices on the bus, e.g.
  `SEARCH=0x83000004F2A63128,0x7B000004F2BB0628,0xC500000801B5C910`. The app plays the real search
  (Maxim AN187): reset, 0xF0, then 64 rounds of bit / complement (all remaining devices at once, wired-AND)
  / direction (master), one pass per device. Each pass is summed up as `FOUND=` (checked: CRC-8 valid,
  every device found). New step in lesson 16.
- **Philips RC-5** (`rc5_ir.json`): Manchester at 36 kHz, 1.778 ms bits, two start bits, toggle bit,
  5-bit address, 6-bit command. Still decodes with a 10 % clock error.
- **Sony SIRC** (`sirc_ir.json`): 2.4 ms start, then 600 µs gaps and bursts of 1.2 ms (1) or 600 µs (0);
  7-bit command and 5-bit address, LSB first, at 40 kHz. New step in lesson 17.
- New in the definition format: a repeat can `"join": { "field": "DIR", "as": "FOUND" }` its 1-bit values
  into one number; `"macros": { "SEARCH": "onewireSearch" }` adds a Send-box shorthand; an `"auto"` repeat
  may end a switch case (the step after the switch ends it).
- The decoder no longer checks the level of carrier lines (IR LEDs) between steps.
- **Running SelfTest (or any single file) from NetBeans** with *Run File* now works: that build does not
  copy the definitions, lessons and icons, so they are also looked up in the `src` folder.

## NEC infrared, LED strip, CAN overload frames and bus-off recovery (0.12)

- **NEC infrared remote control** (`nec_ir.json`). Two lines: the remote's **LED**, flashing at 38 kHz
  during bursts, and the receiver module's **OUT** (low during a burst), which is what the decoder reads.
  9 ms leader burst + 4.5 ms space, then address, inverted address, command, inverted command (LSB first),
  and an end burst. `KIND=REPEAT` sends the repeat code (9 ms + 2.25 ms + burst) a held button sends.
  The receiver checks the inverted copies. New lesson 17, **Remote control**.
- New in the definition format, for NEC and similar codes:
  - `"encoding": { "type": "pulseDistance", "active": 0, "mark": 1, "zero": 1, "one": 3 }`: every bit is
    a mark of fixed length followed by a space whose length is the bit (in bit times).
  - A line can be a **carrier** copy of another: `"carrier": { "of": "OUT", "hz": 38000, "when": 0 }`.
  - `"compute": "invert"`: the listed field with every bit flipped.
  - A condition choice's value (like `KIND`) can drive a `switch`, and can be given by name or number.
  - A frame without data fields is summed up by its conditions (REPEAT).
  The designer knows all of these.
- **WS2812 LED strip**: under the scope, the colours the LEDs show after the frame (any protocol with
  fields named R, G and B).
- **CAN overload frames**: a dominant bit in the first two intermission bits makes an overload frame
  (6 dominant + 8 recessive bits); no error, no counter change.
- **CAN bus-off recovery**: a bus-off node now waits for 128 × 11 recessive bits, then comes back error
  active with TEC and REC at 0 and sends its frames (shown as a BUS OFF span). Lesson checks for
  `"state": "passive"` or `"busOff"` count once the node got there.
- Hand mode: number keys now follow the switches shown (carrier lines have none).

## Protocol designer (0.11)

Build or change a protocol without writing JSON: press **Design** in the toolbar. The designer opens with
the protocol that is selected, or use **New** / **Start from...** (any built-in) / **Open**.

- **Left: the protocol as a tree** - general settings, roles, timing and encoding, electrical, lines,
  conditions (START, STOP...), the frame's steps (set, condition, field, repeat, switch with its cases,
  lanes of multi-line fields), params and simulated chips. **Add** offers what fits where you are
  (after the selected step, or inside a selected repeat or case); delete, move up/down and duplicate
  below the tree, also Delete and Alt+Up/Down.
- **Middle: a form for the selected item**, with a short explanation under every value. Lines, roles
  and conditions are picked from lists; meanings are written like `0 = ACK; 1 = NACK`. Renaming a
  condition renames the steps that use it.
- **Right: it runs while you edit.** Every change is checked by the same strict loader the app uses and,
  when it is valid, sent through the encoder and decoder into a small scope, using the example or your
  own *Try it with* text. Problems are listed at the bottom; click one to jump to the step it is about
  (steps with errors are red in the tree).
- **Undo / Redo** (Ctrl+Z / Ctrl+Y), **Save** (Ctrl+S) as a `.json` file, and **Use in Protocol Lab**
  loads it into the main window, ready to step through, use in lessons or break with faults.
- Files written by the designer are ordinary definitions; comments in a file you open are not kept.
- The scope now always fits its window's width (zoom inside it) instead of scrolling sideways.

## More protocols: SPI modes 1-3, Manchester, 1-Wire, WS2812 (0.10)

- **SPI modes 1, 2 and 3** next to mode 0. They differ only in the clock: where it rests (CPOL) and
  which edge reads the data (CPHA). Checked both ways with random transfers in every mode.
- **Manchester** (IEEE 802.3): every bit has a transition in its middle, up = 1, down = 0. The receiver
  lines up on that transition in every bit, so it survives a 10 % clock error that breaks a UART.
  A missing transition is reported as a Manchester violation. Frame: start, 0x55 preamble, length, data, XOR check.
- **1-Wire**: reset and presence pulse, then 70 µs time slots on one open-drain line. Write slots come from the
  master; in read slots the master makes a short pulse and the device stretches it for a 0 (red driver bars).
  The example reads a DS18B20 scratchpad (85.0 °C) and starts a conversion. Without the pull-up it fails.
- **WS2812 / NeoPixel**: 1.25 µs bits where a long high pulse (0.8 µs) is a 1 and a short one (0.4 µs) a 0;
  24 bits per LED in green-red-blue order, then a 55 µs reset. `G=0,255,0 R=255,0,0 B=0,0,255` is red, green, blue.
- New lesson 16, **Line codes**, walks through all four.
- Hand mode works with these too: a slot is half a bit for Manchester and an eighth of a bit for pulse codes.

Two new encodings in the definition format:
```jsonc
"encoding": { "type": "manchester", "convention": "ieee" | "thomas" }
"encoding": { "type": "pulse", "active": 1, "one": 0.64, "zero": 0.32, "sampleAt": 0.5,
              "slotBy": "master" }   // optional: this role starts every slot (1-Wire read slots)
```
`one` and `zero` are pulse lengths as a fraction of the bit time; `sampleAt` must lie between them.
A set step's `hold` may now be as short as 0.02 bit times.

## CAN error handling, and hand-mode polish (0.9)

- **CAN error frames.** When something can go wrong in a CAN run (a glitch, stuck line or noise on the bus,
  or a frame sent with `ACK=1` so nobody acknowledges it), the bus is simulated bit by bit with every
  node checking every bit:
  - The sender reads back each bit: **bit error**, or **ACK error** when nobody pulls the ACK slot dominant.
    A recessive bit read back as dominant inside the ID is **lost arbitration**, not an error: it backs off and listens.
  - The receivers check **stuffing**, the **CRC** and the fixed **form** bits, and pull the ACK slot dominant when the CRC is right.
  - The first node to see an error sends an **error flag** (6 dominant bits, or 6 recessive when error passive);
    then 8 delimiter bits, 3 intermission bits, and 8 more (suspend) for an error-passive sender. Then the frame
    is **sent again**. The destroyed attempt is decoded up to the flag and marked as destroyed.
  - **TEC/REC** counters: sender error +8, receiver error +1, +8 for every 8 dominant bits after a flag,
    good frame -1. **Error passive** from 128, **bus off** above 255: that node sends nothing more.
    An ACK error while error passive does not count (a lone node must not go bus off).
  - Error frames show as red ERROR FLAG boxes on the scope and as rows in the table. The status bar shows
    the counters; the About tab has the full story, error by error.
  - Checked: with a fault that never hits, 150 random runs give exactly the normal frames.
    Without faults and ACKs, nothing changes: arbitration works as before.
  - New definition key `"errors": "can"` (in `can.json`). Not modelled: overload frames, bus-off recovery,
    and the receiver clock error (CAN resynchronises on edges).
- **Hand mode polish:**
  - The scope keeps your zoom and scrolls along with the *now* slot. Until you zoom or pan it shows the whole wire.
  - On the I2C bus with chips (`i2c_bus.json`) the chips answer in hand mode: the chip at your address
    pulls SDA low for the ACK, and ACKs every byte you write to it.
  - On CAN, a hint says when the next slot must be a **stuff bit**, and which level it needs.
- New lesson 15, **Kill a node**: a glitch and its error frame, then no ACK (error passive), then a short
  circuit (bus off).

New lesson keys: checks `{ "errorFrames": 1 }` (at least this many) and `{ "node": "nodeA", "state": "active|passive|busOff" }`;
a decoded task's `show` can add `"faults": [ ... ]`.

## Hands-on mode: hand-drive, faults, logic analyzer (0.8)

- **Hand** view in the Send tab: you are the transmitter. One big switch per line (open-drain lines say
  *pull low* / *let go*), and **Next slot** moves time on. One slot is one bit time (half a bit on clocked
  buses, so a clock pulse is two slots); you can change it. The decoder reads your wire live, so a missing stop
  bit really gives a framing error and a START you made really starts a frame.
  - Keys: **1, 2, 3...** flip a line, **Space** = next slot, **Backspace** = undo. `×N` holds a level for N slots.
  - The **script** under the switches is the same wire as text, to copy, edit and load:
    `LINE=0` / `LINE=1` sets a line, `|` ends a slot (levels carry over), `|3` makes it three slots.
    ```
    TX=0 | TX=1 |2 TX=0 | TX=1 | TX=0 |2 TX=1 | TX=0 | TX=1 |      # UART 'K' = 0x4B
    ```
- **Faults** (Scope tab, the + button): glitch, stuck line, noise, missing pull-up, receiver clock error.
  They change the wire between the sender and the receiver and are marked in red on the scope.
  Click the box in front of a fault to switch it off; double-click to edit it.
  - A glitch only matters when it covers a sample point. A UART survives a 3 % clock error but not 8 %.
    SPI and I2C carry their own clock, so a receiver clock error does nothing to them.
  - No pull-up switches the electrical model on: open-drain lines then float up through leakage only.
- **Logic analyzer sample rate** (Scope tab): the decoder then works from what the analyzer captured,
  drawn as a dashed blue trace with sample ticks when zoomed in. Too slow, and clock pulses vanish: SPI at
  1 MHz fails at 500 kHz and is clean at 20 MHz. Type any rate, e.g. `6.5 MHz`.
- **Decoder change**: on clocked buses (I2C, SPI) a START/STOP step may now come a little later than the
  ideal grid, as long as it comes before the next clock edge that reads data. Hand-made and slow waveforms
  decode correctly; UART-style protocols still use their fixed bit grid.
- Three new lessons: **12 Be the UART**, **13 I2C by hand**, **14 Fault finder** (hidden faults to diagnose,
  then a logic analyzer that samples too slowly).

New lesson keys: in `setup`: `"view": "text|frames|hand"`, `"hand": "script"`, `"clearFaults": true`,
`"sampleRate": "500 kHz" | "off"`, `"faults": [ { "kind": "glitch|stuck|noise|noPullup|clockError", "line": "TX",
"atBit": 4.5, "widthBit": 0.25 (or "at"/"width" in µs), "level": 0, "amount": 8, "seed": 1, "hidden": true } ]`.
In a decoded task's `show`: `"hand"`, `"sampleRate"`, `"clearFaults"`. New spotlight targets: `hand`, `view:hand`,
`faults`, `sampler`. A hidden fault is not marked on the scope or named in the list: the learner has to find it.

## CAN, arbitration, clock stretching, chips window (0.7)

- New built-in **CAN bus**: standard (11-bit) and extended (29-bit) data frames, remote frames, DLC 0-8
  (9-15 still means 8), **bit stuffing** after 5 equal bits, **CRC-15** (checked against an independent implementation),
  ACK slot driven by the receivers, 7-bit EOF.
  - Stuff bits appear as purple **S** cells and as their own explained steps. A missing stuff bit is caught as a stuff error.
  - Electrical: 60 Ω termination and 100 pF, so edges are fast.
- **Arbitration** on any wired-AND bus. Mark a frame `WITH=PREV` to start it together with the one before, and pick its
  sender with `FROM=nodeB`. The transmitter that sends a 1 while the other sends a 0 lets go (orange marker on the scope),
  and its frame is sent again automatically once the bus is free:
  ```
  ID=0x65 DLC=1 DATA=0xAA
  ID=0x64 DLC=1 DATA=0xBB FROM=nodeB WITH=PREV    # 0x64 wins, then 0x65 goes
  ```
  The I2C bus has a second master too: `FROM=master2 WITH=PREV` (arbitration on SDA).
- **Clock stretching** on the I2C bus: `STRETCH=150` makes the slave hold SCL low for 150 µs before each data byte.
  The master waits, and the caption explains it.
- **Chips...** button (Send tab, I2C bus): add, remove or change the simulated chips (type, address, name, starting
  data such as EEPROM text, port pins or temperature). This changes the session only, not the file.
- The About tab and status bar report stuff bits and arbitration losses.
- New lesson 11, **CAN: the bus that never collides** (CRC, stuff bits, winning arbitration on purpose).

New definition keys: `"encoding": {"stuffAfter": 5}`, `"stuff": false` on a step (unstuffed tail), `"compute": "crc15can"`,
`"countMax": 8` on a repeat, `"transmitters": ["nodeA", "nodeB"]`, and `"stretch": "PARAM", "stretchBy": "slave"` on a field.

## I2C read, repeated START and simulated chips (0.6)

- New built-in **I2C bus (read & write)** with three chips that answer by themselves:
  24C02 EEPROM at 0x50 (preloaded with text), PCF8574 port expander at 0x20, LM75 temperature sensor at 0x48 (25.5 °C).
  A wrong address now gets a **real NACK**, without typing ACK=1, and the EEPROM returns what you wrote.
- Each Send line is one segment, ending with a STOP (default) or a repeated START:
  ```
  ADDR=0x50 RW=0 DATA=0x10,'H','i'          # write "Hi" at EEPROM address 0x10
  ADDR=0x50 RW=0 DATA=0x10 END=RESTART      # set the pointer, keep the bus
  ADDR=0x50 RW=1 READ=2                     # read 2 bytes; the master NACKs the last one
  ```
- The **About** tab lists the chips, logs what each one did during the run, and shows their state afterwards
  (EEPROM memory, port pins, temperature).
- New lesson 10, **I2C: reading from chips**.

### New definition features (all still plain JSON)

| Feature | Example |
|---|---|
| `switch`: steps chosen by an earlier field | `{"switch": "RW", "cases": {"0": [...write...], "1": [...read...]}, "else": [...]}` |
| A choice of conditions, picked in the Send box | `{"cond": ["STOP", "RESTART"], "name": "END"}` then `END=RESTART` |
| `followedBy`: a condition only counts if another follows | `"RESTART": {"followedBy": "START", "steps": [...]}` (tells Sr apart from a 1 bit) |
| `until`: a repeat stops before these conditions | `{"repeat": "read", "countFrom": "READ", "until": ["STOP", "RESTART"], ...}` |
| `params`: Send-box values that are not on the wire | `"params": {"READ": {"default": 1, "max": 256}}` |
| `last`: a lane value for the final pass of a repeat | `{"field": "MACK", ..., "default": 0, "last": 1}` (NACK after the last byte) |
| `devices`: simulated chips | `{"type": "eeprom24c02", "address": "0x50", "data": "text or [bytes]"}`; also `pcf8574`, `lm75` |

The chip models work with definitions that use the field names ADDR, RW, ACK, DATA, DACK and RDATA.

## Learn: game-style lessons (0.5)

- **Learn tab**: level and XP bar, badges, stars, and a lesson map. Each lesson unlocks the next.
- **11 lessons**: Reading the scope · UART: the letter A · Parity detective · Mystery byte (timed challenge with a random
  letter and the decoder switched off) · SPI: two ways at once · I2C: ACK and NACK · Pull-ups and rise time
  (break the bus, then fix it) · Bug hunting with breakpoints · Design your own protocol · I2C: reading from chips · CAN: the bus that never collides.
- **The player** docks above the tabs, so Send, Scope and the rest stay usable. It spotlights the right part of the
  window (the rest is dimmed, but clicks still go through), and waits for real actions:
  pressing a button, stepping to a part, or running something that decodes a certain way. Plus quizzes and typed answers.
- **Scoring**: 3 stars with no help; hints (−1), "Show me" (−2) and wrong answers (−1) lower it. XP = lesson XP × stars / 3;
  replays only pay for new stars. Timed lessons keep a best time. Finishing everything earns **Bus Hero**.
- **Feedback**: confetti, floating text, a "Lesson complete!" banner, synthesised sounds (switch off in the Learn tab).
- **Progress** is saved with Java Preferences (the registry on Windows). The reload button in the Learn tab resets it.

### Writing lessons

Lessons are JSON files in `src/protocollab/lessons/` (listed in `LessonLoader.BUILTIN`), checked as strictly as definitions.

```jsonc
{
  "formatVersion": 1, "id": "uart-letter-a", "title": "...", "subtitle": "...", "xp": 100, "timed": false,
  "badge": { "id": "first-byte", "name": "First Byte", "text": "..." },
  "vars": { "secret": { "min": 65, "max": 90 } },          // random per play: ${secret}, ${secret:hex}, ${secret:char}
  "steps": [ {
    "title": "...", "text": "**bold**, `code`, blank line = paragraph",
    "setup": { "protocol": "uart_8n1.json", "send": "DATA=${secret}", "run": true, "granularity": "bit",
               "step": "start" | "end" | { "field": "ACK", "frame": 1 },
               "show": { "voltages": true, "realEdges": true, "busShapes": false, "clockNumbers": true, "markers": true, "drivers": false },
               "electrical": { "reset": true, "pullup": 4700, "capacitance": 200 },
               "hideDecoded": false, "clearBreakpoints": true, "tab": "Send" },
    "spotlight": "run | step | back | first | last | play | continue | speed | granularity | send | scope | table | caption | protocol | tab:Scope ...",
    "task": { "type": "press", "button": "run" }
         // { "type": "reach", "field": "ACK", "frame": 1 }  or  { "type": "reach", "nack": true }
         // { "type": "decoded", "checks": [ { "field": "DATA", "equals": "0x5A" }, { "noErrors": true } ],
         //   "show": { "send": "DATA='Z'", "pullup": 2200, "capacitance": 200 } }
         // { "type": "quiz", "question": "...", "options": ["...", "..."], "answer": 1 }
         // { "type": "answer", "question": "...", "expect": "${secret}" }
         // all tasks: "hint", "explain", "done"
  } ]
}
```

The self-test plays every lesson headlessly. For each task it checks that "Show me" really solves it,
and that it isn't already solved before the learner does anything.

## Breakpoints and frame editor (0.4)

- **Breakpoints** (Breaks tab): any error, any NACK, field = value (e.g. `ADDR = 0x27`), a condition (START/STOP...),
  the start of frame N, a time, or one exact part. They match the decoded wire, so they fire on what really happened.
  - Play stops on a hit; the **continue** button (F8) runs to the next one.
  - **F9** toggles a breakpoint on the current step.
  - Right-click the scope or the table: break at this part, whenever this value appears, on every STOP, at this time.
  - Red dots mark breakpoints on the time axis and in the table. Untick to disable one without removing it.
  - While stepping by bit, a field breakpoint stops on the field's first bit.
- **Frame editor** (Send tab → Frames): one row per frame, one column per value. Add, duplicate, delete, move up/down.
  Bad cells turn red, with the reason in the tooltip. The table writes straight back to the text,
  so both views always send the same thing (comments are dropped when the table rewrites the text).

## Scope (0.3)

- **Electrical model**: each line is an RC circuit. Open-drain lines rise through the pull-up resistor; everything else
  goes through the driver's 50 Ω. Receivers read the line with thresholds (VIH/VIL) and hysteresis, and the decoder
  uses what the receiver reads. So a weak pull-up or too much capacitance really breaks the bus.
  Defaults come from the optional `"electrical"` block in each definition and can be changed live in the **Scope** tab.
- **Shows**: voltage scale with HI/LO and VIH/VIL lines, datasheet-style bit shapes (A6…A0, D7…D0),
  clock pulse numbers, dashed START/STOP boxes, green ACK / red NACK shading, and one trace per driver
  ("SDA from master" / "from slave") to see the wired-AND.
- **Measure**: right-click to place cursors A and B. The strip under the time axis shows Δt, 1/Δt, and the
  edges, high time and frequency of each line. Hover anywhere for level, voltage and who drives each line.
- **Numbers**: Hex, decimal, binary or ASCII.

```jsonc
"electrical": { "supply": 3.3, "pullup": 4700, "capacitance": 200, "driveOhms": 50, "vih": 0.7, "vil": 0.3 }
```

## Using it

- **Protocol**: pick a built-in, or use **Open definition...** to load your own `.json` file (try `examples/my_packet_link.json`).
- **Send** tab: one line per frame, e.g. `ADDR=0x20 DATA=0x55,0xAA`. Values can be `65`, `0x41`, `0b01000001` or `'A'`. `text: Hi` sends one frame per character. `#` starts a comment. Press **Run** (or Ctrl+Enter).
- **Stepping**: choose bit / field / frame, then use the start, back (Ctrl+Left), step (Ctrl+Right) and play buttons. The speed slider sets Play from 0.4 to 25 steps per second. The table highlights the current part. The caption explains each step. Click a block in the scope, or a row in the table, to jump to it.
- **Scope**: mouse wheel to zoom, drag to pan, double-click to fit. The bar under each line shows which role is driving it (blue = master, red = slave). White dots are the points where each bit is sampled.
- **Definition** tab: the file text and every problem found in it. Click a problem to jump to its line.
- **Export VCD...**: save the waveform, open it in PulseView, and check it with sigrok's own decoders.

## How it is built

```
protocollab/
  json/     hand-rolled strict JSON: line/column errors, // and /* */ comments,
            strict UTF-8, size + depth limits, duplicate keys rejected,
            deterministic writer
  model/    ProtocolDef (plain data), DefLoader (strict types, unknown names
            with "did you mean", collects all problems), Validator (references,
            ranges, roles)
  engine/   Encoder   - runs a definition, records what each role drives
            (bus)     - open-drain = wired-AND with pull-up; push-pull conflicts -> X
            Decoder   - reads ONLY the resolved lines, like a logic analyzer
            Faults, Pipeline - faults on the wire, electrical model, receiver
                        clock and sampling, then the decoder, in that order
            HandWire  - the hand-driven wire (slots + script), chips that ACK
            CanErrors - CAN error frames, TEC/REC, error passive, bus off
            Transaction - parses the Send box
  io/       VcdWriter
  ui/       MainFrame, ScopePanel
  designer/ DJson (editable JSON tree + writer that knows which line is which),
            Schema (what each part of a definition has), DesignerFrame (the window)
  learn/    lessons: Lesson model + loader, LessonPlayer, LearnPanel (map), Overlay (spotlight/confetti), Progress, Sound
  engine/I2cBus.java  simulated I2C chips (24C02, PCF8574, LM75)
  defs/     built-in definitions (uart_8n1, uart_8e1, spi_mode0-3, i2c_write, i2c_bus, can,
            manchester, onewire, ws2812, nec_ir, rc5_ir, sirc_ir, usb_ls, usb_fs, usb_hs, usb_hs_chirp,
            my_packet_link)
  lessons/  built-in lessons
```

The encoder and the decoder are deliberately independent. The decoder never sees what was intended, only the wire. That is why a wrong parity bit, a NACK or a bus conflict shows up as a real finding.

## Definition format (formatVersion 1)

```jsonc
{
  "formatVersion": 1,
  "name": "...", "description": "...", "example": "what the Send box starts with",
  "roles": ["master", "slave"],
  "lines": [ { "name": "SDA", "drive": "opendrain|pushpull", "idle": 1, "owner": "master", "color": "#FFD54F" } ],
  "timing": { "bitRate": 100000, "frameGap": 2 },          // frameGap in bit times
  "encoding": { "type": "nrz" }                            // UART style
           or { "type": "manchester" } / { "type": "pulse", ... }  (see 0.10 above)
           or { "type": "clocked", "clock": "SCL", "clockBy": "master",
                "sampleEdge": "rising|falling", "clockAfterBit": 0 },
  "conditions": { "START": { "caption": "...", "steps": [ set steps ] } },
  "frame": [ steps ]
}
```

Steps:

| Step | Keys |
|---|---|
| `set` | `"set": line, "to": 0/1, "hold": bit times, "by": role, "label", "caption"` |
| `cond` | `"cond": name` (a named group of set steps, such as START or STOP) |
| `field` | `"field": name, "width": 1-64, "order": "msb"/"lsb", "line", "by", "default"`, or `"lanes": [{name, line, by, default}]` for several lines at once (SPI); `"compute": "parityEven/parityOdd/sum8/xor8/crc8", "over": [fields]`; `"meaning": {"0": "ACK"}` |
| `repeat` | `"repeat": name, "count": N` or `"auto"` (must be followed by a cond) or `"countFrom": field`, `"steps": [...]` |

Rules the validator enforces: a frame must start by moving a line away from its idle level, so the decoder can find each frame; open-drain lines idle high; references must point to things defined earlier; there are limits on sizes and counts so a file cannot hang the app.

## Still to do

Nothing planned right now.

## Licence

Copyright 2026 Saliya Ruchiranga. Development sponsored by **digimetz** (https://digimetz.com).

Licensed under the Apache License, Version 2.0. You may use, change and share it, also in your own products.
Anything you distribute that is based on it must:
- include the LICENSE;
- keep the NOTICE text, including the line "Sponsored by digimetz" (in a NOTICE file, the documentation, or the
  About / credits screen);
- keep the header at the top of each source file;
- say in the files you changed that you changed them.

"digimetz" is a trade name of its owner. The licence gives no right to use it beyond saying where the work comes from;
modified versions must not suggest that digimetz made or endorses them.
