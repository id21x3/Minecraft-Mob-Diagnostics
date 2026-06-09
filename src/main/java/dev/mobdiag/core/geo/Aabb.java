package dev.mobdiag.core.geo;

/**
 * Axis-aligned bounding box with inclusive-min / inclusive-max semantics over
 * continuous world coordinates. Used to describe user-defined regions. Stored
 * and compared independently of Minecraft's {@code Box}.
 */
public record Aabb(double minX, double minY, double minZ,
                   double maxX, double maxY, double maxZ) {

    public Aabb {
        // Normalise so callers can pass corners in any order.
        if (minX > maxX) { double t = minX; minX = maxX; maxX = t; }
        if (minY > maxY) { double t = minY; minY = maxY; maxY = t; }
        if (minZ > maxZ) { double t = minZ; minZ = maxZ; maxZ = t; }
    }

    /** Build from two arbitrary corner points (block coordinates, inclusive). */
    public static Aabb fromCorners(double x1, double y1, double z1, double x2, double y2, double z2) {
        // Expand to fully cover the two selected blocks (max corner + 1).
        return new Aabb(
                Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2) + 1.0, Math.max(y1, y2) + 1.0, Math.max(z1, z2) + 1.0);
    }

    public boolean contains(double x, double y, double z) {
        return x >= minX && x <= maxX
                && y >= minY && y <= maxY
                && z >= minZ && z <= maxZ;
    }

    public boolean contains(Vec3 p) {
        return contains(p.x(), p.y(), p.z());
    }

    public Vec3 center() {
        return new Vec3((minX + maxX) / 2.0, (minY + maxY) / 2.0, (minZ + maxZ) / 2.0);
    }

    public double sizeX() { return maxX - minX; }
    public double sizeY() { return maxY - minY; }
    public double sizeZ() { return maxZ - minZ; }

    public double volume() {
        return sizeX() * sizeY() * sizeZ();
    }

    public boolean intersects(Aabb o) {
        return minX <= o.maxX && maxX >= o.minX
                && minY <= o.maxY && maxY >= o.minY
                && minZ <= o.maxZ && maxZ >= o.minZ;
    }

    @Override
    public String toString() {
        return String.format("[%.1f,%.1f,%.1f -> %.1f,%.1f,%.1f]", minX, minY, minZ, maxX, maxY, maxZ);
    }
}
