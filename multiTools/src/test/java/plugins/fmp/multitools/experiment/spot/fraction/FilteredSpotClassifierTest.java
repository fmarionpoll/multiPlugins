package plugins.fmp.multitools.experiment.spot.fraction;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.*;

public class FilteredSpotClassifierTest {
    private static final Key KEY = new Key(SpotMeasurementMethod.FILTER, "thresholded_signal", "");
    private Spot spot(String name, double... values) {
        Spot spot = new Spot(); spot.getProperties().setName(name); spot.getProperties().setCageID(0);
        double[] times = new double[values.length]; for (int i = 0; i < times.length; i++) times[i] = i * 20;
        Map<String, String> parameters = new HashMap<>();
        parameters.put("spot_transform", "S(diffRGB)"); parameters.put("minimum_fly_pixels", "10");
        parameters.put("spot_threshold", "35"); parameters.put("spot_threshold_above", "true");
        spot.getMethodMeasurements().put(new SpotMethodResult(KEY.method, times, new double[values.length], "covered_pixels", parameters,
                Collections.singletonList(new SpotMeasuredQuantity(KEY.quantity, "transform_units_per_ROI_pixel", values, new int[values.length]))));
        return spot;
    }
    private double[] constant(double value) { double[] a = new double[20]; Arrays.fill(a, value); return a; }
    private List<Spot> cohort(Spot target) {
        List<Spot> spots = new ArrayList<>(); spots.add(target);
        for (int i = 0; i < 6; i++) spots.add(spot("peer" + i, constant(100 + i)));
        return spots;
    }
    private List<Input> inputs(List<Spot> spots) {
        List<Input> inputs = new ArrayList<>(); for (Spot spot : spots) inputs.add(new Input(spot, KEY.method)); return inputs;
    }
    private Row calculate(SpotFractionPlan plan, List<Spot> spots) {
        return SpotFractionCalculator.calculate(inputs(spots), KEY, plan).get(0);
    }
    @Test public void stableCurveUsesWholeMedianAndProposalsCanBeOverridden() {
        double[] values = constant(100); values[0] = 150; values[1] = 101; values[19] = 99;
        List<Spot> spots = cohort(spot("target", values)); SpotFractionPlan plan = new SpotFractionPlan();
        Row row = calculate(plan, spots);
        assertEquals(ReferenceKind.AUTOMATIC_MEDIAN, row.reference.kind);
        assertEquals(ReferenceStatus.ESTIMATED, row.referenceStatus);
        assertEquals(100, row.reference.value, 0); assertFalse(row.reviewedByUser);
        assertEquals(.01, row.consumed()[19], 1e-12); assertEquals(-.5, row.consumed()[0], 0);
        plan.references.put(row.key, SpotFractionCalculator.reference(row.input, KEY.quantity, ReferenceKind.EXPLICIT,
                120, 0, "User corrected reference", true, Collections.emptyList(), Collections.singletonMap("target", row.input)));
        row = calculate(plan, spots);
        assertEquals(120, row.reference.value, 0); assertEquals(ReferenceKind.EXPLICIT, row.reference.kind);
        assertTrue(SpotFractionCalculator.canDonate(row.reference));
    }
    @Test public void sustainedFeedingUsesOnlyTheEarlierPlateauAndTotalsUseThoseFractions() {
        double[] values = constant(100); Arrays.fill(values, 10, 20, 2);
        List<Spot> spots = cohort(spot("target", values));
        for (int i = 0; i < 3; i++) spots.add(spot("empty" + i, constant(2)));
        // Explicit user observations resolve empty versus failed deposits for the aggregate.
        for (int i = 7; i < spots.size(); i++) spots.get(i).getProperties().setConsumptionEvent(
                SpotConsumptionEvent.noConsumptionEntireRecording("Known unchanged blank"));
        SpotFractionPlan plan = new SpotFractionPlan(); List<Input> inputs = inputs(spots);
        List<Row> rows = SpotFractionCalculator.calculate(inputs, KEY, plan); Row row = rows.get(0);
        assertEquals(100, row.reference.value, 0); assertEquals(2, row.reference.emptyLevel, 0);
        assertTrue(row.reference.source.contains("feeding detected"));
        assertEquals(0, row.consumed()[9], 0); assertEquals(1, row.consumed()[19], 0);
        assertEquals(1, SpotFractionAggregation.build(inputs, rows, KEY, plan).get(0)
                .values(SpotFractionAggregation.Measure.SUM_CONSUMED)[19], 1e-12);
        Reference reviewed = SpotFractionCalculator.markReviewed(row.input, KEY.quantity, row.reference,
                Collections.singletonMap("target", row.input));
        assertEquals(ReferenceKind.EXPLICIT, reviewed.kind);
        assertEquals(2, reviewed.emptyLevel, 0);
    }
    @Test public void sharedIlluminationDropDoesNotBecomeAFeedingClassification() {
        List<Spot> spots = new ArrayList<>();
        for (int s = 0; s < 7; s++) {
            double[] values = constant(100 + s); for (int i = 10; i < values.length; i++) values[i] *= .7;
            spots.add(spot("spot" + s, values));
        }
        Row row = calculate(new SpotFractionPlan(), spots);
        assertTrue(row.reference.source.contains("intact: whole-curve median"));
        assertEquals(85, row.reference.value, 0);
    }
    @Test public void emptyBeginningNeedsReviewButReversibleLossRetainsAMedianReference() {
        List<Spot> spots = cohort(spot("empty", constant(0)));
        Row row = calculate(new SpotFractionPlan(), spots);
        assertNull(row.reference); assertTrue(row.issues.get(0).contains("failed deposit"));
        assertTrue(Double.isNaN(row.consumed()[19]));
        double[] dip = constant(100); Arrays.fill(dip, 7, 11, 0);
        row = calculate(new SpotFractionPlan(), cohort(spot("dip", dip)));
        assertEquals(ReferenceKind.AUTOMATIC_MEDIAN, row.reference.kind);
        assertEquals(100, row.reference.value, 0);
        assertTrue(row.reference.source.contains("bounded temporary losses"));
        assertTrue(row.issues.isEmpty());
        assertEquals(0, row.consumed()[19], 0);
        assertEquals(0, row.input.result.getQuantity(KEY.quantity).getRawValues()[8], 0);
    }
    @Test public void temporaryLossDoesNotHideFeedingLaterInTheRecording() {
        double[] values = constant(100); Arrays.fill(values, 5, 8, 40); Arrays.fill(values, 14, 20, 2);
        Row row = calculate(new SpotFractionPlan(), cohort(spot("dip then feeding", values)));
        assertEquals(100, row.reference.value, 0);
        assertTrue(row.reference.source.contains("feeding detected"));
        assertTrue(row.reference.source.contains("280.0 s"));
        assertTrue(row.reference.source.contains("bounded temporary losses"));
    }
    @Test public void repeatedOcclusionsWithTwoClearPlateauReturnsDoNotBecomeOneLongLoss() {
        double[] values = constant(100);
        values[5] = 40; Arrays.fill(values, 8, 12, 40); values[14] = 40;
        List<Spot> spots = cohort(spot("repeated occlusions", values));
        for (Spot source : spots) {
            SpotMethodResult original = source.getMethodMeasurements().get(KEY.method);
            double[] times = original.getTimesSeconds();
            for (int i = 0; i < times.length; i++) times[i] = i * 100;
            source.getMethodMeasurements().put(new SpotMethodResult(KEY.method, times, original.getFlyEvidence(),
                    original.getFlyEvidenceUnit(), original.getParameters(), original.getQuantities().values()));
        }
        Row row = calculate(new SpotFractionPlan(), spots);
        assertEquals(100, row.reference.value, 0);
        assertTrue(row.reference.source.contains("intact: whole-curve median"));
        assertTrue(row.reference.source.contains("bounded temporary losses"));
        assertTrue(row.issues.isEmpty());
    }
    @Test public void earlyOrUnresolvedLossStillNeedsReview() {
        double[] early = constant(100); early[0] = 100; Arrays.fill(early, 1, 4, 40);
        Row row = calculate(new SpotFractionPlan(), cohort(spot("early", early)));
        assertNull(row.reference); assertFalse(row.issues.isEmpty());
        double[] tail = constant(100); tail[19] = 40;
        row = calculate(new SpotFractionPlan(), cohort(spot("tail", tail)));
        assertNull(row.reference); assertFalse(row.issues.isEmpty());
    }
    @Test public void occludedOrRejectedSamplesCannotBecomeAnAutomaticPlateau() {
        Spot source = spot("target", constant(100));
        SpotMethodResult original = source.getMethodMeasurements().get(KEY.method);
        double[] values = original.getQuantity(KEY.quantity).getRawValues(); values[0] = 9999; values[1] = 9999;
        int[] flags = new int[values.length]; flags[0] = SpotSampleFlags.OCCLUDED;
        boolean[] manual = new boolean[values.length]; manual[1] = true;
        source.getMethodMeasurements().put(original.withQuantity(new SpotMeasuredQuantity(KEY.quantity, "intensity", values, flags, manual)));
        Row row = calculate(new SpotFractionPlan(), cohort(source));
        assertEquals(100, row.reference.value, 0);
        assertTrue(Double.isNaN(row.consumed()[0])); assertTrue(Double.isNaN(row.consumed()[1]));
    }
    @Test public void proposalsRequireComparablePeersAndNeverOverrideUserDeclarations() {
        Spot source = spot("target", constant(100));
        Row row = calculate(new SpotFractionPlan(), Collections.singletonList(source));
        assertNull(row.reference); assertFalse(row.issues.isEmpty());
        source.getProperties().setConsumptionEvent(SpotConsumptionEvent.noConsumptionEntireRecording("Verified"));
        row = calculate(new SpotFractionPlan(), Collections.singletonList(source));
        assertArrayEquals(new double[20], row.consumed(), 0);
        assertEquals(100, row.reference.value, 0);
    }
    @Test public void visiblePlateauWithMarginInsectPixelsEstablishesReferenceBeforeConsumption() {
        double[] values = constant(100); Arrays.fill(values, 10, 20, 0);
        Spot target = spot("visible before consumption", values);
        SpotMethodResult original = target.getMethodMeasurements().get(KEY.method);
        int[] flags = new int[20]; Arrays.fill(flags, 1, 10, SpotSampleFlags.OCCLUDED);
        double[] fly = new double[20]; Arrays.fill(fly, 1, 10, 20);
        target.getMethodMeasurements().put(new SpotMethodResult(KEY.method, original.getTimesSeconds(), fly,
                original.getFlyEvidenceUnit(), original.getParameters(), Collections.singletonList(
                        new SpotMeasuredQuantity(KEY.quantity, "intensity", values, flags))));
        Row row = calculate(new SpotFractionPlan(), cohort(target));
        assertEquals(ReferenceKind.AUTOMATIC_MEDIAN, row.reference.kind);
        assertEquals(100, row.reference.value, 0);
        assertTrue(row.reference.source.contains("feeding detected"));
        assertEquals(0, row.consumed()[0], 0); assertEquals(0, row.consumed()[9], 0);
        assertEquals(1, row.consumed()[10], 0);
        assertEquals(SpotSampleFlags.OCCLUDED, target.getMethodMeasurements().get(KEY.method).getQuantity(KEY.quantity).getAcquisitionFlags()[9]);
    }
    @Test public void uniformlyBackgroundLikeCageDoesNotEstablishAnIntactDepositPopulation() {
        List<Spot> spots = new ArrayList<>();
        for (int i = 0; i < 7; i++) spots.add(spot("blank" + i, constant(2)));
        Row row = calculate(new SpotFractionPlan(), spots);
        assertNull(row.reference); assertTrue(row.issues.get(0).contains("no distinct intact-signal population"));
    }
}
