package plugins.fmp.multitools.service;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/** Measures an elliptical spot without changing the ROI or following a shrinking deposit. */
public final class SpotCentering {
    private static final int MAX_SHIFT = 8;
    public static final int MIN_AREA = 40;
    private static final int EMPTY_CONFIRMATIONS = 3;
    private static final double REQUIRED_COVERAGE = .98;
    private static final double REQUIRED_STRIP = .85;
    private static final int STRIP_RADIUS = 3;

    public final Rectangle2D bounds;
    public final int left, top, size;
    private final List<Sample> samples = new ArrayList<>();
    private final List<Sample> additional = new ArrayList<>();
    private final BitSet openingBlue = new BitSet();
    private int emptyRun;
    private int disappearance = -1;
    private final List<Integer> areas = new ArrayList<>();
    private final int[] queue;
    private BitSet footprint;
    private int frames;
    private BufferedImage preview;
    private int previewT;
    private double worstQuality = Double.POSITIVE_INFINITY;

    private static final class Sample {
        int frame;
        final BitSet blue = new BitSet();
        double dx, dy;
        int bestStrip;
    }

    /** A missing observation leaves a gap in the trajectory. */
    public double[] offsets(boolean horizontal) {
        return offsets(samples, horizontal);
    }

    public double[] additionalOffsets(boolean horizontal) {
        return offsets(additional, horizontal);
    }

    public double[] additionalAreas() {
        double[] values = new double[frames];
        Arrays.fill(values, Double.NaN);
        for (Sample sample : additional) values[sample.frame] = sample.blue.cardinality();
        return values;
    }

    public BitSet additionalPixels(int frame) {
        for (Sample sample : additional)
            if (sample.frame == frame) return (BitSet) sample.blue.clone();
        return new BitSet();
    }

    /** Zero-based confirmation frame, or -1 while the original is still being tracked. */
    public int disappearanceFrame() {
        return disappearance;
    }

    boolean lastFrameReliable() {
        return frames > 0 && areas.get(frames - 1) != null;
    }

    BitSet lastCentroidMask() {
        if (samples.isEmpty()) return null;
        Sample last = samples.get(samples.size() - 1);
        return last.frame == frames - 1 ? (BitSet) last.blue.clone() : null;
    }

    private double[] offsets(List<Sample> observations, boolean horizontal) {
        double[] values = new double[frames];
        Arrays.fill(values, Double.NaN);
        for (Sample sample : observations)
            if (sample.blue.cardinality() >= MIN_AREA)
                values[sample.frame] = horizontal ? sample.dx : sample.dy;
        return values;
    }

    public static final class Result {
        public final int dx, dy, usable, total, frame, start;
        public final double minCoverage, minShiftedCoverage, minStrip, minShiftedStrip;
        public final double coverage, shiftedCoverage, strip, shiftedStrip;
        public final String status;
        public final boolean canApply, manual;
        public final BufferedImage image;

        private Result(SpotCentering track, int dx, int dy, int start, double[] scores, String status,
                boolean canApply, boolean manual) {
            this.start = start;
            this.manual = manual;
            minCoverage = scores[4];
            minShiftedCoverage = scores[5];
            minStrip = scores[6];
            minShiftedStrip = scores[7];
            this.dx = dx;
            this.dy = dy;
            this.status = status;
            this.canApply = canApply;
            usable = track.samples.size();
            total = track.frames;
            frame = track.previewT;
            image = track.preview;
            coverage = scores[0];
            shiftedCoverage = scores[1];
            strip = scores[2];
            shiftedStrip = scores[3];
        }
    }

    public SpotCentering(Rectangle2D ellipse) {
        if (ellipse.isEmpty()) throw new IllegalArgumentException("Invalid spot bounds");
        bounds = (Rectangle2D) ellipse.clone();
        int radius = (int) Math.ceil(Math.max(bounds.getWidth(), bounds.getHeight()) / 2) + MAX_SHIFT;
        size = 2 * radius + 1;
        queue = new int[size * size];
        left = (int) Math.floor(bounds.getCenterX()) - radius;
        top = (int) Math.floor(bounds.getCenterY()) - radius;
    }

    /** RGB values are packed as 0xRRGGBB. Retain one thumbnail and compact masks only. */
    public void observe(int t, int width, int height, int[] rgb) {
        frames++;
        areas.add(null);
        if (left < 0 || top < 0 || left + size > width || top + size > height) return;
        Sample sample = new Sample();
        sample.frame = frames - 1;
        int dark = 0;
        BitSet candidates = new BitSet();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int pixel = rgb[(top + y) * width + left + x];
                int r = (pixel >> 16) & 255, g = (pixel >> 8) & 255, b = pixel & 255;
                double dx = left + x + .5 - bounds.getCenterX();
                double dy = top + y + .5 - bounds.getCenterY();
                if (b < 50 && inside(dx, dy)) dark++;
                if (r + g + b < 90 || g + b - 2 * r <= 30) continue;
                candidates.set(y * size + x);
            }
        }
        if (preview == null) capture(t, rgb, width);
        if (dark > .08 * Math.PI * bounds.getWidth() * bounds.getHeight() / 4) return;
        // Allow shared camera motion to settle before locking the spatial reference.
        if (sample.frame > MOTION_LIMIT && footprint == null) lockFootprint();
        if (sample.frame <= MOTION_LIMIT) openingBlue.or(candidates);
        BitSet extra = new BitSet();
        selectDeposit(candidates, sample.blue, extra);
        int count = sample.blue.cardinality(), border = 0;
        int[] columns = new int[size];
        for (int p = sample.blue.nextSetBit(0); p >= 0; p = sample.blue.nextSetBit(p + 1)) {
            int x = p % size, y = p / size;
            if (x == 0 || y == 0 || x == size - 1 || y == size - 1) border++;
            columns[x]++;
            sample.dx += left + x + .5 - bounds.getCenterX();
            sample.dy += top + y + .5 - bounds.getCenterY();
        }
        if (border > 3) return;
        // Only reliable zeroes count. A small remnant interrupts the run, an obstruction pauses it.
        if (disappearance < 0 && samples.size() >= EMPTY_CONFIRMATIONS) {
            emptyRun = count == 0 ? emptyRun + 1 : 0;
            if (emptyRun == EMPTY_CONFIRMATIONS) disappearance = sample.frame;
        }
        if (!extra.isEmpty()) recordAdditional(sample.frame, extra);
        areas.set(sample.frame, count);
        if (count < MIN_AREA) return;
        sample.dx /= count;
        sample.dy /= count;
        int sum = 0;
        for (int x = 0; x < size; x++) {
            sum += columns[x];
            if (x > 2 * STRIP_RADIUS) sum -= columns[x - 2 * STRIP_RADIUS - 1];
            sample.bestStrip = Math.max(sum, sample.bestStrip);
        }
        samples.add(sample);
        double quality = Math.min(coverage(sample, 0, 0, false), coverage(sample, 0, 0, true));
        if (quality < worstQuality) {
            worstQuality = quality;
            capture(t, rgb, width);
        }
    }

    private static final int MOTION_LIMIT = 60;

    private void lockFootprint() {
        if (samples.size() < 4) return;
        int n = Math.min(7, samples.size());
        int[] votes = new int[size * size];
        for (int i = samples.size() - n; i < samples.size(); i++) {
            BitSet mask = samples.get(i).blue;
            for (int p = mask.nextSetBit(0); p >= 0; p = mask.nextSetBit(p + 1)) votes[p]++;
        }
        BitSet stable = new BitSet();
        for (int p = 0; p < votes.length; p++)
            if (votes[p] > n / 2) stable.set(p);
        if (stable.cardinality() >= MIN_AREA / 2) footprint = stable;
    }

    // Flood-fill before checking the search border. A clipped neighbour must not veto the deposit.
    private void selectDeposit(BitSet pending, BitSet selected, BitSet extra) {
        int best = 0;
        for (int seed = pending.nextSetBit(0); seed >= 0; seed = pending.nextSetBit(seed + 1)) {
            queue[0] = seed;
            pending.clear(seed);
            int end = 1, overlap = 0;
            for (int j = 0; j < end; j++) {
                int p = queue[j], x = p % size, y = p / size;
                if (footprint == null ? inside(left + x + .5 - bounds.getCenterX(),
                        top + y + .5 - bounds.getCenterY()) : footprint.get(p)) overlap++;
                for (int v = Math.max(0, y - 1); v <= Math.min(size - 1, y + 1); v++)
                    for (int u = Math.max(0, x - 1); u <= Math.min(size - 1, x + 1); u++) {
                        int neighbour = v * size + u;
                        if (pending.get(neighbour)) {
                            pending.clear(neighbour);
                            queue[end++] = neighbour;
                        }
                    }
            }
            if (disappearance >= 0) {
                // Once lost, even a new component in exactly the same place is separate.
                if (end >= MIN_AREA && (overlap > 0 || newlyVisible(end)))
                    keepLargest(extra, end);
                continue;
            }
            if (footprint == null) {
                // Keep the entire best component, including any genuinely off-centre portion.
                if (overlap <= best || (overlap < MIN_AREA / 4 && 2 * overlap < end)) continue;
                selected.clear();
                best = overlap;
            } else if (2 * overlap < end) {
                // A displaced fleck may graze the original footprint. Retain only shared pixels.
                int outside = 0;
                for (int j = 0; j < end; j++) {
                    if (footprint.get(queue[j])) selected.set(queue[j]);
                    else queue[outside++] = queue[j];
                }
                if (end >= MIN_AREA && newlyVisible(outside)) keepLargest(extra, outside);
                continue;
            }
            for (int j = 0; j < end; j++) selected.set(queue[j]);
        }
    }

    private boolean newlyVisible(int count) {
        int fresh = 0;
        for (int j = 0; j < count; j++) if (!openingBlue.get(queue[j])) fresh++;
        return 2 * fresh > count;
    }

    private void keepLargest(BitSet extra, int count) {
        if (count <= extra.cardinality()) return;
        extra.clear();
        for (int j = 0; j < count; j++) extra.set(queue[j]);
    }

    // Display the visible portion even at the border. Never feed these observations into alignment.
    private void recordAdditional(int frame, BitSet pixels) {
        Sample other = new Sample();
        other.frame = frame;
        other.blue.or(pixels);
        for (int p = pixels.nextSetBit(0); p >= 0; p = pixels.nextSetBit(p + 1)) {
            other.dx += left + p % size + .5 - bounds.getCenterX();
            other.dy += top + p / size + .5 - bounds.getCenterY();
        }
        other.dx /= pixels.cardinality();
        other.dy /= pixels.cardinality();
        additional.add(other);
    }

    /** Blue area in pixels, including small remnants and clear zeroes. Gaps are unreliable frames. */
    public double[] areas() {
        double[] values = new double[frames];
        for (int i = 0; i < frames; i++)
            values[i] = areas.get(i) == null ? Double.NaN : areas.get(i);
        return values;
    }

    private void capture(int t, int[] rgb, int width) {
        previewT = t;
        preview = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        preview.setRGB(0, 0, size, size, rgb, top * width + left, width);
    }

    private boolean inside(double x, double y) {
        double u = 2 * x / bounds.getWidth(), v = 2 * y / bounds.getHeight();
        return u * u + v * v <= 1;
    }

    private double coverage(Sample sample, int dx, int dy, boolean strip) {
        int count = 0;
        double cx = bounds.getCenterX() + dx, cy = bounds.getCenterY() + dy;
        for (int p = sample.blue.nextSetBit(0); p >= 0; p = sample.blue.nextSetBit(p + 1)) {
            int x = left + p % size, y = top + p / size;
            if (strip ? Math.abs(x - Math.round(cx)) <= STRIP_RADIUS && Math.abs(y + .5 - cy) <= bounds.getHeight() / 2
                    : inside(x + .5 - cx, y + .5 - cy)) count++;
        }
        return count / (double) (strip ? sample.bestStrip : sample.blue.cardinality());
    }

    private static double median(double[] values, int n) {
        Arrays.sort(values, 0, n);
        return (values[(n - 1) / 2] + values[n / 2]) / 2;
    }

    public static final class Motion {
        public final int start, contributors;
        public final double dx, dy;

        private Motion(int start, double dx, double dy, int contributors) {
            this.start = start;
            this.dx = dx;
            this.dy = dy;
            this.contributors = contributors;
        }
    }

    private static final Motion STILL = new Motion(0, 0, 0, 0);

    public static int motionWindowEnd(int frames) {
        return Math.min(MOTION_LIMIT, frames / 3);
    }

    // Subtract each deposit's own initial offset before pooling camera motion.
    public static Motion detectMotion(List<SpotCentering> tracks, int frames) {
        int end = motionWindowEnd(frames);
        if (end < 14) return STILL;
        double[][] xs = new double[end + 1][tracks.size()], ys = new double[end + 1][tracks.size()];
        int[] counts = new int[end + 1];
        int contributors = 0;
        for (SpotCentering track : tracks) {
            double[] x = new double[7], y = new double[7];
            int n = 0, late = 0;
            for (Sample s : track.samples) {
                if (s.frame > end) break;
                if (s.frame < 7) {
                    x[n] = s.dx;
                    y[n++] = s.dy;
                }
                if (s.frame > end - 7) late++;
            }
            if (n < 4 || late < 4) continue;
            contributors++;
            double x0 = median(x, n), y0 = median(y, n);
            for (Sample s : track.samples) {
                int t = s.frame;
                if (t > end) break;
                xs[t][counts[t]] = s.dx - x0;
                ys[t][counts[t]++] = s.dy - y0;
            }
        }
        if (contributors < Math.max(5, (tracks.size() + 3) / 4)) return STILL;
        double[] x = new double[7], y = new double[7];
        int n = 0;
        for (int t = end - 6; t <= end; t++) {
            if (counts[t] * 2 < contributors) continue;
            x[n] = median(xs[t], counts[t]);
            y[n++] = median(ys[t], counts[t]);
        }
        if (n < 5) return STILL;
        double dx = median(x, n), dy = median(y, n);
        if (Math.hypot(dx, dy) < 2) return STILL;
        int start = end + 1, stable = 0;
        for (int t = end; t >= 0; t--) {
            if (counts[t] * 2 < contributors) continue;
            if (Math.hypot(median(xs[t], counts[t]) - dx, median(ys[t], counts[t]) - dy) > 1) break;
            start = t;
            stable++;
        }
        return stable >= 7 && start > 0 ? new Motion(start, dx, dy, contributors) : STILL;
    }

    public Result result() {
        return result(STILL, 0, 0, 0);
    }

    public Result result(Motion motion, int previousStart, int previousX, int previousY) {
        double[] scores = new double[8];
        Arrays.fill(scores, Double.NaN);
        if (samples.isEmpty())
            return new Result(this, 0, 0, 0, scores, preview == null ? "Near image edge" : "No clear deposit", false, false);
        int first = 0;
        while (first < samples.size() && samples.get(first).frame < motion.start) first++;
        if (first == samples.size())
            return new Result(this, 0, 0, 0, scores, "No settled sample", false, false);
        int n = Math.min(7, samples.size() - first);
        double[] xs = new double[7], ys = new double[7];
        for (int i = 0; i < n; i++) {
            Sample s = samples.get(first + i);
            xs[i] = s.dx;
            ys[i] = s.dy;
        }
        double x = median(xs, n), y = median(ys, n);
        int dx = (int) Math.round(x), dy = (int) Math.round(y);
        int initial = 0;
        for (int i = 0; i < first && samples.get(i).frame < 7; i++) {
            xs[initial] = samples.get(i).dx;
            ys[initial++] = samples.get(i).dy;
        }
        double mx = initial == 0 ? 0 : x - median(xs, initial);
        double my = initial == 0 ? 0 : y - median(ys, initial);
        boolean moving = initial >= 4 && Math.hypot(mx, my) >= 2;
        boolean agrees = moving && Math.hypot(mx - motion.dx, my - motion.dy) <= 2.5;
        int start = motion.start > 0 && (moving || initial < 4) ? motion.start : 0;
        int stable = 0, losses = 0;
        boolean earlyChange = false;
        int area = samples.get(first).blue.cardinality();
        double[][] values = new double[4][samples.size()];
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            if (i >= first && i < first + n) {
                if (Math.hypot(s.dx - x, s.dy - y) <= 1.5) stable++;
                if (Math.abs(s.blue.cardinality() - area) > .2 * area) earlyChange = true;
            }
            boolean existing = previousStart > 0 && (frames == 1 ? previewT : s.frame) >= previousStart;
            int ox = existing ? previousX : 0, oy = existing ? previousY : 0;
            int px = s.frame >= start ? dx : 0, py = s.frame >= start ? dy : 0;
            values[0][i] = coverage(s, ox, oy, false);
            values[1][i] = coverage(s, px, py, false);
            values[2][i] = coverage(s, ox, oy, true);
            values[3][i] = coverage(s, px, py, true);
            if (values[1][i] < values[0][i] - .02 || values[3][i] < values[2][i] - .05) losses++;
        }
        int tail = samples.size() / 20;
        for (int i = 0; i < 4; i++) {
            Arrays.sort(values[i]);
            scores[i] = values[i][tail];
            scores[i + 4] = values[i][0];
        }
        boolean same = previousStart == start && previousX == dx && previousY == dy;
        boolean bounded = Math.hypot(x, y) <= MAX_SHIFT && Math.hypot(dx, dy) <= MAX_SHIFT;
        boolean candidate = bounded && !same && (dx != 0 || dy != 0);
        String reason;
        if (same && start > 0) reason = "Already corrected";
        else if (frames > 1 && (stable < 4 || samples.get(first).frame >= motion.start + 7))
            reason = "Unstable or sparse";
        else if (earlyChange) reason = "Early area change";
        else if (!bounded) reason = "Large offset";
        else if (previousStart > 0) reason = "Replace AlongT";
        else if (start > 0 && !agrees) reason = "Unconfirmed motion";
        else if (scores[0] >= REQUIRED_COVERAGE && scores[2] >= REQUIRED_STRIP && !moving) reason = "Keep";
        else if (scores[1] < REQUIRED_COVERAGE) reason = "Check ROI size / drift";
        else if (losses > tail || scores[1] < scores[0] || scores[3] < scores[2]) reason = "Would lose coverage";
        else if (Math.hypot(x, y) < 2 || (!moving && scores[1] <= scores[0] && scores[3] <= scores[2]))
            reason = "Inspect shape";
        else return new Result(this, dx, dy, start, scores,
                start > 0 ? "AlongT" : scores[0] < REQUIRED_COVERAGE ? "Recenter ROI" : "Improve strip", true, false);
        return new Result(this, dx, dy, start, scores, reason, false, candidate && !"Keep".equals(reason));
    }
}
