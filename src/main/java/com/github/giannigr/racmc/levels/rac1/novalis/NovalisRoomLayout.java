package com.github.giannigr.racmc.levels.rac1.novalis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Native state palette for the whole room, with the original lane pieces retained verbatim. */
final class NovalisRoomLayout {
    // Round the sampled central floor and roof to the nearest 1/32 block.
    static final double FLOOR = (double) NovalisRoomProfile.FLOOR / NovalisRoomProfile.ELEVATION_STEPS;
    static final double ROOF = (double) NovalisRoomProfile.ROOF / NovalisRoomProfile.ELEVATION_STEPS;
    static final double PAD_TOP = FLOOR + 0.125;
    static final double PAD_RADIUS = 0.58;
    static final Vec3 ARRIVAL = NovalisGoldRoom.sourceToWorld(250.33, 135.40, 54.468517);
    // The verified shell is slightly above the rounded native floor (Y 65.0001165).
    static final Vec3 ORIGINAL_ARRIVAL = ARRIVAL.add(0, .001, 0);
    static final float ARRIVAL_YAW = (float) Math.toDegrees(Math.atan2(
            ARRIVAL.x - NovalisGoldRoom.PAD_POSITION.x, NovalisGoldRoom.PAD_POSITION.z - ARRIVAL.z));
    private static final List<AABB> LEGACY_LANE = List.of(
            new AABB(5.5, FLOOR, 3.5, 8, ROOF, 6.5),
            new AABB(6, FLOOR, 5.5, 9, ROOF, 8.5),
            new AABB(7, FLOOR, 7, 9.5, ROOF, 9.5));
    private static final List<AABB> PAD = makePad();

    // These indexes are block-state values persisted in chunks. Keep traversal order stable.
    static final List<Piece> PIECES;
    static final Map<BlockPos, Integer> LEGACY_CELLS;
    static final Map<BlockPos, Integer> CELLS;
    static final Map<BlockPos, Integer> ORIGINAL_PAD_CELLS;
    static final Set<ChunkPos> CHUNKS;

    static {
        List<Piece> pieces = new ArrayList<>();
        Map<PieceBoxes, Integer> indexes = new LinkedHashMap<>();
        Map<BlockPos, Integer> legacy = new LinkedHashMap<>();
        for (BlockPos cursor : BlockPos.betweenClosed(5, 64, 3, 10, 68, 10)) {
            BlockPos pos = cursor.immutable();
            legacy.put(pos, pieceIndex(legacyBoxes(pos), indexes, pieces));
        }
        LEGACY_CELLS = Collections.unmodifiableMap(legacy);
        Map<BlockPos, Integer> cells = new LinkedHashMap<>();
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (int z = NovalisRoomProfile.MIN_Z; z < NovalisRoomProfile.MAX_Z; z++) {
            for (int x = NovalisRoomProfile.MIN_X; x < NovalisRoomProfile.MAX_X; x++) {
                var tiles = tiles(x, z);
                for (int y = NovalisRoomProfile.BASE_Y; y < NovalisRoomProfile.TOP_Y; y++) {
                    var pos = new BlockPos(x, y, z);
                    cells.put(pos, pieceIndex(roomBoxes(pos, tiles), indexes, pieces));
                }
                chunks.add(new ChunkPos(x >> 4, z >> 4));
            }
        }
        CELLS = Collections.unmodifiableMap(cells);
        CHUNKS = Collections.unmodifiableSet(chunks);
        // Append pad-only shapes after every persisted native and legacy state.
        Map<BlockPos, Integer> pad = new LinkedHashMap<>();
        for (BlockPos pos : CELLS.keySet()) {
            var boxes = padAt(pos);
            if (!boxes.isEmpty()) pad.put(pos, pieceIndex(new PieceBoxes(List.of(), boxes), indexes, pieces));
        }
        ORIGINAL_PAD_CELLS = Collections.unmodifiableMap(pad);
        PIECES = List.copyOf(pieces);
    }

    private NovalisRoomLayout() {}

    static Map<BlockPos, Integer> cells(Level level) {
        return NovalisGoldRoom.original(level) ? ORIGINAL_PAD_CELLS : CELLS;
    }

    static Vec3 arrival(Level level) {
        return NovalisGoldRoom.original(level) ? ORIGINAL_ARRIVAL : ARRIVAL;
    }

    private static int pieceIndex(PieceBoxes boxes, Map<PieceBoxes, Integer> indexes, List<Piece> pieces) {
        return indexes.computeIfAbsent(boxes, key -> {
            var collision = shape(key.solids);
            var pad = shape(key.pad);
            pieces.add(new Piece(Shapes.or(collision, pad), pad));
            return pieces.size() - 1;
        });
    }

    private static PieceBoxes legacyBoxes(BlockPos pos) {
        List<AABB> solids = new ArrayList<>();
        for (int tileX = 0; tileX < 2; tileX++) {
            for (int tileZ = 0; tileZ < 2; tileZ++) {
                double x = tileX * 0.5;
                double z = tileZ * 0.5;
                if (!onLegacyLane(pos.getX() + x + 0.25, pos.getZ() + z + 0.25) || pos.getY() < FLOOR) {
                    solids.add(new AABB(x, 0, z, x + 0.5, 1, z + 0.5));
                } else if (pos.getY() + 1 > ROOF) {
                    solids.add(new AABB(x, Math.max(0, ROOF - pos.getY()), z, x + 0.5, 1, z + 0.5));
                }
            }
        }
        return new PieceBoxes(solids, padAt(pos));
    }

    private static boolean onLegacyLane(double x, double z) {
        return LEGACY_LANE.stream().anyMatch(box -> box.contains(x, FLOOR, z));
    }

    private static NovalisRoomProfile.Column[][] tiles(int x, int z) {
        int grid = NovalisRoomProfile.GRID;
        var tiles = new NovalisRoomProfile.Column[grid][grid];
        for (int row = 0; row < grid; row++) {
            for (int column = 0; column < grid; column++) {
                tiles[row][column] = NovalisRoomProfile.column(x + (column + 0.5) / grid, z + (row + 0.5) / grid);
            }
        }
        return tiles;
    }

    private static PieceBoxes roomBoxes(BlockPos pos, NovalisRoomProfile.Column[][] tiles) {
        List<AABB> solids = new ArrayList<>();
        int grid = NovalisRoomProfile.GRID;
        double vertical = NovalisRoomProfile.ELEVATION_STEPS;
        for (int z = 0; z < grid; z++) {
            int start = 0;
            while (start < grid) {
                var profile = tiles[z][start].atY(pos.getY());
                int end = start + 1;
                while (end < grid && profile.equals(tiles[z][end].atY(pos.getY()))) {
                    end++;
                }
                double minX = (double) start / grid;
                double maxX = (double) end / grid;
                double minZ = (double) z / grid;
                double maxZ = (double) (z + 1) / grid;
                if (profile.lowerTop() >= profile.upperBottom()) {
                    solids.add(new AABB(minX, 0, minZ, maxX, 1, maxZ));
                } else {
                    if (profile.lowerTop() > 0) {
                        solids.add(new AABB(minX, 0, minZ, maxX, profile.lowerTop() / vertical, maxZ));
                    }
                    if (profile.upperBottom() < vertical) {
                        solids.add(new AABB(minX, profile.upperBottom() / vertical, minZ, maxX, 1, maxZ));
                    }
                }
                start = end;
            }
        }
        return new PieceBoxes(solids, padAt(pos));
    }

    private static List<AABB> padAt(BlockPos pos) {
        AABB cell = new AABB(pos);
        return PAD.stream().filter(cell::intersects)
                .map(box -> box.intersect(cell).move(-pos.getX(), -pos.getY(), -pos.getZ())).toList();
    }

    static boolean admits(AABB body) {
        return body.minX >= NovalisRoomProfile.MIN_X && body.maxX <= NovalisRoomProfile.MAX_X
                && body.minZ >= NovalisRoomProfile.MIN_Z && body.maxZ <= NovalisRoomProfile.MAX_Z
                && body.minY >= FLOOR - 1e-6 && body.maxY <= ROOF + 1e-6;
    }

    /** Inscribed horizontal strips, with every corner inside the authored disk. */
    private static List<AABB> makePad() {
        Vec3 center = NovalisGoldRoom.PAD_POSITION;
        List<AABB> boxes = new ArrayList<>();
        int rows = (int) (PAD_RADIUS * 32);
        for (int row = -rows; row < rows; row++) {
            double near = row / 32.0;
            double far = (row + 1) / 32.0;
            double edge = Math.max(Math.abs(near), Math.abs(far));
            double halfWidth = Math.sqrt(PAD_RADIUS * PAD_RADIUS - edge * edge);
            boxes.add(new AABB(center.x - halfWidth, FLOOR, center.z + near,
                    center.x + halfWidth, PAD_TOP, center.z + far));
        }
        return List.copyOf(boxes);
    }

    static boolean supportedOnPad(AABB body) {
        // Feet must be at the top and the player's center must be over actual pad support.
        return Math.abs(body.minY - PAD_TOP) < 1e-5
                && PAD.stream().anyMatch(box -> box.contains(body.getCenter().x, FLOOR, body.getCenter().z));
    }

    private static VoxelShape shape(List<AABB> boxes) {
        VoxelShape shape = Shapes.empty();
        for (AABB box : boxes) {
            shape = Shapes.joinUnoptimized(shape, Shapes.create(box), BooleanOp.OR);
        }
        return shape.optimize();
    }

    record Piece(VoxelShape collision, VoxelShape pad) {}

    private record PieceBoxes(List<AABB> solids, List<AABB> pad) {}
}
