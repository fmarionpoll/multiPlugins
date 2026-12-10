package plugins.fmp.multitools.tools.toExcel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Descriptor;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Review;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Settings;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;
import plugins.fmp.multitools.experiment.timebase.FrameTimeScale;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.csv.CsvNormalizedExportSupport;
import plugins.fmp.multitools.tools.toExcel.csv.CsvNormalizedSpotExportSupport;
import plugins.fmp.multitools.tools.toExcel.csv.CsvSecondarySpotExport;

public class SpotSecondaryExportTest {
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void writesSavedMeasuresInTheExistingCsvPackage() throws Exception {
		Path directory = temp.newFolder().toPath();
		Result original = snapshot();
		List<Fraction> fractions = new ArrayList<>(original.fractions);
		fractions.add(new Fraction("D", 1, "other", "1", "reviewed", Review.RESOLVED, false, "test",
				new double[] { 0, 15, 30 }, new double[] { 0.125, 0.25, 0.5 }, new double[] { 0.125, 0.25, 0.5 },
				new double[] { 0.125, 0.25, 0.5 }, new int[] { 1, 1, 1 }, new long[] { 1, 1, 1 }));
		SpotSecondaryStore.write(directory, new Result(original.descriptor, fractions, Collections.emptyMap()));
		Result saved = SpotSecondaryStore.read(directory);
		ResultsOptions options = new ResultsOptions();
		options.onlyalive = false;
		options.forceCsvBinGrid = true;
		options.buildExcelStepMs = 10_000;
		Experiment exp = new Experiment();
		exp.setResultsDirectory(directory.toString());
		exp.setFrameTimeScale(FrameTimeScale.fromArrays(0, new long[] { 0, 15_000, 30_000 }, null, 0, 3));
		addCage(exp, 1, 1);
		Path folder = temp.newFolder().toPath();

		writeCsv(folder, exp, options, saved, true);

		assertTrue(Files.exists(folder.resolve("idexpt.csv")));
		assertTrue(Files.exists(folder.resolve("idcage.csv")));
		assertTrue(read(folder, "idspot.csv").contains(",1,A,A,"));
		assertTrue(read(folder, "idspotgroup.csv").contains(",1,food__1,food,1,1,"));
		String spotRows = read(folder, "measure_spot_raw.csv");
		assertTrue(spotRows.startsWith("experiment_id,cage_id,spot_id,time_min,frame_index,fraction_consumed,"));
		assertTrue(spotRows.contains(",1,A,0.25,1,,0.2,0.8,8,REQUIRED,reviewed"));
		String groupRows = read(folder, "measure_spotgroup_raw.csv");
		assertTrue(groupRows.startsWith("experiment_id,cage_id,group_id,time_min,frame_index,sum_consumed,"));
		assertTrue(groupRows.contains(",1,food__1,0.25,1,,0,0.0,0.2,0.8,1,1,reviewed"));
		String preference = read(folder, "measure_spotgroup_pi_raw.csv");
		assertTrue(preference.contains(",1,food__1,other__1,0.0,0,sum_consumed,0.25,0.125,1,1,0.3333333333333333,0.3333333333333333"));
		assertTrue(preference.contains(",1,food__1,other__1,0.25,1,sum_consumed,,0.25,0,1,,"));
		assertTrue(read(folder, "measure_spot_bin10.csv").contains(",1,D,0.5,2,0.5,"));
		String binned = read(folder, "measure_spotgroup_bin10.csv");
		assertTrue(binned.contains(",1,other__1,0.5,2,0.5,"));
		assertTrue(binned.contains(",1,other__1,0.16666666666666666,,"));
		assertFalse(binned.contains(",1,food__1,0.16666666666666666,"));
	}

	@Test
	public void exportsFilledFractionsAndSumsEvenWhenMembersHaveDifferentGaps() throws Exception {
		Path directory = temp.newFolder().toPath();
		Path folder = temp.newFolder().toPath();
		Descriptor descriptor = snapshot().descriptor;
		double[] times = { 0, 15, 30, 45 };
		Fraction a = new Fraction("A", 1, "food", "1", descriptor.id, Review.OPTIONAL, false, "test",
				times, new double[] { 0, Double.NaN, 0.5, 0.75 }, new double[] { 0, 0, 0.5, 0.75 },
				new double[] { 0, 1, 0.5, 0.75 }, new int[] { 1, 8, 1, 1 }, new long[] { 1, 0, 1, 1 });
		Fraction b = new Fraction("B", 1, "food", "1", descriptor.id, Review.OPTIONAL, false, "test",
				times, new double[] { 0, 0.25, Double.NaN, 0.75 }, new double[] { 0, 0.25, 0, 0.75 },
				new double[] { 0, 0.25, 1, 0.75 }, new int[] { 1, 1, 8, 1 }, new long[] { 1, 1, 0, 1 });
		Fraction c = new Fraction("C", 1, "other", "1", descriptor.id, Review.RESOLVED, false, "test",
				times, new double[] { 0, 0.25, 0.25, 0.25 }, new double[] { 0, 0.25, 0.25, 0.25 },
				new double[] { 0, 0.25, 0.25, 0.25 }, new int[] { 1, 1, 1, 1 }, new long[] { 1, 1, 1, 1 });
		SpotSecondaryStore.write(directory, new Result(descriptor, Arrays.asList(a, b, c), Collections.emptyMap()));
		Experiment exp = new Experiment();
		exp.setResultsDirectory(directory.toString());
		exp.setFrameTimeScale(FrameTimeScale.fromArrays(0, new long[] { 0, 15_000, 30_000, 45_000 }, null, 0, 4));
		ResultsOptions options = new ResultsOptions();
		options.onlyalive = false;
		options.forceCsvBinGrid = true;
		options.buildExcelStepMs = 15_000;

		Result saved = SpotSecondaryExport.readSaved(exp);
		writeCsv(folder, exp, options, saved, true);

		assertTrue(read(folder, "measure_spot_raw.csv").contains(",1,A,0.25,1,0.25,0.0,1.0,72,OPTIONAL,reviewed"));
		String groups = read(folder, "measure_spotgroup_raw.csv");
		assertTrue(groups.contains(",1,food__1,0.25,1,0.5,1,0.25,0.25,1.25,2,1,reviewed"));
		assertTrue(groups.contains(",1,food__1,0.5,2,1.0,1,0.5,0.5,1.5,2,1,reviewed"));
		assertTrue(read(folder, "measure_spotgroup_bin15.csv").contains(",1,food__1,0.25,1,0.5,"));
		assertTrue(read(folder, "measure_spotgroup_pi_raw.csv")
				.contains(",1,food__1,other__1,0.25,1,sum_consumed,0.5,0.25,2,1,0.3333333333333333,0.0"));

		Path incomplete = temp.newFolder().toPath();
		options.keepSpotFractionGaps = true;
		writeCsv(incomplete, exp, options, saved, true);
		assertTrue(read(incomplete, "measure_spot_raw.csv").contains(",1,A,0.25,1,,0.0,1.0,8,OPTIONAL,reviewed"));
		assertFalse(read(incomplete, "measure_spot_bin15.csv").contains(",1,A,0.25,"));
		assertEquals(groups, read(incomplete, "measure_spotgroup_raw.csv"));
	}

	@Test
	public void aggregateOnlySelectionHonorsCageAndTimeFilters() throws Exception {
		Experiment exp = new Experiment();
		exp.setResultsDirectory(temp.newFolder().toString());
		addCage(exp, 2, 0);
		ResultsOptions options = new ResultsOptions();
		options.onlyalive = true;
		options.fixedIntervals = true;
		options.startAll_Ms = 15000;
		options.endAll_Ms = 15000;
		Path folder = temp.newFolder().toPath();

		writeCsv(folder, exp, options, snapshot(), false);

		String rows = read(folder, "measure_spotgroup_raw.csv");
		assertEquals(2, rows.split("\\R").length);
		assertTrue(rows.contains(",1,food__1,0.25,,,0,"));
		assertFalse(Files.exists(folder.resolve("measure_spot_raw.csv")));
		assertFalse(Files.exists(folder.resolve("measure_spotgroup_bin60.csv")));
	}

	private static void writeCsv(Path folder, Experiment exp, ResultsOptions options, Result saved, boolean fractions)
			throws Exception {
		long step = options.forceCsvBinGrid ? options.buildExcelStepMs : 60_000L;
		try (CsvNormalizedExportSupport descriptors = new CsvNormalizedExportSupport(folder, Collections.emptyList(), step, false);
				CsvNormalizedSpotExportSupport csv = new CsvNormalizedSpotExportSupport(folder,
						fractions ? CsvSecondarySpotExport.FRACTION_COLUMNS : Collections.emptyList(), Collections.emptyList(),
						CsvSecondarySpotExport.AGGREGATE_COLUMNS, false, step, options.forceCsvBinGrid)) {
			CsvSecondarySpotExport.writeExperiment(exp, exp, options, "A", saved, fractions, true, descriptors, csv);
		}
	}

	private static void addCage(Experiment exp, int id, int flies) {
		Cage cage = new Cage();
		cage.getProperties().setCageID(id);
		cage.getProperties().setCageNFlies(flies);
		exp.getCages().getCageList().add(cage);
	}

	private static String read(Path folder, String name) throws Exception {
		return new String(Files.readAllBytes(folder.resolve(name)), StandardCharsets.UTF_8);
	}

	@Test
	public void excelBinsSavedSamplesInBothOrientations() throws Exception {
		for (boolean transpose : new boolean[] { false, true }) {
			ResultsOptions options = new ResultsOptions();
			options.transpose = transpose;
			options.buildExcelStepMs = 30_000;
			options.buildExcelUnitMs = 60_000;
			options.fixedIntervals = true;
			options.startAll_Ms = 60_000;
			options.endAll_Ms = 240_000;
			SpotSecondaryExcel.WideSheet table = new SpotSecondaryExcel.WideSheet("fractions",
					new String[] { "Path", "Spot" });
			table.startExperiment();
			table.addSeries(new String[] { "results", "A" }, new double[] { 30, 90, 120, 240, 300 },
					new double[] { 0.2, 0.6, Double.NaN, 0.9, 1 });
			Path file = temp.newFile().toPath();
			try (SXSSFWorkbook workbook = new SXSSFWorkbook(2); OutputStream out = Files.newOutputStream(file)) {
				try {
					table.write(workbook, options);
					workbook.write(out);
				} finally {
					workbook.dispose();
				}
			}
			try (XSSFWorkbook workbook = new XSSFWorkbook(file.toFile())) {
				Sheet sheet = workbook.getSheet("fractions");
				assertEquals("Path", cell(sheet, 0, 0, transpose).getStringCellValue());
				assertEquals("--", cell(sheet, 1, 0, transpose).getStringCellValue());
				assertEquals("--", cell(sheet, 2, 0, transpose).getStringCellValue());
				assertEquals("A", cell(sheet, 3, 1, transpose).getStringCellValue());
				assertEquals("t1", cell(sheet, 0, 2, transpose).getStringCellValue());
				assertEquals("t1.5", cell(sheet, 0, 3, transpose).getStringCellValue());
				assertEquals(0.4, cell(sheet, 3, 2, transpose).getNumericCellValue(), 1e-12);
				assertEquals(0.6, cell(sheet, 3, 3, transpose).getNumericCellValue(), 1e-12);
				assertNull(cell(sheet, 3, 4, transpose));
				assertNull(cell(sheet, 3, 5, transpose));
				assertEquals("t4", cell(sheet, 0, 8, transpose).getStringCellValue());
				assertEquals(0.9, cell(sheet, 3, 8, transpose).getNumericCellValue(), 1e-12);
				assertNull(cell(sheet, 0, 9, transpose));
			}
		}
	}

	private static Cell cell(Sheet sheet, int x, int y, boolean transpose) {
		int row = transpose ? x : y;
		return sheet.getRow(row) == null ? null : sheet.getRow(row).getCell(transpose ? y : x);
	}

	private static Result snapshot() {
		Descriptor descriptor = new Descriptor("reviewed", SpotSecondaryMeasurements.POLICY, "input",
				Collections.singletonList(SpotSecondaryInputLoader.FILTER), Settings.defaults());
		return new Result(descriptor, Arrays.asList(fraction("A", 1, false), fraction("B", 1, true),
				fraction("C", 2, false)), Collections.emptyMap());
	}

	private static Fraction fraction(String name, int cage, boolean excluded) {
		return new Fraction(name, cage, "food", "1", "reviewed", Review.REQUIRED, excluded, "test",
				new double[] { 0, 15 }, new double[] { 0.25, Double.NaN }, new double[] { 0.25, 0.2 },
				new double[] { 0.25, 0.8 }, new int[] { SpotSecondaryMeasurements.OBSERVED,
						SpotSecondaryMeasurements.UNKNOWN }, new long[] { 1, 0 });
	}
}
