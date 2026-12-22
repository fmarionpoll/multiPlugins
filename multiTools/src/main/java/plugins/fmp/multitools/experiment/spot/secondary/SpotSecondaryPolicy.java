package plugins.fmp.multitools.experiment.spot.secondary;

/** User-readable policy lives beside the shared calculator and is versioned with its results. */
public final class SpotSecondaryPolicy {
    private SpotSecondaryPolicy() { }
    public static String description() {
        return "Policy: " + SpotSecondaryMeasurements.POLICY + "\n\n"
                + "1. Inputs are primary measurements on their own recorded clocks. Calculation inputs and displayed evidence are independent selections.\n"
                + "A cage recorded with zero flies has zero automatic feeding throughout the recording. Its signals still inform the comparison with other cages. Conflicting readings are optional. Apparent losses and missing or unusable measurements appear under Control anomalies without requiring a feeding decision. Unknown fly counts use the normal calculation. Explicit observations and review decisions retain their usual handling.\n"
                + "2. The first iteration detects intact and empty states. It does not claim calibrated partial consumption.\n"
                + "3. Each input has its own early positive reference. Clear empty beginnings require review, never a later invented deposit reference.\n"
                + "4. For blue/cyan kymographs, an initial spatial footprint separates blue material from dark insect rows. Ring-shaped footprints are allowed.\n"
                + "5. Stable peer medians can remove common illumination changes when at least five stable spots support the estimate.\n"
                + "For each measurement and time, at least five other zero-fly cages with matching spot row, column, stimulus and concentration can explain mild dips. Their median must be intact. A dip must stay above the median minus three robust standard deviations (1.4826 times the median absolute deviation), and at least 75% of the intact threshold. Another input must be intact, with clear agreement within the confirmation count on either side. Such points are inferred. Empty readings are never relaxed.\n"
                + "6. A low observation with insect evidence is masked, not automatically consumed. Visible blue portions can support an estimated intact state.\n"
                + "7. Full loss needs repeated clear empty observations after an intact observation. When a full-spot input (image filter or color selection) is selected, it must support the empty call. With only line inputs selected, the calculation can infer full loss from the sampled lines, which may miss remnants elsewhere in the spot. Consumed spots stay consumed through later masking.\n"
                + "8. If the first known state is intact, earlier missing samples count as zero consumed unless evidence conflicts or you explicitly keep them unknown. Matching states bridge masking regardless of gap duration. Different states bound a feeding interval; the fraction within that interval stays unknown.\n"
                + "9. An undefined ending carries the last known fraction forward as inferred, with optional review. This includes a last manually assigned fraction. Keep unknown, exclusions and conflicting measurements prevent carry-forward. A missing input, no usable starting state or unresolved contradiction still requires review. Timing-only uncertainty is optional.\n"
                + "During a drop, fewer disagreements than the confirmation count can be treated as uncertain timing. They must be within one confirmation window before loss, with clear intact agreement within two windows and the same inputs empty throughout the confirming observations. Masked samples do not count as confirmations. Later conflicts still require review.\n"
                + "10. New blue color outside the original footprint is excluded from food evidence. Reappearing color after established consumption is flagged.\n"
                + "11. User decisions are secondary provenance. Save writes only the common secondary snapshot, never images, primary measures or spot descriptions.\n"
                + "12. Aggregates are sums in spot-equivalents. Missing quantities remain visible as a supported subtotal and lower/upper bounds; no division by pool size.\n\n"
                + "Spatial defaults: initial RGB8 blue/cyan excess (G+B)/2-R > 12; normalized blue chromaticity reduces sensitivity to shadow; dark RGB sum < 90, with faint blue allowed above sum 40; footprint supported by two adjacent samples in the initial 15% of columns; "
                + "at least 25% of footprint visible to use color, 85% to establish empty. Other colors and unknown initial footprints need review.\n"
                + "Original observations are retained. The source mask and flags on every secondary sample explain observed, inferred, partial-visibility and user-assigned values.";
    }
}
