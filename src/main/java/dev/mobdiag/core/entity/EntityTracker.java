package dev.mobdiag.core.entity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Owns the set of currently-tracked entity lifecycles, keyed by the client's
 * network entity id. Creation and finalization are driven by the Fabric
 * collector from entity load/unload events and per-tick scans.
 */
public final class EntityTracker {

    private final Map<Integer, TrackedEntity> tracked = new HashMap<>();
    private final boolean trackPaths;
    private long totalSeen;

    public EntityTracker(boolean trackPaths) {
        this.trackPaths = trackPaths;
    }

    public TrackedEntity get(int entityId) {
        return tracked.get(entityId);
    }

    public boolean contains(int entityId) {
        return tracked.containsKey(entityId);
    }

    /** Create a tracked lifecycle for a newly observed entity. */
    public TrackedEntity create(EntitySnapshot first) {
        TrackedEntity te = new TrackedEntity(first, trackPaths);
        tracked.put(first.entityId(), te);
        totalSeen++;
        return te;
    }

    /** Remove and return a lifecycle, or null if it was not tracked. */
    public TrackedEntity remove(int entityId) {
        return tracked.remove(entityId);
    }

    public Collection<TrackedEntity> all() {
        return tracked.values();
    }

    public int liveCount() {
        return tracked.size();
    }

    public long totalSeen() {
        return totalSeen;
    }

    public void clear() {
        tracked.clear();
        totalSeen = 0;
    }
}
