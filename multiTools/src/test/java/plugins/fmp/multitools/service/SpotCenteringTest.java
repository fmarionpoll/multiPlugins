package plugins.fmp.multitools.service;

import static org.junit.Assert.*;

import java.awt.geom.Rectangle2D;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class SpotCenteringTest {
    private static final int SIDE = 80;
    private static final int BLUE = 0x0088AA;

    private static SpotCentering track() {
        return new SpotCentering(new Rectangle2D.Double(28, 28, 24, 24));
    }

    private static int[] disk(int dx, int radius) {
        int[] rgb = new int[SIDE * SIDE];
        Arrays.fill(rgb, 0xAAAAAA);
        for (int y = 0; y < SIDE; y++)
            for (int x = 0; x < SIDE; x++)
                if (Math.hypot(x + .5 - 40 - dx, y + .5 - 40) <= radius) rgb[y * SIDE + x] = BLUE;
        return rgb;
    }

    @Test public void singleFrameFindsBlueOutsideEllipseWithoutChangingBounds() {
        SpotCentering t = track();
        t.observe(27, SIDE, SIDE, disk(6, 9));
        SpotCentering.Result r = t.result();
        assertTrue(r.canApply);
        assertEquals(27, r.frame);
        assertEquals(6, r.dx);
        assertEquals(0, r.dy);
        assertTrue(r.coverage < .98);
        assertEquals(1, r.shiftedCoverage, 0);
        assertEquals(40, t.bounds.getCenterX(), 0);
    }

    @Test public void containedSpotMayHavePoorStrip() {
        SpotCentering t = track();
        t.observe(0, SIDE, SIDE, disk(-6, 5));
        SpotCentering.Result r = t.result();
        assertEquals(1, r.coverage, 0);
        assertTrue(r.strip < .85);
        assertTrue(r.canApply);
        assertEquals(-6, r.dx);
        assertEquals(1, r.shiftedStrip, 0);
    }

    @Test public void masksLeaveGapsAndDoNotDragTheCenter() {
        SpotCentering t = track();
        for (int i = 0; i < 8; i++)
            t.observe(i, SIDE, SIDE, i == 2 ? new int[SIDE * SIDE] : disk(6, 9));
        assertEquals(7, t.result().usable);
        assertTrue(Double.isNaN(t.offsets(true)[2]));
        assertEquals(6, t.offsets(true)[3], 0);
        assertTrue(t.result().canApply);
    }

    @Test public void clippedNeighbourDoesNotChangeScoresOrRejectTheDeposit() {
        SpotCentering clean = track(), noisy = track();
        int[] image = disk(3, 6);
        clean.observe(0, SIDE, SIDE, image);
        for (int y = 35; y < 45; y++) Arrays.fill(image, y * SIDE + 20, y * SIDE + 28, BLUE);
        noisy.observe(0, SIDE, SIDE, image);
        assertEquals(1, noisy.result().usable);
        assertEquals(3, noisy.offsets(true)[0], 0);
        assertEquals(clean.result().coverage, noisy.result().coverage, 0);
        assertEquals(clean.result().strip, noisy.result().strip, 0);
        assertArrayEquals(clean.areas(), noisy.areas(), 0);
    }

    @Test public void areaSeparatesSmallRemnantsAbsenceAndObstruction() {
        SpotCentering t = track();
        t.observe(0, SIDE, SIDE, disk(0, 3));
        t.observe(1, SIDE, SIDE, disk(0, 0));
        t.observe(2, SIDE, SIDE, new int[SIDE * SIDE]);
        assertArrayEquals(new double[] { 32, 0, Double.NaN }, t.areas(), 0);
        assertEquals(0, t.result().usable);
    }

    @Test public void displacedFlecksAreSeparateWhileTheFootprintIsStillTracked() {
        SpotCentering t = track();
        for (int i = 0; i <= 60; i++) t.observe(i, SIDE, SIDE, disk(-3, 4));
        t.observe(61, SIDE, SIDE, disk(-3, 3));
        t.observe(62, SIDE, SIDE, disk(7, 4));
        t.observe(63, SIDE, SIDE, disk(16, 4));
        t.observe(64, SIDE, SIDE, disk(1, 5));
        assertEquals(61, t.result().usable);
        assertEquals(0, t.areas()[62], 0);
        assertEquals(0, t.areas()[63], 0);
        assertEquals(7, t.additionalOffsets(true)[62], 0);
        assertEquals(16, t.additionalOffsets(true)[63], 0);
        assertTrue(t.areas()[64] > 0 && t.areas()[64] < SpotCentering.MIN_AREA);
        assertEquals(-1, t.disappearanceFrame());
    }

    @Test public void confirmedLossSeparatesEvenAnIdenticalReappearance() {
        SpotCentering t = track();
        for (int i = 0; i < 7; i++) t.observe(i, SIDE, SIDE, disk(3, 6));
        SpotCentering.Result initial = t.result();
        t.observe(7, SIDE, SIDE, disk(0, 0));
        t.observe(8, SIDE, SIDE, new int[SIDE * SIDE]);
        t.observe(9, SIDE, SIDE, disk(0, 0));
        assertEquals(-1, t.disappearanceFrame());
        t.observe(10, SIDE, SIDE, disk(0, 0));
        t.observe(11, SIDE, SIDE, disk(3, 6));
        assertEquals(10, t.disappearanceFrame());
        assertTrue(Double.isNaN(t.areas()[8]));
        assertEquals(0, t.areas()[11], 0);
        assertTrue(Double.isNaN(t.offsets(true)[11]));
        assertEquals(3, t.additionalOffsets(true)[11], 0);
        assertEquals(t.areas()[0], t.additionalAreas()[11], 0);
        assertEquals(t.areas()[0], t.additionalPixels(11).cardinality(), 0);
        assertEquals(initial.usable, t.result().usable);
        assertEquals(initial.coverage, t.result().coverage, 0);
    }

    @Test public void openingBlanksAndShortInterruptionsDoNotEndTracking() {
        SpotCentering t = track();
        for (int i = 0; i < 4; i++) t.observe(i, SIDE, SIDE, disk(0, 0));
        for (int i = 4; i < 9; i++) t.observe(i, SIDE, SIDE, disk(0, 5));
        for (int i = 9; i < 14; i++) t.observe(i, SIDE, SIDE, disk(0, i == 11 ? 2 : 0));
        t.observe(14, SIDE, SIDE, disk(0, 5));
        assertEquals(-1, t.disappearanceFrame());
        assertEquals(0, t.offsets(true)[14], 0);
        assertTrue(Double.isNaN(t.additionalAreas()[14]));
    }

    @Test public void newlyVisibleNeighbourCanCoexistWithTheOriginal() {
        SpotCentering t = track();
        for (int i = 0; i <= 60; i++) t.observe(i, SIDE, SIDE, disk(0, 5));
        int[] image = disk(0, 5);
        for (int y = 35; y < 45; y++) Arrays.fill(image, y * SIDE + 20, y * SIDE + 28, BLUE);
        t.observe(61, SIDE, SIDE, image);
        assertEquals(0, t.offsets(true)[61], 0);
        assertEquals(80, t.additionalAreas()[61], 0);
        assertEquals(-16, t.additionalOffsets(true)[61], 0);
        assertEquals(62, t.result().usable);
    }

    @Test public void separatedRemnantsInsideTheFootprintStillCountTogether() {
        SpotCentering t = track();
        for (int i = 0; i <= 60; i++) t.observe(i, SIDE, SIDE, disk(0, 7));
        int[] image = disk(0, 0);
        for (int y = 37; y < 43; y++) {
            Arrays.fill(image, y * SIDE + 35, y * SIDE + 39, BLUE);
            Arrays.fill(image, y * SIDE + 41, y * SIDE + 45, BLUE);
        }
        t.observe(61, SIDE, SIDE, image);
        assertEquals(48, t.areas()[61], 0);
        assertEquals(0, t.offsets(true)[61], 0);
    }

    @Test public void laterMotionCanVetoButCannotRedefineTheInitialCenter() {
        SpotCentering t = track();
        for (int i = 0; i < 20; i++) t.observe(i, SIDE, SIDE, disk(i < 7 ? 6 : -6, 9));
        SpotCentering.Result r = t.result();
        assertEquals(6, r.dx);
        assertFalse(r.canApply);
        assertTrue(r.shiftedCoverage < r.coverage);
    }

    @Test public void earlyLossAndUnusableFramesRequireInspection() {
        SpotCentering t = track();
        t.observe(0, SIDE, SIDE, disk(6, 9));
        for (int i = 1; i < 7; i++) t.observe(i, SIDE, SIDE, disk(6, 5));
        assertFalse(t.result().canApply);
        assertEquals("Early area change", t.result().status);
        SpotCentering empty = track();
        empty.observe(0, SIDE, SIDE, new int[SIDE * SIDE]);
        assertFalse(empty.result().canApply);
        assertTrue(Double.isNaN(empty.result().coverage));
    }

    @Test public void sharedMotionUsesSettledOffsetAndLeavesOpeningFramesAlone() {
        List<SpotCentering> tracks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            SpotCentering t = track();
            for (int frame = 0; frame < 90; frame++)
                t.observe(frame, SIDE, SIDE, disk(frame < 12 ? 0 : i == 5 ? -5 : 5, 8));
            tracks.add(t);
        }
        SpotCentering.Motion motion = SpotCentering.detectMotion(tracks, 90);
        assertEquals(12, motion.start);
        SpotCentering.Result r = tracks.get(0).result(motion, 0, 0, 0);
        assertTrue(r.canApply);
        assertEquals(12, r.start);
        assertEquals(5, r.dx);
        assertEquals(1, r.minShiftedCoverage, 0);
        assertTrue(r.shiftedStrip > r.strip);
        SpotCentering.Result outlier = tracks.get(5).result(motion, 0, 0, 0);
        assertFalse(outlier.canApply);
        assertTrue(outlier.manual);
        SpotCentering.Result repeated = tracks.get(0).result(motion, 12, 5, 0);
        assertFalse(repeated.canApply);
        assertFalse(repeated.manual);
        assertEquals(1, repeated.coverage, 0);
        assertEquals(0, SpotCentering.detectMotion(tracks.subList(0, 1), 90).start);
    }

    @Test public void isolatedBadFrameRemainsVisibleWithoutVetoingTheShift() {
        SpotCentering t = track();
        for (int frame = 0; frame < 40; frame++)
            t.observe(frame, SIDE, SIDE, disk(frame == 30 ? -6 : 6, 9));
        SpotCentering.Result r = t.result();
        assertTrue(r.canApply);
        assertEquals(1, r.shiftedCoverage, 0);
        assertTrue(r.minShiftedCoverage < .98);
        assertEquals(0, r.start);
    }

    @Test public void opticalContrastsKeepTheOpeningFootprintAfterFadingAndObstruction() {
        SpotCentering t = track();
        SpotCenteringSignals signals = new SpotCenteringSignals(t, 11, 0, 0, 0);
        for (int i = 0; i < 11; i++) {
            int[] image = disk(0, 5);
            if (i == 7) {
                for (int p = 0; p < image.length; p++)
                    if (image[p] == BLUE) image[p] = 0x5599AA; // Halfway to the grey background.
            }
            if (i == 8) Arrays.fill(image, 0xAAAAAA);
            if (i == 9) Arrays.fill(image, 0);
            if (i == 10) {
                // A coloured substrate invalidates the background, even with a usable centroid.
                for (int p = 0; p < image.length; p++)
                    if (image[p] != BLUE) image[p] = 0xEE8888;
            }
            t.observe(i, SIDE, SIDE, image);
            signals.observe(i, SIDE, image);
        }
        assertEquals(80, signals.footprint(0).cardinality());
        assertEquals(signals.footprint(0), signals.footprint(8));
        assertFalse(signals.background(0).intersects(signals.footprint(0)));
        assertTrue(signals.background(0).cardinality() >= 50);
        for (double[] values : new double[][] { signals.greyPercent(), signals.rgbPercent() }) {
            assertEquals(100, values[0], 1e-8);
            assertEquals(50, values[7], 1e-8);
            assertEquals(0, values[8], 1e-8);
            assertTrue(Double.isNaN(values[9]));
            assertTrue(Double.isNaN(values[10]));
        }
    }

    @Test public void savedTranslationMovesBothOpticalRegions() {
        SpotCentering t = track();
        SpotCenteringSignals signals = new SpotCenteringSignals(t, 10, 4, 5, 0);
        for (int i = 0; i < 10; i++) {
            int[] image = disk(i < 4 ? 0 : 5, 5);
            t.observe(i, SIDE, SIDE, image);
            signals.observe(i, SIDE, image);
        }
        assertEquals(signals.footprint(0).nextSetBit(0) + 5, signals.footprint(4).nextSetBit(0));
        assertEquals(signals.background(0).nextSetBit(0) + 5, signals.background(4).nextSetBit(0));
        assertEquals(100, signals.greyPercent()[4], 1e-8);
        assertEquals(100, signals.rgbPercent()[9], 1e-8);
    }

    @Test public void missingOpeningDepositCannotBeReplacedByALateFleck() {
        SpotCentering t = track();
        SpotCenteringSignals signals = new SpotCenteringSignals(t, 40, 0, 0, 0);
        for (int i = 0; i < 40; i++) {
            int[] image = disk(0, i < 30 ? 0 : 5);
            t.observe(i, SIDE, SIDE, image);
            signals.observe(i, SIDE, image);
        }
        assertTrue(signals.footprint(39).isEmpty());
        assertTrue(Double.isNaN(signals.greyPercent()[39]));
        assertTrue(Double.isNaN(signals.rgbPercent()[39]));
    }

    @Test public void crossCanReturnToItsOriginalPixelsAfterCalibration() {
        SpotLineDeficitAnalyzer.Layout layout = new SpotLineDeficitAnalyzer.Layout(10, 1,
                new int[][] { { 19, 20 } }, new int[][] { { 12, 13 } });
        layout.translateCross(0, 2, 1, 10);
        assertArrayEquals(new int[] { 24, 25 }, layout.spotPix[0]);
        assertArrayEquals(new int[] { -1, 32 }, layout.flankPix[0]);
        layout.translateCross(0, 0, 0, 10);
        assertArrayEquals(new int[] { 12, 13 }, layout.spotPix[0]);
        assertArrayEquals(new int[] { 19, 20 }, layout.flankPix[0]);
    }
}
