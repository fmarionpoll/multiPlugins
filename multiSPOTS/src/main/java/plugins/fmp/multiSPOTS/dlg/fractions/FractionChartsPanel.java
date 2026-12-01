package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.*;
import javax.swing.*;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.XYPlot;
import icy.gui.frame.IcyFrame;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Row;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Group;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multiSPOTS.dlg.measure.MeasureChartsPanel;
import plugins.fmp.multiSPOTS.dlg.measure.MeasureChartsPanel.CageChartGrid;

/** Direct fraction chart entry point. Selectors and charts share the calculation workspace's working state. */
final class FractionChartsPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private final _DlgCalculateFractions_ workspace;
    final JComboBox<String> mode = new JComboBox<>(new String[] { "Individual fractions", "Aggregated fractions" });
    final JComboBox<String> scope = new JComboBox<>(new String[] { "Experiment (all cages)", "Cage", "Selected spot(s)" });
    final JComboBox<Integer> cage = new JComboBox<>();
    final JComboBox<String> spot = new JComboBox<>();
    final JCheckBox flies = new JCheckBox("Show fly presence", false);
    final JSlider chartScale = new JSlider(30, 100, 40);
    final ChartPanel chart = new ChartPanel(null);
    final JPanel plots = new JPanel(new GridLayout(0, 2, 4, 4));
    private boolean syncing;
    private final JLabel status = new JLabel("Display fractions from saved measurements and current calculation decisions.");
    private IcyFrame frame;
    private JPanel dialogControls;

    FractionChartsPanel(_DlgCalculateFractions_ workspace) {
        super(new BorderLayout());
        this.workspace = workspace;
        scope.setSelectedIndex(2);
        mode.setRenderer(new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;
            @Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                java.awt.Component rendered = super.getListCellRendererComponent(list, value, index, selected, focus);
                boolean offered = !("Aggregated fractions".equals(value) && scope.getSelectedIndex() == 2);
                if (!selected) rendered.setForeground(offered ? list.getForeground() : java.awt.Color.GRAY);
                return rendered;
            }
        });
        add(controls(), BorderLayout.NORTH);
        add(status, BorderLayout.SOUTH);
        mode.addActionListener(e -> refreshChart());
        scope.addActionListener(e -> refreshChart());
        flies.addActionListener(e -> refreshChart());
        chartScale.addChangeListener(e -> { if (!chartScale.getValueIsAdjusting()) refreshChart(); });
        cage.addActionListener(e -> {
            if (syncing) return;
            if (scope.getSelectedIndex() == 2) {
                for (Row row : workspace.fractionRows()) if (Objects.equals(cage.getSelectedItem(), row.input.cage)) {
                    workspace.spotPicker.setSelectedItem(row.input.name); break;
                }
            }
            refreshChart();
        });
        spot.addActionListener(e -> { if (!syncing && spot.getSelectedItem() != null) workspace.spotPicker.setSelectedItem(spot.getSelectedItem()); });
        chart.setPreferredSize(new Dimension(900, 560));
        chart.addMouseListener(new java.awt.event.MouseAdapter() { @Override public void mousePressed(java.awt.event.MouseEvent e) { activeChart = chart; } });
    }

    /** A separate selector shares selection and contents, without moving the workspace's Swing components. */
    private static <T> JComboBox<T> mirror(JComboBox<T> source) {
        JComboBox<T> copy = new JComboBox<>(source.getModel());
        copy.setRenderer(source.getRenderer());
        copy.setEnabled(source.isEnabled());
        source.addPropertyChangeListener("model", e -> copy.setModel(source.getModel()));
        source.addPropertyChangeListener("enabled", e -> copy.setEnabled(source.isEnabled()));
        return copy;
    }

    private JPanel controls() {
        JPanel rows = new JPanel(); rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.add(row(new JLabel("Measurements"), mirror(workspace.method), new JLabel("Quantity"), mirror(workspace.quantity)));
        JPanel cageRow = row(new JLabel("Cage"), mirror(cage));
        JPanel spotRow = row(new JLabel("Spot"), mirror(spot));
        JPanel typeRow = row(new JLabel("Traces"), mirror(mode));
        JPanel individual = row(new JLabel("Display"), mirror(workspace.view));
        JPanel aggregate = row(new JLabel("Aggregate"), mirror(workspace.aggregateMeasure));
        Runnable visibility = () -> {
            boolean single = scope.getSelectedIndex() == 2, aggregated = !single && mode.getSelectedIndex() == 1;
            cageRow.setVisible(scope.getSelectedIndex() != 0); spotRow.setVisible(single); typeRow.setVisible(!single);
            individual.setVisible(!aggregated); aggregate.setVisible(aggregated); rows.revalidate();
        };
        mode.addActionListener(e -> visibility.run());
        scope.addActionListener(e -> visibility.run());
        visibility.run();
        rows.add(row(new JLabel("View"), mirror(scope), cageRow, spotRow));
        rows.add(row(typeRow, individual, aggregate));
        JCheckBox flyToggle = new JCheckBox(flies.getText()); flyToggle.setModel(flies.getModel());
        JButton show = new JButton("Display chart"), refresh = new JButton("Refresh"), axis = new JButton("Axis options");
        show.addActionListener(e -> display(false)); refresh.addActionListener(e -> display(true));
        axis.addActionListener(e -> axisOptions());
        JSlider size = new JSlider(chartScale.getModel()); size.setPreferredSize(new Dimension(100, 24));
        JLabel percent = new JLabel(chartScale.getValue() + "%");
        chartScale.addChangeListener(e -> percent.setText(chartScale.getValue() + "%"));
        rows.add(row(flyToggle, show, refresh, axis, new JLabel("Chart size"), size, percent));
        return rows;
    }

    private static JPanel row(JComponent... components) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        for (JComponent component : components) row.add(component);
        return row;
    }

    private void axisOptions() {
        if (activeChart.getChart() == null) { status.setText("Display a chart first."); return; }
        XYPlot plot = activeChart.getChart().getXYPlot();
        java.util.List<ValueAxis> ranges = new java.util.ArrayList<>();
        if (plot instanceof CombinedDomainXYPlot) {
            for (Object child : ((CombinedDomainXYPlot) plot).getSubplots()) addRangeAxes(ranges, (XYPlot) child);
        } else addRangeAxes(ranges, plot);
        JComboBox<String> axis = new JComboBox<>();
        for (ValueAxis range : ranges) axis.addItem(range.getLabel());
        JSpinner xMin = bound(plot.getDomainAxis().getLowerBound()), xMax = bound(plot.getDomainAxis().getUpperBound());
        JSpinner yMin = bound(ranges.get(0).getLowerBound()), yMax = bound(ranges.get(0).getUpperBound());
        axis.addActionListener(e -> { ValueAxis selected = ranges.get(axis.getSelectedIndex()); yMin.setValue(selected.getLowerBound()); yMax.setValue(selected.getUpperBound()); });
        JPanel fields = new JPanel(); fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.add(row(new JLabel("X (minutes): from"), xMin, new JLabel("to"), xMax));
        fields.add(row(axis, new JLabel("from"), yMin, new JLabel("to"), yMax));
        if (JOptionPane.showConfirmDialog(this, fields, "Fraction chart axis options", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        double lowX = ((Number) xMin.getValue()).doubleValue(), highX = ((Number) xMax.getValue()).doubleValue();
        double lowY = ((Number) yMin.getValue()).doubleValue(), highY = ((Number) yMax.getValue()).doubleValue();
        if (lowX >= highX || lowY >= highY) { status.setText("Each axis minimum must be smaller than its maximum."); return; }
        int axisIndex = axis.getSelectedIndex();
        for (ChartPanel panel : scope.getSelectedIndex() == 0 ? chartPanels(plots) : java.util.Collections.singletonList(activeChart)) {
            if (panel == null || panel.getChart() == null) continue;
            XYPlot target = panel.getChart().getXYPlot();
            java.util.List<ValueAxis> targetRanges = new java.util.ArrayList<>();
            if (target instanceof CombinedDomainXYPlot) {
                for (Object child : ((CombinedDomainXYPlot) target).getSubplots()) addRangeAxes(targetRanges, (XYPlot) child);
            } else addRangeAxes(targetRanges, target);
            target.getDomainAxis().setRange(lowX, highX);
            if (axisIndex < targetRanges.size()) targetRanges.get(axisIndex).setRange(lowY, highY);
        }
    }

    private static JSpinner bound(double value) { return new JSpinner(new SpinnerNumberModel(value, -1e15, 1e15, .1)); }

    private static void addRangeAxes(java.util.List<ValueAxis> axes, XYPlot plot) {
        for (int i = 0; i < plot.getRangeAxisCount(); i++) if (plot.getRangeAxis(i) != null) axes.add(plot.getRangeAxis(i));
    }

    void display(boolean refresh) {
        workspace.prepareFractionCharts(refresh, () -> {
            refreshChart();
            if (chart.getChart() == null || workspace.synchronousForTest) return;
            if (frame == null || !frame.isVisible()) {
                frame = new IcyFrame("Spot fractions and aggregates", true, true, true, true);
                frame.setLayout(new BorderLayout());
                if (dialogControls == null) dialogControls = controls();
                frame.add(dialogControls, BorderLayout.NORTH);
                frame.add(new JScrollPane(plots), BorderLayout.CENTER);
                frame.setSize(1100, 750); frame.addToDesktopPane(); frame.center();
            }
            frame.setVisible(true); frame.requestFocus();
        });
    }

    void refreshChart() {
        if (syncing) return;
        syncChoices();
        boolean single = scope.getSelectedIndex() == 2, aggregated = !single && mode.getSelectedIndex() == 1;
        java.util.List<org.jfree.chart.JFreeChart> charts = new ArrayList<>();
        java.util.List<Integer> cageIds = new ArrayList<>();
        if (single) {
            org.jfree.chart.JFreeChart selected = workspace.fractionChart(false, flies.isSelected());
            if (selected != null) { charts.add(selected); cageIds.add((Integer) cage.getSelectedItem()); }
        } else if (aggregated) {
            Map<Integer, java.util.List<Group>> groupsByCage = new TreeMap<>();
            for (Group group : workspace.fractionGroups()) if (scope.getSelectedIndex() == 0 || Objects.equals(cage.getSelectedItem(), group.cage))
                groupsByCage.computeIfAbsent(group.cage, key -> new ArrayList<>()).add(group);
            plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Measure aggregate =
                    (plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Measure) workspace.aggregateMeasure.getSelectedItem();
            for (java.util.List<Group> groups : groupsByCage.values()) {
                org.jfree.chart.JFreeChart cageChart = SpotFractionAggregateChart.createCage(groups, aggregate, workspace.fractionRows(), flies.isSelected());
                if (cageChart == null) continue;
                charts.add(cageChart);
                cageIds.add(groups.get(0).cage);
            }
        } else {
            Map<Integer, java.util.List<Row>> byCage = new TreeMap<>();
            for (Row row : workspace.fractionRows()) if (scope.getSelectedIndex() == 0 || Objects.equals(cage.getSelectedItem(), row.input.cage))
                byCage.computeIfAbsent(row.input.cage, key -> new ArrayList<>()).add(row);
            for (java.util.List<Row> rows : byCage.values()) {
                charts.add(SpotFractionChart.createCage(rows,
                    (SpotFractionChart.View) workspace.view.getSelectedItem(), workspace.connectSimilar.isSelected(), flies.isSelected()));
                cageIds.add(rows.get(0).input.cage);
            }
        }
        boolean experiment = scope.getSelectedIndex() == 0;
        Dimension screen = java.awt.GraphicsEnvironment.isHeadless() ? new Dimension(1920, 1080) : java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        Dimension chartSize = experiment ? MeasureChartsPanel.experimentChartSize(chartScale.getValue(), screen) : MeasureChartsPanel.chartSize(chartScale.getValue());
        Map<Integer, java.util.List<ChartPanel>> byCage = new TreeMap<>();
        chart.setChart(charts.isEmpty() ? null : charts.get(0));
        for (int i = 0; i < charts.size(); i++) {
            ChartPanel panel = i == 0 ? chart : new ChartPanel(charts.get(i));
            panel.setPreferredSize(chartSize);
            panel.setMinimumDrawWidth(chartSize.width); panel.setMinimumDrawHeight(chartSize.height);
            if (experiment) MeasureChartsPanel.fitChartText(panel.getChart(), Math.max(8f, 16f * chartSize.width / 500f));
            if (i > 0) panel.addMouseListener(new java.awt.event.MouseAdapter() { @Override public void mousePressed(java.awt.event.MouseEvent e) { activeChart = panel; } });
            byCage.computeIfAbsent(cageIds.get(i), key -> new ArrayList<>()).add(panel);
        }
        placeCharts(plots, experiment ? workspace.fractionExperiment() : null, byCage, chartSize, experiment);
        if (experiment) MeasureChartsPanel.lockSharedScales(chartPanels(plots));
        activeChart = chart;
        plots.revalidate(); plots.repaint();
        status.setText(chart.getChart() == null ? "No fraction chart available. Display chart calculates the selected method; review unresolved references in the workspace."
                : aggregated ? "One aggregate per cage. Stimulus groups are series of the selected sum or mean."
                : single ? "Individual spot fractions. User declarations and estimates are labelled on the chart."
                : "Individual fractions for all spots in each cage. Dashed traces are user declarations or estimates.");
    }

    private ChartPanel activeChart = chart;

    private static java.util.List<ChartPanel> chartPanels(java.awt.Container root) {
        java.util.List<ChartPanel> panels = new ArrayList<>();
        if (root == null) return panels;
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof ChartPanel) panels.add((ChartPanel) child);
            else if (child instanceof java.awt.Container) panels.addAll(chartPanels((java.awt.Container) child));
        }
        return panels;
    }

    /** Use the measurement chart's physical cage map; multiple aggregate groups stay inside their cage cell. */
    static void placeCharts(JPanel target, Experiment experiment, Map<Integer, java.util.List<ChartPanel>> charts,
            Dimension size, boolean physical) {
        target.removeAll();
        CageChartGrid grid = physical ? MeasureChartsPanel.experimentGrid(experiment, charts.keySet()) : null;
        if (grid != null && grid.rows > 0 && grid.columns > 0) {
            target.setLayout(new GridLayout(grid.rows, grid.columns, 4, 4));
            for (int r = 0; r < grid.rows; r++) for (int c = 0; c < grid.columns; c++)
                target.add(cageCell(charts.get(grid.ids[r][c]), size));
        } else {
            target.setLayout(new GridLayout(0, 1, 4, 4));
            for (java.util.List<ChartPanel> panels : charts.values()) for (ChartPanel panel : panels) target.add(panel);
        }
    }

    private static JComponent cageCell(java.util.List<ChartPanel> panels, Dimension size) {
        if (panels != null && panels.size() == 1) return panels.get(0);
        JPanel cell = new JPanel(new GridLayout(0, 1, 4, 4)); cell.setOpaque(false); cell.setPreferredSize(size);
        if (panels != null) {
            for (ChartPanel panel : panels) cell.add(panel);
            cell.setPreferredSize(new Dimension(size.width, size.height * panels.size() + 4 * (panels.size() - 1)));
        }
        return cell;
    }

    private void syncChoices() {
        syncing = true;
        try {
            Integer selectedCage = (Integer) cage.getSelectedItem();
            String selectedSpot = (String) workspace.spotPicker.getSelectedItem();
            SortedSet<Integer> cages = new TreeSet<>();
            for (Row row : workspace.fractionRows()) {
                cages.add(row.input.cage);
                if (scope.getSelectedIndex() == 2 && row.input.name.equals(selectedSpot)) selectedCage = row.input.cage;
            }
            for (Group group : workspace.fractionGroups()) cages.add(group.cage);
            cage.removeAllItems(); for (Integer id : cages) cage.addItem(id);
            if (selectedCage != null && cages.contains(selectedCage)) cage.setSelectedItem(selectedCage);
            spot.removeAllItems();
            for (Row row : workspace.fractionRows()) if (Objects.equals(cage.getSelectedItem(), row.input.cage)) spot.addItem(row.input.name);
            spot.setSelectedItem(selectedSpot);
        } finally { syncing = false; }
    }

    void reportError(String message) { status.setText(message); }
}
