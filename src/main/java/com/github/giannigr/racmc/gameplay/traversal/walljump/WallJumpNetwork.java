package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
final class WallJumpNetwork {
    static BiConsumer<Connection, Frame> receiver = (source, frame) -> {};

    record Input(long epoch, long serial, boolean jump, boolean enabled) implements CustomPacketPayload {
        static final Type<Input> TYPE = new Type<>(id("wall_jump_owner_input_v2"));
        static final StreamCodec<FriendlyByteBuf, Input> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarLong(value.epoch);
            buf.writeVarLong(value.serial);
            buf.writeBoolean(value.jump);
            buf.writeBoolean(value.enabled);
        }, buf -> new Input(buf.readVarLong(), buf.readVarLong(), buf.readBoolean(), buf.readBoolean()));

        @Override public Type<Input> type() { return TYPE; }
    }

    record Frame(int actorId, UUID actor, ResourceLocation dimension, long epoch, long tick, long acknowledged,
                 Vec3 feet, Vec3 velocity, boolean grounded, NovalisWallJump.State state)
            implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(id("wall_jump_owner_frame_v2"));
        static final StreamCodec<FriendlyByteBuf, Frame> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.actorId);
            buf.writeUUID(value.actor);
            buf.writeResourceLocation(value.dimension);
            buf.writeVarLong(value.epoch);
            buf.writeVarLong(value.tick);
            buf.writeVarLong(value.acknowledged);
            writeVec(buf, value.feet);
            writeVec(buf, value.velocity);
            buf.writeBoolean(value.grounded);
            var state = value.state;
            buf.writeVarInt(state.previousFace());
            buf.writeVarInt(state.takeoffFace());
            buf.writeBoolean(state.released());
            buf.writeVarInt(state.age());
            buf.writeDouble(state.verticalStep());
        }, buf -> new Frame(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation(), buf.readVarLong(),
                buf.readVarLong(), buf.readVarLong(), readVec(buf), readVec(buf), buf.readBoolean(),
                new NovalisWallJump.State(buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                        buf.readVarInt(), buf.readDouble())));

        boolean valid(WallJumpRoutes.Route route) {
            return epoch > 0 && tick >= 0 && acknowledged >= -1
                    && Double.isFinite(feet.lengthSqr()) && Double.isFinite(velocity.lengthSqr())
                    && state.age() >= 0 && state.age() <= NovalisWallJump.FALL_HANDOFF_STEP
                    && Math.abs(state.verticalStep()) <= 1
                    && (state.previousFace() == -1 || route.face(state.previousFace()) != null)
                    && (state.takeoffFace() == -1 || route.face(state.takeoffFace()) != null);
        }

        boolean active() {
            return state.takeoffFace() >= 0 && state.age() < NovalisWallJump.FALL_HANDOFF_STEP;
        }

        @Override public Type<Frame> type() { return TYPE; }
    }

    private WallJumpNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var channel = event.registrar("wall-jump-owner-2").optional();
        channel.playToServer(Input.TYPE, Input.CODEC, (input, context) -> {
            if (context.player() instanceof ServerPlayer player) WallJumpTraversal.accept(player, input);
        });
        channel.playToClient(Frame.TYPE, Frame.CODEC, (frame, context) -> receiver.accept(context.connection(), frame));
    }

    private static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private static void writeVec(FriendlyByteBuf buf, Vec3 value) {
        buf.writeDouble(value.x);
        buf.writeDouble(value.y);
        buf.writeDouble(value.z);
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }
}
