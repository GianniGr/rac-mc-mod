package com.github.giannigr.racmc.content.helga;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.shop.Rac1HelgaSale;
import io.netty.handler.codec.DecoderException;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One server-issued offer and at most one decision; the client sends no mutable sale terms. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class HelgaSaleNetwork {
    public static final String VERSION = "helga-sale-1";

    public enum Status {
        OFFERED, PURCHASED, CANCELLED, INVALID_SESSION, EXPIRED, ALREADY_CARRYING, FULL,
        INSUFFICIENT, STALE_BALANCE, COMMIT_REJECTED;

        private static final Status[] VALUES = values();

        private static Status read(FriendlyByteBuf buf) {
            int ordinal = buf.readUnsignedByte();
            if (ordinal >= VALUES.length) throw new DecoderException("Unknown Helga sale status");
            return VALUES[ordinal];
        }

        private boolean opensReview() {
            return this == OFFERED || this == ALREADY_CARRYING || this == FULL || this == INSUFFICIENT;
        }
    }

    public record Offer(UUID token, int actorId, UUID actorUuid, long price, int quantity, long expiresAt, Status status)
            implements CustomPacketPayload {
        public static final Type<Offer> TYPE = new Type<>(id("helga_sale_offer"));
        public static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of(
                (buf, offer) -> {
                    buf.writeUUID(offer.token);
                    buf.writeVarInt(offer.actorId);
                    buf.writeUUID(offer.actorUuid);
                    buf.writeVarLong(offer.price);
                    buf.writeVarInt(offer.quantity);
                    buf.writeVarLong(offer.expiresAt);
                    buf.writeByte(offer.status.ordinal());
                },
                buf -> new Offer(buf.readUUID(), buf.readVarInt(), buf.readUUID(), buf.readVarLong(),
                        buf.readVarInt(), buf.readVarLong(), Status.read(buf)));

        public Offer {
            Objects.requireNonNull(token);
            Objects.requireNonNull(actorUuid);
            if (actorId <= 0 || price != Rac1HelgaSale.PRICE || quantity != Rac1HelgaSale.QUANTITY
                    || expiresAt < 0 || !status.opensReview()) {
                throw new IllegalArgumentException("Invalid Helga offer");
            }
        }

        @Override public Type<Offer> type() { return TYPE; }
    }

    public record Decision(UUID token, boolean confirm) implements CustomPacketPayload {
        public static final Type<Decision> TYPE = new Type<>(id("helga_sale_decision"));
        public static final StreamCodec<FriendlyByteBuf, Decision> CODEC = StreamCodec.of(
                (buf, decision) -> {
                    buf.writeUUID(decision.token);
                    buf.writeBoolean(decision.confirm);
                }, buf -> new Decision(buf.readUUID(), buf.readBoolean()));

        @Override public Type<Decision> type() { return TYPE; }
    }

    public record Result(UUID token, Status status) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(id("helga_sale_result"));
        public static final StreamCodec<FriendlyByteBuf, Result> CODEC = StreamCodec.of(
                (buf, result) -> {
                    buf.writeUUID(result.token);
                    buf.writeByte(result.status.ordinal());
                }, buf -> new Result(buf.readUUID(), Status.read(buf)));

        @Override public Type<Result> type() { return TYPE; }
    }

    public interface ClientSink {
        void offer(Offer offer);
        void result(Result result);
    }

    private static volatile ClientSink client;
    private HelgaSaleNetwork() {}

    public static void client(ClientSink sink) { client = Objects.requireNonNull(sink); }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(VERSION).optional();
        registrar.playToServer(Decision.TYPE, Decision.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                var status = HelgaSaleServer.get(player.server).decide(player, packet);
                send(player, new Result(packet.token(), status));
            }
        });
        registrar.playToClient(Offer.TYPE, Offer.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.offer(packet);
        });
        registrar.playToClient(Result.TYPE, Result.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.result(packet);
        });
    }

    static boolean supported(ServerPlayer player) {
        var connection = player.connection;
        return connection != null && connection.hasChannel(Offer.TYPE) && connection.hasChannel(Decision.TYPE)
                && connection.hasChannel(Result.TYPE);
    }

    static void send(ServerPlayer player, CustomPacketPayload packet) {
        if (player.hasDisconnected() || player.connection == null || !player.connection.hasChannel(packet.type())) return;
        try {
            PacketDistributor.sendToPlayer(player, packet);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Failed to sync Helga's sale to {}", player.getUUID(), failure);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
