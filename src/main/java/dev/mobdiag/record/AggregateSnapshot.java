package dev.mobdiag.record;

import java.util.Map;

/**
 * A periodic snapshot of live aggregate state, written both as a JSONL event and
 * as a CSV row so the time series can be analysed or charted later.
 *
 * @param byType   live count per entity type id (JSONL only)
 * @param byRegion live occupancy per region name (JSONL only)
 * @param byRadius live count per radius-bucket label (JSONL only)
 */
public record AggregateSnapshot(
        long tMs,
        double tSec,
        int total,
        int hostile,
        int passive,
        int water,
        int ambient,
        int misc,
        int other,
        int maxChunk,
        int distinctTracked,
        double arrivalsPerMin,
        double removalsPerMin,
        Map<String, Integer> byType,
        Map<String, Integer> byRegion,
        Map<String, Integer> byRadius) {
}
