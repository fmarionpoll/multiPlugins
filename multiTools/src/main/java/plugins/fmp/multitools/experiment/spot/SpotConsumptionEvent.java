package plugins.fmp.multitools.experiment.spot;

import java.util.Objects;

/** User observation on the original camera clock, shared by all measurement methods. */
public final class SpotConsumptionEvent {
    public final int firstImage;
    public final String imageName, comment;
    public final double timeSeconds;
    public final boolean acceptEarlierUnknown;

    /** firstImage is the zero-based camera viewer T index, never a measurement sample number. */
    public SpotConsumptionEvent(int firstImage, String imageName, double timeSeconds,
            boolean acceptEarlierUnknown, String comment) {
        if (firstImage < 0 || !Double.isFinite(timeSeconds) || timeSeconds < 0)
            throw new IllegalArgumentException("A full-consumption observation needs a camera image and elapsed time");
        this.firstImage = firstImage;
        this.imageName = Objects.requireNonNull(imageName);
        this.timeSeconds = timeSeconds;
        this.acceptEarlierUnknown = acceptEarlierUnknown;
        this.comment = Objects.requireNonNull(comment);
    }

    public boolean applies(double time) { return time >= timeSeconds; }
    public String describe() {
        return "User identified full consumption from camera T=" + firstImage + " (" + timeSeconds
                + " s); earlier unavailable fractions " + (acceptEarlierUnknown ? "accepted as unknown" : "still require review");
    }
    @Override public boolean equals(Object other) {
        if (!(other instanceof SpotConsumptionEvent)) return false;
        SpotConsumptionEvent e = (SpotConsumptionEvent) other;
        return firstImage == e.firstImage && Double.compare(timeSeconds, e.timeSeconds) == 0
                && acceptEarlierUnknown == e.acceptEarlierUnknown && imageName.equals(e.imageName) && comment.equals(e.comment);
    }
    @Override public int hashCode() { return Objects.hash(firstImage, imageName, timeSeconds, acceptEarlierUnknown, comment); }
}
