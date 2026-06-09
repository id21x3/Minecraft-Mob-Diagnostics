package dev.mobdiag.region;

import dev.mobdiag.core.geo.Aabb;
import dev.mobdiag.core.region.Region;
import dev.mobdiag.core.region.RegionCategory;
import dev.mobdiag.util.Json;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads and saves regions as JSON. Boxes are stored as flat 6-element arrays
 * ({@code [minX,minY,minZ,maxX,maxY,maxZ]}) rather than serializing the live
 * {@link Region} object directly, which keeps persistence robust across Gson
 * versions and decoupled from the runtime model.
 */
public final class RegionStore {

    private static final class StoredRegion {
        String name;
        String category;
        List<double[]> boxes = new ArrayList<>();
    }

    private static final class RegionFile {
        List<StoredRegion> regions = new ArrayList<>();
    }

    private RegionStore() {
    }

    public static List<Region> load(Path file) {
        List<Region> out = new ArrayList<>();
        if (!Files.exists(file)) {
            return out;
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            RegionFile rf = Json.PRETTY.fromJson(r, RegionFile.class);
            if (rf == null || rf.regions == null) {
                return out;
            }
            for (StoredRegion sr : rf.regions) {
                if (sr == null || sr.name == null) {
                    continue;
                }
                Region region = new Region(sr.name, RegionCategory.fromString(sr.category));
                if (sr.boxes != null) {
                    for (double[] b : sr.boxes) {
                        if (b != null && b.length == 6) {
                            region.addBox(new Aabb(b[0], b[1], b[2], b[3], b[4], b[5]));
                        }
                    }
                }
                out.add(region);
            }
        } catch (Exception e) {
            // Corrupt file -> start empty; caller logs.
        }
        return out;
    }

    public static void save(Path file, List<Region> regions) {
        RegionFile rf = new RegionFile();
        for (Region region : regions) {
            StoredRegion sr = new StoredRegion();
            sr.name = region.name();
            sr.category = region.category().name();
            for (Aabb b : region.boxes()) {
                sr.boxes.add(new double[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
            }
            rf.regions.add(sr);
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                Json.PRETTY.toJson(rf, w);
            }
        } catch (IOException e) {
            // Non-fatal; caller logs.
        }
    }
}
