package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import javax.annotation.Nullable;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Gold payloads are owner-only and exclusively server to client. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class Rac1GoldBoltNetwork {
    public static final String VERSION = "2";
    public static final int STAGE_TICKS = 133;
    private Rac1GoldBoltNetwork() {}

    public record CountSnapshot(long count, ResourceLocation dimension) implements CustomPacketPayload {
        private static final Type<CountSnapshot> TYPE = new Type<>(id("gold_bolt_count"));
        static final StreamCodec<RegistryFriendlyByteBuf, CountSnapshot> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeVarLong(packet.count);
                    buf.writeResourceLocation(packet.dimension);
                }, buf -> new CountSnapshot(buf.readVarLong(), buf.readResourceLocation()));

        public CountSnapshot {
            if (count < 0) throw new IllegalArgumentException("Invalid Gold Bolt count");
        }

        /** The durable total advances once per acceptance, so it is also the profile revision. */
        public long revision() { return count; }

        @Override public Type<CountSnapshot> type() { return TYPE; }
    }

    public record SpendableSnapshot(int balance, ResourceLocation dimension) implements CustomPacketPayload {
        private static final Type<SpendableSnapshot> TYPE = new Type<>(id("gold_bolt_spendable"));
        static final StreamCodec<RegistryFriendlyByteBuf, SpendableSnapshot> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeVarInt(packet.balance);
                    buf.writeResourceLocation(packet.dimension);
                }, buf -> new SpendableSnapshot(buf.readVarInt(), buf.readResourceLocation()));

        public SpendableSnapshot {
            if (balance < 0) throw new IllegalArgumentException("Invalid spendable Gold Bolt balance");
        }

        @Override public Type<SpendableSnapshot> type() { return TYPE; }
    }

    public record StagedPickup(long token, ResourceLocation dimension, BlockPos pos, UUID incarnation, long startTick,
                               int durationTicks, Vec3 feet, float yaw) {
        public StagedPickup {
            if (token <= 0 || startTick < 0 || startTick > Long.MAX_VALUE - STAGE_TICKS
                    || durationTicks != STAGE_TICKS
                    || !Double.isFinite(feet.x) || !Double.isFinite(feet.y) || !Double.isFinite(feet.z)
                    || !Float.isFinite(yaw)) throw new IllegalArgumentException("Invalid Gold Bolt stage");
            pos = pos.immutable();
        }

        public long endTick() { return startTick + durationTicks; }

        /** Stable for this accepted event; local audio needs no random/client-supplied seed. */
        public long cueSeed() {
            return token ^ incarnation.getMostSignificantBits()
                    ^ Long.rotateLeft(incarnation.getLeastSignificantBits(), 32);
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeVarLong(token);
            buf.writeResourceLocation(dimension);
            buf.writeBlockPos(pos);
            buf.writeUUID(incarnation);
            buf.writeVarLong(startTick);
            buf.writeVarInt(durationTicks);
            buf.writeDouble(feet.x);
            buf.writeDouble(feet.y);
            buf.writeDouble(feet.z);
            buf.writeFloat(yaw);
        }

        private static StagedPickup read(RegistryFriendlyByteBuf buf) {
            return new StagedPickup(buf.readVarLong(), buf.readResourceLocation(), buf.readBlockPos(), buf.readUUID(),
                    buf.readVarLong(), buf.readVarInt(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readFloat());
        }
    }

    public record PickupFeedback(long count, ResourceLocation dimension, @Nullable StagedPickup stage)
            implements CustomPacketPayload {
        private static final Type<PickupFeedback> TYPE = new Type<>(id("gold_bolt_pickup"));
        static final StreamCodec<RegistryFriendlyByteBuf, PickupFeedback> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeVarLong(packet.count);
                    buf.writeResourceLocation(packet.dimension);
                    buf.writeBoolean(packet.stage != null);
                    if (packet.stage != null) packet.stage.write(buf);
                }, buf -> new PickupFeedback(buf.readVarLong(), buf.readResourceLocation(),
                        buf.readBoolean() ? StagedPickup.read(buf) : null));

        public PickupFeedback {
            if (count <= 0 || (stage != null && !dimension.equals(stage.dimension()))) {
                throw new IllegalArgumentException("Invalid Gold Bolt pickup");
            }
        }

        public long revision() { return count; }

        @Override public Type<PickupFeedback> type() { return TYPE; }
    }

    public record StageEnded(long token, ResourceLocation dimension) implements CustomPacketPayload {
        private static final Type<StageEnded> TYPE = new Type<>(id("gold_bolt_stage_ended"));
        static final StreamCodec<RegistryFriendlyByteBuf, StageEnded> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeVarLong(packet.token);
                    buf.writeResourceLocation(packet.dimension);
                }, buf -> new StageEnded(buf.readVarLong(), buf.readResourceLocation()));

        public StageEnded {
            if (token <= 0) throw new IllegalArgumentException("Invalid Gold Bolt stage token");
        }

        @Override public Type<StageEnded> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var current = event.registrar(VERSION);
        current.playToClient(CountSnapshot.TYPE, CountSnapshot.CODEC, (packet, context) -> {
            if (context.connection().isConnected()) GoldBoltClientSync.snapshot(context.player(), packet);
        });
        current.playToClient(PickupFeedback.TYPE, PickupFeedback.CODEC, (packet, context) -> {
            if (context.connection().isConnected()) GoldBoltClientSync.pickup(context.player(), packet);
        });
        current.playToClient(StageEnded.TYPE, StageEnded.CODEC, (packet, context) -> {
            if (context.connection().isConnected()) GoldBoltClientSync.ended(context.player(), packet);
        });
        event.registrar("gold-bolt-spendable-1").optional()
                .playToClient(SpendableSnapshot.TYPE, SpendableSnapshot.CODEC, (packet, context) -> {
                    if (context.connection().isConnected()) GoldBoltClientSync.spendable(context.player(), packet);
                });
    }

    static void pickup(ServerPlayer player, long count, ResourceLocation dimension, @Nullable StagedPickup stage) {
        syncSpendable(player);
        send(player, new PickupFeedback(count, dimension, stage));
    }

    /** Quiet wallet update, independent of collectible progress and pickup feedback. */
    public static void syncSpendable(ServerPlayer player) {
        if (player.connection == null || !player.connection.hasChannel(SpendableSnapshot.TYPE)) return;
        var level = player.serverLevel();
        var id = player.getUUID();
        int collected = Rac1GoldBoltProgress.collected(level, id);
        int balance = Rac1BoltLedger.get(level).availableGoldBolts(id, collected);
        send(player, new SpendableSnapshot(balance, level.dimension().location()));
    }

    static void ended(ServerPlayer player, StagedPickup stage) {
        send(player, new StageEnded(stage.token(), stage.dimension()));
    }

    private static void sendSnapshot(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            long count = Rac1GoldBoltProgress.get(player.serverLevel()).count(player.getUUID());
            syncSpendable(player);
            send(player, new CountSnapshot(count, player.level().dimension().location()));
        }
    }

    private static void send(ServerPlayer player, CustomPacketPayload payload) {
        try {
            PacketDistributor.sendToPlayer(player, payload);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.error("Could not send Gold Bolt payload {} to {}", payload.type().id(),
                    player.getUUID(), failure);
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID)
    public static final class Sync {
        private Sync() {}

        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            sendSnapshot(event);
        }

        @SubscribeEvent
        public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            sendSnapshot(event);
        }

        @SubscribeEvent
        public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
            sendSnapshot(event);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
