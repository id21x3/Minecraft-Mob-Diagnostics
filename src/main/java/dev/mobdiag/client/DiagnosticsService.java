package dev.mobdiag.client;

import dev.mobdiag.config.ModConfig;
import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.RadiusBucket;
import dev.mobdiag.core.aggregate.Aggregator;
import dev.mobdiag.core.aggregate.SessionSummaryData;
import dev.mobdiag.core.entity.EntitySnapshot;
import dev.mobdiag.core.entity.EntityTracker;
import dev.mobdiag.core.entity.LifecycleClassifier;
import dev.mobdiag.core.entity.TrackedEntity;
import dev.mobdiag.core.geo.Vec3;
import dev.mobdiag.core.hypothesis.DiagnosisResult;
import dev.mobdiag.core.hypothesis.HypothesisEngine;
import dev.mobdiag.core.region.Region;
import dev.mobdiag.core.region.RegionCategory;
import dev.mobdiag.core.session.SessionMeta;
import dev.mobdiag.record.AggregateSnapshot;
import dev.mobdiag.record.SessionRecorder;
import dev.mobdiag.region.RegionManager;
import dev.mobdiag.report.ReportGenerator;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The session controller and client collector. It owns one in-flight session at
 * a time and bridges Minecraft's entity/tick events into the Minecraft-free core
 * (tracker, aggregator) and the recorder. It reads only client-observable data
 * and never alters game state.
 */
public final class DiagnosticsService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    public record StopResult(SessionMeta meta, SessionSummaryData summary, DiagnosisResult diagnosis, Path directory) {
    }

    private final ModConfig config;
    private final RegionManager regions;
    private final Path baseDir;
    private final Logger log;

    private boolean running;
    private EntityTracker tracker;
    private Aggregator aggregator;
    private SessionRecorder recorder;
    private SessionMeta meta;

    private long sessionGameTick;
    private int tickCounter;
    private long lastAggMs;
    private long lastFlushMs;

    public DiagnosticsService(ModConfig config, RegionManager regions, Path baseDir, Logger log) {
        this.config = config;
        this.regions = regions;
        this.baseDir = baseDir;
        this.log = log;
    }

    public boolean isRunning() {
        return running;
    }

    public Aggregator aggregator() {
        return aggregator;
    }

    public SessionMeta meta() {
        return meta;
    }

    public int trackedCount() {
        return tracker == null ? 0 : tracker.liveCount();
    }

    // ---- Session lifecycle --------------------------------------------------

    public boolean start(MinecraftClient client, String name, String farmMode) {
        if (running) {
            return false;
        }
        ClientWorld world = client.world;
        if (world == null || client.player == null) {
            return false;
        }
        long now = System.currentTimeMillis();

        meta = new SessionMeta();
        meta.setSessionId(UUID.randomUUID().toString());
        meta.setName(name == null || name.isBlank() ? "session" : name.trim());
        meta.setStartEpochMs(now);
        meta.setFarmMode(farmMode == null ? config.defaultFarmMode : farmMode);
        meta.setAnonymized(config.anonymizeReports);
        meta.setModVersion(modVersion());
        meta.setMinecraftVersion(minecraftVersion());
        applyConnectionInfo(client, meta);
        meta.setDimension(world.getRegistryKey().getValue().toString());
        meta.setAfkPoint(client.player.getX(), client.player.getY(), client.player.getZ());
        try {
            meta.setRenderDistanceChunks(client.options.getViewDistance().getValue());
            meta.setSimulationDistanceChunks(client.options.getSimulationDistance().getValue());
        } catch (Exception ignored) {
            // Keep defaults if option access changes.
        }

        tracker = new EntityTracker(config.trackPaths);
        aggregator = new Aggregator(config.sampleIntervalMs(), config.seriesIntervalMs, config.burstWindowMs, config.rateWindowMs());
        aggregator.start(now);
        recorder = new SessionRecorder();

        String dirName = STAMP.format(LocalDateTime.now()) + "_" + sanitize(meta.getName());
        Path sessionDir = baseDir.resolve("sessions").resolve(dirName);
        recorder.open(sessionDir, meta, config.writeJsonl, config.writeCsv, config.writeRegionEvents);
        if (recorder.lastError() != null) {
            log.warn("[mobdiag] recorder open issue: {}", recorder.lastError().toString());
        }

        sessionGameTick = 0;
        tickCounter = 0;
        lastAggMs = now;
        lastFlushMs = now;

        // Seed currently-visible entities as pre-existing (not new arrivals).
        for (Entity e : world.getEntities()) {
            if (!trackable(e, client)) {
                continue;
            }
            EntitySnapshot s = snapshot(e, client, now);
            if (s == null) {
                continue;
            }
            TrackedEntity te = tracker.create(s);
            te.setCurrentRegions(regionsContaining(s.pos()));
        }

        running = true;
        log.info("[mobdiag] session '{}' started in {} ({})", meta.getName(), meta.getDimension(), sessionDir);
        return true;
    }

    public StopResult stop(MinecraftClient client) {
        if (!running) {
            return null;
        }
        long now = System.currentTimeMillis();
        running = false;
        meta.setStopEpochMs(now);
        aggregator.finish();

        SessionSummaryData summary = aggregator.buildSummary();
        DiagnosisResult diag = HypothesisEngine.analyze(summary, meta);
        String report = ReportGenerator.buildMarkdown(meta, summary, diag, meta.isAnonymized());
        recorder.close(meta, summary, report);
        if (recorder.lastError() != null) {
            log.warn("[mobdiag] recorder close issue: {}", recorder.lastError().toString());
        }

        StopResult result = new StopResult(meta, summary, diag, recorder.directory());
        log.info("[mobdiag] session '{}' stopped: {} arrivals, {} removals over {}s",
                meta.getName(), summary.totalArrivals, summary.totalRemovals, (long) summary.observedSeconds);

        tracker = null;
        aggregator = null;
        recorder = null;
        meta = null;
        return result;
    }

    public void addNote(String text) {
        if (running && recorder != null) {
            recorder.note(text, System.currentTimeMillis());
            String existing = meta.getNotes();
            meta.setNotes(existing.isBlank() ? text : existing + " | " + text);
        }
    }

    public void resetAfkPoint(MinecraftClient client) {
        if (running && client.player != null) {
            meta.setAfkPoint(client.player.getX(), client.player.getY(), client.player.getZ());
        }
    }

    // ---- Minecraft event hooks ---------------------------------------------

    public void onEntityLoad(Entity entity, ClientWorld world, MinecraftClient client) {
        if (!running || client.world != world) {
            return;
        }
        if (!trackable(entity, client) || tracker.contains(entity.getId())) {
            return;
        }
        long now = System.currentTimeMillis();
        EntitySnapshot s = snapshot(entity, client, now);
        if (s == null) {
            return;
        }
        TrackedEntity te = tracker.create(s);
        te.setCurrentRegions(regionsContaining(s.pos()));
        aggregator.arrival(te, now);
        recorder.arrival(te, now);
    }

    public void onEntityUnload(Entity entity, ClientWorld world, MinecraftClient client) {
        // Ignore unloads from a different world (e.g. the old dimension's entities
        // unloading during a dimension change), mirroring onEntityLoad — otherwise
        // they would pollute this session's removal/lifetime statistics.
        if (!running || client.world != world) {
            return;
        }
        TrackedEntity te = tracker.remove(entity.getId());
        if (te == null) {
            return;
        }
        long now = System.currentTimeMillis();
        EntitySnapshot s = snapshot(entity, client, now);
        if (s != null) {
            te.update(s);
        }
        String reason = entity.getRemovalReason() != null ? entity.getRemovalReason().name() : null;
        LifecycleClassifier.Result r = LifecycleClassifier.classify(te, reason, meta.trackingEdgeBlocks());
        te.finalizeLifecycle(r.cause(), r.confidence(), r.reason());
        aggregator.removal(te, now);
        recorder.removal(te, now);
    }

    // ---- Per-tick scan ------------------------------------------------------

    public void onClientTick(MinecraftClient client) {
        if (!running) {
            return;
        }
        if (client.world == null || client.player == null) {
            // Disconnected mid-session — close it out cleanly.
            stop(client);
            return;
        }
        if (!client.world.getRegistryKey().getValue().toString().equals(meta.getDimension())) {
            // Dimension changed mid-session — the AFK context is no longer the one
            // being measured, so finish this session rather than mixing dimensions.
            log.info("[mobdiag] dimension changed; stopping session '{}'", meta.getName());
            stop(client);
            return;
        }
        sessionGameTick++;
        tickCounter++;
        if (config.sampleIntervalTicks > 1 && tickCounter % config.sampleIntervalTicks != 0) {
            return;
        }

        long now = System.currentTimeMillis();
        ClientWorld world = client.world;
        List<EntitySnapshot> snaps = new ArrayList<>();

        for (Entity e : world.getEntities()) {
            if (!trackable(e, client)) {
                continue;
            }
            EntitySnapshot s = snapshot(e, client, now);
            if (s == null) {
                continue;
            }
            snaps.add(s);

            TrackedEntity te = tracker.get(s.entityId());
            if (te == null) {
                // Missed its load event — treat as a fresh arrival.
                te = tracker.create(s);
                aggregator.arrival(te, now);
                recorder.arrival(te, now);
            } else {
                te.update(s);
            }
            updateRegions(te, s, now);
        }

        aggregator.tick(now, snaps, regions.regions());

        if (config.writeAggregateSnapshots && now - lastAggMs >= config.aggregateSnapshotIntervalMs) {
            recorder.aggregate(buildAggregateSnapshot(now));
            lastAggMs = now;
        }
        if (now - lastFlushMs >= 10000) {
            recorder.flush();
            lastFlushMs = now;
        }
    }

    private void updateRegions(TrackedEntity te, EntitySnapshot s, long now) {
        if (regions.regions().isEmpty()) {
            return;
        }
        Set<String> current = regionsContaining(s.pos());
        Set<String> previous = te.currentRegions();
        if (!current.equals(previous)) {
            for (Region r : regions.regions()) {
                boolean in = current.contains(r.name());
                boolean was = previous.contains(r.name());
                if (in && !was) {
                    te.enterRegion(r.name(), r.category());
                    recorder.regionEnter(te.entityId(), te.typeId(), te.category().name(), r.name(), r.category(), now);
                } else if (!in && was) {
                    recorder.regionExit(te.entityId(), te.typeId(), te.category().name(), r.name(), r.category(), now);
                }
            }
            te.setCurrentRegions(current);
        }
    }

    private AggregateSnapshot buildAggregateSnapshot(long now) {
        var byCat = aggregator.liveByCategory();
        var byRadius = aggregator.liveByRadius();
        java.util.Map<String, Integer> radiusOut = new java.util.LinkedHashMap<>();
        for (RadiusBucket rb : RadiusBucket.values()) {
            radiusOut.put(rb.label(), byRadius.getOrDefault(rb, 0));
        }
        return new AggregateSnapshot(
                now,
                aggregator.observedSeconds(),
                aggregator.liveTotal(),
                byCat.getOrDefault(MobCategory.HOSTILE, 0),
                byCat.getOrDefault(MobCategory.PASSIVE, 0),
                byCat.getOrDefault(MobCategory.WATER, 0),
                byCat.getOrDefault(MobCategory.AMBIENT, 0),
                byCat.getOrDefault(MobCategory.MISC, 0),
                byCat.getOrDefault(MobCategory.OTHER, 0),
                aggregator.liveMaxChunk(),
                tracker.liveCount(),
                aggregator.arrivalsPerMinuteLive(now),
                aggregator.removalsPerMinuteLive(now),
                new java.util.LinkedHashMap<>(aggregator.liveByType()),
                new java.util.LinkedHashMap<>(aggregator.liveByRegion()),
                radiusOut);
    }

    // ---- Helpers ------------------------------------------------------------

    private boolean trackable(Entity e, MinecraftClient client) {
        if (e == null || e == client.player || e instanceof PlayerEntity) {
            return false;
        }
        boolean living = e instanceof LivingEntity;
        if (!living) {
            return config.includeNonLiving;
        }
        if (!config.includePassive) {
            return categoryOf(e) == MobCategory.HOSTILE;
        }
        return true;
    }

    private EntitySnapshot snapshot(Entity e, MinecraftClient client, long now) {
        double x = e.getX();
        double y = e.getY();
        double z = e.getZ();
        double dist = client.player != null ? Math.sqrt(client.player.squaredDistanceTo(x, y, z)) : 0;
        if (config.maxTrackDistance > 0 && dist > config.maxTrackDistance) {
            return null;
        }
        double health = Double.NaN;
        double maxHealth = Double.NaN;
        boolean dead = false;
        if (e instanceof LivingEntity le) {
            health = le.getHealth();
            maxHealth = le.getMaxHealth();
            dead = health <= 0.0;
        }
        EntityType<?> type = e.getType();
        String typeId = Registries.ENTITY_TYPE.getId(type).toString();
        MobCategory cat = MobCategory.fromSpawnGroupName(type.getSpawnGroup().name());
        String dim = meta != null ? meta.getDimension() : "unknown";
        return new EntitySnapshot(e.getId(), e.getUuidAsString(), typeId, cat,
                new Vec3(x, y, z), dim, dist, health, maxHealth, dead, sessionGameTick, now);
    }

    private MobCategory categoryOf(Entity e) {
        return MobCategory.fromSpawnGroupName(e.getType().getSpawnGroup().name());
    }

    private Set<String> regionsContaining(Vec3 pos) {
        if (regions.regions().isEmpty()) {
            return Set.of();
        }
        Set<String> out = new HashSet<>();
        for (Region r : regions.regions()) {
            if (r.contains(pos)) {
                out.add(r.name());
            }
        }
        return out;
    }

    private static void applyConnectionInfo(MinecraftClient client, SessionMeta meta) {
        if (client.isInSingleplayer()) {
            meta.setConnectionType("singleplayer");
            meta.setServerDescriptor("singleplayer");
            return;
        }
        meta.setConnectionType("multiplayer");
        ServerInfo info = client.getCurrentServerEntry();
        meta.setServerDescriptor(info != null && info.address != null ? info.address : "multiplayer");
    }

    private static String modVersion() {
        return FabricLoader.getInstance().getModContainer("mobdiag")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("dev");
    }

    private static String minecraftVersion() {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("unknown");
    }

    private static String sanitize(String s) {
        String cleaned = s.replaceAll("[^a-zA-Z0-9._-]", "_");
        return cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned;
    }
}
