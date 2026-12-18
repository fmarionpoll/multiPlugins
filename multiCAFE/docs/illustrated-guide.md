# A multiCAFE analysis, picture by picture

These four pictures are one real box, already measured, opened in Icy. The written procedure, including what to save and what not to press twice, is in the [multiCAFE user guide](user-guide.md). This page only shows what that procedure looks like on screen.

The box is `cam01_1mM`, the first of 152 experiments in the list. It is a choice between plain solution on the left and 1 mM caffeine on the right. The movie has 186 frames, about one per minute.

The page to open on Windows is [illustrated-guide.html](illustrated-guide.html). The same figures are below.

## 1. The plugin, on this box

![The multiCAFE window with Capillaries and Kymographs open on experiment 1 of 152](images/01-plugin-window.png)

The list at the top is the box you are working on. **Capillaries** is open on the layout used for this series: 10 cages, 2 capillaries and 1 fly each, spaced 30 pixels between capillaries and 53 pixels between cages. **Kymographs** is open on **Build kymos**. The interval shown is the camera interval, about 60 seconds, kept at one row per frame, and **Analyze all** covers the whole movie. **ALL series (current to last)** is clear. Leave it clear: with 152 experiments loaded, a checked box would run from this one through the last.

Open a section by clicking the arrow on its title. The other sections of this window — **Experiment**, **Capillary levels**, **Fly positions**, and **Export** — are closed here. They are the next steps in the user guide, after the capillaries and the kymographs exist.

## 2. The camera image

![One camera frame with cyan capillary lines over the cages and flies visible below](images/02-camera.png)

One frame of the movie, shown as frame 0 of 185. The cyan vertical lines are the capillaries the plugin follows. The dark specks under the line of capillaries are flies. The green tag is a cage label. This is the picture you check before trusting a kymograph: the lines should sit on the capillaries, not between them.

## 3. One kymograph

![A kymograph of one capillary, with the meniscus trace along the top](images/03-kymograph.png)

One capillary, turned into a time image. Time runs from top to bottom. The jagged overlay at the top is the meniscus: it is where the plugin reads the liquid level. A kymograph that is blank, tilted off the capillary, or missing that boundary is the one to rebuild, not the one to turn into a volume curve.

## 4. The volume curves

![Topraw volume curves for cages 0 to 9, blue unsweetened and red 1 mM caffeine](images/04-topraw-charts.png)

**Capillary level measures: TOPRAW** for cages 0 to 9. The vertical axis is volume in microlitres from the start of the movie. Blue is the left capillary (`L_caf_0 mM`), red is the right (`R_caf_1 mM`). These curves still include evaporation. In the 10-cage layout the first and last cages are the empty references: here cages 0 and 9 stay low, with the two colours close together. In several middle cages the plain side climbs toward 1 µL while the caffeine side stays lower. Cage 4 and cage 7 are the ones where both sides rise. Read the shape of each cage before you subtract evaporation or mark gulps.

TOPRAW is the curve before the empty cages are subtracted. The user guide describes the next view, TOPLEVEL, which removes that evaporation, and the gulp marks, which are drawn only after the level looks right. Measuring the level again clears gulp marks on the capillaries you remeasure.
