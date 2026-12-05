package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import sun.misc.Unsafe;

/** Exercises the injected connection bridge without constructing a world or opening a connection. */
final class RilgarLiftScopeTest {
    private static final Vec3 STEP = new Vec3(.25, 0, 0);

    @Test
    @SuppressWarnings("unchecked")
    void withdrawalAndSameDimensionReplacementStopOffsetBeforeVanillaClear() throws Exception {
        var unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        var before = (ServerLevel) unsafe.allocateInstance(ServerLevel.class);
        var after = (ServerLevel) unsafe.allocateInstance(ServerLevel.class);
        var key = field(Level.class, "dimension");
        var dimension = RilgarCollisionProfile.DISTRICT.level();
        key.set(before, dimension);
        key.set(after, dimension);
        var server = (MinecraftServer) unsafe.allocateInstance(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        field(ServerLevel.class, "server").set(after, server);
        var player = (ProbePlayer) unsafe.allocateInstance(ProbePlayer.class);
        var playerLevel = field(Entity.class, "level");
        playerLevel.set(player, before);
        var connection = (ProbeConnection) unsafe.allocateInstance(ProbeConnection.class);
        field(ServerGamePacketListenerImpl.class, "player").set(connection, player);
        player.connection = connection;
        var queueField = Arrays.stream(ServerGamePacketListenerImpl.class.getDeclaredFields())
                .filter(f -> f.getType() == PlatformCarryFrames.class).findFirst().orElseThrow();
        queueField.setAccessible(true);
        var queue = new PlatformCarryFrames();
        queueField.set(connection, queue);
        var movement = PlatformMovement.class.cast(connection);
        var offset = Arrays.stream(ServerGamePacketListenerImpl.class.getDeclaredMethods())
                .filter(method -> method.getName().contains("racmc$platformOffset"))
                .findFirst().orElseThrow();
        offset.setAccessible(true);
        var packet = new ServerboundMovePlayerPacket.Pos(0, 0, 0, true);
        var districts = (Map<ServerLevel, RilgarLiftDistrict>) field(RilgarLiftDistrict.class, "LEVELS").get(null);
        var old = new Scope(dimension, Source.LIFT, 1, 1);
        var freshWatch = new Scope(dimension, Source.LIFT, 1, 2);
        var reattached = new Scope(dimension, Source.LIFT, 2, 3);
        var replacement = new Scope(dimension, Source.LIFT, 3, 4);
        var watching = new IdentityHashMap<ServerPlayer, RilgarLiftWatch>();
        watching.put(player, new RilgarLiftWatch(old, 0));
        districts.put(before, district(unsafe, before, old.generation(), watching));
        try {
            long sequence = movement.recordPlatformStep(old, STEP);
            assertEquals(STEP, offset.invoke(connection, packet));

            watching.put(player, new RilgarLiftWatch(freshWatch, 0));
            assertEquals(Vec3.ZERO, offset.invoke(connection, packet));
            assertFalse(movement.acknowledgePlatformStep(old, sequence));
            assertFalse(movement.canCarryOnPlatform(freshWatch));

            districts.remove(before);
            assertEquals(Vec3.ZERO, offset.invoke(connection, packet));
            watching.put(player, new RilgarLiftWatch(reattached, 0));
            districts.put(before, district(unsafe, before, reattached.generation(), watching));
            assertEquals(Vec3.ZERO, offset.invoke(connection, packet));
            assertFalse(movement.canCarryOnPlatform(reattached));

            playerLevel.set(player, after);
            Map<ServerPlayer, RilgarLiftWatch> nextWatching = Map.of(player, new RilgarLiftWatch(replacement, 0));
            districts.put(after, district(unsafe, after, replacement.generation(), nextWatching));
            assertEquals(Vec3.ZERO, offset.invoke(connection, packet));
            assertTrue(queue.hasPending()); // The old head remains ordered until the native rebase.
            assertFalse(movement.canCarryOnPlatform(replacement));

            connection.teleport(0, 0, 0, 0, 0);
            assertFalse(queue.hasPending());
            assertTrue(connection.sent instanceof ClientboundPlayerPositionPacket);
            assertFalse(movement.canCarryOnPlatform(replacement));
            int teleport = movement.platformTeleportId();
            connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(teleport - 1));
            assertFalse(movement.canCarryOnPlatform(replacement));
            connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(teleport));
            assertTrue(movement.canCarryOnPlatform(replacement));
            long current = movement.recordPlatformStep(replacement, STEP);
            assertTrue(current > sequence);
            assertEquals(STEP, offset.invoke(connection, packet));
            assertTrue(movement.acknowledgePlatformStep(replacement, current));
        } finally {
            districts.remove(before);
            districts.remove(after);
        }
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = RelativeMovement.class, names = {"X", "Y", "Z", "Y_ROT"})
    @SuppressWarnings("unchecked")
    void delayedRejectionRequiresAnAcknowledgedAbsolutePosition(RelativeMovement relative) throws Exception {
        var unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        var level = (ServerLevel) unsafe.allocateInstance(ServerLevel.class);
        var dimension = RilgarCollisionProfile.DISTRICT.level();
        field(Level.class, "dimension").set(level, dimension);
        var server = (MinecraftServer) unsafe.allocateInstance(DedicatedServer.class);
        field(MinecraftServer.class, "serverThread").set(server, Thread.currentThread());
        field(ServerLevel.class, "server").set(level, server);
        var chunks = (ProbeChunks) unsafe.allocateInstance(ProbeChunks.class);
        chunks.loaded = (LevelChunk) unsafe.allocateInstance(LevelChunk.class);
        field(ServerLevel.class, "chunkSource").set(level, chunks);
        var player = (ProbePlayer) unsafe.allocateInstance(ProbePlayer.class);
        field(Entity.class, "level").set(player, level);
        field(Entity.class, "position").set(player, Vec3.ZERO);
        field(Entity.class, "chunkPosition").set(player, new ChunkPos(0, 0));
        var connection = (ProbeConnection) unsafe.allocateInstance(ProbeConnection.class);
        field(ServerGamePacketListenerImpl.class, "player").set(connection, player);
        player.connection = connection;
        var queueField = Arrays.stream(ServerGamePacketListenerImpl.class.getDeclaredFields())
                .filter(f -> f.getType() == PlatformCarryFrames.class).findFirst().orElseThrow();
        queueField.setAccessible(true);
        var queue = new PlatformCarryFrames();
        queueField.set(connection, queue);
        var movement = PlatformMovement.class.cast(connection);
        var scope = new Scope(dimension, Source.LIFT, 11, 12);
        var watch = new RilgarLiftWatch(scope, 0);
        var districts = (Map<ServerLevel, RilgarLiftDistrict>) field(RilgarLiftDistrict.class, "LEVELS").get(null);
        districts.put(level, district(unsafe, level, scope.generation(), Map.of(player, watch)));
        try {
            long acknowledged = movement.recordPlatformStep(scope, STEP);
            assertTrue(movement.acknowledgePlatformStep(scope, acknowledged));
            long rejected = movement.recordPlatformStep(scope, STEP);
            long later = movement.recordPlatformStep(scope, STEP);
            var nack = new RilgarLiftNetwork.Request(scope.generation(), scope.watch(), rejected);

            connection.teleport(0, 0, 0, 0, 0, relative == null ? Set.of() : Set.of(relative));
            int teleport = movement.platformTeleportId();
            RilgarLiftDistrict.request(player, nack);
            assertFalse(watch.correcting());
            connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(teleport));
            assertFalse(movement.canCarryOnPlatform(scope)); // No fresh carry can overtake the retry.
            assertEquals(Vec3.ZERO, queue.offset());

            RilgarLiftDistrict.request(player, new RilgarLiftNetwork.Request(10, scope.watch(), rejected));
            RilgarLiftDistrict.request(player, new RilgarLiftNetwork.Request(scope.generation(), 13, rejected));
            RilgarLiftDistrict.request(player, new RilgarLiftNetwork.Request(scope.generation(), scope.watch(), acknowledged));
            RilgarLiftDistrict.request(player, new RilgarLiftNetwork.Request(scope.generation(), scope.watch(), later + 1));
            RilgarLiftDistrict.request(player, new RilgarLiftNetwork.Request(scope.generation(), scope.watch(), later));
            assertFalse(watch.correcting());
            assertFalse(movement.correctPlatformStep(new Scope(dimension, Source.TAXI, 11, 12), rejected));

            RilgarLiftDistrict.request(player, nack);
            assertTrue(watch.correcting());
            var row = new RilgarLiftNetwork.Row(2, RilgarLiftMotion.State.initial(0, 0));
            var snapshot = new RilgarLiftNetwork.Snapshot(11, 12, 4, List.of(row, row, row), 0, Vec3.ZERO);
            Runnable unexpectedRebase = () -> { throw new AssertionError("Unexpected extra rebase"); };
            if (relative == null || relative == RelativeMovement.Y_ROT) {
                assertEquals(teleport, movement.platformTeleportId());
            } else {
                int correction = movement.platformTeleportId();
                assertNotEquals(teleport, correction);
                var absolute = (ClientboundPlayerPositionPacket) connection.sent;
                assertEquals(correction, absolute.getId());
                assertEquals(Set.of(), absolute.getRelativeArguments());
                connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(teleport));
                assertNull(watch.baseline(movement, unexpectedRebase, snapshot));
                connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(correction));
            }
            var baseline = watch.baseline(movement, unexpectedRebase, snapshot);
            assertNotNull(baseline);
            assertEquals(snapshot, baseline.snapshot());
            assertEquals(rejected, baseline.rejectedCarry());
            assertEquals(later, baseline.retiredThrough());

            long fresh = movement.recordPlatformStep(scope, STEP);
            assertTrue(fresh > later);
            RilgarLiftDistrict.request(player, nack);
            assertFalse(watch.correcting());
            assertEquals(STEP, queue.offset());
            assertTrue(movement.acknowledgePlatformStep(scope, fresh));

            long legacy = movement.recordPlatformStep(STEP);
            RilgarLiftDistrict.request(player, nack);
            assertFalse(watch.correcting());
            assertTrue(movement.hasPlatformStep(legacy));
            movement.acknowledgePlatformStep(legacy);

            // A client that accepted its pre-teleport carry drains the metadata without a baseline.
            long accepted = movement.recordPlatformStep(scope, STEP);
            connection.teleport(0, 0, 0, 0, 0);
            RilgarLiftDistrict.acknowledge(player, new RilgarLiftNetwork.Ack(11, 12, accepted));
            connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(movement.platformTeleportId()));
            assertTrue(movement.canCarryOnPlatform(scope));
            assertEquals(Vec3.ZERO, queue.offset());
        } finally {
            districts.remove(level);
        }
    }

    private static RilgarLiftDistrict district(Unsafe unsafe, ServerLevel level, long generation,
                                                Map<ServerPlayer, RilgarLiftWatch> watching) throws Exception {
        var district = (RilgarLiftDistrict) unsafe.allocateInstance(RilgarLiftDistrict.class);
        field(RilgarLiftDistrict.class, "level").set(district, level);
        field(RilgarLiftDistrict.class, "generation").setLong(district, generation);
        field(RilgarLiftDistrict.class, "watching").set(district, watching);
        return district;
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class ProbePlayer extends ServerPlayer {
        private ProbePlayer() {
            super(null, null, null, null); // Allocated without a world or constructor.
        }

        @Override public void absMoveTo(double x, double y, double z, float yaw, float pitch) {}
    }

    private static final class ProbeConnection extends ServerGamePacketListenerImpl {
        Packet<?> sent;

        private ProbeConnection() {
            super(null, null, null, null); // Capture sends without a transport.
        }

        @Override public void send(Packet<?> packet) {
            sent = packet;
        }

        @Override public boolean hasChannel(CustomPacketPayload.Type<?> type) {
            return type == RilgarLiftNetwork.Snapshot.TYPE || type == RilgarLiftNetwork.Baseline.TYPE;
        }
    }

    private static final class ProbeChunks extends ServerChunkCache {
        LevelChunk loaded;

        private ProbeChunks() {
            super(null, null, null, null, null, null, 0, 0, false, null, null, null);
        }

        @Override public LevelChunk getChunkNow(int x, int z) {
            return loaded;
        }
    }
}
