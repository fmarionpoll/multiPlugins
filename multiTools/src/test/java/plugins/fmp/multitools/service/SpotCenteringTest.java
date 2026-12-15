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
