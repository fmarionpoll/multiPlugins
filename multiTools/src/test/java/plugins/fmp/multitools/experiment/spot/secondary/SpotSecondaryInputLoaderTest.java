package plugins.fmp.multitools.experiment.spot.secondary;

import static org.junit.Assert.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import plugins.fmp.multitools.service.CageKymographTimeline;

public class SpotSecondaryInputLoaderTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void missingClockIdentifiesFileAndRecoveryOptions() throws IOException {
        Path file = folder.getRoot().toPath().resolve(CageKymographTimeline.FILENAME);
        assertClockFailure(file, "Missing kymograph column timestamps");
        assertFalse(Files.exists(file));
    }

    @Test public void invalidClocksExplainTheMismatch() throws IOException {
        Path file = folder.getRoot().toPath().resolve(CageKymographTimeline.FILENAME);
        Files.write(file, Arrays.asList("column;elapsed_ms", "0;0"));
        assertClockFailure(file, "Expected 2 kymograph timestamps but found 1");
        Files.write(file, Arrays.asList("column;elapsed_ms", "0;0", "1;invalid"));
        assertClockFailure(file, "Invalid number on line 3");
        Files.write(file, Arrays.asList("column;elapsed_ms", "0;0", "1;0"));
        assertClockFailure(file, "strictly increasing");
    }

    @Test public void retainsIrregularCameraTimes() throws IOException {
        Path bin = folder.getRoot().toPath();
        Files.write(bin.resolve(CageKymographTimeline.FILENAME),
                Arrays.asList("column;elapsed_ms", "0;0", "1;20500", "2;42000"));
        assertArrayEquals(new double[] { 0, 20.5, 42 }, SpotSecondaryInputLoader.columnTimes(bin, 3), 0);
    }

    private static void assertClockFailure(Path file, String reason) {
        try {
            SpotSecondaryInputLoader.columnTimes(file.getParent(), 2);
            fail("Expected a timestamp error");
        } catch (IOException e) {
            String message = e.getMessage();
            assertTrue(message, message.contains(reason));
            assertTrue(message, message.contains(file.toAbsolutePath().toString()));
            assertTrue(message, message.contains("Build kymographs"));
            assertTrue(message, message.contains("both lists"));
        }
    }
}
