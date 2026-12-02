package plugins.fmp.multitools.tools.chart;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
import org.jfree.data.xy.XYSeriesCollection;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.tools.chart.SpotAcquisitionCharts.Measure;
import plugins.fmp.multitools.tools.chart.SpotChartMeasures.Family;

public class SpotAcquisitionChartsTest {
    private Spot declaredSpot(SpotConsumptionEvent.Kind kind) {
        Spot spot = new Spot(); spot.getProperties().setName("verified");
        spot.getProperties().setConsumptionEvent(new SpotConsumptionEvent(kind, 3, "frame3.jpg", 60,
                -1, Double.POSITIVE_INFINITY, false, "Verified by user"));
        spot.getMethodMeasurements().put(new SpotMethodResult(SpotMeasurementMethod.FILTER,
                new double[] {0, 20, 40, 60, 800, 900, 1000, 1100}, new double[] {0, 1, 0, 0, 1, 0, 0, 0},
                "covered_pixels", Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity(
                        "thresholded_signal", "intensity", new double[] {100, 60, 100, 2, 999, 1, 999, .5},
                        new int[] {0, 1, 0, 0, 1, 0, SpotSampleFlags.MISSING_IMAGE, 0}))));
        return spot;
    }
    @Test public void verifiedStepAddsAnIntactPlateauWithoutChangingRawDips() {
        Spot spot = declaredSpot(SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP);
        Measure measure = SpotAcquisitionCharts.measures(Family.FILTER).get(0);
        XYSeriesCollection plateau = SpotAcquisitionCharts.verifiedData(Collections.singletonList(spot), measure, true);
        assertEquals(1, plateau.getSeriesCount());
        assertEquals(100, plateau.getYValue(0, 0), 0); assertEquals(100, plateau.getYValue(0, 1), 0);
        assertEquals(100, plateau.getYValue(0, 2), 0); assertNull(plateau.getY(0, 3));
        assertEquals(60, spot.getMethodMeasurements().get(measure.method).getQuantity(measure.quantity).getRawValues()[1], 0);
        assertNull(SpotAcquisitionCharts.data(Collections.singletonList(spot), measure, false).getY(0, 1));
    }
    @Test public void consumedStateConnectsLongOcclusionsButNotMissingImagesOrEarlierUnknownState() {
        Spot spot = declaredSpot(SpotConsumptionEvent.Kind.FULLY_CONSUMED_FROM);
        Measure measure = SpotAcquisitionCharts.measures(Family.FILTER).get(0);
        assertEquals(0, SpotAcquisitionCharts.verifiedData(Collections.singletonList(spot), measure, true).getSeriesCount());
        XYSeriesCollection joins = SpotAcquisitionCharts.verifiedData(Collections.singletonList(spot), measure, false);
        assertNull(joins.getY(0, 1));
        assertEquals(2, joins.getYValue(0, 3), 0);
        assertEquals(2 - 740.0 / 840, joins.getYValue(0, 4), 1e-12);
        assertEquals(1, joins.getYValue(0, 5), 0); assertNull(joins.getY(0, 6));
        assertEquals(999, spot.getMethodMeasurements().get(measure.method).getQuantity(measure.quantity).getRawValues()[4], 0);
        assertEquals(0, SpotAcquisitionCharts.verifiedData(Collections.singletonList(spot),
                SpotAcquisitionCharts.measures(Family.COLORS).get(0), false).getSeriesCount());
    }
    @Test public void intactOverlayUsesASupportedPlateauRatherThanPartialOverlapOrAnIsolatedPeak() {
        Spot spot = new Spot(); spot.getProperties().setName("intact plateau");
        double[] raw = {150, 55, 54, 56, 55, 100, 101, 99, 100, 60, 59, 0};
        double[] times = new double[raw.length]; for (int i = 0; i < times.length; i++) times[i] = i * 20;
        spot.getProperties().setConsumptionEvent(new SpotConsumptionEvent(SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP,
                11, "frame11.jpg", 220, -1, Double.POSITIVE_INFINITY, false, "Verified"));
        spot.getMethodMeasurements().put(new SpotMethodResult(SpotMeasurementMethod.FILTER, times, new double[raw.length],
                "covered_pixels", Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity(
                        "thresholded_signal", "intensity", raw, new int[raw.length]))));
        Measure measure = SpotAcquisitionCharts.measures(Family.FILTER).get(0);
        XYSeriesCollection estimates = SpotAcquisitionCharts.verifiedData(Collections.singletonList(spot), measure, true);
        assertEquals(100, estimates.getYValue(0, 0), 0); assertEquals(100, estimates.getYValue(0, 10), 0);
        assertNull(estimates.getY(0, 11));
        assertEquals(55, SpotAcquisitionCharts.data(Collections.singletonList(spot), measure, false).getYValue(0, 1), 0);
    }
    @Test public void collectionsOfferOnlyNativeMeasurementsAndMethodSpecificFlyEvidence() {
        Set<SpotMeasurementMethod> flies = EnumSet.noneOf(SpotMeasurementMethod.class);
        for (Family family : Family.values()) for (Measure measure : SpotAcquisitionCharts.measures(family)) {
            if (measure.flyOnly) flies.add(measure.method);
            else {
                assertFalse(measure.quantity.contains("ratio")); assertFalse(measure.quantity.contains("clean"));
                assertFalse(measure.quantity.contains("smooth")); assertFalse(measure.quantity.contains("delta"));
            }
        }
        assertEquals(EnumSet.allOf(SpotMeasurementMethod.class), flies);
    }
    private void primary(Spot spot, SpotMeasurementMethod method, String quantity, double[] flies) {
        spot.getMethodMeasurements().put(new SpotMethodResult(method, new double[] {0, 90, 400}, flies,
                "covered_pixels", Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity(quantity,
                        "intensity", new double[] {100, 999, 50}, new int[] {0, SpotSampleFlags.OCCLUDED, 0}))));
    }
    @Test public void rawUnitsAndNativeTimestampsSurviveWhileOcclusionsStayMissing() {
        Spot spot = new Spot(); spot.getProperties().setName("A");
        primary(spot, SpotMeasurementMethod.FILTER, "thresholded_signal", new double[] {0, 7, Double.NaN});
        Measure measure = SpotAcquisitionCharts.measures(Family.FILTER).get(0);
        XYSeriesCollection data = SpotAcquisitionCharts.data(Collections.singletonList(spot), measure, false);
        assertEquals(100, data.getYValue(0, 0), 0); assertNull(data.getY(0, 1)); assertEquals(50, data.getYValue(0, 2), 0);
        assertEquals(1.5, data.getXValue(0, 1), 0); assertEquals(400.0 / 60, data.getXValue(0, 2), 0);
        XYSeriesCollection flies = SpotAcquisitionCharts.data(Collections.singletonList(spot), measure, true);
        assertEquals(7, flies.getYValue(0, 1), 0); assertNull(flies.getY(0, 2));
    }
    @Test public void colorAndFilterFlyEvidenceNeverShareTheLegacySeries() {
        Spot spot = new Spot(); spot.getProperties().setName("A"); spot.getFlyCoveredPixelCount().setIsPresent(new int[] {999, 999, 999});
        primary(spot, SpotMeasurementMethod.FILTER, "thresholded_signal", new double[] {0, 7, 0});
        primary(spot, SpotMeasurementMethod.COLOR, "grey_signal", new double[] {0, 3, 0});
        assertEquals(7, SpotAcquisitionCharts.data(Collections.singletonList(spot), SpotAcquisitionCharts.measures(Family.FILTER).get(0), true).getYValue(0, 1), 0);
        assertEquals(3, SpotAcquisitionCharts.data(Collections.singletonList(spot), SpotAcquisitionCharts.measures(Family.COLORS).get(0), true).getYValue(0, 1), 0);
    }
    @Test public void processedLegacyValuesCannotMasqueradeAsRawAcquisition() {
        Spot spot = new Spot(); spot.getRoiNormalizedGreySignal().setValues(new double[] {1, .5});
        assertEquals(0, SpotAcquisitionCharts.data(Collections.singletonList(spot), SpotAcquisitionCharts.measures(Family.FILTER).get(0), false).getSeriesCount());
    }
    @Test public void stableFullRoiSignalIsShownWhileInsectEvidenceIsRetained() {
        Spot spot = new Spot(); spot.getProperties().setName("A");
        SpotMethodResult result = new SpotMethodResult(SpotMeasurementMethod.FILTER, new double[] {0, 20, 40, 60, 80},
                new double[] {0, 20, 20, 20, 20}, "covered_pixels", Collections.singletonMap("minimum_fly_pixels", "10"),
                Collections.singletonList(new SpotMeasuredQuantity("thresholded_signal", "intensity",
                        new double[] {100, 98, 99, 97, 40}, new int[] {0, 1, 1, 1, 1})));
        spot.getMethodMeasurements().put(result);
        Measure measure = SpotAcquisitionCharts.measures(Family.FILTER).get(0);
        XYSeriesCollection data = SpotAcquisitionCharts.data(Collections.singletonList(spot), measure, false);
        assertEquals(100, data.getYValue(0, 0), 0); assertEquals(98, data.getYValue(0, 1), 0);
        assertEquals(97, data.getYValue(0, 3), 0); assertNull(data.getY(0, 4));
        assertEquals(20, SpotAcquisitionCharts.data(Collections.singletonList(spot), measure, true).getYValue(0, 1), 0);
        assertEquals(1, result.getQuantity(measure.quantity).getAcquisitionFlags()[1]);
    }
}
