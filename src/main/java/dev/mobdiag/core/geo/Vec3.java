package dev.mobdiag.core.geo;

/**
 * A minimal immutable 3D point in world space, deliberately decoupled from
 * Minecraft's {@code Vec3d} so the core domain (and its serialization) carries
 * no Minecraft dependency. The Fabric integration layer converts to/from
 * Minecraft positions at the edge.
 */
public record Vec3(double x, double y, double z) {

    public static final Vec3 ZERO = new Vec3(0, 0, 0);

    public double distanceTo(Vec3 other) {
        return Math.sqrt(squaredDistanceTo(other));
    }

    public double squaredDistanceTo(Vec3 other) {
        double dx = x - other.x;
        double dy = y - other.y;
        double dz = z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public double horizontalDistanceTo(Vec3 other) {
        double dx = x - other.x;
        double dz = z - other.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    public int blockX() {
        return (int) Math.floor(x);
    }

    public int blockY() {
        return (int) Math.floor(y);
    }

    public int blockZ() {
        return (int) Math.floor(z);
    }

    public int chunkX() {
        return blockX() >> 4;
    }

    public int chunkZ() {
        return blockZ() >> 4;
    }

    @Override
    public String toString() {
        return String.format("%.2f, %.2f, %.2f", x, y, z);
    }
}
