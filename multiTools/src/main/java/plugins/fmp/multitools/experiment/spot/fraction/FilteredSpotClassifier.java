package plugins.fmp.multitools.experiment.spot.fraction;

import java.util.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Input;
import plugins.fmp.multitools.experiment.spot.measurement.*;

/** Proposals from saved filtered signals, never user consumption declarations. */
final class FilteredSpotClassifier {
    enum State { INTACT, CONSUMED_LATER, EMPTY_OR_FAILED, UNCERTAIN }
    static final class Proposal {
        final State state;
        final double hmax, h0, time, baselineEnd;
        final String source;
        final int[] referenceExclusions;
        Proposal(State state, double hmax, double h0, double time, String source) {
            this(state, hmax, h0, time, Double.POSITIVE_INFINITY, source);
        }
        Proposal(State state, double hmax, double h0, double time, double baselineEnd, String source) {
            this(state, hmax, h0, time, baselineEnd, source, new int[0]);
        }
        Proposal(State state, double hmax, double h0, double time, double baselineEnd, String source, int[] referenceExclusions) {
            this.state = state; this.hmax = hmax; this.h0 = h0; this.time = time; this.source = source;
            this.baselineEnd = baselineEnd;
            this.referenceExclusions = referenceExclusions.clone();
        }
        boolean usable() { return state == State.INTACT || state == State.CONSUMED_LATER; }
    }
    private static final class Signal {
        final Input input;
        final double[] times, raw;
        final int[] flags;
        final double middle, high, low;
        Signal(Input input, String quantity) {
            this.input = input; times = input.result.getTimesSeconds();
            SpotMeasuredQuantity q = input.result.getQuantity(quantity);
            raw = q.getRawValues(); flags = FilteredSignalValidity.flags(input.result, quantity);
            double[] fly = input.result.getFlyEvidence();
            List<Double> observed = new ArrayList<>();
            for (int i = 0; i < raw.length; i++) {
                if (!FilteredSignalValidity.supports(input.result, quantity)
                        && !SpotFractionCalculator.clearFlyEvidence(input, fly[i])) flags[i] |= SpotSampleFlags.OCCLUDED;
                if (flags[i] == 0 && Double.isFinite(raw[i])) observed.add(raw[i]);
            }
            middle = percentile(observed, .5); high = percentile(observed, .8); low = percentile(observed, .2);
        }
        boolean valid(int i) { return flags[i] == 0 && Double.isFinite(raw[i]); }
    }
    static Map<String, Proposal> classify(List<Input> inputs, String quantity, double maximumGapSeconds) {
        List<Signal> signals = new ArrayList<>();
        for (Input in : inputs) if (in.result != null && in.result.getMethod() == SpotMeasurementMethod.FILTER
                && !in.preconsumed && in.result.getQuantities().containsKey(quantity)) signals.add(new Signal(in, quantity));
        Map<String, Proposal> out = new HashMap<>();
        for (Signal target : signals) {
            List<Signal> peers = new ArrayList<>();
            for (Signal other : signals) if (other != target && other.input.cage == target.input.cage
                    && Arrays.equals(other.times, target.times) && sameTransform(target.input, other.input)) peers.add(other);
            List<Double> highs = new ArrayList<>();
            for (Signal peer : peers) if (Double.isFinite(peer.high)) highs.add(peer.high);
            double population = percentile(highs, .9);
            if (peers.size() < 5 || !(population > 0)) {
                out.put(target.input.name, uncertain("Automatic classification needs at least five comparable spots in this cage")); continue;
            }
            double threshold = threshold(target.input);
            if ("true".equals(target.input.result.getParameters().get("spot_threshold_above"))
                    && Double.isFinite(threshold) && population <= threshold * .5) {
                out.put(target.input.name, uncertain("Automatic: no distinct intact-signal population; inspect image background and deposits")); continue;
            }
            // A separated low cluster is evidence for an empty level, not each curve's minimum.
            List<Double> lows = new ArrayList<>(); int intactSupport = 0;
            for (Signal peer : peers) {
                if (peer.low >= 0 && peer.low < population * .15) lows.add(peer.low);
                if (peer.middle > population * .5) intactSupport++;
            }
            boolean measuredBackground = lows.size() >= 3 && intactSupport >= 5;
            double h0 = measuredBackground ? percentile(lows, .5) : 0;
            String background = measuredBackground ? "; h0=" + h0 + " estimated from separated low-signal peer plateaus"
                    : "; h0 assumed zero (no measured image background or separated empty-spot cluster)";
            List<Integer> indices = new ArrayList<>(); List<Double> adjusted = new ArrayList<>();
            boolean supported = true;
            for (int i = 0; i < target.raw.length; i++) if (target.valid(i)) {
                List<Double> ratios = new ArrayList<>();
                for (Signal peer : peers) if (peer.valid(i) && peer.middle > population * .5
                        && peer.raw[i] > peer.middle * .5) ratios.add(peer.raw[i] / peer.middle);
                if (ratios.size() < 5) { supported = false; continue; }
                double factor = percentile(ratios, .5);
                indices.add(i); adjusted.add((target.raw[i] - h0) / factor);
            }
            if (!supported || indices.size() < 6) {
                out.put(target.input.name, uncertain("Automatic classification lacks clear observations or stable peer support")); continue;
            }
            double initial = percentile(adjusted.subList(0, Math.min(5, adjusted.size())), .5);
            if (!(initial > population * .2)) {
                out.put(target.input.name, new Proposal(State.EMPTY_OR_FAILED, Double.NaN, h0, 0,
                        "Automatic: background-like beginning; inspect for prior consumption or failed deposit" + background)); continue;
            }
            List<Double> differences = new ArrayList<>();
            for (int i = 1; i < adjusted.size(); i++) if (target.times[indices.get(i)] - target.times[indices.get(i - 1)] <= maximumGapSeconds)
                differences.add(adjusted.get(i) - adjusted.get(i - 1));
            double center = percentile(differences, .5);
            List<Double> deviations = new ArrayList<>(); for (double d : differences) deviations.add(Math.abs(d - center));
            double tolerance = Math.max(.15 * initial, 6 * 1.4826 * percentile(deviations, .5) / Math.sqrt(2));
            int onset = -1;
            boolean[] transientLoss = new boolean[adjusted.size()];
            boolean ambiguousLoss = false;
            for (int i = 0; i < adjusted.size(); i++) {
                if (adjusted.get(i) >= initial - tolerance) continue;
                int recovery = -1;
                for (int j = i + 1; j + 1 < adjusted.size(); j++)
                    if (runAbove(adjusted, indices, target.times, j, initial - tolerance / 2, maximumGapSeconds)) {
                        recovery = j; break;
                    }
                if (recovery >= 0) {
                    // A return to the same plateau supports a median reference, not permanent feeding.
                    // This is only reference selection: raw samples and acquisition flags stay unchanged.
                    if (i < 3 || target.times[indices.get(recovery)] - target.times[indices.get(i)] > maximumGapSeconds) {
                        ambiguousLoss = true; break;
                    }
                    for (int j = i; j < recovery; j++)
                        transientLoss[j] = adjusted.get(j) < initial - tolerance / 2;
                    i = recovery - 1;
                } else if (i + 2 < adjusted.size() && runBelow(adjusted, indices, target.times, i,
                        initial - tolerance, maximumGapSeconds)) {
                    if (i < 3) ambiguousLoss = true;
                    else onset = i;
                    break;
                } else if (i + 2 >= adjusted.size()) {
                    ambiguousLoss = true; break;
                }
            }
            if (ambiguousLoss) {
                out.put(target.input.name, uncertain("Automatic: early, prolonged or unresolved signal loss; inspect before assigning consumption")); continue;
            }
            List<Double> plateau = new ArrayList<>();
            for (int i = 0; i < adjusted.size(); i++) if (!transientLoss[i]) plateau.add(adjusted.get(i));
            if (onset < 0 && percentile(plateau, .9) - percentile(plateau, .1) > tolerance) {
                out.put(target.input.name, uncertain("Automatic: unstable signal without a clear sustained feeding decline")); continue;
            }
            List<Double> baseline = new ArrayList<>();
            int stop = onset < 0 ? indices.size() : onset;
            boolean hasTransientLoss = false;
            for (int i = 0; i < stop; i++) {
                if (transientLoss[i]) hasTransientLoss = true;
                else baseline.add(target.raw[indices.get(i)]);
            }
            if (baseline.size() < 3) {
                out.put(target.input.name, uncertain("Automatic reference needs at least three plateau observations")); continue;
            }
            double hmax = percentile(baseline, .5);
            List<Integer> exclusions = new ArrayList<>();
            for (int i = 0; i < stop; i++) if (transientLoss[i]) exclusions.add(indices.get(i));
            int[] excludedSamples = new int[exclusions.size()];
            for (int i = 0; i < excludedSamples.length; i++) excludedSamples[i] = exclusions.get(i);
            State state = onset < 0 ? State.INTACT : State.CONSUMED_LATER;
            String source = "Automatic " + (state == State.INTACT ? "intact: whole-curve median"
                    : "feeding detected: median before sustained decline at " + target.times[indices.get(onset)] + " s")
                    + (hasTransientLoss ? "; bounded temporary losses excluded from reference (possible occlusion); raw samples retained" : "")
                    + "; classification uses peer median drift, 15% or six-noise tolerance and three clear samples; editable" + background;
            out.put(target.input.name, hmax > h0 ? new Proposal(state, hmax, h0, target.times[indices.get(0)],
                    target.times[indices.get(stop - 1)], source, excludedSamples)
                    : uncertain("Automatic reference is not above the estimated empty level"));
        }
        return out;
    }
    private static boolean runBelow(List<Double> values, List<Integer> indices, double[] times, int start,
            double cutoff, double gap) {
        for (int i = start; i < start + 3; i++)
            if (values.get(i) >= cutoff || i > start && times[indices.get(i)] - times[indices.get(i - 1)] > gap) return false;
        return true;
    }
    private static boolean runAbove(List<Double> values, List<Integer> indices, double[] times, int start,
            double cutoff, double gap) {
        for (int i = start; i < start + 2; i++)
            if (values.get(i) <= cutoff || i > start && times[indices.get(i)] - times[indices.get(i - 1)] > gap) return false;
        return true;
    }
    private static boolean sameTransform(Input a, Input b) {
        for (String key : Arrays.asList("spot_transform", "spot_threshold", "spot_threshold_above"))
            if (!Objects.equals(a.result.getParameters().get(key), b.result.getParameters().get(key))) return false;
        return true;
    }
    private static double threshold(Input input) {
        try { return Double.parseDouble(input.result.getParameters().getOrDefault("spot_threshold", "NaN")); }
        catch (NumberFormatException ex) { return Double.NaN; }
    }
    private static Proposal uncertain(String reason) { return new Proposal(State.UNCERTAIN, Double.NaN, 0, 0, reason); }
    private static double percentile(List<Double> values, double fraction) {
        if (values.isEmpty()) return Double.NaN;
        List<Double> sorted = new ArrayList<>(values); Collections.sort(sorted);
        double position = fraction * (sorted.size() - 1); int left = (int) position, right = (int) Math.ceil(position);
        return sorted.get(left) + (position - left) * (sorted.get(right) - sorted.get(left));
    }
}
