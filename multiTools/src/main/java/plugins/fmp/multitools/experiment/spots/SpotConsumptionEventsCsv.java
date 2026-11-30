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
    public static final String SECTION = "#;CONSUMPTION_EVENTS;2";
    private static final String OLD_HEADER = "spotid;event;first_image;image_name;time_seconds;index_convention;accept_earlier_unknown;comment";
    private static final String HEADER = OLD_HEADER + ";last_image;last_time_seconds";
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.withDelimiter(';');

    private static int sectionStart(String text) {
        String marker = "#;CONSUMPTION_EVENTS;";
        if (text.startsWith(marker)) return 0;
        int index = text.indexOf("\n" + marker);
        return index < 0 ? -1 : index + 1;
    }

    /** Keep the legacy line parser away from quoted, possibly multiline event comments. */
    static String descriptionsOnly(Path file) throws IOException {
        String text = new String(Files.readAllBytes(file), Charset.defaultCharset());
        int start = sectionStart(text);
        if (start < 0) return text;
        int end = start;
        while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) end--;
        return text.substring(0, end) + "\n";
    }

    public static Map<String, SpotConsumptionEvent> read(Path file) throws IOException {
        Map<String, SpotConsumptionEvent> events = new LinkedHashMap<>();
        if (!Files.exists(file)) return events;
        String text = new String(Files.readAllBytes(file), Charset.defaultCharset());
        int start = sectionStart(text);
        if (start < 0) return events;
        int newline = text.indexOf('\n', start);
        String version = newline < 0 ? "" : text.substring(start, newline).replace("\r", "");
        boolean legacy = "#;CONSUMPTION_EVENTS;1".equals(version);
        if (!legacy && !SECTION.equals(version))
            throw new IOException("Unsupported consumption events section version");
        int body = newline + 1;
        try (CSVParser parser = FORMAT.parse(new StringReader(text.substring(body)))) {
            Iterator<CSVRecord> rows = parser.iterator();
            if (!rows.hasNext() || !(legacy ? OLD_HEADER : HEADER).equals(String.join(";", rows.next())))
                throw new IOException("Invalid consumption event columns");
            boolean ended = false;
            while (rows.hasNext()) {
                CSVRecord row = rows.next();
                if (row.size() == 2 && "#".equals(row.get(0)) && "END_CONSUMPTION_EVENTS".equals(row.get(1))) { ended = true; break; }
                if (row.size() != (legacy ? 8 : 10) || row.get(0).isEmpty() || legacy && !"FULLY_CONSUMED_FROM".equals(row.get(1)) || !"CAMERA_T_ZERO_BASED".equals(row.get(5))
                        || !("true".equals(row.get(6)) || "false".equals(row.get(6))))
                    throw new IOException("Invalid consumption event record");
                SpotConsumptionEvent event = new SpotConsumptionEvent(SpotConsumptionEvent.Kind.valueOf(row.get(1)), Integer.parseInt(row.get(2)), row.get(3),
                        Double.parseDouble(row.get(4)), legacy ? -1 : Integer.parseInt(row.get(8)),
                        legacy || row.get(9).isEmpty() ? Double.POSITIVE_INFINITY : Double.parseDouble(row.get(9)), Boolean.parseBoolean(row.get(6)), row.get(7));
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
        text.write(SECTION + "\n" + HEADER + "\n");
        CSVPrinter csv = new CSVPrinter(text, FORMAT);
        for (Map.Entry<String, SpotConsumptionEvent> entry : events.entrySet()) {
            SpotConsumptionEvent e = entry.getValue();
            csv.printRecord(entry.getKey(), e.kind.name(), e.firstImage, e.imageName, e.timeSeconds,
                    "CAMERA_T_ZERO_BASED", e.acceptEarlierUnknown, e.comment, e.lastImage,
                    Double.isFinite(e.lastTimeSeconds) ? Double.toString(e.lastTimeSeconds) : "");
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
        String prefix = start < 0 ? text : text.substring(0, start);
        if (!prefix.endsWith("\n")) prefix += "\n";
        String merged = prefix + section(events);
        Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), "consumption-events-", ".tmp");
        try {
            Files.write(temp, merged.getBytes(Charset.defaultCharset()));
            try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
}
