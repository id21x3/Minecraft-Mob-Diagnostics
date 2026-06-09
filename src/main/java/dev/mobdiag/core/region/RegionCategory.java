package dev.mobdiag.core.region;

/**
 * Functional role of a user-defined region inside a farm. These categories let
 * the analyzer reason about the mob pipeline: where mobs spawn, how they travel,
 * where they are killed and where they get stuck.
 */
public enum RegionCategory {
    /** Where mobs are expected to spawn (e.g. spawning platforms). */
    SPAWN_PLATFORM("Spawn platform"),
    /** Transport / pathing area between spawn and kill. */
    PATHING("Pathing"),
    /** Drop chute / water stream funnelling mobs downward. */
    CHUTE("Chute"),
    /** Where mobs are killed. Reaching this region counts as an "arrival". */
    KILL_CHAMBER("Kill chamber"),
    /** Item collection / storage area (not part of the mob pipeline). */
    STORAGE("Storage"),
    /** Explicitly ignored area (mobs here are excluded from pipeline stats). */
    IGNORED("Ignored"),
    /** Scratch region for ad-hoc experiments. */
    TEST("Test");

    private final String displayName;

    RegionCategory(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static RegionCategory fromString(String s) {
        if (s == null) {
            return TEST;
        }
        String norm = s.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        for (RegionCategory c : values()) {
            if (c.name().equals(norm)) {
                return c;
            }
        }
        // Convenience aliases.
        return switch (norm) {
            case "SPAWN", "PLATFORM", "PLATFORMS" -> SPAWN_PLATFORM;
            case "PATH", "TRANSPORT" -> PATHING;
            case "KILL", "KILLCHAMBER", "CHAMBER" -> KILL_CHAMBER;
            case "COLLECTION" -> STORAGE;
            default -> TEST;
        };
    }
}
