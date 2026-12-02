package com.github.giannigr.racmc.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

class TriangleClientMovementTest {
    @Test
    void transformedLocalPlayerPredictsRampAndThinWallWithoutClientStartup() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        var player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "type").set(player, EntityType.PLAYER);
        field(Entity.class, "dimensions").set(player, EntityType.PLAYER.getDimensions());
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(player, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(player, ChunkPos.ZERO);
        field(Entity.class, "stuckSpeedMultiplier").set(player, Vec3.ZERO);
        field(Entity.class, "mainSupportingBlockPos").set(player, Optional.empty());
        field(Entity.class, "passengers").set(player, com.google.common.collect.ImmutableList.of());
        field(Player.class, "abilities").set(player, new Abilities());
        player.input = new Input();
        player.setLevelCallback(EntityInLevelCallback.NULL);
        player.setDeltaMovement(Vec3.ZERO);
        player.setPos(1.5, .9, 2);

        Vec3 a = new Vec3(0, 0, 0), b = new Vec3(6, 3, 0), c = new Vec3(6, 3, 5), d = new Vec3(0, 0, 5);
        Vec3 e = new Vec3(3, 0, 0), f = new Vec3(3, 0, 5), g = new Vec3(3, 5, 5), h = new Vec3(3, 5, 0);
        var mesh = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(a, c, d),
                new TriangleMesh.Triangle(e, f, g), new TriangleMesh.Triangle(e, g, h)));
        assertTrue(level.isClientSide && player.isLocalPlayer());
        LevelTriangleMeshes.register(level, mesh);
        try {
            player.move(MoverType.SELF, new Vec3(.4, -.08, .3));
            assertEquals(1.9, player.getX(), 1e-6);
            assertEquals(1.1, player.getY(), 1e-6);
            assertEquals(.4, player.lastAutoJumpX, 1e-6);
            assertTrue(player.onGround());

            player.move(MoverType.SELF, new Vec3(.45, -.08, 0));
            player.move(MoverType.SELF, new Vec3(.45, -.08, 0));
            assertEquals(3 - player.getBbWidth() * .5, player.getX(), 1e-6);
            assertEquals(.35, player.lastAutoJumpX, 1e-6);
            assertTrue(player.horizontalCollision);
            assertFalse(mesh.overlaps(player.getBoundingBox()));
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
        assertTrue(LevelTriangleMeshes.get(level).isEmpty());
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    // Stub only the world services; use the transformed LocalPlayer -> Entity move and pose bounds.
    private static final class ProbeLevel extends ClientLevel {
        private static final WorldBorder BORDER = new WorldBorder();

        private ProbeLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0);
        }

        @Override public WorldBorder getWorldBorder() { return BORDER; }
        @Override public ProfilerFiller getProfiler() { return InactiveProfiler.INSTANCE; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB bounds) { return List.of(); }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB bounds) { return List.of(); }
        @Override public Optional<BlockPos> findSupportingBlock(Entity entity, AABB bounds) { return Optional.empty(); }
        @Override public Stream<BlockState> getBlockStatesIfLoaded(AABB bounds) { return Stream.empty(); }
    }

    private static final class ProbePlayer extends LocalPlayer {
        private float lastAutoJumpX;

        private ProbePlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override public float maxUpStep() { return .6F; }
        @Override public boolean isOnFire() { return false; }
        @Override protected void tryCheckInsideBlocks() {}
        @Override protected void checkFallDamage(double dy, boolean onGround, BlockState state, BlockPos pos) {}
        @Override protected float getBlockSpeedFactor() { return 1; }
        @Override protected MovementEmission getMovementEmission() { return MovementEmission.NONE; }
        @Override protected void updateAutoJump(float x, float z) { lastAutoJumpX = x; }
    }
}
