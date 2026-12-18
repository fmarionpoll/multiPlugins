# Analyzing spot-feeding experiments with multiSPOTS

This guide is for people who film flies feeding on small drops of dyed food and want a consumption measurement from the movie. It follows the plugin from the camera images to a reviewed fraction eaten for each drop, and to a total for each solution.

multiSPOTS is a plugin for [Icy](https://icy.bioimageanalysis.org/). In this assay each cage contains one or several spots: drops of a known solution, usually stained so the drop is visible. A camera photographs the plate for hours. As a fly eats a drop, the stained area shrinks and its color fades. A fly standing on the drop also hides it. multiSPOTS measures the stain that is still visible, then turns that curve into a fraction consumed.

You do not need to compile anything. Open Icy, start the **multiSPOTS** plugin, and work in the window it opens. The sections of that window are meant to be used from top to bottom.

## What you get out of one recording

For each spot, after review:

- a fraction consumed, from 0 to 1
- 0 means the drop was still intact
- 1 means the drop was fully eaten
- unknown where the images do not support a decision

For each group of spots that share a cage, a stimulus, and a concentration:

- the sum of those fractions, in **spot-equivalents**
- a sum of 3 means three drops fully eaten, or the same total spread across more drops
- the sum is not divided by the number of drops

The fraction is not a volume in microlitres. The spot table can store the volume you pipetted (`uL`). Multiply a spot-equivalent by that volume yourself when every drop in the group had the same volume.

The curves measured before this step are kept as well. They are the evidence: how strong the stain was at each time. They are not yet the consumption you analyze.

Fly position and sleep are a separate measurement. They are not required to measure how much of a drop was eaten.

## Before you open the plugin

Prepare one folder per plate (one camera, one recording). Put the frames of that movie in the folder. Name them so that alphabetical order is time order. Names such as `Frame_2018-08-09_14-05-00.jpg` do that. If the names do not sort in time, every later curve will be scrambled.

Keep a lab note of:

- strain, sex, age, and how many flies were loaded in each cage
- what was in each spot, and its concentration
- which cages were left empty
- the volume pipetted onto each spot, if you will convert spot-equivalents back to microlitres
- the color of the dye
- whether the lights went off during the recording

Cages with **N flies** = 0 can be left out of the export. Set that number from the note, not from memory after the movie has been measured.

## How the window is organized

The plugin window is a stack of panels. Open a panel by clicking its title bar. Inside each panel, tabs do one job.

| Panel | What you do there |
| --- | --- |
| **Browse** | Open the movies you want to analyze, and move from one plate to the next |
| **Experiment** | Strain, sex, stimuli, clock, and a correction if the whole plate drifted |
| **Define spots** | Draw the cages, find the drops, and record what each drop contains |
| **Measure: image filters** | Measure how much stain remains inside each circle |
| **Measure: color distance** | Measure pixels close to a dye color you pick |
| **Measure: intensity along lines** | Measure the drop along a line, a cross, or its rim |
| **Calculate spot fractions** | Turn those curves into a fraction consumed, and review the uncertain drops |
| **Detect flies** | Optional tracking of where the fly was |
| **Export** | Write Excel or CSV files for statistics |

The list at the top of **Browse** is the experiment you are working on. **<** and **>** step through the list. Anything you detect or save applies to the experiment shown there, unless a control says **ALL** or **all experiments**.

## A first analysis

Do the steps in this order. The fraction is calculated from the curves, and it is saved only when you click **3. Save**. If you measure a curve again, calculate the fraction again.

For a first plate, measure the image-filter signal and the vertical-line kymograph. Those two are the starting inputs of the fraction calculation. The color-distance, cross, and rim measurements are there when a drop is poorly captured by those two.

### 1. Open the recording

In **Browse**:

- **Open...** loads a recording you have already started.
- **Create...** starts from a folder of camera images. Pick any frame in that folder. The plugin takes the whole folder. It then asks for the results folder. Accept `results` unless you already use another name.
- **Search...** finds experiment folders already on disk and adds them to the list.

**Close** closes every open experiment and clears the list. Use it when you want a clean start. It does not delete files.

**Filter** keeps plates that match a strain, sex, stimulus, or concentration. **Edit** can change those descriptors on many plates at once. Leave both off while you learn one recording.

### 2. Describe the plate

Open **Experiment > Infos**. The fields are stored with the experiment and copied into every export.

| Field | Meaning |
| --- | --- |
| **Expmt** | The experiment or series name, shared by the plates that belong together |
| **Exp_ID** | This plate |
| **Strain**, **Sex** | The animals |
| **Stim1**, **Conc1** | One solution offered on the plate |
| **Stim2**, **Conc2** | The other solution, when the plate is a choice |

The lists remember values you have typed before. You can also type a new one. **Get previous** copies the descriptors from the previous plate in the list, which is useful when only the plate identifier changes. Click **Save...**.

These two stimuli describe the plate. The stimulus of each drop is set later, on the spot itself. A cage can contain more than two drops, and more than two solutions. The spot table is the one the fraction groups use.

**Experiment > Intervals** shows the time between frames. That interval is the clock of the analysis.

**Experiment > Correct drift** is for a plate that slid during the movie. Correct it before finding the spots. A circle that stays fixed while the drop walks out of it will be read as the drop disappearing.

**Experiment > Options** chooses what is drawn, and what opens with the experiment. **spots** and **cages** should stay on while you check the geometry. Leave **spot charts** off until the first measurement exists, or the plugin will open empty charts.

### 3. Draw the cages

Open **Define spots > Cages**.

1. Click **(1) Create frame over all cages**. A polygon appears. Drag its corners until it surrounds every cage on the plate, with a small margin.
2. Set **cols** and **rows** to the plate you used. The boxes start at 6 columns by 8 rows.
3. Click **(2) Grid**. A regular grid appears inside the frame.
4. Set **pixels spacing** to the wall thickness between cages, then click **(3) Create cages**.

Look at the image. Each rectangle should sit on one cage. If the grid is shifted, move the frame and create the cages again. Creating them again replaces the previous cages.

### 4. Find the drops

Open **Define spots > Detect blobs**.

The dye has to be brighter, or darker, than the floor of the cage on the chosen view of the image. **Filter** selects that view. The starting choice is **RGB_DIFFS**, with **threshold >**. Click **View** and turn on **overlay**. The overlay should cover the drops and little else. Raise the threshold if the floor is included. Lower it if a pale drop disappears.

**all cages** searches the whole plate. **selected cages** searches only the cages you have selected. Start with one cage.

Click the detect button. Blobs appear on the drops. Then set:

- **pixels**, the diameter of the circle that will be stored for each drop
- **max n spots / cage**, so a dirty floor cannot create a crowd of false drops

Click **Convert to spots**. Each accepted blob becomes a circle of that diameter, centered on the blob.

Open **Define spots > Edit** and correct the geometry:

- Drag a circle in the image until it covers the drop and a small margin of floor.
- **Delete spots** removes false drops.
- **Duplicate spot** adds a drop the detector missed. Move the copy onto that drop.
- **Contract rois** and **Dilate rois** change every selected circle by one step.
- **Clean up spot names** renumbers the spots after deletions. **Clean up names (keep cage)** does the same without changing which cage a spot belongs to.
- **Check spot centering...** proposes a shift when the circle is not on the drop across the movie. Inspect the proposal, check the shifts you accept, then **Apply checked shifts**.

A circle that contains a lot of floor makes the stain look weaker. A circle that clips the drop makes a full drop look partly eaten. Check several cages at the start of the movie and again near the end.

### 5. Record what each cage and each drop contains

Open **Define spots > Infos**.

**Edit cages infos...** is one row per cage:

| Column | What to enter |
| --- | --- |
| **N flies** | The number loaded. Use 0 for an empty cage |
| **Strain**, **Sex**, **Age** | The animals in that cage |
| **Comment** | Anything you would otherwise keep only in the lab book |
| **Fly?** | Whether a fly was present |

**Cage to all** copies the selected cage onto the other cages. **Cell to all** copies only the selected cell. Use these when a plate is uniform, then fix the cages that differ.

**Edit spots infos...** is one row per drop:

| Column | What to enter |
| --- | --- |
| **IDCage** | The cage this drop belongs to |
| **Stimulus**, **Concentration** | What was pipetted. Spots with the same three values (cage, stimulus, concentration) are added together later |
| **uL** | The volume you pipetted, if you want it stored with the drop |
| **Row**, **Col**, **Pos** | Where the drop sits in the cage |

The plate-level **Stim1** and **Stim2** do not replace this table. Two drops of the same solution in one cage stay two spots. They become one group only at the fraction step, and the group total counts both.

Open **Define spots > Load/Save** and click **Save...**.

### 6. Measure the stain inside each circle

Open **Measure: image filters > Threshold**.

This measurement asks, at every frame, how much of the circle still looks like stain. The result is a signal in grey values. A full drop gives a high signal. An eaten drop falls. The signal is not microlitres.

Set **Spots filter** while **View** and **overlay** are on. The starting choice is **RGB_DIFFS** and **threshold >**. The overlay should fill the stained drop and stay off the floor. The threshold starts at 35 on a scale of 0 to 255.

Set **Flies filter** the same way, on a view where the fly is dark or bright against the cage. The starting choice is **B_RGB** and **threshold <**. **Fly mask ≥ % ROI (sumNoFly)** is the share of the circle the fly may cover before that frame is set aside. It starts at 8%. A fly covering the drop is not consumption. Those frames are removed from the fly-excluded curve.

Leave **ALL (current to last)** off until one plate looks right. Click **Detect**.

Three curves are stored for each spot:

| Name in the charts | What it is |
| --- | --- |
| **Normalized grey signal** | The stain inside the circle, including frames where a fly may be standing on it |
| **Normalized grey signal (fly pixels excluded)** | The same measurement with the fly removed. This is the curve to trust |
| **Normalized grey signal (median-smoothed)** | The fly-excluded curve after a short smoothing |

Open **Measure: image filters > Charts**, choose the fly-excluded signal, and click the display button. A believable drop starts high and falls when it is eaten. It stays high when it is refused. Frames in which the fly sat on the drop are gaps in the fly-excluded curve, not a fall to zero.

Open **Measure: image filters > Night / clean** when the lights went off. A black frame would otherwise look like the drop vanished. **Detect black zones from images** finds those stretches. **Clean spot measures** removes them from the curves. **Area monitored** shows the part of the image used to decide that a frame is black.

Open **Measure: image filters > Load/Save** and click **Save...**.

### 7. Measure the drop along a vertical line

Open **Measure: intensity along lines > Kymo**.

A kymograph here is a time image of a vertical line drawn through each drop. Time runs horizontally. Position along the line runs vertically. A blue or cyan drop is a band in that image. The band gets thinner as the drop is eaten. The fly is a dark row crossing the band.

Click **Build kymographs**. In the window that opens:

- **all** uses the whole movie. **from / to** limits the build to a time range.
- **analysis interval** is the time step of the kymograph. Keep it at the camera interval unless you have a reason to skip frames.
- **area around ROIs** adds a margin around the line.
- Click **Start**. **ALL series (current to last)** builds every plate from the current one onward. Leave it off for the first plate.

Then click **Measure**. In that window, **Metric** and its threshold decide which pixels of the line count as stain. Click **View** and **metric (red)** and check that the red mark sits on the dye. **Insect filter (exclude)** drops the rows that are the fly rather than the drop. Leave it on. Click **Measure raw**.

This stores the observed height of the stain and a color integral, together with a note of the frames the fly covered. It does not yet divide by a baseline. That division is part of the fraction, in the next step.

Open **Measure: intensity along lines > Charts** to see the raw curves, then **Load/Save** to write the kymograph TIFF files.

### 8. Other ways to measure the same drop

Use these when the two measurements above miss the drop you care about. Each one is stored separately. Running it again replaces that method only.

**Measure: color distance > Color detect** counts pixels close to a color you pick. Click **Edit colors…**, pick a pixel in the dye, and set the distance. **View** and **overlay** should cover the drop. **Sample bg (outside ROIs)** records the floor so it can be kept out of the count. A second color can be excluded, which is useful when a reflection has nearly the same color as the dye. The charts then show the selected pixel count and a grey signal with the fly-occupied frames omitted.

**Measure: intensity along lines > Cross** measures an X drawn through the drop on the camera frames. The floor is taken from the tips of the X, outside the circle. **Insect filter (exclude)** leaves out frames dominated by the fly.

**Measure: intensity along lines > Rim** follows the outline of the deposit rather than a line through its middle. **Detect rims (current)** finds that outline. **Show rims** draws it: blue is the dye outline and can be edited, green is the floor outside it. This is the measurement to try when the drop is a ring, or when a line through the center misses the stain.

A primary curve can be added to the fraction calculation only after it has been measured and saved.

### 9. Turn the curves into a fraction consumed

Open **Calculate spot fractions** and click **Calculate / review spot consumption**.

The calculation reads the curves. It does not change them, and it does not save anything until you click **3. Save**.

1. Leave the default inputs selected: the image-filter signal and the blue-deposit kymograph. Add another measurement only after you have looked at it and decided it sees the drop. A second list chooses what is drawn while you review. Displaying a curve does not make it part of the calculation.
2. The thresholds start at **Intact ≥ 80%** of the early reference, **Empty ≤ 12%**, and **3** confirmations. A drop still near its own early signal is called intact. A drop that stays near the floor is called empty. **How fractions are determined** explains the rule in the window. These defaults classify intact and empty. A half-eaten drop is not given a calibrated 0.5.
3. Click **1. Calculate**. The summary counts the spots, and how many need a decision.
4. Set the review list to **Required**. Those are the drops the images did not settle: the two measurements disagree, the drop was hidden at the end, the signal stayed between intact and empty, or the beginning has no usable reference. **Optional** is worth a look. **All spots** shows everything.
5. Select a spot and click **2. Review selected**. The window shows the source curves, a zoomable strip of the kymograph, and the proposed fraction. Clicking a time moves the camera to that frame.
6. Choose a decision and click **Apply review decision**:

| Decision | Use it when |
| --- | --- |
| **Accept supported proposal** | The proposed intact or empty call matches what you see |
| **No consumption throughout** | The drop is still there at the end |
| **Zero before this frame, then fully consumed** | You can point to the frame after which the drop is gone. The frame number starts at 0 |
| **Set plateau level manually** | A remnant stayed, and you want to enter the fraction consumed yourself |
| **Zero before this frame, then plateau** | The drop was intact, then held a level you set |
| **Exclude failed deposit** | The drop was never a valid spot: missed the agar, spread into the wall, or was otherwise not a feeding source |
| **Keep unresolved values unknown** | You cannot tell. The spot stays out of the completed total |

**Reason (optional)** can stay empty. For a decision that names a frame, the plugin records that frame. Several spots can take **No consumption throughout** together.

7. Click **3. Save**. The file is `results/SpotsSecondaryMeasurements.csv`. Saving with unresolved spots asks you to confirm that those quantities remain unknown. Unknown is kept unknown. It is not turned into zero.

**Preview review workload** shows how many spots will need a decision before you start. **Manual edit** is for drawing the fraction in intervals yourself. Those edits are written when you click **3. Save** in the calculation window.

Changing the curves, the selected inputs, or the thresholds invalidates the review. Calculate again, then save again. Closing the window with unsaved decisions asks whether to save them.

### 10. Read the fraction before you export it

In the measurement charts, the measure list gains **Fractions** and **Aggregated** after a calculation has been saved.

**Fractions** is one spot. The line is 0 while the drop is intact and 1 after it has been eaten. A gap means the quantity is unknown there, or the fly hid the drop and no neighboring evidence could bridge it. A gap is not a zero.

**Aggregated** is the group total, in spot-equivalents. It is available for the whole experiment and for one cage. The chart shows three related lines: the complete sum, which exists only when every drop in the group has a value; the supported subtotal, which adds the drops that are known; and the bounds around what the unknown drops could still add. Use the complete sum when it exists. Use the subtotal, and say that it is a subtotal, when some drops are unknown.

A group is defined by cage, stimulus, and concentration. Two cages with the same solution are two groups. Two solutions in one cage are two groups, which is the comparison you want for a choice.

### 11. Export

Open **Export > Common options**.

- **all experiments** writes every plate currently in the browse list. Uncheck it to export only the plate on screen.
- **analysis interval** is the time step of the exported table. An interval close to the camera interval keeps one row per frame. A coarser interval resamples the curves. The plugin does not invent samples finer than the movie.
- **all**, or **from / to**, chooses the time range.
- **wide matrix (Excel)** is the default. One row is one spot or one group, and time runs across the columns.
- **normalized (CSV tables)** writes a folder of tables with one row per observation. This is the form to use in R or Python. The folder name starts with the date and time of the export.

**Export > Spots** writes the primary curves, the grey signals and the line measurements. **(max-t)/max** rescales each curve to the loss from its own maximum: 0 at the strongest signal, rising as the signal falls. That scaling uses whatever the maximum happened to be, including a frame the fly distorted. Prefer the saved fraction for the amount eaten. **discard cages with no fly** drops cages whose **N flies** is 0. **Include saved aggregates (CSV)** adds the group totals to the same CSV package.

**Export > Aggregated spots** is the export of the reviewed calculation.

| Option | What it writes |
| --- | --- |
| **fractions** | One fraction series per spot |
| **aggregates** | The group totals in spot-equivalents |
| **keep fraction gaps** | Leaves interpolated cells blank, so a gap stays visible |
| **discard cages with no fly** | Drops cages with **N flies** = 0 |

Click **save** only after **3. Save** in the calculation window. The export reads the saved file.

In the CSV package, open these first:

| File | One row is |
| --- | --- |
| `measure_spot_raw.csv` | One spot at one time: the fraction consumed |
| `measure_spotgroup_raw.csv` | One group at one time: the sum in spot-equivalents, with the bounds and the count of unresolved drops |
| `measure_spotgroup_pi_raw.csv` | The preference index of a cage that has exactly two groups |
| `idexpt.csv`, `idcage.csv`, `idspot.csv`, `idspotgroup.csv` | The descriptors, so strain, sex, stimulus, concentration, and fly count can be joined back on |

Times are minutes from the start of the analysis. A blank fraction is an unknown sample. Filling it with zero would say the drop was intact.

For a cage with exactly two groups, the preference index is (group A − group B) / (group A + group B), using the group sums. The sign depends on which group the file places first. Read the stimulus columns before interpreting the sign. The index is a preference when the two groups are different solutions. When they are the same solution, use the sums and ignore the index.

## Checks before you trust a plate

Go through these on the first plate of a series, and again whenever the dye, the lighting, or the plate geometry changes.

1. Every cage rectangle sits on a cage, and every circle sits on a drop at the beginning and at the end of the movie.
2. **Stimulus**, **Concentration**, and **IDCage** are filled for every spot you intend to analyze. A blank stimulus becomes its own group.
3. **N flies** is 0 only for cages that were really empty.
4. On the image-filter overlay, the stain is selected and the floor is not.
5. On the fly-excluded chart, a refused drop stays high and an eaten drop falls. A fly sitting on a drop makes a gap, not a crash to zero.
6. On the kymograph, the stain is a band, and the red metric sits on that band.
7. **Required** review is empty, or each remaining spot has a decision you can defend from the frame it points to.
8. The aggregate of a group that you know was untouched stays near 0. The aggregate of a group you saw disappear rises toward the number of drops in that group.
9. You saved the spots, the primary curves, and the fraction file after the last edit.

## When a curve looks wrong

| What you see | What is usually going on | What to do |
| --- | --- | --- |
| The signal falls in every cage at the same moment, including cages with no fly | The lights went off, or the camera exposure changed | Run **Night / clean**. If the whole plate shifted, use **Correct drift** and measure again |
| The signal crashes for one or two frames and recovers | A fly stood on the drop | Use the fly-excluded curve. If those frames remain, raise **Fly mask ≥ % ROI** only after looking at the overlay |
| A full drop starts far below the others | The circle contains mostly floor, the threshold misses the dye, or the drop was already pale at frame 0 | Move or resize the circle. Adjust the threshold with **View** on. A drop that was finished before the first frame can be marked consumed from frame 0 |
| The drop is gone on the image and the curve stays high | The threshold is counting the floor, a reflection, or a fecal spot | Raise the threshold or change the filter. **Compensate (poop deposit)** on the filter **Edit** tab is for a mark left on an eaten spot |
| The kymograph band is the fly, not the dye | The insect filter is off, or its threshold treats the fly as stain | Turn **Insect filter (exclude)** on and check the magenta overlay |
| The fraction stays unknown for a drop you can see | The two inputs disagree, or the end of the movie hides the drop | Review it. Accept a proposal, mark it intact, or mark the frame at which it was gone |
| An aggregate is lower than the number of eaten drops you counted | Some drops in the group are unknown, so the complete sum is withheld | Read the supported subtotal and the unresolved count. Review the missing drops, or report the subtotal as a subtotal |
| Two solutions were added into one total | Their stimulus or concentration strings differ by a space, a comma, or a capital letter | Make the strings identical in **Edit spots infos...**, then calculate again |
| The preference index has the opposite sign from the choice you saw | The file orders the two groups the other way | Read the stimulus of each group in `idspotgroup.csv` and reverse the sign in the analysis, or swap the labels and export again |

After any change to a circle, a threshold, or a kymograph, measure that method again, calculate the fractions again, and export again. Files already on disk keep the previous numbers.

## Optional: where the flies were

Feeding fractions do not require this. The image-filter and kymograph steps already have their own fly masks. Use **Detect flies** when the question is about position, movement, or sleep.

1. **Background** builds an image of the cage with the flies removed.
2. **Detect (option 1)** finds flies by a threshold on the camera image. **Detect (option 2)** finds them against the background. **View** shows the detection before you run the whole movie.
3. **Edit** corrects frames the detector missed.
4. **Graphs** can show position, distance, alive, and sleep.
5. Save from **Load/Save**.

The distance and sleep results are in the units set for the cage. They do not change the fraction consumed.

## A practical order for a series

Once one plate is convincing:

1. Put the whole series in the browse list.
2. Check **N flies**, stimulus, and concentration for every plate. **Filter** and **Edit** in **Browse** avoid opening each plate for a one-field change.
3. Find the spots on each plate and look at the circles. A series acquired with the same geometry can reuse the spacing and the diameter. It still needs its own circles if the plate was not in the same place in the image.
4. Run the image-filter measurement, then the kymograph measurement, with **ALL** only after the thresholds are the ones you kept.
5. Calculate the fractions. Review every **Required** spot. Save.
6. Export **Aggregated spots** for **all experiments**, in the layout you will analyze.

Keep the results folder with the movie. The CSV next to the images is what lets you reopen the plate and obtain the same fractions.
