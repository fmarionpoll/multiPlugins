package plugins.fmp.multitools.experiment.spot.measurement;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class FilteredSignalValidityTest {
    private SpotMethodResult source(String quantity, double[] raw, int[] flags, double[] fly, boolean[] manual) {
        double[] times = new double[raw.length]; for (int i = 0; i < times.length; i++) times[i] = i * 20;
        return new SpotMethodResult(SpotMeasurementMethod.FILTER, times, fly, "covered_pixels",
                Collections.singletonMap("minimum_fly_pixels", "10"), Collections.singletonList(
                        new SpotMeasuredQuantity(quantity, "intensity", raw, flags, manual)));
    }
    @Test public void stableDepositSignalSurvivesInsectPixelsAtTheRoiEdge() {
        double[] raw = {100, 98, 99, 97, 40, 0}; int[] flags = {0, 1, 1, 1, 1, 0};
        SpotMethodResult result = source("thresholded_signal", raw, flags, new double[] {0, 20, 20, 20, 20, 0}, new boolean[6]);
        assertArrayEquals(new int[] {0, 0, 0, 0, 1, 0}, FilteredSignalValidity.flags(result, "thresholded_signal"));
        assertArrayEquals(flags, result.getQuantity("thresholded_signal").getAcquisitionFlags());
        assertArrayEquals(raw, result.getQuantity("thresholded_signal").getRawValues(), 0);
        assertArrayEquals(new double[] {0, 20, 20, 20, 20, 0}, result.getFlyEvidence(), 0);
    }
    @Test public void clearEmptyBeginningCannotBeReinterpretedAsAnIntactDeposit() {
        SpotMethodResult result = source("thresholded_signal", new double[] {0, 100, 100, 100},
                new int[] {0, 1, 1, 1}, new double[] {0, 20, 20, 20}, new boolean[4]);
        assertArrayEquals(new int[] {0, 1, 1, 1}, FilteredSignalValidity.flags(result, "thresholded_signal"));
    }
    @Test public void noClearAnchorOrUnknownFlyEvidenceCannotRescueSamples() {
        SpotMethodResult result = source("thresholded_signal", new double[] {100, 100, 100},
                new int[] {1, 1, 1}, new double[] {20, 20, 20}, new boolean[3]);
        assertArrayEquals(new int[] {1, 1, 1}, FilteredSignalValidity.flags(result, "thresholded_signal"));
        result = source("thresholded_signal", new double[] {100, 100, 100, 100},
                new int[] {0, 1, 1, 0}, new double[] {0, 20, 20, Double.NaN}, new boolean[4]);
        assertEquals(SpotSampleFlags.OCCLUDED, FilteredSignalValidity.flags(result, "thresholded_signal")[3]);
    }
    @Test public void manualRejectionsAndOtherQuantitiesKeepTheirValidityRules() {
        SpotMethodResult result = source("thresholded_signal", new double[] {100, 100, 100, 100, 100},
                new int[] {0, 1, 1, 1, 1}, new double[] {0, 20, 20, 20, 20}, new boolean[] {false, false, false, false, true});
        int[] flags = FilteredSignalValidity.flags(result, "thresholded_signal");
        assertEquals(0, flags[1]); assertTrue((flags[4] & SpotSampleFlags.MANUALLY_REJECTED) != 0);
        result = source("fly_pixel_excluded_signal", new double[] {100, 100, 100},
                new int[] {0, 1, 1}, new double[] {0, 20, 20}, new boolean[3]);
        assertArrayEquals(new int[] {0, 1, 1}, FilteredSignalValidity.flags(result, "fly_pixel_excluded_signal"));
    }
}
