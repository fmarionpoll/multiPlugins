package plugins.fmp.multitools.experiment.spot.secondary;

import static plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

/** Versioned binary-state first iteration. Partial quantities require review, never arbitrary averaging. */
public final class SpotSecondaryCalculator {
    private SpotSecondaryCalculator() { }
    private static final int NONE = 0, PRESENT = 1, EMPTY = 2, PARTIAL = 3, DISAGREEMENT = 4;
    private static final class Curve {
        final Source source;
        final double[] times, raw, fly, visibility, novelColor;
        final int[] flags;
        final double reference;
        Curve(Source source, SpotMethodResult result) {
            this.source = source; times = result.getTimesSeconds();
            raw = result.getQuantity(source.quantity).getRawValues(); fly = result.getFlyEvidence();
            flags = FilteredSignalValidity.flags(result, source.quantity);
            visibility = result.getQuantities().containsKey("blue_visibility") ? result.getQuantity("blue_visibility").getRawValues() : null;
            SpotMeasuredQuantity novel = result.getQuantities().get("new_blue_fraction");
            novelColor = novel == null ? null : novel.getRawValues();
            reference = reference(source, result, times, raw, flags);
        }
        boolean hardInvalid(int i) { return !Double.isFinite(raw[i]) || (flags[i] & ~SpotSampleFlags.OCCLUDED) != 0; }
        boolean weak(int i) { return flags[i] != 0 || visibility != null && visibility[i] < .85; }
    }
    public static Result calculate(List<Input> inputs, List<Source> sources, Settings settings, Map<String, Decision> decisions) {
        return calculate(inputs, sources, settings, decisions, Collections.emptyList());
    }
    public static Result calculate(List<Input> inputs, List<Source> sources, Settings settings, Map<String, Decision> decisions,
            List<ArchivedDecision> decisionHistory) {
        return prepare(inputs, sources, settings).result(decisions, decisionHistory);
    }

    /** Automatic fractions for a fixed set of inputs and thresholds, before review decisions. */
    public static final class Prepared {
        private final Descriptor descriptor;
        private final Map<String, Fraction> automatic;

        private Prepared(Descriptor descriptor, Map<String, Fraction> automatic) {
            this.descriptor = descriptor;
            this.automatic = automatic;
        }

        public Fraction reviewSpot(String spot, Decision decision) {
            return applyDecision(Objects.requireNonNull(automatic.get(spot), "Unknown spot " + spot),
                    descriptor, decision);
        }

        public Result result(Map<String, Decision> decisions, List<ArchivedDecision> history) {
            List<Fraction> fractions = new ArrayList<>(automatic.size());
            automatic.forEach((spot, baseline) -> fractions.add(applyDecision(baseline, descriptor, decisions.get(spot))));
            return new Result(descriptor, fractions, decisions, history);
        }
    }

    public static Prepared prepare(List<Input> inputs, List<Source> sources, Settings settings) {
        if (sources.isEmpty() || sources.size() > 63 || new HashSet<>(sources).size() != sources.size())
            throw new IllegalArgumentException("Select between one and 63 distinct primary inputs");
        String fingerprint = fingerprint(inputs, sources, settings);
        Map<String, String> artifacts = new TreeMap<>();
        for (Input input : inputs) for (Source source : sources) {
            SpotMethodResult r = input.primary.get(source); if (r == null) continue;
            r.getParameters().forEach((key, value) -> { if (key.startsWith("artifact:")) artifacts.put(key.substring(9), value); });
        }
        Descriptor descriptor = new Descriptor("active", SpotSecondaryMeasurements.POLICY, fingerprint, sources, settings, artifacts);
        TreeSet<Double> clock = new TreeSet<>(); Map<String, List<Curve>> curves = new LinkedHashMap<>();
        for (Input input : inputs) {
            if (curves.containsKey(input.spot.getName())) throw new IllegalArgumentException("Duplicate spot name");
            List<Curve> available = new ArrayList<>();
            for (Source source : sources) {
                SpotMethodResult r = input.primary.get(source);
                if (r != null && r.getQuantities().containsKey(source.quantity)) {
                    Curve curve = new Curve(source, r); available.add(curve); for (double t : curve.times) clock.add(t);
                }
            }
            curves.put(input.spot.getName(), available);
        }
        if (clock.isEmpty()) throw new IllegalArgumentException("No selected primary measurements available; acquire measurements first");
        double[] times = clock.stream().mapToDouble(Double::doubleValue).toArray();
        Map<Source, Map<Double, Double>> drift = commonDrift(curves.values());
        List<Input> controls = new ArrayList<>();
        for (Input candidate : inputs) if (candidate.isNoFlyControl()) controls.add(candidate);
        Map<String, Fraction> automatic = new LinkedHashMap<>();
        for (Input input : inputs) {
            String spot = input.spot.getName();
            Map<Source, List<Curve>> peers = new HashMap<>();
            Set<Integer> counted = new HashSet<>();
            for (Input candidate : controls) {
                if (!input.matchesControlPosition(candidate) || !counted.add(candidate.spot.getProperties().getCageID())) continue;
                for (Curve curve : curves.get(candidate.spot.getName())) if (curve.reference > 0)
                    peers.computeIfAbsent(curve.source, key -> new ArrayList<>()).add(curve);
            }
            automatic.put(spot, infer(input, curves.get(spot), descriptor, times, drift, peers));
        }
        return new Prepared(descriptor, automatic);
    }

    // Compare normalized signals on the same clock, with the same common drift correction.
    private static boolean withinControlVariation(List<Curve> peers, double time, double ratio, double drift, double intact) {
        if (peers == null || peers.size() < 5 || ratio < .75 * intact || !(drift > 0)) return false;
        List<Double> values = new ArrayList<>();
        for (Curve peer : peers) {
            int i = Arrays.binarySearch(peer.times, time);
            if (i < 0 || peer.hardInvalid(i) || peer.weak(i)) continue;
            values.add(peer.raw[i] / peer.reference / drift);
        }
        if (values.size() < 5) return false;
        double median = quantile(values, .5);
        if (median < intact) return false;
        values.replaceAll(value -> Math.abs(value - median));
        double robustSpread = 1.4826 * quantile(values, .5);
        return ratio >= median - 3 * robustSpread;
    }

    private static boolean nearbyAgreement(int t, int[] evidence, boolean[] weak, long[] masks, int radius) {
        for (int i = Math.max(0, t - radius); i <= Math.min(evidence.length - 1, t + radius); i++)
            if (evidence[i] == PRESENT && !weak[i] && (masks[i] & masks[t]) == masks[t]) return true;
        return false;
    }

    // Evaluate only after the normal loss detector has fixed the first empty sample.
    // A masked column may separate clear observations but cannot provide agreement.
    private static int transitionDisagreement(int[] evidence, long[] intact, long[] empty, long[] masks,
            int lastIntact, int firstEmpty, int confirmedAt, int confirmations) {
        if (lastIntact < 0 || firstEmpty < 0 || firstEmpty - lastIntact > 2L * confirmations
                || confirmedAt - firstEmpty >= 2L * confirmations) return -1;
        int first = -1, count = 0;
        long involved = 0;
        for (int i = lastIntact + 1; i < firstEmpty; i++) {
            if (evidence[i] != DISAGREEMENT) continue;
            if (first < 0) first = i;
            involved |= masks[i];
            count++;
        }
        if (first < 0 || count >= confirmations || firstEmpty - first > confirmations
                || (intact[lastIntact] & involved) != involved) return -1;
        for (int i = firstEmpty; i <= confirmedAt; i++)
            if (evidence[i] == EMPTY && (empty[i] & involved) != involved) return -1;
        return first;
    }

    private static String conflictDescription(int t, double[] times, List<Curve> curves, Descriptor descriptor,
            Map<Source, Map<Double, Double>> drift, long mask, boolean centerEmpty, boolean reappeared) {
        String intro = reappeared ? "signal returned after confirmed loss"
                : centerEmpty ? "the center line looked empty, while the full spot still showed deposit signal"
                : "measurements disagreed";
        StringJoiner readings = new StringJoiner(", ");
        for (Curve curve : curves) {
            if ((mask & (1L << descriptor.sources.indexOf(curve.source))) == 0) continue;
            int i = Arrays.binarySearch(curve.times, times[t]);
            double factor = drift.getOrDefault(curve.source, Collections.emptyMap()).getOrDefault(times[t], 1.0);
            double ratio = curve.raw[i] / curve.reference / factor;
            String state = ratio >= descriptor.settings.intactRatio ? "intact"
                    : ratio <= descriptor.settings.emptyRatio ? "empty" : "partial";
            readings.add(String.format(Locale.ROOT, "%s %.1f%% (%s)", curve.source, ratio * 100, state));
        }
        return String.format(Locale.ROOT, "At %.2f min %s. Drift-corrected readings: %s. ", times[t] / 60, intro, readings);
    }

    private static Fraction infer(Input input, List<Curve> curves, Descriptor descriptor, double[] times,
            Map<Source, Map<Double, Double>> drift, Map<Source, List<Curve>> peers) {
        int n = times.length; int[] evidence = new int[n], flags = new int[n]; long[] masks = new long[n];
        boolean requireWholeSpot = descriptor.sources.stream().anyMatch(SpotSecondaryCalculator::isWholeSpot);
        long[] clearIntact = new long[n], clearEmpty = new long[n];
        boolean[] weak = new boolean[n], lineOnlyEmpty = new boolean[n], centerClearWithRoiSignal = new boolean[n];
        boolean novelColor = false;
        boolean[] controlCandidate = new boolean[n], emptyConflict = new boolean[n];
        StringBuilder references = new StringBuilder();
        for (Curve c : curves) references.append(c.source.id()).append(" reference=").append(c.reference).append("; ");
        for (int t = 0; t < n; t++) {
            boolean present = false, empty = false, partial = false, weakPresent = false;
            boolean allPartialWithinControls = true;
            boolean roiEmpty = false, roiSignal = false, centerEmpty = false;
            for (Curve c : curves) {
                // Exact native timestamps only: no nearest-frame conversion or invented bin precision.
                int i = Arrays.binarySearch(c.times, times[t]); if (i < 0 || c.hardInvalid(i)) continue;
                if (c.novelColor != null) {
                    double value = c.novelColor[i];
                    novelColor |= Double.isFinite(value) && value > .15;
                }
                if (!(c.reference > 0)) continue;
                double factor = drift.getOrDefault(c.source, Collections.emptyMap()).getOrDefault(times[t], 1.0);
                double ratio = c.raw[i] / c.reference / factor;
                long bit = 1L << descriptor.sources.indexOf(c.source);
                boolean obscured = c.weak(i);
                boolean wholeSpot = isWholeSpot(c.source);
                if (ratio >= descriptor.settings.intactRatio) {
                    if (!obscured) clearIntact[t] |= bit;
                    masks[t] |= bit; if (obscured) weakPresent = true; else present = true;
                    roiSignal |= wholeSpot && !obscured;
                } else if (obscured || c.visibility == null && (!Double.isFinite(c.fly[i]) || c.fly[i] > 0)) {
                    // A low reading with insect evidence is not evidence that the deposit vanished.
                    continue;
                } else {
                    masks[t] |= bit;
                    if (ratio <= descriptor.settings.emptyRatio) {
                        clearEmpty[t] |= bit;
                        empty = true;
                        roiEmpty |= wholeSpot;
                        centerEmpty |= c.source.method == SpotMeasurementMethod.VERTICAL_LINE;
                    } else {
                        partial = true;
                        allPartialWithinControls &= withinControlVariation(peers.get(c.source), times[t], ratio,
                                factor, descriptor.settings.intactRatio);
                        roiSignal |= wholeSpot;
                    }
                }
            }
            if (present && (empty || partial)) evidence[t] = DISAGREEMENT;
            else if (empty && partial) evidence[t] = DISAGREEMENT;
            else if (roiEmpty || empty && !requireWholeSpot) evidence[t] = EMPTY;
            else if (partial) evidence[t] = PARTIAL;
            else if (present || weakPresent) { evidence[t] = PRESENT; weak[t] = !present; }
            lineOnlyEmpty[t] = empty && !roiEmpty && evidence[t] == NONE;
            centerClearWithRoiSignal[t] = centerEmpty && roiSignal;
            controlCandidate[t] = present && partial && !empty && allPartialWithinControls;
            emptyConflict[t] = empty && evidence[t] == DISAGREEMENT;
        }
        // Only original agreement may support a dip. Inferred points cannot extend the window.
        int controlSupported = 0;
        for (int t = 0; t < n; t++) if (controlCandidate[t]
                && nearbyAgreement(t, evidence, weak, masks, descriptor.settings.confirmations)) {
            flags[t] |= INFERRED;
            controlSupported++;
        }
        for (int t = 0; t < n; t++) if ((flags[t] & INFERRED) != 0) evidence[t] = PRESENT;
        int transientDisagreements = 0;
        for (int t = 0; t < n; t++) if (evidence[t] == DISAGREEMENT) {
            long involved = masks[t]; int before = t - 1, after = t + 1;
            // Both participating inputs must reconverge. Other sources' intervening
            // timestamps cannot turn a persistent disagreement into isolated spikes.
            while (before >= 0 && !(evidence[before] == PRESENT && flags[before] == 0 && !weak[before] && (masks[before] & involved) == involved)) before--;
            while (after < n && !(evidence[after] == PRESENT && flags[after] == 0 && !weak[after] && (masks[after] & involved) == involved)) after++;
            if (before < 0 || after == n) continue;
            int disagreements = 0;
            for (int i = before + 1; i < after; i++) {
                // Retain the original disagreement count for empty readings, including nearby
                // mild dips already inferred or bridged. Controls must never hide an empty conflict.
                boolean disputed = evidence[i] == DISAGREEMENT || (emptyConflict[t] && (flags[i] & INFERRED) != 0);
                if (disputed && (masks[i] & involved) == involved) disagreements++;
            }
            if (disagreements < descriptor.settings.confirmations) {
                evidence[t] = NONE; flags[t] |= INFERRED; transientDisagreements++;
            }
        }
        double[] values = new double[n], lower = new double[n], upper = new double[n];
        Arrays.fill(values, Double.NaN); Arrays.fill(upper, 1);
        int lastPresent = -1, firstEmpty = -1, emptyRun = 0, runStart = -1;
        boolean everPresent = false;
        int lastIntact = -1, confirmedAt = -1;
        for (int t = 0; t < n; t++) {
            if (evidence[t] == PRESENT) {
                everPresent = true; lastPresent = t; emptyRun = 0;
                if (firstEmpty >= 0) flags[t] |= CONFLICT;
                else {
                    if (clearIntact[t] != 0 && flags[t] == 0) lastIntact = t;
                    values[t] = 0; upper[t] = 0;
                    if (weak[t]) flags[t] |= INFERRED | PARTIAL_VISIBILITY;
                    else if (flags[t] == 0) flags[t] = OBSERVED;
                }
            } else if (evidence[t] == EMPTY && everPresent) {
                if (emptyRun++ == 0) runStart = t;
                if (emptyRun >= descriptor.settings.confirmations && firstEmpty < 0) {
                    firstEmpty = runStart;
                    confirmedAt = t;
                }
            } else if (evidence[t] != NONE) emptyRun = 0;
        }
        int transition = transitionDisagreement(evidence, clearIntact, clearEmpty, masks,
                lastIntact, firstEmpty, confirmedAt, descriptor.settings.confirmations);
        int firstConflict = -1, reappearance = -1, conflicts = 0;
        for (int t = 0; t < n; t++) {
            if (evidence[t] == DISAGREEMENT) {
                if (transition >= 0 && t >= transition && t < firstEmpty) continue;
                flags[t] |= CONFLICT;
            }
            if ((flags[t] & CONFLICT) == 0) continue;
            if (firstConflict < 0) firstConflict = t;
            if (evidence[t] == PRESENT && reappearance < 0) reappearance = t;
            conflicts++;
        }
        boolean contradiction = firstConflict >= 0;
        String conflict = "";
        if (contradiction) {
            conflict = conflictDescription(firstConflict, times, curves, descriptor, drift, masks[firstConflict],
                    centerClearWithRoiSignal[firstConflict], firstConflict == reappearance);
            if (conflicts > 1) conflict += conflicts + " conflicting samples in total. ";
            if (reappearance > firstConflict) conflict += String.format(Locale.ROOT,
                    "Signal returned after confirmed loss at %.2f min. ", times[reappearance] / 60);
        }
        if (firstEmpty >= 0) for (int t = firstEmpty; t < n; t++) {
            values[t] = lower[t] = upper[t] = 1;
            flags[t] |= evidence[t] == EMPTY ? OBSERVED : INFERRED;
        }
        for (int t = 0; t < n; t++) if ((flags[t] & CONFLICT) != 0) {
            values[t] = Double.NaN; lower[t] = 0; upper[t] = 1;
        }
        // Same supported state on both sides: bridge arbitrary masking duration, without writing primary values.
        int left = -1;
        for (int t = 0; t < n; t++) if (Double.isFinite(values[t])) {
            if (left >= 0 && values[left] == values[t]) for (int j = left + 1; j < t; j++)
                if ((flags[j] & CONFLICT) == 0) {
                    values[j] = lower[j] = upper[j] = values[t]; flags[j] |= INFERRED; masks[j] = masks[left] | masks[t];
                }
            left = t;
        }
        boolean required = !everPresent || contradiction || curves.size() != descriptor.sources.size();
        boolean inferred = false, quantityUnknownAtEnd = n > 0 && !Double.isFinite(values[n - 1]);
        for (int t = 0; t < n; t++) {
            if (!Double.isFinite(values[t])) flags[t] |= UNKNOWN;
            inferred |= (flags[t] & (INFERRED | UNKNOWN)) != 0;
        }
        boolean unavailableReference = curves.stream().anyMatch(c -> !(c.reference > 0));
        if (input.isNoFlyControl()) {
            // Optical changes are useful QC, but a recorded absence of flies rules out feeding.
            // Keep the original curves for peer comparisons and apply human decisions afterwards.
            boolean missing = !everPresent || unavailableReference || curves.size() != descriptor.sources.size();
            Review quality = firstEmpty >= 0 || missing ? Review.CONTROL_ANOMALY
                    : contradiction || quantityUnknownAtEnd || novelColor ? Review.OPTIONAL : Review.RESOLVED;
            String reason = "No-fly control. Automatic consumption is zero from cage occupancy. ";
            if (firstEmpty >= 0) reason += String.format(Locale.ROOT,
                    "Apparent deposit loss at %.2f min. Check the recording and cage properties. ", times[firstEmpty] / 60);
            if (missing) reason += "Missing measurement or unusable intact reference. ";
            if (contradiction) reason += conflict;
            if (quantityUnknownAtEnd) reason += "Final deposit level uncertain. ";
            if (novelColor) reason += "New color outside the original footprint. ";
            Arrays.fill(values, 0);
            Arrays.fill(lower, 0);
            Arrays.fill(upper, 0);
            Arrays.fill(flags, INFERRED);
            Arrays.fill(masks, 0L);
            return new Fraction(input.spot.getName(), input.spot.getProperties().getCageID(),
                    input.spot.getProperties().getStimulus(), input.spot.getProperties().getConcentration(),
                    descriptor.id, quality, false, reason + references, times, values, lower, upper, flags, masks);
        }
        Review review = required ? Review.REQUIRED : inferred || novelColor || unavailableReference ? Review.OPTIONAL : Review.RESOLVED;
        String explanation = !everPresent ? "No usable intact reference: inspect initial masking, failed deposit or prior consumption. "
                : contradiction ? conflict
                : quantityUnknownAtEnd ? "The final observations do not establish a new fraction. "
                : firstEmpty >= 0 ? "Persistent loss after an intact observation; the consumed state continues through later masking. Transition timing can remain bounded. "
                : "No persistent deposit loss; matching intact evidence bridges masking intervals. ";
        if (!everPresent && contradiction) explanation += conflict;
        if (transition >= 0) explanation += String.format(Locale.ROOT,
                "Brief disagreement at %.2f min during consumption. Both states are supported, with empty readings from %.2f min. ",
                times[transition] / 60, times[firstEmpty] / 60);
        if (contradiction && centerClearWithRoiSignal[firstConflict]) {
            explanation += "Review the full spot for material off the center line. ";
        } else if (quantityUnknownAtEnd && firstEmpty < 0) {
            for (int t = lastPresent + 1; t < n; t++) {
                if (lineOnlyEmpty[t]) {
                    explanation += "A line measurement looked empty. Confirming full consumption requires a clear full-spot measurement. ";
                    break;
                }
            }
        }
        if (novelColor) explanation += "New color outside the original footprint is excluded from food evidence. ";
        if (firstEmpty >= 0 && !requireWholeSpot) {
            explanation += "Full consumption is inferred from the sampled lines. Deposit may remain outside those lines. ";
        }
        if (controlSupported > 0) explanation += controlSupported + " samples were consistent with variation in matched no-fly cages and nearby intact agreement. ";
        if (transientDisagreements > 0) explanation += "Brief input disagreement was bridged only after the participating sources returned to the same intact state. ";
        if (unavailableReference) explanation += "An input without a usable intact reference did not contribute state evidence. ";
        explanation += references;
        if (curves.size() != descriptor.sources.size()) explanation = "One or more selected primary inputs are unavailable for this spot. " + explanation;
        SpotConsumptionEvent event = input.spot.getProperties().getConsumptionEvent();
        if (input.spot.isConsumedBeforeRecording() || event != null) {
            for (int i = 0; i < n; i++) if (input.spot.isConsumedBeforeRecording() || event.applies(times[i])) {
                values[i] = input.spot.isConsumedBeforeRecording() ? 1 : 1 - event.remaining(times[i]);
                lower[i] = upper[i] = values[i]; flags[i] = USER;
            }
            if (input.spot.isConsumedBeforeRecording() || event.coversWholeRecording() || allKnown(values)) review = Review.RESOLVED;
            explanation = "Existing user observation: " + (input.spot.isConsumedBeforeRecording() ? "consumed before recording" : event.describe()) + ". " + explanation;
        }
        return new Fraction(input.spot.getName(), input.spot.getProperties().getCageID(), input.spot.getProperties().getStimulus(),
                input.spot.getProperties().getConcentration(), descriptor.id, review, false, explanation, times, values, lower, upper, flags, masks);
    }

    private static Fraction applyDecision(Fraction baseline, Descriptor descriptor, Decision decision) {
        if (decision == null) return baseline.withInitialIntactState().withLastKnownEnding();
        double[] times = baseline.times;
        int n = times.length;
        double[] values = baseline.consumed.clone(), lower = baseline.lower.clone(), upper = baseline.upper.clone();
        int[] flags = baseline.flags.clone();
        long[] masks = baseline.sourceMasks.clone();
        Review review = baseline.review;
        boolean excluded = false;
        String explanation = baseline.explanation;
        if (!decision.fingerprint.equals(descriptor.inputFingerprint)) {
            review = Review.REQUIRED; explanation = "Primary inputs or policy changed: revalidate the saved decision. " + explanation;
        } else if (decision.kind == DecisionKind.ACCEPT) {
            if (review != Review.REQUIRED) review = Review.RESOLVED;
        } else if (decision.kind == DecisionKind.KEEP_UNKNOWN) {
            for (int i = 0; i < n; i++) if (!Double.isFinite(values[i])) flags[i] |= USER;
            review = Review.RESOLVED;
        } else if (decision.kind == DecisionKind.MANUAL_PLATEAU || decision.kind == DecisionKind.MANUAL_INTERVALS) {
            List<ManualInterval> intervals = decision.kind == DecisionKind.MANUAL_INTERVALS ? decision.intervals
                    : Collections.singletonList(new ManualInterval(decision.timeSeconds, decision.endTimeSeconds,
                            1 - decision.remainingFraction));
            boolean coversEnding = false;
            for (ManualInterval interval : intervals) {
                int first = Arrays.binarySearch(times, interval.start);
                if (first < 0) first = -first - 1;
                for (int i = first; i < n && times[i] <= interval.end; i++) {
                    values[i] = lower[i] = upper[i] = interval.consumed;
                    flags[i] = USER;
                    masks[i] = 0;
                    coversEnding |= i == n - 1;
                }
            }
            if (coversEnding) {
                review = allKnown(values) ? Review.RESOLVED : Review.OPTIONAL;
            }
        } else {
            excluded = decision.kind == DecisionKind.EXCLUDE;
            for (int i = 0; i < n; i++) {
                values[i] = decision.kind == DecisionKind.INTACT ? 0
                        : decision.kind == DecisionKind.CONSUMED_FROM ? (times[i] < decision.timeSeconds ? 0 : 1) : Double.NaN;
                lower[i] = Double.isFinite(values[i]) ? values[i] : 0; upper[i] = Double.isFinite(values[i]) ? values[i] : 1;
                flags[i] = USER | (Double.isFinite(values[i]) ? 0 : UNKNOWN);
            }
            review = Review.RESOLVED;
        }
        explanation = "User decision: " + decision.reason + ". " + explanation;
        return new Fraction(baseline.spot, baseline.cage, baseline.stimulus, baseline.concentration, baseline.descriptorId,
                review, excluded, explanation, times, values, lower, upper, flags, masks)
                .withInitialIntactState().withLastKnownEnding();
    }
    private static boolean isWholeSpot(Source source) {
        return source.method == SpotMeasurementMethod.FILTER || source.method == SpotMeasurementMethod.COLOR;
    }

    private static boolean allKnown(double[] values) { for (double v : values) if (!Double.isFinite(v)) return false; return true; }
    public static double initialReference(Source source, SpotMethodResult result) {
        return reference(source, result, result.getTimesSeconds(), result.getQuantity(source.quantity).getRawValues(),
                FilteredSignalValidity.flags(result, source.quantity));
    }

    private static double reference(Source source, SpotMethodResult result, double[] times, double[] raw, int[] flags) {
        double floor = source.quantity.equals("blue_signal") ? 1 : source.quantity.contains("fraction") ? .02 : 1;
        if (source.method == SpotMeasurementMethod.FILTER) try {
            floor = Math.max(floor, Double.parseDouble(result.getParameters().getOrDefault("spot_threshold", "0")) * .15);
        } catch (NumberFormatException ignored) { }
        List<Double> candidates = new ArrayList<>();
        int first = -1;
        for (int i = 0; i < raw.length; i++) if (flags[i] == 0 && Double.isFinite(raw[i])) { first = i; break; }
        if (first < 0 || raw[first] <= floor) return Double.NaN;
        double end = times[first] + Math.max(120, (times[raw.length - 1] - times[0]) * .15);
        for (int i = first; i < raw.length && times[i] <= end; i++)
            if (flags[i] == 0 && Double.isFinite(raw[i]) && raw[i] > floor) candidates.add(raw[i]);
        // Upper supported observations tolerate initial partial overlap; no global recording maximum.
        return candidates.isEmpty() ? Double.NaN : quantile(candidates, .7);
    }
    private static Map<Source, Map<Double, Double>> commonDrift(Collection<List<Curve>> spots) {
        Map<Source, Map<Double, List<Double>>> samples = new LinkedHashMap<>();
        for (List<Curve> curves : spots) for (Curve c : curves) if (c.reference > 0) {
            List<Double> observed = new ArrayList<>();
            for (int i = 0; i < c.raw.length; i++) if (c.flags[i] == 0 && Double.isFinite(c.raw[i])) observed.add(c.raw[i]);
            if (observed.size() < 5 || quantile(observed, .2) < .6 * c.reference
                    || quantile(observed, .8) - quantile(observed, .2) > .25 * c.reference) continue;
            for (int i = 0; i < c.raw.length; i++) if (c.flags[i] == 0 && Double.isFinite(c.raw[i]))
                samples.computeIfAbsent(c.source, k -> new TreeMap<>()).computeIfAbsent(c.times[i], k -> new ArrayList<>()).add(c.raw[i] / c.reference);
        }
        Map<Source, Map<Double, Double>> factors = new LinkedHashMap<>();
        samples.forEach((source, clock) -> clock.forEach((time, values) -> {
            if (values.size() >= 5) factors.computeIfAbsent(source, k -> new TreeMap<>()).put(time, quantile(values, .5));
        }));
        return factors;
    }
    public static double quantile(List<Double> values, double fraction) {
        if (values.isEmpty()) return Double.NaN;
        List<Double> sorted = new ArrayList<>(values); Collections.sort(sorted);
        double p = fraction * (sorted.size() - 1); int a = (int) p, b = (int) Math.ceil(p);
        return sorted.get(a) + (p - a) * (sorted.get(b) - sorted.get(a));
    }
    public static String fingerprint(List<Input> inputs, List<Source> sources, Settings settings) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256"); ByteBuffer bytes = ByteBuffer.allocate(8);
            hash.update((SpotSecondaryMeasurements.POLICY + ":" + settings.intactRatio + ":" + settings.emptyRatio + ":" + settings.confirmations).getBytes(StandardCharsets.UTF_8));
            for (Source source : sources) hash.update(source.id().getBytes(StandardCharsets.UTF_8));
            List<Input> sorted = new ArrayList<>(inputs); sorted.sort(Comparator.comparing(in -> in.spot.getName()));
            for (Input input : sorted) {
                hash.update((input.cageFlies + ":" + input.spot.getProperties().getCageRow() + ":"
                        + input.spot.getProperties().getCageColumn() + ":").getBytes(StandardCharsets.UTF_8));
                hash.update((input.spot.getName() + ":" + input.spot.getProperties().getCageID() + ":" + input.spot.getProperties().getStimulus()
                        + ":" + input.spot.getProperties().getConcentration() + ":" + input.spot.isConsumedBeforeRecording()
                        + ":" + (input.spot.getProperties().getConsumptionEvent() == null ? "" : input.spot.getProperties().getConsumptionEvent().describe())).getBytes(StandardCharsets.UTF_8));
                for (Source source : sources) {
                    SpotMethodResult r = input.primary.get(source); if (r == null) { hash.update((byte) 0); continue; }
                    hash.update(new TreeMap<>(r.getParameters()).toString().getBytes(StandardCharsets.UTF_8));
                    hash.update(r.getFlyEvidenceUnit().getBytes(StandardCharsets.UTF_8));
                    for (double[] a : new double[][] {r.getTimesSeconds(), r.getFlyEvidence(), r.getQuantity(source.quantity).getRawValues()})
                        for (double v : a) { bytes.clear(); bytes.putDouble(v); hash.update(bytes.array()); }
                    for (SpotMeasuredQuantity q : r.getQuantities().values()) {
                        hash.update(q.getId().getBytes(StandardCharsets.UTF_8));
                        hash.update(q.getUnit().getBytes(StandardCharsets.UTF_8));
                        for (double v : q.getRawValues()) { bytes.clear(); bytes.putDouble(v); hash.update(bytes.array()); }
                        for (int flag : q.getEffectiveFlags()) { bytes.clear(); bytes.putLong(flag); hash.update(bytes.array()); }
                    }
                }
            }
            StringBuilder out = new StringBuilder(); for (byte b : hash.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 255)); return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
