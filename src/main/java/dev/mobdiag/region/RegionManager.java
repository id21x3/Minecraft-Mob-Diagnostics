package dev.mobdiag.region;

import dev.mobdiag.core.geo.Aabb;
import dev.mobdiag.core.region.Region;
import dev.mobdiag.core.region.RegionCategory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Runtime owner of the user's regions plus a two-corner selection workflow. It is
 * Minecraft-independent — the command/GUI layer feeds it block coordinates (from
 * the player's position or the block they are looking at) and it builds boxes.
 */
public final class RegionManager {

    private final List<Region> regions = new ArrayList<>();
    private Path file;

    private double[] pos1;
    private double[] pos2;

    public void load(Path file) {
        this.file = file;
        regions.clear();
        regions.addAll(RegionStore.load(file));
    }

    public void save() {
        if (file != null) {
            RegionStore.save(file, regions);
        }
    }

    public List<Region> regions() {
        return regions;
    }

    public Optional<Region> get(String name) {
        return regions.stream().filter(r -> r.name().equalsIgnoreCase(name)).findFirst();
    }

    public void setPos1(double x, double y, double z) {
        pos1 = new double[]{x, y, z};
    }

    public void setPos2(double x, double y, double z) {
        pos2 = new double[]{x, y, z};
    }

    public boolean hasSelection() {
        return pos1 != null && pos2 != null;
    }

    public double[] pos1() {
        return pos1;
    }

    public double[] pos2() {
        return pos2;
    }

    public void clearSelection() {
        pos1 = null;
        pos2 = null;
    }

    /**
     * Add the current selection as a box to a region (creating it if needed),
     * then clear the selection. Returns the region, or empty if no selection.
     */
    public Optional<Region> addBoxFromSelection(String name, RegionCategory category) {
        if (!hasSelection()) {
            return Optional.empty();
        }
        Aabb box = Aabb.fromCorners(pos1[0], pos1[1], pos1[2], pos2[0], pos2[1], pos2[2]);
        Region region = get(name).orElse(null);
        if (region == null) {
            region = new Region(name, category);
            regions.add(region);
        } else {
            region.setCategory(category);
        }
        region.addBox(box);
        clearSelection();
        save();
        return Optional.of(region);
    }

    /** Add an explicit box (used by the command form that types coordinates). */
    public Region addBox(String name, RegionCategory category, Aabb box) {
        Region region = get(name).orElse(null);
        if (region == null) {
            region = new Region(name, category);
            regions.add(region);
        } else {
            region.setCategory(category);
        }
        region.addBox(box);
        save();
        return region;
    }

    public boolean remove(String name) {
        boolean removed = regions.removeIf(r -> r.name().equalsIgnoreCase(name));
        if (removed) {
            save();
        }
        return removed;
    }

    public void clearAll() {
        regions.clear();
        save();
    }
}
