package dev.mobdiag.core.hypothesis;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.RadiusBucket;
import dev.mobdiag.core.aggregate.SessionSummaryData;
import dev.mobdiag.core.entity.DisappearanceCause;
import dev.mobdiag.core.region.RegionCategory;
import dev.mobdiag.core.session.SessionMeta;
import dev.mobdiag.core.stats.Stats;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Turns a {@link SessionSummaryData} into ranked, confidence-weighted hypotheses
 * — the project's "scientific diagnosis" layer. Each rule encodes one of the
 * shape-based patterns from the spec (low cap = fast rise to a low flat top;
 * rare spawns = slow rise / long gaps; bad transport = spawns fine but low
 * kill-chamber arrival; sticking = high lifetime + zone accumulation; limiter =
 * unnaturally flat ceiling; tracking issues = mobs leaving the tracked radius).
 *
 * <p>Everything here is interpretation. The numbers it cites are facts; the
 * conclusions are explicitly hypotheses with stated alternatives and limits.</p>
 */
public final class HypothesisEngine {

    private HypothesisEngine() {
    }

    public static DiagnosisResult analyze(SessionSummaryData d, SessionMeta meta) {
        List<Hypothesis> out = new ArrayList<>();
        List<String> recs = new ArrayList<>();
        List<String> limits = standardLimitations();

        boolean hasRegions = !d.regions.isEmpty();
        boolean hasKillChamber = d.regions.stream().anyMatch(r -> r.category == RegionCategory.KILL_CHAMBER);

        // ---- Guard: not enough data to diagnose -----------------------------
        int n = d.hostileSeries.length;
        if (d.observedSeconds < 90 || n < 15 || d.totalArrivals < 8) {
            out.add(new Hypothesis("insufficient-data",
                    "Not enough data for a confident diagnosis", 0.9,
                    "The session is too short or saw too few mobs to distinguish spawn, cap, "
                            + "transport and tracking effects by shape.")
                    .fact(String.format(Locale.ROOT, "Observed %.0f s, %d arrivals, %d series samples.",
                            d.observedSeconds, d.totalArrivals, n))
                    .alternative("Record at least 15–30 minutes while AFK at the farm for stable rates."));
            recs.add("Record a longer session (15–60 min) AFK at the farm to stabilise rates and percentiles.");
            return new DiagnosisResult(out, recs, limits);
        }

        // ---- Derived signals ------------------------------------------------
        double[] hs = d.hostileSeries;
        double peak = d.sessionPeakHostile;
        double mean = Stats.mean(hs);
        double std = Stats.stdDev(hs);
        double cv = mean > 0 ? std / mean : 0;
        double p50 = Stats.percentile(hs, 50);
        double p95 = Stats.percentile(hs, 95);
        double meanTotal = Stats.mean(d.totalSeries);

        double nearPeak = 0;
        if (peak > 0) {
            int c = 0;
            for (double v : hs) {
                if (v >= peak - 1) c++;
            }
            nearPeak = c / (double) n;
        }
        double reachFrac = 1.0;
        if (peak > 0) {
            for (int i = 0; i < n; i++) {
                if (hs[i] >= 0.9 * peak) {
                    reachFrac = i / (double) n;
                    break;
                }
            }
        }

        double arr = d.arrivalsPerMinute;
        double kcArr = d.killChamberArrivalsPerMinute;
        double delivery = arr > 0 ? kcArr / arr : Double.NaN;
        double meanLife = Stats.mean(d.lifetimeSamples);
        double p95Life = Stats.percentile(d.lifetimeSamples, 95);

        double maxGap = 0;
        double gapWeight = 0;
        double gapCount = 0;
        for (SessionSummaryData.HistBin b : d.gapSecondsHistogram) {
            if (b.count() > 0) {
                maxGap = Math.max(maxGap, b.end());
                gapWeight += (b.start() + b.end()) / 2 * b.count();
                gapCount += b.count();
            }
        }
        double meanGap = gapCount > 0 ? gapWeight / gapCount : 0;

        double meanBurst = 0;
        double burstWeight = 0;
        double burstCount = 0;
        for (SessionSummaryData.HistBin b : d.burstSizeHistogram) {
            if (b.count() > 0) {
                burstWeight += (b.start() + b.end()) / 2 * b.count();
                burstCount += b.count();
            }
        }
        if (burstCount > 0) meanBurst = burstWeight / burstCount;

        long totRem = Math.max(1, d.totalRemovals);
        double untrackedFrac = d.disappearanceCauses.getOrDefault(DisappearanceCause.UNTRACKED, 0) / (double) totRem;
        double despawnFrac = d.disappearanceCauses.getOrDefault(DisappearanceCause.DESPAWNED, 0) / (double) totRem;
        double farFrac = meanTotal > 0
                ? (d.avgByRadius.getOrDefault(RadiusBucket.R96_128, 0.0)
                + d.avgByRadius.getOrDefault(RadiusBucket.R128_PLUS, 0.0)) / meanTotal
                : 0;

        boolean hardLimiter = nearPeak >= 0.7 && cv < 0.12 && peak >= 1;
        boolean plateaued = nearPeak >= 0.4 && cv < 0.30 && reachFrac < 0.35;

        // ---- Rule: hard, suspiciously flat ceiling --------------------------
        if (hardLimiter) {
            double conf = clamp(0.5 + nearPeak * 0.3 + (0.12 - cv), 0.5, 0.85);
            out.add(new Hypothesis("plugin-limiter",
                    "Unnaturally flat ceiling — possible plugin/limiter-style cap", conf,
                    "The live hostile count pins to a single value and almost never deviates. "
                            + "A natural mob-cap usually oscillates as mobs despawn and respawn; a near-zero "
                            + "variance flat line is more typical of an entity limiter.")
                    .fact(String.format(Locale.ROOT, "Peak hostile %.0f; %.0f%% of samples sat within 1 of the peak.",
                            peak, nearPeak * 100))
                    .fact(String.format(Locale.ROOT, "Coefficient of variation %.3f (very low).", cv))
                    .alternative("A genuine monster cap with rare despawns can also look flat — confirm against a local vanilla baseline."));
            recs.add("Run the same farm locally on vanilla defaults: if the local ceiling fluctuates but the server's stays pinned, a limiter is likely.");
        } else if (plateaued) {
            double conf = clamp(0.45 + nearPeak * 0.4 - cv * 0.3, 0.35, 0.8);
            out.add(new Hypothesis("effective-cap",
                    String.format(Locale.ROOT, "Effective hostile ceiling around %.0f", peak), conf,
                    "The live hostile count rises quickly and then holds near a stable maximum — the "
                            + "classic signature of a cap-limited system (vanilla monster cap or a configured equivalent).")
                    .fact(String.format(Locale.ROOT, "Reached 90%% of peak in the first %.0f%% of the session.", reachFrac * 100))
                    .fact(String.format(Locale.ROOT, "Peak %.0f, median %.0f, p95 %.0f, mean %.1f.", peak, p50, p95, mean))
                    .alternative("If the rise had been slow or gappy, a spawn-rate limit would explain it better — it was not."));
            recs.add("To test whether the ceiling is the bottleneck, increase kill speed; if arrivals rise with it, you were cap-limited.");
        }

        // ---- Rule: rare spawn attempts (slow rise / long empty gaps) --------
        boolean slowRise = reachFrac > 0.5;
        boolean longGaps = maxGap > 12 || meanGap > 6;
        if ((slowRise || longGaps) && !hardLimiter) {
            double conf = clamp(0.3 + (reachFrac - 0.5) * 0.6 + Math.min(0.3, maxGap / 60.0), 0.3, 0.8);
            Hypothesis h = new Hypothesis("rare-spawns",
                    "Spawn attempts look infrequent", conf,
                    "Growth is slow and/or punctuated by long empty gaps between waves, rather than a "
                            + "fast climb to a ceiling — consistent with a low effective spawn rate or sparse spawnable space.")
                    .fact(String.format(Locale.ROOT, "Arrivals %.1f/min; reached 90%% of peak only after %.0f%% of the session.",
                            arr, reachFrac * 100))
                    .alternative("A low cap reached quickly looks the opposite (fast rise, flat top).");
            if (gapCount > 0) {
                h.fact(String.format(Locale.ROOT, "Longest empty gap %.0f s; mean inter-wave gap %.1f s; mean burst size %.1f.",
                        maxGap, meanGap, meanBurst));
            }
            out.add(h);
            recs.add("Check spawnable area and lighting; widen platforms or AFK so more chunks are in spawn range.");
        }

        // ---- Rule: delivery / transport bottleneck --------------------------
        if (hasKillChamber && !Double.isNaN(delivery) && d.totalArrivals >= 12) {
            boolean poorDelivery = delivery < 0.5
                    || d.lostBeforeKillChamber > d.reachedKillChamberAtRemoval * 1.5;
            if (poorDelivery) {
                double conf = clamp(0.4 + (0.5 - delivery), 0.35, 0.8);
                out.add(new Hypothesis("bad-transport",
                        "The bottleneck is delivery, not spawning", conf,
                        "Mobs appear at a reasonable rate but only a fraction reach the kill chamber — the "
                                + "loss is in transport/pathing, so tuning spawns or the cap will not help much.")
                        .fact(String.format(Locale.ROOT, "Arrivals %.1f/min but kill-chamber arrivals only %.1f/min (%.0f%% delivered).",
                                arr, kcArr, delivery * 100))
                        .fact(String.format(Locale.ROOT, "%d mobs reached the kill chamber; %d hostiles were lost before it.",
                                d.reachedKillChamberAtRemoval, d.lostBeforeKillChamber))
                        .alternative("If spawns are also low, spawn rate or cap may dominate over transport."));
                recs.add("Trace the path between spawn and kill chamber for ledges, slabs, or current gaps where mobs are lost.");
            }
        }

        // ---- Rule: sticking / accumulation in a zone ------------------------
        SessionSummaryData.RegionSummary bottleneck = d.regions.stream()
                .filter(r -> r.category == RegionCategory.PATHING || r.category == RegionCategory.CHUTE
                        || r.category == RegionCategory.SPAWN_PLATFORM)
                .max(Comparator.comparingDouble(r -> r.meanDwellSeconds))
                .orElse(null);
        if (bottleneck != null && bottleneck.meanDwellSeconds > 15 && bottleneck.avgOccupancy > 1 && meanLife > 30) {
            double conf = clamp(0.35 + Math.min(0.4, bottleneck.meanDwellSeconds / 120.0), 0.35, 0.8);
            out.add(new Hypothesis("sticking",
                    "Mobs are accumulating in '" + bottleneck.name + "'", conf,
                    "One zone holds mobs far longer than a smooth pipeline would, and overall lifetimes are high "
                            + "— a sign mobs are getting stuck there instead of flowing through.")
                    .fact(String.format(Locale.ROOT, "'%s' (%s): mean dwell %.0f s, average occupancy %.1f.",
                            bottleneck.name, bottleneck.category.displayName(), bottleneck.meanDwellSeconds, bottleneck.avgOccupancy))
                    .fact(String.format(Locale.ROOT, "Overall mean lifetime %.0f s, p95 %.0f s.", meanLife, p95Life))
                    .alternative("High lifetimes can also come from slow killing at the chamber rather than physical sticking."));
            recs.add("Inspect '" + bottleneck.name + "' for spots where mobs can stand or circle instead of being carried onward.");
        }

        // ---- Rule: tracking / despawn / AFK-position sensitivity ------------
        if (untrackedFrac > 0.35 || farFrac > 0.4) {
            double conf = clamp(0.3 + Math.max(untrackedFrac, farFrac) * 0.6, 0.3, 0.8);
            out.add(new Hypothesis("tracking-despawn",
                    "Mobs are leaving the tracked area (AFK position / distance effect)", conf,
                    "A large share of mobs vanish near the tracking edge or sit in far distance bands, which usually "
                            + "means the AFK point or render/simulation distance is letting mobs spawn or drift out of range.")
                    .fact(String.format(Locale.ROOT, "%.0f%% of removals classified as untracked/unloaded; %.0f%% of visible mobs sit beyond 96 blocks.",
                            untrackedFrac * 100, farFrac * 100))
                    .alternative("Client-side, 'untracked' and 'despawned' are hard to separate — confirm by changing AFK height/position."));
            recs.add("Record two sessions at different AFK heights/positions; a large rate change points to tracking/despawn sensitivity.");
        }

        // ---- Rule: structural (farm) limit, no clear cap --------------------
        boolean notPlateaued = !plateaued && !hardLimiter && cv > 0.4;
        if (notPlateaued && !Double.isNaN(delivery) && delivery < 0.6 && arr > 0) {
            out.add(new Hypothesis("structural-limit",
                    "No clear cap ceiling — the limit looks structural (farm-side)", clamp(0.35 + (0.6 - delivery), 0.3, 0.7),
                    "The hostile count fluctuates without settling at a ceiling, and delivery is the weak link, so "
                            + "the constraint is more likely the farm's geometry/throughput than a server cap.")
                    .fact(String.format(Locale.ROOT, "Hostile count varies a lot (CV %.2f) and never holds near a max.", cv))
                    .fact(String.format(Locale.ROOT, "Only %.0f%% of arrivals are delivered to the kill chamber.", delivery * 100))
                    .alternative("Intermittent server lag or competition could also cause fluctuation without a fixed ceiling."));
        }

        // ---- Rule: possible global competition (multiplayer only) -----------
        if ("multiplayer".equalsIgnoreCase(meta.getConnectionType()) && (plateaued || arr < 4)) {
            out.add(new Hypothesis("global-competition",
                    "Result may depend on server population (global competition)", 0.3,
                    "On a shared server the global mob budget is split with other players, so a single session "
                            + "cannot tell a low local cap apart from competition for spawns elsewhere.")
                    .fact(String.format(Locale.ROOT, "Peak hostile %.0f at %.1f arrivals/min on a multiplayer connection.", peak, arr))
                    .alternative("If a local copy of the same farm performs much better, competition or a server cap is implicated."));
            recs.add("Record the same farm at low and high server population; compare arrivals/min and the peak.");
        }

        // ---- Always-useful recommendations ----------------------------------
        if (!hasRegions) {
            recs.add("Define farm regions (spawn platform, pathing, chute, kill chamber) to unlock delivery and bottleneck diagnostics.");
        }
        recs.add("Record a local single-player vanilla baseline of the same farm, then use the offline analyzer to estimate effective parameters.");

        if (out.isEmpty()) {
            out.add(new Hypothesis("healthy",
                    "No dominant bottleneck detected", 0.5,
                    "The observed shape does not strongly match any single failure pattern — spawns, ceiling, "
                            + "delivery and tracking all look within normal ranges for this session.")
                    .fact(String.format(Locale.ROOT, "Peak hostile %.0f, mean %.1f, arrivals %.1f/min, delivery %s.",
                            peak, mean, arr, Double.isNaN(delivery) ? "n/a" : String.format(Locale.ROOT, "%.0f%%", delivery * 100)))
                    .alternative("Subtle limits may still exist; compare against a baseline session to be sure."));
        }

        out.sort(Comparator.comparingDouble(Hypothesis::confidence).reversed());
        return new DiagnosisResult(out, recs, limits);
    }

    private static List<String> standardLimitations() {
        List<String> l = new ArrayList<>();
        l.add("The client cannot see rejected spawn attempts, the true server mob-cap, or entities outside its tracking range.");
        l.add("'Arrivals' are mobs first seen by the client, which conflates real spawns with mobs entering tracking range — most reliable while stationary (AFK).");
        l.add("Disappearance causes (killed / despawned / untracked) are inferred heuristically and are not authoritative.");
        l.add("A single session cannot isolate the effect of other players or server population; use comparison sessions.");
        l.add("These are hypotheses that best fit the observations, not statements about the server's configuration.");
        return l;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
