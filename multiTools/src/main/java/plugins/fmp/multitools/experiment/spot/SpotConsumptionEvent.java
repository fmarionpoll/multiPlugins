package plugins.fmp.multitools.experiment.spot;

import java.util.Objects;

/** User observation on the original camera clock, shared by all measurement methods. */
public final class SpotConsumptionEvent {
    public enum Kind { FULLY_CONSUMED_FROM, NO_CONSUMPTION, FULLY_CONSUMED_STEP }
    public final Kind kind;
    public final int firstImage;
    /** -1 means the end of the recording. Endpoints of a bounded interval are inclusive. */
    public final int lastImage;
    public final String imageName, comment;
    public final double timeSeconds;
    public final double lastTimeSeconds;
    public final boolean acceptEarlierUnknown;

    /** firstImage is the zero-based camera viewer T index, never a measurement sample number. */
    public SpotConsumptionEvent(int firstImage, String imageName, double timeSeconds,
            boolean acceptEarlierUnknown, String comment) {
        this(Kind.FULLY_CONSUMED_FROM, firstImage, imageName, timeSeconds, -1, Double.POSITIVE_INFINITY, acceptEarlierUnknown, comment);
    }

    public SpotConsumptionEvent(Kind kind, int firstImage, String imageName, double timeSeconds,
            int lastImage, double lastTimeSeconds, boolean acceptEarlierUnknown, String comment) {
        if (firstImage < 0 || !Double.isFinite(timeSeconds) || timeSeconds < 0)
            throw new IllegalArgumentException("A full-consumption observation needs a camera image and elapsed time");
        this.firstImage = firstImage;
        this.kind = Objects.requireNonNull(kind);
        if (lastImage == -1 ? lastTimeSeconds != Double.POSITIVE_INFINITY
                : lastImage < firstImage || !Double.isFinite(lastTimeSeconds) || lastTimeSeconds < timeSeconds)
            throw new IllegalArgumentException("The last camera image must follow the first image");
        if (kind != Kind.NO_CONSUMPTION && lastImage != -1) throw new IllegalArgumentException("Full consumption continues to the recording's end");
        if (kind == Kind.FULLY_CONSUMED_STEP && acceptEarlierUnknown)
            throw new IllegalArgumentException("A consumption step assigns earlier fractions rather than leaving them unknown");
        if (kind == Kind.NO_CONSUMPTION && (acceptEarlierUnknown || lastImage == -1 && (firstImage != 0 || timeSeconds != 0)))
            throw new IllegalArgumentException("No consumption requires the whole recording or a bounded interval");
        this.lastImage = lastImage; this.lastTimeSeconds = lastTimeSeconds;
        this.imageName = Objects.requireNonNull(imageName);
        if (imageName.isEmpty()) throw new IllegalArgumentException("The original camera image name is required");
        this.timeSeconds = timeSeconds;
        this.acceptEarlierUnknown = acceptEarlierUnknown;
        this.comment = Objects.requireNonNull(comment);
    }

    public static SpotConsumptionEvent noConsumptionEntireRecording(String comment) {
        return new SpotConsumptionEvent(Kind.NO_CONSUMPTION, 0, "WHOLE_RECORDING", 0, -1, Double.POSITIVE_INFINITY, false, comment);
    }
    public boolean entireRecording() { return kind == Kind.NO_CONSUMPTION && firstImage == 0 && timeSeconds == 0 && lastImage == -1; }
    public boolean coversWholeRecording() { return entireRecording() || kind == Kind.FULLY_CONSUMED_STEP; }
    public double remaining() { return kind == Kind.NO_CONSUMPTION ? 1 : 0; }
    public double remaining(double time) { return kind == Kind.FULLY_CONSUMED_STEP && time < timeSeconds ? 1 : remaining(); }
    public boolean applies(double time) { return Double.isFinite(time) && time >= 0 && (kind == Kind.FULLY_CONSUMED_STEP || time >= timeSeconds && time <= lastTimeSeconds); }
    public String describe() {
        if (kind == Kind.FULLY_CONSUMED_STEP) return "User assigned consumption step at camera T=" + firstImage + " (" + timeSeconds
                + " s); consumed = 0 before, 1 from this image onward";
        if (kind == Kind.NO_CONSUMPTION) return "No consumption observed — verified by user; "
                + (entireRecording() ? "whole recording" : "camera T=" + firstImage + "–" + lastImage + " (" + timeSeconds + "–" + lastTimeSeconds + " s)")
                + "; consumed = 0, remaining = 1";
        return "User identified full consumption from camera T=" + firstImage + " (" + timeSeconds
                + " s); " + (firstImage == 0 ? "no earlier recorded images"
                        : "earlier unavailable fractions " + (acceptEarlierUnknown ? "accepted as unknown" : "still require review"));
    }
    @Override public boolean equals(Object other) {
        if (!(other instanceof SpotConsumptionEvent)) return false;
        SpotConsumptionEvent e = (SpotConsumptionEvent) other;
        return kind == e.kind && lastImage == e.lastImage && Double.compare(lastTimeSeconds, e.lastTimeSeconds) == 0
                && firstImage == e.firstImage && Double.compare(timeSeconds, e.timeSeconds) == 0
                && acceptEarlierUnknown == e.acceptEarlierUnknown && imageName.equals(e.imageName) && comment.equals(e.comment);
    }
    @Override public int hashCode() { return Objects.hash(kind, firstImage, lastImage, lastTimeSeconds, imageName, timeSeconds, acceptEarlierUnknown, comment); }
}
