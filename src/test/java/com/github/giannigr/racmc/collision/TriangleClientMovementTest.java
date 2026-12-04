package com.github.giannigr.racmc.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.clank.Rac1ClankMotion;
import com.github.giannigr.racmc.clank.Rac1ClankNativeCollision;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

class TriangleClientMovementTest {
    @Test
    void transformedLocalPlayerPredictsRampAndThinWallWithoutClientStartup() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        var player = player(level);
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

    @Test
    void acceptedMovingTrianglesSupportOrdinaryMoveAndLeaveTheBakedShaftSolid() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        level.collisionChunksReady = true;
        var player = player(level);
        player.setPos(-.75, .6, 2);
        Vec3 a = new Vec3(0, .5, 0), b = new Vec3(0, .5, 4), c = new Vec3(4, .5, 0), d = new Vec3(4, .5, 4);
        Vec3 e = new Vec3(3, 0, 0), f = new Vec3(3, 0, 4), g = new Vec3(3, 5, 0), h = new Vec3(3, 5, 4);
        var dockA = new Vec3(-2, .5, 0);
        var dockB = new Vec3(-2, .5, 4);
        var baked = new TriangleMesh(List.of(new TriangleMesh.Triangle(e, f, g), new TriangleMesh.Triangle(g, f, h),
                new TriangleMesh.Triangle(dockA, dockB, a), new TriangleMesh.Triangle(a, dockB, b)));
        var geometry = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(c, b, d)));
        var id = new MovingTriangleViews.Identity(1324, 1, 2);
        var deckBounds = new AABB(a, d);
        var surface = new AtomicReference<>(new MovingTriangleViews.Surface(id, deckBounds, geometry));
        LevelTriangleMeshes.register(level, baked);
        MovingTriangleViews.attach(level, () -> List.of(surface.get()));
        try {
            player.move(MoverType.SELF, new Vec3(0, -.2, 0));
            assertEquals(.5, player.getY(), 1e-6);
            assertTrue(player.onGround());
            player.move(MoverType.SELF, new Vec3(1.75, -.01, 0));
            assertEquals(1, player.getX(), 1e-6);
            assertTrue(player.onGround());
            assertFalse(TriangleMovement.supported(baked, player.getBoundingBox()));
            player.move(MoverType.SELF, new Vec3(3, -.01, 0));
            assertEquals(3 - player.getBbWidth() * .5, player.getX(), 1e-6);
            player.move(MoverType.SELF, new Vec3(-3.45, -.01, 0));
            assertEquals(-.75, player.getX(), 1e-6);
            assertTrue(player.onGround());
            assertFalse(TriangleMovement.supported(geometry, player.getBoundingBox()));
            player.move(MoverType.SELF, new Vec3(1.75, -.01, 0));
            var ray = new ClipContext(new Vec3(1, 2, 2), new Vec3(1, 0, 2),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
            assertEquals(id, MovingTriangleViews.ray(level, ray.getFrom(), ray.getTo()).orElseThrow().mover());
            assertEquals(.5, TriangleRays.clipAccepted(level, ray).orElseThrow().getLocation().y, 1e-6);
            surface.set(new MovingTriangleViews.Surface(id, deckBounds, null));
            Vec3 before = player.position();
            player.move(MoverType.SELF, new Vec3(-.2, -.1, 0));
            assertEquals(before, player.position());
            assertTrue(TriangleRays.clipAccepted(level, ray).isEmpty());
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @Test
    void clankObservationUsesAcceptedDeckInsteadOfDistantBakedFloor() throws Exception {
        var level = allocate(ProbeLevel.class);
        field(Level.class, "isClientSide").setBoolean(level, true);
        level.collisionChunksReady = true;
        var player = player(level);
        field(Entity.class, "forgeFluidTypeHeight").set(player, new Object2DoubleOpenHashMap<>());
        field(Entity.class, "firstTick").setBoolean(player, true);
        field(LivingEntity.class, "activeEffects").set(player, Map.of());
        player.setPos(2, 4.1, 2);

        var deck = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(0, 4, 0), new Vec3(0, 4, 8), new Vec3(8, 4, 0))));
        var baked = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(0, 0, 0), new Vec3(0, 0, 8), new Vec3(8, 0, 0))));
        var id = new MovingTriangleViews.Identity(1324, 1, 2);
        var bounds = new AABB(0, 4, 0, 8, 4, 8);
        var surface = new AtomicReference<>(new MovingTriangleViews.Surface(id, bounds, deck));
        LevelTriangleMeshes.register(level, baked);
        MovingTriangleViews.attach(level, () -> surface.get() == null ? List.of() : List.of(surface.get()));
        try {
            player.move(MoverType.SELF, new Vec3(0, -.2, 0));
            assertTrue(player.onGround());
            assertEquals(4, player.getY(), 1e-6);
            assertFalse(TriangleMovement.supported(baked, player.getBoundingBox()));
            var accepted = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertTrue(accepted.compatible());
            assertTrue(accepted.grounded());
            assertEquals(0, accepted.groundDistance());
            assertFalse(accepted.forwardBlocked());

            surface.set(new MovingTriangleViews.Surface(id, bounds, null));
            var unavailable = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertFalse(unavailable.compatible());
            assertFalse(unavailable.grounded());
            assertTrue(unavailable.forwardBlocked());

            surface.set(null);
            var retired = Rac1ClankNativeCollision.observe(player, Rac1ClankMotion.Vector.ZERO);
            assertTrue(retired.compatible());
            assertFalse(retired.grounded());
            assertEquals(4, retired.groundDistance(), 1e-6);
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static ProbePlayer player(ProbeLevel level) throws Exception {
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
        return player;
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
        private boolean collisionChunksReady;

        private ProbeLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0);
        }

        @Override public WorldBorder getWorldBorder() { return BORDER; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return collisionChunksReady ? this : null; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public ProfilerFiller getProfiler() { return InactiveProfiler.INSTANCE; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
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
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean isOnFire() { return false; }
        @Override protected void tryCheckInsideBlocks() {}
        @Override protected void checkFallDamage(double dy, boolean onGround, BlockState state, BlockPos pos) {}
        @Override protected float getBlockSpeedFactor() { return 1; }
        @Override protected MovementEmission getMovementEmission() { return MovementEmission.NONE; }
        @Override protected void updateAutoJump(float x, float z) { lastAutoJumpX = x; }
    }
}
