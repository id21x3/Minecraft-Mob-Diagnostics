package dev.mobdiag.core.session;

/**
 * Descriptive metadata for one recording session. Serialized to a
 * {@code meta.json} alongside the event/aggregate files so the offline analyzer
 * and report generator have full context: where the AFK point was, what farm
 * was being tested, which world/server, and any user notes.
 *
 * <p>Coordinates and the server descriptor can be redacted when
 * {@link #anonymized} is set, supporting the project's privacy principle.</p>
 */
public final class SessionMeta {

    private String sessionId = "";
    private String name = "session";

    /** Free-form server/world descriptor, e.g. "play.example.net" or "singleplayer:MyWorld". */
    private String serverDescriptor = "unknown";
    /** "singleplayer", "multiplayer", or "unknown" — observed, not inferred about software. */
    private String connectionType = "unknown";
    private String dimension = "unknown";

    // AFK / observation point.
    private double afkX;
    private double afkY;
    private double afkZ;
    private boolean afkPointSet;

    private long startEpochMs;
    private long stopEpochMs;

    /** User label for the farm/configuration under test (e.g. "wither skeleton, top platform"). */
    private String farmMode = "";
    private String notes = "";

    private String minecraftVersion = "";
    private String modVersion = "";
    private int renderDistanceChunks = 12;
    private int simulationDistanceChunks = -1;

    private boolean anonymized;

    public SessionMeta() {
    }

    public long durationMs() {
        long end = stopEpochMs > 0 ? stopEpochMs : System.currentTimeMillis();
        return Math.max(0, end - startEpochMs);
    }

    public double durationSeconds() {
        return durationMs() / 1000.0;
    }

    /** Estimated tracking-range edge in blocks, derived from render distance. */
    public double trackingEdgeBlocks() {
        return Math.max(16, renderDistanceChunks) * 16.0;
    }

    public void setAfkPoint(double x, double y, double z) {
        this.afkX = x;
        this.afkY = y;
        this.afkZ = z;
        this.afkPointSet = true;
    }

    // ---- Accessors ----------------------------------------------------------

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getServerDescriptor() { return serverDescriptor; }
    public void setServerDescriptor(String serverDescriptor) { this.serverDescriptor = serverDescriptor; }
    public String getConnectionType() { return connectionType; }
    public void setConnectionType(String connectionType) { this.connectionType = connectionType; }
    public String getDimension() { return dimension; }
    public void setDimension(String dimension) { this.dimension = dimension; }
    public double getAfkX() { return afkX; }
    public double getAfkY() { return afkY; }
    public double getAfkZ() { return afkZ; }
    public boolean isAfkPointSet() { return afkPointSet; }
    public long getStartEpochMs() { return startEpochMs; }
    public void setStartEpochMs(long startEpochMs) { this.startEpochMs = startEpochMs; }
    public long getStopEpochMs() { return stopEpochMs; }
    public void setStopEpochMs(long stopEpochMs) { this.stopEpochMs = stopEpochMs; }
    public String getFarmMode() { return farmMode; }
    public void setFarmMode(String farmMode) { this.farmMode = farmMode; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getMinecraftVersion() { return minecraftVersion; }
    public void setMinecraftVersion(String minecraftVersion) { this.minecraftVersion = minecraftVersion; }
    public String getModVersion() { return modVersion; }
    public void setModVersion(String modVersion) { this.modVersion = modVersion; }
    public int getRenderDistanceChunks() { return renderDistanceChunks; }
    public void setRenderDistanceChunks(int renderDistanceChunks) { this.renderDistanceChunks = renderDistanceChunks; }
    public int getSimulationDistanceChunks() { return simulationDistanceChunks; }
    public void setSimulationDistanceChunks(int simulationDistanceChunks) { this.simulationDistanceChunks = simulationDistanceChunks; }
    public boolean isAnonymized() { return anonymized; }
    public void setAnonymized(boolean anonymized) { this.anonymized = anonymized; }
}
