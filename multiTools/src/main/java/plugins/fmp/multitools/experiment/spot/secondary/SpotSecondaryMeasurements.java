package plugins.fmp.multitools.experiment.spot.secondary;

import java.time.Instant;
import java.util.*;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.*;

/** One common secondary representation, independent of the number or identity of primary inputs. */
public final class SpotSecondaryMeasurements {
    private SpotSecondaryMeasurements() { }
    public static final String POLICY = "deposit-state-v7";
    public static final int OBSERVED = 1, INFERRED = 2, USER = 4, UNKNOWN = 8, CONFLICT = 16, PARTIAL_VISIBILITY = 32;
    /** A point estimate added to a gap in the reviewed fraction. */
    public static final int INTERPOLATED = 64;
    public enum Review { REQUIRED, OPTIONAL, RESOLVED, CONTROL_ANOMALY }
    public enum DecisionKind { ACCEPT, INTACT, CONSUMED_FROM, EXCLUDE, KEEP_UNKNOWN, MANUAL_PLATEAU, MANUAL_INTERVALS }

    public static final class Source {
        public final SpotMeasurementMethod method;
        public final String quantity;
        public Source(SpotMeasurementMethod method, String quantity) {
            this.method = Objects.requireNonNull(method); this.quantity = Objects.requireNonNull(quantity);
            if (quantity.isEmpty()) throw new IllegalArgumentException("Choose a primary quantity");
        }
        public String id() { return method.name() + ":" + quantity; }
        @Override public String toString() {
            if (method == SpotMeasurementMethod.FILTER && quantity.equals("thresholded_signal")) return "Image filter - filtered signal";
            if (method == SpotMeasurementMethod.VERTICAL_LINE && quantity.equals("blue_signal")) return "Kymograph - blue deposit footprint";
            String name = method == SpotMeasurementMethod.COLOR ? "Color selection" : method == SpotMeasurementMethod.VERTICAL_LINE ? "Kymograph"
                    : method == SpotMeasurementMethod.X_LINES ? "X lines" : method == SpotMeasurementMethod.RIM_LINES ? "Rim lines" : "Image filter";
            return name + " - " + quantity.replace('_', ' ');
        }
        @Override public boolean equals(Object other) { return other instanceof Source && id().equals(((Source) other).id()); }
        @Override public int hashCode() { return id().hashCode(); }
        public static Source parse(String id) { int p = id.indexOf(':'); return new Source(SpotMeasurementMethod.valueOf(id.substring(0, p)), id.substring(p + 1)); }
    }
    public static final class Settings {
        public final double intactRatio, emptyRatio;
        public final int confirmations;
        public Settings(double intactRatio, double emptyRatio, int confirmations) {
            if (!(emptyRatio >= 0 && intactRatio > emptyRatio && intactRatio <= 1) || confirmations < 2)
                throw new IllegalArgumentException("Require 0 <= empty < intact <= 1 and at least two confirmations");
            this.intactRatio = intactRatio; this.emptyRatio = emptyRatio; this.confirmations = confirmations;
        }
        public static Settings defaults() { return new Settings(.8, .12, 3); }
    }
    public static final class Descriptor {
        public final String id, policy, inputFingerprint;
        public final List<Source> sources;
        public final Settings settings;
        public final Map<String, String> artifacts;
        public Descriptor(String id, String policy, String inputFingerprint, List<Source> sources, Settings settings) {
            this(id, policy, inputFingerprint, sources, settings, Collections.emptyMap());
        }
        public Descriptor(String id, String policy, String inputFingerprint, List<Source> sources, Settings settings, Map<String, String> artifacts) {
            this.id = Objects.requireNonNull(id); this.policy = Objects.requireNonNull(policy);
            this.inputFingerprint = Objects.requireNonNull(inputFingerprint);
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources)); this.settings = settings;
            this.artifacts = Collections.unmodifiableMap(new TreeMap<>(artifacts));
        }
    }
    /** Measurement-space levels used to interpret a spot's normalized consumed fraction. */
    public static final class Calibration {
        public final double hmin, hmax;
        public Calibration(double hmin, double hmax) {
            if (!Double.isFinite(hmin) || !Double.isFinite(hmax) || hmax <= hmin)
                throw new IllegalArgumentException("Require finite Hmin < Hmax");
            this.hmin = hmin; this.hmax = hmax;
        }
    }

    public static final class ManualInterval {
        public final double start, end, consumed;

        public ManualInterval(double start, double end, double consumed) {
            if (!Double.isFinite(start) || !Double.isFinite(end) || start < 0 || end < start
                    || !(consumed >= 0 && consumed <= 1))
                throw new IllegalArgumentException("Invalid manual fraction interval");
            this.start = start;
            this.end = end;
            this.consumed = consumed;
        }
    }

    public static final class Decision {
        public final DecisionKind kind;
        public final double timeSeconds;
        public final double remainingFraction, endTimeSeconds;
        public final String reason, fingerprint;
        public final List<ManualInterval> intervals;
        public Decision(DecisionKind kind, double timeSeconds, String reason, String fingerprint) {
            this(kind, timeSeconds, reason, fingerprint, Double.NaN, Double.NaN);
        }
        public Decision(DecisionKind kind, double timeSeconds, String reason, String fingerprint,
                double remainingFraction, double endTimeSeconds) {
            this(kind, timeSeconds, reason, fingerprint, remainingFraction, endTimeSeconds, Collections.emptyList());
        }
        public Decision(List<ManualInterval> intervals, String reason, String fingerprint) {
            this(DecisionKind.MANUAL_INTERVALS, 0, reason, fingerprint, Double.NaN, Double.NaN, intervals);
        }
        public Decision confirmedFor(String inputFingerprint) {
            return new Decision(kind, timeSeconds, reason, inputFingerprint, remainingFraction, endTimeSeconds, intervals);
        }
        private Decision(DecisionKind kind, double timeSeconds, String reason, String fingerprint,
                double remainingFraction, double endTimeSeconds, List<ManualInterval> intervals) {
            if (!Double.isFinite(timeSeconds) || timeSeconds < 0 || reason == null || reason.trim().isEmpty())
                throw new IllegalArgumentException("A decision requires a valid time and an explanation");
            if (kind == DecisionKind.MANUAL_PLATEAU
                    ? !(remainingFraction >= 0 && remainingFraction <= 1 && Double.isFinite(endTimeSeconds)
                            && endTimeSeconds >= timeSeconds)
                    : !Double.isNaN(remainingFraction) || !Double.isNaN(endTimeSeconds))
                throw new IllegalArgumentException("A manual plateau requires a remaining fraction between 0 and 1 and a valid time interval");
            this.kind = Objects.requireNonNull(kind); this.timeSeconds = timeSeconds; this.reason = reason;
            this.fingerprint = Objects.requireNonNull(fingerprint);
            this.remainingFraction = remainingFraction;
            this.endTimeSeconds = endTimeSeconds;
            List<ManualInterval> ordered = new ArrayList<>(intervals);
            if ((kind == DecisionKind.MANUAL_INTERVALS) != !ordered.isEmpty())
                throw new IllegalArgumentException("Enter at least one manual fraction interval");
            ordered.sort(Comparator.comparingDouble(interval -> interval.start));
            for (int i = 1; i < ordered.size(); i++)
                if (ordered.get(i - 1).end >= ordered.get(i).start)
                    throw new IllegalArgumentException("Manual fraction intervals must not overlap");
            this.intervals = Collections.unmodifiableList(ordered);
        }
    }
    public static final class Input {
        public final Spot spot;
        public final Map<Source, SpotMethodResult> primary;
        public final int cageFlies;
        public Input(Spot spot, Map<Source, SpotMethodResult> primary) {
            this(spot, primary, -1);
        }
        public Input(Spot spot, Map<Source, SpotMethodResult> primary, int cageFlies) {
            this.spot = Objects.requireNonNull(spot); this.primary = Collections.unmodifiableMap(new LinkedHashMap<>(primary));
            this.cageFlies = cageFlies;
        }
        public boolean isNoFlyControl() {
            return cageFlies == 0 && spot.getProperties().getCageID() >= 0
                    && !spot.isConsumedBeforeRecording() && spot.getProperties().getConsumptionEvent() == null;
        }
        public boolean matchesControlPosition(Input other) {
            plugins.fmp.multitools.experiment.spot.SpotProperties a = spot.getProperties(), b = other.spot.getProperties();
            return a.getCageID() >= 0 && b.getCageID() >= 0 && a.getCageID() != b.getCageID()
                    && a.getCageRow() >= 0 && a.getCageRow() == b.getCageRow()
                    && a.getCageColumn() >= 0 && a.getCageColumn() == b.getCageColumn()
                    && Objects.equals(a.getStimulus(), b.getStimulus())
                    && Objects.equals(a.getConcentration(), b.getConcentration());
        }
    }
    public static final class Fraction {
        public final String spot, stimulus, concentration, descriptorId, explanation;
        public final int cage;
        public final Review review;
        public final boolean excluded;
        public final double[] times, consumed, lower, upper;
        public final int[] flags;
        /** Bit i identifies descriptor.sources[i]. Inputs are evidence, not independent votes. */
        public final long[] sourceMasks;
        public Fraction(String spot, int cage, String stimulus, String concentration, String descriptorId,
                Review review, boolean excluded, String explanation, double[] times, double[] consumed,
                double[] lower, double[] upper, int[] flags, long[] sourceMasks) {
            int n = times.length;
            if (consumed.length != n || lower.length != n || upper.length != n || flags.length != n || sourceMasks.length != n)
                throw new IllegalArgumentException("Secondary sample arrays must share one timeline");
            for (int i = 0; i < n; i++) {
                if (!Double.isFinite(times[i]) || times[i] < 0 || i > 0 && times[i] <= times[i - 1]
                        || !(lower[i] >= 0 && upper[i] <= 1 && lower[i] <= upper[i])
                        || Double.isInfinite(consumed[i]) || Double.isFinite(consumed[i]) && (consumed[i] < lower[i] || consumed[i] > upper[i]))
                    throw new IllegalArgumentException("Invalid secondary time or fraction bounds");
            }
            this.spot = spot; this.cage = cage; this.stimulus = stimulus == null ? "" : stimulus; this.concentration = concentration == null ? "" : concentration;
            this.descriptorId = descriptorId; this.review = review; this.excluded = excluded; this.explanation = explanation;
            this.times = times.clone(); this.consumed = consumed.clone(); this.lower = lower.clone(); this.upper = upper.clone();
            this.flags = flags.clone(); this.sourceMasks = sourceMasks.clone();
        }

        // Under the deposit protocol an intact first state also establishes the initial state.
        // This inference survives exports that omit interpolated transition samples.
        Fraction withInitialIntactState() {
            if (excluded) return this;
            int first = 0;
            while (first < consumed.length && !Double.isFinite(consumed[first])) {
                if ((flags[first] & (USER | CONFLICT)) != 0 || lower[first] > 0) return this;
                first++;
            }
            if (first == 0 || first == consumed.length || consumed[first] != 0
                    || (flags[first] & (CONFLICT | INTERPOLATED)) != 0) return this;

            Fraction filled = new Fraction(spot, cage, stimulus, concentration, descriptorId, review, excluded,
                    explanation, times, consumed, lower, upper, flags, sourceMasks);
            for (int i = 0; i < first; i++) {
                filled.consumed[i] = filled.upper[i] = 0;
                filled.flags[i] = (flags[i] & ~UNKNOWN) | INFERRED;
                filled.sourceMasks[i] = sourceMasks[first];
            }
            return filled;
        }

        // Apply after review edits so an interval can supply the last fraction, and an
        // explicit KEEP_UNKNOWN can prevent filling. Interior gaps are handled separately.
        Fraction withLastKnownEnding() {
            if (excluded) return this;
            int last = consumed.length - 1;
            while (last >= 0 && !Double.isFinite(consumed[last])) {
                if ((flags[last] & (USER | CONFLICT)) != 0) return this;
                last--;
            }
            if (last < 0 || last == consumed.length - 1) return this;
            String note = String.format(Locale.ROOT,
                    "Carried forward %.2f%% consumed from %.2f min through the undefined ending. ",
                    consumed[last] * 100, times[last] / 60);
            Fraction filled = new Fraction(spot, cage, stimulus, concentration, descriptorId, review, excluded,
                    note + explanation, times, consumed, lower, upper, flags, sourceMasks);
            for (int i = last + 1; i < consumed.length; i++) {
                filled.consumed[i] = consumed[last];
                filled.lower[i] = lower[last];
                filled.upper[i] = upper[last];
                filled.flags[i] = INFERRED;
                filled.sourceMasks[i] = sourceMasks[last];
            }
            return filled;
        }

        public Fraction withInterpolatedGaps() {
            // Saved snapshots can predate the initial-state inference.
            return interpolateGaps(withInitialIntactState());
        }

        public Fraction withoutInterpolatedGaps() {
            double[] values = null;
            int[] originalFlags = null;
            for (int i = 0; i < flags.length; i++) {
                if ((flags[i] & INTERPOLATED) == 0) continue;
                if (values == null) {
                    values = consumed.clone();
                    originalFlags = flags.clone();
                }
                values[i] = Double.NaN;
                originalFlags[i] = flags[i] & ~INTERPOLATED;
            }
            return values == null ? this : withSamples(values, originalFlags);
        }

        private Fraction withSamples(double[] values, int[] sampleFlags) {
            return new Fraction(spot, cage, stimulus, concentration, descriptorId, review, excluded, explanation,
                    times, values, lower, upper, sampleFlags, sourceMasks);
        }
    }
    public static final class Aggregate {
        public final int cage, expectedSpots;
        public final String stimulus, concentration;
        public final List<String> members;
        /** Consumed sums all member estimates. Subtotal includes only contributions with exact bounds. */
        public final double[] times, consumed, subtotal, lower, upper;
        public final int[] unresolved;
        Aggregate(int cage, String stimulus, String concentration, List<String> members, double[] times,
                double[] consumed, double[] subtotal, double[] lower, double[] upper, int[] unresolved) {
            this.cage = cage; this.stimulus = stimulus; this.concentration = concentration;
            this.members = Collections.unmodifiableList(new ArrayList<>(members)); expectedSpots = members.size();
            this.times = times; this.consumed = consumed; this.subtotal = subtotal; this.lower = lower; this.upper = upper; this.unresolved = unresolved;
        }
    }
    public static final class ArchivedDecision {
        public final String spot;
        public final Decision decision;
        public final Instant archivedAt;
        public final boolean removed;

        public ArchivedDecision(String spot, Decision decision, Instant archivedAt, boolean removed) {
            this.spot = Objects.requireNonNull(spot);
            this.decision = Objects.requireNonNull(decision);
            this.archivedAt = Objects.requireNonNull(archivedAt);
            this.removed = removed;
        }
    }

    public static final class Result {
        public final Descriptor descriptor;
        public final List<Fraction> fractions;
        public final List<Aggregate> aggregates;
        public final Map<String, Decision> decisions;
        public final List<ArchivedDecision> decisionHistory;
        public final Map<String, Map<Source, Calibration>> calibrations;
        public Result(Descriptor descriptor, List<Fraction> fractions, Map<String, Decision> decisions) {
            this(descriptor, fractions, decisions, Collections.emptyList());
        }
        public Result(Descriptor descriptor, List<Fraction> fractions, Map<String, Decision> decisions,
                List<ArchivedDecision> decisionHistory) {
            this(descriptor, fractions, decisions, decisionHistory, Collections.emptyMap());
        }
        public Result(Descriptor descriptor, List<Fraction> fractions, Map<String, Decision> decisions,
                List<ArchivedDecision> decisionHistory, Map<String, Map<Source, Calibration>> calibrations) {
            this.descriptor = descriptor; this.fractions = Collections.unmodifiableList(new ArrayList<>(fractions));
            this.decisions = Collections.unmodifiableMap(new LinkedHashMap<>(decisions));
            this.decisionHistory = Collections.unmodifiableList(new ArrayList<>(decisionHistory));
            Map<String, Map<Source, Calibration>> copy = new LinkedHashMap<>();
            calibrations.forEach((spot, levels) -> copy.put(spot,
                    Collections.unmodifiableMap(new LinkedHashMap<>(levels))));
            this.calibrations = Collections.unmodifiableMap(copy);
            this.aggregates = Collections.unmodifiableList(aggregate(fractions));
        }

        public Result withInterpolatedGaps() {
            List<Fraction> filled = new ArrayList<>(fractions.size());
            boolean changed = false;
            for (Fraction fraction : fractions) {
                Fraction next = fraction.withInterpolatedGaps();
                filled.add(next);
                changed |= next != fraction;
            }
            return changed ? new Result(descriptor, filled, decisions, decisionHistory, calibrations) : this;
        }
    }

    private static Fraction interpolateGaps(Fraction fraction) {
        if (fraction.excluded) return fraction;
        double[] values = null;
        int[] flags = null;
        int left = -1;
        for (int right = 0; right < fraction.times.length; right++) {
            int sampleFlags = fraction.flags[right];
            boolean known = Double.isFinite(fraction.consumed[right]);
            if ((sampleFlags & CONFLICT) != 0 || (!known && (sampleFlags & USER) != 0)) {
                left = -1;
                continue;
            }
            if (!known) continue;
            if (left >= 0 && right > left + 1) {
                // A gap between manually assigned intervals is part of the review decision.
                if ((fraction.flags[left] & sampleFlags & USER) != 0) {
                    left = right;
                    continue;
                }
                if (values == null) {
                    values = fraction.consumed.clone();
                    flags = fraction.flags.clone();
                }
                double duration = fraction.times[right] - fraction.times[left];
                double change = fraction.consumed[right] - fraction.consumed[left];
                for (int i = left + 1; i < right; i++) {
                    double weight = (fraction.times[i] - fraction.times[left]) / duration;
                    double estimate = fraction.consumed[left] + weight * change;
                    values[i] = Math.max(fraction.lower[i], Math.min(fraction.upper[i], estimate));
                    flags[i] |= INTERPOLATED;
                }
            }
            left = right;
        }
        return values == null ? fraction : fraction.withSamples(values, flags);
    }

    public static List<Aggregate> aggregate(List<Fraction> fractions) {
        Map<List<Object>, List<Fraction>> groups = new LinkedHashMap<>();
        for (Fraction f : fractions) if (!f.excluded && f.cage >= 0)
            groups.computeIfAbsent(Arrays.asList(f.cage, f.stimulus, f.concentration), k -> new ArrayList<>()).add(f);
        List<Aggregate> result = new ArrayList<>();
        for (List<Fraction> group : groups.values()) {
            Fraction first = group.get(0);
            boolean sharedClock = group.stream().allMatch(f -> Arrays.equals(first.times, f.times));
            double[] times = first.times.clone();
            if (!sharedClock) {
                TreeSet<Double> union = new TreeSet<>();
                for (Fraction f : group) for (double t : f.times) union.add(t);
                times = union.stream().mapToDouble(Double::doubleValue).toArray();
            }
            List<String> members = new ArrayList<>();
            for (Fraction f : group) members.add(f.spot);
            double[] sum = new double[times.length], subtotal = sum.clone(), low = sum.clone(), high = sum.clone();
            int[] missing = new int[times.length];
            for (int t = 0; t < times.length; t++) {
                for (Fraction f : group) {
                    int i = sharedClock ? t : Arrays.binarySearch(f.times, times[t]);
                    if (i < 0) { missing[t]++; high[t]++; sum[t] = Double.NaN; continue; }
                    low[t] += f.lower[i]; high[t] += f.upper[i];
                    sum[t] += f.consumed[i];
                    if (Double.isFinite(f.consumed[i]) && f.lower[i] == f.upper[i]) subtotal[t] += f.consumed[i];
                    else missing[t]++;
                }
            }
            result.add(new Aggregate(first.cage, first.stimulus, first.concentration, members, times, sum, subtotal, low, high, missing));
        }
        return result;
    }
}
