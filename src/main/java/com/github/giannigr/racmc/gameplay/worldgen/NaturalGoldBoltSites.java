package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.worldgen.StructureSupplyPlan.Cell;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Bounded site searches over already decorated blocks. Only structures may inspect adjacent chunks. */
final class NaturalGoldBoltSites {
    static final int MAX_PIECE_VOLUME = 12_288;
    static final int MAX_CAVE_STEPS = 4_096;
    private static final int MAX_STRUCTURE_STEPS = 8_192;
    private static final int MAX_STRUCTURE_ROUTE = 64;
    private static final int MAX_ROOM_ROOF = 8;
    private static final int MAX_ROOM_WALL = 4;
    private static final int MIN_CAVE_COVER = 5;
    private static final int MIN_CAVE_ROUTE = 8;
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final ResourceKey<Block> POD = ResourceKey.create(Registries.BLOCK, id("crashed_pod"));
    private static final ResourceKey<Block> HULL = ResourceKey.create(Registries.BLOCK, id("crashed_pod_hull"));
    private static final TagKey<Block> CAVE_FLOOR = TagKey.create(Registries.BLOCK, id("natural_gold_bolt_cave_floor"));

    private NaturalGoldBoltSites() {}

    interface Terrain {
        default boolean contains(Cell cell) { return cell.inside(0); }
        int minY();
        int maxY();
        int surface(int x, int z);
        boolean air(Cell cell);
        boolean passable(Cell cell);
        boolean support(Cell cell);
        boolean roof(Cell cell);
        boolean natural(Cell floor);
        default boolean buildingFloor(Cell floor) { return !natural(floor); }
        boolean hazard(Cell cell);
        Direction door(Cell cell);
    }

    enum Kind { NONE, INCOMPLETE, OUTDOOR, SHELTERED, INDOOR }

    record Scan(Kind kind, Cell cell) {
        static final Scan NONE = new Scan(Kind.NONE, null);
        static final Scan INCOMPLETE = new Scan(Kind.INCOMPLETE, null);
    }

    record Piece(BoundingBox bounds, boolean allowsRoom, boolean needsBuildingFloor) {
        Piece(BoundingBox bounds, boolean allowsRoom) { this(bounds, allowsRoom, false); }
    }
    private record Ceiling(int any, int room) {
        Ceiling combine(Ceiling other) {
            return new Ceiling(Math.max(any, other.any), Math.max(room, other.room));
        }
    }

    static Scan structure(Terrain terrain, ChunkPos chunk, List<Piece> pieces, Predicate<Cell> reserved) {
        var scope = new LinkedHashMap<Cell, Ceiling>();
        int budget = MAX_PIECE_VOLUME;
        int west = chunk.getMinBlockX();
        int north = chunk.getMinBlockZ();
        for (Piece piece : pieces) {
            var box = piece.bounds();
            int minY = Math.max(box.minY(), terrain.minY() + 1);
            int maxY = Math.min(box.maxY(), terrain.maxY() - 2);
            for (int x = Math.max(2, box.minX() - west); x <= Math.min(13, box.maxX() - west); x++) {
                for (int z = Math.max(2, box.minZ() - north); z <= Math.min(13, box.maxZ() - north); z++) {
                    for (int y = minY; y <= maxY; y++) {
                        if (--budget < 0) return Scan.INCOMPLETE;
                        var cell = new Cell(x, y, z);
                        if (site(terrain, cell, reserved) && walkable(terrain, cell)) {
                            boolean room = piece.allowsRoom() && (!piece.needsBuildingFloor()
                                    || terrain.buildingFloor(cell.offset(0, -1, 0)));
                            var ceiling = new Ceiling(box.maxY(), room ? box.maxY() : Integer.MIN_VALUE);
                            scope.merge(cell, ceiling, Ceiling::combine);
                        }
                    }
                }
            }
        }
        if (scope.isEmpty()) return Scan.NONE;

        var paths = new Paths();
        // Seed actual sky-exposed natural ground. A seam or door is a possible step, never a seed.
        for (int x = -16; x < 32; x++) {
            for (int z = -16; z < 32; z++) {
                if (!terrain.contains(new Cell(x, 0, z))) continue;
                var cell = new Cell(x, terrain.surface(x, z), z);
                if (walkable(terrain, cell) && terrain.natural(cell.offset(0, -1, 0))
                        && hasApproach(terrain, cell)) paths.add(cell, 0);
            }
        }
        boolean exhaustive = paths.expand(terrain, unused -> true, MAX_STRUCTURE_STEPS, MAX_STRUCTURE_ROUTE, true);

        Cell sheltered = null;
        Cell outdoor = null;
        for (var entry : scope.entrySet()) {
            Cell cell = entry.getKey();
            if (!paths.depth.containsKey(cell)) continue;
            if (exposed(terrain, cell)) {
                if (outdoor == null) outdoor = cell;
            } else if (roomRoof(terrain, cell, entry.getValue().any)) {
                if (roomRoof(terrain, cell, entry.getValue().room) && enclosed(terrain, cell)) {
                    return new Scan(Kind.INDOOR, cell);
                }
                if (sheltered == null) sheltered = cell;
            }
        }
        if (!exhaustive) return Scan.INCOMPLETE;
        if (sheltered != null) return new Scan(Kind.SHELTERED, sheltered);
        return outdoor != null ? new Scan(Kind.OUTDOOR, outdoor) : Scan.NONE;
    }

    static Cell cave(Terrain terrain, Predicate<Cell> reserved) {
        // Flood from dry, sky-exposed walking surfaces. A sealed cavity cannot join this search.
        var paths = new Paths();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                var cell = new Cell(x, terrain.surface(x, z), z);
                if (walkable(terrain, cell)) paths.add(cell, 0);
            }
        }
        paths.expand(terrain, cell -> terrain.surface(cell.x(), cell.z()) - cell.y() <= 48,
                MAX_CAVE_STEPS, Integer.MAX_VALUE, false);
        for (var entry : paths.depth.entrySet()) {
            Cell cell = entry.getKey();
            if (entry.getValue() < MIN_CAVE_ROUTE || !site(terrain, cell, reserved)
                    || !terrain.natural(cell.offset(0, -1, 0))
                    || terrain.surface(cell.x(), cell.z()) - cell.y() < MIN_CAVE_COVER) continue;
            boolean covered = true;
            for (Direction side : SIDES) {
                if (terrain.surface(cell.x() + side.getStepX(), cell.z() + side.getStepZ()) - cell.y() < 3) {
                    covered = false;
                    break;
                }
            }
            if (covered) return cell;
        }
        return null;
    }

    private static final class Paths {
        private final ArrayDeque<Cell> queue = new ArrayDeque<>();
        private final Map<Cell, Integer> depth = new LinkedHashMap<>();

        void add(Cell cell, int distance) {
            if (depth.putIfAbsent(cell, distance) == null) queue.addLast(cell);
        }

        boolean expand(Terrain terrain, Predicate<Cell> inScope, int budget, int maxDistance, boolean respectDoors) {
            while (!queue.isEmpty() && budget-- > 0) {
                Cell cell = queue.removeFirst();
                int distance = depth.get(cell) + 1;
                for (Direction side : SIDES) {
                    Cell next = step(terrain, cell, side);
                    if (next != null && inScope.test(next) && (!respectDoors
                            || (doorAllows(terrain, cell, side) && doorAllows(terrain, next, side)))) {
                        if (distance <= maxDistance) {
                            add(next, distance);
                        } else if (!depth.containsKey(next)) {
                            // FIFO order has already discovered every cell reachable within the limit.
                            // A legal step to anything else is a truncated route, not a dead end.
                            return false;
                        }
                    }
                }
            }
            return queue.isEmpty();
        }
    }

    private static boolean doorAllows(Terrain terrain, Cell cell, Direction step) {
        Direction door = terrain.door(cell);
        return door == null || door.getAxis() == step.getAxis();
    }

    private static boolean roomRoof(Terrain terrain, Cell foot, int pieceTop) {
        for (int y = foot.y() + 2; y <= Math.min(pieceTop, foot.y() + MAX_ROOM_ROOF); y++) {
            if (terrain.roof(new Cell(foot.x(), y, foot.z()))) return true;
        }
        return false;
    }

    private static boolean enclosed(Terrain terrain, Cell foot) {
        int walls = 0;
        for (Direction side : SIDES) {
            for (int distance = 1; distance <= MAX_ROOM_WALL; distance++) {
                Cell cell = foot.offset(side.getStepX() * distance, 0, side.getStepZ() * distance);
                if (!terrain.contains(cell) || exposed(terrain, cell)) break;
                if (terrain.door(cell) != null || (!terrain.passable(cell)
                        && !terrain.passable(cell.offset(0, 1, 0)))) {
                    if (++walls == 3) return true;
                    break;
                }
            }
        }
        return false;
    }

    private static boolean site(Terrain terrain, Cell cell, Predicate<Cell> reserved) {
        if (!cell.inside(StructureSupplyPlan.SITE_MARGIN) || reserved.test(cell)
                || !terrain.air(cell) || !terrain.air(cell.offset(0, 1, 0))) return false;
        for (Direction side : SIDES) {
            if (terrain.hazard(cell.offset(side.getStepX(), 0, side.getStepZ()))
                    || terrain.hazard(cell.offset(side.getStepX(), 1, side.getStepZ()))) return false;
        }
        return true;
    }

    private static boolean exposed(Terrain terrain, Cell cell) {
        return cell.y() >= terrain.surface(cell.x(), cell.z());
    }

    private static boolean hasApproach(Terrain terrain, Cell cell) {
        for (Direction side : SIDES) {
            if (step(terrain, cell, side) != null) return true;
        }
        return false;
    }

    private static Cell step(Terrain terrain, Cell from, Direction direction) {
        Cell next = from.offset(direction.getStepX(), 0, direction.getStepZ());
        if (!terrain.contains(next)) return null;
        if (walkable(terrain, next)) return next;
        // A one-block ascent/descent also needs head clearance over the lower position.
        Cell up = next.offset(0, 1, 0);
        if (terrain.passable(from.offset(0, 2, 0)) && walkable(terrain, up)) return up;
        Cell down = next.offset(0, -1, 0);
        return terrain.passable(next.offset(0, 1, 0)) && walkable(terrain, down) ? down : null;
    }

    private static boolean walkable(Terrain terrain, Cell foot) {
        return terrain.contains(foot) && foot.y() > terrain.minY() && foot.y() < terrain.maxY() - 1
                && terrain.passable(foot) && terrain.passable(foot.offset(0, 1, 0))
                && terrain.support(foot.offset(0, -1, 0));
    }

    static final class ChunkTerrain implements Terrain {
        private final LevelChunk chunk;
        private final ChunkPos pos;
        private final LevelChunk[] adjacent;
        private final Map<Cell, BlockState> states = new HashMap<>();

        ChunkTerrain(LevelChunk chunk) {
            this.chunk = chunk;
            this.pos = chunk.getPos();
            this.adjacent = null;
        }

        ChunkTerrain(LevelChunk chunk, Map<ChunkPos, LevelChunk> region) {
            this.chunk = chunk;
            this.pos = chunk.getPos();
            this.adjacent = new LevelChunk[9];
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    adjacent[(dx + 1) * 3 + dz + 1] = region.get(new ChunkPos(pos.x + dx, pos.z + dz));
                }
            }
        }

        BlockPos worldPos(Cell cell) {
            return pos.getBlockAt(cell.x(), cell.y(), cell.z());
        }

        private BlockState state(Cell cell) {
            return states.computeIfAbsent(cell, key -> {
                var owner = owner(key);
                return owner != null && key.y() >= minY() && key.y() < maxY()
                        ? owner.getBlockState(worldPos(key)) : Blocks.BEDROCK.defaultBlockState();
            });
        }

        private LevelChunk owner(Cell cell) {
            if (cell.inside(0)) return chunk;
            if (adjacent == null || cell.x() < -16 || cell.x() >= 32 || cell.z() < -16 || cell.z() >= 32) return null;
            int x = (cell.x() >> 4) + 1;
            int z = (cell.z() >> 4) + 1;
            return adjacent[x * 3 + z];
        }

        @Override public boolean contains(Cell cell) { return owner(cell) != null; }
        @Override public int minY() { return chunk.getMinBuildHeight(); }
        @Override public int maxY() { return chunk.getMaxBuildHeight(); }
        @Override public int surface(int x, int z) {
            var owner = owner(new Cell(x, 0, z));
            return owner == null ? maxY() : owner.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) + 1;
        }
        @Override public boolean air(Cell cell) { return state(cell).isAir(); }
        @Override public boolean natural(Cell floor) { return state(floor).is(CAVE_FLOOR); }
        @Override public boolean buildingFloor(Cell floor) {
            var block = state(floor);
            return !block.is(Blocks.DIRT_PATH) && !block.is(Blocks.SNOW_BLOCK)
                    && (!natural(floor) || block.is(BlockTags.TERRACOTTA)
                            || block.is(Blocks.SANDSTONE) || block.is(Blocks.RED_SANDSTONE));
        }
        @Override public boolean hazard(Cell cell) { return unsafe(state(cell)); }

        @Override
        public boolean passable(Cell cell) {
            BlockState block = state(cell);
            return !unsafe(block) && (block.isAir() || block.is(BlockTags.WOODEN_DOORS) || block.is(BlockTags.RAILS)
                    || (block.is(Blocks.SNOW) && block.getValue(SnowLayerBlock.LAYERS) <= 2));
        }

        @Override
        public boolean support(Cell cell) {
            BlockState floor = state(cell);
            BlockPos world = worldPos(cell);
            return Math.abs((long) world.getX()) < Level.MAX_LEVEL_SIZE
                    && Math.abs((long) world.getZ()) < Level.MAX_LEVEL_SIZE
                    && !unsafe(floor) && !floor.is(BlockTags.LEAVES) && !floor.hasBlockEntity()
                    && !(floor.getBlock() instanceof FallingBlock)
                    && (floor.isFaceSturdy(owner(cell), world, Direction.UP)
                            || floor.getBlock() instanceof StairBlock || floor.is(Blocks.DIRT_PATH));
        }

        @Override
        public boolean roof(Cell cell) {
            BlockState roof = state(cell);
            return contains(cell) && cell.y() < maxY() && !unsafe(roof) && !roof.is(BlockTags.LEAVES)
                    && !roof.getCollisionShape(owner(cell), worldPos(cell)).isEmpty();
        }

        @Override
        public Direction door(Cell cell) {
            BlockState block = state(cell);
            return block.is(BlockTags.WOODEN_DOORS) && block.hasProperty(DoorBlock.FACING)
                    ? block.getValue(DoorBlock.FACING) : null;
        }
    }

    private static boolean unsafe(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
                || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(POD) || state.is(HULL);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
