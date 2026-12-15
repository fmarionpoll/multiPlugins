package plugins.fmp.multitools.experiment;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.swing.SwingUtilities;

import icy.canvas.IcyCanvas;
import icy.canvas.Layer;
import icy.gui.viewer.Viewer;
import icy.image.IcyBufferedImage;
import icy.image.ImageUtil;
import icy.roi.ROI;
import icy.roi.ROI2D;
import icy.sequence.Sequence;
import icy.sequence.SequencePrefetcher;
import plugins.fmp.multitools.experiment.cafe.CafeViewOptionsDTO;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.cages.Cages;
import plugins.fmp.multitools.experiment.cages.CagesPersistence.Persistence;
import plugins.fmp.multitools.experiment.cages.CagesPersistenceLegacy;
import plugins.fmp.multitools.experiment.cages.CagesSequenceMapper;
import plugins.fmp.multitools.experiment.capillaries.Capillaries;
import plugins.fmp.multitools.experiment.capillaries.CapillariesDescription;
import plugins.fmp.multitools.experiment.capillaries.CapillariesKymosMapper;
import plugins.fmp.multitools.experiment.capillaries.DetectionProvenanceSupport;
import plugins.fmp.multitools.experiment.capillary.Capillary;
import plugins.fmp.multitools.experiment.capillary.CapillaryMeasuredTipsOverlay;
import plugins.fmp.multitools.experiment.ids.CapillaryID;
import plugins.fmp.multitools.experiment.inspection.EventReview;
import plugins.fmp.multitools.experiment.sequence.ImageAdjustmentOptions;
import plugins.fmp.multitools.experiment.sequence.ImageFileData;
import plugins.fmp.multitools.experiment.sequence.ImageLoader;
import plugins.fmp.multitools.experiment.sequence.ImageProcessingResult;
import plugins.fmp.multitools.experiment.sequence.KymographInfo;
import plugins.fmp.multitools.experiment.sequence.MeasureRoiSync;
import plugins.fmp.multitools.experiment.sequence.MeasureRoiSync.MeasureRoiFilter;
import plugins.fmp.multitools.experiment.sequence.ROIsAtTProvider;
import plugins.fmp.multitools.experiment.sequence.SequenceCamData;
import plugins.fmp.multitools.experiment.sequence.SequenceKymos;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.experiment.spots.Spots;
import plugins.fmp.multitools.experiment.spots.SpotsPersistenceLegacy;
import plugins.fmp.multitools.experiment.spots.SpotsSequenceMapper;
import plugins.fmp.multitools.experiment.timebase.FrameTimeScale;
import plugins.fmp.multitools.experiment.timebase.MeasureTimebase;
import plugins.fmp.multitools.experiment.timebase.TimestepResolutionContext;
import plugins.fmp.multitools.experiment.timebase.TimestepResolutionResult;
import plugins.fmp.multitools.experiment.timebase.TimestepResolver;
import plugins.fmp.multitools.series.BuildSeries;
import plugins.fmp.multitools.series.options.BuildSeriesOptions;
import plugins.fmp.multitools.service.KymographService;
import plugins.fmp.multitools.tools.DescriptorsIO;
import plugins.fmp.multitools.tools.Directories;
import plugins.fmp.multitools.tools.Logger;
import plugins.fmp.multitools.tools.ROI2D.AlongT;
import plugins.fmp.multitools.tools.results.EnumResults;
import plugins.fmp.multitools.tools.results.Results;
import plugins.fmp.multitools.tools.results.ResultsArray;
import plugins.fmp.multitools.tools.results.ResultsArrayFromCapillaries;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.enums.EnumXLSColumnHeader;
import plugins.kernel.roi.roi2d.ROI2DRectangle;

public class Experiment {
	/** Inspector-only observations, independent of canonical measurements. */
	private final List<EventReview> eventReviews = new ArrayList<>();

	public List<EventReview> getEventReviews() {
		return java.util.Collections.unmodifiableList(eventReviews);
	}

	public void putEventReview(EventReview review) {
		eventReviews.removeIf(previous -> previous.key().equals(review.key()));
		eventReviews.add(review);
	}
	public final static String RESULTS = "results";
	public final static String BIN = "bin_";

	/**
	 * Builds bin directory name from interval in ms, rounding to nearest second
	 * (e.g. 59900 → "bin_60") so small sampling errors do not create bin_59 vs
	 * bin_60 mismatch.
	 */
	public static String binDirectoryNameFromMs(long binMs) {
		return BIN + (int) Math.round(binMs / 1000.0);
	}

	/**
	 * Builds bin directory name from nominal interval in seconds (e.g. 60 →
	 * "bin_60"). Used when the user has confirmed the nominal; factor is 1 in Phase
	 * 1.
	 */
	public static String binDirectoryNameFromNominal(int nominalSec) {
		return BIN + nominalSec;
	}

	private static int parseNominalFromBinDirectoryName(String binDirName) {
		if (binDirName == null || !binDirName.startsWith(BIN))
			return -1;
		try {
			return Integer.parseInt(binDirName.substring(BIN.length()));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private String camDataImagesDirectory = null;
	private String resultsDirectory = null;
	private String binDirectory = null;

	private SequenceCamData seqCamData = null;
	private SequenceKymos seqKymos = null;
	private Sequence seqReference = null;

	/**
	 * Default: capillary-named TIFFs (multiCAFE). SPOTS96 sets
	 * {@link KymographKind#CAGE_STACKED_TIFF} when opening an experiment.
	 */
	private KymographKind kymographKind = KymographKind.CAPILLARY_MODEL_TIFF;

	private Cages cages = new Cages();
	private Capillaries capillaries = new Capillaries();
	private Spots spots = new Spots();

	private ExperimentTimeManager timeManager = new ExperimentTimeManager();
	/** Analysis-interval frame timestamps + filenames; persisted as FrameTimeScale.csv. */
	private FrameTimeScale frameTimeScale = null;
	private ExperimentProperties prop = new ExperimentProperties();

	private BinDescription activeBinDescription = new BinDescription();
	private BinDescriptionPersistence binDescriptionPersistence = new BinDescriptionPersistence();
	private transient boolean attemptedBinAutoDetectForLoading = false;

	private double darkFrameThresholdMean = 20.0;
	private double darkFrameRoiX = 100.0;
	private double darkFrameRoiY = 100.0;
	private double darkFrameRoiWidth = 100.0;
	private double darkFrameRoiHeight = 50.0;
	private double flyMmPerPixelX = 1.0;
	private double flyMmPerPixelY = 1.0;

	private BuildSeriesOptions levelDetectionDefaults = new BuildSeriesOptions();
	private BuildSeriesOptions gulpDetectionDefaults = new BuildSeriesOptions();
	private BuildSeriesOptions flyDetect1Defaults = new BuildSeriesOptions();
	private BuildSeriesOptions flyDetect2Defaults = new BuildSeriesOptions();
	private String lastFlyDetectMethod = "";

	public Experiment chainToPreviousExperiment = null;
	public Experiment chainToNextExperiment = null;
	public long chainImageFirst_ms = 0;
	public int experimentID = 0;
	public int col = -1;

	private String generatorProgram = null;
	private String generatorProgramRevision = null;
	private static String staticProgramContext = null;
	private static String staticProgramRevision = null;
	// Flags to prevent race conditions between loading and saving
	private volatile boolean isLoading = false;
	private volatile boolean isSaving = false;
	/**
	 * When true, cage kymograph TIFFs on disk are being replaced; avoid loading
	 * them (same process).
	 */
	private volatile boolean cageKymographDiskRewriteInProgress = false;

	/**
	 * True when experiment was loaded from descriptor version 1.0.0 (MS96 legacy).
	 */
	private boolean legacyExperimentFormat = false;

	// -----------------------------------------

	public Sequence getSeqReference() {
		return seqReference;
	}

	public void setSeqReference(Sequence seqReference) {
		this.seqReference = seqReference;
	}

	public Cages getCages() {
		return cages;
	}

	public void setCages(Cages cages) {
		this.cages = cages;
		if (this.cages != null) {
			this.cages.applyFlyScaleToExistingPositions(flyMmPerPixelX, flyMmPerPixelY);
		}
	}

	public double getFlyMmPerPixelX() {
		return flyMmPerPixelX;
	}

	public void setFlyMmPerPixelX(double flyMmPerPixelX) {
		this.flyMmPerPixelX = flyMmPerPixelX > 0 ? flyMmPerPixelX : 1.0;
		if (cages != null) {
			cages.applyFlyScaleToExistingPositions(this.flyMmPerPixelX, this.flyMmPerPixelY);
		}
	}

	public double getFlyMmPerPixelY() {
		return flyMmPerPixelY;
	}

	public void setFlyMmPerPixelY(double flyMmPerPixelY) {
		this.flyMmPerPixelY = flyMmPerPixelY > 0 ? flyMmPerPixelY : 1.0;
		if (cages != null) {
			cages.applyFlyScaleToExistingPositions(this.flyMmPerPixelX, this.flyMmPerPixelY);
		}
	}

	// __________________________________________________

	public FileTime getFirstImage_FileTime() {
		return timeManager.getFirstImage_FileTime();
	}

	public void setFirstImage_FileTime(FileTime fileTime) {
		timeManager.setFirstImage_FileTime(fileTime);
	}

	public FileTime getLastImage_FileTime() {
		return timeManager.getLastImage_FileTime();
	}

	public void setLastImage_FileTime(FileTime fileTime) {
		timeManager.setLastImage_FileTime(fileTime);
	}

	public long getCamImageFirst_ms() {
		return timeManager.getCamImageFirst_ms();
	}

	public void setCamImageFirst_ms(long ms) {
		timeManager.setCamImageFirst_ms(ms);
	}

	public long getCamImageLast_ms() {
		return timeManager.getCamImageLast_ms();
	}

	public void setCamImageLast_ms(long ms) {
		timeManager.setCamImageLast_ms(ms);
	}

	public long getCamImageBin_ms() {
		return timeManager.getCamImageBin_ms();
	}

	public long getLastAcquisitionMedianMs() {
		return timeManager.getLastAcquisitionMedianMs();
	}

	public long getLastAcquisitionSpanMeanMs() {
		return timeManager.getLastAcquisitionSpanMeanMs();
	}

	public void setCamImageBin_ms(long ms) {
		timeManager.setCamImageBin_ms(ms);
	}

	public long[] getCamImages_ms() {
		long[] ms = timeManager.getCamImages_ms();
		if ((ms == null || ms.length == 0) && frameTimeScale != null && !frameTimeScale.isEmpty()) {
			return frameTimeScale.getRelativeMs();
		}
		return ms;
	}

	public void setCamImages_ms(long[] ms) {
		timeManager.setCamImages_ms(ms);
	}

	public FrameTimeScale getFrameTimeScale() {
		return frameTimeScale;
	}

	public void setFrameTimeScale(FrameTimeScale scale) {
		this.frameTimeScale = scale;
		if (scale != null && !scale.isEmpty()) {
			timeManager.setCamImages_ms(scale.getRelativeMsCopy());
			if (scale.getT0EpochMs() >= 0) {
				timeManager.setCamImageFirst_ms(scale.getT0EpochMs());
			}
			long median = scale.medianDeltaMs();
			if (median > 0) {
				timeManager.setCamImageBin_ms(median);
			}
		}
	}

	/**
	 * Relative frame times in minutes for charts/export. Prefers persisted
	 * {@link FrameTimeScale}; rebuilds from open cam stack if needed.
	 */
	public double[] getMeasureTimeMinutes() {
		ensureFrameTimeScale();
		if (frameTimeScale != null && !frameTimeScale.isEmpty()) {
			return frameTimeScale.toMinutes();
		}
		long[] ms = getCamImages_ms();
		if (ms == null || ms.length == 0) {
			return null;
		}
		double[] minutes = new double[ms.length];
		for (int i = 0; i < ms.length; i++) {
			minutes[i] = ms[i] / 60000.0;
		}
		return minutes;
	}

	/** Analysis-interval frame count (FrameTimeScale or open ImageLoader). */
	public int getAnalysisFrameCount() {
		if (frameTimeScale != null && !frameTimeScale.isEmpty()) {
			return frameTimeScale.size();
		}
		if (seqCamData != null && seqCamData.getImageLoader() != null) {
			return seqCamData.getImageLoader().getNTotalFrames();
		}
		long[] ms = timeManager.getCamImages_ms();
		return ms != null ? ms.length : 0;
	}

	/**
	 * Load or rebuild FrameTimeScale. When cam is open and files differ from the
	 * stored list, rebuild and persist.
	 */
	public FrameTimeScale ensureFrameTimeScale() {
		if (frameTimeScale != null && !frameTimeScale.isEmpty()) {
			if (seqCamData != null && seqCamData.getImageLoader() != null
					&& seqCamData.getImageLoader().getNTotalFrames() > 0
					&& !frameTimeScale.matchesSeqCamData(seqCamData)) {
				rebuildFrameTimeScaleFromCam();
			}
			return frameTimeScale;
		}
		if (resultsDirectory != null) {
			FrameTimeScale loaded = FrameTimeScale.load(resultsDirectory);
			if (loaded != null && !loaded.isEmpty()) {
				setFrameTimeScale(loaded);
				if (seqCamData != null && seqCamData.getImageLoader() != null
						&& seqCamData.getImageLoader().getNTotalFrames() > 0
						&& !frameTimeScale.matchesSeqCamData(seqCamData)) {
					rebuildFrameTimeScaleFromCam();
				}
				return frameTimeScale;
			}
		}
		if (seqCamData != null && seqCamData.getImageLoader() != null
				&& seqCamData.getImageLoader().getNTotalFrames() > 0) {
			rebuildFrameTimeScaleFromCam();
		}
		return frameTimeScale;
	}

	public void rebuildFrameTimeScaleFromCam() {
		if (seqCamData == null) {
			return;
		}
		long t0 = getCamImageFirst_ms();
		if (t0 < 0) {
			getFileIntervalsFromSeqCamData();
			t0 = getCamImageFirst_ms();
		}
		if (t0 < 0) {
			t0 = 0;
		}
		FrameTimeScale built = FrameTimeScale.fromSeqCamData(seqCamData, t0);
		if (built == null || built.isEmpty()) {
			return;
		}
		setFrameTimeScale(built);
		ensureResultsDirectoryFromImagesFolder();
		if (resultsDirectory != null) {
			built.save(resultsDirectory);
		}
	}

	/**
	 * Native measure kymo: column count must equal analysis-interval frame count.
	 */
	public boolean isNativeFrameIndexedKymo() {
		int nFrames = getAnalysisFrameCount();
		if (nFrames <= 0) {
			return false;
		}
		int kymoWidth = getKymoColumnCount();
		return kymoWidth > 0 && kymoWidth == nFrames;
	}

	public int getKymoColumnCount() {
		if (seqKymos != null && seqKymos.getSequence() != null) {
			int w = seqKymos.getSequence().getSizeX();
			if (w > 0) {
				return w;
			}
		}
		if (capillaries != null) {
			for (Capillary cap : capillaries.getList()) {
				if (cap != null && cap.getTopRaw() != null && cap.getTopRaw().getNPoints() > 0) {
					return cap.getTopRaw().getNPoints();
				}
			}
		}
		return -1;
	}

	public long getKymoFirst_ms() {
		if (activeBinDescription != null && activeBinDescription.getFirstKymoColMs() >= 0) {
			return activeBinDescription.getFirstKymoColMs();
		}
		return timeManager.getKymoFirst_ms();
	}

	public void setKymoFirst_ms(long ms) {
		if (activeBinDescription != null) {
			activeBinDescription.setFirstKymoColMs(ms);
		}
		timeManager.setKymoFirst_ms(ms);
	}

	public long getKymoLast_ms() {
		if (activeBinDescription != null && activeBinDescription.getLastKymoColMs() >= 0) {
			return activeBinDescription.getLastKymoColMs();
		}
		return timeManager.getKymoLast_ms();
	}

	public void setKymoLast_ms(long ms) {
		if (activeBinDescription != null) {
			activeBinDescription.setLastKymoColMs(ms);
		}
		timeManager.setKymoLast_ms(ms);
	}

	/**
	 * Kymograph column / analysis bin duration in ms
	 * ({@link plugins.fmp.multitools.experiment.timebase.MeasureTimebase#KYMO_COLUMN_STEP}).
	 * Never returns the camera acquisition interval; that lives in
	 * {@link #getCamImageBin_ms()} / {@link #getPersistedBinCameraIntervalMs()}.
	 */
	public long getKymoBin_ms() {
		repairAnalysisBinIfConflatedWithCamera();
		long activeBinValue = (activeBinDescription != null && activeBinDescription.getBinKymoColMs() > 0)
				? activeBinDescription.getBinKymoColMs()
				: 0;
		long timeManagerValue = timeManager.getKymoBin_ms();

		if (activeBinValue > 0) {
			if (timeManagerValue != activeBinValue) {
				timeManager.setKymoBin_ms(activeBinValue);
			}
			return activeBinValue;
		}
		if (timeManagerValue > 0) {
			return timeManagerValue;
		}
		return 60000L;
	}

	public void setKymoBin_ms(long ms) {
		if (activeBinDescription != null) {
			activeBinDescription.setBinKymoColMs(ms);
		}
		timeManager.setKymoBin_ms(ms);
	}

	/**
	 * Repairs legacy BinDescription where analysis bin was stored as camera dt.
	 */
	public boolean repairAnalysisBinIfConflatedWithCamera() {
		if (activeBinDescription == null) {
			return false;
		}
		if (activeBinDescription.getCameraIntervalMs() <= 0 && timeManager.getCamImageBin_ms() > 0) {
			activeBinDescription.setCameraIntervalMs(timeManager.getCamImageBin_ms());
		}
		boolean repaired = activeBinDescription.repairBinKymoIfConflatedWithCamera();
		if (repaired) {
			timeManager.setKymoBin_ms(activeBinDescription.getBinKymoColMs());
			Logger.info("Experiment: repaired analysis binKymoColMs to " + activeBinDescription.getBinKymoColMs()
					+ " ms (was conflated with camera interval)");
		}
		return repaired;
	}

	/** Median camera sampling interval in seconds, or -1 if unknown. */
	public double getCameraSampleIntervalSec() {
		if (frameTimeScale != null && !frameTimeScale.isEmpty()) {
			long median = frameTimeScale.medianDeltaMs();
			if (median > 0) {
				return median / 1000.0;
			}
		}
		long ms = getCamImageBin_ms();
		if (ms <= 0) {
			ms = getPersistedBinCameraIntervalMs();
		}
		return ms > 0 ? ms / 1000.0 : -1.0;
	}

	/** Analysis / kymo bin in seconds. */
	public double getAnalysisBinSec() {
		int nominal = getNominalIntervalSec();
		if (nominal > 0) {
			return nominal;
		}
		long ms = getKymoBin_ms();
		return ms > 0 ? ms / 1000.0 : -1.0;
	}

	// ----------------------------------

	public Experiment() {
		seqCamData = SequenceCamData.builder().withStatus(EnumStatus.FILESTACK).build();
	}

	public Experiment(String expDirectory) {
		seqCamData = SequenceCamData.builder().withStatus(EnumStatus.FILESTACK).build();
		this.resultsDirectory = expDirectory;
	}

	public Experiment(SequenceCamData seqCamData) {
		this.seqCamData = seqCamData;
		resultsDirectory = this.seqCamData.getImagesDirectory() + File.separator + RESULTS;
		getFileIntervalsFromSeqCamData();
		loadExperimentDescriptors();
	}

	public Experiment(ExperimentDirectories eADF) {
		camDataImagesDirectory = eADF.getCameraImagesDirectory();
		resultsDirectory = eADF.getResultsDirectory();
		seqCamData = SequenceCamData.builder().withStatus(EnumStatus.FILESTACK).build();
		loadExperimentDescriptors();

		ImageLoader imgLoader = seqCamData.getImageLoader();
		imgLoader.setImagesDirectory(eADF.getCameraImagesDirectory());
		List<String> imagesList = ExperimentDirectories.getImagesListFromPathV2(imgLoader.getImagesDirectory(), "jpg");
		seqCamData.loadImageList(imagesList);
		if (eADF.cameraImagesList.size() > 1)
			getFileIntervalsFromSeqCamData();
	}

	// ----------------------------------

	public String getResultsDirectory() {
		return resultsDirectory;
	}

	public boolean isLoading() {
		return isLoading;
	}

	public void setLoading(boolean loading) {
		this.isLoading = loading;
	}

	public boolean isSaving() {
		return isSaving;
	}

	public void setSaving(boolean saving) {
		this.isSaving = saving;
	}

	/**
	 * Whether closing this experiment should write descriptors and measures to disk.
	 * Lazy experiments that were never loaded into memory must not be saved: their
	 * in-memory state is empty and would overwrite valid on-disk interval metadata.
	 */
	public boolean shouldPersistOnClose() {
		return true;
	}

	public boolean isCageKymographDiskRewriteInProgress() {
		return cageKymographDiskRewriteInProgress;
	}

	public void setCageKymographDiskRewriteInProgress(boolean cageKymographDiskRewriteInProgress) {
		this.cageKymographDiskRewriteInProgress = cageKymographDiskRewriteInProgress;
	}

	public boolean isLegacyExperimentFormat() {
		return legacyExperimentFormat;
	}

	public void setLegacyExperimentFormat(boolean legacyExperimentFormat) {
		this.legacyExperimentFormat = legacyExperimentFormat;
	}

	public String toString() {
		return resultsDirectory;
	}

	public void setResultsDirectory(String fileName) {
		resultsDirectory = ExperimentDirectories.getParentIf(fileName, BIN);
	}

	public void setBinDirectory(String bin) {
		binDirectory = bin;
	}

	public String getBinDirectory() {
		return binDirectory;
	}

	public String getImagesDirectory() {
		return camDataImagesDirectory;
	}

	public void setImagesDirectory(String imagesDirectory) {
		this.camDataImagesDirectory = imagesDirectory;
	}

	// ------------------------------ Legacy Metadata Accessors

	public String getExpID() {
		return prop.field_expID;
	}

	public void setExpID(String boxID) {
		prop.field_expID = boxID;
	}

	public String getExperiment() {
		return prop.field_experiment;
	}

	public void setExperiment(String experiment) {
		prop.field_experiment = experiment;
	}

	public String getComment1() {
		return prop.field_comment1;
	}

	public void setComment1(String comment1) {
		prop.field_comment1 = comment1;
	}

	public String getComment2() {
		return prop.field_comment2;
	}

	public void setComment2(String comment2) {
		prop.field_comment2 = comment2;
	}

	public String getStrain() {
		return prop.field_strain;
	}

	public void setStrain(String strain) {
		prop.field_strain = strain;
	}

	public String getSex() {
		return prop.field_sex;
	}

	public void setSex(String sex) {
		prop.field_sex = sex;
	}

	public String getCondition1() {
		return prop.field_stim2;
	}

	public void setCondition1(String condition1) {
		prop.field_stim2 = condition1;
	}

	public String getCondition2() {
		return prop.field_conc2;
	}

	public void setCondition2(String condition2) {
		prop.field_conc2 = condition2;
	}

	public String getGeneratorProgram() {
		return generatorProgram;
	}

	public void setGeneratorProgram(String generatorProgram) {
		this.generatorProgram = generatorProgram;
	}

	public String getGeneratorProgramRevision() {
		return generatorProgramRevision;
	}

	public void setGeneratorProgramRevision(String generatorProgramRevision) {
		this.generatorProgramRevision = generatorProgramRevision;
	}

	public static void setProgramContext(String programName) {
		staticProgramContext = programName;
		staticProgramRevision = null;
	}

	public static void setProgramContext(String programName, String revision) {
		staticProgramContext = programName;
		staticProgramRevision = revision;
	}

	public static String getProgramContext() {
		return staticProgramContext;
	}

	public static String getProgramRevision() {
		return staticProgramRevision;
	}

//	private String getOrDetermineGeneratorProgram() {
//		if (generatorProgram != null) {
//			return generatorProgram;
//		}
//		String programName = determineProgramFromStackTrace();
//		if (programName != null) {
//			return programName;
//		}
//		if (staticProgramContext != null) {
//			return staticProgramContext;
//		}
//		return null;
//	}

//	private String determineProgramFromStackTrace() {
//		return determineProgramFromStackTraceStatic();
//	}

	public static String determineProgramFromStackTraceStatic() {
		StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
		for (StackTraceElement element : stackTrace) {
			String className = element.getClassName();
			try {
				Class<?> clazz = Class.forName(className);
				if (isRootProgramClass(clazz)) {
					return convertClassNameToProgramName(clazz.getSimpleName());
				}
			} catch (ClassNotFoundException e) {
				continue;
			} catch (NoClassDefFoundError e) {
				continue;
			} catch (Exception e) {
				continue;
			}
		}
		return null;
	}

	public static String determineProgramRevisionFromStackTraceStatic() {
		StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
		for (StackTraceElement element : stackTrace) {
			String className = element.getClassName();
			try {
				Class<?> clazz = Class.forName(className);
				if (isRootProgramClass(clazz)) {
					Package pkg = clazz.getPackage();
					return (pkg != null) ? pkg.getImplementationVersion() : null;
				}
			} catch (ClassNotFoundException e) {
				continue;
			} catch (NoClassDefFoundError e) {
				continue;
			} catch (Exception e) {
				continue;
			}
		}
		return null;
	}

	private static boolean isRootProgramClass(Class<?> clazz) {
		String className = clazz.getName();
		String simpleName = clazz.getSimpleName();

		if (className == null || simpleName == null) {
			return false;
		}

		if (className.contains("Experiment") || className.contains("Persistence")
				|| className.contains("fmp_experiment") || className.contains("fmp_tools")) {
			return false;
		}

		try {
			Class<?> superClass = clazz.getSuperclass();
			if (superClass != null && superClass.getName().equals("icy.plugin.abstract_.PluginActionable")) {
				if (simpleName.startsWith("Multi")) {
					return true;
				}
			}
		} catch (Exception e) {
		}

		return false;
	}

	public static String convertClassNameToProgramName(String className) {
		if (className == null || className.isEmpty()) {
			return null;
		}
		char[] chars = className.toCharArray();
		if (chars.length == 0) {
			return className.toLowerCase();
		}
		StringBuilder result = new StringBuilder();
		for (int i = 0; i < chars.length; i++) {
			char c = chars[i];
			if (i == 0) {
				result.append(Character.toLowerCase(c));
			} else if (Character.isUpperCase(c)) {
				result.append(Character.toLowerCase(c));
			} else {
				result.append(c);
			}
		}
		return result.toString();
	}

	public boolean createDirectoryIfDoesNotExist(String directory) {
		Path pathDir = Paths.get(directory);
		if (Files.notExists(pathDir)) {
			try {
				Files.createDirectory(pathDir);
			} catch (IOException e) {
				e.printStackTrace();
				System.out
						.println("Experiment:createDirectoryIfDoesNotExist() Creating directory failed: " + directory);
				return false;
			}
		}
		return true;
	}

	public void checkKymosDirectory(String kymosSubDirectory) {
		if (kymosSubDirectory == null) {
			List<String> listTIFFlocations = Directories.getSortedListOfSubDirectoriesWithTIFF(getResultsDirectory());
			if (listTIFFlocations.size() < 1)
				return;
			boolean found = false;
			for (String subDir : listTIFFlocations) {
				String test = subDir.toLowerCase();
				if (test.contains(Experiment.BIN)) {
					kymosSubDirectory = subDir;
					found = true;
					break;
				}
				if (test.contains(Experiment.RESULTS)) {
					found = true;
					break;
				}
			}
			if (!found) {
				int lowest = getBinStepFromDirectoryName(listTIFFlocations.get(0)) + 1;
				for (String subDir : listTIFFlocations) {
					int val = getBinStepFromDirectoryName(subDir);
					if (val < lowest) {
						lowest = val;
						kymosSubDirectory = subDir;
					}
				}
			}
		}
//		setBinSubDirectory(kymosSubDirectory);
	}

	public void setCameraImagesDirectory(String name) {
		camDataImagesDirectory = name;
	}

	public String getCameraImagesDirectory() {
		return camDataImagesDirectory;
	}

	public void closeSequences() {
		if (seqCamData != null)
			seqCamData.closeSequence();
		if (seqReference != null)
			seqReference.close();
		if (seqKymos != null)
			seqKymos.closeSequence();
	}

	public boolean zopenPositionsMeasures() {
		if (seqCamData == null) {
			// Use builder pattern for initialization
			seqCamData = SequenceCamData.builder().withStatus(EnumStatus.FILESTACK).build();
		}
		loadExperimentDescriptors();
		getFileIntervalsFromSeqCamData();

		return loadCagesMeasures();
	}

//	private boolean zxmlReadDrosoTrack(String filename) {
//		if (filename == null) {
//			filename = getXML_MS96_cages_Location(cages.ID_MS96_cages_XML);
//			if (filename == null)
//				return false;
//		}
//		return cages.xmlReadCagesFromFileNoQuestion(filename);
//	}

//	private String getRootWithNoResultNorBinString(String directoryName) {
//		String name = directoryName.toLowerCase();
//		while (name.contains(RESULTS) || name.contains(BIN))
//			name = Paths.get(resultsDirectory).getParent().toString();
//		return name;
//	}

	private SequenceCamData loadImagesForSequenceCamData(String filename) {
		camDataImagesDirectory = ExperimentDirectories.getImagesDirectoryAsParentFromFileName(filename);
		List<String> imagesList = ExperimentDirectories.getImagesListFromPathV2(camDataImagesDirectory, "jpg");
		seqCamData = null;
		if (imagesList.size() > 0) {
			// Use builder pattern with images directory and list
			seqCamData = SequenceCamData.builder().withImagesDirectory(camDataImagesDirectory)
					.withStatus(EnumStatus.FILESTACK).build();
			seqCamData.setImagesList(imagesList);
			seqCamData.attachSequence(seqCamData.getImageLoader().loadSequenceFromImagesList(imagesList));
		}
		return seqCamData;
	}

	public boolean loadCamDataSpots() {
		load_cages_description_and_measures();
		if (seqCamData != null && seqCamData.getSequence() != null) {
			seqCamData.removeROIsContainingString("spot");
			spots.applyPreConsumedRoiStyles();
			cages.transferCageSpotsToSequenceAsROIs(seqCamData, spots);
		}
		return (seqCamData != null && seqCamData.getSequence() != null);
	}

	public SequenceCamData openSequenceCamData() {
		loadImagesForSequenceCamData(camDataImagesDirectory);
		if (seqCamData != null) {
			loadExperimentDescriptors();
			getFileIntervalsFromSeqCamData();
		}
		return seqCamData;
	}

	public void getFileIntervalsFromSeqCamData() {
		timeManager.getFileIntervalsFromSeqCamData(seqCamData, camDataImagesDirectory);
	}

	public void loadFileIntervalsFromSeqCamData() {
		timeManager.loadFileIntervalsFromSeqCamData(seqCamData, camDataImagesDirectory);
	}

	public String getBinNameFromKymoFrameStep() {
		int nominal = getNominalIntervalSec();
		if (nominal > 0)
			return binDirectoryNameFromNominal(nominal);
		return binDirectoryNameFromMs(getKymoBin_ms());
	}

	/**
	 * Returns the user-confirmed nominal interval in seconds, or -1 if not set
	 * (callers should derive from getKymoBin_ms()).
	 */
	public int getNominalIntervalSec() {
		return activeBinDescription != null ? activeBinDescription.getNominalIntervalSec() : -1;
	}

	public void setNominalIntervalSec(int nominalSec) {
		if (activeBinDescription != null)
			activeBinDescription.setNominalIntervalSec(nominalSec);
	}

	/**
	 * Median raw camera inter-frame spacing in ms persisted in the bin description,
	 * or negative if unknown. Intended for exporters that must not depend on
	 * transient {@link #getCamImageBin_ms()} alone.
	 */
	public long getPersistedBinCameraIntervalMs() {
		return (activeBinDescription != null && activeBinDescription.getCameraIntervalMs() > 0L)
				? activeBinDescription.getCameraIntervalMs()
				: -1L;
	}

	/**
	 * Returns the generation mode of the currently active bin directory (how its
	 * measures were produced). Never returns null.
	 */
	public GenerationMode getGenerationMode() {
		return activeBinDescription != null ? activeBinDescription.getGenerationMode() : GenerationMode.UNKNOWN;
	}

	/**
	 * Sets the generation mode to be recorded the next time bin description is
	 * saved. Plugins should call this before triggering a kymograph build or a
	 * direct-from-stack measure so that the resulting bin_xxx directory carries the
	 * correct metadata.
	 */
	public void setGenerationMode(GenerationMode mode) {
		if (activeBinDescription != null)
			activeBinDescription.setGenerationMode(mode);
	}

	public BinDescription getActiveBinDescription() {
		return activeBinDescription;
	}

	public int getKymoSubsampleFactor() {
		return activeBinDescription != null ? Math.max(1, activeBinDescription.getSubsampleFactor()) : 1;
	}

	public void setKymoSubsampleFactor(int factor) {
		if (activeBinDescription != null) {
			activeBinDescription.setSubsampleFactor(Math.max(1, factor));
		}
	}

	public long[] build_MsTimeIntervalsArray_From_SeqCamData_FileNamesList(long firstImage_ms) {
		long[] ms = timeManager.build_MsTimeIntervalsArray_From_SeqCamData_FileNamesList(seqCamData, firstImage_ms);
		if (seqCamData != null && ms != null && ms.length > 0) {
			FrameTimeScale built = FrameTimeScale.fromSeqCamData(seqCamData, firstImage_ms);
			if (built != null && !built.isEmpty()) {
				setFrameTimeScale(built);
				ensureResultsDirectoryFromImagesFolder();
				if (resultsDirectory != null) {
					built.save(resultsDirectory);
				}
			}
		}
		return ms;
	}

	public void initTmsForFlyPositions(long time_start_ms) {
		timeManager.build_MsTimeIntervalsArray_From_SeqCamData_FileNamesList(seqCamData, time_start_ms);
		// Map flyIndexT -> tMs. flyIndexT can be either a "valid frame index" (0..N-1)
		// or an absolute on-disk frame index (legacy datasets). Use seqCamData to
		// convert absolute indices when needed.
		cages.initCagesTmsForFlyPositions(timeManager.getCamImages_ms(), seqCamData);
	}

	public int findNearestIntervalWithBinarySearch(long value, int low, int high) {
		return timeManager.findNearestIntervalWithBinarySearch(value, low, high);
	}

	public int getSeqCamSizeT() {
		int lastFrame = 0;
		if (seqCamData != null)
			lastFrame = seqCamData.getImageLoader().getNTotalFrames() - 1;
		return lastFrame;
	}

	public String getDirectoryToSaveResults() {
		if (resultsDirectory == null) {
			return null;
		}
		Path dir = Paths.get(resultsDirectory);
		if (binDirectory != null)
			dir = dir.resolve(binDirectory);
		String directory = dir.toAbsolutePath().toString();
		if (!createDirectoryIfDoesNotExist(directory))
			directory = null;
		return directory;
	}

	/**
	 * Sets {@link #resultsDirectory} from the camera stack folder +
	 * {@code results/} when it is still null (same bootstrap as
	 * {@link #loadExperimentDescriptors()}). Needed for workflows that save to disk
	 * without reloading XML (e.g. cage kymograph build).
	 */
	public void ensureResultsDirectoryFromImagesFolder() {
		if (resultsDirectory == null && seqCamData != null) {
			String img = seqCamData.getImagesDirectory();
			if (img != null && !img.isEmpty()) {
				camDataImagesDirectory = img;
				resultsDirectory = camDataImagesDirectory + File.separator + RESULTS;
			}
		}
	}

	// -------------------------------

	/**
	 * Loads experiment-level metadata (description and timing) from the v2/legacy
	 * {@code *Experiment.xml} file.
	 * <p>
	 * This is the primary entry point for experiment description persistence.
	 */
	public boolean xmlLoad_MCExperiment() {
		return loadExperimentDescriptors();
	}

	public boolean saveExperimentDescriptors() {
		ExperimentPersistence persistence = new ExperimentPersistence();
		boolean saved = persistence.saveExperimentDescriptors(this);
		// Also save bin description if interval has been calculated
		// Update binDirectory to match calculated interval before saving
		if (saved && this.timeManager.getCamImageBin_ms() >= 0) {
			// Interval was calculated - ensure binDirectory matches the interval
			long kymoBinMs = getKymoBin_ms();
			if (kymoBinMs > 0) {
				String expectedBinDir = getBinNameFromKymoFrameStep();
				// Extract just the subdirectory name from binDirectory if it's a full path
				String currentBinDirName = binDirectory;
				if (currentBinDirName != null) {
					File binDirFile = new File(currentBinDirName);
					if (binDirFile.isAbsolute()) {
						currentBinDirName = binDirFile.getName();
					}
				}
				// Keep legacy revision folders (…_r1, …_r2) — they still match this interval.
				if (binDirectory == null || currentBinDirName == null
						|| !binDirectoryMatchesKymoIntervalName(currentBinDirName, expectedBinDir)) {
					setBinSubDirectory(expectedBinDir);
					int nominalFromDir = parseNominalFromBinDirectoryName(expectedBinDir);
					if (nominalFromDir > 0)
						setNominalIntervalSec(nominalFromDir);
				}
				// Now save with correct directory name
				saveBinDescription();
			}
		}
		if (saved) {
			ensureFrameTimeScale();
			if (frameTimeScale != null && !frameTimeScale.isEmpty() && resultsDirectory != null) {
				frameTimeScale.save(resultsDirectory);
			}
		}
		return saved;
	}

	/**
	 * True if {@code current} is the canonical bin folder for {@code expectedBase}
	 * or a legacy kymograph revision folder ({@code expectedBase + "_r" + digits})
	 * from older builds.
	 */
	static boolean binDirectoryMatchesKymoIntervalName(String current, String expectedBase) {
		if (current == null || expectedBase == null) {
			return false;
		}
		if (current.equals(expectedBase)) {
			return true;
		}
		String prefix = expectedBase + "_r";
		if (!current.startsWith(prefix)) {
			return false;
		}
		String tail = current.substring(prefix.length());
		if (tail.isEmpty()) {
			return false;
		}
		for (int i = 0; i < tail.length(); i++) {
			if (!Character.isDigit(tail.charAt(i))) {
				return false;
			}
		}
		return true;
	}

	public boolean loadExperimentDescriptors() {
		if (resultsDirectory == null && seqCamData != null) {
			camDataImagesDirectory = seqCamData.getImagesDirectory();
			resultsDirectory = camDataImagesDirectory + File.separator + RESULTS;
		}

		ExperimentPersistence persistence = new ExperimentPersistence();
		boolean loaded = persistence.loadExperimentDescriptors(this);
		if (loaded) {
			checkOffsetValues();
			FrameTimeScale loadedScale = FrameTimeScale.load(resultsDirectory);
			if (loadedScale != null && !loadedScale.isEmpty()) {
				setFrameTimeScale(loadedScale);
			} else if (seqCamData != null && seqCamData.getImageLoader() != null
					&& seqCamData.getImageLoader().getNTotalFrames() > 0) {
				rebuildFrameTimeScaleFromCam();
			}
		}
		return loaded;
	}

	private void checkOffsetValues() {
		if (seqCamData == null)
			return;

		if (seqCamData.getFirstImageMs() < 0)
			seqCamData.setFirstImageMs(0);
		if (seqCamData.getLastImageMs() < 0)
			seqCamData.setLastImageMs(0);
		if (seqCamData.getTimeManager().getBinFirst_ms() < 0)
			seqCamData.getTimeManager().setBinFirst_ms(0);
		if (seqCamData.getTimeManager().getBinLast_ms() < 0)
			seqCamData.getTimeManager().setBinLast_ms(0);
		if (seqCamData.getTimeManager().getBinDurationMs() < 0)
			seqCamData.getTimeManager().setBinDurationMs(60000);
	}

	// -------------------------------

	/**
	 * High-level loader for cage description and measures (legacy \"MS96\" naming).
	 * <p>
	 * Responsibilities:
	 * <ul>
	 * <li>load cage description from results directory (transparent fallback to
	 * legacy formats),</li>
	 * <li>load cage measures from results directory (fallback to active
	 * {@code bin_*} for legacy datasets),</li>
	 * <li>materialize cages and spots as ROIs on {@link SequenceCamData}.</li>
	 * </ul>
	 */
	public boolean load_cages_description_and_measures() {
		String resultsDir = getResultsDirectory();
		boolean cagesLoaded = false;

		// Version 1.0.0 in MCexperiment.xml sets legacy format; multiSPOTS96 uses
		// MS96_cages.xml. Old MultiCAFE experiments also use 1.0.0 but store cages in
		// MCdrosotrack.xml — if MS96 load finds nothing, fall back to MultiCAFE paths.
		if (isLegacyExperimentFormat()) {
			cagesLoaded = CagesPersistenceLegacy.loadFromMS96CagesXml(cages, resultsDir);
			if (cagesLoaded) {
				CagesPersistenceLegacy.loadCageROIsFromMS96CagesXml(cages, resultsDir);
				if (seqCamData != null && seqCamData.getSequence() != null) {
					Sequence seq = seqCamData.getSequence();
					int w = seq.getSizeX();
					int h = seq.getSizeY();
					if (w > 0 && h > 0) {
						cages.ensureCageROIsFromGrid(w, h);
					}
				}
			}
		}
		if (!cagesLoaded) {
			cagesLoaded = loadMultiCafeCagesDescriptionAndMeasures(resultsDir);
		}

		if (cagesLoaded && seqCamData != null && seqCamData.getSequence() != null) {
			CagesSequenceMapper.transferROIsToSequence(cages, seqCamData);
		}

		return cagesLoaded;
	}

	/**
	 * MultiCAFE cage description (Cages.csv / legacy CSV / MCdrosotrack.xml) and
	 * measures from results (fallback to active {@code bin_*}).
	 */
	private boolean loadMultiCafeCagesDescriptionAndMeasures(String resultsDir) {
		boolean cagesLoaded = Persistence.loadDescription(cages, resultsDir);
		ensureBinDirectoryForLoading();
		String binDir = getKymosBinFullDirectory();
		if (!cagesLoaded && binDir != null) {
			String xmlInBin = CagesPersistenceLegacy.resolveMcDrosotrackXmlPath(binDir);
			if (xmlInBin != null) {
				Logger.info("Experiment:load_cages_description_and_measures() Trying legacy MCdrosotrack XML in bin: "
						+ xmlInBin);
				boolean loaded = CagesPersistenceLegacy.xmlReadCagesFromMCdrosotrackXml(cages, xmlInBin);
				if (loaded) {
					cagesLoaded = true;
					Persistence.saveDescription(cages, resultsDir);
				}
			}
		}
		boolean measuresLoaded = false;
		if (resultsDir != null) {
			measuresLoaded = cages.getPersistence().loadMeasures(cages, resultsDir);
		}
		if (!measuresLoaded && binDir != null) {
			cages.getPersistence().loadMeasures(cages, binDir);
		}
		return cagesLoaded;
	}

	public boolean save_cages_description_and_measures() {
		String resultsDir = getResultsDirectory();
		// Always sync latest cage geometry from sequence before persisting.
		CagesSequenceMapper.syncCagesFromSequenceBeforeSave(cages, seqCamData);
		boolean descriptionsSaved = Persistence.saveDescription(cages, resultsDir);

		if (resultsDir != null) {
			cages.getPersistence().saveMeasures(cages, resultsDir);
		}

		return descriptionsSaved;
	}

	// -------------------------------

	private void afterSpotsDispatchedBeforeSpotGeometry() {
		SpotCageHeuristicLayout.applyAfterSpotsDispatched(this);
	}

	/**
	 * Loads spot description and measures for the current experiment.
	 * <p>
	 * Description and measures are read from the results directory when present;
	 * measures fall back to the active {@code bin_*} directory for legacy datasets.
	 * <p>
	 * <b>Experiment Type Behavior:</b>
	 * <ul>
	 * <li><b>multiCAFE:</b> No spots files exist - returns false immediately (no
	 * error)</li>
	 * <li><b>multiSPOTS/multiSPOTS96:</b> Loads spot measures successfully</li>
	 * </ul>
	 * This early exit for multiCAFE experiments improves performance by avoiding
	 * unnecessary file system checks.
	 */
	public boolean load_spots_description_and_measures() {
		String resultsDir = getResultsDirectory();
		// Idempotent reload: DescriptorIndex, combo export, and UI may call this more
		// than once
		// on the same LazyExperiment; MS96 XML loading appends and must not accumulate
		// duplicates.
		spots.clearSpotList();

		if (isLegacyExperimentFormat()) {
			boolean fromXml = CagesPersistenceLegacy.loadSpotsFromMS96CagesXml(spots, resultsDir);
			if (!fromXml) {
				spots.getPersistence().loadDescriptions(spots, resultsDir);
			}
			SpotsPersistenceLegacy.loadMeasuresFromCombinedResults(spots, resultsDir);
			spots.ensureSumNoFlyPresent();
			spots.rebuildSumCleanFromSumNoFly();
			dispatchSpotsToCages();
			afterSpotsDispatchedBeforeSpotGeometry();
			cages.ensureSpotROIsFromCageGeometry(spots);
			spots.applyPreConsumedRoiStyles();
			return !spots.getSpotList().isEmpty();
		}

		if (!spots.hasSpotsFiles(resultsDir)) {
			return false;
		}

		boolean descriptionsLoaded = spots.getPersistence().loadDescriptions(spots, resultsDir);
		boolean measuresLoaded = false;
		String loadedMeasuresDirectory = null;
		if (spots.getPersistence().hasSpotsMeasuresFiles(resultsDir)) {
			measuresLoaded = spots.getPersistence().loadMeasures(spots, resultsDir);
			if (measuresLoaded) loadedMeasuresDirectory = resultsDir;
		}
		if (!measuresLoaded) {
			ensureBinDirectoryForLoading();
			String binDir = getKymosBinFullDirectory();
			if (binDir != null && spots.getPersistence().hasSpotsMeasuresFiles(binDir)) {
				if (spots.getPersistence().loadMeasuresMergeKymo(spots, binDir)) loadedMeasuresDirectory = binDir;
			}
		}
		spots.ensureSumNoFlyPresent();
		spots.rebuildSumCleanFromSumNoFly();
		if (descriptionsLoaded) {
			dispatchSpotsToCages();
			afterSpotsDispatchedBeforeSpotGeometry();
			cages.ensureSpotROIsFromCageGeometry(spots);
			spots.applyPreConsumedRoiStyles();
		}
		mergeKymoSpotMeasuresFromBin(loadedMeasuresDirectory);
		return descriptionsLoaded;
	}

	private void mergeKymoSpotMeasuresFromBin(String loadedMeasuresDirectory) {
		ensureBinDirectoryForLoading();
		String kymoBin = getKymosBinFullDirectory();
		// loadMeasures already includes line measurements. Do not parse the same
		// CSV and primary data again when the fallback used this bin.
		if (kymoBin != null && loadedMeasuresDirectory != null
				&& Paths.get(kymoBin).toAbsolutePath().normalize()
						.equals(Paths.get(loadedMeasuresDirectory).toAbsolutePath().normalize())) return;
		if (kymoBin != null && spots.getPersistence().hasSpotsMeasuresFiles(kymoBin)) {
			spots.getPersistence().loadMeasuresMergeKymo(spots, kymoBin);
		}
	}

	/**
	 * Development-only rebuild: clears in-memory spots, repopulates from {@code MS96_cages.xml},
	 * re-dispatches to cages, applies the same geometry heuristics as a legacy spot load, then saves
	 * {@code SpotsDescription.csv} and cage descriptions (so cage spot-ID lists match new IDs).
	 * <p>
	 * Does not reload or rewrite {@code SpotsMeasures.csv}; existing measure files may no longer
	 * align with new {@link plugins.fmp.multitools.experiment.ids.SpotID}s until measures are recomputed
	 * or restored from backup.
	 *
	 * @return true if MS96 was present, spots were loaded, and description saves succeeded
	 */
	public boolean rebuildSpotsFromMs96Dev() {
		String resultsDir = getResultsDirectory();
		if (resultsDir == null) {
			Logger.warn("Experiment.rebuildSpotsFromMs96Dev: resultsDirectory is null");
			return false;
		}
		if (!CagesPersistenceLegacy.isMs96CagesXmlPresent(resultsDir)) {
			Logger.warn("Experiment.rebuildSpotsFromMs96Dev: MS96_cages.xml not found for " + resultsDir);
			return false;
		}
		if (!load_cages_description_and_measures()) {
			Logger.warn("Experiment.rebuildSpotsFromMs96Dev: load_cages_description_and_measures failed");
			return false;
		}
		spots.clearSpotList();
		if (!CagesPersistenceLegacy.loadSpotsFromMS96CagesXml(spots, resultsDir)) {
			Logger.warn("Experiment.rebuildSpotsFromMs96Dev: loadSpotsFromMS96CagesXml returned false");
			return false;
		}
		dispatchSpotsToCages();
		afterSpotsDispatchedBeforeSpotGeometry();
		cages.ensureSpotROIsFromCageGeometry(spots);
		spots.applyPreConsumedRoiStyles();

		boolean descOk = spots.getPersistence().saveDescriptions(spots, resultsDir);
		boolean cagesOk = save_cages_description_and_measures();
		if (!descOk) {
			Logger.warn("Experiment.rebuildSpotsFromMs96Dev: saveDescriptions failed for " + resultsDir);
		}
		if (!cagesOk) {
			Logger.warn("Experiment.rebuildSpotsFromMs96Dev: save_cages_description_and_measures failed");
		}
		return descOk && cagesOk;
	}

	/**
	 * Saves spot description and measures for the current experiment.
	 * <p>
	 * Description and measures are written to the results directory.
	 */
	public boolean save_spots_description_and_measures() {
		String resultsDir = getResultsDirectory();
		boolean descriptionsSaved = spots.getPersistence().saveDescriptions(spots, resultsDir);
		boolean sharedDirectory = spotsUseResultsDirectoryForKymographs();
		boolean measuresSaved = spots.getPersistence().saveMeasures(spots, resultsDir, sharedDirectory);
		boolean kymographsSaved = sharedDirectory || !spots.getPersistence().hasVerticalMeasurements(spots)
				|| save_kymo_spot_measures();
		return descriptionsSaved && measuresSaved && kymographsSaved;
	}

	/** Saves direct-image methods (filters, colors, X and rim) independently of kymograph bins. */
	public boolean save_image_spot_measures() {
		if (spots == null || getResultsDirectory() == null) return false;
		try {
			Files.createDirectories(Paths.get(getResultsDirectory()));
			return spots.getPersistence().saveMeasures(spots, getResultsDirectory(),
					spotsUseResultsDirectoryForKymographs());
		} catch (IOException e) {
			Logger.error("Cannot create image measurement directory: " + getResultsDirectory(), e);
			return false;
		}
	}

	/** Canonical acquisition directory; changing kymograph bins cannot change image-based inputs. */
	public String getSpotMeasurementsDirectory(SpotMeasurementMethod method) {
		return method.isKymographDerived() ? getKymosBinFullDirectory() : getResultsDirectory();
	}

	/**
	 * Saves kymograph strip measures to {@code SpotsMeasures.csv} in the kymographs
	 * bin directory.
	 */
	public boolean save_kymo_spot_measures() {
		if (spots == null) {
			return false;
		}
		String kymoBin = getKymosBinFullDirectory();
		if (kymoBin == null) {
			return false;
		}
		if (spotsUseResultsDirectoryForKymographs()) {
			return spots.getPersistence().saveMeasures(spots, kymoBin, true);
		}
		return spots.getPersistence().saveKymoMeasures(spots, kymoBin);
	}

	private boolean spotsUseResultsDirectoryForKymographs() {
		String resultsDir = getResultsDirectory();
		String kymoBin = getKymosBinFullDirectory();
		return sameDirectory(resultsDir, kymoBin);
	}

	/**
	 * Removes the selected acquisition methods from memory and from the results
	 * appropriate acquisition directory. Other methods stay.
	 */
	public boolean clearSpotMeasurements(EnumSet<SpotMeasurementMethod> methods) {
		if (spots == null || methods == null || methods.isEmpty()) {
			return false;
		}
		for (String directory : measureDirectories()) {
			EnumSet<SpotMeasurementMethod> scoped = EnumSet.noneOf(SpotMeasurementMethod.class);
			for (SpotMeasurementMethod method : methods) {
				if (sameDirectory(directory, getSpotMeasurementsDirectory(method))) scoped.add(method);
			}
			if (!scoped.isEmpty() && !spots.getPersistence().deleteStoredMeasures(directory, scoped)) {
				return false;
			}
		}
		spots.getPersistence().clearMeasuresInMemory(spots, methods);
		if (cages != null) {
			cages.clearSpotAggregatesCache();
		}
		return true;
	}

	/** Closes the kymograph viewer and deletes cage kymograph images and layout files. */
	public boolean clearCageKymographImages() {
		releaseKymographSequence();
		String bin = getKymosBinFullDirectory();
		if (bin == null || spots == null) {
			return false;
		}
		return spots.getPersistence().deleteCageKymographImages(bin);
	}

	private Set<String> measureDirectories() {
		Set<String> directories = new LinkedHashSet<>();
		if (getResultsDirectory() != null) {
			directories.add(getResultsDirectory());
		}
		String bin = getKymosBinFullDirectory();
		if (bin != null) {
			boolean alreadyListed = false;
			for (String directory : directories) {
				if (sameDirectory(directory, bin)) {
					alreadyListed = true;
					break;
				}
			}
			if (!alreadyListed) {
				directories.add(bin);
			}
		}
		return directories;
	}

	private static boolean sameDirectory(String left, String right) {
		if (left == null || right == null) {
			return false;
		}
		try {
			return Paths.get(left).toAbsolutePath().normalize().equals(Paths.get(right).toAbsolutePath().normalize());
		} catch (RuntimeException e) {
			return left.equals(right);
		}
	}

	// -------------------------------

	/**
	 * Loads capillary description and measures for the current experiment.
	 * <p>
	 * Description and measures are read from the results directory when present;
	 * measures fall back to the active {@code bin_*} directory for legacy datasets.
	 * <p>
	 * <b>Experiment Type Behavior:</b>
	 * <ul>
	 * <li><b>multiCAFE:</b> Loads capillary measures (main data) + kymographs</li>
	 * <li><b>multiSPOTS/multiSPOTS96:</b> No capillaries files exist - returns
	 * false immediately (no error)</li>
	 * </ul>
	 * This early exit for multiSPOTS experiments improves performance by avoiding
	 * unnecessary file system checks.
	 * <p>
	 * Note: Kymographs are always present in multiCAFE (used to construct
	 * measures), but optional in multiSPOTS.
	 */
	public boolean load_capillaries_description_and_measures() {
		String resultsDir = getResultsDirectory();
		boolean descriptionsLoaded = false;
		if (capillaries.getPersistence().hasCapillariesDescriptionFiles(resultsDir)) {
			descriptionsLoaded = capillaries.getPersistence().loadDescriptions(capillaries, resultsDir);
		} else {
			ensureBinDirectoryForLoading();
			String binDir = getKymosBinFullDirectory();
			if (binDir != null) {
				// Legacy fallback #1: some datasets stored MCcapillaries.xml inside bin_xx/
				// instead of results/.
				if (capillaries.getPersistence().hasCapillariesDescriptionFiles(binDir)) {
					descriptionsLoaded = capillaries.getPersistence().loadDescriptions(capillaries, binDir);
				} else {
					// Legacy fallback #2: some early datasets store duplicated capillary
					// descriptions
					// inside per-kymograph XML files in bin_xx/ (line01.xml, ...).
					descriptionsLoaded = capillaries.getPersistence().loadDescriptionsFromLegacyLineXml(capillaries,
							binDir);
				}
				if (descriptionsLoaded) {
					// Auto-migrate to modern description CSV so next loads are fast and consistent.
					capillaries.getPersistence().saveDescriptions(capillaries, resultsDir);
				}
			}
		}

		ensureBinDirectoryForLoading();
		String binDir = getKymosBinFullDirectory();
		boolean measuresLoaded = false;
		if (capillaries.getPersistence().hasCapillariesMeasuresFiles(resultsDir)) {
			measuresLoaded = capillaries.getPersistence().loadMeasures(capillaries, resultsDir);
			if (measuresLoaded) {
				int nominalFromCsv = plugins.fmp.multitools.experiment.capillaries.CapillariesPersistence
						.readNominalIntervalSecFromMeasuresFile(resultsDir);
				if (nominalFromCsv > 0)
					setNominalIntervalSec(nominalFromCsv);
			}
		}
		if (!measuresLoaded && binDir != null && capillaries.getPersistence().hasCapillariesMeasuresFiles(binDir)) {
			measuresLoaded = capillaries.getPersistence().loadMeasures(capillaries, binDir);
			if (measuresLoaded) {
				int nominalFromCsv = plugins.fmp.multitools.experiment.capillaries.CapillariesPersistence
						.readNominalIntervalSecFromMeasuresFile(binDir);
				if (nominalFromCsv > 0)
					setNominalIntervalSec(nominalFromCsv);
			}
		}

		transferCapillaryRoisToSequence();

		if (measuresLoaded && seqKymos != null && seqKymos.getSequence() != null) {
			CapillariesKymosMapper.pushCapillaryMeasuresToKymos(capillaries, seqKymos);
		}

		return descriptionsLoaded || measuresLoaded;
	}

	/**
	 * Loads capillary descriptions only (no measures). Use when running direct
	 * detection so existing in-memory top/bottom/derivative/gulps are preserved.
	 */
	public boolean load_capillaries_description_only() {
		String resultsDir = getResultsDirectory();

		if (!capillaries.getPersistence().hasCapillariesDescriptionFiles(resultsDir)) {
			return false;
		}

		boolean descriptionsLoaded = capillaries.getPersistence().loadDescriptions(capillaries, resultsDir);
		transferCapillaryRoisToSequence();
		return descriptionsLoaded;
	}

	private void transferCapillaryRoisToSequence() {
		if (capillaries.getList().size() == 0 || seqCamData == null || seqCamData.getSequence() == null)
			return;
		seqCamData.removeROIsContainingString("line");
		int roisAdded = 0;
		for (Capillary cap : capillaries.getList()) {
			if (cap.getRoi() != null) {
				seqCamData.getSequence().addROI(cap.getRoi());
				roisAdded++;
			}
		}
		CapillaryMeasuredTipsOverlay.transferTipsToSequence(capillaries, seqCamData);
		icy.gui.viewer.Viewer viewer = seqCamData.getSequence().getFirstViewer();
		if (roisAdded > 0 && viewer != null) {
			seqCamData.displaySpecificROIs(true, "line");
		}
	}

	/**
	 * Saves capillary description and measures for the current experiment.
	 * <p>
	 * Description and measures are written to the results directory.
	 */
	public boolean save_capillaries_description_and_measures() {
		String resultsDir = getResultsDirectory();

		if (resultsDir == null) {
			Logger.warn("Experiment:save_capillaries_description_and_measures() resultsDir is null");
			return false;
		}

		boolean descriptionsSaved = false;
		boolean measuresSaved = false;
		if (capillaries.getList().size() > 0) {
			descriptionsSaved = capillaries.getPersistence().saveDescriptions(capillaries, resultsDir);
			if (!descriptionsSaved) {
				Logger.warn("Experiment:save_capillaries_description_and_measures() saveDescriptions failed for "
						+ resultsDir);
			}
		} else {
			Logger.warn(
					"Experiment:save_capillaries_description_and_measures() Skipping save - capillaries list is empty. This may indicate capillaries were not loaded.");
		}

		if (resultsDir != null) {
			boolean hasMeasures = false;
			for (Capillary cap : capillaries.getList()) {
				if (cap.isThereAnyMeasuresDone(EnumResults.TOPLEVEL)
						|| cap.isThereAnyMeasuresDone(EnumResults.BOTTOMLEVEL)
						|| cap.isThereAnyMeasuresDone(EnumResults.DERIVEDVALUES)
						|| cap.isThereAnyMeasuresDone(EnumResults.SUMGULPS)) {
					hasMeasures = true;
					break;
				}
			}

			if (hasMeasures) {
				measuresSaved = capillaries.getPersistence().saveMeasures(capillaries, resultsDir, getNominalIntervalSec());
			} else {
				measuresSaved = saveCapillariesMeasures(resultsDir);
			}
		}

		return descriptionsSaved && measuresSaved;
	}

	public boolean load_FliesPositions() {
		String resultsDir = getResultsDirectory();
		if (resultsDir != null && cages.getPersistence().loadMeasures(cages, resultsDir)) {
			return true;
		}
		String binDir = getKymosBinFullDirectory();
		if (binDir != null) {
			return cages.getPersistence().loadMeasures(cages, binDir);
		}
		return false;
	}

	public boolean save_cagesFliesPositions() {
		String resultsDir = getResultsDirectory();
		if (resultsDir != null) {
			return cages.getPersistence().saveMeasures(cages, resultsDir);
		}
		return false;
	}

	// -------------------------------

	final String csvSep = ";";

	public Experiment getFirstChainedExperiment(boolean globalValue) {
		Experiment exp = this;
		if (globalValue && chainToPreviousExperiment != null)
			exp = chainToPreviousExperiment.getFirstChainedExperiment(globalValue);
		return exp;
	}

	public Experiment getLastChainedExperiment(boolean globalValue) {
		Experiment exp = this;
		if (globalValue && chainToNextExperiment != null)
			exp = chainToNextExperiment.getLastChainedExperiment(globalValue);
		return exp;
	}

	public List<String> getFieldValues(EnumXLSColumnHeader fieldEnumCode) {
		List<String> textList = new ArrayList<String>();
		switch (fieldEnumCode) {
		case EXP_STIM1:
		case EXP_CONC1:
		case EXP_EXPT:
		case EXP_ID:
		case EXP_STRAIN:
		case EXP_SEX:
		case EXP_STIM2:
		case EXP_CONC2:
			textList.add(prop.getField(fieldEnumCode));
			break;
		case SPOT_STIM:
		case SPOT_CONC:
		case SPOT_VOLUME:
			textList = getSpotsFieldValues(fieldEnumCode);
			break;
		case CAGE_SEX:
		case CAGE_STRAIN:
		case CAGE_AGE:
			textList = getCagesFieldValues(fieldEnumCode);
			break;
		case CAP_STIM:
		case CAP_CONC:
		case CAP_VOLUME:
			load_capillaries_description_and_measures();
			textList = getCapillariesFieldValues(fieldEnumCode);
			break;
		default:
			break;
		}
		return textList;
	}

	/**
	 * Reads the experiment-level descriptor value used for bulk replace matching
	 * (external descriptors file first for {@link LazyExperiment} when applicable).
	 *
	 * @return the raw stored value, or null if unavailable
	 */
	public String getCurrentValueForExperimentFieldReplace(EnumXLSColumnHeader fieldEnumCode) {
		String current = null;
		if (this instanceof LazyExperiment) {
			LazyExperiment lexp = (LazyExperiment) this;
			String resDir = lexp.getMetadata() != null ? lexp.getMetadata().getResultsDirectory() : null;
			if (getResultsDirectory() == null && resDir != null) {
				setResultsDirectory(resDir);
			}
			if (resDir != null) {
				Map<EnumXLSColumnHeader, List<String>> preDicts = DescriptorsIO.readDescriptors(resDir);
				if (preDicts != null) {
					List<String> vals = preDicts.get(fieldEnumCode);
					if (vals != null && !vals.isEmpty()) {
						current = vals.get(0);
					}
				}
			}
			if (current == null) {
				lexp.loadPropertiesIfNeeded();
				current = lexp.getFieldValue(fieldEnumCode);
			}
		} else {
			loadExperimentDescriptors();
			current = prop.getField(fieldEnumCode);
		}
		return current;
	}

	public boolean replaceExperimentFieldIfEqualOldValue(EnumXLSColumnHeader fieldEnumCode, String oldValue,
			String newValue) {
		if (oldValue == null) {
			return false;
		}
		String oldNorm = oldValue.trim();
		if (oldNorm.isEmpty()) {
			oldNorm = "..";
		}

		String current = getCurrentValueForExperimentFieldReplace(fieldEnumCode);

		if (current == null) {
			return false;
		}

		String curNorm = current.trim();
		if (curNorm.isEmpty()) {
			curNorm = "..";
		}
		boolean flag = curNorm.equalsIgnoreCase(oldNorm);
		if (flag) {
			prop.setFieldNoTest(fieldEnumCode, newValue);
			if (this instanceof LazyExperiment) {
				LazyExperiment lexp = (LazyExperiment) this;
				ExperimentProperties cached = lexp.getCachedProperties();
				if (cached != null) {
					cached.setFieldNoTest(fieldEnumCode, newValue);
				}
			}
		}
		return flag;
	}

	public void replaceCapillariesFieldIfEqualOldValue(EnumXLSColumnHeader fieldEnumCode, String oldValue,
			String newValue) {
		for (Capillary cap : getCapillaries().getList()) {
			String capVal = cap.getField(fieldEnumCode);
			boolean flag = capVal.equals(oldValue);
			if (flag) {
				cap.setField(fieldEnumCode, newValue);
			}
		}
	}

	public String getExperimentField(EnumXLSColumnHeader fieldEnumCode) {
		// Handle non-property fields that are derived from experiment data
		switch (fieldEnumCode) {
		case PATH:
			return getPath();
		case DATE:
			return getDate();
		case CAM:
			return getCam();
		default:
			// Delegate all property fields to ExperimentProperties
			// This keeps property access logic in one place
			return prop.getField(fieldEnumCode);
		}
	}

	private String getPath() {
		String filename = getResultsDirectory();
		if (filename == null)
			filename = seqCamData != null ? seqCamData.getImagesDirectory() : null;
		if (filename == null)
			return "";
		Path path = Paths.get(filename);
		return path.toString();
	}

	private String getDate() {
		if (chainImageFirst_ms <= 0)
			return "";
		java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("MM/dd/yyyy");
		return df.format(chainImageFirst_ms);
	}

	private String getCam() {
		String strField = getPath();
		if (strField == null || strField.isEmpty()) {
			return "";
		}
		// Prefer explicit cam## token (robust to odd separators, including tabs).
		java.util.regex.Matcher m = java.util.regex.Pattern
				.compile("\\bcam\\d{2}\\b", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(strField);
		if (m.find()) {
			return m.group().toLowerCase();
		}
		// Legacy fallback: substring from "cam" (expected length 5: cam01).
		int pos = strField.toLowerCase().indexOf("cam");
		if (pos >= 0) {
			int end = Math.min(strField.length(), pos + 5);
			String token = strField.substring(pos, end);
			token = token.replace("\t", "").trim();
			return token;
		}
		return "";
	}

	public void setExperimentFieldNoTest(EnumXLSColumnHeader fieldEnumCode, String newValue) {
		switch (fieldEnumCode) {
		case EXP_STIM1:
			prop.field_stim1 = newValue;
			break;
		case EXP_CONC1:
			prop.field_conc1 = newValue;
			break;
		case EXP_EXPT:
			setExperiment(newValue);
			break;
		case EXP_ID:
			setExpID(newValue);
			break;
		case EXP_STRAIN:
			setStrain(newValue);
			break;
		case EXP_SEX:
			setSex(newValue);
			break;
		case EXP_STIM2:
			setCondition1(newValue);
			break;
		case EXP_CONC2:
			setCondition2(newValue);
			break;
		default:
			prop.setFieldNoTest(fieldEnumCode, newValue);
			break;
		}
	}

	public boolean replaceExperimentFieldIfEqualOld(EnumXLSColumnHeader fieldEnumCode, String oldValue,
			String newValue) {
		boolean flag = getExperimentField(fieldEnumCode).equals(oldValue);
		if (flag) {
			setExperimentFieldNoTest(fieldEnumCode, newValue);
		}
		return flag;
	}

	public void copyExperimentFields(Experiment expSource) {
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_ID, expSource.getExperimentField(EnumXLSColumnHeader.EXP_ID));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_EXPT,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_EXPT));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_STIM1,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_STIM1));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_CONC1,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_CONC1));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_STRAIN,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_STRAIN));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_SEX,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_SEX));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_STIM2,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_STIM2));
		setExperimentFieldNoTest(EnumXLSColumnHeader.EXP_CONC2,
				expSource.getExperimentField(EnumXLSColumnHeader.EXP_CONC2));
	}

	public void getFieldValues(EnumXLSColumnHeader fieldEnumCode, List<String> textList) {
		switch (fieldEnumCode) {
		case EXP_STIM1:
		case EXP_CONC1:
		case EXP_EXPT:
		case EXP_ID:
		case EXP_STRAIN:
		case EXP_SEX:
		case EXP_STIM2:
		case EXP_CONC2:
			addValue(getExperimentField(fieldEnumCode), textList);
			break;
		case SPOT_STIM:
		case SPOT_CONC:
			addCapillariesValues(fieldEnumCode, textList);
			break;
		default:
			textList.add(prop.getField(fieldEnumCode));
			break;
		}
	}

	private void addValue(String text, List<String> textList) {
		if (!isFound(text, textList))
			textList.add(text);
	}

	// --------------------------------------------

	public boolean loadReferenceImage() {
		BufferedImage image = null;
		File inputfile = new File(getReferenceImageFullName());
		boolean exists = inputfile.exists();
		if (!exists)
			return false;
		image = ImageUtil.load(inputfile, true);
		if (image == null) {
			Logger.debug("Experiment:loadReferenceImage() image not loaded / not found");
			return false;
		}
		seqCamData.setReferenceImage(IcyBufferedImage.createFrom(image));
		seqReference = new Sequence(seqCamData.getReferenceImage());
		seqReference.setName("referenceImage");
		return true;
	}

	public boolean saveReferenceImage(IcyBufferedImage referenceImage) {
		if (referenceImage == null) {
			Logger.error("Cannot save reference image: image is null");
			return false;
		}

		String fullPath = getReferenceImageFullName();
		File outputfile = new File(fullPath);
		File parentDir = outputfile.getParentFile();

		if (parentDir != null && !parentDir.exists()) {
			Logger.info("Creating directory for reference image: " + parentDir.getPath());
			if (!parentDir.mkdirs()) {
				Logger.error("Failed to create directory for reference image: " + parentDir.getPath());
				return false;
			}
		}

		Logger.info("Saving reference image to: " + fullPath);
		RenderedImage image = ImageUtil.toRGBImage(referenceImage);
		boolean success = ImageUtil.save(image, "jpg", outputfile);

		if (!success) {
			Logger.error("Failed to save reference image to: " + fullPath);
		} else {
			Logger.info("Reference image saved successfully to: " + fullPath);
		}

		return success;
	}

	public void cleanPreviousDetectedFliesROIs() {
		if (seqCamData == null || seqCamData.getSequence() == null) {
			return;
		}
		// Remove all ROIs containing "det" (detected fly positions)
		seqCamData.removeROIsContainingString("det");
	}

	public void updateROIsAt(int t) {
		if (seqCamData == null || seqCamData.getSequence() == null)
			return;
		final Sequence seq = seqCamData.getSequence();
		seq.beginUpdate();
		try {
			for (ROIsAtTProvider p : getCamRoiProviders()) {
				if (p.isEnabled())
					MeasureRoiSync.updateMeasureROIsAt(t, seq, p.getFilter(), p.getROIsAtT(t));
			}
			// A fly edit can refresh a different T. Follow the actual camera viewer.
			if (spots != null) spots.syncViewerFrame(seq);
		} finally {
			seq.endUpdate();
		}
	}

	private List<ROIsAtTProvider> getCamRoiProviders() {
		List<ROIsAtTProvider> list = new ArrayList<>(3);
		list.add(new ROIsAtTProvider() {
			@Override
			public MeasureRoiFilter getFilter() {
				return MeasureRoiFilter.FLY_POSITION;
			}

			@Override
			public List<ROI2D> getROIsAtT(int t) {
				return cages.getPositionsAsListOfROI2DRectanglesAtT(t);
			}
		});
		list.add(new ROIsAtTProvider() {
			@Override
			public MeasureRoiFilter getFilter() {
				return MeasureRoiFilter.CAPILLARY_LINES;
			}

			@Override
			public List<ROI2D> getROIsAtT(int t) {
				return capillaries.getCapillaryROIsAtT(t);
			}
		});
		list.add(new ROIsAtTProvider() {
			@Override
			public boolean isEnabled() {
				return !seqCamData.findROIsMatchingNamePattern(CapillaryMeasuredTipsOverlay.ROI_PREFIX).isEmpty();
			}

			@Override
			public MeasureRoiFilter getFilter() {
				return MeasureRoiFilter.CAPILLARY_TIPS;
			}

			@Override
			public List<ROI2D> getROIsAtT(int t) {
				return CapillaryMeasuredTipsOverlay.getROIsAtT(capillaries, seqCamData, t);
			}
		});
		return list;
	}

	/**
	 * Central entry point when a viewer's T position changes. Dispatches to cam or
	 * kymo handling: title, optional saveDetRois, and ROI sync for cam; validate
	 * previous frame and syncROIsForCurrentFrame for kymo. If viewOptions is
	 * non-null, applies layer visibility from the DTO after syncing.
	 */
	public void onViewerTPositionChanged(Viewer v, int t, boolean saveDetRoisToPositions) {
		onViewerTPositionChanged(v, t, saveDetRoisToPositions, null);
	}

	public void onViewerTPositionChanged(Viewer v, int t, boolean saveDetRoisToPositions,
			CafeViewOptionsDTO viewOptions) {
		if (v == null || v.getSequence() == null)
			return;
		int viewerSeqId = v.getSequence().getId();

		if (seqCamData != null && seqCamData.getSequence() != null && viewerSeqId == seqCamData.getSequence().getId()) {
			v.setTitle(seqCamData.getDecoratedImageName(t));
			if (saveDetRoisToPositions)
				saveDetRoisToPositions();
			updateROIsAt(t);
			if (viewOptions != null)
				applyCamViewOptions(v, viewOptions);
			return;
		}

		if (seqKymos != null && seqKymos.getSequence() != null && viewerSeqId == seqKymos.getSequence().getId()) {
			Sequence seq = seqKymos.getSequence();
			int tOld = seqKymos.getCurrentFrame();
			if (tOld >= 0 && tOld != t) {
				seqKymos.validateRoisAtT(tOld);
				Capillary capOld = seqKymos.getCapillaryForFrame(tOld, capillaries);
				if (capOld != null)
					seqKymos.transferKymosRoi_at_T_To_Capillaries_Measures(tOld, capOld);
			}
			seq.beginUpdate();
			try {
				seqKymos.syncROIsForCurrentFrame(t, capillaries);
			} finally {
				seq.endUpdate();
			}
			if (viewOptions != null)
				applyKymosViewOptions(v, viewOptions);
		}
	}

	private void applyCamViewOptions(Viewer v, CafeViewOptionsDTO opts) {
		IcyCanvas canvas = v.getCanvas();
		if (canvas == null)
			return;
		List<Layer> layers = canvas.getLayers(false);
		if (layers == null)
			return;
		for (Layer layer : layers) {
			ROI roi = layer.getAttachedROI();
			if (roi == null)
				continue;
			String name = roi.getName();
			if (name == null)
				continue;
			if (name.contains("caplength_"))
				layer.setVisible(opts.isViewCapTips());
			else if (name.contains("line"))
				layer.setVisible(opts.isViewCapillaries());
			else if (name.contains("cell") || name.contains("cage"))
				layer.setVisible(opts.isViewCages());
			else if (name.contains("det"))
				layer.setVisible(opts.isViewFliesCenter() || opts.isViewFliesRect());
		}
	}

	private void applyKymosViewOptions(Viewer v, CafeViewOptionsDTO opts) {
		IcyCanvas canvas = v.getCanvas();
		if (canvas == null)
			return;
		List<Layer> layers = canvas.getLayers(false);
		if (layers == null)
			return;
		for (Layer layer : layers) {
			ROI roi = layer.getAttachedROI();
			if (roi == null)
				continue;
			String name = roi.getName();
			if (name == null)
				continue;
			if (name.contains("toplevel"))
				layer.setVisible(opts.isViewTopLevels());
			else if (name.contains("bottomlevel"))
				layer.setVisible(opts.isViewBottomLevels());
			else if (name.contains("deriv"))
				layer.setVisible(opts.isViewDerivative());
			else if (name.contains("gulp"))
				layer.setVisible(opts.isViewGulps());
		}
	}

	public void saveDetRoisToPositions() {
		List<ROI2D> detectedROIsList = seqCamData.getSequence().getROI2Ds();
		for (Cage cage : cages.cagesList) {
			cage.transferRoisToPositions(detectedROIsList);
		}
	}

	/**
	 * Snapshot of valid fly rectangles at frame {@code t}, keyed by cage ID. Used
	 * as an Edit-session entry baseline (Restore), not for disk I/O.
	 */
	public static final class FlyPositionsAtTSnapshot {
		public final int t;
		public final Map<Integer, List<Rectangle2D>> rectsByCageId;

		public FlyPositionsAtTSnapshot(int t, Map<Integer, List<Rectangle2D>> rectsByCageId) {
			this.t = t;
			this.rectsByCageId = rectsByCageId;
		}
	}

	/** Result of {@link #validateFlyPositionsFromScreenAtT(int)}. */
	public static final class FlyEditValidateResult {
		public final int flyCount;
		public final int cageCountWithFlies;
		public final int orphanCount;

		public FlyEditValidateResult(int flyCount, int cageCountWithFlies, int orphanCount) {
			this.flyCount = flyCount;
			this.cageCountWithFlies = cageCountWithFlies;
			this.orphanCount = orphanCount;
		}
	}

	/**
	 * Deep-copies valid fly rectangles at {@code t} for every cage (session
	 * baseline for Edit Restore).
	 */
	public FlyPositionsAtTSnapshot snapshotFlyPositionsAtT(int t) {
		Map<Integer, List<Rectangle2D>> map = new LinkedHashMap<>();
		if (cages == null || cages.cagesList == null)
			return new FlyPositionsAtTSnapshot(t, map);
		for (Cage cage : cages.cagesList) {
			if (cage == null)
				continue;
			map.put(cage.getCageID(), cage.copyValidRectsAtFrame(t));
		}
		return new FlyPositionsAtTSnapshot(t, map);
	}

	/**
	 * Writes a session baseline back into {@link Cage#flyPositions} at
	 * {@code snapshot.t} and refreshes yellow ROIs on screen.
	 */
	public void restoreFlyPositionsFromSnapshot(FlyPositionsAtTSnapshot snapshot) {
		if (snapshot == null || cages == null || cages.cagesList == null)
			return;
		long[] camMs = getCamImages_ms();
		for (Cage cage : cages.cagesList) {
			if (cage == null)
				continue;
			List<Rectangle2D> rects = snapshot.rectsByCageId.get(cage.getCageID());
			if (rects == null)
				rects = new ArrayList<>();
			cage.replaceFlyPositionsAtFrame(snapshot.t, rects, camMs);
		}
		cages.orderFlyPositions();
		updateROIsAt(snapshot.t);
	}

	/**
	 * Spatial rebuild of fly positions at frame {@code t} from yellow fly
	 * rectangles currently on the camera sequence: assign each ROI to a cage by
	 * center-in-cage, replace that frame's entries, refresh canonical {@code detR}
	 * names. Orphan ROIs (center outside every cage) are discarded.
	 */
	public FlyEditValidateResult validateFlyPositionsFromScreenAtT(int t) {
		Map<Integer, List<Rectangle2D>> byCage = new HashMap<>();
		if (cages != null && cages.cagesList != null) {
			for (Cage cage : cages.cagesList) {
				if (cage != null)
					byCage.put(cage.getCageID(), new ArrayList<>());
			}
		}
		int orphanCount = 0;
		if (seqCamData != null && seqCamData.getSequence() != null && cages != null) {
			for (ROI2D roi : seqCamData.getSequence().getROI2Ds()) {
				if (!(roi instanceof ROI2DRectangle))
					continue;
				if (roi.getT() != t)
					continue;
				if (!Cage.isFlyEditRectangleName(roi.getName()))
					continue;
				Rectangle2D rect = ((ROI2DRectangle) roi).getRectangle();
				if (rect == null)
					continue;
				double cx = rect.getCenterX();
				double cy = rect.getCenterY();
				Cage owner = null;
				for (Cage cage : cages.cagesList) {
					if (cage != null && cage.containsImagePoint(cx, cy)) {
						owner = cage;
						break;
					}
				}
				if (owner == null) {
					orphanCount++;
					continue;
				}
				List<Rectangle2D> list = byCage.get(owner.getCageID());
				if (list == null) {
					list = new ArrayList<>();
					byCage.put(owner.getCageID(), list);
				}
				list.add(new Rectangle2D.Double(rect.getX(), rect.getY(), rect.getWidth(), rect.getHeight()));
			}
		}
		long[] camMs = getCamImages_ms();
		int flyCount = 0;
		int cageCountWithFlies = 0;
		if (cages != null && cages.cagesList != null) {
			for (Cage cage : cages.cagesList) {
				if (cage == null)
					continue;
				List<Rectangle2D> rects = byCage.get(cage.getCageID());
				if (rects == null)
					rects = new ArrayList<>();
				cage.replaceFlyPositionsAtFrame(t, rects, camMs);
				if (!rects.isEmpty()) {
					cageCountWithFlies++;
					flyCount += rects.size();
				}
			}
			cages.orderFlyPositions();
		}
		updateROIsAt(t);
		return new FlyEditValidateResult(flyCount, cageCountWithFlies, orphanCount);
	}

	public void updateCapillaryRoisAtT(int t) {
		if (seqCamData == null || seqCamData.getSequence() == null)
			return;

		List<ROI2D> listRois = seqCamData.getSequence().getROI2Ds();
		for (ROI2D roi : listRois) {
			if (roi.getName() == null || !roi.getName().contains("line"))
				continue;
			Capillary cap = capillaries.getCapillaryFromRoiName(roi.getName());
			if (cap != null) {
				AlongT at = cap.getAlongTAtT(t);
				if (at != null)
					at.setRoi((ROI2D) roi.getCopy());
			}
		}
	}

	// ----------------------------------

	private int getBinStepFromDirectoryName(String resultsPath) {
		int step = -1;
		if (resultsPath.contains(BIN)) {
			if (resultsPath.length() < (BIN.length() + 1))
				step = (int) seqCamData.getTimeManager().getBinDurationMs();
			else
				step = Integer.valueOf(resultsPath.substring(BIN.length())) * 1000;
		}
		return step;
	}

	public boolean replaceSpotsFieldValueWithNewValueIfOld(EnumXLSColumnHeader fieldEnumCode, String oldValue,
			String newValue) {
		load_cages_description_and_measures();
		load_spots_description_and_measures();
		boolean flag = false;
		for (Cage cage : cages.cagesList) {
			List<Spot> spotList = cage.getSpotList(spots);
			for (Spot spot : spotList) {
				String current = spot.getField(fieldEnumCode);
				if (current != null && oldValue != null && current.trim().equals(oldValue.trim())) {
					spot.setField(fieldEnumCode, newValue);
					flag = true;
				}
			}
		}
		return flag;
	}

	public boolean replaceCageFieldValueWithNewValueIfOld(EnumXLSColumnHeader fieldEnumCode, String oldValue,
			String newValue) {
		load_cages_description_and_measures();
		boolean flag = false;
		for (Cage cage : cages.cagesList) {
			String current = cage.getField(fieldEnumCode);
			if (current != null && oldValue != null && current.trim().equals(oldValue.trim())) {
				cage.setField(fieldEnumCode, newValue);
				flag = true;
			}
		}
		return flag;
	}

	private List<String> getSpotsFieldValues(EnumXLSColumnHeader fieldEnumCode) {
		load_cages_description_and_measures();
		load_spots_description_and_measures();
		List<String> textList = new ArrayList<String>();
		for (Cage cage : cages.cagesList) {
			List<Spot> spotList = cage.getSpotList(spots);
			for (Spot spot : spotList)
				addValueIfUnique(spot.getField(fieldEnumCode), textList);
		}
		return textList;
	}

	private List<String> getCapillariesFieldValues(EnumXLSColumnHeader fieldEnumCode) {
		load_capillaries_description_and_measures();
		List<String> textList = new ArrayList<String>();
		for (Capillary cap : getCapillaries().getList())
			addValueIfUnique(cap.getField(fieldEnumCode), textList);
		return textList;
	}

	private List<String> getCagesFieldValues(EnumXLSColumnHeader fieldEnumCode) {
		load_cages_description_and_measures();
		List<String> textList = new ArrayList<String>();
		for (Cage cage : cages.cagesList)
			addValueIfUnique(cage.getField(fieldEnumCode), textList);
		return textList;
	}

	private void addValueIfUnique(String text, List<String> textList) {
		if (!isFound(text, textList))
			textList.add(text);
	}

	private boolean isFound(String pattern, List<String> names) {
		boolean found = false;
		if (names.size() > 0) {
			for (String name : names) {
				found = name.equals(pattern);
				if (found)
					break;
			}
		}
		return found;
	}

	private String getReferenceImageFullName() {
		return resultsDirectory + File.separator + "referenceImage.jpg";
	}

	public void transferCagesROI_toSequence() {
		CagesSequenceMapper.transferROIsToSequence(cages, seqCamData);
	}

	public boolean saveCages_File() {
		CagesSequenceMapper.syncCagesFromSequenceBeforeSave(cages, seqCamData);
		return save_cages_description_and_measures();
	}

	public boolean saveSpots_File() {
		if (BuildSeries.isBackgroundRunActive()) {
			Logger.warn("Experiment.saveSpots_File: skipped during series batch (avoid sequence→spot ROI sync)");
			return false;
		}
		SpotsSequenceMapper.transferROIsFromSequence(spots, seqCamData);
		return save_spots_description_and_measures();
	}

	public void transferSpotsROI_toSequence() {
		SpotsSequenceMapper.transferROIsToSequence(spots, seqCamData);
	}

	public ExperimentProperties getProperties() {
		return prop;
	}

	// ------------------------------ Capillaries Support

	public Capillaries getCapillaries() {
		return capillaries;
	}

	public void setCapillaries(Capillaries capillaries) {
		this.capillaries = capillaries;
	}

	// ------------------------------ Spots Support

	public Spots getSpots() {
		return spots;
	}

	public void setSpots(Spots spotsArray) {
		this.spots = spotsArray != null ? spotsArray : new Spots();
	}

	public SequenceCamData getSeqCamData() {
		if (seqCamData == null)
			seqCamData = new SequenceCamData();
		return seqCamData;
	}

	public void setSeqCamData(SequenceCamData seqCamData) {
		this.seqCamData = seqCamData;
	}

	public double getDarkFrameThresholdMean() {
		return darkFrameThresholdMean;
	}

	public void setDarkFrameThresholdMean(double darkFrameThresholdMean) {
		this.darkFrameThresholdMean = darkFrameThresholdMean;
	}

	public BuildSeriesOptions getLevelDetectionDefaults() {
		return levelDetectionDefaults;
	}

	public BuildSeriesOptions getGulpDetectionDefaults() {
		return gulpDetectionDefaults;
	}

	public BuildSeriesOptions getFlyDetect1Defaults() {
		return flyDetect1Defaults;
	}

	public BuildSeriesOptions getFlyDetect2Defaults() {
		return flyDetect2Defaults;
	}

	public String getLastFlyDetectMethod() {
		return lastFlyDetectMethod != null ? lastFlyDetectMethod : "";
	}

	public void setLastFlyDetectMethod(String lastFlyDetectMethod) {
		this.lastFlyDetectMethod = lastFlyDetectMethod != null ? lastFlyDetectMethod : "";
	}

	public void applyLevelDetectionDefaultsFrom(BuildSeriesOptions session, boolean fullBatch) {
		if (session == null) {
			return;
		}
		if (fullBatch) {
			DetectionProvenanceSupport.copyLevelRecipeTo(levelDetectionDefaults, session);
		}
	}

	/** Updates experiment level defaults from the last detection run (for dialog restore). */
	public void applyLevelDetectionDefaultsFrom(BuildSeriesOptions session) {
		if (session != null) {
			DetectionProvenanceSupport.copyLevelRecipeTo(levelDetectionDefaults, session);
		}
	}

	public void applyGulpDetectionDefaultsFrom(BuildSeriesOptions session, boolean fullBatch) {
		if (session == null) {
			return;
		}
		if (fullBatch) {
			DetectionProvenanceSupport.copyGulpRecipeTo(gulpDetectionDefaults, session);
		}
	}

	public void applyFlyDetect1DefaultsFrom(BuildSeriesOptions session) {
		if (session != null) {
			DetectionProvenanceSupport.copyFlyDetect1RecipeTo(flyDetect1Defaults, session);
		}
		setLastFlyDetectMethod(DetectionProvenanceSupport.FLY_METHOD_DETECT1);
	}

	public void applyFlyDetect2DefaultsFrom(BuildSeriesOptions session) {
		if (session != null) {
			DetectionProvenanceSupport.copyFlyDetect2RecipeTo(flyDetect2Defaults, session);
		}
		setLastFlyDetectMethod(DetectionProvenanceSupport.FLY_METHOD_DETECT2);
	}

	public double getDarkFrameRoiX() {
		return darkFrameRoiX;
	}

	public void setDarkFrameRoiX(double darkFrameRoiX) {
		this.darkFrameRoiX = darkFrameRoiX;
	}

	public double getDarkFrameRoiY() {
		return darkFrameRoiY;
	}

	public void setDarkFrameRoiY(double darkFrameRoiY) {
		this.darkFrameRoiY = darkFrameRoiY;
	}

	public double getDarkFrameRoiWidth() {
		return darkFrameRoiWidth;
	}

	public void setDarkFrameRoiWidth(double darkFrameRoiWidth) {
		this.darkFrameRoiWidth = darkFrameRoiWidth;
	}

	public double getDarkFrameRoiHeight() {
		return darkFrameRoiHeight;
	}

	public void setDarkFrameRoiHeight(double darkFrameRoiHeight) {
		this.darkFrameRoiHeight = darkFrameRoiHeight;
	}

	public SequenceKymos getSeqKymos() {
		if (seqKymos == null)
			seqKymos = new SequenceKymos();
		return seqKymos;
	}

	public void setSeqKymos(SequenceKymos seqKymos) {
		this.seqKymos = seqKymos;
	}

	public KymographKind getKymographKind() {
		return kymographKind;
	}

	public void setKymographKind(KymographKind kymographKind) {
		this.kymographKind = kymographKind != null ? kymographKind : KymographKind.CAPILLARY_MODEL_TIFF;
	}

	/**
	 * Lists potential kymograph frame files for the current kymographs bin using
	 * {@link #kymographKind}.
	 */
	public List<ImageFileData> listPotentialKymographFrames() {
		return listPotentialKymographFrames(kymographKind);
	}

	/**
	 * Lists potential kymograph frame files for the current bin for the given
	 * layout (does not change {@link #kymographKind}).
	 */
	public List<ImageFileData> listPotentialKymographFrames(KymographKind kind) {
		String binDir = getKymosBinFullDirectory();
		if (binDir == null) {
			Logger.warn("Experiment.listPotentialKymographFrames: kymographs bin directory is null");
			return new ArrayList<>();
		}
		if (seqKymos == null) {
			setSeqKymos(new SequenceKymos());
		}
		KymographKind k = kind != null ? kind : KymographKind.CAPILLARY_MODEL_TIFF;
		switch (k) {
		case CAGE_STACKED_TIFF:
			if (cages == null || cages.cagesList == null) {
				Logger.warn("Experiment.listPotentialKymographFrames: no cages for CAGE_STACKED_TIFF");
				return new ArrayList<>();
			}
			return getSeqKymos().createCageSpotKymographFileList(binDir, cages);
		case SPOT_ROI_NAME_TIFF:
			if (cages == null || cages.cagesList == null) {
				Logger.warn("Experiment.listPotentialKymographFrames: no cages for SPOT_ROI_NAME_TIFF");
				return new ArrayList<>();
			}
			return getSeqKymos().createKymographFileList(binDir, cages, spots);
		case CAPILLARY_MODEL_TIFF:
		default:
			return new KymographService().loadListOfPotentialKymographsFromCapillaries(binDir, capillaries);
		}
	}

	/**
	 * Closes the kymograph sequence (and its viewers), cancels pending Icy prefetch
	 * for it, and clears the reference. Call before rebuilding kymograph TIFFs on
	 * disk to reduce file locks.
	 * <p>
	 * When not called from the Swing EDT (e.g. from a {@code SwingWorker}
	 * background thread), viewer/sequence disposal is marshalled onto the EDT so
	 * Icy can release Windows file handles before TIFFs are replaced on disk.
	 */
	public void releaseKymographSequence() {
		final Runnable release = () -> {
			if (seqKymos == null)
				return;
			Sequence s = seqKymos.getSequence();
			if (s != null) {
				SequencePrefetcher.cancel(s);
				replaceAllSequenceImagesWithCompatibleInMemoryBlanks(s);
			}
			seqKymos.closeSequence();
			seqKymos = null;
		};
		if (SwingUtilities.isEventDispatchThread()) {
			release.run();
		} else {
			try {
				SwingUtilities.invokeAndWait(release);
			} catch (InvocationTargetException e) {
				Throwable c = e.getCause();
				Logger.error("Experiment.releaseKymographSequence: EDT close failed", c);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Replaces every plane with an in-memory blank of the same size, channel count,
	 * and data type so disk-backed readers can release TIFF handles before
	 * {@link SequenceKymos#closeSequence()} (Windows file locking).
	 */
	private static void replaceAllSequenceImagesWithCompatibleInMemoryBlanks(Sequence seq) {
		if (seq == null) {
			return;
		}
		int sizeT = seq.getSizeT();
		seq.beginUpdate();
		try {
			for (int t = 0; t < sizeT; t++) {
				int nz = seq.getSizeZ(t);
				for (int z = 0; z < nz; z++) {
					try {
						replaceSequencePlaneWithCompatibleBlank(seq, t, z);
					} catch (Exception e) {
						Logger.warn("replaceAllSequenceImagesWithCompatibleInMemoryBlanks: t=" + t + " z=" + z, e);
					}
				}
			}
			seq.dataChanged();
		} finally {
			seq.endUpdate();
		}
	}

	private static void replaceSequencePlaneWithCompatibleBlank(Sequence seq, int t, int z) {
		IcyBufferedImage cur = seq.getImage(t, z);
		if (cur == null) {
			return;
		}
		IcyBufferedImage blank = new IcyBufferedImage(cur.getSizeX(), cur.getSizeY(), cur.getSizeC(),
				cur.getDataType_());
		seq.setImage(t, z, blank);
	}

	/**
	 * Drops loaded kymograph pixels at the given frame indices (tiny placeholder
	 * image) so TIFF files on disk can be renamed while a kymograph viewer is open
	 * (typical Windows file lock).
	 */
	public void tryReleaseKymographPixelsForIndices(int tFirst, int tSecond) {
		if (seqKymos == null)
			return;
		Sequence seq = seqKymos.getSequence();
		if (seq == null)
			return;
		int sizeT = seq.getSizeT();
		seq.beginUpdate();
		try {
			for (int t : new int[] { tFirst, tSecond }) {
				if (t < 0 || t >= sizeT)
					continue;
				int nz = seq.getSizeZ(t);
				for (int z = 0; z < nz; z++) {
					try {
						replaceSequencePlaneWithCompatibleBlank(seq, t, z);
					} catch (Exception e) {
						Logger.warn("tryReleaseKymographPixelsForIndices: t=" + t + " z=" + z, e);
					}
				}
			}
			seq.dataChanged();
		} finally {
			seq.endUpdate();
		}
	}

	public void refreshAfterCapillaryRoiIdentityChange(Capillary... affected) {
		if (affected == null || affected.length == 0)
			return;
		if (seqCamData != null && seqCamData.getSequence() != null) {
			Sequence camSeq = seqCamData.getSequence();
			for (Capillary cap : affected) {
				if (cap != null && cap.getRoi() != null)
					camSeq.roiChanged(cap.getRoi());
			}
		}
		if (seqKymos == null || seqKymos.getSequence() == null || capillaries == null)
			return;
		HashSet<Integer> doneT = new HashSet<>();
		for (Capillary cap : affected) {
			if (cap == null)
				continue;
			int t = cap.getKymographIndex();
			if (t < 0 || !doneT.add(t))
				continue;
			seqKymos.replaceCapillaryMeasureRoisAtT(t, capillaries);
		}
	}

	public String getKymosBinFullDirectory() {
		if (binDirectory == null) {
			return resultsDirectory;
		}
		// Check if binDirectory is already an absolute path
		File binDirFile = new File(binDirectory);
		if (binDirFile.isAbsolute()) {
			return binDirectory;
		}
		// Otherwise, concatenate it to resultsDirectory
		return resultsDirectory + File.separator + binDirectory;
	}

	/**
	 * Resolves the active {@code bin_*} directory for loading measures and kymographs.
	 * Mirrors the browse open sequence: camera interval → {@link BinDirectoryResolver}
	 * → adopt a sibling bin that actually contains cage kymograph TIFFs when the
	 * interval-based choice is empty (e.g. {@code bin_60} vs {@code bin_20}).
	 *
	 * @param preferredBinName     session or metadata hint ({@code bin_20}, etc.), or null
	 * @param useSessionRemembered whether {@link BinDirectoryResolver} may reuse the last
	 *                             session-wide bin choice
	 * @param allowCleanup         whether empty duplicate {@code bin_*} siblings may be renamed
	 */
	public void resolveActiveBinForMeasuresLoad(String preferredBinName, boolean useSessionRemembered,
			boolean allowCleanup) {
		if (resultsDirectory == null) {
			return;
		}
		if (timeManager.getCamImageBin_ms() <= 0 && seqCamData != null) {
			List<String> imagesList = seqCamData.getImagesList(true);
			if (imagesList != null && imagesList.size() > 1) {
				getFileIntervalsFromSeqCamData();
			}
		}
		String hint = preferredBinName;
		if (hint == null && binDirectory != null) {
			File binFile = new File(binDirectory);
			hint = binFile.isAbsolute() ? binFile.getName() : binDirectory;
		}
		BinDirectoryResolver.Context ctx = new BinDirectoryResolver.Context();
		ctx.resultsDirectory = resultsDirectory;
		ctx.detectedIntervalMs = timeManager.getCamImageBin_ms() > 0 ? timeManager.getCamImageBin_ms()
				: getKymoBin_ms();
		ctx.nominalIntervalSec = getNominalIntervalSec();
		ctx.previouslySelected = hint;
		ctx.allowPrompt = false;
		ctx.allowCleanup = allowCleanup;
		ctx.useSessionRemembered = useSessionRemembered;
		String resolved = BinDirectoryResolver.resolveBinSubdirectory(ctx);
		if (resolved != null) {
			setBinSubDirectory(resolved);
		}
		adoptBinSubdirectoryContainingCageKymographTiffs();
	}

	/**
	 * If the current kymographs folder does not contain {@code kymocage_*.tif*},
	 * scans immediate children of {@code resultsDirectory} whose names start with
	 * {@code bin_} and sets the first (alphabetically) that contains cage kymograph
	 * TIFFs. Does not use camera interval heuristics.
	 *
	 * @return true if the active bin already had cage kymograph TIFFs or a matching
	 *         {@code bin_*} directory was found and set
	 */
	public boolean adoptBinSubdirectoryContainingCageKymographTiffs() {
		if (resultsDirectory == null) {
			return false;
		}
		Path results = Paths.get(resultsDirectory);
		if (!Files.isDirectory(results)) {
			return false;
		}
		String currentFull = getKymosBinFullDirectory();
		if (currentFull != null) {
			Path cur = Paths.get(currentFull);
			if (Files.isDirectory(cur) && BinDirectoryScanUtils.hasCageSpotKymographTiffs(cur)) {
				return true;
			}
		}
		try (Stream<Path> stream = Files.list(results)) {
			ArrayList<Path> binDirs = stream.filter(Files::isDirectory).filter(p -> {
				String name = p.getFileName().toString();
				if (BinDirectoryScanUtils.isIgnoredDirectoryName(name)) {
					return false;
				}
				return name.startsWith(BIN);
			}).collect(Collectors.toCollection(ArrayList::new));
			binDirs.sort(Comparator.comparing(p -> p.getFileName().toString()));
			for (Path p : binDirs) {
				if (BinDirectoryScanUtils.hasCageSpotKymographTiffs(p)) {
					setBinSubDirectory(p.getFileName().toString());
					return true;
				}
			}
		} catch (IOException e) {
			Logger.warn("Experiment.adoptBinSubdirectoryContainingCageKymographTiffs: scan failed: " + e.getMessage());
		}
		return false;
	}

	private void ensureBinDirectoryForLoading() {
		if (attemptedBinAutoDetectForLoading)
			return;
		attemptedBinAutoDetectForLoading = true;

		if (resultsDirectory == null)
			return;

		if (binDirectory != null) {
			File current = new File(binDirectory);
			if (!current.isAbsolute()) {
				current = new File(resultsDirectory + File.separator + binDirectory);
			}
			if (current.exists() && current.isDirectory()) {
				String binName = new File(binDirectory).isAbsolute() ? new File(binDirectory).getName() : binDirectory;
				String upgraded = BinDirectoryResolver.pickNewestKymographBinInFamily(Paths.get(resultsDirectory),
						binName);
				if (upgraded != null && !upgraded.equals(binName)) {
					setBinSubDirectory(upgraded);
				}
				return;
			}
		}

		BinDirectoryResolver.Context ctx = new BinDirectoryResolver.Context();
		ctx.resultsDirectory = resultsDirectory;
		ctx.nominalIntervalSec = getNominalIntervalSec();
		ctx.detectedIntervalMs = timeManager.getCamImageBin_ms() > 0 ? timeManager.getCamImageBin_ms()
				: getKymoBin_ms();
		// Non-interactive: this runs inside a load path, and a dialog at this depth
		// would be surprising. A conscious choice is made at load time (see
		// BrowsePanel.selectBinDirectory).
		ctx.allowPrompt = false;
		ctx.allowCleanup = false;
		ctx.previouslySelected = binDirectory;

		String resolved = BinDirectoryResolver.resolveBinSubdirectory(ctx);
		if (resolved != null) {
			setBinSubDirectory(resolved);
		}
	}

	public String getKymoFullPath(String filename) {
		if (binDirectory == null) {
			return resultsDirectory + File.separator + filename + ".tiff";
		}
		// Check if binDirectory is already an absolute path
		File binDirFile = new File(binDirectory);
		if (binDirFile.isAbsolute()) {
			return binDirectory + File.separator + filename + ".tiff";
		}
		// Otherwise, concatenate it to resultsDirectory
		return resultsDirectory + File.separator + binDirectory + File.separator + filename + ".tiff";
	}

	public String getExperimentDirectory() {
		return resultsDirectory;
	}

	public void setExperimentDirectory(String fileName) {
		resultsDirectory = ExperimentDirectories.getParentIf(fileName, BIN);
	}

	public String getBinSubDirectory() {
		return binDirectory;
	}

	public void setBinSubDirectory(String bin) {
		attemptedBinAutoDetectForLoading = false;
		String oldBinDirectory = binDirectory;
		binDirectory = bin;
		if (bin != null) {
			// Only load from existing directory if:
			// 1. It's the same directory as before (just reloading), OR
			// 2. Interval hasn't been calculated yet (we need to load saved values)
			// If setting a new directory name after interval is calculated, don't load
			// to avoid loading wrong values from existing directories
			boolean shouldLoad = (bin.equals(oldBinDirectory)) || (timeManager.getCamImageBin_ms() < 0);
			if (shouldLoad) {
				loadBinDescription(bin);
			} else {
				// Setting new directory after interval calculated - initialize from current
				// values
				if (activeBinDescription != null) {
					activeBinDescription.setBinDirectory(bin);
					activeBinDescription.setBinKymoColMs(timeManager.getKymoBin_ms());
					activeBinDescription.setFirstKymoColMs(timeManager.getKymoFirst_ms());
					activeBinDescription.setLastKymoColMs(timeManager.getKymoLast_ms());
				}
			}
		}
	}

	/**
	 * Loads bin description from the specified bin directory.
	 * 
	 * @param binSubDirectory the bin subdirectory name (e.g., "bin_60")
	 * @return true if successful
	 */
	public boolean loadBinDescription(String binSubDirectory) {
		if (binSubDirectory == null || resultsDirectory == null) {
			return false;
		}
		// Extract just the subdirectory name if binSubDirectory is a full path
		File binDirFile = new File(binSubDirectory);
		if (binDirFile.isAbsolute()) {
			binSubDirectory = binDirFile.getName();
		}
		String binFullDir = resultsDirectory + File.separator + binSubDirectory;
		boolean loaded = binDescriptionPersistence.load(activeBinDescription, binFullDir);
		if (loaded) {
			activeBinDescription.setBinDirectory(binSubDirectory);
			int nominal = activeBinDescription.getNominalIntervalSec();
			if (nominal > 0)
				setNominalIntervalSec(nominal);
			if (activeBinDescription.getCameraIntervalMs() <= 0 && timeManager.getCamImageBin_ms() > 0) {
				activeBinDescription.setCameraIntervalMs(timeManager.getCamImageBin_ms());
			}
			repairAnalysisBinIfConflatedWithCamera();
			// Sync analysis bin into TimeManager; never overwrite analysis with camera dt
			timeManager.setKymoFirst_ms(activeBinDescription.getFirstKymoColMs());
			timeManager.setKymoLast_ms(activeBinDescription.getLastKymoColMs());
			if (activeBinDescription.getBinKymoColMs() > 0) {
				timeManager.setKymoBin_ms(activeBinDescription.getBinKymoColMs());
			}
		} else {
			// If loading failed, initialize from TimeManager (for backward compatibility)
			activeBinDescription.setFirstKymoColMs(timeManager.getKymoFirst_ms());
			activeBinDescription.setLastKymoColMs(timeManager.getKymoLast_ms());
			if (timeManager.getKymoBin_ms() > 0) {
				activeBinDescription.setBinKymoColMs(timeManager.getKymoBin_ms());
			}
			if (timeManager.getCamImageBin_ms() > 0) {
				activeBinDescription.setCameraIntervalMs(timeManager.getCamImageBin_ms());
			}
			activeBinDescription.setBinDirectory(binSubDirectory);
			repairAnalysisBinIfConflatedWithCamera();
		}
		return loaded;
	}

	/**
	 * Saves bin description to the specified bin directory.
	 * 
	 * @param binSubDirectory the bin subdirectory name (e.g., "bin_60")
	 * @return true if successful
	 */
	public boolean saveBinDescription(String binSubDirectory) {
		if (binSubDirectory == null || resultsDirectory == null) {
			return false;
		}
		// Extract just the subdirectory name if binSubDirectory is a full path
		File binDirFile = new File(binSubDirectory);
		if (binDirFile.isAbsolute()) {
			binSubDirectory = binDirFile.getName();
		}
		// Get kymo bin value - only save if interval has been calculated or value is
		// explicitly set
		long kymoBinMs = getKymoBin_ms();
		// Don't save with default 60000 if interval hasn't been calculated yet
		// (camImageBin_ms < 0 means interval wasn't calculated from files)
		if (timeManager.getCamImageBin_ms() < 0 && kymoBinMs == 60000 && timeManager.getKymoBin_ms() == 60000) {
			// This is likely the default value, not a real value
			// Don't save yet to avoid creating bin_60 prematurely
			return false;
		}
		// Update activeBinDescription with current values before saving
		activeBinDescription.setFirstKymoColMs(getKymoFirst_ms());
		activeBinDescription.setLastKymoColMs(getKymoLast_ms());
		activeBinDescription.setBinKymoColMs(kymoBinMs);
		activeBinDescription.setBinDirectory(binSubDirectory);
		long camIntervalMs = timeManager.getCamImageBin_ms();
		if (camIntervalMs > 0) {
			activeBinDescription.setCameraIntervalMs(camIntervalMs);
			int factor = (int) Math.max(1L, Math.round(kymoBinMs / (double) camIntervalMs));
			activeBinDescription.setSubsampleFactor(factor);
		}
		// generationMode is set by the pipeline (kymograph builder / direct-from-cam
		// detector) before calling saveBinDescription; leave as-is otherwise.
		String binFullDir = resultsDirectory + File.separator + binSubDirectory;
		activeBinDescription.setMeasuresPresent(BinDirectoryScanUtils.hasMeasureContent(binFullDir));
		GenerationMode gm = activeBinDescription.getGenerationMode();
		if (gm == GenerationMode.KYMOGRAPH) {
			activeBinDescription.setPrimaryTimebase(MeasureTimebase.KYMO_COLUMN_STEP);
		} else if (gm == GenerationMode.DIRECT_FROM_STACK) {
			activeBinDescription.setPrimaryTimebase(MeasureTimebase.CAMERA_FRAME_STEP);
		} else {
			activeBinDescription.setPrimaryTimebase(MeasureTimebase.UNKNOWN);
		}
		return binDescriptionPersistence.save(activeBinDescription, binFullDir);
	}

	/**
	 * Saves bin description to the currently active bin directory.
	 * 
	 * @return true if successful
	 */
	public boolean saveBinDescription() {
		return saveBinDescription(binDirectory);
	}

	/**
	 * Gets the number of output frames for the experiment.
	 * 
	 * @param exp     The experiment
	 * @param options The export options
	 * @return The number of output frames
	 */
	public int getNOutputFrames(ResultsOptions options) {
		int excelStep = options != null ? options.buildExcelStepMs : 0;
		TimestepResolutionResult tr = TimestepResolver.resolve(this, excelStep,
				TimestepResolutionContext.FOR_EXCEL_EXPORT);
		long resolvedStep = tr.getStepMs();
		if (resolvedStep <= 0)
			resolvedStep = TimestepResolver.FALLBACK_MS;

		long kymoFirst_ms = getKymoFirst_ms();
		long kymoLast_ms = getKymoLast_ms();
		long kymoBin_ms = getKymoBin_ms();

		if (tr.isPreferPhysicalKymoFrameCount() && getSeqKymos() != null) {
			ImageLoader imgLoader = getSeqKymos().getImageLoader();
			if (imgLoader != null) {
				int nFrames = imgLoader.getNTotalFrames();
				if (nFrames > 0) {
					return nFrames;
				}
			}
		}

		if (kymoLast_ms <= kymoFirst_ms) {
			if (getSeqKymos() != null) {
				ImageLoader imgLoader = getSeqKymos().getImageLoader();
				if (imgLoader != null) {
					if (kymoBin_ms > 0) {
						kymoLast_ms = kymoFirst_ms + imgLoader.getNTotalFrames() * kymoBin_ms;
						setKymoLast_ms(kymoLast_ms);
					}
				}
			}
		}

		long durationMs = kymoLast_ms - kymoFirst_ms;
		int nOutputFrames = (int) (durationMs / resolvedStep + 1);

		if (nOutputFrames <= 1) {
			handleError(-1);
			nOutputFrames = 1000;
		}

		return nOutputFrames;
	}

	/**
	 * Handles export errors by logging them.
	 * 
	 * @param exp           The experiment
	 * @param nOutputFrames The number of output frames
	 */
	protected void handleError(int nOutputFrames) {
		String error = String.format(
				"Experiment:GNOutputFrames Error() ERROR in %s\n nOutputFrames=%d kymoFirstCol_Ms=%d kymoLastCol_Ms=%d",
				getExperimentDirectory(), nOutputFrames, getKymoFirst_ms(), getKymoLast_ms());
		System.err.println(error);
	}

	// ------------------------------

	public boolean loadMCCapillaries_Only() {
		// Try to load from CSV first (new format)
		String resultsDir = getResultsDirectory();
		boolean csvLoaded = capillaries.getPersistence().loadDescriptions(capillaries, resultsDir);

		// New format methods already have internal fallback to legacy formats
		boolean flag = csvLoaded;

		// load MCcapillaries description of experiment
		if (prop.field_expID.contentEquals("..") && prop.field_experiment.contentEquals("..")
				&& prop.field_comment1.contentEquals("..") && prop.field_comment2.contentEquals("..")
				&& prop.field_sex.contentEquals("..") && prop.field_strain.contentEquals("..")) {
			prop.field_expID = capillaries.getCapillariesDescription().getOld_ExpID();
			prop.field_experiment = capillaries.getCapillariesDescription().getOld_experiment();
			prop.field_comment1 = capillaries.getCapillariesDescription().getOld_comment1();
			prop.field_comment2 = capillaries.getCapillariesDescription().getOld_comment2();
			prop.field_sex = capillaries.getCapillariesDescription().getOld_sex();
			prop.field_strain = capillaries.getCapillariesDescription().getOld_strain();
			prop.field_stim2 = capillaries.getCapillariesDescription().getOld_cond1();
			prop.field_conc2 = capillaries.getCapillariesDescription().getOld_cond2();
		}
		return flag;
	}

	// ---------------------------------------------

	public boolean saveMCCapillaries_Only() {
		// XML save disabled - descriptions and ROI coordinates are now stored in CSV
		// String xmlCapillaryFileName = resultsDirectory + File.separator +
		// capillaries.getXMLNameToAppend();
		transferExpDescriptorsToCapillariesDescriptors();
		// return capillaries.xmlSaveCapillaries_Descriptors(xmlCapillaryFileName);
		return true; // Return true since CSV save is handled separately
	}

	private void transferExpDescriptorsToCapillariesDescriptors() {
		CapillariesDescription desc = capillaries.getCapillariesDescription();
		desc.setOld_expID(prop.field_expID);
		desc.setOld_experiment(prop.field_experiment);
		desc.setOld_comment1(prop.field_comment1);
		desc.setOld_comment2(prop.field_comment2);
		desc.setOld_strain(prop.field_strain);
		desc.setOld_sex(prop.field_sex);
		desc.setOld_cond1(prop.field_stim2);
		desc.setOld_cond2(prop.field_conc2);
	}

	public boolean loadCagesMeasures() {
		return loadCagesMeasures(true);
	}

	/**
	 * Loads cages descriptions + fly-position measures. Optionally pushes loaded
	 * ROIs to the camera sequence (UI concern).
	 *
	 * @param transferRoisToSequence when true, sync ROIs into {@link #seqCamData}
	 */
	public boolean loadCagesMeasures(boolean transferRoisToSequence) {

		String resultsDir = getResultsDirectory();
		boolean descriptionsLoaded = cages.getPersistence().loadDescriptions(cages, resultsDir);
		if (!descriptionsLoaded)
			return descriptionsLoaded;

		boolean measuresLoaded = false;
		if (resultsDir != null) {
			measuresLoaded = cages.getPersistence().loadMeasures(cages, resultsDir);
		}
		if (!measuresLoaded) {
			String binDir = getKymosBinFullDirectory();
			if (binDir != null) {
				measuresLoaded = cages.getPersistence().loadMeasures(cages, binDir);
			}
		}

		// Ensure FlyPosition.tMs is initialized from the camera timeline.
		// Without this, loaded fly positions keep tMs=0 and Excel exports will only
		// populate the first time column for experiments beyond the first.
		if (measuresLoaded && seqCamData != null && seqCamData.getSequence() != null) {
			initTmsForFlyPositions(seqCamData.getFirstImageMs());
		}

		// Apply fly pixel->mm calibration to loaded (or newly created) FlyPositions.
		// Loaded FlyPositions have mm defaults; without this, exported mm values
		// (distanceMm, axis1Mm, ...) would remain scaled as pixels.
		if (measuresLoaded) {
			cages.applyFlyScaleToExistingPositions(getFlyMmPerPixelX(), getFlyMmPerPixelY());
		}

		if (transferRoisToSequence && measuresLoaded && seqCamData.getSequence() != null) {
			CagesSequenceMapper.transferROIsToSequence(cages, seqCamData);
		}

		// If cages list is empty after loading, create cages from capillaries
		if (cages.getCageList().size() == 0 && capillaries.getList().size() > 0) {
			dispatchCapillariesToCages();
		}

		return measuresLoaded;
	}

	public boolean saveCagesMeasures() {
		String resultsDir = getResultsDirectory();
		boolean descriptionsSaved = Persistence.saveDescription(cages, resultsDir);

		if (resultsDir != null) {
			cages.getPersistence().saveMeasures(cages, resultsDir);
		}

		return descriptionsSaved;
	}

	/**
	 * Loads fly positions into the cages already in memory. Cage outlines are not read again.
	 */
	public boolean loadFlyPositions() {
		if (cages == null) {
			return false;
		}
		String resultsDir = getResultsDirectory();
		boolean measuresLoaded = false;
		if (resultsDir != null) {
			measuresLoaded = cages.getPersistence().loadMeasures(cages, resultsDir);
		}
		if (!measuresLoaded) {
			String binDir = getKymosBinFullDirectory();
			if (binDir != null && !sameDirectory(resultsDir, binDir)) {
				measuresLoaded = cages.getPersistence().loadMeasures(cages, binDir);
			}
		}
		if (measuresLoaded && seqCamData != null && seqCamData.getSequence() != null) {
			initTmsForFlyPositions(seqCamData.getFirstImageMs());
		}
		if (measuresLoaded) {
			cages.applyFlyScaleToExistingPositions(getFlyMmPerPixelX(), getFlyMmPerPixelY());
		}
		return measuresLoaded;
	}

	/** Writes {@code CagesMeasures.csv} only. Cage descriptions stay unchanged. */
	public boolean saveFlyPositions() {
		String resultsDir = getResultsDirectory();
		if (cages == null || resultsDir == null) {
			return false;
		}
		return cages.getPersistence().saveMeasures(cages, resultsDir);
	}

	/** Erases fly positions in memory and in the position files. Cage outlines stay. */
	public boolean clearFlyPositions() {
		if (cages == null) {
			return false;
		}
		for (Cage cage : cages.getCageList()) {
			if (cage != null && cage.getFlyPositions() != null) {
				cage.getFlyPositions().clear();
			}
		}
		cleanPreviousDetectedFliesROIs();
		boolean saved = saveFlyPositions();
		String bin = getKymosBinFullDirectory();
		String resultsDir = getResultsDirectory();
		if (bin != null && !sameDirectory(resultsDir, bin) && Files.isDirectory(Paths.get(bin))) {
			saved = cages.getPersistence().saveMeasures(cages, bin) && saved;
		}
		return saved;
	}

	public void saveCagesAndMeasures() {
		CagesSequenceMapper.syncCagesFromSequenceBeforeSave(cages, seqCamData);
		saveCagesMeasures();
	}

	public boolean adjustCapillaryMeasuresDimensions() {
		KymographInfo kymoInfo = seqKymos.getKymographInfo();
		if (kymoInfo.getMaxWidth() < 1) {
			kymoInfo = seqKymos.updateMaxDimensionsFromSequence();
			if (kymoInfo.getMaxWidth() < 1)
				return false;
		}
		capillaries.adjustToImageWidth(kymoInfo.getMaxWidth());
		seqKymos.getSequence().removeAllROI();
		CapillariesKymosMapper.pushCapillaryMeasuresToKymos(capillaries, seqKymos);
		return true;
	}

	public boolean cropCapillaryMeasuresDimensions() {
		KymographInfo kymoInfo = seqKymos.getKymographInfo();
		if (kymoInfo.getMaxWidth() < 1) {
			kymoInfo = seqKymos.updateMaxDimensionsFromSequence();
			if (kymoInfo.getMaxWidth() < 1)
				return false;
		}
		int imageWidth = kymoInfo.getMaxWidth();
		capillaries.cropToImageWidth(imageWidth);
		seqKymos.getSequence().removeAllROI();
		CapillariesKymosMapper.pushCapillaryMeasuresToKymos(capillaries, seqKymos);
		return true;
	}

	public boolean saveCapillariesMeasures(String directory) {
		String saveDir = getResultsDirectory();
		if (saveDir == null) {
			saveDir = directory;
		}
		// CRITICAL: Load capillaries if not already loaded to prevent overwriting with
		// empty list
		// This protects against cases where BuildSeries operations (fly detection,
		// background building)
		// load only cages but not capillaries, and then a save operation is triggered
		if (capillaries.getList().isEmpty()) {
			loadMCCapillaries_Only();
			if (saveDir != null && capillaries.getPersistence().hasCapillariesMeasuresFiles(saveDir)) {
				capillaries.getPersistence().loadMeasures(capillaries, saveDir);
			} else {
				String binDir = getKymosBinFullDirectory();
				if (binDir != null) {
					capillaries.getPersistence().loadMeasures(capillaries, binDir);
				}
			}
		}

		if (seqKymos != null && seqKymos.getSequence() != null) {
			CapillariesKymosMapper.pullCapillaryMeasuresFromKymos(capillaries, seqKymos);
		}
		return capillaries.getPersistence().saveMeasures(capillaries, saveDir, getNominalIntervalSec());
	}

	// ---------------------------------------------------------

	public void dispatchCapillariesToCages() {
		if (capillaries.getList().size() < 1)
			return;

		// Clear capillary ID lists in all cages
		for (Cage cage : cages.getCageList()) {
			cage.clearCapillaryList();
		}

		// Dispatch capillaries to cages using ID-based approach
		for (Capillary cap : capillaries.getList()) {
			int kymographIndex = cap.getKymographIndex();
			// Skip capillaries with invalid kymographIndex (not properly loaded from
			// persistence)
			if (kymographIndex < 0) {
				Logger.debug(
						"Experiment.dispatchCapillariesToCages() - Skipping capillary with invalid kymographIndex (-1): "
								+ cap.getKymographName());
				continue;
			}

			int nflies = cap.getProperties().getNFlies();
			int cageID = cap.getCageID();
			Cage cage = cages.getCageFromID(cageID);
			if (cage == null) {
				cage = new Cage();
				cage.getProperties().setCageID(cageID);
				cage.getProperties().setCageNFlies(nflies);
				cages.getCageList().add(cage);
			} else {
				// Keep cages in sync with capillaries for legacy datasets where cages may
				// load with incorrect/unknown nFlies (0 or -1) but capillaries have the
				// correct value. This avoids requiring a manual "save capillaries" for
				// chart background coloration.
				int cageNFlies = cage.getCageNFlies();
				if (nflies > 0 && cageNFlies <= 0) {
					cage.setCageNFlies(nflies);
				} else if (nflies >= 0 && cageNFlies < 0) {
					cage.setCageNFlies(nflies);
				}
			}
			// Add capillary ID instead of object reference
			CapillaryID capID = new CapillaryID(kymographIndex);
			cage.addCapillaryIDIfUnique(capID);
			// Also update legacy field for backward compatibility
			cage.addCapillaryIfUnique(cap);
		}

		if (cages.getCageList().size() > 0) {
			cages.checkAndCorrectCagePositions();
		}
	}

	public void dispatchSpotsToCages() {
		if (spots.getSpotList().isEmpty()) {
			return;
		}
		cages.syncCageSpotIDsFromSpots(spots);
	}

	public plugins.fmp.multitools.experiment.capillary.CapillaryMeasure getGulpThresholdMeasure() {
		plugins.fmp.multitools.experiment.capillary.CapillaryMeasure t = capillaries.getReferenceMeasures()
				.getDerivativeThreshold();
		if (t != null && t.polylineLevel != null && t.polylineLevel.npoints > 0)
			return t;
		return getGulpThresholdMeasureFromCapillaries();
	}

	private plugins.fmp.multitools.experiment.capillary.CapillaryMeasure getGulpThresholdMeasureFromCapillaries() {
		for (plugins.fmp.multitools.experiment.capillary.Capillary cap : capillaries.getList()) {
			int cageID = cap.getCageID();
			Cage cage = cages.getCageFromID(cageID);
			if (cage != null && cage.getCageNFlies() == 0) {
				plugins.fmp.multitools.experiment.capillary.CapillaryMeasure threshold = cap.getThreshold();
				if (threshold != null && threshold.polylineLevel != null && threshold.polylineLevel.npoints > 0) {
					return threshold;
				}
			}
		}
		return null;
	}

	public void getCapillaryMeasures(EnumResults resultType, boolean subtractEvaporation) {
		ResultsOptions resultsOptions = new ResultsOptions();
		resultsOptions.resultType = resultType;
		resultsOptions.correctEvaporation = subtractEvaporation;
		prepareComputations(resultsOptions);
	}

	public void prepareComputations(ResultsOptions resultsOptions) {
		getCages().prepareComputations(this, resultsOptions);
	}

	public ResultsArray transformDataScalingForOutput(EnumResults resultType, boolean subtractEvaporation) {
		ResultsOptions resultsOptions = new ResultsOptions();
		long kymoBin_ms = getKymoBin_ms();
		if (kymoBin_ms <= 0) {
			kymoBin_ms = 60000;
		}
		resultsOptions.buildExcelStepMs = (int) kymoBin_ms;
		resultsOptions.relativeToMaximum = false;
		resultsOptions.correctEvaporation = subtractEvaporation;
		resultsOptions.resultType = resultType;

		ResultsArray resultsArray = new ResultsArray();

		ResultsArrayFromCapillaries collectResults = new ResultsArrayFromCapillaries(getCapillaries().getList().size());
		for (Capillary capillary : getCapillaries().getList()) {
			Results results = collectResults.getCapillaryMeasure(this, capillary, resultsOptions);
			if (results != null) {
				results.transferDataValuesToUl(capillary, this, resultType);
				resultsArray.addRow(results);
			}
		}

		return resultsArray;
	}

	// ---------------------------------------------------------

	/**
	 * Loads kymograph TIFFs for the current bin into {@code seqKymos} without
	 * resizing them to a common canvas. Uses {@link #getKymographKind()} with
	 * {@link #listPotentialKymographFrames()}. Use {@link #loadKymographs(boolean)}
	 * with {@code true} only when you need the legacy normalization pass (e.g.
	 * heterogeneous TIFF sizes on disk).
	 */
	public boolean loadKymographs() {
		return loadKymographs(false);
	}

	/**
	 * @param normalizeSizes when true, resize mismatched kymograph TIFFs to a
	 *                       common canvas (legacy behavior); when false, load files
	 *                       as-is (expected after
	 *                       {@link plugins.fmp.multitools.service.KymographBuilder}
	 *                       which uses a uniform size for all capillaries).
	 */
	public boolean loadKymographs(boolean normalizeSizes) {
		return loadSeqKymographsFromListing(listPotentialKymographFrames(), normalizeSizes, false, null);
	}

	private boolean loadSeqKymographsFromListing(List<ImageFileData> myList, boolean normalizeSizes,
			boolean requireNonEmpty, String emptyWarnDetail) {
		if (seqKymos == null) {
			setSeqKymos(new SequenceKymos());
		}
		ImageFileData.getExistingFileNames(myList);
		ArrayList<ImageFileData> newList = new ArrayList<>();
		for (ImageFileData oldDesc : myList) {
			if (oldDesc.fileName != null && oldDesc.exists) {
				ImageFileData newDesc = new ImageFileData();
				newDesc.fileName = oldDesc.fileName;
				newDesc.exists = oldDesc.exists;
				newDesc.imageHeight = oldDesc.imageHeight;
				newDesc.imageWidth = oldDesc.imageWidth;
				newList.add(newDesc);
			}
		}
		if (requireNonEmpty && newList.isEmpty()) {
			Logger.info(emptyWarnDetail != null ? emptyWarnDetail
					: "Experiment.loadSeqKymographsFromListing: no existing kymograph files to load");
			return false;
		}
		ImageAdjustmentOptions options = normalizeSizes
				? ImageAdjustmentOptions.withSizeAdjustment(getSeqKymos().calculateMaxDimensions(newList))
				: ImageAdjustmentOptions.noAdjustment();
		ImageProcessingResult result = getSeqKymos().loadKymographs(newList, options);
		return result.isSuccess();
	}

	/**
	 * Loads per-cage stacked kymograph TIFFs ({@code kymocage_*.tif*}) from the
	 * current kymographs bin. Uses {@link KymographKind#CAGE_STACKED_TIFF} via
	 * {@link #listPotentialKymographFrames(KymographKind)}. multiSPOTS96 sets
	 * {@link #setKymographKind(KymographKind)} to
	 * {@link KymographKind#CAGE_STACKED_TIFF} when opening an experiment so
	 * {@link #listPotentialKymographFrames()} matches for other callers.
	 *
	 * @see SequenceKymos#createCageSpotKymographFileList
	 */
	public boolean loadCageSpotKymographs() {
		return loadCageSpotKymographs(false);
	}

	/**
	 * @param normalizeSizes when true, pad/resize mismatched cage kymograph sizes
	 *                       to a common canvas (heterogeneous spot counts); when
	 *                       false, load as-is (faster when all cages share the same
	 *                       stacked height).
	 */
	public boolean loadCageSpotKymographs(boolean normalizeSizes) {
		if (cageKymographDiskRewriteInProgress) {
			Logger.debug("Experiment.loadCageSpotKymographs: skipped (cage kymograph disk rewrite in progress)");
			return false;
		}
		if (cages == null || cages.cagesList == null || cages.cagesList.isEmpty()) {
			Logger.warn("Experiment.loadCageSpotKymographs: no cages loaded");
			return false;
		}
		String kymoBinDir = getKymosBinFullDirectory();
		if (kymoBinDir == null) {
			Logger.warn("Experiment.loadCageSpotKymographs: kymographs bin directory is null");
			return false;
		}
		List<ImageFileData> myList = listPotentialKymographFrames(KymographKind.CAGE_STACKED_TIFF);
		return loadSeqKymographsFromListing(myList, normalizeSizes, true,
				"Experiment.loadCageSpotKymographs: no kymocage_*.tif* files under " + kymoBinDir);
	}

	public boolean loadCamDataCapillaries() {
		if (resultsDirectory == null) {
			return false;
		}
		boolean flag = loadMCCapillaries_Only();
		// Transfer ROIs if capillaries exist, even if descriptions didn't load
		// (capillaries might have been loaded from XML files directly)
		if (capillaries.getList().size() > 0 && seqCamData != null && seqCamData.getSequence() != null) {
			// Remove only capillary ROIs (containing "line"), preserving cages and other
			// ROIs
			seqCamData.removeROIsContainingString("line");
			// Add capillary ROIs to sequence
			for (Capillary cap : capillaries.getList()) {
				if (cap.getRoi() != null) {
					seqCamData.getSequence().addROI(cap.getRoi());
				}
			}
		}
		return flag;
	}

	public static String multiToolsVersion() {
		Package pkg = BuildSeriesOptions.class.getPackage();
		if (pkg != null) {
			String v = pkg.getImplementationVersion();
			if (v != null && !v.isEmpty()) {
				return v;
			}
		}
		return "unknown";
	}

	public static String multiCafeVersionForExport() {
		String rev = getProgramRevision();
		return rev != null && !rev.isEmpty() ? rev : "unknown";
	}

	public static String programNameForExport() {
		String ctx = getProgramContext();
		return ctx != null && !ctx.isEmpty() ? ctx : "multiCAFE";
	}

	private void addCapillariesValues(EnumXLSColumnHeader fieldEnumCode, List<String> textList) {
		if (capillaries.getList().size() == 0)
			loadMCCapillaries_Only();
		for (Capillary cap : capillaries.getList())
			addValueIfUnique(cap.getCapillaryField(fieldEnumCode), textList);
	}

}
