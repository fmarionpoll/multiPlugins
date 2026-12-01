package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BasicStroke;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.*;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Row;
import plugins.fmp.multiSPOTS.dlg.SpotChartStyle;

/** Only complete-cohort calculated totals and means; the supporting count remains visible. */
public final class SpotFractionAggregateChart {
    private SpotFractionAggregateChart() { }
    public static XYSeriesCollection data(Group group, Measure measure) {
        double[] values = group.values(measure), times = group.timesSeconds(); boolean[] estimated = group.estimatedSamples();
        XYSeries observed = new XYSeries("Complete group", false), estimates = new XYSeries("Includes estimated values/reference", false);
        for (int i = 0; i < times.length; i++) {
            observed.add(times[i] / 60, !estimated[i] && Double.isFinite(values[i]) ? Double.valueOf(values[i]) : null);
            boolean anchor = estimated[i] || (i > 0 && estimated[i - 1]) || (i + 1 < times.length && estimated[i + 1]);
            estimates.add(times[i] / 60, anchor && Double.isFinite(values[i]) ? Double.valueOf(values[i]) : null);
        }
        XYSeriesCollection data = new XYSeriesCollection(); data.addSeries(observed); data.addSeries(estimates); return data;
    }
    public static JFreeChart create(Group group, Measure measure) {
        return create(group, measure, java.util.Collections.emptyList(), false);
    }
    public static JFreeChart create(Group group, Measure measure, java.util.List<Row> rows, boolean showFly) {
        java.util.List<Row> members = new java.util.ArrayList<>();
        for (Row row : rows) if (!row.excluded && row.input.cage == group.cage
                && java.util.Objects.equals(row.input.stimulus, group.stimulus)
                && java.util.Objects.equals(row.input.concentration, group.concentration)) members.add(row);
        boolean sum = measure == Measure.SUM_CONSUMED || measure == Measure.SUM_REMAINING;
        String label = (measure == Measure.SUM_CONSUMED || measure == Measure.MEAN_CONSUMED ? "Consumed" : "Remaining")
                + (sum ? " (spot equivalents)" : " (mean fraction)");
        XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
        if (!members.isEmpty()) {
            renderer.setSeriesPaint(0, SpotChartStyle.color(members.get(0).input.color));
            renderer.setSeriesPaint(1, SpotChartStyle.color(members.get(0).input.color));
        }
        renderer.setSeriesStroke(1, new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {5, 4}, 0));
        XYPlot totals = new XYPlot(data(group, measure), null, new NumberAxis(label), renderer);
        if (showFly) SpotFractionChart.addFlyPresence(totals, members);
        XYSeries available = new XYSeries("Available spots", false), expected = new XYSeries("Expected spots", false);
        double[] times = group.timesSeconds(); int[] counts = group.availableSpots();
        for (int i = 0; i < times.length; i++) { available.add(times[i] / 60, counts[i]); expected.add(times[i] / 60, group.expectedSpots); }
        XYSeriesCollection coverage = new XYSeriesCollection(); coverage.addSeries(available); coverage.addSeries(expected);
        XYPlot support = new XYPlot(coverage, null, new NumberAxis("Spots (count)"), new XYLineAndShapeRenderer(true, false));
        CombinedDomainXYPlot plot = new CombinedDomainXYPlot(new NumberAxis("Elapsed time (minutes)")); plot.add(totals, 3); plot.add(support, 1);
        return new JFreeChart(group.toString(), JFreeChart.DEFAULT_TITLE_FONT, plot, true);
    }

    /** One cage, one selected aggregate. Each stimulus group is a series. The spot-count subplot stays on {@link #create}. */
    public static JFreeChart createCage(List<Group> groups, Measure measure, List<Row> rows, boolean showFly) {
        if (groups == null || groups.isEmpty() || measure == null) return null;
        boolean sum = measure == Measure.SUM_CONSUMED || measure == Measure.SUM_REMAINING;
        String label = (measure == Measure.SUM_CONSUMED || measure == Measure.MEAN_CONSUMED ? "Consumed" : "Remaining")
                + (sum ? " (spot equivalents)" : " (mean fraction)");
        XYSeriesCollection dataset = new XYSeriesCollection();
        XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
        Set<String> seen = new HashSet<>();
        List<Row> flyRows = new ArrayList<>();
        for (Group group : groups) {
            List<Row> members = members(group, rows);
            if (showFly) flyRows.addAll(members);
            Color color = members.isEmpty() ? Color.GRAY : SpotChartStyle.color(members.get(0).input.color);
            XYSeriesCollection source = data(group, measure);
            for (int s = 0; s < source.getSeriesCount(); s++) {
                String suffix = s == 0 ? " — observations" : " — estimates";
                XYSeries series = new XYSeries(group.stimulus + " / " + group.concentration + suffix, false);
                for (int i = 0; i < source.getItemCount(s); i++) series.add(source.getX(s, i), source.getY(s, i));
                int index = dataset.getSeriesCount();
                dataset.addSeries(series);
                renderer.setSeriesPaint(index, color);
                renderer.setSeriesVisibleInLegend(index, s == 0 && seen.add(SpotChartStyle.legendKey(group.stimulus, color)));
                if (s == 1) renderer.setSeriesStroke(index, new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {5, 4}, 0));
            }
        }
        renderer.setLegendItemLabelGenerator((d, series) -> {
            Group group = groups.get(series / 2);
            List<Row> members = members(group, rows);
            Color color = members.isEmpty() ? Color.GRAY : members.get(0).input.color;
            return SpotChartStyle.legendLabel(group.stimulus, color);
        });
        NumberAxis time = new NumberAxis("Elapsed time (minutes)");
        time.setAutoRangeIncludesZero(false);
        XYPlot plot = new XYPlot(dataset, time, new NumberAxis(label), renderer);
        if (showFly) SpotFractionChart.addFlyPresence(plot, flyRows);
        return new JFreeChart("Cage " + groups.get(0).cage, JFreeChart.DEFAULT_TITLE_FONT, plot, true);
    }

    private static List<Row> members(Group group, List<Row> rows) {
        List<Row> members = new ArrayList<>();
        if (rows == null) return members;
        for (Row row : rows) if (!row.excluded && row.input.cage == group.cage
                && java.util.Objects.equals(row.input.stimulus, group.stimulus)
                && java.util.Objects.equals(row.input.concentration, group.concentration)) members.add(row);
        return members;
    }
}
