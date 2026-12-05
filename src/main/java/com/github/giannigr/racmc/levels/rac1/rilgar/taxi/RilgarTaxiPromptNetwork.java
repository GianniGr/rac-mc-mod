package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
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

@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class RilgarTaxiPromptNetwork {
    private static volatile BiConsumer<Player, Prompt> client;
    private static final Map<ServerPlayer, Ticket> PROMPTS = new IdentityHashMap<>();

    record Ticket(UUID nonce, StandingTaxi.Offer offer, BiPredicate<ServerPlayer, StandingTaxi.Offer> confirm) {
        boolean matches(UUID submitted) { return nonce.equals(submitted); }
    }

    public record Prompt(Optional<UUID> nonce) implements CustomPacketPayload {
        public static final Type<Prompt> TYPE = new Type<>(id("rilgar_taxi_prompt"));
        static final StreamCodec<FriendlyByteBuf, Prompt> CODEC = StreamCodec.of(
                (buf, message) -> buf.writeOptional(message.nonce, (output, nonce) -> output.writeUUID(nonce)),
                buf -> new Prompt(buf.readOptional(input -> input.readUUID())));

        @Override public Type<Prompt> type() { return TYPE; }
    }

    public record Confirm(UUID nonce) implements CustomPacketPayload {
        public static final Type<Confirm> TYPE = new Type<>(id("rilgar_taxi_confirm"));
        static final StreamCodec<FriendlyByteBuf, Confirm> CODEC = StreamCodec.of(
                (buf, message) -> buf.writeUUID(message.nonce), buf -> new Confirm(buf.readUUID()));

        @Override public Type<Confirm> type() { return TYPE; }
    }

    private RilgarTaxiPromptNetwork() {}

    public static void setClient(BiConsumer<Player, Prompt> sink) { client = sink; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("rilgar-taxi-prompt-1").optional();
        registrar.playToClient(Prompt.TYPE, Prompt.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.accept(context.player(), packet);
        });
        registrar.playToServer(Confirm.TYPE, Confirm.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) accept(player, packet);
        });
    }

    static void offer(ServerPlayer player, StandingTaxi.Offer offer,
                      BiPredicate<ServerPlayer, StandingTaxi.Offer> confirm) {
        if (!available(player)) return;
        var previous = PROMPTS.get(player);
        if (previous != null && previous.offer().equals(offer)) return;
        var ticket = new Ticket(UUID.randomUUID(), offer, confirm);
        PROMPTS.put(player, ticket);
        PacketDistributor.sendToPlayer(player, new Prompt(Optional.of(ticket.nonce())));
    }

    static boolean accept(ServerPlayer player, Confirm input) {
        var ticket = PROMPTS.get(player);
        if (ticket == null || !ticket.matches(input.nonce())) return false;
        clear(player);
        return ticket.confirm().test(player, ticket.offer());
    }

    static void clear(ServerPlayer player) {
        if (PROMPTS.remove(player) != null && available(player)) {
            PacketDistributor.sendToPlayer(player, new Prompt(Optional.empty()));
        }
    }

    static boolean available(ServerPlayer player) {
        var connection = player.connection;
        return connection != null && connection.isAcceptingMessages()
                && connection.hasChannel(Prompt.TYPE) && connection.hasChannel(Confirm.TYPE);
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
