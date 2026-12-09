package plugins.fmp.multitools.service;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.*;
import icy.image.IcyBufferedImage;
import icy.type.DataType;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.*;

public class KymoDepositEvidenceTest {
    @ClassRule public static final plugins.fmp.multitools.test.InMemoryImageRule memory = new plugins.fmp.multitools.test.InMemoryImageRule();
    private IcyBufferedImage image() {
        IcyBufferedImage image = new IcyBufferedImage(20, 10, 3, DataType.UBYTE);
        for (int c = 0; c < 3; c++) { byte[] values = new byte[200]; Arrays.fill(values, (byte) 140); image.setDataXY(c, values); }
        return image;
    }
    private void pixel(IcyBufferedImage image, int x, int y, int r, int g, int b) {
        int[] rgb = {r, g, b}; for (int c = 0; c < 3; c++) ((byte[]) image.getDataXY(c))[y * 20 + x] = (byte) rgb[c];
    }
    private SpotMethodResult capture(IcyBufferedImage image) {
        image.dataChanged(); double[] times = new double[20]; for (int i = 0; i < times.length; i++) times[i] = i * 60;
        return KymoDepositEvidence.measure(new KymoDepositEvidence.CagePixels(image),
                new CageKymographSpotBands(new Spot(), 0, 10, false), times, "test-image");
    }
    @Test public void lowerInsectBandDoesNotInvalidateVisibleBlueFootprint() {
        IcyBufferedImage image = image();
        for (int x = 0; x < 20; x++) {
            for (int y = 2; y < 5; y++) pixel(image, x, y, 50, 140, 150);
            for (int y = 7; y < 10; y++) pixel(image, x, y, 0, 0, 0);
        }
        SpotMethodResult result = capture(image);
        assertEquals(1, result.getQuantity("blue_visibility").getRawValues()[10], 0);
        assertEquals(255 * (95.0 / 340 - .04), result.getQuantity(KymoDepositEvidence.QUANTITY).getRawValues()[10], 1e-12);
        assertEquals(0, result.getQuantity(KymoDepositEvidence.QUANTITY).getEffectiveFlags()[10]);
    }
    @Test public void sharedCagePixelsKeepStripColorsAndVerticalOffsets() {
        IcyBufferedImage image = image();
        pixel(image, 3, 2, 20, 60, 170);
        pixel(image, 3, 7, 120, 70, 10);
        image.dataChanged();
        KymoDepositEvidence.CagePixels pixels = new KymoDepositEvidence.CagePixels(image);
        double[] times = new double[20];
        for (int i = 0; i < times.length; i++) times[i] = i * 60;
        KymoDepositEvidence.Evidence top = KymoDepositEvidence.capture(pixels,
                new CageKymographSpotBands(new Spot(), 0, 5, false), times, "test-image");
        KymoDepositEvidence.Evidence bottom = KymoDepositEvidence.capture(pixels,
                new CageKymographSpotBands(new Spot(), 5, 10, false), times, "test-image");
        assertEquals(0xff143caa, top.strip.getRGB(3, 2));
        assertEquals(0xff78460a, bottom.strip.getRGB(3, 2));
    }

    @Test public void ringFootprintAllowsAGrayCenterAndNewBlueOutsideDoesNotBecomeFood() {
        IcyBufferedImage image = image();
        for (int x = 0; x < 10; x++) for (int y : new int[] {2, 3, 6, 7}) pixel(image, x, y, 50, 140, 150);
        for (int x = 12; x < 20; x++) for (int y = 8; y < 10; y++) pixel(image, x, y, 40, 150, 150);
        SpotMethodResult result = capture(image);
        assertTrue(result.getQuantity(KymoDepositEvidence.QUANTITY).getRawValues()[0] > 0);
        assertEquals(0, result.getQuantity(KymoDepositEvidence.QUANTITY).getRawValues()[15], 0);
        assertEquals(.2, result.getQuantity("new_blue_fraction").getRawValues()[15], 0);
        assertEquals(1, result.getQuantity("blue_visibility").getRawValues()[15], 0);
    }
    @Test public void completeMaskingCannotBecomeAnEmptyObservation() {
        IcyBufferedImage image = image();
        for (int x = 0; x < 20; x++) for (int y = 2; y < 5; y++) pixel(image, x, y, x < 10 ? 50 : 0, x < 10 ? 140 : 0, x < 10 ? 150 : 0);
        SpotMethodResult result = capture(image);
        assertTrue(Double.isNaN(result.getQuantity(KymoDepositEvidence.QUANTITY).getRawValues()[15]));
        assertEquals(SpotSampleFlags.OCCLUDED, result.getQuantity(KymoDepositEvidence.QUANTITY).getEffectiveFlags()[15] & SpotSampleFlags.OCCLUDED);
    }
    @Test public void faintBlueUnderShadowRetainsColorWithoutAcceptingBlackMasking() {
        IcyBufferedImage image = image();
        for (int x = 0; x < 20; x++) for (int y = 2; y < 5; y++) {
            if (x < 10) pixel(image, x, y, 50, 140, 150);
            else pixel(image, x, y, 10, 28, 30);
        }
        SpotMethodResult result = capture(image);
        assertEquals(1, result.getQuantity("blue_visibility").getRawValues()[15], 0);
        assertEquals(result.getQuantity(KymoDepositEvidence.QUANTITY).getRawValues()[0],
                result.getQuantity(KymoDepositEvidence.QUANTITY).getRawValues()[15], 1e-12);
    }
}
