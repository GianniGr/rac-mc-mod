package com.github.giannigr.racmc.gameplay.actions;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Separate optional wire contract; older peers retain the existing action types and native melee. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class WrenchGroundNetwork {
    public static final int MAX_SNAPSHOT_AGE = 5;
    private static final int MAX_DIMENSION_LENGTH = 256;
    private static Consumer<Snapshot> clientReceiver = snapshot -> {};

    private WrenchGroundNetwork() {}

    public static void clientReceiver(Consumer<Snapshot> receiver) {
        clientReceiver = receiver;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("wrench-ground-1").optional();
        registrar.playToServer(Press.TYPE, Press.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) packet.apply(player);
        });
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC,
                (packet, context) -> clientReceiver.accept(packet));
    }

    static boolean supported(ServerPlayer player) {
        return hasSnapshotChannel(player) && player.connection.hasChannel(Press.TYPE);
    }

    private static boolean hasSnapshotChannel(ServerPlayer player) {
        return player.connection != null && player.connection.getConnection().channel() != null
                && player.connection.hasChannel(Snapshot.TYPE);
    }

    static void send(ServerPlayer owner, WrenchGroundAttack attack, long closed, long tick) {
        if (owner.connection == null) return;
        var level = owner.serverLevel();
        var dimension = level.dimension().location();
        if (dimension.toString().length() > MAX_DIMENSION_LENGTH) return;
        var id = owner.getUUID();
        var snapshot = attack == null ? new Snapshot(dimension, id, owner.getId(), tick, closed,
                null, 0, 0, 0, 0, false)
                : new Snapshot(dimension, id, owner.getId(), tick, attack.id, attack.swing, attack.age,
                        attack.outgoingAge, attack.yaw, attack.outgoingYaw,
                        attack.arm == net.minecraft.world.entity.HumanoidArm.LEFT);
        if (hasSnapshotChannel(owner)) PacketDistributor.sendToPlayer(owner, snapshot);
        for (var player : level.getChunkSource().chunkMap.getPlayers(owner.chunkPosition(), false)) {
            if (player != owner && player.distanceToSqr(owner) <= 64 * 64
                    && owner.broadcastToPlayer(player) && hasSnapshotChannel(player)) {
                PacketDistributor.sendToPlayer(player, snapshot);
            }
        }
    }

    public record Press(long serial) implements CustomPacketPayload {
        public static final Type<Press> TYPE = new Type<>(id("wrench_ground_press"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Press> CODEC = StreamCodec.of(
                (buffer, packet) -> buffer.writeLong(packet.serial), buffer -> new Press(buffer.readLong()));
        @Override public Type<Press> type() { return TYPE; }
        void apply(ServerPlayer player) {
            if (supported(player)) WrenchActions.groundIntent(player, serial);
        }
    }

    public record Snapshot(ResourceLocation dimension, UUID player, int entityId, long tick, long action,
            WrenchGroundSwing swing, int age, int outgoingAge, float yaw, float outgoingYaw, boolean left)
            implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(id("wrench_ground_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(
                (buffer, packet) -> {
                    buffer.writeUtf(packet.dimension.toString(), MAX_DIMENSION_LENGTH);
                    buffer.writeUUID(packet.player);
                    buffer.writeVarInt(packet.entityId);
                    buffer.writeLong(packet.tick);
                    buffer.writeLong(packet.action);
                    buffer.writeByte(packet.swing == null ? 0 : packet.swing.ordinal() + 1);
                    buffer.writeByte(packet.age);
                    buffer.writeByte(packet.outgoingAge);
                    buffer.writeFloat(packet.yaw);
                    buffer.writeFloat(packet.outgoingYaw);
                    buffer.writeBoolean(packet.left);
                }, buffer -> {
                    var dimension = ResourceLocation.parse(buffer.readUtf(MAX_DIMENSION_LENGTH));
                    var player = buffer.readUUID();
                    int entityId = buffer.readVarInt();
                    long tick = buffer.readLong();
                    long action = buffer.readLong();
                    int step = buffer.readUnsignedByte();
                    if (step > WrenchGroundSwing.values().length)
                        throw new IllegalArgumentException("Invalid grounded swing");
                    return new Snapshot(dimension, player, entityId, tick, action,
                            step == 0 ? null : WrenchGroundSwing.values()[step - 1],
                            buffer.readUnsignedByte(), buffer.readUnsignedByte(), buffer.readFloat(),
                            buffer.readFloat(), buffer.readBoolean());
                });

        public Snapshot {
            if (dimension == null || dimension.toString().length() > MAX_DIMENSION_LENGTH
                    || player == null || entityId < 0 || tick < 0 || action < 1
                    || !Float.isFinite(yaw) || Math.abs(yaw) > 180
                    || !Float.isFinite(outgoingYaw) || Math.abs(outgoingYaw) > 180
                    || age < 0 || age > (swing == null ? 0 : swing.recoveryEnd())
                    || (swing == null || swing == WrenchGroundSwing.A ? outgoingAge != 0
                        : !swing.previous().canChain(outgoingAge + 1, 0))) {
                throw new IllegalArgumentException("Invalid grounded state");
            }
        }

        public boolean supersedes(Snapshot before) {
            if (before == null || entityId != before.entityId) return true;
            if (tick <= before.tick || action < before.action) return false;
            if (action > before.action || swing == null) return true;
            if (before.swing == null || left != before.left) return false;
            return swing.ordinal() > before.swing.ordinal() || swing == before.swing && age > before.age
                    && yaw == before.yaw && outgoingAge == before.outgoingAge && outgoingYaw == before.outgoingYaw;
        }

        @Override public Type<Snapshot> type() { return TYPE; }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
