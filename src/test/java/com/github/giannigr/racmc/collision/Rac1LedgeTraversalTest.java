package com.github.giannigr.racmc.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Channel;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Input;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Phase;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.ShimmyFrame;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.ShimmyInput;
import com.github.giannigr.racmc.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionWorld;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

class Rac1LedgeTraversalTest {
    private static final ResourceKey<Level> IMPORT = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.parse("racmc:test_original_ledge"));
    private static final Vec3 APPROACH = new Vec3(-.38, 64.55, .50);
    private static final String DIGEST = "b".repeat(64);

    @Test
    @SuppressWarnings("unchecked")
    void defaultOriginalLoadAdvertisesAndStepsBothDirectionsFromAConfirmedHold() throws Exception {
        var server = allocate(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        var level = allocate(ProbeLevel.class);
        field(Level.class, "dimension").set(level, IMPORT);
        field(ServerLevel.class, "server").set(level, server);
        field(ServerLevel.class, "chunkSource").set(level, allocate(ProbeChunks.class));
        level.clock = new TickRateManager();

        var player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(player, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(player, ChunkPos.ZERO);
        field(Entity.class, "uuid").set(player, new UUID(0, 1));
        field(Entity.class, "forgeFluidTypeHeight").set(player, new Object2DoubleOpenHashMap<>());
        player.setLevelCallback(EntityInLevelCallback.NULL);
        player.abilities = new Abilities();
        player.connection = allocate(ProbeConnection.class);
        var transport = (ProbeConnection) player.connection;
        player.setPos(APPROACH);
        player.setYRot(-75); // Catch from an oblique approach.

        var active = (Map<MinecraftServer, Map<ResourceKey<Level>, Prepared>>)
                field(NovalisCollisionWorld.class, "ACTIVE").get(null);
        try {
            NovalisCollisionWorld.loaded(new LevelEvent.Load(level));
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            assertNull(transport.frame, "Unadmitted native movement does not start a ledge session");

            var collision = shelf();
            var profile = new OriginalCollisionProfile(IMPORT, 1,
                    new OriginalCollisionProfile.Footprint(-1, 0, -1, 0, 0, 128),
                    Set.of(DIGEST), lease -> collision);
            var identity = new NovalisCollisionIdentity(profile.version(), DIGEST);
            active.put(server, Map.of(IMPORT, new Prepared(profile, identity, collision, null)));
            NovalisCollisionWorld.loaded(new LevelEvent.Load(level)); // The production Original load entry point.
            assertFalse(Rac1LedgeTraversal.travel(player, false));
            assertEquals(Phase.IDLE, transport.frame.phase());
            assertEquals(Channel.SHIMMY, transport.channel);
            assertEquals(identity, transport.frame.geometry());

            transport.press(player, 0, false, false, false);
            Rac1LedgeTraversal.acceptedOrdinary(player, new Vec3(0, -.01, 0));
            assertTrue(Rac1LedgeTraversal.hasGrip(player));

            // After accepting the grip, looking across the wall must not turn A/D into forward/back.
            player.setYRot(0);
            for (int serial = 1; serial <= 6; serial++) advance(level, player, transport, serial, false, false, false);
            assertEquals(Phase.HOLD, transport.frame.phase());
            var center = player.position();

            for (int serial = 7; serial <= 10; serial++) advance(level, player, transport, serial, false, true, false);
            var afterLeft = player.position();
            assertTrue(afterLeft.z < center.z - .1, "A did not traverse the admitted lip");
            assertEquals(center.y, afterLeft.y, 1e-8);
            assertEquals(center.x, afterLeft.x, 1e-8);
            assertEquals(10, transport.frame.acknowledged());
            assertEquals(afterLeft, transport.frame.feet());
            assertTrue(Rac1LedgeTraversal.ownsPacket(player));

            for (int serial = 11; serial <= 14; serial++) advance(level, player, transport, serial, false, false, true);
            var afterRight = player.position();
            assertTrue(afterRight.z > afterLeft.z + .1, "D did not reverse along the admitted lip");
            assertEquals(afterRight, transport.frame.feet());
            assertTrue(Rac1LedgeTraversal.ownsPacket(player));

            var pending = new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(1, 1, 1),
                    player.getBoundingBox(), null);
            Supplier<List<MovingTriangleViews.Surface>> view = () -> List.of(pending);
            MovingTriangleViews.attach(level, view);
            try {
                assertFalse(Rac1LedgeTraversal.ownsPacket(player), "An unavailable moving view was treated as clear");
            } finally {
                MovingTriangleViews.detach(level, view);
            }

            for (int serial = 15; serial <= 40 && transport.frame.phase() == Phase.HOLD; serial++) {
                advance(level, player, transport, serial, serial == 15, false, false);
            }
            assertEquals(Phase.RELEASE, transport.frame.phase());
            assertTrue(transport.frame.onGround(), "Climb did not land on the baked top");
            assertEquals(65.5, transport.frame.feet().y, 1e-8);
            assertFalse(Rac1LedgeTraversal.hasGrip(player));

            active.remove(server);
            assertFalse(Rac1LedgeTraversal.ownsPacket(player), "Revoked admission kept packet authority");
        } finally {
            active.remove(server);
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static void advance(ProbeLevel level, ProbePlayer player, ProbeConnection transport, int serial,
                                boolean jump, boolean left, boolean right) {
        level.tick++;
        transport.press(player, serial, jump, left, right);
        assertTrue(Rac1LedgeTraversal.travel(player, false), "Ledge travel did not run at input " + serial);
    }

    private static Rac1StaticCollision.Result shelf() {
        var a = new Vec3(0, 64, -3);
        var b = new Vec3(0, 64, 3);
        var c = a.add(0, 1.5, 0);
        var d = b.add(0, 1.5, 0);
        var mesh = new TriangleMesh(List.of(
                new Triangle(a.add(-6, 0, 0), b.add(-6, 0, 0), b), new Triangle(a.add(-6, 0, 0), b, a),
                new Triangle(a, b, d), new Triangle(a, d, c),
                new Triangle(c, d, d.add(4, 0, 0)), new Triangle(c, d.add(4, 0, 0), c.add(4, 0, 0))));
        return new Rac1StaticCollision.Result(mesh, List.of(31, 31, 31, 31, 31, 31), List.of(), List.of(),
                Optional.of(new AABB(a.add(-6, 0, 0), d.add(4, 0, 0))), DIGEST,
                new Rac1StaticCollision.Census(0, 0, 6, 0, 0, 0, Map.of(31, 6)), 6, .75);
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

    // Stub world services and the transport; run actual enrollment, controls, probes and travel.
    private static final class ProbeLevel extends ServerLevel {
        private static final WorldBorder BORDER = new WorldBorder();
        long tick;
        TickRateManager clock;

        ProbeLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false, null);
        }

        @Override public WorldBorder getWorldBorder() { return BORDER; }
        @Override public long getGameTime() { return tick; }
        @Override public TickRateManager tickRateManager() { return clock; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return this; }
        @Override public int getHeight() { return 256; }
        @Override public int getMinBuildHeight() { return 0; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
        @Override public boolean containsAnyLiquid(AABB bounds) { return false; }
        @Override public boolean noCollision(Entity entity, AABB bounds) { return true; }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB bounds) { return List.of(); }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB bounds) { return List.of(); }
    }

    private static final class ProbeChunks extends ServerChunkCache {
        ProbeChunks() { super(null, null, null, null, null, null, 0, 0, false, null, null, null); }
        @Override public void move(ServerPlayer player) {}
    }

    private static final class ProbePlayer extends ServerPlayer {
        Abilities abilities;

        ProbePlayer() { super(null, null, null, null); }

        @Override public void setPos(double x, double y, double z) {
            setPosRaw(x, y, z);
            setBoundingBox(new AABB(x - .3, y, z - .3, x + .3, y + 1.8, z + .3));
        }

        @Override public void move(MoverType type, Vec3 delta) {
            var mesh = LevelTriangleMeshes.get(level()).orElseThrow();
            var path = TriangleMovement.resolve(mesh, getBoundingBox(), delta, List.of(), false, 0);
            setPos(position().add(path.displacement()));
            setOnGround(TriangleMovement.supported(mesh, getBoundingBox()));
        }

        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean isDescending() { return false; }
        @Override public boolean hasEffect(Holder<MobEffect> effect) { return false; }
        @Override public Abilities getAbilities() { return abilities; }
        @Override public Pose getPose() { return Pose.STANDING; }
        @Override public ItemStack getMainHandItem() { return ItemStack.EMPTY; }
        @Override public float maxUpStep() { return .6f; }
        @Override protected void checkSupportingBlock(boolean onGround, Vec3 movement) {}
        @Override public void doCheckFallDamage(double x, double y, double z, boolean ground) {}
        @Override public void checkMovementStatistics(double x, double y, double z) {}
    }

    private static final class ProbeConnection extends ServerGamePacketListenerImpl {
        Frame frame;
        Channel channel;

        ProbeConnection() { super(null, null, null, null); }

        @Override public boolean hasChannel(CustomPacketPayload.Type<?> type) { return true; }
        public boolean hasPendingPlatformCarry() { return false; }
        @Override public void resetPosition() {}

        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundCustomPayloadPacket custom) {
                switch (custom.payload()) {
                    case Frame update -> { frame = update; channel = Channel.BASE; }
                    case ShimmyFrame update -> { frame = update.base(); channel = Channel.SHIMMY; }
                    default -> throw new AssertionError(custom.payload());
                }
            }
        }

        void press(ProbePlayer player, int serial, boolean jump, boolean left, boolean right) {
            var base = new Input(frame.epoch(), serial, jump, false, false);
            long heldTick = frame.phase() == Phase.HOLD ? frame.tick() : -1;
            switch (channel.encode(base, heldTick, false, left, right)) {
                case Input input -> Rac1LedgeTraversal.accept(player, input);
                case ShimmyInput input -> Rac1LedgeTraversal.accept(player, input);
                default -> throw new AssertionError("Unexpected client controls");
            }
        }
    }
}
