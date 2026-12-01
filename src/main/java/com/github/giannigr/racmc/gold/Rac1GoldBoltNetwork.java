package com.github.giannigr.racmc.gold;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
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
    private static final int BATCH = 256;
    private static BiConsumer<Player, Snapshot> snapshots = (player, packet) -> {};
    private static BiConsumer<Player, Acquired> pickups = (player, packet) -> {};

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

    public record Snapshot(List<UUID> owned, boolean complete) implements CustomPacketPayload {
        private static final Type<Snapshot> TYPE = new Type<>(id("gold_bolt_ownership"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeCollection(packet.owned, (out, id) -> out.writeUUID(id));
                    buf.writeBoolean(packet.complete);
                }, buf -> new Snapshot(buf.readCollection(
                        RegistryFriendlyByteBuf.limitValue(ArrayList::new, BATCH), in -> in.readUUID()),
                        buf.readBoolean()));

        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public record Acquired(UUID id, ResourceLocation dimension, BlockPos pos) implements CustomPacketPayload {
        private static final Type<Acquired> TYPE = new Type<>(
                Rac1GoldBoltNetwork.id("gold_bolt_acquired"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Acquired> CODEC = StreamCodec.ofMember(
                (packet, buf) -> {
                    buf.writeUUID(packet.id);
                    buf.writeResourceLocation(packet.dimension);
                    buf.writeBlockPos(packet.pos);
                }, buf -> new Acquired(buf.readUUID(), buf.readResourceLocation(), buf.readBlockPos()));

        @Override public Type<Acquired> type() { return TYPE; }
    }

    public static void installClient(BiConsumer<Player, Snapshot> ownership, BiConsumer<Player, Acquired> events) {
        snapshots = ownership;
        pickups = events;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var current = event.registrar(VERSION);
        current.playToClient(CountSnapshot.TYPE, CountSnapshot.CODEC, (packet, context) ->
                GoldBoltClientSync.snapshot(context.player(), packet));
        current.playToClient(PickupFeedback.TYPE, PickupFeedback.CODEC, (packet, context) ->
                GoldBoltClientSync.pickup(context.player(), packet));
        current.playToClient(StageEnded.TYPE, StageEnded.CODEC, (packet, context) ->
                GoldBoltClientSync.ended(context.player(), packet));

        var registrar = event.registrar("1");
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (packet, context) ->
                snapshots.accept(context.player(), packet));
        registrar.playToClient(Acquired.TYPE, Acquired.CODEC, (packet, context) ->
                pickups.accept(context.player(), packet));
    }

    static void acquired(ServerPlayer player, UUID id, BlockPos pos) {
        PacketDistributor.sendToPlayer(player, new Acquired(id, player.level().dimension().location(), pos));
    }

    private static void sendSnapshot(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var iterator = Rac1GoldBoltProgress.get(player.serverLevel()).ownedBy(player.getUUID()).iterator();
        do {
            var ids = new ArrayList<UUID>(BATCH);
            while (ids.size() < BATCH && iterator.hasNext()) ids.add(iterator.next());
            PacketDistributor.sendToPlayer(player, new Snapshot(List.copyOf(ids), !iterator.hasNext()));
        } while (iterator.hasNext());
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID)
    public static final class Login {
        private Login() {}

        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            sendSnapshot(event);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
