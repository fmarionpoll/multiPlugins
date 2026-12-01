package plugins.fmp.multitools.experiment.spot.fraction;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotPreConsumedSupport;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.*;
import plugins.fmp.multitools.experiment.spot.measurement.*;

public class ReferenceStatusTest {
	@Test public void savedReviewedUndefinedPlaceholderDoesNotBlockANewlyUsableCameraReference() throws Exception {
		Spot spot = gatedCamera(KEY.method, new double[] {37.26445497630332, 36.59146919431279}, new double[] {4, 10}, new int[2], "85");
		Input input = new Input(spot, KEY.method); SpotFractionPlan plan = new SpotFractionPlan(); Key key = KEY.forSpot(input.name);
		plan.references.put(key, SpotFractionCalculator.markReviewed(input, KEY.quantity, null, Collections.singletonMap(input.name, input)));
		plan.review.add(new Review(key, "No usable initial reference"));
		Path directory = folder.newFolder("reviewed-undefined-camera").toPath(); SpotFractionStore.write(directory, plan);
		SpotFractionPlan restored = SpotFractionStore.read(directory);
		assertEquals(ReferenceKind.UNDEFINED, restored.references.get(key).kind); assertTrue(restored.references.get(key).reviewedByUser);
		Row row = SpotFractionCalculator.calculate(Collections.singletonList(input), KEY, restored).get(0);
		assertEquals(ReferenceKind.INITIAL, row.reference.kind); assertEquals(ReferenceStatus.DEFINED, row.referenceStatus);
		assertEquals(37.26445497630332, row.reference.value, 0); assertEquals(0, row.consumed()[0], 0);
		assertFalse(row.reviewedByUser); assertTrue(row.issues.isEmpty()); assertTrue(restored.review.isEmpty());
		SpotFractionStore.write(directory, restored);
		assertEquals(ReferenceKind.INITIAL, SpotFractionStore.read(directory).references.get(key).kind);
	}
	@Test public void retryingUndefinedReferencePreservesItWhenNoUsableCandidateExists() {
		Spot spot = gatedCamera(KEY.method, new double[] {0, 100}, new double[] {4, 10}, new int[2], "85");
		Input input = new Input(spot, KEY.method); SpotFractionPlan plan = new SpotFractionPlan(); Key key = KEY.forSpot(input.name);
		Reference placeholder = SpotFractionCalculator.markReviewed(input, KEY.quantity, null, Collections.singletonMap(input.name, input));
		plan.references.put(key, placeholder);
		Row row = SpotFractionCalculator.calculate(Collections.singletonList(input), KEY, plan).get(0);
		assertSame(placeholder, row.reference); assertEquals(ReferenceKind.UNDEFINED, row.reference.kind);
		assertTrue(row.reviewedByUser); assertFalse(row.issues.isEmpty()); assertTrue(Double.isNaN(row.consumed()[0]));
	}
	@Test public void retryingAnUndefinedPlaceholderDoesNotReplaceExplicitReferencesOrExclusions() {
		Spot spot = gatedCamera(KEY.method, new double[] {37.26445497630332, 36.59146919431279}, new double[] {4, 10}, new int[2], "85");
		Input input = new Input(spot, KEY.method); Key key = KEY.forSpot(input.name);
		for (ReferenceKind kind : new ReferenceKind[] {ReferenceKind.EXPLICIT, ReferenceKind.FAILED_DEPOSIT}) {
			SpotFractionPlan plan = new SpotFractionPlan();
			Reference chosen = SpotFractionCalculator.reference(input, KEY.quantity, kind, 50, 0, "User decision", true,
					Collections.emptyList(), Collections.singletonMap(input.name, input));
			plan.references.put(key, chosen);
			Row row = SpotFractionCalculator.calculate(Collections.singletonList(input), KEY, plan).get(0);
			assertSame(chosen, row.reference); assertTrue(row.reviewedByUser);
		}
	}
	@Test public void cameraReferenceUsesRecordedOccupancyGateInsteadOfRequiringZeroFlyPixels() throws Exception {
		for (SpotMeasurementMethod method : new SpotMeasurementMethod[] {SpotMeasurementMethod.FILTER, SpotMeasurementMethod.COLOR}) {
			Spot spot = gatedCamera(method, new double[] {37.26445497630332, 36.59146919431279, 37.1260663507109},
					new double[] {4, 10, 19}, new int[3], "85");
			Key key = new Key(method, "signal", ""); SpotFractionPlan plan = new SpotFractionPlan();
			Row row = SpotFractionCalculator.calculate(Collections.singletonList(new Input(spot, method)), key, plan).get(0);
			assertEquals(ReferenceStatus.DEFINED, row.referenceStatus); assertTrue(row.issues.isEmpty());
			assertEquals(37.26445497630332, row.reference.value, 0); assertEquals(0, row.consumed()[0], 0);
			assertEquals(1 - 36.59146919431279 / 37.26445497630332, row.consumed()[1], 1e-12);
			assertFalse(row.reviewedByUser);
			Path directory = folder.newFolder(method.name()).toPath(); SpotFractionStore.write(directory, plan);
			Row restored = SpotFractionCalculator.calculate(Collections.singletonList(new Input(spot, method)), key, SpotFractionStore.read(directory)).get(0);
			assertEquals(ReferenceStatus.DEFINED, restored.referenceStatus); assertArrayEquals(row.consumed(), restored.consumed(), 0);
		}
	}
	@Test public void cameraGateBoundaryAndSavedRejectionsStillProtectInitialReferences() {
		for (int[] flags : new int[][] {new int[3], {SpotSampleFlags.OCCLUDED, SpotSampleFlags.OCCLUDED, 0}}) {
			Spot spot = gatedCamera(KEY.method, new double[] {900, 800, 100}, new double[] {90, 85, 84}, flags, "85");
			Row row = calculate(new SpotFractionPlan(), spot);
			assertEquals(ReferenceStatus.ESTIMATED, row.referenceStatus); assertEquals(2, row.reference.timeSeconds, 0);
			assertTrue(Double.isNaN(row.consumed()[0])); assertTrue(Double.isNaN(row.consumed()[1]));
			assertEquals(0, row.consumed()[2], 0);
		}
		Spot rejected = gatedCamera(KEY.method, new double[] {900, 100}, new double[] {4, 5}, new int[] {SpotSampleFlags.MANUALLY_REJECTED, 0}, "85");
		assertEquals(ReferenceStatus.NOT_DEFINED, calculate(new SpotFractionPlan(), rejected).referenceStatus);
		Spot empty = gatedCamera(KEY.method, new double[] {0, 100}, new double[] {4, 5}, new int[2], "85");
		assertNull(calculate(new SpotFractionPlan(), empty).reference);
	}
	@Test public void missingOrInvalidCameraGateDoesNotRelaxTheZeroFlyRule() {
		for (String gate : new String[] {"NaN", "0", "-1", "bad", "Infinity"}) {
			Spot spot = gatedCamera(KEY.method, new double[] {100, 50}, new double[] {4, 10}, new int[2], gate);
			assertEquals(ReferenceStatus.NOT_DEFINED, calculate(new SpotFractionPlan(), spot).referenceStatus);
		}
		Spot unknown = gatedCamera(KEY.method, new double[] {100, 50}, new double[] {Double.NaN, 4}, new int[2], "85");
		assertEquals(ReferenceStatus.NOT_DEFINED, calculate(new SpotFractionPlan(), unknown).referenceStatus);
	}
	private Spot gatedCamera(SpotMeasurementMethod method, double[] raw, double[] fly, int[] flags, String gate) {
		Spot spot = new Spot(); spot.getProperties().setName("camera"); spot.getProperties().setCageID(1);
		double[] times = new double[raw.length]; for (int i = 0; i < times.length; i++) times[i] = i;
		spot.getMethodMeasurements().put(new SpotMethodResult(method, times, fly, "covered_pixels", Collections.singletonMap("minimum_fly_pixels", gate),
				Collections.singletonList(new SpotMeasuredQuantity("signal", "intensity", raw, flags))));
		return spot;
	}
	@Test public void explicitStepAssignsZeroBeforeBoundaryAndOneAfterAcrossMethods() {
		for (SpotMeasurementMethod method : SpotMeasurementMethod.values()) {
			Spot spot = source("A", method, new double[] {999, 999, 999, 999}, new double[] {0, 537, 538, 900},
					new double[] {1, 1, 1, 1}, new int[] {1, 1, 1, 1});
			spot.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(
					plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP,
					26, "frame26.jpg", 538, -1, Double.POSITIVE_INFINITY, false, "Assign step"));
			SpotFractionPlan plan = new SpotFractionPlan(); Key key = new Key(method, "signal", "");
			List<Input> inputs = Collections.singletonList(new Input(spot, method));
			List<Row> rows = SpotFractionCalculator.calculate(inputs, key, plan); Row row = rows.get(0);
			assertArrayEquals(new double[] {0, 0, 1, 1}, row.consumed(), 0);
			assertArrayEquals(new double[] {1, 1, 0, 0}, row.remaining(), 0);
			assertTrue(row.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, row.referenceStatus);
			assertTrue(plan.review.isEmpty()); assertTrue(row.issues.isEmpty());
			SpotFractionAggregation.Group group = SpotFractionAggregation.build(inputs, rows, key, plan).get(0);
			assertArrayEquals(row.consumed(), group.values(SpotFractionAggregation.Measure.SUM_CONSUMED), 0);
			assertArrayEquals(new boolean[] {true, true, true, true}, group.estimatedSamples());
			assertArrayEquals(new double[] {999, 999, 999, 999}, spot.getMethodMeasurements().get(method).getQuantity("signal").getRawValues(), 0);
		}
	}
	@Test public void stepWithoutPrimaryMeasurementsContributesOnTheGroupTimeline() {
		Spot measured = source(new double[] {100, 75, 50}, new double[3], new int[3]);
		Spot hidden = new Spot(); hidden.getProperties().setName("hidden"); hidden.getProperties().setCageID(1);
		hidden.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(
				plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP,
				26, "frame26.jpg", 1.5, -1, Double.POSITIVE_INFINITY, false, ""));
		List<Input> inputs = Arrays.asList(new Input(measured, KEY.method), new Input(hidden, KEY.method));
		SpotFractionPlan plan = new SpotFractionPlan(); List<Row> rows = SpotFractionCalculator.calculate(inputs, KEY, plan);
		SpotFractionAggregation.Group group = SpotFractionAggregation.build(inputs, rows, KEY, plan).get(0);
		assertArrayEquals(new int[] {2, 2, 2}, group.availableSpots());
		assertArrayEquals(new double[] {0, .25, 1.5}, group.values(SpotFractionAggregation.Measure.SUM_CONSUMED), 0);
		assertTrue(plan.review.isEmpty());
	}
	@Test public void noConsumptionWholeRecordingOverridesOcclusionsAcrossEveryMethodWithoutInventingHmax() {
		for (SpotMeasurementMethod method : SpotMeasurementMethod.values()) {
			Spot spot = source("A", method, new double[] {999, 999, 999}, new double[] {0, 20, 100}, new double[] {1, 1, 1}, new int[] {1, 1, 1});
			spot.getProperties().setConsumptionEvent(plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.noConsumptionEntireRecording("Inspected"));
			SpotFractionPlan plan = new SpotFractionPlan(); Key key = new Key(method, "signal", "");
			Row row = SpotFractionCalculator.calculate(Collections.singletonList(new Input(spot, method)), key, plan).get(0);
			assertArrayEquals(new double[3], row.consumed(), 0); assertArrayEquals(new double[] {1, 1, 1}, row.remaining(), 0);
			assertTrue(row.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, row.referenceStatus); assertTrue(plan.review.isEmpty());
			assertArrayEquals(new double[] {999, 999, 999}, spot.getMethodMeasurements().get(method).getQuantity("signal").getRawValues(), 0);
		}
	}
	@Test public void boundedNoConsumptionKeepsUnknownValuesAndRequiredReviewOutsideItsInclusiveScope() {
		Spot spot = source("A", KEY.method, new double[] {999, 999, 999, 999}, new double[] {0, 10, 20, 40}, new double[] {1, 1, 1, 1}, new int[] {1, 1, 1, 1});
		spot.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(
				plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.Kind.NO_CONSUMPTION, 1, "first.jpg", 10, 2, 20, false, "Visible unchanged"));
		SpotFractionPlan plan = new SpotFractionPlan(); Row row = calculate(plan, spot);
		assertArrayEquals(new double[] {Double.NaN, 0, 0, Double.NaN}, row.consumed(), 0); assertFalse(plan.review.isEmpty());
	}
	@Test public void noConsumptionWithoutPrimaryDataContributesOneRemainingOnTheGroupTimeline() {
		Spot measured = source(new double[] {100, 50}, new double[2], new int[2]);
		Spot unchanged = new Spot(); unchanged.getProperties().setName("unchanged"); unchanged.getProperties().setCageID(1);
		unchanged.getProperties().setConsumptionEvent(plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.noConsumptionEntireRecording("Inspected"));
		List<Input> inputs = Arrays.asList(new Input(measured, KEY.method), new Input(unchanged, KEY.method)); SpotFractionPlan plan = new SpotFractionPlan();
		List<Row> rows = SpotFractionCalculator.calculate(inputs, KEY, plan);
		SpotFractionAggregation.Group group = SpotFractionAggregation.build(inputs, rows, KEY, plan).get(0);
		assertArrayEquals(new int[] {2, 2}, group.availableSpots());
		assertArrayEquals(new double[] {0, .5}, group.values(SpotFractionAggregation.Measure.SUM_CONSUMED), 0);
		assertTrue(plan.review.isEmpty());
	}
	@Test public void fullConsumptionBoundaryUsesTimeAcrossMethodsAndKeepsUnknownPrefix() {
		for (SpotMeasurementMethod method : SpotMeasurementMethod.values()) {
			Spot spot = source("A", method, new double[] {999, 999, 999, 999}, new double[] {0, 20, 45, 75},
					new double[] {1, 1, 1, 1}, new int[] {1, 1, 1, 1});
			spot.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 45, true, "Visual inspection"));
			Key key = new Key(method, "signal", ""); SpotFractionPlan plan = new SpotFractionPlan();
			Row row = SpotFractionCalculator.calculate(Collections.singletonList(new Input(spot, method)), key, plan).get(0);
			assertArrayEquals(new double[] {Double.NaN, Double.NaN, 1, 1}, row.consumed(), 0);
			assertEquals(ReferenceStatus.NOT_DEFINED, row.referenceStatus); assertTrue(row.reviewedByUser);
			assertTrue(plan.review.isEmpty()); assertFalse(row.fullyConsumed);
			assertArrayEquals(new double[] {999, 999, 999, 999}, spot.getMethodMeasurements().get(method).getQuantity("signal").getRawValues(), 0);
		}
	}
	@Test public void unacceptedUnknownBeginningStillRequiresReviewButTailIsKnown() {
		Spot spot = source(new double[] {999, 999, 999}, new double[] {1, 1, 1}, new int[] {1, 1, 1});
		spot.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 1.5, false, ""));
		SpotFractionPlan plan = new SpotFractionPlan(); Row row = calculate(plan, spot);
		assertFalse(plan.review.isEmpty()); assertTrue(row.reviewedByUser);
		assertArrayEquals(new double[] {Double.NaN, Double.NaN, 1}, row.consumed(), 0);
	}
	@Test public void consumptionDeclarationRetainsEarlierUsableFractions() {
		Spot spot = source(new double[] {100, 75, 12}, new double[3], new int[3]);
		spot.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 2, true, ""));
		Row row = calculate(new SpotFractionPlan(), spot);
		assertArrayEquals(new double[] {0, .25, 1}, row.consumed(), 0);
		assertEquals(ReferenceStatus.DEFINED, row.referenceStatus);
	}
	@Test public void aggregateUsesDeclaredTailWithoutInventingCoverageForTheBeginning() {
		Spot measured = source(new double[] {100, 75, 50}, new double[3], new int[3]);
		Spot hidden = new Spot(); hidden.getProperties().setName("hidden"); hidden.getProperties().setCageID(1);
		hidden.getProperties().setConsumptionEvent(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 1.5, true, ""));
		List<Input> inputs = Arrays.asList(new Input(measured, KEY.method), new Input(hidden, KEY.method));
		SpotFractionPlan plan = new SpotFractionPlan(); List<Row> rows = SpotFractionCalculator.calculate(inputs, KEY, plan);
		SpotFractionAggregation.Group group = SpotFractionAggregation.build(inputs, rows, KEY, plan).get(0);
		assertArrayEquals(new int[] {1, 1, 2}, group.availableSpots());
		assertArrayEquals(new double[] {Double.NaN, Double.NaN, 1.5}, group.values(SpotFractionAggregation.Measure.SUM_CONSUMED), 0);
		assertTrue(plan.review.isEmpty());
	}
    private static final Key KEY = new Key(SpotMeasurementMethod.FILTER, "signal", "");
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Spot source(String name, SpotMeasurementMethod method, double[] values, double[] times, double[] fly, int[] flags) {
        Spot spot = new Spot(); spot.getProperties().setName(name); spot.getProperties().setCageID(1);
        spot.getMethodMeasurements().put(new SpotMethodResult(method, times, fly, "covered_pixels", Collections.emptyMap(),
                Collections.singletonList(new SpotMeasuredQuantity("signal", "intensity", values, flags))));
        return spot;
    }
    private Spot source(double[] values, double[] fly, int[] flags) {
        double[] times = new double[values.length]; for (int i = 0; i < times.length; i++) times[i] = i;
        return source("A", KEY.method, values, times, fly, flags);
    }
    private Row calculate(SpotFractionPlan plan, Spot spot) {
        return SpotFractionCalculator.calculate(Collections.singletonList(new Input(spot, KEY.method)), KEY, plan).get(0);
    }
    @Test public void automaticClearReferenceIsDefinedButNotUserReviewed() {
        Row row = calculate(new SpotFractionPlan(), source(new double[] {100, 50}, new double[2], new int[2]));
        assertEquals(ReferenceStatus.DEFINED, row.referenceStatus); assertFalse(row.reviewedByUser); assertTrue(row.issues.isEmpty());
    }
    @Test public void exposureTransitionUsesOneClearObservationWithoutATimingOrSamplingThreshold() {
        for (double elapsed : new double[] {.01, 6000}) {
            Spot spot = source("A", KEY.method, new double[] {40, 100}, new double[] {0, elapsed}, new double[] {1, 0}, new int[2]);
            Row row = calculate(new SpotFractionPlan(), spot);
            assertEquals(ReferenceStatus.ESTIMATED, row.referenceStatus); assertFalse(row.reviewedByUser);
            assertEquals(elapsed, row.reference.timeSeconds, 0); assertEquals(100, row.reference.value, 0);
            assertTrue(Double.isNaN(row.remaining()[0])); assertEquals(1, row.remaining()[1], 0);
            assertArrayEquals(new int[2], spot.getMethodMeasurements().get(KEY.method).getQuantity("signal").getAcquisitionFlags());
        }
    }
    @Test public void markingAnEstimateReviewedKeepsItEstimatedAndSurvivesReload() throws Exception {
        Spot spot = source(new double[] {40, 100}, new double[] {1, 0}, new int[2]);
        SpotFractionPlan plan = new SpotFractionPlan(); Row row = calculate(plan, spot);
        plan.references.put(row.key, SpotFractionCalculator.markReviewed(row.input, KEY.quantity, row.reference, Collections.singletonMap("A", row.input)));
        Row reviewed = calculate(plan, spot);
        assertTrue(reviewed.reviewedByUser); assertEquals(ReferenceStatus.ESTIMATED, reviewed.referenceStatus);
        Path directory = folder.getRoot().toPath(); SpotFractionStore.write(directory, plan);
        Row loaded = calculate(SpotFractionStore.read(directory), spot);
        assertTrue(loaded.reviewedByUser); assertEquals(ReferenceStatus.ESTIMATED, loaded.referenceStatus);
    }
    @Test public void missingEvidenceIsRequiredEvenAfterItHasBeenInspected() {
        Spot spot = source(new double[] {900, 100}, new double[] {1, 0}, new int[] {SpotSampleFlags.MISSING_IMAGE, 0});
        SpotFractionPlan plan = new SpotFractionPlan(); Row row = calculate(plan, spot);
        assertEquals(ReferenceStatus.NOT_DEFINED, row.referenceStatus); assertFalse(row.issues.isEmpty());
        plan.references.put(row.key, SpotFractionCalculator.markReviewed(row.input, KEY.quantity, row.reference, Collections.singletonMap("A", row.input)));
        Row inspected = calculate(plan, spot);
        assertTrue(inspected.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, inspected.referenceStatus);
        assertFalse(inspected.issues.isEmpty());
    }
    @Test public void anUndefinedReviewedDecisionCanBeSavedWithoutInventingAMeasurement() throws Exception {
        Spot spot = new Spot(); spot.getProperties().setName("missing");
        Input input = new Input(spot, KEY.method); SpotFractionPlan plan = new SpotFractionPlan();
        plan.references.put(KEY.forSpot("missing"), SpotFractionCalculator.markReviewed(input, KEY.quantity, null, Collections.singletonMap("missing", input)));
        assertTrue(SpotFractionCalculator.calculate(Collections.singletonList(input), KEY, plan).isEmpty());
        Path directory = folder.getRoot().toPath(); SpotFractionStore.write(directory, plan);
        Reference restored = SpotFractionStore.read(directory).references.get(KEY.forSpot("missing"));
        assertTrue(restored.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, restored.status); assertTrue(Double.isNaN(restored.value));
        assertFalse(plan.review.isEmpty());
    }
    @Test public void changedRawValuesOrFlyEvidenceInvalidateUserReview() {
        for (boolean changeFly : new boolean[] {false, true}) {
            Spot original = source(new double[] {100, 50}, new double[2], new int[2]);
            SpotFractionPlan plan = new SpotFractionPlan(); Row row = calculate(plan, original);
            plan.references.put(row.key, SpotFractionCalculator.markReviewed(row.input, KEY.quantity, row.reference, Collections.singletonMap("A", row.input)));
            Spot changed = source(changeFly ? new double[] {100, 50} : new double[] {120, 60}, changeFly ? new double[] {0, 1} : new double[2], new int[2]);
            Row stale = calculate(plan, changed);
            assertFalse(stale.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, stale.referenceStatus); assertFalse(stale.issues.isEmpty());
            assertEquals(100, stale.reference.value, 0);
        }
    }
    @Test public void fullyConsumedTagOverridesAllMethodsAndDoesNotAlterTheirObservations() {
        for (SpotMeasurementMethod method : SpotMeasurementMethod.values()) {
            Spot spot = source("A", method, new double[] {100, Double.NaN, 5}, new double[] {0, 20, 1000},
                    new double[] {1, Double.NaN, 1}, new int[] {1, 2, 1}); spot.setConsumedBeforeRecording(true);
            Key key = new Key(method, "signal", ""); SpotFractionPlan plan = new SpotFractionPlan();
            Row row = SpotFractionCalculator.calculate(Collections.singletonList(new Input(spot, method)), key, plan).get(0);
            assertArrayEquals(new double[] {1, 1, 1}, row.consumed(), 0); assertArrayEquals(new double[3], row.remaining(), 0);
            assertTrue(row.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, row.referenceStatus);
            assertTrue(row.fullyConsumed); assertFalse(row.excluded); assertTrue(plan.review.isEmpty()); assertTrue(row.reference.donors.isEmpty());
            assertArrayEquals(new double[] {100, Double.NaN, 5}, spot.getMethodMeasurements().get(method).getQuantity("signal").getRawValues(), 0);
        }
    }
    @Test public void fullyConsumedWithoutPrimaryDataStillContributesToTheGroupTimeline() {
        Spot measured = source(new double[] {100, 50}, new double[2], new int[2]);
        Spot full = new Spot(); full.getProperties().setName("full"); full.getProperties().setCageID(1); full.setConsumedBeforeRecording(true);
        List<Input> inputs = Arrays.asList(new Input(measured, KEY.method), new Input(full, KEY.method)); SpotFractionPlan plan = new SpotFractionPlan();
        List<Row> rows = SpotFractionCalculator.calculate(inputs, KEY, plan);
        assertEquals(1, rows.size()); assertTrue(plan.review.isEmpty());
        SpotFractionAggregation.Group group = SpotFractionAggregation.build(inputs, rows, KEY, plan).get(0);
        assertArrayEquals(new int[] {2, 2}, group.availableSpots());
        assertArrayEquals(new double[] {1, 1.5}, group.values(SpotFractionAggregation.Measure.SUM_CONSUMED), 0);
        assertTrue(group.estimatedSamples()[0]);
    }
    @Test public void clearingFullyConsumedTagRestoresNormalReferenceCalculation() {
        Spot spot = source(new double[] {100, 50}, new double[2], new int[2]); spot.setConsumedBeforeRecording(true);
        SpotFractionPlan plan = new SpotFractionPlan(); calculate(plan, spot); spot.setConsumedBeforeRecording(false);
        Row row = calculate(plan, spot);
        assertFalse(row.fullyConsumed); assertFalse(row.reviewedByUser); assertEquals(ReferenceStatus.DEFINED, row.referenceStatus);
        assertArrayEquals(new double[] {0, .5}, row.consumed(), 0);
    }
    @Test public void legacyDepletionAlsoHonorsTheTagAtFirstAndMissingSamples() {
        Spot spot = source(new double[] {100, 50}, new double[2], new int[2]); spot.setConsumedBeforeRecording(true);
        assertEquals(1, SpotPreConsumedSupport.computeDepletionValue(spot, null, 0, 100, 100), 0);
        assertEquals(1, SpotPreConsumedSupport.computeDepletionValue(spot, null, 1, Double.NaN, Double.NaN), 0);
    }
    @Test public void olderSettingsRemainReadableWithoutClaimingAutomaticHumanReview() throws Exception {
        Spot spot = source(new double[] {100, 50}, new double[2], new int[2]); SpotFractionPlan plan = new SpotFractionPlan();
        plan.settings.put(KEY, Settings.DEFAULT); calculate(plan, spot);
        Path directory = folder.getRoot().toPath(); SpotFractionStore.write(directory, plan); Path file = directory.resolve(SpotFractionStore.FILENAME);
        Properties p = new Properties(); try (InputStream in = Files.newInputStream(file)) { p.loadFromXML(in); }
        p.setProperty("version", "2"); p.remove("reference.0.status"); p.remove("reference.0.reviewedByUser");
        try (OutputStream out = Files.newOutputStream(file)) { p.storeToXML(out, "Version 2"); }
        Row loaded = calculate(SpotFractionStore.read(directory), spot);
        assertEquals(ReferenceStatus.DEFINED, loaded.referenceStatus); assertFalse(loaded.reviewedByUser); assertTrue(loaded.issues.isEmpty());
    }

    @Test public void inconsistentStoredUsabilityCannotSilentlyBypassRequiredReview() throws Exception {
        Spot spot = source(new double[] {100, 50}, new double[2], new int[2]); SpotFractionPlan plan = new SpotFractionPlan();
        calculate(plan, spot); Path directory = folder.getRoot().toPath(); SpotFractionStore.write(directory, plan);
        Path file = directory.resolve(SpotFractionStore.FILENAME); Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file)) { p.loadFromXML(in); }
        p.setProperty("reference.0.status", "NOT_DEFINED");
        try (OutputStream out = Files.newOutputStream(file)) { p.storeToXML(out, "Invalid status"); }
        byte[] original = Files.readAllBytes(file);
        try { SpotFractionStore.write(directory, plan); fail("Invalid reference status was overwritten"); }
        catch (IOException expected) { assertArrayEquals(original, Files.readAllBytes(file)); }
    }

    @Test public void inspectingAnUnavailableDonorDoesNotDefineTheReferenceOrImmediatelyLoseTheReviewFlag() {
        Spot target = source(new double[] {0, 0}, new double[2], new int[2]);
        Spot donor = source("donor", KEY.method, new double[] {100, 100}, new double[] {0, 1}, new double[2], new int[2]);
        List<Input> initial = Arrays.asList(new Input(target, KEY.method), new Input(donor, KEY.method));
        SpotFractionPlan plan = new SpotFractionPlan(); SpotFractionCalculator.calculate(initial, KEY, plan);
        Map<String, Input> byName = new HashMap<>(); for (Input input : initial) byName.put(input.name, input);
        plan.references.put(KEY.forSpot("A"), SpotFractionCalculator.borrow(initial.get(0), KEY.forSpot("A"),
                Collections.singletonList("donor"), plan, byName, false));
        donor.getMethodMeasurements().put(new SpotMethodResult(KEY.method, new double[] {0, 1}, new double[2], "covered_pixels",
                Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity("another_quantity", "pixels", new double[] {50, 50}, new int[2]))));
        List<Input> changed = Arrays.asList(new Input(target, KEY.method), new Input(donor, KEY.method));
        Row stale = SpotFractionCalculator.calculate(changed, KEY, plan).get(0);
        assertEquals(ReferenceStatus.NOT_DEFINED, stale.referenceStatus); assertFalse(stale.reviewedByUser);
        byName.clear(); for (Input input : changed) byName.put(input.name, input);
        plan.references.put(stale.key, SpotFractionCalculator.markReviewed(stale.input, KEY.quantity, stale.reference, byName));
        Row inspected = SpotFractionCalculator.calculate(changed, KEY, plan).get(0);
        assertTrue(inspected.reviewedByUser); assertEquals(ReferenceStatus.NOT_DEFINED, inspected.referenceStatus);
        assertFalse(inspected.issues.isEmpty());
    }
}
