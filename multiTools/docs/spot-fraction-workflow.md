# Common secondary spot measurements

Primary measurements describe observations from one method. A secondary fraction
describes the quantity consumed from one initial spot: 0 means intact and 1 means
fully consumed. An aggregate is the sum of those fractions for a fixed group of
spots sharing cage, stimulus and concentration. Its unit is **spot-equivalents**;
it is never divided by the number of available spots.

There is one active common fraction series per spot and one aggregate per group,
regardless of how many primary methods contribute. Earlier method-specific
fractions, aggregate files and fraction settings are not recovered or migrated.
Existing files are left untouched. Existing biological consumption observations
in spot descriptions remain readable and are explicitly identified as user evidence.

## Calculate, review, save

Open **Calculate spot fractions > Calculate / review spot consumption**.
The panel displays the saved fractions, aggregates and review decisions when it
opens or when you select another experiment. It restores the saved calculation
inputs and thresholds. If primary evidence has changed or is unavailable, you
can still view the saved result and use **1. Calculate** to prepare a new review.

1. Select one or several calculation inputs. Image-filter signal and spatial
   blue-deposit kymograph evidence are the initial defaults. The separate evidence
   selection controls only what is displayed. It can include other measurements
   without adding them to the calculation.
2. Click **Calculate**. Calculation reads primary data into detached objects and
   creates a working secondary result. It does not save or change primary data.
3. Use **Required**, **Optional**, or **All spots** to inspect proposals.
   **Review selected** opens external source curves, a zoomable kymograph strip
   and the common fraction. Clicking a curve observation or kymograph column moves
   the camera viewer to its recorded acquisition time and selects the spot.
   The strip aligns with the curves' plot area and shared elapsed-time axis.
   Mouse-wheel zoom and dragging to pan on the strip update that shared time range.
4. Apply an explicit review decision: accept a supported proposal,
   no consumption throughout, zero before a chosen camera frame then fully consumed,
   exclude a failed deposit, or retain unavailable quantities as unknown.
   **Reason (optional)** can stay blank: **Apply review decision** records the
   selected decision text and, for a consumed-from decision, the first consumed
   camera frame (T starts at 0). Entered text overrides this automatic reason.
   Keeping an unknown value reviewed does not make it known or complete an aggregate.
5. Click **Save** to replace the common secondary snapshot. Saving unresolved cases
   requires acknowledging that their unavailable quantities remain unknown.
   Calculation alone does not trigger a discard prompt when browsing experiments
   or closing the workspace. Unsaved review decisions do: closing offers Save,
   Discard and Cancel, and changing experiment requires confirming their discard.
   Calculated results remain available to Save; there is no autosave.

The saved result appears in the measurement charts' **Measure** selector as
**Fractions** and **Aggregated**, following the primary measurements. Fractions are
available in experiment, cage and individual spot views. Aggregated is available
in experiment and cage views; switching to an individual spot selects Fractions.
Aggregate charts show the complete sum, supported subtotal and bounds. External review charts
remain available without Charts or Load/save tabs in the calculation workspace.

## Calculation policy

The versioned policy is implemented in `SpotSecondaryCalculator` and explained
inside the software by **How fractions are determined** (`SpotSecondaryPolicy`).
This first iteration classifies intact/empty states; intermediate signal levels
are not calibrated measurements of partial consumption.

- Each input uses its own early positive reference (70th percentile of usable
  positive samples in an early window). A clear empty beginning cannot be replaced
  with a later deposit reference. Stable peer medians can correct common changes
  when at least five stable spots support the estimate.
- The RGB8 kymograph method identifies the initial blue/cyan row footprint,
  including disjoint rows for ring shapes. It measures normalized blue chromaticity
  on visible footprint rows, independently of dark insect rows elsewhere in the strip.
  Faint blue under shadow can remain usable. Newly appearing blue outside the initial
  footprint is excluded and reported as a possible contaminant.
- Defaults are intact signal >= 80% of reference, empty <= 12%, and three clear
  empty confirmations after evidence of an intact deposit. These settings are
  visible and saved in the method descriptor. Lower signals with insect evidence
  are masking evidence rather than automatic consumption.
- Matching supported states bridge masking intervals without a duration cutoff.
  Brief disagreements can be bridged when the participating sources return
  to the same intact state or jointly confirm a transition to empty.
  Persistent disagreement requires review.
- Different states on either side of masking bound a possible feeding interval.
  The review calculation tracks this uncertainty. Once loss is confirmed, the
  consumed state continues across later masking. Later clear contradictory color is flagged.
- An undefined ending carries the last established fraction through the final
  sample, including a fraction set by a manual interval. This is inferred and
  review is optional. A missing input, unusable initial state or independent
  conflict can still require review. No fraction is invented if none was known.

Source clocks are kept at their exact recorded timestamps. No nearest-bin matching
or invented time precision is used. Kymograph evidence requires the saved strip
layout and `CageKymographColumnTimes.csv`; a nominal bin duration is not a clock.

## Persistence and provenance

`results/SpotsSecondaryMeasurements.csv` stores the fractions, policy/version,
selected inputs, parameters, input fingerprint, artifact paths and SHA-256 hashes,
review decisions and sample provenance. Each fraction sample records its sources,
observed/inferred/user/unknown/conflict flags, consumed value and lower/upper bounds.
Fractions are filled by linear interpolation in elapsed time between known samples
when they are displayed, saved, or loaded for export. The estimates respect the
saved bounds and carry the interpolation flag (64).
Trailing estimates use the inferred flag and survive export with gaps retained.
Gaps between manually assigned intervals, conflicting evidence and samples
explicitly kept unknown remain blank.
Group aggregates are derived from the member fractions. The estimated sum requires
a value for every member, and the supported subtotal and unresolved count still use
the original uncertainty bounds. Use the primary measurements to inspect masked samples.

Spatial kymograph evidence is derived in memory from the existing TIFF and is not
duplicated as a new primary CSV. Save checks source hashes, validates the candidate
snapshot and replaces it atomically where supported. Malformed or unknown snapshot
versions are not overwritten. Changed inputs or policy invalidate prior approvals.
New decisions belong only to the common secondary snapshot: images, primary
measurements, acquisition flags and spot descriptions are never written by this workflow.

## Export

After saving the calculation, open **Export > Aggregated spots** and select
**fractions**, **aggregates**, or both. Select **keep fraction gaps** to leave
interpolated fraction cells blank in Excel and raw CSV. Binned CSV omits fraction
rows with no value. Group estimates still use the interpolated member fractions.
CSV uses the normalized spot package.
`measure_spot_raw.csv` contains per-spot fractions and
`measure_spotgroup_raw.csv` contains group aggregates, in elapsed minutes.
Join the rows to `idspot.csv` or `idspotgroup.csv` using the experiment, cage,
and entity identifiers. The package also includes experiment and cage
descriptors. The optional CSV bin grid writes `measure_spot_binN.csv` and
`measure_spotgroup_binN.csv`, where `N` is the bin interval in seconds.
For cages with exactly two groups, `measure_spotgroup_pi_raw.csv` uses the
group sums to calculate preference indices. Normalization uses the full membership
when the sum includes estimated fractions.
Excel uses the wide spot layout on the **fractions** and **aggregates** sheets.
Time runs down the rows by default and across the columns when transposed.
The Excel bin size, time unit, and fixed interval come from **Common options**.
Excel interpolates between adjacent saved values when placing them on the bin grid.

Fractions are identified by spot. Aggregates are identified by cage, stimulus
and concentration, and report consumption in spot equivalents. The bounds and
aggregate unresolved count are included in the raw CSVs. The **Spots** tab can also
include the same saved aggregates when exporting primary measurements to CSV.

## First-iteration limits and verification

Blue/cyan spatial evidence requires RGB8 images and a detectable initial footprint.
Other colors, calibration of partial consumption, and new
material overlapping the original footprint need further work or explicit review.
Thresholds are initial defaults for evaluation, not a validated general classifier.

Source-level regression tests cover native clocks, multiple inputs, matching-state
bridges, persistent loss, short crossings, contradictions, hidden transitions,
review decisions, uncertainty-aware sums, snapshot integrity, ring footprints and
faint blue under shadow. Compilation and test execution are handled by the user
in Eclipse. No experiment measurements are modified to make validation cases pass.
