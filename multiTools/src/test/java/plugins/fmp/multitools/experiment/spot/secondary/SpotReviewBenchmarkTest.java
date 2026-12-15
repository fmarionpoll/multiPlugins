package plugins.fmp.multitools.experiment.spot.secondary;

import static org.junit.Assert.*;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculatorTest.*;
import java.nio.file.Paths;
import java.util.*;
import org.junit.Test;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

public class SpotReviewBenchmarkTest {
    @Test public void qualityFlagsAreSeparateFromUnflaggedExperiments() {
        assertEquals("BAD", SpotReviewBenchmark.cohort(" bad "));
        assertEquals("HUMID", SpotReviewBenchmark.cohort("Humid"));
        assertEquals("UNFLAGGED", SpotReviewBenchmark.cohort(".."));
        assertEquals("UNFLAGGED", SpotReviewBenchmark.cohort("100 mM"));
    }

    private final double[] signal = fill(20, 100);
    private final Input sample = input("test", filter(signal, new int[20], new double[20]),
            blue(signal, clock(20, 20), fill(20, 1)));
    private final Result automatic = calculate(sample);
    private final String fingerprint = automatic.descriptor.inputFingerprint;

    private SpotReviewBenchmark.Observation observe(Decision decision) {
        Fraction reviewed = SpotSecondaryCalculator.prepare(Collections.singletonList(sample),
                automatic.descriptor.sources, automatic.descriptor.settings).reviewSpot("test", decision);
        return SpotReviewBenchmark.row(Paths.get("2026_05_13", "10h", "cam96_B01", "grabs"),
                sample, automatic.descriptor, automatic.fractions.get(0), reviewed, decision);
    }

    @Test public void manualEndpointDoesNotChangePrediction() {
        Decision edit = new Decision(Collections.singletonList(new ManualInterval(200, 380, .65)), "manual", fingerprint);
        SpotReviewBenchmark.Observation row = observe(edit);
        assertEquals(.65, row.label, 0);
        assertEquals(0, row.prediction, 0);
        assertEquals("2026_05_13", row.fields.get(1));
        assertEquals(10, row.fields.get(15));
        assertEquals(29, row.fields.size());
        assertEquals(1.0, (Double) row.fields.get(22), 0);
        assertEquals(1.0, (Double) row.fields.get(27), 0);
    }

    @Test public void earlyEditDoesNotCertifyAutomaticEnding() {
        Decision edit = new Decision(Collections.singletonList(new ManualInterval(0, 100, 0)), "early", fingerprint);
        SpotReviewBenchmark.Observation row = observe(edit);
        assertNull(row.label);
        assertEquals(6, row.fields.get(15));
    }

    @Test public void requireIndependentCurrentDecision() {
        assertNull(observe(null).label);
        assertNull(observe(new Decision(DecisionKind.ACCEPT, 0, "accepted", fingerprint)).label);
        assertNull(observe(new Decision(DecisionKind.INTACT, 0, "old", "different")).label);
        assertEquals(0, observe(new Decision(DecisionKind.INTACT, 0, "intact", fingerprint)).label, 0);
    }
}
