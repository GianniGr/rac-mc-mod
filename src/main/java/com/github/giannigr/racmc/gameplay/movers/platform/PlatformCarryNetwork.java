package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class PlatformCarryNetwork {
    public static final int GROUND_FLOW = -1;
    public static final int WATERWORKS_FLOW = -2;
    public static final int WATERWORKS_CORRECTION = -3;
    private static volatile BiConsumer<Player, Carry> clientSink;

    private PlatformCarryNetwork() {}

    public record Carry(int entityId, long sequence, Vec3 top, Vec3 displacement) implements CustomPacketPayload {
        private static final Type<Carry> TYPE = new Type<>(id("novalis_platform_carry"));
        private static final StreamCodec<FriendlyByteBuf, Carry> CODEC = StreamCodec.of(
                (buf, data) -> {
                    buf.writeVarInt(data.entityId);
                    buf.writeVarLong(data.sequence);
                    writeVec(buf, data.top);
                    writeVec(buf, data.displacement);
                }, buf -> new Carry(buf.readVarInt(), buf.readVarLong(), readVec(buf), readVec(buf)));
        @Override public Type<Carry> type() { return TYPE; }
    }

    public record Ack(long sequence) implements CustomPacketPayload {
        private static final Type<Ack> TYPE = new Type<>(id("novalis_platform_ack"));
        private static final StreamCodec<FriendlyByteBuf, Ack> CODEC =
                StreamCodec.of((buf, ack) -> buf.writeVarLong(ack.sequence), buf -> new Ack(buf.readVarLong()));
        @Override public Type<Ack> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("novalis-platform-1");
        registrar.playToClient(Carry.TYPE, Carry.CODEC, (packet, context) -> {
            var sink = clientSink;
            if (sink != null) sink.accept(context.player(), packet);
        });
        registrar.playToServer(Ack.TYPE, Ack.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player && NovalisPlatforms.supportsLevel(player.level())) {
                ((PlatformMovement) player.connection).acknowledgePlatformStep(packet.sequence());
            }
        });
    }

    public static void setClientSink(BiConsumer<Player, Carry> sink) {
        clientSink = sink;
    }

    static void send(ServerPlayer player, NovalisPlatformEntity platform, Vec3 step) {
        send(player, platform.getId(), platform.position(), step);
    }

    /** A clipped delta can still need rebasing even when it ended the slide. */
    public static void sendWaterworksFlow(ServerPlayer player, Vec3 step, boolean ownsSlide) {
        send(player, ownsSlide ? WATERWORKS_FLOW : WATERWORKS_CORRECTION, player.position(), step);
    }

    /** Rebase accepted carriage on a stationary surface with no moving entity to align. */
    public static void sendSurfaceStep(ServerPlayer player, Vec3 step) {
        send(player, GROUND_FLOW, Vec3.ZERO, step);
    }

    private static void send(ServerPlayer player, int entityId, Vec3 top, Vec3 step) {
        long sequence = ((PlatformMovement) player.connection).recordPlatformStep(step);
        player.connection.resetPosition();
        player.serverLevel().getChunkSource().move(player);
        PacketDistributor.sendToPlayer(player, new Carry(entityId, sequence, top, step));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }

    private static void writeVec(FriendlyByteBuf buf, Vec3 vec) {
        buf.writeDouble(vec.x);
        buf.writeDouble(vec.y);
        buf.writeDouble(vec.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }
}
