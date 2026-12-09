package plugins.fmp.multitools.tools;

import static org.junit.Assert.*;

import java.util.Collections;

import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.LazyExperiment;
import plugins.fmp.multitools.experiment.LazyExperiment.ExperimentMetadata;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.tools.toExcel.enums.EnumXLSColumnHeader;

public class DescriptorMemoryTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @BeforeClass public static void initializePreferences() {
        icy.preferences.IcyPreferences.init();
    }

    @Test public void descriptorScanLeavesMeasurementsAndComboEntryUnloaded() throws Exception {
        String results = folder.newFolder("results").getAbsolutePath();
        Experiment fixture = new Experiment();
        Cage cage = new Cage();
        cage.setCageID(0);
        fixture.getCages().getCageList().add(cage);
        Spot spot = new Spot();
        spot.getProperties().setName("spot_000_000");
        spot.getProperties().setCageID(0);
        spot.getProperties().setStimulus("sucrose");
        spot.getMethodMeasurements().put(new SpotMethodResult(SpotMeasurementMethod.FILTER,
                new double[] { 0 }, new double[] { 0 }, "fraction", Collections.emptyMap(),
                Collections.singletonList(new SpotMeasuredQuantity("signal", "intensity",
                        new double[] { 42 }, new int[] { 0 }))));
        fixture.getSpots().addSpot(spot);
        assertTrue(fixture.getCages().getPersistence().saveDescriptions(fixture.getCages(), results));
        assertTrue(fixture.getSpots().getPersistence().saveDescriptions(fixture.getSpots(), results));
        assertTrue(fixture.getSpots().getPersistence().saveMeasures(fixture.getSpots(), results));

        LazyExperiment entry = new LazyExperiment(new ExperimentMetadata(results, results, null));
        Experiment descriptions = DescriptorsIO.readCageSpotDescriptions(entry);
        assertEquals(1, descriptions.getSpots().getSpotList().size());
        assertTrue(descriptions.getSpots().getSpotList().get(0).getMethodMeasurements().snapshot().isEmpty());
        assertEquals(Collections.singletonList("sucrose"),
                DescriptorsIO.readCageSpotFieldValues(entry, EnumXLSColumnHeader.SPOT_STIM));
        assertFalse(entry.isLoaded());
        assertTrue(entry.getCages().getCageList().isEmpty());
        assertTrue(entry.getSpots().getSpotList().isEmpty());
    }
}
