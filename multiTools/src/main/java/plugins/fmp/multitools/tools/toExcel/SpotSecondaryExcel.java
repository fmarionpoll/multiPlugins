package plugins.fmp.multitools.tools.toExcel;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import icy.gui.frame.progress.ProgressFrame;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Aggregate;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.tools.DescriptorsIO;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.config.ExcelExportConstants;
import plugins.fmp.multitools.tools.toExcel.enums.EnumXLSColumnHeader;
import plugins.fmp.multitools.tools.toExcel.utils.SpotExcelTimeline;
import plugins.fmp.multitools.tools.toExcel.utils.XLSUtils;

/** Wide Excel layout for the saved fractions and cage aggregates. */
final class SpotSecondaryExcel {
	private static final EnumXLSColumnHeader[] DESCRIPTORS = { EnumXLSColumnHeader.PATH, EnumXLSColumnHeader.DATE,
			EnumXLSColumnHeader.EXP_ID, EnumXLSColumnHeader.CAM, EnumXLSColumnHeader.EXP_EXPT,
			EnumXLSColumnHeader.EXP_STIM1, EnumXLSColumnHeader.EXP_CONC1, EnumXLSColumnHeader.EXP_STIM2,
			EnumXLSColumnHeader.EXP_CONC2, EnumXLSColumnHeader.EXP_STRAIN, EnumXLSColumnHeader.EXP_SEX,
			EnumXLSColumnHeader.CAGEID, EnumXLSColumnHeader.CAGEPOS, EnumXLSColumnHeader.CAGE_NFLIES,
			EnumXLSColumnHeader.CAGE_STRAIN, EnumXLSColumnHeader.CAGE_SEX, EnumXLSColumnHeader.CAGE_AGE,
			EnumXLSColumnHeader.CAGE_COMMENT, EnumXLSColumnHeader.CAM_SAMPLE_S, EnumXLSColumnHeader.ANALYSIS_BIN_S,
			EnumXLSColumnHeader.ANALYSIS_NFRAMES, EnumXLSColumnHeader.SPOT_VOLUME, EnumXLSColumnHeader.SPOT_STIM,
			EnumXLSColumnHeader.SPOT_CONC, EnumXLSColumnHeader.DUM5 };

	private SpotSecondaryExcel() {
	}

	static void write(SXSSFWorkbook workbook, List<Experiment> experiments, ResultsOptions options,
			boolean includeFractions, boolean includeAggregates) throws IOException {
		WideSheet fractions = includeFractions ? new WideSheet("fractions", descriptorLabels(true)) : null;
		WideSheet aggregates = includeAggregates ? new WideSheet("aggregates", descriptorLabels(false)) : null;
		ProgressFrame progress = new ProgressFrame("Export saved consumption");
		progress.setLength(experiments.size());
		try {
			for (Experiment exp : experiments) {
				progress.setMessage(exp.getResultsDirectory());
				Result saved = SpotSecondaryExport.requireSaved(exp);
				Experiment descriptions = DescriptorsIO.readCageSpotDescriptions(exp);
				Map<EnumXLSColumnHeader, String> experimentFields = experimentFields(exp);
				Map<Integer, Map<String, Double>> volumes = new HashMap<>();
				for (Spot spot : descriptions.getSpots().getSpotList()) {
					volumes.computeIfAbsent(spot.getProperties().getCageID(), key -> new HashMap<>())
							.put(spot.getName(), spot.getProperties().getSpotVolume());
				}
				if (fractions != null) {
					fractions.startExperiment();
					for (Fraction fraction : saved.fractions) {
						Fraction f = options.keepSpotFractionGaps ? fraction.withoutInterpolatedGaps() : fraction;
						if (f.excluded || SpotSecondaryExport.excludeCage(descriptions, options, f.cage)) {
							continue;
						}
						double volume = volumes.getOrDefault(f.cage, Collections.emptyMap())
								.getOrDefault(f.spot, Double.NaN);
						Cage cage = descriptions.getCages().getCageFromID(f.cage);
						fractions.addSeries(describe(experimentFields, cage, f.cage, f.stimulus, f.concentration,
								volume, "fraction consumed", f.spot), f.times, f.consumed);
					}
				}
				if (aggregates != null) {
					aggregates.startExperiment();
					for (Aggregate a : saved.aggregates) {
						if (SpotSecondaryExport.excludeCage(descriptions, options, a.cage)) {
							continue;
						}
						Map<String, Double> cageVolumes = volumes.getOrDefault(a.cage, Collections.emptyMap());
						double volume = a.members.stream().mapToDouble(name -> cageVolumes.getOrDefault(name, Double.NaN))
								.filter(Double::isFinite).average().orElse(Double.NaN);
						Cage cage = descriptions.getCages().getCageFromID(a.cage);
						aggregates.addSeries(describe(experimentFields, cage, a.cage, a.stimulus, a.concentration,
								volume, Integer.toString(a.expectedSpots), null), a.times, a.consumed);
					}
				}
				progress.incPosition();
			}
			progress.setMessage("Writing Excel sheets");
			if (fractions != null) {
				fractions.write(workbook, options);
			}
			if (aggregates != null) {
				aggregates.write(workbook, options);
			}
		} finally {
			progress.close();
		}
	}

	private static Map<EnumXLSColumnHeader, String> experimentFields(Experiment exp) {
		exp.loadExperimentDescriptors();
		Map<EnumXLSColumnHeader, String> fields = new EnumMap<>(EnumXLSColumnHeader.class);
		for (EnumXLSColumnHeader header : DESCRIPTORS) {
			if (header.getValue() <= EnumXLSColumnHeader.EXP_SEX.getValue()) {
				fields.put(header, exp.getExperimentField(header));
			}
		}
		if (fields.get(EnumXLSColumnHeader.DATE).isEmpty() && exp.getSeqCamData() != null) {
			long first = exp.getSeqCamData().getFirstImageMs();
			if (first > 0) {
				fields.put(EnumXLSColumnHeader.DATE, new SimpleDateFormat("MM/dd/yyyy").format(new Date(first)));
			}
		}
		double cameraSeconds = exp.getCameraSampleIntervalSec();
		double analysisSeconds = exp.getAnalysisBinSec();
		int frames = exp.getAnalysisFrameCount();
		fields.put(EnumXLSColumnHeader.CAM_SAMPLE_S, cameraSeconds > 0 ? Double.toString(cameraSeconds) : "");
		fields.put(EnumXLSColumnHeader.ANALYSIS_BIN_S, analysisSeconds > 0 ? Double.toString(analysisSeconds) : "");
		fields.put(EnumXLSColumnHeader.ANALYSIS_NFRAMES, frames > 0 ? Integer.toString(frames) : "");
		return fields;
	}

	private static String[] descriptorLabels(boolean fraction) {
		String[] labels = new String[DESCRIPTORS.length + (fraction ? 1 : 0)];
		for (int i = 0; i < DESCRIPTORS.length; i++) {
			labels[i] = DESCRIPTORS[i].getName();
		}
		if (fraction) {
			labels[DESCRIPTORS.length] = "Spot";
		}
		return labels;
	}

	private static String[] describe(Map<EnumXLSColumnHeader, String> experimentFields, Cage cage, int cageId,
			String stimulus, String concentration, double volume, String measure, String spot) {
		Map<EnumXLSColumnHeader, String> fields = new EnumMap<>(experimentFields);
		fields.put(EnumXLSColumnHeader.CAGEID, Integer.toString(cageId));
		fields.put(EnumXLSColumnHeader.CAGEPOS, Integer.toString(cageId));
		if (cage != null) {
			fields.put(EnumXLSColumnHeader.CAGE_NFLIES, cage.getField(EnumXLSColumnHeader.CAGE_NFLIES));
			fields.put(EnumXLSColumnHeader.CAGE_STRAIN, cage.getField(EnumXLSColumnHeader.CAGE_STRAIN));
			fields.put(EnumXLSColumnHeader.CAGE_SEX, cage.getField(EnumXLSColumnHeader.CAGE_SEX));
			fields.put(EnumXLSColumnHeader.CAGE_AGE, cage.getField(EnumXLSColumnHeader.CAGE_AGE));
			fields.put(EnumXLSColumnHeader.CAGE_COMMENT, cage.getProperties().getComment());
		}
		fields.put(EnumXLSColumnHeader.SPOT_VOLUME, Double.isFinite(volume) ? Double.toString(volume) : "");
		fields.put(EnumXLSColumnHeader.SPOT_STIM, stimulus);
		fields.put(EnumXLSColumnHeader.SPOT_CONC, concentration);
		fields.put(EnumXLSColumnHeader.DUM5, measure);
		String[] values = new String[DESCRIPTORS.length + (spot == null ? 0 : 1)];
		for (int i = 0; i < DESCRIPTORS.length; i++) {
			values[i] = fields.get(DESCRIPTORS[i]);
		}
		if (spot != null) {
			values[DESCRIPTORS.length] = spot;
		}
		return values;
	}

	static final class WideSheet {
		private final String name;
		private final String[] headers;
		private final List<Series> series = new ArrayList<>();
		private double lastSampleMs = -1;

		WideSheet(String name, String[] headers) {
			this.name = name;
			this.headers = headers;
		}

		void startExperiment() {
			series.add(null);
			series.add(null);
		}

		void addSeries(String[] descriptors, double[] times, double[] values) {
			series.add(new Series(descriptors, times, values));
			if (times.length > 0) {
				lastSampleMs = Math.max(lastSampleMs, Math.nextUp(times[times.length - 1] * 1000));
			}
		}

		void write(SXSSFWorkbook workbook, ResultsOptions options) throws IOException {
			int step = options.buildExcelStepMs;
			if (step <= 0) {
				throw new IOException("The Excel bin interval must be positive.");
			}
			long start = options.fixedIntervals ? Math.max(0L, options.startAll_Ms) : 0L;
			double end = options.fixedIntervals ? Math.min(lastSampleMs, options.endAll_Ms) : lastSampleMs;
			double bins = end < start ? 0 : Math.floor((end - start) / step) + 1;
			SpreadsheetVersion excel = SpreadsheetVersion.EXCEL2007;
			int seriesLength = series.size() + 1;
			int maxBins = (options.transpose ? excel.getMaxColumns() : excel.getMaxRows()) - headers.length;
			if (bins > maxBins) {
				throw new IOException("Too many Excel time bins for " + name + ". Increase the bin interval or shorten the export range.");
			}
			if (seriesLength > (options.transpose ? excel.getMaxRows() : excel.getMaxColumns())) {
				throw new IOException("Too many " + name + " series for one Excel sheet. Export fewer experiments.");
			}

			int timeLength = headers.length + (int) bins;
			SXSSFSheet sheet = workbook.createSheet(name);
			// Write in physical row order so the streaming workbook can flush completed rows.
			int rows = options.transpose ? seriesLength : timeLength;
			int cols = options.transpose ? timeLength : seriesLength;
			for (int row = 0; row < rows; row++) {
				for (int col = 0; col < cols; col++) {
					int x = options.transpose ? row : col;
					int y = options.transpose ? col : row;
					long time = start + (long) (y - headers.length) * step;
					writeCell(sheet, x, y, time, options);
				}
			}
		}

		private void writeCell(SXSSFSheet sheet, int x, int y, long time, ResultsOptions options) {
			if (x == 0) {
				String label = y < headers.length ? headers[y]
						: SpotExcelTimeline.formatElapsedColumnHeader(time, options.buildExcelUnitMs);
				XLSUtils.setValue(sheet, x, y, options.transpose, label);
				return;
			}
			Series data = series.get(x - 1);
			if (data == null) {
				if (y == 0) {
					XLSUtils.setValue(sheet, x, y, options.transpose, ExcelExportConstants.SHEET_SEPARATOR);
				}
			} else if (y < headers.length) {
				String descriptor = data.descriptors[y];
				if (descriptor != null && !descriptor.isEmpty()) {
					XLSUtils.setValue(sheet, x, y, options.transpose, descriptor);
				}
			} else {
				double value = SpotExcelTimeline.interpolateKnownSamples(data.times, data.values, time / 1000.0);
				if (Double.isFinite(value)) {
					XLSUtils.setValue(sheet, x, y, options.transpose, value);
				}
			}
		}
	}

	private static final class Series {
		final String[] descriptors;
		final double[] times;
		final double[] values;

		Series(String[] descriptors, double[] times, double[] values) {
			this.descriptors = descriptors;
			this.times = times;
			this.values = values;
		}
	}
}
