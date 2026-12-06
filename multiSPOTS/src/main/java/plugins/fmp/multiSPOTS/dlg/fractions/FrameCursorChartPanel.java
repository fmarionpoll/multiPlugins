package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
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
	private final List<ValueMarker> frameMarkers = new ArrayList<>();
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
		if (chart != null) addFrameMarkers(chart.getXYPlot());
		showFrameMinutes(frameMinutes);
	}

	private void addFrameMarkers(XYPlot plot) {
		if (plot instanceof CombinedDomainXYPlot) {
			for (Object child : ((CombinedDomainXYPlot) plot).getSubplots()) addFrameMarkers((XYPlot) child);
		} else {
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

	@Override public void mouseDragged(MouseEvent event) {
		if (!draggingFrame) {
			super.mouseDragged(event);
			return;
		}
		// Keep seeking when the pointer leaves the subplot during a drag.
		Rectangle2D area = dragArea;
		if (area == null) return;
		XYPlot plot = getChart().getXYPlot();
		double x = Math.max(area.getMinX(), Math.min(area.getMaxX(), event.getX()));
		double minutes = plot.getDomainAxis().java2DToValue(x, area, plot.getDomainAxisEdge());
		if (Double.isFinite(minutes)) framePicked.accept(Math.max(0, minutes));
	}

	@Override public void mouseReleased(MouseEvent event) {
		if (frameGesture) {
			draggingFrame = false;
			setCursor(Cursor.getDefaultCursor());
			return;
		}
		super.mouseReleased(event);
	}

	@Override public void mouseClicked(MouseEvent event) {
		if (!frameGesture) super.mouseClicked(event);
	}

	@Override public void mouseMoved(MouseEvent event) {
		super.mouseMoved(event);
		setCursor(Cursor.getPredefinedCursor(nearFrame(event) ? Cursor.E_RESIZE_CURSOR : Cursor.DEFAULT_CURSOR));
	}
}
