/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * Tiny synthesised sound effects (no sound files, no libraries).
 * Everything runs on a background thread and fails silently if there is no audio device.
 */
public final class Sound {

    private static volatile boolean enabled = true;

    private Sound() {
    }

    public static void setEnabled(boolean on) {
        enabled = on;
    }

    /** Two rising notes: task done. */
    public static void ding() {
        play(new double[]{880, 1318.5}, 90);
    }

    /** A low short note: wrong answer. */
    public static void buzz() {
        play(new double[]{196}, 160);
    }

    /** A rising arpeggio: lesson complete. */
    public static void fanfare() {
        play(new double[]{523.25, 659.25, 783.99, 1046.5}, 120);
    }

    private static void play(final double[] notes, final int ms) {
        if (!enabled) {
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    float rate = 22050f;
                    AudioFormat fmt = new AudioFormat(rate, 16, 1, true, false);
                    SourceDataLine line = AudioSystem.getSourceDataLine(fmt);
                    line.open(fmt);
                    line.start();
                    int n = (int) (rate * ms / 1000);
                    byte[] buf = new byte[n * 2];
                    for (double f : notes) {
                        for (int i = 0; i < n; i++) {
                            double env = Math.min(1, i / (rate * 0.005)) * Math.exp(-3.0 * i / n);
                            double v = Math.sin(2 * Math.PI * f * i / rate) * 0.6
                                    + Math.sin(4 * Math.PI * f * i / rate) * 0.15;
                            short s = (short) (v * env * 9000);
                            buf[2 * i] = (byte) s;
                            buf[2 * i + 1] = (byte) (s >> 8);
                        }
                        line.write(buf, 0, buf.length);
                    }
                    line.drain();
                    line.close();
                } catch (Throwable ignored) {
                    // no audio device or line busy: stay quiet
                }
            }
        }, "lesson-sound");
        t.setDaemon(true);
        t.start();
    }
}
