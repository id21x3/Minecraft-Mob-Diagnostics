package dev.mobdiag.core.entity;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.geo.Vec3;

/**
 * An immutable observation of one entity at one sampled tick, produced by the
 * Fabric collector at the edge and consumed by the core aggregator / lifecycle
 * tracker. Carries only client-observable data.
 *
 * @param health    current health, or {@code Double.NaN} for non-living entities
 * @param maxHealth max health, or {@code Double.NaN} for non-living entities
 * @param dead      whether the entity is in its death state (health 0 / dying)
 */
public record EntitySnapshot(
        int entityId,
        String uuid,
        String typeId,
        MobCategory category,
        Vec3 pos,
        String dimension,
        double distanceToPlayer,
        double health,
        double maxHealth,
        boolean dead,
        long sessionTick,
        long timeMs) {

    public boolean isLiving() {
        return !Double.isNaN(health);
    }
}
