package com.github.giannigr.racmc.novalis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Independently authored central lane, contained entirely in chunk (0, 0). */
final class NovalisRoomLayout {
    // Round the sampled central floor and roof to the nearest 1/32 block.
    static final double FLOOR = 65;
    static final double ROOF = 67.84375;
    static final double PAD_TOP = FLOOR + 0.125;
    static final double PAD_RADIUS = 0.58;
    static final Vec3 ARRIVAL = NovalisGoldRoom.sourceToWorld(250.33, 135.40, 54.468517);
    static final float ARRIVAL_YAW = (float) Math.toDegrees(Math.atan2(
            ARRIVAL.x - NovalisGoldRoom.PAD_POSITION.x, NovalisGoldRoom.PAD_POSITION.z - ARRIVAL.z));
    private static final List<AABB> LANE = List.of(
            new AABB(5.5, FLOOR, 3.5, 8, ROOF, 6.5),
            new AABB(6, FLOOR, 5.5, 9, ROOF, 8.5),
            new AABB(7, FLOOR, 7, 9.5, ROOF, 9.5));
    private static final List<AABB> PAD = makePad();

    // These indexes are block-state values persisted in chunks. Keep traversal order stable.
    static final List<Piece> PIECES;
    static final Map<BlockPos, Integer> CELLS;

    static {
        List<Piece> pieces = new ArrayList<>();
        Map<PieceBoxes, Integer> indexes = new LinkedHashMap<>();
        Map<BlockPos, Integer> cells = new LinkedHashMap<>();
        for (BlockPos cursor : BlockPos.betweenClosed(5, 64, 3, 10, 68, 10)) {
            BlockPos pos = cursor.immutable();
            PieceBoxes boxes = boxesAt(pos);
            int index = indexes.computeIfAbsent(boxes, key -> {
                var collision = shape(key.solids);
                var pad = shape(key.pad);
                pieces.add(new Piece(Shapes.or(collision, pad), pad));
                return pieces.size() - 1;
            });
            cells.put(pos, index);
        }
        PIECES = List.copyOf(pieces);
        CELLS = Collections.unmodifiableMap(cells);
    }

    private NovalisRoomLayout() {}

    private static PieceBoxes boxesAt(BlockPos pos) {
        List<AABB> solids = new ArrayList<>();
        for (int tileX = 0; tileX < 2; tileX++) {
            for (int tileZ = 0; tileZ < 2; tileZ++) {
                double x = tileX * 0.5;
                double z = tileZ * 0.5;
                if (!onLane(pos.getX() + x + 0.25, pos.getZ() + z + 0.25) || pos.getY() < FLOOR) {
                    solids.add(new AABB(x, 0, z, x + 0.5, 1, z + 0.5));
                } else if (pos.getY() + 1 > ROOF) {
                    solids.add(new AABB(x, Math.max(0, ROOF - pos.getY()), z, x + 0.5, 1, z + 0.5));
                }
            }
        }
        AABB cell = new AABB(pos);
        List<AABB> pad = PAD.stream().filter(cell::intersects)
                .map(box -> box.intersect(cell).move(-pos.getX(), -pos.getY(), -pos.getZ())).toList();
        return new PieceBoxes(solids, pad);
    }

    private static boolean onLane(double x, double z) {
        return LANE.stream().anyMatch(box -> box.contains(x, FLOOR, z));
    }

    static boolean admits(AABB body) {
        if (!(body.minX >= 5.5 && body.maxX <= 9.5 && body.minZ >= 3.5 && body.maxZ <= 9.5
                && body.minY >= FLOOR - 1e-6 && body.maxY <= ROOF + 1e-6)) {
            return false;
        }
        for (int x = (int) Math.floor(body.minX * 2); x < Math.ceil(body.maxX * 2); x++) {
            for (int z = (int) Math.floor(body.minZ * 2); z < Math.ceil(body.maxZ * 2); z++) {
                if (!onLane((x + 0.5) * 0.5, (z + 0.5) * 0.5)) {
                    return false;
                }
            }
        }
        return true;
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
            shape = Shapes.or(shape, Shapes.create(box));
        }
        return shape;
    }

    record Piece(VoxelShape collision, VoxelShape pad) {}

    private record PieceBoxes(List<AABB> solids, List<AABB> pad) {}
}
