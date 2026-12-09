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
import plugins.fmp.multitools.experiment.cage.Cage;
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

    public static Loaded load(Experiment exp, Path results, Path bin, List<Source> requested) throws IOException {
        Path descriptions = results.resolve("SpotsDescription.csv"); String descriptionsHash = sha256(descriptions);
        Spots spots = new Spots(); spots.getPersistence().loadDescriptions(spots, results.toString());
        if (!spots.hasLoadedDescriptions()) throw new IOException("Spot descriptions are unavailable");
        SpotConsumptionEventsCsv.load(spots, results.resolve("SpotsDescription.csv"));
        if (!descriptionsHash.equals(sha256(descriptions))) throw new IOException("Spot descriptions changed while loading");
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
                    Cage cage = KymocageCageResolver.resolveCageFromKymographPath(path.toString(), exp.getCages());
                    if (cage == null) { warnings.add("Cannot associate " + path.getFileName() + " with a cage"); continue; }
                    String hash = sha256(path);
                    IcyBufferedImage image = new SequenceLoaderService().imageIORead(path.toString());
                    if (image == null) { warnings.add("Cannot read " + path.getFileName()); continue; }
                    if (!hash.equals(sha256(path))) throw new IOException("Kymograph changed while loading: " + path);
                    String base = path.getFileName().toString().replaceFirst("\\.tiff?$", "");
                    Map<String, String> provenance = new TreeMap<>(); provenance.put("artifact:" + path.toAbsolutePath(), hash);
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
        for (Spot spot : spots.getSpotList()) inputs.add(new Input(spot, primary.get(spot.getName())));
        return new Loaded(inputs, strips, warnings, requested);
    }
    private static SpotMethodResult withMetadata(SpotMethodResult r, Map<String, String> metadata) {
        Map<String, String> parameters = new LinkedHashMap<>(r.getParameters()); if (metadata != null) parameters.putAll(metadata);
        return new SpotMethodResult(r.getMethod(), r.getTimesSeconds(), r.getFlyEvidence(), r.getFlyEvidenceUnit(), parameters, r.getQuantities().values());
    }
    private static double[] columnTimes(Path bin, int width) throws IOException {
        // Never silently substitute a nominal minute grid for the recorded source-camera clock.
        List<String> lines = Files.readAllLines(bin.resolve(CageKymographTimeline.FILENAME));
        if (lines.size() != width + 1 || !lines.get(0).equals("column;elapsed_ms")) throw new IOException("Kymograph column clock does not match image width");
        double[] times = new double[width];
        for (int i = 0; i < width; i++) {
            String[] fields = lines.get(i + 1).split(";");
            if (fields.length != 2 || Integer.parseInt(fields[0]) != i) throw new IOException("Invalid kymograph column clock");
            times[i] = Long.parseLong(fields[1]) / 1000.0;
            if (times[i] < 0 || i > 0 && times[i] <= times[i - 1]) throw new IOException("Kymograph clock is not increasing");
        }
        return times;
    }
    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (java.io.InputStream in = Files.newInputStream(path)) { byte[] buffer = new byte[65536]; int n; while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n); }
            StringBuilder out = new StringBuilder(); for (byte b : digest.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 255)); return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
