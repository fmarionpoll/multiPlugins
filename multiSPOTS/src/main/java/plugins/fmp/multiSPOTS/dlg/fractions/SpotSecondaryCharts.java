package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.Map;
import org.jfree.chart.*;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.AxisState;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.renderer.xy.XYStepRenderer;
import org.jfree.data.xy.*;
import org.jfree.chart.ui.RectangleEdge;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;

/** Common secondary charts; no calculation is rerun merely because a different primary is displayed. */
public final class SpotSecondaryCharts {
    private static final int ESTIMATE_FLAGS = SpotSecondaryMeasurements.INFERRED | SpotSecondaryMeasurements.USER
            | SpotSecondaryMeasurements.INTERPOLATED;

    private SpotSecondaryCharts() { }
    public static JFreeChart fractions(List<Fraction> fractions, String title) {
        XYSeriesCollection data = new XYSeriesCollection(); XYLineAndShapeRenderer renderer = isolatedPointRenderer(data);
        java.util.Set<String> legends = new java.util.HashSet<>(); java.util.List<Fraction> plotted = new java.util.ArrayList<>();
        for (Fraction fraction : fractions) {
            if (fraction.excluded) continue;
            Fraction f = fraction.withInterpolatedGaps();
            XYSeries observed = new XYSeries(f.spot + " - supported", false), inferred = new XYSeries(f.spot + " - inferred / user", false);
            for (int i = 0; i < f.times.length; i++) {
                boolean estimate = (f.flags[i] & ESTIMATE_FLAGS) != 0;
                boolean anchor = estimate || i > 0 && (f.flags[i - 1] & ESTIMATE_FLAGS) != 0
                        || i + 1 < f.flags.length && (f.flags[i + 1] & ESTIMATE_FLAGS) != 0;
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

    static JFreeChart manualFraction(Fraction fraction) {
        fraction = fraction.withInterpolatedGaps();
        XYSeries values = new XYSeries("Consumed fraction", false);
        for (int i = 0; i < fraction.times.length; i++) {
            double consumed = fraction.consumed[i];
            values.add(fraction.times[i] / 60, Double.isFinite(consumed) ? Double.valueOf(consumed) : null);
        }
        NumberAxis y = new NumberAxis("Fraction consumed");
        y.setRange(-.03, 1.03);
        return new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, new XYPlot(new XYSeriesCollection(values),
                new NumberAxis("Elapsed time (minutes)"), y, new XYStepRenderer()), false);
    }
    public static JFreeChart evidence(Input input, List<Source> displayed, Descriptor descriptor, Fraction fraction) {
        return evidence(input, displayed, descriptor, fraction, null);
    }

    static JFreeChart evidence(Input input, List<Source> displayed, Descriptor descriptor, Fraction fraction,
            Map<XYPlot, PlateauEvidenceChartPanel.Reference> references) {
        CombinedDomainXYPlot combined = new CombinedDomainXYPlot(new NumberAxis("Elapsed time (minutes)"));
        for (Source source : displayed) {
            SpotMethodResult result = input.primary.get(source); if (result == null) continue;
            XYPlot plot = measurementPlot(source, result,
                    source + (descriptor.sources.contains(source) ? " - calculation input" : " - display only"));
            combined.add(plot, 1);
            if (references != null) {
                double reference = SpotSecondaryCalculator.initialReference(source, result);
                references.put(plot, new PlateauEvidenceChartPanel.Reference(source, reference));
            }
        }
        XYPlot fractionPlot = fractions(java.util.Collections.singletonList(fraction), "").getXYPlot();
        NumberAxis fractionAxis = new EvidenceAxis("Fraction\nconsumed");
        fractionAxis.setRange(fractionPlot.getRangeAxis().getRange());
        fractionPlot.setRangeAxis(fractionAxis);
        combined.add(fractionPlot, 1);
        return new JFreeChart(input.spot.getName() + " - evidence and secondary fraction", JFreeChart.DEFAULT_TITLE_FONT, combined, true);
    }

    static XYPlot measurementPlot(Source source, SpotMethodResult result, String label) {
        SpotMeasuredQuantity q = result.getQuantity(source.quantity);
        double[] times = result.getTimesSeconds(), values = q.getRawValues();
        int[] flags = FilteredSignalValidity.flags(result, source.quantity);
        XYSeries raw = new XYSeries(label, false);
        XYSeries valid = new XYSeries("Usable observations", false);
        for (int i = 0; i < times.length; i++) {
            raw.add(times[i] / 60, Double.isFinite(values[i]) ? Double.valueOf(values[i]) : null);
            valid.add(times[i] / 60, flags[i] == 0 && Double.isFinite(values[i]) ? Double.valueOf(values[i]) : null);
        }
        XYSeriesCollection data = new XYSeriesCollection(raw); data.addSeries(valid);
        XYLineAndShapeRenderer renderer = isolatedPointRenderer(data);
        renderer.setSeriesPaint(0, Color.LIGHT_GRAY);
        renderer.setSeriesPaint(1, new Color(22, 78, 185));
        renderer.setSeriesStroke(1, new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        renderer.setDefaultToolTipGenerator((d, s, i) -> source.id() + "; " + times[i] + " s; raw " + values[i] + "; flags " + flags[i]);
        XYPlot plot = new XYPlot(data, null, new EvidenceAxis(source.quantity.replace('_', ' ')
                + "\n(" + q.getUnit().replace('_', ' ') + ")"), renderer);
        // Draw usable samples on top of the raw trace and leave room for a sustained zero.
        plot.setSeriesRenderingOrder(SeriesRenderingOrder.FORWARD);
        NumberAxis signalAxis = (NumberAxis) plot.getRangeAxis();
        signalAxis.setAutoRangeStickyZero(false);
        signalAxis.setLowerMargin(.05);
        XYSeries fly = new XYSeries("Insect evidence", false); double[] insect = result.getFlyEvidence();
        for (int i = 0; i < insect.length; i++) fly.add(times[i] / 60, Double.isFinite(insect[i]) ? Double.valueOf(insect[i]) : null);
        XYLineAndShapeRenderer flyRenderer = new XYLineAndShapeRenderer(true, false);
        flyRenderer.setSeriesPaint(0, Color.GRAY); flyRenderer.setSeriesStroke(0, dashed());
        plot.setDataset(1, new XYSeriesCollection(fly)); plot.setRenderer(1, flyRenderer);
        plot.setRangeAxis(1, new EvidenceAxis(twoLines(result.getFlyEvidenceUnit().replace('_', ' '))));
        plot.mapDatasetToRangeAxis(1, 1);
        return plot;
    }
    private static String twoLines(String text) {
        int split = -1;
        for (int i = 1; i < text.length() - 1; i++)
            if (text.charAt(i) == ' ' && (split < 0 || Math.abs(i - text.length() / 2) < Math.abs(split - text.length() / 2))) split = i;
        return split < 0 ? text : text.substring(0, split) + "\n" + text.substring(split + 1);
    }

    /** JFreeChart axis labels are single-line; reserve and draw each line separately. */
    private static final class EvidenceAxis extends NumberAxis {
        private static final long serialVersionUID = 1L;
        EvidenceAxis(String label) { super(label); }

        @Override protected Rectangle2D getLabelEnclosure(Graphics2D g2, RectangleEdge edge) {
            if (edge != RectangleEdge.LEFT && edge != RectangleEdge.RIGHT) return super.getLabelEnclosure(g2, edge);
            if (getLabel() == null || getLabel().isEmpty()) return new Rectangle2D.Double();
            FontMetrics metrics = g2.getFontMetrics(getLabelFont());
            String[] lines = getLabel().split("\n");
            double length = 0;
            for (String line : lines) length = Math.max(length, metrics.stringWidth(line));
            double thickness = lines.length * (metrics.getHeight() + getLabelInsets().getLeft() + getLabelInsets().getRight());
            return new Rectangle2D.Double(0, 0, thickness, length);
        }

        @Override protected AxisState drawLabel(String label, Graphics2D g2, Rectangle2D plotArea,
                Rectangle2D dataArea, RectangleEdge edge, AxisState state) {
            if (label == null || (edge != RectangleEdge.LEFT && edge != RectangleEdge.RIGHT))
                return super.drawLabel(label, g2, plotArea, dataArea, edge, state);
            FontMetrics metrics = g2.getFontMetrics(getLabelFont());
            double available = Math.max(0, dataArea.getHeight() - 8);
            for (String line : label.split("\n"))
                state = super.drawLabel(fitLine(line, metrics, available), g2, plotArea, dataArea, edge, state);
            return state;
        }

        private static String fitLine(String text, FontMetrics metrics, double available) {
            if (metrics.stringWidth(text) <= available) return text;
            String suffix = "...";
            if (metrics.stringWidth(suffix) > available) return "";
            int end = text.length();
            while (end > 0 && metrics.stringWidth(text.substring(0, end) + suffix) > available) end--;
            return text.substring(0, end) + suffix;
        }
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
