# Benchmark manual spot reviews

In Eclipse run `plugins.fmp.multitools.experiment.spot.secondary.SpotReviewBenchmark`
as a Java application in multiTools with the usual Icy dependencies.
Supply two program arguments, for example

```text
"C:\data\grabs.txt" "C:\data\review-run-01"
```

The UTF-8 list contains one absolute grabs directory per line, without quotes.
Use a new output directory under an existing parent outside the experiments.
Repeated paths are counted once. No measurement files are saved.

The benchmark reads `conc2` from `results/Experiment.xml` before checking for
fractions. BAD and HUMID are separate exploratory groups because drying could
look like consumption. Use UNFLAGGED for the main benchmark. It includes
`..` and other values without either flag and does not guarantee dry spots.
Each ALL row covers only its own group. Missing fractions have no scores.
Missing, unreadable or ambiguous Conc2 metadata causes a logged skip.

The tool reads the saved filter and kymograph recipe and uses the bin recorded
in its artifacts. It computes the baseline with the saved thresholds and no
secondary decisions or manual calibrations. Primary sample rejection flags
still apply. Existing biological observations in descriptions can affect the
baseline and disqualify that spot from scoring. The replay must match the saved
policy, input fingerprint, spot IDs and clocks. Moved data can fail this check
because artifact paths are part of the fingerprint.

- **experiments.csv** lists successes, missing snapshots and skipped experiments.
  Check this first. Loader warnings reject the entire experiment.
- **spots.csv** contains every replayed spot. Use `auto_review` to identify
  required reviews before manual edits. Blank fractions mean unknown.
  Only explicit current quantitative decisions with a user-marked last sample
  supply `manual_final`. Earlier edits can still contribute to sample error.
  Sample MAE averages absolute errors at paired timestamps on the combined
  clock, without duration weighting or interpolation of the automatic result.
- **summary.csv** groups endpoint scores by automatic review category.
  MAE uses only pairs with known values. Check unknown counts alongside MAE.
  False consumption means a positive prediction against zero. Missed consumption
  means zero against a positive label. Partial labels are strictly between 0 and 1.

Filter and blue features use each source's native clock, initial reference
and valid samples. Valid share covers the recording. Tail count, median/reference
and interquartile range/reference use the final 15% of elapsed time.
Missing features stay blank. Use date_group to keep whole acquisition dates
together in future validation splits. Only use pre-review evidence for prediction.

These scores describe explicitly reviewed cases. Unedited resolved and optional
spots lack independent labels. Estimating overall accuracy or safe review savings
requires a separately audited sample of those groups.
