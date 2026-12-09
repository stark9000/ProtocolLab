/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import javax.swing.JScrollBar;

/**
 * A horizontal scroll bar under the scope. It shows which part of the run is on screen and lets
 * you move along it while zoomed in. It hides itself when the whole run fits.
 */
public final class ScopeScrollBar extends JScrollBar {

    private static final long serialVersionUID = 1L;
    /** The bar works in steps of this many ns, so long runs still fit in an int. */
    private long unit = 1;
    private boolean updating;

    public ScopeScrollBar(final ScopePanel scope) {
        super(HORIZONTAL);
        setUI(new DarkScrollBarUI());
        setPreferredSize(new java.awt.Dimension(100, 14));
        setToolTipText("Drag to move along the run (zoom with the mouse wheel on the scope)");
        setVisible(false);
        scope.addViewListener(new Runnable() {
            @Override
            public void run() {
                sync(scope);
            }
        });
        addAdjustmentListener(new AdjustmentListener() {
            @Override
            public void adjustmentValueChanged(AdjustmentEvent e) {
                if (!updating) {
                    scope.scrollTo(getValue() * unit);
                }
            }
        });
    }

    private void sync(ScopePanel scope) {
        long total = scope.totalTime();
        long span = scope.viewSpan();
        boolean need = total > 0 && span < total * 0.98;
        if (isVisible() != need) {
            setVisible(need);
            if (getParent() != null) {
                getParent().revalidate();
            }
        }
        if (!need) {
            return;
        }
        unit = Math.max(1, total / 1000000);
        int max = (int) (total / unit) + 1;
        int ext = (int) Math.max(1, Math.min(max, span / unit));
        int val = (int) Math.max(0, Math.min(max - ext, scope.viewStart() / unit));
        updating = true;
        setValues(val, ext, 0, max);
        setBlockIncrement(Math.max(1, ext * 9 / 10));
        setUnitIncrement(Math.max(1, ext / 20));
        updating = false;
    }
}
