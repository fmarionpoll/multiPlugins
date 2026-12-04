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
    @Test public void zeroThenPlateauCoversSamplesEvenBetweenCameraFrames() {
        double[] times = {0, 20, 35, 40, 60, 85};
        List<ManualInterval> intervals = CalculateSpotConsumptionPanel.zeroThenPlateau(times, 40, .14);
        assertEquals(2, intervals.size());
        assertEquals(0, intervals.get(0).start, 0);
        assertEquals(35, intervals.get(0).end, 0);
        assertEquals(0, intervals.get(0).consumed, 0);
        assertEquals(40, intervals.get(1).start, 0);
        assertEquals(85, intervals.get(1).end, 0);
        assertEquals(.86, intervals.get(1).consumed, 1e-12);
        List<ManualInterval> fromFirstFrame = CalculateSpotConsumptionPanel.zeroThenPlateau(times, 0, .14);
        assertEquals(1, fromFirstFrame.size());
        assertEquals(0, fromFirstFrame.get(0).start, 0);
        assertEquals(85, fromFirstFrame.get(0).end, 0);
    }

    @Test public void manualSpotSelectorBrowsesWithoutCallbacksDuringDisplayRefreshAndChartsHaveNoTitles() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            List<String> selected = new ArrayList<>();
            panel.bindSpotSelection(selected::add);
            panel.setSpots(Arrays.asList("A", "B"));
            panel.setSpotNavigationEnabled(true);
            assertTrue(panel.spotSelector.isEnabled());
            assertEquals(2, panel.spotSelector.getItemCount());
            assertTrue(selected.isEmpty());
            panel.spotSelector.setSelectedItem("B");
            assertEquals(Collections.singletonList("B"), selected);

            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Source source = plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;
            plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult measurement =
                    new plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult(source.method,
                            new double[] {0, 20}, new double[2], "pixels", Collections.emptyMap(),
                            Collections.singletonList(new plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity(
                                    source.quantity, "intensity", new double[] {100, 100}, new int[2])));
            Fraction fraction = new Fraction("A", 0, "", "", "active", Review.RESOLVED, false, "",
                    new double[] {0, 20}, new double[2], new double[2], new double[2], new int[2], new long[2]);
            panel.showSpot(new Input(spot, Collections.singletonMap(source, measurement)), fraction, null, seconds -> 0);
            assertEquals("A", panel.spotSelector.getSelectedItem());
            assertEquals(Collections.singletonList("B"), selected);
            assertChartsHaveNoTitles(panel);
            assertNull(SpotSecondaryCharts.manualFraction(fraction).getTitle());
            panel.setSpotNavigationEnabled(false);
            assertFalse(panel.spotSelector.isEnabled());
            panel.clear();
            assertEquals(0, panel.spotSelector.getItemCount());
            assertEquals(Collections.singletonList("B"), selected);
        });
    }

    private static void assertChartsHaveNoTitles(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof ChartPanel) {
                JFreeChart chart = ((ChartPanel) component).getChart();
                assertNotNull(chart);
                assertNull(chart.getTitle());
            } else if (component instanceof Container) assertChartsHaveNoTitles((Container) component);
        }
    }

    @Test public void calibrationGuidesRestorePerSpotAndMeasurementAndShareUpdatesBetweenCharts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Source filter = plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;
            Source kymo = plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.KYMO;
            Map<String, Map<Source, Calibration>> saved = new LinkedHashMap<>();
            Map<Source, Calibration> a = new LinkedHashMap<>();
            a.put(filter, new Calibration(5, 120)); a.put(kymo, new Calibration(10, 80));
            saved.put("A", a);
            saved.put("B", new LinkedHashMap<>(Collections.singletonMap(filter, new Calibration(-2, 220))));
            int[] changed = {0};
            PlateauEvidenceChartPanel chart = new PlateauEvidenceChartPanel(value -> { }, true);
            chart.bindCalibrations(saved, () -> changed[0]++);
            assertGuideLevels(chart, "A", filter, 5, 120);
            assertGuideLevels(chart, "A", kymo, 10, 80);
            assertGuideLevels(chart, "B", filter, -2, 220);
            assertGuideLevels(chart, "A", filter, 5, 120);
            // Another chart can edit the shared calibration without changing this chart's spot.
            saved.get("A").put(filter, new Calibration(7, 150));
            chart.updateGuides(true, .5);
            CombinedDomainXYPlot combined = (CombinedDomainXYPlot) chart.getChart().getXYPlot();
            assertMarkerLevel((XYPlot) combined.getSubplots().get(0), "Hmax", 150);
            for (Component control : chart.referenceControls().getComponents())
                if (control instanceof JButton && ((JButton) control).getText().equals("Reset references"))
                    ((JButton) control).doClick();
            assertEquals(1, changed[0]);
            assertFalse(saved.containsKey("A"));
            assertEquals(220, saved.get("B").get(filter).hmax, 0);
            assertGuideLevels(chart, "A", filter, 0, 100);
        });
    }

    private static void assertGuideLevels(PlateauEvidenceChartPanel chart, String spot, Source source, double hmin, double hmax) {
        XYPlot plot = new XYPlot(null, null, new NumberAxis("Signal"), null);
        CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Time"));
        combined.add(plot);
        chart.setChart(new JFreeChart(combined));
        chart.setReferences(spot, Collections.singletonMap(plot, new PlateauEvidenceChartPanel.Reference(source, 100)));
        chart.updateGuides(true, .5);
        assertMarkerLevel(plot, "Hmin", hmin);
        assertMarkerLevel(plot, "Hmax", hmax);
        assertMarkerLevel(plot, "Level", hmin + .5 * (hmax - hmin));
    }

    private static void assertMarkerLevel(XYPlot plot, String label, double expected) {
        for (Object value : plot.getRangeMarkers(org.jfree.chart.ui.Layer.FOREGROUND)) {
            org.jfree.chart.plot.ValueMarker marker = (org.jfree.chart.plot.ValueMarker) value;
            if (marker.getLabel().startsWith(label)) {
                assertEquals(expected, marker.getValue(), 0);
                return;
            }
        }
        fail("Missing guide " + label);
    }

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
