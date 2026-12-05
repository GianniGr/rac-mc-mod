package com.github.giannigr.racmc.levels.rac1.kerwan;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel.Rider;
import com.google.common.collect.ImmutableList;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SyncedDataHolder;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CPU fixture: vanilla listener and tracker, in-memory recipients, and no world or connection construction. */
class KerwanCableTrackingTest {
    private static final Vec3 START = new Vec3(31.75, 72, -3);
    private static final Vec3 EXIT = new Vec3(32.125, 71.875, -3);
    private static final Vec3 MOMENTUM = new Vec3(1.125, -.375, 0);
    private static boolean plainJUnit;

    private ProbePlayer player;
    private ProbeLevel level;
    private ProbeConnection connection;
    private final List<Packet<?>> observers = new ArrayList<>();

    @BeforeAll
    static void bootstrapRegistries() throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        plainJUnit = LoadingModList.get() == null;
        // The standalone runner has no loader session; feature flags only need an empty mod list.
        if (plainJUnit) LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        try {
            Bootstrap.bootStrap();
        } finally {
            if (plainJUnit) field(LoadingModList.class, "INSTANCE").set(null, null);
        }
    }

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        level = allocate(ProbeLevel.class);
        level.chunks = allocate(ProbeChunks.class);
        level.chunks.sections = new ArrayList<>();
        player = allocate(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "passengers").set(player, ImmutableList.of());
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "blockPosition").set(player, BlockPos.ZERO);
        field(Entity.class, "chunkPosition").set(player, ChunkPos.ZERO);
        player.setLevelCallback(EntityInLevelCallback.NULL);
        var data = SynchedEntityData.class.getDeclaredConstructor(SyncedDataHolder.class,
                SynchedEntityData.DataItem[].class);
        data.setAccessible(true);
        player.data = data.newInstance(player, new SynchedEntityData.DataItem<?>[] {
                new SynchedEntityData.DataItem<>(ProbePlayer.PHASE, KerwanCablePose.SLIDE)
        });
        player.attributes = new AttributeMap(AttributeSupplier.builder().build());
        player.acceptFeet(START);
        player.setDeltaMovement(Vec3.ZERO);
        player.setLastSectionPos(SectionPos.of(player));
        connection = allocate(ProbeConnection.class);
        if (!plainJUnit) {
            // Unsafe skips the platform mixin's initializer. Its teleport hooks use these frames.
            field(ServerGamePacketListenerImpl.class, "racmc$platformFrames").set(connection, new PlatformCarryFrames());
        }
        connection.player = player;
        connection.owner = new ArrayList<>();
        player.connection = connection;
    }

    @AfterEach
    void clearRide() {
        if (player != null) KerwanCableTravel.teleport(player);
    }

    @Test
    void acceptedFeetRebaseBothListenerBaselinesAndMoveTheVanillaChunkOwnerOnlyAcrossSections() throws Exception {
        KerwanCableTravel.rebaseAcceptedPosition(player); // Stationary accepted step.
        player.acceptFeet(START.add(.125, 0, 0));
        KerwanCableTravel.rebaseAcceptedPosition(player);
        assertTrue(level.chunks.sections.isEmpty());

        player.acceptFeet(EXIT);
        KerwanCableTravel.rebaseAcceptedPosition(player); // No rotation, ground change, or inbound move.
        KerwanCableTravel.rebaseAcceptedPosition(player);
        assertEquals(List.of(SectionPos.of(2, 4, -1)), level.chunks.sections);
        assertEquals(SectionPos.of(player), player.getLastSectionPos());
        for (String prefix : List.of("firstGood", "lastGood")) {
            assertEquals(EXIT.x, field(ServerGamePacketListenerImpl.class, prefix + "X").getDouble(connection));
            assertEquals(EXIT.y, field(ServerGamePacketListenerImpl.class, prefix + "Y").getDouble(connection));
            assertEquals(EXIT.z, field(ServerGamePacketListenerImpl.class, prefix + "Z").getDouble(connection));
        }
        assertTrue(connection.owner.isEmpty(), "Rebasing doesn't request an ACK");
    }

    @Test
    void negotiatedReleaseBundlesOwnerMomentumAndDeliversObserverMotionAfterTrackedPositionAndIdle() throws Exception {
        var tracker = trackerAtStart();
        release(true);

        assertTrue(observers.isEmpty(), "Connection tick sends only to the owner");
        var bundle = assertInstanceOf(ClientboundBundlePacket.class, connection.owner.getFirst());
        var packets = new ArrayList<Packet<?>>();
        bundle.subPackets().forEach(packets::add);
        assertEquals(2, packets.size());
        var position = assertInstanceOf(ClientboundPlayerPositionPacket.class, packets.getFirst());
        assertEquals(EXIT.x, position.getX());
        assertEquals(EXIT.y, position.getY());
        assertEquals(EXIT.z, position.getZ());
        assertEquals(Set.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT), position.getRelativeArguments());
        assertMotion(packets.getLast(), MOMENTUM);
        assertFalse(player.hurtMarked);
        assertEquals(SectionPos.of(player), player.getLastSectionPos());

        // The tracker samples current motion. It must not replay it on the owner after the bundle.
        Vec3 trackedMotion = MOMENTUM.scale(.8);
        player.setDeltaMovement(trackedMotion);
        trackChanges(tracker);
        assertTrackedRelease(trackedMotion);
        trackChanges(tracker);
        assertEquals(3, observers.size(), "Release is consumed by one tracker pass");
        assertEquals(List.of(bundle, observers.get(1)), connection.owner);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void legacyAndIndependentHurtMotionKeepTheNativeBroadcastAndOwnerSend(boolean negotiated) throws Exception {
        var tracker = trackerAtStart();
        release(negotiated);
        assertEquals(!negotiated, player.hurtMarked);
        player.hurtMarked = true; // For the negotiated case, independent vanilla motion takes precedence.
        assertTrue(observers.isEmpty(), "Connection tick sends only to the owner");
        int ownerPacketsBeforeTracking = connection.owner.size();
        assertEquals(negotiated ? 1 : 0, ownerPacketsBeforeTracking);
        trackChanges(tracker);
        assertTrackedRelease(MOMENTUM);
        trackChanges(tracker);
        assertEquals(3, observers.size());
        var ownerTrackedPackets = connection.owner.subList(ownerPacketsBeforeTracking, connection.owner.size());
        assertEquals(List.of(observers.get(1), observers.getLast()), ownerTrackedPackets);
        assertSame(observers.getLast(), connection.owner.getLast());
    }

    private ServerEntity trackerAtStart() {
        var type = EntityType.PLAYER;
        var tracker = new ServerEntity(level, player, type.updateInterval(), type.trackDeltas(), observers::add);
        tracker.sendChanges();
        observers.clear();
        connection.owner.clear();
        return tracker;
    }

    private void trackChanges(ServerEntity tracker) {
        // Standalone JUnit emulates the hook around the native hurtMarked branch, which clears the flag.
        boolean nativeHurtMotion = player.hurtMarked;
        if (plainJUnit && nativeHurtMotion) KerwanCableTravel.sendObserverRelease(player, observers::add);
        tracker.sendChanges();
        if (plainJUnit && !nativeHurtMotion) KerwanCableTravel.sendObserverRelease(player, observers::add);
    }

    private void assertTrackedRelease(Vec3 velocity) {
        assertEquals(3, observers.size());
        var position = assertInstanceOf(ClientboundMoveEntityPacket.Pos.class, observers.getFirst());
        var positionCodec = new VecDeltaCodec();
        positionCodec.setBase(START);
        assertEquals(EXIT, positionCodec.decode(position.getXa(), position.getYa(), position.getZa()));
        var pose = assertInstanceOf(ClientboundSetEntityDataPacket.class, observers.get(1));
        assertEquals(KerwanCablePose.IDLE, pose.packedItems().getFirst().value());
        assertMotion(observers.getLast(), velocity);
    }

    private static void assertMotion(Packet<?> packet, Vec3 velocity) {
        var motion = assertInstanceOf(ClientboundSetEntityMotionPacket.class, packet);
        assertEquals(velocity.x, motion.getXa(), 1.0 / 8000);
        assertEquals(velocity.y, motion.getYa(), 1.0 / 8000);
        assertEquals(velocity.z, motion.getZa(), 1.0 / 8000);
    }

    private void release(boolean negotiated) throws ReflectiveOperationException {
        player.acceptFeet(EXIT);
        var rider = new Rider();
        rider.ownerEpoch = negotiated ? 1 : 0;
        @SuppressWarnings("unchecked")
        var riders = (Map<ServerPlayer, Rider>) field(KerwanCableTravel.class, "RIDERS").get(null);
        riders.put(player, rider);
        var stop = KerwanCableTravel.class.getDeclaredMethod("stop", ServerPlayer.class, Rider.class, Vec3.class);
        stop.setAccessible(true);
        stop.invoke(null, player, rider, MOMENTUM);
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

    private static final class ProbeLevel extends ServerLevel {
        ProbeChunks chunks;

        private ProbeLevel() {
            super(null, null, null, null, null, null, null, false, 0, List.of(), false, null);
        }

        @Override public long getGameTime() { return 12; }
        @Override public ServerChunkCache getChunkSource() { return chunks; }
    }

    private static final class ProbeChunks extends ServerChunkCache {
        List<SectionPos> sections;

        private ProbeChunks() { super(null, null, null, null, null, null, 0, 0, false, null, null, null); }

        @Override public void move(ServerPlayer player) {
            var section = SectionPos.of(player);
            sections.add(section);
            player.setLastSectionPos(section);
        }
    }

    private static final class ProbePlayer extends ServerPlayer implements KerwanCablePose {
        private static final EntityDataAccessor<Integer> PHASE = new EntityDataAccessor<>(0, EntityDataSerializers.INT);
        SynchedEntityData data;
        AttributeMap attributes;

        private ProbePlayer() { super(null, null, null, null); }

        void acceptFeet(Vec3 feet) { setPosRaw(feet.x, feet.y, feet.z); }

        @Override public SynchedEntityData getEntityData() { return data; }
        @Override public AttributeMap getAttributes() { return attributes; }
        @Override public boolean isFallFlying() { return false; }
        @Override public void resetFallDistance() { fallDistance = 0; }
        @Override public void absMoveTo(double x, double y, double z, float yaw, float pitch) {
            setPosRaw(x, y, z);
        }
        @Override public int racmc$cablePose() { return data.get(PHASE); }
        @Override public void racmc$cablePose(int phase) { data.set(PHASE, phase); }
        @Override public float racmc$cableHeading() { return Float.NaN; }
        @Override public void racmc$cableHeading(float heading) {}
    }

    private static final class ProbeConnection extends ServerGamePacketListenerImpl {
        List<Packet<?>> owner;

        private ProbeConnection() { super(null, null, null, null); }

        @Override public boolean isAcceptingMessages() { return true; }
        @Override public void send(Packet<?> packet) {
            if (plainJUnit && packet instanceof ClientboundPlayerPositionPacket baseline
                    && KerwanCableTravel.sendingRelease(player)) {
                packet = KerwanCableTravel.releaseBaseline(player, baseline);
            }
            owner.add(packet);
        }
    }
}
