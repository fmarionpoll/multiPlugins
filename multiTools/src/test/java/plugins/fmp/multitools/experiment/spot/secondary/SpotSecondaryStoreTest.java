package plugins.fmp.multitools.experiment.spot.secondary;

import static org.junit.Assert.*;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculatorTest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import org.apache.commons.csv.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

public class SpotSecondaryStoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    @Test public void controlLossIsSavedAsQualityInformationAndZeroFeeding() throws Exception {
        double[] signal = fill(20, 100);
        Arrays.fill(signal, 10, 20, 0);
        Input measured = input("control", filter(signal, new int[20], new double[20]),
                blue(signal, clock(20, 20), fill(20, 1)));
        Result result = calculate(new Input(measured.spot, measured.primary, 0));
        Path directory = folder.getRoot().toPath();
        SpotSecondaryStore.write(directory, result);
        Result loaded = SpotSecondaryStore.read(directory);
        Fraction f = loaded.fractions.get(0);
        assertEquals(Review.CONTROL_ANOMALY, f.review);
        assertTrue(f.explanation.contains("Apparent deposit loss"));
        assertArrayEquals(new double[20], f.consumed, 0);
        assertEquals(0, loaded.aggregates.get(0).consumed[19], 0);
        assertEquals(1, calculate(measured).fractions.get(0).consumed[19], 0);
    }
    @Test public void commonTypesDescriptorsMasksAndDecisionsRoundTripWithoutPrimaryWrites() throws Exception {
        Path directory = folder.getRoot().toPath();
        Path primary = directory.resolve("SpotsPrimaryFilter.csv"), descriptions = directory.resolve("SpotsDescription.csv");
        byte[] original = "primary sentinel".getBytes(StandardCharsets.UTF_8); Files.write(primary, original); Files.write(descriptions, original);
        Input input = input("A,quoted", filter(fill(20, 100), new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1)));
        Result calculated = calculate(input);
        Map<String, Decision> decisions = Collections.singletonMap("A,quoted", new Decision(DecisionKind.INTACT, 0, "Inspected, intact", calculated.descriptor.inputFingerprint));
        Result reviewed = SpotSecondaryCalculator.calculate(Collections.singletonList(input), Arrays.asList(FILTER, KYMO), Settings.defaults(), decisions);
        SpotSecondaryStore.write(directory, reviewed); Result loaded = SpotSecondaryStore.read(directory);
        assertEquals(reviewed.descriptor.inputFingerprint, loaded.descriptor.inputFingerprint);
        assertEquals(reviewed.descriptor.sources, loaded.descriptor.sources);
        assertEquals("Inspected, intact", loaded.decisions.get("A,quoted").reason);
        assertArrayEquals(reviewed.fractions.get(0).sourceMasks, loaded.fractions.get(0).sourceMasks);
        assertArrayEquals(reviewed.aggregates.get(0).consumed, loaded.aggregates.get(0).consumed, 0);
        assertArrayEquals(original, Files.readAllBytes(primary)); assertArrayEquals(original, Files.readAllBytes(descriptions));
        assertFalse(Files.exists(directory.resolve("SpotFractionSettings.xml")));
    }

    @Test public void savedReviewDistinguishesMissingAutomaticAndEditedCalculations() throws Exception {
        Path directory = folder.getRoot().toPath();
        assertNull(SpotSecondaryStore.readSavedReview(directory));
        Result calculated = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), null));
        Map<String, Map<Source, Calibration>> automaticLevels = Collections.singletonMap("A",
                Collections.singletonMap(FILTER, new Calibration(0, 100)));
        SpotSecondaryStore.write(directory, new Result(calculated.descriptor, calculated.fractions,
                Collections.emptyMap(), Collections.emptyList(), automaticLevels));
        SpotSecondaryStore.SavedReview automatic = SpotSecondaryStore.readSavedReview(directory);
        assertEquals(0, automatic.decisions);
        assertEquals(0, automatic.archivedDecisions);

        Decision decision = new Decision(DecisionKind.INTACT, 0, "Inspected\nNo consumption",
                calculated.descriptor.inputFingerprint);
        List<ArchivedDecision> history = Collections.singletonList(new ArchivedDecision("A", decision, Instant.EPOCH, true));
        SpotSecondaryStore.write(directory, new Result(calculated.descriptor, calculated.fractions,
                Collections.singletonMap("A", decision), history, automaticLevels));
        SpotSecondaryStore.SavedReview reviewed = SpotSecondaryStore.readSavedReview(directory);
        assertEquals(1, reviewed.decisions);
        assertEquals(1, reviewed.archivedDecisions);

        SpotSecondaryStore.write(directory, new Result(calculated.descriptor, calculated.fractions,
                Collections.emptyMap(), history, automaticLevels));
        SpotSecondaryStore.SavedReview archivedOnly = SpotSecondaryStore.readSavedReview(directory);
        assertEquals(0, archivedOnly.decisions);
        assertEquals(1, archivedOnly.archivedDecisions);
    }
    @Test public void unknownVersionsAreRejectedAndNotOverwritten() throws Exception {
        Path directory = folder.getRoot().toPath(); Result result = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1))));
        SpotSecondaryStore.write(directory, result); Path file = directory.resolve(SpotSecondaryStore.FILENAME);
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        Files.write(file, text.replace("SPOT_SECONDARY_MEASUREMENTS,3", "SPOT_SECONDARY_MEASUREMENTS,99").getBytes(StandardCharsets.UTF_8));
        byte[] future = Files.readAllBytes(file);
        try { SpotSecondaryStore.write(directory, result); fail("Future formats must not be overwritten"); } catch (java.io.IOException expected) { }
        assertArrayEquals(future, Files.readAllBytes(file));
    }

    @Test public void changedOrMissingPrimaryEvidenceReportsRecalculationAndKeepsThePreviousSave() throws Exception {
        Path directory = folder.getRoot().toPath();
        Path primary = directory.resolve("SpotsDescription.csv");
        byte[] original = "original evidence".getBytes(StandardCharsets.UTF_8);
        Files.write(primary, original);
        StringBuilder hash = new StringBuilder();
        for (byte value : MessageDigest.getInstance("SHA-256").digest(original))
            hash.append(String.format(Locale.ROOT, "%02x", value & 255));
        Result calculated = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), null));
        Descriptor old = calculated.descriptor;
        Descriptor descriptor = new Descriptor(old.id, old.policy, old.inputFingerprint, old.sources, old.settings,
                Collections.singletonMap(primary.toString(), hash.toString()));
        Result snapshot = new Result(descriptor, calculated.fractions, calculated.decisions);
        SpotSecondaryStore.write(directory, snapshot);
        Path saved = directory.resolve(SpotSecondaryStore.FILENAME);
        byte[] previousSave = Files.readAllBytes(saved);

        Files.write(primary, "changed evidence".getBytes(StandardCharsets.UTF_8));
        assertSaveRequiresRecalculation(directory, snapshot, primary);
        assertArrayEquals(previousSave, Files.readAllBytes(saved));
        Files.delete(primary);
        assertSaveRequiresRecalculation(directory, snapshot, primary);
        assertArrayEquals(previousSave, Files.readAllBytes(saved));
    }

    private static void assertSaveRequiresRecalculation(Path directory, Result snapshot, Path primary) throws Exception {
        try {
            SpotSecondaryStore.write(directory, snapshot);
            fail("Stale evidence must block saving");
        } catch (SpotSecondaryStore.PrimaryEvidenceChangedException expected) {
            assertTrue(expected.getMessage().contains(primary.toString()));
        }
    }

    @Test public void legacySnapshotsStillValidateAggregatesAndUpgradeOnSave() throws Exception {
        Path directory = folder.getRoot().toPath();
        Result result = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), null));
        Path file = directory.resolve(SpotSecondaryStore.FILENAME);
        String legacy = legacySnapshot(result);
        Files.write(file, legacy.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, SpotSecondaryStore.readSavedReview(directory).decisions);
        Result restored = SpotSecondaryStore.read(directory);
        assertFractionEquals(result.fractions.get(0), restored.fractions.get(0));
        assertTrue(restored.calibrations.isEmpty());
        int aggregate = legacy.indexOf("AGGREGATE,");
        String changed = legacy.substring(0, aggregate) + legacy.substring(aggregate).replaceFirst("SUBTOTAL,0.0", "SUBTOTAL,1.0");
        assertFalse(legacy.equals(changed));
        Files.write(file, changed.getBytes(StandardCharsets.UTF_8));
        try { SpotSecondaryStore.read(directory); fail("Legacy aggregate tampering must be rejected"); } catch (java.io.IOException expected) { }
        try { SpotSecondaryStore.write(directory, result); fail("Malformed snapshots must not be overwritten"); } catch (java.io.IOException expected) { }
        assertEquals(changed, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        Files.write(file, legacy.getBytes(StandardCharsets.UTF_8));
        SpotSecondaryStore.write(directory, restored);
        assertTrue(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).startsWith("SPOT_SECONDARY_MEASUREMENTS,3"));
        assertFractionEquals(result.fractions.get(0), SpotSecondaryStore.read(directory).fractions.get(0));
    }

    @Test public void compactRunsPreserveUnknownsBoundsFlagsSourcesAndDistinctTimelines() throws Exception {
        Path directory = folder.getRoot().toPath();
        Descriptor descriptor = new Descriptor("active", SpotSecondaryMeasurements.POLICY, "inputs",
                Arrays.asList(FILTER, KYMO), Settings.defaults());
        List<Fraction> fractions = Arrays.asList(
                new Fraction("A", 1, "food", "1", "active", Review.REQUIRED, false, "Mixed evidence",
                        new double[] {0, 10, 20, 30, 40, 50, 60},
                        new double[] {0, 0, Double.NaN, Double.NaN, .3, .3, 1},
                        new double[] {0, 0, 0, .1, .3, .3, 1}, new double[] {0, 0, 1, .9, .3, .3, 1},
                        new int[] {1, 2, 8, 24, 4, 4, 4}, new long[] {1, 2, 3, 3, 0, 0, 0}),
                new Fraction("B", 1, "food", "1", "active", Review.RESOLVED, false, "Another clock",
                        new double[] {5, 25}, new double[] {0, 1}, new double[] {0, 1}, new double[] {0, 1},
                        new int[] {1, 1}, new long[] {1, 1}));
        Result result = new Result(descriptor, fractions, Collections.emptyMap());
        SpotSecondaryStore.write(directory, result);
        Result restored = SpotSecondaryStore.read(directory);
        for (int i = 0; i < fractions.size(); i++) assertFractionEquals(fractions.get(i), restored.fractions.get(i));
        Aggregate expected = result.aggregates.get(0), actual = restored.aggregates.get(0);
        assertArrayEquals(expected.times, actual.times, 0);
        assertArrayEquals(expected.consumed, actual.consumed, 0);
        assertArrayEquals(expected.subtotal, actual.subtotal, 0);
        assertArrayEquals(expected.lower, actual.lower, 0);
        assertArrayEquals(expected.upper, actual.upper, 0);
        assertArrayEquals(expected.unresolved, actual.unresolved);
        String text = new String(Files.readAllBytes(directory.resolve(SpotSecondaryStore.FILENAME)), StandardCharsets.UTF_8);
        assertTrue(text.contains("RUN,4,5,0.3,0.3,0.3,4,0"));
        assertFalse(text.contains("AGGREGATE,"));
    }

    @Test public void readsLegacyGapsAndSavesElapsedTimeEstimatesWithTheirBounds() throws Exception {
        Path directory = folder.getRoot().toPath();
        Path file = directory.resolve(SpotSecondaryStore.FILENAME);
        Descriptor descriptor = new Descriptor("active", SpotSecondaryMeasurements.POLICY, "inputs",
                Collections.singletonList(FILTER), Settings.defaults());
        Fraction original = new Fraction("A", 1, "food", "1", "active", Review.OPTIONAL, false, "Masked",
                new double[] {0, 10, 15, 30, 40, 50, 60, 70},
                new double[] {Double.NaN, 0, Double.NaN, .8, Double.NaN, Double.NaN, 1, Double.NaN},
                new double[] {0, 0, 0, .8, 0, 0, 1, 0}, new double[] {1, 0, 1, .8, 1, 1, 1, 1},
                new int[] {8, 1, 8, 1, 12, 8, 1, 8}, new long[] {0, 1, 0, 1, 0, 0, 1, 0});
        Result result = new Result(descriptor, Collections.singletonList(original), Collections.emptyMap());
        Files.write(file, legacySnapshot(result).getBytes(StandardCharsets.UTF_8));

        Result restored = SpotSecondaryStore.read(directory);
        Fraction fraction = restored.fractions.get(0);
        assertArrayEquals(new double[] {0, 0, .2, .8, Double.NaN, Double.NaN, 1, Double.NaN},
                fraction.consumed, 0);
        assertEquals(SpotSecondaryMeasurements.INFERRED, fraction.flags[0]);
        assertEquals(1, fraction.sourceMasks[0]);
        assertEquals(SpotSecondaryMeasurements.UNKNOWN | SpotSecondaryMeasurements.INTERPOLATED, fraction.flags[2]);
        assertEquals(0, fraction.sourceMasks[2]);
        assertArrayEquals(original.lower, fraction.lower, 0);
        assertArrayEquals(new double[] {0, 0, 1, .8, 1, 1, 1, 1}, fraction.upper, 0);
        Aggregate aggregate = restored.aggregates.get(0);
        assertEquals(0, aggregate.consumed[0], 0);
        assertEquals(0, aggregate.unresolved[0]);
        assertEquals(.2, aggregate.consumed[2], 0);
        assertEquals(0, aggregate.subtotal[2], 0);
        assertEquals(1, aggregate.unresolved[2]);

        SpotSecondaryStore.write(directory, result);
        String saved = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        String estimatedRun = "RUN,2,2,0.2,0.0,1.0,72,0";
        assertTrue(saved.contains(estimatedRun));
        Fraction roundTrip = SpotSecondaryStore.read(directory).fractions.get(0);
        assertFractionEquals(fraction, roundTrip);
        assertFractionEquals(original.withInitialIntactState(), roundTrip.withoutInterpolatedGaps());
        assertEquals(0, roundTrip.withoutInterpolatedGaps().consumed[0], 0);
        assertTrue(Double.isNaN(original.consumed[0]));
        assertTrue(Double.isNaN(original.consumed[2]));

        String compactV2 = saved.replace("SPOT_SECONDARY_MEASUREMENTS,3", "SPOT_SECONDARY_MEASUREMENTS,2")
                .replace(estimatedRun, "RUN,2,2,0.2,0.0,1.0,2,1");
        Files.write(file, compactV2.getBytes(StandardCharsets.UTF_8));
        Fraction restoredV2 = SpotSecondaryStore.read(directory).fractions.get(0);
        assertEquals(.2, restoredV2.consumed[2], 0);
        assertTrue(Double.isNaN(restoredV2.withoutInterpolatedGaps().consumed[2]));
    }

    @Test public void sharedTimelineAndLongPlateausUseSubstantiallyLessStorage() throws Exception {
        Path directory = folder.getRoot().toPath();
        Result base = calculate(input("A", filter(fill(1000, 100), new int[1000], new double[1000]), null));
        Fraction original = base.fractions.get(0);
        List<Fraction> fractions = new ArrayList<>();
        for (int i = 0; i < 432; i++) fractions.add(new Fraction("spot" + i, i / 9, "food", "1", original.descriptorId,
                original.review, original.excluded, "", original.times, original.consumed, original.lower, original.upper,
                original.flags, original.sourceMasks));
        Result result = new Result(base.descriptor, fractions, Collections.emptyMap());
        SpotSecondaryStore.write(directory, result);
        String compact = new String(Files.readAllBytes(directory.resolve(SpotSecondaryStore.FILENAME)), StandardCharsets.UTF_8);
        assertEquals(1, compact.split("(?m)^TIMELINE,", -1).length - 1);
        assertTrue(compact.length() < legacySnapshot(result).length() / 10);
        Result restored = SpotSecondaryStore.read(directory);
        assertEquals(432, restored.fractions.size());
        assertFractionEquals(fractions.get(431), restored.fractions.get(431));
    }

    @Test public void malformedRunsAndTimelinesAreRejectedWithoutOverwriting() throws Exception {
        Path directory = folder.getRoot().toPath();
        Result result = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), null));
        SpotSecondaryStore.write(directory, result);
        Path file = directory.resolve(SpotSecondaryStore.FILENAME);
        String valid = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        for (String invalid : Arrays.asList(
                valid.replaceFirst("RUN,0,", "RUN,1,"),
                valid.replaceFirst("RUN,0,19,", "RUN,0,18,"),
                valid.replaceFirst("RUN,0,19,", "RUN,0,20,"),
                valid.replace("TIMELINE_REF,0", "TIMELINE_REF,9"),
                valid.replaceFirst("(?m)^RUN,[^\\r\\n]*\\r?\\n", ""),
                valid.replaceFirst("(?m)^(RUN,[^\\r\\n]*)", "$1\n$1"),
                valid.replace("TIMELINE,0,0.0,20.0", "TIMELINE,0,20.0,0.0"))) {
            assertFalse(valid.equals(invalid));
            Files.write(file, invalid.getBytes(StandardCharsets.UTF_8));
            try { SpotSecondaryStore.read(directory); fail("Malformed compact data must be rejected"); } catch (java.io.IOException expected) { }
            try { SpotSecondaryStore.write(directory, result); fail("Malformed compact data must not be overwritten"); } catch (java.io.IOException expected) { }
            assertEquals(invalid, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        }
    }

    @Test public void calibrationsRoundTripPerSpotAndMeasurementAndAreCopiedIntoSnapshot() throws Exception {
        Path directory = folder.getRoot().toPath();
        Result baseline = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), null));
        Fraction a = baseline.fractions.get(0);
        Fraction b = new Fraction("B", a.cage, a.stimulus, a.concentration, a.descriptorId, a.review, a.excluded,
                a.explanation, a.times, a.consumed, a.lower, a.upper, a.flags, a.sourceMasks);
        Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
        Map<Source, Calibration> levels = new LinkedHashMap<>();
        levels.put(FILTER, new Calibration(0, 120)); levels.put(KYMO, new Calibration(5, 80));
        calibrations.put("A", levels);
        calibrations.put("B", Collections.singletonMap(FILTER, new Calibration(-2, 200)));
        Result snapshot = new Result(baseline.descriptor, Arrays.asList(a, b), baseline.decisions,
                baseline.decisionHistory, calibrations);
        levels.clear(); calibrations.clear();
        SpotSecondaryStore.write(directory, snapshot);
        Result restored = SpotSecondaryStore.read(directory);
        assertEquals(120, restored.calibrations.get("A").get(FILTER).hmax, 0);
        assertEquals(5, restored.calibrations.get("A").get(KYMO).hmin, 0);
        assertEquals(80, restored.calibrations.get("A").get(KYMO).hmax, 0);
        assertEquals(-2, restored.calibrations.get("B").get(FILTER).hmin, 0);
        assertEquals(200, restored.calibrations.get("B").get(FILTER).hmax, 0);
    }

    private static void assertFractionEquals(Fraction expected, Fraction actual) {
        assertEquals(expected.spot, actual.spot);
        assertArrayEquals(expected.times, actual.times, 0);
        assertArrayEquals(expected.consumed, actual.consumed, 0);
        assertArrayEquals(expected.lower, actual.lower, 0);
        assertArrayEquals(expected.upper, actual.upper, 0);
        assertArrayEquals(expected.flags, actual.flags);
        assertArrayEquals(expected.sourceMasks, actual.sourceMasks);
    }

    /** Independent version-1 fixture writer: no decisions or external artifacts in these fixtures. */
    private static String legacySnapshot(Result result) throws Exception {
        java.io.StringWriter writer = new java.io.StringWriter();
        try (CSVPrinter out = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            Descriptor d = result.descriptor;
            out.printRecord("SPOT_SECONDARY_MEASUREMENTS", "1");
            out.printRecord("DESCRIPTOR", d.id, d.policy, d.inputFingerprint, d.settings.intactRatio, d.settings.emptyRatio, d.settings.confirmations);
            for (Source source : d.sources) out.printRecord("INPUT", source.id());
            out.printRecord("END_DESCRIPTOR");
            for (Fraction f : result.fractions) {
                out.printRecord("FRACTION", f.spot, f.cage, f.stimulus, f.concentration, f.descriptorId, f.review, f.excluded, f.explanation);
                legacyArray(out, "TIMES", f.times); legacyArray(out, "CONSUMED", f.consumed);
                legacyArray(out, "LOWER", f.lower); legacyArray(out, "UPPER", f.upper);
                List<Object> flags = new ArrayList<>(); flags.add("FLAGS"); for (int v : f.flags) flags.add(v); out.printRecord(flags);
                List<Object> masks = new ArrayList<>(); masks.add("SOURCES"); for (long v : f.sourceMasks) masks.add(v); out.printRecord(masks);
                out.printRecord("END_FRACTION");
            }
            for (Aggregate a : result.aggregates) {
                out.printRecord("AGGREGATE", a.cage, a.stimulus, a.concentration, "sum_of_consumed_fractions", "spot_equivalents");
                List<Object> members = new ArrayList<>(); members.add("MEMBERS"); members.addAll(a.members); out.printRecord(members);
                legacyArray(out, "TIMES", a.times); legacyArray(out, "CONSUMED", a.consumed); legacyArray(out, "SUBTOTAL", a.subtotal);
                legacyArray(out, "LOWER", a.lower); legacyArray(out, "UPPER", a.upper);
                List<Object> unknown = new ArrayList<>(); unknown.add("UNRESOLVED"); for (int v : a.unresolved) unknown.add(v); out.printRecord(unknown);
                out.printRecord("END_AGGREGATE");
            }
            out.printRecord("END_FILE");
        }
        return writer.toString();
    }

    private static void legacyArray(CSVPrinter out, String key, double[] values) throws Exception {
        List<Object> row = new ArrayList<>(); row.add(key); for (double value : values) row.add(value); out.printRecord(row);
    }
    @Test public void manualPlateauRoundTripsAndOnlyAffectsTheSelectedInterval() throws Exception {
        Path directory = folder.getRoot().toPath();
        Input input = input("remnant", filter(fill(20, 100), new int[20], new double[20]), null);
        List<Source> sources = Collections.singletonList(FILTER);
        List<Input> inputs = Collections.singletonList(input);
        Result baseline = SpotSecondaryCalculator.calculate(inputs, sources, Settings.defaults(), Collections.emptyMap());
        Decision decision = new Decision(DecisionKind.MANUAL_PLATEAU, 100, "Visible blue remnant",
                baseline.descriptor.inputFingerprint, .1, 200);
        Result reviewed = SpotSecondaryCalculator.calculate(inputs, sources, Settings.defaults(),
                Collections.singletonMap("remnant", decision));
        SpotSecondaryStore.write(directory, reviewed);
        Result loaded = SpotSecondaryStore.read(directory);
        Decision saved = loaded.decisions.get("remnant");
        assertEquals(.1, saved.remainingFraction, 0);
        assertEquals(100, saved.timeSeconds, 0);
        assertEquals(200, saved.endTimeSeconds, 0);
        assertEquals("Visible blue remnant", saved.reason);
        Fraction fraction = loaded.fractions.get(0);
        assertEquals(0, fraction.consumed[4], 0);
        assertEquals(.9, fraction.consumed[5], 0);
        assertEquals(.9, fraction.consumed[10], 0);
        assertEquals(0, fraction.consumed[11], 0);
        assertEquals(SpotSecondaryMeasurements.USER, fraction.flags[5]);
        assertEquals(.9, loaded.aggregates.get(0).consumed[10], 0);
    }
    @Test public void manualIntervalsPreserveGapsAndRoundTripInCurrentAndArchivedDecisions() throws Exception {
        Path directory = folder.getRoot().toPath();
        double[] a = fill(20, 100);
        Arrays.fill(a, 5, 20, 40);
        Input input = input("A", filter(a, new int[20], new double[20]), null);
        List<Input> inputs = Collections.singletonList(input);
        List<Source> sources = Collections.singletonList(FILTER);
        Result baseline = SpotSecondaryCalculator.calculate(inputs, sources, Settings.defaults(), Collections.emptyMap());
        Decision intervals = new Decision(Arrays.asList(new ManualInterval(100, 140, .2),
                new ManualInterval(220, 380, .8)), "Two observed plateaus", baseline.descriptor.inputFingerprint);
        Result edited = SpotSecondaryCalculator.calculate(inputs, sources, Settings.defaults(),
                Collections.singletonMap("A", intervals),
                Collections.singletonList(new ArchivedDecision("A", intervals, Instant.EPOCH, false)));
        SpotSecondaryStore.write(directory, edited);
        Result restored = SpotSecondaryStore.read(directory);
        assertEquals(.2, restored.fractions.get(0).consumed[7], 0);
        assertTrue(Double.isNaN(restored.fractions.get(0).consumed[8]));
        assertEquals(.8, restored.aggregates.get(0).consumed[19], 0);
        assertEquals(2, restored.decisions.get("A").intervals.size());
        assertEquals(220, restored.decisionHistory.get(0).decision.intervals.get(1).start, 0);
    }

    @Test public void currentAndArchivedDecisionsRoundTripSeparately() throws Exception {
        Path directory = folder.getRoot().toPath();
        Input input = input("A", filter(fill(20, 100), new int[20], new double[20]), null);
        Result baseline = SpotSecondaryCalculator.calculate(Collections.singletonList(input),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.emptyMap());
        String fingerprint = baseline.descriptor.inputFingerprint;
        Decision current = new Decision(DecisionKind.INTACT, 0, "Inspected intact", fingerprint);
        Decision previous = new Decision(DecisionKind.MANUAL_PLATEAU, 100, "Previous estimate", fingerprint, .1, 200);
        Instant archivedAt = Instant.parse("2026-12-03T10:00:00Z");
        Result reviewed = SpotSecondaryCalculator.calculate(Collections.singletonList(input),
                Collections.singletonList(FILTER), Settings.defaults(), Collections.singletonMap("A", current),
                Arrays.asList(new ArchivedDecision("A", previous, archivedAt, false),
                        new ArchivedDecision("Removed spot", current, archivedAt, true)));
        SpotSecondaryStore.write(directory, reviewed);
        Result loaded = SpotSecondaryStore.read(directory);
        assertEquals(DecisionKind.INTACT, loaded.decisions.get("A").kind);
        assertEquals(2, loaded.decisionHistory.size());
        assertEquals("Previous estimate", loaded.decisionHistory.get(0).decision.reason);
        assertEquals(.1, loaded.decisionHistory.get(0).decision.remainingFraction, 0);
        assertEquals(archivedAt, loaded.decisionHistory.get(0).archivedAt);
        assertTrue(loaded.decisionHistory.get(1).removed);
        assertEquals(0, loaded.fractions.get(0).consumed[5], 0);
    }
    @Test public void changedPrimaryArtifactsPreventSavingAnOutdatedCalculation() throws Exception {
        Path directory = folder.getRoot().toPath(), primary = directory.resolve("primary.csv");
        Files.write(primary, new byte[] {1, 2, 3});
        java.security.MessageDigest hash = java.security.MessageDigest.getInstance("SHA-256");
        StringBuilder digest = new StringBuilder();
        for (byte b : hash.digest(Files.readAllBytes(primary))) digest.append(String.format(Locale.ROOT, "%02x", b & 255));
        Result calculated = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1))));
        Descriptor old = calculated.descriptor;
        Result guarded = new Result(new Descriptor(old.id, old.policy, old.inputFingerprint, old.sources, old.settings,
                Collections.singletonMap(primary.toAbsolutePath().toString(), digest.toString())), calculated.fractions, calculated.decisions);
        SpotSecondaryStore.write(directory, guarded);
        Path target = directory.resolve(SpotSecondaryStore.FILENAME); byte[] saved = Files.readAllBytes(target);
        Files.write(primary, new byte[] {4, 5, 6});
        try { SpotSecondaryStore.write(directory, guarded); fail("Changed evidence needs recalculation"); } catch (java.io.IOException expected) { }
        assertArrayEquals(saved, Files.readAllBytes(target));
    }
}
