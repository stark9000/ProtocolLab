/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.text.BadLocationException;
import protocollab.ProtocolLab;
import protocollab.engine.Analog;
import protocollab.engine.Breakpoint;
import protocollab.engine.Decoder;
import protocollab.engine.Encoder;
import protocollab.engine.Item;
import protocollab.engine.Simulation;
import protocollab.engine.Transaction;
import protocollab.io.VcdWriter;
import protocollab.json.JsonParser;
import protocollab.model.DefLoader;
import protocollab.model.Problem;
import protocollab.model.ProtocolDef;

/** Main window: protocol choice, what to send, the stepping scope, captions and the decoded log. */
public final class MainFrame extends JFrame implements protocollab.learn.LessonHost {

    private static final long serialVersionUID = 1L;

    /** A protocol the user can pick: built-in or opened from a file. */
    static final class Entry {
        /** Made in the designer and not (yet) from a file. */
        boolean designer;
        String title;
        /** Resource file name for built-ins, e.g. "i2c_write.json". */
        String resource;
        String text;
        File file;
        DefLoader.Result result;

        @Override
        public String toString() {
            return title + (result != null && !result.ok() ? "  (has errors)" : "");
        }
    }

    enum Granularity {
        BIT("Bit"), FIELD("Field"), FRAME("Frame");
        final String label;

        Granularity(String l) {
            label = l;
        }

        @Override
        public String toString() {
            return "Step by " + label.toLowerCase();
        }
    }

    private final JComboBox<Entry> protocolBox = new JComboBox<Entry>();
    private final JComboBox<Granularity> granBox = new JComboBox<Granularity>(Granularity.values());
    private final JTextArea sendArea = new JTextArea(8, 30);
    private final JLabel sendHelp = new JLabel();
    private final JTextArea sendErrors = new JTextArea(3, 30);
    private final JTextArea defArea = new JTextArea();
    private final DefaultListModel<Problem> problemModel = new DefaultListModel<Problem>();
    private final JList<Problem> problemList = new JList<Problem>(problemModel);
    private final JTextArea aboutArea = new JTextArea();
    /** About text for the protocol, before any device activity is added. */
    private String aboutBase = "";
    private final ScopePanel scope = new ScopePanel();
    private final JLabel legend = new JLabel(" ");
    private final JLabel stepInfo = new JLabel(" ");
    private final LedStrip ledStrip = new LedStrip();
    private final JTextArea caption = new JTextArea(3, 40);
    private final JLabel status = new JLabel(" ");
    private final LogModel logModel = new LogModel();
    private final JTable logTable = new JTable(logModel);
    private final JButton playButton = new ToolButton("", Theme.icon("play", 20), "Step automatically", false);
    private final JSlider speedSlider = new JSlider(0, SPEEDS.length - 1, 4);
    private final JLabel speedLabel = new JLabel();
    /** Play speeds in milliseconds per step, slowest first. */
    static final int[] SPEEDS = {2500, 1600, 1100, 750, 500, 330, 220, 140, 80, 40};
    private final Timer playTimer;

    private Entry current;
    private Simulation sim;
    private List<Item> frames = new ArrayList<Item>();
    private List<Item> stepList = new ArrayList<Item>();
    private int stepIndex = -1;
    private boolean updatingTable;
    private boolean updatingControls;
    private BreakpointPanel bpPanel;
    private final JButton chipsButton = new ToolButton("Chips...", Theme.icon("definition", 16),
            "Add, remove or change the simulated I2C chips on this bus", false);
    /** The chips each protocol file defines, to reset to. */
    private final java.util.Map<Entry, List<ProtocolDef.DeviceDef>> fileChips =
            new java.util.IdentityHashMap<Entry, List<ProtocolDef.DeviceDef>>();
    private FrameEditor frameEditor;
    private final java.awt.CardLayout sendCards = new java.awt.CardLayout();
    private final JPanel sendCardPanel = new JPanel(sendCards);
    private boolean tableView;
    // hands-on mode
    private HandPanel handPanel;
    private boolean handView;
    /** The Send tab shows an imported recording, and Run decodes it. */
    private boolean captureView;
    private javax.swing.JToggleButton captureViewBtn;
    private CapturePanel capturePanel;
    /** Folder of the last imported or exported file. */
    private File lastFolder;
    private boolean lessonTouchedFaults;
    private javax.swing.JToggleButton textViewBtn;
    private javax.swing.JToggleButton tableViewBtn;
    private javax.swing.JToggleButton handViewBtn;
    private final protocollab.engine.Faults faults = new protocollab.engine.Faults();
    private final javax.swing.DefaultListModel<protocollab.engine.Faults.Fault> faultModel =
            new javax.swing.DefaultListModel<protocollab.engine.Faults.Fault>();
    private final JList<protocollab.engine.Faults.Fault> faultList = new JList<protocollab.engine.Faults.Fault>(faultModel);
    private final javax.swing.JComboBox<String> sampleBox = new javax.swing.JComboBox<String>(SAMPLE_RATES);
    private static final String[] SAMPLE_RATES = {
        "Off: see the wire exactly", "100 MHz", "24 MHz", "10 MHz", "4 MHz", "2 MHz", "1 MHz", "500 kHz", "200 kHz", "100 kHz", "50 kHz", "20 kHz"
    };
    private final java.util.Map<Item, Item> parentOf = new java.util.IdentityHashMap<Item, Item>();
    // lessons
    private final List<protocollab.learn.LessonHost.Events> lessonEvents = new ArrayList<protocollab.learn.LessonHost.Events>();
    private final java.util.Map<String, JComponent> targets = new java.util.HashMap<String, JComponent>();
    private int runGen;
    private Runnable pendingAfterRun;
    private boolean decodeHidden;
    private JTabbedPane tabs;
    private final JPanel leftHolder = new JPanel(new BorderLayout());
    private protocollab.learn.LearnPanel learnPanel;
    private final protocollab.learn.Overlay overlay = new protocollab.learn.Overlay();
    private final protocollab.learn.Progress progress = new protocollab.learn.Progress();
    private ProtocolDef.Electrical elec = new ProtocolDef.Electrical();
    private final JComboBox<Decoder.NumberFormat> fmtBox = new JComboBox<Decoder.NumberFormat>(Decoder.NumberFormat.values());
    private final javax.swing.JCheckBox cbEdges = new javax.swing.JCheckBox("Electrical model (real edges, thresholds)", true);
    private final javax.swing.JCheckBox cbVolts = new javax.swing.JCheckBox("Voltage scale, VIH / VIL lines", true);
    private final javax.swing.JCheckBox cbShapes = new javax.swing.JCheckBox("Datasheet-style bit shapes", false);
    private final javax.swing.JCheckBox cbNumbers = new javax.swing.JCheckBox("Clock pulse numbers", true);
    private final javax.swing.JCheckBox cbMarkers = new javax.swing.JCheckBox("START / STOP boxes, ACK shading", true);
    private final javax.swing.JCheckBox cbDrivers = new javax.swing.JCheckBox("Show each driver as its own trace", false);
    private final JComboBox<String> supplyBox = new JComboBox<String>(new String[]{"1.8", "2.5", "3.3", "5.0"});
    private final javax.swing.JSpinner pullupSpin = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(4.7, 0.1, 1000.0, 0.1));
    private final javax.swing.JSpinner capSpin = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(50.0, 1.0, 10000.0, 10.0));
    private final javax.swing.JSpinner vihSpin = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(70, 10, 95, 5));
    private final javax.swing.JSpinner vilSpin = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(30, 5, 90, 5));
    private final JLabel elecInfo = new JLabel(" ");

    public MainFrame() {
        super(ProtocolLab.APP_NAME);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        playTimer = new Timer(700, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!step(1)) {
                    stopPlay();
                } else if (hitAt(stepIndex) != null) {
                    stopPlay();
                    announceHit(stepIndex);
                }
            }
        });
        setIconImages(Theme.appIcons());
        buildUi();
        loadBuiltins();
        setSize(1280, 800);
        setMinimumSize(new Dimension(900, 600));
        setLocationRelativeTo(null);
    }

    // ------------------------------------------------------------ layout

    private void buildUi() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.add(new JLabel(" Protocol: "));
        protocolBox.setMaximumSize(new Dimension(260, 28));
        // fits the longest built-in name; with Import, Export and About the toolbar must fit 1366 px
        protocolBox.setPreferredSize(new Dimension(224, 28));
        tb.add(protocolBox);
        tb.add(button("Open", "open", "Open a protocol definition (.json) you designed", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openDefinition();
            }
        }));
        tb.add(button("Design", "definition", "Open the protocol designer with this protocol: change it, or build your own without writing JSON", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openDesigner();
            }
        }));
        tb.add(button("", "reload", "Reload the definition file after editing it", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                reload();
            }
        }));
        tb.addSeparator();
        JButton run = new ToolButton("Run", Theme.icon("run", 20), "Send the values from the Send box (Ctrl+Enter)", true);
        targets.put("run", run);
        run.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                firePressed("run");
            }
        });
        run.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                run();
            }
        });
        tb.add(run);
        tb.addSeparator();
        granBox.setMaximumSize(new Dimension(140, 28));
        granBox.setSelectedItem(Granularity.BIT);
        tb.add(granBox);
        tb.add(button("", "first", "Back to the start", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopPlay();
                goTo(-1);
            }
        }));
        tb.add(button("", "back", "One step back (Ctrl+Left)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopPlay();
                step(-1);
            }
        }));
        tb.add(button("", "step", "One step forward (Ctrl+Right)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopPlay();
                step(1);
            }
        }));
        targets.put("play", playButton);
        playButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                firePressed("play");
            }
        });
        playButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (playTimer.isRunning()) {
                    stopPlay();
                } else {
                    if (stepIndex >= stepList.size() - 1) {
                        goTo(-1);
                    }
                    playButton.setIcon(Theme.icon("pause", 20));
                    playButton.setToolTipText("Pause");
                    playTimer.start();
                }
            }
        });
        tb.add(playButton);
        tb.add(button("", "continue", "Run to the next breakpoint (F8)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopPlay();
                continueToBreak();
            }
        }));
        tb.add(button("", "last", "Show everything", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopPlay();
                showAll();
            }
        }));
        JLabel speedIcon = new JLabel(Theme.icon("speed", 20));
        speedIcon.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 4));
        speedIcon.setToolTipText("Play speed");
        tb.add(speedIcon);
        speedSlider.setMaximumSize(new Dimension(94, 28));
        speedSlider.setPreferredSize(new Dimension(94, 28));
        speedSlider.setFocusable(false);
        speedSlider.setToolTipText("Play speed: drag left for slow motion, right for fast");
        speedSlider.addChangeListener(new javax.swing.event.ChangeListener() {
            @Override
            public void stateChanged(javax.swing.event.ChangeEvent e) {
                applySpeed();
            }
        });
        tb.add(speedSlider);
        speedLabel.setForeground(Theme.TEXT_DIM);
        speedLabel.setPreferredSize(new Dimension(70, 20));
        speedLabel.setMinimumSize(new Dimension(70, 20));
        speedLabel.setMaximumSize(new Dimension(70, 28));
        tb.add(speedLabel);
        applySpeed();
        tb.addSeparator();
        tb.add(button("", "fit", "Zoom to show the whole waveform (or double-click the scope)", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                scope.fit();
            }
        }));
        tb.add(button("Import", "import", "Decode a recording from a logic analyzer (.vcd or .csv from PulseView, Saleae Logic...)",
                new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                importCapture();
            }
        }));
        final JButton exportBtn = button("Export", "export", "Save the waveform (VCD, CSV), the decoded frames (CSV) or a picture (PNG)", null);
        exportBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                exportMenu().show(exportBtn, 0, exportBtn.getHeight());
            }
        });
        tb.add(exportBtn);
        tb.add(Box.createHorizontalGlue());
        tb.add(button("", "app", "About " + ProtocolLab.APP_NAME + ": version, sponsor and licence", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                AboutDialog.show(MainFrame.this);
            }
        }));

        // left: Send / Definition / About
        tabs = new JTabbedPane();
        JPanel send = new JPanel(new BorderLayout(4, 4));
        send.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        sendArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        send.add(sendHelp, BorderLayout.NORTH);
        frameEditor = new FrameEditor(sendArea);
        sendCardPanel.add(new JScrollPane(sendArea), "text");
        sendCardPanel.add(frameEditor, "table");
        handPanel = new HandPanel(new HandPanel.Listener() {
            @Override
            public void handChanged() {
                run();
            }
        });
        handPanel.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
        // scrolls up and down on short screens (a lesson card above leaves less room)
        JScrollPane handScroll = new JScrollPane(new WidthPanel(handPanel), JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        handScroll.setBorder(BorderFactory.createEmptyBorder());
        handScroll.getVerticalScrollBar().setUnitIncrement(16);
        handScroll.getVerticalScrollBar().setUI(new DarkScrollBarUI());
        handScroll.getViewport().setBackground(Theme.PANEL);
        sendCardPanel.add(handScroll, "hand");
        capturePanel = new CapturePanel(new CapturePanel.Listener() {
            @Override
            public void mappingChanged() {
                run();
            }

            @Override
            public void importAnother() {
                MainFrame.this.importCapture();
            }

            @Override
            public void closeCapture() {
                MainFrame.this.closeCapture();
            }
        });
        JScrollPane captureScroll = new JScrollPane(new WidthPanel(capturePanel), JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        captureScroll.setBorder(BorderFactory.createEmptyBorder());
        captureScroll.getVerticalScrollBar().setUnitIncrement(16);
        captureScroll.getVerticalScrollBar().setUI(new DarkScrollBarUI());
        captureScroll.getViewport().setBackground(Theme.PANEL);
        sendCardPanel.add(captureScroll, "capture");
        JPanel sendMid = new JPanel(new BorderLayout(0, 4));
        JPanel viewBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        final javax.swing.JToggleButton textBtn = new javax.swing.JToggleButton("Text", Theme.icon("text", 16), true);
        final javax.swing.JToggleButton tableBtn = new javax.swing.JToggleButton("Frames", Theme.icon("table", 16));
        final javax.swing.JToggleButton handBtn = new javax.swing.JToggleButton("Hand", Theme.icon("hand", 16));
        final javax.swing.JToggleButton capBtn = new javax.swing.JToggleButton("Recording", Theme.icon("import", 16));
        captureViewBtn = capBtn;
        capBtn.setToolTipText("The imported recording: which channel is which line");
        capBtn.setVisible(false);
        capBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showSendView("capture");
            }
        });
        textViewBtn = textBtn;
        tableViewBtn = tableBtn;
        handViewBtn = handBtn;
        handBtn.setToolTipText("Drive the lines yourself, slot by slot: you are the transmitter");
        handBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showSendView("hand");
            }
        });
        javax.swing.ButtonGroup grp = new javax.swing.ButtonGroup();
        for (javax.swing.JToggleButton b : new javax.swing.JToggleButton[]{textBtn, tableBtn, handBtn, capBtn}) {
            grp.add(b);
            b.setFocusable(false);
            viewBar.add(b);
        }
        textBtn.setToolTipText("Edit what to send as text");
        tableBtn.setToolTipText("Edit what to send as a table: one row per frame");
        textBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showSendView("text");
            }
        });
        tableBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showSendView("table");
            }
        });
        JPanel viewRow = new JPanel(new BorderLayout());
        viewRow.add(viewBar, BorderLayout.WEST);
        chipsButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                editChips();
            }
        });
        viewRow.add(chipsButton, BorderLayout.EAST);
        sendMid.add(viewRow, BorderLayout.NORTH);
        sendMid.add(sendCardPanel, BorderLayout.CENTER);
        send.add(sendMid, BorderLayout.CENTER);
        sendErrors.setEditable(false);
        sendErrors.setLineWrap(true);
        sendErrors.setWrapStyleWord(true);
        sendErrors.setForeground(Theme.ERROR);
        sendErrors.setBackground(send.getBackground());
        send.add(sendErrors, BorderLayout.SOUTH);
        send.setName("Send");
        tabs.addTab("Send", Theme.icon("send", 16), send);

        JPanel defp = new JPanel(new BorderLayout(4, 4));
        defArea.setEditable(false);
        defArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        problemList.setVisibleRowCount(5);
        problemList.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                Problem p = (Problem) v;
                if (!s) {
                    setForeground(p.level == Problem.Level.ERROR ? Theme.ERROR : Theme.WARN);
                }
                setIcon(Theme.icon(p.level == Problem.Level.ERROR ? "error" : "warning", 16));
                setIconTextGap(6);
                return this;
            }
        });
        problemList.addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                Problem p = problemList.getSelectedValue();
                if (p != null && p.line > 0) {
                    selectLine(p.line);
                }
            }
        });
        JSplitPane defSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                new JScrollPane(defArea), new JScrollPane(problemList));
        defSplit.setResizeWeight(0.8);
        defp.add(defSplit, BorderLayout.CENTER);
        defp.setName("Definition");
        tabs.addTab("Def", Theme.icon("definition", 16), defp);
        tabs.setToolTipTextAt(tabs.getTabCount() - 1, "The protocol definition file and its problems");

        aboutArea.setEditable(false);
        aboutArea.setLineWrap(true);
        aboutArea.setWrapStyleWord(true);
        aboutArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        aboutArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JComponent scopeTab = buildScopeTab();
        scopeTab.setName("Scope");
        tabs.addTab("Scope", Theme.icon("fit", 16), scopeTab);
        bpPanel = new BreakpointPanel(new BreakpointPanel.Host() {
            @Override
            public ProtocolDef currentDef() {
                return current != null && current.result.ok() ? current.result.def : null;
            }

            @Override
            public Decoder.NumberFormat numberFormat() {
                return (Decoder.NumberFormat) fmtBox.getSelectedItem();
            }

            @Override
            public void breakpointsChanged() {
                MainFrame.this.breakpointsChanged();
            }
        });
        bpPanel.setName("Breaks");
        tabs.addTab("Breaks", Theme.icon("breakpoint", 16), bpPanel);
        JScrollPane aboutTab = new JScrollPane(aboutArea);
        aboutTab.setName("About");
        tabs.addTab("", Theme.icon("about", 16), aboutTab, "About this protocol");
        tabs.setPreferredSize(new Dimension(400, 400));
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);

        // right: scope + caption, then log
        JPanel scopeBox = new JPanel(new BorderLayout());
        legend.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        scopeBox.add(legend, BorderLayout.NORTH);
        JScrollPane scopeScroll = new JScrollPane(scope,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scopeScroll.setBorder(BorderFactory.createEmptyBorder());
        JPanel scopeWithBar = new JPanel(new BorderLayout());
        scopeWithBar.add(scopeScroll, BorderLayout.CENTER);
        scopeWithBar.add(new ScopeScrollBar(scope), BorderLayout.SOUTH);
        scopeBox.add(scopeWithBar, BorderLayout.CENTER);
        JPanel capBox = new JPanel(new BorderLayout(2, 2));
        capBox.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        stepInfo.setFont(stepInfo.getFont().deriveFont(Font.BOLD, 13f));
        capBox.add(stepInfo, BorderLayout.NORTH);
        caption.setEditable(false);
        caption.setLineWrap(true);
        caption.setWrapStyleWord(true);
        caption.setFont(caption.getFont().deriveFont(14f));
        caption.setBackground(capBox.getBackground());
        capBox.add(caption, BorderLayout.CENTER);
        capBox.add(ledStrip, BorderLayout.SOUTH);
        scopeBox.add(capBox, BorderLayout.SOUTH);

        logTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        logTable.setFillsViewportHeight(true);
        logTable.getColumnModel().getColumn(0).setPreferredWidth(50);
        logTable.getColumnModel().getColumn(1).setPreferredWidth(90);
        logTable.getColumnModel().getColumn(2).setPreferredWidth(70);
        logTable.getColumnModel().getColumn(3).setPreferredWidth(120);
        logTable.getColumnModel().getColumn(4).setPreferredWidth(220);
        logTable.getColumnModel().getColumn(5).setPreferredWidth(360);
        logTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, f, r, c);
                Item it = logModel.rows.get(r);
                if (!s) {
                    setForeground(it.hasError() ? Theme.ERROR : it.kind == Item.Kind.FRAME ? Theme.TEXT : Theme.TEXT_DIM);
                    setBackground(it.kind == Item.Kind.FRAME ? Theme.RAISED : Theme.BG);
                }
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
                setFont(getFont().deriveFont(it.kind == Item.Kind.FRAME ? Font.BOLD : Font.PLAIN));
                setIcon(c == 0 && rowHasBreak(it) ? Theme.icon("breakpoint", 16) : null);
                return this;
            }
        });
        logTable.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting() && !updatingTable) {
                    int r = logTable.getSelectedRow();
                    if (r >= 0) {
                        showItem(logModel.rows.get(r));
                    }
                }
            }
        });

        logTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            private void maybePopup(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                int r = logTable.rowAtPoint(e.getPoint());
                if (r >= 0) {
                    breakMenu(logModel.rows.get(r)).show(logTable, e.getX(), e.getY());
                }
            }
        });
        JScrollPane logScroll = new JScrollPane(logTable);
        logScroll.setPreferredSize(new Dimension(600, 170));
        logScroll.setMinimumSize(new Dimension(100, 80));
        final JSplitPane right = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scopeBox, logScroll);
        right.setResizeWeight(0.8);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                right.setDividerLocation(0.72);
                scope.fit();
            }
        });
        List<String> lessonErrors = new ArrayList<String>();
        List<protocollab.learn.Lesson> lessons = protocollab.learn.LessonLoader.loadBuiltins(lessonErrors);
        for (String le : lessonErrors) {
            System.err.println("lesson problem: " + le);
        }
        learnPanel = new protocollab.learn.LearnPanel(this, overlay, progress, lessons);
        learnPanel.setName("Learn");
        tabs.insertTab("Learn", Theme.icon("learn", 16), learnPanel, "Lessons, levels and badges", 0);
        setGlassPane(overlay);
        if (progress.xp() == 0) {
            tabs.setSelectedIndex(0);
        } else {
            tabs.setSelectedIndex(1);
        }
        targets.put("send", sendCardPanel);
        targets.put("hand", handPanel);
        targets.put("view:hand", handBtn);
        targets.put("scope", scopeScroll);
        targets.put("table", logScroll);
        targets.put("caption", capBox);
        targets.put("protocol", protocolBox);
        targets.put("granularity", granBox);
        targets.put("speed", speedSlider);
        leftHolder.add(tabs, BorderLayout.CENTER);
        leftHolder.setMinimumSize(new Dimension(300, 300));
        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftHolder, right);
        main.setResizeWeight(0.0);
        main.setDividerLocation(400);

        JPanel south = new JPanel(new BorderLayout(8, 0));
        south.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        south.add(status, BorderLayout.CENTER);
        // the sponsor credit (the NOTICE file asks copies to keep it): opens the About dialog
        JLabel sponsor = new JLabel(ProtocolLab.SPONSOR);
        sponsor.setForeground(Theme.TEXT_DIM);
        sponsor.setFont(sponsor.getFont().deriveFont(11f));
        sponsor.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        sponsor.setToolTipText("About " + ProtocolLab.APP_NAME);
        sponsor.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                AboutDialog.show(MainFrame.this);
            }
        });
        south.add(sponsor, BorderLayout.EAST);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(tb, BorderLayout.NORTH);
        getContentPane().add(main, BorderLayout.CENTER);
        getContentPane().add(south, BorderLayout.SOUTH);

        protocolBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Entry en = (Entry) protocolBox.getSelectedItem();
                if (en != null && en != current) {
                    select(en);
                }
            }
        });
        scope.setListener(new ScopePanel.Listener() {
            @Override
            public void itemClicked(Item item) {
                showItem(item);
            }

            @Override
            public javax.swing.JPopupMenu breakMenuFor(Item item, long t) {
                javax.swing.JPopupMenu m = item != null ? breakMenu(topOf(item)) : new javax.swing.JPopupMenu();
                final long tt = t;
                javax.swing.JMenuItem at = new javax.swing.JMenuItem("Break when time reaches " + fmtTime(t));
                at.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        bpPanel.add(Breakpoint.time(tt));
                    }
                });
                m.add(at);
                return m;
            }
        });
        granBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                rebuildSteps();
            }
        });

        JComponent root = getRootPane();
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, InputEvent.CTRL_DOWN_MASK), "stepFwd", new Runnable() {
            @Override
            public void run() {
                firePressed("step");
                step(1);
            }
        });
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK), "stepBack", new Runnable() {
            @Override
            public void run() {
                step(-1);
            }
        });
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0), "toggleBreak", new Runnable() {
            @Override
            public void run() {
                toggleBreakHere();
            }
        });
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0), "continue", new Runnable() {
            @Override
            public void run() {
                stopPlay();
                continueToBreak();
            }
        });
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK), "run", new Runnable() {
            @Override
            public void run() {
                run();
            }
        });
    }

    private static void bind(JComponent c, KeyStroke ks, String name, final Runnable r) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ks, name);
        c.getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    private JButton button(String text, final String icon, String tip, ActionListener a) {
        JButton b = new ToolButton(text, Theme.icon(icon, 20), tip, false);
        if (a != null) {
            b.addActionListener(a);
        }
        targets.put(icon, b);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                firePressed(icon);
            }
        });
        return b;
    }

    private void firePressed(String id) {
        for (protocollab.learn.LessonHost.Events ev : new ArrayList<protocollab.learn.LessonHost.Events>(lessonEvents)) {
            ev.pressed(id);
        }
    }

    // ------------------------------------------------------------ protocols

    private void loadBuiltins() {
        for (String f : ProtocolLab.BUILTINS) {
            Entry e = new Entry();
            e.resource = f;
            try {
                InputStream in = protocollab.Res.stream("/protocollab/defs/" + f);
                e.text = in == null ? "" : JsonParser.decodeUtf8(readAll(in));
                e.result = DefLoader.loadText(e.text);
                e.title = e.result.def != null && e.result.def.name != null ? e.result.def.name : f;
                noteSignature(e);
            } catch (Exception ex) {
                e.title = f;
                e.text = "";
                e.result = DefLoader.loadText("");
            }
            protocolBox.addItem(e);
        }
        if (protocolBox.getItemCount() > 0) {
            select(protocolBox.getItemAt(0));
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private void select(Entry e) {
        stopPlay();
        current = e;
        protocolBox.setSelectedItem(e);
        defArea.setText(e.text);
        defArea.setCaretPosition(0);
        problemModel.clear();
        for (Problem p : e.result.problems) {
            problemModel.addElement(p);
        }
        ProtocolDef d = e.result.ok() ? e.result.def : null;
        if (d == null) {
            aboutArea.setText("This definition has errors. Open the Definition tab to see them; "
                    + "click a problem to jump to its line. Fix the file and press Reload.");
            sendHelp.setText("<html><b>Definition has errors</b></html>");
            setResults(null, new ArrayList<Item>());
            status.setText(e.result.problems.size() + " problem(s) in " + e.title);
            return;
        }
        StringBuilder about = new StringBuilder();
        about.append(d.name).append("\n\n").append(d.description).append("\n\n");
        about.append("Roles: ").append(d.roles).append('\n');
        for (ProtocolDef.LineDef l : d.lines) {
            about.append("Line ").append(l.name).append(": ")
                    .append(l.drive == ProtocolDef.Drive.OPENDRAIN ? "open-drain with pull-up" : "push-pull")
                    .append(", idles ").append(l.idle == 1 ? "high" : "low")
                    .append(", held by ").append(l.owner).append('\n');
        }
        about.append("Bit rate: ").append(fmtRate(d.bitRate)).append(" (one bit = ")
                .append(fmtTime(d.bitTimeNs())).append(")\n");
        if (!d.devices.isEmpty()) {
            about.append("\nChips on the bus:\n");
            for (ProtocolDef.DeviceDef dv : d.devices) {
                about.append(String.format(java.util.Locale.ROOT, "  0x%02X  %s%s%n", dv.address,
                        dv.type.equals("eeprom24c02") ? "24C02 EEPROM (256 bytes)"
                        : dv.type.equals("pcf8574") ? "PCF8574 port expander" : "LM75 temperature sensor",
                        dv.label.isEmpty() ? "" : "  - " + dv.label));
            }
        }
        aboutBase = about.toString();
        aboutArea.setText(aboutBase);
        aboutArea.setCaretPosition(0);
        sendHelp.setText("<html>One line per frame, e.g. <tt>NAME=0x41</tt>. Values: 65, 0x41, 0b01000001, 'A'. "
                + "Several values: <tt>0x01,0x02</tt>. <tt>text: Hi</tt> sends one frame per character.<br>"
                + "Names: <b>" + join(Transaction.names(d)) + "</b>" + specialNames(d) + "</html>");
        sendArea.setText(d.example);
        sendArea.setCaretPosition(0);
        elec = d.electrical.copy();
        loadElectricalControls();
        bpPanel.protocolChanged();
        if (!fileChips.containsKey(e)) {
            fileChips.put(e, new ArrayList<ProtocolDef.DeviceDef>(d.devices));
        }
        chipsButton.setVisible(!d.devices.isEmpty() || !fileChips.get(e).isEmpty());
        if (tableView) {
            frameEditor.load(d);
        }
        if (handView) {
            handPanel.load(d);
        }
        for (int i = faultModel.size() - 1; i >= 0; i--) {
            protocollab.engine.Faults.Fault f = faultModel.get(i);
            if (f.line != null && d.lineIndex(f.line) < 0) {
                faultModel.remove(i); // the new protocol has no such line
            }
        }
        syncFaults();
        legend.setText(legendText(d));
        status.setText(e.title + " loaded" + (e.result.problems.isEmpty() ? "" : " with "
                + e.result.problems.size() + " warning(s)"));
        run();
    }

    private static String legendText(ProtocolDef d) {
        if (d.roles.size() < 2) {
            return "<html>White dots show where the receiver samples each bit. "
                    + "Wheel = zoom, drag = pan, double-click = fit.</html>";
        }
        StringBuilder sb = new StringBuilder("<html>Bar under each line = who is driving it: ");
        for (int i = 0; i < d.roles.size(); i++) {
            Color c = ScopePanel.ROLE_COLORS[i % ScopePanel.ROLE_COLORS.length];
            sb.append(String.format("<font color='#%06X'>&#9632;</font> %s pulling low &nbsp; ",
                    c.getRGB() & 0xFFFFFF, d.roles.get(i)));
        }
        sb.append("(dark = driving high). White dots = sample points.</html>");
        return sb.toString();
    }

    // ------------------------------------------------------------ designer

    private protocollab.designer.DesignerFrame designer;
    private Entry designerEntry;

    private void openDesigner() {
        if (designer == null || !designer.isDisplayable()) {
            designer = new protocollab.designer.DesignerFrame(new protocollab.designer.DesignerFrame.Host() {
                @Override
                public void useDefinition(String title, String text, File file) {
                    useDesigned(title, text, file);
                }

                @Override
                public List<String[]> templates() {
                    List<String[]> l = new ArrayList<String[]>();
                    for (int i = 0; i < protocolBox.getItemCount(); i++) {
                        Entry e = protocolBox.getItemAt(i);
                        if (e.resource != null && e.text != null && !e.text.isEmpty()) {
                            l.add(new String[]{e.title, e.text});
                        }
                    }
                    return l;
                }
            });
            String text = current != null && current.text != null && !current.text.isEmpty() ? current.text
                    : protocollab.designer.DesignerFrame.BLANK_TEXT;
            if (!designer.load(text, current != null ? current.file : null)) {
                designer.load(protocollab.designer.DesignerFrame.BLANK_TEXT, null);
            }
        }
        designer.setVisible(true);
        designer.toFront();
    }

    /** The designer sends a definition: show it in the protocol list and run it. */
    private void useDesigned(String title, String text, File file) {
        Entry e = null;
        if (file != null) {
            for (int i = 0; i < protocolBox.getItemCount(); i++) {
                Entry x = protocolBox.getItemAt(i);
                if (file.equals(x.file)) {
                    e = x;
                }
            }
        }
        if (e == null) {
            if (designerEntry == null || ((javax.swing.DefaultComboBoxModel<Entry>) protocolBox.getModel()).getIndexOf(designerEntry) < 0) {
                designerEntry = new Entry();
                designerEntry.designer = true;
                protocolBox.addItem(designerEntry);
            }
            e = designerEntry;
        }
        e.text = text;
        e.file = file;
        e.result = DefLoader.loadText(text);
        e.title = title;
        if (current == e) {
            current = null;
        }
        select(e);
        protocolBox.repaint();
        toFront();
    }

    private void openDefinition() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Protocol definition (*.json)", "json"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Entry e = new Entry();
        e.file = fc.getSelectedFile();
        fill(e);
        protocolBox.addItem(e);
        select(e);
    }

    private void fill(Entry e) {
        e.result = DefLoader.loadFile(e.file);
        try {
            e.text = JsonParser.decodeUtf8(readAll(new java.io.FileInputStream(e.file)));
        } catch (Exception ex) {
            e.text = "(the file could not be shown as text: " + ex.getMessage() + ")";
        }
        e.title = e.result.def != null && e.result.def.name != null ? e.result.def.name : e.file.getName();
        if (noteSignature(e) == protocollab.model.Signature.State.MODIFIED) {
            JOptionPane.showMessageDialog(this, "<html><div style='width:380px'><b>" + Theme.esc(e.file.getName())
                    + " was changed outside Protocol Lab.</b><br><br>It was saved by Protocol Lab, but its contents no longer match "
                    + "the signature written then: it was edited in another program, or damaged. It is still loaded and checked "
                    + "like any other file. Saving it again from the designer signs it again.</div></html>",
                    ProtocolLab.APP_NAME, JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Checks the signature line; a changed or unsigned file gets a warning in its problem list (and title). */
    private protocollab.model.Signature.State noteSignature(Entry e) {
        protocollab.model.Signature.State st = protocollab.model.Signature.check(e.text);
        // built-ins are all signed; a user file without a signature is normal, a changed one is not
        String msg = protocollab.model.Signature.message(st);
        if (msg != null && e.result != null && (st == protocollab.model.Signature.State.MODIFIED || e.resource == null)) {
            e.result.problems.add(0, new Problem(Problem.Level.WARNING, 0, 0, msg));
        }
        if (st == protocollab.model.Signature.State.MODIFIED) {
            e.title = e.title + " (changed outside the app)";
        }
        return st;
    }

    private void reload() {
        if (current == null) {
            return;
        }
        if (current.file == null && current.designer) {
            JOptionPane.showMessageDialog(this, "This protocol comes from the designer: press \"Use in Protocol Lab\" there to update it.",
                    ProtocolLab.APP_NAME, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (current.file == null) {
            JOptionPane.showMessageDialog(this, "Built-in definitions cannot be reloaded.\n"
                    + "To change one, open it with Design, change it there and save it as your own file.",
                    ProtocolLab.APP_NAME, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        fill(current);
        Entry e = current;
        current = null;
        protocolBox.repaint();
        select(e);
    }

    private void selectLine(int line) {
        try {
            int start = defArea.getLineStartOffset(line - 1);
            int end = defArea.getLineEndOffset(line - 1);
            defArea.requestFocusInWindow();
            defArea.select(start, end);
        } catch (BadLocationException ignored) {
            // line outside the text
        }
    }

    // ------------------------------------------------------------ running

    private void run() {
        stopPlay();
        final Runnable after = pendingAfterRun;
        pendingAfterRun = null;
        final int gen = ++runGen;
        if (current == null || !current.result.ok()) {
            later(after);
            return;
        }
        final ProtocolDef d = current.result.def;
        final ProtocolDef.Electrical el = cbEdges.isSelected() ? elec.copy() : null;
        final Decoder.NumberFormat nf = (Decoder.NumberFormat) fmtBox.getSelectedItem();
        final protocollab.engine.Faults fz = faults.copy();
        if (captureView && capturePanel.run() != null) {
            runCapture(d, fz, nf, gen, after);
            return;
        }
        if (handView) {
            if (handPanel.wire() == null || handPanel.wire().def != d) {
                handPanel.load(d);
            }
            final Simulation hs = handPanel.wire().build();
            final long nowT = handPanel.wire().nowTime();
            final long slot = handPanel.wire().slotNs;
            sendErrors.setText("");
            new SwingWorker<List<Item>, Void>() {
                @Override
                protected List<Item> doInBackground() {
                    return protocollab.engine.Pipeline.process(hs, el, fz, nf);
                }

                @Override
                protected void done() {
                    if (gen != runGen) {
                        return;
                    }
                    try {
                        setResults(hs, get());
                        scope.setNowSlot(nowT, nowT + slot);
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        sendErrors.setText(String.valueOf(c.getMessage()));
                        status.setText("Decode failed");
                    }
                    later(after);
                }
            }.execute();
            return;
        }
        scope.setNowSlot(-1, -1);
        final Transaction tr = Transaction.parse(d, sendArea.getText());
        if (!tr.errors.isEmpty()) {
            sendErrors.setText(join(tr.errors).replace(", line", "\nline"));
            status.setText("Fix the Send box first");
            later(after);
            return;
        }
        if (tr.frames.isEmpty()) {
            sendErrors.setText("Nothing to send: add a line like " + d.example.split("\n")[0]);
            later(after);
            return;
        }
        sendErrors.setText("");
        status.setText("Running...");
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                Simulation s = Encoder.encode(d, tr.frames);
                List<Item> f = protocollab.engine.Pipeline.process(s, el, fz, nf);
                return new Object[]{s, f};
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void done() {
                if (gen != runGen) {
                    return; // a newer run has started; its result wins
                }
                try {
                    Object[] r = get();
                    setResults((Simulation) r[0], (List<Item>) r[1]);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    sendErrors.setText(c.getMessage());
                    status.setText("Run failed");
                }
                later(after);
            }
        }.execute();
    }

    // ------------------------------------------------------------ recordings: import, decode, export

    /** Decodes the imported recording with the current protocol. */
    private void runCapture(final ProtocolDef d, final protocollab.engine.Faults fz, final Decoder.NumberFormat nf,
            final int gen, final Runnable after) {
        final protocollab.io.CaptureRun cr = capturePanel.run();
        capturePanel.show(cr, d);
        scope.setNowSlot(-1, -1);
        sendErrors.setText("");
        status.setText("Decoding the recording...");
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() {
                Simulation s = cr.toSimulation(d);
                // the electrical model is not used: a recording already shows the real edges
                List<Item> f = protocollab.engine.Pipeline.process(s, null, fz, nf);
                return new Object[]{s, f, cr.rateWarning(d, f)};
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void done() {
                if (gen != runGen) {
                    return;
                }
                try {
                    Object[] r = get();
                    setResults((Simulation) r[0], (List<Item>) r[1]);
                    capturePanel.setHint((String) r[2]);
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    sendErrors.setText(String.valueOf(c.getMessage()));
                    status.setText("Decode failed");
                }
                later(after);
            }
        }.execute();
    }

    /** Asks for a recording (.vcd or .csv) and decodes it with the current protocol. */
    private void importCapture() {
        JFileChooser fc = new JFileChooser(lastFolder);
        fc.setDialogTitle("Import a recording from a logic analyzer");
        FileNameExtensionFilter all = new FileNameExtensionFilter("Recordings (*.vcd, *.csv, *.txt)", "vcd", "csv", "txt");
        fc.addChoosableFileFilter(all);
        fc.addChoosableFileFilter(new FileNameExtensionFilter("Value Change Dump (*.vcd)", "vcd"));
        fc.addChoosableFileFilter(new FileNameExtensionFilter("CSV from PulseView, Saleae Logic... (*.csv)", "csv", "txt"));
        fc.setFileFilter(all);
        File samples = protocollab.Res.folder("examples/captures");
        if (lastFolder == null && samples != null) {
            fc.setCurrentDirectory(samples);
        }
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        importCapture(fc.getSelectedFile(), 0);
    }

    /** Reads a recording in the background; sampleNs is for a CSV with no time column (0 = ask if needed). */
    void importCapture(final File f, final long sampleNs) {
        lastFolder = f.getParentFile();
        status.setText("Reading " + f.getName() + "...");
        new SwingWorker<protocollab.io.Capture, Void>() {
            @Override
            protected protocollab.io.Capture doInBackground() throws Exception {
                return protocollab.io.CaptureReader.read(f, sampleNs);
            }

            @Override
            protected void done() {
                try {
                    showCapture(get());
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    if (c instanceof protocollab.io.CaptureReader.CaptureException && sampleNs == 0
                            && c.getMessage().contains("no time column")) {
                        String rate = JOptionPane.showInputDialog(MainFrame.this, c.getMessage()
                                + "\n\nSample rate (for example 1 MHz, 24 MHz, 500 kHz):", "1 MHz");
                        double hz = rate == null ? -1 : sampleRate(rate);
                        if (hz > 0) {
                            importCapture(f, Math.max(1, Math.round(1e9 / hz)));
                        } else {
                            status.setText("Import cancelled");
                        }
                        return;
                    }
                    status.setText("Import failed");
                    JOptionPane.showMessageDialog(MainFrame.this, "Could not read " + f.getName() + ":\n" + c.getMessage(),
                            ProtocolLab.APP_NAME, JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Shows a recording that was read: the Recording view in the Send tab, and decodes it. */
    void showCapture(protocollab.io.Capture c) {
        protocollab.io.CaptureRun cr = new protocollab.io.CaptureRun(c);
        if (current != null && current.result.ok()) {
            capturePanel.show(cr, current.result.def);
        } else {
            capturePanel.show(cr, null);
        }
        captureViewBtn.setVisible(true);
        for (int i = 0; i < tabs.getTabCount(); i++) {
            if ("Send".equals(tabs.getTitleAt(i))) {
                tabs.setSelectedIndex(i);
            }
        }
        pendingAfterRun = new Runnable() {
            @Override
            public void run() {
                scope.fit();
            }
        };
        if (captureView) {
            run();
        } else {
            showSendView("capture");
        }
    }

    private void closeCapture() {
        captureViewBtn.setVisible(false);
        capturePanel.clear();
        showSendView("text");
    }

    private static double sampleRate(String s) {
        s = s.trim().toLowerCase(java.util.Locale.ROOT).replace(" ", "");
        double mul = 1;
        if (s.endsWith("mhz")) {
            mul = 1e6;
            s = s.substring(0, s.length() - 3);
        } else if (s.endsWith("khz")) {
            mul = 1e3;
            s = s.substring(0, s.length() - 3);
        } else if (s.endsWith("hz")) {
            s = s.substring(0, s.length() - 2);
        }
        try {
            return Double.parseDouble(s) * mul;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private javax.swing.JPopupMenu exportMenu() {
        javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
        boolean has = sim != null;
        addItem(m, "Waveform for PulseView / GTKWave (.vcd)", "export", has, new Runnable() {
            @Override
            public void run() {
                exportVcd();
            }
        });
        addItem(m, "Wire levels, one row per change (.csv)", "table", has, new Runnable() {
            @Override
            public void run() {
                exportText("csv", "_wires", protocollab.io.CsvExport.wires(sim));
            }
        });
        addItem(m, "Decoded frames and fields (.csv)", "table", has && frames != null, new Runnable() {
            @Override
            public void run() {
                exportText("csv", "_frames", protocollab.io.CsvExport.frames(frames));
            }
        });
        m.addSeparator();
        addItem(m, "Scope picture, as on screen (.png)", "fit", has, new Runnable() {
            @Override
            public void run() {
                exportPng(false);
            }
        });
        addItem(m, "Scope picture, the whole run (.png)", "fit", has, new Runnable() {
            @Override
            public void run() {
                exportPng(true);
            }
        });
        return m;
    }

    private static void addItem(javax.swing.JPopupMenu m, String text, String icon, boolean on, final Runnable r) {
        javax.swing.JMenuItem it = new javax.swing.JMenuItem(text, Theme.icon(icon, 16));
        it.setEnabled(on);
        it.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
        m.add(it);
    }

    /** Asks where to save, adding the extension if it is missing; null if cancelled. */
    private File saveAs(String ext, String what, String suffix) {
        JFileChooser fc = new JFileChooser(lastFolder);
        fc.setFileFilter(new FileNameExtensionFilter(what + " (*." + ext + ")", ext));
        fc.setSelectedFile(new File(lastFolder, sim.def.name.replaceAll("[^A-Za-z0-9_-]+", "_") + suffix + "." + ext));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith("." + ext)) {
            f = new File(f.getParentFile(), f.getName() + "." + ext);
        }
        if (f.exists() && JOptionPane.showConfirmDialog(this, f.getName() + " already exists. Replace it?",
                ProtocolLab.APP_NAME, JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return null;
        }
        lastFolder = f.getParentFile();
        return f;
    }

    private void exportText(String ext, String suffix, String text) {
        File f = saveAs(ext, "CSV for spreadsheets", suffix);
        if (f == null) {
            return;
        }
        try {
            protocollab.io.CsvExport.write(text, f);
            status.setText("Saved " + f.getName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage(),
                    ProtocolLab.APP_NAME, JOptionPane.ERROR_MESSAGE);
        }
    }

    private void exportPng(boolean whole) {
        File f = saveAs("png", "PNG picture", whole ? "_whole" : "_scope");
        if (f == null) {
            return;
        }
        try {
            javax.imageio.ImageIO.write(scope.snapshot(whole), "png", f);
            status.setText("Saved " + f.getName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage(),
                    ProtocolLab.APP_NAME, JOptionPane.ERROR_MESSAGE);
        }
    }

    // ------------------------------------------------------------ hands-on: send views, faults, sampling

    /** Switches the Send tab to "text", "table" or "hand". */
    private void showSendView(String v) {
        ProtocolDef d = current != null && current.result.ok() ? current.result.def : null;
        boolean wasHand = handView;
        boolean wasCapture = captureView;
        if ("capture".equals(v) && capturePanel.run() == null) {
            v = "text";
        }
        tableView = "table".equals(v);
        handView = "hand".equals(v);
        captureView = "capture".equals(v);
        (handView ? handViewBtn : tableView ? tableViewBtn : captureView ? captureViewBtn : textViewBtn).setSelected(true);
        if (tableView) {
            frameEditor.load(d);
        }
        if (handView) {
            handPanel.load(d);
        }
        sendCards.show(sendCardPanel, v);
        scope.setFollow(handView);
        if (wasHand != handView || wasCapture != captureView) {
            run();
        }
    }

    /** Section in the Scope tab: injected faults and the logic analyzer's sample rate. Returns the last row used. */
    private int addHandsOnControls(JPanel p, java.awt.GridBagConstraints c, int row) {
        c.gridx = 0;
        c.gridy = row;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = java.awt.GridBagConstraints.HORIZONTAL;
        c.insets = new java.awt.Insets(14, 0, 2, 0);
        JPanel head = new JPanel(new BorderLayout());
        JLabel h = heading("Faults");
        h.setIcon(Theme.icon("fault", 16));
        head.add(h, BorderLayout.WEST);
        JPanel fb = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        JButton add = new ToolButton("", Theme.icon("add", 16), "Inject a fault: glitch, stuck line, noise, no pull-up, clock error", false);
        add.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                addFault();
            }
        });
        JButton del = new ToolButton("", Theme.icon("delete", 16), "Remove the selected fault", false);
        del.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int i = faultList.getSelectedIndex();
                if (i >= 0) {
                    faultModel.remove(i);
                    syncFaults();
                    run();
                }
            }
        });
        JButton clr = new ToolButton("", Theme.icon("reload", 16), "Remove all faults", false);
        clr.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                faultModel.clear();
                syncFaults();
                run();
            }
        });
        fb.add(add);
        fb.add(del);
        fb.add(clr);
        head.add(fb, BorderLayout.EAST);
        p.add(head, c);
        c.gridy++;
        c.insets = new java.awt.Insets(2, 0, 2, 0);
        faultList.setVisibleRowCount(3);
        faultList.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;
            private final javax.swing.JCheckBox box = new javax.swing.JCheckBox();
            private final javax.swing.Icon boxIcon = new javax.swing.Icon() {
                private final javax.swing.Icon look = javax.swing.UIManager.getIcon("CheckBox.icon");

                @Override
                public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
                    if (look != null) {
                        box.setSize(getIconWidth(), getIconHeight());
                        look.paintIcon(box, g, x, y);
                    }
                }

                @Override
                public int getIconWidth() {
                    return look == null ? 13 : look.getIconWidth();
                }

                @Override
                public int getIconHeight() {
                    return look == null ? 13 : look.getIconHeight();
                }
            };

            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean f) {
                super.getListCellRendererComponent(l, v, i, sel, f);
                protocollab.engine.Faults.Fault ft = (protocollab.engine.Faults.Fault) v;
                // the app's own check box, drawn (a ballot-box character is missing from many Windows fonts)
                box.setSelected(ft.enabled);
                setIcon(boxIcon);
                setIconTextGap(5);
                setText(ft.describe());
                if (!sel) {
                    setForeground(ft.enabled ? Theme.ERROR : Theme.TEXT_DIM);
                }
                return this;
            }
        });
        faultList.setToolTipText("Click the box to switch a fault on or off; double-click to edit it");
        faultList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                int i = faultList.locationToIndex(e.getPoint());
                if (i < 0 || !faultList.getCellBounds(i, i).contains(e.getPoint())) {
                    return;
                }
                protocollab.engine.Faults.Fault f = faultModel.get(i);
                if (e.getClickCount() == 2 && !f.hidden) {
                    if (editFault(f)) {
                        faultModel.set(i, f);
                        syncFaults();
                        run();
                    }
                } else if (e.getX() < 22) {
                    f.enabled = !f.enabled;
                    faultModel.set(i, f);
                    syncFaults();
                    run();
                }
            }
        });
        JScrollPane fsp = new JScrollPane(faultList);
        fsp.setPreferredSize(new Dimension(240, 66));
        p.add(fsp, c);
        targets.put("faults", fsp);

        c.gridy++;
        c.insets = new java.awt.Insets(14, 0, 2, 0);
        JLabel lh = heading("Logic analyzer");
        lh.setIcon(Theme.icon("probe", 16));
        p.add(lh, c);
        c.insets = new java.awt.Insets(2, 0, 2, 0);
        c.gridy++;
        c.gridwidth = 1;
        c.weightx = 0;
        p.add(new JLabel("Sample rate  "), c);
        c.gridx = 1;
        c.weightx = 1;
        sampleBox.setEditable(true);
        sampleBox.setPreferredSize(new Dimension(120, 26));
        sampleBox.setToolTipText("<html>A real logic analyzer only looks at the wire every so often.<br>"
                + "Too slow, and short pulses fall between samples. Rule of thumb: 4 or more samples per bit.</html>");
        sampleBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (updatingControls) {
                    return;
                }
                long ns = parseRate(String.valueOf(sampleBox.getSelectedItem()));
                if (ns < 0) {
                    status.setText("Sample rate: write e.g. 4 MHz, 500 kHz or Off");
                    return;
                }
                faults.sampleNs = ns;
                run();
            }
        });
        p.add(sampleBox, c);
        targets.put("sampler", sampleBox);
        c.gridx = 0;
        c.gridwidth = 2;
        return c.gridy;
    }

    static long parseRate(String s) {
        return protocollab.engine.Faults.parseRate(s);
    }

    private static String canStatus(Simulation s) {
        StringBuilder sb = new StringBuilder();
        for (protocollab.engine.CanErrors.Node n : s.canNodes) {
            if (n.tec > 0 || n.rec > 0 || n.state() > 0) {
                sb.append("  |  ").append(n.name).append(" TEC ").append(n.tec).append(" REC ").append(n.rec);
                if (n.state() > 0) {
                    sb.append(" ").append(n.stateText().toUpperCase(java.util.Locale.ROOT));
                }
            }
        }
        return sb.toString();
    }

    private int faultCount() {
        int n = 0;
        for (protocollab.engine.Faults.Fault f : faults.list) {
            n += f.enabled ? 1 : 0;
        }
        return n;
    }

    private void syncFaults() {
        faults.list.clear();
        for (int i = 0; i < faultModel.size(); i++) {
            faults.list.add(faultModel.get(i));
        }
        faultList.repaint();
    }

    private void addFault() {
        ProtocolDef d = current != null && current.result.ok() ? current.result.def : null;
        if (d == null) {
            return;
        }
        protocollab.engine.Faults.Fault f = new protocollab.engine.Faults.Fault(protocollab.engine.Faults.Kind.GLITCH);
        f.line = d.lines.get(d.lines.size() > 1 ? 1 : 0).name;
        long bit = d.bitTimeNs();
        f.at = bit * 4 + bit / 2 - bit / 8;
        f.width = Math.max(1, bit / 4);
        f.amount = 5;
        if (editFault(f)) {
            faultModel.addElement(f);
            syncFaults();
            run();
        }
    }

    /** Small form to set up a fault. Returns false if cancelled. */
    private boolean editFault(final protocollab.engine.Faults.Fault f) {
        ProtocolDef d = current != null && current.result.ok() ? current.result.def : null;
        if (d == null) {
            return false;
        }
        final javax.swing.JComboBox<protocollab.engine.Faults.Kind> kind =
                new javax.swing.JComboBox<protocollab.engine.Faults.Kind>(protocollab.engine.Faults.Kind.values());
        kind.setSelectedItem(f.kind);
        final javax.swing.JComboBox<String> line = new javax.swing.JComboBox<String>();
        for (ProtocolDef.LineDef ld : d.lines) {
            line.addItem(ld.name);
        }
        if (f.line != null) {
            line.setSelectedItem(f.line);
        }
        final javax.swing.JTextField at = new javax.swing.JTextField(fmtUs(f.at), 8);
        final javax.swing.JTextField width = new javax.swing.JTextField(fmtUs(f.width), 8);
        final javax.swing.JComboBox<String> level = new javax.swing.JComboBox<String>(new String[]{"0 (low)", "1 (high)"});
        level.setSelectedIndex(f.level);
        final javax.swing.JTextField amount = new javax.swing.JTextField(protocollab.engine.Faults.trimNum(f.amount), 8);
        final JLabel atL = new JLabel("Starts at (µs)");
        final JLabel wL = new JLabel("Lasts (µs)");
        final JLabel lvL = new JLabel("Stuck at");
        final JLabel amL = new JLabel("Pulses");
        final JLabel lnL = new JLabel("Line");
        final JLabel help = new JLabel();
        help.setForeground(Theme.TEXT_DIM);
        JPanel form = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints g = new java.awt.GridBagConstraints();
        g.anchor = java.awt.GridBagConstraints.WEST;
        g.insets = new java.awt.Insets(3, 0, 3, 8);
        g.fill = java.awt.GridBagConstraints.HORIZONTAL;
        Object[][] rows = {{"Fault", kind}, {lnL, line}, {atL, at}, {wL, width}, {lvL, level}, {amL, amount}};
        for (int i = 0; i < rows.length; i++) {
            g.gridy = i;
            g.gridx = 0;
            form.add(rows[i][0] instanceof String ? new JLabel((String) rows[i][0]) : (Component) rows[i][0], g);
            g.gridx = 1;
            form.add((Component) rows[i][1], g);
        }
        g.gridy = rows.length;
        g.gridx = 0;
        g.gridwidth = 2;
        g.insets = new java.awt.Insets(8, 0, 0, 0);
        form.add(help, g);
        final long bit = d.bitTimeNs();
        Runnable upd = new Runnable() {
            @Override
            public void run() {
                protocollab.engine.Faults.Kind k = (protocollab.engine.Faults.Kind) kind.getSelectedItem();
                boolean onLine = k == protocollab.engine.Faults.Kind.GLITCH || k == protocollab.engine.Faults.Kind.STUCK
                        || k == protocollab.engine.Faults.Kind.NOISE;
                lnL.setVisible(onLine);
                line.setVisible(onLine);
                atL.setVisible(k != protocollab.engine.Faults.Kind.NOISE && onLine);
                at.setVisible(atL.isVisible());
                wL.setText(k == protocollab.engine.Faults.Kind.NOISE ? "Pulse width (µs)"
                        : k == protocollab.engine.Faults.Kind.STUCK ? "Lasts (µs, 0 = to the end)" : "Lasts (µs)");
                wL.setVisible(onLine);
                width.setVisible(onLine);
                lvL.setVisible(k == protocollab.engine.Faults.Kind.STUCK);
                level.setVisible(lvL.isVisible());
                amL.setText(k == protocollab.engine.Faults.Kind.CLOCK_ERROR ? "Error (%: + fast, - slow)" : "Pulses");
                amL.setVisible(k == protocollab.engine.Faults.Kind.NOISE || k == protocollab.engine.Faults.Kind.CLOCK_ERROR);
                amount.setVisible(amL.isVisible());
                String[] tips = {
                    "<html><div style='width:260px'>The line flips for a moment. If that moment covers a sample point, "
                    + "the receiver reads a wrong bit. One bit lasts " + fmtUs(bit) + " µs.</div></html>",
                    "<html><div style='width:260px'>The line is held at one level, like a short circuit or a "
                    + "crashed chip that keeps SDA low.</div></html>",
                    "<html><div style='width:260px'>Many short random spikes on the line.</div></html>",
                    "<html><div style='width:260px'>The pull-up resistor is missing. Open-drain lines can only "
                    + "float up slowly through leakage, so they never really reach a 1.</div></html>",
                    "<html><div style='width:260px'>The receiver's clock runs fast or slow. UART has no clock line, "
                    + "so the error adds up over a byte: about 5 % is the limit.</div></html>"
                };
                help.setText(tips[k.ordinal()]);
                java.awt.Window w = javax.swing.SwingUtilities.getWindowAncestor(help);
                if (w != null) {
                    w.pack();
                }
            }
        };
        final Runnable fu = upd;
        kind.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fu.run();
            }
        });
        upd.run();
        while (true) {
            int r = javax.swing.JOptionPane.showConfirmDialog(this, form, "Inject a fault",
                    javax.swing.JOptionPane.OK_CANCEL_OPTION, javax.swing.JOptionPane.PLAIN_MESSAGE, Theme.icon("fault", 32));
            if (r != javax.swing.JOptionPane.OK_OPTION) {
                return false;
            }
            try {
                protocollab.engine.Faults.Kind k = (protocollab.engine.Faults.Kind) kind.getSelectedItem();
                long a = Math.round(Double.parseDouble(at.getText().trim()) * 1000);
                long w = Math.round(Double.parseDouble(width.getText().trim()) * 1000);
                double am = Double.parseDouble(amount.getText().trim());
                if (a < 0 || w < 0 || (k == protocollab.engine.Faults.Kind.NOISE && (am < 1 || am > 10000))
                        || (k == protocollab.engine.Faults.Kind.CLOCK_ERROR && Math.abs(am) > 50)) {
                    throw new NumberFormatException();
                }
                f.kind = k;
                f.line = (String) line.getSelectedItem();
                f.at = a;
                f.width = k == protocollab.engine.Faults.Kind.GLITCH || k == protocollab.engine.Faults.Kind.NOISE ? Math.max(1, w) : w;
                f.level = level.getSelectedIndex();
                f.amount = am;
                return true;
            } catch (NumberFormatException ex) {
                javax.swing.JOptionPane.showMessageDialog(this, "Times must be 0 or more, noise 1 to 10000 pulses, "
                        + "and a clock error between -50 and 50 %.", "Inject a fault", javax.swing.JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    private static String fmtUs(long ns) {
        return protocollab.engine.Faults.trimNum(ns / 1000.0);
    }

    /** For lessons: replaces the faults and the sample rate. */
    private void setFaultsFromLesson(List<protocollab.engine.Faults.Fault> list, Long sampleNs, boolean clear) {
        if (clear) {
            faultModel.clear();
        }
        if (list != null) {
            for (protocollab.engine.Faults.Fault f : list) {
                faultModel.addElement(f.copy());
            }
        }
        syncFaults();
        if (sampleNs != null) {
            faults.sampleNs = sampleNs;
            updatingControls = true;
            sampleBox.setSelectedItem(sampleNs == 0 ? SAMPLE_RATES[0] : rateText(sampleNs));
            updatingControls = false;
        }
    }

    static String rateText(long ns) {
        double hz = 1e9 / ns;
        if (hz >= 1e6) {
            return protocollab.engine.Faults.trimNum(hz / 1e6) + " MHz";
        }
        return protocollab.engine.Faults.trimNum(hz / 1e3) + " kHz";
    }

    /** Extra help for names that are not plain fields: END=STOP/RESTART, READ=count. */
    private static String specialNames(ProtocolDef d) {
        if (!d.macros.isEmpty()) {
            StringBuilder m = new StringBuilder();
            for (String k : d.macros.keySet()) {
                m.append(m.length() > 0 ? ", " : "").append(k);
            }
            return specialNamesBase(d) + "<br>Shorthand: <b>" + m + "=</b>"
                    + (d.macros.containsValue("onewireSearch") ? " and the devices' ROM codes plays a whole Search ROM" : "");
        }
        return specialNamesBase(d);
    }

    private static String specialNamesBase(ProtocolDef d) {
        StringBuilder sb = new StringBuilder();
        for (String n : Transaction.choices(d).keySet()) {
            sb.append("<br>").append(Theme.esc(Transaction.describe(d, n)));
        }
        for (String n : d.params.keySet()) {
            sb.append("<br>").append(Theme.esc(Transaction.describe(d, n)));
        }
        return sb.toString();
    }

    /** About tab: the protocol, plus what the simulated chips did in the last run. */
    private void updateAboutDevices(Simulation s) {
        if (s == null) {
            aboutArea.setText(aboutBase);
            return;
        }
        StringBuilder sb = new StringBuilder(aboutBase);
        if (faults.active()) {
            sb.append("\nInjected faults (Scope tab):\n");
            for (protocollab.engine.Faults.Fault f : faults.list) {
                if (f.enabled) {
                    sb.append("  - ").append(f.hidden ? "a mystery fault (that is for you to find)" : f.describe()).append('\n');
                }
            }
            if (faults.sampleNs > 0) {
                sb.append("  - Logic analyzer samples every ").append(protocollab.engine.Faults.ns(faults.sampleNs))
                        .append(": the decoder only sees the wire at those moments.\n");
            }
        }
        if (!s.ruleLog.isEmpty()) {
            sb.append("\nTransactions (checked against the USB rules):\n");
            for (String l : s.ruleLog) {
                sb.append("  ").append(l).append('\n');
            }
        }
        if (!s.canNodes.isEmpty()) {
            sb.append("\nCAN error handling (on because something can go wrong in this run):\n");
            for (String l : s.canLog) {
                sb.append("  - ").append(l).append('\n');
            }
            if (s.canLog.isEmpty()) {
                sb.append("  - no errors\n");
            }
            sb.append("Error counters at the end:\n");
            for (protocollab.engine.CanErrors.Node n : s.canNodes) {
                sb.append("  ").append(n.name).append(": TEC ").append(n.tec).append(", REC ").append(n.rec)
                        .append(" - ").append(n.stateText()).append('\n');
            }
            sb.append("(error active below 128, error passive from 128, bus off above 255 on TEC)\n");
        }
        if (s.stuffBits > 0) {
            sb.append("\nBit stuffing: ").append(s.stuffBits)
                    .append(" stuff bit(s) were inserted by the sender and removed by the receiver.\n");
        }
        for (Simulation.Loss l : s.arbitration) {
            sb.append("\nArbitration at ").append(fmtTime(l.time)).append(": ").append(l.loser)
                    .append(" sent a 1 but saw ").append(l.line).append(" at 0 (").append(l.winner)
                    .append(" sent a 0), so ").append(l.loser).append(" stopped and sent its frame again afterwards.\n");
        }
        if (s.devices == null) {
            aboutArea.setText(sb.toString());
            aboutArea.setCaretPosition(0);
            return;
        }
        sb.append("\nWhat the chips did in the last run:\n");
        List<String> log = s.devices.log();
        for (int i = 0; i < log.size() && i < 80; i++) {
            sb.append("  ").append(log.get(i)).append('\n');
        }
        if (log.size() > 80) {
            sb.append("  ... ").append(log.size() - 80).append(" more\n");
        }
        sb.append("\nChip state after the run:\n").append(s.devices.describe());
        aboutArea.setText(sb.toString());
        aboutArea.setCaretPosition(0);
    }

    private void setResults(Simulation s, List<Item> f) {
        updateAboutDevices(s);
        if (s != null) {
            legend.setText(s.recorded ? "<html>A recording of real wires: who drove each line is not known. "
                    + "White dots = sample points. Wheel = zoom, drag = pan, double-click = fit.</html>" : legendText(s.def));
        }
        sim = s;
        frames = f;
        scope.setData(s, f);
        ledStrip.setFrames(f);
        updatingTable = true;
        logModel.set(f);
        updatingTable = false;
        rebuildSteps();
        updateBreakMarks();
        for (protocollab.learn.LessonHost.Events ev : new ArrayList<protocollab.learn.LessonHost.Events>(lessonEvents)) {
            ev.decoded(f);
        }
        if (s != null) {
            int errs = 0;
            for (Item it : f) {
                if (it.hasError()) {
                    errs++;
                }
            }
            status.setText(f.size() + " frame(s) decoded, " + errs + " with errors  |  "
                    + s.conflicts.size() + " bus conflict(s)"
                    + (s.stuffBits > 0 ? "  |  " + s.stuffBits + " stuff bits" : "")
                    + (s.arbitration.isEmpty() ? "" : "  |  " + s.arbitration.size() + " lost arbitration")
                    + (faultCount() > 0 ? "  |  " + faultCount() + " fault(s) injected" : "")
                    + canStatus(s)
                    + (s.sampleNs > 0 ? "  |  captured at " + rateText(s.sampleNs) + " (dashed blue)" : "")
                    + (s.recorded ? "  |  recorded" : "")
                    + "  |  one bit = " + fmtTime(s.bitNsOverride > 0 ? s.bitNsOverride : s.def.bitTimeNs())
                    + "  |  total " + fmtTime(s.endTime));
        }
    }

    // ------------------------------------------------------------ stepping

    private void rebuildSteps() {
        stepList = new ArrayList<Item>();
        parentOf.clear();
        for (Item f : frames) {
            for (Item c : f.children) {
                parentOf.put(c, f);
                for (Item b : c.children) {
                    parentOf.put(b, c);
                }
            }
        }
        Granularity g = (Granularity) granBox.getSelectedItem();
        for (Item f : frames) {
            if (g == Granularity.FRAME) {
                stepList.add(f);
                continue;
            }
            for (Item c : f.children) {
                if (g == Granularity.FIELD) {
                    stepList.add(c);
                } else if (c.kind == Item.Kind.FIELD || c.kind == Item.Kind.COND) {
                    stepList.addAll(c.children);
                } else {
                    stepList.add(c);
                }
            }
        }
        showAll();
    }

    /** Moves by delta steps; returns false at either end. */
    private boolean step(int delta) {
        if (stepList.isEmpty()) {
            return false;
        }
        int n = stepIndex + delta;
        if (stepIndex >= stepList.size()) {
            n = delta > 0 ? stepList.size() : stepList.size() - 1;
        }
        if (n < -1 || n >= stepList.size()) {
            return false;
        }
        goTo(n);
        return true;
    }

    private void goTo(int n) {
        stepIndex = n;
        if (n < 0) {
            scope.setCursor(0, null);
            stepInfo.setText("Ready: press Step to walk through the waveform ("
                    + stepList.size() + " steps)");
            caption.setText(current != null && current.result.def != null ? current.result.def.description : "");
            caption.setForeground(Theme.TEXT);
            if (!stepList.isEmpty()) {
                scope.reveal(stepList.get(0), granBox.getSelectedItem() == Granularity.BIT ? 60 : 20);
            }
            selectRow(null);
            return;
        }
        Item it = stepList.get(n);
        stepInfo.setIcon(null);
        scope.setCursor(it.t1, it);
        scope.reveal(it, granBox.getSelectedItem() == Granularity.BIT ? 60 : 30);
        fireStepped(it);
        stepInfo.setText("Step " + (n + 1) + " of " + stepList.size() + "  -  frame " + (it.frame + 1)
                + "  -  " + title(it) + "   @ " + fmtTime(it.t0));
        showCaption(it);
        selectRow(it);
    }

    /**
     * Highlights the table row for an item and scrolls it into view. Bits and
     * condition steps are not rows, so the field or condition that contains them is used.
     * Selection changes made here do not feed back into the stepping.
     */
    private void selectRow(Item it) {
        int row = -1;
        if (it != null) {
            List<Item> rows = logModel.rows;
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) == it) {
                    row = i;
                    break;
                }
            }
            if (row < 0) {
                for (int i = 0; i < rows.size(); i++) {
                    Item r = rows.get(i);
                    if (r.kind != Item.Kind.FRAME && r.children.contains(it)) {
                        row = i;
                        break;
                    }
                }
            }
        }
        updatingTable = true;
        try {
            if (row < 0) {
                logTable.clearSelection();
            } else {
                logTable.setRowSelectionInterval(row, row);
                logTable.scrollRectToVisible(logTable.getCellRect(row, 0, true));
            }
        } finally {
            updatingTable = false;
        }
    }

    private void showAll() {
        stepIndex = stepList.size();
        stepInfo.setIcon(null);
        selectRow(null);
        scope.setCursor(-1, null);
        stepInfo.setText(frames.isEmpty() ? " " : "<html>Showing everything. Press " + Theme.inlineIcon("first")
                + " then " + Theme.inlineIcon("step") + " to walk through it.</html>");
        caption.setText(frames.isEmpty() ? "" : decodeHidden ? frames.size() + " frame(s): values hidden in this challenge"
                : frames.size() + " frame(s): " + summaries());
        caption.setForeground(Theme.TEXT);
    }

    private String summaries() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < frames.size() && i < 8; i++) {
            sb.append(i > 0 ? "  |  " : "").append(frames.get(i).label);
        }
        if (frames.size() > 8) {
            sb.append("  ...");
        }
        return sb.toString();
    }

    private void showItem(Item it) {
        int best = -1;
        for (int i = 0; i < stepList.size(); i++) {
            if (stepList.get(i).t1 <= it.t1) {
                best = i;
            }
        }
        stepIndex = best;
        scope.setCursor(it.t1, it);
        scope.reveal(it, 30);
        stepInfo.setText("Frame " + (it.frame + 1) + "  -  " + title(it) + "   @ " + fmtTime(it.t0));
        showCaption(it);
        selectRow(it);
        fireStepped(it);
    }

    private String title(Item it) {
        if (it.kind == Item.Kind.BIT) {
            return it.name + " = " + it.label;
        }
        if (decodeHidden && (it.kind == Item.Kind.FIELD || it.kind == Item.Kind.FRAME)) {
            return it.kind == Item.Kind.FIELD ? it.name + " = ?" : it.name;
        }
        return it.label;
    }

    private void showCaption(Item it) {
        String err = it.error;
        if (err == null && it.hasError()) {
            err = "something inside this part is wrong; step through it to see where";
        }
        if (err != null) {
            caption.setForeground(Theme.ERROR);
            caption.setText("ERROR: " + err + "\n" + it.caption);
        } else {
            caption.setForeground(Theme.TEXT);
            caption.setText(it.caption);
        }
        if (decodeHidden && (it.kind == Item.Kind.FIELD || it.kind == Item.Kind.FRAME)) {
            caption.setForeground(Theme.ACCENT);
            caption.setText("The decoded value is hidden in this challenge. Step through the bits and work it out!");
        }
        caption.setCaretPosition(0);
    }

    private void editChips() {
        if (current == null || current.result.def == null) {
            return;
        }
        ProtocolDef d = current.result.def;
        ChipsDialog dlg = new ChipsDialog(this, d.devices, fileChips.containsKey(current)
                ? fileChips.get(current) : new ArrayList<ProtocolDef.DeviceDef>());
        dlg.setVisible(true);
        if (dlg.accepted()) {
            d.devices.clear();
            d.devices.addAll(dlg.result());
            String keep = sendArea.getText();
            Entry e = current;
            current = null;
            select(e); // refresh the About text
            sendArea.setText(keep);
            sendArea.setCaretPosition(0);
            run(); // and run again with the new chips, keeping what was typed
        }
    }

    // ------------------------------------------------------------ breakpoints

    /** The top-level part (field, condition, level) an item belongs to; frames stay frames. */
    private Item topOf(Item it) {
        Item p = parentOf.get(it);
        if (it.kind == Item.Kind.BIT || (it.kind == Item.Kind.SET && p != null && p.kind == Item.Kind.COND)) {
            return p != null ? p : it;
        }
        return it;
    }

    /**
     * The breakpoint that fires when stepping onto stepList[i], or null.
     * Bit steps fire for their field on the field's first bit; time breakpoints fire
     * when the cursor passes the time.
     */
    private Breakpoint hitAt(int i) {
        if (bpPanel == null || i < 0 || i >= stepList.size()) {
            return null;
        }
        Item it = stepList.get(i);
        long prevEnd = i > 0 ? stepList.get(i - 1).t1 : -1;
        Item parent = parentOf.get(it);
        boolean first = parent != null && parent.kind != Item.Kind.FRAME && !parent.children.isEmpty()
                && parent.children.get(0) == it;
        for (Breakpoint b : bpPanel.breakpoints()) {
            if (!b.enabled) {
                continue;
            }
            if (b.kind == Breakpoint.Kind.TIME) {
                if (b.value > prevEnd && b.value <= it.t1) {
                    return b;
                }
                continue;
            }
            if (b.matches(it, frames)) {
                return b;
            }
            if (first && b.matches(parent, frames)) {
                return b;
            }
        }
        return null;
    }

    private void announceHit(int i) {
        Breakpoint b = hitAt(i);
        if (b == null) {
            return;
        }
        Item it = stepList.get(i);
        stepInfo.setIcon(Theme.icon("breakpoint", 16));
        stepInfo.setText("Breakpoint: " + b.describe((Decoder.NumberFormat) fmtBox.getSelectedItem())
                + "   -  step " + (i + 1) + " of " + stepList.size() + "  -  " + title(it) + "   @ " + fmtTime(it.t0));
    }

    private void continueToBreak() {
        if (stepList.isEmpty()) {
            return;
        }
        int start = stepIndex >= stepList.size() ? 0 : stepIndex + 1;
        for (int i = Math.max(0, start); i < stepList.size(); i++) {
            if (hitAt(i) != null) {
                goTo(i);
                announceHit(i);
                return;
            }
        }
        showAll();
        boolean any = false;
        for (Breakpoint b : bpPanel.breakpoints()) {
            any |= b.enabled;
        }
        stepInfo.setText(any ? "No breakpoint hit after that point. Showing everything."
                : "No breakpoints set. Add one in the Breaks tab, press F9 on a step, or right-click the scope.");
    }

    private boolean rowHasBreak(Item row) {
        if (bpPanel == null) {
            return false;
        }
        for (Breakpoint b : bpPanel.breakpoints()) {
            if (b.enabled && b.kind != Breakpoint.Kind.TIME && b.kind != Breakpoint.Kind.FRAME
                    && row.kind != Item.Kind.FRAME && b.matches(row, frames)) {
                return true;
            }
            if (b.enabled && b.kind == Breakpoint.Kind.FRAME && row.kind == Item.Kind.FRAME && b.matches(row, frames)) {
                return true;
            }
        }
        return false;
    }

    private void breakpointsChanged() {
        logTable.repaint();
        updateBreakMarks();
    }

    private void updateBreakMarks() {
        List<Long> marks = new ArrayList<Long>();
        if (bpPanel != null) {
            for (Breakpoint b : bpPanel.breakpoints()) {
                if (b.enabled && b.kind == Breakpoint.Kind.TIME) {
                    marks.add(b.value);
                }
            }
            for (Item f : frames) {
                for (Item c : f.children) {
                    if (rowHasBreak(c)) {
                        marks.add(c.t0);
                    }
                }
                if (rowHasBreak(f)) {
                    marks.add(f.t0);
                }
            }
        }
        scope.setBreakMarks(marks);
    }

    /** F9: toggle a breakpoint at the part under the current step. */
    private void toggleBreakHere() {
        if (stepIndex < 0 || stepIndex >= stepList.size()) {
            stepInfo.setText("Step to a part first, then press F9 to set or remove a breakpoint there.");
            return;
        }
        Item part = topOf(stepList.get(stepIndex));
        Breakpoint b = partBreak(part);
        if (b == null) {
            return;
        }
        boolean added = bpPanel.toggle(b);
        stepInfo.setIcon(added ? Theme.icon("breakpoint", 16) : null);
        stepInfo.setText((added ? "Breakpoint set at " : "Breakpoint removed from ") + b.describe(null));
    }

    private Breakpoint partBreak(Item part) {
        if (part.kind == Item.Kind.FRAME) {
            return Breakpoint.frame(part.frame + 1);
        }
        int idx = Breakpoint.indexInFrame(part, frames);
        return idx < 0 ? null : Breakpoint.part(part.frame, idx, part.label);
    }

    /** Right-click menu for a part in the table or the scope. */
    private javax.swing.JPopupMenu breakMenu(final Item part) {
        javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
        final Breakpoint here = partBreak(part);
        if (here != null) {
            javax.swing.JMenuItem a = new javax.swing.JMenuItem(part.kind == Item.Kind.FRAME
                    ? "Break at the start of frame " + (part.frame + 1) : "Break at this part (" + part.label + ")");
            a.setIcon(Theme.icon("breakpoint", 16));
            a.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    bpPanel.toggle(here);
                }
            });
            m.add(a);
        }
        if (part.kind == Item.Kind.FIELD) {
            for (final java.util.Map.Entry<String, Long> v : part.values.entrySet()) {
                javax.swing.JMenuItem a = new javax.swing.JMenuItem("Break whenever " + v.getKey() + " = "
                        + Decoder.formatValue(v.getValue(), Math.max(8, Transaction.width(sim.def, v.getKey())),
                                (Decoder.NumberFormat) fmtBox.getSelectedItem()));
                a.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        bpPanel.add(Breakpoint.fieldEquals(v.getKey(), v.getValue()));
                    }
                });
                m.add(a);
            }
            if (part.label != null && part.label.contains("NACK")) {
                javax.swing.JMenuItem a = new javax.swing.JMenuItem("Break on every NACK");
                a.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        bpPanel.add(Breakpoint.nack());
                    }
                });
                m.add(a);
            }
        }
        if (part.kind == Item.Kind.COND) {
            javax.swing.JMenuItem a = new javax.swing.JMenuItem("Break on every " + part.name);
            a.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    bpPanel.add(Breakpoint.condition(part.name));
                }
            });
            m.add(a);
        }
        javax.swing.JMenuItem err = new javax.swing.JMenuItem("Break on any error");
        err.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bpPanel.add(Breakpoint.anyError());
            }
        });
        m.add(err);
        return m;
    }

    // ------------------------------------------------------------ scope tab

    private JComponent buildScopeTab() {
        JPanel p = new JPanel(new java.awt.GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.anchor = java.awt.GridBagConstraints.WEST;
        c.fill = java.awt.GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new java.awt.Insets(2, 0, 2, 0);
        p.add(heading("Show"), c);
        for (javax.swing.JCheckBox cb : new javax.swing.JCheckBox[]{cbVolts, cbShapes, cbNumbers, cbMarkers, cbDrivers}) {
            c.gridy++;
            cb.setFocusable(false);
            p.add(cb, c);
            cb.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    applyScopeOptions();
                }
            });
        }
        c.gridy++;
        c.gridwidth = 1;
        c.weightx = 0;
        p.add(new JLabel("Numbers  "), c);
        c.gridx = 1;
        c.weightx = 1;
        p.add(fmtBox, c);
        fmtBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                run();
            }
        });

        c.gridx = 0;
        c.gridy++;
        c.gridwidth = 2;
        c.insets = new java.awt.Insets(14, 0, 2, 0);
        p.add(heading("Electrical"), c);
        c.insets = new java.awt.Insets(2, 0, 2, 0);
        c.gridy++;
        cbEdges.setFocusable(false);
        p.add(cbEdges, c);
        cbEdges.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                applyScopeOptions();
                run();
            }
        });
        supplyBox.setEditable(true);
        for (javax.swing.JSpinner sp : new javax.swing.JSpinner[]{pullupSpin, capSpin, vihSpin, vilSpin}) {
            javax.swing.JComponent ed = sp.getEditor();
            if (ed instanceof javax.swing.JSpinner.DefaultEditor) {
                javax.swing.JFormattedTextField tf = ((javax.swing.JSpinner.DefaultEditor) ed).getTextField();
                tf.setHorizontalAlignment(javax.swing.JTextField.LEFT);
                tf.setColumns(6);
            }
            sp.setPreferredSize(new Dimension(120, 26));
        }
        supplyBox.setPreferredSize(new Dimension(120, 26));
        fmtBox.setPreferredSize(new Dimension(120, 26));
        Object[][] rows = {
            {"Supply (V)", supplyBox}, {"Pull-up (k\u03A9)", pullupSpin}, {"Line capacitance (pF)", capSpin},
            {"VIH (% of supply)", vihSpin}, {"VIL (% of supply)", vilSpin}
        };
        for (Object[] r : rows) {
            c.gridy++;
            c.gridx = 0;
            c.gridwidth = 1;
            c.weightx = 0;
            p.add(new JLabel((String) r[0] + "  "), c);
            c.gridx = 1;
            c.weightx = 1;
            p.add((Component) r[1], c);
        }
        javax.swing.event.ChangeListener ch = new javax.swing.event.ChangeListener() {
            @Override
            public void stateChanged(javax.swing.event.ChangeEvent e) {
                electricalChanged();
            }
        };
        pullupSpin.addChangeListener(ch);
        capSpin.addChangeListener(ch);
        vihSpin.addChangeListener(ch);
        vilSpin.addChangeListener(ch);
        supplyBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                electricalChanged();
            }
        });
        c.gridx = 0;
        c.gridy++;
        c.gridwidth = 2;
        c.insets = new java.awt.Insets(8, 0, 2, 0);
        elecInfo.setVerticalAlignment(javax.swing.SwingConstants.TOP);
        p.add(elecInfo, c);
        c.gridy++;
        JButton reset = new ToolButton("Reset to protocol values", Theme.icon("reload", 16), "Use the values from the definition file", false);
        reset.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (current != null && current.result.def != null) {
                    elec = current.result.def.electrical.copy();
                    loadElectricalControls();
                    run();
                }
            }
        });
        c.fill = java.awt.GridBagConstraints.NONE;
        p.add(reset, c);
        c.gridy = addHandsOnControls(p, c, c.gridy + 1);
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new java.awt.Insets(14, 0, 2, 0);
        c.fill = java.awt.GridBagConstraints.HORIZONTAL;
        JLabel tip = new JLabel("<html><div style='width:250px'><font color='#8B949E'>Right-click the scope to place measuring cursors A and B. "
                + "Hover anywhere to read each line's level, voltage and who drives it.<br><br>"
                + "Try it: in I2C, raise the pull-up to 47 k\u03A9 or the capacitance to 1000 pF and run again. "
                + "The edges get too slow to reach VIH and the bus breaks.</font></div></html>");
        p.add(tip, c);
        c.gridy++;
        c.weighty = 1;
        p.add(Box.createVerticalGlue(), c);
        JScrollPane sp = new JScrollPane(p, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        return sp;
    }

    private static JLabel heading(String t) {
        JLabel l = new JLabel(t.toUpperCase());
        l.setForeground(Theme.TEXT_DIM);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 11f));
        return l;
    }

    private void applyScopeOptions() {
        ScopePanel.Options o = scope.options();
        o.voltages = cbVolts.isSelected();
        o.busShapes = cbShapes.isSelected();
        o.clockNumbers = cbNumbers.isSelected();
        o.markers = cbMarkers.isSelected();
        o.drivers = cbDrivers.isSelected();
        o.realEdges = cbEdges.isSelected();
        boolean on = cbEdges.isSelected();
        supplyBox.setEnabled(on);
        pullupSpin.setEnabled(on);
        capSpin.setEnabled(on);
        vihSpin.setEnabled(on);
        vilSpin.setEnabled(on);
        scope.optionsChanged();
    }

    private void loadElectricalControls() {
        updatingControls = true;
        try {
            supplyBox.setSelectedItem(String.valueOf(elec.supply));
            pullupSpin.setValue(elec.pullupOhms / 1000.0);
            capSpin.setValue(elec.capacitancePf);
            vihSpin.setValue((int) Math.round(elec.vih * 100));
            vilSpin.setValue((int) Math.round(elec.vil * 100));
        } finally {
            updatingControls = false;
        }
        updateElecInfo();
    }

    private void electricalChanged() {
        if (updatingControls) {
            return;
        }
        try {
            double v = Double.parseDouble(String.valueOf(supplyBox.getSelectedItem()).trim());
            if (v >= 0.5 && v <= 48) {
                elec.supply = v;
            }
        } catch (NumberFormatException ignored) {
            // keep the old supply
        }
        elec.pullupOhms = ((Number) pullupSpin.getValue()).doubleValue() * 1000.0;
        elec.capacitancePf = ((Number) capSpin.getValue()).doubleValue();
        int vih = ((Number) vihSpin.getValue()).intValue();
        int vil = ((Number) vilSpin.getValue()).intValue();
        if (vil >= vih) {
            vil = vih - 5;
            updatingControls = true;
            vilSpin.setValue(vil);
            updatingControls = false;
        }
        elec.vih = vih / 100.0;
        elec.vil = vil / 100.0;
        updateElecInfo();
        run();
    }

    /** Explains how fast the open-drain edges are compared with the bit time. */
    private void updateElecInfo() {
        if (current == null || current.result.def == null) {
            elecInfo.setText(" ");
            return;
        }
        ProtocolDef d = current.result.def;
        boolean od = false;
        for (ProtocolDef.LineDef l : d.lines) {
            od |= l.drive == ProtocolDef.Drive.OPENDRAIN;
        }
        double half = d.bitTimeNs() / 2.0;
        StringBuilder sb = new StringBuilder("<html><div style='width:250px'>");
        if (od) {
            double tau = Analog.tauNs(elec.pullupOhms, elec.capacitancePf);
            double toVih = tau * Math.log(1 / (1 - elec.vih));
            boolean slow = toVih > half * 0.8;
            sb.append("Pull-up edge: \u03C4 = R\u00B7C = ").append(fmtTime((long) Math.round(tau)))
                    .append("<br>Time to reach VIH: <font color='").append(slow ? "#FF6B6B" : "#4CC38A").append("'><b>")
                    .append(fmtTime((long) Math.round(toVih))).append("</b></font>")
                    .append(" (half a bit is ").append(fmtTime((long) half)).append(")");
            if (slow) {
                sb.append("<br><font color='#FF6B6B'>Too slow: bits may be read wrong.</font>");
            }
        } else {
            double tau = Analog.tauNs(elec.driveOhms, elec.capacitancePf);
            sb.append("Push-pull edge: \u03C4 = ").append(fmtTime((long) Math.max(1, Math.round(tau))))
                    .append(" (driver ").append((int) elec.driveOhms).append(" \u03A9)<br>")
                    .append("Pull-up only matters for open-drain lines.");
        }
        sb.append("</div></html>");
        elecInfo.setText(sb.toString());
    }

    private void applySpeed() {
        int ms = SPEEDS[speedSlider.getValue()];
        playTimer.setDelay(ms);
        playTimer.setInitialDelay(Math.min(ms, 400));
        double perSec = 1000.0 / ms;
        speedLabel.setText(perSec < 1 ? String.format(java.util.Locale.ROOT, "%.1f step/s", perSec)
                : String.format(java.util.Locale.ROOT, "%.0f steps/s", perSec));
    }

    private void stopPlay() {
        if (playTimer != null && playTimer.isRunning()) {
            playTimer.stop();
        }
        playButton.setIcon(Theme.icon("play", 20));
        playButton.setToolTipText("Step automatically");
    }

    private void exportVcd() {
        if (sim == null) {
            return;
        }
        File f = saveAs("vcd", "Value Change Dump", "");
        if (f == null) {
            return;
        }
        try {
            VcdWriter.write(sim, f);
            status.setText("Saved " + f.getName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage(),
                    ProtocolLab.APP_NAME, JOptionPane.ERROR_MESSAGE);
        }
    }

    // ------------------------------------------------------------ helpers

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            sb.append(sb.length() > 0 ? ", " : "").append(s);
        }
        return sb.toString();
    }

    public static String fmtTime(long ns) {
        double a = Math.abs((double) ns);
        if (a >= 1e9) {
            return trim(ns / 1e9) + " s";
        }
        if (a >= 1e6) {
            return trim(ns / 1e6) + " ms";
        }
        if (a >= 1e3) {
            return trim(ns / 1e3) + " µs";
        }
        return ns + " ns";
    }

    static String fmtRate(double r) {
        if (r >= 1e6) {
            return trim(r / 1e6) + " Mbit/s";
        }
        if (r >= 1e3) {
            return trim(r / 1e3) + " kbit/s";
        }
        return trim(r) + " bit/s";
    }

    private static String trim(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.3f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    // ------------------------------------------------------------ lesson host

    private static void later(Runnable r) {
        if (r != null) {
            javax.swing.SwingUtilities.invokeLater(r);
        }
    }

    private void fireStepped(Item it) {
        Item part = topOf(it);
        for (protocollab.learn.LessonHost.Events ev : new ArrayList<protocollab.learn.LessonHost.Events>(lessonEvents)) {
            ev.stepped(it, part);
        }
    }

    @Override
    public void addLessonEvents(protocollab.learn.LessonHost.Events e) {
        lessonEvents.add(e);
    }

    @Override
    public void applySetup(protocollab.learn.Lesson.Setup s, java.util.Map<String, Long> vars, final Runnable done) {
        boolean needRun = false;
        if (s.protocol != null) {
            for (int i = 0; i < protocolBox.getItemCount(); i++) {
                Entry e = protocolBox.getItemAt(i);
                if (s.protocol.equals(e.resource)) {
                    if (e != current) {
                        select(e);
                    }
                    needRun = true;
                }
            }
        }
        if (s.tab != null) {
            int ti = tabIndex(s.tab);
            if (ti >= 0) {
                tabs.setSelectedIndex(ti);
            }
        }
        if (s.granularity != null) {
            granBox.setSelectedItem("bit".equals(s.granularity) ? Granularity.BIT
                    : "field".equals(s.granularity) ? Granularity.FIELD : Granularity.FRAME);
        }
        if (!s.show.isEmpty()) {
            java.util.Map<String, javax.swing.JCheckBox> boxes = new java.util.HashMap<String, javax.swing.JCheckBox>();
            boxes.put("voltages", cbVolts);
            boxes.put("realEdges", cbEdges);
            boxes.put("busShapes", cbShapes);
            boxes.put("clockNumbers", cbNumbers);
            boxes.put("markers", cbMarkers);
            boxes.put("drivers", cbDrivers);
            for (java.util.Map.Entry<String, Boolean> e : s.show.entrySet()) {
                javax.swing.JCheckBox cb = boxes.get(e.getKey());
                if (cb != null && cb.isSelected() != e.getValue()) {
                    cb.setSelected(e.getValue());
                    needRun |= cb == cbEdges;
                }
            }
            applyScopeOptions();
        }
        if (s.resetElectrical || s.pullup != null || s.capacitance != null) {
            if (s.resetElectrical && current != null && current.result.def != null) {
                elec = current.result.def.electrical.copy();
            }
            if (s.pullup != null) {
                elec.pullupOhms = s.pullup;
            }
            if (s.capacitance != null) {
                elec.capacitancePf = s.capacitance;
            }
            loadElectricalControls();
            needRun = true;
        }
        if (s.hideDecoded != null) {
            setDecodeHidden(s.hideDecoded);
        }
        if (s.clearBreakpoints) {
            bpPanel.clearAll();
        }
        ProtocolDef cd = current != null && current.result.ok() ? current.result.def : null;
        if (s.clearFaults || !s.faults.isEmpty() || s.sampleNs != null) {
            List<protocollab.engine.Faults.Fault> fl = new ArrayList<protocollab.engine.Faults.Fault>();
            if (cd != null) {
                for (protocollab.learn.Lesson.FaultSpec fs : s.faults) {
                    fl.add(fs.toFault(cd));
                }
            }
            setFaultsFromLesson(fl, s.sampleNs, s.clearFaults);
            lessonTouchedFaults = true;
            needRun = true;
        }
        if (s.view != null) {
            boolean wasHand = handView;
            showSendView("frames".equals(s.view) ? "table" : s.view);
            needRun |= wasHand != handView;
        }
        if (s.hand != null && cd != null) {
            if (!handView) {
                showSendView("hand");
            }
            handPanel.load(cd);
            handPanel.loadQuiet(protocollab.learn.LessonPlayer.substitute(s.hand, vars));
            needRun = true;
        }
        if (s.send != null) {
            sendArea.setText(protocollab.learn.LessonPlayer.substitute(s.send, vars));
            sendArea.setCaretPosition(0);
            if (tableView) {
                frameEditor.load(current != null ? current.result.def : null);
            }
            needRun = true;
        }
        needRun |= s.run;
        final protocollab.learn.Lesson.Setup fs = s;
        Runnable then = new Runnable() {
            @Override
            public void run() {
                if ("start".equals(fs.stepTo)) {
                    goTo(-1);
                } else if ("end".equals(fs.stepTo)) {
                    showAll();
                } else if ("part".equals(fs.stepTo)) {
                    goToPart(fs.stepField, fs.stepFrame, false);
                }
                if (decodeHidden && fs.send != null) {
                    // the waveform stays; the Send box must not give the answer away
                    sendArea.setText("# Mystery challenge: what was sent is hidden.\n# Decode it from the scope!");
                    sendArea.setCaretPosition(0);
                }
                done.run();
            }
        };
        if (needRun) {
            pendingAfterRun = then;
            run();
        } else {
            later(then);
        }
    }

    private void setDecodeHidden(boolean hidden) {
        decodeHidden = hidden;
        scope.options().hideDecoded = hidden;
        scope.optionsChanged();
        logTable.repaint();
        if (stepIndex >= 0 && stepIndex < stepList.size()) {
            showCaption(stepList.get(stepIndex));
        } else if (stepIndex >= stepList.size()) {
            showAll();
        }
    }

    @Override
    public java.awt.Rectangle targetBounds(String name) {
        if (name == null) {
            return null;
        }
        if (name.startsWith("tab:")) {
            int i = tabIndex(name.substring(4));
            if (i < 0 || !tabs.isShowing()) {
                return null;
            }
            java.awt.Rectangle r = tabs.getBoundsAt(i);
            return r == null ? null : javax.swing.SwingUtilities.convertRectangle(tabs, r, getRootPane());
        }
        JComponent c = targets.get(name);
        if (c == null || !c.isShowing()) {
            return null;
        }
        return javax.swing.SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), getRootPane());
    }

    /** Finds a tab by its logical name (the component name), whatever its visible title. */
    private int tabIndex(String name) {
        for (int i = 0; i < tabs.getTabCount(); i++) {
            java.awt.Component c = tabs.getComponentAt(i);
            if (c != null && name.equals(c.getName())) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public List<Item> decodedFrames() {
        return frames;
    }

    @Override
    public ProtocolDef currentDefinition() {
        return current != null && current.result.ok() ? current.result.def : null;
    }

    // ------------------------------------------------------------ for video recordings (AutoPlay, PromoPlay)

    /** The Learn tab's panel. */
    public protocollab.learn.LearnPanel learnPanel() {
        return learnPanel;
    }

    /** Imports a recording file and decodes it, as the Import button does after the file is picked. */
    public void importRecording(File f) {
        importCapture(f, 0);
    }

    /** A toolbar button or other named control (the same names as lesson pointers use), or null. */
    public JComponent target(String name) {
        return targets.get(name);
    }

    /** Shows a tab of the left side: "Learn", "Send", "Definition", "Scope", "Breaks" or "About". */
    public void showTab(String name) {
        int i = tabIndex(name);
        if (i >= 0) {
            tabs.setSelectedIndex(i);
        }
    }

    public JTabbedPane tabs() {
        return tabs;
    }

    @Override
    public void pressButton(String id) {
        JComponent c = targets.get(id);
        if (c instanceof JButton) {
            ((JButton) c).doClick(0);
        }
    }

    @Override
    public void goToPart(String field, int frame, boolean nack) {
        for (int i = 0; i < stepList.size(); i++) {
            Item part = topOf(stepList.get(i));
            boolean ok = (frame == 0 || part.frame == frame - 1)
                    && (field == null || field.equalsIgnoreCase(part.name))
                    && (!nack || (part.label != null && part.label.contains("NACK")));
            if (ok) {
                goTo(i);
                return;
            }
        }
    }

    @Override
    public void sendAndRun(String text) {
        sendArea.setText(text);
        sendArea.setCaretPosition(0);
        if (tableView) {
            frameEditor.load(current != null ? current.result.def : null);
        }
        run();
    }

    @Override
    public void setPullup(Double ohms, Double capacitancePf) {
        if (ohms != null) {
            elec.pullupOhms = ohms;
        }
        if (capacitancePf != null) {
            elec.capacitancePf = capacitancePf;
        }
        if (!cbEdges.isSelected()) {
            cbEdges.setSelected(true);
            applyScopeOptions();
        }
        loadElectricalControls();
        run();
    }

    @Override
    public void showHandsOn(String handScript, Long sampleNs, boolean clearFaults,
            List<protocollab.learn.Lesson.FaultSpec> addFaults) {
        ProtocolDef cd = current != null && current.result.ok() ? current.result.def : null;
        List<protocollab.engine.Faults.Fault> fl = new ArrayList<protocollab.engine.Faults.Fault>();
        if (cd != null) {
            for (protocollab.learn.Lesson.FaultSpec fs : addFaults) {
                fl.add(fs.toFault(cd));
            }
        }
        if (clearFaults || sampleNs != null || !fl.isEmpty()) {
            setFaultsFromLesson(fl, sampleNs, clearFaults);
            lessonTouchedFaults = true;
        }
        if (handScript != null) {
            if (!handView) {
                showSendView("hand");
            }
            handPanel.loadScript(handScript); // runs
            return;
        }
        run();
    }

    @Override
    public void lessonClosed() {
        if (decodeHidden) {
            setDecodeHidden(false);
        }
        if (lessonTouchedFaults) {
            lessonTouchedFaults = false;
            setFaultsFromLesson(null, 0L, true);
            run();
        }
    }

    @Override
    public void showPlayer(boolean show) {
        leftHolder.removeAll();
        if (show) {
            JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, learnPanel.player(), tabs);
            sp.setResizeWeight(0.5);
            sp.setDividerLocation(Math.max(330, leftHolder.getHeight() / 2));
            sp.setBorder(BorderFactory.createEmptyBorder());
            leftHolder.add(sp, BorderLayout.CENTER);
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    learnPanel.player().fitCard();
                }
            });
            if (tabs.getSelectedIndex() == 0) {
                tabs.setSelectedIndex(1);
            }
        } else {
            leftHolder.add(tabs, BorderLayout.CENTER);
            tabs.setSelectedIndex(0);
        }
        leftHolder.revalidate();
        leftHolder.repaint();
    }

    /** Holds a panel in a scroll pane so it always takes the pane's width and only scrolls up and down. */
    static final class WidthPanel extends JPanel implements javax.swing.Scrollable {
        private static final long serialVersionUID = 1L;

        WidthPanel(Component c) {
            super(new BorderLayout());
            setOpaque(false);
            add(c, BorderLayout.CENTER);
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
            return Math.max(16, r.height - 32);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    /** Decoded log: frames and their parts (bits are left out to keep it readable). */
    final class LogModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        final List<Item> rows = new ArrayList<Item>();
        private final String[] cols = {"Frame", "Time", "Kind", "Name", "Value", "Note"};

        void set(List<Item> frames) {
            rows.clear();
            for (Item f : frames) {
                rows.add(f);
                rows.addAll(f.children);
            }
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return cols.length;
        }

        @Override
        public String getColumnName(int c) {
            return cols[c];
        }

        @Override
        public Object getValueAt(int r, int c) {
            Item it = rows.get(r);
            switch (c) {
                case 0:
                    return it.kind == Item.Kind.FRAME ? String.valueOf(it.frame + 1) : "";
                case 1:
                    return fmtTime(it.t0);
                case 2:
                    return it.kind == Item.Kind.FRAME ? "FRAME" : "   " + it.kind.name().toLowerCase();
                case 3:
                    return it.name;
                case 4:
                    return it.kind == Item.Kind.FRAME ? "" : decodeHidden && it.kind == Item.Kind.FIELD ? "?" : it.label;
                default:
                    if (it.error != null) {
                        return "ERROR: " + it.error;
                    }
                    return it.kind == Item.Kind.FRAME ? (decodeHidden ? "?" : it.label) : "";
            }
        }
    }
}
