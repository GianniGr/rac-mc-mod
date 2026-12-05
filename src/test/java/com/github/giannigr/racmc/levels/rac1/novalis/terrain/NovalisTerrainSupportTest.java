package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NovalisTerrainSupportTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void includesVanillaCollisionHaloEvenWhenTheBodyDoesNotCrossTheSeam() {
        assertEquals(List.of(new ChunkPos(0, 0)), NovalisTerrainSupport.requiredChunks(body(8.5, 65, 8.5)));
        assertEquals(List.of(new ChunkPos(-1, -1), new ChunkPos(-1, 0), new ChunkPos(0, -1), new ChunkPos(0, 0)),
                NovalisTerrainSupport.requiredChunks(body(0.5, 65, -0.5)));
        assertEquals(List.of(new ChunkPos(0, 0), new ChunkPos(1, 0)),
                NovalisTerrainSupport.requiredChunks(body(15, 65, 8.5)));
        assertEquals(9, NovalisTerrainSupport.requiredChunks(new AABB(15, 65, 15, 31, 67, 31)).size());
        assertTrue(NovalisTerrainSupport.requiredChunks(new AABB(0, 65, 0, 1000, 67, 1000)).isEmpty());
        assertTrue(NovalisTerrainSupport.requiredChunks(body(Double.NaN, 65, 0)).isEmpty());
        assertTrue(NovalisTerrainSupport.requiredChunks(body(0, Double.POSITIVE_INFINITY, 0)).isEmpty());
    }

    @Test
    void requiresDrySupportAtTheFeetAndChecksStandingAndCrouchingClearance() {
        var fixture = new Fixture();
        var feet = new Vec3(8.5, 65, 8.5);
        AABB standing = body(feet.x, feet.y, feet.z);
        AABB crouching = EntityDimensions.scalable(0.6F, 1.5F).makeBoundingBox(feet);
        BlockPos head = BlockPos.containing(feet).above();
        BlockPos floor = head.below(2);
        assertFalse(NovalisTerrainSupport.safeBlocks(fixture, null, standing));
        fixture.set(floor, Blocks.STONE.defaultBlockState());
        assertTrue(NovalisTerrainSupport.safeBlocks(fixture, null, standing));
        assertFalse(NovalisTerrainSupport.safeBlocks(fixture, null, standing.move(0, 0.01, 0)));
        assertFalse(NovalisTerrainSupport.safeBlocks(fixture, null, standing.move(0.7, 0, 0)),
                "A grazing foot cannot make a cell beyond the edge a safe destination");

        fixture.set(head, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        assertFalse(NovalisTerrainSupport.safeBlocks(fixture, null, standing));
        assertTrue(NovalisTerrainSupport.safeBlocks(fixture, null, crouching));
        fixture.set(head.below(), Blocks.WATER.defaultBlockState());
        assertFalse(NovalisTerrainSupport.safeBlocks(fixture, null, crouching));
        fixture.set(head.below(), Blocks.WITHER_ROSE.defaultBlockState());
        assertFalse(NovalisTerrainSupport.safeBlocks(fixture, null, crouching));
    }

    private static AABB body(double x, double y, double z) {
        return EntityType.PLAYER.getDimensions().makeBoundingBox(new Vec3(x, y, z));
    }

    private static final class Fixture implements CollisionGetter {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();
        private final WorldBorder border = new WorldBorder();

        void set(BlockPos pos, BlockState state) {
            blocks.put(pos, state);
        }

        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return this; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB body) { return List.of(); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }
}
