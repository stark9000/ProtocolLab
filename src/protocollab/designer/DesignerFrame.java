/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.designer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.JTextComponent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import protocollab.designer.Schema.F;
import protocollab.engine.Decoder;
import protocollab.engine.Encoder;
import protocollab.engine.Item;
import protocollab.engine.Pipeline;
import protocollab.engine.Simulation;
import protocollab.engine.Transaction;
import protocollab.json.JsonParser;
import protocollab.model.DefLoader;
import protocollab.model.Problem;
import protocollab.model.ProtocolDef;
import protocollab.ui.ScopePanel;
import protocollab.ui.Theme;
import protocollab.ui.ToolButton;

/**
 * Visual protocol designer: the definition as a tree (lines, conditions, frame steps) with a
 * form for whatever is selected. Every change is written to JSON, checked by the normal loader,
 * and run through the encoder and decoder into a small scope, so mistakes show up at once.
 */
public final class DesignerFrame extends JFrame {

    private static final long serialVersionUID = 1L;

    /** What the designer needs from the main window. */
    public interface Host {
        /** Loads a definition into Protocol Lab (and selects it). file may be null. */
        void useDefinition(String title, String text, File file);

        /** Built-in definitions to start from: {title, text}. */
        List<String[]> templates();
    }

    enum Kind {
        PROTOCOL, ROLES, TIMING, ELECTRICAL, LINES, LINE, CONDITIONS, CONDITION, FRAME, STEP, LANE, CASE, ELSE,
        PARAMS, PARAM, DEVICES, DEVICE
    }

    /** One node of the tree. */
    static final class Node {
        final Kind kind;
        /** The object edited by the form (a step, line, lane...); for sections the root. */
        DJson.Obj obj;
        /** The list this node sits in (steps, lines, lanes, devices), or null. */
        List<Object> list;
        /** Map-based entries (conditions, cases, params): their container and key. */
        DJson.Obj owner;
        String key;
        /** The steps list inside (frame, condition, repeat, case, else). */
        List<Object> inner;

        Node(Kind kind) {
            this.kind = kind;
        }
    }

    private static final String HEADER = "// Made with the Protocol Lab designer.";

    private final Host host;
    private DJson.Obj root;
    private File file;
    private final DefaultTreeModel treeModel = new DefaultTreeModel(new DefaultMutableTreeNode("Protocol"));
    private final JTree tree = new JTree(treeModel);
    private final JPanel form = new JPanel(new GridBagLayout());
    private final JLabel formTitle = new JLabel();
    private final JLabel formHelp = new JLabel();
    private final DefaultListModel<Problem> problemModel = new DefaultListModel<Problem>();
    private final JList<Problem> problemList = new JList<Problem>(problemModel);
    private final JLabel checkStatus = new JLabel(" ");
    private final ScopePanel scope = new ScopePanel();
    private final JTextArea tryArea = new JTextArea(3, 30);
    private final JLabel previewStatus = new JLabel(" ");
    private final javax.swing.Timer checkTimer;
    private final Deque<String> undo = new ArrayDeque<String>();
    private final Deque<String> redo = new ArrayDeque<String>();
    private String snapshot;
    private String savedText;
    private DJson.Written written;
    /** Tree objects (steps, lines...) that have an error inside them. */
    private final java.util.Set<Object> badObjects = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
    private DefLoader.Result lastResult;
    private boolean tryEdited;
    private boolean building;
    private int previewGen;
    private Node selected;

    public DesignerFrame(Host host) {
        super("Protocol Designer - " + protocollab.ProtocolLab.APP_NAME);
        this.host = host;
        setIconImages(Theme.appIcons());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                if (confirmDiscard()) {
                    dispose();
                }
            }
        });
        checkTimer = new javax.swing.Timer(350, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                check();
            }
        });
        checkTimer.setRepeats(false);

        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.add(tool("New", "add", "Start a new protocol from a small UART-like example", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (confirmDiscard()) {
                    load(BLANK_TEXT, null);
                }
            }
        }));
        final JButton from = tool("Start from...", "duplicate", "Start from a copy of a built-in protocol", null);
        from.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                JPopupMenu m = new JPopupMenu();
                for (final String[] t : DesignerFrame.this.host.templates()) {
                    JMenuItem it = new JMenuItem(t[0]);
                    it.addActionListener(new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent ev) {
                            if (confirmDiscard()) {
                                load(t[1], null);
                            }
                        }
                    });
                    m.add(it);
                }
                m.show(from, 0, from.getHeight());
            }
        });
        tb.add(from);
        tb.add(tool("Open", "open", "Open a definition file", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openFile();
            }
        }));
        tb.add(tool("Save", "export", "Save as a .json file (Ctrl+S)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                save(false);
            }
        }));
        tb.add(tool("Save as", "export", "Save under a new name", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                save(true);
            }
        }));
        tb.addSeparator();
        tb.add(tool("", "back", "Undo (Ctrl+Z)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                undo();
            }
        }));
        tb.add(tool("", "step", "Redo (Ctrl+Y)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                redo();
            }
        }));
        tb.addSeparator();
        JButton use = new ToolButton("Use in Protocol Lab", Theme.icon("run", 16),
                "Load this protocol into the main window, with its example in the Send box", true);
        use.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                useInLab();
            }
        });
        tb.add(use);
        tb.add(javax.swing.Box.createHorizontalGlue());
        checkStatus.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        tb.add(checkStatus);

        // left: tree and its buttons
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(22);
        tree.setCellRenderer(new Renderer());
        tree.addTreeSelectionListener(new javax.swing.event.TreeSelectionListener() {
            @Override
            public void valueChanged(javax.swing.event.TreeSelectionEvent e) {
                if (!building) {
                    showForm();
                }
            }
        });
        JPanel left = new JPanel(new BorderLayout(0, 4));
        left.add(new JScrollPane(tree), BorderLayout.CENTER);
        JPanel tbtn = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        final JButton addBtn = tool("Add", "add", "Add something here", null);
        addBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                JPopupMenu m = addMenu();
                if (m.getComponentCount() == 0) {
                    JOptionPane.showMessageDialog(DesignerFrame.this, "Select Lines, Conditions, Frame (or a step), Params or Devices first.");
                    return;
                }
                m.show(addBtn, 0, addBtn.getHeight());
            }
        });
        tbtn.add(addBtn);
        tbtn.add(tool("", "delete", "Delete the selected item (Delete)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                delete();
            }
        }));
        tbtn.add(tool("", "up", "Move up (Alt+Up)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                move(-1);
            }
        }));
        tbtn.add(tool("", "down", "Move down (Alt+Down)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                move(1);
            }
        }));
        tbtn.add(tool("", "duplicate", "Duplicate", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                duplicate();
            }
        }));
        left.add(tbtn, BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(270, 500));

        // middle: form
        JPanel mid = new JPanel(new BorderLayout(0, 6));
        mid.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        JPanel head = new JPanel(new BorderLayout(0, 4));
        formTitle.setFont(formTitle.getFont().deriveFont(Font.BOLD, 15f));
        head.add(formTitle, BorderLayout.NORTH);
        formHelp.setForeground(Theme.TEXT_DIM);
        head.add(formHelp, BorderLayout.CENTER);
        mid.add(head, BorderLayout.NORTH);
        JPanel formWrap = new WidthPanel();
        formWrap.add(form, BorderLayout.NORTH);
        JScrollPane fs = new JScrollPane(formWrap, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        fs.setBorder(BorderFactory.createEmptyBorder());
        fs.getVerticalScrollBar().setUnitIncrement(16);
        mid.add(fs, BorderLayout.CENTER);
        mid.setPreferredSize(new Dimension(420, 500));

        // right: preview and problems
        JPanel right = new JPanel(new BorderLayout(0, 4));
        right.setBorder(BorderFactory.createEmptyBorder(6, 4, 4, 4));
        JPanel tryRow = new JPanel(new BorderLayout(4, 2));
        JLabel tl = new JLabel("Try it with (one frame per line):");
        tl.setForeground(Theme.TEXT_DIM);
        tryRow.add(tl, BorderLayout.NORTH);
        tryArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        tryArea.getDocument().addDocumentListener(new Doc() {
            @Override
            void changed() {
                if (!building) {
                    tryEdited = true;
                    checkTimer.restart();
                }
            }
        });
        tryRow.add(new JScrollPane(tryArea), BorderLayout.CENTER);
        JButton ex = tool("", "reload", "Use the protocol's example again", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                tryEdited = false;
                check();
            }
        });
        tryRow.add(ex, BorderLayout.EAST);
        previewStatus.setForeground(Theme.TEXT_DIM);
        tryRow.add(previewStatus, BorderLayout.SOUTH);
        right.add(tryRow, BorderLayout.NORTH);
        scope.options().realEdges = false;
        scope.options().busShapes = true;
        JScrollPane scs = new JScrollPane(scope, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        JPanel scopeWithBar = new JPanel(new BorderLayout());
        scopeWithBar.add(scs, BorderLayout.CENTER);
        scopeWithBar.add(new protocollab.ui.ScopeScrollBar(scope), BorderLayout.SOUTH);
        right.add(scopeWithBar, BorderLayout.CENTER);
        problemList.setVisibleRowCount(6);
        problemList.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                Problem p = (Problem) v;
                setText(p.message);
                if (!s) {
                    setForeground(p.level == Problem.Level.ERROR ? Theme.ERROR : Theme.WARN);
                }
                setIcon(Theme.icon(p.level == Problem.Level.ERROR ? "error" : "warning", 16));
                return this;
            }
        });
        problemList.addListSelectionListener(new javax.swing.event.ListSelectionListener() {
            @Override
            public void valueChanged(javax.swing.event.ListSelectionEvent e) {
                Problem p = problemList.getSelectedValue();
                if (p != null && written != null && p.line > 0) {
                    DefaultMutableTreeNode t = nodeForLine(p.line);
                    if (t != null) {
                        TreePath tp = new TreePath(t.getPath());
                        tree.setSelectionPath(tp);
                        tree.scrollPathToVisible(tp);
                    }
                }
            }
        });
        JScrollPane ps = new JScrollPane(problemList);
        ps.setPreferredSize(new Dimension(400, 130));
        JSplitPane rightSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, right, ps);
        rightSplit.setResizeWeight(0.75);

        JSplitPane a = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, mid);
        a.setResizeWeight(0.3);
        JSplitPane b = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, a, rightSplit);
        b.setResizeWeight(0.45);
        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(tb, BorderLayout.NORTH);
        getContentPane().add(b, BorderLayout.CENTER);

        key("ctrl Z", "undo", new Runnable() {
            @Override
            public void run() {
                undo();
            }
        });
        key("ctrl Y", "redo", new Runnable() {
            @Override
            public void run() {
                redo();
            }
        });
        key("ctrl S", "save", new Runnable() {
            @Override
            public void run() {
                save(false);
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "del");
        tree.getActionMap().put("del", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                delete();
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke("alt UP"), "up");
        tree.getInputMap().put(KeyStroke.getKeyStroke("alt DOWN"), "down");
        tree.getActionMap().put("up", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                move(-1);
            }
        });
        tree.getActionMap().put("down", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                move(1);
            }
        });
        setSize(1360, 800);
        setLocationByPlatform(true);
    }

    private void key(String ks, String name, final Runnable r) {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(ks), name);
        getRootPane().getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    private static JButton tool(String text, String icon, String tip, ActionListener l) {
        JButton b = new ToolButton(text, Theme.icon(icon, 16), tip, false);
        if (l != null) {
            b.addActionListener(l);
        }
        return b;
    }

    // ------------------------------------------------------------ loading and saving

    public static final String BLANK_TEXT = "{\n"
            + "  \"formatVersion\": 1,\n"
            + "  \"name\": \"My protocol\",\n"
            + "  \"description\": \"One line, a start bit, 8 data bits (least significant first) and a stop bit. Change it into your own!\",\n"
            + "  \"example\": \"DATA=0x41\",\n"
            + "  \"roles\": [\"sender\"],\n"
            + "  \"lines\": [ { \"name\": \"TX\", \"drive\": \"pushpull\", \"idle\": 1, \"owner\": \"sender\", \"color\": \"#4FC3F7\" } ],\n"
            + "  \"timing\": { \"bitRate\": 9600, \"frameGap\": 1 },\n"
            + "  \"encoding\": { \"type\": \"nrz\" },\n"
            + "  \"frame\": [\n"
            + "    { \"set\": \"TX\", \"to\": 0, \"hold\": 1, \"label\": \"Start\", \"caption\": \"Start bit.\" },\n"
            + "    { \"field\": \"DATA\", \"width\": 8, \"order\": \"lsb\", \"line\": \"TX\", \"caption\": \"The data byte.\" },\n"
            + "    { \"set\": \"TX\", \"to\": 1, \"hold\": 1, \"label\": \"Stop\", \"caption\": \"Stop bit.\" }\n"
            + "  ]\n"
            + "}\n";

    /** Loads definition text. Returns false (and says why) if it is not readable JSON. */
    public boolean load(String text, File f) {
        try {
            Object o = DJson.from(JsonParser.parse(text));
            if (!(o instanceof DJson.Obj)) {
                throw new IllegalArgumentException("the file is not a JSON object { ... }");
            }
            root = (DJson.Obj) o;
            if (f != null && protocollab.model.Signature.check(text) == protocollab.model.Signature.State.MODIFIED) {
                JOptionPane.showMessageDialog(this, "<html><div style='width:360px'><b>" + Theme.esc(f.getName())
                        + " was changed outside Protocol Lab</b> after it was saved (its signature does not match). "
                        + "You can still edit it here; saving it signs it again.</div></html>", getTitle(), JOptionPane.WARNING_MESSAGE);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "This file cannot be opened in the designer:\n" + ex.getMessage(),
                    getTitle(), JOptionPane.WARNING_MESSAGE);
            return false;
        }
        file = f;
        undo.clear();
        redo.clear();
        snapshot = text();
        savedText = f != null ? snapshot : null;
        tryEdited = false;
        rebuildTree(null);
        check();
        return true;
    }

    /** The definition as saved: written out, with a signature line on top. */
    private String text() {
        return protocollab.model.Signature.sign(DJson.write(root, HEADER).text);
    }

    private void openFile() {
        if (!confirmDiscard()) {
            return;
        }
        JFileChooser fc = new JFileChooser(file != null ? file.getParentFile() : null);
        fc.setFileFilter(new FileNameExtensionFilter("Protocol definition (*.json)", "json"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            String t = JsonParser.decodeUtf8(java.nio.file.Files.readAllBytes(fc.getSelectedFile().toPath()));
            load(t, fc.getSelectedFile());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not read the file: " + ex.getMessage());
        }
    }

    private boolean save(boolean ask) {
        File f = file;
        if (f == null || ask) {
            JFileChooser fc = new JFileChooser(file != null ? file.getParentFile() : null);
            fc.setFileFilter(new FileNameExtensionFilter("Protocol definition (*.json)", "json"));
            String n = root.str("name");
            fc.setSelectedFile(new File((n == null ? "protocol" : n.replaceAll("[^A-Za-z0-9_-]+", "_").toLowerCase()) + ".json"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                return false;
            }
            f = fc.getSelectedFile();
            if (!f.getName().toLowerCase().endsWith(".json")) {
                f = new File(f.getParentFile(), f.getName() + ".json");
            }
            if (f.exists() && !f.equals(file) && JOptionPane.showConfirmDialog(this, f.getName() + " exists. Replace it?",
                    getTitle(), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                return false;
            }
        }
        String t = text();
        try {
            java.nio.file.Files.write(f.toPath(), t.getBytes("UTF-8"));
            file = f;
            savedText = t;
            setTitle("Protocol Designer - " + f.getName());
            checkStatus.setText(checkStatus.getText().replace(" (unsaved)", ""));
            return true;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage());
            return false;
        }
    }

    private boolean confirmDiscard() {
        if (root == null || text().equals(savedText) || (savedText == null && undo.isEmpty())) {
            return true;
        }
        int r = JOptionPane.showConfirmDialog(this, "Save the changes to this protocol first?", getTitle(),
                JOptionPane.YES_NO_CANCEL_OPTION);
        if (r == JOptionPane.YES_OPTION) {
            return save(false);
        }
        return r == JOptionPane.NO_OPTION;
    }

    private void useInLab() {
        check();
        String t = text();
        if (lastResult != null && !lastResult.ok()) {
            if (JOptionPane.showConfirmDialog(this, "This protocol still has errors (see the list at the bottom right).\n"
                    + "Load it anyway?", getTitle(), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                return;
            }
        }
        String n = root.str("name");
        host.useDefinition((n == null ? "Untitled" : n) + (file == null ? " (designer)" : ""), t,
                file != null && t.equals(savedText) ? file : null);
    }

    // ------------------------------------------------------------ undo

    /** Something changed: remember the old state and check again soon. */
    private void changed() {
        checkTimer.restart();
    }

    private void commitSnapshot() {
        String t = text();
        if (snapshot != null && !t.equals(snapshot)) {
            undo.push(snapshot);
            if (undo.size() > 200) {
                undo.removeLast();
            }
            redo.clear();
        }
        snapshot = t;
    }

    private void undo() {
        commitSnapshot();
        if (undo.isEmpty()) {
            return;
        }
        redo.push(snapshot);
        restore(undo.pop());
    }

    private void redo() {
        commitSnapshot();
        if (redo.isEmpty()) {
            return;
        }
        undo.push(snapshot);
        restore(redo.pop());
    }

    private void restore(String t) {
        try {
            root = (DJson.Obj) DJson.from(JsonParser.parse(t));
        } catch (Exception ex) {
            return;
        }
        snapshot = t;
        rebuildTree(null);
        check();
    }

    // ------------------------------------------------------------ checking and preview

    private void check() {
        checkTimer.stop();
        if (root == null) {
            return;
        }
        commitSnapshot();
        written = DJson.write(root, HEADER);
        lastResult = DefLoader.loadText(written.text);
        problemModel.clear();
        int errs = 0;
        for (Problem p : lastResult.problems) {
            problemModel.addElement(p);
            errs += p.level == Problem.Level.ERROR ? 1 : 0;
        }
        int warns = lastResult.problems.size() - errs;
        String unsaved = savedText != null && !text().equals(savedText) ? " (unsaved)" : "";
        if (errs > 0) {
            checkStatus.setIcon(Theme.icon("error", 16));
            checkStatus.setText(errs + " error(s)" + (warns > 0 ? ", " + warns + " warning(s)" : "") + unsaved);
            checkStatus.setForeground(Theme.ERROR);
        } else {
            checkStatus.setIcon(Theme.icon(warns > 0 ? "warning" : "check", 16));
            checkStatus.setText((warns > 0 ? warns + " warning(s)" : "Looks good") + unsaved);
            checkStatus.setForeground(warns > 0 ? Theme.WARN : Theme.OK);
        }
        badObjects.clear();
        for (Problem p : lastResult.problems) {
            if (p.level == Problem.Level.ERROR && p.line > 0) {
                DefaultMutableTreeNode t = nodeForLine(p.line);
                if (t != null && t.getUserObject() instanceof Node) {
                    Node n = (Node) t.getUserObject();
                    badObjects.add(identity(n));
                }
            }
        }
        tree.repaint();
        preview();
    }

    private void preview() {
        final int gen = ++previewGen;
        if (lastResult == null || !lastResult.ok()) {
            previewStatus.setText("Fix the errors to see the protocol run.");
            previewStatus.setForeground(Theme.TEXT_DIM);
            scope.setData(null, null);
            return;
        }
        final ProtocolDef d = lastResult.def;
        if (!tryEdited) {
            building = true;
            tryArea.setText(d.example);
            tryArea.setCaretPosition(0);
            building = false;
        }
        final String send = tryArea.getText();
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                Transaction tr = Transaction.parse(d, send);
                if (!tr.errors.isEmpty()) {
                    return new Object[]{null, null, tr.errors.get(0)};
                }
                if (tr.frames.isEmpty()) {
                    return new Object[]{null, null, "Nothing to send: write a line like NAME=value."};
                }
                Simulation s = Encoder.encode(d, tr.frames);
                List<Item> f = Pipeline.process(s, null, null, Decoder.NumberFormat.HEX);
                return new Object[]{s, f, null};
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void done() {
                if (gen != previewGen) {
                    return;
                }
                try {
                    Object[] r = get();
                    if (r[2] != null) {
                        previewStatus.setText(String.valueOf(r[2]));
                        previewStatus.setForeground(Theme.WARN);
                        return;
                    }
                    List<Item> f = (List<Item>) r[1];
                    scope.setData((Simulation) r[0], f);
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override
                        public void run() {
                            scope.fit();
                        }
                    });
                    int bad = 0;
                    StringBuilder sb = new StringBuilder();
                    for (Item it : f) {
                        bad += it.hasError() ? 1 : 0;
                        if (sb.length() < 160) {
                            sb.append(sb.length() > 0 ? "  |  " : "").append(it.label);
                        }
                    }
                    previewStatus.setText("<html>" + Theme.esc(f.size() + " frame(s) decoded" + (bad > 0 ? ", " + bad + " with errors" : "")
                            + ": " + sb) + "</html>");
                    previewStatus.setForeground(bad > 0 ? Theme.ERROR : Theme.OK);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    previewStatus.setText("It does not run yet: " + c.getMessage());
                    previewStatus.setForeground(Theme.WARN);
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------ the tree

    private DefaultMutableTreeNode tn(Node n) {
        return new DefaultMutableTreeNode(n);
    }

    private void rebuildTree(Object select) {
        building = true;
        Object keep = select != null ? select : selected != null ? identity(selected) : null;
        DefaultMutableTreeNode top = new DefaultMutableTreeNode("Protocol");
        Node p = new Node(Kind.PROTOCOL);
        p.obj = root;
        top.add(tn(p));
        Node ro = new Node(Kind.ROLES);
        ro.obj = root;
        top.add(tn(ro));
        Node ti = new Node(Kind.TIMING);
        ti.obj = root;
        top.add(tn(ti));
        Node el = new Node(Kind.ELECTRICAL);
        el.obj = root;
        top.add(tn(el));

        Node ls = new Node(Kind.LINES);
        ls.obj = root;
        ls.inner = root.list("lines", true);
        DefaultMutableTreeNode lsn = tn(ls);
        for (Object o : ls.inner) {
            if (o instanceof DJson.Obj) {
                Node l = new Node(Kind.LINE);
                l.obj = (DJson.Obj) o;
                l.list = ls.inner;
                lsn.add(tn(l));
            }
        }
        top.add(lsn);

        Node cs = new Node(Kind.CONDITIONS);
        cs.obj = root;
        cs.owner = root.obj("conditions", false);
        DefaultMutableTreeNode csn = tn(cs);
        if (cs.owner != null) {
            for (Map.Entry<String, Object> e : cs.owner.m.entrySet()) {
                if (e.getValue() instanceof DJson.Obj) {
                    Node c = new Node(Kind.CONDITION);
                    c.obj = (DJson.Obj) e.getValue();
                    c.owner = cs.owner;
                    c.key = e.getKey();
                    c.inner = c.obj.list("steps", true);
                    DefaultMutableTreeNode cn = tn(c);
                    steps(cn, c.inner);
                    csn.add(cn);
                }
            }
        }
        top.add(csn);

        Node fr = new Node(Kind.FRAME);
        fr.obj = root;
        fr.inner = root.list("frame", true);
        DefaultMutableTreeNode frn = tn(fr);
        steps(frn, fr.inner);
        top.add(frn);

        Node pa = new Node(Kind.PARAMS);
        pa.obj = root;
        pa.owner = root.obj("params", false);
        DefaultMutableTreeNode pan = tn(pa);
        if (pa.owner != null) {
            for (Map.Entry<String, Object> e : pa.owner.m.entrySet()) {
                if (e.getValue() instanceof DJson.Obj) {
                    Node q = new Node(Kind.PARAM);
                    q.obj = (DJson.Obj) e.getValue();
                    q.owner = pa.owner;
                    q.key = e.getKey();
                    pan.add(tn(q));
                }
            }
        }
        top.add(pan);
        Node dv = new Node(Kind.DEVICES);
        dv.obj = root;
        dv.inner = root.list("devices", false);
        DefaultMutableTreeNode dvn = tn(dv);
        if (dv.inner != null) {
            for (Object o : dv.inner) {
                if (o instanceof DJson.Obj) {
                    Node q = new Node(Kind.DEVICE);
                    q.obj = (DJson.Obj) o;
                    q.list = dv.inner;
                    dvn.add(tn(q));
                }
            }
        }
        top.add(dvn);
        treeModel.setRoot(top);
        for (int i = 0; i < tree.getRowCount() && i < 400; i++) {
            tree.expandRow(i);
        }
        building = false;
        DefaultMutableTreeNode sel = keep == null ? null : find(top, keep);
        if (sel == null) {
            sel = (DefaultMutableTreeNode) top.getChildAt(0);
        }
        TreePath tp = new TreePath(sel.getPath());
        tree.setSelectionPath(tp);
        tree.scrollPathToVisible(tp);
        showForm();
    }

    /** What identifies a node across rebuilds: its object, or for sections the kind. */
    private static Object identity(Node n) {
        switch (n.kind) {
            case PROTOCOL:
            case ROLES:
            case TIMING:
            case ELECTRICAL:
            case LINES:
            case CONDITIONS:
            case FRAME:
            case PARAMS:
            case DEVICES:
                return n.kind;
            case CASE:
            case ELSE:
                return n.inner;
            default:
                return n.obj;
        }
    }

    private static DefaultMutableTreeNode find(DefaultMutableTreeNode t, Object id) {
        Object u = t.getUserObject();
        if (u instanceof Node) {
            Node n = (Node) u;
            if (identity(n) == id || (n.inner != null && n.inner == id && n.kind != Kind.LINES)) {
                return t;
            }
        }
        for (int i = 0; i < t.getChildCount(); i++) {
            DefaultMutableTreeNode r = find((DefaultMutableTreeNode) t.getChildAt(i), id);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    private void steps(DefaultMutableTreeNode parent, List<Object> list) {
        for (Object o : list) {
            if (!(o instanceof DJson.Obj)) {
                continue;
            }
            DJson.Obj s = (DJson.Obj) o;
            Node n = new Node(Kind.STEP);
            n.obj = s;
            n.list = list;
            DefaultMutableTreeNode tn = tn(n);
            if (s.m.containsKey("repeat")) {
                n.inner = s.list("steps", true);
                steps(tn, n.inner);
            } else if (s.m.containsKey("switch")) {
                DJson.Obj cases = s.obj("cases", true);
                for (Map.Entry<String, Object> e : cases.m.entrySet()) {
                    if (e.getValue() instanceof List) {
                        Node c = new Node(Kind.CASE);
                        c.obj = s;
                        c.owner = cases;
                        c.key = e.getKey();
                        @SuppressWarnings("unchecked")
                        List<Object> l = (List<Object>) e.getValue();
                        c.inner = l;
                        DefaultMutableTreeNode cn = tn(c);
                        steps(cn, l);
                        tn.add(cn);
                    }
                }
                List<Object> els = s.list("else", false);
                if (els != null) {
                    Node c = new Node(Kind.ELSE);
                    c.obj = s;
                    c.inner = els;
                    DefaultMutableTreeNode cn = tn(c);
                    steps(cn, els);
                    tn.add(cn);
                }
            } else if (s.m.containsKey("field") && s.list("lanes", false) != null) {
                for (Object lo : s.list("lanes", false)) {
                    if (lo instanceof DJson.Obj) {
                        Node l = new Node(Kind.LANE);
                        l.obj = (DJson.Obj) lo;
                        l.list = s.list("lanes", false);
                        tn.add(tn(l));
                    }
                }
            }
            parent.add(tn);
        }
    }

    /** The most specific tree node whose object covers this line of the written text. */
    private DefaultMutableTreeNode nodeForLine(int line) {
        List<Map.Entry<Object, int[]>> cands = new ArrayList<Map.Entry<Object, int[]>>();
        for (Map.Entry<Object, int[]> e : written.spans.entrySet()) {
            if (line >= e.getValue()[0] && line <= e.getValue()[1]) {
                cands.add(e);
            }
        }
        java.util.Collections.sort(cands, new java.util.Comparator<Map.Entry<Object, int[]>>() {
            @Override
            public int compare(Map.Entry<Object, int[]> a, Map.Entry<Object, int[]> b) {
                return (a.getValue()[1] - a.getValue()[0]) - (b.getValue()[1] - b.getValue()[0]);
            }
        });
        DefaultMutableTreeNode top = (DefaultMutableTreeNode) treeModel.getRoot();
        for (Map.Entry<Object, int[]> e : cands) {
            Object o = e.getKey();
            DefaultMutableTreeNode t = find(top, o);
            if (t != null) {
                return t;
            }
            if (o == root.get("timing") || o == root.get("encoding")) {
                return find(top, Kind.TIMING);
            }
            if (o == root.get("electrical")) {
                return find(top, Kind.ELECTRICAL);
            }
            if (o == root.get("roles") || o == root.get("transmitters")) {
                return find(top, Kind.ROLES);
            }
            if (o == root.get("lines")) {
                return find(top, Kind.LINES);
            }
            if (o == root) {
                // a top-level value such as "name": find which key is on this line
                return find(top, Kind.PROTOCOL);
            }
        }
        return null;
    }

    static String label(Node n) {
        DJson.Obj o = n.obj;
        switch (n.kind) {
            case PROTOCOL:
                return "Protocol: " + nz(o.str("name"), "(no name)");
            case ROLES:
                return "Roles: " + join(o.list("roles", false));
            case TIMING:
                DJson.Obj t = o.obj("timing", false);
                DJson.Obj e = o.obj("encoding", false);
                return "Timing: " + (t == null ? "?" : nz(t.str("bitRate"), "?")) + " bit/s, " + (e == null ? "?" : nz(e.str("type"), "?"));
            case ELECTRICAL:
                return o.obj("electrical", false) == null ? "Electrical (defaults)" : "Electrical";
            case LINES:
                return "Lines";
            case LINE:
                return nz(o.str("name"), "?") + "  " + nz(o.str("drive"), "pushpull") + ", idle " + nz(o.str("idle"), "?");
            case CONDITIONS:
                return "Conditions";
            case CONDITION:
                return n.key;
            case FRAME:
                return "Frame";
            case LANE:
                return "lane " + nz(o.str("name"), "?") + " on " + nz(o.str("line"), "?");
            case CASE:
                return "case " + n.key;
            case ELSE:
                return "else";
            case PARAMS:
                return "Params";
            case PARAM:
                return n.key + " = " + nz(o.str("default"), "?");
            case DEVICES:
                return "Devices (I2C chips)";
            case DEVICE:
                return nz(o.str("type"), "?") + " at " + nz(o.str("address"), "?");
            default:
                return stepLabel(o);
        }
    }

    static String stepLabel(DJson.Obj s) {
        if (s.m.containsKey("set")) {
            return "set " + s.str("set") + " = " + nz(s.str("to"), "?") + "  (" + nz(s.str("hold"), "?") + " bit)"
                    + (s.str("label") != null ? "  " + s.str("label") : "");
        }
        if (s.m.containsKey("cond")) {
            Object c = s.get("cond");
            return "cond " + (c instanceof List ? join(s.list("cond", false)).replace(", ", " | ") : String.valueOf(c));
        }
        if (s.m.containsKey("field")) {
            return "field " + s.str("field") + "  (" + nz(s.str("width"), "?") + " bit"
                    + (s.str("compute") != null ? ", " + s.str("compute") : "") + ")";
        }
        if (s.m.containsKey("repeat")) {
            return "repeat " + s.str("repeat") + "  × " + (s.str("count") != null ? s.str("count")
                    : s.str("countFrom") != null ? s.str("countFrom") : "?");
        }
        if (s.m.containsKey("switch")) {
            return "switch on " + s.str("switch");
        }
        return "(unknown step)";
    }

    private static String nz(String s, String d) {
        return s == null || s.isEmpty() ? d : s;
    }

    private static String join(List<Object> l) {
        if (l == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Object o : l) {
            sb.append(sb.length() > 0 ? ", " : "").append(o);
        }
        return sb.toString();
    }

    /** Tree icons and colours; nodes with problems are shown in red. */
    private final class Renderer extends DefaultTreeCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean leaf, int row, boolean focus) {
            super.getTreeCellRendererComponent(t, v, sel, exp, leaf, row, focus);
            Object u = ((DefaultMutableTreeNode) v).getUserObject();
            if (!(u instanceof Node)) {
                return this;
            }
            Node n = (Node) u;
            setText(label(n));
            String icon;
            switch (n.kind) {
                case PROTOCOL:
                case ROLES:
                case TIMING:
                case ELECTRICAL:
                    icon = "about";
                    break;
                case LINES:
                case LINE:
                    icon = "fit";
                    break;
                case FRAME:
                case CONDITIONS:
                case PARAMS:
                case DEVICES:
                    icon = "table";
                    break;
                default:
                    icon = "text";
            }
            setIcon(Theme.icon(icon, 16));
            if (!sel) {
                setForeground(hasProblem(n) ? Theme.ERROR : n.kind == Kind.STEP || n.kind == Kind.LANE ? Theme.TEXT : Theme.ACCENT);
            }
            setBackgroundNonSelectionColor(Theme.BG);
            setBackgroundSelectionColor(Theme.SELECT);
            setTextSelectionColor(Theme.TEXT);
            setBorderSelectionColor(null);
            return this;
        }
    }

    private boolean hasProblem(Node n) {
        return badObjects.contains(identity(n));
    }

    private Node selectedNode() {
        TreePath tp = tree.getSelectionPath();
        if (tp == null) {
            return null;
        }
        Object u = ((DefaultMutableTreeNode) tp.getLastPathComponent()).getUserObject();
        return u instanceof Node ? (Node) u : null;
    }

    // ------------------------------------------------------------ add / delete / move

    private List<String> names(String listKey, String nameKey) {
        List<String> out = new ArrayList<String>();
        List<Object> l = root.list(listKey, false);
        if (l != null) {
            for (Object o : l) {
                if (o instanceof DJson.Obj && ((DJson.Obj) o).str(nameKey) != null) {
                    out.add(((DJson.Obj) o).str(nameKey));
                } else if (o instanceof String) {
                    out.add((String) o);
                }
            }
        }
        return out;
    }

    private List<String> lineNames() {
        return names("lines", "name");
    }

    private List<String> roleNames() {
        return names("roles", null);
    }

    private List<String> condNames() {
        DJson.Obj c = root.obj("conditions", false);
        return c == null ? new ArrayList<String>() : new ArrayList<String>(c.m.keySet());
    }

    private String first(List<String> l, String d) {
        return l.isEmpty() ? d : l.get(0);
    }

    private static String unique(java.util.Collection<String> taken, String base) {
        if (!taken.contains(base)) {
            return base;
        }
        for (int i = 2; ; i++) {
            if (!taken.contains(base + i)) {
                return base + i;
            }
        }
    }

    private JPopupMenu addMenu() {
        JPopupMenu m = new JPopupMenu();
        final Node n = selectedNode();
        if (n == null) {
            return m;
        }
        switch (n.kind) {
            case LINES:
            case LINE:
                item(m, "Line", new Runnable() {
                    @Override
                    public void run() {
                        List<Object> l = root.list("lines", true);
                        DJson.Obj o = new DJson.Obj();
                        o.set("name", unique(lineNames(), "LINE"));
                        o.set("drive", "pushpull");
                        o.set("idle", new DJson.Num("1"));
                        o.set("owner", first(roleNames(), null));
                        insert(l, n.kind == Kind.LINE ? n.obj : null, o);
                    }
                });
                break;
            case CONDITIONS:
            case CONDITION:
                item(m, "Condition", new Runnable() {
                    @Override
                    public void run() {
                        DJson.Obj cs = root.obj("conditions", true);
                        DJson.Obj c = new DJson.Obj();
                        c.set("caption", "");
                        List<Object> st = c.list("steps", true);
                        st.add(newSet());
                        cs.m.put(unique(cs.m.keySet(), "COND"), c);
                        structural(c);
                    }
                });
                if (n.kind == Kind.CONDITION) {
                    item(m, "Set step (in " + n.key + ")", new Runnable() {
                        @Override
                        public void run() {
                            insert(n.inner, null, newSet());
                        }
                    });
                }
                break;
            case PARAMS:
            case PARAM:
                item(m, "Param", new Runnable() {
                    @Override
                    public void run() {
                        DJson.Obj ps = root.obj("params", true);
                        DJson.Obj p = new DJson.Obj();
                        p.set("default", new DJson.Num("1"));
                        p.set("max", new DJson.Num("16"));
                        ps.m.put(unique(ps.m.keySet(), "PARAM"), p);
                        structural(p);
                    }
                });
                break;
            case DEVICES:
            case DEVICE:
                item(m, "Device (I2C chip)", new Runnable() {
                    @Override
                    public void run() {
                        DJson.Obj d = new DJson.Obj();
                        d.set("type", "eeprom24c02");
                        d.set("address", "0x50");
                        insert(root.list("devices", true), n.kind == Kind.DEVICE ? n.obj : null, d);
                    }
                });
                break;
            case FRAME:
            case STEP:
            case CASE:
            case ELSE:
            case LANE: {
                // where new steps go: inside a container that is selected, else after the selected step
                final List<Object> into;
                final DJson.Obj after;
                if (n.kind == Kind.STEP && n.obj.m.containsKey("repeat")) {
                    into = n.inner;
                    after = null;
                } else if (n.kind == Kind.STEP || n.kind == Kind.LANE) {
                    Node s = n;
                    if (n.kind == Kind.LANE) {
                        s = (Node) ((DefaultMutableTreeNode) ((DefaultMutableTreeNode) tree.getSelectionPath()
                                .getLastPathComponent()).getParent()).getUserObject();
                    }
                    into = s.list;
                    after = s.obj;
                } else {
                    into = n.inner;
                    after = null;
                }
                final boolean inCondition = isInCondition(into);
                item(m, "Set a line", new Runnable() {
                    @Override
                    public void run() {
                        insert(into, after, newSet());
                    }
                });
                if (!inCondition) {
                    item(m, "Condition (START, STOP...)", new Runnable() {
                        @Override
                        public void run() {
                            DJson.Obj s = new DJson.Obj();
                            List<String> cn = condNames();
                            if (cn.isEmpty()) {
                                DJson.Obj cs = root.obj("conditions", true);
                                DJson.Obj c = new DJson.Obj();
                                c.list("steps", true).add(newSet());
                                cs.m.put("START", c);
                                cn.add("START");
                            }
                            s.set("cond", cn.get(0));
                            insert(into, after, s);
                        }
                    });
                    item(m, "Field (data bits)", new Runnable() {
                        @Override
                        public void run() {
                            DJson.Obj s = new DJson.Obj();
                            s.set("field", unique(fieldNames(), "DATA"));
                            s.set("width", new DJson.Num("8"));
                            s.set("order", "msb");
                            s.set("line", first(lineNames(), null));
                            insert(into, after, s);
                        }
                    });
                    item(m, "Repeat", new Runnable() {
                        @Override
                        public void run() {
                            DJson.Obj s = new DJson.Obj();
                            s.set("repeat", "data");
                            s.set("count", new DJson.Num("2"));
                            DJson.Obj f = new DJson.Obj();
                            f.set("field", unique(fieldNames(), "DATA"));
                            f.set("width", new DJson.Num("8"));
                            f.set("line", first(lineNames(), null));
                            s.list("steps", true).add(f);
                            insert(into, after, s);
                        }
                    });
                    item(m, "Switch (choose by a field's value)", new Runnable() {
                        @Override
                        public void run() {
                            DJson.Obj s = new DJson.Obj();
                            s.set("switch", "TYPE");
                            DJson.Obj cases = s.obj("cases", true);
                            cases.m.put("0", new ArrayList<Object>());
                            cases.m.put("1", new ArrayList<Object>());
                            insert(into, after, s);
                        }
                    });
                }
                if (n.kind == Kind.STEP && n.obj.m.containsKey("switch")) {
                    m.addSeparator();
                    item(m, "Case", new Runnable() {
                        @Override
                        public void run() {
                            DJson.Obj cases = n.obj.obj("cases", true);
                            int k = 0;
                            while (cases.m.containsKey(String.valueOf(k))) {
                                k++;
                            }
                            List<Object> l = new ArrayList<Object>();
                            cases.m.put(String.valueOf(k), l);
                            structural(l);
                        }
                    });
                    if (n.obj.list("else", false) == null) {
                        item(m, "Else (any other value)", new Runnable() {
                            @Override
                            public void run() {
                                structural(n.obj.list("else", true));
                            }
                        });
                    }
                }
                if ((n.kind == Kind.STEP && n.obj.m.containsKey("field")) || n.kind == Kind.LANE) {
                    m.addSeparator();
                    final Node f = n.kind == Kind.LANE
                            ? (Node) ((DefaultMutableTreeNode) ((DefaultMutableTreeNode) tree.getSelectionPath()
                                    .getLastPathComponent()).getParent()).getUserObject() : n;
                    item(m, "Lane (send on several lines at once, like SPI)", new Runnable() {
                        @Override
                        public void run() {
                            addLane(f.obj);
                        }
                    });
                }
                break;
            }
            default:
                break;
        }
        return m;
    }

    /** Every field name in the frame, to give new fields a name of their own. */
    private List<String> fieldNames() {
        List<String> out = new ArrayList<String>();
        collectFields(root.list("frame", false), out);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static void collectFields(List<Object> steps, List<String> out) {
        if (steps == null) {
            return;
        }
        for (Object o : steps) {
            if (!(o instanceof DJson.Obj)) {
                continue;
            }
            DJson.Obj s = (DJson.Obj) o;
            if (s.str("field") != null) {
                out.add(s.str("field"));
            }
            collectFields(s.list("steps", false), out);
            collectFields(s.list("else", false), out);
            DJson.Obj cases = s.obj("cases", false);
            if (cases != null) {
                for (Object v : cases.m.values()) {
                    if (v instanceof List) {
                        collectFields((List<Object>) v, out);
                    }
                }
            }
        }
    }

    private boolean isInCondition(List<Object> l) {
        DJson.Obj cs = root.obj("conditions", false);
        if (cs == null) {
            return false;
        }
        for (Object c : cs.m.values()) {
            if (c instanceof DJson.Obj && ((DJson.Obj) c).get("steps") == l) {
                return true;
            }
        }
        return false;
    }

    private DJson.Obj newSet() {
        DJson.Obj s = new DJson.Obj();
        s.set("set", first(lineNames(), "LINE"));
        s.set("to", new DJson.Num("0"));
        s.set("hold", new DJson.Num("1"));
        return s;
    }

    /** Turns a single-line field into a lanes field (the first lane takes over line/by/default/last). */
    private void addLane(DJson.Obj f) {
        List<Object> lanes = f.list("lanes", false);
        if (lanes == null) {
            lanes = new ArrayList<Object>();
            DJson.Obj l0 = new DJson.Obj();
            l0.set("name", f.str("field"));
            for (String k : new String[]{"line", "by", "default", "last"}) {
                l0.set(k, f.get(k));
                f.m.remove(k);
            }
            lanes.add(l0);
            f.m.put("lanes", lanes);
        }
        DJson.Obj l = new DJson.Obj();
        List<String> used = new ArrayList<String>();
        for (Object o : lanes) {
            if (o instanceof DJson.Obj && ((DJson.Obj) o).str("name") != null) {
                used.add(((DJson.Obj) o).str("name"));
            }
        }
        l.set("name", unique(used, "LANE"));
        l.set("line", lineNames().size() > lanes.size() ? lineNames().get(lanes.size()) : first(lineNames(), null));
        lanes.add(l);
        structural(l);
    }

    private static void item(JPopupMenu m, String text, final Runnable r) {
        JMenuItem it = new JMenuItem(text);
        it.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
        m.add(it);
    }

    private void insert(List<Object> l, Object after, Object o) {
        int i = after == null ? -1 : indexOf(l, after);
        l.add(i < 0 ? l.size() : i + 1, o);
        structural(o);
    }

    private static int indexOf(List<Object> l, Object o) {
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i) == o) {
                return i;
            }
        }
        return -1;
    }

    /** The structure changed: rebuild the tree, select this object, check. */
    private void structural(Object select) {
        rebuildTree(select);
        check();
    }

    private void delete() {
        Node n = selectedNode();
        if (n == null) {
            return;
        }
        switch (n.kind) {
            case LINE:
            case DEVICE:
            case STEP:
            case LANE: {
                int i = indexOf(n.list, n.obj);
                n.list.remove(i);
                Object next = n.list.isEmpty() ? null : n.list.get(Math.min(i, n.list.size() - 1));
                if (n.kind == Kind.LANE && n.list.size() == 1) {
                    // back to a single-line field
                    DJson.Obj only = (DJson.Obj) n.list.get(0);
                    DJson.Obj field = parentField(n.list);
                    if (field != null) {
                        field.m.remove("lanes");
                        for (String k : new String[]{"line", "by", "default", "last"}) {
                            field.set(k, only.get(k));
                        }
                        next = field;
                    }
                }
                structural(next);
                break;
            }
            case CONDITION:
            case PARAM:
            case CASE:
                if (n.kind == Kind.CONDITION && JOptionPane.showConfirmDialog(this, "Delete condition " + n.key + "?",
                        getTitle(), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                    return;
                }
                n.owner.m.remove(n.key);
                structural(n.kind == Kind.CASE ? n.obj : null);
                break;
            case ELSE:
                n.obj.m.remove("else");
                structural(n.obj);
                break;
            case ELECTRICAL:
                root.m.remove("electrical");
                structural(Kind.ELECTRICAL);
                break;
            default:
                break;
        }
    }

    private DJson.Obj parentField(List<Object> lanes) {
        DefaultMutableTreeNode t = (DefaultMutableTreeNode) tree.getSelectionPath().getLastPathComponent();
        Object u = ((DefaultMutableTreeNode) t.getParent()).getUserObject();
        return u instanceof Node ? ((Node) u).obj : null;
    }

    private void move(int d) {
        Node n = selectedNode();
        if (n == null) {
            return;
        }
        if (n.list != null) {
            int i = indexOf(n.list, n.obj);
            int j = i + d;
            if (i < 0 || j < 0 || j >= n.list.size()) {
                return;
            }
            n.list.set(i, n.list.get(j));
            n.list.set(j, n.obj);
            structural(n.obj);
        } else if (n.owner != null && n.key != null) {
            List<String> keys = new ArrayList<String>(n.owner.m.keySet());
            int i = keys.indexOf(n.key);
            int j = i + d;
            if (j < 0 || j >= keys.size()) {
                return;
            }
            keys.set(i, keys.get(j));
            keys.set(j, n.key);
            LinkedHashMap<String, Object> copy = new LinkedHashMap<String, Object>(n.owner.m);
            n.owner.m.clear();
            for (String k : keys) {
                n.owner.m.put(k, copy.get(k));
            }
            structural(n.kind == Kind.CASE ? n.inner : n.obj);
        }
    }

    private void duplicate() {
        Node n = selectedNode();
        if (n == null) {
            return;
        }
        if (n.list != null) {
            Object c = DJson.copy(n.obj);
            if (n.kind == Kind.LINE) {
                ((DJson.Obj) c).set("name", unique(lineNames(), nz(n.obj.str("name"), "LINE")));
            }
            insert(n.list, n.obj, c);
        } else if (n.owner != null && n.key != null) {
            Object c = DJson.copy(n.owner.m.get(n.key));
            String k = unique(n.owner.m.keySet(), n.kind == Kind.CASE ? n.key + "0" : n.key);
            n.owner.m.put(k, c);
            structural(c);
        }
    }

    // ------------------------------------------------------------ the form

    private static final String[] INTROS = {
        "The protocol's name, description and the example the Send box starts with.",
        "Roles are everyone who can drive a line: a master and a slave, a sender, several CAN nodes...",
        "How fast bits go, and how they are put on the wire.",
        "The electrical model for the scope's real-edges view. Empty values use sensible defaults.",
        "The wires of the bus. Add one with the Add button below the tree.",
        "One wire. Open-drain lines are only ever pulled low; the pull-up makes the 1.",
        "Named groups of line changes, like START and STOP. Use them in the frame with a Condition step.",
        "A named group of 'set' steps. Its name is the tree label; rename it here.",
        "The frame: what happens on the wire, step by step, for each line of the Send box.",
        "A step of the frame.",
        "One lane of a field: bits on one line, sent at the same time as the other lanes (SPI MOSI and MISO).",
        "Steps used when the switch field has this value.",
        "Steps used when the switch field has any other value.",
        "Params are values in the Send box that are not on the wire, such as how many bytes to read.",
        "A value for the Send box that is not on the wire.",
        "Simulated I2C chips that answer on the bus by themselves (I2C protocols only).",
        "A simulated I2C chip."
    };

    private void showForm() {
        Node n = selectedNode();
        selected = n;
        form.removeAll();
        if (n == null || root == null) {
            formTitle.setText(" ");
            formHelp.setText(" ");
            form.revalidate();
            form.repaint();
            return;
        }
        formTitle.setText(label(n));
        formHelp.setText("<html><div style='width:360px'>" + INTROS[n.kind.ordinal()] + "</div></html>");
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.insets = new Insets(4, 0, 4, 8);
        c.anchor = GridBagConstraints.NORTHWEST;
        switch (n.kind) {
            case PROTOCOL:
                fields(Schema.PROTOCOL, root, c);
                break;
            case ROLES:
                fields(Schema.ROLES, root, c);
                break;
            case TIMING: {
                fields(Schema.TIMING, root, c);
                DJson.Obj e = root.obj("encoding", false);
                fields(Schema.encoding(e == null ? "nrz" : e.str("type")), root, c);
                break;
            }
            case ELECTRICAL:
                fields(Schema.ELECTRICAL, root, c);
                break;
            case LINE:
                fields(Schema.LINE, n.obj, c);
                break;
            case CONDITION:
                keyField("Name", n, c, "The name used in cond steps, e.g. START.");
                fields(Schema.CONDITION, n.obj, c);
                break;
            case PARAM:
                keyField("Name", n, c, "The name used in the Send box, e.g. READ.");
                fields(Schema.PARAM, n.obj, c);
                break;
            case CASE:
                keyField("When the value is", n, c, "The field value for this case, e.g. 0 or 1.");
                break;
            case DEVICE:
                fields(Schema.DEVICE, n.obj, c);
                break;
            case LANE:
                fields(Schema.LANE, n.obj, c);
                break;
            case STEP: {
                DJson.Obj s = n.obj;
                if (s.m.containsKey("set")) {
                    fields(Schema.SET, s, c);
                } else if (s.m.containsKey("cond")) {
                    fields(Schema.CONDSTEP, s, c);
                } else if (s.m.containsKey("field")) {
                    fields(Schema.field(s.list("lanes", false) != null), s, c);
                } else if (s.m.containsKey("repeat")) {
                    fields(Schema.REPEAT, s, c);
                } else if (s.m.containsKey("switch")) {
                    fields(Schema.SWITCH, s, c);
                }
                break;
            }
            default:
                break;
        }
        form.revalidate();
        form.repaint();
    }

    private void fields(List<F> specs, DJson.Obj obj, GridBagConstraints c) {
        for (F f : specs) {
            row(f, obj, f.key, c);
        }
    }

    /** Reads a key; "timing.bitRate" reads inside the timing object. */
    static Object getPath(DJson.Obj o, String key) {
        int dot = key.indexOf('.');
        if (dot < 0) {
            return o.get(key);
        }
        DJson.Obj sub = o.obj(key.substring(0, dot), false);
        return sub == null ? null : sub.get(key.substring(dot + 1));
    }

    /** Writes a key; a section object is made when needed and dropped when it becomes empty. */
    static void setPath(DJson.Obj o, String key, Object v) {
        int dot = key.indexOf('.');
        if (dot < 0) {
            o.set(key, v);
            return;
        }
        String sec = key.substring(0, dot);
        DJson.Obj sub = o.obj(sec, v != null);
        if (sub == null) {
            return;
        }
        sub.set(key.substring(dot + 1), v);
        if (sub.m.isEmpty() && !"timing".equals(sec) && !"encoding".equals(sec)) {
            o.m.remove(sec);
        }
    }

    private void row(final F f, final DJson.Obj target, final String key, GridBagConstraints c) {
        c.gridx = 0;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        JLabel l = new JLabel(f.label);
        l.setToolTipText(f.help);
        form.add(l, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        JComponent ed = editor(f, target, key);
        ed.setToolTipText("<html><div style='width:300px'>" + Theme.esc(f.help) + "</div></html>");
        form.add(ed, c);
        c.gridy++;
        c.gridx = 1;
        c.insets = new Insets(0, 0, 6, 8);
        JLabel h = new JLabel("<html><div style='width:220px'>" + Theme.esc(f.help) + "</div></html>");
        h.setForeground(Theme.TEXT_DIM);
        h.setFont(h.getFont().deriveFont(11f));
        form.add(h, c);
        c.insets = new Insets(4, 0, 4, 8);
        c.gridy++;
    }

    /** Field that renames a map key (condition, param, case). */
    private void keyField(String label, final Node n, GridBagConstraints c, String help) {
        c.gridx = 0;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        form.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        final JTextField t = new JTextField(n.key, 20);
        t.getDocument().addDocumentListener(new Doc() {
            @Override
            void changed() {
                String k = t.getText().trim();
                if (k.isEmpty() || k.equals(n.key) || n.owner.m.containsKey(k)) {
                    t.setForeground(k.equals(n.key) ? Theme.TEXT : Theme.ERROR);
                    return;
                }
                t.setForeground(Theme.TEXT);
                LinkedHashMap<String, Object> copy = new LinkedHashMap<String, Object>(n.owner.m);
                n.owner.m.clear();
                for (Map.Entry<String, Object> e : copy.entrySet()) {
                    n.owner.m.put(e.getKey().equals(n.key) ? k : e.getKey(), e.getValue());
                }
                if (n.kind == Kind.CONDITION) {
                    renameCondRefs(root.list("frame", false), n.key, k);
                    for (Object o : n.owner.m.values()) {
                        if (o instanceof DJson.Obj && n.key.equals(((DJson.Obj) o).str("followedBy"))) {
                            ((DJson.Obj) o).set("followedBy", k);
                        }
                    }
                }
                n.key = k;
                labelsChanged();
                DesignerFrame.this.changed();
            }
        });
        form.add(t, c);
        c.gridy++;
        c.gridx = 1;
        JLabel h = new JLabel("<html><div style='width:250px'>" + Theme.esc(help + (n.kind == Kind.CONDITION
                ? " Cond steps that use the old name are renamed too." : "")) + "</div></html>");
        h.setForeground(Theme.TEXT_DIM);
        h.setFont(h.getFont().deriveFont(11f));
        form.add(h, c);
        c.gridy++;
    }

    @SuppressWarnings("unchecked")
    private static void renameCondRefs(List<Object> steps, String from, String to) {
        if (steps == null) {
            return;
        }
        for (Object o : steps) {
            if (!(o instanceof DJson.Obj)) {
                continue;
            }
            DJson.Obj s = (DJson.Obj) o;
            Object c = s.get("cond");
            if (from.equals(c)) {
                s.set("cond", to);
            } else if (c instanceof List) {
                List<Object> l = (List<Object>) c;
                for (int i = 0; i < l.size(); i++) {
                    if (from.equals(l.get(i))) {
                        l.set(i, to);
                    }
                }
            }
            List<Object> until = s.list("until", false);
            if (until != null) {
                for (int i = 0; i < until.size(); i++) {
                    if (from.equals(until.get(i))) {
                        until.set(i, to);
                    }
                }
            }
            renameCondRefs(s.list("steps", false), from, to);
            renameCondRefs(s.list("else", false), from, to);
            DJson.Obj cases = s.obj("cases", false);
            if (cases != null) {
                for (Object v : cases.m.values()) {
                    if (v instanceof List) {
                        renameCondRefs((List<Object>) v, from, to);
                    }
                }
            }
        }
    }

    /** Tree labels may have changed: repaint them without rebuilding (the form keeps its focus). */
    private void labelsChanged() {
        DefaultMutableTreeNode r = (DefaultMutableTreeNode) treeModel.getRoot();
        java.util.Enumeration<?> e = r.breadthFirstEnumeration();
        while (e.hasMoreElements()) {
            treeModel.nodeChanged((javax.swing.tree.TreeNode) e.nextElement());
        }
        Node n = selectedNode();
        if (n != null) {
            formTitle.setText(label(n));
        }
    }

    private JComponent editor(final F f, final DJson.Obj target, final String key) {
        final String cur = display(f, getPath(target, key));
        switch (f.kind) {
            case AREA: {
                final JTextArea a = new JTextArea(cur, f.key.equals("example") ? 4 : 3, 12);
                a.setLineWrap(true);
                a.setWrapStyleWord(!f.key.equals("example"));
                if (f.key.equals("example")) {
                    a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                }
                a.getDocument().addDocumentListener(new Doc() {
                    @Override
                    void changed() {
                        put(f, target, key, a.getText());
                    }
                });
                JScrollPane sp = new JScrollPane(a);
                sp.setPreferredSize(new Dimension(180, f.key.equals("example") ? 84 : 66));
                return sp;
            }
            case CHOICE:
            case NUMCHOICE:
            case BOOL: {
                String[] opts = f.kind == Schema.Kind.BOOL ? new String[]{"", "true", "false"} : f.options;
                final JComboBox<String> cb = new JComboBox<String>(opts);
                boolean found = false;
                for (String o : opts) {
                    found |= o.equals(cur);
                }
                if (!found && !cur.isEmpty()) {
                    cb.addItem(cur);
                }
                cb.setSelectedItem(cur);
                cb.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        put(f, target, key, (String) cb.getSelectedItem());
                        if (f.rebuild) {
                            SwingUtilities.invokeLater(new Runnable() {
                                @Override
                                public void run() {
                                    showForm();
                                }
                            });
                        }
                    }
                });
                return cb;
            }
            case ROLE:
            case LINE:
            case COND: {
                List<String> opts = f.kind == Schema.Kind.ROLE ? roleNames() : f.kind == Schema.Kind.LINE ? lineNames() : condNames();
                final JComboBox<String> cb = new JComboBox<String>();
                cb.setEditable(true);
                cb.addItem("");
                for (String o : opts) {
                    cb.addItem(o);
                }
                cb.setSelectedItem(cur);
                final JTextComponent ed = (JTextComponent) cb.getEditor().getEditorComponent();
                ed.getDocument().addDocumentListener(new Doc() {
                    @Override
                    void changed() {
                        put(f, target, key, ed.getText());
                    }
                });
                cb.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        Object v = cb.getSelectedItem();
                        put(f, target, key, v == null ? "" : v.toString());
                    }
                });
                return cb;
            }
            case COLOR: {
                JPanel p = new JPanel(new BorderLayout(4, 0));
                final JTextField t = new JTextField(cur, 10);
                final JButton sw = new JButton("  ");
                sw.setFocusable(false);
                swatch(sw, cur);
                t.getDocument().addDocumentListener(new Doc() {
                    @Override
                    void changed() {
                        put(f, target, key, t.getText());
                        swatch(sw, t.getText());
                    }
                });
                sw.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        Color c0 = parseColor(t.getText());
                        Color c = JColorChooser.showDialog(DesignerFrame.this, "Trace colour", c0 == null ? Color.WHITE : c0);
                        if (c != null) {
                            t.setText(String.format("#%06X", c.getRGB() & 0xFFFFFF));
                        }
                    }
                });
                p.add(t, BorderLayout.CENTER);
                p.add(sw, BorderLayout.EAST);
                return p;
            }
            default: {
                final JTextField t = new JTextField(cur, 8);
                if (f.kind == Schema.Kind.COUNT || f.kind == Schema.Kind.INT || f.kind == Schema.Kind.DECIMAL
                        || f.kind == Schema.Kind.VALUE) {
                    t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                }
                t.getDocument().addDocumentListener(new Doc() {
                    @Override
                    void changed() {
                        put(f, target, key, t.getText());
                    }
                });
                return t;
            }
        }
    }

    private static void swatch(JButton b, String s) {
        Color c = parseColor(s);
        b.setBackground(c == null ? Theme.RAISED : c);
        b.setOpaque(true);
        b.setContentAreaFilled(c == null);
    }

    private static Color parseColor(String s) {
        try {
            return s == null || !s.trim().matches("#[0-9A-Fa-f]{6}") ? null : Color.decode(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The value as the form shows it. */
    @SuppressWarnings("unchecked")
    static String display(F f, Object v) {
        if (v == null) {
            return "";
        }
        if ((f.kind == Schema.Kind.MEANING || f.kind == Schema.Kind.LEVELS) && v instanceof DJson.Obj) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Object> e : ((DJson.Obj) v).m.entrySet()) {
                sb.append(sb.length() > 0 ? "; " : "").append(e.getKey()).append(" = ").append(e.getValue());
            }
            return sb.toString();
        }
        if (v instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object o : (List<Object>) v) {
                sb.append(sb.length() > 0 ? ", " : "").append(o);
            }
            return sb.toString();
        }
        if (f.kind == Schema.Kind.VALUES && v instanceof String) {
            return "\"" + v + "\"";
        }
        return String.valueOf(v);
    }

    /** Writes what the user typed into the tree, in the right JSON type. */
    private void put(F f, DJson.Obj target, String key, String text) {
        if (building) {
            return;
        }
        String t = text == null ? "" : text;
        Object v;
        switch (f.kind) {
            case TEXT:
            case AREA:
            case CHOICE:
            case ROLE:
            case LINE:
            case COND:
            case COLOR:
                v = t.trim().isEmpty() ? null : f.kind == Schema.Kind.AREA ? t : t.trim();
                break;
            case BOOL:
                v = t.isEmpty() ? null : Boolean.valueOf(t);
                break;
            case INT:
            case DECIMAL:
            case VALUE:
            case NUMCHOICE:
            case COUNT:
                v = DJson.value(t);
                break;
            case NAMES: {
                List<Object> l = new ArrayList<Object>();
                for (String p : t.split(",")) {
                    if (!p.trim().isEmpty()) {
                        l.add(p.trim());
                    }
                }
                v = l.isEmpty() ? null : l;
                break;
            }
            case CONDLIST: {
                List<Object> l = new ArrayList<Object>();
                for (String p : t.split(",")) {
                    if (!p.trim().isEmpty()) {
                        l.add(p.trim());
                    }
                }
                v = l.isEmpty() ? null : l.size() == 1 ? l.get(0) : l;
                break;
            }
            case MEANING: {
                DJson.Obj o = new DJson.Obj();
                for (String p : t.split(";")) {
                    int eq = p.indexOf('=');
                    if (eq > 0 && !p.substring(0, eq).trim().isEmpty()) {
                        o.m.put(p.substring(0, eq).trim(), p.substring(eq + 1).trim());
                    }
                }
                v = o.m.isEmpty() ? null : o;
                break;
            }
            case LEVELS: {
                DJson.Obj o = new DJson.Obj();
                for (String p : t.split(";")) {
                    int eq = p.indexOf('=');
                    if (eq > 0 && !p.substring(0, eq).trim().isEmpty()) {
                        Object lv = DJson.value(p.substring(eq + 1));
                        o.m.put(p.substring(0, eq).trim(), lv == null ? new DJson.Num("0") : lv);
                    }
                }
                v = o.m.isEmpty() ? null : o;
                break;
            }
            case VALUES: {
                String s = t.trim();
                if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
                    v = s.substring(1, s.length() - 1);
                } else {
                    List<Object> l = new ArrayList<Object>();
                    for (String p : s.split(",")) {
                        Object x = DJson.value(p);
                        if (x != null) {
                            l.add(x);
                        }
                    }
                    v = l.isEmpty() ? null : l;
                }
                break;
            }
            default:
                v = t;
        }
        setPath(target, key, v);
        labelsChanged();
        changed();
    }

    /** A panel that is as wide as the scroll pane showing it, so forms wrap instead of scrolling sideways. */
    private static final class WidthPanel extends JPanel implements javax.swing.Scrollable {
        private static final long serialVersionUID = 1L;

        WidthPanel() {
            super(new BorderLayout());
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) {
            return r.height;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /** DocumentListener that only cares that something changed. */
    abstract static class Doc implements DocumentListener {
        abstract void changed();

        @Override
        public void insertUpdate(DocumentEvent e) {
            changed();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            changed();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            changed();
        }
    }

    // ------------------------------------------------------------ for tests

    /** The current definition as text. */
    public String currentText() {
        return text();
    }

    /** The loader's verdict on the current definition. */
    public DefLoader.Result currentResult() {
        check();
        return lastResult;
    }
}
