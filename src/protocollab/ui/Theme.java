/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Image;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;

/**
 * Dark theme built on Swing's own Metal look and feel (no Nimbus, no libraries).
 * Metal reads all of its colours from a MetalTheme; the rest is filled in with
 * UIManager defaults and two small custom UIs (scrollbars, toolbar buttons).
 */
public final class Theme {

    // ------------------------------------------------------------ palette

    public static final Color BG = new Color(0x1B1E23);       // scope, editors
    public static final Color PANEL = new Color(0x22262D);    // window background
    public static final Color RAISED = new Color(0x2B3038);   // buttons, headers, tabs
    public static final Color HOVER = new Color(0x363C46);
    public static final Color PRESSED = new Color(0x414854);
    public static final Color BORDER = new Color(0x3A414B);
    public static final Color TEXT = new Color(0xD7DCE2);
    public static final Color TEXT_DIM = new Color(0x8B949E);
    public static final Color ACCENT = new Color(0xFFD54F);   // the scope cursor yellow
    public static final Color SELECT = new Color(0x3D4A5C);
    public static final Color ERROR = new Color(0xFF6B6B);
    public static final Color WARN = new Color(0xFFB74D);
    public static final Color OK = new Color(0x4CC38A);

    private Theme() {
    }

    /** Installs the dark theme. Call before creating any window. */
    public static void install() {
        try {
            MetalLookAndFeel.setCurrentTheme(new DarkMetalTheme());
            UIManager.setLookAndFeel(new MetalLookAndFeel());
        } catch (Exception e) {
            return; // Metal always exists; if this fails we simply keep the default look
        }
        Map<String, Object> d = new HashMap<String, Object>();
        ColorUIResource bg = res(BG);
        ColorUIResource panel = res(PANEL);
        ColorUIResource raised = res(RAISED);
        ColorUIResource text = res(TEXT);
        ColorUIResource dim = res(TEXT_DIM);
        ColorUIResource border = res(BORDER);
        ColorUIResource select = res(SELECT);
        Border line = BorderFactory.createLineBorder(BORDER);
        Border pad = BorderFactory.createEmptyBorder(3, 5, 3, 5);

        d.put("Panel.background", panel);
        d.put("Label.foreground", text);
        d.put("Label.disabledForeground", dim);
        d.put("ToolBar.background", panel);
        d.put("ToolBar.border", BorderFactory.createEmptyBorder(4, 4, 4, 4));
        d.put("ToolBar.separatorSize", new java.awt.Dimension(12, 22));
        d.put("Separator.foreground", border);
        d.put("Separator.background", panel);

        for (String k : new String[]{"TextArea", "TextField", "TextPane", "EditorPane", "FormattedTextField"}) {
            d.put(k + ".background", bg);
            d.put(k + ".foreground", text);
            d.put(k + ".caretForeground", res(ACCENT));
            d.put(k + ".selectionBackground", select);
            d.put(k + ".selectionForeground", res(Color.WHITE));
            d.put(k + ".inactiveForeground", dim);
            d.put(k + ".inactiveBackground", panel);
        }
        d.put("TextField.border", BorderFactory.createCompoundBorder(line, pad));
        d.put("FormattedTextField.border", BorderFactory.createCompoundBorder(line, pad));

        d.put("List.background", bg);
        d.put("List.foreground", text);
        d.put("List.selectionBackground", select);
        d.put("List.selectionForeground", res(Color.WHITE));

        d.put("Table.background", bg);
        d.put("Table.foreground", text);
        d.put("Table.gridColor", res(new Color(0x2C3139)));
        d.put("Table.selectionBackground", select);
        d.put("Table.selectionForeground", res(Color.WHITE));
        d.put("Table.focusCellHighlightBorder", BorderFactory.createEmptyBorder(1, 1, 1, 1));
        d.put("TableHeader.background", raised);
        d.put("TableHeader.foreground", text);
        d.put("TableHeader.cellBorder", BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 1, BORDER), BorderFactory.createEmptyBorder(3, 6, 3, 6)));

        d.put("ScrollPane.background", panel);
        d.put("ScrollPane.border", line);
        d.put("Viewport.background", bg);
        d.put("ScrollBarUI", DarkScrollBarUI.class.getName());
        d.put("ScrollBar.width", 12);

        d.put("SplitPane.background", panel);
        d.put("SplitPane.dividerSize", 6);
        d.put("SplitPane.border", BorderFactory.createEmptyBorder());
        d.put("SplitPaneDivider.border", BorderFactory.createEmptyBorder());
        d.put("SplitPaneDivider.draggingColor", res(ACCENT.darker()));

        d.put("TabbedPane.background", panel);
        d.put("TabbedPane.foreground", text);
        d.put("TabbedPane.selected", raised);
        d.put("TabbedPane.selectHighlight", border);
        d.put("TabbedPane.contentAreaColor", raised);
        d.put("TabbedPane.borderHightlightColor", border);
        d.put("TabbedPane.darkShadow", border);
        d.put("TabbedPane.shadow", border);
        d.put("TabbedPane.light", border);
        d.put("TabbedPane.highlight", border);
        d.put("TabbedPane.tabAreaBackground", panel);
        d.put("TabbedPane.unselectedBackground", panel);
        d.put("TabbedPane.focus", panel);
        d.put("TabbedPane.contentBorderInsets", new Insets(1, 1, 1, 1));
        d.put("TabbedPane.tabInsets", new Insets(4, 7, 4, 7));
        d.put("TabbedPane.textIconGap", 4);

        d.put("Button.background", raised);
        d.put("Button.foreground", text);
        d.put("Button.select", res(PRESSED));
        d.put("Button.focus", res(new Color(0x5A6372)));
        d.put("Button.disabledText", dim);
        d.put("Button.border", BorderFactory.createCompoundBorder(line, BorderFactory.createEmptyBorder(4, 12, 4, 12)));
        d.put("ToggleButton.background", raised);
        d.put("ToggleButton.foreground", text);
        d.put("ToggleButton.select", res(PRESSED));

        d.put("ComboBox.background", raised);
        d.put("ComboBox.foreground", text);
        d.put("ComboBox.selectionBackground", select);
        d.put("ComboBox.selectionForeground", res(Color.WHITE));
        d.put("ComboBox.disabledForeground", dim);
        d.put("ComboBox.buttonBackground", raised);
        d.put("ComboBox.buttonDarkShadow", dim);
        d.put("ComboBox.buttonHighlight", raised);
        d.put("ComboBox.buttonShadow", raised);

        d.put("Slider.background", panel);
        d.put("Slider.foreground", res(ACCENT));
        d.put("Slider.focus", panel);
        d.put("Slider.highlight", border);
        d.put("Slider.shadow", border);
        d.put("Slider.horizontalThumbIcon", new SliderThumbIcon());

        d.put("ToolTip.background", res(new Color(0x2F353E)));
        d.put("ToolTip.foreground", text);
        d.put("ToolTip.border", BorderFactory.createCompoundBorder(line, BorderFactory.createEmptyBorder(4, 6, 4, 6)));

        d.put("OptionPane.background", panel);
        d.put("OptionPane.messageForeground", text);
        d.put("CheckBox.background", panel);
        d.put("CheckBox.foreground", text);
        d.put("RadioButton.background", panel);
        d.put("RadioButton.foreground", text);
        d.put("PopupMenu.background", raised);
        d.put("PopupMenu.border", line);
        d.put("MenuItem.background", raised);
        d.put("MenuItem.foreground", text);
        d.put("MenuItem.selectionBackground", select);
        d.put("MenuItem.selectionForeground", res(Color.WHITE));
        d.put("TitledBorder.titleColor", text);
        d.put("FileChooser.listViewBackground", bg);

        for (Map.Entry<String, Object> e : d.entrySet()) {
            UIManager.put(e.getKey(), e.getValue());
        }
    }

    /** Escapes text for use inside Swing HTML labels. */
    public static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static ColorUIResource res(Color c) {
        return new ColorUIResource(c);
    }

    // ------------------------------------------------------------ icons

    private static final Map<String, ImageIcon> ICONS = new HashMap<String, ImageIcon>();

    /** Loads /protocollab/icons/name_size.png; returns null if missing (buttons then show text only). */
    public static Icon icon(String name, int size) {
        String key = name + "_" + size;
        if (ICONS.containsKey(key)) {
            return ICONS.get(key);
        }
        ImageIcon ic = null;
        java.net.URL u = protocollab.Res.url("/protocollab/icons/" + key + ".png");
        if (u != null) {
            ic = new ImageIcon(u);
        }
        ICONS.put(key, ic);
        return ic;
    }

    /**
     * Swing's HTML draws CSS "px" 1.3 times larger than screen pixels, so width:300px is really about
     * 390 pixels. Use this to get text that wraps at a real pixel width.
     */
    public static int cssPx(int screenPx) {
        return Math.round(screenPx / 1.3f);
    }

    /** HTML that wraps at the given width in screen pixels. */
    public static String wrapAt(int screenPx, String html) {
        return "<html><div style='width:" + cssPx(screenPx) + "px'>" + html + "</div></html>";
    }

    /** An icon inside HTML text, the same as on the toolbar button (for hints like "press |< then >"). */
    public static String inlineIcon(String name) {
        java.net.URL u = protocollab.Res.url("/protocollab/icons/" + name + "_16.png");
        return u == null ? name : "<img src='" + u + "' width='16' height='16' align='middle'>";
    }

        /** All sizes of the app icon, so Windows can pick a sharp one for the title bar and the taskbar. */
    public static List<Image> appIcons() {
        List<Image> out = new ArrayList<Image>();
        for (int s : new int[]{16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            java.net.URL u = protocollab.Res.url("/protocollab/icons/app_" + s + ".png");
            if (u != null) {
                try {
                    out.add(ImageIO.read(u));
                } catch (java.io.IOException ignored) {
                    // skip a broken size
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------ Metal colour theme

    /** Maps Metal's six theme colours (and its fonts) to the dark palette. */
    static final class DarkMetalTheme extends DefaultMetalTheme {
        private static final FontUIResource FONT = new FontUIResource(Font.DIALOG, Font.PLAIN, 12);
        private static final FontUIResource SMALL = new FontUIResource(Font.DIALOG, Font.PLAIN, 11);

        @Override
        public String getName() {
            return "Protocol Lab dark";
        }

        // primary: selection / focus / active accents
        @Override
        protected ColorUIResource getPrimary1() {
            return res(new Color(0x6B7686));
        }

        @Override
        protected ColorUIResource getPrimary2() {
            return res(SELECT);
        }

        @Override
        protected ColorUIResource getPrimary3() {
            return res(new Color(0x4A5566));
        }

        // secondary: control surfaces and their borders
        @Override
        protected ColorUIResource getSecondary1() {
            return res(BORDER);
        }

        @Override
        protected ColorUIResource getSecondary2() {
            return res(new Color(0x30363F));
        }

        @Override
        protected ColorUIResource getSecondary3() {
            return res(PANEL);
        }

        @Override
        protected ColorUIResource getBlack() {
            return res(TEXT);
        }

        @Override
        protected ColorUIResource getWhite() {
            return res(BG);
        }

        @Override
        public ColorUIResource getControlTextColor() {
            return res(TEXT);
        }

        @Override
        public ColorUIResource getSystemTextColor() {
            return res(TEXT);
        }

        @Override
        public ColorUIResource getUserTextColor() {
            return res(TEXT);
        }

        @Override
        public ColorUIResource getMenuForeground() {
            return res(TEXT);
        }

        @Override
        public ColorUIResource getInactiveSystemTextColor() {
            return res(TEXT_DIM);
        }

        @Override
        public ColorUIResource getInactiveControlTextColor() {
            return res(TEXT_DIM);
        }

        @Override
        public ColorUIResource getHighlightedTextColor() {
            return res(Color.WHITE);
        }

        @Override
        public ColorUIResource getControlHighlight() {
            return res(new Color(0x3A414B));
        }

        @Override
        public ColorUIResource getControlDarkShadow() {
            return res(new Color(0x15181C));
        }

        @Override
        public ColorUIResource getWindowTitleBackground() {
            return res(RAISED);
        }

        @Override
        public FontUIResource getControlTextFont() {
            return FONT;
        }

        @Override
        public FontUIResource getSystemTextFont() {
            return FONT;
        }

        @Override
        public FontUIResource getUserTextFont() {
            return FONT;
        }

        @Override
        public FontUIResource getMenuTextFont() {
            return FONT;
        }

        @Override
        public FontUIResource getWindowTitleFont() {
            return FONT;
        }

        @Override
        public FontUIResource getSubTextFont() {
            return SMALL;
        }
    }

    /** Flat round slider knob in the accent colour. */
    static final class SliderThumbIcon implements Icon, javax.swing.plaf.UIResource {
        @Override
        public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(c.isEnabled() ? ACCENT : TEXT_DIM);
            g2.fillOval(x + 1, y + 1, 12, 12);
            g2.setColor(BG);
            g2.fillOval(x + 5, y + 5, 4, 4);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }
}
