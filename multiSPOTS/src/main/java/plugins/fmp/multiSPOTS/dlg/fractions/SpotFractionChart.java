package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BasicStroke;
import java.awt.Color;
import org.jfree.chart.*;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Row;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multiSPOTS.dlg.SpotChartStyle;

/** Fraction charts preserve missing values, negative consumption, and explicit estimated segments. */
public final class SpotFractionChart {
    public enum View { FRACTION_REMAINING, FRACTION_CONSUMED, ILLUMINATION_FACTOR, SUPPORTING_SPOTS }
    public static View[] fractionViews() { return new View[] { View.FRACTION_REMAINING, View.FRACTION_CONSUMED }; }
    public static View[] diagnosticViews() { return new View[] { View.ILLUMINATION_FACTOR, View.SUPPORTING_SPOTS }; }
    private SpotFractionChart() { }

    /** One cage's individual traces, using the same observed/estimated data as spot charts. */
    public static JFreeChart createCage(java.util.List<Row> rows, View view, boolean connectSimilar) {
        return createCage(rows, view, connectSimilar, true);
    }

    public static JFreeChart createCage(java.util.List<Row> rows, View view, boolean connectSimilar, boolean showFly) {
        XYSeriesCollection dataset = new XYSeriesCollection();
        XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Row row : rows) {
            XYSeriesCollection source = data(row, view, connectSimilar);
            Color color = SpotChartStyle.color(row.input.color);
            for (int s = 0; s < source.getSeriesCount(); s++) {
                XYSeries series = new XYSeries(row.input.name + (s == 0 ? " — observations" : " — declarations / estimates"), false);
                for (int i = 0; i < source.getItemCount(s); i++) series.add(source.getX(s, i), source.getY(s, i));
                int index = dataset.getSeriesCount(); dataset.addSeries(series); renderer.setSeriesPaint(index, color);
                renderer.setSeriesVisibleInLegend(index, s == 0 && seen.add(SpotChartStyle.legendKey(row.input.stimulus, color)));
                if (s == 1) renderer.setSeriesStroke(index, new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {5, 4}, 0));
            }
        }
        renderer.setLegendItemLabelGenerator((d, series) -> {
            Row row = rows.get(series / 2);
            return SpotChartStyle.legendLabel(row.input.stimulus, row.input.color);
        });
        renderer.setDefaultToolTipGenerator((d, s, i) -> d.getSeriesKey(s) + "; time " + d.getX(s, i) + " min; fraction " + d.getY(s, i));
        XYPlot plot = new XYPlot(dataset, new NumberAxis("Elapsed time (minutes)"),
                new NumberAxis(view == View.FRACTION_CONSUMED ? "Fraction consumed" : "Fraction remaining"), renderer);
        if (showFly) addFlyPresence(plot, rows);
        return new JFreeChart("Cage " + rows.get(0).input.cage, JFreeChart.DEFAULT_TITLE_FONT, plot, true);
    }

    static void addFlyPresence(XYPlot plot, java.util.List<Row> rows) {
        if (rows.isEmpty()) return;
        XYSeriesCollection flyData = new XYSeriesCollection();
        for (Row row : rows) {
            double[] times = row.input.result.getTimesSeconds(), fly = row.input.result.getFlyEvidence();
            XYSeries series = new XYSeries(row.input.name + " — fly presence", false);
            for (int i = 0; i < times.length; i++) series.add(times[i] / 60, Double.isFinite(fly[i]) ? Double.valueOf(fly[i]) : null);
            flyData.addSeries(series);
        }
        XYLineAndShapeRenderer flyRenderer = new XYLineAndShapeRenderer(true, false);
        SpotChartStyle.paintFlyPresence(flyRenderer, flyData.getSeriesCount());
        flyRenderer.setDefaultToolTipGenerator((d, s, i) -> d.getSeriesKey(s) + "; time " + d.getX(s, i) + " min; fly presence " + d.getY(s, i));
        plot.setDataset(1, flyData);
        plot.setRangeAxis(1, new NumberAxis("Fly presence (" + rows.get(0).input.result.getFlyEvidenceUnit().replace('_', ' ') + ")"));
        plot.setRenderer(1, flyRenderer); plot.mapDatasetToRangeAxis(1, 1);
    }

    /** Keep every native sample index, including rejected samples, so chart picks map to raw observations. */
    public static JFreeChart createRaw(Row row) {
        SpotMeasuredQuantity quantity = row.input.result.getQuantity(row.key.quantity);
        double[] times = row.input.result.getTimesSeconds(), raw = quantity.getRawValues();
        int[] flags = FilteredSignalValidity.flags(row.input.result, row.key.quantity);
        XYSeries series = new XYSeries("Valid original observations", false);
        for (int i = 0; i < raw.length; i++)
            series.add(times[i] / 60, flags[i] == 0 && Double.isFinite(raw[i]) ? Double.valueOf(raw[i]) : null);
        XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, true);
        renderer.setDefaultToolTipGenerator((dataset, s, i) -> "Sample " + (i + 1) + "; time "
                + times[i] + " s; original value " + raw[i] + " " + quantity.getUnit());
        XYPlot plot = new XYPlot(new XYSeriesCollection(series), new NumberAxis("Elapsed time (minutes)"),
                new NumberAxis(quantity.getUnit()), renderer);
        return new JFreeChart(row.input.name + " — original " + row.key.quantity, JFreeChart.DEFAULT_TITLE_FONT, plot, true);
    }

    public static XYSeriesCollection data(Row row, View view, boolean connectSimilar) {
        double[] values;
        switch (view) {
        case FRACTION_REMAINING: values = row.remaining(); break;
        case FRACTION_CONSUMED: values = row.consumed(); break;
        case ILLUMINATION_FACTOR: values = row.factors(); break;
        default:
            int[] support = row.support(); values = new double[support.length];
            for (int i = 0; i < values.length; i++) values[i] = support[i];
        }
        boolean fraction = view == View.FRACTION_REMAINING || view == View.FRACTION_CONSUMED;
        if (fraction && !row.excluded && !row.fullyConsumed && row.input.consumptionEvent != null
                && row.input.consumptionEvent.kind == plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP)
            return stepData(row, view);
        boolean[] estimated = fraction && row.fractions != null ? row.fractions.getEstimatedSamples() : new boolean[values.length];
        if (fraction && row.fullyConsumed) java.util.Arrays.fill(estimated, true);
        if (fraction && row.input.consumptionEvent != null) {
            double[] times = row.input.result.getTimesSeconds();
            for (int i = 0; i < estimated.length; i++) if (row.input.consumptionEvent.applies(times[i])) estimated[i] = true;
        }
        double[] visual = values.clone();
        if (fraction && connectSimilar && row.fractions != null) {
            double[] times = row.input.result.getTimesSeconds();
            for (SpotDerivedSeries.Gap gap : row.fractions.getGaps()) {
                if (!gap.connectableForDisplay) continue;
                int left = gap.firstMissing - 1, right = gap.lastMissing + 1;
                if (row.input.consumptionEvent != null && times[right] >= row.input.consumptionEvent.timeSeconds
                        && times[left] <= row.input.consumptionEvent.lastTimeSeconds) continue;
                for (int i = gap.firstMissing; i <= gap.lastMissing; i++) if (!Double.isFinite(visual[i])) {
                    visual[i] = values[left] + (values[right] - values[left]) * (times[i] - times[left]) / (times[right] - times[left]);
                    estimated[i] = true; // Display metadata only; the calculation's NaNs remain unchanged.
                }
            }
        }
        XYSeries observed = new XYSeries("Observations", false), filled = new XYSeries(row.fullyConsumed || row.input.consumptionEvent != null ? "User declaration / estimates" : "Estimated / visual connection", false);
        double[] times = row.input.result.getTimesSeconds();
        for (int i = 0; i < values.length; i++) {
            observed.add(times[i] / 60, estimated[i] || !Double.isFinite(values[i]) ? null : Double.valueOf(values[i]));
            boolean anchor = estimated[i] || (i > 0 && estimated[i - 1]) || (i + 1 < estimated.length && estimated[i + 1]);
            filled.add(times[i] / 60, anchor && Double.isFinite(visual[i]) ? Double.valueOf(visual[i]) : null);
        }
        XYSeriesCollection data = new XYSeriesCollection(); data.addSeries(observed); data.addSeries(filled); return data;
    }

    private static XYSeriesCollection stepData(Row row, View view) {
        XYSeries observed = new XYSeries("Observations", false), assigned = new XYSeries("User declaration / estimates", false);
        double[] times = row.input.result.getTimesSeconds();
        double boundary = row.input.consumptionEvent.timeSeconds;
        double before = view == View.FRACTION_CONSUMED ? 0 : 1;
        boolean inserted = false;
        for (int i = 0; i < times.length; i++) {
            observed.add(times[i] / 60, (Number) null);
            // Duplicate x values draw the declared discontinuity, even between method samples.
            if (!inserted && i > 0 && times[i - 1] < boundary && times[i] >= boundary) {
                assigned.add(boundary / 60, before);
                assigned.add(boundary / 60, 1 - before);
                inserted = true;
            }
            assigned.add(times[i] / 60, times[i] < boundary ? before : 1 - before);
        }
        XYSeriesCollection data = new XYSeriesCollection(); data.addSeries(observed); data.addSeries(assigned); return data;
    }

    public static JFreeChart create(Row row, View view, boolean connectSimilar) {
        return create(row, view, connectSimilar, true);
    }

    public static JFreeChart create(Row row, View view, boolean connectSimilar, boolean showFly) {
        String label = view == View.FRACTION_CONSUMED ? "Fraction consumed (1 - signal/reference)"
                : view == View.FRACTION_REMAINING ? "Fraction remaining (signal/reference)"
                : view == View.ILLUMINATION_FACTOR ? "Estimated multiplicative drift factor"
                : "Supporting spots (count)";
        if (row.reference != null && row.reference.emptyLevel != 0) {
            if (view == View.FRACTION_CONSUMED) label = "Fraction consumed ((hmax - signal)/(hmax - h0))";
            else if (view == View.FRACTION_REMAINING) label = "Fraction remaining ((signal - h0)/(hmax - h0))";
        }
        if ((row.fullyConsumed || row.input.consumptionEvent != null) && (view == View.FRACTION_CONSUMED || view == View.FRACTION_REMAINING))
            label = view == View.FRACTION_CONSUMED ? "Fraction consumed (user assigned)" : "Fraction remaining (user assigned)";
        XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
        renderer.setSeriesPaint(0, SpotChartStyle.color(row.input.color)); renderer.setSeriesPaint(1, SpotChartStyle.color(row.input.color));
        renderer.setSeriesStroke(1, new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] { 5, 4 }, 0));
        int[] flags = row.fractions == null ? FilteredSignalValidity.flags(row.input.result, row.key.quantity)
                : row.fractions.getObservationFlags();
        renderer.setDefaultToolTipGenerator((dataset, series, item) -> "Time " + dataset.getXValue(series, item)
                + " min; value " + dataset.getY(series, item) + "; "
                + (row.input.consumptionEvent != null && row.input.consumptionEvent.applies(dataset.getXValue(series, item) * 60)
                        && (view == View.FRACTION_CONSUMED || view == View.FRACTION_REMAINING)
                        ? row.input.consumptionEvent.describe() : validity(flags[item]) + (series == 1 ? "; estimated or display-only connection" : "")));
        XYPlot measures = new XYPlot(data(row, view, connectSimilar), new NumberAxis("Elapsed time (minutes)"), new NumberAxis(label), renderer);
        if (showFly && (view == View.FRACTION_CONSUMED || view == View.FRACTION_REMAINING)) addFlyPresence(measures, java.util.Collections.singletonList(row));
        String status = row.excluded ? " — excluded deposit" : !row.issues.isEmpty() ? " — review required" : "";
        if (row.fullyConsumed) status = " — user declared fully consumed before first image";
        else if (row.input.consumptionEvent != null) status += " — " + row.input.consumptionEvent.describe();
        if (row.reference != null && !row.excluded) {
            if (row.reference.kind == plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceKind.DELAYED)
                status += " — delayed reference at " + row.reference.timeSeconds + " s";
            else if (row.reference.kind == plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceKind.BORROWED
                    || row.reference.kind == plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceKind.PRECONSUMED)
                status += " — estimated initial reference";
        }
        return new JFreeChart(row.input.name + status, JFreeChart.DEFAULT_TITLE_FONT, measures, true);
    }
    private static String validity(int flags) {
        if (flags == 0) return "valid observation";
        java.util.List<String> reasons = new java.util.ArrayList<>();
        if ((flags & SpotSampleFlags.OCCLUDED) != 0) reasons.add("occluded");
        if ((flags & SpotSampleFlags.MISSING_IMAGE) != 0) reasons.add("missing image");
        if ((flags & SpotSampleFlags.DETECTION_FAILED) != 0) reasons.add("detection failed");
        if ((flags & SpotSampleFlags.INVALID_BACKGROUND) != 0) reasons.add("background unreliable");
        if ((flags & SpotSampleFlags.MANUALLY_REJECTED) != 0) reasons.add("manually rejected");
        if ((flags & SpotSampleFlags.QUALITY_UNKNOWN) != 0) reasons.add("quality unknown");
        return String.join(", ", reasons);
    }
}
