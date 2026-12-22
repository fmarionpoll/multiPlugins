package plugins.fmp.multiSPOTS.dlg.fractions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cages.CagesPersistence;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Calibration;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Review;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Settings;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Source;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;

/** Process one results folder at a time without opening camera sequences or changing the browser selection. */
final class SpotConsumptionBatch {
	static final class Report {
		int saved, skipped, failed, remaining;
		long required, anomalies;
		boolean firstSaved;
		final StringBuilder details = new StringBuilder();

		String summary() {
			return saved + " saved, " + skipped + " skipped, " + failed + " failed, " + remaining
					+ " unprocessed. " + required + " saved spots require review."
					+ (anomalies == 0 ? "" : " " + anomalies + " control anomalies (informational).");
		}
	}

	static Report run(List<Path> directories, List<Source> sources, Settings settings,
			boolean overwrite, BooleanSupplier stop, Consumer<String> progress) {
		Report report = new Report();
		for (int i = 0; i < directories.size() && !stop.getAsBoolean(); i++) {
			Path directory = directories.get(i);
			String label = (i + 1) + "/" + directories.size() + "  " + directory;
			progress.accept("Calculating " + label);
			report.details.append(label).append("\n");
			try {
				if (directory == null) throw new IOException("Missing results directory");
				Path target = directory.resolve(SpotSecondaryStore.FILENAME);
				if (!overwrite && Files.exists(target)) {
					report.skipped++;
					report.details.append("Skipped existing results\n");
					continue;
				}
				Path bin = SpotSecondaryInputLoader.matchingBin(directory, sources);
				if (bin != null)
					report.details.append("Bin: ").append(bin.getFileName()).append("\n");
				Result result = calculateAndSave(directory, bin, sources, settings, overwrite);
				long required = result.fractions.stream().filter(f -> f.review == Review.REQUIRED).count();
				long anomalies = result.fractions.stream().filter(f -> f.review == Review.CONTROL_ANOMALY).count();
				report.saved++;
				if (i == 0) report.firstSaved = true;
				report.required += required;
				report.anomalies += anomalies;
				report.details.append("Saved, ").append(required).append(" spots require review");
				if (anomalies > 0) report.details.append(", ").append(anomalies).append(" control anomalies");
				report.details.append("\n");
			} catch (SpotSecondaryInputLoader.SamplingMismatch mismatch) {
				report.skipped++;
				report.details.append("Skipped: ").append(mismatch.getMessage()).append("\n");
			} catch (Exception failure) {
				report.failed++;
				report.details.append("Failed: ").append(failure.getMessage() == null ? failure : failure.getMessage()).append("\n");
			}
		}
		report.remaining = directories.size() - report.saved - report.skipped - report.failed;
		return report;
	}

	private static Result calculateAndSave(Path directory, Path bin, List<Source> sources, Settings settings,
			boolean overwrite) throws IOException {
		Experiment exp = new Experiment(directory.toString());
		if (sources.contains(SpotSecondaryInputLoader.KYMO)
				&& !CagesPersistence.Persistence.loadDescription(exp.getCages(), directory.toString(), false))
			throw new IOException("Cannot load cage descriptions for kymographs");
		SpotSecondaryInputLoader.Loaded input = SpotSecondaryInputLoader.load(exp, directory, bin, sources);
		SpotSecondaryInputLoader.verifySampling(directory, sources, input);
		if (!input.warnings.isEmpty()) throw new IOException(String.join("\n", input.warnings));
		if (input.inputs.isEmpty()) throw new IOException("No spot descriptions");
		for (Source source : sources) {
			if (input.inputs.stream().noneMatch(spot -> spot.primary.containsKey(source)))
				throw new IOException("No measurements for " + source + " in "
						+ (source.method.isKymographDerived() ? bin : directory));
		}
		Result saved = SpotSecondaryStore.read(directory);
		if (saved != null && !overwrite) throw new IOException("Results appeared during calculation. Existing file kept.");
		Result result = SpotSecondaryCalculator.prepare(input.inputs, sources, settings).result(
				saved == null ? Collections.emptyMap() : saved.decisions,
				saved == null ? Collections.emptyList() : saved.decisionHistory);
		Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
		if (saved != null) saved.calibrations.forEach((name, levels) -> calibrations.put(name, new LinkedHashMap<>(levels)));
		initializeCalibrations(input.inputs, calibrations);
		if (!calibrations.keySet().containsAll(result.decisions.keySet())
				|| (saved != null && !calibrations.keySet().containsAll(saved.calibrations.keySet())))
			throw new IOException("Spot names changed. Review saved decisions and calibrations before replacing results.");
		SpotSecondaryStore.write(directory, new Result(result.descriptor, result.fractions, result.decisions,
				result.decisionHistory, calibrations));
		return result;
	}

	static void initializeCalibrations(List<Input> inputs, Map<String, Map<Source, Calibration>> calibrations) {
		Set<String> available = new LinkedHashSet<>();
		for (Input input : inputs) {
			String name = input.spot.getName();
			available.add(name);
			Map<Source, Calibration> levels = calibrations.computeIfAbsent(name, key -> new LinkedHashMap<>());
			input.primary.forEach((source, data) -> {
				double hmax = SpotSecondaryCalculator.initialReference(source, data);
				if (Double.isFinite(hmax) && hmax > 0) levels.putIfAbsent(source, new Calibration(0, hmax));
			});
		}
		calibrations.keySet().retainAll(available);
	}
}
