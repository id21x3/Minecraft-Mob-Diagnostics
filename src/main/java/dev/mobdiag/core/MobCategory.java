package dev.mobdiag.core;

/**
 * Broad behavioural grouping of mobs, derived from the entity's vanilla spawn
 * group. Kept Minecraft-independent: the Fabric layer passes the spawn group's
 * string name and we map it here, so the same categories survive serialization
 * and can be reasoned about offline.
 *
 * <p>The mapping mirrors how the mob-cap is partitioned in vanilla: hostile mobs
 * share the "monster" cap, which is the cap most farms care about.</p>
 */
public enum MobCategory {
    HOSTILE("Hostile"),
    PASSIVE("Passive"),
    WATER("Water"),
    AMBIENT("Ambient"),
    MISC("Misc"),
    OTHER("Other");

    private final String displayName;

    MobCategory(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /**
     * Maps a vanilla {@code SpawnGroup} enum constant name to a broad category.
     * Unknown / future spawn groups fall through to {@link #OTHER}.
     */
    public static MobCategory fromSpawnGroupName(String spawnGroupName) {
        if (spawnGroupName == null) {
            return OTHER;
        }
        return switch (spawnGroupName.toUpperCase()) {
            case "MONSTER" -> HOSTILE;
            case "CREATURE" -> PASSIVE;
            case "AMBIENT" -> AMBIENT;
            case "WATER_CREATURE", "WATER_AMBIENT", "UNDERGROUND_WATER_CREATURE", "AXOLOTLS" -> WATER;
            case "MISC" -> MISC;
            default -> OTHER;
        };
    }

    /** Whether this category counts against the vanilla hostile (monster) mob-cap. */
    public boolean isHostileCap() {
        return this == HOSTILE;
    }
}
