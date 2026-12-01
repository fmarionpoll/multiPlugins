package plugins.fmp.multiSPOTS.dlg;

import java.awt.BasicStroke;
import java.awt.Color;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import plugins.fmp.multitools.tools.ColorUtils;

/** Shared stimulus legend and fly-trace conventions for measurement and fraction charts. */
public final class SpotChartStyle {
    private SpotChartStyle() { }
    public static final Color FLY_TRACE = Color.LIGHT_GRAY;
    public static Color color(Color color) { return color == null ? Color.GRAY : color; }
    public static String legendLabel(String stimulus, Color color) {
        String label = meaningful(stimulus);
        return label == null ? ColorUtils.getFriendlyColorName(color(color)) : label;
    }
    public static String legendKey(String stimulus, Color color) {
        String label = meaningful(stimulus);
        return (label == null ? "" : label) + "\n" + color(color).getRGB();
    }
    private static String meaningful(String stimulus) {
        String value = stimulus == null ? "" : stimulus.trim();
        return value.isEmpty() || "..".equals(value) ? null : value;
    }
    public static void paintFlyPresence(XYLineAndShapeRenderer renderer, int count) {
        for (int i = 0; i < count; i++) {
            renderer.setSeriesPaint(i, FLY_TRACE);
            renderer.setSeriesStroke(i, new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {3f, 3f}, 0f));
            renderer.setSeriesVisibleInLegend(i, false);
        }
    }
}
