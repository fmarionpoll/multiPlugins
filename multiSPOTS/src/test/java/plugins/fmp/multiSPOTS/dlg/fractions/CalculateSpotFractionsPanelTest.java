package plugins.fmp.multiSPOTS.dlg.fractions;

import static org.junit.Assert.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.swing.*;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.XYPlot;
import org.junit.Test;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

/** Replacement workflow contract; native chart/camera interaction is verified in Eclipse. */
public class CalculateSpotFractionsPanelTest {
    @Test public void calculationAndDisplaySourcesAreIndependentAndSupportMoreThanTwoInputs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CalculateSpotConsumptionPanel panel = new CalculateSpotConsumptionPanel();
            panel.calculationInputs.setSelectedIndices(new int[] {0, 1, 3});
            panel.evidenceInputs.setSelectedIndex(2);
            assertEquals(3, panel.calculationInputs.getSelectedValuesList().size());
            assertEquals(1, panel.evidenceInputs.getSelectedValuesList().size());
            assertFalse(panel.calculationInputs.getSelectedValuesList().contains(panel.evidenceInputs.getSelectedValue()));
            panel.calculationInputs.setSelectedIndex(0);
            assertEquals(1, panel.calculationInputs.getSelectedValuesList().size());
        });
    }
    @Test public void workflowHasNoChartsOrLoadSaveTabsAndCannotSaveBeforeCalculation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CalculateSpotConsumptionPanel panel = new CalculateSpotConsumptionPanel();
            assertFalse(panel.save.isEnabled()); assertFalse(panel.inspect.isEnabled());
            assertEquals("1. Calculate", panel.calculate.getText()); assertEquals("2. Review selected", panel.inspect.getText());
            assertEquals("3. Save", panel.save.getText()); assertFalse(containsTabs(panel));
            assertEquals(Arrays.asList("Required", "Optional", "All spots"), Arrays.asList(
                    panel.reviewFilter.getItemAt(0), panel.reviewFilter.getItemAt(1), panel.reviewFilter.getItemAt(2)));
            assertTrue(CalculateSpotConsumptionPanel.decisionLabel(DecisionKind.KEEP_UNKNOWN).contains("unknown"));
        });
    }
    @Test public void blankReviewReasonsProduceValidDecisionsWithoutTyping() {
        for (DecisionKind kind : DecisionKind.values()) {
            String reason = CalculateSpotConsumptionPanel.reviewReason(kind, 349, "   ");
            Decision decision = new Decision(kind, kind == DecisionKind.CONSUMED_FROM ? 6980 : 0, reason, "inputs");
            assertTrue(decision.reason.startsWith(CalculateSpotConsumptionPanel.decisionLabel(kind)));
            if (kind == DecisionKind.CONSUMED_FROM) {
                assertTrue(decision.reason.contains("frame: 349"));
                assertTrue(decision.reason.contains("T starts at 0"));
            } else assertFalse(decision.reason.contains("349"));
        }
        assertTrue(CalculateSpotConsumptionPanel.reviewReason(DecisionKind.CONSUMED_FROM, 350, "").contains("frame: 350"));
        assertEquals("Visual inspection confirms the transition",
                CalculateSpotConsumptionPanel.reviewReason(DecisionKind.CONSUMED_FROM, 349, "  Visual inspection confirms the transition  "));
    }
    @Test public void kymographUsesChartPlotBoundsAndRecordedTimesAfterResizeAndZoom() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NumberAxis time = new NumberAxis("Elapsed time (minutes)");
            time.setRange(-1, 4);
            CombinedDomainXYPlot combined = new CombinedDomainXYPlot(time);
            for (int i = 0; i < 3; i++) {
                XYPlot subplot = new XYPlot(null, null, new NumberAxis("Signal"), null);
                if (i < 2) subplot.setRangeAxis(1, new NumberAxis("Insect evidence"));
                combined.add(subplot);
            }
            ChartPanel chart = new ChartPanel(new JFreeChart(combined));
            CalculateSpotConsumptionPanel.StripView strip = new CalculateSpotConsumptionPanel.StripView(chart);
            JPanel container = new JPanel(new BorderLayout());
            container.add(chart, BorderLayout.CENTER); container.add(strip, BorderLayout.SOUTH);
            BufferedImage source = new BufferedImage(3, 1, BufferedImage.TYPE_INT_RGB);
            source.setRGB(0, 0, Color.RED.getRGB()); source.setRGB(1, 0, Color.GREEN.getRGB()); source.setRGB(2, 0, Color.BLUE.getRGB());
            strip.show(source, new double[] {0, 60, 180});
            for (int width : new int[] {1000, 600}) {
                container.setSize(width, 600); container.doLayout();
                paint(chart);
                Rectangle2D data = chart.getChartRenderingInfo().getPlotInfo().getSubplotInfo(2).getDataArea();
                Rectangle2D plotArea = strip.plotArea();
                assertEquals(chart.getInsets().left + data.getMinX() * chart.getScaleX(), plotArea.getMinX(), .01);
                assertEquals(data.getWidth() * chart.getScaleX(), plotArea.getWidth(), .01);
                BufferedImage rendered = paint(strip);
                for (int column = 0; column < 3; column++) {
                    double minutes = new double[] {0, 1, 3}[column];
                    int x = (int) Math.round(time.valueToJava2D(minutes, plotArea, chart.getChart().getXYPlot().getDomainAxisEdge()));
                    assertEquals(column, strip.columnAt(x));
                    assertEquals(source.getRGB(column, 0), rendered.getRGB(x, 20));
                }
                assertEquals(-1, strip.columnAt(plotArea.getMinX() - 1));
                assertEquals(-1, strip.columnAt(plotArea.getMaxX() + 1));
                assertEquals(Color.WHITE.getRGB(), rendered.getRGB((int) plotArea.getMinX() - 2, 20));
            }
            time.setRange(.75, 2.5);
            paint(chart);
            BufferedImage zoomed = paint(strip);
            Rectangle2D area = strip.plotArea();
            int greenX = (int) Math.round(time.valueToJava2D(1, area, chart.getChart().getXYPlot().getDomainAxisEdge()));
            assertEquals(1, strip.columnAt(greenX));
            assertEquals(Color.GREEN.getRGB(), zoomed.getRGB(greenX, 20));
            int blueX = (int) Math.round(time.valueToJava2D(2.25, area, chart.getChart().getXYPlot().getDomainAxisEdge()));
            assertEquals(2, strip.columnAt(blueX));
            assertEquals(Color.BLUE.getRGB(), zoomed.getRGB(blueX, 20));
            // Clicking a displayed column uses its timestamp, even with irregular sampling and zoom.
            double[] picked = {-1}; strip.timePicked = seconds -> picked[0] = seconds;
            strip.dispatchEvent(new java.awt.event.MouseEvent(strip, java.awt.event.MouseEvent.MOUSE_CLICKED,
                    0, 0, blueX, 20, 1, false, java.awt.event.MouseEvent.BUTTON1));
            assertEquals(180, picked[0], 0);
            strip.show(null, null);
            assertEquals(-1, strip.columnAt(greenX));
        });
    }
    private static BufferedImage paint(JComponent component) {
        BufferedImage rendered = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rendered.createGraphics();
        try { component.paint(g); } finally { g.dispose(); }
        return rendered;
    }
    private boolean containsTabs(Container parent) {
        for (Component child : parent.getComponents()) if (child instanceof JTabbedPane
                || child instanceof Container && containsTabs((Container) child)) return true;
        return false;
    }
}
