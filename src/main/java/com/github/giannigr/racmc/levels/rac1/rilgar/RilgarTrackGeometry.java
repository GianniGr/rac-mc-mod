package com.github.giannigr.racmc.levels.rac1.rilgar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Builds native collision pieces from authored edges and heights in Minecraft world space. */
final class RilgarTrackGeometry {
    private static final int HORIZONTAL_STEPS = 4;
    private static final int VERTICAL_STEPS = 8;
    private static final double EPSILON = 1.0E-8;

    private final Map<Long, List<Patch>> patchesByChunk;
    private final Map<Long, Map<BlockPos, VoxelShape>> piecesByChunk = new ConcurrentHashMap<>();
    private final BlockPos min;
    private final BlockPos max;

    RilgarTrackGeometry(List<Patch> patches) {
        if (patches.isEmpty()) {
            throw new IllegalArgumentException("The course needs at least one solid patch");
        }
        var index = new HashMap<Long, List<Patch>>();
        var lower = new BlockPos.MutableBlockPos(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var upper = new BlockPos.MutableBlockPos(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
        for (Patch patch : patches) {
            lower.set(Math.min(lower.getX(), Mth.floor(patch.minX())),
                    Math.min(lower.getY(), Mth.floor(patch.minY())), Math.min(lower.getZ(), Mth.floor(patch.minZ())));
            upper.set(Math.max(upper.getX(), Mth.ceil(patch.maxX())),
                    Math.max(upper.getY(), Mth.ceil(patch.maxY())), Math.max(upper.getZ(), Mth.ceil(patch.maxZ())));
            for (int x = chunkAt(patch.minX()); x <= chunkAt(patch.maxX()); x++) {
                for (int z = chunkAt(patch.minZ()); z <= chunkAt(patch.maxZ()); z++) {
                    index.computeIfAbsent(ChunkPos.asLong(x, z), ignored -> new ArrayList<>()).add(patch);
                }
            }
        }
        patchesByChunk = Map.copyOf(index);
        min = lower.immutable();
        max = upper.immutable();
    }

    BoundingBox bounds() {
        return BoundingBox.fromCorners(min, max);
    }

    VoxelShape shape(BlockPos pos) {
        return pieces(ChunkPos.asLong(pos)).getOrDefault(pos, Shapes.empty());
    }

    Map<BlockPos, VoxelShape> pieces(ChunkPos pos) {
        return pieces(pos.toLong());
    }

    private Map<BlockPos, VoxelShape> pieces(long chunk) {
        var patches = patchesByChunk.get(chunk);
        if (patches == null) {
            return Map.of();
        }
        return piecesByChunk.computeIfAbsent(chunk, key -> rasterize(new ChunkPos(key), patches));
    }

    private static Map<BlockPos, VoxelShape> rasterize(ChunkPos chunk, List<Patch> patches) {
        var cells = new HashMap<BlockPos, List<VoxelShape>>();
        int firstX = chunk.getMinBlockX() * HORIZONTAL_STEPS;
        int firstZ = chunk.getMinBlockZ() * HORIZONTAL_STEPS;
        int lastX = (chunk.getMaxBlockX() + 1) * HORIZONTAL_STEPS - 1;
        int lastZ = (chunk.getMaxBlockZ() + 1) * HORIZONTAL_STEPS - 1;
        for (Patch patch : patches) {
            int minX = Math.max(firstX, Mth.floor(patch.minX() * HORIZONTAL_STEPS));
            int minZ = Math.max(firstZ, Mth.floor(patch.minZ() * HORIZONTAL_STEPS));
            int maxX = Math.min(lastX, Mth.floor(patch.maxX() * HORIZONTAL_STEPS));
            int maxZ = Math.min(lastZ, Mth.floor(patch.maxZ() * HORIZONTAL_STEPS));
            patch.rasterize(cells, minX, minZ, maxX, maxZ);
        }
        var pieces = new HashMap<BlockPos, VoxelShape>();
        cells.forEach((pos, boxes) -> pieces.put(pos, Shapes.or(Shapes.empty(), boxes.toArray(VoxelShape[]::new))));
        return Map.copyOf(pieces);
    }

    private static int chunkAt(double coordinate) {
        return Math.floorDiv(Mth.floor(coordinate), 16);
    }

    private static void addColumn(Map<BlockPos, List<VoxelShape>> cells, int x, int z, double bottom, double top) {
        int low = Mth.floor(bottom * VERTICAL_STEPS);
        int high = Mth.floor(top * VERTICAL_STEPS + 0.5);
        if (high <= low) {
            return;
        }
        int blockX = Math.floorDiv(x, HORIZONTAL_STEPS);
        int blockZ = Math.floorDiv(z, HORIZONTAL_STEPS);
        double x0 = Math.floorMod(x, HORIZONTAL_STEPS) / (double) HORIZONTAL_STEPS;
        double z0 = Math.floorMod(z, HORIZONTAL_STEPS) / (double) HORIZONTAL_STEPS;
        double x1 = x0 + 1.0 / HORIZONTAL_STEPS;
        double z1 = z0 + 1.0 / HORIZONTAL_STEPS;
        for (int y = Math.floorDiv(low, VERTICAL_STEPS); y <= Math.floorDiv(high - 1, VERTICAL_STEPS); y++) {
            int base = y * VERTICAL_STEPS;
            double y0 = Math.max(0, low - base) / (double) VERTICAL_STEPS;
            double y1 = Math.min(VERTICAL_STEPS, high - base) / (double) VERTICAL_STEPS;
            cells.computeIfAbsent(new BlockPos(blockX, y, blockZ), ignored -> new ArrayList<>())
                    .add(Shapes.box(x0, y0, z0, x1, y1, z1));
        }
    }

    /** A local solid with separately authored bottom and top; stacked patches can share X/Z. */
    record Patch(Edge a, Edge b, Edge c) {
        Patch {
            if (Math.abs(cross(a, b, c.x, c.z)) < EPSILON) {
                throw new IllegalArgumentException("Track patch needs a nonzero horizontal footprint");
            }
        }

        static Patch deck(Vec3 a, Vec3 b, Vec3 c, double depth) {
            return new Patch(Edge.deck(a, depth), Edge.deck(b, depth), Edge.deck(c, depth));
        }

        private double minX() { return Math.min(a.x, Math.min(b.x, c.x)); }
        private double maxX() { return Math.max(a.x, Math.max(b.x, c.x)); }
        private double minZ() { return Math.min(a.z, Math.min(b.z, c.z)); }
        private double maxZ() { return Math.max(a.z, Math.max(b.z, c.z)); }
        private double minY() { return Math.min(a.bottom, Math.min(b.bottom, c.bottom)); }
        private double maxY() { return Math.max(a.top, Math.max(b.top, c.top)); }

        private void rasterize(Map<BlockPos, List<VoxelShape>> cells, int minX, int minZ, int maxX, int maxZ) {
            double area = cross(a, b, c.x, c.z);
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    double centerX = (x + 0.5) / HORIZONTAL_STEPS;
                    double centerZ = (z + 0.5) / HORIZONTAL_STEPS;
                    double u = cross(b, c, centerX, centerZ) / area;
                    double v = cross(c, a, centerX, centerZ) / area;
                    double w = 1 - u - v;
                    if (u >= -EPSILON && v >= -EPSILON && w >= -EPSILON) {
                        addColumn(cells, x, z, u * a.bottom + v * b.bottom + w * c.bottom,
                                u * a.top + v * b.top + w * c.top);
                    }
                }
            }
        }

        private static double cross(Edge from, Edge to, double x, double z) {
            return (to.x - from.x) * (z - from.z) - (to.z - from.z) * (x - from.x);
        }
    }

    record Edge(double x, double z, double bottom, double top) {
        Edge {
            if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(bottom)
                    || !Double.isFinite(top) || top <= bottom) {
                throw new IllegalArgumentException("Invalid track patch edge");
            }
        }

        private static Edge deck(Vec3 surface, double depth) {
            return new Edge(surface.x, surface.z, surface.y - depth, surface.y);
        }
    }
}
