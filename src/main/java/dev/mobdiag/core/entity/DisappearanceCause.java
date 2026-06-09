package dev.mobdiag.core.entity;

/**
 * Probable reason an entity stopped being visible to the client. The client can
 * rarely be certain (the server only sends a generic "destroy" most of the
 * time), so every classification carries a confidence and an explanation — in
 * keeping with the project's "facts vs interpretation" principle.
 */
public enum DisappearanceCause {
    /** Died inside (or while last inside) a kill-chamber region. Pipeline success. */
    KILLED,
    /** Died/health reached zero, but not inside a kill chamber. */
    DIED_ELSEWHERE,
    /** Likely natural despawn (far, alive, hostile, sufficiently old). */
    DESPAWNED,
    /** Likely left the client's tracking range / chunk unloaded. */
    UNTRACKED,
    /** Could not be attributed with reasonable confidence. */
    UNKNOWN;

    public String displayName() {
        return switch (this) {
            case KILLED -> "Killed (chamber)";
            case DIED_ELSEWHERE -> "Died (elsewhere)";
            case DESPAWNED -> "Despawned";
            case UNTRACKED -> "Untracked/unloaded";
            case UNKNOWN -> "Unknown";
        };
    }
}
