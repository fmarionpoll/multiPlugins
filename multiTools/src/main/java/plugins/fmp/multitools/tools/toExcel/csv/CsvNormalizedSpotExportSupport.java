package plugins.fmp.multitools.tools.toExcel.csv;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;
import java.util.Set;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/**
 * Spot and spot-group CSV writers for normalized export. Experiment and cage
 * descriptors stay in {@link CsvNormalizedExportSupport}.
 */
public final class CsvNormalizedSpotExportSupport implements AutoCloseable {

	public static final String IDSPOT = "idspot";
	public static final String IDSPOTGROUP = "idspotgroup";
	public static final String MEASURE_SPOT_RAW = "measure_spot_raw";
	public static final String MEASURE_SPOT_KYMO_RAW = "measure_spot_kymo_raw";
	public static final String MEASURE_SPOTGROUP_RAW = "measure_spotgroup_raw";
	public static final String MEASURE_SPOTGROUP_KYMO_RAW = "measure_spotgroup_kymo_raw";

	public static final String COL_SPOT_ID = "spot_id";
	public static final String COL_SPOT_LABEL = "spot_label";
	public static final String COL_CAGE_ROW = "cage_row";
	public static final String COL_CAGE_COLUMN = "cage_column";
	public static final String COL_SPOT_VOLUME = "spot_volume";
	public static final String COL_SPOT_N_PIXELS = "spot_n_pixels";
	public static final String COL_SPOT_STIMULUS = "spot_stimulus";
	public static final String COL_SPOT_CONCENTRATION = "spot_concentration";
	public static final String COL_SPOT_COLOR = "spot_color";
	public static final String COL_SPOT_N_FLIES = "spot_n_flies";
	public static final String COL_STIMULUS_INDEX = "stimulus_index";
	public static final String COL_GROUP_ID = "group_id";
	public static final String COL_N_SPOTS = "n_spots";
	/** Acquisition clock versus the historical nominal kymograph interval. Kymograph files only. */
	public static final String COL_TIME_BASIS = "time_basis";

	private final Path folder;
	private final long binStepMs;
	private final boolean writeBinFiles;
	private final String binDescriptor;
	private final List<String> cameraColumns;
	private final List<String> kymoColumns;
	private final List<String> groupColumns;
	private final boolean groupKymo;

	private final Set<String> writtenSpots = new LinkedHashSet<>();
	private final Set<String> writtenGroups = new LinkedHashSet<>();
	private final Set<String> writtenDetectionParameters = new LinkedHashSet<>();

	private CSVPrinter idspotPrinter;
	private CSVPrinter idspotGroupPrinter;
	private CSVPrinter measureSpotRawPrinter;
	private CSVPrinter measureSpotBinPrinter;
	private CSVPrinter measureSpotKymoRawPrinter;
	private CSVPrinter measureSpotKymoBinPrinter;
	private CSVPrinter measureGroupRawPrinter;
	private CSVPrinter measureGroupBinPrinter;
	private CSVPrinter preferencePrinter;
	private CSVPrinter detectionRunsPrinter;
	private CSVPrinter detectionParametersPrinter;

	public CsvNormalizedSpotExportSupport(Path folder, List<String> cameraColumns, List<String> kymoColumns,
			List<String> groupColumns, boolean groupKymo, long binStepMs, boolean writeBinFiles) throws IOException {
		this.folder = folder;
		this.cameraColumns = copy(cameraColumns);
		this.kymoColumns = copy(kymoColumns);
		this.groupColumns = copy(groupColumns);
		this.groupKymo = groupKymo;
		this.binStepMs = binStepMs;
		this.writeBinFiles = writeBinFiles && binStepMs > 0;
		int binSec = (int) Math.max(1L, Math.round(binStepMs / 1000.0));
		this.binDescriptor = "bin" + binSec;
		Files.createDirectories(folder);
	}

	public String getBinDescriptor() {
		return binDescriptor;
	}

	public void ensureIdspot(String expKey, int cageId, String spotId, String label, int cageRow, int cageColumn,
			double volume, int nPixels, String stimulus, String concentration, String color, int nFlies,
			String stimulusIndex) throws IOException {
		String key = expKey + "|" + cageId + "|" + spotId;
		if (!writtenSpots.add(key)) {
			return;
		}
		idspotPrinter().printRecord(expKey, cageId, spotId, empty(label), cageRow, cageColumn, finiteOrNull(volume),
				nPixels, empty(stimulus), empty(concentration), empty(color), nFlies, empty(stimulusIndex));
	}

	public void ensureIdspotGroup(String expKey, int cageId, String groupId, String stimulus, String concentration,
			int nSpots, double volume) throws IOException {
		String key = expKey + "|" + cageId + "|" + groupId;
		if (!writtenGroups.add(key)) {
			return;
		}
		idspotGroupPrinter().printRecord(expKey, cageId, groupId, empty(stimulus), empty(concentration), nSpots,
				finiteOrNull(volume));
	}

	public void writeSpotRow(boolean kymo, boolean bin, String expKey, int cageId, String spotId, Double tMinutes,
			Integer frameIndex, String timeBasis, Map<String, ?> values) throws IOException {
		List<String> cols = kymo ? kymoColumns : cameraColumns;
		if (cols.isEmpty() || (bin && !writeBinFiles)) {
			return;
		}
		CSVPrinter printer = kymo ? (bin ? measureSpotKymoBinPrinter() : measureSpotKymoRawPrinter())
				: (bin ? measureSpotBinPrinter() : measureSpotRawPrinter());
		printMeasureRow(printer, cols, expKey, cageId, spotId, tMinutes, frameIndex, kymo ? timeBasis : null, kymo,
				values);
	}

	public void writeGroupRow(boolean bin, String expKey, int cageId, String groupId, Double tMinutes,
			Integer frameIndex, String timeBasis, Map<String, ?> values) throws IOException {
		if (groupColumns.isEmpty() || (bin && !writeBinFiles)) {
			return;
		}
		CSVPrinter printer = bin ? measureGroupBinPrinter() : measureGroupRawPrinter();
		printMeasureRow(printer, groupColumns, expKey, cageId, groupId, tMinutes, frameIndex,
				groupKymo ? timeBasis : null, groupKymo, values);
	}

	public void writePreference(String experimentId, int cageId, String groupA, String groupB, Double timeMinutes,
			Integer frameIndex, String timeBasis, String measure, double sumA, double sumB, int countA, int countB)
			throws IOException {
		if (preferencePrinter == null) {
			String name = groupKymo ? "measure_spotgroup_kymo_pi_raw" : "measure_spotgroup_pi_raw";
			List<String> header = new ArrayList<>();
			header.add("experiment_id");
			header.add("cage_id");
			header.add("group_a_id");
			header.add("group_b_id");
			header.add(CsvNormalizedExportSupport.COL_TIME_MIN);
			header.add(CsvNormalizedExportSupport.COL_FRAME_INDEX);
			if (groupKymo) {
				header.add(COL_TIME_BASIS);
			}
			header.add("measure");
			header.add("sum_a");
			header.add("sum_b");
			header.add("n_valid_a");
			header.add("n_valid_b");
			header.add("pi");
			header.add("pi_norm");
			preferencePrinter = openPrinter(name, header.toArray(new String[0]));
		}
		List<Object> record = new ArrayList<>();
		record.add(experimentId);
		record.add(cageId);
		record.add(groupA);
		record.add(groupB);
		record.add(timeMinutes);
		record.add(frameIndex);
		if (groupKymo) {
			record.add(timeBasis);
		}
		record.add(measure);
		record.add(finiteOrNull(sumA));
		record.add(finiteOrNull(sumB));
		record.add(countA);
		record.add(countB);
		record.add(preferenceIndex(sumA, sumB, countA, countB, false));
		record.add(preferenceIndex(sumA, sumB, countA, countB, true));
		preferencePrinter.printRecord(record);
	}

	static Double preferenceIndex(double sumA, double sumB, int countA, int countB, boolean normalized) {
		if (countA <= 0 || countB <= 0 || !Double.isFinite(sumA) || !Double.isFinite(sumB)) {
			return null;
		}
		double a = normalized ? sumA / countA : sumA;
		double b = normalized ? sumB / countB : sumB;
		double denominator = a + b;
		return denominator == 0.0 ? null : finiteOrNull((a - b) / denominator);
	}

	public void writeDetectionSettings(String experimentId, String family, Properties settings) throws IOException {
		if (detectionRunsPrinter == null) {
			detectionRunsPrinter = openPrinter("detection_runs", "experiment_id", "measurement_family", "run_id",
					"method", "recorded_at_utc", "status");
			detectionParametersPrinter = openPrinter("detection_parameters", "experiment_id", "run_id",
					"parameter", "value", "unit");
		}
		String runId = settings.getProperty("run_id");
		detectionRunsPrinter.printRecord(experimentId, family, runId, settings.getProperty("method"),
				settings.getProperty("recorded_at_utc"), runId != null ? "recorded" : "unavailable");
		if (runId == null || !writtenDetectionParameters.add(experimentId + "|" + runId)) {
			return;
		}
		for (String key : new TreeSet<>(settings.stringPropertyNames())) {
			if (key.startsWith("parameter.")) {
				String parameter = key.substring("parameter.".length());
				detectionParametersPrinter.printRecord(experimentId, runId, parameter, settings.getProperty(key),
						parameterUnit(parameter));
			}
		}
	}

	private static String parameterUnit(String parameter) {
		int suffix = parameter.lastIndexOf('_');
		if (suffix >= 0) {
			switch (parameter.substring(suffix + 1)) {
			case "ms":
				return "ms";
			case "px":
				return "px";
			case "bins":
				return "bins";
			case "percent":
				return "%";
			default:
				break;
			}
		}
		return "";
	}

	private static void printMeasureRow(CSVPrinter printer, List<String> cols, String expKey, int cageId, String entityId,
			Double tMinutes, Integer frameIndex, String timeBasis, boolean includeTimeBasis, Map<String, ?> values)
			throws IOException {
		List<Object> row = new ArrayList<>(6 + cols.size());
		row.add(expKey);
		row.add(cageId);
		row.add(entityId);
		row.add(tMinutes);
		row.add(frameIndex);
		if (includeTimeBasis) {
			row.add(timeBasis);
		}
		boolean any = false;
		for (String col : cols) {
			Object v = values != null ? values.get(col) : null;
			if (v != null && (!(v instanceof Double) || !((Double) v).isNaN())) {
				row.add(v);
				any = true;
			} else {
				row.add(null);
			}
		}
		if (any) {
			printer.printRecord(row);
		}
	}

	private CSVPrinter idspotPrinter() throws IOException {
		if (idspotPrinter == null) {
			idspotPrinter = openPrinter(IDSPOT, CsvNormalizedExportSupport.COL_EXPERIMENT_ID,
					CsvNormalizedExportSupport.COL_CAGE_ID, COL_SPOT_ID, COL_SPOT_LABEL, COL_CAGE_ROW, COL_CAGE_COLUMN,
					COL_SPOT_VOLUME, COL_SPOT_N_PIXELS, COL_SPOT_STIMULUS, COL_SPOT_CONCENTRATION, COL_SPOT_COLOR,
					COL_SPOT_N_FLIES, COL_STIMULUS_INDEX);
		}
		return idspotPrinter;
	}

	private CSVPrinter idspotGroupPrinter() throws IOException {
		if (idspotGroupPrinter == null) {
			idspotGroupPrinter = openPrinter(IDSPOTGROUP, CsvNormalizedExportSupport.COL_EXPERIMENT_ID,
					CsvNormalizedExportSupport.COL_CAGE_ID, COL_GROUP_ID, COL_SPOT_STIMULUS, COL_SPOT_CONCENTRATION,
					COL_N_SPOTS, COL_SPOT_VOLUME);
		}
		return idspotGroupPrinter;
	}

	private CSVPrinter measureSpotRawPrinter() throws IOException {
		if (measureSpotRawPrinter == null) {
			measureSpotRawPrinter = openMeasurePrinter(MEASURE_SPOT_RAW, COL_SPOT_ID, cameraColumns);
		}
		return measureSpotRawPrinter;
	}

	private CSVPrinter measureSpotBinPrinter() throws IOException {
		if (measureSpotBinPrinter == null) {
			measureSpotBinPrinter = openMeasurePrinter("measure_spot_" + binDescriptor, COL_SPOT_ID, cameraColumns);
		}
		return measureSpotBinPrinter;
	}

	private CSVPrinter measureSpotKymoRawPrinter() throws IOException {
		if (measureSpotKymoRawPrinter == null) {
			measureSpotKymoRawPrinter = openMeasurePrinter(MEASURE_SPOT_KYMO_RAW, COL_SPOT_ID, kymoColumns, true);
		}
		return measureSpotKymoRawPrinter;
	}

	private CSVPrinter measureSpotKymoBinPrinter() throws IOException {
		if (measureSpotKymoBinPrinter == null) {
			measureSpotKymoBinPrinter = openMeasurePrinter("measure_spot_kymo_" + binDescriptor, COL_SPOT_ID,
					kymoColumns, true);
		}
		return measureSpotKymoBinPrinter;
	}

	private CSVPrinter measureGroupRawPrinter() throws IOException {
		if (measureGroupRawPrinter == null) {
			String name = groupKymo ? MEASURE_SPOTGROUP_KYMO_RAW : MEASURE_SPOTGROUP_RAW;
			measureGroupRawPrinter = openMeasurePrinter(name, COL_GROUP_ID, groupColumns, groupKymo);
		}
		return measureGroupRawPrinter;
	}

	private CSVPrinter measureGroupBinPrinter() throws IOException {
		if (measureGroupBinPrinter == null) {
			String name = (groupKymo ? "measure_spotgroup_kymo_" : "measure_spotgroup_") + binDescriptor;
			measureGroupBinPrinter = openMeasurePrinter(name, COL_GROUP_ID, groupColumns, groupKymo);
		}
		return measureGroupBinPrinter;
	}

	private CSVPrinter openMeasurePrinter(String descriptor, String entityColumn, List<String> measureColumns)
			throws IOException {
		return openMeasurePrinter(descriptor, entityColumn, measureColumns, false);
	}

	private CSVPrinter openMeasurePrinter(String descriptor, String entityColumn, List<String> measureColumns,
			boolean includeTimeBasis) throws IOException {
		List<String> header = new ArrayList<>();
		header.add(CsvNormalizedExportSupport.COL_EXPERIMENT_ID);
		header.add(CsvNormalizedExportSupport.COL_CAGE_ID);
		header.add(entityColumn);
		header.add(CsvNormalizedExportSupport.COL_TIME_MIN);
		header.add(CsvNormalizedExportSupport.COL_FRAME_INDEX);
		if (includeTimeBasis) {
			header.add(COL_TIME_BASIS);
		}
		header.addAll(measureColumns);
		return openPrinter(descriptor, header.toArray(new String[0]));
	}

	private CSVPrinter openPrinter(String descriptor, String... header) throws IOException {
		Path file = folder.resolve(descriptor + ".csv");
		BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
				StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
		CSVFormat format = CSVFormat.DEFAULT.builder().setHeader(header).setSkipHeaderRecord(false).build();
		return new CSVPrinter(writer, format);
	}

	private static List<String> copy(List<String> cols) {
		return cols != null ? new ArrayList<>(cols) : new ArrayList<>();
	}

	private static String empty(String s) {
		return s != null ? s : "";
	}

	private static Double finiteOrNull(double v) {
		return Double.isFinite(v) ? v : null;
	}

	@Override
	public void close() throws IOException {
		closeQuietly(idspotPrinter);
		closeQuietly(idspotGroupPrinter);
		closeQuietly(measureSpotRawPrinter);
		closeQuietly(measureSpotBinPrinter);
		closeQuietly(measureSpotKymoRawPrinter);
		closeQuietly(measureSpotKymoBinPrinter);
		closeQuietly(measureGroupRawPrinter);
		closeQuietly(measureGroupBinPrinter);
		closeQuietly(preferencePrinter);
		closeQuietly(detectionRunsPrinter);
		closeQuietly(detectionParametersPrinter);
	}

	private static void closeQuietly(CSVPrinter printer) throws IOException {
		if (printer != null) {
			printer.flush();
			printer.close();
		}
	}
}
