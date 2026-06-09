package dev.mobdiag.record;

import dev.mobdiag.core.aggregate.SessionSummaryData;
import dev.mobdiag.core.entity.TrackedEntity;
import dev.mobdiag.core.region.RegionCategory;
import dev.mobdiag.core.session.SessionMeta;
import dev.mobdiag.util.Json;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes a session to disk: a human-readable {@code meta.json}, a raw
 * {@code events.jsonl} stream, a {@code aggregates.csv} time series, and finally
 * {@code summary.json} + {@code report.md}. All output is local; nothing is sent
 * anywhere. Failures are captured (see {@link #lastError()}) rather than thrown
 * into the render/tick loop.
 */
public final class SessionRecorder {

    private static final String CSV_HEADER =
            "t_ms,t_s,total,hostile,passive,water,ambient,misc,other,max_chunk,distinct_tracked,arrivals_per_min,removals_per_min";

    private Path dir;
    private Writer jsonl;
    private Writer csv;
    private boolean writeJsonl;
    private boolean writeCsv;
    private boolean writeRegionEvents;
    private boolean open;
    private Throwable lastError;

    public Path directory() {
        return dir;
    }

    public boolean isOpen() {
        return open;
    }

    public Throwable lastError() {
        return lastError;
    }

    public void open(Path sessionDir, SessionMeta meta, boolean writeJsonl, boolean writeCsv, boolean writeRegionEvents) {
        this.dir = sessionDir;
        this.writeJsonl = writeJsonl;
        this.writeCsv = writeCsv;
        this.writeRegionEvents = writeRegionEvents;
        try {
            Files.createDirectories(sessionDir);
            writeMeta(meta);
            if (writeJsonl) {
                jsonl = newWriter(sessionDir.resolve("events.jsonl"));
            }
            if (writeCsv) {
                csv = newWriter(sessionDir.resolve("aggregates.csv"));
                csv.write(CSV_HEADER);
                csv.write('\n');
            }
            // Write SESSION_START first (writeJsonLine no-ops when JSONL is disabled),
            // then mark open — so a failed first write doesn't leave us "open".
            Map<String, Object> e = base(EventType.SESSION_START, meta.getStartEpochMs());
            e.put("name", meta.getName());
            e.put("dimension", meta.getDimension());
            writeJsonLine(e);
            open = true;
        } catch (IOException ex) {
            lastError = ex;
            open = false;
        }
    }

    private static Writer newWriter(Path p) throws IOException {
        return new BufferedWriter(Files.newBufferedWriter(p, StandardCharsets.UTF_8));
    }

    public void writeMeta(SessionMeta meta) {
        if (dir == null) {
            return;
        }
        try (Writer w = Files.newBufferedWriter(dir.resolve("meta.json"), StandardCharsets.UTF_8)) {
            Json.PRETTY.toJson(meta, w);
        } catch (IOException ex) {
            lastError = ex;
        }
    }

    public void arrival(TrackedEntity te, long nowMs) {
        if (!open) {
            return;
        }
        Map<String, Object> e = base(EventType.ARRIVAL, nowMs);
        e.put("id", te.entityId());
        e.put("uuid", te.uuid());
        e.put("entity", te.typeId());
        e.put("category", te.category().name());
        e.put("x", te.firstPos().x());
        e.put("y", te.firstPos().y());
        e.put("z", te.firstPos().z());
        e.put("dim", te.dimension());
        e.put("dist", te.firstDistance());
        writeJsonLine(e);
    }

    public void removal(TrackedEntity te, long nowMs) {
        if (!open) {
            return;
        }
        Map<String, Object> e = base(EventType.REMOVAL, nowMs);
        e.put("id", te.entityId());
        e.put("uuid", te.uuid());
        e.put("entity", te.typeId());
        e.put("category", te.category().name());
        e.put("lifetime_s", te.lifetimeSeconds());
        e.put("observed_ticks", te.observedTicks());
        if (te.lastPos() != null) {
            e.put("last_x", te.lastPos().x());
            e.put("last_y", te.lastPos().y());
            e.put("last_z", te.lastPos().z());
        }
        e.put("last_dist", te.lastDistance());
        e.put("max_speed", te.maxSpeed());
        e.put("cause", te.cause().name());
        e.put("confidence", te.causeConfidence());
        e.put("reason", te.causeReason());
        e.put("reached_kill_chamber", te.reachedKillChamber());
        e.put("zones", new ArrayList<>(te.regionsVisited()));
        writeJsonLine(e);
    }

    public void regionEnter(int id, String typeId, String category, String region, RegionCategory regionCat, long nowMs) {
        if (!open || !writeRegionEvents) {
            return;
        }
        Map<String, Object> e = base(EventType.REGION_ENTER, nowMs);
        e.put("id", id);
        e.put("entity", typeId);
        e.put("category", category);
        e.put("region", region);
        e.put("region_category", regionCat.name());
        writeJsonLine(e);
    }

    public void regionExit(int id, String typeId, String category, String region, RegionCategory regionCat, long nowMs) {
        if (!open || !writeRegionEvents) {
            return;
        }
        Map<String, Object> e = base(EventType.REGION_EXIT, nowMs);
        e.put("id", id);
        e.put("entity", typeId);
        e.put("category", category);
        e.put("region", region);
        e.put("region_category", regionCat.name());
        writeJsonLine(e);
    }

    public void note(String text, long nowMs) {
        if (!open) {
            return;
        }
        Map<String, Object> e = base(EventType.NOTE, nowMs);
        e.put("text", text);
        writeJsonLine(e);
    }

    public void aggregate(AggregateSnapshot s) {
        if (!open) {
            return;
        }
        Map<String, Object> e = base(EventType.AGGREGATE, s.tMs());
        e.put("t_s", s.tSec());
        e.put("total", s.total());
        e.put("hostile", s.hostile());
        e.put("passive", s.passive());
        e.put("water", s.water());
        e.put("ambient", s.ambient());
        e.put("misc", s.misc());
        e.put("other", s.other());
        e.put("max_chunk", s.maxChunk());
        e.put("distinct_tracked", s.distinctTracked());
        e.put("arrivals_per_min", s.arrivalsPerMin());
        e.put("removals_per_min", s.removalsPerMin());
        e.put("by_type", s.byType());
        e.put("by_region", s.byRegion());
        e.put("by_radius", s.byRadius());
        writeJsonLine(e);

        if (csv != null) {
            try {
                csv.write(String.valueOf(s.tMs()));
                csv.write(',');
                csv.write(fmt(s.tSec()));
                csv.write(',');
                csv.write(Integer.toString(s.total()));
                csv.write(',');
                csv.write(Integer.toString(s.hostile()));
                csv.write(',');
                csv.write(Integer.toString(s.passive()));
                csv.write(',');
                csv.write(Integer.toString(s.water()));
                csv.write(',');
                csv.write(Integer.toString(s.ambient()));
                csv.write(',');
                csv.write(Integer.toString(s.misc()));
                csv.write(',');
                csv.write(Integer.toString(s.other()));
                csv.write(',');
                csv.write(Integer.toString(s.maxChunk()));
                csv.write(',');
                csv.write(Integer.toString(s.distinctTracked()));
                csv.write(',');
                csv.write(fmt(s.arrivalsPerMin()));
                csv.write(',');
                csv.write(fmt(s.removalsPerMin()));
                csv.write('\n');
            } catch (IOException ex) {
                lastError = ex;
            }
        }
    }

    /** Write the closing records and finalize the files. */
    public void close(SessionMeta meta, SessionSummaryData summary, String reportMarkdown) {
        if (open) {
            Map<String, Object> e = base(EventType.SESSION_STOP, meta.getStopEpochMs());
            e.put("duration_s", meta.durationSeconds());
            writeJsonLine(e);
        }
        writeMeta(meta);
        if (summary != null && dir != null) {
            try (Writer w = Files.newBufferedWriter(dir.resolve("summary.json"), StandardCharsets.UTF_8)) {
                Json.PRETTY.toJson(summary, w);
            } catch (IOException ex) {
                lastError = ex;
            }
        }
        if (reportMarkdown != null && dir != null) {
            try (Writer w = Files.newBufferedWriter(dir.resolve("report.md"), StandardCharsets.UTF_8)) {
                w.write(reportMarkdown);
            } catch (IOException ex) {
                lastError = ex;
            }
        }
        closeQuietly(jsonl);
        closeQuietly(csv);
        jsonl = null;
        csv = null;
        open = false;
    }

    public void flush() {
        try {
            if (jsonl != null) jsonl.flush();
            if (csv != null) csv.flush();
        } catch (IOException ex) {
            lastError = ex;
        }
    }

    // ---- helpers -----------------------------------------------------------

    private Map<String, Object> base(EventType type, long tMs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type.wire());
        m.put("t", tMs);
        return m;
    }

    private void writeJsonLine(Map<String, Object> obj) {
        if (jsonl == null) {
            return;
        }
        try {
            jsonl.write(Json.COMPACT.toJson(obj));
            jsonl.write('\n');
        } catch (IOException ex) {
            lastError = ex;
        }
    }

    private static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.4f", v);
    }

    private static void closeQuietly(Writer w) {
        if (w != null) {
            try {
                w.close();
            } catch (IOException ignored) {
            }
        }
    }
}
