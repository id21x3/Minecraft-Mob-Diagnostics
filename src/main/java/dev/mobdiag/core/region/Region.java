package dev.mobdiag.core.region;

import dev.mobdiag.core.geo.Aabb;
import dev.mobdiag.core.geo.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A named user-defined region: a functional role plus one or more axis-aligned
 * boxes. This is a pure <em>definition</em> (serializable, no runtime counters);
 * live occupancy statistics are accumulated separately by the aggregator so that
 * persistence and measurement never get tangled.
 */
public final class Region {

    private String name;
    private RegionCategory category;
    private final List<Aabb> boxes = new ArrayList<>();

    public Region(String name, RegionCategory category) {
        this.name = name;
        this.category = category;
    }

    public Region(String name, RegionCategory category, List<Aabb> boxes) {
        this.name = name;
        this.category = category;
        if (boxes != null) {
            this.boxes.addAll(boxes);
        }
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public RegionCategory category() {
        return category;
    }

    public void setCategory(RegionCategory category) {
        this.category = category;
    }

    public List<Aabb> boxes() {
        return boxes;
    }

    public void addBox(Aabb box) {
        boxes.add(box);
    }

    public boolean contains(double x, double y, double z) {
        for (Aabb box : boxes) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    public boolean contains(Vec3 p) {
        return contains(p.x(), p.y(), p.z());
    }

    public boolean isEmpty() {
        return boxes.isEmpty();
    }

    public double totalVolume() {
        double v = 0;
        for (Aabb box : boxes) {
            v += box.volume();
        }
        return v;
    }

    /** True if mobs inside this region are part of the spawn->kill pipeline. */
    public boolean isPipelineRegion() {
        return category != RegionCategory.IGNORED && category != RegionCategory.STORAGE;
    }
}
