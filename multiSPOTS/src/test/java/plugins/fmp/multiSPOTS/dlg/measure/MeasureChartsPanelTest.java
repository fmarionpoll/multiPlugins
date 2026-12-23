package plugins.fmp.multiSPOTS.dlg.measure;

import static org.junit.Assert.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.junit.Test;
import plugins.fmp.multitools.tools.chart.SpotChartMeasures.Family;
import plugins.fmp.multitools.tools.chart.SpotAcquisitionCharts.Measure;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.kernel.roi.roi2d.ROI2DRectangle;
import plugins.kernel.roi.roi2d.ROI2DEllipse;
import icy.sequence.Sequence;

public class MeasureChartsPanelTest {
    @org.junit.BeforeClass public static void initializeIcyPreferences() { icy.preferences.IcyPreferences.init(); }
    @Test public void spotDisplayFallsBackAndUsesDeterministicRoiSelectionOrder() {
        Experiment exp = new Experiment(); Sequence sequence = new Sequence(); exp.getSeqCamData().attachSequence(sequence);
        try {
            Cage cage = new Cage(); cage.getProperties().setCageID(1); exp.getCages().cagesList.add(cage);
            Spot first = spot(exp, sequence, "spot1_a"), second = spot(exp, sequence, "spot1_b");
            assertEquals(Collections.singletonList(first), MeasureChartsPanel.initialSpots(exp));
            assertFalse(first.getRoi().isSelected()); assertFalse(second.getRoi().isSelected());
            second.getRoi().setSelected(true); assertEquals(Collections.singletonList(second), MeasureChartsPanel.initialSpots(exp));
            first.getRoi().setSelected(true); assertEquals(Arrays.asList(first, second), MeasureChartsPanel.initialSpots(exp));
        } finally { sequence.close(); }
    }
    @Test public void emptyExperimentHasNoFallbackSpot() { assertTrue(MeasureChartsPanel.initialSpots(new Experiment()).isEmpty()); }

    @Test public void emptyMeasurementChartShowsTheRecordingAxesAndAnExplanation() {
        String label = "Consumed quantity (spot-equivalents)";
        String message = "No saved secondary results for this view.";
        org.jfree.chart.ChartPanel chart = MeasureChartsPanel.emptyChart(label, message, new Dimension(400, 250), 180.0);
        org.jfree.chart.plot.XYPlot plot = chart.getChart().getXYPlot();
        assertEquals(0, plot.getDataset().getSeriesCount());
        assertEquals(message, plot.getNoDataMessage());
        assertEquals("Elapsed time (minutes)", plot.getDomainAxis().getLabel());
        assertEquals(180, plot.getDomainAxis().getUpperBound(), 0);
        assertEquals(label, plot.getRangeAxis().getLabel());
    }

    @Test public void switchingExperimentsRetainsTheMeasurementChartControls() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
            panel.bindExperiment(new Experiment());
            panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.AGGREGATED);
            panel.chartHeader("Consumed quantity");
            JComboBox<Object> chartMeasure = panel.chartMeasure;
            JComboBox<String> chartScope = panel.chartScope;
            panel.bindExperiment(new Experiment());
            assertSame(chartMeasure, panel.chartMeasure);
            assertSame(chartScope, panel.chartScope);
            assertEquals(MeasureChartsPanel.SecondarySignal.AGGREGATED, panel.chartMeasure.getSelectedItem());
            panel.closeAllCharts();
        });
    }

    @Test public void viewerFrameMapsOntoTheChartTimeAxis() {
        Experiment exp = new Experiment();
        exp.setCamImages_ms(new long[] { 0, 20000, 45000, 60000 });
        assertEquals(Double.valueOf(0.75), MeasureChartsPanel.minutesAtFrame(exp, 2));
        assertEquals(Double.valueOf(0), MeasureChartsPanel.minutesAtFrame(exp, 0));
        assertNull(MeasureChartsPanel.minutesAtFrame(exp, 4));
        assertNull(MeasureChartsPanel.minutesAtFrame(null, 0));
    }
    @Test public void draggedCursorSelectsTheCameraFrameUnderThePointer() {
        Experiment exp = new Experiment();
        exp.setCamImages_ms(new long[] { 0, 20000, 45000, 60000 });
        assertEquals(2, MeasureChartsPanel.frameAtChartMinutes(exp, 0.75));
        assertEquals(1, MeasureChartsPanel.frameAtChartMinutes(exp, 0.3));
        assertEquals(0, MeasureChartsPanel.frameAtChartMinutes(exp, 0));
        assertEquals(3, MeasureChartsPanel.frameAtChartMinutes(exp, 5));
        assertEquals(-1, MeasureChartsPanel.frameAtChartMinutes(exp, Double.NaN));
        assertEquals(-1, MeasureChartsPanel.frameAtChartMinutes(null, 1));
        for (int frame = 0; frame < 4; frame++)
            assertEquals(frame, MeasureChartsPanel.frameAtChartMinutes(exp, MeasureChartsPanel.minutesAtFrame(exp, frame)));
        assertTrue(MeasureChartsPanel.nearVerticalCursor(100, 100 + MeasureChartsPanel.CURSOR_GRAB_PX));
        assertFalse(MeasureChartsPanel.nearVerticalCursor(100, 100 + MeasureChartsPanel.CURSOR_GRAB_PX + 1));
        assertFalse(MeasureChartsPanel.nearVerticalCursor(100, Double.NaN));
    }
    @Test public void chartMinuteUsesTheRecordedFrameIntervalRatherThanOneMinuteBins() {
        double[] seconds = new double[120];
        for (int i = 0; i < seconds.length; i++) seconds[i] = i * 20.0;
        assertEquals(90, MeasureChartsPanel.frameAtMinutes(seconds, null, 30));
        assertEquals(30, MeasureChartsPanel.frameAtMinutes(seconds, null, 10));
        long[] camera = new long[240];
        for (int i = 0; i < camera.length; i++) camera[i] = i * 20000L;
        double[] subset = new double[] { 0, 40, 600 };
        assertEquals(30, MeasureChartsPanel.frameAtMinutes(subset, camera, 10));
    }
    @Test public void curveClickStoresTheCameraFrameAndFocusesTheSpot() {
        Experiment exp = new Experiment();
        exp.getSeqCamData().setImagesList(Arrays.asList("frame0.jpg", "frame1.jpg", "frame2.jpg", "frame3.jpg"));
        exp.getSeqCamData().getTimeManager().setCamImagesTime_Ms(new long[] { 0, 20000, 45000, 60000 });
        Spot spot = new Spot(); spot.getProperties().setName("spotA");
        MeasureChartsPanel.focusClickedSample(exp, spot, 0.75);
        assertEquals(2, spot.getSpotCamDataT());
    }
    @Test public void parameterBandNamesTheMeasureAndChartsShrinkToThirtyPercent() {
        assertEquals("Cage 4", MeasureChartsPanel.cageTitle(4));
        assertEquals("Experiment measures", MeasureChartsPanel.chartWindowTitle(0));
        assertEquals("Cage measures", MeasureChartsPanel.chartWindowTitle(1));
        assertEquals("Single spot measure", MeasureChartsPanel.chartWindowTitle(2));
        assertEquals("Filtered signal (mean intensity)", MeasureChartsPanel.parameterBand("Filtered signal", "mean intensity"));
        assertEquals("Fly presence", MeasureChartsPanel.parameterBand("Fly presence", " "));
        assertEquals(new Dimension(500, 320), MeasureChartsPanel.chartSize(100));
        assertEquals(new Dimension(150, 96), MeasureChartsPanel.chartSize(30));
        assertEquals(MeasureChartsPanel.chartSize(MeasureChartsPanel.CHART_SCALE_MIN), MeasureChartsPanel.chartSize(1));
    }
    @Test public void tracesShareTheSpotColorAndTheLegendListsEachStimulusOnce() {
        Experiment exp = new Experiment(); Sequence sequence = new Sequence();
        try {
            Spot sucroseA = colored(exp, sequence, "a", "sucrose", Color.RED);
            Spot sucroseB = colored(exp, sequence, "b", "sucrose", Color.RED);
            Spot yeast = colored(exp, sequence, "c", "yeast", Color.BLUE);
            XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
            MeasureChartsPanel.paintByStimulus(renderer, Arrays.asList(sucroseA, sucroseB, yeast), 3, true);
            assertEquals(Color.RED, renderer.getSeriesPaint(0));
            assertEquals(Color.RED, renderer.getSeriesPaint(1));
            assertEquals(Color.BLUE, renderer.getSeriesPaint(2));
            assertEquals(Boolean.TRUE, renderer.getSeriesVisibleInLegend(0));
            assertEquals(Boolean.FALSE, renderer.getSeriesVisibleInLegend(1));
            assertEquals(Boolean.TRUE, renderer.getSeriesVisibleInLegend(2));
            assertEquals("sucrose", renderer.getLegendItemLabelGenerator().generateLabel(null, 0));
            assertEquals("yeast", renderer.getLegendItemLabelGenerator().generateLabel(null, 2));
            XYLineAndShapeRenderer flies = new XYLineAndShapeRenderer(true, false);
            MeasureChartsPanel.paintFlyPresence(flies, 2);
            assertEquals(MeasureChartsPanel.FLY_TRACE, flies.getSeriesPaint(0));
            assertEquals(MeasureChartsPanel.FLY_TRACE, flies.getSeriesPaint(1));
            assertEquals(Boolean.FALSE, flies.getSeriesVisibleInLegend(0));
        } finally { sequence.close(); }
    }
    @Test public void unsetStimulusFallsBackToOneLegendEntryPerSpotColor() {
        Experiment exp = new Experiment(); Sequence sequence = new Sequence();
        try {
            Spot red = colored(exp, sequence, "a", "..", Color.RED);
            Spot redAgain = colored(exp, sequence, "b", "..", new Color(255, 0, 0));
            Spot blue = colored(exp, sequence, "c", "  ", Color.BLUE);
            XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
            MeasureChartsPanel.paintByStimulus(renderer, Arrays.asList(red, redAgain, blue), 3, true);
            assertEquals(Boolean.TRUE, renderer.getSeriesVisibleInLegend(0));
            assertEquals(Boolean.FALSE, renderer.getSeriesVisibleInLegend(1));
            assertEquals(Boolean.TRUE, renderer.getSeriesVisibleInLegend(2));
            assertEquals("red", renderer.getLegendItemLabelGenerator().generateLabel(null, 0));
            assertEquals("blue", renderer.getLegendItemLabelGenerator().generateLabel(null, 2));
        } finally { sequence.close(); }
    }
    private static Spot colored(Experiment exp, Sequence sequence, String name, String stimulus, Color color) {
        Spot spot = spot(exp, sequence, name);
        spot.getProperties().setStimulus(stimulus);
        spot.getProperties().setColor(color);
        return spot;
    }
    private static Spot spot(Experiment exp, Sequence sequence, String name) {
        ROI2DEllipse roi = new ROI2DEllipse(0, 0, 5, 5); roi.setName(name); roi.setSelected(false);
        Spot spot = new Spot(roi); spot.getProperties().setCageID(1); spot.getProperties().setName(name);
        exp.getSpots().getSpotList().add(spot); sequence.addROI(roi); return spot;
    }
    @Test public void singleSpotChoiceFollowsTheCageAndKeepsTheChosenSpot() throws Exception {
        Experiment exp = new Experiment(); Sequence sequence = new Sequence();
        try {
            Spot later = named(exp, sequence, "spot_b", 1, "yeast", "10 mM");
            Spot first = named(exp, sequence, "spot_a", 1, "sucrose", "70 mM");
            Spot other = named(exp, sequence, "spot_c", 3, "sucrose", "70 mM");
            assertEquals("spot_a sucrose 70 mM", MeasureChartsPanel.spotMenuLabel(first));
            assertEquals("spot_d", MeasureChartsPanel.spotMenuLabel(named(exp, sequence, "spot_d", 3, "..", "..")));
            assertEquals(Arrays.asList(first, later), MeasureChartsPanel.spotsInCage(exp.getSpots().getSpotList(), 1));
            SwingUtilities.invokeAndWait(() -> {
                MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
                assertFalse(panel.spotChoice.isVisible());
                panel.scope.setSelectedIndex(2);
                assertTrue(panel.cage.isVisible());
                assertTrue(panel.spotChoice.isVisible());
                panel.bindExperiment(exp);
                panel.selectSpotForCurrentView(exp);
                assertEquals(Integer.valueOf(1), panel.cage.getSelectedItem());
                assertSame(first, panel.spotChoice.getSelectedItem());
                panel.cage.setSelectedItem(Integer.valueOf(3));
                assertSame(other, panel.spotChoice.getSelectedItem());
                panel.cage.setSelectedItem(Integer.valueOf(1));
                assertSame(first, panel.spotChoice.getSelectedItem());
                panel.spotChoice.setSelectedItem(later);
                panel.selectSpotForCurrentView(exp);
                assertSame(later, panel.spotChoice.getSelectedItem());
                panel.closeAllCharts();
            });
        } finally { sequence.close(); }
    }
    @Test public void selectedSpotViewFollowsTheMeasurementQuantity() throws Exception {
        Experiment exp = new Experiment(); Sequence sequence = new Sequence();
        try {
            Spot spot = named(exp, sequence, "spot_a", 4, "sucrose", "70 mM");
            named(exp, sequence, "spot_b", 4, "yeast", "10 mM");
            SwingUtilities.invokeAndWait(() -> {
                MeasureChartsPanel filters = new MeasureChartsPanel(null, Family.FILTER);
                filters.scope.setSelectedIndex(0);
                assertTrue(filters.selectSpotView(exp, SpotMeasurementMethod.FILTER, "fly_pixel_excluded_signal", spot));
                assertEquals(2, filters.scope.getSelectedIndex());
                assertEquals(Integer.valueOf(4), filters.cage.getSelectedItem());
                assertSame(spot, filters.spotChoice.getSelectedItem());
                assertTrue(filters.spotChoice.isVisible());
                Measure selected = (Measure) filters.measure.getSelectedItem();
                assertEquals(SpotMeasurementMethod.FILTER, selected.method);
                assertEquals("fly_pixel_excluded_signal", selected.quantity);
                MeasureChartsPanel lines = new MeasureChartsPanel(null, Family.LINES);
                assertTrue(lines.selectSpotView(exp, SpotMeasurementMethod.VERTICAL_LINE, "green_height", spot));
                selected = (Measure) lines.measure.getSelectedItem();
                assertEquals(SpotMeasurementMethod.VERTICAL_LINE, selected.method);
                assertEquals("green_height", selected.quantity);
                assertEquals(2, lines.scope.getSelectedIndex());
                assertTrue(lines.selectSpotView(exp, SpotMeasurementMethod.X_LINES, "not_a_quantity", spot));
                selected = (Measure) lines.measure.getSelectedItem();
                assertEquals(SpotMeasurementMethod.X_LINES, selected.method);
                assertEquals("signal_fraction", selected.quantity);
                filters.closeAllCharts();
                lines.closeAllCharts();
            });
        } finally { sequence.close(); }
    }
    @Test public void centeringSelectionFollowsAcrossCagesOnlyInSingleSpotView() throws Exception {
        Experiment exp = new Experiment();
        Sequence sequence = new Sequence();
        try {
            Spot first = named(exp, sequence, "spot_a", 1, "yeast", "10 mM");
            Spot second = named(exp, sequence, "spot_b", 2, "sucrose", "70 mM");
            SwingUtilities.invokeAndWait(() -> {
                // Exercise the real pickers without creating a visible Icy frame.
                MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.LINES) {
                    @Override public boolean focusOpenChartOnSpot(Experiment experiment, Spot spot) {
                        return chooseSingleSpot(experiment, spot);
                    }
                };
                assertTrue(panel.selectSpotView(exp, SpotMeasurementMethod.VERTICAL_LINE, "green_height", first));
                Object measure = panel.measure.getSelectedItem();
                panel.followSingleSpot(exp, second);
                assertSame(second, panel.spotChoice.getSelectedItem());
                assertEquals(Integer.valueOf(2), panel.cage.getSelectedItem());
                assertSame(measure, panel.measure.getSelectedItem());
                for (int scope : new int[] { 1, 0 }) {
                    panel.scope.setSelectedIndex(scope);
                    panel.followSingleSpot(exp, first);
                    assertEquals(scope, panel.scope.getSelectedIndex());
                }
                panel.closeAllCharts();
            });
        } finally { sequence.close(); }
    }

    @Test public void kymographPickSelectsThatSpotWhenTheChartIsAlreadyOpen() throws Exception {
        Experiment exp = new Experiment(); Sequence sequence = new Sequence();
        try {
            Spot later = named(exp, sequence, "spot_b", 2, "yeast", "10 mM");
            named(exp, sequence, "spot_a", 2, "sucrose", "70 mM");
            SwingUtilities.invokeAndWait(() -> {
                MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.LINES);
                panel.scope.setSelectedIndex(0);
                panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.AGGREGATED);
                Object before = panel.measure.getSelectedItem();
                assertFalse(panel.focusOpenChartOnSpot(exp, later));
                assertEquals(0, panel.scope.getSelectedIndex());
                assertSame(before, panel.measure.getSelectedItem());
                assertTrue(panel.chooseSingleSpot(exp, later));
                assertEquals(2, panel.scope.getSelectedIndex());
                assertEquals(Integer.valueOf(2), panel.cage.getSelectedItem());
                assertSame(later, panel.spotChoice.getSelectedItem());
                assertTrue(panel.spotChoice.isVisible());
                assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.measure.getSelectedItem());
                panel.closeAllCharts();
            });
        } finally { sequence.close(); }
    }
    @Test public void cageChartKeepsMeasureAndCagePickersAndHidesTheSpotPicker() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
            panel.scope.setSelectedIndex(1);
            panel.cage.addItem(Integer.valueOf(1));
            panel.cage.addItem(Integer.valueOf(4));
            panel.cage.setSelectedItem(Integer.valueOf(4));
            panel.chartHeader("Signal on visible pixels (transform units per visible pixel)");
            panel.mirrorNavigationToChart();
            assertTrue(panel.navRow.isVisible());
            assertTrue(panel.chartMeasure.isVisible());
            assertTrue(panel.chartCageCaption.isVisible());
            assertTrue(panel.chartCage.isVisible());
            assertFalse(panel.chartSpotCaption.isVisible());
            assertFalse(panel.chartSpot.isVisible());
            assertEquals(panel.measure.getItemCount(), panel.chartMeasure.getItemCount());
            assertEquals(3, panel.chartScope.getItemCount());
            assertEquals(1, panel.chartScope.getSelectedIndex());
            assertEquals(Integer.valueOf(4), panel.chartCage.getSelectedItem());
            Object next = panel.measure.getItemAt(1);
            panel.chartMeasure.setSelectedItem(next);
            assertSame(next, panel.measure.getSelectedItem());
            panel.chartCage.setSelectedItem(Integer.valueOf(1));
            assertEquals(Integer.valueOf(1), panel.cage.getSelectedItem());
            panel.chartScope.setSelectedIndex(2);
            assertEquals(2, panel.scope.getSelectedIndex());
            panel.mirrorNavigationToChart();
            assertTrue(panel.navRow.isVisible());
            assertTrue(panel.chartSpot.isVisible());
            panel.scope.setSelectedIndex(0);
            panel.mirrorNavigationToChart();
            assertEquals(0, panel.chartScope.getSelectedIndex());
            assertTrue(panel.navRow.isVisible());
            assertTrue(panel.chartMeasure.isVisible());
            assertFalse(panel.chartCageCaption.isVisible());
            assertFalse(panel.chartCage.isVisible());
            assertFalse(panel.chartSpotCaption.isVisible());
            assertFalse(panel.chartSpot.isVisible());
            assertTrue(hasButton(panel.navRow, "Update"));
            assertEquals("Show fly presence", panel.chartFlies.getText());
            assertSame(panel.flies.getModel(), panel.chartFlies.getModel());
            panel.chartMeasure.setSelectedItem(MeasureChartsPanel.SecondarySignal.FRACTIONS);
            assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.measure.getSelectedItem());
            assertFalse(panel.flies.isEnabled());
            assertFalse(panel.chartFlies.isEnabled());
            panel.measure.setSelectedItem(next);
            panel.mirrorNavigationToChart();
            assertSame(next, panel.chartMeasure.getSelectedItem());
            assertTrue(panel.chartFlies.isEnabled());
            panel.scope.setSelectedIndex(2);
            assertEquals(Color.GRAY, dataColor(panel, MeasureChartsPanel.SecondarySignal.AGGREGATED));
            assertFalse(Color.GRAY.equals(dataColor(panel, MeasureChartsPanel.SecondarySignal.FRACTIONS)));
            panel.chartFlies.doClick();
            assertTrue(panel.flies.isSelected());
            panel.closeAllCharts();
        });
    }
    @Test public void secondarySignalsFollowViewRestrictionsInBothSelectors() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
            panel.chartHeader("Signal");
            Object primary = panel.measure.getSelectedItem();
            for (int view = 0; view < 3; view++) {
                panel.scope.setSelectedIndex(view);
                panel.chartMeasure.setSelectedItem(MeasureChartsPanel.SecondarySignal.FRACTIONS);
                assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.measure.getSelectedItem());
                assertFalse(panel.chartFlies.isEnabled());
                panel.chartMeasure.setSelectedItem(MeasureChartsPanel.SecondarySignal.AGGREGATED);
                Object expected = view == 2 ? MeasureChartsPanel.SecondarySignal.FRACTIONS
                        : MeasureChartsPanel.SecondarySignal.AGGREGATED;
                assertEquals(expected, panel.measure.getSelectedItem());
                assertEquals(expected, panel.chartMeasure.getSelectedItem());
            }
            panel.scope.setSelectedIndex(0);
            panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.AGGREGATED);
            panel.chartScope.setSelectedIndex(2);
            assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.measure.getSelectedItem());
            assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.chartMeasure.getSelectedItem());
            panel.scope.setSelectedIndex(1);
            panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.AGGREGATED);
            panel.scope.setSelectedIndex(2);
            assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.chartMeasure.getSelectedItem());
            panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.AGGREGATED);
            assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.measure.getSelectedItem());
            assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.chartMeasure.getSelectedItem());
            panel.measure.setSelectedItem(primary);
            assertSame(primary, panel.chartMeasure.getSelectedItem());
            assertTrue(panel.chartFlies.isEnabled());
            panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.FRACTIONS);
            assertTrue(panel.selectMeasure(SpotMeasurementMethod.FILTER, "thresholded_signal"));
            assertEquals("thresholded_signal", ((Measure) panel.measure.getSelectedItem()).quantity);
            assertTrue(panel.flies.isEnabled());
            panel.closeAllCharts();
        });
    }
    @Test public void saveViewSelectsTheWholeExperimentAndTheAggregatedSignal() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
            panel.chartHeader("Signal");
            panel.scope.setSelectedIndex(2);
            panel.measure.setSelectedItem(MeasureChartsPanel.SecondarySignal.FRACTIONS);
            panel.selectExperimentAggregates();
            assertEquals(0, panel.scope.getSelectedIndex());
            assertEquals(MeasureChartsPanel.SecondarySignal.AGGREGATED, panel.measure.getSelectedItem());
            assertEquals(0, panel.chartScope.getSelectedIndex());
            assertEquals(MeasureChartsPanel.SecondarySignal.AGGREGATED, panel.chartMeasure.getSelectedItem());
            assertFalse(panel.cage.isVisible());
            assertFalse(panel.spotChoice.isVisible());
            assertFalse(panel.chartCage.isVisible());
            assertFalse(panel.chartSpot.isVisible());
            assertFalse(panel.flies.isEnabled());
            assertFalse(panel.chartFlies.isEnabled());
            panel.closeAllCharts();
        });
    }
    private static Spot named(Experiment exp, Sequence sequence, String name, int cageId, String stimulus, String concentration) {
        Spot spot = spot(exp, sequence, name);
        spot.getProperties().setCageID(cageId);
        spot.getProperties().setStimulus(stimulus);
        spot.getProperties().setConcentration(concentration);
        return spot;
    }
    @Test public void experimentChartsFollowCagePositionsAndCanShrinkToTwelveByEight() {
        Dimension screen = new Dimension(1920, 1080);
        assertEquals(new Dimension(124, 104), MeasureChartsPanel.experimentCell(screen));
        assertEquals(MeasureChartsPanel.experimentCell(screen), MeasureChartsPanel.experimentChartSize(30, screen));
        assertEquals(new Dimension(500, 320), MeasureChartsPanel.experimentChartSize(100, screen));
        assertEquals(30, MeasureChartsPanel.percentThatFits(12, 8, 40, screen));
        assertEquals(40, MeasureChartsPanel.percentThatFits(3, 2, 40, screen));
        MeasureChartsPanel.CageChartGrid grid = MeasureChartsPanel.cageGrid(Arrays.asList(
                box(3, 350, 100), box(1, 50, 110), box(2, 200, 90), box(4, 50, 400), box(6, 350, 410)));
        assertEquals(2, grid.rows);
        assertEquals(3, grid.columns);
        assertEquals(1, grid.ids[0][0]);
        assertEquals(2, grid.ids[0][1]);
        assertEquals(3, grid.ids[0][2]);
        assertEquals(4, grid.ids[1][0]);
        assertEquals(-1, grid.ids[1][1]);
        assertEquals(6, grid.ids[1][2]);
        MeasureChartsPanel.CageChartGrid indexed = MeasureChartsPanel.cageGrid(Arrays.asList(
                new MeasureChartsPanel.CageBox(8, 0, 0, 0, 0, 1, 0),
                new MeasureChartsPanel.CageBox(7, 0, 0, 0, 0, 0, 1),
                new MeasureChartsPanel.CageBox(9, 0, 0, 0, 0, 0, 0)));
        assertEquals(9, indexed.ids[0][0]);
        assertEquals(7, indexed.ids[0][1]);
        assertEquals(8, indexed.ids[1][0]);
        MeasureChartsPanel.CageChartGrid plain = MeasureChartsPanel.cageGrid(Arrays.asList(
                new MeasureChartsPanel.CageBox(3, 0, 0, 0, 0, -1, -1),
                new MeasureChartsPanel.CageBox(1, 0, 0, 0, 0, -1, -1),
                new MeasureChartsPanel.CageBox(2, 0, 0, 0, 0, -1, -1)));
        assertEquals(1, plain.ids[0][0]);
        assertEquals(2, plain.ids[0][1]);
        assertEquals(3, plain.ids[1][0]);
        Cage cage = new Cage();
        ROI2DRectangle roi = new ROI2DRectangle(new java.awt.geom.Point2D.Double(10, 20), new java.awt.geom.Point2D.Double(110, 100));
        roi.setName("cage004");
        cage.setCageRoi(roi);
        MeasureChartsPanel.CageBox read = MeasureChartsPanel.boxOf(cage);
        assertEquals(60, read.x, 0.01);
        assertEquals(60, read.y, 0.01);
        assertEquals(100, read.width, 0.01);
        assertEquals(80, read.height, 0.01);
    }
    private static MeasureChartsPanel.CageBox box(int id, double x, double y) {
        return new MeasureChartsPanel.CageBox(id, x, y, 140, 180, -1, -1);
    }
    @Test public void fractionSelectionKeepsTheExperimentCageOrSpotView() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
            panel.scope.setSelectedIndex(1);
            assertTrue(panel.selectMeasure(SpotMeasurementMethod.COLOR, "selected_area"));
            Measure selected = (Measure) panel.measure.getSelectedItem();
            assertEquals(SpotMeasurementMethod.COLOR, selected.method);
            assertEquals("selected_area", selected.quantity);
            assertEquals(1, panel.scope.getSelectedIndex());
            assertTrue(panel.selectMeasure(SpotMeasurementMethod.VERTICAL_LINE, "green_height"));
            selected = (Measure) panel.measure.getSelectedItem();
            assertEquals(SpotMeasurementMethod.VERTICAL_LINE, selected.method);
            assertEquals("green_height", selected.quantity);
            assertEquals(1, panel.scope.getSelectedIndex());
            assertFalse(panel.selectMeasure(SpotMeasurementMethod.FILTER, "not_a_quantity"));
            assertEquals("green_height", ((Measure) panel.measure.getSelectedItem()).quantity);
            panel.closeAllCharts();
        });
    }
    @Test public void measureListIncludesFilterColorAndLineSubsections() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MeasureChartsPanel filters = new MeasureChartsPanel(null, Family.FILTER);
            assertEquals(Family.FILTER, MeasureChartsPanel.familyOf((Measure) filters.measure.getSelectedItem()));
            MeasureChartsPanel colors = new MeasureChartsPanel(null, Family.COLORS);
            assertEquals(SpotMeasurementMethod.COLOR, ((Measure) colors.measure.getSelectedItem()).method);
            MeasureChartsPanel lines = new MeasureChartsPanel(null, Family.LINES);
            assertEquals(SpotMeasurementMethod.VERTICAL_LINE, ((Measure) lines.measure.getSelectedItem()).method);
            boolean sawColor = false, sawLine = false;
            JList<Measure> list = new JList<>();
            for (int i = 0; i < filters.measure.getItemCount(); i++) {
                Object entry = filters.measure.getItemAt(i);
                if (!(entry instanceof Measure)) continue;
                Measure item = (Measure) entry;
                if (item.method == SpotMeasurementMethod.COLOR) sawColor = true;
                if (item.method == SpotMeasurementMethod.VERTICAL_LINE) sawLine = true;
                if (item.method == SpotMeasurementMethod.COLOR && "grey_signal".equals(item.quantity)) {
                    JLabel rendered = (JLabel) filters.measure.getRenderer().getListCellRendererComponent(list, item, i, false, false);
                    assertEquals("Color distance - Color-selected grey signal", rendered.getText());
                }
            }
            assertTrue(sawColor);
            assertTrue(sawLine);
            assertEquals(filters.measure.getItemCount(), colors.measure.getItemCount());
            assertEquals(filters.measure.getItemCount(), lines.measure.getItemCount());
            filters.closeAllCharts();
            colors.closeAllCharts();
            lines.closeAllCharts();
        });
    }
    @Test public void everyMeasurementFamilyShowsTheSelectedSecondaryDescriptionBeforeDisplayingAChart() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (Family family : Family.values()) {
                MeasureChartsPanel panel = new MeasureChartsPanel(null, family);
                for (MeasureChartsPanel.SecondarySignal signal : MeasureChartsPanel.SecondarySignal.values()) {
                    panel.measure.setSelectedItem(signal);
                    String shown = MeasureChartsPanel.wrappedStatusHtml(signal.description);
                    assertTrue(shown.contains("<br>"));
                    for (String line : shown.replace("<html>", "").replace("</html>", "").split("<br>"))
                        assertTrue(line.length() <= 72);
                    List<String> visibleLabels = new ArrayList<>();
                    labels(panel, visibleLabels);
                    assertTrue(showsDescription(visibleLabels, signal.description));
                    panel.displayChartPanels(null);
                    visibleLabels.clear();
                    labels(panel, visibleLabels);
                    assertTrue(showsDescription(visibleLabels, signal.description));
                }
                panel.closeAllCharts();
            }
        });
    }

    @Test public void collectionUiOffersPrimaryAndSecondarySignalsInOneSelector() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (Family family : Family.values()) {
                MeasureChartsPanel panel = new MeasureChartsPanel(null, family);
                assertEquals(3, panel.scope.getItemCount()); assertFalse(panel.flies.isSelected());
                int count = panel.measure.getItemCount();
                assertEquals(MeasureChartsPanel.SecondarySignal.FRACTIONS, panel.measure.getItemAt(count - 2));
                assertEquals(MeasureChartsPanel.SecondarySignal.AGGREGATED, panel.measure.getItemAt(count - 1));
                assertEquals("Fractions", panel.measure.getItemAt(count - 2).toString());
                assertEquals("Aggregated", panel.measure.getItemAt(count - 1).toString());
                assertTrue(panel.measure.getSelectedItem() instanceof Measure);
                for (int i = 0; i < panel.measure.getItemCount(); i++) {
                    Object entry = panel.measure.getItemAt(i);
                    if (!(entry instanceof Measure)) continue;
                    Measure measure = (Measure) entry;
                    assertFalse(measure.flyOnly);
                    assertFalse(measure.quantity.contains("ratio")); assertFalse(measure.quantity.contains("smooth"));
                    assertFalse(measure.quantity.contains("clean"));
                    panel.measure.setSelectedIndex(i);
                    assertTrue(panel.flies.isEnabled());
                }
                List<String> labels = new ArrayList<>(); labels(panel, labels);
                assertFalse(labels.contains("Data"));
                JPanel header = panel.chartHeader("Signal");
                labels(header, labels);
                assertFalse(labels.contains("Data"));
                assertFalse(labels.contains("Relative to baseline maximum")); assertFalse(labels.contains("Cage summaries"));
                assertFalse(labels.contains("Baseline (min)")); panel.closeAllCharts();
            }
        });
    }
    private static boolean hasButton(Container container, String text) {
        for (Component component : container.getComponents())
            if (component instanceof AbstractButton && text.equals(((AbstractButton) component).getText()) && component.isVisible())
                return true;
        return false;
    }
    private static boolean showsDescription(List<String> labels, String description) {
        for (String label : labels) {
            if (label == null)
                continue;
            String plain = label.replace("<html>", "").replace("</html>", "").replace("<br>", " ")
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");
            if (description.equals(plain))
                return true;
        }
        return false;
    }

    private static void labels(Container container, List<String> labels) {
        for (Component component : container.getComponents()) {
            if (component instanceof AbstractButton) labels.add(((AbstractButton) component).getText());
            if (component instanceof JLabel) labels.add(((JLabel) component).getText());
            if (component instanceof JTabbedPane) for (int i = 0; i < ((JTabbedPane) component).getTabCount(); i++) labels.add(((JTabbedPane) component).getTitleAt(i));
            if (component instanceof Container) labels((Container) component, labels);
        }
    }
    @Test public void measuresWithoutSamplesStayListedInGrey() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Experiment exp = new Experiment();
            Spot spot = new Spot();
            spot.getProperties().setCageID(1);
            spot.getProperties().setName("spot_a");
            spot.getMethodMeasurements().put(new plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult(
                    SpotMeasurementMethod.FILTER, new double[] { 0, 60 }, new double[] { 1, 2 }, "pixels",
                    Collections.emptyMap(), Collections.singletonList(
                            new plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity(
                                    "thresholded_signal", "intensity", new double[] { 4, 5 }, new int[] { 0, 0 }))));
            exp.getSpots().getSpotList().add(spot);
            MeasureChartsPanel panel = new MeasureChartsPanel(null, Family.FILTER);
            panel.bindExperiment(exp);
            JList<Measure> list = new JList<>();
            Measure present = null, missing = null;
            for (int i = 0; i < panel.measure.getItemCount(); i++) {
                Object entry = panel.measure.getItemAt(i);
                if (!(entry instanceof Measure)) continue;
                Measure item = (Measure) entry;
                if ("thresholded_signal".equals(item.quantity)) present = item;
                if ("fly_pixel_excluded_signal".equals(item.quantity)) missing = item;
            }
            assertNotNull(present);
            assertNotNull(missing);
            assertFalse(Color.GRAY.equals(foreground(panel, list, present)));
            assertEquals(Color.GRAY, foreground(panel, list, missing));
            assertTrue(MeasureChartsPanel.hasSamples(exp, present));
            assertFalse(MeasureChartsPanel.quantityHasSamples(exp, SpotMeasurementMethod.COLOR, "grey_signal"));
            assertFalse(MeasureChartsPanel.methodHasSamples(exp, SpotMeasurementMethod.COLOR));
            panel.measure.setSelectedItem(present);
            assertFalse(Color.GRAY.equals(dataColor(panel, MeasureChartsPanel.SecondarySignal.FRACTIONS)));
            assertFalse(Color.GRAY.equals(dataColor(panel, MeasureChartsPanel.SecondarySignal.AGGREGATED)));
            panel.measure.setSelectedItem(missing);
            // Secondary results have one common recipe, independent of the primary currently displayed.
            assertFalse(Color.GRAY.equals(dataColor(panel, MeasureChartsPanel.SecondarySignal.FRACTIONS)));
            panel.measure.setSelectedItem(present);
            panel.scope.setSelectedIndex(2);
            assertEquals(Color.GRAY, dataColor(panel, MeasureChartsPanel.SecondarySignal.AGGREGATED));
            assertFalse(Color.GRAY.equals(dataColor(panel, MeasureChartsPanel.SecondarySignal.FRACTIONS)));
            panel.closeAllCharts();
        });
    }
    private static Color foreground(MeasureChartsPanel panel, JList<Measure> list, Measure measure) {
        return panel.measure.getRenderer().getListCellRendererComponent(list, measure, 0, false, false).getForeground();
    }
    private static Color dataColor(MeasureChartsPanel panel, MeasureChartsPanel.SecondarySignal choice) {
        ListCellRenderer<? super Object> renderer = panel.measure.getRenderer();
        return renderer.getListCellRendererComponent(new JList<>(), choice, 0, false, false).getForeground();
    }
    @Test public void allCageSubplotsShareTheWidestTimeAndValueScales() {
        org.jfree.chart.ChartPanel narrow = chart(0, 10, 1, 2, 1);
        org.jfree.chart.ChartPanel wide = chart(5, 40, 4, 20, 8);
        MeasureChartsPanel.lockSharedScales(Arrays.asList(narrow, wide));
        org.jfree.chart.plot.XYPlot left = narrow.getChart().getXYPlot();
        org.jfree.chart.plot.XYPlot right = wide.getChart().getXYPlot();
        assertEquals(left.getDomainAxis().getRange(), right.getDomainAxis().getRange());
        assertEquals(left.getRangeAxis().getRange(), right.getRangeAxis().getRange());
        assertEquals(left.getRangeAxis(1).getRange(), right.getRangeAxis(1).getRange());
        assertTrue(left.getDomainAxis().getLowerBound() <= 0);
        assertTrue(left.getDomainAxis().getUpperBound() >= 40);
        assertTrue(left.getRangeAxis().getLowerBound() <= 0);
        assertTrue(left.getRangeAxis().getUpperBound() >= 20);
        assertTrue(left.getRangeAxis(1).getUpperBound() >= 8);
        assertFalse(left.getDomainAxis().isAutoRange());
        assertFalse(right.getRangeAxis().isAutoRange());
    }
    private static org.jfree.chart.ChartPanel chart(double x0, double x1, double y0, double y1, double flyY) {
        org.jfree.data.xy.XYSeries series = new org.jfree.data.xy.XYSeries("s");
        series.add(x0, y0); series.add(x1, y1);
        org.jfree.chart.axis.NumberAxis time = new org.jfree.chart.axis.NumberAxis("t");
        time.setAutoRangeIncludesZero(false);
        org.jfree.chart.plot.XYPlot plot = new org.jfree.chart.plot.XYPlot(new org.jfree.data.xy.XYSeriesCollection(series),
                time, new org.jfree.chart.axis.NumberAxis("v"), new XYLineAndShapeRenderer());
        org.jfree.data.xy.XYSeries fly = new org.jfree.data.xy.XYSeries("f");
        fly.add(x0, 0); fly.add(x1, flyY);
        plot.setDataset(1, new org.jfree.data.xy.XYSeriesCollection(fly));
        plot.setRangeAxis(1, new org.jfree.chart.axis.NumberAxis("fly"));
        return new org.jfree.chart.ChartPanel(new org.jfree.chart.JFreeChart(plot));
    }
}
