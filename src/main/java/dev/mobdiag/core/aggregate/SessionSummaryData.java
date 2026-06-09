package dev.mobdiag.core.aggregate;

import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.RadiusBucket;
import dev.mobdiag.core.entity.DisappearanceCause;
import dev.mobdiag.core.region.RegionCategory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A plain, serializable snapshot of everything {@link Aggregator} computed for a
 * session. Consumed by the report generator, the hypothesis engine, and written
 * to {@code summary.json} for the offline analyzer (which can also recompute from
 * the raw JSONL).
 */
public final class SessionSummaryData {

    public record HistBin(double start, double end, long count) {
    }

    public static final class RegionSummary {
        public String name;
        public RegionCategory category;
        public double avgOccupancy;
        public int maxOccupancy;
        public long enterCount;
        public long exitCount;
        public int distinctVisitors;
        public double totalOccupantSeconds;
        public double meanDwellSeconds;
    }

    public double observedSeconds;
    public long totalTicks;
    public double sampleIntervalSeconds;

    public long totalArrivals;
    public long totalRemovals;
    public double arrivalsPerMinute;
    public double removalsPerMinute;

    public int sessionPeakTotal;
    public int sessionPeakHostile;
    public int sessionMaxChunk;
    public int sessionMaxHostileChunk;
    public int sessionMaxSingleTypeInChunk;
    public int populatedChunks;
    public double meanChunkOccupancy;

    public int killChamberArrivals;
    public double killChamberArrivalsPerMinute;
    public long reachedKillChamberAtRemoval;
    public long lostBeforeKillChamber;

    public Map<String, Double> avgByType = new LinkedHashMap<>();
    public Map<String, Integer> maxByType = new LinkedHashMap<>();
    public Map<MobCategory, Double> avgByCategory = new EnumMap<>(MobCategory.class);
    public Map<MobCategory, Integer> maxByCategory = new EnumMap<>(MobCategory.class);
    public Map<RadiusBucket, Double> avgByRadius = new EnumMap<>(RadiusBucket.class);
    public Map<RadiusBucket, Integer> maxByRadius = new EnumMap<>(RadiusBucket.class);
    public Map<MobCategory, Long> arrivalsByCategory = new EnumMap<>(MobCategory.class);
    public Map<DisappearanceCause, Integer> disappearanceCauses = new EnumMap<>(DisappearanceCause.class);

    public List<RegionSummary> regions = new ArrayList<>();

    public double[] lifetimeSamples = new double[0];
    public List<HistBin> lifetimeHistogram = new ArrayList<>();
    public List<HistBin> burstSizeHistogram = new ArrayList<>();
    public List<HistBin> gapSecondsHistogram = new ArrayList<>();

    public double[] hostileSeries = new double[0];
    public double[] totalSeries = new double[0];
    public List<Aggregator.Sample> series = new ArrayList<>();
}
