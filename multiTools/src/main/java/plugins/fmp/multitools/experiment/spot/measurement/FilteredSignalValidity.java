package plugins.fmp.multitools.experiment.spot.measurement;

/** Quantity-specific validity; acquisition values and recorded insect evidence remain unchanged. */
public final class FilteredSignalValidity {
    private FilteredSignalValidity() { }

    public static boolean supports(SpotMethodResult result, String quantity) {
        return result.getMethod() == SpotMeasurementMethod.FILTER && "thresholded_signal".equals(quantity)
                && "covered_pixels".equals(result.getFlyEvidenceUnit()) && minimumFlyPixels(result) > 0;
    }

    public static int[] flags(SpotMethodResult result, String quantity) {
        SpotMeasuredQuantity measured = result.getQuantity(quantity);
        int[] flags = measured.getEffectiveFlags();
        if (!supports(result, quantity)) return flags;
        double[] raw = measured.getRawValues(), fly = result.getFlyEvidence();
        double minimum = minimumFlyPixels(result), anchor = Double.NaN;
        for (int i = 0; i < flags.length; i++)
            if (!Double.isFinite(fly[i]) || fly[i] < 0 || fly[i] >= minimum) flags[i] |= SpotSampleFlags.OCCLUDED;
        for (int i = 0; i < raw.length; i++) {
            if (flags[i] != 0 || !Double.isFinite(fly[i]) || fly[i] < 0 || fly[i] >= minimum) continue;
            // A clear empty beginning must not become an intact deposit merely because color appears later.
            if (!(raw[i] > 0)) return flags;
            anchor = raw[i]; break;
        }
        if (!Double.isFinite(anchor)) return flags;
        // Dark pixels at the ROI margin need not hide the deposit. Require a coherent run
        // close to an independently clear observation, rather than clearing every fly flag.
        int start = 0;
        while (start < raw.length) {
            if (!nearAnchor(raw[start], fly[start], flags[start], anchor)) { start++; continue; }
            int end = start + 1;
            while (end < raw.length && nearAnchor(raw[end], fly[end], flags[end], anchor)) end++;
            if (end - start >= 3)
                for (int i = start; i < end; i++) if (flags[i] == SpotSampleFlags.OCCLUDED) flags[i] = 0;
            start = end;
        }
        return flags;
    }

    private static boolean nearAnchor(double value, double fly, int flags, double anchor) {
        return (flags == 0 || flags == SpotSampleFlags.OCCLUDED) && Double.isFinite(fly) && fly >= 0
                && Double.isFinite(value) && value > 0 && Math.abs(value - anchor) <= .1 * anchor;
    }

    private static double minimumFlyPixels(SpotMethodResult result) {
        try {
            double minimum = Double.parseDouble(result.getParameters().getOrDefault("minimum_fly_pixels", "NaN"));
            return Double.isFinite(minimum) && minimum > 0 ? minimum : Double.NaN;
        } catch (NumberFormatException ex) { return Double.NaN; }
    }
}
