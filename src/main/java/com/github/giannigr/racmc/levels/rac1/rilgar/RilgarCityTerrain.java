package com.github.giannigr.racmc.levels.rac1.rilgar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Native platforms, lanes and shafts authored in world space. This layout never reads media. */
final class RilgarCityTerrain {
    private static final BlockState QUAY = Blocks.POLISHED_ANDESITE.defaultBlockState();
    private static final BlockState ROAD = Blocks.SMOOTH_STONE.defaultBlockState();
    private static final BlockState PAVEMENT = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState WALL = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    private static final BlockState SEWER = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
    private static final BlockState RIM = Blocks.CUT_COPPER.defaultBlockState();
    private static final BlockState LIGHT = Blocks.SEA_LANTERN.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final RilgarTrackGeometry TRACK = RilgarTrackLayout.GEOMETRY;
    private static final Map<Long, Map<BlockPos, BlockState>> CELLS = new ConcurrentHashMap<>();
    private static final Map<Long, List<Volume>> VOLUMES = layout();

    private RilgarCityTerrain() {}

    static boolean hasFeatures(ChunkPos chunk) {
        return VOLUMES.containsKey(chunk.toLong());
    }

    static Map<BlockPos, BlockState> cells(ChunkPos chunk) {
        var features = VOLUMES.get(chunk.toLong());
        return features == null ? Map.of() : CELLS.computeIfAbsent(chunk.toLong(), key -> rasterize(chunk, features));
    }

    private static Map<BlockPos, BlockState> rasterize(ChunkPos chunk, List<Volume> features) {
        var cells = new HashMap<BlockPos, BlockState>();
        for (var feature : features) {
            for (int x = Math.max(feature.x0, chunk.getMinBlockX()); x <= Math.min(feature.x1, chunk.getMaxBlockX()); x++) {
                for (int z = Math.max(feature.z0, chunk.getMinBlockZ()); z <= Math.min(feature.z1, chunk.getMaxBlockZ()); z++) {
                    for (int y = feature.y0; y <= feature.y1; y++) {
                        cells.put(new BlockPos(x, y, z), feature.state);
                    }
                }
            }
        }
        // A city feature may pass over or under a course footprint, but not inside the
        // clearance of its slabs, rails or rideable air immediately above them.
        cells.keySet().removeIf(RilgarCityTerrain::nearTrack);
        return Map.copyOf(cells);
    }

    private static boolean nearTrack(BlockPos pos) {
        var probe = new BlockPos.MutableBlockPos();
        for (int x = pos.getX() - 1; x <= pos.getX() + 1; x++) {
            for (int z = pos.getZ() - 1; z <= pos.getZ() + 1; z++) {
                for (int y = pos.getY() - 4; y <= pos.getY() + 2; y++) {
                    if (!TRACK.shape(probe.set(x, y, z)).isEmpty()) return true;
                }
            }
        }
        return false;
    }

    private static Map<Long, List<Volume>> layout() {
        var city = new Builder();
        waterfront(city);
        eastDistrict(city);
        upperPlaza(city);
        sewer(city);
        return Map.copyOf(city.chunks);
    }

    private static void waterfront(Builder city) {
        // Ship island; the taxi deck is one block lower and stops short of its overhanging chassis.
        city.deck(64, 129, 83, 140, 55, QUAY);
        city.deck(71, 132, 87, 138, 55, QUAY);
        city.deck(64, 128, 69, 128, 54, QUAY);
        city.stairs(64, 128, 69, 128, 54, Direction.SOUTH);
        city.deck(63, 124, 69, 127, 54, QUAY);
        city.deck(60, 123, 66, 126, 54, QUAY);
        city.deck(62, 123, 62, 123, 54, RIM);
        city.deck(60, 126, 60, 129, 54, RIM);
        city.box(67, 55, 131, 70, 55, 133, RilgarLandingBlock.plateState());
        city.box(65, 55, 140, 77, 55, 140, WALL);
        city.box(77, 52, 140, 78, 54, 140, WALL);
        city.deck(71, 127, 79, 128, 55, QUAY);
        city.deck(75, 120, 79, 126, 55, QUAY);
        city.deck(71, 119, 78, 120, 55, QUAY);

        // Shallow bounded water below the island and behind the tide gates. The rim and
        // floor of each pool are in the same chunk as its water, including on an upgrade.
        city.pool(80, 113, 94, 127, 51);
        city.pool(96, 113, 107, 127, 51);
        city.pool(80, 129, 94, 142, 51);
        city.deck(81, 117, 84, 121, 53, RIM);
        city.deck(86, 116, 89, 120, 53, RIM);
        city.deck(91, 116, 94, 120, 53, RIM);
        city.deck(96, 116, 99, 120, 53, RIM);
        city.deck(101, 114, 104, 119, 53, RIM);
        city.deck(105, 113, 111, 121, 54, QUAY);
        city.stairs(79, 118, 79, 119, 54, Direction.WEST);
        city.stairs(80, 118, 80, 119, 53, Direction.WEST);
        city.stairs(105, 116, 105, 118, 53, Direction.EAST);

        // Tide gate and covered roadway. Roofs are thin and can be approached separately.
        city.deck(105, 99, 111, 115, 55, ROAD);
        city.stairs(106, 113, 110, 113, 54, Direction.NORTH);
        city.deck(100, 91, 110, 101, 55, ROAD);
        city.deck(88, 83, 102, 94, 55, ROAD);
        city.deck(103, 99, 105, 107, 55, QUAY);
        city.box(105, 55, 101, 105, 57, 110, WALL);
        city.box(111, 55, 101, 111, 57, 110, WALL);
        city.deck(105, 101, 111, 110, 58, PAVEMENT);
        city.ladder(104, 55, 106, 57, Direction.WEST);
        city.deck(81, 76, 93, 86, 55, ROAD);
        city.deck(76, 74, 84, 80, 55, QUAY);
    }

    private static void eastDistrict(Builder city) {
        city.deck(94, 58, 103, 78, 55, ROAD);
        city.deck(89, 74, 98, 79, 55, ROAD);
        city.deck(98, 53, 105, 60, 55, QUAY);
        city.rampNorth(99, 103, 52, 55, 6);
        city.deck(94, 20, 117, 40, 61, ROAD);
        city.deck(96, 38, 113, 41, 61, ROAD);
        city.deck(97, 3, 111, 23, 61, ROAD);
        city.deck(113, 35, 117, 41, 61, QUAY);
        city.box(95, 61, 25, 95, 62, 33, WALL);
        city.box(103, 61, 20, 103, 64, 29, WALL);
        city.box(112, 61, 20, 112, 64, 29, WALL);
        city.deck(103, 20, 112, 29, 65, PAVEMENT);
        city.ladder(102, 61, 21, 64, Direction.WEST);

        // Shifty-side lower street, with the station-1 layby off the end of the upper road.
        city.deck(112, 7, 126, 14, 55, QUAY);
        city.deck(117, 15, 129, 21, 55, QUAY);
        city.deck(112, -15, 136, 8, 55, ROAD);
        city.deck(121, -33, 138, -13, 55, PAVEMENT);
        city.deck(99, -10, 112, 9, 55, ROAD);
        city.box(114, 55, -13, 114, 59, -3, WALL);
        city.box(125, 55, -13, 125, 59, -3, WALL);
        city.deck(114, -13, 125, -3, 60, PAVEMENT);
        city.box(110, 55, 17, 110, 60, 18, WALL);
        city.ladder(111, 55, 17, 60, Direction.EAST);
        city.deck(111, 15, 117, 17, 55, ROAD);
        city.deck(111, 19, 113, 23, 61, ROAD);
    }

    private static void upperPlaza(Builder city) {
        // Distinct upper landings connected by pavement, leaving open air above the old course.
        city.deck(42, 55, 50, 58, 83, QUAY);
        // The angled taxi nose and lower pods overhang this recess beside the dry stand at (44, 82, 59).
        city.deck(42, 59, 44, 59, 83, QUAY);
        city.deck(47, 59, 50, 59, 83, QUAY);
        city.deck(42, 60, 43, 60, 83, QUAY);
        city.deck(48, 60, 50, 60, 83, QUAY);
        city.deck(30, 51, 47, 56, 83, PAVEMENT);
        city.deck(34, 48, 41, 54, 83, PAVEMENT);
        city.deck(31, 43, 42, 50, 83, QUAY);
        city.deck(21, 48, 33, 53, 83, ROAD);
        city.deck(10, 50, 23, 55, 83, ROAD);
        city.deck(8, 53, 14, 70, 83, PAVEMENT);
        city.deck(10, 67, 14, 74, 83, QUAY);
        city.deck(-1, 62, 9, 68, 83, PAVEMENT);
        city.deck(3, 34, 13, 35, 83, PAVEMENT);
        city.deck(8, 36, 13, 41, 83, PAVEMENT);
        city.deck(0, 41, 13, 52, 83, PAVEMENT);
        city.deck(0, 36, 2, 42, 83, PAVEMENT);
        city.deck(14, 54, 26, 61, 83, PAVEMENT);
        city.deck(18, 58, 26, 64, 83, PAVEMENT);
        city.box(18, 83, 62, 26, 84, 62, WALL);
        city.box(30, 83, 43, 30, 84, 48, WALL);
        city.box(38, 82, 43, 39, 82, 43, LIGHT);
        city.box(42, 82, 55, 43, 82, 55, LIGHT);

        // Skyline is separate from the public walk surfaces and the service shafts.
        city.box(42, 83, 34, 42, 104, 41, WALL);
        city.box(49, 83, 34, 49, 104, 41, WALL);
        city.deck(42, 34, 49, 41, 105, PAVEMENT);
        city.deck(40, 33, 51, 42, 108, WALL);
        city.box(19, 83, 54, 19, 88, 57, WALL);
        city.box(27, 83, 54, 27, 88, 57, WALL);
        city.deck(19, 54, 27, 57, 89, PAVEMENT);
    }

    private static void sewer(Builder city) {
        // Walkable ledge and ladder on the west wall; the original lift's shaft stays open.
        city.box(1, 41, 37, 1, 82, 39, WALL);
        for (int y = 44; y < 83; y += 7) city.box(1, y, 39, 1, y, 39, LIGHT);
        city.ladder(2, 41, 38, 82, Direction.EAST);
        city.deck(5, 36, 11, 40, 41, SEWER);
        city.deck(-10, 35, 5, 39, 41, SEWER);
        city.deck(-13, 20, -8, 37, 41, SEWER);
        city.deck(-35, 17, -10, 23, 41, SEWER);
        city.deck(-40, 4, -33, 22, 41, SEWER);
        city.box(-40, 41, 6, -40, 44, 21, WALL);
        city.box(-33, 41, 6, -33, 44, 16, WALL);
        city.deck(-40, 6, -33, 16, 45, WALL);
        city.box(-36, 44, 10, -36, 44, 10, LIGHT);
        city.deck(-44, 3, -37, 7, 41, SEWER);
        city.box(-45, 18, 3, -45, 40, 5, WALL);
        city.ladder(-44, 18, 4, 40, Direction.EAST);
        city.deck(-52, 2, -44, 6, 18, SEWER);
        city.deck(-57, -8, -50, 5, 18, SEWER);
        city.box(-57, 18, -8, -57, 21, 5, WALL);
        city.box(-50, 18, -8, -50, 21, 1, WALL);
        city.deck(-57, -8, -50, 5, 22, WALL);
        city.box(-54, 21, -6, -54, 21, -6, LIGHT);
        city.pool(-63, -15, -58, -2, 16);
        city.deck(-59, -8, -56, -5, 18, SEWER);
    }

    private record Volume(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {}

    private static final class Builder {
        final Map<Long, List<Volume>> chunks = new HashMap<>();

        void box(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
            var volume = new Volume(x0, y0, z0, x1, y1, z1, state);
            for (int x = x0 >> 4; x <= x1 >> 4; x++) {
                for (int z = z0 >> 4; z <= z1 >> 4; z++) {
                    chunks.computeIfAbsent(ChunkPos.asLong(x, z), key -> new ArrayList<>()).add(volume);
                }
            }
        }

        void deck(int x0, int z0, int x1, int z1, int feetY, BlockState state) {
            box(x0, feetY - 1, z0, x1, feetY - 1, z1, state);
        }

        void stairs(int x0, int z0, int x1, int z1, int baseY, Direction uphill) {
            box(x0, baseY, z0, x1, baseY, z1,
                    Blocks.POLISHED_ANDESITE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, uphill));
        }

        void rampNorth(int x0, int x1, int z, int feetY, int rise) {
            for (int step = 0; step < rise; step++) {
                stairs(x0, z - step * 2, x1, z - step * 2, feetY + step, Direction.NORTH);
                deck(x0, z - step * 2 - 1, x1, z - step * 2 - 1, feetY + step + 1, ROAD);
            }
        }

        void ladder(int x, int minY, int z, int maxY, Direction facing) {
            box(x, minY, z, x, maxY, z, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, facing));
        }

        void pool(int x0, int z0, int x1, int z1, int floorY) {
            if (x0 >> 4 != x1 >> 4 || z0 >> 4 != z1 >> 4) {
                throw new IllegalArgumentException("Water retention must fit in one chunk");
            }
            box(x0, floorY, z0, x1, floorY + 1, z1, WALL);
            box(x0 + 1, floorY + 1, z0 + 1, x1 - 1, floorY + 1, z1 - 1, WATER);
        }
    }
}
