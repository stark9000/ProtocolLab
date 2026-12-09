/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.awt.Rectangle;
import java.util.List;
import java.util.Map;
import protocollab.engine.Item;
import protocollab.model.ProtocolDef;

/** What a lesson can ask of the main window. Implemented by MainFrame. */
public interface LessonHost {

    /** Things happening in the app that a task may be waiting for. */
    interface Events {
        void decoded(List<Item> frames);

        void stepped(Item step, Item part);

        void pressed(String button);
    }

    void addLessonEvents(Events e);

    /** Applies a step's setup; calls done once any run it started has finished decoding. */
    void applySetup(Lesson.Setup s, Map<String, Long> vars, Runnable done);

    /** Bounds of a named part of the window, in root-pane coordinates, or null. */
    Rectangle targetBounds(String name);

    List<Item> decodedFrames();

    ProtocolDef currentDefinition();

    /** "Show me" helpers. */
    void pressButton(String id);

    void goToPart(String field, int frame, boolean nack);

    void sendAndRun(String text);

    void setPullup(Double ohms, Double capacitancePf);

    /** "Show me" for hands-on tasks: load a hand script, set the sample rate, remove faults; then run. */
    void showHandsOn(String handScript, Long sampleNs, boolean clearFaults, List<Lesson.FaultSpec> addFaults);

    /** Called when a lesson closes, to undo lesson-only modes such as hidden decoding. */
    void lessonClosed();

    /** Shows or hides the docked lesson player. */
    void showPlayer(boolean show);
}
