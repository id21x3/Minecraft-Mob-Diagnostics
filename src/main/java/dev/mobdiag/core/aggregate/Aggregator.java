package dev.mobdiag.core.aggregate;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.RadiusBucket;
import dev.mobdiag.core.entity.DisappearanceCause;
import dev.mobdiag.core.entity.EntitySnapshot;
import dev.mobdiag.core.entity.TrackedEntity;
import dev.mobdiag.core.region.Region;
import dev.mobdiag.core.region.RegionCategory;
import dev.mobdiag.core.stats.Histogram;
import dev.mobdiag.core.stats.SlidingWindowRate;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The diagnostic core: consumes per-tick entity snapshots plus discrete
 * arrival/removal events and maintains every live and session-wide statistic the
 * project asks for — counts, per-chunk density, radius distribution, region
 * occupancy/flow, arrival/removal rates, burst/gap structure, lifetimes and
 * disappearance outcomes.
 *
 * <p>It is deliberately Minecraft-independent so the same logic can be unit
 * tested and mirrored by the offline analyzer.</p>
 */
public final class Aggregator {

    /** One sampled point of the live time series (for curves and percentiles). */
    public record Sample(long tMs, int total, int hostile) {
    }

    private static final class ChunkAgg {
        int max;
        long sum;
        int ticksPresent;
        int hostileMax;
        long hostileSum;
    }

    private static final class RegionAgg {
        final RegionCategory category;
        long occupantTicks;
        int max;
        long enterCount;
        long exitCount;
        final Set<Integer> distinctVisitors = new HashSet<>();
        Set<Integer> prevOccupants = new HashSet<>();

        RegionAgg(RegionCategory category) {
            this.category = category;
        }
    }

    // ---- Configuration ------------------------------------------------------
    private final long sampleIntervalMs;
    private final long seriesIntervalMs;
    private final long burstWindowMs;
    private final long rateWindowMs;

    // ---- Session timing -----------------------------------------------------
    private long startMs;
    private long lastTickMs;
    private long totalTicks;
    private long lastSeriesMs = Long.MIN_VALUE;

    // ---- Live (recomputed each tick) ---------------------------------------
    private int liveTotal;
    private final EnumMap<MobCategory, Integer> liveByCategory = new EnumMap<>(MobCategory.class);
    private final Map<String, Integer> liveByType = new HashMap<>();
    private final EnumMap<RadiusBucket, Integer> liveByRadius = new EnumMap<>(RadiusBucket.class);
    private final Map<String, Integer> liveByRegion = new HashMap<>();
    private int liveMaxChunk;

    // ---- Session accumulators ----------------------------------------------
    private final Map<String, long[]> typeStats = new HashMap<>();          // typeId -> [sumCount, max]
    private final EnumMap<MobCategory, long[]> categoryStats = new EnumMap<>(MobCategory.class); // cat -> [sum, max]
    private final EnumMap<RadiusBucket, long[]> radiusStats = new EnumMap<>(RadiusBucket.class);  // bucket -> [sum, max]
    private final Map<Long, ChunkAgg> chunkStats = new HashMap<>();
    private int sessionMaxChunk;
    private int sessionMaxHostileChunk;
    private int sessionMaxSingleTypeInChunk;
    private final Map<String, RegionAgg> regionStats = new HashMap<>();
    private final Set<Integer> killChamberVisitors = new HashSet<>();

    private final List<Sample> series = new ArrayList<>();
    private int sessionPeakTotal;
    private int sessionPeakHostile;

    // Arrivals / removals.
    private long totalArrivals;
    private long totalRemovals;
    private final SlidingWindowRate arrivalsWindow;
    private final SlidingWindowRate removalsWindow;
    private final EnumMap<MobCategory, Long> arrivalsByCategory = new EnumMap<>(MobCategory.class);

    // Burst / gap structure (built from arrival timestamps).
    private long lastArrivalMs = -1;
    private int currentBurstCount;
    private final Histogram burstSizes = new Histogram(1);
    private final Histogram gapSeconds = new Histogram(1);

    // Lifetimes and outcomes (built from removals).
    private final Histogram lifetimeSeconds = new Histogram(5);
    private final List<Double> lifetimeSamples = new ArrayList<>();
    private final EnumMap<DisappearanceCause, Integer> causeCounts = new EnumMap<>(DisappearanceCause.class);
    private long reachedKillChamberAtRemoval;
    private long lostBeforeKillChamber;

    public Aggregator(long sampleIntervalMs, long seriesIntervalMs, long burstWindowMs, long rateWindowMs) {
        this.sampleIntervalMs = sampleIntervalMs;
        this.seriesIntervalMs = seriesIntervalMs;
        this.burstWindowMs = burstWindowMs;
        this.rateWindowMs = rateWindowMs;
        this.arrivalsWindow = new SlidingWindowRate(rateWindowMs);
        this.removalsWindow = new SlidingWindowRate(rateWindowMs);
    }

    public void start(long nowMs) {
        this.startMs = nowMs;
        this.lastTickMs = nowMs;
        this.lastSeriesMs = Long.MIN_VALUE;
    }

    // ---- Discrete events ----------------------------------------------------

    /** A newly first-seen entity (client load during the session). */
    public void arrival(TrackedEntity te, long nowMs) {
        totalArrivals++;
        arrivalsByCategory.merge(te.category(), 1L, Long::sum);
        arrivalsWindow.mark(nowMs);

        if (lastArrivalMs < 0) {
            currentBurstCount = 1;
        } else {
            long gap = nowMs - lastArrivalMs;
            if (gap <= burstWindowMs) {
                currentBurstCount++;
            } else {
                // Close the previous burst and record the empty gap between waves.
                burstSizes.add(currentBurstCount);
                gapSeconds.add(gap / 1000.0);
                currentBurstCount = 1;
            }
        }
        lastArrivalMs = nowMs;
    }

    /** A removed entity (client unload), already finalized with a cause. */
    public void removal(TrackedEntity te, long nowMs) {
        totalRemovals++;
        removalsWindow.mark(nowMs);
        double life = te.lifetimeSeconds();
        lifetimeSeconds.add(life);
        lifetimeSamples.add(life);
        causeCounts.merge(te.cause(), 1, Integer::sum);
        if (te.reachedKillChamber()) {
            reachedKillChamberAtRemoval++;
        } else if (te.category() == MobCategory.HOSTILE) {
            // Only count hostile losses against the pipeline; passive mobs aren't "lost".
            lostBeforeKillChamber++;
        }
    }

    // ---- Per-tick scan ------------------------------------------------------

    public void tick(long nowMs, List<EntitySnapshot> snaps, List<Region> regions) {
        totalTicks++;
        lastTickMs = nowMs;
        arrivalsWindow.prune(nowMs);
        removalsWindow.prune(nowMs);

        liveTotal = snaps.size();
        liveByCategory.clear();
        liveByType.clear();
        liveByRadius.clear();
        liveByRegion.clear();

        Map<Long, int[]> chunkThisTick = new HashMap<>();        // chunkKey -> [total, hostile]
        Map<Long, Map<String, Integer>> chunkTypeThisTick = new HashMap<>();
        Map<String, Set<Integer>> regionOccupantsThisTick = new HashMap<>();

        for (EntitySnapshot s : snaps) {
            liveByCategory.merge(s.category(), 1, Integer::sum);
            liveByType.merge(s.typeId(), 1, Integer::sum);
            liveByRadius.merge(RadiusBucket.forDistance(s.distanceToPlayer()), 1, Integer::sum);

            long ck = chunkKey(s.pos().chunkX(), s.pos().chunkZ());
            int[] c = chunkThisTick.computeIfAbsent(ck, k -> new int[2]);
            c[0]++;
            if (s.category() == MobCategory.HOSTILE) {
                c[1]++;
            }
            chunkTypeThisTick.computeIfAbsent(ck, k -> new HashMap<>()).merge(s.typeId(), 1, Integer::sum);

            for (Region r : regions) {
                if (r.contains(s.pos())) {
                    liveByRegion.merge(r.name(), 1, Integer::sum);
                    regionOccupantsThisTick.computeIfAbsent(r.name(), k -> new HashSet<>()).add(s.entityId());
                }
            }
        }

        // Per-type session accumulators.
        for (var e : liveByType.entrySet()) {
            long[] st = typeStats.computeIfAbsent(e.getKey(), k -> new long[2]);
            st[0] += e.getValue();
            st[1] = Math.max(st[1], e.getValue());
        }
        for (MobCategory cat : MobCategory.values()) {
            int v = liveByCategory.getOrDefault(cat, 0);
            long[] st = categoryStats.computeIfAbsent(cat, k -> new long[2]);
            st[0] += v;
            st[1] = Math.max(st[1], v);
        }
        for (RadiusBucket rb : RadiusBucket.values()) {
            int v = liveByRadius.getOrDefault(rb, 0);
            long[] st = radiusStats.computeIfAbsent(rb, k -> new long[2]);
            st[0] += v;
            st[1] = Math.max(st[1], v);
        }

        // Chunk accumulators.
        liveMaxChunk = 0;
        for (var e : chunkThisTick.entrySet()) {
            int total = e.getValue()[0];
            int hostile = e.getValue()[1];
            liveMaxChunk = Math.max(liveMaxChunk, total);
            ChunkAgg ca = chunkStats.computeIfAbsent(e.getKey(), k -> new ChunkAgg());
            ca.max = Math.max(ca.max, total);
            ca.sum += total;
            ca.ticksPresent++;
            ca.hostileMax = Math.max(ca.hostileMax, hostile);
            ca.hostileSum += hostile;
            sessionMaxChunk = Math.max(sessionMaxChunk, total);
            sessionMaxHostileChunk = Math.max(sessionMaxHostileChunk, hostile);
        }
        for (Map<String, Integer> byType : chunkTypeThisTick.values()) {
            for (int v : byType.values()) {
                sessionMaxSingleTypeInChunk = Math.max(sessionMaxSingleTypeInChunk, v);
            }
        }

        // Region occupancy, flow (enter/exit) and kill-chamber arrivals.
        for (Region r : regions) {
            RegionAgg ra = regionStats.computeIfAbsent(r.name(), k -> new RegionAgg(r.category()));
            Set<Integer> current = regionOccupantsThisTick.getOrDefault(r.name(), Set.of());
            int occ = current.size();
            ra.max = Math.max(ra.max, occ);
            ra.occupantTicks += occ;
            ra.distinctVisitors.addAll(current);
            for (Integer id : current) {
                if (!ra.prevOccupants.contains(id)) {
                    ra.enterCount++;
                }
            }
            for (Integer id : ra.prevOccupants) {
                if (!current.contains(id)) {
                    ra.exitCount++;
                }
            }
            if (r.category() == RegionCategory.KILL_CHAMBER) {
                for (Integer id : current) {
                    killChamberVisitors.add(id);
                }
            }
            ra.prevOccupants = new HashSet<>(current);
        }

        int hostile = liveByCategory.getOrDefault(MobCategory.HOSTILE, 0);
        sessionPeakTotal = Math.max(sessionPeakTotal, liveTotal);
        sessionPeakHostile = Math.max(sessionPeakHostile, hostile);

        // Down-sampled series for curves + percentiles.
        if (lastSeriesMs == Long.MIN_VALUE || nowMs - lastSeriesMs >= seriesIntervalMs) {
            series.add(new Sample(nowMs, liveTotal, hostile));
            lastSeriesMs = nowMs;
        }
    }

    /** Close any open burst — call once at session stop. */
    public void finish() {
        if (currentBurstCount > 0) {
            burstSizes.add(currentBurstCount);
            currentBurstCount = 0;
        }
    }

    // ---- Derived helpers ----------------------------------------------------

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    public double sampleIntervalSeconds() {
        return sampleIntervalMs / 1000.0;
    }

    public long totalTicks() {
        return totalTicks;
    }

    public double observedSeconds() {
        return Math.max(0, (lastTickMs - startMs) / 1000.0);
    }

    // ---- Live accessors (HUD) ----------------------------------------------

    public int liveTotal() {
        return liveTotal;
    }

    public int liveHostile() {
        return liveByCategory.getOrDefault(MobCategory.HOSTILE, 0);
    }

    public Map<MobCategory, Integer> liveByCategory() {
        return liveByCategory;
    }

    public Map<String, Integer> liveByType() {
        return liveByType;
    }

    public Map<RadiusBucket, Integer> liveByRadius() {
        return liveByRadius;
    }

    public Map<String, Integer> liveByRegion() {
        return liveByRegion;
    }

    public int liveMaxChunk() {
        return liveMaxChunk;
    }

    public double arrivalsPerMinuteLive(long nowMs) {
        return arrivalsWindow.ratePerMinute(nowMs, startMs);
    }

    public double removalsPerMinuteLive(long nowMs) {
        return removalsWindow.ratePerMinute(nowMs, startMs);
    }

    public int sessionPeakHostile() {
        return sessionPeakHostile;
    }

    public int sessionPeakTotal() {
        return sessionPeakTotal;
    }

    public int sessionMaxChunk() {
        return sessionMaxChunk;
    }

    // ---- Summary builder (report + persistence + analyzer parity) ----------

    public SessionSummaryData buildSummary() {
        SessionSummaryData d = new SessionSummaryData();
        d.observedSeconds = observedSeconds();
        d.totalTicks = totalTicks;
        d.sampleIntervalSeconds = sampleIntervalSeconds();
        d.totalArrivals = totalArrivals;
        d.totalRemovals = totalRemovals;
        d.sessionPeakTotal = sessionPeakTotal;
        d.sessionPeakHostile = sessionPeakHostile;
        d.sessionMaxChunk = sessionMaxChunk;
        d.sessionMaxHostileChunk = sessionMaxHostileChunk;
        d.sessionMaxSingleTypeInChunk = sessionMaxSingleTypeInChunk;
        d.killChamberArrivals = killChamberVisitors.size();
        d.reachedKillChamberAtRemoval = reachedKillChamberAtRemoval;
        d.lostBeforeKillChamber = lostBeforeKillChamber;

        double mins = Math.max(1e-9, observedSeconds() / 60.0);
        d.arrivalsPerMinute = totalArrivals / mins;
        d.removalsPerMinute = totalRemovals / mins;
        d.killChamberArrivalsPerMinute = d.killChamberArrivals / mins;

        long ticks = Math.max(1, totalTicks);
        for (var e : typeStats.entrySet()) {
            d.avgByType.put(e.getKey(), e.getValue()[0] / (double) ticks);
            d.maxByType.put(e.getKey(), (int) e.getValue()[1]);
        }
        for (MobCategory cat : MobCategory.values()) {
            long[] st = categoryStats.get(cat);
            if (st != null) {
                d.avgByCategory.put(cat, st[0] / (double) ticks);
                d.maxByCategory.put(cat, (int) st[1]);
            }
        }
        for (RadiusBucket rb : RadiusBucket.values()) {
            long[] st = radiusStats.get(rb);
            if (st != null) {
                d.avgByRadius.put(rb, st[0] / (double) ticks);
                d.maxByRadius.put(rb, (int) st[1]);
            }
        }

        for (var e : regionStats.entrySet()) {
            RegionAgg ra = e.getValue();
            SessionSummaryData.RegionSummary rs = new SessionSummaryData.RegionSummary();
            rs.name = e.getKey();
            rs.category = ra.category;
            rs.avgOccupancy = ra.occupantTicks / (double) ticks;
            rs.maxOccupancy = ra.max;
            rs.enterCount = ra.enterCount;
            rs.exitCount = ra.exitCount;
            rs.distinctVisitors = ra.distinctVisitors.size();
            rs.totalOccupantSeconds = ra.occupantTicks * sampleIntervalSeconds();
            rs.meanDwellSeconds = ra.distinctVisitors.isEmpty()
                    ? 0
                    : rs.totalOccupantSeconds / ra.distinctVisitors.size();
            d.regions.add(rs);
        }

        // Chunk density summary.
        d.populatedChunks = chunkStats.size();
        double sumAvg = 0;
        for (ChunkAgg ca : chunkStats.values()) {
            sumAvg += ca.sum / (double) ticks;
        }
        d.meanChunkOccupancy = chunkStats.isEmpty() ? 0 : sumAvg / chunkStats.size();

        // Lifetimes.
        double[] lifetimes = new double[lifetimeSamples.size()];
        for (int i = 0; i < lifetimes.length; i++) {
            lifetimes[i] = lifetimeSamples.get(i);
        }
        d.lifetimeSamples = lifetimes;
        d.lifetimeHistogram = histogramToList(lifetimeSeconds);

        // Hostile concurrent percentiles from the series.
        double[] hostileSeries = new double[series.size()];
        double[] totalSeries = new double[series.size()];
        for (int i = 0; i < series.size(); i++) {
            hostileSeries[i] = series.get(i).hostile();
            totalSeries[i] = series.get(i).total();
        }
        d.hostileSeries = hostileSeries;
        d.totalSeries = totalSeries;

        // Distributions.
        d.burstSizeHistogram = histogramToList(burstSizes);
        d.gapSecondsHistogram = histogramToList(gapSeconds);

        for (var e : causeCounts.entrySet()) {
            d.disappearanceCauses.put(e.getKey(), e.getValue());
        }
        for (var e : arrivalsByCategory.entrySet()) {
            d.arrivalsByCategory.put(e.getKey(), e.getValue());
        }

        d.series = new ArrayList<>(series);
        return d;
    }

    private static List<SessionSummaryData.HistBin> histogramToList(Histogram h) {
        List<SessionSummaryData.HistBin> out = new ArrayList<>();
        for (Histogram.Bin b : h.bins()) {
            out.add(new SessionSummaryData.HistBin(b.start(), b.end(), b.count()));
        }
        return out;
    }
}
