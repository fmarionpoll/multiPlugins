package plugins.fmp.multitools.experiment.spots;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotDetectionProvenance;
import plugins.fmp.multitools.experiment.spot.SpotMeasure;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.tools.Logger;
import plugins.fmp.multitools.tools.results.EnumResults;

/**
 * Handles CSV-only persistence for SpotsArray. ROIs are not persisted - they
 * are regenerated from coordinates when needed for display.
 */
public class SpotsPersistence {

	// Current format filenames (version stored internally in file header)
	private static final String ID_V2_SPOTSARRAY_CSV = "SpotsDescription.csv";
	private static final String ID_V2_SPOTSARRAYMEASURES_CSV = "SpotsMeasures.csv";

	// Version for CSV files
	private static final String CSV_VERSION = "2.0";

	// Legacy filenames (for fallback)
	private static final String ID_SPOTSARRAY_CSV = "SpotsArray.csv";
	private static final String ID_SPOTSARRAYMEASURES_CSV = "SpotsArrayMeasures.csv";
	private static final String CSV_FILENAME = "SpotsMeasures.csv";

	// ========================================================================
	// Public API methods (delegate to nested classes)
	// New standardized method names (v2.3.3+)
	// ========================================================================

	/**
	 * Loads spot descriptions from the results directory. Descriptions include spot
	 * properties but not time-series measures. Tries new v2 format first, then
	 * falls back to legacy format.
	 * 
	 * @param spots            the Spots to populate
	 * @param resultsDirectory the results directory
	 * @return true if successful
	 */
	public boolean loadDescriptions(Spots spots, String resultsDirectory) {
		spots.setDescriptionsLoaded(false);
		boolean loaded = Persistence.loadDescription(spots, resultsDirectory);
		if (loaded && resultsDirectory != null) {
			try { SpotConsumptionEventsCsv.load(spots, Paths.get(resultsDirectory, ID_V2_SPOTSARRAY_CSV)); }
			catch (IOException ex) {
				Logger.error("Cannot load spot consumption observations: " + ex.getMessage(), ex);
				loaded = false;
			}
		}
		spots.setDescriptionsLoaded(loaded);
		return loaded;
	}

	/**
	 * Checks if any spots description files exist in the results directory. This is
	 * useful to determine if an experiment has spots data (multiSPOTS) or not
	 * (multiCAFE).
	 * 
	 * @param resultsDirectory the results directory
	 * @return true if any spots description file exists
	 */
	public boolean hasSpotsDescriptionFiles(String resultsDirectory) {
		if (resultsDirectory == null) {
			return false;
		}

		Path v2Path = Paths.get(resultsDirectory, ID_V2_SPOTSARRAY_CSV);
		if (Files.exists(v2Path)) {
			return true;
		}

		Path legacyPath = Paths.get(resultsDirectory, ID_SPOTSARRAY_CSV);
		if (Files.exists(legacyPath)) {
			return true;
		}

		// MS96 legacy combined file (results/SpotsMeasures.csv) – use only if no newer
		// description files exist
		Path ms96Combined = Paths.get(resultsDirectory, CSV_FILENAME);
		return Files.exists(ms96Combined);
	}

	/**
	 * Loads spot measures from the bin directory (e.g., results/bin60). Measures
	 * include time-series data like area_sum, area_clean, flypresent. Tries new v2
	 * format first, then falls back to legacy format.
	 * 
	 * @param spots        the Spots to populate
	 * @param binDirectory the bin directory (e.g., results/bin60)
	 * @return true if successful
	 */
	public boolean loadMeasures(Spots spots, String binDirectory) {
		boolean legacy = Persistence.loadMeasures(spots, binDirectory);
		return SpotPrimaryMeasurementsPersistence.load(spots, binDirectory, SpotPrimaryMeasurementsPersistence.ALL)
				&& (legacy || hasPrimaryMeasurements(binDirectory));
	}

	/**
	 * Checks if any spots measures files exist in the bin directory.
	 * 
	 * @param binDirectory the bin directory (e.g., results/bin60)
	 * @return true if any spots measures file exists
	 */
	public boolean hasSpotsMeasuresFiles(String binDirectory) {
		if (binDirectory == null) {
			return false;
		}
		if (hasPrimaryMeasurements(binDirectory)) { return true; }

		Path v2Path = Paths.get(binDirectory, ID_V2_SPOTSARRAYMEASURES_CSV);
		if (Files.exists(v2Path)) {
			return true;
		}

		Path legacyPath = Paths.get(binDirectory, ID_SPOTSARRAYMEASURES_CSV);
		return Files.exists(legacyPath);
	}

	/**
	 * Saves spot descriptions to the results directory. Descriptions include spot
	 * properties but not time-series measures. Uses new v2 format.
	 * 
	 * @param spots            the Spots to save
	 * @param resultsDirectory the results directory
	 * @return true if successful
	 */
	public boolean saveDescriptions(Spots spots, String resultsDirectory) {
		return Persistence.saveDescription(spots, resultsDirectory);
	}

	/**
	 * Saves spot measures to the bin directory (e.g., results/bin60). Measures
	 * include time-series data like area_sum, area_clean, flypresent. Uses new v2
	 * format.
	 * 
	 * @param spots        the Spots to save
	 * @param binDirectory the bin directory (e.g., results/bin60)
	 * @return true if successful
	 */
	public boolean saveMeasures(Spots spots, String binDirectory) {
		return saveMeasures(spots, binDirectory, false);
	}

	public boolean saveMeasures(Spots spots, String directory, boolean includeKymographs) {
		return SpotPrimaryMeasurementsPersistence.save(spots, directory,
				includeKymographs ? SpotPrimaryMeasurementsPersistence.ALL : SpotPrimaryMeasurementsPersistence.IMAGE)
				&& Persistence.saveMeasures(spots, directory, includeKymographs);
	}

	/**
	 * Loads only kymograph spot measure sections from {@code SpotsMeasures.csv} in the given directory,
	 * merging into existing per-spot camera measures without clearing them.
	 */
	public boolean loadMeasuresMergeKymo(Spots spots, String binDirectory) {
		boolean legacy = Persistence.loadMeasures(spots, binDirectory, true);
		return SpotPrimaryMeasurementsPersistence.load(spots, binDirectory, SpotPrimaryMeasurementsPersistence.KYMOGRAPH)
				&& (legacy || hasPrimaryMeasurements(binDirectory));
	}

	private static boolean hasPrimaryMeasurements(String directory) {
		if (directory == null) {
			return false;
		}
		for (SpotMeasurementMethod method : SpotMeasurementMethod.values()) {
			if (Files.isRegularFile(Paths.get(directory, method.fileName()))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Saves kymograph strip measures ({@link EnumResults#KYMO_ROW_FRACTION}, etc.) to {@code SpotsMeasures.csv}
	 * in the kymographs bin directory.
	 */
	public boolean saveKymoMeasures(Spots spots, String kymoBinDirectory) {
		return SpotPrimaryMeasurementsPersistence.save(spots, kymoBinDirectory, SpotPrimaryMeasurementsPersistence.KYMOGRAPH)
				&& Persistence.saveKymoMeasures(spots, kymoBinDirectory);
	}

	/** X/rim series share a historical container with vertical series, but are image-based. */
	public boolean hasVerticalMeasurements(Spots spots) {
		return spots != null && spots.getSpotList().stream().anyMatch(spot -> spot != null
				&& (spot.getMethodMeasurements().get(SpotMeasurementMethod.VERTICAL_LINE) != null
						|| java.util.Arrays.stream(EnumResults.values()).anyMatch(type ->
								type.isPersistedVerticalSpotMeasure() && spot.getMeasurements(type).getCount() > 0)));
	}

	/**
	 * Drops one or more acquisition methods from the measure files in {@code directory}.
	 * Other methods in those files are left in place. Does not change in-memory spots.
	 */
	public boolean deleteStoredMeasures(String directory, EnumSet<SpotMeasurementMethod> methods) {
		if (directory == null || methods == null || methods.isEmpty()) {
			return false;
		}
		Path dir = Paths.get(directory);
		if (!Files.isDirectory(dir)) {
			return true;
		}
		try {
			EnumSet<EnumResults> sections = legacySections(methods);
			stripMeasureFile(dir.resolve(ID_V2_SPOTSARRAYMEASURES_CSV), sections);
			Path legacy = dir.resolve(ID_SPOTSARRAYMEASURES_CSV);
			boolean legacyHadMeasures = Files.isRegularFile(legacy);
			boolean legacyMeasuresRemain = stripMeasureFile(legacy, sections);
			if (legacyHadMeasures && !legacyMeasuresRemain && !Files.isRegularFile(dir.resolve(ID_V2_SPOTSARRAYMEASURES_CSV))) {
				writeVersionOnly(dir.resolve(ID_V2_SPOTSARRAYMEASURES_CSV));
			}
			if (!SpotPrimaryMeasurementsPersistence.delete(directory, methods)) {
				return false;
			}
			for (SpotDetectionProvenance.Family family : provenance(methods)) {
				Files.deleteIfExists(dir.resolve("SpotDetection-" + family.id + ".properties"));
			}
			if (methods.contains(SpotMeasurementMethod.X_LINES)) {
				Files.deleteIfExists(dir.resolve("XLineBackground.csv"));
			}
			return true;
		} catch (IOException e) {
			Logger.error("SpotsPersistence:deleteStoredMeasures() Failed: " + e.getMessage(), e, true);
			return false;
		}
	}

	/** Empties the legacy series and primary results for {@code methods}. Disk files are unchanged. */
	public void clearMeasuresInMemory(Spots spots, EnumSet<SpotMeasurementMethod> methods) {
		if (spots == null || methods == null || methods.isEmpty()) {
			return;
		}
		EnumSet<EnumResults> sections = legacySections(methods);
		for (Spot spot : spots.getSpotList()) {
			if (spot == null) {
				continue;
			}
			for (EnumResults section : sections) {
				SpotMeasure measure = spot.getMeasurements(section);
				if (measure != null) {
					measure.clear();
				}
			}
			for (SpotMeasurementMethod method : methods) {
				spot.getMethodMeasurements().remove(method);
			}
		}
	}

	/**
	 * Deletes cage kymograph TIFFs and their layout files. Measure CSVs are kept.
	 *
	 * @return true when the directory is absent or every matching file was removed
	 */
	public boolean deleteCageKymographImages(String directory) {
		if (directory == null) {
			return false;
		}
		Path dir = Paths.get(directory);
		if (!Files.isDirectory(dir)) {
			return false;
		}
		try {
			Files.deleteIfExists(dir.resolve("CageKymographStripLayout.csv"));
			Files.deleteIfExists(dir.resolve("CageKymographColumnTimes.csv"));
			List<Path> images = new ArrayList<>();
			try (Stream<Path> files = Files.list(dir)) {
				Iterator<Path> iterator = files.iterator();
				while (iterator.hasNext()) {
					Path file = iterator.next();
					if (!Files.isRegularFile(file)) {
						continue;
					}
					String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
					if (name.startsWith("kymocage_") && (name.endsWith(".tif") || name.endsWith(".tiff"))) {
						images.add(file);
					}
				}
			}
			for (Path image : images) {
				Files.deleteIfExists(image);
			}
			return true;
		} catch (IOException e) {
			Logger.error("SpotsPersistence:deleteCageKymographImages() Failed: " + e.getMessage(), e, true);
			return false;
		}
	}

	private static EnumSet<EnumResults> legacySections(EnumSet<SpotMeasurementMethod> methods) {
		EnumSet<EnumResults> sections = EnumSet.noneOf(EnumResults.class);
		if (methods.contains(SpotMeasurementMethod.FILTER)) {
			sections.add(EnumResults.FILTER_GREY);
			sections.add(EnumResults.FILTER_GREY_FLY_MASKED);
			sections.add(EnumResults.FILTER_GREY_SMOOTHED);
			sections.add(EnumResults.FLY_PIXEL_COUNT);
		}
		if (methods.contains(SpotMeasurementMethod.COLOR)) {
			sections.add(EnumResults.COLOR_PIXEL_COUNT);
			sections.add(EnumResults.COLOR_GREY);
			sections.add(EnumResults.COLOR_GREY_PRE_GATE);
			sections.add(EnumResults.COLOR_GREY_SMOOTHED);
		}
		if (methods.contains(SpotMeasurementMethod.VERTICAL_LINE)) {
			sections.add(EnumResults.KYMO_ROW_FRACTION);
			sections.add(EnumResults.KYMO_ROW_FRACTION_CHANGE);
			sections.add(EnumResults.KYMO_GREEN_HEIGHT);
			sections.add(EnumResults.KYMO_GREEN_HEIGHT_RATIO);
		}
		if (methods.contains(SpotMeasurementMethod.X_LINES)) {
			sections.add(EnumResults.X_LINE_FRACTION);
			sections.add(EnumResults.X_LINE_RATIO);
		}
		if (methods.contains(SpotMeasurementMethod.RIM_LINES)) {
			sections.add(EnumResults.RIM_LINE_FRACTION);
			sections.add(EnumResults.RIM_LINE_RATIO);
		}
		return sections;
	}

	private static List<SpotDetectionProvenance.Family> provenance(EnumSet<SpotMeasurementMethod> methods) {
		List<SpotDetectionProvenance.Family> families = new ArrayList<>();
		if (methods.contains(SpotMeasurementMethod.FILTER)) {
			families.add(SpotDetectionProvenance.Family.FILTER);
			families.add(SpotDetectionProvenance.Family.FLY_MASK);
		}
		if (methods.contains(SpotMeasurementMethod.COLOR)) {
			families.add(SpotDetectionProvenance.Family.COLOR);
		}
		if (methods.contains(SpotMeasurementMethod.VERTICAL_LINE)) {
			families.add(SpotDetectionProvenance.Family.KYMO_STRIP);
		}
		if (methods.contains(SpotMeasurementMethod.X_LINES)) {
			families.add(SpotDetectionProvenance.Family.KYMO_CROSS);
		}
		if (methods.contains(SpotMeasurementMethod.RIM_LINES)) {
			families.add(SpotDetectionProvenance.Family.KYMO_RIM);
		}
		return families;
	}

	/**
	 * @return true when a spot-measure section remains in the file. A missing file counts as none remaining.
	 */
	private static boolean stripMeasureFile(Path csvPath, EnumSet<EnumResults> drop) throws IOException {
		if (!Files.isRegularFile(csvPath)) {
			return false;
		}
		List<String> lines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
		String versionLine = "#;version;" + CSV_VERSION;
		List<String> kept = new ArrayList<>();
		boolean skipping = false;
		boolean measureRemains = false;
		boolean otherContent = false;
		for (String line : lines) {
			if (line.startsWith("#") && line.length() > 1) {
				skipping = false;
				String separator = Pattern.quote(String.valueOf(line.charAt(1)));
				String[] data = line.split(separator, -1);
				if (data.length > 1 && "version".equals(data[1])) {
					versionLine = line;
					kept.add(line);
					continue;
				}
				EnumResults measure = data.length > 1 ? EnumResults.findByPersistenceKey(data[1]) : null;
				if (measure != null && measure.isPersistedIn(EnumResults.PersistenceDomain.SPOT)) {
					if (drop.contains(measure)) {
						skipping = true;
						continue;
					}
					measureRemains = true;
				} else if (!isSectionSeparator(data)) {
					otherContent = true;
				}
			} else if (skipping) {
				continue;
			} else if (!line.trim().isEmpty()) {
				otherContent = true;
			}
			kept.add(line);
		}
		if (!measureRemains && !otherContent) {
			writeVersionOnly(csvPath, versionLine);
			return false;
		}
		Files.write(csvPath, kept, StandardCharsets.UTF_8);
		return measureRemains;
	}

	private static boolean isSectionSeparator(String[] data) {
		return data.length > 1 && "#".equals(data[1]);
	}

	private static void writeVersionOnly(Path csvPath) throws IOException {
		writeVersionOnly(csvPath, "#;version;" + CSV_VERSION);
	}

	private static void writeVersionOnly(Path csvPath, String versionLine) throws IOException {
		Files.write(csvPath, (versionLine + "\n").getBytes(StandardCharsets.UTF_8));
	}

	// ========================================================================
	// Deprecated methods - kept for backward compatibility (will be removed in
	// v3.0)
	// ========================================================================

	/**
	 * @deprecated Use {@link #loadDescriptions(Spots, String)} instead.
	 */
	@Deprecated
	public boolean load_SpotsArray(Spots spotsArray, String directory) {
		return loadDescriptions(spotsArray, directory);
	}

	/**
	 * @deprecated Use {@link #loadDescriptions(Spots, String)} instead.
	 */
	@Deprecated
	public boolean loadSpotsDescription(Spots spots, String resultsDirectory) {
		return loadDescriptions(spots, resultsDirectory);
	}

	/**
	 * @deprecated Use {@link #loadMeasures(Spots, String)} instead.
	 */
	@Deprecated
	public boolean loadSpotsMeasures(Spots spotsArray, String binDirectory) {
		return loadMeasures(spotsArray, binDirectory);
	}

	/**
	 * @deprecated Use {@link #saveDescriptions(Spots, String)} instead.
	 */
	@Deprecated
	public boolean save_SpotsArray(Spots spotsArray, String resultsDirectory) {
		return saveDescriptions(spotsArray, resultsDirectory);
	}

	/**
	 * @deprecated Use {@link #saveDescriptions(Spots, String)} instead.
	 */
	@Deprecated
	public boolean saveSpotsDescription(Spots spotsArray, String resultsDirectory) {
		return saveDescriptions(spotsArray, resultsDirectory);
	}

	/**
	 * @deprecated Use {@link #saveMeasures(Spots, String)} instead.
	 */
	@Deprecated
	public boolean saveSpotsMeasures(Spots spotsArray, String binDirectory) {
		return saveMeasures(spotsArray, binDirectory);
	}

	/**
	 * Gets the CSV filename used for persistence (descriptions).
	 * 
	 * @return the CSV filename
	 */
	public String getCSVFilename() {
		return ID_SPOTSARRAY_CSV;
	}

	/**
	 * Gets the CSV filename used for measures persistence.
	 * 
	 * @return the measures CSV filename
	 */
	public String getMeasuresCSVFilename() {
		return ID_SPOTSARRAYMEASURES_CSV;
	}

	/**
	 * Gets the legacy CSV filename (for fallback).
	 * 
	 * @return the legacy CSV filename
	 */
	public String getLegacyCSVFilename() {
		return CSV_FILENAME;
	}

	// ========================================================================
	// Nested class for current v2 format persistence
	// ========================================================================

	public static class Persistence {

		/**
		 * Loads spot descriptions (SPOTS_ARRAY and SPOTS sections) from v2 format file.
		 * If v2 format is not found or missing version header, delegates to Legacy
		 * class for fallback handling.
		 */
		public static boolean loadDescription(Spots spotsArray, String resultsDirectory) {
			if (resultsDirectory == null) {
				return false;
			}

			Path csvPath = Paths.get(resultsDirectory, ID_V2_SPOTSARRAY_CSV);
			if (!Files.exists(csvPath)) {
				boolean loadedLegacy = SpotsPersistenceLegacy.loadDescriptionWithFallback(spotsArray, resultsDirectory);
				if (loadedLegacy) {
					return true;
				}

				// Final fallback: MS96 combined file in results/SpotsMeasures.csv
				Path ms96Combined = Paths.get(resultsDirectory, CSV_FILENAME);
				if (Files.exists(ms96Combined)) {
					return SpotsPersistenceLegacy.loadDescriptionFromCombinedResults(spotsArray, resultsDirectory);
				}
				return false;
			}

			// Validate version header before committing to new format parser
			try (BufferedReader reader = new BufferedReader(new FileReader(csvPath.toFile()))) {
				String firstLine = reader.readLine();
				if (firstLine == null || !firstLine.startsWith("#")) {
					Logger.info(
							"SpotsPersistence: No header found in " + ID_V2_SPOTSARRAY_CSV + ", using legacy parser");
					return SpotsPersistenceLegacy.loadDescriptionWithFallback(spotsArray, resultsDirectory);
				}

				String sep = String.valueOf(firstLine.charAt(1));
				String[] versionData = firstLine.split(sep);
				if (versionData.length < 3 || !versionData[1].equals("version")) {
					Logger.info("SpotsPersistence: First line is not version header in " + ID_V2_SPOTSARRAY_CSV
							+ ", using legacy parser");
					return SpotsPersistenceLegacy.loadDescriptionWithFallback(spotsArray, resultsDirectory);
				}

				String fileVersion = versionData[2];
				if (!fileVersion.equals(CSV_VERSION)) {
					Logger.warn("SpotsPersistence: File version " + fileVersion + " differs from current version "
							+ CSV_VERSION);
				}
			} catch (IOException e) {
				Logger.error("SpotsPersistence: Error reading file header: " + e.getMessage(), e);
				return SpotsPersistenceLegacy.loadDescriptionWithFallback(spotsArray, resultsDirectory);
			}

			// Event comments use quoted CSV, so the legacy description parser reads only its own sections.
			try (BufferedReader reader = new BufferedReader(new java.io.StringReader(SpotConsumptionEventsCsv.descriptionsOnly(csvPath)))) {
				String line;
				String sep = ";";
				boolean descriptionLoaded = false;
				boolean spotsLoaded = false;

				while ((line = reader.readLine()) != null) {
					if (line.length() > 0 && line.charAt(0) == '#')
						sep = String.valueOf(line.charAt(1));

					String[] data = line.split(sep);
					if (data.length > 0 && data[0].equals("#")) {
						if (data.length > 1) {
							switch (data[1]) {
							case "version":
								break;
							case "SPOTS_ARRAY":
								descriptionLoaded = true;
								SpotsPersistenceLegacy.csvLoad_SpotsArray_Metadata(spotsArray, reader, sep);
								break;
							case "SPOTS":
								spotsLoaded = true;
								SpotsPersistenceLegacy.csvLoad_Spots_Description(spotsArray, reader, sep);
								break;
							case "AREA_SUM":
							case "CONSUMPTION_EVENTS":
							case "AREA_SUMNOFLY":
							case "AREA_SUMCLEAN":
							case "AREA_FLYPRESENT":
								return descriptionLoaded || spotsLoaded;
							default:
								EnumResults measure = EnumResults.findByPersistenceKey(data[1]);
								if (measure != null && measure.isPersistedIn(EnumResults.PersistenceDomain.SPOT)) {
									return descriptionLoaded || spotsLoaded;
								}
								break;
							}
						}
					}
				}
				return descriptionLoaded || spotsLoaded;
			} catch (Exception e) {
				Logger.error("SpotsArrayPersistence:loadDescription() Failed: " + e.getMessage(), e, true);
				return false;
			}
		}

		/**
		 * Loads spot measures from v2 format file in bin directory. If v2 format is not
		 * found or missing version header, delegates to Legacy class for fallback
		 * handling.
		 */
		public static boolean loadMeasures(Spots spotsArray, String binDirectory) {
			return loadMeasures(spotsArray, binDirectory, false);
		}

		/**
		 * @param kymoSectionsOnly when true, only sections for {@link EnumResults#isPersistedKymographSpotMeasure()}
		 *                         are imported (merge into existing spot data).
		 */
		public static boolean loadMeasures(Spots spotsArray, String binDirectory, boolean kymoSectionsOnly) {
			if (binDirectory == null) {
				return false;
			}

			Path csvPath = Paths.get(binDirectory, ID_V2_SPOTSARRAYMEASURES_CSV);
			if (!Files.exists(csvPath)) {
				if (kymoSectionsOnly) {
					return false;
				}
				boolean loadedLegacy = SpotsPersistenceLegacy.loadMeasuresWithFallback(spotsArray, binDirectory);
				if (loadedLegacy) {
					return true;
				}

				Path binPath = Paths.get(binDirectory);
				Path parent = binPath.getParent();
				if (parent != null) {
					Path ms96Combined = parent.resolve(CSV_FILENAME);
					if (Files.exists(ms96Combined)) {
						return SpotsPersistenceLegacy.loadMeasuresFromCombinedResults(spotsArray,
								parent.toAbsolutePath().toString());
					}
				}
				return false;
			}

			try (BufferedReader reader = new BufferedReader(new FileReader(csvPath.toFile()))) {
				String firstLine = reader.readLine();
				if (firstLine == null || !firstLine.startsWith("#")) {
					if (kymoSectionsOnly) {
						return false;
					}
					Logger.info("SpotsPersistence: No header found in " + ID_V2_SPOTSARRAYMEASURES_CSV
							+ ", using legacy parser");
					return SpotsPersistenceLegacy.loadMeasuresWithFallback(spotsArray, binDirectory);
				}

				String sep = String.valueOf(firstLine.charAt(1));
				String[] versionData = firstLine.split(sep);
				if (versionData.length < 3 || !versionData[1].equals("version")) {
					if (kymoSectionsOnly) {
						return false;
					}
					Logger.info("SpotsPersistence: First line is not version header in " + ID_V2_SPOTSARRAYMEASURES_CSV
							+ ", using legacy parser");
					return SpotsPersistenceLegacy.loadMeasuresWithFallback(spotsArray, binDirectory);
				}

				String fileVersion = versionData[2];
				if (!fileVersion.equals(CSV_VERSION)) {
					Logger.warn("SpotsPersistence: File version " + fileVersion + " differs from current version "
							+ CSV_VERSION);
				}
			} catch (IOException e) {
				if (kymoSectionsOnly) {
					return false;
				}
				Logger.error("SpotsPersistence: Error reading file header: " + e.getMessage(), e);
				return SpotsPersistenceLegacy.loadMeasuresWithFallback(spotsArray, binDirectory);
			}

			boolean any = false;
			try (BufferedReader reader = new BufferedReader(new FileReader(csvPath.toFile()))) {
				String line;
				String sep = ";";

				while ((line = reader.readLine()) != null) {
					if (line.length() > 0 && line.charAt(0) == '#')
						sep = String.valueOf(line.charAt(1));

					String[] data = line.split(sep);
					if (data.length > 0 && data[0].equals("#")) {
						if (data.length > 1) {
							if (data[1].equals("version")) {
								continue;
							}
							EnumResults measure = EnumResults.findByPersistenceKey(data[1]);
							if (measure == null || !measure.isPersistedIn(EnumResults.PersistenceDomain.SPOT)) {
								continue;
							}
							if (kymoSectionsOnly && !measure.isPersistedVerticalSpotMeasure()) {
								continue;
							}
							SpotsPersistenceLegacy.csvLoad_Spots_Measures(spotsArray, reader, measure, sep);
							any = true;
						}
					}
				}
				return kymoSectionsOnly ? any : true;
			} catch (Exception e) {
				Logger.error("SpotsArrayPersistence:loadMeasures() Failed: " + e.getMessage(), e, true);
				return false;
			}
		}

		/**
		 * Saves spot descriptions (SPOTS_ARRAY and SPOTS sections) to
		 * SpotsDescription.csv. Always saves with version header.
		 */
		public static boolean saveDescription(Spots spotsArray, String resultsDirectory) {
			if (resultsDirectory == null) {
				Logger.warn("SpotsArrayPersistence:saveSpotsArray() directory is null");
				return false;
			}

			Path path = Paths.get(resultsDirectory);
			if (!Files.exists(path)) {
				Logger.warn("SpotsArrayPersistence:saveSpotsArray() directory does not exist: " + resultsDirectory);
				return false;
			}

			Path csvPath = Paths.get(resultsDirectory, ID_V2_SPOTSARRAY_CSV);
			try (FileWriter writer = new FileWriter(csvPath.toFile())) {
				writer.write("#;version;" + CSV_VERSION + "\n");
				if (!SpotsPersistenceLegacy.csvSave_DescriptionSection(spotsArray, writer, ";")) {
					return false;
				}
				SpotConsumptionEventsCsv.append(spotsArray, writer);
				Logger.debug("SpotsArrayPersistence:saveSpotsArray() saved " + spotsArray.getSpotListCount()
						+ " spot descriptions to " + ID_V2_SPOTSARRAY_CSV);
				return true;
			} catch (IOException e) {
				Logger.error("SpotsArrayPersistence:saveSpotsArray() Failed: " + e.getMessage(), e, true);
				return false;
			}
		}

		/** Saves image-based spot measurements to {@code SpotsMeasures.csv}. */
		public static boolean saveMeasures(Spots spotsArray, String binDirectory) {
			return saveMeasures(spotsArray, binDirectory, false);
		}

		private static boolean saveMeasures(Spots spotsArray, String binDirectory, boolean includeKymographs) {
			if (binDirectory == null) {
				Logger.warn("SpotsArrayPersistence:save_SpotsArrayMeasures() directory is null");
				return false;
			}

			Path path = Paths.get(binDirectory);
			if (!Files.exists(path)) {
				Logger.warn(
						"SpotsArrayPersistence:save_SpotsArrayMeasures() directory does not exist: " + binDirectory);
				return false;
			}

			Path csvPath = Paths.get(binDirectory, ID_V2_SPOTSARRAYMEASURES_CSV);
			try (FileWriter writer = new FileWriter(csvPath.toFile())) {
				writer.write("#;version;" + CSV_VERSION + "\n");
				for (EnumResults measure : EnumResults.values()) {
					if (measure.isPersistedIn(EnumResults.PersistenceDomain.SPOT)
							&& (includeKymographs || !measure.isPersistedVerticalSpotMeasure())) {
						SpotsPersistenceLegacy.csvSave_MeasuresSection(spotsArray, writer, measure, ";");
					}
				}
				Logger.debug("SpotsArrayPersistence:save_SpotsArrayMeasures() saved measures to "
						+ ID_V2_SPOTSARRAYMEASURES_CSV);
				return true;
			} catch (IOException e) {
				Logger.error("SpotsArrayPersistence:save_SpotsArrayMeasures() Failed: " + e.getMessage(), e, true);
				return false;
			}
		}

		public static boolean saveKymoMeasures(Spots spotsArray, String kymoBinDirectory) {
			if (kymoBinDirectory == null) {
				Logger.warn("SpotsArrayPersistence:saveKymoMeasures() directory is null");
				return false;
			}
			Path path = Paths.get(kymoBinDirectory);
			if (!Files.exists(path)) {
				Logger.warn("SpotsArrayPersistence:saveKymoMeasures() directory does not exist: " + kymoBinDirectory);
				return false;
			}
			if (spotsArray == null || !spotsArray.getPersistence().hasVerticalMeasurements(spotsArray)) {
				return false;
			}
			Path csvPath = Paths.get(kymoBinDirectory, ID_V2_SPOTSARRAYMEASURES_CSV);
			try (FileWriter writer = new FileWriter(csvPath.toFile())) {
				writer.write("#;version;" + CSV_VERSION + "\n");
				if (!SpotsPersistenceLegacy.csvSave_MeasuresSection(spotsArray, writer, EnumResults.KYMO_ROW_FRACTION, ";")) {
					return false;
				}
				if (!SpotsPersistenceLegacy.csvSave_MeasuresSection(spotsArray, writer, EnumResults.KYMO_ROW_FRACTION_CHANGE,
						";")) {
					return false;
				}
				if (!SpotsPersistenceLegacy.csvSave_MeasuresSection(spotsArray, writer, EnumResults.KYMO_GREEN_HEIGHT,
						";")) {
					return false;
				}
				if (!SpotsPersistenceLegacy.csvSave_MeasuresSection(spotsArray, writer,
						EnumResults.KYMO_GREEN_HEIGHT_RATIO, ";")) {
					return false;
				}
				Logger.debug("SpotsArrayPersistence:saveKymoMeasures() saved to " + ID_V2_SPOTSARRAYMEASURES_CSV);
				return true;
			} catch (IOException e) {
				Logger.error("SpotsArrayPersistence:saveKymoMeasures() Failed: " + e.getMessage(), e, true);
				return false;
			}
		}
	}
}
