package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Render readiness for one visit. Only the server chooses or publishes platform positions. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class KerwanTowerNetwork {
    private static volatile BiConsumer<Player, Ticket> client = (player, ticket) -> {};

    private KerwanTowerNetwork() {}

    public record Ticket(long visit) implements CustomPacketPayload {
        private static final Type<Ticket> TYPE = new Type<>(id("kerwan_tower_visit"));
        private static final StreamCodec<FriendlyByteBuf, Ticket> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeVarLong(packet.visit), buf -> new Ticket(buf.readVarLong()));

        @Override public Type<Ticket> type() { return TYPE; }
    }

    public record Ready(long visit, boolean drawn) implements CustomPacketPayload {
        private static final Type<Ready> TYPE = new Type<>(id("kerwan_tower_ready"));
        private static final StreamCodec<FriendlyByteBuf, Ready> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeVarLong(packet.visit);
                    buf.writeBoolean(packet.drawn);
                }, buf -> new Ready(buf.readVarLong(), buf.readBoolean()));

        @Override public Type<Ready> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("kerwan-tower-1").optional();
        registrar.playToClient(Ticket.TYPE, Ticket.CODEC, (ticket, context) -> client.accept(context.player(), ticket));
        registrar.playToServer(Ready.TYPE, Ready.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                KerwanTowerPreview.ready(player, packet.visit(), packet.drawn());
            }
        });
    }

    public static void setClient(BiConsumer<Player, Ticket> receiver) { client = receiver; }

    static boolean ticket(ServerPlayer player, long visit) {
        if (!player.connection.isAcceptingMessages() || !player.connection.hasChannel(Ticket.TYPE)
                || !player.connection.hasChannel(Ready.TYPE)) return false;
        PacketDistributor.sendToPlayer(player, new Ticket(visit));
        return true;
    }

    public static void ready(long visit, boolean drawn) {
        PacketDistributor.sendToServer(new Ready(visit, drawn));
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
