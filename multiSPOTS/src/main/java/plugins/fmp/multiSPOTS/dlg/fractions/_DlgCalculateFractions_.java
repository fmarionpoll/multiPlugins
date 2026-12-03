package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import org.jfree.chart.*;
import org.jfree.chart.entity.XYItemEntity;
import org.jfree.chart.event.ChartProgressEvent;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.Range;
import icy.gui.component.PopupPanel;
import icy.gui.frame.*;
import plugins.fmp.multiSPOTS.MultiSPOTS;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.secondary.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.tools.chart.interaction.SpotChartRoiFocus;

/** Replacement workflow: calculate, review with external zoomable evidence, then save one secondary snapshot. */
public final class _DlgCalculateFractions_ extends JPanel {
    private static final long serialVersionUID = 1L;
    final JList<Source> calculationInputs = new JList<>(catalog());
    final JList<Source> evidenceInputs = new JList<>(catalog());
    final JComboBox<String> reviewFilter = new JComboBox<>(new String[] {"Required", "Optional", "All spots"});
    final DefaultTableModel tableModel = new DefaultTableModel(new String[] {"Spot", "Cage", "Review", "Final consumed", "Reason / provenance"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    final JTable reviewTable = new JTable(tableModel);
    final JButton calculate = new JButton("1. Calculate"), inspect = new JButton("2. Review selected"), save = new JButton("3. Save");
    final JComboBox<DecisionKind> decisionKind = new JComboBox<>(DecisionKind.values());
    final JSpinner frame = new JSpinner(new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1));
    final JTextField reason = new JTextField(32);
    final JSpinner intactPercent = new JSpinner(new SpinnerNumberModel(80.0, 1.0, 100.0, 1.0));
    final JSpinner emptyPercent = new JSpinner(new SpinnerNumberModel(12.0, 0.0, 99.0, 1.0));
    final JSpinner confirmations = new JSpinner(new SpinnerNumberModel(3, 2, 20, 1));
    final JLabel summary = new JLabel("Calculate from primary measurements. Nothing is saved until Save.");
    final JTextArea explanation = new JTextArea(4, 70);
    final JButton apply = new JButton("Apply review decision"), clearDecision = new JButton("Remove decision"), evidence = new JButton("Show evidence"), aggregates = new JButton("Show aggregate");
    private MultiSPOTS parent;
    private Experiment experiment;
    private Path resultsDirectory, binDirectory;
    private SpotSecondaryInputLoader.Loaded loaded;
    private Result result;
    private final Map<String, Decision> decisions = new LinkedHashMap<>();
    private boolean busy, dirty, selectingExperiment, closing;
    // Calculated results can be saved without treating calculation alone as a user edit.
    private boolean reviewDirty;
    private int acceptedExperiment = -1;
    private IcyFrame workspace, evidenceFrame, aggregateFrame;
    private final ChartPanel evidenceChart = new ChartPanel(null), aggregateChart = new ChartPanel(null);
    private final StripView strip = new StripView(evidenceChart);
    private List<Source> usedSources = new ArrayList<>();
    private Settings usedSettings = Settings.defaults();

    public _DlgCalculateFractions_() {
        setLayout(new BorderLayout(6, 6));
        calculationInputs.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        evidenceInputs.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        calculationInputs.setSelectedIndices(new int[] {0, 1}); evidenceInputs.setSelectedIndices(new int[] {0, 1});
        calculationInputs.setVisibleRowCount(4); evidenceInputs.setVisibleRowCount(4);
        JPanel sources = new JPanel(new GridLayout(1, 2, 8, 0));
        sources.add(titled("Use for calculation (Ctrl-click for multiple)", new JScrollPane(calculationInputs)));
        sources.add(titled("Show as evidence (does not change calculation)", new JScrollPane(evidenceInputs)));
        JPanel top = new JPanel(); top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS)); top.add(sources);
        JButton rules = new JButton("How fractions are determined");
        rules.addActionListener(e -> {
            JTextArea text = new JTextArea(SpotSecondaryPolicy.description(), 24, 85); text.setEditable(false); text.setLineWrap(true); text.setWrapStyleWord(true);
            JOptionPane.showMessageDialog(this, new JScrollPane(text), "Calculation policy", JOptionPane.INFORMATION_MESSAGE);
        });
        top.add(row(new JLabel("Intact >= (% reference)"), intactPercent, new JLabel("Empty <= (%)"), emptyPercent,
                new JLabel("Confirmations"), confirmations, rules));
        top.add(row(calculate, inspect, save, new JLabel("Review"), reviewFilter, aggregates)); top.add(summary);
        add(top, BorderLayout.NORTH);
        reviewTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); reviewTable.setAutoCreateRowSorter(true);
        explanation.setEditable(false); explanation.setLineWrap(true); explanation.setWrapStyleWord(true);
        JPanel bottom = new JPanel(); bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.add(new JScrollPane(explanation));
        decisionKind.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int i, boolean selected, boolean focus) {
                Component c = super.getListCellRendererComponent(list, value, i, selected, focus);
                if (value instanceof DecisionKind) setText(decisionLabel((DecisionKind) value)); return c;
            }
        });
        bottom.add(row(decisionKind, new JLabel("First consumed camera frame (T starts at 0)"), frame, new JButton(new AbstractAction("Go to frame") {
            @Override public void actionPerformed(ActionEvent e) { goToFrame(); }
        })));
        reason.setToolTipText("Optional: leave blank to use the selected decision and, when applicable, the first consumed camera frame.");
        bottom.add(row(new JLabel("Reason (optional)"), reason, apply, clearDecision, evidence));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(reviewTable), bottom); split.setResizeWeight(.65);
        add(split, BorderLayout.CENTER);
        calculate.addActionListener(e -> calculateNow()); inspect.addActionListener(e -> showEvidence()); evidence.addActionListener(e -> showEvidence());
        save.addActionListener(e -> saveNow(null)); aggregates.addActionListener(e -> showAggregates());
        apply.addActionListener(e -> applyDecision()); clearDecision.addActionListener(e -> removeDecision());
        reviewFilter.addActionListener(e -> refreshRows());
        reviewTable.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) selectRow(); });
        reviewTable.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) showEvidence(); } });
        decisionKind.addActionListener(e -> frame.setEnabled(decisionKind.getSelectedItem() == DecisionKind.CONSUMED_FROM));
        calculationInputs.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) recipeChanged(); });
        intactPercent.addChangeListener(e -> recipeChanged()); emptyPercent.addChangeListener(e -> recipeChanged()); confirmations.addChangeListener(e -> recipeChanged());
        frame.setEnabled(false);
        evidenceChart.addChartMouseListener(new ChartMouseListener() {
            @Override public void chartMouseMoved(ChartMouseEvent e) { }
            @Override public void chartMouseClicked(ChartMouseEvent e) {
                if (e.getEntity() instanceof XYItemEntity) {
                    XYItemEntity item = (XYItemEntity) e.getEntity(); moveToSeconds(item.getDataset().getXValue(item.getSeriesIndex(), item.getItem()) * 60);
                }
            }
        });
        strip.timePicked = this::moveToSeconds;
        refreshActions();
    }
    public void init(JPanel mainPanel, String title, MultiSPOTS parent) {
        this.parent = parent;
        PopupPanel section = new PopupPanel(title); section.getMainPanel().setLayout(new BorderLayout());
        JButton open = new JButton("Calculate / review spot consumption"); open.addActionListener(e -> openWorkspace());
        section.getMainPanel().add(open); section.collapse(); mainPanel.add(section);
        acceptedExperiment = parent.expListComboLazy.getSelectedIndex();
        parent.expListComboLazy.addItemListener(e -> {
            if (selectingExperiment || e.getStateChange() != ItemEvent.SELECTED) return;
            int now = parent.expListComboLazy.getSelectedIndex(); if (now == acceptedExperiment) return;
            if (busy || reviewDirty && JOptionPane.showConfirmDialog(this, "Discard unsaved review decisions before changing experiment?",
                    "Unsaved review decisions", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
                selectingExperiment = true; parent.expListComboLazy.setSelectedIndex(acceptedExperiment); selectingExperiment = false; return;
            }
            acceptedExperiment = now; clearState();
        });
    }
    private void openWorkspace() {
        if (workspace == null || !workspace.isVisible()) {
            workspace = new IcyFrame("Calculate spot consumption - Calculate / Review / Save", true, true, true, true);
            workspace.setLayout(new BorderLayout()); workspace.add(this); workspace.setSize(1150, 700);
            workspace.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            workspace.addFrameListener(new IcyFrameAdapter() { @Override public void icyFrameClosing(IcyFrameEvent e) {
                if (closing || busy) return;
                if (reviewDirty) {
                    int choice = JOptionPane.showOptionDialog(_DlgCalculateFractions_.this, "Review decisions have not been saved.", "Close calculation",
                            JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, new String[] {"Save", "Discard", "Cancel"}, "Cancel");
                    if (choice == 0) { saveNow(() -> closeWorkspace()); return; }
                    if (choice != 1) return;
                }
                closeWorkspace();
            }});
            workspace.addToDesktopPane(); workspace.center();
        }
        workspace.setVisible(true); workspace.requestFocus();
    }
    private void closeWorkspace() { closing = true; workspace.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE); workspace.close(); closing = false; }
    private void clearState() {
        result = null; loaded = null; experiment = null; decisions.clear(); dirty = false; reviewDirty = false; tableModel.setRowCount(0);
        explanation.setText(""); summary.setText("Experiment changed. Calculate from primary measurements.");
        if (evidenceFrame != null) evidenceFrame.close(); if (aggregateFrame != null) aggregateFrame.close(); refreshActions();
    }
    private void calculateNow() {
        if (busy || parent == null) return;
        if (reviewDirty && JOptionPane.showConfirmDialog(this, "Recalculate using these inputs and keep the working review decisions? Changed evidence requires revalidation.",
                "Recalculate", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            intactPercent.commitEdit(); emptyPercent.commitEdit(); confirmations.commitEdit();
            Experiment exp = parent.expListComboLazy.getSelectedItem();
            if (exp == null || exp.getResultsDirectory() == null) throw new IllegalArgumentException("Open an experiment first");
            List<Source> selected = new ArrayList<>(calculationInputs.getSelectedValuesList());
            if (selected.isEmpty()) throw new IllegalArgumentException("Select at least one calculation input");
            Settings settings = new Settings(((Number) intactPercent.getValue()).doubleValue() / 100,
                    ((Number) emptyPercent.getValue()).doubleValue() / 100, ((Number) confirmations.getValue()).intValue());
            Path results = Paths.get(exp.getResultsDirectory()), bin = selectedBin(exp, results);
            Set<Source> requested = new LinkedHashSet<>(selected); requested.addAll(evidenceInputs.getSelectedValuesList());
            Map<String, Decision> working = new LinkedHashMap<>(decisions);
            boolean reuseWorking = experiment == exp && result != null;
            task("Calculating from primary evidence...", () -> {
                SpotSecondaryInputLoader.Loaded input = SpotSecondaryInputLoader.load(exp, results, bin, new ArrayList<>(requested));
                if (!reuseWorking) {
                    Result saved = SpotSecondaryStore.read(results); if (saved != null) working.putAll(saved.decisions);
                }
                Result calculated = SpotSecondaryCalculator.calculate(input.inputs, selected, settings, working);
                return () -> {
                    experiment = exp; resultsDirectory = results; binDirectory = bin; loaded = input; result = calculated;
                    usedSources = selected; usedSettings = settings; decisions.clear(); decisions.putAll(working); dirty = true;
                    refreshRows(); if (!input.warnings.isEmpty()) explanation.setText(String.join("\n", input.warnings));
                };
            });
        } catch (Exception e) { error(e); }
    }
    private Path selectedBin(Experiment exp, Path results) {
        String bin = parent.expListComboLazy.expListBinSubDirectory;
        if (bin == null || bin.isEmpty()) bin = exp.getKymosBinFullDirectory();
        if (bin == null || bin.isEmpty()) return null;
        Path path = Paths.get(bin); return path.isAbsolute() ? path : results.resolve(path);
    }
    private void refreshRows() {
        String selected = selectedName(); tableModel.setRowCount(0); if (result == null) { refreshActions(); return; }
        int required = 0, optional = 0;
        for (Fraction f : result.fractions) {
            if (f.review == Review.REQUIRED) required++; if (f.review == Review.OPTIONAL) optional++;
            int filter = reviewFilter.getSelectedIndex();
            if (filter == 0 && f.review != Review.REQUIRED || filter == 1 && f.review != Review.OPTIONAL) continue;
            double last = f.consumed.length == 0 ? Double.NaN : f.consumed[f.consumed.length - 1];
            tableModel.addRow(new Object[] {f.spot, f.cage, f.review, f.excluded ? "Excluded" : Double.isFinite(last) ? last : "Unknown", f.explanation});
        }
        summary.setText(result.fractions.size() + " spots | " + required + " required | " + optional + " optional | "
                + saveStatus() + " | " + result.descriptor.policy);
        if (tableModel.getRowCount() > 0) {
            int chosen = 0; for (int i = 0; i < tableModel.getRowCount(); i++) if (Objects.equals(tableModel.getValueAt(i, 0), selected)) chosen = i;
            int view = reviewTable.convertRowIndexToView(chosen); reviewTable.setRowSelectionInterval(view, view);
        }
        refreshActions();
    }
    private String selectedName() {
        int row = reviewTable.getSelectedRow(); return row < 0 ? null : (String) tableModel.getValueAt(reviewTable.convertRowIndexToModel(row), 0);
    }
    private Fraction selectedFraction() {
        if (result == null) return null; String name = selectedName();
        for (Fraction f : result.fractions) if (f.spot.equals(name)) return f; return null;
    }
    private Input selectedInput() {
        if (loaded == null) return null; String name = selectedName();
        for (Input input : loaded.inputs) if (input.spot.getName().equals(name)) return input; return null;
    }
    private void selectRow() {
        Fraction f = selectedFraction(); explanation.setText(f == null ? "" : f.explanation);
        if (f != null && evidenceFrame != null && evidenceFrame.isVisible()) refreshEvidence(); refreshActions();
    }
    private void applyDecision() {
        Fraction f = selectedFraction(); if (f == null || busy) return;
        try {
            DecisionKind kind = (DecisionKind) decisionKind.getSelectedItem();
            if (kind == DecisionKind.ACCEPT && f.review == Review.REQUIRED)
                throw new IllegalArgumentException("Resolve the quantity explicitly, or keep it unknown; approving a missing value cannot make it known");
            if (kind == DecisionKind.CONSUMED_FROM) frame.commitEdit();
            int frameIndex = ((Number) frame.getValue()).intValue();
            double time = kind == DecisionKind.CONSUMED_FROM ? cameraTime(frameIndex) : 0;
            decisions.put(f.spot, new Decision(kind, time, reviewReason(kind, frameIndex, reason.getText()), result.descriptor.inputFingerprint));
            recalculateDecisions();
        } catch (Exception e) { error(e); }
    }
    private void removeDecision() {
        String name = selectedName();
        if (name != null && !busy && decisions.remove(name) != null) recalculateDecisions();
    }
    private void recalculateDecisions() {
        Map<String, Decision> copy = new LinkedHashMap<>(decisions);
        task("Applying review decisions...", () -> {
            Result next = SpotSecondaryCalculator.calculate(loaded.inputs, usedSources, usedSettings, copy);
            return () -> { result = next; dirty = true; reviewDirty = true; refreshRows(); };
        });
    }
    private void saveNow(Runnable after) {
        if (result == null || busy) return;
        if (!recipeCurrent()) { summary.setText("Calculate again with the selected inputs and rules before saving."); return; }
        long unresolved = result.fractions.stream().filter(f -> f.review == Review.REQUIRED).count();
        if (unresolved > 0 && JOptionPane.showConfirmDialog(this, unresolved + " spots still require review. Save with unresolved quantities explicitly marked unknown?",
                "Save secondary measurements", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Result snapshot = result; Path directory = resultsDirectory;
        task("Saving secondary measurements...", () -> {
            SpotSecondaryStore.write(directory, snapshot);
            return () -> { dirty = false; reviewDirty = false; refreshRows(); summary.setText(summary.getText() + " | " + SpotSecondaryStore.FILENAME); if (after != null) after.run(); };
        });
    }
    private void showEvidence() {
        if (result == null || selectedInput() == null || busy) return;
        List<Source> displayed = new ArrayList<>(evidenceInputs.getSelectedValuesList());
        boolean missing = displayed.stream().anyMatch(s -> !selectedInput().primary.containsKey(s));
        if (missing) {
            Set<Source> requested = new LinkedHashSet<>(usedSources); requested.addAll(displayed);
            task("Loading display evidence; calculation is unchanged...", () -> {
                SpotSecondaryInputLoader.Loaded more = SpotSecondaryInputLoader.load(experiment, resultsDirectory, binDirectory, new ArrayList<>(requested));
                return () -> { loaded = more; openEvidenceFrame(); };
            });
        } else openEvidenceFrame();
    }
    private void openEvidenceFrame() {
        if (evidenceFrame == null || !evidenceFrame.isVisible()) {
            evidenceFrame = new IcyFrame("Spot evidence - curves, kymograph and fraction", true, true, true, true);
            evidenceFrame.setLayout(new BorderLayout());
            JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, evidenceChart, strip); split.setResizeWeight(.8);
            evidenceFrame.add(split); evidenceFrame.setSize(1050, 780); evidenceFrame.addToDesktopPane(); evidenceFrame.center();
        }
        refreshEvidence(); evidenceFrame.setVisible(true); evidenceFrame.requestFocus();
    }
    private void refreshEvidence() {
        Input input = selectedInput(); Fraction f = selectedFraction(); if (input == null || f == null) return;
        Range zoom = evidenceChart.getChart() == null ? null : evidenceChart.getChart().getXYPlot().getDomainAxis().getRange();
        JFreeChart chart = SpotSecondaryCharts.evidence(input, evidenceInputs.getSelectedValuesList(), result.descriptor, f);
        chart.addProgressListener(e -> { if (e.getType() == ChartProgressEvent.DRAWING_FINISHED) strip.repaint(); });
        evidenceChart.setChart(chart); if (zoom != null) chart.getXYPlot().getDomainAxis().setRange(zoom);
        strip.show(loaded.strips.get(f.spot), loaded.stripTimes.get(f.spot));
        moveToSeconds(firstRelevantTime(f));
    }
    private static double firstRelevantTime(Fraction f) {
        for (int i = 0; i < f.times.length; i++) if ((f.flags[i] & (SpotSecondaryMeasurements.UNKNOWN | SpotSecondaryMeasurements.CONFLICT)) != 0) return f.times[i];
        return f.times.length == 0 ? 0 : f.times[0];
    }
    private void showAggregates() {
        if (result == null) return;
        aggregateChart.setChart(SpotSecondaryCharts.aggregates(result.aggregates, "Consumed quantity - complete sum, supported subtotal and bounds"));
        if (aggregateFrame == null || !aggregateFrame.isVisible()) {
            aggregateFrame = new IcyFrame("Secondary aggregate measurements", true, true, true, true);
            aggregateFrame.setLayout(new BorderLayout()); aggregateFrame.add(aggregateChart); aggregateFrame.setSize(1050, 650);
            aggregateFrame.addToDesktopPane(); aggregateFrame.center();
        }
        aggregateFrame.setVisible(true); aggregateFrame.requestFocus();
    }
    private double[] cameraClock() {
        if (loaded != null) for (Input input : loaded.inputs) for (Map.Entry<Source, SpotMethodResult> e : input.primary.entrySet())
            if (e.getKey().method == SpotMeasurementMethod.FILTER) return e.getValue().getTimesSeconds();
        long[] times = experiment == null ? null : experiment.getCamImages_ms();
        if (times == null) return new double[0]; double[] seconds = new double[times.length];
        for (int i = 0; i < times.length; i++) seconds[i] = times[i] / 1000.0; return seconds;
    }
    private double cameraTime(int image) {
        double[] clock = cameraClock(); if (image < 0 || image >= clock.length) throw new IllegalArgumentException("Choose a frame on the recorded camera clock");
        return clock[image];
    }
    private void goToFrame() { try { moveToSeconds(cameraTime(((Number) frame.getValue()).intValue())); } catch (Exception e) { error(e); } }
    private void moveToSeconds(double seconds) {
        if (experiment == null || selectedName() == null) return;
        double[] clock = cameraClock(); if (clock.length == 0) return;
        int best = 0; for (int i = 1; i < clock.length; i++) if (Math.abs(clock[i] - seconds) < Math.abs(clock[best] - seconds)) best = i;
        frame.setValue(best); Spot actual = experiment.getSpots().findSpotByName(selectedName());
        if (actual != null) {
            actual.setSpotCamDataT(best); SpotChartRoiFocus.moveViewerToSpotTAndSelectRoi(experiment.getSeqCamData(), actual);
            if (parent != null && parent.dlgSpots != null) parent.dlgSpots.onMeasureChartSpotClicked(actual);
        }
    }
    private interface Work { Runnable run() throws Exception; }
    private void task(String message, Work work) {
        busy = true; summary.setText(message); refreshActions();
        new SwingWorker<Runnable, Void>() {
            @Override protected Runnable doInBackground() throws Exception { return work.run(); }
            @Override protected void done() {
                busy = false;
                try { get().run(); } catch (Exception e) { error(e.getCause() == null ? e : e.getCause()); }
                refreshActions();
            }
        }.execute();
    }
    private void refreshActions() {
        calculate.setEnabled(!busy); save.setEnabled(!busy && result != null && dirty && recipeCurrent());
        boolean selected = !busy && selectedFraction() != null;
        inspect.setEnabled(selected); evidence.setEnabled(selected); apply.setEnabled(selected && recipeCurrent()); clearDecision.setEnabled(selected && recipeCurrent());
        aggregates.setEnabled(!busy && result != null); calculationInputs.setEnabled(!busy); evidenceInputs.setEnabled(!busy);
    }
    private boolean recipeCurrent() {
        return result == null || usedSources.equals(calculationInputs.getSelectedValuesList())
                && usedSettings.intactRatio == ((Number) intactPercent.getValue()).doubleValue() / 100
                && usedSettings.emptyRatio == ((Number) emptyPercent.getValue()).doubleValue() / 100
                && usedSettings.confirmations == ((Number) confirmations.getValue()).intValue();
    }
    private String saveStatus() {
        return reviewDirty ? "Unsaved review decisions" : dirty ? "Calculated (not saved)" : "Saved";
    }
    private void recipeChanged() {
        if (result != null && !busy) summary.setText(recipeCurrent() ? "Calculated recipe restored. " + saveStatus() + "."
                : "Calculation inputs or rules changed. Calculate again before saving or applying decisions.");
        refreshActions();
    }
    private void error(Throwable e) { summary.setText(e.getMessage() == null ? e.toString() : e.getMessage()); }
    static String reviewReason(DecisionKind kind, int frameIndex, String enteredReason) {
        if (enteredReason != null && !enteredReason.trim().isEmpty()) return enteredReason.trim();
        String text = decisionLabel(kind);
        if (kind == DecisionKind.CONSUMED_FROM)
            text += " (first consumed camera frame: " + frameIndex + "; T starts at 0)";
        return text;
    }
    static String decisionLabel(DecisionKind kind) {
        switch (kind) {
        case ACCEPT: return "Accept supported proposal";
        case INTACT: return "No consumption throughout";
        case CONSUMED_FROM: return "Zero before this frame, then fully consumed";
        case EXCLUDE: return "Exclude failed deposit";
        default: return "Keep unresolved values unknown";
        }
    }
    static Source[] catalog() {
        return new Source[] {SpotSecondaryInputLoader.FILTER, SpotSecondaryInputLoader.KYMO,
                new Source(SpotMeasurementMethod.FILTER, "fly_pixel_excluded_signal"), new Source(SpotMeasurementMethod.COLOR, "grey_signal"),
                new Source(SpotMeasurementMethod.COLOR, "selected_area"), new Source(SpotMeasurementMethod.VERTICAL_LINE, "color_integral"),
                new Source(SpotMeasurementMethod.VERTICAL_LINE, "green_height"), new Source(SpotMeasurementMethod.X_LINES, "signal_fraction"),
                new Source(SpotMeasurementMethod.RIM_LINES, "signal_fraction")};
    }
    private static JPanel row(Component... components) { JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3)); for (Component c : components) p.add(c); return p; }
    private static JPanel titled(String title, Component child) { JPanel p = new JPanel(new BorderLayout()); p.setBorder(BorderFactory.createTitledBorder(title)); p.add(child); return p; }

    /** Timestamp-mapped strip sharing the evidence chart's plot bounds and time range. */
    static final class StripView extends JComponent {
        private static final long serialVersionUID = 1L;
        private final ChartPanel chart;
        BufferedImage image; double[] times; java.util.function.DoubleConsumer timePicked;
        private int pressX;
        private Range pressedRange;
        private boolean dragged;
        StripView(ChartPanel chart) {
            this.chart = chart;
            setOpaque(true); setBackground(Color.WHITE);
            addMouseWheelListener(e -> {
                Rectangle2D area = plotArea();
                if (!insidePlot(e.getX(), area)) return;
                XYPlot plot = chart.getChart().getXYPlot();
                double anchor = plot.getDomainAxis().java2DToValue(e.getX(), area, plot.getDomainAxisEdge());
                double factor = Math.pow(1.25, e.getWheelRotation());
                Range range = plot.getDomainAxis().getRange();
                plot.getDomainAxis().setRange(anchor + (range.getLowerBound() - anchor) * factor,
                        anchor + (range.getUpperBound() - anchor) * factor);
                repaint();
            });
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    pressedRange = null; dragged = false;
                    if (SwingUtilities.isLeftMouseButton(e) && insidePlot(e.getX(), plotArea())) {
                        pressX = e.getX(); pressedRange = chart.getChart().getXYPlot().getDomainAxis().getRange();
                    }
                }
                @Override public void mouseDragged(MouseEvent e) {
                    Rectangle2D area = plotArea();
                    if (pressedRange == null || area.getWidth() <= 0) return;
                    if (Math.abs(e.getX() - pressX) > 3) dragged = true;
                    if (!dragged) return;
                    double offset = (pressX - e.getX()) * pressedRange.getLength() / area.getWidth();
                    if (chart.getChart().getXYPlot().getDomainAxis().isInverted()) offset = -offset;
                    chart.getChart().getXYPlot().getDomainAxis().setRange(
                            pressedRange.getLowerBound() + offset, pressedRange.getUpperBound() + offset);
                    repaint();
                }
                @Override public void mouseReleased(MouseEvent e) { pressedRange = null; }
                @Override public void mouseClicked(MouseEvent e) {
                    int column = columnAt(e.getX());
                    if (!dragged && SwingUtilities.isLeftMouseButton(e) && column >= 0 && timePicked != null)
                        timePicked.accept(times[column]);
                }
            };
            addMouseListener(mouse); addMouseMotionListener(mouse);
            setToolTipText("Shared elapsed-time axis. Mouse wheel: zoom; drag: pan; click: synchronize camera to this column");
        }
        void show(BufferedImage image, double[] times) { this.image = image; this.times = times; repaint(); }
        @Override public Dimension getPreferredSize() { return new Dimension(400, 140); }
        Rectangle2D plotArea() {
            if (chart.getChart() == null) return new Rectangle2D.Double();
            PlotRenderingInfo info = chart.getChartRenderingInfo().getPlotInfo();
            // Use the last curve's actual data area, excluding both left and right value axes.
            if (info.getSubplotCount() > 0) info = info.getSubplotInfo(info.getSubplotCount() - 1);
            Rectangle2D data = info.getDataArea();
            if (data == null) return new Rectangle2D.Double();
            Point origin = SwingUtilities.convertPoint(chart, 0, 0, this);
            return new Rectangle2D.Double(origin.x + chart.getInsets().left + data.getX() * chart.getScaleX(),
                    0, data.getWidth() * chart.getScaleX(), getHeight());
        }
        private boolean insidePlot(double x, Rectangle2D area) {
            return area.getWidth() > 0 && x >= area.getMinX() && x <= area.getMaxX();
        }
        private int columnCount() { return image == null || times == null ? 0 : Math.min(image.getWidth(), times.length); }
        private double boundarySeconds(int edge) {
            int count = columnCount();
            if (count == 1) return times[0] + (edge == 0 ? -.5 : .5);
            if (edge == 0) return times[0] - (times[1] - times[0]) / 2;
            if (edge == count) return times[count - 1] + (times[count - 1] - times[count - 2]) / 2;
            return times[edge - 1] + (times[edge] - times[edge - 1]) / 2;
        }
        int columnAt(double x) {
            Rectangle2D area = plotArea();
            int count = columnCount();
            if (count == 0 || !insidePlot(x, area)) return -1;
            XYPlot plot = chart.getChart().getXYPlot();
            double seconds = 60 * plot.getDomainAxis().java2DToValue(x, area, plot.getDomainAxisEdge());
            if (seconds < boundarySeconds(0) || seconds > boundarySeconds(count)) return -1;
            int found = Arrays.binarySearch(times, 0, count, seconds);
            if (found >= 0) return found;
            int right = -found - 1;
            if (right == 0) return 0;
            if (right == count) return count - 1;
            return seconds < boundarySeconds(right) ? right - 1 : right;
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            g.setColor(getBackground()); g.fillRect(0, 0, getWidth(), getHeight());
            if (columnCount() == 0) { g.setColor(Color.DARK_GRAY); g.drawString("No spatial kymograph evidence loaded for this spot.", 10, 25); return; }
            Rectangle2D area = plotArea();
            if (area.getWidth() <= 0 || area.getHeight() <= 0) return;
            XYPlot plot = chart.getChart().getXYPlot();
            Graphics2D aligned = (Graphics2D) g.create();
            try {
                aligned.clip(area);
                for (int column = 0; column < columnCount(); column++) {
                    int left = (int) Math.round(plot.getDomainAxis().valueToJava2D(boundarySeconds(column) / 60, area, plot.getDomainAxisEdge()));
                    int right = (int) Math.round(plot.getDomainAxis().valueToJava2D(boundarySeconds(column + 1) / 60, area, plot.getDomainAxisEdge()));
                    if (Math.max(left, right) < area.getMinX() || Math.min(left, right) > area.getMaxX()) continue;
                    aligned.drawImage(image, left, 0, right, getHeight(), column, 0, column + 1, image.getHeight(), null);
                }
            } finally { aligned.dispose(); }
        }
    }
}
