package plugins.fmp.multitools.experiment.spots;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.csv.*;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;

/** A single authoritative, optional section at the end of SpotsDescription.csv. */
public final class SpotConsumptionEventsCsv {
    private SpotConsumptionEventsCsv() { }
    public static final String SECTION = "#;CONSUMPTION_EVENTS;1";
    private static final String HEADER = "spotid;event;first_image;image_name;time_seconds;index_convention;accept_earlier_unknown;comment";
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.withDelimiter(';');

    private static int sectionStart(String text) {
        if (text.startsWith(SECTION + "\n") || text.startsWith(SECTION + "\r\n")) return 0;
        int index = text.indexOf("\n" + SECTION + "\n");
        if (index < 0) index = text.indexOf("\n" + SECTION + "\r\n");
        return index < 0 ? -1 : index + 1;
    }

    public static Map<String, SpotConsumptionEvent> read(Path file) throws IOException {
        Map<String, SpotConsumptionEvent> events = new LinkedHashMap<>();
        if (!Files.exists(file)) return events;
        String text = new String(Files.readAllBytes(file), Charset.defaultCharset());
        int start = sectionStart(text);
        if (start < 0) return events;
        int body = text.indexOf('\n', start) + 1;
        try (CSVParser parser = FORMAT.parse(new StringReader(text.substring(body)))) {
            Iterator<CSVRecord> rows = parser.iterator();
            if (!rows.hasNext() || !HEADER.equals(String.join(";", rows.next())))
                throw new IOException("Invalid consumption event columns");
            boolean ended = false;
            while (rows.hasNext()) {
                CSVRecord row = rows.next();
                if (row.size() == 2 && "#".equals(row.get(0)) && "END_CONSUMPTION_EVENTS".equals(row.get(1))) { ended = true; break; }
                if (row.size() != 8 || !"FULLY_CONSUMED_FROM".equals(row.get(1)) || !"CAMERA_T_ZERO_BASED".equals(row.get(5))
                        || !("true".equals(row.get(6)) || "false".equals(row.get(6))))
                    throw new IOException("Invalid consumption event record");
                SpotConsumptionEvent event = new SpotConsumptionEvent(Integer.parseInt(row.get(2)), row.get(3),
                        Double.parseDouble(row.get(4)), Boolean.parseBoolean(row.get(6)), row.get(7));
                if (events.put(row.get(0), event) != null) throw new IOException("Duplicate consumption event for " + row.get(0));
            }
            if (!ended || rows.hasNext()) throw new IOException("Invalid end of consumption events section");
        } catch (IllegalArgumentException | UncheckedIOException ex) {
            throw new IOException("Cannot read consumption events in " + file, ex);
        }
        return events;
    }

    public static void load(Spots spots, Path file) throws IOException {
        Map<String, SpotConsumptionEvent> events = read(file);
        for (Spot spot : spots.getSpotList()) spot.getProperties().setConsumptionEvent(events.get(spot.getName()));
    }

    /** Caller already owns the description writer. No second file or per-method copy is created. */
    static void append(Spots spots, Writer writer) throws IOException {
        Map<String, SpotConsumptionEvent> events = new LinkedHashMap<>();
        for (Spot spot : spots.getSpotList()) if (spot.getProperties().getConsumptionEvent() != null)
            events.put(spot.getName(), spot.getProperties().getConsumptionEvent());
        writer.write(section(events));
    }

    private static String section(Map<String, SpotConsumptionEvent> events) throws IOException {
        if (events.isEmpty()) return "";
        StringWriter text = new StringWriter();
        text.write("\n" + SECTION + "\n" + HEADER + "\n");
        CSVPrinter csv = new CSVPrinter(text, FORMAT);
        for (Map.Entry<String, SpotConsumptionEvent> entry : events.entrySet()) {
            SpotConsumptionEvent e = entry.getValue();
            csv.printRecord(entry.getKey(), "FULLY_CONSUMED_FROM", e.firstImage, e.imageName, e.timeSeconds,
                    "CAMERA_T_ZERO_BASED", e.acceptEarlierUnknown, e.comment);
        }
        csv.printRecord("#", "END_CONSUMPTION_EVENTS");
        csv.flush();
        return text.toString();
    }

    /** Merge only edited spots; preserve the other description sections verbatim. Null deletes an event. */
    public static void update(Path file, Map<String, SpotConsumptionEvent> changes) throws IOException {
        if (changes.isEmpty()) return;
        if (!Files.isRegularFile(file)) throw new IOException("Save spot definitions before saving consumption observations: " + file);
        Map<String, SpotConsumptionEvent> events = read(file);
        changes.forEach((spot, event) -> { if (event == null) events.remove(spot); else events.put(spot, event); });
        String text = new String(Files.readAllBytes(file), Charset.defaultCharset());
        int start = sectionStart(text);
        String merged = (start < 0 ? text : text.substring(0, start)) + section(events);
        Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), "consumption-events-", ".tmp");
        try {
            Files.write(temp, merged.getBytes(Charset.defaultCharset()));
            try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
}
