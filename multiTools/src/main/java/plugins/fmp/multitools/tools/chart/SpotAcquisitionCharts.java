package plugins.fmp.multitools.tools.chart;

import java.util.*;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.tools.chart.SpotChartMeasures.Family;

/** Original samples with quantity-specific visibility. Never normalizes, fills gaps or substitutes legacy fly evidence. */
public final class SpotAcquisitionCharts {
    public static final class Measure {
        public final SpotMeasurementMethod method;
        public final String quantity, label;
        public final boolean flyOnly;
        private Measure(SpotMeasurementMethod method, String quantity, String label, boolean flyOnly) {
            this.method = method; this.quantity = quantity; this.label = label; this.flyOnly = flyOnly;
        }
        @Override public String toString() { return label; }
    }
    private SpotAcquisitionCharts() { }
    public static List<Measure> measures(Family family) {
        List<Measure> measures = new ArrayList<>();
        if (family == Family.FILTER) {
            add(measures, SpotMeasurementMethod.FILTER, "thresholded_signal", "Filtered signal");
            add(measures, SpotMeasurementMethod.FILTER, "fly_pixel_excluded_signal", "Signal on visible pixels");
            fly(measures, SpotMeasurementMethod.FILTER, "Fly presence");
        } else if (family == Family.COLORS) {
            add(measures, SpotMeasurementMethod.COLOR, "grey_signal", "Color-selected grey signal");
            add(measures, SpotMeasurementMethod.COLOR, "selected_area", "Color-selected area");
            fly(measures, SpotMeasurementMethod.COLOR, "Fly presence");
        } else {
            add(measures, SpotMeasurementMethod.VERTICAL_LINE, "green_height", "Vertical line: measured height");
            add(measures, SpotMeasurementMethod.VERTICAL_LINE, "color_integral", "Vertical line: measured color integral");
            add(measures, SpotMeasurementMethod.VERTICAL_LINE, "background", "Vertical line: measured background");
            add(measures, SpotMeasurementMethod.VERTICAL_LINE, "row_fraction", "Vertical line: measured row coverage");
            fly(measures, SpotMeasurementMethod.VERTICAL_LINE, "Vertical line: fly presence");
            add(measures, SpotMeasurementMethod.X_LINES, "signal_fraction", "X lines: measured coverage");
            add(measures, SpotMeasurementMethod.X_LINES, "visible_signal_fraction", "X lines: coverage on visible samples");
            fly(measures, SpotMeasurementMethod.X_LINES, "X lines: fly presence");
            add(measures, SpotMeasurementMethod.RIM_LINES, "signal_fraction", "Rim lines: measured coverage");
            add(measures, SpotMeasurementMethod.RIM_LINES, "visible_signal_fraction", "Rim lines: coverage on visible samples");
            fly(measures, SpotMeasurementMethod.RIM_LINES, "Rim lines: fly presence");
        }
        return Collections.unmodifiableList(measures);
    }
    private static void add(List<Measure> list, SpotMeasurementMethod method, String quantity, String label) {
        list.add(new Measure(method, quantity, label, false));
    }
    private static void fly(List<Measure> list, SpotMeasurementMethod method, String label) {
        list.add(new Measure(method, "", label, true));
    }
    public static XYSeriesCollection data(List<Spot> spots, Measure measure, boolean fly) {
        fly |= measure.flyOnly;
        XYSeriesCollection dataset = new XYSeriesCollection();
        for (Spot spot : spots) {
            SpotMethodResult result = spot.getMethodMeasurements().get(measure.method);
            if (result == null || (!fly && !result.getQuantities().containsKey(measure.quantity))) continue;
            double[] values = fly ? result.getFlyEvidence() : result.getQuantity(measure.quantity).getRawValues();
            int[] flags = fly ? null : FilteredSignalValidity.flags(result, measure.quantity);
            double[] times = result.getTimesSeconds();
            XYSeries series = new XYSeries(spot.getName(), false);
            for (int i = 0; i < times.length; i++) series.add(times[i] / 60,
                    Double.isFinite(values[i]) && (flags == null || flags[i] == 0) ? Double.valueOf(values[i]) : null);
            dataset.addSeries(series);
        }
        return dataset;
    }

    /** Separate display estimates supported by user observations; never changes acquisition data. */
    public static XYSeriesCollection verifiedData(List<Spot> spots, Measure measure, boolean intactPlateaus) {
        XYSeriesCollection dataset = new XYSeriesCollection();
        if (measure.flyOnly || measure.method != SpotMeasurementMethod.FILTER || !"thresholded_signal".equals(measure.quantity)) return dataset;
        for (Spot spot : spots) {
            SpotConsumptionEvent event = spot.getProperties().getConsumptionEvent();
            SpotMethodResult result = spot.getMethodMeasurements().get(measure.method);
            if (event == null || result == null || !result.getQuantities().containsKey(measure.quantity)) continue;
            double[] raw = result.getQuantity(measure.quantity).getRawValues(), times = result.getTimesSeconds();
            int[] flags = FilteredSignalValidity.flags(result, measure.quantity);
            Double[] shown = new Double[raw.length];
            if (intactPlateaus) {
                List<Double> observed = new ArrayList<>();
                for (int i = 0; i < raw.length; i++)
                    if (intactScope(event, times[i]) && flags[i] == 0 && Double.isFinite(raw[i])) observed.add(raw[i]);
                if (observed.isEmpty()) continue;
                double plateau = intactPlateau(event, raw, times, flags, observed);
                for (int i = 0; i < shown.length; i++) if (intactScope(event, times[i])) shown[i] = plateau;
            } else {
                if (event.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION) continue;
                int cursor = 0;
                while (cursor < raw.length) {
                    if (flags[cursor] == 0 && Double.isFinite(raw[cursor])) { cursor++; continue; }
                    int start = cursor; boolean pureOcclusion = true;
                    while (cursor < raw.length && (flags[cursor] != 0 || !Double.isFinite(raw[cursor]))) {
                        pureOcclusion &= flags[cursor] == SpotSampleFlags.OCCLUDED; cursor++;
                    }
                    int left = start - 1, right = cursor;
                    // A declared consumed tail has unchanged consumption state even across a long occlusion.
                    // Missing images and manually rejected data still cannot become inferred measurements.
                    if (!pureOcclusion || left < 0 || right == raw.length || times[left] < event.timeSeconds) continue;
                    for (int i = left; i <= right; i++)
                        shown[i] = raw[left] + (raw[right] - raw[left]) * (times[i] - times[left]) / (times[right] - times[left]);
                }
            }
            boolean present = false; for (Double value : shown) present |= value != null;
            if (!present) continue;
            XYSeries series = new XYSeries(spot.getName(), false);
            for (int i = 0; i < shown.length; i++) series.add(times[i] / 60, shown[i]);
            dataset.addSeries(series);
        }
        return dataset;
    }

    private static boolean intactScope(SpotConsumptionEvent event, double time) {
        return event.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION ? event.applies(time)
                : event.kind == SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP && time < event.timeSeconds;
    }

    private static double intactPlateau(SpotConsumptionEvent event, double[] raw, double[] times, int[] flags, List<Double> observed) {
        // Partial overlap can lower even accepted readings. Prefer a supported upper plateau,
        // rather than a single recording maximum or the median of obscured and clear readings.
        double stable = Double.NaN;
        for (int i = 0; i + 2 < raw.length; i++) {
            List<Double> run = new ArrayList<>();
            for (int j = i; j < i + 3; j++)
                if (intactScope(event, times[j]) && flags[j] == 0 && Double.isFinite(raw[j])) run.add(raw[j]);
            if (run.size() != 3) continue;
            double middle = median(run);
            if (middle > 0 && Collections.max(run) - Collections.min(run) <= .1 * middle
                    && (!Double.isFinite(stable) || middle > stable)) stable = middle;
        }
        List<Double> plateau = new ArrayList<>();
        if (Double.isFinite(stable)) for (double value : observed)
            if (Math.abs(value - stable) <= .05 * stable) plateau.add(value);
        return median(plateau.size() >= 3 ? plateau : observed);
    }

    private static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values); Collections.sort(sorted); int middle = sorted.size() / 2;
        return sorted.size() % 2 == 0 ? sorted.get(middle - 1) / 2 + sorted.get(middle) / 2 : sorted.get(middle);
    }

    public static String unit(List<Spot> spots, Measure measure, boolean fly) {
        fly |= measure.flyOnly;
        for (Spot spot : spots) {
            SpotMethodResult result = spot.getMethodMeasurements().get(measure.method);
            if (result != null && (fly || result.getQuantities().containsKey(measure.quantity)))
                return (fly ? result.getFlyEvidenceUnit() : result.getQuantity(measure.quantity).getUnit()).replace('_', ' ');
        }
        return "";
    }
}
