package com.github.giannigr.racmc.rilgar.lift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.novalis.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.novalis.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.novalis.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.novalis.platform.PlatformMovement;
import com.github.giannigr.racmc.rilgar.RilgarCollisionProfile;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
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
    }
}
