/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A lesson: a list of steps. Each step can set the app up, point at part of the
 * window, explain something, and give the learner a task that is checked from
 * what the decoder really saw.
 */
public final class Lesson {

    public String id;
    public String title;
    public String subtitle = "";
    public int xp = 100;
    public Badge badge;
    /** Timed lessons record a best time. */
    public boolean timed;
    /** Random values, e.g. "secret": a byte the learner must decode. */
    public final Map<String, int[]> vars = new LinkedHashMap<String, int[]>();
    public final List<Step> steps = new ArrayList<Step>();

    public static final class Badge {
        public String id;
        public String name;
        public String text = "";
    }

    public static final class Step {
        public String title = "";
        public String text = "";
        public Setup setup;
        /** Name of a part of the window to point at, e.g. "run", "scope", "table". */
        public String spotlight;
        public Task task;
    }

    /** Things the lesson does to the app when a step starts. */
    public static final class Setup {
        public String protocol;
        public String send;
        public boolean run;
        public String granularity;
        /** "start", "end", or a part to jump to. */
        public String stepTo;
        public String stepField;
        public int stepFrame;
        public final Map<String, Boolean> show = new LinkedHashMap<String, Boolean>();
        public boolean resetElectrical;
        public Double pullup;
        public Double capacitance;
        public Boolean hideDecoded;
        public boolean clearBreakpoints;
        public String tab;
        /** Hands-on: faults to add, whether to remove the old ones first, and the sample rate (0 = off). */
        public final List<FaultSpec> faults = new ArrayList<FaultSpec>();
        public boolean clearFaults;
        public Long sampleNs;
        /** "text", "frames" or "hand". */
        public String view;
        /** Hand-drive script to load. */
        public String hand;
    }

    /** A fault in a lesson file; times in bit times or microseconds. */
    public static final class FaultSpec {
        public protocollab.engine.Faults.Kind kind;
        public String line;
        public double at;
        public double width;
        public boolean inBits;
        public int level;
        public double amount;
        public long seed = 1;
        public boolean hidden;

        public protocollab.engine.Faults.Fault toFault(protocollab.model.ProtocolDef d) {
            protocollab.engine.Faults.Fault f = new protocollab.engine.Faults.Fault(kind);
            double unit = inBits ? d.bitTimeNs() : 1000.0;
            f.line = line;
            f.at = Math.round(at * unit);
            f.width = Math.round(width * unit);
            f.level = level;
            f.amount = amount;
            f.seed = seed;
            f.hidden = hidden;
            return f;
        }
    }

    public enum TaskType {
        /** Press a toolbar button. */
        PRESS,
        /** Step until a part is reached. */
        REACH,
        /** Run something that decodes a certain way. */
        DECODED,
        /** Multiple choice. */
        QUIZ,
        /** Type a value. */
        ANSWER
    }

    public static final class Task {
        public TaskType type;
        public String button;
        public String field;
        public int frame;
        public boolean nack;
        public final List<Check> checks = new ArrayList<Check>();
        public String question = "";
        public final List<String> options = new ArrayList<String>();
        public int answer;
        public String expect;
        public String explain = "";
        public String hint = "";
        /** For "Show me": text to put in the Send box and run. */
        public String showSend;
        /** For "Show me" on pull-up tasks. */
        public Double showPullup;
        public Double showCapacitance;
        public String showHand;
        public Long showSampleNs;
        public boolean showClearFaults;
        public final List<FaultSpec> showFaults = new ArrayList<FaultSpec>();
        public String doneText = "Nice!";
    }

    /** One condition on the decoded result. All checks of a task must hold. */
    public static final class Check {
        public Integer frames;
        public boolean noErrors;
        public boolean anyError;
        public boolean nack;
        public String field;
        public String equals;
        public int frame;
        /** CAN: at least this many error frames. */
        public Integer errorFrames;
        /** CAN: this node ends in this error state ("active", "passive", "busOff"). */
        public String node;
        public String state;
    }
}
