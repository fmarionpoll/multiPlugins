package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import javax.swing.SwingUtilities;

import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.Range;

/** Camera-time cursor shared by the evidence and manual-fraction plots. */
class FrameCursorChartPanel extends ChartPanel {
	private static final long serialVersionUID = 1L;
	private static final Color BOUNDARY_COLOR = new Color(0, 115, 113);
	private static final BasicStroke BOUNDARY_STROKE = new BasicStroke(2f);
	private final List<ValueMarker> frameMarkers = new ArrayList<>();
	private final List<XYPlot> markerPlots = new ArrayList<>();
	private final Map<Double, ValueMarker> boundaryMarkers = new LinkedHashMap<>();
	private Map<Double, DoubleConsumer> boundaries = Collections.emptyMap();
	private BooleanSupplier addingBoundary = () -> false;
	private DoubleConsumer boundaryAdded = minutes -> { };
	private DoubleConsumer boundaryDrag;
	private Rectangle2D boundaryDragArea;
	private boolean boundaryGesture;
	private boolean boundariesEditable;
	private DoubleConsumer framePicked = minutes -> { };
	private double frameMinutes = Double.NaN;
	private boolean frameGesture;
	private boolean draggingFrame;
	private Rectangle2D dragArea;

	FrameCursorChartPanel() {
		super(null);
	}

	void bindFrameNavigation(DoubleConsumer picked) {
		framePicked = picked;
	}

	void bindBoundaryPlacement(BooleanSupplier adding, DoubleConsumer added) {
		addingBoundary = adding;
		boundaryAdded = added;
	}

	void showBoundaries(Map<Double, DoubleConsumer> positions, boolean editable) {
		boundaries = positions;
		boundariesEditable = editable;
		if (!editable) boundaryDrag = null;
		refreshBoundaryMarkers();
	}

	private void refreshBoundaryMarkers() {
		boundaryMarkers.entrySet().removeIf(entry -> {
			if (boundaries.containsKey(entry.getKey())) return false;
			markerPlots.forEach(plot -> plot.removeDomainMarker(entry.getValue()));
			return true;
		});
		boundaries.keySet().forEach(minutes -> boundaryMarkers.computeIfAbsent(minutes, value -> {
			ValueMarker marker = new ValueMarker(value, BOUNDARY_COLOR, BOUNDARY_STROKE);
			markerPlots.forEach(plot -> plot.addDomainMarker(marker));
			return marker;
		}));
	}

	void showFrameMinutes(double minutes) {
		frameMinutes = minutes;
		for (ValueMarker marker : frameMarkers) {
			marker.setAlpha(Double.isFinite(minutes) ? 1f : 0f);
			if (Double.isFinite(minutes)) marker.setValue(minutes);
		}
	}

	/** Keep a newly reviewed frame inside the zoom, clear of the vertical axes. */
	void revealFrame() {
		if (getChart() == null || !Double.isFinite(frameMinutes)) return;
		XYPlot plot = getChart().getXYPlot();
		Range range = plot.getDomainAxis().getRange();
		double margin = range.getLength() * .03;
		if (!(margin > 0)) return;
		if (frameMinutes < range.getLowerBound() + margin) {
			plot.getDomainAxis().setRange(frameMinutes - margin, frameMinutes - margin + range.getLength());
		} else if (frameMinutes > range.getUpperBound() - margin) {
			plot.getDomainAxis().setRange(frameMinutes + margin - range.getLength(), frameMinutes + margin);
		}
	}

	@Override public void setChart(JFreeChart chart) {
		super.setChart(chart);
		// ChartPanel's constructor can call this override before field initialization.
		if (frameMarkers == null) return;
		frameMarkers.clear();
		markerPlots.clear();
		boundaryMarkers.clear();
		boundaryDrag = null;
		if (chart != null) addFrameMarkers(chart.getXYPlot());
		showFrameMinutes(frameMinutes);
		refreshBoundaryMarkers();
	}

	private void addFrameMarkers(XYPlot plot) {
		if (plot instanceof CombinedDomainXYPlot) {
			for (Object child : ((CombinedDomainXYPlot) plot).getSubplots()) addFrameMarkers((XYPlot) child);
		} else {
			markerPlots.add(plot);
			ValueMarker marker = new ValueMarker(0, Color.BLACK,
					new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {1f, 3f}, 0f));
			plot.addDomainMarker(marker);
			frameMarkers.add(marker);
		}
	}

	private Rectangle2D frameDataArea(MouseEvent event) {
		return getChart() == null ? null : getScreenDataArea(event.getX(), event.getY());
	}

	private boolean nearFrame(MouseEvent event) {
		Rectangle2D area = frameDataArea(event);
		if (area == null || !area.contains(event.getPoint()) || !Double.isFinite(frameMinutes)) return false;
		XYPlot plot = getChart().getXYPlot();
		double x = plot.getDomainAxis().valueToJava2D(frameMinutes, area, plot.getDomainAxisEdge());
		return Math.abs(event.getX() - x) <= 8;
	}

	@Override public void mousePressed(MouseEvent event) {
		if (!beginBoundaryGesture(event)) pressCameraOrChart(event);
	}

	void pressCameraOrChart(MouseEvent event) {
		frameGesture = false;
		if (SwingUtilities.isLeftMouseButton(event) && nearFrame(event)) {
			frameGesture = true;
			draggingFrame = true;
			dragArea = frameDataArea(event);
			setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
			return;
		}
		super.mousePressed(event);
	}

	boolean beginBoundaryGesture(MouseEvent event) {
		boundaryGesture = false;
		if (!boundariesEditable || !SwingUtilities.isLeftMouseButton(event)) return false;
		Rectangle2D area = frameDataArea(event);
		if (area == null || !area.contains(event.getPoint())) return false;
		boundaryDrag = boundaryAt(event, area);
		if (boundaryDrag != null) {
			boundaryDragArea = area;
			setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
		} else if (event.isControlDown() || addingBoundary.getAsBoolean()) {
			boundaryAdded.accept(minutesAt(event, area));
		} else {
			return false;
		}
		boundaryGesture = true;
		return true;
	}

	private DoubleConsumer boundaryAt(MouseEvent event, Rectangle2D area) {
		XYPlot plot = getChart().getXYPlot();
		DoubleConsumer nearest = null;
		double distance = 7;
		for (Map.Entry<Double, DoubleConsumer> boundary : boundaries.entrySet()) {
			double x = plot.getDomainAxis().valueToJava2D(boundary.getKey(), area, plot.getDomainAxisEdge());
			double offset = Math.abs(x - event.getX());
			if (offset <= distance && x >= area.getMinX() && x <= area.getMaxX()) {
				distance = offset;
				nearest = boundary.getValue();
			}
		}
		return nearest;
	}

	private double minutesAt(MouseEvent event, Rectangle2D area) {
		XYPlot plot = getChart().getXYPlot();
		double x = Math.max(area.getMinX(), Math.min(area.getMaxX(), event.getX()));
		return plot.getDomainAxis().java2DToValue(x, area, plot.getDomainAxisEdge());
	}

	@Override public void mouseDragged(MouseEvent event) {
		if (boundaryGesture) {
			if (boundaryDrag != null) boundaryDrag.accept(minutesAt(event, boundaryDragArea));
			return;
		}
		if (!draggingFrame) {
			super.mouseDragged(event);
			return;
		}
		// Keep seeking when the pointer leaves the subplot during a drag.
		Rectangle2D area = dragArea;
		if (area == null) return;
		double minutes = minutesAt(event, area);
		if (Double.isFinite(minutes)) framePicked.accept(Math.max(0, minutes));
	}

	@Override public void mouseReleased(MouseEvent event) {
		if (frameGesture || boundaryGesture) {
			draggingFrame = false;
			boundaryDrag = null;
			setCursor(Cursor.getDefaultCursor());
			return;
		}
		super.mouseReleased(event);
	}

	@Override public void mouseClicked(MouseEvent event) {
		if (!frameGesture && !boundaryGesture) super.mouseClicked(event);
	}

	@Override public void mouseMoved(MouseEvent event) {
		super.mouseMoved(event);
		Rectangle2D area = frameDataArea(event);
		if (boundariesEditable && area != null && area.contains(event.getPoint())) {
			if (boundaryAt(event, area) != null) {
				setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
				return;
			}
			if (event.isControlDown() || addingBoundary.getAsBoolean()) {
				setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
				return;
			}
		}
		setCursor(Cursor.getPredefinedCursor(nearFrame(event) ? Cursor.E_RESIZE_CURSOR : Cursor.DEFAULT_CURSOR));
	}
}
