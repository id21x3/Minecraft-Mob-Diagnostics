package dev.mobdiag.core.stats;

import java.util.ArrayDeque;

/**
 * Counts timestamped events inside a trailing time window and exposes a smoothed
 * per-minute rate. Drives the live HUD's "arrivals/min" and "removals/min" while
 * the session's authoritative overall rate is computed separately from totals.
 */
public final class SlidingWindowRate {

    private final long windowMs;
    private final ArrayDeque<Long> timestamps = new ArrayDeque<>();

    public SlidingWindowRate(long windowMs) {
        this.windowMs = windowMs;
    }

    public void mark(long nowMs) {
        timestamps.addLast(nowMs);
        prune(nowMs);
    }

    public void prune(long nowMs) {
        long cutoff = nowMs - windowMs;
        while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
            timestamps.pollFirst();
        }
    }

    public int countInWindow(long nowMs) {
        prune(nowMs);
        return timestamps.size();
    }

    /**
     * Per-minute rate over the window. Before the window has filled (early in a
     * session) the divisor is the elapsed time so the figure isn't artificially
     * depressed.
     *
     * @param sessionStartMs when measurement began, to scale the early window
     */
    public double ratePerMinute(long nowMs, long sessionStartMs) {
        prune(nowMs);
        long elapsed = Math.max(1, Math.min(windowMs, nowMs - sessionStartMs));
        return timestamps.size() * 60000.0 / elapsed;
    }
}
