package plugins.fmp.multitools.tools.toExcel;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import icy.gui.frame.progress.ProgressFrame;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.LazyExperiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Aggregate;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;
import plugins.fmp.multitools.tools.Logger;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.exceptions.ExcelExportException;

/** Export reviewed consumption at the snapshot's original sample times. */
public final class SpotSecondaryExport {
	private static final String[] FRACTION_HEADER = { "exp_key", "calculation_id", "cage_id", "spot", "stimulus",
			"concentration", "time_min", "fraction_consumed", "lower_bound", "upper_bound", "flags", "review" };
	private static final String[] AGGREGATE_HEADER = { "exp_key", "calculation_id", "cage_id", "stimulus",
			"concentration", "time_min", "sum_consumed", "supported_subtotal", "lower_bound", "upper_bound",
			"expected_spots", "unresolved_spots" };
	private static final String FRACTION_FILE = "measure_spot_fraction_raw.csv";
	private static final String AGGREGATE_FILE = "measure_spotgroup_aggregate_raw.csv";

	private SpotSecondaryExport() {
	}

	public static void exportCsv(Path folder, ResultsOptions options, boolean fractions, boolean aggregates)
			throws ExcelExportException {
		try {
			List<Experiment> experiments = savedExperiments(options);
			Files.createDirectories(folder);
			Path staging = Files.createTempDirectory(folder, ".spot-consumption-");
			Path fractionFile = staging.resolve(FRACTION_FILE);
			Path aggregateFile = staging.resolve(AGGREGATE_FILE);
			try {
				try (CSVPrinter fractionCsv = fractions ? openCsv(fractionFile, FRACTION_HEADER) : null;
						CSVPrinter aggregateCsv = aggregates ? openAggregateCsv(staging) : null) {
					writeExperiments(experiments, options, fractionCsv == null ? null : fractionCsv::printRecord,
							aggregateCsv == null ? null : aggregateCsv::printRecord);
				}
				if (fractions) {
					Files.move(fractionFile, folder.resolve(FRACTION_FILE), StandardCopyOption.REPLACE_EXISTING);
				}
				if (aggregates) {
					Files.move(aggregateFile, folder.resolve(AGGREGATE_FILE), StandardCopyOption.REPLACE_EXISTING);
				}
			} finally {
				Files.deleteIfExists(fractionFile);
				Files.deleteIfExists(aggregateFile);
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
						writeExperiments(experiments, options,
								fractions ? new SheetRows(workbook, "fractions", FRACTION_HEADER) : null,
								aggregates ? new SheetRows(workbook, "aggregates", AGGREGATE_HEADER) : null);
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

	public static CSVPrinter openAggregateCsv(Path folder) throws IOException {
		return openCsv(folder.resolve(AGGREGATE_FILE), AGGREGATE_HEADER);
	}

	public static void writeSavedAggregates(Experiment exp, ResultsOptions options, String expKey, CSVPrinter csv)
			throws IOException {
		Result saved = readSaved(exp);
		if (saved != null) {
			writeRows(exp, options, expKey, saved, null, csv::printRecord);
		}
	}

	private static CSVPrinter openCsv(Path file, String[] header) throws IOException {
		return CSVFormat.DEFAULT.builder().setHeader(header).build().print(file, StandardCharsets.UTF_8);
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

	private static void writeExperiments(List<Experiment> experiments, ResultsOptions options, RowWriter fractions,
			RowWriter aggregates) throws IOException {
		ProgressFrame progress = new ProgressFrame("Export saved consumption");
		progress.setLength(experiments.size());
		try {
			for (int index = 0; index < experiments.size(); index++) {
				Experiment exp = experiments.get(index);
				Result saved = readSaved(exp);
				if (saved == null) {
					throw new IOException("The saved consumption calculation was removed from " + exp.getResultsDirectory());
				}
				if (options.onlyalive) {
					exp.load_cages_description_and_measures();
				}
				String expKey = NormalizedExportSupport.buildExpKey(exp, CellReference.convertNumToColString(index));
				writeRows(exp, options, expKey, saved, fractions, aggregates);
				progress.incPosition();
			}
		} finally {
			progress.close();
		}
	}

	private static Result readSaved(Experiment exp) throws IOException {
		String directory = exp.getResultsDirectory();
		return directory == null ? null : SpotSecondaryStore.read(Paths.get(directory));
	}

	static void writeRows(Experiment exp, ResultsOptions options, String expKey, Result result, RowWriter fractions,
			RowWriter aggregates) throws IOException {
		String calculationId = result.descriptor.id;
		if (fractions != null) {
			for (Fraction f : result.fractions) {
				if (f.excluded || excludeCage(exp, options, f.cage)) {
					continue;
				}
				for (int i = 0; i < f.times.length; i++) {
					if (inWindow(options, f.times[i])) {
						fractions.write(expKey, calculationId, f.cage, f.spot, f.stimulus, f.concentration,
								f.times[i] / 60, finiteValue(f.consumed[i]), f.lower[i], f.upper[i], f.flags[i],
								f.review.name());
					}
				}
			}
		}
		if (aggregates != null) {
			for (Aggregate a : result.aggregates) {
				if (excludeCage(exp, options, a.cage)) {
					continue;
				}
				for (int i = 0; i < a.times.length; i++) {
					if (inWindow(options, a.times[i])) {
						aggregates.write(expKey, calculationId, a.cage, a.stimulus, a.concentration, a.times[i] / 60,
								finiteValue(a.consumed[i]), a.subtotal[i], a.lower[i], a.upper[i],
								a.expectedSpots, a.unresolved[i]);
					}
				}
			}
		}
	}

	private static boolean excludeCage(Experiment exp, ResultsOptions options, int cageId) {
		if (!options.onlyalive) {
			return false;
		}
		Cage cage = exp.getCages().getCageFromID(cageId);
		return cage != null && cage.getProperties().getCageNFlies() < 1;
	}

	private static boolean inWindow(ResultsOptions options, double seconds) {
		return !options.fixedIntervals
				|| (seconds * 1000 >= options.startAll_Ms && seconds * 1000 <= options.endAll_Ms);
	}

	private static Double finiteValue(double value) {
		return Double.isFinite(value) ? value : null;
	}

	@FunctionalInterface
	interface RowWriter {
		void write(Object... values) throws IOException;
	}

	private static final class SheetRows implements RowWriter {
		private final SXSSFWorkbook workbook;
		private final String name;
		private final String[] header;
		private SXSSFSheet sheet;
		private int rowIndex;
		private int sheetCount;

		SheetRows(SXSSFWorkbook workbook, String name, String[] header) {
			this.workbook = workbook;
			this.name = name;
			this.header = header;
			nextSheet();
		}

		@Override
		public void write(Object... values) {
			if (rowIndex == SpreadsheetVersion.EXCEL2007.getMaxRows()) {
				nextSheet();
			}
			writeRow(values);
		}

		private void nextSheet() {
			sheetCount++;
			sheet = workbook.createSheet(sheetCount == 1 ? name : name + "_" + sheetCount);
			sheet.createFreezePane(0, 1);
			rowIndex = 0;
			writeRow((Object[]) header);
			for (int i = 0; i < header.length; i++) {
				sheet.setColumnWidth(i, (header[i].length() + 3) * 256);
			}
		}

		private void writeRow(Object[] values) {
			Row row = sheet.createRow(rowIndex++);
			for (int i = 0; i < values.length; i++) {
				Object value = values[i];
				if (value == null) {
					continue;
				}
				Cell cell = row.createCell(i);
				if (value instanceof Number) {
					cell.setCellValue(((Number) value).doubleValue());
				} else {
					cell.setCellValue(value.toString());
				}
			}
		}
	}
}
