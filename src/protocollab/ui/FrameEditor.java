/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.text.JTextComponent;
import protocollab.engine.Transaction;
import protocollab.model.ProtocolDef;

/**
 * Table view of the Send box: one row per frame, one column per value.
 * The text box stays the single source of truth: every edit here is written
 * straight back to the text, and switching to this view re-reads the text.
 */
public final class FrameEditor extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JTextComponent text;
    private ProtocolDef def;
    private final List<Map<String, String>> rows = new ArrayList<Map<String, String>>();
    private List<String> names = new ArrayList<String>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private boolean writing;

    public FrameEditor(JTextComponent text) {
        super(new BorderLayout(0, 4));
        this.text = text;
        table.setRowHeight(24);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setSurrendersFocusOnKeystroke(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, f, r, c);
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
                if (c == 0) {
                    setForeground(Theme.TEXT_DIM);
                    setBackground(s ? Theme.SELECT : Theme.RAISED);
                    setToolTipText(null);
                    return this;
                }
                String err = def == null ? null : Transaction.checkCell(def, names.get(c - 1), v == null ? "" : v.toString());
                setToolTipText(err);
                if (!s) {
                    setBackground(err != null ? new Color(0x4A2328) : Theme.BG);
                    setForeground(err != null ? Theme.ERROR : Theme.TEXT);
                }
                return this;
            }
        });

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        bar.add(btn("add", "Add a frame after the selected one", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopEdit();
                int r = table.getSelectedRow();
                int at = r < 0 ? rows.size() : r + 1;
                rows.add(at, new LinkedHashMap<String, String>());
                changed(at);
            }
        }));
        bar.add(btn("duplicate", "Duplicate the selected frame", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopEdit();
                int r = table.getSelectedRow();
                if (r >= 0) {
                    rows.add(r + 1, new LinkedHashMap<String, String>(rows.get(r)));
                    changed(r + 1);
                }
            }
        }));
        bar.add(btn("delete", "Delete the selected frame", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopEdit();
                int r = table.getSelectedRow();
                if (r >= 0) {
                    rows.remove(r);
                    changed(Math.min(r, rows.size() - 1));
                }
            }
        }));
        bar.add(btn("up", "Move the selected frame up", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopEdit();
                int r = table.getSelectedRow();
                if (r > 0) {
                    rows.add(r - 1, rows.remove(r));
                    changed(r - 1);
                }
            }
        }));
        bar.add(btn("down", "Move the selected frame down", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopEdit();
                int r = table.getSelectedRow();
                if (r >= 0 && r + 1 < rows.size()) {
                    rows.add(r + 1, rows.remove(r));
                    changed(r + 1);
                }
            }
        }));
        add(bar, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
    }

    private static JButton btn(String icon, String tip, ActionListener a) {
        JButton b = new ToolButton("", Theme.icon(icon, 16), tip, false);
        b.addActionListener(a);
        return b;
    }

    private void stopEdit() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    /** Re-reads the frames from the text box. */
    public void load(ProtocolDef d) {
        stopEdit();
        def = d;
        rows.clear();
        names = d == null ? new ArrayList<String>() : Transaction.names(d);
        if (d != null) {
            rows.addAll(Transaction.rawFrames(d, text.getText()));
        }
        model.fireTableStructureChanged();
        if (table.getColumnCount() > 0) {
            table.getColumnModel().getColumn(0).setPreferredWidth(30);
            for (int c = 1; c < table.getColumnCount(); c++) {
                table.getColumnModel().getColumn(c).setPreferredWidth(
                        Math.max(70, 9 * names.get(c - 1).length() + 24));
            }
        }
        StringBuilder tip = new StringBuilder("<html>");
        for (String n : names) {
            tip.append(Theme.esc(Transaction.describe(d, n))).append("<br>");
        }
        table.getTableHeader().setToolTipText(tip.append("Several values: 0x01,0x02</html>").toString());
    }

    public boolean isWriting() {
        return writing;
    }

    private void changed(int select) {
        model.fireTableDataChanged();
        writeBack();
        if (select >= 0 && select < rows.size()) {
            table.setRowSelectionInterval(select, select);
            table.scrollRectToVisible(table.getCellRect(select, 0, true));
        }
    }

    private void writeBack() {
        writing = true;
        try {
            text.setText(Transaction.toText(rows, names));
            text.setCaretPosition(0);
        } finally {
            writing = false;
        }
    }

    final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return names.size() + 1;
        }

        @Override
        public String getColumnName(int c) {
            if (c == 0) {
                return "#";
            }
            return names.get(c - 1);
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return c > 0;
        }

        @Override
        public Object getValueAt(int r, int c) {
            if (c == 0) {
                return String.valueOf(r + 1);
            }
            String v = rows.get(r).get(names.get(c - 1));
            return v == null ? "" : v;
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (c == 0) {
                return;
            }
            String s = v == null ? "" : v.toString().trim();
            if (s.contains(" ") && !(s.startsWith("\"") && s.endsWith("\""))) {
                s = s.replace(" ", "");
            }
            rows.get(r).put(names.get(c - 1), s);
            fireTableRowsUpdated(r, r);
            writeBack();
        }
    }
}
