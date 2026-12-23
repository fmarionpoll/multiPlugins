package plugins.fmp.multitools.service;

import java.util.Arrays;
import java.util.BitSet;

/** Optical contrasts for the centering preview. Does not modify the centering track. */
public final class SpotCenteringSignals {
    private static final int OPENING = 30, TARGET = 7, SECTORS = 8;
    private static final int MIN_BACKGROUND = 50;
    private final SpotCentering track;
    private final int size, start, dx, dy;
    private final double[] grey, rgb;
    private final BitSet footprint = new BitSet(), ring = new BitSet();
    private final int[] votes;
    private final int[][] opening;
    private final BitSet references = new BitSet();
    private final double[] baseline = new double[3];
    private final int[] sector;
    private int[][][] channels;
    private boolean ready;
    private double norm, mean;

    public SpotCenteringSignals(SpotCentering track, int frames, int start, int dx, int dy) {
        this.track = track;
        this.size = track.size;
        this.start = start;
        this.dx = dx;
        this.dy = dy;
        opening = new int[Math.min(frames, OPENING)][];
        votes = new int[size * size];
        sector = new int[size * size];
        grey = new double[frames];
        rgb = new double[frames];
        Arrays.fill(grey, Double.NaN);
        Arrays.fill(rgb, Double.NaN);
    }

    public double[] greyPercent() { return grey.clone(); }
    public double[] rgbPercent() { return rgb.clone(); }
    public BitSet footprint(int t) { return translate(footprint, t, 1); }
    public BitSet background(int t) { return translate(ring, t, 1); }

    private boolean shifted(int t) { return start > 0 && t >= start; }

    private BitSet translate(BitSet mask, int t, int direction) {
        if (!shifted(t)) return (BitSet) mask.clone();
        BitSet moved = new BitSet();
        for (int p = mask.nextSetBit(0); p >= 0; p = mask.nextSetBit(p + 1)) {
            int x = p % size + direction * dx, y = p / size + direction * dy;
            if (x >= 0 && x < size && y >= 0 && y < size) moved.set(y * size + x);
        }
        return moved;
    }

    /** Called once immediately after track.observe, using the same camera pixels. */
    public void observe(int t, int width, int[] pixels) {
        if (ready) {
            if (track.lastFrameReliable() && norm > 0)
                measure(t, contrast(t, pixels, track.top * width + track.left, width));
            return;
        }
        if (track.lastFrameReliable()) {
            int[] crop = opening[t] = new int[size * size];
            for (int y = 0; y < size; y++)
                System.arraycopy(pixels, (track.top + y) * width + track.left, crop, y * size, size);
            BitSet mask = track.lastCentroidMask();
            if (mask != null) {
                references.set(t);
                BitSet base = translate(mask, t, -1);
                for (int p = base.nextSetBit(0); p >= 0; p = base.nextSetBit(p + 1)) votes[p]++;
            }
        }
        if (references.cardinality() == TARGET || t + 1 == opening.length) {
            ready = true;
            initialize();
            Arrays.fill(opening, null);
        }
    }

    private void initialize() {
        int n = references.cardinality();
        if (n < Math.min(4, grey.length)) return;
        double cx = 0, cy = 0;
        for (int p = 0; p < votes.length; p++) {
            if (votes[p] * 2 <= n) continue;
            footprint.set(p);
            cx += p % size;
            cy += p / size;
        }
        int area = footprint.cardinality();
        if (area < SpotCentering.MIN_AREA / 2) {
            footprint.clear();
            return;
        }
        buildRing(cx / area, cy / area);
        double[][] contrasts = new double[opening.length][];
        double[][] reference = new double[3][n];
        int used = 0;
        for (int t = 0; t < opening.length; t++) {
            if (opening[t] == null) continue;
            double[] c = contrasts[t] = contrast(t, opening[t], 0, size);
            if (c == null || !references.get(t)) continue;
            for (int k = 0; k < 3; k++) reference[k][used] = c[k];
            used++;
        }
        if (used < Math.min(4, grey.length)) return;
        for (int k = 0; k < 3; k++) {
            Arrays.sort(reference[k], 0, used);
            baseline[k] = (reference[k][(used - 1) / 2] + reference[k][used / 2]) / 2;
            mean += baseline[k] / 3;
            norm += baseline[k] * baseline[k];
        }
        for (int t = 0; t < contrasts.length; t++) measure(t, contrasts[t]);
    }

    // Euclidean dilation of the actual footprint, independent of the ellipse.
    private void buildRing(double cx, double cy) {
        BitSet margin = new BitSet();
        for (int p = footprint.nextSetBit(0); p >= 0; p = footprint.nextSetBit(p + 1)) {
            for (int v = -6; v <= 6; v++) for (int u = -6; u <= 6; u++) {
                int x = p % size + u, y = p / size + v, d = u * u + v * v;
                if (x < 0 || y < 0 || x >= size || y >= size || d > 36) continue;
                ring.set(y * size + x);
                if (d <= 4) margin.set(y * size + x);
            }
        }
        ring.andNot(margin);
        int[] counts = new int[SECTORS];
        for (int p = ring.nextSetBit(0); p >= 0; p = ring.nextSetBit(p + 1)) {
            double angle = Math.atan2(p / size - cy, p % size - cx) + Math.PI;
            sector[p] = (int) (angle * SECTORS / (2 * Math.PI)) % SECTORS;
            counts[sector[p]]++;
        }
        channels = new int[SECTORS][][];
        for (int s = 0; s < SECTORS; s++) channels[s] = new int[3][counts[s]];
    }

    private int index(int p, int t, int offset, int stride) {
        int x = p % size, y = p / size;
        if (shifted(t)) { x += dx; y += dy; }
        return x < 0 || y < 0 || x >= size || y >= size ? -1 : offset + y * stride + x;
    }

    private double[] contrast(int t, int[] pixels, int offset, int stride) {
        double[] c = new double[3];
        for (int p = footprint.nextSetBit(0); p >= 0; p = footprint.nextSetBit(p + 1)) {
            int i = index(p, t, offset, stride);
            if (i < 0) return null;
            int pixel = pixels[i];
            for (int k = 0; k < 3; k++) c[k] += (pixel >> (16 - k * 8)) & 255;
        }
        for (int k = 0; k < 3; k++) c[k] /= footprint.cardinality();
        int[] count = new int[SECTORS];
        int total = 0;
        for (int p = ring.nextSetBit(0); p >= 0; p = ring.nextSetBit(p + 1)) {
            int i = index(p, t, offset, stride);
            if (i < 0) continue;
            int r = (pixels[i] >> 16) & 255, g = (pixels[i] >> 8) & 255, b = pixels[i] & 255;
            if (b < 50 || g + b - 2 * r > 30 ||
                    Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 30) continue;
            int s = sector[p], j = count[s]++;
            channels[s][0][j] = r;
            channels[s][1][j] = g;
            channels[s][2][j] = b;
            total++;
        }
        if (total < MIN_BACKGROUND) return null;
        for (int s = 0; s < SECTORS; s++) {
            int n = count[s];
            if (n < 3) return null;
            for (int k = 0; k < 3; k++) {
                int[] values = channels[s][k];
                Arrays.sort(values, 0, n);
                c[k] -= (values[(n - 1) / 2] + values[n / 2]) / (2.0 * SECTORS);
            }
        }
        return c;
    }

    private void measure(int t, double[] c) {
        if (c == null) return;
        // Suppress unstable denominators. Keep signed values and excursions above 100%.
        if (Math.abs(mean) >= 1) grey[t] = 100 * (c[0] + c[1] + c[2]) / (3 * mean);
        if (norm >= 1) rgb[t] = 100 * (c[0] * baseline[0] + c[1] * baseline[1] + c[2] * baseline[2]) / norm;
    }
}
