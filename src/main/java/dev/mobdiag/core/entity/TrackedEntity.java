package dev.mobdiag.core.entity;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.geo.Vec3;
import dev.mobdiag.core.region.RegionCategory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The full observed lifecycle of a single entity, from first-seen to
 * last-seen. Accumulated across sampled ticks; finalized with a probable
 * {@link DisappearanceCause} when the entity is removed from the client world.
 */
public final class TrackedEntity {

    /** Maximum number of trajectory samples retained per entity (bounded memory). */
    public static final int MAX_PATH_SAMPLES = 64;

    private final int entityId;
    private final String uuid;
    private final String typeId;
    private final MobCategory category;
    private final String dimension;

    private final long firstSeenTick;
    private final long firstSeenMs;
    private final Vec3 firstPos;

    private long lastSeenTick;
    private long lastSeenMs;
    private Vec3 lastPos;

    private double firstDistance;
    private double lastDistance;
    private double minDistance = Double.POSITIVE_INFINITY;
    private double maxDistance = Double.NEGATIVE_INFINITY;

    private int observedTicks;

    private double lastHealth = Double.NaN;
    private double minHealth = Double.POSITIVE_INFINITY;
    private double maxHealth = Double.NaN;
    private boolean wasDying;

    // Movement.
    private double maxSpeed;
    private double totalPathLength;
    private Vec3 speedRefPos;
    private long speedRefTick;

    private final Set<String> regionsVisited = new LinkedHashSet<>();
    private final EnumSet<RegionCategory> categoriesVisited = EnumSet.noneOf(RegionCategory.class);
    private boolean enteredKillChamber;
    private RegionCategory lastRegionCategory;

    private final boolean trackPath;
    private final Deque<Vec3> path = new ArrayDeque<>();

    /** Regions occupied as of the most recent tick (for enter/exit diffing). */
    private Set<String> currentRegions = Set.of();

    private boolean finalized;
    private DisappearanceCause cause = DisappearanceCause.UNKNOWN;
    private double causeConfidence;
    private String causeReason = "";

    public TrackedEntity(EntitySnapshot first, boolean trackPath) {
        this.entityId = first.entityId();
        this.uuid = first.uuid();
        this.typeId = first.typeId();
        this.category = first.category();
        this.dimension = first.dimension();
        this.firstSeenTick = first.sessionTick();
        this.firstSeenMs = first.timeMs();
        this.firstPos = first.pos();
        this.firstDistance = first.distanceToPlayer();
        this.trackPath = trackPath;
        this.speedRefPos = first.pos();
        this.speedRefTick = first.sessionTick();
        update(first);
    }

    public void update(EntitySnapshot s) {
        this.lastSeenTick = s.sessionTick();
        this.lastSeenMs = s.timeMs();
        this.lastDistance = s.distanceToPlayer();
        this.minDistance = Math.min(minDistance, s.distanceToPlayer());
        this.maxDistance = Math.max(maxDistance, s.distanceToPlayer());
        this.observedTicks++;

        if (s.isLiving()) {
            this.lastHealth = s.health();
            this.maxHealth = s.maxHealth();
            this.minHealth = Math.min(minHealth, s.health());
            if (s.dead() || s.health() <= 0.0) {
                this.wasDying = true;
            }
        }

        // Movement: accumulate path length and peak speed between samples.
        if (lastPos != null) {
            double step = lastPos.distanceTo(s.pos());
            totalPathLength += step;
            long dt = Math.max(1, s.sessionTick() - speedRefTick);
            // Recompute peak speed over a small reference interval to smooth jitter.
            double refStep = speedRefPos.distanceTo(s.pos());
            double speed = refStep / dt;
            maxSpeed = Math.max(maxSpeed, speed);
            if (dt >= 4) {
                speedRefPos = s.pos();
                speedRefTick = s.sessionTick();
            }
        }
        this.lastPos = s.pos();

        if (trackPath) {
            path.addLast(s.pos());
            while (path.size() > MAX_PATH_SAMPLES) {
                path.pollFirst();
            }
        }
    }

    /** Record that this entity was observed inside a region during a tick. */
    public void enterRegion(String regionName, RegionCategory regionCategory) {
        regionsVisited.add(regionName);
        categoriesVisited.add(regionCategory);
        lastRegionCategory = regionCategory;
        if (regionCategory == RegionCategory.KILL_CHAMBER) {
            enteredKillChamber = true;
        }
    }

    /** Mark this lifecycle complete with a classified cause. */
    public void finalizeLifecycle(DisappearanceCause cause, double confidence, String reason) {
        this.finalized = true;
        this.cause = cause;
        this.causeConfidence = confidence;
        this.causeReason = reason;
    }

    // ---- Derived metrics ---------------------------------------------------

    public long lifetimeTicks() {
        return Math.max(0, lastSeenTick - firstSeenTick);
    }

    public double lifetimeSeconds() {
        return Math.max(0, (lastSeenMs - firstSeenMs) / 1000.0);
    }

    public double averageSpeed() {
        long ticks = lifetimeTicks();
        return ticks == 0 ? 0 : totalPathLength / ticks;
    }

    public boolean reachedKillChamber() {
        return enteredKillChamber;
    }

    // ---- Accessors ---------------------------------------------------------

    public int entityId() { return entityId; }
    public String uuid() { return uuid; }
    public String typeId() { return typeId; }
    public MobCategory category() { return category; }
    public String dimension() { return dimension; }
    public long firstSeenTick() { return firstSeenTick; }
    public long firstSeenMs() { return firstSeenMs; }
    public Vec3 firstPos() { return firstPos; }
    public long lastSeenTick() { return lastSeenTick; }
    public long lastSeenMs() { return lastSeenMs; }
    public Vec3 lastPos() { return lastPos; }
    public double firstDistance() { return firstDistance; }
    public double lastDistance() { return lastDistance; }
    public double minDistance() { return minDistance == Double.POSITIVE_INFINITY ? 0 : minDistance; }
    public double maxDistance() { return maxDistance == Double.NEGATIVE_INFINITY ? 0 : maxDistance; }
    public int observedTicks() { return observedTicks; }
    public double lastHealth() { return lastHealth; }
    public double minHealth() { return minHealth == Double.POSITIVE_INFINITY ? Double.NaN : minHealth; }
    public double maxHealth() { return maxHealth; }
    public boolean wasDying() { return wasDying; }
    public double maxSpeed() { return maxSpeed; }
    public double totalPathLength() { return totalPathLength; }
    public Set<String> regionsVisited() { return regionsVisited; }
    public EnumSet<RegionCategory> categoriesVisited() { return categoriesVisited; }
    public RegionCategory lastRegionCategory() { return lastRegionCategory; }
    public Deque<Vec3> path() { return path; }
    public Set<String> currentRegions() { return currentRegions; }
    public void setCurrentRegions(Set<String> currentRegions) { this.currentRegions = currentRegions; }
    public boolean isFinalized() { return finalized; }
    public DisappearanceCause cause() { return cause; }
    public double causeConfidence() { return causeConfidence; }
    public String causeReason() { return causeReason; }
}
