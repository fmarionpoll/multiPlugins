# Check spot centering

Open Define spots > Edit. Select one or several spot ellipses, or clear the
selection for all visible, editable spot ellipses. Pre-consumed spots are skipped.
Choose a mode and click **Check spot centering...**.

You can change graph selections and use the rest of multiSPOTS during
analysis and review. The review keeps the spot selection from the start
of the check. Selecting a review row updates open **Single spot measure**
windows for that experiment, keeping each selected measurement. Click the
same row again to update a chart opened later. Cage and experiment views
stay unchanged. Closing the progress window cancels analysis. Closing the
review discards unchecked and checked proposals without moving any spots.
If the camera or checked spot definitions have changed, rerun the check
before applying shifts.

- **Current image** uses the camera viewer's T. Pick an unobstructed image
  with the original deposit visible. A late crescent may give a biased center.
- **Whole recording** reads each valid camera frame once during analysis. The graph shows the
  centroid offset from the existing ellipse in pixels. Positive X is right and
  positive Y is down. T starts at zero. The purple trace shows the selected
  blue area in pixels. Below 40 pixels the centroid disappears but the area
  remains visible, including zero. A gap in both traces indicates an unreliable
  image (dark obstruction, clipped deposit or unavailable search window).
  A zero means no matching blue pixels were detected. It does not by itself
  establish consumption.

## Optical measurements

Use **Show regions** to toggle the blue footprint and the green background
ring in both previews. Both show the same measurement regions. Saved AlongT
translations move both regions. A proposed move does not change the curves.
Current image mode uses the displayed image as its only reference.

Whole recording uses the first seven accepted original centroids within
the first 30 frames. At least four are required (or all frames for shorter
recordings). Pixels present in a strict majority form the optical footprint,
which needs at least 20 pixels. This opening reference is independent of
the later mask used to track the centroid. All its pixels continue to
contribute even after fading or reappearance of colour.

The green ring covers candidate pixels more than two and at most six pixels
from the footprint. It can extend beyond the ellipse within the preview.
Each frame excludes pixels with blue below 50, channel range above 30 or
G + B - 2R above 30. The background is the average of eight angular sector
medians per channel, giving each direction equal weight. Fewer than 50
remaining pixels, fewer than three in any sector or an unreliable original
observation leave gaps.

Subtract the background from the mean footprint RGB to obtain a contrast
vector. Its opening reference is the per-channel median across qualifying
opening observations. Grey compares the mean of the three contrasts with
the opening mean. RGB projects the current vector onto the reference and
divides by its squared length. Both are signed percentages. A reference
mean magnitude or vector length below one intensity unit disables that curve.
Values can go below zero or above 100%. The curves include material covering
the footprint and are optical measurements only. They are calculated during
preview, with no change to saved measurements or consumption fractions.

## Additional material in whole recordings

The pink overlay marks the largest qualifying additional deposit in the
search window. Its visible area and Y offset are pink and its X offset is
teal. The original area stays purple. The 40-pixel minimum for a centroid
applies to each trace separately. A clipped additional deposit can appear
with only its visible pixels measured. Additional material never contributes
to the original centering scores, shift or usable count.

After at least three usable original centroids, three reliable observations
of zero original area confirm disappearance. Obstructions pause the count
and any nonzero remnant resets it. The plot reports the confirmation frame.
Once confirmed, a component of at least 40 pixels overlapping the original
footprint (or ellipse before a footprint exists) is shown as additional
even at the same position. The original trace stays at zero on clear frames.

While the original is still present, the tracker can also show a separate
component after the footprint has stabilized. For a component of at least
40 pixels mostly outside the footprint, it highlights the outside portion
if more than half of those pixels were never blue in unobstructed frames
through T = 60. After loss the same novelty check can identify a completely
external component. These are candidate deposits. The display cannot
establish their biological origin or exclude movement during an obstruction.
It does not change the consumption calculation.

## Which pixels contribute

The search square extends beyond the ellipse to find miscentered deposits.
The detector groups horizontally, vertically and diagonally touching blue
pixels. Initially it chooses the group with the most pixels inside the ellipse,
including the group's extension outside. Groups with fewer than ten pixels
inside must have at least half their area inside. Only the selected pixels
contribute to the centroid, ROI and strip scores and search-border check.
More than three selected pixels on the search border invalidate the frame.

After T = 60 the tracker looks for a stable footprint using up to the last
seven accepted observations. It requires at least four observations and
at least 20 pixels present in a strict majority. Until that succeeds it
continues using the ellipse. Once established, the footprint stays fixed.
Fragments with at least half their area in the footprint count in full.
For other groups only pixels overlapping the footprint count. This limits
the effect of new flecks but cannot separate material deposited directly
on the original spot. Late camera movement can also reduce the measured area.

Each spot opens at the analyzed image or, for a whole recording, the usable
image with the lowest base ellipse coverage or strip score. Use the horizontal
scrollbar to compare the current and proposed ellipses at the same T.
The gray line marks the displayed frame. The green line marks an AlongT
transition. Click **Shift T** to jump there and step back one frame to check
the change. The graph shows the centroid relative to the base ellipse.
**Initial frame** returns
to the image first shown for this spot. Browsing leaves the scores, proposed
shift and checked spots unchanged.

The table shows the fifth percentile followed by the minimum in parentheses,
before and after correction. The two minima can come from different images.
The percentile uses the sorted sample at zero-based index floor(N/20).
ROI is the fraction of selected
blue pixels inside the ellipse. Strip compares the seven-pixel vertical band
with the strongest seven adjacent columns in the search window. This preview
assumes a kymograph disk radius of three pixels.

## Initial motion and AlongT

Whole recording compares the opening seven frames with the last seven of
an initial window ending at T = min(60, floor(frame count / 3)). With fewer
than 42 frames the analysis uses the opening position. Even when reviewing
one spot, the other camera spots supply motion evidence. A contributing
spot needs four usable observations in each window. At least five spots
and a quarter of the group must contribute.

The algorithm subtracts each spot's opening median and takes the median
displacement across spots at each frame. It looks for a displacement of at
least two pixels and a final run of at least seven supported observations
within one pixel of the settled position. A supported frame has at least
half the contributing spots visible. The start of that run is the transition.

The first seven usable observations from the transition determine each
spot's target. Without a confirmed transition the opening samples are used.
At least four must agree within 1.5 pixels. The first must arrive within seven
frames and the detected area must stay within 20% of its initial value in this
sample. For automatic AlongT the spot must also have moved at least two
pixels and agree with the group displacement within 2.5 pixels.

An AlongT proposal leaves the base ellipse in place until the transition,
then uses a single translated ellipse for the rest of the recording. It
does not follow subsequent shrinkage or feeding. A fixed proposal moves
the ellipse throughout the recording. The automatic range is 2 to 8 pixels.
The target is 98% ROI coverage and 85% strip score. A lower fifth percentile
on either measure sends the proposal to manual review. So does losing over
2 percentage points of ROI coverage or 5 points of strip score on more than
5% of usable frames. Check minima for individual exceptions.

## Review and save

Select **Proposed shifts only** to hide rows with no available move.
A dash means there is no eligible correction. **Manual** identifies a
bounded alternative that failed an automatic check. Inspect both previews
and the assessment before checking it individually. Inspect rings, debris,
fly shadows and humid deposits carefully. Compare the
ellipses and click the checkbox or use **Check selected spot**.
**Check all proposed shifts** selects only automatic proposals. You can
then uncheck individual spots in Apply or use **Uncheck selected spot**.
**Uncheck proposals** also leaves manual choices alone. The count includes
checked manual rows even when they are hidden by the filter.
**Apply checked shifts** becomes available when at least one spot is checked.
Only checked shifts are applied after confirmation. Replacing an existing
AlongT requires individual review. The camera viewer moves the editable
ellipse at the transition and restores the opening position when you go
back. Its name, color and selection stay with it. Dragging or resizing in
either phase edits the common base ellipse and preserves the relative shift.
Saving at any frame stores the opening geometry and the shift separately.
The centering preview, filter and color masks, cross-line sampling
and cage kymograph use the frame-specific translation. Separately traced
physical rims stay in their original image coordinates.

Use the existing Save control to persist accepted edits. The optional final
field in SpotsDescription.csv is T:start:dx:dy. The start is relative to the
first valid camera frame. Recheck centering if that first frame changes.
Recalculate affected
primary measurements, kymographs and fractions before interpreting them.
Previously saved results are not recalculated by this dialog.
