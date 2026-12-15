package plugins.fmp.multitools.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import plugins.fmp.multitools.tools.imageTransform.ImageTransformEnums;

/**
 * Fraction of an X through each spot that still sits above the floor. The two
 * diagonals cross at the circle center and run past the rim by flankPx. Each
 * sample is the mean red deficit of a band across the line
 * ({@code bandWidthPx} pixels; 1 keeps the single-pixel line). Samples on
 * those arms outside every circle are that spot's floor. A fly on an arm is
 * left out of that floor; when flies cover half of it, the opening floor is
 * kept. A sample inside the circle counts when its deficit clears that floor.
 * Darkening the same pixels
 * does not raise the fraction. A shrinking drop loses samples and the ratio
 * falls. A short moving median takes out bin-to-bin flicker.
 */
public final class SpotLineDeficitAnalyzer {

	/** Odd width, in bins, of the moving median applied before I/I0. */
	public static final int DEFAULT_SMOOTH_BINS = 9;

	/** Same cutoff as the other spot measures: a fly on at least this fraction of the cross drops the bin. */
	public static final double FLY_OCCUPANCY_FRACTION = 0.08;

	/**
	 * Radius, in pixels, added around each detected fly before the floor and the
	 * cross are sampled. The darkest pixel is the body; legs and the shadow sit
	 * just outside it and would otherwise enter the floor.
	 */
	public static final int FLY_FLOOR_DILATE_PX = 4;

	/**
	 * A pixel still counts only while its excess is at least this share of the
	 * spot's initial upper-quartile excess. The median of the cross sits in the
	 * empty center of a thin dye ring and would keep an eaten spot on.
	 */
	public static final double DYE_KEEP_FRACTION = 0.5;

	/** Quantile of the in-circle excess used as that spot's initial dye level. */
	static final double DYE_REFERENCE_QUANTILE = 0.75;

	public static final class Params {
		public final double madMultiplier;
		public final int initialBins;
		public final int flankPx;
		public final int smoothBins;
		public final boolean insectGate;
		public final ImageTransformEnums insectTransform;
		public final int insectThreshold;
		public final boolean insectAbove;
		/** Odd pixel count averaged across each arm. 1 is the single-pixel line. */
		public final int bandWidthPx;

		public Params(double madMultiplier, int initialBins, int flankPx) {
			this(madMultiplier, initialBins, flankPx, 1);
		}

		public Params(double madMultiplier, int initialBins, int flankPx, int smoothBins) {
			this(madMultiplier, initialBins, flankPx, smoothBins, 1);
		}

		public Params(double madMultiplier, int initialBins, int flankPx, int smoothBins, int bandWidthPx) {
			this(madMultiplier, initialBins, flankPx, smoothBins, false, ImageTransformEnums.B_RGB, 50, false,
					bandWidthPx);
		}

		public Params(double madMultiplier, int initialBins, int flankPx, int smoothBins, boolean insectGate,
				ImageTransformEnums insectTransform, int insectThreshold, boolean insectAbove) {
			this(madMultiplier, initialBins, flankPx, smoothBins, insectGate, insectTransform, insectThreshold,
					insectAbove, 1);
		}

		public Params(double madMultiplier, int initialBins, int flankPx, int smoothBins, boolean insectGate,
				ImageTransformEnums insectTransform, int insectThreshold, boolean insectAbove, int bandWidthPx) {
			this.madMultiplier = madMultiplier;
			this.initialBins = Math.max(1, initialBins);
			this.flankPx = Math.max(0, flankPx);
			this.smoothBins = Math.max(1, smoothBins);
			this.insectGate = insectGate;
			this.insectTransform = insectTransform != null ? insectTransform : ImageTransformEnums.B_RGB;
			this.insectThreshold = insectThreshold;
			this.insectAbove = insectAbove;
			this.bandWidthPx = Math.max(1, bandWidthPx);
		}
	}

	/**
	 * One X. {@code (x0,y0)-(x1,y1)} and {@code (u0,v0)-(u1,v1)} are the two
	 * diagonals, tips included. Each {@code tipX0[i]..tipX1[i]} segment is floor:
	 * outside every circle, and the only pixels used as that spot's zero.
	 */
	public static final class SpotCross {
		public final int x0;
		public final int y0;
		public final int x1;
		public final int y1;
		public final int u0;
		public final int v0;
		public final int u1;
		public final int v1;
		public final int[] tipX0;
		public final int[] tipY0;
		public final int[] tipX1;
		public final int[] tipY1;

		SpotCross(int x0, int y0, int x1, int y1, int u0, int v0, int u1, int v1, int[] tipX0, int[] tipY0,
				int[] tipX1, int[] tipY1) {
			this.x0 = x0;
			this.y0 = y0;
			this.x1 = x1;
			this.y1 = y1;
			this.u0 = u0;
			this.v0 = v0;
			this.u1 = u1;
			this.v1 = v1;
			this.tipX0 = tipX0;
			this.tipY0 = tipY0;
			this.tipX1 = tipX1;
			this.tipY1 = tipY1;
		}
	}

	/** Circle center and radius in camera pixels. The circle encloses the drop. */
	public static final class SpotGeom {
		public final int centerX;
		public final int centerY;
		public final int radius;

		public SpotGeom(int centerX, int centerY, int radius) {
			this.centerX = centerX;
			this.centerY = centerY;
			this.radius = radius;
		}
	}

	/**
	 * Pixel sets for one cage. Flank pixels are the X tips of one spot, outside
	 * every circle. Spot pixels are the same X inside that circle. Index matches
	 * the spot list. {@code flankRun} and {@code spotRun} group those pixels into
	 * stations that are averaged; a null run array means one pixel per station.
	 */
	public static final class Layout {
		public final int width;
		public final int nSpots;
		final int[][] flankPix;
		final int[][] spotPix;
		final int[][] flankRun;
		final int[][] spotRun;
		private final int[][] baseSignal, baseFlank;

		Layout(int width, int nSpots, int[][] flankPix, int[][] spotPix) {
			this(width, nSpots, flankPix, spotPix, null, null);
		}

		Layout(int width, int nSpots, int[][] flankPix, int[][] spotPix, int[][] flankRun, int[][] spotRun) {
			this.width = width;
			this.nSpots = nSpots;
			this.flankPix = flankPix;
			this.spotPix = spotPix;
			this.flankRun = flankRun;
			this.spotRun = spotRun;
			baseSignal = spotPix == null ? null : spotPix.clone();
			baseFlank = flankPix == null ? null : flankPix.clone();
		}

		/** Translate a cross without changing the station order used by its opening reference. */
		public void translateCross(int spot, int dx, int dy, int height) {
			spotPix[spot] = translated(baseSignal[spot], dx, dy, height);
			flankPix[spot] = translated(baseFlank[spot], dx, dy, height);
		}

		private int[] translated(int[] pixels, int dx, int dy, int height) {
			if (dx == 0 && dy == 0) return pixels;
			int[] result = new int[pixels.length];
			for (int i = 0; i < pixels.length; i++) {
				int x = pixels[i] % width + dx;
				int y = pixels[i] / width + dy;
				result[i] = x < 0 || x >= width || y < 0 || y >= height ? -1 : y * width + x;
			}
			return result;
		}
	}

	private static final class IndexedSpot {
		final int index;
		final SpotGeom geom;

		IndexedSpot(int index, SpotGeom geom) {
			this.index = index;
			this.geom = geom;
		}
	}

	private static final class BuiltCross {
		final int[] signal;
		final int[] signalRun;
		final int[] flank;
		final int[] flankRun;
		final SpotCross cross;

		BuiltCross(int[] signal, int[] signalRun, int[] flank, int[] flankRun, SpotCross cross) {
			this.signal = signal;
			this.signalRun = signalRun;
			this.flank = flank;
			this.flankRun = flankRun;
			this.cross = cross;
		}
	}

	private SpotLineDeficitAnalyzer() {
	}

	/** One cross per input spot. Missing circles are null. */
	public static List<SpotCross> crosses(List<SpotGeom> spots, int width, int height, int flankPx) {
		int n = spots != null ? spots.size() : 0;
		List<SpotCross> out = new ArrayList<>(n);
		for (int i = 0; i < n; i++) {
			out.add(null);
		}
		if (spots == null || width <= 0 || height <= 0) {
			return out;
		}
		int flank = Math.max(0, flankPx);
		List<IndexedSpot> usable = usableSpots(spots);
		for (IndexedSpot s : usable) {
			out.set(s.index, buildCross(s, usable, width, height, flank, 1).cross);
		}
		return out;
	}

	public static Layout layout(List<SpotGeom> spots, int width, int height, int flankPx) {
		return layout(spots, width, height, flankPx, 1);
	}

	public static Layout layout(List<SpotGeom> spots, int width, int height, int flankPx, int bandWidthPx) {
		int nSpots = spots != null ? spots.size() : 0;
		int[][] spotPix = new int[nSpots][];
		int[][] flankPix = new int[nSpots][];
		int[][] spotRun = new int[nSpots][];
		int[][] flankRun = new int[nSpots][];
		for (int i = 0; i < nSpots; i++) {
			spotPix[i] = new int[0];
			flankPix[i] = new int[0];
			spotRun[i] = new int[0];
			flankRun[i] = new int[0];
		}
		if (spots == null || width <= 0 || height <= 0) {
			return new Layout(width, nSpots, flankPix, spotPix, flankRun, spotRun);
		}
		int flank = Math.max(0, flankPx);
		int band = Math.max(1, bandWidthPx);
		List<IndexedSpot> usable = usableSpots(spots);
		for (IndexedSpot s : usable) {
			BuiltCross built = buildCross(s, usable, width, height, flank, band);
			spotPix[s.index] = built.signal;
			flankPix[s.index] = built.flank;
			spotRun[s.index] = built.signalRun;
			flankRun[s.index] = built.flankRun;
		}
		return new Layout(width, nSpots, flankPix, spotPix, flankRun, spotRun);
	}

	public static double[][] analyze(List<SpotGeom> spots, int width, int height, int[][] red, int[][] green,
			int[][] blue, Params params) {
		Params p = params != null ? params : new Params(5.0, 5, 40);
		Layout layout = layout(spots, width, height, p.flankPx, p.bandWidthPx);
		int n = red != null ? red.length : 0;
		double[][] flanks = new double[n][];
		for (int t = 0; t < n; t++) {
			flanks[t] = sampleFlanks(layout, channel(red, t), channel(green, t), channel(blue, t));
		}
		int window = Math.min(p.initialBins, n);
		double noise = p.madMultiplier * mad(pool(flanks, window));
		SpotLineDyeReference reference = new SpotLineDyeReference(layout, window);
		for (int t = 0; t < n; t++) {
			double[] floors = spotFloors(layout, flanks[t]);
			for (int s = 0; s < layout.nSpots; s++)
				reference.observe(s, t, channel(red, t), channel(green, t), channel(blue, t), floors[s], noise, null);
		}
		double[][] integral = new double[layout.nSpots][n];
		for (int t = 0; t < n; t++) {
			double[] floors = spotFloors(layout, flanks[t]);
			for (int s = 0; s < layout.nSpots; s++)
				integral[s][t] = reference.measure(s, channel(red, t), channel(green, t), channel(blue, t), floors[s], noise, null);
		}
		return ratiosFromDyeIntegrals(integral, window, p.smoothBins);
	}

	/** Deficits on flank pixels, concatenated in spot order. Insect pixels are skipped. */
	public static double[] sampleFlanks(Layout layout, int[] red, int[] green, int[] blue) {
		return sampleFlanks(layout, red, green, blue, null);
	}

	public static double[] sampleFlanks(Layout layout, int[] red, int[] green, int[] blue, boolean[] insect) {
		if (layout == null || red == null || green == null || blue == null || layout.flankPix == null) {
			return new double[0];
		}
		int n = 0;
		for (int s = 0; s < layout.flankPix.length; s++) {
			n += stationCount(layout.flankPix[s], runAt(layout.flankRun, s));
		}
		double[] out = new double[n];
		int k = 0;
		for (int s = 0; s < layout.flankPix.length; s++) {
			int[] pix = layout.flankPix[s];
			int[] run = runAt(layout.flankRun, s);
			int nStations = stationCount(pix, run);
			int cursor = 0;
			for (int i = 0; i < nStations; i++) {
				int len = stationLength(run, i);
				out[k++] = stationDeficit(pix, cursor, len, red, green, blue, insect);
				cursor += len;
			}
		}
		return out;
	}

	/**
	 * One floor level per spot, in spot-list order. Values are medians of that
	 * spot's flank deficits inside {@code allFlanks}, which is the concatenation
	 * produced by {@link #sampleFlanks}. Fly samples are already NaN. When they
	 * are half or more of the arm, the floor is NaN so the caller can keep the
	 * opening floor instead of a fly, or instead of 0.
	 */
	public static double[] spotFloors(Layout layout, double[] allFlanks) {
		int nSpots = layout != null && layout.flankPix != null ? layout.flankPix.length : 0;
		double[] floors = new double[nSpots];
		if (layout == null || allFlanks == null) {
			return floors;
		}
		int offset = 0;
		for (int s = 0; s < nSpots; s++) {
			int len = stationCount(layout.flankPix[s], runAt(layout.flankRun, s));
			if (len > 0 && offset + len <= allFlanks.length) {
				int finite = 0;
				for (int i = 0; i < len; i++) {
					if (Double.isFinite(allFlanks[offset + i])) {
						finite++;
					}
				}
				if (finite * 2 >= len) {
					floors[s] = median(Arrays.copyOfRange(allFlanks, offset, offset + len));
				} else {
					floors[s] = Double.NaN;
				}
			}
			offset += len;
		}
		return floors;
	}

	/**
	 * Median flank deficit of each spot over the opening frames. One fly crossing
	 * during that window does not set the zero.
	 */
	public static double[] referenceFloors(Layout layout, double[][] flanks, int window) {
		int nSpots = layout != null && layout.flankPix != null ? layout.flankPix.length : 0;
		double[] floors = new double[nSpots];
		Arrays.fill(floors, Double.NaN);
		if (layout == null || flanks == null || nSpots == 0) {
			return floors;
		}
		int limit = Math.min(Math.max(0, window), flanks.length);
		int[] counts = new int[nSpots];
		for (int t = 0; t < limit; t++) {
			accumulateFinite(layout, flanks[t], counts, null, null);
		}
		double[][] values = new double[nSpots][];
		int[] cursor = new int[nSpots];
		for (int s = 0; s < nSpots; s++) {
			values[s] = new double[counts[s]];
		}
		for (int t = 0; t < limit; t++) {
			accumulateFinite(layout, flanks[t], null, values, cursor);
		}
		for (int s = 0; s < nSpots; s++) {
			if (counts[s] > 0) {
				floors[s] = median(values[s]);
			}
		}
		return floors;
	}

	/** Per-frame floor, or the opening floor when this frame's arm is mostly flies. */
	public static double[] floorsWithReference(Layout layout, double[] allFlanks, double[] reference) {
		double[] floors = spotFloors(layout, allFlanks);
		if (reference == null) {
			return floors;
		}
		int n = Math.min(floors.length, reference.length);
		for (int s = 0; s < n; s++) {
			if (!Double.isFinite(floors[s]) && Double.isFinite(reference[s])) {
				floors[s] = reference[s];
			}
		}
		return floors;
	}

	/**
	 * The opening window still held dye above the flank noise. Below that, I/I0
	 * divides a flicker by a near-zero reference and an empty spot reads as full.
	 */
	public static boolean openingShowsDye(double dyeLevel, double noise) {
		return Double.isFinite(dyeLevel) && dyeLevel > noise && dyeLevel > 0.0;
	}

	/** Disk around each fly pixel. The source mask is not grown into itself. */
	public static boolean[] dilateInsects(boolean[] insect, int width, int height, int radius) {
		if (insect == null || radius <= 0 || width <= 0 || height <= 0 || insect.length != width * height) {
			return insect;
		}
		boolean[] out = insect.clone();
		int r2 = radius * radius;
		for (int y = 0; y < height; y++) {
			int row = y * width;
			for (int x = 0; x < width; x++) {
				if (!insect[row + x]) {
					continue;
				}
				int y0 = Math.max(0, y - radius);
				int y1 = Math.min(height - 1, y + radius);
				int x0 = Math.max(0, x - radius);
				int x1 = Math.min(width - 1, x + radius);
				for (int yy = y0; yy <= y1; yy++) {
					int dy = yy - y;
					int yRow = yy * width;
					for (int xx = x0; xx <= x1; xx++) {
						int dx = xx - x;
						if (dx * dx + dy * dy <= r2) {
							out[yRow + xx] = true;
						}
					}
				}
			}
		}
		return out;
	}

	private static void accumulateFinite(Layout layout, double[] frame, int[] counts, double[][] values, int[] cursor) {
		if (frame == null || layout.flankPix == null) {
			return;
		}
		int offset = 0;
		int nSpots = layout.flankPix.length;
		for (int s = 0; s < nSpots; s++) {
			int len = stationCount(layout.flankPix[s], runAt(layout.flankRun, s));
			for (int i = 0; i < len && offset + i < frame.length; i++) {
				double v = frame[offset + i];
				if (!Double.isFinite(v)) {
					continue;
				}
				if (counts != null) {
					counts[s]++;
				}
				if (values != null && cursor[s] < values[s].length) {
					values[s][cursor[s]++] = v;
				}
			}
			offset += len;
		}
	}

	public static void integrate(Layout layout, int[] red, int[] green, int[] blue, double[] spotFloor, double noise,
			double[][] integral, int time) {
		integrate(layout, red, green, blue, spotFloor, noise, integral, time, null);
	}

	public static void integrate(Layout layout, int[] red, int[] green, int[] blue, double[] spotFloor, double noise,
			double[][] integral, int time, boolean[] insect) {
		integrate(layout, red, green, blue, spotFloor, noise, integral, time, insect, null);
	}

	public static void integrate(Layout layout, int[] red, int[] green, int[] blue, double[] spotFloor, double noise,
			double[][] integral, int time, boolean[] insect, double[] dyeLevel) {
		if (layout == null || red == null || green == null || blue == null || integral == null) {
			return;
		}
		for (int s = 0; s < layout.nSpots; s++) {
			double floor = spotFloor != null && s < spotFloor.length ? spotFloor[s] : 0.0;
			int[] pix = layout.spotPix[s];
			int[] run = runAt(layout.spotRun, s);
			int total = stationCount(pix, run);
			int insectCount = 0;
			int used = 0;
			int above = 0;
			int cursor = 0;
			for (int i = 0; i < total; i++) {
				int len = stationLength(run, i);
				if (pix != null && cursor < pix.length && isInsect(insect, pix[cursor])) {
					insectCount++;
				} else {
					used++;
					double excess = stationDeficit(pix, cursor, len, red, green, blue, insect) - floor;
					if (excess > cutFor(noise, dyeLevel, s)) {
						above++;
					}
				}
				cursor += len;
			}
			double value = Double.NaN;
			if (Double.isFinite(floor) && used > 0 && insectCount < FLY_OCCUPANCY_FRACTION * total) {
				value = above / (double) used;
			}
			if (time >= 0 && time < integral[s].length) {
				integral[s][time] = value;
			}
		}
	}

	/** Fraction of central sampling stations obscured, using the same geometry as integration. */
	public static double flyOccupancy(Layout layout, int spot, boolean[] insect) {
		int[] pix = layout.spotPix[spot];
		int[] run = runAt(layout.spotRun, spot);
		int total = stationCount(pix, run), masked = 0, cursor = 0;
		for (int i = 0; i < total; i++) {
			if (pix != null && cursor < pix.length && isInsect(insect, pix[cursor])) { masked++; }
			cursor += stationLength(run, i);
		}
		return total > 0 ? masked / (double) total : Double.NaN;
	}

	static double cutFor(double noise, double[] dyeLevel, int spot) {
		double cut = noise;
		if (dyeLevel != null && spot >= 0 && spot < dyeLevel.length && Double.isFinite(dyeLevel[spot])
				&& dyeLevel[spot] > 0.0) {
			cut = Math.max(noise, DYE_KEEP_FRACTION * dyeLevel[spot]);
		}
		return cut;
	}

	/** Upper-quartile excess; the same fly occupancy gate as integration protects calibration. */
	public static double medianSignalExcess(Layout layout, int spot, int[] red, int[] green, int[] blue, double floor,
			boolean[] insect) {
		if (layout == null || layout.spotPix == null || spot < 0 || spot >= layout.spotPix.length || red == null) {
			return Double.NaN;
		}
		int[] pix = layout.spotPix[spot];
		int[] run = runAt(layout.spotRun, spot);
		int total = stationCount(pix, run);
		if (pix == null || total == 0) {
			return Double.NaN;
		}
		double[] excess = new double[total];
		int n = 0;
		int insectCount = 0;
		int cursor = 0;
		for (int i = 0; i < total; i++) {
			int len = stationLength(run, i);
			if (cursor < pix.length && isInsect(insect, pix[cursor])) {
				insectCount++;
			}
			if (cursor < pix.length && !isInsect(insect, pix[cursor])) {
				double deficit = stationDeficit(pix, cursor, len, red, green, blue, insect);
				if (Double.isFinite(deficit)) {
					excess[n++] = deficit - floor;
				}
			}
			cursor += len;
		}
		if (n == 0 || insectCount >= FLY_OCCUPANCY_FRACTION * total) {
			return Double.NaN;
		}
		return quantile(Arrays.copyOf(excess, n), DYE_REFERENCE_QUANTILE);
	}

	public static double referenceExcess(double[] frameMedians) {
		if (frameMedians == null || Arrays.stream(frameMedians).noneMatch(Double::isFinite)) {
			return Double.NaN;
		}
		return median(frameMedians);
	}

	public static double[] dyeReference(Layout layout, int[][] red, int[][] green, int[][] blue, double[][] flanks,
			int window) {
		int nSpots = layout != null ? layout.nSpots : 0;
		double[] ref = new double[nSpots];
		int limit = Math.min(Math.max(0, window), flanks != null ? flanks.length : 0);
		for (int s = 0; s < nSpots; s++) {
			double[] samples = new double[limit];
			for (int t = 0; t < limit; t++) {
				double[] floors = spotFloors(layout, flanks[t]);
				double floor = floors != null && s < floors.length ? floors[s] : 0.0;
				samples[t] = medianSignalExcess(layout, s, channel(red, t), channel(green, t), channel(blue, t), floor,
						null);
			}
			ref[s] = median(samples);
		}
		return ref;
	}

	private static boolean isInsect(boolean[] insect, int pix) {
		return insect != null && pix >= 0 && pix < insect.length && insect[pix];
	}

	public static double[][] ratiosFromIntegrals(double[][] integral, int initialBins) {
		return ratiosFromIntegrals(integral, initialBins, 1);
	}

	/**
	 * Legacy moving median, then divided by the dye level
	 * in the first {@code initialBins} finite raw samples. Occluded frames do not
	 * use up the opening window. Bins already emptied inside
	 * that window are left out of the reference, so a drop eaten in the first
	 * minute still starts at 1.
	 */
	public static double[][] ratiosFromIntegrals(double[][] integral, int initialBins, int smoothBins) {
		return normalizedIntegrals(integral, initialBins, smoothBins, false);
	}

	/** X-line uses a symmetric median within visible runs and preserves measured empty bins. */
	public static double[][] ratiosFromDyeIntegrals(double[][] integral, int initialBins, int smoothBins) {
		return normalizedIntegrals(integral, initialBins, smoothBins, true);
	}

	private static double[][] normalizedIntegrals(double[][] integral, int initialBins, int smoothBins, boolean preserveVisibility) {
		int nSpots = integral != null ? integral.length : 0;
		int nFrames = nSpots > 0 && integral[0] != null ? integral[0].length : 0;
		double[][] ratio = new double[nSpots][nFrames];
		for (int s = 0; s < nSpots; s++) {
			Arrays.fill(ratio[s], Double.NaN);
		}
		if (nFrames == 0) {
			return ratio;
		}
		int window = Math.min(Math.max(1, initialBins), nFrames);
		for (int s = 0; s < nSpots; s++) {
			double[] smoothed = preserveVisibility ? movingMedianWithinVisibleRuns(integral[s], smoothBins) : movingMedian(integral[s], smoothBins);
			double i0 = openingReference(integral[s], window);
			if (!(i0 > 0.0)) {
				if (preserveVisibility) {
					for (int t = 0; t < nFrames; t++) {
						if (integral[s][t] == 0.0) ratio[s][t] = 0.0;
					}
				}
				continue;
			}
			for (int t = 0; t < nFrames; t++) {
				if (Double.isFinite(integral[s][t])) {
					ratio[s][t] = smoothed[t] / i0;
				}
			}
		}
		return ratio;
	}

	/**
	 * Unknown dye stays unknown and a clear, empty opening is zero. A spot
	 * marked consumed before recording has zero remaining signal from the first sample.
	 */
	public static void finalizeRatio(double[] ratio, double dye, double noise, boolean preConsumed) {
		finalizeRatio(ratio, dye, noise, preConsumed, false);
	}

	public static void finalizeDyeRatio(double[] ratio, double dye, double noise, boolean preConsumed) {
		finalizeRatio(ratio, dye, noise, preConsumed, true);
	}

	private static void finalizeRatio(double[] ratio, double dye, double noise, boolean preConsumed, boolean preserveVisibility) {
		if (ratio == null) {
			return;
		}
		if (preConsumed) {
			Arrays.fill(ratio, 0.0);
		} else if (!Double.isFinite(dye)) {
			Arrays.fill(ratio, Double.NaN);
		} else if (!openingShowsDye(dye, noise)) {
			if (preserveVisibility) {
				for (int t = 0; t < ratio.length; t++) {
					if (Double.isFinite(ratio[t])) ratio[t] = 0.0;
				}
			} else {
				Arrays.fill(ratio, 0.0);
			}
		} else {
			if (preserveVisibility) suppressDyeRebound(ratio);
			else suppressRebound(ratio);
		}
	}

	/** Legacy behavior retained for the rim method. */
	public static void suppressRebound(double[] ratio) {
		if (ratio == null) return;
		double low = Double.POSITIVE_INFINITY;
		boolean gone = false;
		for (int t = 0; t < ratio.length; t++) {
			double y = ratio[t];
			if (!Double.isFinite(y)) continue;
			if (!gone) {
				low = Math.min(low, y);
				if (low <= REBOUND_FLOOR) gone = true;
			} else if (y > low) {
				ratio[t] = low;
			} else {
				low = y;
			}
		}
	}

	/**
	 * Two adjacent reliable samples below a quarter establish disappearance.
	 * A single low outlier or observations separated by an occlusion cannot lock
	 * the trace down permanently.
	 */
	public static void suppressDyeRebound(double[] ratio) {
		if (ratio == null) {
			return;
		}
		double low = Double.POSITIVE_INFINITY;
		boolean gone = false;
		int lowCount = 0;
		for (int t = 0; t < ratio.length; t++) {
			double y = ratio[t];
			if (!Double.isFinite(y)) {
				lowCount = 0;
				continue;
			}
			if (!gone) {
				lowCount = y <= REBOUND_FLOOR ? lowCount + 1 : 0;
				if (lowCount >= 2) {
					low = Math.min(ratio[t - 1], y);
					gone = true;
				}
				continue;
			}
			if (y > low) {
				ratio[t] = low;
			} else {
				low = y;
			}
		}
	}

	private static final double REBOUND_FLOOR = 0.25;

	/** Median of opening samples that still hold at least half the opening peak. */
	static double openingReference(double[] values, int window) {
		int n = 0;
		int valid = 0;
		while (values != null && n < values.length && valid < Math.max(0, window)) {
			if (Double.isFinite(values[n++])) {
				valid++;
			}
		}
		double peak = Double.NEGATIVE_INFINITY;
		int finite = 0;
		for (int i = 0; i < n; i++) {
			if (Double.isFinite(values[i])) {
				finite++;
				if (values[i] > peak) {
					peak = values[i];
				}
			}
		}
		if (finite == 0 || !(peak > 0.0)) {
			return 0.0;
		}
		double[] kept = new double[finite];
		int k = 0;
		double floor = 0.5 * peak;
		for (int i = 0; i < n; i++) {
			if (Double.isFinite(values[i]) && values[i] >= floor) {
				kept[k++] = values[i];
			}
		}
		if (k == 0) {
			return 0.0;
		}
		return median(Arrays.copyOf(kept, k));
	}

	static double[] movingMedian(double[] values, int window) {
		int n = values != null ? values.length : 0;
		double[] out = new double[n];
		int w = Math.max(1, window);
		if ((w & 1) == 0) w++;
		int half = w / 2;
		double[] buf = new double[w];
		for (int i = 0; i < n; i++) {
			int count = 0;
			for (int j = Math.max(0, i - half); j <= Math.min(n - 1, i + half); j++) {
				if (Double.isFinite(values[j])) buf[count++] = values[j];
			}
			out[i] = count == 0 ? Double.NaN : median(Arrays.copyOf(buf, count));
		}
		return out;
	}

	static double[] movingMedianWithinVisibleRuns(double[] values, int window) {
		int n = values != null ? values.length : 0;
		double[] out = new double[n];
		if (n == 0) {
			return out;
		}
		int w = Math.max(1, window);
		if ((w & 1) == 0) {
			w++;
		}
		int half = w / 2;
		double[] buf = new double[w];
		for (int i = 0; i < n; i++) {
			if (!Double.isFinite(values[i])) {
				out[i] = Double.NaN;
				continue;
			}
			// Symmetric support prevents later empty frames erasing the first view.
			// Missing frames are boundaries, not gaps to silently smooth across.
			int reach = 0;
			while (reach < half && i - reach - 1 >= 0 && i + reach + 1 < n
					&& Double.isFinite(values[i - reach - 1]) && Double.isFinite(values[i + reach + 1])) reach++;
			int count = 0;
			int from = i - reach;
			int to = i + reach;
			for (int j = from; j <= to; j++) {
				if (Double.isFinite(values[j])) {
					buf[count++] = values[j];
				}
			}
			out[i] = count == 0 ? Double.NaN : median(Arrays.copyOf(buf, count));
		}
		return out;
	}

	public static double poolMad(double[][] flankFrames, int window, double madMultiplier) {
		return madMultiplier * mad(pool(flankFrames, window));
	}

	private static BuiltCross buildCross(IndexedSpot spot, List<IndexedSpot> all, int width, int height, int flankPx,
			int bandWidthPx) {
		int cx = spot.geom.centerX;
		int cy = spot.geom.centerY;
		int radius = spot.geom.radius;
		int sIn = edgeSteps(radius);
		int sTip = armSteps(radius, flankPx);
		int half = bandHalf(bandWidthPx);
		int ax0 = cx;
		int ay0 = cy;
		int ax1 = cx;
		int ay1 = cy;
		int bx0 = cx;
		int by0 = cy;
		int bx1 = cx;
		int by1 = cy;
		boolean anyA = false;
		boolean anyB = false;
		int minA = 0;
		int maxA = 0;
		int minB = 0;
		int maxB = 0;
		List<int[]> signalStations = new ArrayList<>();
		for (int s = -sTip; s <= sTip; s++) {
			int ax = cx + s;
			int ay = cy + s;
			if (inImage(ax, ay, width, height)) {
				if (!anyA || s < minA) {
					minA = s;
					ax0 = ax;
					ay0 = ay;
				}
				if (!anyA || s > maxA) {
					maxA = s;
					ax1 = ax;
					ay1 = ay;
				}
				anyA = true;
				if (Math.abs(s) <= sIn && nearest(all, ax, ay) == spot.index) {
					signalStations.add(signalBand(spot, all, ax, ay, -1, 1, half, width, height));
				}
			}
			int bx = cx + s;
			int by = cy - s;
			if (inImage(bx, by, width, height)) {
				if (!anyB || s < minB) {
					minB = s;
					bx0 = bx;
					by0 = by;
				}
				if (!anyB || s > maxB) {
					maxB = s;
					bx1 = bx;
					by1 = by;
				}
				anyB = true;
			}
			// The other diagonal's center neighborhood already sits in the first band.
			if (inImage(bx, by, width, height) && Math.abs(s) <= sIn && Math.abs(s) > half
					&& nearest(all, bx, by) == spot.index) {
				signalStations.add(signalBand(spot, all, bx, by, 1, 1, half, width, height));
			}
		}
		int[][] dirs = { { 1, 1 }, { 1, -1 }, { -1, 1 }, { -1, -1 } };
		List<int[]> flankStations = new ArrayList<>();
		Set<Integer> claimed = new HashSet<>();
		List<int[]> tips = new ArrayList<>();
		for (int[] d : dirs) {
			int pdx = -d[1];
			int pdy = d[0];
			int run = -1;
			for (int s = sIn + 1; s <= sTip; s++) {
				int x = cx + d[0] * s;
				int y = cy + d[1] * s;
				boolean floor = inImage(x, y, width, height) && !insideAny(all, x, y);
				if (floor && run < 0) {
					run = s;
				}
				if (!floor && run >= 0) {
					tips.add(new int[] { cx + d[0] * run, cy + d[1] * run, cx + d[0] * (s - 1), cy + d[1] * (s - 1) });
					run = -1;
				}
				if (floor) {
					int[] band = flankBand(all, x, y, pdx, pdy, half, width, height, claimed);
					if (band != null) {
						flankStations.add(band);
					}
				}
			}
			if (run >= 0) {
				tips.add(new int[] { cx + d[0] * run, cy + d[1] * run, cx + d[0] * sTip, cy + d[1] * sTip });
			}
		}
		int nTips = tips.size();
		int[] tipX0 = new int[nTips];
		int[] tipY0 = new int[nTips];
		int[] tipX1 = new int[nTips];
		int[] tipY1 = new int[nTips];
		for (int i = 0; i < nTips; i++) {
			int[] tip = tips.get(i);
			tipX0[i] = tip[0];
			tipY0[i] = tip[1];
			tipX1[i] = tip[2];
			tipY1[i] = tip[3];
		}
		int[][] signal = packStations(signalStations);
		int[][] flank = packStations(flankStations);
		SpotCross cross = new SpotCross(ax0, ay0, ax1, ay1, bx0, by0, bx1, by1, tipX0, tipY0, tipX1, tipY1);
		return new BuiltCross(signal[0], signal[1], flank[0], flank[1], cross);
	}

	/** Pixels on each side of the line, not counting the line itself. */
	private static int bandHalf(int bandWidthPx) {
		return Math.max(0, (Math.max(1, bandWidthPx) - 1) / 2);
	}

	private static int[] signalBand(IndexedSpot spot, List<IndexedSpot> all, int x, int y, int pdx, int pdy, int half,
			int width, int height) {
		int[] tmp = new int[2 * half + 1];
		int n = 0;
		tmp[n++] = y * width + x;
		for (int k = 1; k <= half; k++) {
			n = addSignalPixel(tmp, n, x + pdx * k, y + pdy * k, spot, all, width, height);
			n = addSignalPixel(tmp, n, x - pdx * k, y - pdy * k, spot, all, width, height);
		}
		return Arrays.copyOf(tmp, n);
	}

	private static int addSignalPixel(int[] tmp, int n, int x, int y, IndexedSpot spot, List<IndexedSpot> all,
			int width, int height) {
		if (!inImage(x, y, width, height) || !insideSpot(spot, x, y) || nearest(all, x, y) != spot.index) {
			return n;
		}
		tmp[n] = y * width + x;
		return n + 1;
	}

	/**
	 * Floor band. The center pixel is the sample; side pixels must also lie
	 * outside every circle. A center already claimed by another arm is skipped.
	 */
	private static int[] flankBand(List<IndexedSpot> all, int x, int y, int pdx, int pdy, int half, int width,
			int height, Set<Integer> claimed) {
		int center = y * width + x;
		if (claimed.contains(center)) {
			return null;
		}
		int[] tmp = new int[2 * half + 1];
		int n = 0;
		tmp[n++] = center;
		claimed.add(center);
		for (int k = 1; k <= half; k++) {
			n = addFlankPixel(tmp, n, x + pdx * k, y + pdy * k, all, width, height, claimed);
			n = addFlankPixel(tmp, n, x - pdx * k, y - pdy * k, all, width, height, claimed);
		}
		return Arrays.copyOf(tmp, n);
	}

	private static int addFlankPixel(int[] tmp, int n, int x, int y, List<IndexedSpot> all, int width, int height,
			Set<Integer> claimed) {
		if (!inImage(x, y, width, height) || insideAny(all, x, y)) {
			return n;
		}
		int pix = y * width + x;
		if (!claimed.add(pix)) {
			return n;
		}
		tmp[n] = pix;
		return n + 1;
	}

	private static boolean insideSpot(IndexedSpot spot, int x, int y) {
		long dx = (long) x - spot.geom.centerX;
		long dy = (long) y - spot.geom.centerY;
		long radius = spot.geom.radius;
		return dx * dx + dy * dy <= radius * radius;
	}

	private static int[][] packStations(List<int[]> stations) {
		int nPix = 0;
		int nStations = 0;
		for (int[] station : stations) {
			if (station != null && station.length > 0) {
				nPix += station.length;
				nStations++;
			}
		}
		int[] pix = new int[nPix];
		int[] run = new int[nStations];
		int cursor = 0;
		int r = 0;
		for (int[] station : stations) {
			if (station == null || station.length == 0) {
				continue;
			}
			System.arraycopy(station, 0, pix, cursor, station.length);
			run[r++] = station.length;
			cursor += station.length;
		}
		return new int[][] { pix, run };
	}

	private static int[] runAt(int[][] runs, int spot) {
		if (runs == null || spot < 0 || spot >= runs.length) {
			return null;
		}
		return runs[spot];
	}

	private static int stationCount(int[] pix, int[] run) {
		if (run != null) {
			return run.length;
		}
		return pix != null ? pix.length : 0;
	}

	private static int stationLength(int[] run, int index) {
		return run == null ? 1 : run[index];
	}

	/**
	 * Mean deficit of one station. The first pixel is the line itself: a fly
	 * there drops the station. Other fly pixels in the band are left out of the
	 * mean. NaN when the line pixel is a fly or no finite pixel remains.
	 */
	static double stationDeficit(int[] pix, int start, int len, int[] red, int[] green, int[] blue,
			boolean[] insect) {
		if (pix == null || len <= 0 || start < 0 || start >= pix.length) {
			return Double.NaN;
		}
		if (isInsect(insect, pix[start])) {
			return Double.NaN;
		}
		double sum = 0.0;
		int n = 0;
		int end = Math.min(pix.length, start + len);
		for (int i = start; i < end; i++) {
			if (isInsect(insect, pix[i])) {
				continue;
			}
			double deficit = deficitAt(red, green, blue, pix[i]);
			if (Double.isFinite(deficit)) {
				sum += deficit;
				n++;
			}
		}
		return n == 0 ? Double.NaN : sum / n;
	}

	/** Largest chessboard step whose diagonal pixel still lies inside the circle. */
	private static int edgeSteps(int radius) {
		int s = 0;
		long r2 = (long) radius * radius;
		while ((long) 2 * (s + 1) * (s + 1) <= r2) {
			s++;
		}
		return s;
	}

	private static int armSteps(int radius, int flankPx) {
		int s = edgeSteps(radius);
		long reach2 = (long) (radius + flankPx) * (radius + flankPx);
		while ((long) 2 * (s + 1) * (s + 1) <= reach2) {
			s++;
		}
		return s;
	}

	private static double[] pool(double[][] flankFrames, int window) {
		int n = 0;
		int limit = Math.min(window, flankFrames != null ? flankFrames.length : 0);
		for (int t = 0; t < limit; t++) {
			if (flankFrames[t] != null) {
				n += flankFrames[t].length;
			}
		}
		double[] out = new double[n];
		int k = 0;
		for (int t = 0; t < limit; t++) {
			if (flankFrames[t] == null) {
				continue;
			}
			for (double v : flankFrames[t]) {
				if (Double.isFinite(v)) {
					out[k++] = v;
				}
			}
		}
		return k == out.length ? out : Arrays.copyOf(out, k);
	}

	private static int[] channel(int[][] frames, int t) {
		if (frames == null || t < 0 || t >= frames.length) {
			return null;
		}
		return frames[t];
	}

	private static double deficitAt(int[] red, int[] green, int[] blue, int pix) {
		if (pix < 0 || pix >= red.length || pix >= green.length || pix >= blue.length) {
			return Double.NaN;
		}
		return ((green[pix] + blue[pix]) * 0.5) - red[pix];
	}

	private static List<IndexedSpot> usableSpots(List<SpotGeom> spots) {
		List<IndexedSpot> usable = new ArrayList<>();
		for (int i = 0; i < spots.size(); i++) {
			SpotGeom g = spots.get(i);
			if (g != null && g.radius > 0) {
				usable.add(new IndexedSpot(i, g));
			}
		}
		return usable;
	}

	private static boolean inImage(int x, int y, int width, int height) {
		return x >= 0 && y >= 0 && x < width && y < height;
	}

	private static boolean insideAny(List<IndexedSpot> spots, int x, int y) {
		for (IndexedSpot s : spots) {
			long dx = (long) x - s.geom.centerX;
			long dy = (long) y - s.geom.centerY;
			long radius = s.geom.radius;
			if (dx * dx + dy * dy <= radius * radius) {
				return true;
			}
		}
		return false;
	}

	private static int nearest(List<IndexedSpot> spots, int x, int y) {
		int best = spots.get(0).index;
		long bestDist = Long.MAX_VALUE;
		for (IndexedSpot s : spots) {
			long dx = (long) x - s.geom.centerX;
			long dy = (long) y - s.geom.centerY;
			long dist = dx * dx + dy * dy;
			if (dist < bestDist) {
				bestDist = dist;
				best = s.index;
			}
		}
		return best;
	}

	static double quantile(double[] values, double q) {
		if (values == null || values.length == 0) {
			return 0.0;
		}
		int n = 0;
		for (int i = 0; i < values.length; i++) {
			if (Double.isFinite(values[i])) {
				n++;
			}
		}
		if (n == 0) {
			return 0.0;
		}
		double[] copy = new double[n];
		int k = 0;
		for (int i = 0; i < values.length; i++) {
			if (Double.isFinite(values[i])) {
				copy[k++] = values[i];
			}
		}
		Arrays.sort(copy);
		double pos = Math.min(1.0, Math.max(0.0, q)) * (copy.length - 1);
		int lo = (int) pos;
		int hi = Math.min(copy.length - 1, lo + 1);
		double w = pos - lo;
		return copy[lo] * (1.0 - w) + copy[hi] * w;
	}

	static double median(double[] values) {
		if (values == null || values.length == 0) {
			return 0.0;
		}
		int n = 0;
		for (int i = 0; i < values.length; i++) {
			if (Double.isFinite(values[i])) {
				n++;
			}
		}
		if (n == 0) {
			return 0.0;
		}
		double[] copy = new double[n];
		int k = 0;
		for (int i = 0; i < values.length; i++) {
			if (Double.isFinite(values[i])) {
				copy[k++] = values[i];
			}
		}
		Arrays.sort(copy);
		int mid = copy.length / 2;
		if ((copy.length & 1) == 1) {
			return copy[mid];
		}
		return 0.5 * (copy[mid - 1] + copy[mid]);
	}

	static double mad(double[] values) {
		if (values == null || values.length == 0) {
			return 0.0;
		}
		double med = median(values);
		double[] dev = new double[values.length];
		for (int i = 0; i < values.length; i++) {
			dev[i] = Math.abs(values[i] - med);
		}
		return median(dev);
	}
}
