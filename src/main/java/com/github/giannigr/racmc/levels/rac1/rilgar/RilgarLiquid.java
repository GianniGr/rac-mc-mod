package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarWaterMedia.Patch;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Level 05 water occupancy, without any world or FluidState writes. */
public final class RilgarLiquid {
    private static final double SURFACE_EPSILON = .001;
    private static final double BED_SEARCH = 12;
    // Both sides use their locally verified profile. The value does not retain the mesh key.
    private static final Map<TriangleMesh, Geometry> VERIFIED = new WeakHashMap<>();

    private RilgarLiquid() {}

    static synchronized void prepare(Rac1StaticCollision.Result collision, List<Patch> patches) {
        VERIFIED.put(collision.mesh(), new Geometry(collision.waterFaces(), patches));
    }

    private static synchronized Geometry geometry(TriangleMesh mesh) {
        return VERIFIED.get(mesh);
    }

    static void attach(Level level, TriangleMesh mesh) {
        var water = geometry(mesh);
        if (water != null) AuthoredWater.attach(level, new Volume(mesh, water), actor -> false);
    }

    public static double depth(Level level, AABB body) {
        var mesh = RilgarTerrain.mesh(level);
        var water = mesh == null ? null : geometry(mesh);
        return water == null ? 0 : depth(mesh, water, body);
    }

    /** Conservative water envelopes for loaded mechanism checks; ordinary water depth is unchanged. */
    public static Optional<List<AABB>> liftHazards(Level level, AABB region) {
        var mesh = RilgarTerrain.mesh(level);
        var water = mesh == null ? null : geometry(mesh);
        if (water == null) return Optional.empty();
        var hazards = new java.util.LinkedHashSet<AABB>();
        for (var box : water.bayHazards) if (box.intersects(region)) hazards.add(box);
        for (int x = SectionPos.blockToSectionCoord(region.minX); x <= SectionPos.blockToSectionCoord(region.maxX); x++) {
            for (int z = SectionPos.blockToSectionCoord(region.minZ); z <= SectionPos.blockToSectionCoord(region.maxZ); z++) {
                for (var surface : water.tiles.getOrDefault(ChunkPos.asLong(x, z), List.of())) {
                    var box = new AABB(surface.minX, surface.y - BED_SEARCH, surface.minZ,
                            surface.maxX, surface.y, surface.maxZ);
                    if (box.intersects(region)) hazards.add(box);
                }
            }
        }
        return Optional.of(List.copyOf(hazards));
    }

    private static double depth(TriangleMesh mesh, Geometry water, AABB body) {
        var center = body.getCenter();
        double depth = water.depth(mesh, new Vec3(center.x, body.minY, center.z));
        for (double x : new double[]{body.minX, body.maxX}) {
            for (double z : new double[]{body.minZ, body.maxZ}) {
                depth = Math.max(depth, water.depth(mesh, new Vec3(x, body.minY, z)));
            }
        }
        return depth;
    }

    private record Volume(TriangleMesh mesh, Geometry water) implements AuthoredWater.Volume {
        @Override
        public AuthoredWater.Contact contact(AABB body) {
            double depth = RilgarLiquid.depth(mesh, water, body);
            return depth > 0 ? new AuthoredWater.Contact(Math.min(body.getYsize() + 1, depth), Vec3.ZERO) : null;
        }

        @Override
        public boolean contains(Vec3 point) {
            return water.depth(mesh, point) > 0;
        }
    }

    private record Surface(double minX, double minZ, double maxX, double maxZ, double y) {
        boolean covers(Vec3 point) {
            return point.x >= minX && point.x <= maxX && point.z >= minZ && point.z <= maxZ;
        }
    }

    private static final class Geometry {
        final TriangleMesh bay;
        final List<AABB> bayHazards;
        final double bayTop;
        final double maximum;
        final Map<Long, List<Surface>> tiles;

        Geometry(List<Rac1StaticCollision.WaterFace> waterFaces, List<Patch> patches) {
            bay = new TriangleMesh(waterFaces.stream().map(Rac1StaticCollision.WaterFace::triangle).toList());
            bayHazards = waterFaces.stream().map(Rac1StaticCollision.WaterFace::triangle)
                    .map(face -> new AABB(face.a(), face.b()).minmax(new AABB(face.c(), face.c()))
                            .expandTowards(0, -BED_SEARCH, 0)).toList();
            bayTop = waterFaces.stream().mapToDouble(face -> face.triangle().a().y).max().orElse(0) + SURFACE_EPSILON;
            double highest = bayTop;
            var byChunk = new HashMap<Long, List<Surface>>();
            for (var patch : patches) {
                double height = patch.initialSurface();
                if (!Double.isFinite(height)) continue;
                highest = Math.max(highest, RilgarCourseTransform.sourceToWorld(0, 0, height).y);
                // Neighboring scale-2 placements are 16 source units apart. Each h1E
                // word selects a 4x4 grid in source X/Y order.
                double half = 4 * patch.scale();
                double side = half / 2;
                for (int row = 0; row < 4; row++) {
                    for (int col = 0; col < 4; col++) {
                        if ((patch.mask() & 1 << (row * 4 + col)) == 0) continue;
                        double x = patch.x() - half + col * side;
                        double y = patch.y() - half + row * side;
                        var a = RilgarCourseTransform.sourceToWorld(x, y, height);
                        var b = RilgarCourseTransform.sourceToWorld(x + side, y + side, height);
                        var surface = new Surface(a.x, b.z, b.x, a.z, a.y);
                        add(byChunk, surface);
                    }
                }
            }
            byChunk.replaceAll((key, surfaces) -> List.copyOf(surfaces));
            tiles = Map.copyOf(byChunk);
            maximum = highest;
        }

        private static void add(Map<Long, List<Surface>> index, Surface surface) {
            for (int x = SectionPos.blockToSectionCoord(surface.minX); x <= SectionPos.blockToSectionCoord(surface.maxX); x++) {
                for (int z = SectionPos.blockToSectionCoord(surface.minZ); z <= SectionPos.blockToSectionCoord(surface.maxZ); z++) {
                    index.computeIfAbsent(ChunkPos.asLong(x, z), key -> new ArrayList<>()).add(surface);
                }
            }
        }

        double depth(TriangleMesh terrain, Vec3 point) {
            if (point.y < 0 || point.y >= maximum) return 0;
            var from = new Vec3(point.x, bayTop, point.z);
            var bayHit = point.y < bayTop ? bay.clip(from, point).orElse(null) : null;
            double depth = bayHit == null ? 0 : depthBelow(terrain, point, bayHit.point().y);
            var key = ChunkPos.asLong(SectionPos.blockToSectionCoord(point.x), SectionPos.blockToSectionCoord(point.z));
            for (var surface : tiles.getOrDefault(key, List.of())) {
                if (surface.y - point.y > depth && surface.covers(point)) {
                    depth = Math.max(depth, depthBelow(terrain, point, surface.y));
                }
            }
            return depth;
        }

        private static double depthBelow(TriangleMesh terrain, Vec3 point, double top) {
            double bottom = Math.max(0, top - BED_SEARCH);
            if (point.y < bottom || point.y >= top - SURFACE_EPSILON) return 0;
            // A footprint can identify a surface over deep open water. Only use a column
            // for swimming if there is a measured terrain contact beneath that surface.
            var bed = terrain.clip(new Vec3(point.x, top - SURFACE_EPSILON, point.z),
                    new Vec3(point.x, bottom, point.z)).orElse(null);
            if (bed == null || point.y < bed.point().y - SURFACE_EPSILON) return 0;
            return top - point.y;
        }
    }
}
