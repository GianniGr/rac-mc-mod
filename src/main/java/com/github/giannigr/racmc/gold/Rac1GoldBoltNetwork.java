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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Both payloads are owner-only and exclusively server to client. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class Rac1GoldBoltNetwork {
    private static final int BATCH = 256;
    private static BiConsumer<Player, Snapshot> snapshots = (player, packet) -> {};
    private static BiConsumer<Player, Acquired> pickups = (player, packet) -> {};

    private Rac1GoldBoltNetwork() {}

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
