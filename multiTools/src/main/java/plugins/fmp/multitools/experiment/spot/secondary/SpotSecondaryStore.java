package plugins.fmp.multitools.experiment.spot.secondary;

import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.INFERRED;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.INTERPOLATED;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.UNKNOWN;
import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.USER;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.apache.commons.csv.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

/**
 * One atomic active snapshot; primary measurements are never written.
 * Versions 2 and 3 share timelines and store inclusive sample-index runs of
 * (consumed, lower, upper, flags, source mask). Aggregates are derived on load.
 * Version 3 marks interpolated gaps explicitly.
 * Version 1 sampled arrays and aggregate validation remain supported on read.
 */
public final class SpotSecondaryStore {
    public static final String FILENAME = "SpotsSecondaryMeasurements.csv";
    private SpotSecondaryStore() { }

    public static final class PrimaryEvidenceChangedException extends IOException {
        private static final long serialVersionUID = 1L;

        private PrimaryEvidenceChangedException(String artifact, Throwable cause) {
            super("Primary evidence changed or is missing. Recalculate before saving.\n" + artifact, cause);
        }
    }

    public static void write(Path directory, Result result) throws IOException {
        Path target = directory.resolve(FILENAME).toAbsolutePath();
        if (Files.exists(target)) readFile(target); // Refuse to overwrite unknown or malformed versions.
        verifyArtifacts(result.descriptor.artifacts);
        result = result.withInterpolatedGaps();
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(target.getParent(), ".spot-secondary-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8); CSVPrinter out = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
                out.printRecord("SPOT_SECONDARY_MEASUREMENTS", "3"); Descriptor d = result.descriptor;
                out.printRecord("DESCRIPTOR", d.id, d.policy, d.inputFingerprint, d.settings.intactRatio, d.settings.emptyRatio, d.settings.confirmations);
                for (Source source : d.sources) out.printRecord("INPUT", source.id());
                for (Map.Entry<String, String> a : d.artifacts.entrySet()) out.printRecord("ARTIFACT", a.getKey(), a.getValue());
                out.printRecord("END_DESCRIPTOR");
                for (Map.Entry<String, Map<Source, Calibration>> spot : result.calibrations.entrySet())
                    for (Map.Entry<Source, Calibration> entry : spot.getValue().entrySet())
                        out.printRecord("CALIBRATION", spot.getKey(), entry.getKey().id(), entry.getValue().hmin, entry.getValue().hmax);
                for (Map.Entry<String, Decision> entry : result.decisions.entrySet()) {
                    Decision v = entry.getValue();
                    if (v.kind == DecisionKind.MANUAL_PLATEAU)
                        out.printRecord("DECISION", entry.getKey(), v.kind, v.timeSeconds, v.reason, v.fingerprint,
                                v.remainingFraction, v.endTimeSeconds);
                    else if (v.kind == DecisionKind.MANUAL_INTERVALS)
                        out.printRecord("DECISION", entry.getKey(), v.kind, v.timeSeconds, v.reason, v.fingerprint,
                                encodeIntervals(v.intervals));
                    else
                        out.printRecord("DECISION", entry.getKey(), v.kind, v.timeSeconds, v.reason, v.fingerprint);
                }
                for (ArchivedDecision entry : result.decisionHistory) {
                    Decision v = entry.decision;
                    List<Object> row = new ArrayList<>(Arrays.asList("ARCHIVED_DECISION", entry.spot, v.kind, v.timeSeconds,
                            v.reason, v.fingerprint, v.remainingFraction, v.endTimeSeconds, entry.archivedAt,
                            entry.removed ? "REMOVED" : "REPLACED"));
                    if (v.kind == DecisionKind.MANUAL_INTERVALS) row.add(encodeIntervals(v.intervals));
                    out.printRecord(row);
                }
                // Usually all spots share one clock; retain distinct clocks without resampling.
                List<double[]> timelines = new ArrayList<>();
                for (Fraction f : result.fractions) {
                    if (timelineIndex(timelines, f.times) < 0) {
                        List<Object> timeline = new ArrayList<>();
                        timeline.add("TIMELINE"); timeline.add(timelines.size());
                        for (double time : f.times) timeline.add(time);
                        out.printRecord(timeline); timelines.add(f.times);
                    }
                }
                for (Fraction f : result.fractions) {
                    out.printRecord("FRACTION", f.spot, f.cage, f.stimulus, f.concentration, f.descriptorId, f.review, f.excluded, f.explanation);
                    out.printRecord("TIMELINE_REF", timelineIndex(timelines, f.times));
                    for (int first = 0; first < f.times.length;) {
                        int end = first + 1;
                        while (end < f.times.length && sameSample(f, first, end)) end++;
                        out.printRecord("RUN", first, end - 1, f.consumed[first], f.lower[first], f.upper[first],
                                f.flags[first], f.sourceMasks[first]);
                        first = end;
                    }
                    out.printRecord("END_FRACTION");
                }
                // Aggregates are derived from fractions by Result; do not persist a second copy.
                out.printRecord("END_FILE");
            }
            // Validate the exact candidate before replacing the active snapshot.
            readFile(temp);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
    public static Result read(Path directory) throws IOException {
        Path file = directory.resolve(FILENAME);
        return Files.exists(file) ? readFile(file).withInterpolatedGaps() : null;
    }

    public static final class SavedReview {
        public final int decisions;
        public final int archivedDecisions;

        private SavedReview(int decisions, int archivedDecisions) {
            this.decisions = decisions;
            this.archivedDecisions = archivedDecisions;
        }
    }

    /** Read the saved decisions without loading timelines or deriving aggregates. Returns null when no snapshot exists. */
    public static SavedReview readSavedReview(Path directory) throws IOException {
        Path file = directory.resolve(FILENAME);
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
                CSVParser parser = CSVFormat.DEFAULT.parse(reader)) {
            ReviewSection review = readReviewSection(parser.iterator());
            return new SavedReview(review.decisions.size(), review.history.size());
        } catch (NoSuchFileException e) {
            return null;
        } catch (RuntimeException e) {
            throw new IOException("Invalid secondary snapshot: " + file + ": " + e.getMessage(), e);
        }
    }

    private static final class ReviewSection {
        final int version;
        final boolean compact;
        final Descriptor descriptor;
        final Map<String, Decision> decisions;
        final List<ArchivedDecision> history;
        final Map<String, Map<Source, Calibration>> calibrations;
        final CSVRecord next;

        ReviewSection(int version, Descriptor descriptor, Map<String, Decision> decisions,
                List<ArchivedDecision> history, Map<String, Map<Source, Calibration>> calibrations, CSVRecord next) {
            this.version = version;
            this.compact = version >= 2;
            this.descriptor = descriptor;
            this.decisions = decisions;
            this.history = history;
            this.calibrations = calibrations;
            this.next = next;
        }
    }

    private static Result readFile(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8); CSVParser parser = CSVFormat.DEFAULT.parse(reader)) {
            Iterator<CSVRecord> it = parser.iterator();
            ReviewSection review = readReviewSection(it);
            boolean compact = review.compact;
            Descriptor descriptor = review.descriptor;
            int sourceCount = descriptor.sources.size();
            CSVRecord row = review.next;
            List<Fraction> fractions = new ArrayList<>();
            Set<String> names = new HashSet<>();
            List<double[]> timelines = new ArrayList<>();
            while (compact && row.get(0).equals("TIMELINE")) {
                if (row.size() < 2 || Integer.parseInt(row.get(1)) != timelines.size())
                    throw new IOException("Invalid timeline identifier");
                double[] timeline = new double[row.size() - 2];
                for (int i = 0; i < timeline.length; i++) {
                    timeline[i] = Double.parseDouble(row.get(i + 2));
                    if (!Double.isFinite(timeline[i]) || timeline[i] < 0 || i > 0 && timeline[i] <= timeline[i - 1])
                        throw new IOException("Invalid timeline");
                }
                timelines.add(timeline); row = next(it);
            }
            while (row.get(0).equals("FRACTION")) {
                require(row, "FRACTION", 9); if (!names.add(row.get(1))) throw new IOException("Duplicate spot fraction");
                if (!descriptor.id.equals(row.get(5)) || !row.get(7).matches("true|false")) throw new IOException("Invalid fraction descriptor or exclusion");
                if (compact) {
                    fractions.add(readRuns(it, row, timelines, sourceCount, review.version));
                    row = next(it);
                    continue;
                }
                double[] times = doubles(next(it, "TIMES", -1)), consumed = doubles(next(it, "CONSUMED", times.length + 1));
                double[] low = doubles(next(it, "LOWER", times.length + 1)), high = doubles(next(it, "UPPER", times.length + 1));
                CSVRecord flagsRow = next(it, "FLAGS", times.length + 1), maskRow = next(it, "SOURCES", times.length + 1);
                int[] flags = new int[times.length]; long[] masks = new long[times.length];
                for (int i = 0; i < times.length; i++) {
                    flags[i] = Integer.parseInt(flagsRow.get(i + 1)); masks[i] = Long.parseLong(maskRow.get(i + 1));
                    if (flags[i] < 0 || flags[i] > 63 || masks[i] < 0 || sourceCount < 63 && masks[i] >>> sourceCount != 0)
                        throw new IOException("Invalid sample provenance");
                }
                next(it, "END_FRACTION", 1);
                fractions.add(new Fraction(row.get(1), Integer.parseInt(row.get(2)), row.get(3), row.get(4), row.get(5),
                        Review.valueOf(row.get(6)), Boolean.parseBoolean(row.get(7)), row.get(8), times, consumed, low, high, flags, masks));
                row = next(it);
            }
            if (!names.containsAll(review.calibrations.keySet())) throw new IOException("Calibration refers to an unknown spot");
            Result result = new Result(descriptor, fractions, review.decisions, review.history, review.calibrations); int group = 0;
            if (compact) {
                require(row, "END_FILE", 1);
                if (it.hasNext()) throw new IOException("Unexpected records after secondary snapshot");
                return result;
            }
            while (row.get(0).equals("AGGREGATE")) {
                require(row, "AGGREGATE", 6); if (group >= result.aggregates.size()) throw new IOException("Unexpected aggregate");
                Aggregate a = result.aggregates.get(group++);
                if (a.cage != Integer.parseInt(row.get(1)) || !Objects.equals(a.stimulus, row.get(2)) || !Objects.equals(a.concentration, row.get(3))
                        || !row.get(4).equals("sum_of_consumed_fractions") || !row.get(5).equals("spot_equivalents")) throw new IOException("Aggregate membership mismatch");
                CSVRecord members = next(it, "MEMBERS", a.members.size() + 1);
                for (int i = 0; i < a.members.size(); i++) if (!a.members.get(i).equals(members.get(i + 1))) throw new IOException("Aggregate member mismatch");
                equal(doubles(next(it, "TIMES", -1)), a.times);
                // Version 1 stored a sum only when every member had exact bounds.
                double[] legacySum = a.subtotal.clone();
                for (int i = 0; i < legacySum.length; i++) {
                    if (a.unresolved[i] != 0) legacySum[i] = Double.NaN;
                }
                equal(doubles(next(it, "CONSUMED", -1)), legacySum);
                equal(doubles(next(it, "SUBTOTAL", -1)), a.subtotal); equal(doubles(next(it, "LOWER", -1)), a.lower); equal(doubles(next(it, "UPPER", -1)), a.upper);
                CSVRecord unknown = next(it, "UNRESOLVED", a.unresolved.length + 1);
                for (int i = 0; i < a.unresolved.length; i++) if (a.unresolved[i] != Integer.parseInt(unknown.get(i + 1))) throw new IOException("Aggregate uncertainty mismatch");
                next(it, "END_AGGREGATE", 1); row = next(it);
            }
            if (group != result.aggregates.size()) throw new IOException("Missing aggregate results");
            require(row, "END_FILE", 1); if (it.hasNext()) throw new IOException("Unexpected records after secondary snapshot");
            return result;
        } catch (RuntimeException e) { throw new IOException("Invalid secondary snapshot: " + file + ": " + e.getMessage(), e); }
    }

    private static ReviewSection readReviewSection(Iterator<CSVRecord> it) throws IOException {
        CSVRecord header = next(it, "SPOT_SECONDARY_MEASUREMENTS", 2);
        String versionText = header.get(1);
        if (!versionText.equals("1") && !versionText.equals("2") && !versionText.equals("3"))
            throw new IOException("Unsupported secondary snapshot version");
        int version = Integer.parseInt(versionText);
        boolean compact = version >= 2;
        CSVRecord d = next(it, "DESCRIPTOR", 7); List<Source> sources = new ArrayList<>(); CSVRecord row = next(it);
        while (row.get(0).equals("INPUT")) { require(row, "INPUT", 2); sources.add(Source.parse(row.get(1))); row = next(it); }
        Map<String, String> artifacts = new TreeMap<>();
        while (row.get(0).equals("ARTIFACT")) {
            require(row, "ARTIFACT", 3); if (artifacts.put(row.get(1), row.get(2)) != null) throw new IOException("Duplicate input artifact"); row = next(it);
        }
        require(row, "END_DESCRIPTOR", 1);
        if (sources.isEmpty() || sources.size() > 63 || new HashSet<>(sources).size() != sources.size()) throw new IOException("Invalid input descriptor");
        Descriptor descriptor = new Descriptor(d.get(1), d.get(2), d.get(3), sources,
                new Settings(Double.parseDouble(d.get(4)), Double.parseDouble(d.get(5)), Integer.parseInt(d.get(6))), artifacts);
        Map<String, Decision> decisions = new LinkedHashMap<>();
        row = next(it);
        Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
        while (compact && row.get(0).equals("CALIBRATION")) {
            require(row, "CALIBRATION", 5);
            Map<Source, Calibration> levels = calibrations.computeIfAbsent(row.get(1), key -> new LinkedHashMap<>());
            if (levels.put(Source.parse(row.get(2)), new Calibration(Double.parseDouble(row.get(3)),
                    Double.parseDouble(row.get(4)))) != null) throw new IOException("Duplicate spot calibration");
            row = next(it);
        }
        while (row.get(0).equals("DECISION")) {
            if (row.size() < 3) throw new IOException("Incomplete review decision");
            DecisionKind kind = DecisionKind.valueOf(row.get(2));
            require(row, "DECISION", kind == DecisionKind.MANUAL_PLATEAU ? 8 : kind == DecisionKind.MANUAL_INTERVALS ? 7 : 6);
            double remaining = kind == DecisionKind.MANUAL_PLATEAU ? Double.parseDouble(row.get(6)) : Double.NaN;
            double end = kind == DecisionKind.MANUAL_PLATEAU ? Double.parseDouble(row.get(7)) : Double.NaN;
            Decision decision = kind == DecisionKind.MANUAL_INTERVALS ? decodeIntervals(row, 6)
                    : new Decision(kind, Double.parseDouble(row.get(3)), row.get(4), row.get(5), remaining, end);
            if (decisions.put(row.get(1), decision) != null)
                throw new IOException("Duplicate review decision");
            row = next(it);
        }
        List<ArchivedDecision> history = new ArrayList<>();
        while (row.get(0).equals("ARCHIVED_DECISION")) {
            if (row.size() < 3) throw new IOException("Incomplete archived decision");
            DecisionKind kind = DecisionKind.valueOf(row.get(2));
            require(row, "ARCHIVED_DECISION", kind == DecisionKind.MANUAL_INTERVALS ? 11 : 10);
            String action = row.get(9);
            if (!action.equals("REMOVED") && !action.equals("REPLACED")) throw new IOException("Invalid decision history action");
            Decision archived = kind == DecisionKind.MANUAL_INTERVALS ? decodeIntervals(row, 10)
                    : new Decision(kind, Double.parseDouble(row.get(3)),
                    row.get(4), row.get(5), Double.parseDouble(row.get(6)), Double.parseDouble(row.get(7)));
            history.add(new ArchivedDecision(row.get(1), archived, Instant.parse(row.get(8)), action.equals("REMOVED")));
            row = next(it);
        }
        return new ReviewSection(version, descriptor, decisions, history, calibrations, row);
    }

    private static int timelineIndex(List<double[]> timelines, double[] times) {
        for (int i = 0; i < timelines.size(); i++) if (Arrays.equals(timelines.get(i), times)) return i;
        return -1;
    }

    private static boolean sameSample(Fraction f, int a, int b) {
        return Double.compare(f.consumed[a], f.consumed[b]) == 0
                && Double.compare(f.lower[a], f.lower[b]) == 0 && Double.compare(f.upper[a], f.upper[b]) == 0
                && f.flags[a] == f.flags[b] && f.sourceMasks[a] == f.sourceMasks[b];
    }

    private static Fraction readRuns(Iterator<CSVRecord> it, CSVRecord fraction, List<double[]> timelines,
            int sourceCount, int version) throws IOException {
        int clock = Integer.parseInt(next(it, "TIMELINE_REF", 2).get(1));
        if (clock < 0 || clock >= timelines.size()) throw new IOException("Unknown fraction timeline");
        double[] times = timelines.get(clock);
        double[] consumed = new double[times.length], low = new double[times.length], high = new double[times.length];
        int[] flags = new int[times.length]; long[] masks = new long[times.length];
        int expected = 0; CSVRecord row = next(it);
        while (row.get(0).equals("RUN")) {
            require(row, "RUN", 8);
            int first = Integer.parseInt(row.get(1)), last = Integer.parseInt(row.get(2));
            if (first != expected || last < first || last >= times.length)
                throw new IOException("Fraction runs must cover the timeline exactly, without gaps or overlaps");
            double value = Double.parseDouble(row.get(3)), lower = Double.parseDouble(row.get(4)), upper = Double.parseDouble(row.get(5));
            int flag = Integer.parseInt(row.get(6)); long mask = Long.parseLong(row.get(7));
            int maxFlag = version >= 3 ? 127 : 63;
            if (flag < 0 || flag > maxFlag || mask < 0 || sourceCount < 63 && mask >>> sourceCount != 0)
                throw new IOException("Invalid sample provenance");
            // Version 2's gap filling was the only automatic estimate with non-exact bounds.
            if (version == 2 && Double.isFinite(value) && lower < upper && (flag & (INFERRED | USER)) == INFERRED)
                flag = (flag & ~INFERRED) | UNKNOWN | INTERPOLATED;
            Arrays.fill(consumed, first, last + 1, value); Arrays.fill(low, first, last + 1, lower);
            Arrays.fill(high, first, last + 1, upper); Arrays.fill(flags, first, last + 1, flag);
            Arrays.fill(masks, first, last + 1, mask);
            expected = last + 1; row = next(it);
        }
        require(row, "END_FRACTION", 1);
        if (expected != times.length) throw new IOException("Incomplete fraction runs");
        return new Fraction(fraction.get(1), Integer.parseInt(fraction.get(2)), fraction.get(3), fraction.get(4),
                fraction.get(5), Review.valueOf(fraction.get(6)), Boolean.parseBoolean(fraction.get(7)), fraction.get(8),
                times, consumed, low, high, flags, masks);
    }

    private static String encodeIntervals(List<ManualInterval> intervals) {
        StringJoiner joined = new StringJoiner(";");
        for (ManualInterval interval : intervals)
            joined.add(interval.start + ":" + interval.end + ":" + interval.consumed);
        return joined.toString();
    }

    private static Decision decodeIntervals(CSVRecord row, int column) throws IOException {
        List<ManualInterval> intervals = new ArrayList<>();
        for (String encoded : row.get(column).split(";", -1)) {
            String[] fields = encoded.split(":", -1);
            if (fields.length != 3) throw new IOException("Invalid manual interval");
            intervals.add(new ManualInterval(Double.parseDouble(fields[0]), Double.parseDouble(fields[1]),
                    Double.parseDouble(fields[2])));
        }
        return new Decision(intervals, row.get(4), row.get(5));
    }

    private static void equal(double[] a, double[] b) throws IOException { if (!Arrays.equals(a, b)) throw new IOException("Aggregate is not the sum of its referenced fractions"); }
    private static void verifyArtifacts(Map<String, String> artifacts) throws IOException {
        for (Map.Entry<String, String> artifact : artifacts.entrySet()) {
            try {
                java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
                try (InputStream in = Files.newInputStream(Paths.get(artifact.getKey()))) {
                    byte[] buffer = new byte[65536]; int n; while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
                }
                StringBuilder hash = new StringBuilder(); for (byte b : digest.digest()) hash.append(String.format(Locale.ROOT, "%02x", b & 255));
                if (!hash.toString().equals(artifact.getValue()))
                    throw new PrimaryEvidenceChangedException(artifact.getKey(), null);
            } catch (NoSuchFileException e) {
                throw new PrimaryEvidenceChangedException(artifact.getKey(), e);
            } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
        }
    }
    private static double[] doubles(CSVRecord row) {
        double[] a = new double[row.size() - 1]; for (int i = 0; i < a.length; i++) a[i] = Double.parseDouble(row.get(i + 1)); return a;
    }
    private static CSVRecord next(Iterator<CSVRecord> it) throws IOException { if (!it.hasNext()) throw new IOException("Truncated secondary snapshot"); return it.next(); }
    private static CSVRecord next(Iterator<CSVRecord> it, String key, int size) throws IOException { CSVRecord r = next(it); require(r, key, size); return r; }
    private static void require(CSVRecord r, String key, int size) throws IOException {
        if (r.size() == 0 || !r.get(0).equals(key) || size >= 0 && r.size() != size) throw new IOException("Expected " + key);
    }
}
