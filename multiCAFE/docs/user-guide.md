# Analyzing CAFE experiments with multiCAFE

This guide is for people who run capillary-feeder (CAFE) experiments and want to turn the time-lapse into feeding measurements. It follows the plugin from the camera images to exported volumes, feeding bouts, and preference indexes.

multiCAFE is a plugin for [Icy](https://icy.bioimageanalysis.org/). In a CAFE assay, flies are held in cages and can drink from glass capillaries filled with a known volume of solution. A camera photographs the row of capillaries for hours. As a fly drinks, the meniscus (the air–liquid boundary) moves. Liquid also disappears by evaporation, including in cages that contain no fly. multiCAFE measures that movement, converts it to microlitres, and uses the empty cages to separate drinking from evaporation.

You do not need to compile anything. Open Icy, start the **MultiCAFE** plugin, and work in the window it opens. The sections of that window are meant to be used from top to bottom.

Pictures of one real analysis are in the [illustrated guide](illustrated-guide.html).

## What you get out of one recording

For each capillary:

- the position of the meniscus through time
- that position converted to microlitres, relative to the start of the movie
- the same curve after subtraction of evaporation
- optional marks for individual feeding bouts (gulps)

For each cage, when the cage has a left and a right capillary:

- the sum of the two sides
- a preference index, (left − right) / (left + right)

Fly position, distance to the food, and sleep are a separate measurement. They are not required to measure how much was drunk.

## Before you open the plugin

Prepare one folder per box (one camera, one recording). Put the frames of that movie in the folder. Name them so that alphabetical order is time order. Names such as `Frame_2018-08-09_14-05-00.jpg` do that. If the names do not sort in time, every later curve will be scrambled.

Keep a lab note of:

- strain, sex, and how many flies were loaded in each cage
- what was in the left capillary and what was in the right capillary, with concentrations
- which cages were left empty, to measure evaporation
- the nominal volume of the capillaries (the plugin assumes 5 µL until you change it)
- whether the lights went off during the recording

Empty cages are part of the measurement, not a spare. Evaporation is estimated only from capillaries whose fly count is 0. If those cages actually contained a fly, or if a real empty cage is labelled as occupied, the consumption of every cage in that box will be shifted.

## How the window is organized

The plugin window is a stack of panels. Open a panel by clicking its title bar. Inside each panel, tabs do one job.

| Panel | What you do there |
| --- | --- |
| **Browse** | Open the movies you want to analyze, and move from one box to the next |
| **Experiment** | Strain, sex, stimuli, clock, and a correction if the whole box drifted |
| **Capillaries** | Where each capillary is, what it contains, and how many pixels equal its volume |
| **Kymographs** | Build the time image used to follow the meniscus |
| **Capillary levels** | Find the meniscus, mark gulps, draw the curves, save the measurements |
| **Fly positions** | Optional tracking of where the fly was |
| **Export** | Write Excel or CSV files for statistics |

The list at the top of **Browse** is the experiment you are working on. **<** and **>** step through the list. Anything you detect or save applies to the experiment shown there, unless a control says **ALL** or **all experiments**.

## A first analysis

Do the steps in this order. Save at the end of each step. Measuring the meniscus again clears the gulp marks for the capillaries you remeasure, so detect gulps only after the level looks right.

### 1. Open the recording

In **Browse**:

- **Open...** loads a recording you have already started.
- **Create...** starts from a folder of camera images. Pick any frame in that folder. The plugin takes the whole folder. It then asks for the results folder. Accept `results` unless you already use another name.
- **Search...** finds experiment folders already on disk and adds them to the list.

**Close** closes every open experiment and clears the list. Use it when you want a clean start. It does not delete files.

**Filter** keeps boxes that match a strain, sex, stimulus, or concentration. **Edit** can change those descriptors on many boxes at once. Leave both off while you learn one recording.

### 2. Describe the box

Open **Experiment > Infos**. The fields are stored with the experiment and copied into every export.

| Field | Meaning |
| --- | --- |
| **Expmt** | The experiment or series name, shared by the boxes that belong together |
| **Exp_ID** | This box |
| **Strain**, **Sex** | The animals |
| **Stim1**, **Conc1** | One of the two solutions offered in a choice |
| **Stim2**, **Conc2** | The other solution |

The lists remember values you have typed before. You can also type a new one. **Get previous** copies the descriptors from the previous box in the list, which is useful when only the box identifier changes. Click **Save...**.

**Experiment > Intervals** shows the time between frames. That interval is the clock of the analysis. Gulps are detected on one sample per frame, so leave the kymograph at the camera interval (downsample ×1 in the next build step) if you want feeding bouts.

**Experiment > Options** chooses what is drawn on the image. Useful colors while you check a result:

- green lines: capillaries
- light blue: capillary tips
- fuchsia: cages
- green overlay on a kymograph: meniscus and bottom of the liquid column
- yellow: the frame-to-frame change of the meniscus
- red: gulps

### 3. Mark the capillaries

Open **Capillaries > Create caps**.

The usual layout is **10** cages, **2** capillaries, **1** fly. That is a row of ten two-choice cages. Click **(1) Display frame**. A polygon appears over the image. Drag its corners until the polygon covers the whole row of capillaries, from the first tip to the last, with a little margin. Then click **(2) Generate capillaries from edited frame**.

The plugin lays two lines on each cage. For the **10** layout it sets **N flies** to 0 on the first cage and the last cage, and to the number you chose on the cages in between. Those two empty cages are the evaporation controls. If your empty cages are elsewhere, change **N flies** in the table described below. Generating again replaces the capillaries, so do this before you have spent time editing them.

**4+(2)** is the other ready-made grouping: an empty cage at each end, and four capillaries in each experimental cage. After generation, check the cage numbers in the table before you trust them.

Open **Capillaries > Adjust** if the lines sit a little off the glass. **Align** shifts them. **+** and **−** lengthen or shorten them. The line should run along the capillary, through the liquid column you want to measure.

Open **Capillaries > Infos** and set the scale:

- **Volume (µl)** is the nominal fill of the capillary. The spinner starts at 5.
- **length (px)** is how many image pixels that full length occupies.

Microlitres are computed as

volume lost (µL) = drop of the meniscus (pixels) × volume / length in pixels.

A wrong volume or a wrong length scales every microlitre number in the box. The shape of the curve, and a preference index, are ratios, so they move less. **Measure cap 0** reads the pixel length of the first capillary. **Set all capillaries** gives that length to every capillary. **Auto-measure lengths...** measures each capillary inside its own line. Use **Show measured limits** to see what was measured. If the capillaries are the same and the image scale is even, one shared length is enough.

Click **Edit capillaries infos...**. The table is where the biology of each capillary is stored:

| Column | What to check |
| --- | --- |
| **Cage** | Which cage this capillary belongs to |
| **Side** | Left or right. Preference uses this |
| **N flies** | 0 only for real empty controls |
| **Volume**, **length_px** | The scale for this capillary |
| **Stimulus**, **Concentration** | What was loaded in this capillary |

The experiment fields in **Infos** describe the box. This table describes each capillary. They should agree. A two-choice cage has two different stimuli. A no-choice cage has the same stimulus on both sides, and its preference index is then not a preference.

Open **Capillaries > Load/Save** and click **Save normal CSV**.

### 4. Build the kymographs

A kymograph is one image per capillary. The horizontal axis is time. The vertical axis is position along the capillary. The meniscus becomes a line across that image. A drink is a step in that line. Evaporation is a slow drift. This is the image on which the level is measured.

Open **Kymographs > Build kymos**.

- Leave **downsample** at **×1** if you will detect gulps. A coarser kymograph is fine for a quick look at the level, and gulp detection will skip it.
- **all** uses the whole movie. **from / to** limits the analysis to a time range, for example after the flies have settled.
- **ALL series (current to last)** builds every experiment from the current one to the end of the list. Leave it off until one box looks right.
- Click **Start**. **STOP** interrupts it.

The kymographs are written as TIFF files under the results folder, in a subfolder named from the camera interval (`bin_` followed by the interval in seconds). Open **Kymographs > Intervals** and use **<** and **>** to look through them. You should see a stable edge for the meniscus. Tape, reflections, and the end of the capillary often make extra horizontal lines. Those are the usual places where automatic detection jumps.

If the whole cage moved during the movie, correct that on the camera images first: **Experiment > Correct drift**. If one kymograph still jumps up and down because the camera vibrated, open **Kymographs > Adjust**, track a fixed edge, preview the alignment, and apply it. Then use **Kymographs > Load/Save > Save...** to write the TIFF. Measure the level only after that save.

### 5. Measure the meniscus

Open **Capillary levels > Levels**.

**Method** has two choices:

- **Independent columns** looks at each time point on its own. This is the usual starting point.
- **Track across time** follows the edge from one frame to the next, and is useful when the edge is faint but continuous. It limits how far the meniscus may move up or down between frames.

**Image** chooses which view of the kymograph is thresholded. The starting choice is **RGB_DIFFS**. **Threshold** sets how strong an edge must be. Click **View** and look at the kymograph: the meniscus should be the edge that the detection will follow, not a tape line or a reflection. Try another image transform if the meniscus is the weak edge and something else is the strong one.

**Detect bottom level** follows the lower end of the liquid column as well as the meniscus. Leave it on. A bottom that drifts for a long time is worth a look in **Capillary levels > Bottom**, using **Review bottom drift…**. A drifting bottom changes the length of the liquid column even when the fly did not drink.

Leave **Smooth detected curve** off if you want gulps. Smoothing removes short steps, and short steps are the drinks.

**Left** and **Right** choose the sides to measure. The range control runs the current experiment, or the current experiment through the last one in the list. Start with one capillary. When the green line sits on the meniscus for the whole kymograph, run the rest.

Click the detect button. When it finishes, open **Capillary levels > Load/Save** and click **Save**.

Two optional repairs, used only when you can see the problem:

- **Clean gaps** drops stretches where the image went black, typically lights off. A dark frame would otherwise be read as a jump of the meniscus. **Detect black zones from images** finds those stretches. **Clean capillary measures** removes them from the curves.
- **Edit** can cut a bad stretch, crop the start, or add a gulp by hand. **Validate changes** writes the edit into the measurement. **Restore** puts back the curve from before the edit.
- **Adjust** shifts, crops, or rescales a curve so that it sits on the kymograph again.
- **Refine existing meniscus...** is a second pass, with a preview, for a meniscus that is already roughly right.

**Levels (direct)** measures the meniscus on the camera frames themselves, without a kymograph. Use it when you specifically want that route. The kymograph route above is the one this guide follows, and it is the one gulp detection uses.

### 6. Read the level before you call it consumption

Open **Capillary levels > Graphs**. Choose a measure, then **Display results**.

| Choice in the list | What the curve is |
| --- | --- |
| **topraw** | Meniscus, in microlitres, relative to the first frame. Evaporation and drinking are still added together |
| **toplevel** | The same curve after subtraction of the empty-cage reference. This is the consumption estimate |
| **bottomlevel** | Lower end of the liquid column |
| **SUM** | Left plus right consumption of a cage, from the evaporation-corrected levels |
| **PI** | Preference index (left − right) / (left + right) |
| **temp_change** | How much the meniscus moved from one frame to the next |

Next to the measure, the evaporation menu chooses how the empty-cage reference is built:

- **evap: exponential model** is the default. The plugin averages the capillaries with **N flies** = 0, fits a smooth saturating curve to that average, and subtracts the fitted curve. If the fit fails, it subtracts the average itself.
- **evap: mean of no-fly** subtracts that average directly, with no fit.

Both versions are zeroed at the start of the analysis. A corrected value of 0 at the first frame means "no consumption yet", not "the capillary was empty".

**all cages** draws every cage. **cage selected** draws one. **grid** gives one panel per cage. **combined** overlays them. **Axis options** changes the scale of the axes.

What a believable box looks like:

- empty cages on **topraw** decline smoothly, and they decline together
- those same cages sit near zero on **toplevel**
- a drink is a step down on **topraw**, and it remains on **toplevel**
- a slow decline shared with the empty cages shrinks or disappears on **toplevel**

If an occupied cage and an empty cage have the same slow slope, most of that slope is evaporation. If an empty cage has sudden steps, it was not empty, or the meniscus detection jumped.

### 7. Mark the feeding bouts

A gulp is one drink: a sudden drop of the meniscus that is larger than the jitter of the measurement. The summed gulp volumes and the **toplevel** curve answer related questions, and they will not match pixel for pixel. **toplevel** is the whole corrected decline. Gulps are the drops that passed a threshold. Use **toplevel** for how much was consumed. Use gulps for when the fly drank, and for how large each bout was.

Open **Capillary levels > Gulps**. The method menu starts on **topraw dY (v2)**, which looks for those drops on the measured meniscus. Keep that method for a first analysis.

**ref curve** and **k** set the threshold. The default reference is **mean + k×SD**, with **k** around 5: a drop must stand out from the variation of the reference by that factor. If noise is being marked in red, raise **k**. If drinks you can see on the kymograph have no red mark, lower **k**. Turn on **Display** while you choose, and look at the kymograph rather than at the number alone.

Leave **gulps** checked. **temporal change** also stores the frame-to-frame movement. **ALL** runs every experiment in the list. **selected** limits the run to the kymograph on screen.

Click **Detect**. Red marks should sit on the steps. Then save the levels again from **Capillary levels > Load/Save**.

Detect gulps only on kymographs built at downsample ×1. If the kymograph was downsampled, the plugin skips gulp detection for that experiment and continues with the others.

Running level detection again deletes the gulp marks of the capillaries you remeasure. Detect the gulps again afterwards.

**XDiffn vs ref (classic)** is the older detection, based on a difference image of the kymograph rather than on the measured meniscus. Use it when you already know you want that method.

The third menu entry, **topraw vertical correlation**, opens a separate intake review for the capillary currently shown. Intake is its own set of feeding events. It stays separate from the gulp marks. Saving intake does not change gulps. Gulps change only if you explicitly click **Replace gulps**. For a first analysis, stay with **topraw dY (v2)** and skip this window.

### 8. Export the numbers

Open **Export > Common options**.

- **all experiments** writes every box currently in the browse list. Uncheck it to export only the box on screen.
- **analysis interval** is the time step of the exported table. An interval close to the camera interval keeps one row per frame. A coarser interval adds the gulps that fall inside each bin and resamples the level curves. The plugin does not invent samples finer than the movie.
- **all**, or **from / to**, chooses the time range.
- **wide matrix (Excel)** is the default. One row is one capillary or one cage, and time runs across the columns. This is the convenient form for a quick look and for many spreadsheets.
- **normalized (CSV tables)** writes a folder of tables with one row per observation. This is the convenient form for R or Python. The folder name starts with the date and time of the export. The files inside have stable names.

Then open the tab for the measurement and click **save**.

**Export > Levels**

| Option | Include it when |
| --- | --- |
| **top** | You want the meniscus |
| **subtract evaporation** | You want **toplevel**, the consumption estimate. Choose the same evaporation method you trusted in the graphs |
| **bottom** | You want the lower end of the column |
| **temporal change** | You want the frame-to-frame movement |
| **L+R & pref index** | You want the cage sum and the preference index |
| **sum/cage** | You want the cage total as its own series |

**compute PI only if L+R >** leaves the preference index blank when the fly barely drank. A ratio of two tiny volumes is mostly noise. Set the cutoff in microlitres at a value below which you would not interpret a choice.

**Export > Gulps**

| Option | What it adds |
| --- | --- |
| **number/bin** | How many gulps fell in each time bin |
| **amplitude/bin** | How many microlitres those gulps represent |
| **intake** | The separate intake events, if you have saved them in the intake review |
| **L+R & ratio** | Cage summaries in the Excel file |
| **sum** | Cumulative gulp volume |
| **Markov chain** | A transition summary. Leave it off unless you have a specific use for it |

In the CSV export, the event files are the ones to open first:

| File | One row is |
| --- | --- |
| `gulpevents.csv` | One gulp: time, raw volume (`gulp_raw_uL`), evaporation-corrected volume (`gulp_corr_uL`), and the running totals |
| `cage_gulpevents.csv` | One cage at one time: sum of the two sides, and the preference index of those cumulative volumes |
| `intakeevents.csv` | One intake event, with the same raw and corrected volumes, written when **intake** is checked |
| `idexpt.csv`, `idcage.csv`, `idcap.csv` | The descriptors, so you can join strain, sex, stimulus, and fly count back onto the measurements |

Times are minutes from the start of the analysis. `frame_index` is the camera frame. A gap in the movie becomes a longer interval between `interval_start_min` and `interval_end_min`, rather than a row of invented frames.

Corrected volumes are blank when no evaporation reference was available. Raw volumes are still filled. A preference index is blank when the two sides sum to zero, because the ratio would be undefined.

Cage rows are kept only while every capillary of that cage still has a valid measurement. A capillary row stops at its own last valid frame. Do not fill the missing tail with zeros: the recording stopped being usable there, and a zero would look like "the fly stopped drinking".

**Export > Fly positions** writes the tracking tables. It is empty until you have detected flies, as described below.

**Export > Transfer results** copies a results folder to or from another location. Use it to archive or to move a finished box. It is not a substitute for **save** in the Levels or Gulps tab.

## Preference, summed in one place

For a cage at a given time:

preference index = (left − right) / (left + right)

| Index | Reading, when the two sides are different solutions |
| --- | --- |
| Positive | More consumption on the left |
| Negative | More consumption on the right |
| Near 0 | No clear side difference |
| Blank | The sum of the two sides is zero, or below the cutoff you set at export |

The index uses the side stored in the capillary table. If left and right were swapped when the capillaries were generated, the sign of every index in that cage is swapped. Check one cage against the image before you pool a series.

The index is a preference only when the two capillaries offered different solutions. When both sides contain the same solution, use the sum as a no-choice consumption measurement and ignore the index.

## Optional: where the flies were

Feeding volume does not require this. Use it when the question is about position, movement, or sleep.

1. Open **Fly positions > Cages**. Build the cages as a grid, or detect their contours, so that each cage rectangle matches the box on the image.
2. Open **Fly positions > Infos** and set the millimetre scale. Distance and sleep are in millimetres, so a wrong scale changes those numbers and does not change the microlitres.
3. **Detect1** finds flies by a threshold on the image. **Detect2** builds a background with the flies removed, then finds flies against that background. **View** shows the detection before you commit to the whole movie. Size limits reject objects that are too small or too large to be a fly.
4. **Edit** is for frames the detector missed. **Find next missed point** jumps to a gap. **Add fly**, **Move fly**, and **Delete fly** correct it. **Validate selected ROI** accepts the correction.
5. **Graphs** can show the vertical position, the distance from the food, whether the fly was alive, and sleep. The alive threshold is the amount of movement below which the fly is called still.
6. Save from **Fly positions > Load/Save**, then export from **Export > Fly positions**.

**alive** and **sleep** in the export are decisions from that tracking. They are not read from the capillary levels.

## Checks before you trust a box

Go through these on the first box of a series, and again whenever the image quality changes.

1. On the camera image, every green line lies on a capillary, and left and right match the two solutions.
2. **N flies** is 0 only on cages that were really empty.
3. Volume and pixel length match the capillaries you used. The pixel spinner starts at 5, which is not a real calibration.
4. On several kymographs, the green meniscus follows the visible edge, including after a drink and across a change of light.
5. Empty cages agree with each other on **topraw**, and they sit near zero on **toplevel**.
6. Red gulp marks sit on steps you can see, and quiet stretches have none.
7. You saved the capillaries, the kymographs, and the levels after the last edit.
8. The export used the same evaporation method as the graph you inspected.

## When a curve looks wrong

| What you see | What is usually going on | What to do |
| --- | --- | --- |
| The meniscus jumps to a horizontal line and stays there | Tape, a reflection, or the capillary rim is a stronger edge than the meniscus | In **Levels**, click **View**, change **Image** or **Threshold**, and detect again. **Suppress tape seams** and **Subtract horizontal bands** are there for this case |
| The whole curve slowly leaves the meniscus | The kymograph is vertically shifted, or the track was not allowed to move far enough | **Kymographs > Adjust**, save the TIFF, then detect the level again. Or raise the allowed movement in **Track across time** |
| Empty cages are not flat after correction | They were not empty, their **N flies** is wrong, or their meniscus is badly detected | Fix **N flies** and the empty-cage curves first. Every other cage depends on them |
| **toplevel** falls steadily in occupied cages and nowhere else | That is consumption | Keep it |
| Gulps are missing | The kymograph was downsampled, the curve was smoothed, or **k** is high | Rebuild at downsample ×1, leave **Smooth detected curve** off, lower **k**, detect again |
| Gulps appear in empty cages | The threshold is below the noise, or the meniscus is jumping | Raise **k**. If the empty-cage meniscus itself is wrong, fix the level before the gulps |
| Microlitres are ten times too large or too small | Volume or pixel length is wrong | Correct them in **Capillaries > Infos**. The curves do not need to be detected again |
| The preference index has the wrong sign | Left and right are swapped in the capillary table | Swap **Side**, or swap the stimuli, then export again |
| A cage stops earlier than the movie | One capillary of that cage reached its last valid frame | The cage sum stops there on purpose. Look at that capillary before extending the analysis |
| The end of the movie is nonsense | The capillary ran dry, a fly died, or the lighting changed | Crop or cut that stretch in **Edit**, validate, and save |

After any change to the meniscus, detect gulps again and export again. Files already on disk keep the previous numbers.

## A practical order for a series

Once one box is convincing:

1. Put the whole series in the browse list.
2. Check descriptors and **N flies** for every box. **Filter** and **Edit** in **Browse** avoid opening each box for a one-field change.
3. Build kymographs with **ALL series** only after the options are the ones you kept.
4. Detect levels on the series, then look at every empty cage and at one occupied cage per box.
5. Detect gulps.
6. Export **all experiments** once, in the layout you will analyze.

Keep the results folder with the movie. The CSV and the XML next to the images are what let you reopen the box later and obtain the same curves.
