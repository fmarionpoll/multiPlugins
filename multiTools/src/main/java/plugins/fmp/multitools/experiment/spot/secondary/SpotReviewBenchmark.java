package plugins.fmp.multitools.experiment.spot.secondary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cages.CagesPersistence;
import plugins.fmp.multitools.service.CageKymographTimeline;
import plugins.fmp.multitools.experiment.spot.measurement.FilteredSignalValidity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

/** Offline replay. The only writes are new CSVs in a new output directory. */
public final class SpotReviewBenchmark {
    private SpotReviewBenchmark() { }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("Expected a grabs list and a new output directory");
        Set<Path> experiments = new LinkedHashSet<>();
        for (String line : Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8)) {
            String name = line.replace("\uFEFF", "").trim();
            if (!name.isEmpty()) experiments.add(Paths.get(name).toAbsolutePath().normalize());
        }
        if (experiments.isEmpty()) throw new IOException("Empty experiment list");
        Path out = Files.createDirectory(Paths.get(args[1]));
        Map<String, Map<String, Metrics>> totals = new TreeMap<>();
        int success = 0;
        try (CSVPrinter audit = csv(out, "experiments");
             CSVPrinter spots = csv(out, "spots");
             CSVPrinter summary = csv(out, "summary")) {
            audit.printRecord("grabs", "status", "spots", "decisions", "fingerprint", "detail", "conc2", "cohort");
            List<String> header = new ArrayList<>(Arrays.asList("grabs", "date_group", "spot", "cage", "stimulus",
                    "concentration", "intact_ratio", "empty_ratio", "confirmations", "auto_review", "auto_final",
                    "decision", "label_status", "manual_final", "abs_error", "manual_samples", "paired_samples",
                    "sample_mae", "auto_explanation"));
            for (String prefix : Arrays.asList("filter_", "blue_"))
                for (String field : Arrays.asList("reference", "valid_share", "tail_count", "tail_ratio", "tail_iqr"))
                    header.add(prefix + field);
            header.add("conc2");
            header.add("cohort");
            spots.printRecord(header);
            int index = 0;
            for (Path grabs : experiments) {
                System.out.println(++index + "/" + experiments.size() + " " + grabs);
                Path results = grabs.resolve("results");
                String conc2;
                try {
                    conc2 = readConc2(results.resolve("Experiment.xml"));
                } catch (IOException e) {
                    audit.printRecord(grabs, "SKIPPED", 0, 0, "", e.toString(), "", "UNKNOWN");
                    continue;
                }
                String cohort = cohort(conc2);
                if (Files.notExists(results.resolve(SpotSecondaryStore.FILENAME))) {
                    audit.printRecord(grabs, "MISSING", 0, 0, "", SpotSecondaryStore.FILENAME, conc2, cohort);
                    continue;
                }
                List<Observation> rows = new ArrayList<>();
                Result saved;
                try {
                    saved = SpotSecondaryStore.read(results);
                    if (saved == null) throw new IOException("Snapshot unavailable");
                    replay(grabs, saved, rows);
                } catch (IOException | RuntimeException e) {
                    audit.printRecord(grabs, "SKIPPED", 0, 0, "", e.toString(), conc2, cohort);
                    continue;
                }
                for (Observation row : rows) {
                    row.fields.add(conc2);
                    row.fields.add(cohort);
                    spots.printRecord(row.fields);
                    Map<String, Metrics> groups = totals.computeIfAbsent(cohort, k -> new TreeMap<>());
                    groups.computeIfAbsent(row.review.name(), k -> new Metrics()).add(row);
                    groups.computeIfAbsent("ALL", k -> new Metrics()).add(row);
                }
                audit.printRecord(grabs, "OK", rows.size(), saved.decisions.size(), saved.descriptor.inputFingerprint, "", conc2, cohort);
                success++;
            }
            summary.printRecord("cohort", "auto_review", "spots", "manual_endpoints", "paired_endpoints", "unknown_auto",
                    "endpoint_mae", "false_consumption", "missed_consumption", "manual_partial", "paired_partial", "partial_mae");
            for (String cohort : totals.keySet()) {
                for (Map.Entry<String, Metrics> entry : totals.get(cohort).entrySet())
                    entry.getValue().write(summary, cohort, entry.getKey());
            }
        }
        System.out.println("Replayed " + success + "/" + experiments.size() + ". See " + out.toAbsolutePath());
        if (success == 0) throw new IOException("No experiments replayed. See experiments.csv");
    }

    static String readConc2(Path xml) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            NodeList nodes = factory.newDocumentBuilder().parse(xml.toFile()).getElementsByTagName("conc2");
            if (nodes.getLength() != 1) throw new IOException("Missing or ambiguous Conc2 in " + xml);
            return nodes.item(0).getTextContent().trim();
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Cannot read " + xml, e);
        }
    }

    static String cohort(String conc2) {
        if ("bad".equalsIgnoreCase(conc2.trim())) return "BAD";
        if ("humid".equalsIgnoreCase(conc2.trim())) return "HUMID";
        return "UNFLAGGED";
    }

    private static CSVPrinter csv(Path out, String name) throws IOException {
        return new CSVPrinter(Files.newBufferedWriter(out.resolve(name + ".csv"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW), CSVFormat.DEFAULT);
    }

    private static void replay(Path grabs, Result saved, List<Observation> rows) throws IOException {
        Path results = grabs.resolve("results");
        Descriptor d = saved.descriptor;
        Path bin = null;
        for (String artifact : d.artifacts.keySet()) {
            Path path = Paths.get(artifact);
            if (!path.getFileName().toString().equals(CageKymographTimeline.FILENAME)) continue;
            bin = path.getParent();
            if (bin == null || !results.equals(bin.getParent())) throw new IOException("Unexpected bin: " + path);
        }
        if (bin == null || !d.sources.containsAll(Arrays.asList(SpotSecondaryInputLoader.FILTER, SpotSecondaryInputLoader.KYMO)))
            throw new IOException("Expected saved filter and kymograph evidence");
        Experiment exp = new Experiment();
        if (!CagesPersistence.Persistence.loadDescription(exp.getCages(), results.toString(), false))
            throw new IOException("Cannot load cage descriptions");
        SpotSecondaryInputLoader.Loaded data = SpotSecondaryInputLoader.load(exp, results, bin, d.sources);
        if (!data.warnings.isEmpty()) throw new IOException(String.join(" | ", data.warnings));
        Result auto = SpotSecondaryCalculator.calculate(data.inputs, d.sources, d.settings, Collections.emptyMap());
        if (!d.inputFingerprint.equals(auto.descriptor.inputFingerprint) || !d.policy.equals(auto.descriptor.policy))
            throw new IOException("Evidence or policy differs from saved calculation");
        Map<String, Fraction> original = new HashMap<>();
        for (Fraction f : saved.fractions) original.put(f.spot, f);
        Map<String, Input> inputs = new HashMap<>();
        for (Input input : data.inputs) inputs.put(input.spot.getName(), input);
        for (Fraction f : auto.fractions) {
            Fraction manual = original.remove(f.spot);
            if (manual == null || !Arrays.equals(f.times, manual.times)) throw new IOException("Spot/time mismatch: " + f.spot);
            rows.add(row(grabs, inputs.get(f.spot), d, f, manual, saved.decisions.get(f.spot)));
        }
        if (!original.isEmpty()) throw new IOException("Missing spots in replay");
    }

    static final class Observation {
        final Review review;
        final Double prediction, label;
        final List<Object> fields;

        Observation(Review review, Double prediction, Double label, List<Object> fields) {
            this.review = review;
            this.prediction = prediction;
            this.label = label;
            this.fields = fields;
        }
    }

    static Observation row(Path grabs, Input input, Descriptor d, Fraction auto, Fraction saved, Decision decision) {
        String date = "";
        for (Path part : grabs) if (part.toString().matches("[0-9]{4}_[0-9]{2}_[0-9]{2}")) date = part.toString();
        String status = "UNVERIFIED";
        if (input.spot.isConsumedBeforeRecording() || input.spot.getProperties().getConsumptionEvent() != null)
            status = "PRIOR_OBSERVATION";
        else if (decision != null) {
            if (!decision.fingerprint.equals(d.inputFingerprint)) status = "STALE";
            else switch (decision.kind) {
                case INTACT: case CONSUMED_FROM: case MANUAL_INTERVALS: case MANUAL_PLATEAU:
                    status = "MANUAL";
                    break;
                default: status = "NO_INDEPENDENT_LABEL";
            }
        }
        int last = auto.times.length - 1, manual = 0, paired = 0;
        double error = 0;
        Double label = null;
        Double prediction = last >= 0 && Double.isFinite(auto.consumed[last]) ? auto.consumed[last] : null;
        if ("MANUAL".equals(status)) {
            for (int i = 0; i <= last; i++) {
                if (saved.flags[i] != SpotSecondaryMeasurements.USER || !Double.isFinite(saved.consumed[i])) continue;
                manual++;
                if (i == last) label = saved.consumed[i];
                if (Double.isFinite(auto.consumed[i])) {
                    paired++;
                    error += Math.abs(auto.consumed[i] - saved.consumed[i]);
                }
            }
            if (label == null) status = "NO_MANUAL_ENDPOINT";
        }
        List<Object> row = new ArrayList<>(Arrays.asList(grabs, date, auto.spot, auto.cage, auto.stimulus,
                auto.concentration, d.settings.intactRatio, d.settings.emptyRatio, d.settings.confirmations,
                auto.review, prediction, decision == null ? "" : decision.kind, status, label,
                label == null || prediction == null ? null : Math.abs(label - prediction), manual, paired,
                paired == 0 ? null : error / paired, auto.explanation));
        features(row, input, SpotSecondaryInputLoader.FILTER);
        features(row, input, SpotSecondaryInputLoader.KYMO);
        return new Observation(auto.review, prediction, label, row);
    }

    private static void features(List<Object> row, Input input, Source source) {
        SpotMethodResult data = input.primary.get(source);
        if (data == null || data.getTimesSeconds().length == 0) {
            row.addAll(Collections.nCopies(5, null));
            return;
        }
        double ref = SpotSecondaryCalculator.initialReference(source, data);
        double[] t = data.getTimesSeconds(), raw = data.getQuantity(source.quantity).getRawValues();
        int[] flags = FilteredSignalValidity.flags(data, source.quantity);
        double start = t[0] + .85 * (t[t.length - 1] - t[0]);
        List<Double> tail = new ArrayList<>();
        int valid = 0;
        for (int i = 0; i < t.length; i++) if (flags[i] == 0 && Double.isFinite(raw[i])) {
            valid++;
            if (t[i] >= start) tail.add(raw[i]);
        }
        boolean usable = ref > 0 && !tail.isEmpty();
        row.add(Double.isFinite(ref) ? ref : null);
        row.add((double) valid / t.length);
        row.add(tail.size());
        row.add(usable ? SpotSecondaryCalculator.quantile(tail, .5) / ref : null);
        row.add(usable ? (SpotSecondaryCalculator.quantile(tail, .75) - SpotSecondaryCalculator.quantile(tail, .25)) / ref : null);
    }

    private static final class Metrics {
        int spots, manual, paired, falsePositive, missed, partial, pairedPartial;
        double error, partialError;

        void add(Observation row) {
            spots++;
            Double label = row.label, prediction = row.prediction;
            if (label == null) return;
            manual++;
            boolean intermediate = label > 0 && label < 1;
            if (intermediate) partial++;
            if (prediction == null) return;
            paired++;
            error += Math.abs(label - prediction);
            if (label == 0 && prediction > 0) falsePositive++;
            if (label > 0 && prediction == 0) missed++;
            if (intermediate) {
                pairedPartial++;
                partialError += Math.abs(label - prediction);
            }
        }

        void write(CSVPrinter csv, String cohort, String group) throws IOException {
            csv.printRecord(cohort, group, spots, manual, paired, manual - paired, paired == 0 ? null : error / paired,
                    falsePositive, missed, partial, pairedPartial, pairedPartial == 0 ? null : partialError / pairedPartial);
        }
    }
}
