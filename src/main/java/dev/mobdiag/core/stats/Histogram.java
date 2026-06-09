package dev.mobdiag.core.stats;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * Sparse, dynamically-growing histogram over non-negative values with a fixed
 * bin width. Used for lifetime distributions, burst-size distributions and
 * empty-gap distributions. Sparse storage keeps memory bounded even when the
 * value range is large.
 */
public final class Histogram {

    public record Bin(double start, double end, long count) {
    }

    private final double binWidth;
    private final TreeMap<Integer, Long> bins = new TreeMap<>();
    private long total;

    public Histogram(double binWidth) {
        if (binWidth <= 0) {
            throw new IllegalArgumentException("binWidth must be > 0");
        }
        this.binWidth = binWidth;
    }

    public void add(double value) {
        int index = (int) Math.floor(value / binWidth);
        bins.merge(index, 1L, Long::sum);
        total++;
    }

    public long total() {
        return total;
    }

    public double binWidth() {
        return binWidth;
    }

    public boolean isEmpty() {
        return total == 0;
    }

    /** Ordered, contiguous bins from the lowest to the highest populated index. */
    public List<Bin> bins() {
        List<Bin> out = new ArrayList<>();
        if (bins.isEmpty()) {
            return out;
        }
        int lo = bins.firstKey();
        int hi = bins.lastKey();
        for (int i = lo; i <= hi; i++) {
            long c = bins.getOrDefault(i, 0L);
            out.add(new Bin(i * binWidth, (i + 1) * binWidth, c));
        }
        return out;
    }

    /** The bin start with the highest count (the distribution's mode bin). */
    public double modeBinStart() {
        int bestIndex = 0;
        long bestCount = -1;
        for (var e : bins.entrySet()) {
            if (e.getValue() > bestCount) {
                bestCount = e.getValue();
                bestIndex = e.getKey();
            }
        }
        return bestIndex * binWidth;
    }
}
