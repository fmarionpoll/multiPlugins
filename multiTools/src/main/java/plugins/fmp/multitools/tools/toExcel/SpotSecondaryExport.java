package plugins.fmp.multitools.tools.toExcel;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import icy.gui.frame.progress.ProgressFrame;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.LazyExperiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;
import plugins.fmp.multitools.tools.DescriptorsIO;
import plugins.fmp.multitools.tools.Logger;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.csv.CsvNormalizedExportSupport;
import plugins.fmp.multitools.tools.toExcel.csv.CsvNormalizedSpotExportSupport;
import plugins.fmp.multitools.tools.toExcel.csv.CsvSecondarySpotExport;
import plugins.fmp.multitools.tools.toExcel.exceptions.ExcelExportException;

/** Export reviewed spot consumption and cage aggregates. */
public final class SpotSecondaryExport {
	private SpotSecondaryExport() {
	}

	public static void exportCsv(Path folder, ResultsOptions options, boolean fractions, boolean aggregates)
			throws ExcelExportException {
		try {
			List<Experiment> experiments = savedExperiments(options);
			Files.createDirectories(folder);
			Path staging = Files.createTempDirectory(folder, ".spot-consumption-");
			long binStepMs = options.buildExcelStepMs > 0 ? options.buildExcelStepMs : 60_000L;
			try {
				try (CsvNormalizedExportSupport descriptors = new CsvNormalizedExportSupport(staging,
						Collections.emptyList(), binStepMs, false);
						CsvNormalizedSpotExportSupport csv = new CsvNormalizedSpotExportSupport(staging,
								fractions ? CsvSecondarySpotExport.FRACTION_COLUMNS : Collections.emptyList(),
								Collections.emptyList(),
								aggregates ? CsvSecondarySpotExport.AGGREGATE_COLUMNS : Collections.emptyList(),
								false, binStepMs, options.forceCsvBinGrid)) {
					writeCsvExperiments(experiments, options, fractions, aggregates, descriptors, csv);
				}
				for (Path file : stagedFiles(staging)) {
					Files.move(file, folder.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
				}
			} finally {
				for (Path file : stagedFiles(staging)) {
					Files.deleteIfExists(file);
				}
				Files.deleteIfExists(staging);
			}
		} catch (IOException | RuntimeException e) {
			throw new ExcelExportException("Could not export saved consumption to CSV. " + e.getMessage(), e);
		}
	}

	public static void exportExcel(Path file, ResultsOptions options, boolean fractions, boolean aggregates)
			throws ExcelExportException {
		try {
			List<Experiment> experiments = savedExperiments(options);
			Path target = file.toAbsolutePath();
			Path temp = Files.createTempFile(target.getParent(), ".spot-consumption-", ".xlsx");
			try {
				try (SXSSFWorkbook workbook = new SXSSFWorkbook()) {
					try {
						SpotSecondaryExcel.write(workbook, experiments, options, fractions, aggregates);
						try (OutputStream out = Files.newOutputStream(temp)) {
							workbook.write(out);
						}
					} finally {
						workbook.dispose();
					}
				}
				Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
			} finally {
				Files.deleteIfExists(temp);
			}
		} catch (IOException | RuntimeException e) {
			throw new ExcelExportException("Could not export saved consumption to Excel. " + e.getMessage(), e);
		}
	}

	private static List<Path> stagedFiles(Path staging) throws IOException {
		try (Stream<Path> files = Files.list(staging)) {
			return files.collect(Collectors.toList());
		}
	}

	private static List<Experiment> savedExperiments(ResultsOptions options) throws IOException {
		int[] bounds = options.expList.getExportExperimentIndexBounds(options);
		List<Experiment> experiments = new ArrayList<>();
		for (int index = bounds[0]; index <= bounds[1]; index++) {
			Experiment exp = options.expList.getItemAt(index);
			if (exp instanceof LazyExperiment) {
				((LazyExperiment) exp).loadIfNeeded();
			}
			String directory = exp.getResultsDirectory();
			if (directory != null && Files.isRegularFile(Paths.get(directory).resolve(SpotSecondaryStore.FILENAME))) {
				experiments.add(exp);
			} else {
				Logger.warn("No saved consumption calculation in " + directory);
			}
		}
		if (experiments.isEmpty()) {
			throw new IOException("Calculate and save consumption for the selected experiment(s) first.");
		}
		return experiments;
	}

	private static void writeCsvExperiments(List<Experiment> experiments, ResultsOptions options, boolean fractions,
			boolean aggregates, CsvNormalizedExportSupport descriptors, CsvNormalizedSpotExportSupport csv)
			throws IOException {
		ProgressFrame progress = new ProgressFrame("Export saved consumption");
		progress.setLength(experiments.size());
		try {
			for (int index = 0; index < experiments.size(); index++) {
				Experiment exp = experiments.get(index);
				Result saved = requireSaved(exp);
				Experiment descriptions = DescriptorsIO.readCageSpotDescriptions(exp);
				CsvSecondarySpotExport.writeExperiment(exp, descriptions, options, CellReference.convertNumToColString(index),
						saved, fractions, aggregates, descriptors, csv);
				progress.incPosition();
			}
		} finally {
			progress.close();
		}
	}

	public static Result readSaved(Experiment exp) throws IOException {
		String directory = exp.getResultsDirectory();
		return directory == null ? null : SpotSecondaryStore.read(Paths.get(directory));
	}

	static Result requireSaved(Experiment exp) throws IOException {
		Result saved = readSaved(exp);
		if (saved == null) {
			throw new IOException("The saved consumption calculation was removed from " + exp.getResultsDirectory());
		}
		return saved;
	}

	static boolean excludeCage(Experiment exp, ResultsOptions options, int cageId) {
		if (!options.onlyalive) {
			return false;
		}
		Cage cage = exp.getCages().getCageFromID(cageId);
		return cage != null && cage.getProperties().getCageNFlies() < 1;
	}
}
