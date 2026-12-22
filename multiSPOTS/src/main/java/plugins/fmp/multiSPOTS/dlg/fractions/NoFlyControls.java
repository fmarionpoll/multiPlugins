package plugins.fmp.multiSPOTS.dlg.fractions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jfree.data.xy.XYSeries;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.measurement.FilteredSignalValidity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Source;

/** Display-only comparison with other cages in the same experiment. */
final class NoFlyControls {
	static final NoFlyControls NONE = new NoFlyControls(null, Collections.emptyList());
	private final Experiment experiment;
	private final List<Input> inputs;

	NoFlyControls(Experiment experiment, List<Input> inputs) {
		this.experiment = experiment;
		this.inputs = inputs;
	}

	int flyCount(int id) {
		if (experiment == null || experiment.getCages() == null) return -1;
		Cage cage = experiment.getCages().getCageFromID(id);
		return cage == null || cage.getProperties() == null ? -1 : cage.getProperties().getCageNFlies();
	}

	XYSeries median(Input target, Source source, double reference) {
		if (!(reference > 0) || inputs.isEmpty()) return null;
		Map<Double, List<Double>> samples = new HashMap<>();
		for (Input candidate : inputs) {
			SpotMethodResult data = candidate.primary.get(source);
			if (data == null || !target.matchesControlPosition(candidate)
					|| flyCount(candidate.spot.getProperties().getCageID()) != 0) continue;
			double base = SpotSecondaryCalculator.initialReference(source, data);
			if (!(base > 0)) continue;
			double[] times = data.getTimesSeconds();
			double[] raw = data.getQuantity(source.quantity).getRawValues();
			int[] flags = FilteredSignalValidity.flags(data, source.quantity);
			double[] visible = data.getQuantities().containsKey("blue_visibility")
					? data.getQuantity("blue_visibility").getRawValues() : null;
			for (int i = 0; i < times.length; i++) {
				if (flags[i] != 0 || !Double.isFinite(raw[i]) || (visible != null && visible[i] < .85)) continue;
				samples.computeIfAbsent(times[i], key -> new ArrayList<>()).add(raw[i] / base);
			}
		}
		if (samples.isEmpty()) return null;
		XYSeries series = new XYSeries("No-fly median", false);
		boolean available = false;
		for (double time : target.primary.get(source).getTimesSeconds()) {
			List<Double> values = samples.get(time);
			Double value = values == null ? null : Double.valueOf(reference * SpotSecondaryCalculator.quantile(values, .5));
			if (value != null) available = true;
			series.add(time / 60, value);
		}
		return available ? series : null;
	}
}
