package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "racmc.triangleCameraFixture", matches = "true")
class TriangleClientCameraTest {
    @Test
    void transformedCameraClipsItsEightVisualRaysAndRestoresVanillaAfterUnload() throws Exception {
        var level = allocate(ProbeLevel.class);
        var viewer = allocate(ProbeEntity.class);
        var origin = new Vec3(.5, 65.5, .5);
        field(Entity.class, "position").set(viewer, origin);
        var camera = new Camera();
        field(Camera.class, "level").set(camera, level);
        field(Camera.class, "position").set(camera, origin);
        field(Camera.class, "entity").set(camera, viewer);
        var zoom = Camera.class.getDeclaredMethod("getMaxZoom", float.class);
        zoom.setAccessible(true);

        assertEquals(4f, (float) zoom.invoke(camera, 4f));
        var wall = new TriangleMesh(List.of(
                new TriangleMesh.Triangle(new Vec3(0, 64, 2), new Vec3(2, 64, 2), new Vec3(2, 67, 2)),
                new TriangleMesh.Triangle(new Vec3(0, 64, 2), new Vec3(2, 67, 2), new Vec3(0, 67, 2))));
        LevelTriangleMeshes.register(level, wall);
        try {
            double cornerMarginSquared = .02;
            assertEquals(Math.sqrt(1.5 * 1.5 + cornerMarginSquared), (float) zoom.invoke(camera, 4f), 1e-6);
            level.block = new BlockPos(0, 65, 1);
            assertEquals(Math.sqrt(.5 * .5 + cornerMarginSquared), (float) zoom.invoke(camera, 4f), 1e-6);
            level.block = new BlockPos(0, 65, 2);
            assertEquals(Math.sqrt(1.5 * 1.5 + cornerMarginSquared), (float) zoom.invoke(camera, 4f), 1e-6);
            level.block = new BlockPos(0, 65, 3);
            assertEquals(Math.sqrt(1.5 * 1.5 + cornerMarginSquared), (float) zoom.invoke(camera, 4f), 1e-6);
            assertEquals(2, TriangleRays.clip(level, new ClipContext(origin, origin.add(0, 0, 40),
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty())).getLocation().z);
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
        assertEquals(Math.sqrt(2.5 * 2.5 + .02), (float) zoom.invoke(camera, 4f), 1e-6);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    private static final class ProbeEntity extends Entity {
        private ProbeEntity() { super(EntityType.SNOWBALL, null); }
        @Override public boolean isDescending() { return false; }
        @Override protected void defineSynchedData(SynchedEntityData.Builder data) {}
        @Override protected void readAdditionalSaveData(CompoundTag data) {}
        @Override protected void addAdditionalSaveData(CompoundTag data) {}
    }

    private static final class ProbeLevel extends ClientLevel {
        private BlockPos block;

        private ProbeLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0);
        }

        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) {
            return x == 0 && z == 0 ? this : null;
        }
        @Override public BlockState getBlockState(BlockPos pos) {
            if (pos.getX() < 0 || pos.getX() >= 16 || pos.getZ() < 0 || pos.getZ() >= 16)
                throw new AssertionError("Read block state in an unloaded chunk: " + pos);
            return (pos.equals(block) ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    }
}
