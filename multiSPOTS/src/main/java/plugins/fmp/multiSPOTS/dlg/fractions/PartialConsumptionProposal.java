package plugins.fmp.multiSPOTS.dlg.fractions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import plugins.fmp.multitools.experiment.spot.measurement.FilteredSignalValidity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Calibration;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Settings;

/** A review suggestion for one sustained drop from intact to a stable partial level. */
final class PartialConsumptionProposal {
	private static final int PLATEAU_WINDOW = 10;
	private static final int MIN_PLATEAU_SAMPLES = 5;

	final int firstConsumedFrame;
	final double consumed;

	private PartialConsumptionProposal(int firstConsumedFrame, double consumed) {
		this.firstConsumedFrame = firstConsumedFrame;
		this.consumed = consumed;
	}

	String description() {
		return String.format(Locale.ROOT, "Image filter proposal, frame %d, %.1f%% consumed", firstConsumedFrame,
				consumed * 100);
	}

	static PartialConsumptionProposal suggest(SpotMethodResult filter, Calibration calibration, double[] clock,
			Settings settings) {
		if (filter == null || calibration == null || clock.length == 0) return null;
		String quantity = SpotSecondaryInputLoader.FILTER.quantity;
		if (!filter.getQuantities().containsKey(quantity)) return null;
		double[] times = filter.getTimesSeconds();
		double[] values = filter.getQuantity(quantity).getRawValues();
		int[] flags = FilteredSignalValidity.flags(filter, quantity);
		List<Integer> usable = new ArrayList<>();
		for (int i = 0; i < values.length; i++) {
			if (flags[i] == 0 && Double.isFinite(values[i])) usable.add(i);
		}
		int count = usable.size();
		if (count < 2 * PLATEAU_WINDOW || usable.get(0) >= PLATEAU_WINDOW
				|| values.length - 1 - usable.get(count - 1) >= PLATEAU_WINDOW) return null;

		double intact = edgeMedian(values, usable.subList(0, PLATEAU_WINDOW));
		double partial = edgeMedian(values, usable.subList(count - PLATEAU_WINDOW, count));
		double span = calibration.hmax - calibration.hmin;
		double remaining = (partial - calibration.hmin) / span;
		double drop = intact - partial;
		if ((intact - calibration.hmin) / span < settings.intactRatio || remaining <= settings.emptyRatio
				|| remaining >= settings.intactRatio || drop < .10 * span) return null;

		double midpoint = (intact + partial) / 2;
		int split = count;
		while (split > 0 && values[usable.get(split - 1)] < midpoint) split--;
		if (split < PLATEAU_WINDOW || count - split < PLATEAU_WINDOW) return null;
		int firstLower = usable.get(split);
		if (firstLower - usable.get(split - 1) > PLATEAU_WINDOW) return null;
		double tolerance = Math.min(.10 * span, .30 * drop);
		if (!stable(values, usable.subList(0, split), intact, tolerance)
				|| !stable(values, usable.subList(split, count), partial, tolerance)) return null;

		int frame = CalculateSpotConsumptionPanel.nearestCameraFrame(clock, times[firstLower]);
		if (frame == 0 || frame == clock.length - 1) return null;
		double level = localPlateau(times, values, flags, clock[frame], clock[clock.length - 1]);
		double levelRemaining = (level - calibration.hmin) / span;
		if (!Double.isFinite(level) || Math.abs(level - partial) > tolerance || levelRemaining <= settings.emptyRatio
				|| levelRemaining >= settings.intactRatio) return null;
		return new PartialConsumptionProposal(frame, Math.round((1 - levelRemaining) * 10000) / 10000.0);
	}

	static double localPlateau(double[] times, double[] values, int[] flags, double start, double end) {
		int first = Arrays.binarySearch(times, start);
		if (first < 0) first = -first - 1;
		List<Double> samples = new ArrayList<>(PLATEAU_WINDOW);
		int limit = Math.min(times.length, first + PLATEAU_WINDOW);
		for (int i = first; i < limit && times[i] <= end; i++) {
			if (flags[i] == 0 && Double.isFinite(values[i])) samples.add(values[i]);
		}
		return samples.size() < MIN_PLATEAU_SAMPLES ? Double.NaN : SpotSecondaryCalculator.quantile(samples, .5);
	}

	private static double edgeMedian(double[] values, List<Integer> indices) {
		List<Double> samples = new ArrayList<>(indices.size());
		for (int i : indices) samples.add(values[i]);
		return SpotSecondaryCalculator.quantile(samples, .5);
	}

	private static boolean stable(double[] values, List<Integer> indices, double level, double tolerance) {
		int close = 0;
		for (int i : indices) if (Math.abs(values[i] - level) <= tolerance) close++;
		return close >= .90 * indices.size();
	}
}
