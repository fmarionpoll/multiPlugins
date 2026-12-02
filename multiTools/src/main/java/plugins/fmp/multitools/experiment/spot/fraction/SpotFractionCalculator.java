package plugins.fmp.multitools.experiment.spot.fraction;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.*;

/** Shared calculation used by the common panel and available to future exports. Does not read images or edit primary measurements. */
public final class SpotFractionCalculator {
    private SpotFractionCalculator() { }

    public static final class Input {
        public final String name, stimulus, concentration;
        public final java.awt.Color color;
        public final int cage;
        public final boolean preconsumed;
        public final SpotConsumptionEvent consumptionEvent;
        public final SpotMethodResult result;
        public Input(Spot spot, SpotMeasurementMethod method) {
            name = spot.getName(); cage = spot.getProperties().getCageID();
            stimulus = spot.getProperties().getStimulus(); concentration = spot.getProperties().getConcentration();
            color = spot.getProperties().getColor();
            preconsumed = spot.isConsumedBeforeRecording(); result = spot.getMethodMeasurements().get(method);
            consumptionEvent = spot.getProperties().getConsumptionEvent();
        }
        public Input(Input source, SpotConsumptionEvent event) {
            name = source.name; stimulus = source.stimulus; concentration = source.concentration;
            color = source.color;
            cage = source.cage; preconsumed = source.preconsumed; result = source.result; consumptionEvent = event;
        }
        public boolean acceptsUnknownPrefix() { return !preconsumed && consumptionEvent != null && (consumptionEvent.coversWholeRecording()
                || consumptionEvent.kind == SpotConsumptionEvent.Kind.FULLY_CONSUMED_FROM && (consumptionEvent.acceptEarlierUnknown || consumptionEvent.firstImage == 0)); }
    }

    public static final class Row {
        public final Input input;
        public final Key key;
        public final Reference reference;
        public final SpotDerivedSeries fractions;
        private final double[] corrected, factors;
        private final int[] support;
        public final List<String> issues;
        public final boolean excluded;
        public final int markedChanges;
        public final ReferenceStatus referenceStatus;
        public final boolean reviewedByUser, fullyConsumed;
        Row(Input input, Key key, Reference reference, SpotDerivedSeries fractions, double[] corrected,
                double[] factors, int[] support, List<String> issues, boolean excluded, int markedChanges) {
            this.input = input; this.key = key; this.reference = reference; this.fractions = fractions;
            this.corrected = corrected.clone(); this.factors = factors.clone(); this.support = support.clone();
            this.issues = Collections.unmodifiableList(new ArrayList<>(issues)); this.excluded = excluded; this.markedChanges = markedChanges;
            this.referenceStatus = reference == null ? ReferenceStatus.NOT_DEFINED : reference.status;
            this.reviewedByUser = input.consumptionEvent != null || reference != null && reference.reviewedByUser;
            this.fullyConsumed = reference != null && reference.kind == ReferenceKind.FULLY_CONSUMED;
        }
        public double[] corrected() { return corrected.clone(); }
        public double[] factors() { return factors.clone(); }
        public int[] support() { return support.clone(); }
        public double[] remaining() {
            if (fullyConsumed) return new double[corrected.length];
            double[] a = new double[corrected.length]; Arrays.fill(a, Double.NaN);
            if (fractions != null && !excluded && referenceStatus != ReferenceStatus.NOT_DEFINED) a = fractions.getValues();
            if (!excluded && input.consumptionEvent != null) {
                double[] times = input.result.getTimesSeconds();
                for (int i = 0; i < a.length; i++) if (input.consumptionEvent.applies(times[i])) a[i] = input.consumptionEvent.remaining(times[i]);
            }
            return a;
        }
        public double[] consumed() {
            double[] a = remaining(); for (int i = 0; i < a.length; i++) a[i] = 1 - a[i]; return a;
        }
    }

    /** Replaces only this method/quantity's review items and records newly established initial references. */
    public static List<Row> calculate(List<Input> inputs, Key selection, SpotFractionPlan plan) {
        plan.review.removeIf(r -> r.key.method == selection.method && r.key.quantity.equals(selection.quantity));
        List<Input> available = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (Input in : inputs) {
            if (!names.add(in.name)) throw new IllegalArgumentException("Duplicate spot name: " + in.name);
            Key key = selection.forSpot(in.name);
            Reference previous = plan.references.get(key);
            if (in.preconsumed) plan.references.put(key, new Reference(ReferenceKind.FULLY_CONSUMED, Double.NaN, 0,
                    "User declared fully consumed before first image; consumed = 1 at every timestamp; no hmax required",
                    true, "spot-tag:" + in.name, Collections.emptyList(), ReferenceStatus.NOT_DEFINED, true));
            else if (previous != null && previous.kind == ReferenceKind.FULLY_CONSUMED) plan.references.remove(key);
            if (in.result != null && in.result.getQuantities().containsKey(selection.quantity)) available.add(in);
            else {
                Reference ref = plan.references.get(selection.forSpot(in.name));
                if (!in.acceptsUnknownPrefix() && (ref == null || ref.kind != ReferenceKind.FAILED_DEPOSIT && ref.kind != ReferenceKind.FULLY_CONSUMED)) {
                    if (ref != null && !ref.fingerprint.equals(fingerprint(in, selection.quantity, Collections.emptyList(), Collections.emptyMap())))
                        plan.references.put(key, new Reference(ref.kind, ref.value, ref.timeSeconds, ref.source, false,
                                ref.fingerprint, ref.donors, ReferenceStatus.NOT_DEFINED, false).withEmptyLevel(ref.emptyLevel));
                    plan.review.add(new Review(selection.forSpot(in.name), "Primary measurements unavailable; collect measurements again"));
                }
            }
        }
        if (inputs.isEmpty()) plan.review.add(new Review(selection.forSpot(""), "No spots or primary measurements available"));
        Map<String, Input> byName = new LinkedHashMap<>(); for (Input in : available) byName.put(in.name, in);
        Map<String, FilteredSpotClassifier.Proposal> proposals = new HashMap<>();
        if (selection.method == SpotMeasurementMethod.FILTER && ("thresholded_signal".equals(selection.quantity)
                || "fly_pixel_excluded_signal".equals(selection.quantity)))
            proposals = FilteredSpotClassifier.classify(available, selection.quantity, 600);
        // Establish visible initial references first so donor selection does not depend on spot order.
        for (Input in : available) {
            Key key = selection.forSpot(in.name);
            Settings settings = plan.settingsFor(key);
            Reference existing = plan.references.get(key);
            FilteredSpotClassifier.Proposal proposal = proposals.get(in.name);
            if (proposal != null && (in.consumptionEvent == null
                    || in.consumptionEvent.kind == SpotConsumptionEvent.Kind.FULLY_CONSUMED_FROM) && !in.preconsumed
                    && settings.referenceEstimation == ReferenceEstimation.INITIAL_OBSERVATION
                    && (existing == null || existing.kind == ReferenceKind.UNDEFINED
                            || automatic(existing.kind) && !existing.reviewedByUser)) {
                plan.references.remove(key);
                if (proposal.usable() && (in.consumptionEvent == null || proposal.baselineEnd < in.consumptionEvent.timeSeconds))
                    plan.references.put(key, reference(in, selection.quantity,
                        ReferenceKind.AUTOMATIC_MEDIAN, proposal.hmax, proposal.time, proposal.source,
                        true, Collections.emptyList(), byName, false).withEmptyLevel(proposal.h0));
                continue;
            }
            if (existing != null && automatic(existing.kind) && !sameReferenceRecipe(in, existing, settings)) {
                plan.references.remove(key);
            }
            // Mark reviewed may have stored an UNDEFINED placeholder. It is not a chosen reference,
            // so retry estimation after calculation rules or measurements become usable.
            // Keep the placeholder if no candidate is found; never replace an explicit decision here.
            if ((!plan.references.containsKey(key) || existing != null && existing.kind == ReferenceKind.UNDEFINED) && !in.preconsumed) {
                double[] raw = in.result.getQuantity(selection.quantity).getRawValues();
                int[] flags = FilteredSignalValidity.flags(in.result, selection.quantity);
                MedianWindow window = medianWindow(in, settings);
                if (window != null) {
                    double baseline = baselineMedian(in, selection.quantity, raw, flags, window);
                    if (Double.isFinite(baseline) && baseline > 0) plan.references.put(key,
                            reference(in, selection.quantity, ReferenceKind.BASELINE_MEDIAN, baseline,
                                    window.start, window.source, true, Collections.emptyList(), byName, false));
                } else if (settings.referenceEstimation == ReferenceEstimation.INITIAL_OBSERVATION) {
                    int first = firstClearPositive(in, selection.quantity, raw, flags, in.result.getFlyEvidence());
                    if (first >= 0 && (in.consumptionEvent == null || in.consumptionEvent.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION || in.result.getTimesSeconds()[first] < in.consumptionEvent.timeSeconds)) {
                        boolean usable = first == 0 || initiallyOccluded(in, flags, in.result.getFlyEvidence(), first);
                        plan.references.put(key, reference(in, selection.quantity, first == 0 ? ReferenceKind.INITIAL : ReferenceKind.DELAYED,
                                raw[first], in.result.getTimesSeconds()[first], first == 0 ? "Initial valid observation"
                                        : usable ? "Initially occluded; first clear observation used as an estimated reference. Earlier consumption is unknown."
                                        : "First clear observation after unavailable or rejected data; reference requires review",
                                usable, Collections.emptyList(), byName, false));
                    }
                } else if (settings.referenceEstimation == ReferenceEstimation.OBSERVED_MAXIMUM) {
                    int peak = -1;
                    for (int i = 0; i < raw.length; i++)
                        if (flags[i] == 0 && Double.isFinite(raw[i]) && raw[i] > 0 && (peak < 0 || raw[i] > raw[peak])
                                && (in.consumptionEvent == null || in.consumptionEvent.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION || in.result.getTimesSeconds()[i] < in.consumptionEvent.timeSeconds)) peak = i;
                    if (peak >= 0) plan.references.put(key, reference(in, selection.quantity, ReferenceKind.OBSERVED_MAXIMUM,
                            raw[peak], in.result.getTimesSeconds()[peak], "Maximum valid observation; not an estimate of the original deposit",
                            true, Collections.emptyList(), byName, false));
                }
            }
        }
        List<Row> rows = new ArrayList<>();
        Map<String, Boolean> unchanged = new HashMap<>();
        for (Input in : available) {
            Reference ref = plan.references.get(selection.forSpot(in.name));
            if (ref != null && ref.kind != ReferenceKind.FULLY_CONSUMED && ref.kind != ReferenceKind.FAILED_DEPOSIT) {
                boolean matched = matches(ref, in, selection.quantity, byName);
                if (!matched) {
                    ref = new Reference(ref.kind, ref.value, ref.timeSeconds, ref.source, false, ref.fingerprint, ref.donors,
                            ReferenceStatus.NOT_DEFINED, false).withEmptyLevel(ref.emptyLevel);
                    plan.references.put(selection.forSpot(in.name), ref);
                } else if (ref.kind == ReferenceKind.DELAYED && !ref.approved && !ref.reviewedByUser) {
                    int index = Arrays.binarySearch(in.result.getTimesSeconds(), ref.timeSeconds);
                    if (index >= 0 && initiallyOccluded(in, FilteredSignalValidity.flags(in.result, selection.quantity), in.result.getFlyEvidence(), index)) {
                        ref = new Reference(ref.kind, ref.value, ref.timeSeconds, ref.source, true, ref.fingerprint, ref.donors,
                                ReferenceStatus.ESTIMATED, false);
                        plan.references.put(selection.forSpot(in.name), ref);
                    }
                }
            }
            unchanged.put(in.name, ref != null && matches(ref, in, selection.quantity, byName));
        }
        Map<DriftKey, Drift> driftCache = new HashMap<>();
        for (Input in : available) {
            Key key = selection.forSpot(in.name);
            Settings settings = plan.settingsFor(key);
            Reference ref = plan.references.get(key);
            List<String> issues = new ArrayList<>();
            boolean excluded = ref != null && ref.kind == ReferenceKind.FAILED_DEPOSIT;
            if (ref != null && ref.kind == ReferenceKind.FULLY_CONSUMED
                    || !excluded && in.consumptionEvent != null && in.consumptionEvent.coversWholeRecording()) {
                double[] raw = in.result.getQuantity(selection.quantity).getRawValues(), factors = new double[raw.length];
                Arrays.fill(factors, 1);
                rows.add(new Row(in, key, ref, null, raw, factors, new int[raw.length], Collections.emptyList(), false, 0));
                continue;
            }
            boolean matched = Boolean.TRUE.equals(unchanged.get(in.name));
            if (!excluded && !in.acceptsUnknownPrefix()) {
                FilteredSpotClassifier.Proposal proposal = proposals.get(in.name);
                if ((ref == null || ref.kind == ReferenceKind.UNDEFINED) && proposal != null
                        && settings.referenceEstimation == ReferenceEstimation.INITIAL_OBSERVATION
                        && in.consumptionEvent == null) issues.add(proposal.source);
                else if (ref == null || ref.kind == ReferenceKind.UNDEFINED) issues.add(settings.referenceEstimation == ReferenceEstimation.BASELINE_MEDIAN
                                || settings.referenceEstimation == ReferenceEstimation.INTACT_RECORDING_MEDIAN
                                ? "Reference needs a verified intact period, at least three valid observed samples and a positive median; do not include feeding"
                                : "No usable initial reference: inspect original measurements or identify failed deposit, pre-consumption or another reference");
                else if (!matched) issues.add("Primary measurements or donor measurements changed; reapprove the reference");
                else if (!ref.approved) issues.add("Initial reference is delayed or provisional; review required");
            }
            double[] values = in.result.getQuantity(selection.quantity).getRawValues();
            int[] flags = FilteredSignalValidity.flags(in.result, selection.quantity);
            FilteredSpotClassifier.Proposal proposal = proposals.get(in.name);
            double emptyLevel = ref == null ? 0 : ref.emptyLevel;
            for (int i = 0; i < values.length; i++) values[i] -= emptyLevel;
            if (ref != null && ref.kind == ReferenceKind.DELAYED) {
                double[] times = in.result.getTimesSeconds(), fly = in.result.getFlyEvidence();
                for (int i = 0; i < times.length && times[i] < ref.timeSeconds; i++)
                    if (Double.isFinite(fly[i]) && fly[i] > 0 && !clearFlyEvidence(in, fly[i])) flags[i] |= SpotSampleFlags.OCCLUDED;
            }
            double[] factors = new double[values.length]; Arrays.fill(factors, 1);
            int[] support = new int[values.length];
            if (settings.illumination != Illumination.NONE && !excluded && ref != null && ref.status != ReferenceStatus.NOT_DEFINED) {
                DriftKey driftKey = new DriftKey(settings.illumination, settings.illumination == Illumination.CAGE ? in.cage : -1,
                        in.result.getTimesSeconds());
                Drift drift = driftCache.get(driftKey);
                if (drift == null) { drift = drift(in, available, selection, plan, unchanged, settings.illumination); driftCache.put(driftKey, drift); }
                factors = drift.factors; support = drift.support;
                boolean warned = false;
                for (int t = 0; t < values.length; t++) {
                    if (!Double.isFinite(factors[t])) {
                        values[t] = Double.NaN; flags[t] |= SpotSampleFlags.INVALID_BACKGROUND;
                        if (!warned) { issues.add("Illumination correction lacks sufficient stable, aligned spots from sample " + t); warned = true; }
                    } else values[t] /= factors[t];
                }
            }
            double tolerance = 0;
            if (settings.toleranceMode == Tolerance.ABSOLUTE) tolerance = settings.tolerance;
            else if (settings.toleranceMode == Tolerance.PERCENT_REFERENCE && ref != null) tolerance = ref.value * settings.tolerance / 100;
            else if (settings.toleranceMode == Tolerance.ROBUST_NOISE && ref != null && ref.status != ReferenceStatus.NOT_DEFINED) {
                tolerance = noise(values, flags);
                if (!Double.isFinite(tolerance)) { tolerance = 0; issues.add("Too few valid adjacent measurements to estimate noise"); }
            }
            SpotDerivedSeries derived = null;
            int changes = 0;
            if (ref != null && !excluded) {
                double normalizedReference = ref.value - emptyLevel;
                if (settings.illumination != Illumination.NONE) {
                    double[] clock = in.result.getTimesSeconds();
                    int referenceSample = Arrays.binarySearch(clock, ref.timeSeconds);
                    if (ref.kind == ReferenceKind.BASELINE_MEDIAN || ref.kind == ReferenceKind.AUTOMATIC_MEDIAN) {
                        MedianWindow window = ref.kind == ReferenceKind.AUTOMATIC_MEDIAN && proposal != null
                                ? new MedianWindow(proposal.time, proposal.baselineEnd, proposal.source) : medianWindow(in, settings);
                        int[] referenceFlags = flags.clone();
                        if (ref.kind == ReferenceKind.AUTOMATIC_MEDIAN && proposal != null)
                            for (int sample : proposal.referenceExclusions) referenceFlags[sample] |= SpotSampleFlags.MANUALLY_REJECTED;
                        normalizedReference = baselineMedian(in, selection.quantity, values, referenceFlags, window);
                        if (!(normalizedReference > 0)) issues.add("Illumination correction is unavailable for the baseline period");
                    } else if (referenceSample >= 0) {
                        if (Double.isFinite(factors[referenceSample])) normalizedReference /= factors[referenceSample];
                        else { normalizedReference = Double.NaN; issues.add("Illumination correction is unavailable at the reference time"); }
                    } else if (clock.length > 0 && ref.timeSeconds >= clock[0] && ref.timeSeconds <= clock[clock.length - 1]) {
                        normalizedReference = Double.NaN; issues.add("Select a sampled reference time before applying illumination correction");
                    }
                }
                if (Double.isFinite(normalizedReference) && normalizedReference > 0) {
                    SpotMethodResult corrected = new SpotMethodResult(in.result.getMethod(), in.result.getTimesSeconds(),
                            in.result.getFlyEvidence(), in.result.getFlyEvidenceUnit(), in.result.getParameters(),
                            Collections.singletonList(new SpotMeasuredQuantity(selection.quantity,
                                    in.result.getQuantity(selection.quantity).getUnit(), values, flags)));
                    SpotProcessingSettings processing = new SpotProcessingSettings(settings.changingGap, settings.similarGap, settings.tail,
                            settings.maximumGapSeconds, settings.toleranceMode == Tolerance.PERCENT_REFERENCE
                                    ? normalizedReference * settings.tolerance / 100 : tolerance, settings.medianRadius, SpotProcessingSettings.BaselinePolicy.EXPLICIT,
                            normalizedReference, ref.timeSeconds, ref.source, ref.approved && matched);
                    derived = SpotSeriesProcessor.process(corrected, selection.quantity, processing);
                    if (derived.reviewRequired && ref.approved && matched && issues.isEmpty() && !in.acceptsUnknownPrefix()) issues.add("No usable observations remain for this reference");
                    for (SpotDerivedSeries.Gap gap : derived.getGaps()) {
                        if (gap.kind == SpotDerivedSeries.GapKind.INTERNAL && !gap.connectableForDisplay) changes++;
                        if (gap.kind == SpotDerivedSeries.GapKind.TRAILING && settings.tail == SpotProcessingSettings.TailPolicy.REVIEW
                                && (in.consumptionEvent == null || !in.acceptsUnknownPrefix() && gapHasUncoveredSamples(in, gap)))
                            issues.add("Final occlusion: choose missing values or an explicit held estimate");
                    }
                }
            }
            for (String issue : issues) plan.review.add(new Review(key, issue));
            rows.add(new Row(in, key, ref, derived, values, factors, support, issues, excluded, changes));
        }
        return rows;
    }

    private static boolean gapHasUncoveredSamples(Input in, SpotDerivedSeries.Gap gap) {
        double[] times = in.result.getTimesSeconds();
        for (int i = gap.firstMissing; i <= gap.lastMissing; i++) if (!in.consumptionEvent.applies(times[i])) return true;
        return false;
    }

    public static Reference reference(Input input, String quantity, ReferenceKind kind, double value, double time,
            String source, boolean approved, List<String> donors, Map<String, Input> inputs) {
        return reference(input, quantity, kind, value, time, source, approved, donors, inputs, true);
    }

    private static Reference reference(Input input, String quantity, ReferenceKind kind, double value, double time,
            String source, boolean approved, List<String> donors, Map<String, Input> inputs, boolean reviewed) {
        return new Reference(kind, value, time, source, approved, fingerprint(input, quantity, donors, inputs), donors,
                Reference.statusFor(kind, approved), reviewed);
    }

    public static Reference markReviewed(Input input, String quantity, Reference existing, Map<String, Input> inputs) {
        if (existing != null && (existing.kind == ReferenceKind.FULLY_CONSUMED || existing.kind == ReferenceKind.FAILED_DEPOSIT)) return existing;
        return reference(input, quantity, existing == null ? ReferenceKind.UNDEFINED
                        : existing.kind == ReferenceKind.AUTOMATIC_MEDIAN ? ReferenceKind.EXPLICIT : existing.kind,
                existing == null ? Double.NaN : existing.value, existing == null ? 0 : existing.timeSeconds,
                existing == null ? "Inspected by user; no usable reference defined" : existing.source,
                existing != null && existing.approved, existing == null ? Collections.emptyList() : existing.donors, inputs, true)
                .withEmptyLevel(existing == null ? 0 : existing.emptyLevel);
    }

    private static boolean automatic(ReferenceKind kind) {
        return kind == ReferenceKind.INITIAL || kind == ReferenceKind.DELAYED
                || kind == ReferenceKind.OBSERVED_MAXIMUM || kind == ReferenceKind.BASELINE_MEDIAN
                || kind == ReferenceKind.AUTOMATIC_MEDIAN;
    }

    private static boolean sameReferenceRecipe(Input input, Reference ref, Settings settings) {
        MedianWindow window = medianWindow(input, settings);
        if (window != null) return ref.kind == ReferenceKind.BASELINE_MEDIAN && ref.source.equals(window.source);
        switch (settings.referenceEstimation) {
        case INITIAL_OBSERVATION: return ref.kind == ReferenceKind.INITIAL || ref.kind == ReferenceKind.DELAYED;
        case OBSERVED_MAXIMUM: return ref.kind == ReferenceKind.OBSERVED_MAXIMUM;
        case BASELINE_MEDIAN:
        case INTACT_RECORDING_MEDIAN: return false;
        default: throw new IllegalArgumentException("Unknown reference estimation");
        }
    }

    private static String baselineSource(Settings settings) {
        return "Median of valid observations from " + settings.baselineStartSeconds + " to "
                + settings.baselineEndSeconds + " seconds (at least 3 samples)";
    }

    private static final class MedianWindow {
        final double start, end;
        final String source;
        MedianWindow(double start, double end, String source) {
            this.start = start; this.end = end; this.source = source;
        }
    }

    private static MedianWindow medianWindow(Input input, Settings settings) {
        SpotConsumptionEvent event = input.consumptionEvent;
        if (input.result.getMethod() == SpotMeasurementMethod.FILTER
                && settings.referenceEstimation == ReferenceEstimation.INITIAL_OBSERVATION
                && event != null && event.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION) {
            return new MedianWindow(event.timeSeconds, event.lastTimeSeconds,
                    "Median of user-verified intact observations from " + event.timeSeconds + " to "
                            + event.lastTimeSeconds + " seconds (at least 3 samples)");
        }
        if (settings.referenceEstimation == ReferenceEstimation.INTACT_RECORDING_MEDIAN) {
            // A whole-recording reference contradicts a recorded consumption event.
            if (event != null && !event.entireRecording()) return null;
            return new MedianWindow(0, Double.POSITIVE_INFINITY,
                    "Median of whole recording, verified intact by estimator selection (at least 3 samples)");
        }
        if (settings.referenceEstimation == ReferenceEstimation.BASELINE_MEDIAN) {
            // Full consumption is not feeding onset; the user must verify this selected period.
            if (event != null && event.kind != SpotConsumptionEvent.Kind.NO_CONSUMPTION
                    && settings.baselineEndSeconds >= event.timeSeconds) return null;
            return new MedianWindow(settings.baselineStartSeconds, settings.baselineEndSeconds, baselineSource(settings));
        }
        return null;
    }

    private static double baselineMedian(Input input, String quantity, double[] raw, int[] flags, MedianWindow window) {
        if (window == null) return Double.NaN;
        double[] times = input.result.getTimesSeconds(), fly = input.result.getFlyEvidence();
        double[] samples = new double[raw.length]; int n = 0;
        for (int i = 0; i < raw.length; i++)
            if (times[i] >= window.start && times[i] <= window.end
                    && flags[i] == 0 && Double.isFinite(raw[i])
                    && (input.result.getMethod() != SpotMeasurementMethod.FILTER
                            || FilteredSignalValidity.supports(input.result, quantity) || clearFlyEvidence(input, fly[i])))
                samples[n++] = raw[i];
        return n >= 3 ? median(Arrays.copyOf(samples, n)) : Double.NaN;
    }

    public static Reference borrow(Input target, Key selection, List<String> donors, SpotFractionPlan plan,
            Map<String, Input> inputs, boolean preconsumed) {
        if (target.preconsumed) throw new IllegalArgumentException("Fully consumed spots do not need a borrowed reference");
        if (donors.isEmpty() || donors.contains(target.name)) throw new IllegalArgumentException("Choose other comparable donor spots");
        if (target.cage < 0) throw new IllegalArgumentException("Assign a cage before borrowing a reference");
        double[] values = new double[donors.size()];
        for (int i = 0; i < values.length; i++) {
            Reference ref = plan.references.get(selection.forSpot(donors.get(i)));
            Input donor = inputs.get(donors.get(i));
            if (donor == null || donor.cage != target.cage || !canDonate(ref)
                    || !matches(ref, donor, selection.quantity, inputs))
                throw new IllegalArgumentException("Donors need usable, unchanged intact references in the same cage");
            values[i] = ref.value;
        }
        return reference(target, selection.quantity, ReferenceKind.BORROWED,
                median(values), target.result.getTimesSeconds().length == 0 ? 0 : target.result.getTimesSeconds()[0],
                "Median initial reference from " + String.join(", ", donors), true, donors, inputs);
    }

    public static boolean canDonate(Reference ref) {
        return ref != null && ref.approved && (ref.kind == ReferenceKind.INITIAL
                || ref.kind == ReferenceKind.BASELINE_MEDIAN || ref.kind == ReferenceKind.AUTOMATIC_MEDIAN
                || ref.kind == ReferenceKind.EXPLICIT && ref.reviewedByUser);
    }

    private static int firstClearPositive(Input in, String quantity, double[] values, int[] flags, double[] fly) {
        // The first clear view may show an empty spot. A later deposit must not become its initial reference.
        for (int i = 0; i < values.length; i++) if (flags[i] == 0 && Double.isFinite(values[i])
                && (FilteredSignalValidity.supports(in.result, quantity) || clearFlyEvidence(in, fly[i]))) return values[i] > 0 ? i : -1;
        return -1;
    }

    private static boolean initiallyOccluded(Input in, int[] flags, double[] fly, int first) {
        for (int i = 0; i < first; i++)
            if (flags[i] != SpotSampleFlags.OCCLUDED && !(flags[i] == 0 && Double.isFinite(fly[i]) && fly[i] > 0 && !clearFlyEvidence(in, fly[i]))) return false;
        return true;
    }

    /** Camera methods record the occupancy gate used to flag occlusions; sub-threshold pixels are not an occlusion. */
    static boolean clearFlyEvidence(Input in, double fly) {
        if (!Double.isFinite(fly) || fly < 0) return false;
        if (fly == 0) return true;
        if ((in.result.getMethod() == SpotMeasurementMethod.FILTER || in.result.getMethod() == SpotMeasurementMethod.COLOR)
                && "covered_pixels".equals(in.result.getFlyEvidenceUnit())) {
            try {
                double minimum = Double.parseDouble(in.result.getParameters().getOrDefault("minimum_fly_pixels", "NaN"));
                return Double.isFinite(minimum) && minimum > 0 && fly < minimum;
            } catch (NumberFormatException ex) { return false; }
        }
        return false;
    }

    private static final class Drift {
        final double[] factors; final int[] support;
        Drift(int n) { factors = new double[n]; support = new int[n]; Arrays.fill(factors, Double.NaN); if (n > 0) factors[0] = 1; }
    }
    private static final class DriftKey {
        final Illumination scope; final int cage; final double[] times;
        DriftKey(Illumination scope, int cage, double[] times) { this.scope = scope; this.cage = cage; this.times = times; }
        @Override public boolean equals(Object o) { if (!(o instanceof DriftKey)) return false; DriftKey k = (DriftKey) o;
            return scope == k.scope && cage == k.cage && Arrays.equals(times, k.times); }
        @Override public int hashCode() { return Objects.hash(scope, cage, Arrays.hashCode(times)); }
    }

    private static Drift drift(Input target, List<Input> all, Key selection, SpotFractionPlan plan,
            Map<String, Boolean> unchanged, Illumination scope) {
        double[] clock = target.result.getTimesSeconds();
        Drift out = new Drift(clock.length);
        List<double[]> signals = new ArrayList<>(); List<int[]> flags = new ArrayList<>();
        Set<Integer> cages = new HashSet<>();
        for (Input in : all) {
            if (scope == Illumination.CAGE && (target.cage < 0 || in.cage != target.cage)) continue;
            Reference ref = plan.references.get(selection.forSpot(in.name));
            if (in.cage < 0 || in.preconsumed || ref == null || !ref.approved || ref.kind == ReferenceKind.PRECONSUMED
                    || ref.kind == ReferenceKind.FAILED_DEPOSIT || !Boolean.TRUE.equals(unchanged.get(in.name))
                    || !Arrays.equals(clock, in.result.getTimesSeconds())) continue;
            double[] raw = in.result.getQuantity(selection.quantity).getRawValues();
            for (int i = 0; i < raw.length; i++) raw[i] /= ref.value;
            signals.add(raw); flags.add(FilteredSignalValidity.flags(in.result, selection.quantity)); cages.add(in.cage);
        }
        int minimum = 4 * Math.max(1, cages.size()) + 1; // Strict majority even if two spots per cage change.
        for (int t = 1; t < clock.length; t++) {
            double[] ratios = new double[signals.size()]; int n = 0;
            for (int s = 0; s < signals.size(); s++) {
                double[] raw = signals.get(s); int[] f = flags.get(s);
                if (f[t] == 0 && f[t - 1] == 0 && Double.isFinite(raw[t]) && Double.isFinite(raw[t - 1])
                        && raw[t - 1] > .05 && raw[t] > 0) ratios[n++] = raw[t] / raw[t - 1];
            }
            out.support[t] = n;
            if (n >= minimum && Double.isFinite(out.factors[t - 1])) out.factors[t] = out.factors[t - 1] * median(Arrays.copyOf(ratios, n));
        }
        return out;
    }

    private static double noise(double[] values, int[] flags) {
        double[] diff = new double[values.length]; int n = 0;
        for (int i = 1; i < values.length; i++) if (flags[i] == 0 && flags[i - 1] == 0
                && Double.isFinite(values[i]) && Double.isFinite(values[i - 1])) diff[n++] = values[i] - values[i - 1];
        if (n < 5) return Double.NaN;
        diff = Arrays.copyOf(diff, n); double middle = median(diff);
        for (int i = 0; i < n; i++) diff[i] = Math.abs(diff[i] - middle);
        return 3 * 1.4826 * median(diff) / Math.sqrt(2);
    }
    static double median(double[] values) {
        double[] sorted = values.clone(); Arrays.sort(sorted); int m = sorted.length / 2;
        return sorted.length % 2 == 0 ? sorted[m - 1] / 2 + sorted[m] / 2 : sorted[m];
    }
    private static boolean matches(Reference ref, Input in, String quantity, Map<String, Input> all) {
        if (ref.kind == ReferenceKind.FULLY_CONSUMED) return in.preconsumed;
        if (ref.kind == ReferenceKind.FAILED_DEPOSIT) return true;
        if (ref.kind == ReferenceKind.INITIAL || ref.kind == ReferenceKind.DELAYED) {
            int sample = Arrays.binarySearch(in.result.getTimesSeconds(), ref.timeSeconds);
            if (sample < 0 || FilteredSignalValidity.flags(in.result, quantity)[sample] != 0
                    || in.result.getQuantity(quantity).getRawValues()[sample] != ref.value
                    || !(FilteredSignalValidity.supports(in.result, quantity) || clearFlyEvidence(in, in.result.getFlyEvidence()[sample]))
                    || (ref.kind == ReferenceKind.INITIAL && sample != 0)) return false;
        }
        return ref.fingerprint.equals(ref.fingerprint.startsWith("v3:") ? fingerprint(in, quantity, ref.donors, all)
                : legacyFingerprint(in, quantity, ref.donors, all));
    }
    private static String fingerprint(Input input, String quantity, List<String> donors, Map<String, Input> all) {
        if (input.result == null || !input.result.getQuantities().containsKey(quantity)) return "v3:missing:" + input.name;
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            hash.update(legacyFingerprint(input, quantity, donors, all).getBytes(StandardCharsets.UTF_8));
            ByteBuffer bytes = ByteBuffer.allocate(8);
            List<Input> sources = new ArrayList<>(); sources.add(input);
            for (String name : donors) if (all.containsKey(name) && all.get(name).result != null
                    && all.get(name).result.getQuantities().containsKey(quantity)) sources.add(all.get(name));
            for (Input source : sources) {
                hash.update(source.result.getFlyEvidenceUnit().getBytes(StandardCharsets.UTF_8));
                for (double value : source.result.getFlyEvidence()) { bytes.clear(); bytes.putDouble(value); hash.update(bytes.array()); }
            }
            StringBuilder text = new StringBuilder("v3:");
            for (byte b : hash.digest()) text.append(String.format(Locale.ROOT, "%02x", b & 255));
            return text.toString();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static String legacyFingerprint(Input input, String quantity, List<String> donors, Map<String, Input> all) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            update(hash, input, quantity);
            for (String name : donors) {
                hash.update(name.getBytes(StandardCharsets.UTF_8)); Input donor = all.get(name);
                if (donor == null || donor.result == null || !donor.result.getQuantities().containsKey(quantity)) hash.update((byte) 0); else update(hash, donor, quantity);
            }
            StringBuilder text = new StringBuilder(); for (byte b : hash.digest()) text.append(String.format(Locale.ROOT, "%02x", b & 255)); return text.toString();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static void update(MessageDigest hash, Input in, String quantity) {
        hash.update((in.name + "\n" + in.cage + "\n" + in.preconsumed + "\n" + in.stimulus + "\n" + in.concentration
                + "\n" + in.result.getMethod() + "\n" + quantity + "\n"
                + in.result.getQuantity(quantity).getUnit() + new TreeMap<>(in.result.getParameters())).getBytes(StandardCharsets.UTF_8));
        ByteBuffer bytes = ByteBuffer.allocate(8);
        for (double[] array : new double[][] { in.result.getTimesSeconds(), in.result.getQuantity(quantity).getRawValues() })
            for (double v : array) { bytes.clear(); bytes.putDouble(v); hash.update(bytes.array()); }
        for (int flag : in.result.getQuantity(quantity).getEffectiveFlags()) { bytes.clear(); bytes.putLong(flag); hash.update(bytes.array()); }
    }
}
