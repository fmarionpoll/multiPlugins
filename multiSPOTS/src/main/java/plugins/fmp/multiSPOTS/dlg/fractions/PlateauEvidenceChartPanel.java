package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleConsumer;

import javax.swing.SwingUtilities;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.ui.RectangleAnchor;
import org.jfree.chart.ui.TextAnchor;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Source;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Calibration;

/** Draggable intact-reference and plateau levels on the primary evidence plots. */
final class PlateauEvidenceChartPanel extends FrameCursorChartPanel {
	private static final long serialVersionUID = 1L;
	private static final Color GUIDE_COLOR = new Color(38, 78, 160);
	private static final Color REFERENCE_COLOR = new Color(139, 73, 28);
	private static final double GRAB_DISTANCE = 7;
	private static final BasicStroke GUIDE_STROKE = new BasicStroke(1.6f, BasicStroke.CAP_ROUND,
			BasicStroke.JOIN_ROUND, 10, new float[] { 1, 4 }, 0);

	private final Map<XYPlot, Guide> guides = new LinkedHashMap<>();
	private final Map<Source, Double> manualReferences = new LinkedHashMap<>();
	private final Map<Source, Double> baselines = new LinkedHashMap<>();
	private Map<String, Map<Source, Calibration>> calibrations;
	private Runnable calibrationChanged = () -> { };
	private Runnable guidesUpdated = () -> { };
	private final JToggleButton referencePicker = new JToggleButton("Pick intact reference");
	private final JButton resetReferences = new JButton("Reset references");
	private final DoubleConsumer fractionPicked;
	private final boolean intervalEditor;
	private String spot;
	private Guide lastAdjusted;
	private double remaining;
	private XYPlot dragging;
	private boolean draggingReference;
	private boolean draggingBaseline;
	private boolean keepIntactDuringDrag;
	private boolean enabled;
	private boolean suppressClick;

	PlateauEvidenceChartPanel(DoubleConsumer fractionPicked) {
		this(fractionPicked, false);
	}

	PlateauEvidenceChartPanel(DoubleConsumer fractionPicked, boolean intervalEditor) {
		super();
		this.fractionPicked = fractionPicked;
		this.intervalEditor = intervalEditor;
		referencePicker.addItemListener(e -> referencePicker.setText(referencePicker.isSelected()
				? "Click the intact plateau on a signal plot" : "Pick intact reference"));
		resetReferences.addActionListener(e -> {
			manualReferences.clear();
			baselines.clear();
			if (calibrations != null && calibrations.remove(spot) != null) calibrationChanged.run();
			lastAdjusted = null;
			updateGuides(enabled, remaining);
		});
	}

	void bindCalibrations(Map<String, Map<Source, Calibration>> calibrations, Runnable changed) {
		this.calibrations = calibrations;
		this.calibrationChanged = changed;
	}

	void bindGuideUpdates(Runnable updated) {
		guidesUpdated = updated;
	}

	JPanel referenceControls() {
		JPanel controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
		controls.add(referencePicker);
		controls.add(resetReferences);
		return controls;
	}

	void setReferences(String spot, Map<XYPlot, Reference> references) {
		if (!java.util.Objects.equals(this.spot, spot)) {
			manualReferences.clear();
			baselines.clear();
			lastAdjusted = null;
			referencePicker.setSelected(false);
		}
		this.spot = spot;
		restoreCalibrations();
		dragging = null;
		guides.clear();
		references.forEach((plot, reference) -> guides.put(plot, new Guide(reference)));
	}

	private void restoreCalibrations() {
		if (calibrations != null) {
			manualReferences.clear();
			baselines.clear();
			Map<Source, Calibration> levels = calibrations.get(spot);
			if (levels != null) levels.forEach((source, value) -> {
				manualReferences.put(source, value.hmax);
				baselines.put(source, value.hmin);
			});
		}
	}

	String calibration(String selectedSpot, double fraction) {
		if (lastAdjusted == null || !java.util.Objects.equals(spot, selectedSpot)) return "";
		Source source = lastAdjusted.input.source;
		double baseline = baselines.getOrDefault(source, 0.0);
		double intact = manualReferences.getOrDefault(source, lastAdjusted.input.automatic);
		return String.format(Locale.ROOT, "%s, empty %.4f, Hmax %.4f, plateau %.4f",
				source.id(), baseline, intact, baseline + fraction * (intact - baseline));
	}

	void updateGuides(boolean show, double remaining) {
		restoreCalibrations();
		enabled = show;
		this.remaining = remaining;
		referencePicker.setEnabled(show && !guides.isEmpty());
		resetReferences.setEnabled(show && (!manualReferences.isEmpty() || !baselines.isEmpty()));
		if (!show) {
			dragging = null;
			referencePicker.setSelected(false);
		}
		for (Map.Entry<XYPlot, Guide> entry : guides.entrySet()) {
			Guide guide = entry.getValue();
			Source key = guide.input.source;
			guide.reference = manualReferences.getOrDefault(key, guide.input.automatic);
			guide.baseline = baselines.getOrDefault(key, 0.0);
			boolean visible = show && Double.isFinite(guide.reference) && guide.reference > guide.baseline;
			if (visible) {
				double level = guide.baseline + remaining * (guide.reference - guide.baseline);
				updateMarker(guide.empty, guide.baseline, String.format(Locale.ROOT, "Hmin %.2f%s", guide.baseline,
						guide.fixedBaseline ? " (fixed)" : ""));
				String levelLabel = intervalEditor
						? String.format(Locale.ROOT, "Level %.2f (%.1f%% consumed)", level, (1 - remaining) * 100)
						: String.format(Locale.ROOT, "Plateau %.2f (%.1f%% consumed)", level, (1 - remaining) * 100);
				updateMarker(guide.plateau, level, levelLabel);
				updateMarker(guide.intact, guide.reference, String.format(Locale.ROOT, "Hmax %.2f (%s)", guide.reference,
						manualReferences.containsKey(key) ? "stored / manual" : "automatic"));
			}
			if (visible != guide.visible) {
				if (visible) {
					entry.getKey().addRangeMarker(guide.intact);
					entry.getKey().addRangeMarker(guide.plateau);
					entry.getKey().addRangeMarker(guide.empty);
				} else {
					entry.getKey().removeRangeMarker(guide.intact);
					entry.getKey().removeRangeMarker(guide.plateau);
					entry.getKey().removeRangeMarker(guide.empty);
				}
				guide.visible = visible;
			}
		}
		guidesUpdated.run();
	}

	private static void updateMarker(ValueMarker marker, double level, String label) {
		if (marker.getValue() != level) {
			marker.setValue(level);
		}
		if (!label.equals(marker.getLabel())) {
			marker.setLabel(label);
		}
	}

	@Override
	public void mousePressed(MouseEvent event) {
		suppressClick = false;
		if (!referencePicker.isSelected() && beginBoundaryGesture(event)) return;
		if (enabled && SwingUtilities.isLeftMouseButton(event)) {
			Point2D point = translateScreenToJava2D(event.getPoint());
			for (Map.Entry<XYPlot, Guide> entry : guides.entrySet()) {
				XYPlot plot = entry.getKey();
				Rectangle2D area = dataArea(plot);
				if (area == null || !area.contains(point)) {
					continue;
				}
				if (referencePicker.isSelected()) {
					double reference = plot.getRangeAxis().java2DToValue(point.getY(), area, plot.getRangeAxisEdge());
					if (Double.isFinite(reference) && reference > entry.getValue().baseline) {
						setManualReference(entry.getValue(), reference, intervalEditor && remaining == 1);
						referencePicker.setSelected(false);
					}
					suppressClick = true;
					return;
				}
				if (!entry.getValue().visible) {
					continue;
				}
				Guide guide = entry.getValue();
				double intactDistance = distanceToMarker(plot, guide.intact, area, point);
				double plateauDistance = distanceToMarker(plot, guide.plateau, area, point);
				double baselineDistance = guide.fixedBaseline ? Double.POSITIVE_INFINITY
						: distanceToMarker(plot, guide.empty, area, point);
				if (Math.min(baselineDistance, Math.min(intactDistance, plateauDistance)) <= GRAB_DISTANCE) {
					dragging = plot;
					draggingBaseline = baselineDistance < intactDistance && (baselineDistance < plateauDistance
							|| baselineDistance == plateauDistance && point.getX() < area.getCenterX());
					// When both lines coincide, grab Hmax near its left label or the plateau on the right.
					draggingReference = intactDistance == plateauDistance
							? point.getX() < area.getCenterX() : intactDistance < plateauDistance;
					keepIntactDuringDrag = intervalEditor && remaining == 1;
					suppressClick = true;
					return;
				}
			}
		}
		pressCameraOrChart(event);
	}

	private double distanceToMarker(XYPlot plot, ValueMarker marker, Rectangle2D area, Point2D point) {
		double y = plot.getRangeAxis().valueToJava2D(marker.getValue(), area, plot.getRangeAxisEdge());
		return Math.abs(point.getY() - y) * getScaleY();
	}

	private void setManualReference(Guide guide, double reference, boolean keepIntact) {
		double plateau = guide.visible ? guide.plateau.getValue() : guide.baseline + remaining * (reference - guide.baseline);
		manualReferences.put(guide.input.source, reference);
		updateRatio(guide, (plateau - guide.baseline) / (reference - guide.baseline), keepIntact);
	}

	double remainingAtLevel(XYPlot plot, double level) {
		Guide guide = guides.get(plot);
		return guide == null || !guide.visible ? Double.NaN : (level - guide.baseline) / (guide.reference - guide.baseline);
	}

	double levelAtRemaining(XYPlot plot, double remaining) {
		Guide guide = guides.get(plot);
		return guide == null || !(guide.reference > guide.baseline) ? Double.NaN
				: guide.baseline + remaining * (guide.reference - guide.baseline);
	}

	private void updateRatio(Guide guide, double ratio, boolean keepIntact) {
		lastAdjusted = guide;
		if (calibrations != null && spot != null) {
			Calibration levels = new Calibration(baselines.getOrDefault(guide.input.source, 0.0),
					manualReferences.getOrDefault(guide.input.source, guide.input.automatic));
			Calibration previous = calibrations.computeIfAbsent(spot, key -> new LinkedHashMap<>()).put(guide.input.source, levels);
			if (previous == null || Double.compare(previous.hmin, levels.hmin) != 0
					|| Double.compare(previous.hmax, levels.hmax) != 0) calibrationChanged.run();
		}
		if (keepIntact) {
			// A zero-consumption interval follows Hmax when the reference is recalibrated.
			updateGuides(true, 1);
			return;
		}
		double fraction = Math.round(Math.max(0, ratio) * 10000) / 10000.0;
		fractionPicked.accept(fraction);
		updateGuides(true, fraction);
	}

	@Override
	public void mouseDragged(MouseEvent event) {
		if (dragging == null) {
			super.mouseDragged(event);
			return;
		}
		Rectangle2D area = dataArea(dragging);
		if (area != null) {
			double mouseY = translateScreenToJava2D(event.getPoint()).getY();
			double y = Math.max(area.getMinY(), Math.min(area.getMaxY(), mouseY));
			double level = dragging.getRangeAxis().java2DToValue(y, area, dragging.getRangeAxisEdge());
			Guide guide = guides.get(dragging);
			if (draggingBaseline) {
				if (level < guide.reference) {
					double plateau = guide.plateau.getValue();
					baselines.put(guide.input.source, level);
					updateRatio(guide, (plateau - level) / (guide.reference - level), keepIntactDuringDrag);
				}
			} else if (draggingReference) {
				if (level > guide.baseline) {
					setManualReference(guide, level, keepIntactDuringDrag);
				}
			} else {
				updateRatio(guide, remainingAtLevel(dragging, level), false);
			}
		}
	}

	@Override
	public void mouseReleased(MouseEvent event) {
		if (suppressClick) {
			dragging = null;
		} else {
			super.mouseReleased(event);
		}
	}

	@Override
	public void mouseClicked(MouseEvent event) {
		if (!suppressClick) {
			super.mouseClicked(event);
		}
	}

	private Rectangle2D dataArea(XYPlot plot) {
		CombinedDomainXYPlot combined = (CombinedDomainXYPlot) getChart().getXYPlot();
		int index = combined.getSubplots().indexOf(plot);
		PlotRenderingInfo info = getChartRenderingInfo().getPlotInfo();
		return index >= 0 && index < info.getSubplotCount() ? info.getSubplotInfo(index).getDataArea() : null;
	}

	static final class Reference {
		final Source source;
		final double automatic;

		Reference(Source source, double automatic) {
			this.source = source;
			this.automatic = automatic;
		}
	}

	private final class Guide {
		final Reference input;
		final boolean fixedBaseline;
		double reference, baseline;
		final ValueMarker intact = new ValueMarker(0, REFERENCE_COLOR, GUIDE_STROKE);
		final ValueMarker plateau = new ValueMarker(0, GUIDE_COLOR, GUIDE_STROKE);
		final ValueMarker empty = new ValueMarker(0, Color.DARK_GRAY, GUIDE_STROKE);
		boolean visible;

		Guide(Reference reference) {
			input = reference;
			fixedBaseline = !intervalEditor && reference.source.method == SpotMeasurementMethod.FILTER;
			empty.setLabelAnchor(RectangleAnchor.TOP_LEFT);
			empty.setLabelTextAnchor(TextAnchor.BOTTOM_LEFT);
			intact.setLabelPaint(REFERENCE_COLOR);
			intact.setLabelAnchor(RectangleAnchor.TOP_LEFT);
			intact.setLabelTextAnchor(TextAnchor.BOTTOM_LEFT);
			plateau.setLabelPaint(GUIDE_COLOR);
			plateau.setLabelAnchor(RectangleAnchor.TOP_RIGHT);
			plateau.setLabelTextAnchor(TextAnchor.BOTTOM_RIGHT);
		}
	}
}
