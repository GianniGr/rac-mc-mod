package com.github.giannigr.racmc.gameplay.clank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorWater;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksRoute;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Offline observations of the real slide and Hydro ownership paths; no constructed world or network. */
class Rac1HydroWaterOwnershipTest {
    private static final Vec3 FEET = new Vec3(1, 0, 1);
    private static final long TICK = 21;
    private ProbeLevel level;
    private ProbePlayer player;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        level = allocate(ProbeLevel.class);
        level.border = new WorldBorder();
        level.clock = new TickRateManager();
        level.chunks = allocate(ProbeChunks.class);
        level.data = new DimensionDataStorage(null, null, null) {
            @Override
            public <T extends SavedData> T computeIfAbsent(SavedData.Factory<T> factory, String name) {
                return factory.constructor().get();
            }
        };
        level.tick = TICK;
        field(Level.class, "dimension").set(level, Level.OVERWORLD);
        player = allocate(ProbePlayer.class);
        var connection = allocate(ProbeConnection.class);
        connection.open = true;
        connection.ready = true;
        player.connection = connection;
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "uuid").set(player, UUID.randomUUID());
        field(Entity.class, "eyeHeight").setFloat(player, 1.62f);
        field(Player.class, "abilities").set(player, new Abilities());
        player.setDeltaMovement(Vec3.ZERO);
        position(FEET);
    }

    @AfterEach
    void unload() throws ReflectiveOperationException {
        ((Map<?, ?>) field(Rac1HydroRuntime.class, "CONTROLS").get(null)).remove(player.getUUID());
        ((Map<?, ?>) field(Rac1ClankServer.class, "SESSIONS").get(null)).remove(player.getUUID());
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }

    @Test
    void slideYieldsToActiveHydroWithoutRecursingAndKeepsItsOwnContactSuppression() throws Exception {
        attachExterior(4, List.of(new Rac1StaticCollision.WaterFace(plane(3), 0)), List.of());
        field(Entity.class, "onGround").setBoolean(player, true);

        assertTrue(Rac1HydroWater.observe(player).propulsion(), "A candidate has not taken ownership");
        level.chunks.loaded = allocate(LevelChunk.class);
        assertFalse(advanceSlide().equals(Vec3.ZERO));
        var body = player.getBoundingBox().deflate(.001);
        assertTrue(WaterworksSlide.suppressBasinContact(player));
        assertNull(AuthoredWater.contact(player, body));
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());

        Rac1ClankServer.session(player).testEquipment(Rac1ClankEquipment.Module.HELI);
        var controlFactory = Rac1HydroRuntime.class.getDeclaredMethod("control", ServerPlayer.class);
        controlFactory.setAccessible(true);
        // Seed the state immediately after a collision-checked Hydro substep, without moving a player.
        var control = controlFactory.invoke(null, player);
        field(control.getClass(), "tick").setLong(control, TICK);
        field(control.getClass(), "controlled").setBoolean(control, true);

        assertNotNull(AuthoredWater.contact(player, body));
        assertTrue(Rac1ClankRuntime.ownsTravel(player));
        assertTrue(Rac1HydroWater.observe(player).propulsion());

        position(FEET.add(0, 4, 0));
        assertFalse(Rac1ClankRuntime.ownsTravel(player), "Already controlled this tick, but no longer in water");
        field(control.getClass(), "handoff").setBoolean(control, true);
        assertTrue(Rac1ClankRuntime.ownsTravel(player), "A collision-checked handoff still consumes this tick");
        position(FEET);
        field(control.getClass(), "tick").setLong(control, TICK - 1);
        assertTrue(WaterworksSlide.suppressBasinContact(player), "Past Hydro ownership cannot keep the slide off");
        assertNull(AuthoredWater.contact(player, body));
    }

    @Test
    void declinedSlideEntryPreservesVerifiedAuthoredWater() throws Exception {
        attachExterior(4, List.of(new Rac1StaticCollision.WaterFace(plane(3), 0)), List.of());
        field(Entity.class, "onGround").setBoolean(player, true);
        var connection = (ProbeConnection) player.connection;

        player.connection = null;
        assertWaterPreserved("missing movement connection");
        assertEquals(Vec3.ZERO, advanceSlide());
        player.connection = connection;
        connection.open = false;
        assertWaterPreserved("cold connection");
        assertEquals(Vec3.ZERO, advanceSlide());
        connection.open = true;
        connection.ready = false;
        assertWaterPreserved("carry cannot be recorded");
        assertEquals(Vec3.ZERO, advanceSlide());
        connection.ready = true;
        assertEquals(Vec3.ZERO, advanceSlide());
        assertWaterPreserved("unloaded swept area");
        level.chunks.loaded = allocate(LevelChunk.class);
        player.clippedStep = Vec3.ZERO;
        assertEquals(Vec3.ZERO, advanceSlide());
        assertWaterPreserved("sweep found no effective step");
        position(FEET.add(.8, 0, 0));
        player.clippedStep = new Vec3(0, 0, .125);
        WaterworksSlide.tick(new PlayerTickEvent.Post(player));
        assertNotNull(connection.carry);
        assertEquals(PlatformCarryNetwork.WATERWORKS_CORRECTION, connection.carry.entityId());
        assertEquals(player.clippedStep, connection.carry.displacement());
        assertWaterPreserved("partial collision displacement is only a correction");
    }

    @Test
    void onlyLiveAcceptedSlideStepsOwnContinuationAndRunout() throws Exception {
        attachExterior(4, List.of(new Rac1StaticCollision.WaterFace(plane(3), 0)), List.of());
        field(Entity.class, "onGround").setBoolean(player, true);
        level.chunks.loaded = allocate(LevelChunk.class);

        var connection = (ProbeConnection) player.connection;
        WaterworksSlide.tick(new PlayerTickEvent.Post(player));
        assertNotNull(connection.carry);
        assertEquals(PlatformCarryNetwork.WATERWORKS_FLOW, connection.carry.entityId());
        assertTrue(WaterworksSlide.suppressBasinContact(player));
        level.tick++;
        assertTrue(WaterworksSlide.suppressBasinContact(player), "A ready continuation bridges the tick boundary");
        level.blocked = true;
        assertWaterPreserved("new obstruction before the next advance");
        assertEquals(Vec3.ZERO, advanceSlide());
        assertWaterPreserved("blocked continuation");

        level.blocked = false;
        position(FEET.add(.8, 0, 0));
        assertFalse(advanceSlide().equals(Vec3.ZERO));
        level.tick++;
        level.chunks.loaded = null;
        assertWaterPreserved("accepted ride entered an unavailable area");
        assertEquals(Vec3.ZERO, advanceSlide());
        level.chunks.loaded = allocate(LevelChunk.class);
        assertFalse(advanceSlide().equals(Vec3.ZERO), "Chunk unavailability does not pin the actor as blocked");
        connection.ready = false;
        assertWaterPreserved("carry stopped being authorized");
        connection.ready = true;
        connection.teleport++;
        assertWaterPreserved("teleport retired the old connection baseline");

        position(FEET.add(1.7, 0, 0));
        assertFalse(advanceSlide().equals(Vec3.ZERO));
        position(FEET.add(2, 0, 0));
        level.tick++;
        assertTrue(WaterworksSlide.suppressBasinContact(player), "An accepted approach owns its authorized runout");
        assertFalse(advanceSlide().equals(Vec3.ZERO));
        assertTrue(WaterworksSlide.suppressBasinContact(player));
        for (int i = 2; i < 10; i++) {
            level.tick++;
            assertFalse(advanceSlide().equals(Vec3.ZERO));
            assertTrue(WaterworksSlide.suppressBasinContact(player));
        }
        level.tick++;
        assertWaterPreserved("runout completed");
        assertEquals(Vec3.ZERO, advanceSlide());
        position(FEET);
        assertFalse(advanceSlide().equals(Vec3.ZERO));
        level.tick += 2;
        assertWaterPreserved("accepted displacement did not renew");
    }

    private void assertWaterPreserved(String why) {
        assertNotNull(AuthoredWater.contact(player, player.getBoundingBox()), why);
        assertTrue(Rac1HydroWater.observe(player).propulsion(), why);
    }

    private Vec3 advanceSlide() throws Exception {
        var get = WaterworksSlide.class.getDeclaredMethod("get", Level.class);
        get.setAccessible(true);
        var advance = WaterworksSlide.class.getDeclaredMethod("advance", ServerPlayer.class);
        advance.setAccessible(true);
        return (Vec3) advance.invoke(get.invoke(null, level), player);
    }

    @Test
    void exteriorRiverAdmitsSwimmingButRejectsUnbackedMarkersAndQuicksand() throws Exception {
        var decoration = plane(3, 8);
        var quicksand = new Rac1StaticCollision.ContactFace(plane(3, 16), 0x83);
        attachExterior(0, List.of(new Rac1StaticCollision.WaterFace(plane(3), 0),
                new Rac1StaticCollision.WaterFace(decoration, 0)), List.of(quicksand));

        assertTrue(Rac1HydroWater.observe(player).propulsion(), "A swimmer flush with the bed qualifies");
        Rac1HydroRuntime.stepTick(player);
        assertFalse(Rac1HydroRuntime.snapshot(player).access(), "Immersion alone does not grant Hydro access");
        Rac1ClankServer.session(player).testEquipment(Rac1ClankEquipment.Module.HELI);
        Rac1HydroRuntime.stepTick(player);
        assertTrue(Rac1HydroRuntime.snapshot(player).wet());
        assertEquals(Rac1HydroWater.Mode.SUBMERGED, Rac1HydroRuntime.snapshot(player).water());

        position(FEET.add(0, 2, 0));
        level.tick++;
        Rac1HydroRuntime.stepTick(player);
        assertTrue(Rac1HydroRuntime.snapshot(player).wet());
        assertEquals(Rac1HydroWater.Mode.SURFACE, Rac1HydroRuntime.snapshot(player).water());
        assertFalse(Rac1HydroRuntime.snapshot(player).controlled(), "Surface swimming is native travel");

        position(FEET.add(0, -.25, 0));
        assertNotNull(AuthoredWater.contact(player, player.getBoundingBox()));
        assertTrue(AuthoredWater.contains(level, player, player.getEyePosition()));
        assertFalse(Rac1HydroWater.observe(player).propulsion(), "An eye above the bed cannot qualify feet below it");
        level.tick++;
        Rac1HydroRuntime.stepTick(player);
        assertFalse(Rac1HydroRuntime.snapshot(player).wet());

        position(FEET.add(8, 0, 0));
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());
        position(FEET.add(16, 0, 0));
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode(), "Quicksand is contact-only");
    }

    @Test
    void anyAdmittedWaterVolumeCanPowerHydroWithinTheExistingLimits() throws Exception {
        var volume = new Basin(new AABB(0, 0, 0, 4, 3, 4));
        AuthoredWater.attach(level, volume, actor -> volume.suppressed);
        assertEquals(Rac1HydroWater.Mode.SUBMERGED, Rac1HydroWater.observe(player).mode());
        assertTrue(Rac1HydroWater.observe(player).propulsion());

        volume.current = new Vec3(.01, 0, 0);
        assertTrue(Rac1HydroWater.observe(player).propulsion(), "An authored river current is still swimmable under power");
        volume.current = Vec3.ZERO;
        player.waterEfficiency = .5;
        assertFalse(Rac1HydroWater.observe(player).propulsion());
        player.waterEfficiency = 0;

        position(FEET.add(0, 2.5, 0));
        assertEquals(Rac1HydroWater.Mode.WADING, Rac1HydroWater.observe(player).mode());
        assertFalse(Rac1HydroWater.observe(player).propulsion());
        position(FEET.add(5, 0, 0));
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());
        position(FEET);
        volume.suppressed = true;
        assertEquals(Rac1HydroWater.Mode.DRY, Rac1HydroWater.observe(player).mode());
    }

    private void attachExterior(int bedSurface, List<Rac1StaticCollision.WaterFace> markers,
                                List<Rac1StaticCollision.ContactFace> contacts) throws Exception {
        field(Level.class, "dimension").set(level, NovalisLevel.LEVEL);
        var mesh = new TriangleMesh(List.of(plane(0)));
        var collision = new Rac1StaticCollision.Result(mesh, List.of(bedSurface),
                markers, contacts, Optional.empty(), "",
                new Rac1StaticCollision.Census(0, 0, markers.size(), 0, 0, 0, Map.of(bedSurface, 1)), 1, 1);
        LevelTriangleMeshes.register(level, mesh);
        WaterworksSlide.attach(level, collision, new WaterworksRoute(List.of(List.of(FEET, FEET.add(2, 0, 0)))));
        NovalisExteriorWater.attach(level, new NovalisWaterVolume(collision));
    }

    private void position(Vec3 feet) throws ReflectiveOperationException {
        position(player, feet);
    }

    private static void position(Player player, Vec3 feet) throws ReflectiveOperationException {
        field(Entity.class, "position").set(player, feet);
        player.setBoundingBox(new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3));
    }

    private static TriangleMesh.Triangle plane(double y) {
        return plane(y, 0);
    }

    private static TriangleMesh.Triangle plane(double y, double x) {
        return new TriangleMesh.Triangle(new Vec3(x, y, 0), new Vec3(x, y, 6), new Vec3(x + 6, y, 0));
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

    private static final class Basin implements AuthoredWater.Volume {
        private final AABB bounds;
        Vec3 current = Vec3.ZERO;
        boolean suppressed;

        private Basin(AABB bounds) { this.bounds = bounds; }

        @Override public AuthoredWater.Contact contact(AABB body) {
            return bounds.intersects(body) ? new AuthoredWater.Contact(bounds.maxY - body.minY, current) : null;
        }

        @Override public boolean contains(Vec3 point) { return bounds.contains(point); }
    }

    private static final class ProbeLevel extends ServerLevel {
        WorldBorder border;
        DimensionDataStorage data;
        TickRateManager clock;
        ProbeChunks chunks;
        long tick;
        boolean blocked;

        private ProbeLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false, null);
        }

        @Override public long getGameTime() { return tick; }
        @Override public TickRateManager tickRateManager() { return clock; }
        @Override public ServerChunkCache getChunkSource() { return chunks; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public boolean noBlockCollision(Entity entity, AABB area) { return !blocked; }
        @Override public DimensionDataStorage getDataStorage() { return data; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB area) { return List.of(); }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB area) { return List.of(); }
    }

    private static final class ProbeChunks extends ServerChunkCache {
        LevelChunk loaded;

        private ProbeChunks() { super(null, null, null, null, null, null, 0, 0, false, null, null, null); }

        @Override public LevelChunk getChunkNow(int x, int z) { return loaded; }
        @Override public void broadcastAndSend(Entity entity, Packet<?> packet) {}
        @Override public void move(ServerPlayer player) {}
    }

    private static final class ProbePlayer extends ServerPlayer {
        double waterEfficiency;
        Vec3 clippedStep;

        private ProbePlayer() { super(null, null, null, null); }

        @Override public boolean isAlive() { return true; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isVehicle() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isAutoSpinAttack() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isSprinting() { return false; }
        @Override public Pose getPose() { return Pose.STANDING; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean hasEffect(Holder<MobEffect> effect) { return false; }
        @Override public double getAttributeValue(Holder<Attribute> attribute) { return waterEfficiency; }
        @Override public int getAirSupply() { return getMaxAirSupply(); }
        @Override public float maxUpStep() { return .6f; }
        @Override public void resetFallDistance() { fallDistance = 0; }
        @Override public void move(MoverType type, Vec3 step) {
            try {
                Rac1HydroWaterOwnershipTest.position(this, position().add(clippedStep == null ? step : clippedStep));
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        }
    }

    private static final class ProbeConnection extends ServerGamePacketListenerImpl
            implements Rac1ClankConnectionAccess, PlatformMovement {
        boolean open;
        boolean ready;
        int teleport;
        long sequence;
        PlatformCarryNetwork.Carry carry;

        private ProbeConnection() { super(null, null, null, null); }

        @Override public boolean isAcceptingMessages() { return open; }
        @Override public boolean racmc$clankAwaitingTeleport() { return false; }
        @Override public boolean canCarryOnPlatform() { return ready; }
        @Override public long recordPlatformStep(Vec3 displacement) { return ++sequence; }
        @Override public void acknowledgePlatformStep(long sequence) { throw new AssertionError("Unexpected ACK"); }
        @Override public boolean hasPlatformStep(long sequence) { return false; }
        @Override public int platformTeleportId() { return teleport; }
        @Override public void resetPosition() {}
        @Override public void send(Packet<?> packet) {
            carry = (PlatformCarryNetwork.Carry) ((ClientboundCustomPayloadPacket) packet).payload();
        }
    }
}
