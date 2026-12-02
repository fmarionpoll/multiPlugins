package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.*;
import java.util.List;
import org.jfree.chart.*;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.*;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements;

/** Common secondary charts; no calculation is rerun merely because a different primary is displayed. */
public final class SpotSecondaryCharts {
    private SpotSecondaryCharts() { }
    public static JFreeChart fractions(List<Fraction> fractions, String title) {
        XYSeriesCollection data = new XYSeriesCollection(); XYLineAndShapeRenderer renderer = isolatedPointRenderer(data);
        java.util.Set<String> legends = new java.util.HashSet<>(); java.util.List<Fraction> plotted = new java.util.ArrayList<>();
        for (Fraction f : fractions) {
            if (f.excluded) continue;
            XYSeries observed = new XYSeries(f.spot + " - supported", false), inferred = new XYSeries(f.spot + " - inferred / user", false);
            for (int i = 0; i < f.times.length; i++) {
                boolean estimate = (f.flags[i] & (SpotSecondaryMeasurements.INFERRED | SpotSecondaryMeasurements.USER)) != 0;
                boolean anchor = estimate || i > 0 && (f.flags[i - 1] & (SpotSecondaryMeasurements.INFERRED | SpotSecondaryMeasurements.USER)) != 0
                        || i + 1 < f.flags.length && (f.flags[i + 1] & (SpotSecondaryMeasurements.INFERRED | SpotSecondaryMeasurements.USER)) != 0;
                observed.add(f.times[i] / 60, !estimate && Double.isFinite(f.consumed[i]) ? Double.valueOf(f.consumed[i]) : null);
                inferred.add(f.times[i] / 60, anchor && Double.isFinite(f.consumed[i]) ? Double.valueOf(f.consumed[i]) : null);
            }
            int s = data.getSeriesCount(); data.addSeries(observed); data.addSeries(inferred);
            plotted.add(f);
            String key = f.stimulus + " / " + f.concentration;
            Color color = Color.getHSBColor((key.hashCode() & 1023) / 1024f, .75f, .8f);
            renderer.setSeriesPaint(s, color); renderer.setSeriesPaint(s + 1, color);
            renderer.setSeriesStroke(s + 1, dashed());
            boolean legend = legends.add(key); renderer.setSeriesVisibleInLegend(s, legend); renderer.setSeriesVisibleInLegend(s + 1, legend);
        }
        renderer.setLegendItemLabelGenerator((d, s) -> {
            Fraction f = plotted.get(s / 2); return f.stimulus + " / " + f.concentration + (s % 2 == 1 ? " - inferred / user" : " - supported");
        });
        renderer.setDefaultToolTipGenerator((d, s, i) -> d.getSeriesKey(s) + "; " + d.getX(s, i) + " min; fraction " + d.getY(s, i));
        NumberAxis y = new NumberAxis("Fraction consumed"); y.setRange(-.03, 1.03);
        return new JFreeChart(title, JFreeChart.DEFAULT_TITLE_FONT, new XYPlot(data, new NumberAxis("Elapsed time (minutes)"), y, renderer), true);
    }
    public static JFreeChart aggregates(List<Aggregate> groups, String title) {
        XYSeriesCollection data = new XYSeriesCollection(); XYLineAndShapeRenderer renderer = new XYLineAndShapeRenderer(true, false);
        for (Aggregate a : groups) {
            String name = "Cage " + a.cage + " / " + a.stimulus + " / " + a.concentration;
            double[][] values = {a.consumed, a.subtotal, a.lower, a.upper};
            String[] labels = {"complete sum", "supported subtotal", "lower bound", "upper bound"};
            for (int j = 0; j < values.length; j++) {
                XYSeries series = new XYSeries(name + " - " + labels[j], false);
                for (int i = 0; i < a.times.length; i++) series.add(a.times[i] / 60, Double.isFinite(values[j][i]) ? Double.valueOf(values[j][i]) : null);
                int s = data.getSeriesCount(); data.addSeries(series);
                renderer.setSeriesPaint(s, j == 0 ? Color.ORANGE.darker() : j == 1 ? Color.BLUE : Color.GRAY);
                if (j > 0) renderer.setSeriesStroke(s, dashed());
            }
        }
        renderer.setDefaultToolTipGenerator((d, s, i) -> d.getSeriesKey(s) + "; " + d.getX(s, i) + " min; " + d.getY(s, i) + " spot-equivalents");
        return new JFreeChart(title, JFreeChart.DEFAULT_TITLE_FONT,
                new XYPlot(data, new NumberAxis("Elapsed time (minutes)"), new NumberAxis("Spot-equivalents consumed"), renderer), true);
    }
    public static JFreeChart evidence(Input input, List<Source> displayed, Descriptor descriptor, Fraction fraction) {
        CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Elapsed time (minutes)"));
        for (Source source : displayed) {
            SpotMethodResult result = input.primary.get(source); if (result == null) continue;
            SpotMeasuredQuantity q = result.getQuantity(source.quantity); double[] times = result.getTimesSeconds(), values = q.getRawValues();
            int[] flags = FilteredSignalValidity.flags(result, source.quantity);
            XYSeries raw = new XYSeries(source + (descriptor.sources.contains(source) ? " - calculation input" : " - display only"), false);
            XYSeries valid = new XYSeries("Usable observations", false);
            for (int i = 0; i < times.length; i++) {
                raw.add(times[i] / 60, Double.isFinite(values[i]) ? Double.valueOf(values[i]) : null);
                valid.add(times[i] / 60, flags[i] == 0 && Double.isFinite(values[i]) ? Double.valueOf(values[i]) : null);
            }
            XYSeriesCollection data = new XYSeriesCollection(raw); data.addSeries(valid);
            XYLineAndShapeRenderer renderer = isolatedPointRenderer(data);
            renderer.setSeriesPaint(0, Color.LIGHT_GRAY); renderer.setSeriesPaint(1, Color.ORANGE.darker());
            renderer.setDefaultToolTipGenerator((d, s, i) -> source.id() + "; " + times[i] + " s; raw " + values[i] + "; flags " + flags[i]);
            XYPlot plot = new XYPlot(data, null, new NumberAxis(source.quantity + " (" + q.getUnit().replace('_', ' ') + ")"), renderer);
            XYSeries fly = new XYSeries("Insect evidence", false); double[] insect = result.getFlyEvidence();
            for (int i = 0; i < insect.length; i++) fly.add(times[i] / 60, Double.isFinite(insect[i]) ? Double.valueOf(insect[i]) : null);
            XYLineAndShapeRenderer flyRenderer = new XYLineAndShapeRenderer(true, false); flyRenderer.setSeriesPaint(0, Color.GRAY); flyRenderer.setSeriesStroke(0, dashed());
            plot.setDataset(1, new XYSeriesCollection(fly)); plot.setRenderer(1, flyRenderer);
            plot.setRangeAxis(1, new NumberAxis(result.getFlyEvidenceUnit().replace('_', ' '))); plot.mapDatasetToRangeAxis(1, 1);
            combined.add(plot, 1);
        }
        combined.add(fractions(java.util.Collections.singletonList(fraction), "").getXYPlot(), 1);
        return new JFreeChart(input.spot.getName() + " - evidence and secondary fraction", JFreeChart.DEFAULT_TITLE_FONT, combined, true);
    }
    private static XYLineAndShapeRenderer isolatedPointRenderer(XYSeriesCollection data) {
        return new XYLineAndShapeRenderer(true, false) {
            private static final long serialVersionUID = 1L;
            @Override public boolean getItemShapeVisible(int series, int item) {
                XYSeries values = data.getSeries(series);
                return values.getY(item) != null
                        && (item == 0 || values.getY(item - 1) == null)
                        && (item + 1 == values.getItemCount() || values.getY(item + 1) == null);
            }
        };
    }
    private static BasicStroke dashed() { return new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {5, 4}, 0); }
}
