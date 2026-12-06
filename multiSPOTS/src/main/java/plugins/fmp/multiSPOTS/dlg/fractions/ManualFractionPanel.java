package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleToIntFunction;
import java.util.function.DoubleConsumer;
import java.util.function.Consumer;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.XYPlot;

import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Decision;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Calibration;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.DecisionKind;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.ManualInterval;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Source;

final class ManualFractionPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final DefaultTableModel rows = new DefaultTableModel(
			new String[] { "First camera frame", "Last camera frame (inclusive)", "Fraction consumed" }, 0);
	private final JTable table = new JTable(rows);
	private final FrameCursorChartPanel previewChart = new FrameCursorChartPanel();
	private final JComboBox<Source> measurement = new JComboBox<>();
	final JComboBox<String> spotSelector = new JComboBox<>();
	private Consumer<String> spotSelected = name -> { };
	private boolean changingSpots;
	private final PlateauEvidenceChartPanel measurementChart = new PlateauEvidenceChartPanel(this::setIntervalLevel, true);
	private final JTextField comment = new JTextField(22);
	private final JLabel status = new JLabel();
	private final JButton preview = new JButton("Preview intervals");
	private final JButton apply = new JButton("Apply intervals");
	private String spot;
	private Input measurementInput;
	private Decision shownDecision;
	private int revision;
	private boolean showingSpot;
	private boolean changingMeasurements;
	private boolean editable;

	ManualFractionPanel(Runnable previewAction, Runnable applyAction) {
		super(new BorderLayout());
		table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
		JButton add = new JButton("Add interval");
		add.addActionListener(e -> {
			rows.addRow(new Object[] { "", "", "" });
			int row = rows.getRowCount() - 1;
			table.setRowSelectionInterval(row, row);
		});
		JButton remove = new JButton("Remove selected interval");
		remove.addActionListener(e -> {
			int[] selected = table.getSelectedRows();
			for (int index = selected.length - 1; index >= 0; index--) {
				rows.removeRow(selected[index]);
			}
		});
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(add);
		buttons.add(remove);
		buttons.add(new JLabel("Comment"));
		buttons.add(comment);
		buttons.add(preview);
		buttons.add(apply);
		JPanel navigation = new JPanel(new FlowLayout(FlowLayout.LEFT));
		navigation.add(new JLabel("Spot"));
		navigation.add(spotSelector);
		spotSelector.setPrototypeDisplayValue("spot_000_000_000");
		spotSelector.setEnabled(false);
		spotSelector.addActionListener(e -> {
			if (!changingSpots && spotSelector.getSelectedItem() != null)
				spotSelected.accept((String) spotSelector.getSelectedItem());
		});
		JPanel top = new JPanel(new BorderLayout());
		top.add(buttons, BorderLayout.NORTH);
		top.add(navigation, BorderLayout.SOUTH);
		preview.addActionListener(e -> previewAction.run());
		apply.addActionListener(e -> applyAction.run());
		rows.addTableModelListener(e -> {
			revision++;
			if (!showingSpot) status.setText("Interval edits pending. Click Apply intervals, then 3. Save in the calculation window.");
			updateMeasurementGuides();
		});
		table.getSelectionModel().addListSelectionListener(e -> updateMeasurementGuides());
		measurement.addActionListener(e -> {
			if (!changingMeasurements) showMeasurement();
		});
		JPanel measurementControls = measurementChart.referenceControls();
		measurementControls.add(new JLabel("Measurement"), 0);
		measurementControls.add(measurement, 1);
		measurementControls.add(new JLabel("Select an interval row to set its level"));
		JPanel measurementPanel = new JPanel(new BorderLayout());
		measurementPanel.add(measurementControls, BorderLayout.NORTH);
		measurementPanel.add(measurementChart, BorderLayout.CENTER);
		JSplitPane charts = new JSplitPane(JSplitPane.VERTICAL_SPLIT, measurementPanel, previewChart);
		charts.setResizeWeight(.56);
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, charts, new JScrollPane(table));
		split.setResizeWeight(.78);
		add(top, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
		add(status, BorderLayout.SOUTH);
	}

	void showSpot(Input input, Fraction fraction, Decision decision, DoubleToIntFunction frameAt) {
		changingSpots = true;
		spotSelector.setSelectedItem(fraction.spot);
		changingSpots = false;
		if (!Objects.equals(spot, fraction.spot) || shownDecision != decision) {
			spot = fraction.spot;
			shownDecision = decision;
			showingSpot = true;
			rows.setRowCount(0);
			comment.setText("");
			if (decision != null && decision.kind == DecisionKind.MANUAL_INTERVALS) {
				for (ManualInterval interval : decision.intervals)
					rows.addRow(new Object[] { frameAt.applyAsInt(interval.start), frameAt.applyAsInt(interval.end), interval.consumed });
				comment.setText(decision.reason);
			} else if (decision != null && decision.kind == DecisionKind.MANUAL_PLATEAU) {
				rows.addRow(new Object[] { frameAt.applyAsInt(decision.timeSeconds), frameAt.applyAsInt(decision.endTimeSeconds),
						1 - decision.remainingFraction });
			}
			showingSpot = false;
			if (rows.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
		}
		if (measurementInput != input) setMeasurementInput(input);
		showChart(fraction, "Current result. Frames start at 0. Unedited samples use the automatic result when you apply intervals.");
	}

	void bindCalibrations(Map<String, Map<Source, Calibration>> calibrations, Runnable changed) {
		measurementChart.bindCalibrations(calibrations, changed);
	}

	void bindFrameNavigation(DoubleConsumer picked) {
		measurementChart.bindFrameNavigation(picked);
		previewChart.bindFrameNavigation(picked);
	}

	void showFrameMinutes(double minutes) {
		measurementChart.showFrameMinutes(minutes);
		previewChart.showFrameMinutes(minutes);
	}

	void revealFrame() {
		measurementChart.revealFrame();
		previewChart.revealFrame();
	}

	void bindSpotSelection(Consumer<String> selected) {
		spotSelected = selected;
	}

	void setSpots(List<String> names) {
		changingSpots = true;
		spotSelector.removeAllItems();
		for (String name : names) spotSelector.addItem(name);
		spotSelector.setSelectedItem(spot);
		changingSpots = false;
	}

	void setSpotNavigationEnabled(boolean enabled) {
		spotSelector.setEnabled(enabled && spotSelector.getItemCount() > 0);
	}

	void clear() {
		spot = null;
		setSpots(Collections.emptyList());
		setSpotNavigationEnabled(false);
		shownDecision = null;
		rows.setRowCount(0);
		comment.setText("");
		previewChart.setChart(null);
		setMeasurementInput(null);
		status.setText("");
	}

	int revision() {
		return revision;
	}

	void setActionsEnabled(boolean enabled) {
		editable = enabled;
		preview.setEnabled(enabled);
		apply.setEnabled(enabled);
		updateMeasurementGuides();
	}

	private void setMeasurementInput(Input input) {
		Source preferred = (Source) measurement.getSelectedItem();
		measurementInput = input;
		changingMeasurements = true;
		measurement.removeAllItems();
		if (input != null) {
			input.primary.forEach((source, data) -> {
				if (data.getQuantities().containsKey(source.quantity)) measurement.addItem(source);
			});
			measurement.setSelectedItem(preferred);
			if (measurement.getSelectedIndex() < 0 && measurement.getItemCount() > 0) measurement.setSelectedIndex(0);
		}
		changingMeasurements = false;
		measurement.setEnabled(measurement.getItemCount() > 0);
		showMeasurement();
	}

	private void showMeasurement() {
		Source source = (Source) measurement.getSelectedItem();
		if (source == null || measurementInput == null) {
			measurementChart.setChart(null);
			measurementChart.setReferences(null, Collections.emptyMap());
		} else {
			SpotMethodResult data = measurementInput.primary.get(source);
			XYPlot signal = SpotSecondaryCharts.measurementPlot(source, data, source.toString());
			CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Elapsed time (minutes)"));
			combined.add(signal, 1);
			measurementChart.setChart(new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, combined, false));
			double reference = SpotSecondaryCalculator.initialReference(source, data);
			measurementChart.setReferences(spot, Collections.singletonMap(signal,
					new PlateauEvidenceChartPanel.Reference(source, reference)));
		}
		updateMeasurementGuides();
	}

	private void setIntervalLevel(double remaining) {
		int row = table.getSelectedRow();
		if (row < 0 || !editable || table.isEditing() && !table.getCellEditor().stopCellEditing()) return;
		double consumed = Math.round((1 - remaining) * 10000) / 10000.0;
		rows.setValueAt(consumed, row, 2);
	}

	private void updateMeasurementGuides() {
		int row = table.getSelectedRow();
		double consumed = 0.5;
		if (row >= 0 && row < rows.getRowCount()) {
			Object value = rows.getValueAt(row, 2);
			try {
				double entered = Double.parseDouble(Objects.toString(value, ""));
				if (Double.isFinite(entered)) consumed = entered;
			} catch (NumberFormatException ignored) {
				// A new row starts with the level guide halfway between Hmin and Hmax.
			}
		}
		measurementChart.updateGuides(editable && measurementInput != null, 1 - consumed);
	}

	Decision decision(double[] clock, Fraction fraction, String fingerprint) {
		if (table.isEditing() && !table.getCellEditor().stopCellEditing())
			throw new IllegalArgumentException("Finish editing the selected interval");
		List<ManualInterval> intervals = new ArrayList<>();
		for (int row = 0; row < rows.getRowCount(); row++) {
			try {
				int first = Integer.parseInt(rows.getValueAt(row, 0).toString().trim());
				int last = Integer.parseInt(rows.getValueAt(row, 1).toString().trim());
				double consumed = Double.parseDouble(rows.getValueAt(row, 2).toString().trim());
				if (first < 0 || last < first || last >= clock.length)
					throw new IllegalArgumentException("Choose a valid inclusive camera-frame range");
				int sample = Arrays.binarySearch(fraction.times, clock[first]);
				if (sample < 0) sample = -sample - 1;
				if (sample == fraction.times.length || fraction.times[sample] > clock[last])
					throw new IllegalArgumentException("The interval contains no calculated samples");
				intervals.add(new ManualInterval(clock[first], clock[last], consumed));
			} catch (IllegalArgumentException ex) {
				throw new IllegalArgumentException("Row " + (row + 1) + ". " + ex.getMessage(), ex);
			}
		}
		String reason = comment.getText().trim();
		return new Decision(intervals, reason.isEmpty() ? "Manually edited fraction intervals" : reason, fingerprint);
	}

	void showChart(Fraction fraction, String message) {
		previewChart.setChart(SpotSecondaryCharts.manualFraction(fraction));
		showStatus(message);
	}

	void showStatus(String message) {
		status.setText(message);
	}
}
