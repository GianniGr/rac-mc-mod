package com.github.giannigr.racmc.gameplay.ship.travel;

import com.github.giannigr.racmc.RacMcConstants;
import io.netty.handler.codec.DecoderException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Ship travel messages carry correlation only. The server owns every destination and movement decision. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class ShipTravelNetwork {
    public static final ResourceLocation NOVALIS = id("novalis");
    public static final ResourceLocation ARIDIA = id("aridia");
    public static final ResourceLocation KERWAN = id("kerwan");
    public static final ResourceLocation RILGAR = id("rilgar");
    public static final UUID NO_OFFER = new UUID(0, 0);
    public static final int OFFER_TICKS = 200;
    public static final int MIN_TRAVEL_TICKS = 200;
    public static final int MAX_TRAVEL_TICKS = 400;
    private static final int MAX_ROUTE_LENGTH = 64;

    public enum Stage { AVAILABLE, ACCEPTED, DENIED, ARRIVED, CANCELLED }

    public enum Failure {
        NONE, UNSUPPORTED_ROUTE, INVALID_PILOT, NOT_PARKED, UNSAFE_BERTH, ROOM_UNAVAILABLE,
        ARRIVAL_BLOCKED, STALE, BUSY, EXPIRED, CLIENT_ABORT, TRANSFER_DENIED
    }

    public record Seat(int shipId, UUID shipUuid, int seatSession) {
        private static Seat read(FriendlyByteBuf buf) {
            return new Seat(buf.readVarInt(), buf.readUUID(), buf.readInt());
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeVarInt(shipId);
            buf.writeUUID(shipUuid);
            buf.writeInt(seatSession);
        }
    }

    public record Probe(Seat seat, ResourceLocation route, UUID requestId) implements CustomPacketPayload {
        public static final Type<Probe> TYPE = new Type<>(id("ship_travel_probe"));
        public static final StreamCodec<FriendlyByteBuf, Probe> CODEC = StreamCodec.of(
                (buf, packet) -> writeRequest(buf, packet.seat, packet.route, packet.requestId),
                buf -> new Probe(Seat.read(buf), readRoute(buf), buf.readUUID()));

        @Override public Type<Probe> type() { return TYPE; }
    }

    public record BlastOff(Seat seat, ResourceLocation route, UUID requestId, UUID offerId)
            implements CustomPacketPayload {
        public static final Type<BlastOff> TYPE = new Type<>(id("ship_travel_blast_off"));
        public static final StreamCodec<FriendlyByteBuf, BlastOff> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    writeRequest(buf, packet.seat, packet.route, packet.requestId);
                    buf.writeUUID(packet.offerId);
                },
                buf -> new BlastOff(Seat.read(buf), readRoute(buf), buf.readUUID(), buf.readUUID()));

        @Override public Type<BlastOff> type() { return TYPE; }
    }

    /** A local fade completed or was abandoned. This message does not perform a transfer. */
    public record Presentation(Seat seat, ResourceLocation route, UUID requestId, UUID offerId, boolean complete)
            implements CustomPacketPayload {
        public static final Type<Presentation> TYPE = new Type<>(id("ship_travel_presentation"));
        public static final StreamCodec<FriendlyByteBuf, Presentation> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    writeRequest(buf, packet.seat, packet.route, packet.requestId);
                    buf.writeUUID(packet.offerId);
                    buf.writeBoolean(packet.complete);
                },
                buf -> new Presentation(Seat.read(buf), readRoute(buf), buf.readUUID(), buf.readUUID(),
                        buf.readBoolean()));

        @Override public Type<Presentation> type() { return TYPE; }
    }

    /** ARRIVED follows native dimension-change packets and keeps the original offer and seat identities. */
    public record Status(Seat seat, ResourceLocation route, UUID requestId, UUID offerId, Stage stage, Failure failure,
                         long serverTick) implements CustomPacketPayload {
        public static final Type<Status> TYPE = new Type<>(id("ship_travel_status"));
        public static final StreamCodec<FriendlyByteBuf, Status> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    writeRequest(buf, packet.seat, packet.route, packet.requestId);
                    buf.writeUUID(packet.offerId);
                    buf.writeByte(packet.stage.ordinal());
                    buf.writeByte(packet.failure.ordinal());
                    buf.writeLong(packet.serverTick);
                },
                buf -> new Status(Seat.read(buf), readRoute(buf), buf.readUUID(), buf.readUUID(),
                        readEnum(buf, Stage.values()), readEnum(buf, Failure.values()), buf.readLong()));

        @Override public Type<Status> type() { return TYPE; }
    }

    private static volatile BiConsumer<Status, Connection> clientSink;

    private ShipTravelNetwork() {}

    public static boolean supportsRoute(ResourceLocation route) {
        return NOVALIS.equals(route) || usesAsyncArrival(route);
    }

    public static boolean usesAsyncArrival(ResourceLocation route) {
        return ARIDIA.equals(route) || KERWAN.equals(route) || RILGAR.equals(route);
    }

    /** Receives status on the client main thread with its actual packet connection. */
    public static void setClientSink(BiConsumer<Status, Connection> sink) {
        clientSink = Objects.requireNonNull(sink);
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("ship-travel-1").optional();
        registrar.playToServer(Probe.TYPE, Probe.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer pilot) ShipTravelServer.handle(pilot, context.connection(), packet);
        });
        registrar.playToServer(BlastOff.TYPE, BlastOff.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer pilot) ShipTravelServer.handle(pilot, context.connection(), packet);
        });
        registrar.playToServer(Presentation.TYPE, Presentation.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer pilot) ShipTravelServer.handle(pilot, context.connection(), packet);
        });
        registrar.playToClient(Status.TYPE, Status.CODEC, (packet, context) -> {
            var sink = clientSink;
            if (sink != null) sink.accept(packet, context.connection());
        });
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }

    private static ResourceLocation readRoute(FriendlyByteBuf buf) {
        return ResourceLocation.parse(buf.readUtf(MAX_ROUTE_LENGTH));
    }

    private static void writeRequest(FriendlyByteBuf buf, Seat seat, ResourceLocation route, UUID request) {
        seat.write(buf);
        buf.writeUtf(route.toString(), MAX_ROUTE_LENGTH);
        buf.writeUUID(request);
    }

    private static <T extends Enum<T>> T readEnum(FriendlyByteBuf buf, T[] values) {
        int ordinal = buf.readUnsignedByte();
        if (ordinal >= values.length) throw new DecoderException("Unknown ship travel status value: " + ordinal);
        return values[ordinal];
    }
}
