package dev.mobdiag.core;

/**
 * Distance-from-player buckets used to profile where mobs actually are relative
 * to an AFK point. The breakpoints (24/32/48/64/96/128) are chosen to surface
 * the vanilla-relevant thresholds: the ~24-block "no-spawn" sphere around the
 * player, the 32-block immediate-despawn radius for hostiles, the 44/54 random
 * despawn band, and the typical 128-block / configurable tracking edge.
 *
 * <p>This directly supports diagnosing AFK position, despawn range and tracking
 * range (project sections "Radius Buckets" and "Lifecycle Tracking").</p>
 */
public enum RadiusBucket {
    R0_24(0, 24, "0-24"),
    R24_32(24, 32, "24-32"),
    R32_48(32, 48, "32-48"),
    R48_64(48, 64, "48-64"),
    R64_96(64, 96, "64-96"),
    R96_128(96, 128, "96-128"),
    R128_PLUS(128, Double.POSITIVE_INFINITY, "128+");

    private final double minInclusive;
    private final double maxExclusive;
    private final String label;

    RadiusBucket(double minInclusive, double maxExclusive, String label) {
        this.minInclusive = minInclusive;
        this.maxExclusive = maxExclusive;
        this.label = label;
    }

    public String label() {
        return label;
    }

    public double minInclusive() {
        return minInclusive;
    }

    public double maxExclusive() {
        return maxExclusive;
    }

    /** Classify a (non-negative) distance into its bucket. */
    public static RadiusBucket forDistance(double distance) {
        for (RadiusBucket b : values()) {
            if (distance >= b.minInclusive && distance < b.maxExclusive) {
                return b;
            }
        }
        return R128_PLUS;
    }
}
