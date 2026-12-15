package plugins.fmp.multitools.experiment.spot;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.w3c.dom.Node;

import icy.image.IcyBufferedImage;
import icy.roi.BooleanMask2D;
import icy.roi.ROI;
import icy.roi.ROI2D;
import plugins.fmp.multitools.experiment.ids.SpotID;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurements;
import plugins.fmp.multitools.tools.ROI2D.ROI2DWithMask;
import plugins.fmp.multitools.tools.ROI2D.AlongT;
import plugins.fmp.multitools.tools.ROI2D.ProcessingException;
import plugins.fmp.multitools.tools.ROI2D.ValidationException;
import plugins.fmp.multitools.tools.results.EnumResults;
import plugins.fmp.multitools.tools.toExcel.utils.SpotExcelTimeline;
import plugins.fmp.multitools.tools.toExcel.enums.EnumXLSColumnHeader;
import plugins.kernel.roi.roi2d.ROI2DEllipse;
import plugins.kernel.roi.roi2d.ROI2DPolyLine;
import plugins.kernel.roi.roi2d.ROI2DShape;
import plugins.fmp.multitools.tools.csv.CsvNumberParsing;

/**
 * Represents a spot with comprehensive measurement capabilities.
 * 
 * <p>
 * This class encapsulates spot data, measurements, and operations in a clean,
 * maintainable way. It provides thread-safe access to spot properties and
 * measurements.
 * </p>
 * 
 * @author MultiSPOTS96
 * @version 2.3.3
 */
public class Spot implements Comparable<Spot> {

	// === CORE FIELDS ===
	private ROI2DShape spotROI2D;
	private ROI2DWithMask spotMask;
	private AlongT settled;
	private ROI2DEllipse opening;
	private boolean viewerShifted;
	private ROI2DWithMask settledMask;
	private int shiftX, shiftY;

	private final SpotProperties properties;
	private final SpotFilterMeasurements filterMeasurements;
	private final SpotColorDistanceMeasurements colorDistanceMeasurements;
	private final SpotKymographMeasurements kymographMeasurements;
	private final SpotMetadata metadata;
	private final SpotRimGeometry rimGeometry;
	/** Primary method results; legacy fields below remain the chart/export compatibility API. */
	private final SpotMeasurements methodMeasurements = new SpotMeasurements();

	public SpotMeasurements getMethodMeasurements() {
		return methodMeasurements;
	}

	// === CONSTRUCTORS ===

	/**
	 * Creates a new Spot with the specified ROI.
	 * 
	 * @param roi the ROI representing this spot
	 * @throws IllegalArgumentException if roi is null
	 */
	public Spot(ROI2DShape roi) {
		this.spotROI2D = Objects.requireNonNull(roi, "ROI cannot be null");
		this.properties = new SpotProperties();
		this.filterMeasurements = new SpotFilterMeasurements();
		this.colorDistanceMeasurements = new SpotColorDistanceMeasurements();
		this.kymographMeasurements = new SpotKymographMeasurements();
		this.metadata = new SpotMetadata();
		this.rimGeometry = new SpotRimGeometry();
	}

	/**
	 * Creates a new empty Spot.
	 */
	public Spot() {
		this.properties = new SpotProperties();
		this.filterMeasurements = new SpotFilterMeasurements();
		this.colorDistanceMeasurements = new SpotColorDistanceMeasurements();
		this.kymographMeasurements = new SpotKymographMeasurements();
		this.metadata = new SpotMetadata();
		this.rimGeometry = new SpotRimGeometry();
	}

	/**
	 * Creates a copy of the specified spot.
	 * 
	 * @param sourceSpot          the spot to copy from
	 * @param includeMeasurements whether to copy measurements
	 * @throws IllegalArgumentException if sourceSpot is null
	 */
	public Spot(Spot sourceSpot, boolean includeMeasurements) {
		Objects.requireNonNull(sourceSpot, "Source spot cannot be null");
		this.properties = new SpotProperties(sourceSpot.properties);
		this.filterMeasurements = new SpotFilterMeasurements(sourceSpot.filterMeasurements, includeMeasurements);
		this.colorDistanceMeasurements = new SpotColorDistanceMeasurements(sourceSpot.colorDistanceMeasurements, includeMeasurements);
		this.kymographMeasurements = new SpotKymographMeasurements(sourceSpot.kymographMeasurements, includeMeasurements);
		this.metadata = new SpotMetadata(sourceSpot.metadata);
		this.rimGeometry = sourceSpot.rimGeometry.copy();
		if (includeMeasurements) {
			this.methodMeasurements.copyFrom(sourceSpot.methodMeasurements);
		}

		this.spotROI2D = sourceSpot.copyBaseRoi();
		copyCentering(sourceSpot);
	}

	// === COMPARISON ===

	@Override
	public int compareTo(Spot other) {
		if (other == null) {
			return 1;
		}
		String thisName = getName();
		String otherName = other.getName();
		return thisName.compareTo(otherName);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (obj == null || getClass() != obj.getClass())
			return false;
		Spot other = (Spot) obj;
		return Objects.equals(getName(), other.getName());
	}

	@Override
	public int hashCode() {
		return Objects.hash(getName());
	}

	// === CORE OPERATIONS ===

	/**
	 * Copies data from another spot.
	 * 
	 * @param sourceSpot          the spot to copy from
	 * @param includeMeasurements whether to copy measurements
	 */
	public void copyFrom(Spot sourceSpot, boolean includeMeasurements) {
		Objects.requireNonNull(sourceSpot, "Source spot cannot be null");

		this.properties.copyFrom(sourceSpot.properties);

		if (sourceSpot != this) {
			ROI2DShape copiedRoi = sourceSpot.copyBaseRoi();
			if (copiedRoi != null) {
				setRoi(copiedRoi);
				copyCentering(sourceSpot);
			}
		}
		this.rimGeometry.copyFrom(sourceSpot.rimGeometry);

		if (includeMeasurements) {
			this.methodMeasurements.copyFrom(sourceSpot.methodMeasurements);
			this.filterMeasurements.copyFrom(sourceSpot.filterMeasurements);
			this.colorDistanceMeasurements.copyFrom(sourceSpot.colorDistanceMeasurements);
		}
	}

	/**
	 * Adds measurements from another spot.
	 * 
	 * @param sourceSpot the spot whose measurements to add
	 */
	public void addMeasurements(Spot sourceSpot) {
		Objects.requireNonNull(sourceSpot, "Source spot cannot be null");
		this.filterMeasurements.addFrom(sourceSpot.filterMeasurements);
		this.colorDistanceMeasurements.addFrom(sourceSpot.colorDistanceMeasurements);
		this.getProperties().setCountAggregatedSpots(this.getProperties().getCountAggregatedSpots() + 1);
	}

	/**
	 * Computes PI (Performance Index) from two spots.
	 * 
	 * @param spot1 the first spot
	 * @param spot2 the second spot
	 */
	public void computePI(Spot spot1, Spot spot2) {
		Objects.requireNonNull(spot1, "Spot1 cannot be null");
		Objects.requireNonNull(spot2, "Spot2 cannot be null");
		int n1 = spot1.getProperties().getCountAggregatedSpots();
		int n2 = spot2.getProperties().getCountAggregatedSpots();
		this.filterMeasurements.computePI(spot1.filterMeasurements, n1, spot2.filterMeasurements, n2);
		this.colorDistanceMeasurements.computePI(spot1.colorDistanceMeasurements, n1, spot2.colorDistanceMeasurements, n2);
	}

	/**
	 * Computes sum from two spots.
	 * 
	 * @param spot1 the first spot
	 * @param spot2 the second spot
	 */
	public void computeSUM(Spot spot1, Spot spot2) {
		Objects.requireNonNull(spot1, "Spot1 cannot be null");
		Objects.requireNonNull(spot2, "Spot2 cannot be null");
		int n1 = spot1.getProperties().getCountAggregatedSpots();
		int n2 = spot2.getProperties().getCountAggregatedSpots();
		this.filterMeasurements.computeSUM(spot1.filterMeasurements, n1, spot2.filterMeasurements, n2);
		this.colorDistanceMeasurements.computeSUM(spot1.colorDistanceMeasurements, n1, spot2.colorDistanceMeasurements, n2);
	}

	public void normalizeMeasures() {
		this.filterMeasurements.normalizeMeasures();
		this.colorDistanceMeasurements.normalizeMeasures();
	}

	// === ROI MANAGEMENT ===

	/**
	 * Gets the ROI associated with this spot. If ROI is not set, regenerates it
	 * from coordinates.
	 * 
	 * @return the ROI, or null if coordinates are invalid
	 */
	public ROI2D getRoi() {
		if (spotROI2D == null) {
			regenerateROIFromCoordinates();
		}
		return spotROI2D;
	}

	/**
	 * Returns the ROI reference without {@link #regenerateROIFromCoordinates()} side effects.
	 */
	public ROI2DShape getRoiDirect() {
		return spotROI2D;
	}

	/**
	 * Sets the ROI for this spot.
	 * 
	 * @param roi the ROI to set
	 */
	public void setRoi(ROI2DShape roi) {
		if (roi == spotROI2D) return;
		viewerShifted = false;
		this.spotROI2D = roi;
		if (!(roi instanceof ROI2DEllipse)) setCenteringShift(0, 0, 0);
	}

	/** A replacement received from the sequence is already in displayed coordinates. */
	public void setRoiFromViewer(ROI2DShape roi) {
		boolean shifted = viewerShifted;
		setRoi(roi);
		viewerShifted = shifted && settled != null;
	}

	private void copyCentering(Spot source) {
		setCenteringShift(source.getShiftStart(), source.shiftX, source.shiftY);
	}

	public int getShiftStart() { return settled == null ? 0 : (int) settled.getStart(); }
	public int getShiftX() { return shiftX; }
	public int getShiftY() { return shiftY; }

	/** One transition in camera frames relative to the first valid image. Zero clears it. */
	public void setCenteringShift(int start, int dx, int dy) {
		displayAtFrame(0);
		settled = null;
		opening = null;
		shiftX = shiftY = 0;
		spotMask = settledMask = null;
		if (start <= 0 || (dx == 0 && dy == 0) || !(spotROI2D instanceof ROI2DEllipse)) return;
		shiftX = dx;
		shiftY = dy;
		settled = new AlongT(start, spotROI2D);
		Rectangle2D b = spotROI2D.getBounds2D();
		opening = new ROI2DEllipse(new Ellipse2D.Double(b.getX(), b.getY(), b.getWidth(), b.getHeight()));
		opening.setName(spotROI2D.getName());
		getRoiAtFrame(start);
	}

	/** Live bounds minus only the translation applied by the camera viewer.
	 * A manual move or resize in either phase therefore edits both phases. */
	public Rectangle2D getBaseBounds() {
		Rectangle2D b = spotROI2D.getBounds2D();
		return new Rectangle2D.Double(b.getX() - (viewerShifted ? shiftX : 0),
				b.getY() - (viewerShifted ? shiftY : 0), b.getWidth(), b.getHeight());
	}

	private ROI2DShape copyBaseRoi() {
		ROI2DShape copy = copyRoi(spotROI2D);
		if (viewerShifted && copy != null) copy.setBounds2D(getBaseBounds());
		return copy;
	}

	ROI2D roiForXml() {
		return viewerShifted ? copyBaseRoi() : getRoi();
	}

	/** Keep the same ICY ROI and layer so focus, selection and editing survive a T change. */
	public void displayAtFrame(int frame) {
		boolean shifted = settled != null && frame >= settled.getStart();
		if (shifted == viewerShifted || frame < 0) return;
		Point2D position = spotROI2D.getPosition2D();
		int sign = shifted ? 1 : -1;
		// ROI notifications may synchronously trigger a save.
		viewerShifted = shifted;
		spotROI2D.setPosition2D(new Point2D.Double(position.getX() + sign * shiftX, position.getY() + sign * shiftY));
	}

	/** Analysis uses detached geometry, independent of the current viewer position. */
	public ROI2D getRoiAtFrame(int frame) {
		if (settled == null) return getRoi();
		boolean shifted = frame >= settled.getStart();
		Rectangle2D target = getBaseBounds();
		if (shifted) target.setRect(target.getX() + shiftX, target.getY() + shiftY,
				target.getWidth(), target.getHeight());
		ROI2D roi = shifted ? settled.getRoi() : opening;
		if (!Objects.equals(roi.getName(), spotROI2D.getName())) roi.setName(spotROI2D.getName());
		if (!target.equals(roi.getBounds2D())) roi.setBounds2D(target);
		return roi;
	}

	public void prepareMeasurementMasks() throws ValidationException, ProcessingException {
		spotMask = settledMask = null;
		ROI2DWithMask base = new ROI2DWithMask(getRoiAtFrame(0));
		base.buildMask2DFromInputRoi();
		if (settled != null) {
			ROI2DWithMask second = new ROI2DWithMask(getRoiAtFrame(getShiftStart()));
			second.buildMask2DFromInputRoi();
			settledMask = second;
		}
		spotMask = base;
	}

	public ROI2DWithMask getROIMask(int frame) {
		return settled != null && frame >= settled.getStart() ? settledMask : spotMask;
	}

	/**
	 * Icy {@link ROI#getCopy()} clones through XML and returns null when that fails.
	 * A null result must not be stored: callers such as descriptor paste would otherwise
	 * drop a detected spot outline.
	 */
	private static ROI2DShape copyRoi(ROI2DShape roi) {
		if (roi == null) {
			return null;
		}
		ROI copied = roi.getCopy();
		if (copied instanceof ROI2DShape) {
			return (ROI2DShape) copied;
		}
		return null;
	}

	/**
	 * Regenerates the ROI from stored coordinates (spotXCoord, spotYCoord,
	 * spotRadius).
	 * 
	 * <p>
	 * <b>Backward Compatibility:</b> This method is primarily used for loading old
	 * CSV files (v2.0 and earlier) that don't contain full ROI data. Starting from
	 * v2.1, ROI coordinates are saved in the CSV file and loaded directly,
	 * preserving user modifications. This method is kept for:
	 * <ul>
	 * <li>Loading legacy files without ROI columns</li>
	 * <li>Fallback when ROI reconstruction fails</li>
	 * <li>Programmatic spot creation without GUI</li>
	 * </ul>
	 * 
	 * @return true if ROI was successfully regenerated, false if coordinates are
	 *         invalid
	 */
	public boolean regenerateROIFromCoordinates() {
		int x = properties.getSpotXCoord();
		int y = properties.getSpotYCoord();
		int radius = properties.getSpotRadius();

		// Validate coordinates
		if (x < 0 || y < 0 || radius <= 0) {
			return false;
		}

		try {
			// Create ellipse ROI from center coordinates and radius
			// The ellipse bounds are: (x - radius, y - radius, 2*radius, 2*radius)
			Ellipse2D ellipse = new Ellipse2D.Double(x - radius, y - radius, 2 * radius, 2 * radius);
			ROI2DEllipse roiEllipse = new ROI2DEllipse(ellipse);

			// Set the name if available
			String name = properties.getName();
			if (name != null && !name.isEmpty()) {
				roiEllipse.setName(name);
			} else {
				// Generate name from cageID + row/col (preferred) or legacy position
				int cageID = properties.getCageID();
				int row = properties.getCageRow();
				int col = properties.getCageColumn();
				if (cageID >= 0 && row >= 0 && col >= 0) {
					roiEllipse.setName(SpotString.createSpotString(cageID, row, col));
				} else {
					int position = properties.getCagePosition();
					if (cageID >= 0 && position >= 0) {
						roiEllipse.setName(SpotString.createSpotString(cageID, position));
					}
				}
			}

			setRoi(roiEllipse);
			if (properties.getColor() != null) {
				roiEllipse.setColor(properties.getColor());
			}
			return true;
		} catch (Exception e) {
			System.err.println("Error regenerating ROI from coordinates: " + e.getMessage());
			return false;
		}
	}

	/**
	 * Gets the center point of this spot.
	 * 
	 * @return the center point, or null if ROI is not set
	 */
	public Point2D getCenter() {
		if (spotROI2D == null) {
			return null;
		}

		Point position = spotROI2D.getPosition();
		Rectangle bounds = spotROI2D.getBounds();
		position.translate(bounds.height / 2, bounds.width / 2);
		return position;
	}

	public ROI2DWithMask getROIMask() {
		return spotMask;
	}

	public void setROIMask(ROI2DWithMask roiMasked) {
		this.spotMask = roiMasked;
		if (roiMasked == null) settledMask = null;
	}

	/**
	 * Pixel count in the spot ROI used to turn fly-present counts into a percentage
	 * (matches detection: mask size / persisted npixels).
	 */
	public int getFlyPresentDenomPixelCount() {
		int n = properties.getSpotNPixels();
		if (n <= 0 && spotMask != null) {
			n = spotMask.getMaskPointCount();
		}
		return Math.max(1, n);
	}

	// === NAMING AND IDENTIFICATION ===

	/**
	 * Sets the name of this spot based on cage and spot IDs.
	 * 
	 * @param cageID the cage ID
	 * @param spotID the spot ID
	 */
	public void setName(int cageID, int spotID) {
		String name = String.format("spot_%03d_%03d", cageID, spotID);
		if (spotROI2D != null) {
			spotROI2D.setName(name);
		}
		properties.setName(name);
	}

	public void setNameRowCol(int cageID, int cageRow, int cageColumn) {
		String name = SpotString.createSpotString(cageID, cageRow, cageColumn);
		if (spotROI2D != null) {
			spotROI2D.setName(name);
		}
		properties.setName(name);
	}

	/**
	 * Gets the name of this spot.
	 * 
	 * @return the spot name
	 */
	public String getName() {
		if (properties.getName() == null) {
			String name = getRoi() != null ? getRoi().getName() : "unnamed_spot";
			properties.setName(name);
		}
		return properties.getName();
	}

	/**
	 * Gets the combined stimulus and concentration fields.
	 * 
	 * @return the combined string
	 */
	public String getCombinedStimulusConcentration() {
		return properties.getStimulus() + "_" + properties.getConcentration();
	}

	// === PROPERTIES ACCESS ===

	public SpotProperties getProperties() {
		return properties;
	}

	public boolean isConsumedBeforeRecording() {
		return properties.isConsumedBeforeRecording();
	}

	public void setConsumedBeforeRecording(boolean consumedBeforeRecording) {
		properties.setConsumedBeforeRecording(consumedBeforeRecording);
	}

	public double getConsumedReferenceT0() {
		return properties.getConsumedReferenceT0();
	}

	public void setConsumedReferenceT0(double consumedReferenceT0) {
		properties.setConsumedReferenceT0(consumedReferenceT0);
	}

	/**
	 * Gets the SpotID for this spot.
	 * 
	 * @return the SpotID (unique identifier), or null if not set
	 */
	public SpotID getSpotUniqueID() {
		return properties.getSpotUniqueID();
	}

	/**
	 * Sets the SpotID for this spot.
	 * 
	 * @param spotID the SpotID to set
	 * @throws IllegalArgumentException if spotID is null
	 */
	public void setSpotUniqueID(SpotID spotID) {
		Objects.requireNonNull(spotID, "SpotID cannot be null");
		properties.setSpotUniqueID(spotID);
	}

	// === FIELD ACCESS ===

	/**
	 * Gets a field value based on the column header.
	 * 
	 * @param fieldEnum the field enum
	 * @return the field value as string
	 */
	public String getField(EnumXLSColumnHeader fieldEnum) {
		Objects.requireNonNull(fieldEnum, "Field enum cannot be null");

		switch (fieldEnum) {
		case SPOT_STIM:
			return properties.getStimulus();
		case SPOT_CONC:
			return properties.getConcentration();
		case SPOT_VOLUME:
			return String.valueOf(properties.getSpotVolume());
		default:
			return null;
		}
	}

	/**
	 * Sets a field value based on the column header.
	 * 
	 * @param fieldEnum the field enum
	 * @param value     the value to set
	 */
	public void setField(EnumXLSColumnHeader fieldEnum, String value) {
		Objects.requireNonNull(fieldEnum, "Field enum cannot be null");
		Objects.requireNonNull(value, "Value cannot be null");

		switch (fieldEnum) {
		case SPOT_STIM:
			properties.setStimulus(value);
			break;
		case SPOT_CONC:
			properties.setConcentration(value);
			break;
		case SPOT_VOLUME:
			try {
				double volume = CsvNumberParsing.parseDouble(value);
				properties.setSpotVolume(volume);
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("Invalid volume value: " + value, e);
			}
			break;
		default:
			// Ignore unsupported fields
			break;
		}
	}

	/**
	 * Gets the cage position string for Excel export.
	 * 
	 * @param resultType the export option
	 * @return the formatted cage position string
	 */
	public String getCagePosition(EnumResults resultType) {
		Objects.requireNonNull(resultType, "Export option cannot be null");

		int cagePosition = properties.getCagePosition();

		switch (resultType) {
		case DISTANCE:
		case ISALIVE:
			return cagePosition + "(T=B)";
		case XYIMAGE:
		case YVSFOOD:
			return cagePosition == 0 ? "x" : "y";
		default:
			return String.valueOf(cagePosition);
		}
	}

	// === MEASUREMENTS ACCESS ===

	/**
	 * Get access to measurements
	 * 
	 * @return measurements
	 */

	public long isThereAnyMeasuresDone(EnumResults resultType) {
		switch (resultType) {
		case FILTER_GREY:
			return filterMeasurements.getRoiNormalizedGreySignal().getCount();
		case FILTER_GREY_FLY_MASKED:
			return filterMeasurements.getFlyPixelExcludedGreySignal().getCount();
		case FILTER_GREY_SMOOTHED:
		case AGG_FILTER_DEPLETION:
			return filterMeasurements.getSmoothedFlyPixelExcludedGreySignal().getCount();
		case COLOR_GREY_SMOOTHED:
			return colorDistanceMeasurements.getGreySumClean().getCount();
		case COLOR_GREY_PRE_GATE:
			return colorDistanceMeasurements.getGreySumPreFly().getCount();
		case AGG_COLOR_DEPLETION:
			return colorDistanceMeasurements.getGreySumClean().getCount();
		case AGG_COLOR_PIXEL_SUM:
			return colorDistanceMeasurements.getAreaCount().getCount();
		case CAGE_GREY_MEDIAN:
			return filterMeasurements.getRoiNormalizedGreySignal().getCount();
		case FLY_PIXEL_COUNT:
			return filterMeasurements.getFlyCoveredPixelCount().getCount();
		case COLOR_PIXEL_COUNT:
			return colorDistanceMeasurements.getAreaCount().getCount();
		case COLOR_GREY:
			return colorDistanceMeasurements.getGreySum().getCount();
		default:
			return 0;
		}
	}

	/**
	 * Gets the sum measurements.
	 * 
	 * @return the sum measurements
	 */
	public SpotMeasure getRoiNormalizedGreySignal() {
		return filterMeasurements.getRoiNormalizedGreySignal();
	}

	/**
	 * Gets the clean measurements.
	 * 
	 * @return the clean measurements
	 */
	public SpotMeasure getSmoothedFlyPixelExcludedGreySignal() {
		return filterMeasurements.getSmoothedFlyPixelExcludedGreySignal();
	}

	/**
	 * Gets the no-fly measurements (fly shadow excluded).
	 * 
	 * @return the no-fly measurements
	 */
	public SpotMeasure getFlyPixelExcludedGreySignal() {
		return filterMeasurements.getFlyPixelExcludedGreySignal();
	}

	/**
	 * Gets the fly presence measurements.
	 * 
	 * @return the fly presence measurements
	 */
	public SpotMeasure getFlyCoveredPixelCount() {
		return filterMeasurements.getFlyCoveredPixelCount();
	}

	public SpotMeasure getColorDistanceSelectedPixelCount() {
		return colorDistanceMeasurements.getAreaCount();
	}

	public SpotMeasure getColorDistanceGreySignal() {
		return colorDistanceMeasurements.getGreySum();
	}

	public SpotMeasure getColorDistanceGreySignalBeforeOccupancyCheck() {
		return colorDistanceMeasurements.getGreySumPreFly();
	}

	public SpotMeasure getSmoothedColorDistanceGreySignal() {
		return colorDistanceMeasurements.getGreySumClean();
	}

	public SpotColorDistanceMeasurements getColorDistanceMeasurements() {
		return colorDistanceMeasurements;
	}

	public SpotMeasure getAboveThresholdStripRowFraction() {
		return kymographMeasurements.getAboveThresholdStripRowFraction();
	}

	public SpotMeasure getAbsoluteStripRowFractionChange() {
		return kymographMeasurements.getAbsoluteStripRowFractionChange();
	}

	public SpotMeasure getGreenMaskHeight() {
		return kymographMeasurements.getGreenMaskHeight();
	}

	public SpotMeasure getGreenMaskHeightToPeakRatio() {
		return kymographMeasurements.getGreenMaskHeightToPeakRatio();
	}

	public SpotMeasure getCrossLineSignalToBaselineRatio() {
		return kymographMeasurements.getCrossLineSignalToBaselineRatio();
	}

	public SpotMeasure getRimCoverageToBaselineRatio() {
		return kymographMeasurements.getRimCoverageToBaselineRatio();
	}

	public SpotRimGeometry getRimGeometry() {
		return rimGeometry;
	}

	public SpotKymographMeasurements getKymographMeasurements() {
		return kymographMeasurements;
	}

	/**
	 * Gets measurements for a specific export option.
	 * 
	 * @param resultType the export option
	 * @return the corresponding measurements
	 */
	public SpotMeasure getMeasurements(EnumResults resultType) {
		Objects.requireNonNull(resultType, "Export option cannot be null");

		switch (resultType) {
		case FILTER_GREY:
			return filterMeasurements.getRoiNormalizedGreySignal();
		case FILTER_GREY_FLY_MASKED:
			return filterMeasurements.getFlyPixelExcludedGreySignal();
		case FILTER_GREY_SMOOTHED:
			return filterMeasurements.getSmoothedFlyPixelExcludedGreySignal();
		case AGG_FILTER_DEPLETION:
			return filterMeasurements.getSmoothedFlyPixelExcludedGreySignal();
		case CAGE_GREY_MEDIAN:
			return filterMeasurements.getRoiNormalizedGreySignal();
		case FLY_PIXEL_COUNT:
			return filterMeasurements.getFlyCoveredPixelCount();
		case COLOR_PIXEL_COUNT:
			return colorDistanceMeasurements.getAreaCount();
		case COLOR_GREY:
			return colorDistanceMeasurements.getGreySum();
		case COLOR_GREY_PRE_GATE:
			return colorDistanceMeasurements.getGreySumPreFly();
		case COLOR_GREY_SMOOTHED:
			return colorDistanceMeasurements.getGreySumClean();
		case AGG_COLOR_DEPLETION:
			return colorDistanceMeasurements.getGreySumClean();
		case AGG_COLOR_PIXEL_SUM:
			return colorDistanceMeasurements.getAreaCount();
		case KYMO_ROW_FRACTION:
			return kymographMeasurements.getAboveThresholdStripRowFraction();
		case KYMO_ROW_FRACTION_CHANGE:
			return kymographMeasurements.getAbsoluteStripRowFractionChange();
		case KYMO_GREEN_HEIGHT:
			return kymographMeasurements.getGreenMaskHeight();
		case KYMO_GREEN_HEIGHT_RATIO:
			return kymographMeasurements.getGreenMaskHeightToPeakRatio();
		case X_LINE_FRACTION:
			return kymographMeasurements.getCrossLineSignalFraction();
		case X_LINE_RATIO:
			return kymographMeasurements.getCrossLineSignalToBaselineRatio();
		case RIM_LINE_FRACTION:
			return kymographMeasurements.getRimCoverageFraction();
		case RIM_LINE_RATIO:
			return kymographMeasurements.getRimCoverageToBaselineRatio();
		default:
			return null;
		}
	}

	// === VALIDATION ===

	/**
	 * Checks if this spot is valid.
	 * 
	 * @return true if valid
	 */
	public boolean isValid() {
		return metadata.isValid();
	}

	/**
	 * Sets the validity of this spot.
	 * 
	 * @param valid the validity flag
	 */
	public void setValid(boolean valid) {
		metadata.setValid(valid);
	}

	/**
	 * Checks if this spot is ready for analysis.
	 * 
	 * @return true if ready for analysis
	 */
	public boolean isReadyForAnalysis() {
		return metadata.isOkToAnalyze();
	}

	/**
	 * Sets whether this spot is ready for analysis.
	 * 
	 * @param ready the ready flag
	 */
	public void setReadyForAnalysis(boolean ready) {
		metadata.setOkToAnalyze(ready);
	}

	/**
	 * Gets the mask2D spot.
	 * 
	 * @return the mask2D spot
	 */
	public BooleanMask2D getMask2DSpot() {
		return metadata.getMask2DSpot();
	}

	/**
	 * Sets the mask2D spot.
	 * 
	 * @param mask2DSpot the mask2D spot to set
	 */
	public void setMask2DSpot(BooleanMask2D mask2DSpot) {
		metadata.setMask2DSpot(mask2DSpot);
	}

	/**
	 * Gets spotImage.
	 * 
	 * @return spotImage
	 */
	public IcyBufferedImage getSpotImage() {
		return metadata.getSpotImage();
	}

	/**
	 * Sets spotImage.
	 * 
	 * @param IcyBufferedImage to set
	 */
	public void setSpotImage(IcyBufferedImage image) {
		metadata.setSpotImage(image);
	}

	/**
	 * Gets spotImage FileName.
	 * 
	 * @return spotImage
	 */
	public String getSpotFilenameTiff() {
		return metadata.getSpotFilenameTiff();
	}

	/**
	 * Sets spotImage.
	 * 
	 * @param IcyBufferedImage to set
	 */
	public void setSpotFilenameTiff(String name) {
		metadata.setSpotFilenameTiff(name);
	}

	public int getSpotKymographT() {
		return metadata.getSpotKymographT();
	}

	public void setSpotKymographT(int spotKymographT) {
		this.metadata.setSpotKymographT(spotKymographT);
	}

	public int getSpotCamDataT() {
		return metadata.getSpotCamDataT();
	}

	public void setSpotCamDataT(int spotCamDataT) {
		this.metadata.setSpotCamDataT(spotCamDataT);
	}

	// === SELECTION ===

	/**
	 * Checks if this spot is selected based on the provided indexes.
	 * 
	 * @param selectedIndexes the list of selected indexes
	 * @return true if this spot is selected
	 */
	public boolean isSelected(List<Integer> selectedIndexes) {
		if (selectedIndexes == null || selectedIndexes.isEmpty()) {
			return false;
		}

		int spotIndex = properties.getSpotArrayIndex();
		return selectedIndexes.contains(spotIndex);
	}

	/**
	 * Checks if there are any measurements done for the specified option.
	 * 
	 * @param resultType the export option
	 * @return true if measurements exist
	 */
	public boolean hasMeasurements(EnumResults resultType) {
		SpotMeasure measure = getMeasurements(resultType);
		return measure != null && measure.getCount() > 0;
	}

	// === MEASUREMENTS PROCESSING ===

	/**
	 * Gets spot measures for Excel export pass 1 using per-frame timestamps and Excel grid.
	 */
	public List<Double> getMeasuresForExcelPass1(EnumResults resultType, SpotExcelTimeline.SpotExcelGrid grid) {
		SpotMeasure measure = getMeasurements(resultType);
		if (measure == null) {
			return new ArrayList<>();
		}
		return measure.getValuesResampledToExcelGrid(grid);
	}

	/**
	 * Restores clipped spot measures.
	 */
	public void restoreClippedMeasures() {
		filterMeasurements.restoreClippedMeasures();
		colorDistanceMeasurements.restoreClippedMeasures();
		kymographMeasurements.restoreClippedMeasures();
	}

	/**
	 * Transfers ROI measures to Level2D.
	 */
	public void transferRoiMeasuresToLevel2D() {
		filterMeasurements.transferRoiMeasuresToLevel2D();
		colorDistanceMeasurements.transferRoiMeasuresToLevel2D();
		kymographMeasurements.transferRoiMeasuresToLevel2D();
	}

	// === IMAGE PROCESSING ===

	/**
	 * Adjusts Level2D measures to image width.
	 * 
	 * @param imageWidth the image width
	 */
	public void adjustLevel2DMeasuresToImageWidth(int imageWidth) {
		filterMeasurements.adjustLevel2DMeasuresToImageWidth(imageWidth);
		colorDistanceMeasurements.adjustLevel2DMeasuresToImageWidth(imageWidth);
		kymographMeasurements.adjustLevel2DMeasuresToImageWidth(imageWidth);
	}

	/**
	 * Crops Level2D measures to image width.
	 * 
	 * @param imageWidth the image width
	 */
	public void cropLevel2DMeasuresToImageWidth(int imageWidth) {
		filterMeasurements.cropLevel2DMeasuresToImageWidth(imageWidth);
		colorDistanceMeasurements.cropLevel2DMeasuresToImageWidth(imageWidth);
	}

	/**
	 * Initializes Level2D measures.
	 */
	public void initializeLevel2DMeasures() {
		filterMeasurements.initializeLevel2DMeasures();
		colorDistanceMeasurements.initializeLevel2DMeasures();
	}

	/**
	 * Transfer measures to Level2D.
	 */
	public void transferMeasuresToLevel2D() {
		filterMeasurements.transferMeasuresToLevel2D();
		colorDistanceMeasurements.transferMeasuresToLevel2D();
	}

	/**
	 * Transfers spot measures to ROIs.
	 * 
	 * @param imageHeight the image height
	 * @return the list of ROIs
	 */
	public List<ROI2D> transferMeasuresToRois(int imageHeight) {
		return filterMeasurements.transferLevel2DToRois(imageHeight);
	}

	/**
	 * Transfers ROI to measures.
	 * 
	 * @param roi         the ROI
	 * @param imageHeight the image height
	 */
	public void transferRoiToMeasures(ROI2D roi, int imageHeight) {
		filterMeasurements.transferRoiToMeasures(roi, imageHeight);
		colorDistanceMeasurements.transferRoiToMeasures(roi, imageHeight);
	}

	// === CSV EXPORT/IMPORT ===

	/**
	 * Exports measures section header to CSV.
	 *
	 * @param measureType  the measure type
	 * @param csvSeparator the CSV separator
	 * @return the CSV header string
	 */
	public String exportMeasuresSectionHeader(EnumResults measureType, String csvSeparator) {
		return SpotPersistence.csvExportMeasureSectionHeader(measureType, csvSeparator);
	}

	/**
	 * Exports measures of one type to CSV.
	 *
	 * @param measureType  the measure type
	 * @param csvSeparator the CSV separator
	 * @return the CSV data string
	 */
	public String exportMeasuresOneType(EnumResults measureType, String csvSeparator) {
		return SpotPersistence.csvExportMeasuresOneType(this, measureType, csvSeparator);
	}

	/**
	 * Imports measures of one type from CSV.
	 *
	 * @param measureType the measure type
	 * @param data        the CSV data
	 * @param includeX    whether to include X coordinates
	 * @param includeY    whether to include Y coordinates
	 */
	public void importMeasuresOneType(EnumResults measureType, String[] data, boolean includeX, boolean includeY) {
		SpotPersistence.csvImportSpotData(this, measureType, data, includeX, includeY);
	}

	// === XML SERIALIZATION ===

	/**
	 * Loads measurements from XML. Used by SpotPersistence.xmlLoadMeasures.
	 *
	 * @param node the XML node
	 * @return true if successful
	 */
	public boolean loadMeasurementsFromXml(Node node) {
		return filterMeasurements.loadFromXml(node);
	}

	/**
	 * Saves measurements to XML. Used by SpotPersistence.xmlSaveSpot.
	 *
	 * @param node the XML node
	 * @return true if successful
	 */
	public boolean saveMeasurementsToXml(Node node) {
		return filterMeasurements.saveToXml(node);
	}

	/**
	 * Loads spot data from XML.
	 *
	 * @param node the XML node
	 * @return true if successful
	 */
	public boolean loadFromXml(Node node) {
		return SpotPersistence.xmlLoadSpot(node, this);
	}

	/**
	 * Saves spot data to XML.
	 *
	 * @param node the XML node
	 * @return true if successful
	 */
	public boolean saveToXml(Node node) {
		return SpotPersistence.xmlSaveSpot(node, this);
	}

	// === INNER CLASSES ===

	/**
	 * Encapsulates spot measurements with clean separation of concerns.
	 */
	private static class SpotFilterMeasurements {
		private final SpotMeasure sumIn;
		private final SpotMeasure sumNoFly;
		private final SpotMeasure sumClean;
		private final SpotMeasure flyPresent;

		SpotFilterMeasurements() {
			this.sumIn = new SpotMeasure("sum");
			this.sumNoFly = new SpotMeasure("sumNoFly");
			this.sumClean = new SpotMeasure("clean");
			this.flyPresent = new SpotMeasure("flyPresent");
		}

		SpotFilterMeasurements(SpotFilterMeasurements source, boolean includeData) {
			this.sumIn = new SpotMeasure("sum");
			this.sumNoFly = new SpotMeasure("sumNoFly");
			this.sumClean = new SpotMeasure("clean");
			this.flyPresent = new SpotMeasure("flyPresent");

			if (includeData) {
				copyFrom(source);
			}
		}

		void copyFrom(SpotFilterMeasurements source) {
			sumIn.copyMeasures(source.sumIn);
			sumNoFly.copyMeasures(source.sumNoFly);
			sumClean.copyMeasures(source.sumClean);
			flyPresent.copyMeasures(source.flyPresent);
		}

		void addFrom(SpotFilterMeasurements source) {
			sumIn.addMeasures(source.sumIn);
			sumNoFly.addMeasures(source.sumNoFly);
			sumClean.addMeasures(source.sumClean);
			flyPresent.addMeasures(source.flyPresent);
		}

		void computePI(SpotFilterMeasurements measure1, int n1, SpotFilterMeasurements measure2, int n2) {
			sumIn.computePI(measure1.sumIn, measure2.sumIn);
			sumNoFly.computePI(measure1.sumNoFly, measure2.sumNoFly);
			sumClean.computePI(measure1.sumClean, measure2.sumClean);
		}

		void computeSUM(SpotFilterMeasurements measure1, int n1, SpotFilterMeasurements measure2, int n2) {
			sumIn.computeSUM(measure1.sumIn, n1, measure2.sumIn, n2);
			sumNoFly.computeSUM(measure1.sumNoFly, n1, measure2.sumNoFly, n2);
			sumClean.computeSUM(measure1.sumClean, n1, measure2.sumClean, n2);
			flyPresent.combineIsPresent(measure1.flyPresent, n1, measure2.flyPresent, n2);
		}

		void normalizeMeasures() {
			sumIn.normalizeValues();
			sumNoFly.normalizeValues();
			sumClean.normalizeValues();
		}

		SpotMeasure getRoiNormalizedGreySignal() {
			return sumIn;
		}

		SpotMeasure getFlyPixelExcludedGreySignal() {
			return sumNoFly;
		}

		SpotMeasure getSmoothedFlyPixelExcludedGreySignal() {
			return sumClean;
		}

		SpotMeasure getFlyCoveredPixelCount() {
			return flyPresent;
		}

		void restoreClippedMeasures() {
			restoreClippedMeasure(sumIn);
			restoreClippedMeasure(sumNoFly);
			restoreClippedMeasure(sumClean);
			restoreClippedMeasure(flyPresent);
		}

		private void restoreClippedMeasure(SpotMeasure measure) {
			if (measure != null) {
				measure.getSpotLevel2D().restoreCroppedLevel2D();
			}
		}

		public void transferMeasuresToLevel2D() {
			if (sumIn != null)
				sumIn.transferValuesToLevel2D();
			if (sumNoFly != null)
				sumNoFly.transferValuesToLevel2D();
			if (sumClean != null)
				sumClean.transferValuesToLevel2D();
			if (flyPresent != null)
				flyPresent.transferIsPresentToLevel2D();
		}

		void transferRoiMeasuresToLevel2D() {
			if (sumIn != null)
				sumIn.getSpotLevel2D().transferROItoLevel2D();
			if (sumNoFly != null)
				sumNoFly.getSpotLevel2D().transferROItoLevel2D();
			if (sumClean != null)
				sumClean.getSpotLevel2D().transferROItoLevel2D();
			if (flyPresent != null)
				flyPresent.getSpotLevel2D().transferROItoLevel2D();
		}

		void adjustLevel2DMeasuresToImageWidth(int imageWidth) {
			if (sumIn != null)
				sumIn.getSpotLevel2D().adjustLevel2DToImageWidth(imageWidth);
			if (sumNoFly != null)
				sumNoFly.getSpotLevel2D().adjustLevel2DToImageWidth(imageWidth);
			if (sumClean != null)
				sumClean.getSpotLevel2D().adjustLevel2DToImageWidth(imageWidth);
			if (flyPresent != null)
				flyPresent.getSpotLevel2D().adjustLevel2DToImageWidth(imageWidth);
		}

		void cropLevel2DMeasuresToImageWidth(int imageWidth) {
			if (sumIn != null)
				sumIn.getSpotLevel2D().cropLevel2DToNPoints(imageWidth);
			if (sumNoFly != null)
				sumNoFly.getSpotLevel2D().cropLevel2DToNPoints(imageWidth);
			if (sumClean != null)
				sumClean.getSpotLevel2D().cropLevel2DToNPoints(imageWidth);
			if (flyPresent != null)
				flyPresent.getSpotLevel2D().cropLevel2DToNPoints(imageWidth);
		}

		void initializeLevel2DMeasures() {
			if (sumIn != null)
				sumIn.getSpotLevel2D().clearLevel2D();
			if (sumNoFly != null)
				sumNoFly.getSpotLevel2D().clearLevel2D();
			if (sumClean != null)
				sumClean.getSpotLevel2D().clearLevel2D();
			if (flyPresent != null)
				flyPresent.getSpotLevel2D().clearLevel2D();
		}

		List<ROI2D> transferLevel2DToRois(int imageHeight) {
			List<ROI2D> rois = new ArrayList<>();
			if (sumIn != null) {
				ROI2DPolyLine roi = sumIn.getSpotLevel2D().getROIForImage("sum", 0, imageHeight);
				if (roi != null)
					rois.add(roi);
			}
			return rois;
		}

		void transferRoiToMeasures(ROI2D roi, int imageHeight) {
			if (sumIn != null)
				transferRoiToMeasureValue(roi, imageHeight, sumIn);
			if (sumNoFly != null)
				transferRoiToMeasureValue(roi, imageHeight, sumNoFly);
			if (sumClean != null)
				transferRoiToMeasureValue(roi, imageHeight, sumClean);
			if (flyPresent != null)
				transferRoiToMeasureBoolean(roi, flyPresent);
		}

		private void transferRoiToMeasureValue(ROI2D roi, int imageHeight, SpotMeasure measure) {
			if (roi != null && measure != null) {
				measure.getSpotLevel2D().transferROItoLevel2D();
			}
		}

		private void transferRoiToMeasureBoolean(ROI2D roi, SpotMeasure measure) {
			if (roi != null && measure != null) {
				measure.getSpotLevel2D().transferROItoLevel2D();
			}
		}

		boolean loadFromXml(Node node) {
			return true;
		}

		boolean saveToXml(Node node) {
			return true;
		}
	}

	/**
	 * Encapsulates spot metadata with clean access patterns.
	 */
	private static class SpotMetadata {
		private boolean valid = true;
		private boolean okToAnalyze = true;
		private int kymographIndex = -1;
		private int spotCamDataT = -1;
		private int spotKymographT = -1;
		private String spotFilenameTiff;
		private IcyBufferedImage spotImage;
		private BooleanMask2D mask2DSpot;

		SpotMetadata() {
		}

		SpotMetadata(SpotMetadata source) {
			this.valid = source.valid;
			this.okToAnalyze = source.okToAnalyze;
			this.kymographIndex = source.kymographIndex;
			this.spotCamDataT = source.spotCamDataT;
			this.spotKymographT = source.spotKymographT;
			this.spotFilenameTiff = source.spotFilenameTiff;
			this.spotImage = source.spotImage;
			this.mask2DSpot = source.mask2DSpot;
		}

		boolean isValid() {
			return valid;
		}

		void setValid(boolean valid) {
			this.valid = valid;
		}

		boolean isOkToAnalyze() {
			return okToAnalyze;
		}

		void setOkToAnalyze(boolean okToAnalyze) {
			this.okToAnalyze = okToAnalyze;
		}

//		int getKymographIndex() {
//			return kymographIndex;
//		}
//
//		void setKymographIndex(int kymographIndex) {
//			this.kymographIndex = kymographIndex;
//		}

		int getSpotCamDataT() {
			return spotCamDataT;
		}

		void setSpotCamDataT(int spotCamDataT) {
			this.spotCamDataT = spotCamDataT;
		}

		int getSpotKymographT() {
			return spotKymographT;
		}

		void setSpotKymographT(int spotKymographT) {
			this.spotKymographT = spotKymographT;
		}

		String getSpotFilenameTiff() {
			return spotFilenameTiff;
		}

		void setSpotFilenameTiff(String spotFilenameTiff) {
			this.spotFilenameTiff = spotFilenameTiff;
		}

		IcyBufferedImage getSpotImage() {
			return spotImage;
		}

		void setSpotImage(IcyBufferedImage spotImage) {
			this.spotImage = spotImage;
		}

		BooleanMask2D getMask2DSpot() {
			return mask2DSpot;
		}

		void setMask2DSpot(BooleanMask2D mask2DSpot) {
			this.mask2DSpot = mask2DSpot;
		}
	}

}
