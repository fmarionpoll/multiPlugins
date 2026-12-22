package plugins.fmp.multiSPOTS.dlg.fractions;

import static org.junit.Assert.*;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.FILTER;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jfree.data.xy.XYSeries;
import org.junit.Test;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.measurement.SpotSampleFlags;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;

public class NoFlyControlsTest {
	private final Experiment experiment = new Experiment();
	private final List<Input> inputs = new ArrayList<>();

	private Input add(int id, int flies, double initial, double last, int flag) {
		Cage cage = new Cage();
		cage.setCageID(id);
		cage.getProperties().setCageNFlies(flies);
		experiment.getCages().addCageIfUnique(cage);
		Spot spot = new Spot();
		spot.getProperties().setCageID(id);
		spot.getProperties().setCageRow(0);
		spot.getProperties().setCageColumn(1);
		spot.getProperties().setStimulus("caffeine");
		spot.getProperties().setConcentration("3 mM");
		SpotMethodResult data = new SpotMethodResult(FILTER.method, new double[] {0, 60, 120, 180},
				new double[4], "pixels", Collections.emptyMap(),
				Collections.singletonList(new SpotMeasuredQuantity(FILTER.quantity, "intensity",
						new double[] {initial, initial, initial, last}, new int[] {0, 0, 0, flag})));
		Input input = new Input(spot, Collections.singletonMap(FILTER, data));
		inputs.add(input);
		return input;
	}

	@Test public void comparesOnlyMatchingOtherZeroFlyCagesOnTheTargetsScale() {
		Input target = add(10, 0, 100, 0, 0);
		add(3, 0, 20, 10, 0);
		add(7, 0, 50, 40, 0);
		add(9, 1, 100, 0, 0);
		add(12, -1, 100, 0, 0);
		add(15, 0, 100, 0, 0).spot.getProperties().setCageColumn(2);
		add(18, 0, 100, 0, 0).spot.getProperties().setStimulus("sucrose");
		add(20, 0, 100, 0, 0).spot.getProperties().setConcentration("1 mM");
		add(22, 0, 100, 0, SpotSampleFlags.OCCLUDED);
		NoFlyControls controls = new NoFlyControls(experiment, inputs);
		assertEquals(-1, controls.flyCount(99));
		XYSeries series = controls.median(target, FILTER, 100);
		assertEquals(65, series.getY(3).doubleValue(), 1e-8);
	}

	@Test public void leavesMaskedTimesEmptyAndNeverUsesTheTargetAsItsOwnControl() {
		Input target = add(10, 0, 100, 80, 0);
		NoFlyControls controls = new NoFlyControls(experiment, inputs);
		assertNull(controls.median(target, FILTER, 100));
		add(1, 0, 80, 0, SpotSampleFlags.OCCLUDED);
		assertNull(controls.median(target, FILTER, 100).getY(3));
	}
}
