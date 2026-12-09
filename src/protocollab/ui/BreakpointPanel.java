/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.AbstractTableModel;
import protocollab.engine.Breakpoint;
import protocollab.engine.Decoder;
import protocollab.engine.Transaction;
import protocollab.model.DefLoader;
import protocollab.model.ProtocolDef;

/** The Breakpoints tab: a list of breakpoints plus a small form to add new ones. */
public final class BreakpointPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    public interface Host {
        ProtocolDef currentDef();

        Decoder.NumberFormat numberFormat();

        void breakpointsChanged();
    }

    private final Host host;
    private final List<Breakpoint> list = new ArrayList<Breakpoint>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final JComboBox<Breakpoint.Kind> kindBox = new JComboBox<Breakpoint.Kind>(new Breakpoint.Kind[]{
        Breakpoint.Kind.ANY_ERROR, Breakpoint.Kind.NACK, Breakpoint.Kind.FIELD_EQUALS,
        Breakpoint.Kind.CONDITION, Breakpoint.Kind.FRAME, Breakpoint.Kind.TIME});
    private final JComboBox<String> nameBox = new JComboBox<String>();
    private final JTextField valueField = new JTextField(10);
    private final JLabel nameLabel = new JLabel("Name  ");
    private final JLabel valueLabel = new JLabel("Value  ");
    private final JLabel error = new JLabel(" ");

    public BreakpointPanel(Host host) {
        super(new BorderLayout(4, 6));
        this.host = host;
        setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(2, 0, 2, 0);
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        form.add(heading("Add a breakpoint"), c);
        c.gridy++;
        c.gridwidth = 1;
        c.weightx = 0;
        form.add(new JLabel("Stop at  "), c);
        c.gridx = 1;
        c.weightx = 1;
        form.add(kindBox, c);
        c.gridx = 0;
        c.gridy++;
        c.weightx = 0;
        form.add(nameLabel, c);
        c.gridx = 1;
        c.weightx = 1;
        nameBox.setEditable(true);
        form.add(nameBox, c);
        c.gridx = 0;
        c.gridy++;
        c.weightx = 0;
        form.add(valueLabel, c);
        c.gridx = 1;
        c.weightx = 1;
        form.add(valueField, c);
        c.gridx = 0;
        c.gridy++;
        c.gridwidth = 2;
        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JButton add = new ToolButton("Add breakpoint", Theme.icon("add", 16), "Add this breakpoint", false);
        add.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                addFromForm();
            }
        });
        addRow.add(add);
        form.add(addRow, c);
        c.gridy++;
        error.setForeground(Theme.ERROR);
        form.add(error, c);
        c.gridy++;
        c.insets = new Insets(10, 0, 2, 0);
        form.add(heading("Breakpoints"), c);
        add(form, BorderLayout.NORTH);

        table.setRowHeight(24);
        table.setTableHeader(null);
        table.getColumnModel().getColumn(0).setMaxWidth(36);
        table.setFillsViewportHeight(true);
        add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2));
        JButton del = new ToolButton("Remove", Theme.icon("delete", 16), "Remove the selected breakpoint", false);
        del.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int r = table.getSelectedRow();
                if (r >= 0) {
                    list.remove(r);
                    changed();
                }
            }
        });
        JButton clear = new ToolButton("Clear all", null, "Remove all breakpoints", false);
        clear.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                list.clear();
                changed();
            }
        });
        btns.add(del);
        btns.add(clear);
        bottom.add(btns, BorderLayout.NORTH);
        JLabel tip = new JLabel("<html><div style='width:250px'><font color='#8B949E'>"
                + "Breakpoints stop Play and the continue button. They match what is really on the wire, "
                + "so \"Any NACK\" stops at a real NACK.<br><br>"
                + "Quick ways: F9 toggles a breakpoint on the current step; right-click the scope or the "
                + "table to break at a part, on a value or at a time.</font></div></html>");
        tip.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        bottom.add(tip, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        kindBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                updateForm();
            }
        });
        updateForm();
    }

    private static JLabel heading(String t) {
        JLabel l = new JLabel(t.toUpperCase());
        l.setForeground(Theme.TEXT_DIM);
        l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD, 11f));
        return l;
    }

    public void clearAll() {
        list.clear();
        changed();
    }

    public List<Breakpoint> breakpoints() {
        return list;
    }

    /** Adds a breakpoint unless an identical one exists; returns false if it was already there. */
    public boolean add(Breakpoint b) {
        for (Breakpoint o : list) {
            if (same(o, b)) {
                return false;
            }
        }
        list.add(b);
        changed();
        return true;
    }

    /** Adds the breakpoint, or removes it if it is already there (F9). Returns true if added. */
    public boolean toggle(Breakpoint b) {
        for (int i = 0; i < list.size(); i++) {
            if (same(list.get(i), b)) {
                list.remove(i);
                changed();
                return false;
            }
        }
        list.add(b);
        changed();
        return true;
    }

    private static boolean same(Breakpoint a, Breakpoint b) {
        return a.kind == b.kind && a.value == b.value && a.partFrame == b.partFrame && a.partIndex == b.partIndex
                && (a.name == null ? b.name == null : a.name.equals(b.name));
    }

    private void changed() {
        model.fireTableDataChanged();
        host.breakpointsChanged();
    }

    /** Refill the name list when the protocol changes. */
    public void protocolChanged() {
        updateForm();
        model.fireTableDataChanged();
    }

    private void updateForm() {
        Breakpoint.Kind k = (Breakpoint.Kind) kindBox.getSelectedItem();
        boolean needName = k == Breakpoint.Kind.FIELD_EQUALS || k == Breakpoint.Kind.CONDITION;
        boolean needValue = k == Breakpoint.Kind.FIELD_EQUALS || k == Breakpoint.Kind.FRAME || k == Breakpoint.Kind.TIME;
        nameBox.setEnabled(needName);
        nameLabel.setEnabled(needName);
        valueField.setEnabled(needValue);
        valueLabel.setEnabled(needValue);
        valueLabel.setText(k == Breakpoint.Kind.FRAME ? "Frame no.  " : k == Breakpoint.Kind.TIME ? "Time (µs)  " : "Value  ");
        Object keep = nameBox.getEditor().getItem();
        nameBox.removeAllItems();
        ProtocolDef d = host.currentDef();
        if (d != null) {
            if (k == Breakpoint.Kind.CONDITION) {
                for (String n : d.conditions.keySet()) {
                    nameBox.addItem(n);
                }
            } else {
                for (String n : Transaction.names(d)) {
                    nameBox.addItem(n);
                }
            }
        }
        if (keep != null && !String.valueOf(keep).isEmpty() && needName) {
            nameBox.setSelectedItem(keep);
        }
        error.setText(" ");
    }

    private void addFromForm() {
        Breakpoint.Kind k = (Breakpoint.Kind) kindBox.getSelectedItem();
        String name = String.valueOf(nameBox.getEditor().getItem()).trim();
        String val = valueField.getText().trim();
        Breakpoint b;
        switch (k) {
            case ANY_ERROR:
                b = Breakpoint.anyError();
                break;
            case NACK:
                b = Breakpoint.nack();
                break;
            case FIELD_EQUALS: {
                Long v = DefLoader.parseValue(val);
                if (name.isEmpty() || v == null) {
                    error.setText("Pick a name and enter a value like 0x20 or 'A'.");
                    return;
                }
                b = Breakpoint.fieldEquals(name, v);
                break;
            }
            case CONDITION:
                if (name.isEmpty()) {
                    error.setText("Pick a condition name.");
                    return;
                }
                b = Breakpoint.condition(name);
                break;
            case FRAME: {
                Long v = DefLoader.parseValue(val);
                if (v == null || v < 1) {
                    error.setText("Enter a frame number, starting at 1.");
                    return;
                }
                b = Breakpoint.frame(v.intValue());
                break;
            }
            default: {
                double us;
                try {
                    us = Double.parseDouble(val);
                } catch (NumberFormatException ex) {
                    error.setText("Enter a time in microseconds, e.g. 120.5");
                    return;
                }
                if (us < 0) {
                    error.setText("Time must not be negative.");
                    return;
                }
                b = Breakpoint.time(Math.round(us * 1000));
            }
        }
        error.setText(add(b) ? " " : "That breakpoint is already in the list.");
    }

    final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;

        @Override
        public int getRowCount() {
            return list.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return c == 0;
        }

        @Override
        public Object getValueAt(int r, int c) {
            Breakpoint b = list.get(r);
            return c == 0 ? (Object) b.enabled : b.describe(host.numberFormat());
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (c == 0) {
                list.get(r).enabled = Boolean.TRUE.equals(v);
                host.breakpointsChanged();
            }
        }
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(200, 200);
    }
}
