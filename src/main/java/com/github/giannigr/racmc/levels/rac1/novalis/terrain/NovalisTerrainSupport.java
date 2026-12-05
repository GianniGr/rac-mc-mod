package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Loaded-only check of the actual native blocks at a candidate travel pose. */
public final class NovalisTerrainSupport {
    private static final double EPSILON = 1.0E-7;
    private static final double CONTACT_DEPTH = 1.0 / 1024;
    // A scaled vanilla player still fits. Invalid or enormous boxes must not request arbitrarily many chunks.
    private static final int MAX_BODY_SPAN = 16;

    private NovalisTerrainSupport() {}

    /** Includes the one-block halo scanned by Minecraft for shapes that extend outside their block. */
    public static List<ChunkPos> requiredChunks(AABB body) {
        if (!validSpan(body.minX, body.maxX, Level.MAX_LEVEL_SIZE)
                || !validSpan(body.minZ, body.maxZ, Level.MAX_LEVEL_SIZE)
                || !validSpan(body.minY, body.maxY, Level.MAX_ENTITY_SPAWN_Y)) {
            return List.of();
        }
        int minX = SectionPos.blockToSectionCoord(Mth.floor(body.minX - EPSILON) - 1);
        int minZ = SectionPos.blockToSectionCoord(Mth.floor(body.minZ - EPSILON) - 1);
        int maxX = SectionPos.blockToSectionCoord(Mth.floor(body.maxX + EPSILON) + 1);
        int maxZ = SectionPos.blockToSectionCoord(Mth.floor(body.maxZ + EPSILON) + 1);
        var result = new ArrayList<ChunkPos>((maxX - minX + 1) * (maxZ - minZ + 1));
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                result.add(new ChunkPos(x, z));
            }
        }
        return List.copyOf(result);
    }

    private static boolean validSpan(double min, double max, int limit) {
        return min >= -limit && max <= limit && max - min > EPSILON * 2 && max - min <= MAX_BODY_SPAN;
    }

    /**
     * Rechecks clearance, dry contact and support under the center of the candidate body.
     * Does not load chunks, check other occupants or move the entity.
     */
    public static boolean hasSafeSupport(ServerLevel level, Entity entity, AABB body) {
        return hasSafePose(level, entity, body, true);
    }

    /** The same loaded, dry clearance check when another body provides footing. */
    public static boolean hasSafeClearance(ServerLevel level, Entity entity, AABB body) {
        return hasSafePose(level, entity, body, false);
    }

    private static boolean hasSafePose(ServerLevel level, Entity entity, AABB body, boolean requireSupport) {
        if (!level.getServer().isSameThread()) {
            return false;
        }
        CollisionGetter blocks = loadedBlocks(level, body.expandTowards(0, -CONTACT_DEPTH, 0));
        return blocks != null && NovalisExteriorWater.contact(level, body) == null && safePose(blocks, entity, body,
                NovalisMeshContacts.clear(level, body),
                requireSupport && NovalisMeshContacts.supports(level, body, CONTACT_DEPTH), requireSupport);
    }

    /** A bounded block/shape view. Null means clearance cannot be established without a chunk load. */
    public static CollisionGetter loadedBlocks(ServerLevel level, AABB bounds) {
        List<ChunkPos> chunks = requiredChunks(bounds);
        var border = level.getWorldBorder();
        if (chunks.isEmpty() || bounds.minY < level.getMinBuildHeight()
                || bounds.maxY > level.getMaxBuildHeight() || bounds.minX < border.getMinX()
                || bounds.maxX > border.getMaxX() || bounds.minZ < border.getMinZ() || bounds.maxZ > border.getMaxZ()) {
            return null;
        }
        var available = new HashMap<Long, LevelChunk>();
        for (ChunkPos pos : chunks) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
                return null;
            }
            available.put(pos.toLong(), chunk);
        }
        return new LoadedBlocks(level, available);
    }

    static boolean safeBlocks(CollisionGetter level, Entity entity, AABB body) {
        return safePose(level, entity, body, true, false, true);
    }

    private static boolean safePose(CollisionGetter level, Entity entity, AABB body,
                                    boolean meshClear, boolean meshSupport, boolean requireSupport) {
        double centerX = (body.minX + body.maxX) / 2;
        double centerZ = (body.minZ + body.maxZ) / 2;
        double radius = Math.min(0.125, Math.min(body.getXsize(), body.getZsize()) / 4);
        var contact = new AABB(centerX - radius, body.minY - CONTACT_DEPTH, centerZ - radius,
                centerX + radius, body.minY, centerZ + radius);
        return meshClear && level.noBlockCollision(entity, body)
                && (!requireSupport || meshSupport || level.getBlockCollisions(entity, contact).iterator().hasNext())
                && BlockPos.betweenClosedStream(body.expandTowards(0, -CONTACT_DEPTH, 0).deflate(EPSILON))
                        .noneMatch(pos -> EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos))
                                || !level.getFluidState(pos).isEmpty());
    }

    // Level#getBlockState can request a ticket even for an already resident chunk on a cache miss.
    // Keep vanilla shape queries on the chunks checked above, including the hazard reads.
    private record LoadedBlocks(ServerLevel level, Map<Long, LevelChunk> chunks) implements CollisionGetter {
        @Override
        public LevelChunk getChunkForCollisions(int x, int z) {
            return chunks.get(ChunkPos.asLong(x, z));
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            LevelChunk chunk = chunks.get(ChunkPos.asLong(pos));
            return chunk == null ? Blocks.VOID_AIR.defaultBlockState() : chunk.getBlockState(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            LevelChunk chunk = chunks.get(ChunkPos.asLong(pos));
            return chunk == null ? null : chunk.getBlockEntities().get(pos);
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return level.getMinBuildHeight();
        }

        @Override
        public WorldBorder getWorldBorder() {
            return level.getWorldBorder();
        }

        @Override
        public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) {
            return List.of();
        }
    }
}
