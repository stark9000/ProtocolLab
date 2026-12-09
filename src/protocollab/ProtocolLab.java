/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import javax.swing.SwingUtilities;
import protocollab.ui.MainFrame;
import protocollab.ui.Theme;

/** Protocol Lab - entry point, and the name, version, copyright and sponsor shown everywhere. */
public final class ProtocolLab {

    public static final String APP_NAME = "Protocol Lab";
    /** Semantic version; a release is tagged "v" + VERSION (v0.18.0). */
    public static final String VERSION = "0.18.0";
    public static final String DESCRIPTION = "Learn and design digital protocols on a virtual oscilloscope.";
    public static final String SPONSOR = "Sponsored by digimetz";
    public static final String SPONSOR_URL = "https://digimetz.com";
    public static final String COPYRIGHT = "Copyright 2026 Saliya Ruchiranga";
    public static final String LICENSE = "Licensed under the Apache License, Version 2.0";

    /** Built-in definitions, stored as resources in protocollab/defs. */
    public static final String[] BUILTINS = {
        "uart_8n1.json", "uart_8e1.json", "spi_mode0.json", "i2c_write.json", "i2c_bus.json", "can.json",
        "spi_mode1.json", "spi_mode2.json", "spi_mode3.json", "manchester.json", "onewire.json", "ws2812.json", "nec_ir.json", "rc5_ir.json", "sirc_ir.json", "usb_ls.json", "usb_fs.json", "usb_hs.json", "usb_hs_chirp.json",
        "my_packet_link.json"
    };

    private ProtocolLab() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                Theme.install();
                new MainFrame().setVisible(true);
            }
        });
    }
}
