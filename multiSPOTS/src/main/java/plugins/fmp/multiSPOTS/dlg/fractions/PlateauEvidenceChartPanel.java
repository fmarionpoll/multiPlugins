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

import org.jfree.chart.ChartPanel;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.ui.RectangleAnchor;
import org.jfree.chart.ui.TextAnchor;

/** Draggable intact-reference and plateau levels on the primary evidence plots. */
final class PlateauEvidenceChartPanel extends ChartPanel {
	private static final long serialVersionUID = 1L;
	private static final Color GUIDE_COLOR = new Color(38, 78, 160);
	private static final Color REFERENCE_COLOR = new Color(139, 73, 28);
	private static final double GRAB_DISTANCE = 7;
	private static final BasicStroke GUIDE_STROKE = new BasicStroke(1.6f, BasicStroke.CAP_ROUND,
			BasicStroke.JOIN_ROUND, 10, new float[] { 1, 4 }, 0);

	private final Map<XYPlot, Guide> guides = new LinkedHashMap<>();
	private final Map<Comparable<?>, Double> manualReferences = new LinkedHashMap<>();
	private final JToggleButton referencePicker = new JToggleButton("Pick intact reference");
	private final JButton resetReferences = new JButton("Reset references");
	private final DoubleConsumer fractionPicked;
	private String spot;
	private double remaining;
	private XYPlot dragging;
	private boolean draggingReference;
	private boolean enabled;
	private boolean suppressClick;

	PlateauEvidenceChartPanel(DoubleConsumer fractionPicked) {
		super(null);
		this.fractionPicked = fractionPicked;
		referencePicker.addItemListener(e -> referencePicker.setText(referencePicker.isSelected()
				? "Click the intact plateau on a signal plot" : "Pick intact reference"));
		resetReferences.addActionListener(e -> {
			manualReferences.clear();
			updateGuides(enabled, remaining);
		});
	}

	JPanel referenceControls() {
		JPanel controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
		controls.add(referencePicker);
		controls.add(resetReferences);
		return controls;
	}

	void setReferences(String spot, Map<XYPlot, Double> references) {
		if (!java.util.Objects.equals(this.spot, spot)) {
			manualReferences.clear();
			referencePicker.setSelected(false);
		}
		this.spot = spot;
		dragging = null;
		guides.clear();
		references.forEach((plot, reference) -> guides.put(plot, new Guide(reference)));
	}

	void updateGuides(boolean show, double remaining) {
		enabled = show;
		this.remaining = remaining;
		referencePicker.setEnabled(show && !guides.isEmpty());
		resetReferences.setEnabled(show && !manualReferences.isEmpty());
		if (!show) {
			dragging = null;
			referencePicker.setSelected(false);
		}
		for (Map.Entry<XYPlot, Guide> entry : guides.entrySet()) {
			Guide guide = entry.getValue();
			Comparable<?> key = seriesKey(entry.getKey());
			guide.reference = manualReferences.getOrDefault(key, guide.automaticReference);
			boolean visible = show && Double.isFinite(guide.reference) && guide.reference > 0;
			if (visible) {
				double level = remaining * guide.reference;
				updateMarker(guide.plateau, level, String.format(Locale.ROOT, "Plateau %.2f (%.1f%%)", level,
						remaining * 100));
				updateMarker(guide.intact, guide.reference, String.format(Locale.ROOT, "Hmax %.2f (%s)", guide.reference,
						manualReferences.containsKey(key) ? "manual" : "automatic"));
			}
			if (visible != guide.visible) {
				if (visible) {
					entry.getKey().addRangeMarker(guide.intact);
					entry.getKey().addRangeMarker(guide.plateau);
				} else {
					entry.getKey().removeRangeMarker(guide.intact);
					entry.getKey().removeRangeMarker(guide.plateau);
				}
				guide.visible = visible;
			}
		}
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
					if (Double.isFinite(reference) && reference > 0) {
						setManualReference(plot, entry.getValue(), reference);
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
				if (Math.min(intactDistance, plateauDistance) <= GRAB_DISTANCE) {
					dragging = plot;
					// When both lines coincide, grab Hmax near its left label or the plateau on the right.
					draggingReference = intactDistance == plateauDistance
							? point.getX() < area.getCenterX() : intactDistance < plateauDistance;
					suppressClick = true;
					return;
				}
			}
		}
		super.mousePressed(event);
	}

	private double distanceToMarker(XYPlot plot, ValueMarker marker, Rectangle2D area, Point2D point) {
		double y = plot.getRangeAxis().valueToJava2D(marker.getValue(), area, plot.getRangeAxisEdge());
		return Math.abs(point.getY() - y) * getScaleY();
	}

	private void setManualReference(XYPlot plot, Guide guide, double reference) {
		double plateau = guide.visible ? guide.plateau.getValue() : remaining * reference;
		manualReferences.put(seriesKey(plot), reference);
		updateRatio(plateau / reference);
	}

	private void updateRatio(double ratio) {
		double fraction = Math.round(ratio * 10000) / 10000.0;
		fractionPicked.accept(fraction);
		updateGuides(true, fraction);
	}

	private static Comparable<?> seriesKey(XYPlot plot) {
		return plot.getDataset().getSeriesKey(0);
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
			if (draggingReference) {
				if (level > 0) {
					setManualReference(dragging, guide, level);
				}
			} else {
				updateRatio(Math.max(0, level) / guide.reference);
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

	private static final class Guide {
		final double automaticReference;
		double reference;
		final ValueMarker intact = new ValueMarker(0, REFERENCE_COLOR, GUIDE_STROKE);
		final ValueMarker plateau = new ValueMarker(0, GUIDE_COLOR, GUIDE_STROKE);
		boolean visible;

		Guide(double reference) {
			automaticReference = reference;
			intact.setLabelPaint(REFERENCE_COLOR);
			intact.setLabelAnchor(RectangleAnchor.TOP_LEFT);
			intact.setLabelTextAnchor(TextAnchor.BOTTOM_LEFT);
			plateau.setLabelPaint(GUIDE_COLOR);
			plateau.setLabelAnchor(RectangleAnchor.TOP_RIGHT);
			plateau.setLabelTextAnchor(TextAnchor.BOTTOM_RIGHT);
		}
	}
}
