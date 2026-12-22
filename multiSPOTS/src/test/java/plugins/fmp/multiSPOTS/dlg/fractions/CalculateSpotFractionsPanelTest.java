package plugins.fmp.multiSPOTS.dlg.fractions;

import static org.junit.Assert.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Paths;
import java.util.*;
import javax.swing.*;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.ui.RectangleEdge;
import org.junit.Test;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.measurement.SpotSampleFlags;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

/** Replacement workflow contract; native chart/camera interaction is verified in Eclipse. */
public class CalculateSpotFractionsPanelTest {
    @org.junit.BeforeClass public static void initializeIcyPreferences() {
        icy.preferences.IcyPreferences.init();
    }

    @Test public void measurementTraceStaysVisibleAtZeroAndAboveTheRawSeries() {
        Source source = SpotSecondaryInputLoader.FILTER;
        SpotMethodResult data = new SpotMethodResult(source.method, new double[] {0, 20, 40}, new double[3],
                "pixels", Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity(
                        source.quantity, "intensity", new double[] {25, 0, 0}, new int[3])));
        XYPlot plot = SpotSecondaryCharts.measurementPlot(source, data, source.toString());
        assertEquals(org.jfree.chart.plot.SeriesRenderingOrder.FORWARD, plot.getSeriesRenderingOrder());
        assertTrue(plot.getRangeAxis().getLowerBound() < 0);
        assertTrue(((java.awt.BasicStroke) plot.getRenderer().getSeriesStroke(1)).getLineWidth() >= 2);
        assertEquals(0, plot.getDataset().getYValue(1, 2), 0);
    }

    @Test public void chartsInterpolateReviewGapsOnlyBetweenKnownSamples() {
        Descriptor descriptor = new Descriptor("active", "policy", "inputs",
                Collections.singletonList(SpotSecondaryInputLoader.FILTER), Settings.defaults());
        Fraction fraction = new Fraction("A", 1, "food", "1", descriptor.id, Review.OPTIONAL, false, "Masked",
                new double[] {0, 15, 60, 75}, new double[] {0, Double.NaN, 1, Double.NaN},
                new double[] {0, 0, 1, 0}, new double[] {0, 1, 1, 1},
                new int[] {1, 8, 1, 8}, new long[] {1, 0, 1, 0});
        List<Fraction> fractions = Collections.singletonList(fraction);
        XYPlot plot = SpotSecondaryCharts.fractions(fractions, "Fractions").getXYPlot();
        assertNull(plot.getDataset().getY(0, 1));
        assertEquals(.25, plot.getDataset().getYValue(1, 1), 0);
        assertNull(plot.getDataset().getY(1, 3));
        assertEquals(.25, SpotSecondaryCharts.manualFraction(fraction).getXYPlot().getDataset().getYValue(0, 1), 0);

        Result review = new Result(descriptor, fractions, Collections.emptyMap());
        XYPlot groups = SpotSecondaryCharts.aggregates(review.withInterpolatedGaps().aggregates, "Aggregates").getXYPlot();
        assertEquals(.25, groups.getDataset().getYValue(0, 1), 0);
        assertNull(groups.getDataset().getY(0, 3));
        assertTrue(Double.isNaN(fraction.consumed[1]));
    }

    @Test public void savedControlAnomaliesHaveTheirOwnNonblockingFilter() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CalculateSpotConsumptionPanel panel = new CalculateSpotConsumptionPanel();
            Descriptor descriptor = new Descriptor("saved", "policy", "inputs",
                    Collections.singletonList(SpotSecondaryInputLoader.FILTER), Settings.defaults());
            Fraction control = new Fraction("Control", 1, "Food", "", descriptor.id, Review.CONTROL_ANOMALY,
                    false, "No-fly control", new double[] {0, 60}, new double[2], new double[2], new double[2],
                    new int[] {2, 2}, new long[2]);
            Result saved = new Result(descriptor, Collections.singletonList(control), Collections.emptyMap());
            panel.installSavedAnalysis(new Experiment(), Paths.get("results"), null, saved,
                    null, "Primary evidence unavailable");
            JTable rows = descendants(panel, JTable.class).get(0);
            panel.reviewFilter.setSelectedItem("Required");
            assertEquals(0, rows.getRowCount());
            panel.reviewFilter.setSelectedItem("Control anomalies");
            assertEquals(1, rows.getRowCount());
            assertEquals("Control", rows.getValueAt(0, 0));
            assertEquals(0, ((Number) rows.getValueAt(0, 3)).doubleValue(), 0);
        });
    }

    @Test public void openingSavedAnalysisShowsResolvedSpotsAndRestoresItsRecipe() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CalculateSpotConsumptionPanel panel = new CalculateSpotConsumptionPanel();
            Source source = SpotSecondaryInputLoader.KYMO;
            Descriptor descriptor = new Descriptor("saved", "saved-policy", "saved-inputs",
                    Collections.singletonList(source), new Settings(.85, .15, 4));
            Fraction fraction = new Fraction("Saved spot", 3, "Food", "", descriptor.id, Review.RESOLVED, false,
                    "Saved review", new double[] {0, 60}, new double[] {0, .75}, new double[] {0, .75},
                    new double[] {0, .75}, new int[] {1, 1}, new long[] {1, 1});
            Result saved = new Result(descriptor, Collections.singletonList(fraction), Collections.emptyMap());

            panel.installSavedAnalysis(new Experiment(), Paths.get("results"), null, saved,
                    null, "Primary evidence unavailable");

            JTable rows = descendants(panel, JTable.class).get(0);
            assertEquals("All spots", panel.reviewFilter.getSelectedItem());
            assertEquals(1, rows.getRowCount());
            assertEquals("Saved spot", rows.getValueAt(0, 0));
            assertEquals(.75, ((Number) rows.getValueAt(0, 3)).doubleValue(), 0);
            assertEquals(Collections.singletonList(source), panel.calculationInputs.getSelectedValuesList());
            assertEquals("3. Saved", panel.save.getText());
            assertFalse(panel.save.isEnabled());
            assertFalse(panel.inspect.isEnabled());
        });
    }

    @Test public void recalibratingAnIntactManualIntervalKeepsZeroConsumption() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Source filter = SpotSecondaryInputLoader.FILTER;
            List<Double> changes = new ArrayList<>();
            PlateauEvidenceChartPanel chart = new PlateauEvidenceChartPanel(changes::add, true);
            Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
            calibrations.put("A", new LinkedHashMap<>(Collections.singletonMap(filter, new Calibration(10, 80))));
            chart.bindCalibrations(calibrations, () -> { });
            NumberAxis signal = new NumberAxis("Signal");
            signal.setRange(0, 150);
            XYPlot plot = new XYPlot(null, null, signal, null);
            CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Minutes"));
            combined.add(plot);
            chart.setChart(new JFreeChart(combined));
            chart.setReferences("A", Collections.singletonMap(plot, new PlateauEvidenceChartPanel.Reference(filter, 80)));
            chart.updateGuides(true, 1);
            chart.setSize(1000, 300);
            paint(chart);
            Rectangle2D area = chart.getChartRenderingInfo().getPlotInfo().getSubplotInfo(0).getDataArea();
            int left = chart.getInsets().left + (int) Math.round((area.getX() + area.getWidth() * .25) * chart.getScaleX());
            int right = chart.getInsets().left + (int) Math.round((area.getX() + area.getWidth() * .75) * chart.getScaleX());
            java.util.function.DoubleToIntFunction y = level -> chart.getInsets().top
                    + (int) Math.round(signal.valueToJava2D(level, area, plot.getRangeAxisEdge()) * chart.getScaleY());

            descendants(chart.referenceControls(), JToggleButton.class).get(0).doClick();
            chart.mousePressed(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, left, y.applyAsInt(120)));
            chart.mouseReleased(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, left, y.applyAsInt(120)));
            double hmax = calibrations.get("A").get(filter).hmax;
            assertEquals(120, hmax, 1);
            assertMarkerLevel(plot, "Level", hmax);
            assertTrue(changes.isEmpty());

            chart.mousePressed(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, left, y.applyAsInt(10)));
            chart.mouseDragged(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_DRAGGED, left, y.applyAsInt(20)));
            chart.mouseReleased(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, left, y.applyAsInt(20)));
            assertEquals(20, calibrations.get("A").get(filter).hmin, 1);
            assertTrue(changes.isEmpty());

            chart.mousePressed(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, right, y.applyAsInt(hmax)));
            chart.mouseDragged(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_DRAGGED, right, y.applyAsInt(60)));
            chart.mouseReleased(cursorEvent(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, right, y.applyAsInt(60)));
            assertEquals(1, changes.size());
            assertEquals(.4, changes.get(0), .02);
        });
    }

    @Test public void reviewedFrameIsVisibleAtRecordingStartAndOutsidePreviousSpotZoom() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (FrameCursorChartPanel panel : Arrays.asList(new FrameCursorChartPanel(),
                    new PlateauEvidenceChartPanel(value -> { }))) {
                NumberAxis time = new NumberAxis("Minutes");
                CombinedDomainXYPlot combined = new CombinedDomainXYPlot(time);
                combined.add(new XYPlot(null, null, new NumberAxis("Signal"), null));
                panel.setChart(new JFreeChart(combined));
                for (double minutes : new double[] {0, 5, 25, 30, 45}) {
                    time.setRange(20, 30); // Zoom retained from the previous spot.
                    panel.showFrameMinutes(minutes);
                    panel.revealFrame();
                    assertEquals(10, time.getRange().getLength(), 1e-12);
                    assertTrue("Cursor must be inside the plot, away from either axis",
                            minutes > time.getLowerBound() && minutes < time.getUpperBound());
                    if (minutes == 25) {
                        assertEquals(20, time.getLowerBound(), 0);
                        assertEquals(30, time.getUpperBound(), 0);
                    }
                    org.jfree.chart.plot.ValueMarker marker = (org.jfree.chart.plot.ValueMarker)
                            ((XYPlot) combined.getSubplots().get(0))
                            .getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).iterator().next();
                    assertEquals(minutes, marker.getValue(), 0);
                    assertEquals(1f, marker.getAlpha(), 0);
                }
            }
        });
    }

    @Test public void evidenceAndManualGuidesLabelConsumptionWithoutReversingSignalLevels() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Source filter = plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;
            for (boolean manual : new boolean[] {false, true}) {
                PlateauEvidenceChartPanel chart = new PlateauEvidenceChartPanel(value -> { }, manual);
                Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
                calibrations.put("A", Collections.singletonMap(filter, new Calibration(20, 100)));
                chart.bindCalibrations(calibrations, () -> { });
                XYPlot plot = new XYPlot(null, null, new NumberAxis("Signal"), null);
                CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Minutes"));
                combined.add(plot);
                chart.setChart(new JFreeChart(combined));
                chart.setReferences("A", Collections.singletonMap(plot,
                        new PlateauEvidenceChartPanel.Reference(filter, 100)));
                for (double remaining : new double[] {1, .25, 0}) {
                    chart.updateGuides(true, remaining);
                    String prefix = manual ? "Level" : "Plateau";
                    assertMarkerLevel(plot, prefix, 20 + remaining * 80);
                    String expected = String.format(Locale.ROOT, "%.1f%% consumed", (1 - remaining) * 100);
                    boolean found = false;
                    for (Object value : plot.getRangeMarkers(org.jfree.chart.ui.Layer.FOREGROUND)) {
                        org.jfree.chart.plot.ValueMarker marker = (org.jfree.chart.plot.ValueMarker) value;
                        if (marker.getLabel().startsWith(prefix)) {
                            assertTrue(marker.getLabel(), marker.getLabel().contains(expected));
                            found = true;
                        }
                    }
                    assertTrue(found);
                }
            }
        });
    }

    @Test public void cameraCursorDragsAcrossSubplotsAfterScalingAndZoomAndSurvivesChartRefresh() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (FrameCursorChartPanel panel : Arrays.asList(new FrameCursorChartPanel(),
                    new PlateauEvidenceChartPanel(value -> fail("Frame drag changed the plateau")))) {
                NumberAxis time = new NumberAxis("Minutes");
                time.setRange(2, 10);
                CombinedDomainXYPlot combined = new CombinedDomainXYPlot(time);
                combined.add(new XYPlot(null, null, new NumberAxis("Signal"), null));
                combined.add(new XYPlot(null, null, new NumberAxis("Fraction"), null));
                panel.setChart(new JFreeChart(combined));
                panel.showFrameMinutes(4);
                double[] picked = {-1};
                panel.bindFrameNavigation(minutes -> {
                    picked[0] = minutes;
                    panel.showFrameMinutes(minutes); // Simulate the camera frame callback.
                });
                for (int width : new int[] {1000, 400}) {
                    panel.setSize(width, 500);
                    paint(panel);
                    Rectangle2D javaArea = panel.getChartRenderingInfo().getPlotInfo().getSubplotInfo(1).getDataArea();
                    Rectangle2D area = new Rectangle2D.Double(
                            panel.getInsets().left + javaArea.getX() * panel.getScaleX(),
                            panel.getInsets().top + javaArea.getY() * panel.getScaleY(),
                            javaArea.getWidth() * panel.getScaleX(), javaArea.getHeight() * panel.getScaleY());
                    int from = (int) Math.round(time.valueToJava2D(4, area, combined.getDomainAxisEdge()));
                    int to = (int) Math.round(time.valueToJava2D(7, area, combined.getDomainAxisEdge()));
                    int y = (int) area.getCenterY();
                    panel.mousePressed(cursorEvent(panel, java.awt.event.MouseEvent.MOUSE_PRESSED, from, y));
                    panel.mouseDragged(cursorEvent(panel, java.awt.event.MouseEvent.MOUSE_DRAGGED, to, y));
                    panel.mouseReleased(cursorEvent(panel, java.awt.event.MouseEvent.MOUSE_RELEASED, to, y));
                    assertEquals(7, picked[0], .04);
                    assertEquals(2, time.getLowerBound(), 0);
                    assertEquals(10, time.getUpperBound(), 0);
                    for (Object child : combined.getSubplots()) {
                        org.jfree.chart.plot.ValueMarker marker = (org.jfree.chart.plot.ValueMarker)
                                ((XYPlot) child).getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).iterator().next();
                        assertEquals(picked[0], marker.getValue(), 0);
                        assertEquals(1f, marker.getAlpha(), 0);
                    }
                    panel.showFrameMinutes(4);
                }
                XYPlot replacement = new XYPlot(null, new NumberAxis("Minutes"), new NumberAxis("Signal"), null);
                panel.setChart(new JFreeChart(replacement));
                org.jfree.chart.plot.ValueMarker marker = (org.jfree.chart.plot.ValueMarker)
                        replacement.getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).iterator().next();
                assertEquals(4, marker.getValue(), 0);
                panel.showFrameMinutes(Double.NaN);
                assertEquals(0f, marker.getAlpha(), 0);
            }
        });
    }

    private static java.awt.event.MouseEvent cursorEvent(JComponent panel, int type, int x, int y) {
        return new java.awt.event.MouseEvent(panel, type, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
    }

    @Test public void zeroThenPlateauCoversSamplesEvenBetweenCameraFrames() {
        double[] times = {0, 20, 35, 40, 60, 85};
        List<ManualInterval> intervals = CalculateSpotConsumptionPanel.zeroThenPlateau(times, 40, .86);
        assertEquals(2, intervals.size());
        assertEquals(0, intervals.get(0).start, 0);
        assertEquals(35, intervals.get(0).end, 0);
        assertEquals(0, intervals.get(0).consumed, 0);
        assertEquals(40, intervals.get(1).start, 0);
        assertEquals(85, intervals.get(1).end, 0);
        assertEquals(.86, intervals.get(1).consumed, 1e-12);
        List<ManualInterval> fromFirstFrame = CalculateSpotConsumptionPanel.zeroThenPlateau(times, 0, .86);
        assertEquals(1, fromFirstFrame.size());
        assertEquals(0, fromFirstFrame.get(0).start, 0);
        assertEquals(85, fromFirstFrame.get(0).end, 0);
        assertEquals(.86, fromFirstFrame.get(0).consumed, 0);
        for (double consumed : new double[] {0, 1}) {
            List<ManualInterval> boundary = CalculateSpotConsumptionPanel.zeroThenPlateau(times, 40, consumed);
            assertEquals(0, boundary.get(0).consumed, 0);
            assertEquals(consumed, boundary.get(1).consumed, 0);
        }
    }

    @Test public void manualIntervalThroughTheLastFrameCoversTheEndOfTheCalculatedResult() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            double finalFrame = 8189.0;
            double[] clock = {0, 20, Math.nextDown(finalFrame)};
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Input input = new Input(spot, Collections.emptyMap());
            for (double finalSample : new double[] {finalFrame, finalFrame + 1}) {
                double[] times = {0, 20, clock[2], finalSample};
                Fraction fraction = new Fraction("A", 0, "", "", "active", Review.REQUIRED, false, "",
                        times, new double[4], new double[4], new double[4], new int[4], new long[4]);
                ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
                panel.showSpot(input, fraction, null, clock);
                panel.setActionsEnabled(true);
                JButton add = descendants(panel, JButton.class).stream()
                        .filter(button -> button.getText().equals("Add interval")).findFirst().get();
                add.doClick();
                assertEquals(finalSample, panel.decision("inputs").intervals.get(0).end, 0);
                descendants(panel, JTable.class).get(0).setValueAt(1, 0, 1);
                assertEquals(clock[1], panel.decision("inputs").intervals.get(0).end, 0);
            }
        });
    }

    @Test public void intervalLevelsUseTheCurrentCalibrationAndLeaveGapsBetweenIntervals() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            double[] times = {0, 60, 120, 180, 240, 300};
            Source source = SpotSecondaryInputLoader.FILTER;
            SpotMethodResult measurement = new SpotMethodResult(source.method, times, new double[6], "pixels",
                    Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity(source.quantity,
                            "intensity", new double[] {100, 100, 100, 100, 100, 100}, new int[6])));
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Fraction fraction = new Fraction("A", 0, "", "", "active", Review.RESOLVED, false, "",
                    times, new double[6], new double[6], new double[6], new int[6], new long[6]);
            Decision decision = new Decision(Arrays.asList(new ManualInterval(0, 60, 0),
                    new ManualInterval(180, 240, 0.25), new ManualInterval(300, 300, 0.75)), "Reviewed", "inputs");
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
            calibrations.put("A", Collections.singletonMap(source, new Calibration(20, 100)));
            panel.bindCalibrations(calibrations, () -> { });
            Input input = new Input(spot, Collections.singletonMap(source, measurement));
            panel.showSpot(input, fraction, decision, times);
            panel.setActionsEnabled(true);
            JCheckBox levels = descendants(panel.spotSelector.getParent(), JCheckBox.class).stream()
                    .filter(box -> box.getText().equals("Levels")).findFirst().get();
            PlateauEvidenceChartPanel chart = descendants(panel, PlateauEvidenceChartPanel.class).get(0);
            XYPlot signal = (XYPlot) ((CombinedDomainXYPlot) chart.getChart().getXYPlot()).getSubplots().get(0);
            assertNull(signal.getDataset(2));
            assertFalse(signal.getRangeAxis(2).isVisible());
            levels.doClick();
            assertTrue(signal.getRangeAxis(2).isVisible());
            Rectangle2D area = new Rectangle2D.Double(0, 0, 300, 100);
            signal.getRangeAxis().setRange(10, 110);
            assertEquals(signal.getRangeAxis().valueToJava2D(80, area, RectangleEdge.LEFT),
                    signal.getRangeAxis(2).valueToJava2D(0.25, area, RectangleEdge.RIGHT), 1e-9);
            assertEquals(7, signal.getDataset(2).getItemCount(0));
            assertEquals(100, signal.getDataset(2).getYValue(0, 0), 0);
            assertNull(signal.getDataset(2).getY(0, 2));
            assertEquals(80, signal.getDataset(2).getYValue(0, 3), 0);
            assertEquals(5, signal.getDataset(2).getXValue(0, 4), 1e-12);
            assertEquals(40, signal.getDataset(2).getYValue(0, 5), 0);
            descendants(panel, JTable.class).get(0).setValueAt(0.5, 1, 2);
            assertEquals(60, signal.getDataset(2).getYValue(0, 3), 0);
            descendants(panel, JButton.class).stream().filter(button -> button.getText().equals("Reset references"))
                    .findFirst().get().doClick();
            assertEquals(50, signal.getDataset(2).getYValue(0, 3), 0);
            assertEquals(signal.getRangeAxis().valueToJava2D(50, area, RectangleEdge.LEFT),
                    signal.getRangeAxis(2).valueToJava2D(0.5, area, RectangleEdge.RIGHT), 1e-9);

            Decision intact = new Decision(DecisionKind.INTACT, 0, "No consumption throughout", "inputs");
            panel.showSpot(input, fraction, intact, times);
            JTable table = descendants(panel, JTable.class).get(0);
            assertEquals(1, table.getRowCount());
            assertEquals(0, table.getValueAt(0, 0));
            assertEquals(5, table.getValueAt(0, 1));
            assertEquals(0.0, table.getValueAt(0, 2));
            assertEquals(100, signal.getDataset(2).getYValue(0, 0), 0);
            assertEquals(5, signal.getDataset(2).getXValue(0, 1), 0);

            Decision consumedFromStart = new Decision(DecisionKind.CONSUMED_FROM, times[0], "Fully consumed", "inputs");
            panel.showSpot(input, fraction, consumedFromStart, times);
            assertEquals(1, table.getRowCount());
            assertEquals(0, table.getValueAt(0, 0));
            assertEquals(5, table.getValueAt(0, 1));
            assertEquals(1.0, table.getValueAt(0, 2));
            assertEquals(0, signal.getDataset(2).getYValue(0, 0), 0);
            assertEquals(5, signal.getDataset(2).getXValue(0, 1), 0);

            Decision consumedLater = new Decision(DecisionKind.CONSUMED_FROM, times[1], "Fully consumed later", "inputs");
            panel.showSpot(input, fraction, consumedLater, times);
            assertEquals(0, table.getRowCount());

            Fraction optional = new Fraction("A", 0, "", "", "active", Review.OPTIONAL, false, "",
                    times, new double[] {0, 0, Double.NaN, 0.5, 1, 1}, new double[] {0, 0, 0, 0.5, 1, 1},
                    new double[] {0, 0, 1, 0.5, 1, 1}, new int[] {1, 1, 8, 1, 1, 1}, new long[6]);
            panel.showSpot(input, optional, null, times);
            assertEquals(0, table.getRowCount());
            assertEquals("Current fraction", signal.getDataset(2).getSeriesKey(0));
            assertEquals(100, signal.getDataset(2).getYValue(0, 0), 0);
            assertNull(signal.getDataset(2).getY(0, 2));
            assertEquals(50, signal.getDataset(2).getYValue(0, 3), 0);
            assertEquals(signal.getDataset(2).getXValue(0, 4), signal.getDataset(2).getXValue(0, 5), 0);
            assertEquals(0, signal.getDataset(2).getYValue(0, 5), 0);
            levels.doClick();
            assertNull(signal.getDataset(2));
            assertFalse(signal.getRangeAxis(2).isVisible());
        });
    }

    @Test public void manualSpotAndFlyPresenceControlsUpdateTheUntitledCharts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ManualFractionPanel panel = new ManualFractionPanel(() -> fail("No interval draft to preview"), () -> { });
            List<String> selected = new ArrayList<>();
            panel.bindSpotSelection(selected::add);
            panel.setBrowsableSpots(Arrays.asList("A", "B"));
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
            panel.showSpot(new Input(spot, Collections.singletonMap(source, measurement)), fraction, null, fraction.times);
            assertEquals("A", panel.spotSelector.getSelectedItem());
            assertEquals(Collections.singletonList("B"), selected);
            CalculateSpotConsumptionPanel.StripView strip =
                    descendants(panel, CalculateSpotConsumptionPanel.StripView.class).get(0);
            BufferedImage kymograph = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
            panel.setKymograph(kymograph, fraction.times);
            assertTrue(strip.isVisible());
            assertSame(kymograph, strip.image);
            panel.setActionsEnabled(true);
            assertEquals(0, descendants(panel, JTable.class).get(0).getRowCount());
            assertFalse(button(panel, "Apply intervals").isEnabled());
            button(panel, "Preview intervals").doClick();
            assertFalse(strip.isVisible());
            assertChartsHaveNoTitles(panel);
            assertNull(SpotSecondaryCharts.manualFraction(fraction).getTitle());
            button(panel, "Show kymograph").doClick();
            assertTrue(strip.isVisible());
            assertSame(kymograph, strip.image);

            JCheckBox fly = descendants(panel.spotSelector.getParent(), JCheckBox.class).get(0);
            assertEquals("Fly presence", fly.getText());
            assertTrue(fly.isSelected());
            PlateauEvidenceChartPanel chart = descendants(panel, PlateauEvidenceChartPanel.class).get(0);
            CombinedDomainXYPlot combined = (CombinedDomainXYPlot) chart.getChart().getXYPlot();
            XYPlot signal = (XYPlot) combined.getSubplots().get(0);
            combined.getDomainAxis().setRange(0.1, 0.3);
            fly.doClick();
            assertFalse(signal.getRenderer(1).isSeriesVisible(0));
            assertFalse(signal.getRangeAxis(1).isVisible());
            assertTrue(signal.getRenderer().isSeriesVisible(0));
            assertSame(combined, chart.getChart().getXYPlot());
            assertEquals(0.1, combined.getDomainAxis().getLowerBound(), 0);
            panel.showSpot(new Input(spot, Collections.singletonMap(source, measurement)), fraction, null, fraction.times);
            combined = (CombinedDomainXYPlot) chart.getChart().getXYPlot();
            signal = (XYPlot) combined.getSubplots().get(0);
            assertFalse(signal.getRenderer(1).isSeriesVisible(0));
            fly.doClick();
            assertTrue(signal.getRenderer(1).isSeriesVisible(0));
            assertTrue(signal.getRangeAxis(1).isVisible());

            panel.setSpotNavigationEnabled(false);
            assertFalse(panel.spotSelector.isEnabled());
            panel.clear();
            assertEquals(0, panel.spotSelector.getItemCount());
            assertEquals(Collections.singletonList("B"), selected);
        });
    }

    @Test public void spotBrowseButtonsStepTheSpotListAndStopAtTheEnds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            List<String> selected = new ArrayList<>();
            panel.bindSpotSelection(selected::add);
            panel.setBrowsableSpots(Arrays.asList("A", "B", "C"));
            JButton previous = button(panel, "<");
            JButton next = button(panel, ">");
            assertFalse(previous.isEnabled());
            assertFalse(next.isEnabled());

            panel.setSpotNavigationEnabled(true);
            panel.spotSelector.setSelectedItem("B");
            assertEquals(Collections.singletonList("B"), selected);
            assertTrue(previous.isEnabled());
            assertTrue(next.isEnabled());

            next.doClick();
            assertEquals("C", panel.spotSelector.getSelectedItem());
            assertEquals(Arrays.asList("B", "C"), selected);
            assertFalse(next.isEnabled());
            next.doClick();
            assertEquals(Arrays.asList("B", "C"), selected);

            previous.doClick();
            previous.doClick();
            assertEquals("A", panel.spotSelector.getSelectedItem());
            assertEquals(Arrays.asList("B", "C", "B", "A"), selected);
            assertFalse(previous.isEnabled());

            panel.setSpotNavigationEnabled(false);
            assertFalse(previous.isEnabled());
            assertFalse(next.isEnabled());
        });
    }

    @Test public void spotDropdownAndBrowseButtonsShareTheFilteredReviewList() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            List<String> selected = new ArrayList<>();
            panel.bindSpotSelection(selected::add);
            panel.setBrowsableSpots(Arrays.asList("A", "B", "C", "D"));
            panel.setSpotNavigationEnabled(true);
            panel.spotSelector.setSelectedItem("A");
            selected.clear();
            panel.setBrowsableSpots(Arrays.asList("A", "C"));
            assertTrue(selected.isEmpty());
            assertEquals(2, panel.spotSelector.getItemCount());
            assertEquals("A", panel.spotSelector.getItemAt(0));
            assertEquals("C", panel.spotSelector.getItemAt(1));
            panel.spotSelector.setSelectedItem("B");
            assertEquals("A", panel.spotSelector.getSelectedItem());
            assertTrue(selected.isEmpty());
            JButton previous = button(panel, "<");
            JButton next = button(panel, ">");
            assertFalse(previous.isEnabled());
            assertTrue(next.isEnabled());
            next.doClick();
            assertEquals("C", panel.spotSelector.getSelectedItem());
            assertEquals(Collections.singletonList("C"), selected);
            assertFalse(next.isEnabled());
            previous.doClick();
            assertEquals("A", panel.spotSelector.getSelectedItem());
            assertEquals(Arrays.asList("C", "A"), selected);

            panel.setBrowsableSpots(Arrays.asList("C", "A"));
            assertEquals("A", panel.spotSelector.getSelectedItem());
            assertTrue(previous.isEnabled());
            assertFalse(next.isEnabled());
            panel.setBrowsableSpots(Collections.emptyList());
            assertFalse(panel.spotSelector.isEnabled());
            assertEquals(Arrays.asList("C", "A"), selected);
        });
    }

    private static JButton button(Container root, String text) {
        return descendants(root, JButton.class).stream().filter(candidate -> text.equals(candidate.getText()))
                .findFirst().get();
    }

    @Test public void manualBoundariesSplitSevenIntervalsAndDragTheirSharedFrameLimits() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            double[] clock = {0, 40, 100, 160, 230, 290, 360, 430, 515, 600};
            double[] samples = {0, 40, 98, 100, 160, 230, 290, 360, 430, 515, 600};
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Source source = plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;
            plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult measurement =
                    new plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult(source.method, clock,
                            new double[clock.length], "pixels", Collections.emptyMap(),
                            Collections.singletonList(new plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity(
                                    source.quantity, "intensity", new double[clock.length], new int[clock.length])));
            Input input = new Input(spot, Collections.singletonMap(source, measurement));
            int n = samples.length;
            Fraction fraction = new Fraction("A", 0, "", "", "active", Review.RESOLVED, false, "",
                    samples, new double[n], new double[n], new double[n], new int[n], new long[n]);
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            panel.showSpot(input, fraction, null, clock);
            panel.setActionsEnabled(true);
            panel.showChart(fraction, "");
            JTable table = descendants(panel, JTable.class).get(0);
            JToggleButton place = descendants(panel, JToggleButton.class).stream()
                    .filter(button -> button.getText().equals("Add boundaries")).findFirst().get();
            List<FrameCursorChartPanel> charts = descendants(panel, FrameCursorChartPanel.class);
            FrameCursorChartPanel signal = charts.stream().filter(PlateauEvidenceChartPanel.class::isInstance)
                    .findFirst().get();
            FrameCursorChartPanel preview = charts.stream().filter(chart -> chart != signal).findFirst().get();
            place.doClick();
            preview.mousePressed(chartEventAt(preview, java.awt.event.MouseEvent.MOUSE_PRESSED, 10));
            preview.mouseReleased(chartEventAt(preview, java.awt.event.MouseEvent.MOUSE_RELEASED, 10));
            assertTrue(place.isSelected());
            assertEquals(0, table.getRowCount());
            for (int frame = 2; frame <= 7; frame++) {
                boolean shortcut = frame == 3 || frame == 4;
                if (!shortcut && !place.isSelected()) place.doClick();
                assertEquals(!shortcut, place.isSelected());
                int modifiers = shortcut ? java.awt.event.InputEvent.CTRL_DOWN_MASK : 0;
                FrameCursorChartPanel chart = frame % 2 == 0 ? signal : preview;
                chart.mousePressed(chartEventAt(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, clock[frame], modifiers));
                chart.mouseReleased(chartEventAt(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, clock[frame], modifiers));
                assertFalse(place.isSelected());
                assertEquals(frame - 1, table.getSelectedRow());
            }
            assertEquals(7, table.getRowCount());
            assertEquals(0, table.getValueAt(0, 0));
            assertEquals(0.0, table.getValueAt(0, 2));
            assertEquals(clock.length - 1, table.getValueAt(6, 1));
            for (int row = 1; row < table.getRowCount(); row++) {
                assertEquals(row + 1, table.getValueAt(row, 0));
                assertEquals(row, table.getValueAt(row - 1, 1));
                table.setValueAt(row / 10.0, row, 2);
            }
            assertTrue(panel.decision("inputs").intervals.get(0).end >= 98);
            preview.mousePressed(chartEventAt(preview, java.awt.event.MouseEvent.MOUSE_PRESSED, 100));
            preview.mouseDragged(chartEventAt(preview, java.awt.event.MouseEvent.MOUSE_DRAGGED, 230));
            assertEquals(2, table.getValueAt(1, 0)); // Cannot cross the next boundary.
            preview.mouseDragged(chartEventAt(preview, java.awt.event.MouseEvent.MOUSE_DRAGGED, 40));
            assertEquals(0, table.getValueAt(0, 1));
            assertEquals(1, table.getValueAt(1, 0));
            preview.mouseReleased(chartEventAt(preview, java.awt.event.MouseEvent.MOUSE_RELEASED, 40));
            table.setValueAt(.05, 0, 2);
            Decision decision = panel.decision("inputs");
            assertEquals(.05, decision.intervals.get(0).consumed, 0);
            assertEquals(40, decision.intervals.get(1).start, 0);
            assertEquals(600, decision.intervals.get(6).end, 0);
            panel.showSpot(input, fraction, decision, clock);
            assertEquals(0, table.getValueAt(0, 1));
            assertEquals(1, table.getValueAt(1, 0));
            assertNotNull(signal.getChart());
            for (FrameCursorChartPanel chart : charts) {
                if (chart.getChart() == null)
                    continue;
                XYPlot plot = chart.getChart().getXYPlot();
                if (plot instanceof CombinedDomainXYPlot)
                    plot = (XYPlot) ((CombinedDomainXYPlot) plot).getSubplots().get(0);
                assertEquals(7, plot.getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).size());
                table.setValueAt(8, 6, 1);
                assertEquals(8, plot.getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).size());
                table.setValueAt(9, 6, 1);
                assertEquals(7, plot.getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).size());
            }

            JButton remove = descendants(panel, JButton.class).stream()
                    .filter(button -> button.getText().equals("Remove selected interval")).findFirst().get();
            table.setRowSelectionInterval(6, 6);
            remove.doClick();
            assertEquals(6, table.getRowCount());
            assertEquals(5, table.getSelectedRow());
            assertEquals(9, table.getValueAt(5, 1));
            assertEquals(.5, table.getValueAt(5, 2));
            assertEquals(600, panel.decision("inputs").intervals.get(5).end, 0);
            for (FrameCursorChartPanel chart : charts) {
                if (chart.getChart() == null)
                    continue;
                XYPlot plot = chart.getChart().getXYPlot();
                if (plot instanceof CombinedDomainXYPlot)
                    plot = (XYPlot) ((CombinedDomainXYPlot) plot).getSubplots().get(0);
                assertEquals(6, plot.getDomainMarkers(org.jfree.chart.ui.Layer.FOREGROUND).size());
            }

            table.setRowSelectionInterval(0, 0);
            remove.doClick();
            assertEquals(0, table.getValueAt(0, 0));
            assertEquals(.1, table.getValueAt(0, 2));
            table.setRowSelectionInterval(1, 1);
            remove.doClick();
            assertEquals(3, table.getValueAt(0, 1));
            assertEquals(4, table.getValueAt(1, 0));
        });
    }

    @Test public void placingBoundarySuggestsMedianLevelFromUsableSamplesInsideTheNewInterval() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            double[] times = new double[25];
            double[] values = new double[times.length];
            int[] flags = new int[times.length];
            for (int i = 0; i < times.length; i++) times[i] = i * 25;
            Arrays.fill(values, 100);
            Arrays.fill(flags, 5, 10, plugins.fmp.multitools.experiment.spot.measurement.SpotSampleFlags.OCCLUDED);
            Arrays.fill(values, 10, 15, 50);
            Arrays.fill(values, 15, values.length, 30);
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Source source = plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;
            plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult measurement =
                    new plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult(source.method, times,
                            new double[times.length], "pixels", Collections.emptyMap(),
                            Collections.singletonList(new plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity(
                                    source.quantity, "intensity", values, flags)));
            int n = times.length;
            Fraction fraction = new Fraction("A", 0, "", "", "active", Review.RESOLVED, false, "",
                    times, new double[n], new double[n], new double[n], new int[n], new long[n]);
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            panel.bindCalibrations(Collections.singletonMap("A",
                    Collections.singletonMap(source, new Calibration(10, 110))), () -> { });
            panel.showSpot(new Input(spot, Collections.singletonMap(source, measurement)), fraction, null, times);
            panel.setActionsEnabled(true);
            JTable table = descendants(panel, JTable.class).get(0);
            JToggleButton place = descendants(panel, JToggleButton.class).stream()
                    .filter(button -> button.getText().equals("Add boundaries")).findFirst().get();
            PlateauEvidenceChartPanel chart = descendants(panel, PlateauEvidenceChartPanel.class).get(0);

            place.doClick();
            chart.mousePressed(chartEventAt(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, times[5]));
            chart.mouseReleased(chartEventAt(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, times[5]));
            assertEquals(0.0, table.getValueAt(0, 2));
            assertEquals(.6, table.getValueAt(1, 2));
            CombinedDomainXYPlot combined = (CombinedDomainXYPlot) chart.getChart().getXYPlot();
            assertMarkerLevel((XYPlot) combined.getSubplots().get(0), "Level", 50);

            for (int frame : new int[] {22, 19}) {
                place.doClick();
                chart.mousePressed(chartEventAt(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, times[frame]));
                chart.mouseReleased(chartEventAt(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, times[frame]));
                assertEquals("", table.getValueAt(table.getSelectedRow(), 2));
            }
            assertEquals(21, table.getValueAt(2, 1));
            assertEquals(.6, table.getValueAt(1, 2));
        });
    }

    @Test public void importingASingleCalculatedPlateauMakesBothSidesOfItsBoundaryEditable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            double[] times = {0, 20, 40, 60};
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Input input = new Input(spot, Collections.emptyMap());
            for (boolean knownEnding : new boolean[] {true, false}) {
                double unknown = Double.NaN;
                double[] consumed = knownEnding ? new double[] {unknown, unknown, 1, 1} : new double[] {0, 0, unknown, unknown};
                double[] lower = knownEnding ? new double[] {0, 0, 1, 1} : new double[4];
                double[] upper = knownEnding ? new double[] {1, 1, 1, 1} : new double[] {0, 0, 1, 1};
                int[] flags = knownEnding ? new int[] {8, 8, 1, 1} : new int[] {1, 1, 8, 8};
                Fraction fraction = new Fraction("A", 0, "", "", "active", Review.REQUIRED, false, "",
                        times, consumed, lower, upper, flags, new long[4]);
                ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
                panel.showSpot(input, fraction, null, times);
                panel.setActionsEnabled(true);
                descendants(panel, JButton.class).stream().filter(button -> button.getText().equals("Use calculated intervals"))
                        .findFirst().get().doClick();
                JTable table = descendants(panel, JTable.class).get(0);
                assertEquals(2, table.getRowCount());
                assertEquals(0, table.getValueAt(0, 0));
                assertEquals(1, table.getValueAt(0, 1));
                assertEquals(0.0, table.getValueAt(0, 2));
                assertEquals(2, table.getValueAt(1, 0));
                assertEquals(3, table.getValueAt(1, 1));
                assertEquals(knownEnding ? 1.0 : "", table.getValueAt(1, 2));
            }
        });
    }

    @Test public void calculatedIntervalsKeepUnknownGapsAndMergeAdjoiningRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            double[] clock = {0, 20, 40, 60, 80, 100, 120};
            double[] times = {0, 20, 40, 55, 60, 80, 100, 120};
            double[] consumed = {0, 0, Double.NaN, Double.NaN, 1, 1, 1, 1};
            double[] lower = {0, 0, 0, 0, 1, 1, 1, 1};
            double[] upper = {0, 0, 1, 1, 1, 1, 1, 1};
            int[] flags = {1, 2, 8, 8, 1, 2, 1, 2};
            Fraction fraction = new Fraction("A", 0, "", "", "active", Review.OPTIONAL, false, "",
                    times, consumed, lower, upper, flags, new long[times.length]);
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Input input = new Input(spot, Collections.emptyMap());
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            panel.showSpot(input, fraction, null, clock);
            panel.setActionsEnabled(true);
            JTable table = descendants(panel, JTable.class).get(0);
            JButton copy = descendants(panel, JButton.class).stream()
                    .filter(button -> button.getText().equals("Use calculated intervals")).findFirst().get();
            JButton merge = descendants(panel, JButton.class).stream()
                    .filter(button -> button.getText().equals("Merge selected intervals")).findFirst().get();
            assertEquals(0, table.getRowCount());
            copy.doClick();
            assertEquals(2, table.getRowCount());
            assertEquals(1, table.getValueAt(0, 1));
            assertEquals(3, table.getValueAt(1, 0));
            assertEquals(6, table.getValueAt(1, 1));
            assertFalse(copy.isEnabled());
            table.setRowSelectionInterval(0, 1);
            merge.doClick();
            assertEquals(2, table.getRowCount()); // The unknown frame stays outside either interval.
            assertEquals(20, panel.decision("inputs").intervals.get(0).end, 0);

            table.setValueAt(2, 0, 1);
            merge.doClick();
            assertEquals(1, table.getRowCount());
            assertEquals(0, table.getValueAt(0, 0));
            assertEquals(6, table.getValueAt(0, 1));
            assertEquals(0.0, table.getValueAt(0, 2));
            assertEquals(120, panel.decision("inputs").intervals.get(0).end, 0);
        });
    }

    @Test public void partialProposalStartsAtTheFirstClearLowerFrameAndOpensAsAnEditableDraft() throws Exception {
        double[] clock = new double[44];
        for (int i = 0; i < clock.length; i++) clock[i] = i * 20;
        double[] raw = new double[clock.length];
        Arrays.fill(raw, 0, 22, 100);
        Arrays.fill(raw, 22, raw.length, 50);
        int[] flags = new int[clock.length];
        flags[21] = flags[22] = SpotSampleFlags.OCCLUDED;
        SpotMethodResult filter = filteredMeasurement(clock, raw, flags);
        PartialConsumptionProposal proposal = PartialConsumptionProposal.suggest(
                filter, new Calibration(0, 100), clock, Settings.defaults());
        assertNotNull(proposal);
        assertEquals(23, proposal.firstConsumedFrame);
        assertEquals(.5, proposal.consumed, 0);

        SwingUtilities.invokeAndWait(() -> {
            plugins.fmp.multitools.experiment.spot.Spot spot = new plugins.fmp.multitools.experiment.spot.Spot();
            spot.getProperties().setName("A");
            Input input = new Input(spot, Collections.singletonMap(SpotSecondaryInputLoader.FILTER, filter));
            int n = clock.length;
            Fraction fraction = new Fraction("A", 0, "", "", "active", Review.REQUIRED, false, "",
                    clock, new double[n], new double[n], new double[n], new int[n], new long[n]);
            ManualFractionPanel panel = new ManualFractionPanel(() -> { }, () -> { });
            panel.showSpot(input, fraction, null, clock);
            panel.setActionsEnabled(true);
            assertTrue(panel.showPartialProposal(proposal));
            assertFalse(panel.hasPendingIntervals("A"));
            JTable table = descendants(panel, JTable.class).get(0);
            assertEquals(2, table.getRowCount());
            assertEquals(22, table.getValueAt(0, 1));
            assertEquals(23, table.getValueAt(1, 0));
            assertEquals(43, table.getValueAt(1, 1));
            assertEquals(1, table.getSelectedRow());
            assertEquals(proposal.consumed, panel.decision("inputs").intervals.get(1).consumed, 0);
            table.setValueAt(.45, 1, 2);
            panel.showSpot(input, fraction, null, clock);
            assertFalse(panel.showPartialProposal(proposal));
            assertTrue(panel.hasPendingIntervals("A"));
            assertFalse(panel.hasPendingIntervals("B"));
            Decision applied = panel.decision("inputs");
            assertEquals(.45, applied.intervals.get(1).consumed, 0);
            panel.showSpot(input, fraction, applied, clock);
            assertFalse(panel.hasPendingIntervals("A"));
        });
    }

    @Test public void partialProposalsSkipMaskingMultipleDropsAndCompleteLoss() {
        double[] clock = new double[60];
        for (int i = 0; i < clock.length; i++) clock[i] = i * 20;
        double[] raw = new double[clock.length];
        int[] flags = new int[clock.length];
        Calibration levels = new Calibration(0, 100);
        Settings settings = Settings.defaults();
        Arrays.fill(raw, 100);
        Arrays.fill(raw, 20, 40, 35);
        Arrays.fill(flags, 20, 40, SpotSampleFlags.OCCLUDED);
        assertNull(PartialConsumptionProposal.suggest(filteredMeasurement(clock, raw, flags), levels, clock, settings));
        Arrays.fill(flags, 0);
        Arrays.fill(raw, 20, 40, 75);
        Arrays.fill(raw, 40, raw.length, 35);
        assertNull(PartialConsumptionProposal.suggest(filteredMeasurement(clock, raw, flags), levels, clock, settings));
        Arrays.fill(raw, 20, raw.length, 0);
        assertNull(PartialConsumptionProposal.suggest(filteredMeasurement(clock, raw, flags), levels, clock, settings));
    }

    private static SpotMethodResult filteredMeasurement(double[] clock, double[] raw, int[] flags) {
        Source source = SpotSecondaryInputLoader.FILTER;
        return new SpotMethodResult(source.method, clock, new double[clock.length], "pixels", Collections.emptyMap(),
                Collections.singletonList(new SpotMeasuredQuantity(source.quantity, "intensity", raw, flags)));
    }

    private static <T extends Component> List<T> descendants(Container container, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component component : container.getComponents()) {
            if (type.isInstance(component)) result.add(type.cast(component));
            if (component instanceof Container) result.addAll(descendants((Container) component, type));
        }
        return result;
    }

    private static java.awt.event.MouseEvent chartEventAt(FrameCursorChartPanel chart, int type, double seconds) {
        return chartEventAt(chart, type, seconds, 0);
    }

    private static java.awt.event.MouseEvent chartEventAt(FrameCursorChartPanel chart, int type, double seconds, int modifiers) {
        chart.setSize(1000, 260);
        XYPlot plot = chart.getChart().getXYPlot();
        plot.getDomainAxis().setRange(0, 10.5);
        paint(chart);
        org.jfree.chart.plot.PlotRenderingInfo info = chart.getChartRenderingInfo().getPlotInfo();
        Rectangle2D area = (info.getSubplotCount() > 0 ? info.getSubplotInfo(0) : info).getDataArea();
        double x = plot.getDomainAxis().valueToJava2D(seconds / 60, area, plot.getDomainAxisEdge());
        return new java.awt.event.MouseEvent(chart, type, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK | modifiers,
                (int) Math.round(chart.getInsets().left + x * chart.getScaleX()),
                (int) Math.round(chart.getInsets().top + area.getCenterY() * chart.getScaleY()),
                1, false, java.awt.event.MouseEvent.BUTTON1);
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
            Decision decision = kind == DecisionKind.MANUAL_PLATEAU
                    ? new Decision(kind, 0, reason, "inputs", .5, 100)
                    : kind == DecisionKind.MANUAL_INTERVALS
                    ? new Decision(Collections.singletonList(new ManualInterval(0, 100, .5)), reason, "inputs")
                    : new Decision(kind, kind == DecisionKind.CONSUMED_FROM ? 6980 : 0, reason, "inputs");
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
            double[] boundary = {-1};
            strip.bindBoundaryPlacement(() -> true, () -> false, minutes -> boundary[0] = minutes);
            strip.dispatchEvent(new java.awt.event.MouseEvent(strip, java.awt.event.MouseEvent.MOUSE_CLICKED,
                    0, java.awt.event.InputEvent.CTRL_DOWN_MASK, greenX, 20, 1, false, java.awt.event.MouseEvent.BUTTON1));
            assertEquals(1, boundary[0], 0);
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
