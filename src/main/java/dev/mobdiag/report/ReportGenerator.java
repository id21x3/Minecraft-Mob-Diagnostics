package dev.mobdiag.report;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.RadiusBucket;
import dev.mobdiag.core.aggregate.SessionSummaryData;
import dev.mobdiag.core.hypothesis.DiagnosisResult;
import dev.mobdiag.core.hypothesis.Hypothesis;
import dev.mobdiag.core.session.SessionMeta;
import dev.mobdiag.core.stats.Stats;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders a session into the project's 16-section Markdown report and a short
 * chat summary. The report is strict about the facts/interpretation divide:
 * sections 1–13 are measurements, section 14 is hypotheses, 15 is suggestions,
 * 16 is the limits that bound all of it.
 */
public final class ReportGenerator {

    private static final String SPARK = "▁▂▃▄▅▆▇█";

    private ReportGenerator() {
    }

    public static String buildMarkdown(SessionMeta meta, SessionSummaryData d, DiagnosisResult diag, boolean anonymize) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Mob Diagnostics report — ").append(esc(meta.getName())).append("\n\n");
        sb.append("> Sections 1–13 are **observed facts**. Section 14 onward is **interpretation** ")
                .append("(hypotheses, suggestions, limits). They are kept separate on purpose.\n\n");

        // 1. Session summary
        sb.append("## 1. Session summary\n\n");
        double peak = d.sessionPeakHostile;
        double meanHostile = Stats.mean(d.hostileSeries);
        sb.append("- Observation: ").append(fmtDuration(d.observedSeconds)).append("\n");
        sb.append(String.format(Locale.ROOT, "- Live hostile mobs: mean %.1f, median %.0f, p95 %.0f, max %.0f%n",
                meanHostile, Stats.percentile(d.hostileSeries, 50), Stats.percentile(d.hostileSeries, 95), peak));
        sb.append(String.format(Locale.ROOT, "- Arrivals: %.1f/min (%d total) · Removals: %.1f/min (%d total)%n",
                d.arrivalsPerMinute, d.totalArrivals, d.removalsPerMinute, d.totalRemovals));
        sb.append(String.format(Locale.ROOT, "- Mean mob lifetime: %.0f s (p95 %.0f s)%n",
                Stats.mean(d.lifetimeSamples), Stats.percentile(d.lifetimeSamples, 95)));
        if (!diag.hypotheses().isEmpty()) {
            Hypothesis top = diag.hypotheses().get(0);
            sb.append("- Leading hypothesis: **").append(esc(top.title()))
                    .append("** (").append(top.confidenceLabel()).append(" confidence)\n");
        }
        sb.append('\n');

        // 2. Farm location and AFK point
        sb.append("## 2. Farm location and AFK point\n\n");
        sb.append("- World/server: ").append(anonymize ? "[redacted]" : esc(meta.getServerDescriptor()))
                .append(" (").append(esc(meta.getConnectionType())).append(")\n");
        sb.append("- Dimension: ").append(esc(meta.getDimension())).append("\n");
        if (meta.isAfkPointSet()) {
            sb.append("- AFK point: ").append(anonymize ? "[redacted]"
                    : String.format(Locale.ROOT, "%.1f, %.1f, %.1f", meta.getAfkX(), meta.getAfkY(), meta.getAfkZ())).append("\n");
        }
        if (!meta.getFarmMode().isBlank()) {
            sb.append("- Farm mode: ").append(esc(meta.getFarmMode())).append("\n");
        }
        sb.append(String.format(Locale.ROOT, "- Render distance: %d chunks (tracking edge ~%.0f blocks)%n",
                meta.getRenderDistanceChunks(), meta.trackingEdgeBlocks()));
        if (!meta.getNotes().isBlank()) {
            sb.append("- Notes: ").append(esc(meta.getNotes())).append("\n");
        }
        sb.append('\n');

        // 3. Observation duration
        sb.append("## 3. Observation duration\n\n");
        sb.append(String.format(Locale.ROOT, "%s across %d sampled ticks (%.0f ms/sample).%n%n",
                fmtDuration(d.observedSeconds), d.totalTicks, d.sampleIntervalSeconds * 1000));

        // 4. Entity counts by type
        sb.append("## 4. Entity counts by type\n\n");
        sb.append("By category (average concurrent / max):\n\n");
        sb.append("| Category | Avg | Max |\n|---|---:|---:|\n");
        for (MobCategory cat : MobCategory.values()) {
            Double avg = d.avgByCategory.get(cat);
            if (avg != null && (avg > 0 || d.maxByCategory.getOrDefault(cat, 0) > 0)) {
                sb.append(String.format(Locale.ROOT, "| %s | %.2f | %d |%n",
                        cat.displayName(), avg, d.maxByCategory.getOrDefault(cat, 0)));
            }
        }
        sb.append("\nTop types (average concurrent / max):\n\n");
        sb.append("| Type | Avg | Max |\n|---|---:|---:|\n");
        d.avgByType.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(15)
                .forEach(e -> sb.append(String.format(Locale.ROOT, "| %s | %.2f | %d |%n",
                        esc(e.getKey()), e.getValue(), d.maxByType.getOrDefault(e.getKey(), 0))));
        sb.append('\n');

        // 5. Live hostile count curve
        sb.append("## 5. Live hostile count curve\n\n");
        sb.append("```\n").append(sparkline(d.hostileSeries, 60)).append("\n");
        sb.append(String.format(Locale.ROOT, "min %.0f  max %.0f  (left = start, right = end)%n",
                Stats.min(d.hostileSeries), Stats.max(d.hostileSeries)));
        sb.append("```\n\n");

        // 6. Spawn / first-seen rate
        sb.append("## 6. Spawn / first-seen rate\n\n");
        sb.append(String.format(Locale.ROOT, "- Overall first-seen rate: %.2f/min (%d total)%n",
                d.arrivalsPerMinute, d.totalArrivals));
        if (!d.arrivalsByCategory.isEmpty()) {
            sb.append("- By category: ");
            sb.append(joinMap(d.arrivalsByCategory, MobCategory::displayName));
            sb.append('\n');
        }
        sb.append("- Wave structure: ");
        if (d.burstSizeHistogram.isEmpty()) {
            sb.append("no distinct waves recorded.\n");
        } else {
            sb.append(String.format(Locale.ROOT, "mean burst %.1f, see distribution below.%n", weightedMean(d.burstSizeHistogram)));
            sb.append("\nBurst size distribution:\n\n").append(histogram(d.burstSizeHistogram, "mobs/wave", 30));
        }
        if (!d.gapSecondsHistogram.isEmpty()) {
            sb.append("\nEmpty-gap distribution (seconds between waves):\n\n").append(histogram(d.gapSecondsHistogram, "s", 30));
        }
        sb.append('\n');

        // 7. Arrival rate to kill chamber
        sb.append("## 7. Arrival rate to kill chamber\n\n");
        boolean hasKill = d.regions.stream().anyMatch(r -> r.category == dev.mobdiag.core.region.RegionCategory.KILL_CHAMBER);
        if (!hasKill) {
            sb.append("_No kill-chamber region defined — define one with `/mobdiag region` to measure delivery._\n\n");
        } else {
            double delivery = d.arrivalsPerMinute > 0 ? d.killChamberArrivalsPerMinute / d.arrivalsPerMinute : 0;
            sb.append(String.format(Locale.ROOT, "- Kill-chamber arrivals: %.2f/min (%d distinct mobs)%n",
                    d.killChamberArrivalsPerMinute, d.killChamberArrivals));
            sb.append(String.format(Locale.ROOT, "- Delivery ratio: %.0f%% of first-seen mobs reached the kill chamber%n", delivery * 100));
            sb.append(String.format(Locale.ROOT, "- Reached kill chamber before removal: %d · Lost before it (hostile): %d%n%n",
                    d.reachedKillChamberAtRemoval, d.lostBeforeKillChamber));
        }

        // 8. Removal rate
        sb.append("## 8. Removal rate\n\n");
        sb.append(String.format(Locale.ROOT, "- Overall removal rate: %.2f/min (%d total)%n", d.removalsPerMinute, d.totalRemovals));
        if (!d.disappearanceCauses.isEmpty()) {
            sb.append("- Probable causes (heuristic): ");
            sb.append(joinMap(d.disappearanceCauses, c -> c.displayName()));
            sb.append('\n');
        }
        sb.append('\n');

        // 9. Entity lifetime distribution
        sb.append("## 9. Entity lifetime distribution\n\n");
        if (d.lifetimeSamples.length == 0) {
            sb.append("_No completed lifecycles yet._\n\n");
        } else {
            sb.append(String.format(Locale.ROOT, "mean %.0f s · median %.0f s · p95 %.0f s · max %.0f s%n%n",
                    Stats.mean(d.lifetimeSamples), Stats.percentile(d.lifetimeSamples, 50),
                    Stats.percentile(d.lifetimeSamples, 95), Stats.max(d.lifetimeSamples)));
            sb.append(histogram(d.lifetimeHistogram, "s", 30)).append('\n');
        }

        // 10. Chunk density summary
        sb.append("## 10. Chunk density summary\n\n");
        sb.append(String.format(Locale.ROOT, "- Populated chunks: %d · mean occupancy %.2f mobs/chunk%n",
                d.populatedChunks, d.meanChunkOccupancy));
        sb.append(String.format(Locale.ROOT, "- Session max in one chunk: %d (hostile %d) · max of a single type in one chunk: %d%n%n",
                d.sessionMaxChunk, d.sessionMaxHostileChunk, d.sessionMaxSingleTypeInChunk));

        // 11. Zone occupancy summary
        sb.append("## 11. Zone occupancy summary\n\n");
        if (d.regions.isEmpty()) {
            sb.append("_No regions defined._\n\n");
        } else {
            sb.append("| Region | Role | Avg | Max | Enter | Exit | Visitors | Mean dwell |\n");
            sb.append("|---|---|---:|---:|---:|---:|---:|---:|\n");
            d.regions.stream()
                    .sorted(Comparator.comparingDouble((SessionSummaryData.RegionSummary r) -> r.avgOccupancy).reversed())
                    .forEach(r -> sb.append(String.format(Locale.ROOT, "| %s | %s | %.2f | %d | %d | %d | %d | %.0f s |%n",
                            esc(r.name), r.category.displayName(), r.avgOccupancy, r.maxOccupancy,
                            r.enterCount, r.exitCount, r.distinctVisitors, r.meanDwellSeconds)));
            sb.append('\n');
        }

        // 11b. Radius distribution (supports section 11 / AFK diagnostics)
        sb.append("### Radius distribution (mobs by distance from player)\n\n");
        sb.append("| Bucket | Avg | Max |\n|---|---:|---:|\n");
        for (RadiusBucket rb : RadiusBucket.values()) {
            Double avg = d.avgByRadius.get(rb);
            if (avg != null) {
                sb.append(String.format(Locale.ROOT, "| %s | %.2f | %d |%n",
                        rb.label(), avg, d.maxByRadius.getOrDefault(rb, 0)));
            }
        }
        sb.append('\n');

        // 12. Bottleneck detection
        sb.append("## 12. Bottleneck detection\n\n");
        SessionSummaryData.RegionSummary worst = d.regions.stream()
                .filter(r -> r.category != dev.mobdiag.core.region.RegionCategory.IGNORED
                        && r.category != dev.mobdiag.core.region.RegionCategory.STORAGE
                        && r.category != dev.mobdiag.core.region.RegionCategory.KILL_CHAMBER)
                .max(Comparator.comparingDouble(r -> r.meanDwellSeconds))
                .orElse(null);
        if (worst != null && worst.meanDwellSeconds > 0) {
            sb.append(String.format(Locale.ROOT, "Highest mob dwell time is in **%s** (%s): mean %.0f s, avg occupancy %.2f. ",
                    esc(worst.name), worst.category.displayName(), worst.meanDwellSeconds, worst.avgOccupancy));
            sb.append("This is the most likely physical bottleneck (see hypotheses for interpretation).\n\n");
        } else {
            sb.append("No single zone stands out as a dwell-time bottleneck (or no pipeline regions defined).\n\n");
        }

        // 13. Comparison with baseline
        sb.append("## 13. Comparison with baseline\n\n");
        sb.append("_No baseline loaded in-game._ Export this session and use the offline analyzer "
                + "(`analyzer/`) to compare against another session and to estimate effective parameters "
                + "(monster cap, spawn interval, removal latency).\n\n");

        // 14. Hypotheses (interpretation)
        sb.append("## 14. Hypotheses\n\n");
        sb.append("> Interpretation, not fact. Each is the explanation that best fits the numbers above.\n\n");
        int idx = 1;
        for (Hypothesis h : diag.hypotheses()) {
            sb.append(String.format(Locale.ROOT, "### %d. %s  _(%s confidence, %.0f%%)_%n%n",
                    idx++, esc(h.title()), h.confidenceLabel(), h.confidence() * 100));
            sb.append(esc(h.explanation())).append("\n\n");
            if (!h.supportingFacts().isEmpty()) {
                sb.append("Supporting observations:\n");
                for (String f : h.supportingFacts()) {
                    sb.append("- ").append(esc(f)).append('\n');
                }
                sb.append('\n');
            }
            if (!h.alternatives().isEmpty()) {
                sb.append("Alternatives:\n");
                for (String a : h.alternatives()) {
                    sb.append("- ").append(esc(a)).append('\n');
                }
                sb.append('\n');
            }
        }

        // 15. Recommended next experiments
        sb.append("## 15. Recommended next experiments\n\n");
        for (String r : diag.recommendedExperiments()) {
            sb.append("- ").append(esc(r)).append('\n');
        }
        sb.append('\n');

        // 16. Confidence and limitations
        sb.append("## 16. Confidence and limitations\n\n");
        for (String l : diag.limitations()) {
            sb.append("- ").append(esc(l)).append('\n');
        }
        sb.append('\n');

        sb.append("---\n");
        sb.append("_Generated by Mob Diagnostics ").append(esc(meta.getModVersion()))
                .append(" on Minecraft ").append(esc(meta.getMinecraftVersion()))
                .append(". Client-side observation only._\n");
        return sb.toString();
    }

    /** A compact multi-line summary suitable for printing to chat on stop. */
    public static List<String> chatSummary(SessionMeta meta, SessionSummaryData d, DiagnosisResult diag) {
        String top = diag.hypotheses().isEmpty() ? "n/a" : diag.hypotheses().get(0).title();
        return List.of(
                String.format(Locale.ROOT, "Session '%s' — %s", meta.getName(), fmtDuration(d.observedSeconds)),
                String.format(Locale.ROOT, "Hostile: mean %.1f, p95 %.0f, max %d",
                        Stats.mean(d.hostileSeries), Stats.percentile(d.hostileSeries, 95), d.sessionPeakHostile),
                String.format(Locale.ROOT, "Arrivals %.1f/min, removals %.1f/min, mean lifetime %.0fs",
                        d.arrivalsPerMinute, d.removalsPerMinute, Stats.mean(d.lifetimeSamples)),
                "Leading hypothesis: " + top);
    }

    // ---- formatting helpers ------------------------------------------------

    private static String sparkline(double[] values, int width) {
        if (values.length == 0) {
            return "(no data)";
        }
        double[] sampled = downsample(values, width);
        double min = Stats.min(values);
        double max = Stats.max(values);
        double range = max - min;
        StringBuilder sb = new StringBuilder();
        for (double v : sampled) {
            int level = range <= 0 ? 0 : (int) Math.round((v - min) / range * (SPARK.length() - 1));
            level = Math.max(0, Math.min(SPARK.length() - 1, level));
            sb.append(SPARK.charAt(level));
        }
        return sb.toString();
    }

    private static double[] downsample(double[] values, int width) {
        if (values.length <= width) {
            return values;
        }
        double[] out = new double[width];
        for (int i = 0; i < width; i++) {
            int lo = (int) ((long) i * values.length / width);
            int hi = (int) ((long) (i + 1) * values.length / width);
            hi = Math.max(hi, lo + 1);
            double sum = 0;
            int cnt = 0;
            for (int j = lo; j < hi && j < values.length; j++) {
                sum += values[j];
                cnt++;
            }
            out[i] = cnt == 0 ? 0 : sum / cnt;
        }
        return out;
    }

    private static String histogram(List<SessionSummaryData.HistBin> bins, String unit, int barWidth) {
        if (bins.isEmpty()) {
            return "_(empty)_\n";
        }
        long max = 0;
        for (SessionSummaryData.HistBin b : bins) {
            max = Math.max(max, b.count());
        }
        StringBuilder sb = new StringBuilder("```\n");
        for (SessionSummaryData.HistBin b : bins) {
            int bar = max == 0 ? 0 : (int) Math.round((double) b.count() / max * barWidth);
            sb.append(String.format(Locale.ROOT, "%6.0f-%-6.0f %s | %s %d%n",
                    b.start(), b.end(), unit, "#".repeat(bar), b.count()));
        }
        sb.append("```\n");
        return sb.toString();
    }

    private static double weightedMean(List<SessionSummaryData.HistBin> bins) {
        double w = 0;
        double c = 0;
        for (SessionSummaryData.HistBin b : bins) {
            w += (b.start() + b.end()) / 2 * b.count();
            c += b.count();
        }
        return c > 0 ? w / c : 0;
    }

    private static <K> String joinMap(Map<K, ? extends Number> map, java.util.function.Function<K, String> name) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (var e : map.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            sb.append(name.apply(e.getKey())).append(' ').append(e.getValue());
            first = false;
        }
        return sb.toString();
    }

    private static String fmtDuration(double seconds) {
        long s = (long) seconds;
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) {
            return String.format(Locale.ROOT, "%dh %dm %ds", h, m, sec);
        }
        if (m > 0) {
            return String.format(Locale.ROOT, "%dm %ds", m, sec);
        }
        return String.format(Locale.ROOT, "%ds", sec);
    }

    private static String esc(String s) {
        return s == null ? "" : s;
    }
}
