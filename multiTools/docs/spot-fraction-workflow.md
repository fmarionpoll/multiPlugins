# Calculate spot fractions

## Experiment chart cage layout

Both individual-fraction and aggregate experiment charts use the measurement
chart's camera cage layout: cages occupy their physical rows and columns in the
original image, with blank cells retained for cages without chart data. Recorded
array indices and the existing measurement-chart fallback apply when cage ROI
positions are unavailable. Multiple stimulus/concentration aggregates from one
cage are stacked inside that cage's cell. The **Chart size** slider uses the same
sizing convention as measurement charts, with compact text for experiment views.

## Resetting previous reference decisions

In **Find hmax - initial reference**, choose **Reset scope**: **Selected spot**
or **All spots in this experiment**, then click **Reset reference decisions**.
The scope applies to the current measurement method and quantity. This removes
the previous references, reference exclusions, reviewed flags and unapproved
reference-field drafts in scope, then recalculates from primary measurements.
Automatic references may immediately reappear with Reviewed by user = no.
Unresolved measurements remain in required review. Save on **Load/save**, or
change experiment to autosave the new decisions.

Processing settings, consumption observations and the fully-consumed-before-first-
image spot tag retain their separate controls. For example, an explicit consumption
observation still marks its spot user-reviewed after reference decisions reset.

Preview also retries a saved `UNDEFINED` placeholder from **Mark reviewed**.
Such a placeholder is not an explicit reference choice: if a usable candidate
now exists, it replaces the placeholder and clears its stale review issue. If
none exists, the inspected undefined decision is retained. Explicit references
and reference exclusions are not automatically replaced by this retry.

## Camera occupancy gate and initial references

Camera filter and color references use the `minimum_fly_pixels` gate saved with
their primary measurements, in addition to the effective validity flags. A
finite fly count below that threshold is usable; a count at or above the
threshold is not. The same rule is used to find and revalidate references and
to interpret an obscured beginning. Methods without a recorded camera gate keep
the conservative zero-fly rule. Missing evidence and rejected samples are not
accepted as reference observations.

Read-only inspection of cam96_B02 / spot_002_005_005 found 332 valid filter
samples. Its first thresholded signal is 37.26445497630332, with 4 fly pixels,
below its recorded gate of 85 pixels. None of its samples has exactly zero fly
pixels. The former zero-only reference rule therefore left the fraction chart
empty even though the primary-measurement chart displayed valid signal. This
spot can now use its first valid measurement as a defined initial reference.
The fraction chart and original-measurement chart show different quantities;
**Original measurements** in the workspace displays the primary signal directly.
No experiment data files were changed during this inspection.

## Automatic saving when changing experiment

Changing experiment automatically saves the outgoing experiment's fraction
settings, validated references, review state and validated consumption
observations. The routine Save/Discard/Cancel question is no longer shown for
experiment changes. A preview is compared with the settings file it loaded;
when nothing differs, switching experiment does not rewrite files. Newly
calculated references and review information are saved on leaving too.
Primary measurements remain unchanged. Other method/quantity settings already
in the file are preserved.

Unapproved reference fields and unvalidated consumption-observation drafts must
be approved/validated or reset first. They are never silently discarded or
automatically treated as validated decisions. A failed save or an unresolved
draft keeps the previous experiment selected and explains what needs attention.
Manual Save and the existing explicit Restore/Discard controls remain available.

## Direct fraction chart access

The main **Calculate spot fractions** section has **Calculate fractions**,
**Charts**, and **Load/save** tabs. **Charts** selects the measurement method and
quantity and opens a separate chart dialog with **Display chart**. The common
**View** selector offers **Experiment (all cages)**, **Cage**, and **Selected
spot(s)** in both the section and chart window, as in measurement sections.
Experiment view shows every cage; cage view shows every spot in the chosen cage.
Those two views offer individual traces or aggregated sums/means grouped by cage,
stimulus and concentration, with available versus expected spot counts. The
selected-spot view shows only individual consumed or remaining fractions and
hides aggregation controls. Cage and spot selectors follow the chosen view.
Fraction traces use the stimulus colors saved with the spots, matching measurement
charts. Cage legends list each stimulus/color once. Estimated and declared
segments retain that color with dashed strokes. **Show fly presence** overlays
the selected method's raw fly evidence on a separate axis with the same light
gray dotted style as measurement charts; unknown evidence remains missing.
This applies to individual, cage, experiment and aggregate fraction charts.
Selectors in the dialog and workspace share the same working selection and
validated decisions. Display calculates from saved measurements when needed;
**Refresh** recalculates the current working settings. **Axis options** controls
the time axis and the fraction or coverage axis. **Load/save** opens the workspace's
existing persistence controls. Charting does not save changes.

## No consumption observed — verified by user

The **Situation** selector also offers **No consumption observed — verified by
user**. Select **Whole recording**, or clear it and enter the first and last
camera viewer T indices (zero-based, both endpoints included). **Use current
image** copies the first index. Add a comment and **Validate consumption
observation**, then Save on **Load/save**.

The declared scope has **consumed = 0, remaining = 1**, including occluded and
missing measurements. It is labelled as a user declaration on charts and marks
the spot reviewed. Its hmax classification and raw measurements are unchanged.
The whole-recording declaration closes reference/gap review because the fractions
are explicitly assigned. A bounded interval retains usable calculated fractions
outside it; otherwise those fractions remain unknown and required review remains.
The declaration contributes to aggregate timelines even without its own primary
series. **Remove consumption observation** restores normal calculation in memory;
Save persists the removal. **Reset observation fields** discards field drafts.

There is currently **one consumption declaration per spot**. Validation replaces
its previous full-consumption or no-consumption declaration. An existing
fully-consumed-before-first-image tag or failed-deposit exclusion must be resolved
first. The declaration is shared by all methods and bins, and is stored once in
the `CONSUMPTION_EVENTS` section of `results/SpotsDescription.csv`. Section version
2 adds `last_image` and `last_time_seconds`; `-1` and an empty end-time field mean
the end of the recording. Version 1 full-consumption declarations remain readable.
No-consumption uses event `NO_CONSUMPTION`. A whole-recording declaration starts
at time zero and uses image identity `WHOLE_RECORDING`.

### Evaluation on cam96_A02 / spot_001_000_005

Read-only inspection used the 369 entries in `FrameTimeScale.csv`, the saved
filter primary measurements, the saved ellipse (centre 1133,112; radii 16,16),
and the original camera JPEGs in
`F:\2026_Charline\Multispot\data_final\2026_06_30\cam96_A02\grabs`.
The acquisition timeline excludes the extra image preceding its first entry;
lexically numbering all JPEGs would give an incorrect camera-index offset.

The saved occlusion flags reject 213/369 samples. All 369 samples have some fly
evidence (28–330 pixels). At the time of this evaluation, the hmax estimator
required **exactly zero** fly pixels, a stricter condition than the saved occupancy
gate. The camera-gate correction described above removes that extra restriction;
this earlier evaluation has not been rerun.

An exploratory presence check compared cyan contrast `min(G,B)-R` inside the ROI
with an annulus 20–26 pixels from its centre, excluding pixels with B<50 using the
experiment's existing dark-fly threshold. The foreground's 75th-percentile contrast
exceeded the background's 95th percentile in **369/369 frames**. The neighbouring
spot `spot_001_000_004` also passed in all frames. For the previously consumed
spot `spot_000_001_004`, that comparison passed in only 3/369 frames. These are
within-recording exploratory checks, not validated general classifier thresholds;
the integer ellipse sampling differs slightly from Icy's raster mask.

Food presence therefore looks recoverable automatically for this example, despite
the conservative ROI-level gate. Zero consumption throughout is a stronger claim:
visible food area/intensity changes with overlap, so presence alone cannot rule
out partial consumption. A next implementation should compare a spot-specific
food mask with insect overlap, estimate background from uncontaminated annulus
pixels, and compare adequately exposed food shape/area and corrected signal over
time. It should propose an estimated stable-food outcome with explicit evidence,
and leave insufficiently exposed cases unresolved. Other spots can support
illumination checks but should not impose an identical initial deposit amount.
Automatic classification was evaluated, not enabled or used to change these data.

The saved X-line analysis already provides local background for this spot:
`XLineBackground.csv` contains **369/369 PATCHES background estimates**. Its
`signal_fraction` and `visible_signal_fraction` each accept only **22/369** frames;
the accepted values range from about **0.485 to 0.545** (mean 0.517). These are
that method's native signals, not an independently validated amount remaining.
Thus background measurement already exists in another method, but its present
occlusion gate still prevents broad recovery. Reusing the clean-background
selection and testing overlap with the actual food-bearing support is a more
direct next step than simply lowering the fly-occupancy threshold or treating
presence as proof of zero consumption.

## Full consumption identified after an obscured beginning

For a step curve, select **Assign consumed = 0 before this image (step to 1 at
this image)**, then **Validate consumption observation**. This explicit user
assignment sets consumed = 0 at all earlier timestamps and consumed = 1 from the
selected camera image onward, including missing and occluded measurements. For
example, T=26 at 538 seconds produces zero at T=0–25 and one from T=26 onward.
The chart draws a vertical step at the acquisition time, even between method
samples. Reference and gap review are resolved without requiring hmax. The curve
is labelled as a user declaration; aggregates use the assigned values too.
This choice and **Accept unavailable earlier fractions as unknown** are mutually
exclusive. Save on **Load/save** persists the step as event
`FULLY_CONSUMED_STEP` in the existing version-2 `CONSUMPTION_EVENTS` section.
Existing declarations retain their earlier-unknown behavior until explicitly
replaced. Removing the declaration restores ordinary calculation.

In **Find hmax**, the former **At the start** selector is now **Situation**.
Choose **Initially obscured; full consumption identified later** when image
inspection establishes that a spot was fully consumed at a known camera image,
although the measurements could not establish its initial amount.

1. Select the first fully consumed image in the camera viewer and click **Use
   current image**, or enter its viewer **T index (starting at 0)**. This is the
   original camera index, not a method sample number or a kymograph bin index.
   The panel displays its acquisition time and filename.
2. Optionally add a comment. Select **Accept unavailable earlier fractions as
   unknown** only after inspecting that interval. Otherwise an unresolved initial
   reference continues to require review.
3. **Validate consumption observation** updates the working calculation. Save on
   **Load/save** persists it. Unvalidated field edits must be validated or reset
   before saving; navigating between spots retains those drafts.

At and after the declared timestamp, consumed is **1** and remaining is **0**,
including occluded or missing samples. Before it, usable calculated fractions are
retained and unavailable fractions remain missing. The declaration marks the spot
reviewed by the user but does **not** define hmax or invent zero consumption for
the beginning. Accepting an unknown beginning closes its required reference
review, while aggregate coverage remains incomplete at those earlier times.
Aggregates use the declaration on their shared timeline even if this method has
no individual series for that spot. The earlier fully-consumed-before-first-image
tag takes precedence. A failed-deposit exclusion must be resolved before adding
a consumption observation.

The single authoritative record is the optional **CONSUMPTION_EVENTS** section at
the end of **results/SpotsDescription.csv**. Its columns are `spotid`, `event`,
`first_image`, `image_name`, `time_seconds`, `index_convention`,
`accept_earlier_unknown`, and `comment`. The event is `FULLY_CONSUMED_FROM` and the
index convention is `CAMERA_T_ZERO_BASED`. Comments support CSV quoting and
multiple lines. The interval ends implicitly at the recording's end. All methods
and vertical bins apply this record by acquisition time; there is no duplicate
annotation in SpotFractionSettings.xml. Definition saves preserve the annotation.
Primary measurement files remain unchanged.

**Remove consumption observation** removes the working declaration; Save persists
that removal. **Reset observation fields** discards unvalidated field edits.
Save/Discard/Cancel applies to validated observations and pending field edits.

Regression tests cover native-clock boundaries, unknown-prefix handling,
aggregate coverage, CSV round trips, spot-definition saves, and workspace
save/reload/removal/discard. They have not been run or compiled for this change,
as requested; Eclipse verification and a live camera-viewer check remain to do.

## Reference classification agreed and implemented — 30 November 2026

Each spot/method/quantity has two independent descriptors:

- **Reviewed by user: yes/no.** Automatic processing never sets this to yes.
  Approving a reference, choosing donors, or explicitly using **Mark reviewed**
  records a user decision. A reviewed estimate stays estimated.
- **Reference status: Defined / Reasonably estimated / Not defined.** A clear
  positive initial observation gives Defined. A later clear observation after an
  initially occluded view, a donor reference, or a selected alternative estimator
  gives Reasonably estimated. An absent, ambiguous, rejected or invalidated
  reference is Not defined. A positive candidate value does not by itself make
  the reference usable.

The automatic initial-reference rule follows observation validity and fly evidence,
not a fixed waiting period, sample count, duration or percentage-spread threshold.
It uses the first valid positive observation with acceptable fly evidence under
the method's recorded occupancy gate (zero evidence if no gate is recorded). If only
occlusion evidence precedes it, the reference is usable as an estimate, retaining
its actual time and the warning that earlier consumption is unknown. Missing
images, manual rejections or unknown evidence before that observation require
review. A clear non-positive first observation is not replaced by a later deposit.
No automatic plateau-threshold estimator is included. Existing user-selected gap
duration/tolerance controls and optional baseline-period calculations are separate.

**Required review** contains undefined references and other unresolved processing
problems. **Optional estimates** contains usable estimated references that have
not been reviewed by a user. **All spots** is informational and shows both flags,
source, next action and hmax. Automatic defined results need no manual approval.
Marking an undefined reference reviewed does not define it or remove the required
decision. Changes to source values, fly evidence, flags, times, acquisition
parameters, relevant metadata or donors invalidate the prior reference/review.

### Fully consumed before first image

The existing user-set `consumedBeforeRecording` spot tag now explicitly means
**Fully consumed before first image**, not partial consumption. It takes precedence
over reference estimation: **Reviewed by user = yes**, consumed fraction **1**,
remaining fraction **0** at every existing timestamp, even for occluded or missing
observations. No hmax or donor is needed. Its reference status is Not defined with
the explicit reason **reference not required**; it is exempt from reference review
and remains included in aggregate consumption. Failed deposits remain a distinct,
excluded outcome. Partial consumption uses an estimated reference instead of this
tag. Set/clear the tag in Define spots; clearing it restores ordinary calculation.

The constant curve is labelled user-assigned, not observed. Original measurements
are never rewritten, and no synthetic full point is inserted at t0. If the method
has no recorded timeline, no individual curve/timestamps are invented; the declared
fully-consumed member can still contribute to its group's existing native timeline.
This biological declaration persists through measurement changes while the tag
remains set. The compatibility depletion and X/rim ratio paths likewise no longer
insert an artificial unconsumed first point.

Reference statuses and review flags are saved in `SpotFractionSettings.xml`
version 3. Versions 1 and 2 remain readable; automatic initial/maximum/median
references are not inferred to have been reviewed by a user. Fraction-result CSV
persistence remains future work.

## Frozen design decisions — 26 November 2026

This section records the agreed target workflow and persistence responsibilities.
It takes precedence over the descriptions of the implemented interface below.
The primary-measurement CSV split and the calculation-workspace reorganization
are implemented. Targeted fraction corrections and fraction-result CSV
persistence are not implemented.

### Interface and workflow

The section will have three main tabs:

- **Calculate fractions**, with three numbered buttons opening dedicated panels:
  1. **Find hmax — initial reference**: establish and approve the original,
     unconsumed-deposit reference for each spot, method and measured quantity.
     Here hmax means the initial reference, not the largest observation over the
     recording. Distinguish an obstructed start, pre-consumption, a failed deposit
     and an unresolved reference. A delayed observation cannot recover earlier
     consumption. Borrowed or external references retain their justification.
  2. **Handle occlusions**: apply general rules for internal gaps with similar or
     changed endpoints, initial gaps and final gaps. Make tolerance, maximum gap
     duration and the distinction between measurements and estimates explicit.
  3. **Edit/view fractions**: provide targeted, semi-automatic correction procedures
     for exceptional spots or image ranges, following the correction-toolbox model
     of the multiCAFE Edit tab and the fly-detection Edit tab. This supplements the
     general rules in step 2. It is more than a numerical value editor.
- **Charts**: display individual and aggregated fractions and optional correction
  diagnostics. Move the main fraction chart out of the calculation panel. Share
  the selected experiment, method, quantity and spot with the calculation panels.
- **Load/save**: restore and save fraction results, correction operations and
  calculation decisions. Until `SpotsFractionMeasurements.csv` exists, the tab
  restores and saves settings and references only. Primary-measurement loading
  belongs to the respective collection subsections; the ambiguous **Load saved**
  action is replaced by those explicit labels.

The panels share a working state. Users can return to earlier steps without
intermediate saving. Correction tools show their scope and preview, with
**Validate** and **Restore** actions. Validation updates the working result;
writing to disk is a separate Load/save action. Show unsaved changes and provide
tooltips explaining each operation and its consequences. Preserve primary data.
Keep optional drift correction and smoothing in an advanced area.

### Persistence

- Original measurements are one version-1 CSV per acquisition method:
  `results/SpotsPrimaryFilter.csv`, `results/SpotsPrimaryColor.csv`,
  `results/SpotsPrimaryXLine.csv`, `results/SpotsPrimaryRimLine.csv`, and
  `results/bin_xx/SpotsPrimaryVertical.csv`. Camera and line collection, loading
  and batch fraction input use those files. The short-lived primary-measurement
  XML formats, and the recent combined `SpotsPrimaryMeasurements.csv`, are no
  longer read or written; rerun collection to generate the per-method CSVs.
  Existing XML and combined files are left untouched. Cleaned compatibility
  series in `SpotsMeasures.csv` cannot substitute for original measurements.
- Direct-image methods (filters, colors, X-lines and rim-lines) use their own
  primary CSV, fraction settings and future fraction CSV in `results`,
  independently of kymograph bin selection. Only vertical measurements derived
  from kymographs use `SpotsPrimaryVertical.csv` in the corresponding `bin_xx`.
  No relocation is implemented for the recent combined file or for X/rim files
  saved in bins; rerun those measurements. A missing method file means that
  method is unavailable.
- **`SpotsFractionMeasurements.csv`** will store calculated remaining and consumed
  fractions, identified by spot, method, quantity and native timestamp. Preserve
  missing values and distinguish observed contributions from estimated ones.
  The file represents the validated calculation result and is refreshed on
  recalculation; the source observations remain in the primary CSV.
- **`SpotFractionSettings.xml`** may remain the small parameter/decision file for
  processing settings, initial-reference values and their approval/provenance,
  spot overrides and pending review items. XML is acceptable for small settings
  files, not the bulk measurement arrays. Each category has one authoritative
  location rather than independently maintained CSV and XML copies.

The fraction CSV will include a dedicated section for active, validated correction
operations. With no special corrections, that section has no data rows. Each entry
identifies the spot and inclusive image range (`t1`, `t2`; equal for one image),
the structured operation and parameters needed to reapply it, and a readable
comment. Identify method and quantity in the enclosing section or explicit fields.
Use original recording image indices and document the numbering convention.
Generate an operation description automatically and allow a user explanation.
Free text alone is not sufficient to reproduce corrections after recalculation.
Restoring/removing a correction removes its active entry. This is an active
correction list, not a complete historical audit of undone actions.

The exact correction-tool inventory, CSV section layout, image-index base and
ordering/overlap rules for multiple operations still need implementation design.
These details must preserve the responsibilities and behavior agreed above.

## Implemented interface

Measurement collection and conversion to fractions are separate stages.
The three method panels are labelled **Collect measurements**. **Calculate spot
fractions** opens one resizable workspace. That workspace reads existing primary
files and does not acquire images or rewrite them. Collection chart menus show
only primary measurements with gaps and method-specific fly presence. Legacy
result identifiers remain available to compatibility builders and exports;
exports have not yet been switched to these fraction calculations.

The workspace has three main tabs. Experiment, method, quantity, selected spot,
settings, reference decisions, preview results and review issues stay in one
working state. Changing tabs or calculation steps does not discard edits or
reload the file.

### Calculate fractions

Three numbered buttons switch panels inside the workspace:

1. **Find hmax - initial reference.** hmax is the original unconsumed deposit for
   the selected spot, method and quantity, not the largest measurement in the
   recording. This panel holds reference status, value, time and source,
   approval, donor selection, pre-consumed handling and failed-deposit exclusion.
   It distinguishes initial, delayed, borrowed, external, pre-consumed,
   unresolved and excluded references. Approving a delayed observation does not
   recover earlier consumption. Maximum-observation and baseline-median
   estimators stay in an advanced area, with their limitations stated. Saved
   estimator choices are still read and written.
2. **Handle occlusions.** Similar endpoints, changed endpoints, tolerance,
   maximum gap duration and the final gap are here, together with the
   selected-spot override. Initial gaps stay missing. Missing images and failed
   detections are not treated as ordinary fly occlusions. Median smoothing and
   common multiplicative drift are in an advanced area.
3. **Review fractions** (the planned Edit/view step). This shows calculated status and outstanding issues,
   and can return to the reference or occlusion panel for the selected issue.
   It does not edit sample values. The future correction toolbox is described
   here and is not implemented; there is no correction button.

**Preview calculation** applies the visible settings to the working calculation
and refreshes results. It does not write a file. Approve, borrow, pre-consumed,
exclude and remove-override validate those reference decisions into the same
working state. **Back to the three steps** returns to the overview. The selected
spot and its status stay available from the header and the spot list.

### Charts

The fraction display is no longer inside the calculation panel. Subordinate
views are:

- **Individual fractions** for remaining and consumed fractions.
- **Aggregated fractions.**
- **Correction diagnostics.**

Estimate markers, missing values, negative apparent consumption, display-only
connections, aggregate coverage counts and **Locate spot** are unchanged.
Clicking a valid positive observation copies its original measurement into the
reference fields. The plotted fraction is not used. **Open Find hmax - initial
reference** returns to that panel.

### Usability update — 30 November 2026

Find hmax starts with an **At the start** situation selector: visible and intact,
hidden, already partly consumed, failed deposit, or another/external reference.
It presents the proposed value, units, elapsed time, native sample number and
source, and shows only the actions relevant to that situation. Choosing a
situation does not itself approve, borrow or exclude anything. Those decisions
still require the explicit action button. Manual reference fields are expandable;
the selected value and its source remain visible in the proposal summary.

**Choose an observation on chart** opens the original-measurement display, which
works even if no initial reference exists yet. Rejected observations stay missing;
native sample indices are retained so a chart pick always refers to the original
measurement. Samples shown here and in the gap list are **1-based native samples**,
not original camera-image indices. Use elapsed timestamps to relate methods with
different sampling. No primary values are edited.

Handle occlusions places the spot override and its removal together. A read-only
gap list shows sample/time ranges, bracket duration, endpoint values before
normalization, the gap situation and whether the last preview filled it. It is
explicitly the **last preview**, not the result of unpreviewed control changes.
Only calculated gaps are listed; unresolved references need to be resolved first.
**Show selected gap in Charts** highlights the gap and its brackets and zooms to
that interval. **Return to calculation step** returns to the originating reference
or occlusion panel. Switching tabs preserves chart zoom and highlights.

General gap explanations are expandable. Step 3 is labelled **Review fractions**
until targeted editing exists, avoiding a promise of unavailable sample-editing
tools. Calculation rules, approval semantics and file formats are unchanged.

### Local review queue

After preview, the top part of Calculate fractions is a **Local review** queue
for the selected experiment, method and quantity. **Required review** is the
default filter. **Optional estimates** selects usable unreviewed estimates. Counts distinguish required decisions, estimates, defined references and explicit outcomes; **All
spots** exposes the informational list, including references and their sources.
When nothing needs review, the queue explicitly says so rather than presenting
an unexplained empty table. Missing primary data for defined spots remain visible
as review items; their next action is to collect measurements, not approve hmax.

Select a pending spot and use **Review selected spot**, double-click its row, or
press Enter. The relevant reference or occlusion panel opens below the queue,
with the reason and next action displayed. Reference issues take priority when
a spot has several kinds of issue. Review fractions lists the individual issues;
**Review selected issue** opens the panel appropriate to that specific reason.

**Next review item** follows the displayed sort order in the chosen review queue and wraps to the start.
It preserves drafts and never approves or excludes a spot automatically. After
an approval, exclusion or recalculation resolves a case, it disappears from the
filtered queue. The just-reviewed spot remains selected in the header and editor
so its result can be checked, saved, or followed by Next review item. A ready
or excluded spot needs no further review action and remains accessible through
All spots or the header's spot selector. Queue filtering/navigation does not
change the scientific calculations or save anything to disk.

### Load/save

- **Restore saved fraction settings and references** reads
  `SpotFractionSettings.xml`.
- **Save fraction settings and references** writes that file.

Those labels match what is stored today: processing settings, reference
decisions and the saved review list. They do not write
`SpotsFractionMeasurements.csv`. Experiment-range processing, the saved review
list, the batch report and **Stop after current experiment** are separate
sections on this tab. The old **Load saved** label is gone.

Changing experiment, method or quantity, restoring the file, or closing the
workspace asks Save, Discard or Cancel when there are unsaved edits. A failed
save keeps the edits and leaves the workspace open. Preview and save keep
staged reference decisions. After preview or save, the controls and the
calculated rows use the same settings.

The header shows the input method, quantity, source file and whether that file
is present. Filter, color, X-line and rim-line inputs and settings stay in
`results` and ignore kymograph bin selection. Only vertical measurements use
`results/bin_xx`.

## Remaining work

- Targeted interval corrections, including the correction toolbox modeled on
  multiCAFE Edit and fly-detection Edit. Edit/view fractions only reports issues
  and routes back to the general rules.
- `SpotsFractionMeasurements.csv`, including calculated remaining and consumed
  fractions and the active correction-operation section. No fraction-result file
  is written yet.
- The exact correction-tool inventory, CSV section layout, image-index base and
  overlap rules.
- Switching exports from legacy result identifiers to these fraction calculations.
- Validation in the Icy application against camera viewers and biological
  recordings. The automated tests do not open an Icy workspace.

## Starting with one experiment

1. Save spot definitions and annotations, and collect primary measurements with
   filters, colors, vertical lines, X lines or rim lines. Historical cleaned CSVs
   cannot substitute for the original measurements; reanalysis is necessary if
   the primary-data sidecar is missing.
   Each method has its own primary CSV: filter, color, X-line and rim-line files
   in `results`, and `SpotsPrimaryVertical.csv` in the selected bin. The recent
   combined CSV and measurement XML files are ignored; rerun collection to
   generate the per-method CSVs. Small calculation decisions remain in
   `SpotFractionSettings.xml`.
2. Open the calculation workspace. The header shows the method, quantity, source
   file and whether it is available. The experimental vertical color integral
   can be selected separately; it reads the trial primary sidecar without
   replacing standard vertical measurements.
3. Use **Restore saved fraction settings and references** to recover the
   experiment's choices and calculate from them. **Preview calculation** applies
   the visible controls to the working state without writing a file.
4. Use **Find hmax - initial reference**, then **Handle occlusions**. Inspect
   individual, aggregated and diagnostic charts on the Charts tab. Observations
   are solid; estimates and optional display-only connections are dashed.
   Missing values and negative apparent consumption are preserved.
5. Resolve initial references where necessary. Clicking a valid positive chart
   sample fills the reference fields from its original measurement, not from the
   plotted normalized or reconstructed value. Approve it, enter a justified
   external reference, choose comparable donors, or identify a failed deposit.
   Those decisions stay in the working state until saved.
6. Use **Save fraction settings and references** to persist processing choices,
   references and pending review items. Primary values are not modified, and no
   fraction-result CSV is written.

## Charts by processing stage

The collection chart panels contain one acquisition-only selector. Filters and
colors expose their native signal/area measures and fly evidence; the line family
exposes vertical height/coverage, X coverage and rim coverage with independent
fly traces for each geometry. The terms "coverage" and "row coverage" here name
direct image measurements, not normalization to the initial spot. Rejected values
are null samples in the plots, including internal and edge occlusions. Native
method timestamps and units are preserved. There are no smoothing, baseline,
relative-to-maximum or aggregate controls in these panels. Use experiment, cage
or selected-spot scope, with optional matching-color dashed fly traces on a second
axis. Primary data are required: cleaned legacy series are not substituted.

**Aggregated fractions** belongs to the calculation workspace. It offers sums
(spot equivalents) and means (fractions) of remaining or consumed signal by cage,
stimulus and concentration. Each group's membership is fixed to the configured
spots, excluding explicitly failed deposits. Missing primary data, missing
observations and unapproved or stale references do not silently drop members:
the complete total and mean remain missing until every expected member contributes.
An aligned lower plot shows available and expected counts. Values align at exact
native timestamps; no resampling or interpolation is introduced by aggregation.
Estimates from filling or borrowed initial references are marked. Visual-only
connections never count as measured or calculated contributions. Spots without
an assigned cage are not pooled into an invented group.

The fraction conversion is explicitly linear: remaining = signal / reference,
consumed = 1 - remaining. It is a fraction inferred from the selected image
quantity, not an independently calibrated volume measurement. Different
quantities retain separate references and settings.

## Reference handling

- A positive valid first observation establishes a fixed initial reference. A
  global maximum never replaces it, and smoothing never changes it.
- When the first clear positive view follows only occlusion evidence, its
  reference is reasonably estimated and usable without claiming user review.
  Other unavailable/rejected evidence requires review. Its actual time and source
  remain visible; consumption before that reference is not recovered.
- If the first clear view shows zero or a negative value, a later positive
  deposit does not become the automatic baseline. This case stays on the review
  list until explained.
- The existing consumed-before-recording tag declares full consumption: all
  consumed fractions are 1, user reviewed is yes, and a reference is not required.
  It no longer triggers donor borrowing. Partial consumption can use manually
  selected comparable donors, with donor identities retained. The legacy untyped
  grey reference is not reused across quantities with different units.
- Manual borrowing shows donor references and conditions before selection.
  Failed deposits are excluded, not converted to apparent consumption.
- Source fingerprints include primary values, validity, timestamps, acquisition
  parameters and relevant spot metadata. Changes to these or donor measurements
  require reapproval rather than silently changing an established reference.

## Gap and drift controls

The starting controls explicitly show linear interpolation for bracketed gaps,
an 8% tolerance relative to the fixed reference, a ten-minute maximum bracket
duration, no smoothing, and missing trailing values. These are starting choices
for new calculations, not changes to previously saved experiments.

Similar endpoints and changing endpoints have independent fill policies. A gap
is eligible only when it consists solely of occluded observations with usable
brackets and meets the maximum duration. Missing images, failed detections and
mixed rejection reasons are not silently treated as visits. Filled samples keep
their original flags and estimate markers. Changing intervals remain marked.
Leading intervals are never extrapolated. A final gap can stay missing, be held
from its last valid value as an explicit estimate, or request review.

Tolerance can use a percentage of the reference, absolute measurement units, or
three sigma estimated from the MAD of adjacent valid differences (at least five
pairs). Optional visual connections never change the underlying NaNs. Optional
median smoothing operates within finite runs and does not establish a baseline.

The optional common-change correction is multiplicative and **off by default**.
It estimates per-interval median ratios from aligned, valid, positive measurements
with approved unchanged references. It assumes at most two changing signals per
cage per interval, including any consumption or deposits. At least five valid
contributors are required for one cage; experiment-wide correction requires a
strict majority even after allowing two changing signals per participating cage
(4 × cages + 1 contributors). Values below 5% of their initial reference are
excluded from ratio estimation. Initial factors are anchored at one. Insufficient
support makes the subsequent absolute correction unknown and adds a review item;
the previous factor is not silently carried forward. Reference values observed
later are corrected at their own reference time. Inspect factors and supporting
counts, and validate this optional estimator on representative recordings before
using it as a biological correction. Additive or method-specific nonlinear
illumination effects are not modelled by this estimate.

## Many experiments and spot exceptions

Settings are saved per experiment, method and measured quantity. Selecting
**Settings for selected spot only** creates a local override. Removing that
override restores inheritance from the experiment's settings. Batch application
updates experiment settings and preserves existing spot overrides and references.

Choose an inclusive, 1-based experiment range and use **Apply & save range**.
Only controls are transferred; approved references are never copied between
experiments. Each experiment is read from saved descriptions and primary series,
calculated and saved independently. No images or full lazy experiments are
loaded. Unresolved cases do not stop the batch. Errors are reported per experiment.
**Stop after current experiment** retains completed work and allows a later range
to resume processing.

**Saved review list** scans the selected experiments' calculation files, including
the active vertical-kymograph bin, without loading primary series or images. These are
the pending items from the last saved calculation; newly acquired or changed data
need recalculation to refresh them. Open an item to recover its method, quantity
and spot, and use **Locate spot** with the existing image viewer when needed.
Loading only a subset of experiments does not alter the others' saved decisions.

## Persistence and verification

`SpotFractionSettings.xml` is a versioned XML properties file beside the primary
measurements: in the results directory for filters/colors/X-lines/rim-lines and
in the selected bin for vertical kymograph measurements. It contains experiment settings, spot overrides, reference
values/times/sources/donors/approvals/fingerprints, and unresolved review reasons.
Derived curves are recomputed. Writes use a temporary file and atomic replacement
where supported, and reject unsupported or unreadable existing files. Saving one
method/quantity preserves the others. Trial and standard quantities remain
separate.

The shared API is `SpotFractionCalculator.calculate(inputs, selection, plan)`.
It is independent of Swing and available to the later export integration.
`SpotFractionData` loads batch input without images. `SpotFractionStore` reads and
writes calculation decisions independently of raw acquisition.

In Eclipse, run these JUnit 4 classes:

- `SpotFractionCalculatorTest`
- `SpotFractionStoreTest`
- `CalculateSpotFractionsPanelTest`
- `SpotSeriesProcessorTest`

Tests cover reference review, source changes, donor provenance, pre-consumed and
failed deposits, quiet/changing/internal/trailing gaps, raw immutability, negative
consumption, drift support and two-changing-spot cases, persistence, local settings,
and charts that distinguish estimates and display-only connections. The workspace
test also covers step navigation, raw chart picks, save/reload, discard/cancel,
failed saves, spot versus experiment occlusion settings, bin-independent X/rim
paths, batch stop, and saved-review navigation. Native Icy workspace/viewer
interaction and validation against biological recordings still need testing in
the application. The automated run does not open a camera viewer or click
through the live workspace.
