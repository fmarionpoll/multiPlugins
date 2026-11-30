package plugins.fmp.multiSPOTS.dlg.fractions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Row;
import plugins.fmp.multitools.experiment.spot.measurement.SpotDerivedSeries;
import plugins.fmp.multitools.experiment.spot.measurement.SpotDerivedSeries.Gap;
import plugins.fmp.multitools.experiment.spot.measurement.SpotSampleFlags;

/** Read-only descriptions of the last calculation's gaps; no new filling decisions are made here. */
final class FractionGapReview {
    static List<Object[]> rows(Row row) {
        List<Object[]> result = new ArrayList<>();
        if (row == null || row.fractions == null) return result;
        double[] times = row.input.result.getTimesSeconds(), values = row.corrected();
        int[] flags = row.fractions.getObservationFlags();
        boolean[] estimated = row.fractions.getEstimatedSamples();
        for (Gap gap : row.fractions.getGaps()) {
            int left = gap.firstMissing - 1, right = gap.lastMissing + 1, count = 0;
            boolean internal = gap.kind == SpotDerivedSeries.GapKind.INTERNAL, occlusion = true;
            for (int i = gap.firstMissing; i <= gap.lastMissing; i++) {
                occlusion &= flags[i] == SpotSampleFlags.OCCLUDED;
                if (estimated[i]) count++;
            }
            double bracket = internal ? times[right] - times[left] : Double.NaN;
            String situation;
            if (gap.kind == SpotDerivedSeries.GapKind.LEADING) situation = "Initial gap";
            else if (gap.kind == SpotDerivedSeries.GapKind.TRAILING) situation = "Final gap";
            else if (gap.kind == SpotDerivedSeries.GapKind.ENTIRE_RECORDING) situation = "Entire recording missing";
            else if (!occlusion) situation = "Other rejection / mixed causes";
            else if (bracket > row.fractions.settings.maximumGapSeconds) situation = "Too long";
            else situation = gap.connectableForDisplay ? "Similar endpoints" : "Changed endpoints";
            result.add(new Object[] { (gap.firstMissing + 1) + "–" + (gap.lastMissing + 1),
                    number(times[gap.firstMissing] / 60) + "–" + number(times[gap.lastMissing] / 60),
                    internal ? number(bracket / 60) : "—", left >= 0 ? number(values[left]) : "—",
                    right < values.length ? number(values[right]) : "—", situation,
                    count > 0 ? "Estimated (" + count + (count == 1 ? " sample)" : " samples)") : "Missing" });
        }
        return result;
    }

    private static String number(double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.4g", value) : "—";
    }
}
