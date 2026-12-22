package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.DoubleConsumer;
import java.util.function.Consumer;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.table.DefaultTableModel;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.AxisLocation;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.NumberTick;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.event.ChartProgressEvent;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.DatasetRenderingOrder;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.chart.ui.TextAnchor;
import org.jfree.data.Range;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

import plugins.fmp.multitools.experiment.spot.measurement.FilteredSignalValidity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Decision;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Calibration;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.DecisionKind;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.ManualInterval;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Source;

final class ManualFractionPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final int INTERVAL_LEVELS_DATASET = 2;
	private static final int CONTROL_DATASET = 3;
	private static final Color CONTROL_COLOR = new Color(75, 135, 125);
	private NoFlyControls controls = NoFlyControls.NONE;
	private final JCheckBox showControls = new JCheckBox("No-fly median", true);
	private static final int FRACTION_AXIS = 2;
	private final DefaultTableModel rows = new DefaultTableModel(
			new String[] { "First camera frame", "Last camera frame (inclusive)", "Fraction consumed" }, 0);
	private final JTable table = new JTable(rows);
	private final FrameCursorChartPanel previewChart = new FrameCursorChartPanel();
	private final JComboBox<Source> measurement = new JComboBox<>();
	final JComboBox<String> spotSelector = new JComboBox<>();
	private final JButton previousSpot = new JButton("<");
	private final JButton nextSpot = new JButton(">");
	private boolean spotNavigationEnabled;
	private final JCheckBox showFlyPresence = new JCheckBox("Fly presence", true);
	private final JCheckBox showLevels = new JCheckBox("Levels");
	private final JCheckBox autoSeekCamera = new JCheckBox("Auto-seek camera", true);
	private Consumer<String> spotSelected = name -> { };
	private boolean changingSpots;
	private final PlateauEvidenceChartPanel measurementChart = new PlateauEvidenceChartPanel(this::setIntervalLevel, true);
	private final CalculateSpotConsumptionPanel.StripView kymograph = new CalculateSpotConsumptionPanel.StripView(measurementChart);
	private final CardLayout lowerLayout = new CardLayout();
	private final JPanel lowerView = new JPanel(lowerLayout);
	private final JTextField comment = new JTextField(22);
	private final JLabel status = new JLabel();
	private final JButton add = new JButton("Add interval");
	private final JToggleButton placeBoundary = new JToggleButton("Add boundaries");
	private final JButton remove = new JButton("Remove selected interval");
	private final JButton useCalculated = new JButton("Use calculated intervals");
	private final JButton merge = new JButton("Merge selected intervals");
	private final JButton preview = new JButton("Preview intervals");
	private final JButton apply = new JButton("Apply intervals");
	private String spot;
	private Input measurementInput;
	private Fraction currentFraction;
	private XYPlot signalPlot;
	private double[] clock = new double[0];
	private double[] sampleTimes = new double[0];
	private Decision shownDecision;
	private PartialConsumptionProposal shownProposal;
	private int proposalRevision;
	private int revision;
	private int loadedRevision;
	private Runnable intervalEditsChanged = () -> { };
	private boolean showingSpot;
	private boolean updatingBoundaries;
	private boolean changingMeasurements;
	private boolean editable;
	private boolean showingPreview;

	ManualFractionPanel(Runnable previewAction, Runnable applyAction) {
		super(new BorderLayout());
		table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
		add.addActionListener(e -> addInterval());
		placeBoundary.setToolTipText("Click the signal or kymograph to split an interval. Ctrl+click also works directly.");
		placeBoundary.addActionListener(e -> {
			if (placeBoundary.isSelected()) status.setText("Click a transition, then check the new interval's level.");
		});
		measurementChart.bindBoundaryPlacement(placeBoundary::isSelected, this::splitAt);
		previewChart.bindBoundaryPlacement(placeBoundary::isSelected, this::splitAt);
		kymograph.bindBoundaryPlacement(() -> editable, placeBoundary::isSelected, this::splitAt);
		remove.addActionListener(e -> removeIntervals());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(add);
		buttons.add(placeBoundary);
		buttons.add(remove);
		buttons.add(new JLabel("Comment"));
		buttons.add(comment);
		buttons.add(preview);
		buttons.add(apply);
		JPanel navigation = new JPanel(new FlowLayout(FlowLayout.LEFT));
		navigation.add(new JLabel("Spot"));
		Dimension spotStepSize = new Dimension(30, 20);
		previousSpot.setPreferredSize(spotStepSize);
		nextSpot.setPreferredSize(spotStepSize);
		previousSpot.setToolTipText("Previous spot in the review table");
		nextSpot.setToolTipText("Next spot in the review table");
		previousSpot.addActionListener(e -> stepSpot(-1));
		nextSpot.addActionListener(e -> stepSpot(1));
		navigation.add(previousSpot);
		navigation.add(spotSelector);
		navigation.add(nextSpot);
		navigation.add(showFlyPresence);
		navigation.add(showLevels);
		navigation.add(useCalculated);
		navigation.add(merge);
		autoSeekCamera.setToolTipText("Jump to the relevant camera frame when reviewing a spot. Turn off to review from the chart and kymograph.");
		navigation.add(autoSeekCamera);
		useCalculated.addActionListener(e -> useCalculatedIntervals());
		merge.addActionListener(e -> mergeSelectedIntervals());
		merge.setToolTipText("Merge adjoining rows using the first interval's fraction consumed.");
		showFlyPresence.setEnabled(false);
		showFlyPresence.addItemListener(e -> updateFlyPresence());
		showLevels.setEnabled(false);
		showLevels.setToolTipText("Show interval levels, or the current fraction when the interval table is empty.");
		showLevels.addItemListener(e -> updateIntervalLevels());
		measurementChart.bindGuideUpdates(this::updateIntervalLevels);
		spotSelector.setPrototypeDisplayValue("spot_000_000_000");
		spotSelector.setEnabled(false);
		spotSelector.addActionListener(e -> {
			updateSpotButtons();
			if (!changingSpots && spotSelector.getSelectedItem() != null)
				spotSelected.accept((String) spotSelector.getSelectedItem());
		});
		updateSpotButtons();
		JPanel top = new JPanel(new BorderLayout());
		top.add(buttons, BorderLayout.NORTH);
		top.add(navigation, BorderLayout.SOUTH);
		preview.setToolTipText("Show the current result or preview edited intervals in place of the kymograph.");
		preview.addActionListener(e -> {
			if (showingPreview) showKymograph();
			else if (currentFraction != null && rows.getRowCount() == 0)
				showChart(currentFraction, "Current fraction. Use calculated intervals or add boundaries to edit it.");
			else previewAction.run();
		});
		apply.addActionListener(e -> applyAction.run());
		rows.addTableModelListener(e -> {
			revision++;
			if (!showingSpot && !updatingBoundaries) intervalsChanged();
		});
		table.getSelectionModel().addListSelectionListener(e -> {
			merge.setEnabled(editable && table.getSelectedRowCount() > 1);
			updateMeasurementGuides();
		});
		measurement.addActionListener(e -> {
			if (!changingMeasurements) showMeasurement();
		});
		JPanel measurementControls = measurementChart.referenceControls();
		measurementControls.add(new JLabel("Measurement"), 0);
		measurementControls.add(measurement, 1);
		showControls.setForeground(CONTROL_COLOR);
		showControls.setEnabled(false);
		showControls.setToolTipText("Dashed line: median of other zero-fly cages at the same row, column, stimulus and concentration. "
				+ "Signals are scaled to the selected spot's initial reference. Display only.");
		showControls.addItemListener(e -> {
			if (signalPlot != null && signalPlot.getRenderer(CONTROL_DATASET) != null)
				signalPlot.getRenderer(CONTROL_DATASET).setDefaultSeriesVisible(showControls.isSelected());
		});
		measurementControls.add(showControls);
		measurementControls.add(new JLabel("Select a row to set its level"));
		JPanel measurementPanel = new JPanel(new BorderLayout());
		measurementPanel.add(measurementControls, BorderLayout.NORTH);
		measurementPanel.add(measurementChart, BorderLayout.CENTER);
		lowerView.add(kymograph, "kymograph");
		lowerView.add(previewChart, "preview");
		lowerView.setPreferredSize(kymograph.getPreferredSize());
		JSplitPane charts = new JSplitPane(JSplitPane.VERTICAL_SPLIT, measurementPanel, lowerView);
		charts.setResizeWeight(.56);
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, charts, new JScrollPane(table));
		split.setResizeWeight(.78);
		add(top, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
		add(status, BorderLayout.SOUTH);
		setActionsEnabled(false);
	}

	void showSpot(Input input, Fraction fraction, Decision decision, double[] clock) {
		this.clock = clock;
		boolean replaceDraft = currentFraction != fraction && shownProposal != null && revision == proposalRevision
				&& comment.getText().equals(shownProposal.description());
		currentFraction = fraction;
		sampleTimes = fraction.times;
		changingSpots = true;
		spotSelector.setSelectedItem(fraction.spot);
		changingSpots = false;
		updateSpotButtons();
		if (!Objects.equals(spot, fraction.spot) || shownDecision != decision || replaceDraft) {
			placeBoundary.setSelected(false);
			spot = fraction.spot;
			shownDecision = decision;
			shownProposal = null;
			showingSpot = true;
			rows.setRowCount(0);
			comment.setText("");
			if (decision != null && decision.kind == DecisionKind.MANUAL_INTERVALS) {
				for (ManualInterval interval : decision.intervals) {
					int last = frameAt(interval.end);
					// An adjacent row can cover calculated samples between camera frames.
					if (last > 0 && interval.end == Math.nextDown(clock[last])) last--;
					rows.addRow(new Object[] { frameAt(interval.start), last, interval.consumed });
				}
				comment.setText(decision.reason);
			} else if (decision != null && decision.kind == DecisionKind.MANUAL_PLATEAU) {
				rows.addRow(new Object[] { frameAt(decision.timeSeconds), frameAt(decision.endTimeSeconds),
						1 - decision.remainingFraction });
			} else if (decision != null && clock.length > 0 && (decision.kind == DecisionKind.INTACT
					|| (decision.kind == DecisionKind.CONSUMED_FROM && decision.timeSeconds <= clock[0]))) {
				double consumed = decision.kind == DecisionKind.INTACT ? 0.0 : 1.0;
				rows.addRow(new Object[] { 0, clock.length - 1, consumed });
				comment.setText(decision.reason);
			}
			showingSpot = false;
			loadedRevision = revision;
			if (rows.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
		}
		if (measurementInput != input) setMeasurementInput(input);
		else updateMeasurementGuides();
		updateIntervalBoundaries();
		showKymograph();
		showStatus(rows.getRowCount() == 0
				? "Current result. Use calculated intervals to edit its plateaus, or add boundaries."
				: "Current result. Frames start at 0. Unedited samples use the automatic result when you apply intervals.");
	}

	boolean showPartialProposal(PartialConsumptionProposal proposal) {
		if (shownProposal == proposal) return revision == proposalRevision;
		if (rows.getRowCount() != 0) return false;
		int frame = proposal.firstConsumedFrame;
		measurement.setSelectedItem(SpotSecondaryInputLoader.FILTER);
		updatingBoundaries = true;
		rows.addRow(new Object[] { 0, frame - 1, 0.0 });
		rows.addRow(new Object[] { frame, clock.length - 1, proposal.consumed });
		table.setRowSelectionInterval(1, 1);
		if (comment.getText().trim().isEmpty()) comment.setText(proposal.description());
		placeBoundary.setSelected(false);
		updatingBoundaries = false;
		shownProposal = proposal;
		proposalRevision = revision;
		loadedRevision = revision;
		intervalsChanged();
		return true;
	}

	void bindCalibrations(Map<String, Map<Source, Calibration>> calibrations, Runnable changed) {
		measurementChart.bindCalibrations(calibrations, changed);
	}

	void bindFrameNavigation(DoubleConsumer picked) {
		measurementChart.bindFrameNavigation(picked);
		previewChart.bindFrameNavigation(picked);
		kymograph.timePicked = seconds -> picked.accept(seconds / 60);
	}

	void showFrameMinutes(double minutes) {
		measurementChart.showFrameMinutes(minutes);
		previewChart.showFrameMinutes(minutes);
		kymograph.showFrameMinutes(minutes);
	}

	void revealFrame() {
		measurementChart.revealFrame();
		previewChart.revealFrame();
	}

	void bindSpotSelection(Consumer<String> selected) {
		spotSelected = selected;
	}

	boolean autoSeekCamera() {
		return autoSeekCamera.isSelected();
	}

	void setSpotNavigationEnabled(boolean enabled) {
		spotNavigationEnabled = enabled;
		spotSelector.setEnabled(enabled && spotSelector.getItemCount() > 0);
		updateSpotButtons();
	}

	void setBrowsableSpots(List<String> names) {
		Object selected = spotSelector.getSelectedItem();
		DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>(names.toArray(new String[0]));
		model.setSelectedItem(selected != null && names.contains(selected) ? selected : null);
		changingSpots = true;
		try {
			spotSelector.setModel(model);
		} finally {
			changingSpots = false;
		}
		setSpotNavigationEnabled(spotNavigationEnabled);
	}

	private void stepSpot(int delta) {
		int index = spotSelector.getSelectedIndex();
		int next = index + delta;
		if (index >= 0 && next >= 0 && next < spotSelector.getItemCount())
			spotSelector.setSelectedIndex(next);
	}

	private void updateSpotButtons() {
		int index = spotSelector.getSelectedIndex();
		boolean enabled = spotSelector.isEnabled();
		previousSpot.setEnabled(enabled && index > 0);
		nextSpot.setEnabled(enabled && index >= 0 && index < spotSelector.getItemCount() - 1);
	}

	void clear() {
		currentFraction = null;
		shownProposal = null;
		spot = null;
		clock = new double[0];
		sampleTimes = new double[0];
		placeBoundary.setSelected(false);
		setBrowsableSpots(Collections.emptyList());
		setSpotNavigationEnabled(false);
		shownDecision = null;
		rows.setRowCount(0);
		comment.setText("");
		showKymograph();
		setKymograph(null, null);
		setMeasurementInput(null);
		measurementChart.getChartRenderingInfo().clear();
		previewChart.getChartRenderingInfo().clear();
		status.setText("");
	}

	int revision() {
		return revision;
	}

	void bindIntervalEditsChanged(Runnable changed) {
		intervalEditsChanged = changed;
	}

	boolean hasPendingIntervals(String selectedSpot) {
		return spot != null && spot.equals(selectedSpot) && revision != loadedRevision && rows.getRowCount() > 0;
	}

	void markIntervalsApplied(String appliedSpot) {
		if (Objects.equals(spot, appliedSpot)) loadedRevision = revision;
	}

	void setActionsEnabled(boolean enabled) {
		editable = enabled;
		remove.setEnabled(enabled);
		table.setEnabled(enabled);
		preview.setEnabled(enabled);
		updateMeasurementGuides();
		updateIntervalBoundaries();
	}

	private void addInterval() {
		if (!finishCellEdit()) return;
		int row = rows.getRowCount();
		int previousEnd = row == 0 ? -1 : frameInCell(row - 1, 1);
		Object first = row == 0 ? 0 : previousEnd >= 0 && previousEnd < clock.length - 1 ? previousEnd + 1 : "";
		rows.addRow(new Object[] { first,
				clock.length - 1, row == 0 ? 0.0 : "" });
		table.setRowSelectionInterval(row, row);
	}

	private void useCalculatedIntervals() {
		if (!finishCellEdit() || currentFraction == null || rows.getRowCount() != 0 || clock.length == 0) return;
		double[] byFrame = new double[clock.length];
		int sample = 0;
		while (sample < sampleTimes.length && sampleTimes[sample] < clock[0]) sample++;
		for (int frame = 0; frame < clock.length; frame++) {
			double value = sample < sampleTimes.length ? currentFraction.consumed[sample] : Double.NaN;
			int firstSample = sample;
			double end = frame + 1 == clock.length ? endOfFrame(clock, frame, sampleTimes)
					: Math.nextDown(clock[frame + 1]);
			// A frame with mixed or unknown fractions stays outside the editable rows.
			while (sample < sampleTimes.length && sampleTimes[sample] <= end) {
				if (currentFraction.consumed[sample] != value) value = Double.NaN;
				sample++;
			}
			byFrame[frame] = sample > firstSample ? value : Double.NaN;
		}

		List<Object[]> calculatedRows = new ArrayList<>();
		int nextStart = clock.length;
		for (int last = byFrame.length - 1; last >= 0;) {
			double value = byFrame[last];
			if (!Double.isFinite(value)) {
				last--;
				continue;
			}
			int first = last;
			while (first > 0 && byFrame[first - 1] == value) first--;
			double end = nextStart == last + 1 && nextStart < clock.length
					? Math.nextDown(clock[nextStart]) : clock[last];
			if (hasSamples(clock[first], end)) {
				calculatedRows.add(new Object[] { first, last, value });
				nextStart = first;
			}
			last = first - 1;
		}
		if (calculatedRows.isEmpty()) {
			status.setText("The current result has no calculated intervals that can be copied to camera frames.");
			return;
		}

		int firstCalculatedFrame = (Integer) calculatedRows.get(calculatedRows.size() - 1)[0];
		int lastCalculatedFrame = (Integer) calculatedRows.get(0)[1];
		int finalFrame = clock.length - 1;
		updatingBoundaries = true;
		if (firstCalculatedFrame > 0 && hasSamples(clock[0], Math.nextDown(clock[firstCalculatedFrame]))) {
			rows.addRow(new Object[] { 0, firstCalculatedFrame - 1, 0.0 });
		}
		for (int i = calculatedRows.size() - 1; i >= 0; i--) rows.addRow(calculatedRows.get(i));
		int selectedRow = 0;
		if (lastCalculatedFrame < finalFrame) {
			int start = lastCalculatedFrame + 1;
			double end = intervalEnd(finalFrame, Collections.emptyMap());
			if (hasSamples(clock[start], end)) {
				double consumed = estimateIntervalConsumption(clock[start], end);
				rows.addRow(new Object[] { start, finalFrame, Double.isFinite(consumed) ? consumed : "" });
				selectedRow = rows.getRowCount() - 1;
			}
		}
		table.setRowSelectionInterval(selectedRow, selectedRow);
		placeBoundary.setSelected(false);
		updatingBoundaries = false;
		intervalsChanged();
	}

	private void mergeSelectedIntervals() {
		if (!finishCellEdit()) return;
		int[] selected = table.getSelectedRows();
		if (selected.length < 2) return;
		int first = frameInCell(selected[0], 0);
		int last = first - 1;
		for (int row : selected) {
			int start = frameInCell(row, 0);
			int end = frameInCell(row, 1);
			if (start < 0 || start != last + 1 || end < start || end >= clock.length) {
				status.setText("Select adjoining intervals with no gap between them.");
				return;
			}
			last = end;
		}
		updatingBoundaries = true;
		rows.setValueAt(last, selected[0], 1);
		for (int i = selected.length - 1; i > 0; i--) rows.removeRow(selected[i]);
		table.setRowSelectionInterval(selected[0], selected[0]);
		updatingBoundaries = false;
		intervalsChanged();
	}

	private void removeIntervals() {
		if (!finishCellEdit()) return;
		int[] selected = table.getSelectedRows();
		if (selected.length == 0) return;
		updatingBoundaries = true;
		for (int index = selected.length - 1; index >= 0; index--) {
			int row = selected[index];
			mergeRemovedInterval(row);
			rows.removeRow(row);
		}
		if (rows.getRowCount() > 0) {
			int neighbor = Math.max(0, selected[0] - 1);
			table.setRowSelectionInterval(neighbor, neighbor);
		}
		updatingBoundaries = false;
		intervalsChanged();
	}

	private void mergeRemovedInterval(int row) {
		int first = frameInCell(row, 0);
		int last = frameInCell(row, 1);
		if (first < 0 || last < first || last >= clock.length) return;
		TreeMap<Integer, IntervalBoundary> boundaries = intervalBoundaries();
		IntervalBoundary start = boundaries.get(first);
		IntervalBoundary end = boundaries.get(last + 1);
		// Shared edges join adjacent intervals. Leave independent ranges and ambiguous overlaps alone.
		if (start.after != row || end.before != row || !Objects.equals(boundaries.higherKey(first), last + 1)) return;
		if (start.before >= 0) {
			int mergedLast = boundaries.higherKey(last + 1) == null ? clock.length - 1 : last;
			rows.setValueAt(mergedLast, start.before, 1);
		} else if (end.after >= 0) {
			rows.setValueAt(first, end.after, 0);
		}
	}

	private void splitAt(double minutes) {
		if (!finishCellEdit()) return;
		int frame = frameAt(minutes * 60);
		int count = rows.getRowCount();
		TreeMap<Integer, IntervalBoundary> boundaries = intervalBoundaries();
		for (int row = 0; row < Math.max(1, count); row++) {
			int first = count == 0 ? 0 : frameInCell(row, 0);
			int last = count == 0 ? clock.length - 1 : frameInCell(row, 1);
			if (first < 0 || last >= clock.length || frame <= first || frame > last) continue;
			double rightEnd = intervalEnd(last, boundaries);
			if (!hasSamples(clock[first], Math.nextDown(clock[frame]))
					|| !hasSamples(clock[frame], rightEnd)) {
				status.setText("Choose a boundary with calculated samples on both sides.");
				return;
			}
			double consumed = estimateIntervalConsumption(clock[frame], rightEnd);
			updatingBoundaries = true;
			if (count == 0) rows.addRow(new Object[] { 0, frame - 1, 0.0 });
			else rows.setValueAt(frame - 1, row, 1);
			rows.insertRow(row + 1, new Object[] { frame, last, Double.isFinite(consumed) ? consumed : "" });
			table.setRowSelectionInterval(row + 1, row + 1);
			table.scrollRectToVisible(table.getCellRect(row + 1, 0, true));
			updatingBoundaries = false;
			placeBoundary.setSelected(false);
			intervalsChanged();
			return;
		}
		status.setText("Click inside an interval to split it.");
	}

	private double estimateIntervalConsumption(double start, double end) {
		Source source = (Source) measurement.getSelectedItem();
		if (source == null || measurementInput == null) return Double.NaN;
		SpotMethodResult data = measurementInput.primary.get(source);
		double[] times = data.getTimesSeconds();
		double[] values = data.getQuantity(source.quantity).getRawValues();
		int[] flags = FilteredSignalValidity.flags(data, source.quantity);
		double level = PartialConsumptionProposal.localPlateau(times, values, flags, start, end);
		double remaining = measurementChart.remainingAtLevel(signalPlot, level);
		if (!Double.isFinite(remaining)) return Double.NaN;
		return Math.round(Math.max(0, Math.min(1, 1 - remaining)) * 10000) / 10000.0;
	}

	private int frameAt(double seconds) {
		return CalculateSpotConsumptionPanel.nearestCameraFrame(clock, seconds);
	}

	private int frameInCell(int row, int column) {
		try {
			return Integer.parseInt(Objects.toString(rows.getValueAt(row, column), "").trim());
		} catch (NumberFormatException ignored) {
			return -1;
		}
	}

	private boolean finishCellEdit() {
		return !table.isEditing() || table.getCellEditor().stopCellEditing();
	}

	private TreeMap<Integer, IntervalBoundary> intervalBoundaries() {
		TreeMap<Integer, IntervalBoundary> boundaries = new TreeMap<>();
		for (int row = 0; row < rows.getRowCount(); row++) {
			int first = frameInCell(row, 0);
			int last = frameInCell(row, 1);
			if (first >= 0 && last >= first && last < clock.length) {
				boundaries.computeIfAbsent(first, frame -> new IntervalBoundary()).after = row;
				boundaries.computeIfAbsent(last + 1, frame -> new IntervalBoundary()).before = row;
			}
		}
		return boundaries;
	}

	private void updateIntervalBoundaries() {
		TreeMap<Integer, IntervalBoundary> boundaries = intervalBoundaries();
		Map<Double, DoubleConsumer> positions = new LinkedHashMap<>();
		boundaries.forEach((frame, boundary) -> {
			if (frame == 0 || frame == clock.length) return;
			Integer previous = boundaries.lowerKey(frame);
			Integer next = boundaries.higherKey(frame);
			int min = previous == null ? 0 : previous + 1;
			int max = next == null ? clock.length - 1 : next - 1;
			positions.put(clock[frame] / 60, minutes -> moveBoundary(boundary, min, max, minutes));
		});
		measurementChart.showBoundaries(positions, editable);
		previewChart.showBoundaries(positions, editable);
		kymograph.showBoundaries(positions.keySet());
		add.setEnabled(editable && clock.length > 0);
		apply.setEnabled(editable && rows.getRowCount() > 0);
		placeBoundary.setEnabled(editable && clock.length > 1);
		useCalculated.setEnabled(editable && currentFraction != null && rows.getRowCount() == 0 && clock.length > 0);
		merge.setEnabled(editable && table.getSelectedRowCount() > 1);
	}

	private void moveBoundary(IntervalBoundary boundary, int min, int max, double minutes) {
		if (!finishCellEdit()) return;
		int frame = Math.max(min, Math.min(max, frameAt(minutes * 60)));
		int before = boundary.before;
		int after = boundary.after;
		if ((before < 0 || frameInCell(before, 1) == frame - 1)
				&& (after < 0 || frameInCell(after, 0) == frame)) return;
		TreeMap<Integer, IntervalBoundary> boundaries = intervalBoundaries();
		if (before >= 0) {
			int first = frameInCell(before, 0);
			if (first < 0 || first >= frame || !hasSamples(clock[first],
					after >= 0 ? Math.nextDown(clock[frame]) : clock[frame - 1])) return;
		}
		if (after >= 0) {
			int last = frameInCell(after, 1);
			if (last < frame || last >= clock.length || !hasSamples(clock[frame], intervalEnd(last, boundaries))) return;
		}
		updatingBoundaries = true;
		if (before >= 0) rows.setValueAt(frame - 1, before, 1);
		if (after >= 0) rows.setValueAt(frame, after, 0);
		updatingBoundaries = false;
		intervalsChanged();
	}

	private void intervalsChanged() {
		status.setText("Interval edits pending. Click Apply intervals, then 3. Save in the calculation window.");
		updateMeasurementGuides();
		updateIntervalBoundaries();
		intervalEditsChanged.run();
	}

	private double intervalEnd(int last, Map<Integer, IntervalBoundary> boundaries) {
		IntervalBoundary next = boundaries.get(last + 1);
		if (next != null && next.after >= 0) return Math.nextDown(clock[last + 1]);
		return endOfFrame(clock, last, sampleTimes);
	}

	static double endOfFrame(double[] clock, int frame, double[] calculatedTimes) {
		if (frame < 0 || frame >= clock.length)
			throw new IllegalArgumentException("Choose a frame on the recorded camera clock");
		// In the interval editor the last camera frame means through the end of the result.
		return frame == clock.length - 1 && calculatedTimes.length > 0
				? Math.max(clock[frame], calculatedTimes[calculatedTimes.length - 1]) : clock[frame];
	}

	private boolean hasSamples(double first, double last) {
		int sample = Arrays.binarySearch(sampleTimes, first);
		if (sample < 0) sample = -sample - 1;
		return sample < sampleTimes.length && sampleTimes[sample] <= last;
	}

	private static final class IntervalBoundary {
		int before = -1;
		int after = -1;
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

	void setControls(NoFlyControls controls) {
		this.controls = controls;
	}

	private void showMeasurement() {
		showControls.setEnabled(false);
		Source source = (Source) measurement.getSelectedItem();
		if (source == null || measurementInput == null) {
			signalPlot = null;
			measurementChart.setChart(null);
			measurementChart.setReferences(null, Collections.emptyMap());
		} else {
			SpotMethodResult data = measurementInput.primary.get(source);
			signalPlot = SpotSecondaryCharts.measurementPlot(source, data, source.toString());
			int flies = controls.flyCount(measurementInput.spot.getProperties().getCageID());
			plugins.fmp.multitools.tools.chart.plot.CageChartPlotFactory.setXYPlotBackGroundAccordingToNFlies(signalPlot, flies);
			double reference = SpotSecondaryCalculator.initialReference(source, data);
			XYSeries comparison = controls.median(measurementInput, source, reference);
			if (comparison != null) {
				XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
				renderer.setSeriesPaint(0, new Color(75, 135, 125, 165));
				renderer.setSeriesStroke(0, new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND,
						10f, new float[] { 6f, 5f }, 0f));
				renderer.setDefaultSeriesVisible(showControls.isSelected());
				signalPlot.setDataset(CONTROL_DATASET, new XYSeriesCollection(comparison));
				signalPlot.setRenderer(CONTROL_DATASET, renderer);
				showControls.setEnabled(true);
			}
			XYLineAndShapeRenderer levels = new XYLineAndShapeRenderer(true, false);
			levels.setSeriesPaint(0, Color.RED);
			levels.setSeriesStroke(0, new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			signalPlot.setRenderer(INTERVAL_LEVELS_DATASET, levels);
			signalPlot.setDatasetRenderingOrder(DatasetRenderingOrder.FORWARD);
			signalPlot.setRangeAxis(FRACTION_AXIS, new CalibratedFractionAxis(signalPlot.getRangeAxis()));
			signalPlot.setRangeAxisLocation(FRACTION_AXIS, AxisLocation.BOTTOM_OR_RIGHT);
			CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Elapsed time (minutes)"));
			combined.add(signalPlot, 1);
			JFreeChart chart = new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, combined, false);
			chart.addProgressListener(event -> {
				if (event.getType() == ChartProgressEvent.DRAWING_FINISHED) kymograph.repaint();
			});
			measurementChart.setChart(chart);
			measurementChart.setReferences(spot, Collections.singletonMap(signalPlot,
					new PlateauEvidenceChartPanel.Reference(source, reference)));
		}
		showFlyPresence.setEnabled(signalPlot != null);
		showLevels.setEnabled(signalPlot != null);
		updateFlyPresence();
		updateMeasurementGuides();
		kymograph.repaint();
	}

	private void updateFlyPresence() {
		if (signalPlot == null) return;
		boolean visible = showFlyPresence.isSelected();
		signalPlot.getRenderer(1).setDefaultSeriesVisible(visible);
		signalPlot.getRangeAxis(1).setVisible(visible);
	}

	private void updateIntervalLevels() {
		if (signalPlot == null) return;
		CalibratedFractionAxis fractionAxis = (CalibratedFractionAxis) signalPlot.getRangeAxis(FRACTION_AXIS);
		double hmin = measurementChart.levelAtRemaining(signalPlot, 0);
		double hmax = measurementChart.levelAtRemaining(signalPlot, 1);
		fractionAxis.setCalibration(hmin, hmax);
		boolean showCurrent = rows.getRowCount() == 0 && currentFraction != null;
		boolean calibrated = fractionAxis.hasCalibration();
		fractionAxis.setVisible(showLevels.isSelected() && (calibrated || showCurrent));
		if (!showLevels.isSelected()) {
			if (signalPlot.getDataset(INTERVAL_LEVELS_DATASET) != null)
				signalPlot.setDataset(INTERVAL_LEVELS_DATASET, null);
			return;
		}
		ValueAxis levelsAxis = showCurrent && !calibrated ? fractionAxis : signalPlot.getRangeAxis();
		if (signalPlot.getRangeAxisForDataset(INTERVAL_LEVELS_DATASET) != levelsAxis)
			signalPlot.mapDatasetToRangeAxis(INTERVAL_LEVELS_DATASET, levelsAxis == fractionAxis ? FRACTION_AXIS : 0);
		if (showCurrent) {
			XYSeries levels = new XYSeries("Current fraction", false);
			double previousLevel = Double.NaN;
			for (int i = 0; i < currentFraction.times.length; i++) {
				double minutes = currentFraction.times[i] / 60;
				double consumed = currentFraction.consumed[i];
				double level = calibrated ? hmax - consumed * (hmax - hmin) : consumed;
				if (Double.isFinite(level) && Double.isFinite(previousLevel) && previousLevel != level)
					levels.add(minutes, previousLevel);
				levels.add(minutes, Double.isFinite(level) ? Double.valueOf(level) : null);
				previousLevel = level;
			}
			signalPlot.setDataset(INTERVAL_LEVELS_DATASET, new XYSeriesCollection(levels));
			return;
		}
		TreeMap<Integer, IntervalBoundary> boundaries = intervalBoundaries();
		List<ManualInterval> intervals = new ArrayList<>();
		for (int row = 0; row < rows.getRowCount(); row++) {
			int first = frameInCell(row, 0), last = frameInCell(row, 1);
			double consumed = consumedInRow(row);
			if (first >= 0 && last >= first && last < clock.length && consumed >= 0 && consumed <= 1)
				intervals.add(new ManualInterval(clock[first], intervalEnd(last, boundaries), consumed));
		}
		intervals.sort(Comparator.comparingDouble(interval -> interval.start));
		XYSeries levels = new XYSeries("Interval levels", false);
		double previousEnd = Double.NaN;
		for (ManualInterval interval : intervals) {
			double level = measurementChart.levelAtRemaining(signalPlot, 1 - interval.consumed);
			if (!Double.isFinite(level)) break;
			double start = interval.start / 60;
			if (levels.getItemCount() > 0 && Math.nextUp(previousEnd) != interval.start) levels.add(start, null);
			levels.add(start, level);
			levels.add(interval.end / 60, level);
			previousEnd = interval.end;
		}
		signalPlot.setDataset(INTERVAL_LEVELS_DATASET, new XYSeriesCollection(levels));
	}

	/** Displays fraction ticks at the corresponding calibrated signal heights. */
	private static final class CalibratedFractionAxis extends NumberAxis {
		private static final long serialVersionUID = 1L;
		private final ValueAxis signalAxis;
		private double hmin;
		private double hmax;

		CalibratedFractionAxis(ValueAxis signalAxis) {
			super("Fraction consumed");
			this.signalAxis = signalAxis;
			setAutoRange(false);
			setTickLabelPaint(Color.RED.darker());
			setLabelPaint(Color.RED.darker());
			setVisible(false);
		}

		void setCalibration(double hmin, double hmax) {
			this.hmin = hmin;
			this.hmax = hmax;
		}

		boolean hasCalibration() {
			return Double.isFinite(hmin) && Double.isFinite(hmax) && hmax > hmin;
		}

		@Override public Range getRange() {
			if (!hasCalibration()) return new Range(0, 1);
			double span = hmax - hmin;
			return new Range((hmax - signalAxis.getUpperBound()) / span,
					(hmax - signalAxis.getLowerBound()) / span);
		}

		@Override public double getLowerBound() { return getRange().getLowerBound(); }
		@Override public double getUpperBound() { return getRange().getUpperBound(); }
		@Override public boolean isInverted() { return !signalAxis.isInverted(); }

		@Override
		protected List<NumberTick> refreshTicksVertical(Graphics2D graphics, Rectangle2D area, RectangleEdge edge) {
			List<NumberTick> ticks = new ArrayList<>();
			Range visible = getRange();
			TextAnchor anchor = edge == RectangleEdge.LEFT ? TextAnchor.CENTER_RIGHT : TextAnchor.CENTER_LEFT;
			graphics.setFont(getTickLabelFont());
			for (int i = 0; i <= 5; i++) {
				double fraction = i / 5.0;
				if (visible.contains(fraction))
					ticks.add(new NumberTick(fraction, Double.toString(fraction), anchor, TextAnchor.CENTER, 0));
			}
			return ticks;
		}
	}

	private void setIntervalLevel(double remaining) {
		int row = table.getSelectedRow();
		if (row < 0 || !editable || table.isEditing() && !table.getCellEditor().stopCellEditing()) return;
		double consumed = Math.round((1 - remaining) * 10000) / 10000.0;
		rows.setValueAt(consumed, row, 2);
	}

	private void updateMeasurementGuides() {
		int row = table.getSelectedRow();
		double consumed = row >= 0 && row < rows.getRowCount() ? consumedInRow(row) : Double.NaN;
		measurementChart.updateGuides(editable && measurementInput != null,
				Double.isFinite(consumed) ? 1 - consumed : 0.5);
	}

	private double consumedInRow(int row) {
		try {
			return Double.parseDouble(Objects.toString(rows.getValueAt(row, 2), ""));
		} catch (NumberFormatException ignored) {
			return Double.NaN;
		}
	}

	Decision decision(String fingerprint) {
		if (!finishCellEdit())
			throw new IllegalArgumentException("Finish editing the selected interval");
		List<ManualInterval> intervals = new ArrayList<>();
		TreeMap<Integer, IntervalBoundary> boundaries = intervalBoundaries();
		for (int row = 0; row < rows.getRowCount(); row++) {
			try {
				int first = frameInCell(row, 0);
				int last = frameInCell(row, 1);
				if (first < 0 || last < first || last >= clock.length)
					throw new IllegalArgumentException("Choose a valid inclusive camera-frame range");
				String level = Objects.toString(rows.getValueAt(row, 2), "").trim();
				if (level.isEmpty()) throw new IllegalArgumentException("Enter a fraction consumed");
				double consumed = Double.parseDouble(level);
				double end = intervalEnd(last, boundaries);
				if (!hasSamples(clock[first], end))
					throw new IllegalArgumentException("The interval contains no calculated samples");
				intervals.add(new ManualInterval(clock[first], end, consumed));
			} catch (IllegalArgumentException ex) {
				throw new IllegalArgumentException("Row " + (row + 1) + ". " + ex.getMessage(), ex);
			}
		}
		String reason = comment.getText().trim();
		return new Decision(intervals, reason.isEmpty() ? "Manually edited fraction intervals" : reason, fingerprint);
	}

	void showChart(Fraction fraction, String message) {
		previewChart.setChart(SpotSecondaryCharts.manualFraction(fraction));
		showingPreview = true;
		preview.setText("Show kymograph");
		lowerLayout.show(lowerView, "preview");
		showStatus(message);
	}

	void setKymograph(BufferedImage image, double[] times) {
		kymograph.show(image, times);
	}

	private void showKymograph() {
		showingPreview = false;
		preview.setText("Preview intervals");
		lowerLayout.show(lowerView, "kymograph");
		previewChart.setChart(null);
	}

	void showStatus(String message) {
		status.setText(message);
	}
}
