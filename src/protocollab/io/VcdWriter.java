/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.io;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import protocollab.engine.Signal;
import protocollab.engine.Simulation;

/**
 * Writes the resolved lines as a VCD (Value Change Dump) file.
 * Open it in PulseView/sigrok or GTKWave to cross-check the waveform and
 * decode it with their independent I2C/SPI/UART decoders.
 */
public final class VcdWriter {

    private VcdWriter() {
    }

    public static void write(Simulation sim, File f) throws IOException {
        Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.US_ASCII);
        try {
            w.write(toText(sim));
        } finally {
            w.close();
        }
    }

    public static String toText(Simulation sim) {
        StringBuilder sb = new StringBuilder();
        sb.append("$comment Protocol Lab: ").append(ascii(sim.def.name)).append(" $end\n");
        sb.append("$timescale 1ns $end\n");
        sb.append("$scope module bus $end\n");
        List<Signal> lines = sim.lines;
        for (int i = 0; i < lines.size(); i++) {
            sb.append("$var wire 1 ").append(id(i)).append(' ').append(ascii(lines.get(i).name)).append(" $end\n");
        }
        sb.append("$upscope $end\n$enddefinitions $end\n");
        int[] idx = new int[lines.size()];
        sb.append("#0\n$dumpvars\n");
        for (int i = 0; i < lines.size(); i++) {
            sb.append(level(lines.get(i).levelAtIndex(0))).append(id(i)).append('\n');
            idx[i] = 1;
        }
        sb.append("$end\n");
        while (true) {
            long next = Long.MAX_VALUE;
            for (int i = 0; i < lines.size(); i++) {
                if (idx[i] < lines.get(i).size()) {
                    next = Math.min(next, lines.get(i).timeAt(idx[i]));
                }
            }
            if (next == Long.MAX_VALUE) {
                break;
            }
            sb.append('#').append(next).append('\n');
            for (int i = 0; i < lines.size(); i++) {
                Signal s = lines.get(i);
                if (idx[i] < s.size() && s.timeAt(idx[i]) == next) {
                    sb.append(level(s.levelAtIndex(idx[i]))).append(id(i)).append('\n');
                    idx[i]++;
                }
            }
        }
        sb.append('#').append(sim.endTime).append('\n');
        return sb.toString();
    }

    private static char level(int l) {
        return l == 0 ? '0' : l == 1 ? '1' : 'x';
    }

    private static String id(int i) {
        return String.valueOf((char) ('!' + i));
    }

    private static String ascii(String s) {
        return s.replaceAll("[^A-Za-z0-9_.-]", "_");
    }
}
