/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.Color;
import java.util.List;
import protocollab.engine.Item;

/** For the self-test: the strip's colour reading without a window. */
public final class LedStripAccess {

    private LedStripAccess() {
    }

    public static void collect(Item frame, List<Color> out) {
        LedStrip.collect(frame, out);
    }
}
