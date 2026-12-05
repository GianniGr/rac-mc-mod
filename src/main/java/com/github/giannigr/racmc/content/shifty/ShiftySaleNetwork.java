package com.github.giannigr.racmc.content.shifty;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShiftySale;
import io.netty.handler.codec.DecoderException;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Private sale messages. Client commands contain correlation IDs and intent only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class ShiftySaleNetwork {
    public static final int MAX_REQUESTS = 256;
    public static final int QUOTE_TICKS = 200;
    private static final Logger LOGGER = LoggerFactory.getLogger(ShiftySaleNetwork.class);

    public enum Action { QUOTE, CONFIRM, CANCEL_QUOTE, CLOSE }
    // Keep ALREADY_PURCHASED at its legacy wire ordinal. New sales use only carried ownership.
    public enum Status {
        QUOTED, PURCHASED, CANCELLED, CLOSED, INVALID_SESSION, STALE_REQUEST, STALE_QUOTE,
        ALREADY_OWNED, ALREADY_PURCHASED, STOCK_CAP, FULL, INSUFFICIENT, STALE_BALANCE, COMMIT_REJECTED
    }

    public record Quote(UUID id, long price, int rounds, long expiresAtGameTick) {
        public Quote {
            Objects.requireNonNull(id);
            if (price != Rac1ShiftySale.PRICE || rounds != Rac1ShiftySale.ROUNDS || expiresAtGameTick < QUOTE_TICKS) {
                throw new IllegalArgumentException("Invalid Shifty sale terms");
            }
        }
    }

    public record Opened(UUID token, int entityId, UUID entityUuid) implements CustomPacketPayload {
        public static final Type<Opened> TYPE = new Type<>(id("shifty_sale_opened"));
        public static final StreamCodec<FriendlyByteBuf, Opened> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeUUID(packet.token);
                    buf.writeVarInt(packet.entityId);
                    buf.writeUUID(packet.entityUuid);
                },
                buf -> new Opened(buf.readUUID(), buf.readVarInt(), buf.readUUID()));

        public Opened {
            Objects.requireNonNull(token);
            Objects.requireNonNull(entityUuid);
            if (entityId <= 0) throw new IllegalArgumentException("Invalid Shifty actor entity ID");
        }
        @Override public Type<Opened> type() { return TYPE; }
    }

    public record Command(UUID token, long sequence, Action action, @Nullable UUID quoteId)
            implements CustomPacketPayload {
        public static final Type<Command> TYPE = new Type<>(id("shifty_sale_command"));
        public static final StreamCodec<FriendlyByteBuf, Command> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeUUID(packet.token);
                    buf.writeVarLong(packet.sequence);
                    buf.writeByte(packet.action.ordinal());
                    if (packet.quoteId != null) buf.writeUUID(packet.quoteId);
                }, buf -> {
                    UUID token = buf.readUUID();
                    long sequence = buf.readVarLong();
                    Action action = readEnum(buf, Action.values());
                    return new Command(token, sequence, action, usesQuote(action) ? buf.readUUID() : null);
                });

        public Command {
            Objects.requireNonNull(token);
            Objects.requireNonNull(action);
            if (sequence < 1 || sequence > MAX_REQUESTS + (action == Action.CLOSE ? 1 : 0)
                    || usesQuote(action) != (quoteId != null)) {
                throw new IllegalArgumentException("Invalid Shifty sale command");
            }
        }
        @Override public Type<Command> type() { return TYPE; }
    }

    public record Reply(UUID token, long sequence, Status status, @Nullable Quote quote)
            implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(id("shifty_sale_result"));
        public static final StreamCodec<FriendlyByteBuf, Reply> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeUUID(packet.token);
                    buf.writeVarLong(packet.sequence);
                    buf.writeByte(packet.status.ordinal());
                    if (packet.quote != null) {
                        buf.writeUUID(packet.quote.id);
                        buf.writeVarLong(packet.quote.price);
                        buf.writeVarInt(packet.quote.rounds);
                        buf.writeVarLong(packet.quote.expiresAtGameTick);
                    }
                }, buf -> {
                    UUID token = buf.readUUID();
                    long sequence = buf.readVarLong();
                    Status status = readEnum(buf, Status.values());
                    Quote quote = returnsQuote(status)
                            ? new Quote(buf.readUUID(), buf.readVarLong(), buf.readVarInt(), buf.readVarLong()) : null;
                    return new Reply(token, sequence, status, quote);
                });

        public Reply {
            Objects.requireNonNull(token);
            Objects.requireNonNull(status);
            if (sequence < 0 || sequence > MAX_REQUESTS + 1 || sequence == 0 && status != Status.INVALID_SESSION
                    || returnsQuote(status) != (quote != null)) {
                throw new IllegalArgumentException("Invalid Shifty sale reply");
            }
        }
        @Override public Type<Reply> type() { return TYPE; }
    }

    public interface ClientSink {
        void opened(Opened packet);
        void reply(Reply packet);
    }

    private static volatile ClientSink client;
    private ShiftySaleNetwork() {}

    public static void client(ClientSink sink) { client = Objects.requireNonNull(sink); }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("shifty-sale-1").optional();
        registrar.playToServer(Command.TYPE, Command.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                send(player, ShiftySaleServer.get(player.server).handle(player, packet));
            }
        });
        registrar.playToClient(Opened.TYPE, Opened.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.opened(packet);
        });
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (packet, context) -> {
            var sink = client;
            if (sink != null) sink.reply(packet);
        });
    }

    static boolean supported(ServerPlayer player) {
        return player.connection != null && !player.hasDisconnected() && player.connection.hasChannel(Opened.TYPE)
                && player.connection.hasChannel(Reply.TYPE) && player.connection.hasChannel(Command.TYPE);
    }

    static void send(ServerPlayer player, CustomPacketPayload packet) {
        if (player.connection == null || player.hasDisconnected() || !player.connection.hasChannel(packet.type())) return;
        try {
            PacketDistributor.sendToPlayer(player, packet);
        } catch (RuntimeException failure) {
            LOGGER.warn("Failed to sync Shifty sale to {}", player.getUUID(), failure);
        }
    }

    private static boolean usesQuote(Action action) { return action == Action.CONFIRM || action == Action.CANCEL_QUOTE; }
    private static boolean returnsQuote(Status status) { return status == Status.QUOTED || status == Status.PURCHASED; }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path); }

    private static <T> T readEnum(FriendlyByteBuf buf, T[] values) {
        int ordinal = buf.readUnsignedByte();
        if (ordinal >= values.length) throw new DecoderException("Unknown Shifty sale value " + ordinal);
        return values[ordinal];
    }
}
