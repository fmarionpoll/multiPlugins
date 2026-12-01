package plugins.fmp.multitools.experiment.spots;

import static org.junit.Assert.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import plugins.fmp.multitools.experiment.spot.*;

public class SpotConsumptionEventsCsvTest {
    @Test public void explicitConsumptionStepRoundTripsAndCanBeRemoved() throws Exception {
        Path file = folder.getRoot().toPath().resolve("SpotsDescription.csv");
        Files.write(file, "#;version;2.0\n".getBytes(Charset.defaultCharset()));
        SpotConsumptionEvent step = new SpotConsumptionEvent(SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP,
                26, "frame26.jpg", 538, -1, Double.POSITIVE_INFINITY, false, "Assigned; step");
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("A", step));
        assertEquals(step, SpotConsumptionEventsCsv.read(file).get("A"));
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("A", null));
        assertTrue(SpotConsumptionEventsCsv.read(file).isEmpty());
    }
    @Test public void bothNoConsumptionScopesRoundTripWithoutChangingOtherDeclarations() throws Exception {
        Path file = folder.getRoot().toPath().resolve("SpotsDescription.csv");
        Files.write(file, "#;version;2.0\n".getBytes(Charset.defaultCharset()));
        SpotConsumptionEvent whole = SpotConsumptionEvent.noConsumptionEntireRecording("Checked all frames; no feeding");
        SpotConsumptionEvent range = new SpotConsumptionEvent(SpotConsumptionEvent.Kind.NO_CONSUMPTION, 20, "first.jpg", 100, 42, 250, false, "Checked interval");
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("whole", whole));
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("range", range));
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("full", event(26, "Consumed")));
        Map<String, SpotConsumptionEvent> restored = SpotConsumptionEventsCsv.read(file);
        assertEquals(whole, restored.get("whole")); assertEquals(range, restored.get("range")); assertEquals(event(26, "Consumed"), restored.get("full"));
    }
    @Test public void previousFullConsumptionSectionRemainsReadableAndUpgradesOnSave() throws Exception {
        Path file = folder.getRoot().toPath().resolve("SpotsDescription.csv");
        String old = "#;version;2.0\n#;CONSUMPTION_EVENTS;1\nspotid;event;first_image;image_name;time_seconds;index_convention;accept_earlier_unknown;comment\n"
                + "A;FULLY_CONSUMED_FROM;26;camera26.jpg;65.0;CAMERA_T_ZERO_BASED;true;Checked\n#;END_CONSUMPTION_EVENTS\n";
        Files.write(file, old.getBytes(Charset.defaultCharset()));
        assertEquals(event(26, "Checked"), SpotConsumptionEventsCsv.read(file).get("A"));
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("B", SpotConsumptionEvent.noConsumptionEntireRecording("No change")));
        assertEquals(event(26, "Checked"), SpotConsumptionEventsCsv.read(file).get("A"));
        assertEquals(2, SpotConsumptionEventsCsv.read(file).size());
    }
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private SpotConsumptionEvent event(int frame, String comment) {
        return new SpotConsumptionEvent(frame, "camera" + frame + ".jpg", frame * 2.5, true, comment);
    }
    @Test public void annotationMergePreservesDescriptionsOtherSpotsAndQuotedComments() throws Exception {
        Path file = folder.getRoot().toPath().resolve("SpotsDescription.csv");
        String descriptions = "#;version;2.0\n#;SPOTS\nname;other\nA;original\n";
        Files.write(file, descriptions.getBytes(Charset.defaultCharset()));
        SpotConsumptionEvent a = event(26, "Checked; \"fully consumed\"\n#;SPOTS\nsecond line");
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("A", a));
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("B", event(40, "another spot")));
        assertEquals(a, SpotConsumptionEventsCsv.read(file).get("A"));
        assertEquals(2, SpotConsumptionEventsCsv.read(file).size());
        assertEquals(descriptions, SpotConsumptionEventsCsv.descriptionsOnly(file));
        SpotConsumptionEventsCsv.update(file, Collections.singletonMap("A", null));
        assertFalse(SpotConsumptionEventsCsv.read(file).containsKey("A"));
        assertTrue(SpotConsumptionEventsCsv.read(file).containsKey("B"));
        assertEquals(descriptions, SpotConsumptionEventsCsv.descriptionsOnly(file));
    }
    @Test public void savingAndReloadingSpotDefinitionsKeepsTheObservation() throws Exception {
        Spots spots = new Spots(); Spot spot = new Spot(); spot.getProperties().setName("A"); spot.getProperties().setCageID(1);
        SpotConsumptionEvent event = event(26, "Visual; inspection\nwith comment");
        spot.getProperties().setConsumptionEvent(event); spots.addSpot(spot);
        String directory = folder.getRoot().toString();
        assertTrue(spots.getPersistence().saveDescriptions(spots, directory));
        Spots restored = new Spots(); assertTrue(restored.getPersistence().loadDescriptions(restored, directory));
        assertEquals(event, restored.findSpotByName("A").getProperties().getConsumptionEvent());
        SpotProperties copy = new SpotProperties(spot.getProperties());
        assertEquals(event, copy.getConsumptionEvent()); assertFalse(copy.hasChanged(spot.getProperties()));
        assertTrue(restored.getPersistence().saveDescriptions(restored, directory));
        assertEquals(event, SpotConsumptionEventsCsv.read(folder.getRoot().toPath().resolve("SpotsDescription.csv")).get("A"));
    }
    @Test(expected = java.io.IOException.class) public void missingDefinitionsAreNotReplacedByAnAnnotationOnlyFile() throws Exception {
        SpotConsumptionEventsCsv.update(folder.getRoot().toPath().resolve("SpotsDescription.csv"), Collections.singletonMap("A", event(26, "")));
    }
}
