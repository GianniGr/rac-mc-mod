package com.github.giannigr.racmc.rilgar.buttons;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.RilgarFloorButtonMedia;
import com.github.giannigr.racmc.rilgar.buttons.RilgarFloorButtons.FrameStamp;
import io.netty.handler.codec.DecoderException;
import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Only verified phase indices travel; replicas reconstruct local geometry. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarButtonNetwork {
    private static volatile BiConsumer<Player, Snapshot> receiver;

    public record Request(long watch) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("rilgar_buttons_request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC =
                StreamCodec.of((buf, value) -> buf.writeVarLong(value.watch), buf -> new Request(buf.readVarLong()));

        @Override public Type<Request> type() { return TYPE; }
    }

    public record Snapshot(long watch, long generation, long revision, FrameStamp stamp) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(id("rilgar_buttons_frame"));
        static final StreamCodec<FriendlyByteBuf, Snapshot> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.watch);
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.revision);
            buf.writeVarInt(value.stamp.plateRow());
            buf.writeByte(value.stamp.acceptedStep());
            buf.writeByte((value.stamp.installed() ? 1 : 0) | (value.stamp.available() ? 2 : 0));
        }, buf -> {
            long watch = buf.readVarLong(), generation = buf.readVarLong(), revision = buf.readVarLong();
            int row = buf.readVarInt(), step = buf.readUnsignedByte(), flags = buf.readUnsignedByte();
            if (watch <= 0 || generation <= 0 || revision <= 0 || !RilgarFloorButtonMedia.isBoundPart(row, 830)
                    || !RilgarFlapActuation.validStep(step) || flags > 3 || flags == 2) {
                throw new DecoderException("Invalid Rilgar button frame");
            }
            return new Snapshot(watch, generation, revision, new FrameStamp(row, step, (flags & 1) != 0,
                    (flags & 2) != 0));
        });

        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public record Ack(long watch, long generation, int row, long revision, boolean ready) implements CustomPacketPayload {
        public static final Type<Ack> TYPE = new Type<>(id("rilgar_buttons_ack"));
        static final StreamCodec<FriendlyByteBuf, Ack> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.watch);
            buf.writeVarLong(value.generation);
            buf.writeVarInt(value.row);
            buf.writeVarLong(value.revision);
            buf.writeBoolean(value.ready);
        }, buf -> new Ack(buf.readVarLong(), buf.readVarLong(), buf.readVarInt(), buf.readVarLong(), buf.readBoolean()));

        @Override public Type<Ack> type() { return TYPE; }
    }

    private RilgarButtonNetwork() {}

    public static void receiveWith(BiConsumer<Player, Snapshot> sink) {
        receiver = sink;
    }

    @SubscribeEvent
    private static void register(RegisterPayloadHandlersEvent event) {
        var channel = event.registrar("rilgar-buttons-1").optional();
        channel.playToClient(Snapshot.TYPE, Snapshot.CODEC, (packet, context) -> {
            var sink = receiver;
            if (sink != null) sink.accept(context.player(), packet);
        });
        channel.playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) RilgarButtonDistrict.request(player, packet);
        });
        channel.playToServer(Ack.TYPE, Ack.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) RilgarButtonDistrict.acknowledge(player, packet);
        });
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
