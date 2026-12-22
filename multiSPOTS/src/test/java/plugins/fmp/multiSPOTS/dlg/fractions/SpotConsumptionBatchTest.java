package plugins.fmp.multiSPOTS.dlg.fractions;

import static org.junit.Assert.*;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementCsv;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;
import plugins.fmp.multitools.experiment.spots.Spots;
import plugins.fmp.multitools.service.CageKymographTimeline;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.timebase.FrameTimeScale;

public class SpotConsumptionBatchTest {
	@Rule public TemporaryFolder folder = new TemporaryFolder();

	private Path experiment() throws Exception {
		Path directory = folder.newFolder().toPath();
		Spots spots = new Spots();
		Spot spot = new Spot();
		spot.getProperties().setName("A");
		spot.getProperties().setCageID(1);
		spots.addSpot(spot);
		assertTrue(spots.getPersistence().saveDescriptions(spots, directory.toString()));
		double[] times = new double[20], values = new double[20];
		for (int i = 0; i < times.length; i++) times[i] = i * 20;
		Arrays.fill(values, 100);
		SpotMethodResult data = new SpotMethodResult(FILTER.method, times, new double[20], "covered_pixels",
				Collections.singletonMap("minimum_fly_pixels", "10"),
				Collections.singletonList(new SpotMeasuredQuantity(FILTER.quantity, "intensity", values, new int[20])));
		SpotMeasurementCsv.write(directory.resolve(FILTER.method.fileName()),
				Collections.singletonMap("A", Collections.singletonMap(FILTER.method, data)));
		return directory;
	}

	private Path bin(Path directory, String name, String... columns) throws Exception {
		Path bin = Files.createDirectory(directory.resolve(name));
		Files.createFile(bin.resolve("kymocage_0.tiff"));
		Files.createFile(bin.resolve("CageKymographStripLayout.csv"));
		Files.write(bin.resolve(CageKymographTimeline.FILENAME), Arrays.asList(columns));
		return bin;
	}

	private Path camera() throws Exception {
		Path directory = folder.newFolder().toPath();
		Files.write(directory.resolve(FrameTimeScale.FILENAME), Arrays.asList("#;version;1.0", "#;absFirst;0",
				"#;absEnd;4", "#;index;relative_ms;image_file", "0;0;a", "1;20000;b", "2;41000;c", "3;61000;d"));
		return directory;
	}

	@Test public void requiresEveryActualFrameAndUsesBinNameOnlyForTies() throws Exception {
		Path directory = camera();
		String[] nativeClock = { "column;elapsed_ms", "0;0", "1;20000", "2;41000", "3;61000" };
		Path sixty = bin(directory, "bin_60", nativeClock);
		Path twenty = bin(directory, "bin_20", "column;elapsed_ms", "0;0", "1;20000", "2;40000", "3;60000");
		assertEquals(sixty, SpotSecondaryInputLoader.matchingBin(directory, Collections.singletonList(SpotSecondaryInputLoader.KYMO)));
		Files.write(twenty.resolve(CageKymographTimeline.FILENAME), Arrays.asList(nativeClock));
		assertEquals(twenty, SpotSecondaryInputLoader.matchingBin(directory, Collections.singletonList(SpotSecondaryInputLoader.KYMO)));
	}

	@Test public void skipsSubsampledAndUnverifiableExperimentsEvenWhenReplacing() throws Exception {
		Path directory = camera();
		bin(directory, "bin_60", "column;elapsed_ms", "0;0", "1;61000");
		Path original = directory.resolve(SpotSecondaryStore.FILENAME);
		Files.write(original, new byte[] { 42 });
		SpotConsumptionBatch.Report report = SpotConsumptionBatch.run(Arrays.asList(directory, folder.newFolder().toPath()),
				Collections.singletonList(SpotSecondaryInputLoader.KYMO), Settings.defaults(), true, () -> false, text -> {});
		assertEquals(report.details.toString(), 2, report.skipped);
		assertEquals(0, report.failed);
		assertTrue(report.details.toString().contains("bin_60"));
		assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(original));
	}

	@Test public void skipsExistingAndContinuesAfterMissingEvidence() throws Exception {
		Path existing = folder.newFolder().toPath(), missing = folder.newFolder().toPath(), valid = experiment();
		Path original = existing.resolve(SpotSecondaryStore.FILENAME);
		Files.write(original, new byte[] { 42 });
		SpotConsumptionBatch.Report report = SpotConsumptionBatch.run(Arrays.asList(existing, missing, valid),
				Collections.singletonList(FILTER), Settings.defaults(), false, () -> false, text -> {});
		assertEquals(1, report.skipped);
		assertEquals(1, report.failed);
		assertEquals(report.details.toString(), 1, report.saved);
		assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(original));
		assertNull(SpotSecondaryStore.read(missing));
		assertEquals(1, SpotSecondaryStore.read(valid).fractions.size());
	}

	@Test public void stopFinishesCurrentAndReplacementRetainsReview() throws Exception {
		Path first = experiment(), second = experiment();
		AtomicBoolean stop = new AtomicBoolean();
		SpotConsumptionBatch.Report report = SpotConsumptionBatch.run(Arrays.asList(first, second),
				Collections.singletonList(FILTER), Settings.defaults(), false, stop::get, text -> stop.set(true));
		assertTrue(report.details.toString(), report.firstSaved);
		assertEquals(1, report.remaining);
		assertNull(SpotSecondaryStore.read(second));
		Result saved = SpotSecondaryStore.read(first);
		Decision decision = new Decision(DecisionKind.INTACT, 0, "Inspected", saved.descriptor.inputFingerprint);
		SpotSecondaryStore.write(first, new Result(saved.descriptor, saved.fractions,
				Collections.singletonMap("A", decision), saved.decisionHistory,
				Collections.singletonMap("A", Collections.singletonMap(FILTER, new Calibration(0, 123)))));
		report = SpotConsumptionBatch.run(Collections.singletonList(first), Collections.singletonList(FILTER),
				Settings.defaults(), true, () -> false, text -> {});
		assertTrue(report.details.toString(), report.firstSaved);
		Result replaced = SpotSecondaryStore.read(first);
		assertEquals("Inspected", replaced.decisions.get("A").reason);
		assertEquals(123, replaced.calibrations.get("A").get(FILTER).hmax, 0);
	}
}
