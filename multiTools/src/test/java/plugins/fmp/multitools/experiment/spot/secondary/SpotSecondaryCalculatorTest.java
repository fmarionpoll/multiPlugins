package plugins.fmp.multitools.experiment.spot.secondary;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

public class SpotSecondaryCalculatorTest {
    static final Source FILTER = SpotSecondaryInputLoader.FILTER, KYMO = SpotSecondaryInputLoader.KYMO;
    static double[] fill(int count, double value) { double[] a = new double[count]; Arrays.fill(a, value); return a; }
    static double[] clock(int count, double step) { double[] a = new double[count]; for (int i = 0; i < count; i++) a[i] = i * step; return a; }
    static Spot spot(String name) {
        Spot spot = new Spot(); spot.getProperties().setName(name); spot.getProperties().setCageID(0);
        spot.getProperties().setStimulus("sucrose"); spot.getProperties().setConcentration("70 mM"); return spot;
    }
    static SpotMethodResult filter(double[] values, int[] flags, double[] fly) {
        Map<String, String> parameters = new HashMap<>(); parameters.put("minimum_fly_pixels", "10"); parameters.put("spot_threshold", "35");
        return new SpotMethodResult(SpotMeasurementMethod.FILTER, clock(values.length, 20), fly, "covered_pixels", parameters,
                Collections.singletonList(new SpotMeasuredQuantity(FILTER.quantity, "intensity", values, flags)));
    }
    static SpotMethodResult blue(double[] values, double[] times, double[] visibility) {
        int[] flags = new int[values.length]; double[] fly = new double[values.length];
        for (int i = 0; i < flags.length; i++) { flags[i] = visibility[i] < .25 ? SpotSampleFlags.OCCLUDED : 0; fly[i] = 1 - visibility[i]; }
        return new SpotMethodResult(SpotMeasurementMethod.VERTICAL_LINE, times, fly, "footprint_occupancy_fraction", Collections.emptyMap(), Arrays.asList(
                new SpotMeasuredQuantity(KYMO.quantity, "color_units", values, flags),
                new SpotMeasuredQuantity("blue_visibility", "fraction", visibility, flags),
                new SpotMeasuredQuantity("new_blue_fraction", "fraction", new double[values.length], new int[values.length])));
    }
    static Input input(String name, SpotMethodResult filter, SpotMethodResult blue) {
        Map<Source, SpotMethodResult> primary = new LinkedHashMap<>(); if (filter != null) primary.put(FILTER, filter); if (blue != null) primary.put(KYMO, blue);
        return new Input(spot(name), primary);
    }
    static Result calculate(Input... inputs) {
        return SpotSecondaryCalculator.calculate(Arrays.asList(inputs), Arrays.asList(FILTER, KYMO), Settings.defaults(), Collections.emptyMap());
    }
    private Input matched(int cage, int flies, double low, int end, boolean dipInFilter) {
        double[] steady = fill(30, 100), dip = steady.clone();
        Arrays.fill(dip, 12, end, low);
        Input original = input("cage" + cage, filter(dipInFilter ? dip : steady, new int[30], new double[30]),
                blue(dipInFilter ? steady : dip, clock(30, 20), fill(30, 1)));
        original.spot.getProperties().setCageID(cage);
        original.spot.getProperties().setCageRow(0);
        original.spot.getProperties().setCageColumn(2);
        return new Input(original.spot, original.primary, flies);
    }

    private Input[] withControls(Input target) {
        Input[] inputs = new Input[6];
        inputs[0] = target;
        for (int i = 1; i <= 5; i++) inputs[i] = matched(i, 0, 70 + 10 * i, 15, false);
        return inputs;
    }

    @Test public void matchedVariationRelaxesOnlyTheAffectedMethodAndMarksInference() {
        Input[] inputs = withControls(matched(10, 1, 70, 15, false));
        Fraction f = calculate(inputs).fractions.get(0);
        assertEquals(Review.OPTIONAL, f.review);
        assertTrue(f.explanation.contains("no-fly"));
        assertEquals(0, f.consumed[13], 0);
        assertTrue((f.flags[13] & SpotSecondaryMeasurements.INFERRED) != 0);
        assertEquals(Review.REQUIRED, calculate(withControls(matched(10, 1, 70, 15, true))).fractions.get(0).review);
        assertEquals(Review.REQUIRED, calculate(withControls(matched(10, 1, 0, 15, false))).fractions.get(0).review);
        assertEquals(Review.REQUIRED, calculate(withControls(matched(10, 1, 70, 30, false))).fractions.get(0).review);
    }

    @Test public void nearbyControlSupportedDipsCannotHideAnEmptyCenterLine() {
        double[] signal = fill(30, 100);
        signal[12] = signal[14] = 70;
        signal[13] = 0;
        Input target = matched(10, 1, 70, 15, false);
        Map<Source, SpotMethodResult> primary = new LinkedHashMap<>(target.primary);
        primary.put(KYMO, blue(signal, clock(30, 20), fill(30, 1)));
        Fraction f = calculate(withControls(new Input(target.spot, primary, 1))).fractions.get(0);
        assertEquals(Review.REQUIRED, f.review);
        assertTrue((f.flags[13] & SpotSecondaryMeasurements.CONFLICT) != 0);
    }

    @Test public void zeroFliesSeparatesOpticalDisagreementFromFeeding() {
        Input target = matched(10, 0, 50, 30, false);
        Result result = calculate(target);
        Fraction f = result.fractions.get(0);
        assertEquals(Review.OPTIONAL, f.review);
        assertTrue(f.explanation.contains("No-fly control"));
        assertArrayEquals(new double[30], f.consumed, 0);
        assertArrayEquals(f.consumed, f.lower, 0);
        assertArrayEquals(f.consumed, f.upper, 0);
        assertArrayEquals(f.consumed, result.aggregates.get(0).consumed, 0);
        assertTrue(Arrays.stream(f.flags).allMatch(flag -> flag == SpotSecondaryMeasurements.INFERRED));
        assertTrue(Arrays.stream(f.sourceMasks).allMatch(mask -> mask == 0));
        assertEquals(Review.RESOLVED, calculate(matched(10, 0, 100, 30, false)).fractions.get(0).review);
        for (int flies : new int[] {1, -1})
            assertEquals(Review.REQUIRED, calculate(new Input(target.spot, target.primary, flies)).fractions.get(0).review);
    }

    @Test public void controlsRespectExplicitObservationsAndReviewDecisions() {
        Input target = matched(10, 0, 100, 30, false);
        Result result = calculate(target);
        Decision decision = new Decision(DecisionKind.CONSUMED_FROM, 100, "Verified", result.descriptor.inputFingerprint);
        Result edited = SpotSecondaryCalculator.calculate(Collections.singletonList(target), Arrays.asList(FILTER, KYMO),
                Settings.defaults(), Collections.singletonMap(target.spot.getName(), decision));
        assertEquals(1, edited.fractions.get(0).consumed[29], 0);
        target.spot.getProperties().setConsumedBeforeRecording(true);
        assertEquals(1, calculate(target).fractions.get(0).consumed[0], 0);
    }

    @Test public void fiveIndependentMatchedControlCagesAreRequiredAndOccupancyChangesFingerprint() {
        Input[] inputs = withControls(matched(10, 1, 70, 15, false));
        String original = calculate(inputs).descriptor.inputFingerprint;
        for (int flies : new int[] {1, -1}) {
            inputs[5] = matched(5, flies, 120, 15, false);
            Result result = calculate(inputs);
            assertFalse(original.equals(result.descriptor.inputFingerprint));
            assertEquals(Review.REQUIRED, result.fractions.get(0).review);
        }
        inputs[5] = matched(5, 0, 120, 15, false);
        inputs[5].spot.getProperties().setCageColumn(1);
        assertEquals(Review.REQUIRED, calculate(inputs).fractions.get(0).review);
        inputs[5].spot.getProperties().setCageColumn(2);
        inputs[5].spot.getProperties().setCageID(4);
        assertEquals(Review.REQUIRED, calculate(inputs).fractions.get(0).review);
    }

    @Test public void clearIntactToEmptyTransitionProducesOneSpotConsumed() {
        double[] a = fill(20, 100); Arrays.fill(a, 10, 20, 0);
        Result result = calculate(input("feeding", filter(a, new int[20], new double[20]), blue(a, clock(20, 20), fill(20, 1))));
        Fraction f = result.fractions.get(0);
        assertEquals(0, f.consumed[9], 0); assertEquals(1, f.consumed[10], 0); assertEquals(1, f.consumed[19], 0);
        assertEquals(Review.RESOLVED, f.review); assertEquals(1, result.aggregates.get(0).consumed[19], 0);
        assertEquals(3, f.sourceMasks[0]);
    }
    @Test public void spatialEvidenceBridgesLongFilterMaskingOnDifferentNativeClocks() {
        double[] a = fill(20, 50); a[0] = 100;
        int[] flags = new int[20]; Arrays.fill(flags, 1, 20, SpotSampleFlags.OCCLUDED);
        double[] fly = fill(20, 20); fly[0] = 0;
        Result result = calculate(input("masked intact", filter(a, flags, fly), blue(fill(7, 100), clock(7, 60), fill(7, .5))));
        Fraction f = result.fractions.get(0);
        assertArrayEquals(new double[f.times.length], f.consumed, 0);
        assertEquals(Review.OPTIONAL, f.review);
        assertTrue(Arrays.stream(f.flags).anyMatch(v -> (v & SpotSecondaryMeasurements.PARTIAL_VISIBILITY) != 0));
    }
    @Test public void anEmptyCenterLineCannotConfirmLossWhileTheFullSpotIsMasked() {
        double[] a = fill(20, 100);
        Arrays.fill(a, 10, 20, 0);
        int[] flags = new int[20];
        Arrays.fill(flags, 10, 20, SpotSampleFlags.OCCLUDED);
        double[] fly = new double[20];
        Arrays.fill(fly, 10, 20, 30);
        Fraction f = calculate(input("masked full spot", filter(a, flags, fly),
                blue(a, clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertEquals(Review.OPTIONAL, f.review);
        assertEquals(0, f.consumed[19], 0);
        assertEquals(SpotSecondaryMeasurements.INFERRED, f.flags[19]);
        assertTrue(f.explanation.contains("requires a clear full-spot measurement"));
    }
    @Test public void aLineOnlyCalculationCanInferFullConsumption() {
        double[] a = fill(20, 100);
        Arrays.fill(a, 10, 20, 0);
        Input input = input("line only", null, blue(a, clock(20, 20), fill(20, 1)));
        Fraction f = SpotSecondaryCalculator.calculate(Collections.singletonList(input),
                Collections.singletonList(KYMO), Settings.defaults(), Collections.emptyMap()).fractions.get(0);
        assertEquals(1, f.consumed[19], 0);
        assertEquals(Review.RESOLVED, f.review);
        assertTrue(f.explanation.contains("inferred from the sampled lines"));
    }
    @Test public void aClearCenterLineAndRemainingFullSpotSignalHaveASpecificReviewReason() {
        double[] center = fill(20, 100), fullSpot = fill(20, 100);
        Arrays.fill(center, 10, 20, 0);
        Arrays.fill(fullSpot, 10, 20, 40);
        Fraction f = calculate(input("off-center remnant", filter(fullSpot, new int[20], new double[20]),
                blue(center, clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertEquals(Review.REQUIRED, f.review);
        assertTrue(Double.isNaN(f.consumed[19]));
        assertTrue(f.explanation.contains("center line looked empty, while the full spot still showed deposit signal"));
    }
    @Test public void repeatedShortCrossingsAreNotFeedingAndDoNotChangePrimaryValues() {
        double[] a = fill(20, 100), fly = new double[20];
        for (int i : new int[] {4, 8, 12, 16}) { a[i] = 20; fly[i] = 3; }
        SpotMethodResult primary = filter(a, new int[20], fly);
        Result result = SpotSecondaryCalculator.calculate(Collections.singletonList(input("crossings", primary, null)),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.emptyMap());
        assertArrayEquals(new double[20], result.fractions.get(0).consumed, 0);
        assertArrayEquals(a, primary.getQuantity(FILTER.quantity).getRawValues(), 0);
    }
    @Test public void consumedStateContinuesAcrossFurtherOcclusions() {
        double[] a = fill(20, 100); Arrays.fill(a, 7, 20, 0);
        int[] flags = new int[20]; double[] fly = new double[20];
        Arrays.fill(flags, 10, 18, SpotSampleFlags.OCCLUDED); Arrays.fill(fly, 10, 18, 30);
        Result r = SpotSecondaryCalculator.calculate(Collections.singletonList(input("consumed", filter(a, flags, fly), null)),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.emptyMap());
        for (int i = 7; i < 20; i++) assertEquals(1, r.fractions.get(0).consumed[i], 0);
    }
    @Test public void initialMaskingBeforeIntactEvidenceIsZeroUnlessExplicitlyKeptUnknown() {
        int[] flags = new int[20];
        Arrays.fill(flags, 0, 2, SpotSampleFlags.OCCLUDED);
        double[] fly = new double[20];
        Arrays.fill(fly, 0, 2, 30);
        double[] signal = fill(20, 100);
        Arrays.fill(signal, 0, 2, 0);
        Input masked = input("masked", filter(signal, flags, fly), null);
        SpotSecondaryCalculator.Prepared prepared = SpotSecondaryCalculator.prepare(
                Collections.singletonList(masked), Collections.singletonList(FILTER), Settings.defaults());
        Result automatic = prepared.result(Collections.emptyMap(), Collections.emptyList());
        Fraction f = automatic.fractions.get(0);
        assertEquals(Review.OPTIONAL, f.review);
        assertArrayEquals(new double[20], f.consumed, 0);
        assertEquals(0, automatic.aggregates.get(0).unresolved[0]);
        String fingerprint = automatic.descriptor.inputFingerprint;
        Fraction accepted = prepared.reviewSpot("masked", new Decision(DecisionKind.ACCEPT, 0, "OK", fingerprint));
        assertEquals(Review.RESOLVED, accepted.review);
        assertArrayEquals(f.consumed, accepted.consumed, 0);
        Fraction kept = prepared.reviewSpot("masked", new Decision(DecisionKind.KEEP_UNKNOWN, 0, "Hidden", fingerprint));
        assertTrue(Double.isNaN(kept.withInterpolatedGaps().consumed[0]));
    }
    @Test public void hiddenTransitionHasBoundsButKnownFinalQuantity() {
        double[] a = fill(20, 100); Arrays.fill(a, 5, 20, 0);
        int[] flags = new int[20]; Arrays.fill(flags, 5, 10, SpotSampleFlags.OCCLUDED);
        double[] fly = new double[20]; Arrays.fill(fly, 5, 10, 30);
        Result r = SpotSecondaryCalculator.calculate(Collections.singletonList(input("hidden transition", filter(a, flags, fly), null)),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.emptyMap());
        Fraction f = r.fractions.get(0); assertTrue(Double.isNaN(f.consumed[7]));
        assertEquals(0, f.lower[7], 0); assertEquals(1, f.upper[7], 0);
        assertEquals(1, f.consumed[19], 0); assertEquals(Review.OPTIONAL, f.review);
        assertEquals(1, r.aggregates.get(0).unresolved[7]); assertTrue(Double.isNaN(r.aggregates.get(0).consumed[7]));
    }
    @Test public void clearConflictRequiresReviewButHiddenEndingCarriesTheLastValue() {
        double[] a = fill(20, 100); Arrays.fill(a, 10, 20, 0);
        Fraction conflict = calculate(input("conflict", filter(a, new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertEquals(Review.REQUIRED, conflict.review); assertTrue(Double.isNaN(conflict.consumed[19]));
        int[] flags = new int[20]; Arrays.fill(flags, 5, 20, 1); double[] fly = new double[20]; Arrays.fill(fly, 5, 20, 20);
        double[] hidden = fill(20, 50); Arrays.fill(hidden, 0, 5, 100);
        Result r = SpotSecondaryCalculator.calculate(Collections.singletonList(input("hidden ending", filter(hidden, flags, fly), null)),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.emptyMap());
        Fraction carried = r.fractions.get(0);
        assertEquals(Review.OPTIONAL, carried.review);
        assertTrue(carried.explanation.contains("Carried forward"));
        for (int i = 5; i < 20; i++) {
            assertEquals(0, carried.consumed[i], 0);
            assertEquals(SpotSecondaryMeasurements.INFERRED, carried.flags[i]);
            assertEquals(carried.sourceMasks[4], carried.sourceMasks[i]);
        }
        assertEquals(0, r.aggregates.get(0).consumed[19], 0);
    }
    @Test public void undefinedEndingUsesTheLastReviewedFractionAndDoesNotMutateTheBaseline() {
        double[] signal = fill(20, 100);
        Arrays.fill(signal, 8, 20, 40);
        Input spot = input("partial", filter(signal, new int[20], new double[20]), null);
        SpotSecondaryCalculator.Prepared prepared = SpotSecondaryCalculator.prepare(
                Collections.singletonList(spot), Collections.singletonList(FILTER), Settings.defaults());
        Result base = prepared.result(Collections.emptyMap(), Collections.emptyList());
        assertEquals(Review.OPTIONAL, base.fractions.get(0).review);
        Decision manual = new Decision(Collections.singletonList(new ManualInterval(160, 200, .4)), "Observed",
                base.descriptor.inputFingerprint);
        Fraction reviewed = prepared.reviewSpot("partial", manual);
        assertEquals(Review.OPTIONAL, reviewed.review);
        assertEquals(SpotSecondaryMeasurements.USER, reviewed.flags[10]);
        assertEquals(SpotSecondaryMeasurements.INFERRED, reviewed.flags[11]);
        assertEquals(.4, reviewed.consumed[19], 0);
        assertEquals(.4, reviewed.lower[19], 0);
        assertEquals(.4, reviewed.upper[19], 0);
        assertEquals(.4, reviewed.withoutInterpolatedGaps().consumed[19], 0);
        assertEquals(0, prepared.reviewSpot("partial", null).consumed[19], 0);
    }
    @Test public void initialAbsenceDoesNotBecomeAReferenceToLaterContamination() {
        double[] a = new double[20]; Arrays.fill(a, 10, 20, 100);
        Result r = SpotSecondaryCalculator.calculate(Collections.singletonList(input("new deposit", filter(a, new int[20], new double[20]), null)),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.emptyMap());
        assertEquals(Review.REQUIRED, r.fractions.get(0).review); assertTrue(Double.isNaN(r.fractions.get(0).consumed[19]));
    }
    @Test public void aggregatesKeepUnknownMembersAndDecisionsRequireUnchangedInputs() {
        Input known = input("known", filter(fill(20, 100), new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1)));
        Input unknown = input("unknown", filter(new double[20], new int[20], new double[20]), blue(new double[20], clock(20, 20), fill(20, 1)));
        Result initial = calculate(known, unknown); Aggregate group = initial.aggregates.get(0);
        assertEquals(2, group.expectedSpots); assertEquals(0, group.subtotal[19], 0); assertEquals(1, group.upper[19], 0);
        assertEquals(1, group.unresolved[19]); assertTrue(Double.isNaN(group.consumed[19]));
        Map<String, Decision> decisions = Collections.singletonMap("unknown", new Decision(DecisionKind.INTACT, 0, "Inspected", initial.descriptor.inputFingerprint));
        Result reviewed = SpotSecondaryCalculator.calculate(Arrays.asList(known, unknown), Arrays.asList(FILTER, KYMO), Settings.defaults(), decisions);
        assertEquals(0, reviewed.aggregates.get(0).consumed[19], 0);
        Input changed = input("known", filter(fill(20, 90), new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1)));
        Result stale = SpotSecondaryCalculator.calculate(Arrays.asList(changed, unknown), Arrays.asList(FILTER, KYMO), Settings.defaults(), decisions);
        assertEquals(Review.REQUIRED, stale.fractions.get(1).review); assertTrue(Double.isNaN(stale.fractions.get(1).consumed[19]));
    }
    @Test public void exactNativeTimesAreRetainedWithoutInventingMatchingFrameIndices() {
        Input in = input("native clocks", filter(fill(8, 100), new int[8], new double[8]), blue(fill(3, 100), new double[] {0, 60, 125}, fill(3, 1)));
        Fraction f = calculate(in).fractions.get(0); int i = Arrays.binarySearch(f.times, 125);
        assertTrue(i >= 0); assertEquals(2, f.sourceMasks[i]); assertEquals(0, f.consumed[i], 0);
    }

    @Test public void confirmingPriorIntervalsKeepsTheExactBoundariesAndAppliesTheRecordedEnding() {
        double[] signal = fill(20, 100);
        SpotSecondaryCalculator.Prepared prepared = SpotSecondaryCalculator.prepare(
                Collections.singletonList(input("spot", filter(signal, new int[20], new double[20]), null)),
                Collections.singletonList(FILTER), Settings.defaults());
        Result base = prepared.result(Collections.emptyMap(), Collections.emptyList());
        double boundary = 200;
        Decision prior = new Decision(Arrays.asList(new ManualInterval(0, Math.nextDown(boundary), 0),
                new ManualInterval(boundary, 380, 1)), "Reviewed intervals", "prior");

        assertEquals(Review.REQUIRED, prepared.reviewSpot("spot", prior).review);
        Decision confirmed = prior.confirmedFor(base.descriptor.inputFingerprint);
        assertSame(prior.intervals.get(0), confirmed.intervals.get(0));
        assertSame(prior.intervals.get(1), confirmed.intervals.get(1));
        assertEquals(prior.reason, confirmed.reason);
        Fraction reviewed = prepared.reviewSpot("spot", confirmed);
        assertEquals(Review.RESOLVED, reviewed.review);
        assertEquals(0, reviewed.consumed[9], 0);
        assertEquals(1, reviewed.consumed[10], 0);
        assertEquals(1, reviewed.consumed[19], 0);
    }
    @Test public void reviewingTheSameSpotAgainStartsFromItsAutomaticFractions() {
        double[] intact = fill(20, 100);
        SpotMethodResult primary = filter(intact, new int[20], new double[20]);
        SpotSecondaryCalculator.Prepared prepared = SpotSecondaryCalculator.prepare(
                Arrays.asList(input("edited", primary, null), input("other", primary, null)),
                Collections.singletonList(FILTER), Settings.defaults());
        Result base = prepared.result(Collections.emptyMap(), Collections.emptyList());
        String fingerprint = base.descriptor.inputFingerprint;
        Decision first = new Decision(Collections.singletonList(new ManualInterval(0, 40, .25)), "first", fingerprint);
        Decision second = new Decision(Collections.singletonList(new ManualInterval(200, 380, .75)), "second", fingerprint);
        Fraction firstPreview = prepared.reviewSpot("edited", first);
        Fraction secondPreview = prepared.reviewSpot("edited", second);
        assertEquals(.25, firstPreview.consumed[0], 0);
        assertEquals(0, firstPreview.consumed[19], 0);
        assertEquals(0, secondPreview.consumed[0], 0);
        assertEquals(.75, secondPreview.consumed[19], 0);
        assertEquals(0, base.fractions.get(0).consumed[19], 0);
        assertSame(base.fractions.get(0), prepared.reviewSpot("edited", null));
        Result applied = prepared.result(Collections.singletonMap("edited", second), Collections.emptyList());
        assertSame(base.fractions.get(1), applied.fractions.get(1));
        assertArrayEquals(secondPreview.sourceMasks, applied.fractions.get(0).sourceMasks);
        assertEquals(.75, applied.aggregates.get(0).consumed[19], 0);
    }

    @Test public void disagreementThenMaskedFrameThenConfirmedLossKeepsTransitionTimingUnknown() {
        double[] full = fill(20, 100), center = full.clone(), fly = new double[20];
        full[8] = 85; center[8] = 74;
        Arrays.fill(full, 9, 20, 0); Arrays.fill(center, 9, 20, 0);
        fly[9] = 77;
        Fraction f = calculate(input("transition", filter(full, new int[20], fly),
                blue(center, clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertEquals(Review.OPTIONAL, f.review);
        assertEquals(0, f.consumed[7], 0);
        assertTrue(Double.isNaN(f.consumed[8]));
        assertEquals(0, f.flags[8] & SpotSecondaryMeasurements.CONFLICT);
        assertTrue(Double.isNaN(f.consumed[9]));
        assertEquals(1, f.consumed[10], 0);
        assertTrue(f.explanation.contains("2.67 min"));
        assertTrue(f.explanation.contains("3.33 min"));
        full[16] = center[16] = 100;
        Fraction reappeared = calculate(input("reappeared", filter(full, new int[20], fly),
                blue(center, clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertEquals(Review.REQUIRED, reappeared.review);
        assertTrue(reappeared.explanation.contains("5.33 min"));
        assertTrue(reappeared.explanation.contains("returned after confirmed loss"));
    }

    @Test public void persistentOrUnconfirmedTransitionDisagreementRemainsRequired() {
        double[] full = fill(20, 100), center = full.clone(), visible = fill(20, 1);
        Arrays.fill(center, 7, 10, 60);
        Arrays.fill(center, 10, 20, 0); Arrays.fill(full, 10, 20, 0);
        Fraction f = calculate(input("persistent", filter(full, new int[20], new double[20]),
                blue(center, clock(20, 20), visible))).fractions.get(0);
        assertEquals(Review.REQUIRED, f.review);
        assertTrue(f.explanation.contains("2.33 min"));
        assertTrue(f.explanation.contains("100.0% (intact)"));
        assertTrue(f.explanation.contains("60.0% (partial)"));
        center[7] = center[8] = 100;
        Arrays.fill(visible, 10, 20, 0);
        Fraction masked = calculate(input("missing confirmation", filter(full, new int[20], new double[20]),
                blue(center, clock(20, 20), visible))).fractions.get(0);
        assertEquals(Review.REQUIRED, masked.review);
        assertTrue((masked.flags[9] & SpotSecondaryMeasurements.CONFLICT) != 0);
    }

    @Test public void briefDisagreementRequiresTheSameSourcesToReconverge() {
        double[] a = fill(20, 100); a[7] = a[8] = 50;
        Fraction f = calculate(input("temporary disagreement", filter(a, new int[20], new double[20]),
                blue(fill(20, 100), clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertArrayEquals(new double[20], f.consumed, 0); assertEquals(Review.OPTIONAL, f.review);
        a[9] = 50;
        Fraction persistent = calculate(input("persistent disagreement", filter(a, new int[20], new double[20]),
                blue(fill(20, 100), clock(20, 20), fill(20, 1)))).fractions.get(0);
        assertEquals(Review.REQUIRED, persistent.review); assertTrue(Double.isNaN(persistent.consumed[8]));
    }
    @Test public void threeInputsAreSupportedAndKeepingUnknownDoesNotEraseKnownSamples() {
        Source third = new Source(SpotMeasurementMethod.FILTER, "fly_pixel_excluded_signal");
        SpotMethodResult camera = filter(fill(20, 100), new int[20], new double[20]);
        SpotMethodResult extra = new SpotMethodResult(SpotMeasurementMethod.FILTER, clock(20, 20), new double[20], "covered_pixels",
                Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity(third.quantity, "intensity", fill(20, 100), new int[20])));
        Map<Source, SpotMethodResult> primary = new LinkedHashMap<>(input("three", camera, blue(fill(20, 100), clock(20, 20), fill(20, 1))).primary);
        primary.put(third, extra);
        Result three = SpotSecondaryCalculator.calculate(Collections.singletonList(new Input(spot("three"), primary)),
                Arrays.asList(FILTER, KYMO, third), Settings.defaults(), Collections.emptyMap());
        assertEquals(7, three.fractions.get(0).sourceMasks[0]);
        double[] a = fill(20, 100), fly = new double[20]; int[] flags = new int[20];
        Arrays.fill(a, 5, 20, 40); Arrays.fill(fly, 5, 20, 30); Arrays.fill(flags, 5, 20, SpotSampleFlags.OCCLUDED);
        Input hidden = input("hidden", filter(a, flags, fly), null);
        List<Source> sources = Collections.singletonList(FILTER);
        Result initial = SpotSecondaryCalculator.calculate(Collections.singletonList(hidden), sources, Settings.defaults(), Collections.emptyMap());
        Result reviewed = SpotSecondaryCalculator.calculate(Collections.singletonList(hidden), sources, Settings.defaults(),
                Collections.singletonMap("hidden", new Decision(DecisionKind.KEEP_UNKNOWN, 0, "Inspected hidden ending", initial.descriptor.inputFingerprint)));
        assertEquals(0, reviewed.fractions.get(0).consumed[0], 0);
        assertTrue(Double.isNaN(reviewed.fractions.get(0).consumed[19]));
        assertEquals(1, reviewed.aggregates.get(0).unresolved[19]);
    }
}
