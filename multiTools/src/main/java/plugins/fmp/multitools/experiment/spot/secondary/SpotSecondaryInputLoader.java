package plugins.fmp.multitools.experiment.spot.secondary;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageReadParam;
import javax.imageio.stream.ImageInputStream;
import icy.image.IcyBufferedImage;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.timebase.FrameTimeScale;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.cages.Cages;
import plugins.fmp.multitools.experiment.cages.CagesPersistence;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spots.*;
import plugins.fmp.multitools.experiment.spot.measurement.*;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;
import plugins.fmp.multitools.service.*;

/** Detached calculation inputs. Never writes descriptions, primary files, or earlier secondary measurements. */
public final class SpotSecondaryInputLoader {
    private SpotSecondaryInputLoader() { }
    public static final Source FILTER = new Source(SpotMeasurementMethod.FILTER, "thresholded_signal");
    public static final Source KYMO = new Source(SpotMeasurementMethod.VERTICAL_LINE, KymoDepositEvidence.QUANTITY);
    public static final class Loaded {
        public final List<Input> inputs;
        public final Map<String, Strip> strips;
        public final List<String> warnings;
        public final Set<Source> requestedSources;
        Loaded(List<Input> inputs, Map<String, Strip> strips, List<String> warnings, List<Source> requested) {
            this.inputs = inputs; this.strips = Collections.unmodifiableMap(strips); this.warnings = warnings;
            requestedSources = Collections.unmodifiableSet(new LinkedHashSet<>(requested));
        }
    }

    /** A band of the original TIFF, decoded only while reviewing its spot. */
    public static final class Strip {
        private final Path path;
        private final Rectangle region;
        private final String fingerprint;
        private final double[] times;

        private Strip(Path path, Rectangle region, String fingerprint, double[] times) {
            this.path = path;
            this.region = region;
            this.fingerprint = fingerprint;
            this.times = times;
        }

        public double[] times() {
            return times.clone();
        }

        public BufferedImage read() throws IOException {
            BufferedImage image;
            try (ImageInputStream stream = ImageIO.createImageInputStream(path.toFile())) {
                if (stream == null) throw new IOException("Cannot open " + path.getFileName());
                Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw new IOException("Cannot read " + path.getFileName());
                ImageReader reader = readers.next();
                try {
                    reader.setInput(stream, true, true);
                    ImageReadParam params = reader.getDefaultReadParam();
                    params.setSourceRegion(region);
                    image = reader.read(0, params);
                } finally {
                    reader.dispose();
                }
            }
            if (!fingerprint.equals(sha256(path))) {
                throw new IOException("Kymograph changed since calculation: " + path.getFileName());
            }
            return image;
        }
    }

    public static final class SamplingMismatch extends IOException {
        private static final long serialVersionUID = 1L;
        private SamplingMismatch(String message) { super(message); }
    }

    // Older builds sometimes kept the previous bin name even when writing one column per camera frame.
    public static Path matchingBin(Path results, Collection<Source> sources) throws IOException {
        if (sources.stream().noneMatch(s -> s.method.isKymographDerived())) return null;
        FrameTimeScale camera = FrameTimeScale.load(results.toString());
        if (camera == null || camera.isEmpty())
            throw new SamplingMismatch("Cannot verify camera sampling. Missing or invalid " + results.resolve(FrameTimeScale.FILENAME));
        long interval = camera.medianDeltaMs();
        Path best = null;
        long bestDistance = Long.MAX_VALUE;
        List<String> problems = new ArrayList<>();
        try (DirectoryStream<Path> bins = Files.newDirectoryStream(results, "bin_*")) {
            for (Path bin : bins) {
                if (!Files.isDirectory(bin)) continue;
                String name = bin.getFileName().toString();
                try {
                    double[] times = columnTimes(bin, camera.size());
                    for (int i = 0; i < times.length; i++) {
                        if (times[i] != camera.getRelativeMs(i) / 1000.0)
                            throw new IOException("Column " + i + " is at " + times[i] + " s, expected "
                                    + camera.getRelativeMs(i) / 1000.0 + " s.");
                    }
                    if (sources.contains(KYMO)) {
                        if (!Files.isRegularFile(bin.resolve(CageKymographStripLayoutCsv.FILENAME)))
                            throw new IOException("Missing " + CageKymographStripLayoutCsv.FILENAME);
                        try (java.util.stream.Stream<Path> files = Files.list(bin)) {
                            if (files.noneMatch(p -> p.getFileName().toString().matches("kymocage_.*\\.tiff?")))
                                throw new IOException("No cage kymographs");
                        }
                    }
                    if (sources.stream().anyMatch(s -> s.method.isKymographDerived() && !s.equals(KYMO)
                            && !Files.isRegularFile(bin.resolve(s.method.fileName()))))
                        throw new IOException("Missing vertical line measurements");
                } catch (IOException failure) {
                    problems.add(name + " - " + failure.getMessage().split("\\R", 2)[0]);
                    continue;
                }
                long distance = Long.MAX_VALUE;
                try {
                    distance = Math.abs(Integer.parseInt(name.substring(4)) * 1000L - interval);
                } catch (NumberFormatException ignored) {
                    // A nonnumeric suffix cannot help break a tie between identical clocks.
                }
                if (best == null || distance < bestDistance || (distance == bestDistance && bin.compareTo(best) < 0)) {
                    best = bin;
                    bestDistance = distance;
                }
            }
        }
        if (best == null) throw new SamplingMismatch("No kymograph bin matches the original camera sampling ("
                + camera.size() + " frames).\n" + results + "\n" + String.join("\n", problems)
                + "\nRun Build kymographs with one column per camera frame and no subsampling.");
        return best;
    }

    // Older vertical measurements may still have a nominal time grid even after rebuilding the TIFFs.
    public static void verifySampling(Path results, List<Source> sources, Loaded loaded) throws SamplingMismatch {
        if (sources.stream().noneMatch(s -> s.method.isKymographDerived())) return;
        FrameTimeScale camera = FrameTimeScale.load(results.toString());
        if (camera == null || camera.isEmpty()) throw new SamplingMismatch("Cannot verify " + results.resolve(FrameTimeScale.FILENAME));
        for (Source source : sources) {
            if (!source.method.isKymographDerived()) continue;
            boolean present = false;
            for (Input input : loaded.inputs) {
                SpotMethodResult data = input.primary.get(source);
                if (data == null) continue;
                present = true;
                double[] times = data.getTimesSeconds();
                if (times.length != camera.size())
                    throw new SamplingMismatch(source + " has " + times.length + " samples for " + camera.size() + " camera frames.");
                for (int i = 0; i < times.length; i++) {
                    if (Math.abs(times[i] - camera.getRelativeMs(i) / 1000.0) > 0.0005 || !Double.isFinite(times[i]))
                        throw new SamplingMismatch(source + " differs from the camera at frame " + i + ". Recompute the measurements.");
                }
            }
            if (!present) throw new SamplingMismatch("No usable measurements matching camera sampling for " + source);
        }
    }

    public static Loaded load(Experiment exp, Path results, Path bin, List<Source> requested) throws IOException {
        Path descriptions = results.resolve("SpotsDescription.csv"); String descriptionsHash = sha256(descriptions);
        Spots spots = new Spots(); spots.getPersistence().loadDescriptions(spots, results.toString());
        if (!spots.hasLoadedDescriptions()) throw new IOException("Spot descriptions are unavailable");
        SpotConsumptionEventsCsv.load(spots, results.resolve("SpotsDescription.csv"));
        if (!descriptionsHash.equals(sha256(descriptions))) throw new IOException("Spot descriptions changed while loading");
        // Use the same persisted cage properties in interactive, preview and unattended calculations.
        Path cageFile = results.resolve("CagesDescription.csv");
        String cageHash = Files.isRegularFile(cageFile) ? sha256(cageFile) : null;
        Cages cages = new Cages();
        boolean haveCages = cageHash != null && CagesPersistence.Persistence.loadDescription(cages, results.toString(), false);
        if (cageHash != null && !cageHash.equals(sha256(cageFile))) throw new IOException("Cage descriptions changed while loading");
        Map<SpotMeasurementMethod, Map<String, Map<SpotMeasurementMethod, SpotMethodResult>>> files = new EnumMap<>(SpotMeasurementMethod.class);
        Map<SpotMeasurementMethod, Map<String, String>> metadata = new EnumMap<>(SpotMeasurementMethod.class);
        for (Source source : requested) if (!source.equals(KYMO)) {
            Path directory = source.method.isKymographDerived() ? bin : results;
            if (directory != null && !files.containsKey(source.method)) {
                Path file = directory.resolve(source.method.fileName()); String before = Files.exists(file) ? sha256(file) : null;
                files.put(source.method, SpotMeasurementCsv.read(file));
                if (before != null) {
                    if (!before.equals(sha256(file))) throw new IOException("Primary measurements changed while loading: " + file);
                    Map<String, String> provenance = new TreeMap<>(); provenance.put("artifact:" + file.toAbsolutePath(), before);
                    if (haveCages) provenance.put("artifact:" + cageFile.toAbsolutePath(), cageHash);
                    provenance.put("artifact:" + descriptions.toAbsolutePath(), descriptionsHash); metadata.put(source.method, provenance);
                }
            }
        }
        Map<String, Map<Source, SpotMethodResult>> primary = new LinkedHashMap<>();
        for (Spot spot : spots.getSpotList()) {
            Map<Source, SpotMethodResult> available = new LinkedHashMap<>(); primary.put(spot.getName(), available);
            for (Source source : requested) if (!source.equals(KYMO)) {
                Map<String, Map<SpotMeasurementMethod, SpotMethodResult>> file = files.get(source.method);
                SpotMethodResult r = file == null ? null : file.getOrDefault(spot.getName(), Collections.emptyMap()).get(source.method);
                if (r != null && r.getQuantities().containsKey(source.quantity)) available.put(source, withMetadata(r, metadata.get(source.method)));
            }
        }
        Map<String, Strip> strips = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        if (requested.contains(KYMO)) {
            if (bin == null || !Files.isDirectory(bin)) warnings.add("No kymograph bin is available");
            else try (java.util.stream.Stream<Path> paths = Files.list(bin)) {
                for (Path path : (Iterable<Path>) paths.filter(p -> p.getFileName().toString().matches("kymocage_.*\\.tiff?" )).sorted()::iterator) {
                    Cage cage = KymocageCageResolver.resolveCageFromKymographPath(path.toString(), haveCages ? cages : exp.getCages());
                    if (cage == null) { warnings.add("Cannot associate " + path.getFileName() + " with a cage"); continue; }
                    String hash = sha256(path);
                    IcyBufferedImage image = new SequenceLoaderService().imageIORead(path.toString());
                    if (image == null) { warnings.add("Cannot read " + path.getFileName()); continue; }
                    if (!hash.equals(sha256(path))) throw new IOException("Kymograph changed while loading: " + path);
                    String base = path.getFileName().toString().replaceFirst("\\.tiff?$", "");
                    Map<String, String> provenance = new TreeMap<>(); provenance.put("artifact:" + path.toAbsolutePath(), hash);
                    if (haveCages) provenance.put("artifact:" + cageFile.toAbsolutePath(), cageHash);
                    provenance.put("artifact:" + descriptions.toAbsolutePath(), descriptionsHash);
                    for (String file : Arrays.asList(CageKymographTimeline.FILENAME, CageKymographStripLayoutCsv.FILENAME)) {
                        Path artifact = bin.resolve(file);
                        if (Files.exists(artifact)) provenance.put("artifact:" + artifact.toAbsolutePath(), sha256(artifact));
                    }
                    List<CageKymographSpotBands> bands = CageKymographStripLayoutCsv.readBandsOrNull(bin.toString(), base, cage, spots, 0, 0, image.getWidth());
                    if (bands == null) { warnings.add("Missing or inconsistent saved strip layout for " + base); continue; }
                    double[] seconds = columnTimes(bin, image.getWidth());
                    for (String file : Arrays.asList(CageKymographTimeline.FILENAME, CageKymographStripLayoutCsv.FILENAME))
                        if (!sha256(bin.resolve(file)).equals(provenance.get("artifact:" + bin.resolve(file).toAbsolutePath())))
                            throw new IOException("Kymograph layout or clock changed while loading: " + file);
                    KymoDepositEvidence.CagePixels pixels = new KymoDepositEvidence.CagePixels(image);
                    for (CageKymographSpotBands band : bands) if (band.spot != null && !band.geometryMissing) {
                        SpotMethodResult evidence = KymoDepositEvidence.measure(pixels, band, seconds, hash);
                        String name = band.spot.getName();
                        primary.get(name).put(KYMO, withMetadata(evidence, provenance));
                        int top = Math.max(0, band.y0);
                        int bottom = Math.min(image.getHeight(), band.y1Exclusive);
                        strips.put(name, new Strip(path, new Rectangle(0, top, image.getWidth(), bottom - top), hash, seconds));
                    }
                }
            }
        }
        List<Input> inputs = new ArrayList<>();
        for (Spot spot : spots.getSpotList()) {
            Cage cage = haveCages ? cages.getCageFromID(spot.getProperties().getCageID()) : null;
            inputs.add(new Input(spot, primary.get(spot.getName()), cage == null ? -1 : cage.getProperties().getCageNFlies()));
        }
        return new Loaded(inputs, strips, warnings, requested);
    }
    private static SpotMethodResult withMetadata(SpotMethodResult r, Map<String, String> metadata) {
        Map<String, String> parameters = new LinkedHashMap<>(r.getParameters()); if (metadata != null) parameters.putAll(metadata);
        return new SpotMethodResult(r.getMethod(), r.getTimesSeconds(), r.getFlyEvidence(), r.getFlyEvidenceUnit(), parameters, r.getQuantities().values());
    }
    static double[] columnTimes(Path bin, int width) throws IOException {
        // Never silently substitute a nominal minute grid for the recorded source-camera clock.
        Path file = bin.resolve(CageKymographTimeline.FILENAME);
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (NoSuchFileException e) {
            throw new IOException(timestampError(file, "Missing kymograph column timestamps."), e);
        } catch (IOException e) {
            throw new IOException("Cannot read kymograph column timestamps.\n" + file + "\n" + e.getMessage(), e);
        }
        if (lines.isEmpty() || !lines.get(0).equals("column;elapsed_ms"))
            throw new IOException(timestampError(file, "Invalid kymograph timestamp header."));
        if (lines.size() != width + 1)
            throw new IOException(timestampError(file, "Expected " + width + " kymograph timestamps but found " + (lines.size() - 1) + "."));
        double[] times = new double[width];
        for (int i = 0; i < width; i++) {
            String[] fields = lines.get(i + 1).split(";");
            try {
                if (fields.length != 2 || Integer.parseInt(fields[0]) != i)
                    throw new IOException(timestampError(file, "Invalid kymograph column index on line " + (i + 2) + "."));
                times[i] = Long.parseLong(fields[1]) / 1000.0;
            } catch (NumberFormatException e) {
                throw new IOException(timestampError(file, "Invalid number on line " + (i + 2) + "."), e);
            }
            if (times[i] < 0 || i > 0 && times[i] <= times[i - 1])
                throw new IOException(timestampError(file, "Kymograph timestamps must be nonnegative and strictly increasing. Check line " + (i + 2) + "."));
        }
        return times;
    }
    private static String timestampError(Path file, String reason) {
        return reason + "\n" + file.toAbsolutePath()
                + "\n\nRun Build kymographs for this experiment and bin, then calculate again."
                + "\nTo use the image filter alone, select only Image filter - filtered signal in both lists.";
    }
    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (java.io.InputStream in = Files.newInputStream(path)) { byte[] buffer = new byte[65536]; int n; while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n); }
            StringBuilder out = new StringBuilder(); for (byte b : digest.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 255)); return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
