package plugins.fmp.multitools.tools.toExcel;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Descriptor;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Review;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Settings;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;
import plugins.fmp.multitools.tools.results.ResultsOptions;

public class SpotSecondaryExportTest {
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void writesSavedFractionsAndCompleteOrUnresolvedAggregateSamples() throws Exception {
		Path directory = temp.newFolder().toPath();
		SpotSecondaryStore.write(directory, snapshot());
		Result saved = SpotSecondaryStore.read(directory);
		List<Object[]> fractions = new ArrayList<>();
		List<Object[]> aggregates = new ArrayList<>();
		ResultsOptions options = new ResultsOptions();
		options.onlyalive = false;

		SpotSecondaryExport.writeRows(new Experiment(), options, "experiment_A", saved, fractions::add,
				aggregates::add);

		assertEquals(4, fractions.size());
		assertArrayEquals(new Object[] { "experiment_A", "reviewed", 1, "A", "food", "1", 0.25, null,
				0.2, 0.8, SpotSecondaryMeasurements.UNKNOWN, "REQUIRED" }, fractions.get(1));
		assertEquals(4, aggregates.size());
		assertArrayEquals(new Object[] { "experiment_A", "reviewed", 1, "food", "1", 0.0, 0.25, 0.25,
				0.25, 0.25, 1, 0 }, aggregates.get(0));
		assertArrayEquals(new Object[] { "experiment_A", "reviewed", 1, "food", "1", 0.25, null, 0.0,
				0.2, 0.8, 1, 1 }, aggregates.get(1));
	}

	@Test
	public void aggregateOnlySelectionHonorsCageAndTimeFilters() throws Exception {
		Experiment exp = new Experiment();
		Cage empty = new Cage();
		empty.getProperties().setCageID(2);
		empty.getProperties().setCageNFlies(0);
		exp.getCages().getCageList().add(empty);
		ResultsOptions options = new ResultsOptions();
		options.onlyalive = true;
		options.fixedIntervals = true;
		options.startAll_Ms = 15000;
		options.endAll_Ms = 15000;
		List<Object[]> aggregates = new ArrayList<>();

		SpotSecondaryExport.writeRows(exp, options, "experiment_A", snapshot(), null, aggregates::add);

		assertEquals(1, aggregates.size());
		assertEquals(1, aggregates.get(0)[2]);
		assertEquals(0.25, aggregates.get(0)[5]);
	}

	private static Result snapshot() {
		Descriptor descriptor = new Descriptor("reviewed", SpotSecondaryMeasurements.POLICY, "input",
				Collections.emptyList(), Settings.defaults());
		return new Result(descriptor, Arrays.asList(fraction("A", 1, false), fraction("B", 1, true),
				fraction("C", 2, false)), Collections.emptyMap());
	}

	private static Fraction fraction(String name, int cage, boolean excluded) {
		return new Fraction(name, cage, "food", "1", "reviewed", Review.REQUIRED, excluded, "test",
				new double[] { 0, 15 }, new double[] { 0.25, Double.NaN }, new double[] { 0.25, 0.2 },
				new double[] { 0.25, 0.8 }, new int[] { SpotSecondaryMeasurements.OBSERVED,
						SpotSecondaryMeasurements.UNKNOWN }, new long[] { 0, 0 });
	}
}
