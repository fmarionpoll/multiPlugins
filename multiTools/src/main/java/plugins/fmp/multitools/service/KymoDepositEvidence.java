package plugins.fmp.multitools.service;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.*;
import icy.image.IcyBufferedImage;
import icy.type.collection.array.Array1DUtil;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;

/** Read-only spatial evidence: blue/cyan deposit footprint and dark masking are distinct row sets. */
public final class KymoDepositEvidence {
    public static final String QUANTITY = "blue_signal";
    private KymoDepositEvidence() { }
    public static final class Evidence {
        public final SpotMethodResult primary;
        public final BufferedImage strip;
        Evidence(SpotMethodResult primary, BufferedImage strip) { this.primary = primary; this.strip = strip; }
    }

    /** RGB planes shared by all spot bands from one cage image. */
    public static final class CagePixels {
        private final int width, height;
        private final int[] red, green, blue;

        public CagePixels(IcyBufferedImage image) {
            if (image.getSizeC() < 3)
                throw new IllegalArgumentException("Spatial kymograph evidence needs RGB pixels");
            width = image.getWidth();
            height = image.getHeight();
            red = Array1DUtil.arrayToIntArray(image.getDataXY(0), image.isSignedDataType());
            green = Array1DUtil.arrayToIntArray(image.getDataXY(1), image.isSignedDataType());
            blue = Array1DUtil.arrayToIntArray(image.getDataXY(2), image.isSignedDataType());
        }
    }

    public static Evidence capture(IcyBufferedImage image, CageKymographSpotBands band, double[] seconds, String imageFingerprint) {
        return capture(new CagePixels(image), band, seconds, imageFingerprint);
    }

    public static Evidence capture(CagePixels image, CageKymographSpotBands band, double[] seconds, String imageFingerprint) {
        return capture(image, band, seconds, imageFingerprint, true);
    }

    public static SpotMethodResult measure(CagePixels image, CageKymographSpotBands band, double[] seconds,
            String imageFingerprint) {
        return capture(image, band, seconds, imageFingerprint, false).primary;
    }

    private static Evidence capture(CagePixels image, CageKymographSpotBands band, double[] seconds,
            String imageFingerprint, boolean includePreview) {
        int width = image.width, y0 = Math.max(0, band.y0), y1 = Math.min(image.height, band.y1Exclusive), height = y1 - y0;
        if (height < 1 || width != seconds.length || band.geometryMissing)
            throw new IllegalArgumentException("Spatial kymograph evidence needs RGB pixels, a valid strip and its native clock");
        int[] red = image.red, green = image.green, blue = image.blue;
        BufferedImage preview = includePreview ? new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR) : null;
        byte[] previewPixels = preview == null ? null : ((DataBufferByte) preview.getRaster().getDataBuffer()).getData();
        boolean[] footprint = new boolean[height]; int footprintRows = 0;
        int initialColumns = Math.min(width, Math.max(3, (int) Math.ceil(width * .15)));
        boolean rgb8 = true;
        for (int row = 0; row < height; row++) {
            List<Double> color = new ArrayList<>(); int persistence = 0, longest = 0;
            for (int x = 0; x < width; x++) {
                int p = (row + y0) * width + x;
                if (red[p] < 0 || red[p] > 255 || green[p] < 0 || green[p] > 255 || blue[p] < 0 || blue[p] > 255) rgb8 = false;
                if (previewPixels != null) {
                    int pixel = 3 * (row * width + x);
                    previewPixels[pixel] = (byte) clamp(blue[p]);
                    previewPixels[pixel + 1] = (byte) clamp(green[p]);
                    previewPixels[pixel + 2] = (byte) clamp(red[p]);
                }
                if (x >= initialColumns) continue;
                double excess = (green[p] + blue[p]) / 2.0 - red[p];
                if (red[p] + green[p] + blue[p] >= 90 && excess > 12) {
                    color.add(excess); longest = Math.max(longest, ++persistence);
                } else persistence = 0;
            }
            footprint[row] = longest >= 2 && SpotSecondaryCalculator.quantile(color, .5) > 12;
            if (footprint[row]) footprintRows++;
        }
        SpotMethodRecording recording = new SpotMethodRecording(SpotMeasurementMethod.VERTICAL_LINE, seconds, "footprint_occupancy_fraction")
                .parameter("implementation", "KymoDepositEvidence_v1").parameter("image_sha256", imageFingerprint)
                .parameter("footprint", "two adjacent blue/cyan samples per row in initial 15 percent of columns; ring shapes allowed")
                .parameter("blue_metric", "255*max(0,((G+B)/2-R)/(R+G+B)-0.04), RGB8")
                .parameter("dark_rgb_sum", "90").parameter("minimum_visible_fraction", "0.25")
                .parameter("faint_blue_visibility", "RGB sum >= 40 and blue excess / RGB sum > 0.06")
                .parameter("footprint_rows", Integer.toString(footprintRows))
                .quantity(QUANTITY, "chromaticity_units_per_visible_footprint_row")
                .quantity("blue_visibility", "fraction").quantity("new_blue_fraction", "fraction");
        for (int x = 0; x < width; x++) {
            int visible = 0, novel = 0; double sum = 0;
            for (int row = 0; row < height; row++) {
                int p = (row + y0) * width + x;
                double brightness = red[p] + green[p] + blue[p];
                double excess = brightness > 0 ? ((green[p] + blue[p]) / 2.0 - red[p]) / brightness : 0;
                boolean dark = brightness < 90 && !(brightness >= 40 && excess > .06);
                double color = 255 * Math.max(0, excess - .04);
                if (footprint[row] && !dark) { visible++; sum += color; }
                if (!footprint[row] && !dark && color > 0) novel++;
            }
            double visibility = footprintRows > 0 ? visible / (double) footprintRows : Double.NaN;
            int flags = !rgb8 || footprintRows < 2 ? SpotSampleFlags.QUALITY_UNKNOWN
                    : visibility < .25 ? SpotSampleFlags.OCCLUDED : 0;
            recording.recordFlyEvidence(x, Double.isFinite(visibility) ? 1 - visibility : Double.NaN);
            recording.record(QUANTITY, x, visible > 0 && rgb8 ? sum / visible : Double.NaN, flags);
            recording.record("blue_visibility", x, visibility, flags);
            recording.record("new_blue_fraction", x, novel / (double) height, !rgb8 ? SpotSampleFlags.QUALITY_UNKNOWN : 0);
        }
        return new Evidence(recording.build(), preview);
    }
    private static int clamp(int value) { return Math.max(0, Math.min(255, value)); }
}
