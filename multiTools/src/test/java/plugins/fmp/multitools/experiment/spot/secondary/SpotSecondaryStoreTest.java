package plugins.fmp.multitools.experiment.spot.secondary;

import static org.junit.Assert.*;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculatorTest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

public class SpotSecondaryStoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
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
    @Test public void aggregateTamperingAndUnknownVersionsAreRejectedAndNotOverwritten() throws Exception {
        Path directory = folder.getRoot().toPath(); Result result = calculate(input("A", filter(fill(20, 100), new int[20], new double[20]), blue(fill(20, 100), clock(20, 20), fill(20, 1))));
        SpotSecondaryStore.write(directory, result); Path file = directory.resolve(SpotSecondaryStore.FILENAME);
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        Files.write(file, text.replace("SPOT_SECONDARY_MEASUREMENTS,1", "SPOT_SECONDARY_MEASUREMENTS,99").getBytes(StandardCharsets.UTF_8));
        byte[] future = Files.readAllBytes(file);
        try { SpotSecondaryStore.write(directory, result); fail("Future formats must not be overwritten"); } catch (java.io.IOException expected) { }
        assertArrayEquals(future, Files.readAllBytes(file));
        int aggregate = text.indexOf("AGGREGATE,");
        String changed = text.substring(0, aggregate) + text.substring(aggregate).replaceFirst("SUBTOTAL,0.0", "SUBTOTAL,1.0");
        Files.write(file, changed.getBytes(StandardCharsets.UTF_8));
        try { SpotSecondaryStore.read(directory); fail("Stored aggregates must equal their member sum"); } catch (java.io.IOException expected) { }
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
