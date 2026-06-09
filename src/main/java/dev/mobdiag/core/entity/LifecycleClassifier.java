package dev.mobdiag.core.entity;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.region.RegionCategory;

/**
 * Assigns a probable {@link DisappearanceCause} to a removed entity from purely
 * client-observable signals, each with a confidence and a plain-language reason.
 *
 * <p>The client almost never learns the true cause: the server usually sends a
 * generic "destroy" (surfacing as {@code DISCARDED}) whether the mob died, left
 * tracking range, or despawned. So this is explicitly heuristic — it produces a
 * hypothesis, never a fact, consistent with the project's separation of
 * observation from interpretation.</p>
 *
 * <p>Signals used: terminal health / "was dying" state, the last region the mob
 * occupied, distance to the player at last sighting, lifetime, mob category, and
 * the client-side removal reason when it is informative.</p>
 */
public final class LifecycleClassifier {

    public record Result(DisappearanceCause cause, double confidence, String reason) {
    }

    private LifecycleClassifier() {
    }

    /**
     * @param te                 the finished lifecycle
     * @param removalReasonName  client-side {@code Entity.RemovalReason} name, or null
     * @param trackingEdgeBlocks estimated tracking-range edge (≈ render distance × 16)
     */
    public static Result classify(TrackedEntity te, String removalReasonName, double trackingEdgeBlocks) {
        boolean living = !Double.isNaN(te.lastHealth());
        boolean diedByHealth = living && (te.wasDying() || te.lastHealth() <= 0.0);
        double dist = te.lastDistance();
        RegionCategory lastZone = te.lastRegionCategory();
        boolean inKillChamber = lastZone == RegionCategory.KILL_CHAMBER;

        // 1) Definite death (health bottomed out / death state observed).
        if (diedByHealth || "KILLED".equals(removalReasonName)) {
            if (inKillChamber) {
                return new Result(DisappearanceCause.KILLED, 0.95,
                        "Health reached zero while inside a kill-chamber region.");
            }
            if (te.reachedKillChamber()) {
                return new Result(DisappearanceCause.KILLED, 0.7,
                        "Died after passing through a kill-chamber region.");
            }
            return new Result(DisappearanceCause.DIED_ELSEWHERE, 0.85,
                    "Health reached zero outside any kill-chamber region.");
        }

        // 2) Explicit unload / dimension change from the client removal reason.
        if (removalReasonName != null) {
            switch (removalReasonName) {
                case "UNLOADED_TO_CHUNK", "UNLOADED_WITH_PLAYER", "CHANGED_DIMENSION" ->
                        {
                            return new Result(DisappearanceCause.UNTRACKED, 0.85,
                                    "Client removal reason was " + removalReasonName + ".");
                        }
                default -> {
                    // DISCARDED is the catch-all the server sends for most removals; fall through.
                }
            }
        }

        // 3) Alive at last sighting — distinguish leaving tracking range vs despawn.
        double edge = trackingEdgeBlocks > 0 ? trackingEdgeBlocks : 128.0;
        if (dist >= edge - 8.0) {
            return new Result(DisappearanceCause.UNTRACKED, 0.7,
                    String.format("Last seen ~%.0f blocks away, near the tracking edge (~%.0f).", dist, edge));
        }

        // Hostiles past 128 blocks despawn instantly; 32-128 blocks despawn over time.
        if (te.category() == MobCategory.HOSTILE) {
            if (dist > 128.0) {
                return new Result(DisappearanceCause.DESPAWNED, 0.7,
                        "Hostile last seen beyond 128 blocks (instant-despawn range).");
            }
            if (dist > 32.0 && te.lifetimeSeconds() > 20.0) {
                return new Result(DisappearanceCause.DESPAWNED, 0.5,
                        "Hostile beyond 32 blocks and alive long enough for a random despawn.");
            }
        }

        if (inKillChamber || te.reachedKillChamber()) {
            // Vanished while in/after the kill chamber with no death seen — the death
            // animation can be culled or the mob killed between samples.
            return new Result(DisappearanceCause.KILLED, 0.5,
                    "Vanished in/after the kill chamber; death likely occurred between samples.");
        }

        if (dist > 64.0) {
            return new Result(DisappearanceCause.DESPAWNED, 0.35,
                    "Alive and distant when it vanished; despawn more likely than a kill.");
        }

        return new Result(DisappearanceCause.UNKNOWN, 0.3,
                "Vanished while close and alive — ambiguous (instant kill, teleport, or quick untrack).");
    }
}
