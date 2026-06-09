package dev.mobdiag.core.stats;

/**
 * Online accumulator (Welford's algorithm) for streams where retaining every
 * sample would be wasteful — e.g. per-tick chunk occupancy or per-region
 * occupancy across a long session. Tracks count, mean, variance, min and max.
 */
public final class RunningStats {

    private long count;
    private double mean;
    private double m2;
    private double min = Double.POSITIVE_INFINITY;
    private double max = Double.NEGATIVE_INFINITY;
    private double last;

    public void add(double value) {
        count++;
        double delta = value - mean;
        mean += delta / count;
        m2 += delta * (value - mean);
        min = Math.min(min, value);
        max = Math.max(max, value);
        last = value;
    }

    public long count() {
        return count;
    }

    public double mean() {
        return count == 0 ? 0 : mean;
    }

    public double variance() {
        return count < 2 ? 0 : m2 / (count - 1);
    }

    public double stdDev() {
        return Math.sqrt(variance());
    }

    public double min() {
        return count == 0 ? 0 : min;
    }

    public double max() {
        return count == 0 ? 0 : max;
    }

    public double last() {
        return last;
    }
}
