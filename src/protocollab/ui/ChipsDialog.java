/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import protocollab.model.DefLoader;
import protocollab.model.ProtocolDef;

/**
 * Edits the simulated I2C chips of the current bus: type, address, name and starting data.
 * Changes apply to this session only; the definition file is not changed.
 */
public final class ChipsDialog extends JDialog {

    private static final long serialVersionUID = 1L;

    static final String[] TYPES = {"eeprom24c02", "pcf8574", "lm75"};
    static final String[] TYPE_NAMES = {"24C02 EEPROM", "PCF8574 port expander", "LM75 temperature sensor"};

    /** One editable row. */
    static final class Row {
        String type;
        String address;
        String name;
        String data;
    }

    private final List<Row> rows = new ArrayList<Row>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final JLabel error = new JLabel(" ");
    private boolean accepted;
    private final List<ProtocolDef.DeviceDef> defaults;

    public ChipsDialog(Frame owner, List<ProtocolDef.DeviceDef> current, List<ProtocolDef.DeviceDef> defaults) {
        super(owner, "Chips on the bus", true);
        this.defaults = defaults;
        load(current);
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JLabel help = new JLabel("<html><div style='width:520px'>Simulated I2C chips. They answer by themselves: "
                + "a chip ACKs its own address and nobody answers any other.<br>"
                + "<b>Data</b>: EEPROM = text it starts with; port expander = starting pins (e.g. 0xFF); "
                + "temperature sensor = degrees (e.g. 31.5).</div></html>");
        p.add(help, BorderLayout.NORTH);
        table.setRowHeight(26);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JComboBox<String> types = new JComboBox<String>(TYPE_NAMES);
        table.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(types));
        table.getColumnModel().getColumn(0).setPreferredWidth(190);
        table.getColumnModel().getColumn(1).setPreferredWidth(70);
        table.getColumnModel().getColumn(2).setPreferredWidth(130);
        table.getColumnModel().getColumn(3).setPreferredWidth(220);
        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(600, 200));
        p.add(sp, BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout());
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        JButton add = new ToolButton("Add chip", Theme.icon("add", 16), "Add a chip", false);
        add.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stop();
                Row r = new Row();
                r.type = TYPES[0];
                r.address = String.format(Locale.ROOT, "0x%02X", freeAddress());
                r.name = "";
                r.data = "";
                rows.add(r);
                model.fireTableDataChanged();
            }
        });
        JButton del = new ToolButton("Remove", Theme.icon("delete", 16), "Remove the selected chip", false);
        del.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stop();
                int r = table.getSelectedRow();
                if (r >= 0) {
                    rows.remove(r);
                    model.fireTableDataChanged();
                }
            }
        });
        JButton reset = new ToolButton("Reset", Theme.icon("reload", 16), "Back to the chips in the protocol file", false);
        reset.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stop();
                load(ChipsDialog.this.defaults);
                model.fireTableDataChanged();
            }
        });
        left.add(add);
        left.add(del);
        left.add(reset);
        south.add(left, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton cancel = new ToolButton("Cancel", null, "Close without changes", false);
        cancel.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });
        JButton ok = new ToolButton("Apply", Theme.icon("run", 16), "Use these chips and run again", true);
        ok.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stop();
                String err = check();
                if (err != null) {
                    error.setText(err);
                    return;
                }
                accepted = true;
                dispose();
            }
        });
        right.add(cancel);
        right.add(ok);
        south.add(right, BorderLayout.EAST);
        error.setForeground(Theme.ERROR);
        south.add(error, BorderLayout.NORTH);
        p.add(south, BorderLayout.SOUTH);
        setContentPane(p);
        pack();
        setLocationRelativeTo(owner);
    }

    public boolean accepted() {
        return accepted;
    }

    private void stop() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    private int freeAddress() {
        Set<Long> used = new HashSet<Long>();
        for (Row r : rows) {
            Long a = DefLoader.parseValue(r.address);
            if (a != null) {
                used.add(a);
            }
        }
        for (long a = 0x50; a < 0x78; a++) {
            if (!used.contains(a)) {
                return (int) a;
            }
        }
        return 0x08;
    }

    private void load(List<ProtocolDef.DeviceDef> devs) {
        rows.clear();
        for (ProtocolDef.DeviceDef d : devs) {
            Row r = new Row();
            r.type = d.type;
            r.address = String.format(Locale.ROOT, "0x%02X", d.address);
            r.name = d.label;
            r.data = dataText(d);
            rows.add(r);
        }
    }

    static String dataText(ProtocolDef.DeviceDef d) {
        if ("pcf8574".equals(d.type)) {
            return d.data.isEmpty() ? "0xFF" : String.format(Locale.ROOT, "0x%02X", d.data.get(0));
        }
        if ("lm75".equals(d.type)) {
            if (d.data.size() < 2) {
                return "25.5";
            }
            double t = ((byte) d.data.get(0).intValue()) + ((d.data.get(1) >> 7) & 1) * 0.5;
            return String.valueOf(t);
        }
        StringBuilder sb = new StringBuilder();
        for (long b : d.data) {
            sb.append(b >= 0x20 && b < 0x7F ? (char) b : '?');
        }
        return sb.toString();
    }

    /** Returns an error, or null if every row is usable. */
    private String check() {
        Set<Long> seen = new HashSet<Long>();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            Long a = DefLoader.parseValue(r.address);
            if (a == null || a < 0 || a > 0x7F) {
                return "Row " + (i + 1) + ": the address must be 0x00 to 0x7F";
            }
            if (!seen.add(a)) {
                return "Row " + (i + 1) + ": two chips cannot share address " + r.address;
            }
            if (toBytes(r) == null) {
                return "Row " + (i + 1) + ": the data does not suit this chip (see the help above)";
            }
        }
        return null;
    }

    static List<Long> toBytes(Row r) {
        List<Long> out = new ArrayList<Long>();
        String d = r.data == null ? "" : r.data.trim();
        if ("pcf8574".equals(r.type)) {
            if (d.isEmpty()) {
                return out;
            }
            Long v = DefLoader.parseValue(d);
            if (v == null || v > 255) {
                return null;
            }
            out.add(v);
        } else if ("lm75".equals(r.type)) {
            if (d.isEmpty()) {
                return out;
            }
            double t;
            try {
                t = Double.parseDouble(d);
            } catch (NumberFormatException e) {
                return null;
            }
            if (t < -55 || t > 125) {
                return null;
            }
            int half = (int) Math.round(t * 2);
            int whole = (int) Math.floor(half / 2.0);
            out.add((long) (whole & 0xFF));
            out.add((long) ((half - whole * 2) != 0 ? 0x80 : 0));
        } else {
            for (char c : d.toCharArray()) {
                if (c > 0xFF) {
                    return null;
                }
                out.add((long) c);
            }
            if (out.size() > 256) {
                return null;
            }
        }
        return out;
    }

    /** The chips as entered (call only after accepted()). */
    public List<ProtocolDef.DeviceDef> result() {
        List<ProtocolDef.DeviceDef> out = new ArrayList<ProtocolDef.DeviceDef>();
        for (Row r : rows) {
            ProtocolDef.DeviceDef d = new ProtocolDef.DeviceDef();
            d.type = r.type;
            d.address = DefLoader.parseValue(r.address);
            d.label = r.name == null ? "" : r.name;
            d.data.addAll(toBytes(r));
            out.add(d);
        }
        return out;
    }

    final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private final String[] cols = {"Chip", "Address", "Name", "Data"};

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int c) {
            return cols[c];
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return true;
        }

        @Override
        public Object getValueAt(int r, int c) {
            Row row = rows.get(r);
            switch (c) {
                case 0:
                    for (int i = 0; i < TYPES.length; i++) {
                        if (TYPES[i].equals(row.type)) {
                            return TYPE_NAMES[i];
                        }
                    }
                    return row.type;
                case 1:
                    return row.address;
                case 2:
                    return row.name;
                default:
                    return row.data;
            }
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            Row row = rows.get(r);
            String s = v == null ? "" : v.toString();
            switch (c) {
                case 0:
                    for (int i = 0; i < TYPE_NAMES.length; i++) {
                        if (TYPE_NAMES[i].equals(s) && !TYPES[i].equals(row.type)) {
                            row.type = TYPES[i];
                            row.data = "";
                        }
                    }
                    break;
                case 1:
                    row.address = s.trim();
                    break;
                case 2:
                    row.name = s;
                    break;
                default:
                    row.data = s;
            }
            error.setText(" ");
            fireTableRowsUpdated(r, r);
        }
    }
}
