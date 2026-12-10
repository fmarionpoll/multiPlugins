package plugins.fmp.multitools.tools.toExcel.csv;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotProperties;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Aggregate;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.timebase.FrameTimeScale;
import plugins.fmp.multitools.tools.ColorUtils;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.NormalizedExportSupport;
import plugins.fmp.multitools.tools.toExcel.utils.SpotExcelTimeline;

/** Place the common consumption snapshot in the normalized spot CSV package. */
public final class CsvSecondarySpotExport {
	private static final String FRACTION = "fraction_consumed";
	private static final String SUM = "sum_consumed";
	public static final List<String> FRACTION_COLUMNS = Collections.unmodifiableList(Arrays.asList(
			FRACTION, "lower_bound", "upper_bound", "flags", "review", "calculation_id"));
	public static final List<String> AGGREGATE_COLUMNS = Collections.unmodifiableList(Arrays.asList(
			SUM, SUM + "_n_valid", "supported_subtotal", "lower_bound", "upper_bound",
			"expected_spots", "unresolved_spots", "calculation_id"));

	private CsvSecondarySpotExport() {
	}

	public static void writeExperiment(Experiment exp, Experiment descriptions, ResultsOptions options,
			String series, Result saved, boolean fractions, boolean aggregates, CsvNormalizedExportSupport descriptors,
			CsvNormalizedSpotExportSupport csv) throws IOException {
		String expKey = NormalizedExportSupport.buildExpKey(exp, series);
		FrameTimeScale clock = exp.getFrameTimeScale();
		if (clock == null || clock.isEmpty()) {
			clock = FrameTimeScale.load(exp.getResultsDirectory());
		}
		long[] frames = clock == null ? new long[0] : clock.getRelativeMs();
		Map<Integer, Map<String, Spot>> spots = new HashMap<>();
		if (fractions) {
			for (Cage cage : descriptions.getCages().getCageList()) {
				cage.updateSpotsStimulus_i(descriptions.getSpots());
			}
		}
		for (Spot spot : descriptions.getSpots().getSpotList()) {
			spots.computeIfAbsent(spot.getProperties().getCageID(), key -> new HashMap<>()).put(spot.getName(), spot);
		}
		descriptors.ensureDescriptors(exp, series, null, null);
		Set<Integer> describedCages = new HashSet<>();
		String calculationId = saved.descriptor.id;
		if (fractions) {
			for (Fraction fraction : saved.fractions) {
				Fraction f = options.keepSpotFractionGaps ? fraction.withoutInterpolatedGaps() : fraction;
				Cage cage = descriptions.getCages().getCageFromID(f.cage);
				if (f.excluded || excludeCage(options, cage)) {
					continue;
				}
				if (cage != null && describedCages.add(f.cage)) {
					descriptors.ensureDescriptors(exp, series, cage, null);
				}
				Spot spot = spots.getOrDefault(f.cage, Collections.emptyMap()).get(f.spot);
				String spotId = ensureIdspot(csv, expKey, cage, spot, f);
				Map<String, Object> values = new HashMap<>();
				values.put("review", f.review.name());
				values.put("calculation_id", calculationId);
				for (int i = 0; i < f.times.length; i++) {
					double time = f.times[i];
					if (inWindow(options, time)) {
						values.put(FRACTION, f.consumed[i]);
						values.put("lower_bound", f.lower[i]);
						values.put("upper_bound", f.upper[i]);
						values.put("flags", f.flags[i]);
						csv.writeSpotRow(false, false, expKey, f.cage, spotId, time / 60, frameIndex(frames, time),
								null, values);
					}
				}
				writeBins(options, f.times, f.consumed, (time, value, sample) ->
						csv.writeSpotRow(false, true, expKey, f.cage, spotId, time / 60,
								sample ? frameIndex(frames, time) : null, null, Collections.singletonMap(FRACTION, value)));
			}
		}
		if (aggregates) {
			Map<Integer, List<Aggregate>> byCage = new LinkedHashMap<>();
			for (Aggregate a : saved.aggregates) {
				Cage cage = descriptions.getCages().getCageFromID(a.cage);
				if (excludeCage(options, cage)) {
					continue;
				}
				if (cage != null && describedCages.add(a.cage)) {
					descriptors.ensureDescriptors(exp, series, cage, null);
				}
				byCage.computeIfAbsent(a.cage, key -> new ArrayList<>()).add(a);
				Map<String, Spot> cageSpots = spots.getOrDefault(a.cage, Collections.emptyMap());
				double volume = a.members.stream().filter(cageSpots::containsKey)
						.mapToDouble(name -> cageSpots.get(name).getProperties().getSpotVolume())
						.filter(Double::isFinite).average().orElse(Double.NaN);
				String groupId = groupId(a.stimulus, a.concentration);
				csv.ensureIdspotGroup(expKey, a.cage, groupId, a.stimulus, a.concentration, a.expectedSpots, volume);
				writeAggregate(csv, options, expKey, calculationId, frames, a, groupId);
			}
			writePreferences(csv, options, expKey, frames, saved.fractions, byCage);
		}
	}

	private static String ensureIdspot(CsvNormalizedSpotExportSupport csv, String expKey, Cage cage, Spot spot,
			Fraction f) throws IOException {
		String spotId = spot == null ? f.spot : CsvNormalizedSpotExport.buildSpotId(spot);
		int flies = cage == null ? -1 : cage.getProperties().getCageNFlies();
		if (spot == null) {
			csv.ensureIdspot(expKey, f.cage, spotId, f.spot, -1, -1, Double.NaN, -1, f.stimulus, f.concentration,
					"", flies, "");
		} else {
			SpotProperties p = spot.getProperties();
			String color = ColorUtils.getFriendlyColorName(CsvNormalizedSpotExport.spotColor(spot));
			csv.ensureIdspot(expKey, f.cage, spotId, f.spot, p.getCageRow(), p.getCageColumn(), p.getSpotVolume(),
					p.getSpotNPixels(), f.stimulus, f.concentration, color, flies, p.getStimulusI());
		}
		return spotId;
	}

	private static void writeAggregate(CsvNormalizedSpotExportSupport csv, ResultsOptions options, String expKey,
			String calculationId, long[] frames, Aggregate a, String groupId) throws IOException {
		Map<String, Object> values = new HashMap<>();
		values.put("expected_spots", a.expectedSpots);
		values.put("calculation_id", calculationId);
		for (int i = 0; i < a.times.length; i++) {
			double time = a.times[i];
			if (inWindow(options, time)) {
				values.put(SUM, a.consumed[i]);
				values.put(SUM + "_n_valid", a.expectedSpots - a.unresolved[i]);
				values.put("supported_subtotal", a.subtotal[i]);
				values.put("lower_bound", a.lower[i]);
				values.put("upper_bound", a.upper[i]);
				values.put("unresolved_spots", a.unresolved[i]);
				csv.writeGroupRow(false, expKey, a.cage, groupId, time / 60, frameIndex(frames, time), null, values);
			}
		}
		writeBins(options, a.times, a.consumed, (time, value, sample) ->
				csv.writeGroupRow(true, expKey, a.cage, groupId, time / 60,
						sample ? frameIndex(frames, time) : null, null, Collections.singletonMap(SUM, value)));
	}

	private static void writePreferences(CsvNormalizedSpotExportSupport csv, ResultsOptions options, String expKey,
			long[] frames, List<Fraction> fractions, Map<Integer, List<Aggregate>> byCage) throws IOException {
		Map<Integer, Set<String>> configured = new HashMap<>();
		for (Fraction f : fractions) {
			configured.computeIfAbsent(f.cage, key -> new HashSet<>()).add(groupId(f.stimulus, f.concentration));
		}
		for (Map.Entry<Integer, List<Aggregate>> entry : byCage.entrySet()) {
			List<Aggregate> pair = entry.getValue();
			if (pair.size() != 2 || configured.get(entry.getKey()).size() != 2) {
				continue;
			}
			pair.sort(Comparator.comparing((Aggregate a) -> a.stimulus).thenComparing(a -> a.concentration));
			Aggregate a = pair.get(0);
			Aggregate b = pair.get(1);
			String groupA = groupId(a.stimulus, a.concentration);
			String groupB = groupId(b.stimulus, b.concentration);
			int i = 0;
			int j = 0;
			while (i < a.times.length || j < b.times.length) {
				double timeA = i < a.times.length ? a.times[i] : Double.POSITIVE_INFINITY;
				double timeB = j < b.times.length ? b.times[j] : Double.POSITIVE_INFINITY;
				double time = Math.min(timeA, timeB);
				int sampleA = time == timeA ? i++ : -1;
				int sampleB = time == timeB ? j++ : -1;
				if (inWindow(options, time)) {
					double sumA = sampleA < 0 ? Double.NaN : a.consumed[sampleA];
					double sumB = sampleB < 0 ? Double.NaN : b.consumed[sampleB];
					int countA = sampleA < 0 ? 0 : a.expectedSpots - a.unresolved[sampleA];
					int countB = sampleB < 0 ? 0 : b.expectedSpots - b.unresolved[sampleB];
					csv.writePreference(expKey, a.cage, groupA, groupB, time / 60, frameIndex(frames, time), null, SUM,
							sumA, sumB, Double.isFinite(sumA) ? a.expectedSpots : countA,
							Double.isFinite(sumB) ? b.expectedSpots : countB);
				}
			}
		}
	}

	private static String groupId(String stimulus, String concentration) {
		return groupIdPart(stimulus) + "__" + groupIdPart(concentration);
	}

	private static String groupIdPart(String value) {
		return value.replace("%", "%25").replace("_", "%5F");
	}

	private static boolean excludeCage(ResultsOptions options, Cage cage) {
		return options.onlyalive && cage != null && cage.getProperties().getCageNFlies() < 1;
	}

	private static boolean inWindow(ResultsOptions options, double seconds) {
		return !options.fixedIntervals
				|| (seconds >= options.startAll_Ms / 1000.0 && seconds <= options.endAll_Ms / 1000.0);
	}

	private static Integer frameIndex(long[] frames, double seconds) {
		long ms = Math.round(seconds * 1000);
		if (ms / 1000.0 != seconds) {
			return null;
		}
		int index = Arrays.binarySearch(frames, ms);
		if (index < 0 || (index > 0 && frames[index - 1] == ms)
				|| (index + 1 < frames.length && frames[index + 1] == ms)) {
			return null;
		}
		return index;
	}

	private static void writeBins(ResultsOptions options, double[] times, double[] values, BinWriter writer)
			throws IOException {
		if (!options.forceCsvBinGrid || times.length == 0) {
			return;
		}
		long step = options.buildExcelStepMs > 0 ? options.buildExcelStepMs : 60_000L;
		long start = options.fixedIntervals ? Math.max(0L, options.startAll_Ms) : 0L;
		double end = times[times.length - 1];
		if (options.fixedIntervals) {
			end = Math.min(end, options.endAll_Ms / 1000.0);
		}
		for (long ms = start; ms / 1000.0 <= end; ms += step) {
			double time = ms / 1000.0;
			double value = SpotExcelTimeline.interpolateKnownSamples(times, values, time);
			if (Double.isFinite(value)) {
				writer.write(time, value, Arrays.binarySearch(times, time) >= 0);
			}
			if (ms > Long.MAX_VALUE - step) {
				break;
			}
		}
	}

	@FunctionalInterface
	private interface BinWriter {
		void write(double time, double value, boolean sample) throws IOException;
	}
}
