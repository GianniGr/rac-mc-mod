package com.github.giannigr.racmc.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional input and accepted local pose. Clients cannot propose an anchor, position or motion. */
@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class Rac1LedgeNetwork {
    public static final int TIMEOUT = 4;
    public enum Phase { IDLE, HOLD, RELEASE }

    public record Input(long epoch, long serial, boolean jump, boolean crouch, boolean back)
            implements CustomPacketPayload {
        public static final Type<Input> TYPE = new Type<>(id("ledge_input"));
        static final StreamCodec<FriendlyByteBuf, Input> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.epoch);
            buf.writeVarLong(value.serial);
            buf.writeBoolean(value.jump);
            buf.writeBoolean(value.crouch);
            buf.writeBoolean(value.back);
        }, buf -> new Input(buf.readVarLong(), buf.readVarLong(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean()));

        @Override public Type<Input> type() { return TYPE; }
    }

    public record Frame(int actorId, UUID actor, ResourceLocation dimension, NovalisCollisionIdentity geometry,
                        long epoch, long tick, long acknowledged, Phase phase, Vec3 feet, boolean onGround)
            implements CustomPacketPayload {
        public static final Type<Frame> TYPE = new Type<>(id("ledge_frame"));
        static final StreamCodec<FriendlyByteBuf, Frame> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.actorId);
            buf.writeUUID(value.actor);
            buf.writeResourceLocation(value.dimension);
            buf.writeVarInt(value.geometry.profile());
            buf.writeUtf(value.geometry.digest(), 64);
            buf.writeVarLong(value.epoch);
            buf.writeVarLong(value.tick);
            buf.writeVarLong(value.acknowledged);
            buf.writeEnum(value.phase);
            buf.writeDouble(value.feet.x);
            buf.writeDouble(value.feet.y);
            buf.writeDouble(value.feet.z);
            buf.writeBoolean(value.onGround);
        }, buf -> new Frame(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation(),
                new NovalisCollisionIdentity(buf.readVarInt(), buf.readUtf(64)), buf.readVarLong(), buf.readVarLong(),
                buf.readVarLong(), buf.readEnum(Phase.class), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readBoolean()));

        public boolean valid() {
            return geometry.original() && epoch > 0 && tick >= 0 && acknowledged >= -1
                    && Double.isFinite(feet.lengthSqr()) && (phase != Phase.HOLD || !onGround)
                    && (phase == Phase.IDLE || acknowledged >= 0);
        }

        public boolean follows(Frame prior) {
            return epoch > prior.epoch || epoch == prior.epoch && tick > prior.tick
                    && acknowledged >= prior.acknowledged;
        }

        @Override public Type<Frame> type() { return TYPE; }
    }

    static final class Controls {
        private final long epoch;
        private long received = -1;
        private Input latest;

        Controls(long epoch) {
            this.epoch = epoch;
        }

        long acknowledged() {
            return latest == null ? -1 : latest.serial();
        }

        void offer(Input input, long tick) {
            long distance = input.serial() - acknowledged();
            if (input.epoch() != epoch || input.serial() < 0 || distance <= 0 || distance > 32 || tick < received) return;
            latest = input;
            received = tick;
        }

        Rac1LedgeHang.Controls at(long tick) {
            return latest != null && tick >= received && tick - received <= TIMEOUT
                    ? new Rac1LedgeHang.Controls(latest.jump(), latest.crouch(), latest.back()) : null;
        }
    }

    private static Consumer<Frame> receiver = frame -> {};

    private Rac1LedgeNetwork() {}

    public static void receiveOnClient(Consumer<Frame> listener) {
        receiver = listener;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var channel = event.registrar("ledge-1").optional();
        channel.playToServer(Input.TYPE, Input.CODEC, (input, context) -> {
            if (context.player() instanceof ServerPlayer player) Rac1LedgeTraversal.accept(player, input);
        });
        channel.playToClient(Frame.TYPE, Frame.CODEC, (frame, context) -> receiver.accept(frame));
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
