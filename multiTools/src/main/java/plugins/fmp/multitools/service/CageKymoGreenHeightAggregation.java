package plugins.fmp.multitools.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import plugins.fmp.multitools.experiment.cage.CageSpotStimulusAggregation.StimulusConcKey;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.service.KymoAnalysisResult.SpotKymoSeries;
import plugins.fmp.multitools.tools.results.EnumResults;

/**
 * CODEX Cage-level kymograph aggregates of per-spot
 * {@code 1 − KYMO_GREEN_HEIGHT_RATIO}, grouped by (stimulus, concentration).
 * Each bin sums finite per-spot consumption values (same role as
 * {@code AGG_FILTER_DEPLETION} on camera traces).
 */
public final class CageKymoGreenHeightAggregation {

	public static final class SumSeries {
		public final StimulusConcKey key;
		public final double[] values;
		public final int nSpotsExposed;
		public final int[] validCounts;

		public SumSeries(StimulusConcKey key, double[] values, int nSpotsExposed, int[] validCounts) {
			this.key = key;
			this.values = values;
			this.nSpotsExposed = nSpotsExposed;
			this.validCounts = validCounts;
		}
	}

	private CageKymoGreenHeightAggregation() {
	}

	public static List<SumSeries> buildSumConsoByStimulusConc(List<SpotKymoSeries> rows, int nBins) {
		if (rows == null || rows.isEmpty() || nBins <= 0) {
			return List.of();
		}
		List<RatioSource> sources = new ArrayList<>(rows.size());
		for (SpotKymoSeries row : rows) {
			if (row == null) {
				continue;
			}
			sources.add(new RatioSource(row.spot, row.greenHeightRatio));
		}
		return buildSumConsoByStimulusConcFromSources(sources, nBins);
	}

	/**
	 * Builds stimulus/conc sums from persisted per-spot {@link Spot} kymograph
	 * h/h_max series.
	 */
	public static List<SumSeries> buildSumConsoByStimulusConcFromSpots(List<Spot> spots, int nBins) {
		if (spots == null || spots.isEmpty() || nBins <= 0) {
			return List.of();
		}
		List<RatioSource> sources = new ArrayList<>(spots.size());
		for (Spot spot : spots) {
			if (spot == null) {
				continue;
			}
			double[] ratio = spot.getGreenMaskHeightToPeakRatio().getValues();
			sources.add(new RatioSource(spot, ratio));
		}
		return buildSumConsoByStimulusConcFromSources(sources, nBins);
	}

	/**
	 * Same stimulus/conc sums from persisted per-spot line ratios.
	 */
	public static List<SumSeries> buildSumConsoByStimulusConcFromLineRatios(List<Spot> spots, int nBins) {
		return buildSumConsoByStimulusConcFromMeasure(spots, nBins, EnumResults.X_LINE_RATIO);
	}

	/** Same stimulus/conc sums from persisted per-spot rim ratios. */
	public static List<SumSeries> buildSumConsoByStimulusConcFromRimRatios(List<Spot> spots, int nBins) {
		return buildSumConsoByStimulusConcFromMeasure(spots, nBins, EnumResults.RIM_LINE_RATIO);
	}

	public static List<SumSeries> sumsFor(List<Spot> spots, int nBins, EnumResults aggregateType) {
		if (aggregateType == EnumResults.AGG_LINE_X_DEPLETION) {
			return buildSumConsoByStimulusConcFromLineRatios(spots, nBins);
		}
		if (aggregateType == EnumResults.AGG_LINE_RIM_DEPLETION) {
			return buildSumConsoByStimulusConcFromRimRatios(spots, nBins);
		}
		return buildSumConsoByStimulusConcFromSpots(spots, nBins);
	}

	public static EnumResults sourceOf(EnumResults aggregateType) {
		if (aggregateType == EnumResults.AGG_LINE_X_DEPLETION) {
			return EnumResults.X_LINE_RATIO;
		}
		if (aggregateType == EnumResults.AGG_LINE_RIM_DEPLETION) {
			return EnumResults.RIM_LINE_RATIO;
		}
		return EnumResults.KYMO_GREEN_HEIGHT_RATIO;
	}

	private static List<SumSeries> buildSumConsoByStimulusConcFromMeasure(List<Spot> spots, int nBins,
			EnumResults measure) {
		if (spots == null || spots.isEmpty() || nBins <= 0) {
			return List.of();
		}
		List<RatioSource> sources = new ArrayList<>(spots.size());
		for (Spot spot : spots) {
			if (spot == null || spot.getMeasurements(measure) == null) {
				continue;
			}
			sources.add(new RatioSource(spot, spot.getMeasurements(measure).getValues()));
		}
		return buildSumConsoByStimulusConcFromSources(sources, nBins);
	}

	private static final class RatioSource {
		final Spot spot;
		final double[] ratio;

		RatioSource(Spot spot, double[] ratio) {
			this.spot = spot;
			this.ratio = ratio;
		}
	}

	private static List<SumSeries> buildSumConsoByStimulusConcFromSources(List<RatioSource> sources, int nBins) {
		if (sources == null || sources.isEmpty() || nBins <= 0) {
			return List.of();
		}
		Set<StimulusConcKey> keys = new LinkedHashSet<>();
		for (RatioSource src : sources) {
			StimulusConcKey k = keyForSpot(src.spot);
			if (k != null) {
				keys.add(k);
			}
		}
		List<SumSeries> out = new ArrayList<>(keys.size());
		for (StimulusConcKey k : keys) {
			double[] sum = new double[nBins];
			for (int j = 0; j < nBins; j++) {
				sum[j] = Double.NaN;
			}
			int[] validCounts = new int[nBins];
			int nExposed = 0;
			for (RatioSource src : sources) {
				if (src == null || !k.equals(keyForSpot(src.spot))) {
					continue;
				}
				nExposed++;
				double[] ratio = src.ratio;
				int len = ratio != null ? Math.min(nBins, ratio.length) : 0;
				for (int j = 0; j < len; j++) {
					double v = ratio[j];
					if (!Double.isFinite(v)) {
						continue;
					}
					double conso = 1.0 - v;
					if (!Double.isFinite(sum[j])) {
						sum[j] = 0.0;
					}
					sum[j] += conso;
					validCounts[j]++;
				}
			}
			if (nExposed > 0) {
				out.add(new SumSeries(k, sum, nExposed, validCounts));
			}
		}
		return out;
	}

	private static StimulusConcKey keyForSpot(Spot spot) {
		if (spot == null || spot.getProperties() == null) {
			return new StimulusConcKey("", "");
		}
		return new StimulusConcKey(spot.getProperties().getStimulus(), spot.getProperties().getConcentration());
	}
}
