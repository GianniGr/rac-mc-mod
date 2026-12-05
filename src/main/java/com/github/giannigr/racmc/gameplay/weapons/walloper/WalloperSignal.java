package com.github.giannigr.racmc.gameplay.weapons.walloper;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Accepted server presentation only. The client never supplies aim, a target, or a hit. */
public final class WalloperSignal {
    public enum Kind { DRAW, PUNCH, IMPACT, SPARKLE, STOP }

    public record Frame(int entityId, UUID owner, ResourceLocation dimension, Kind kind,
                        long tick, Vec3 aim, Vec3 point) implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "walloper_frame"));

        public Frame {
            if (!Double.isFinite(aim.lengthSqr()) || Math.abs(aim.lengthSqr() - 1) > .001
                    || !Double.isFinite(point.lengthSqr()) || point.lengthSqr() > 2.0e15) {
                throw new IllegalArgumentException("Invalid Walloper frame geometry");
            }
        }

        @Override public Type<Frame> type() { return TYPE; }
    }

    static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
            (buffer, frame) -> {
                buffer.writeVarInt(frame.entityId()).writeUUID(frame.owner()).writeResourceLocation(frame.dimension());
                buffer.writeEnum(frame.kind()).writeVarLong(frame.tick());
                writePoint(buffer, frame.aim());
                writePoint(buffer, frame.point());
            },
            buffer -> new Frame(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(),
                    buffer.readEnum(Kind.class), buffer.readVarLong(), readPoint(buffer), readPoint(buffer)));

    private static BiConsumer<Level, Frame> client;

    private WalloperSignal() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(Frame.TYPE, CODEC, (frame, context) -> {
            if (client != null) client.accept(context.player().level(), frame);
        });
    }

    public static void installClient(BiConsumer<Level, Frame> receiver) { client = receiver; }

    static void send(ServerPlayer owner, Kind kind, Vec3 aim, Vec3 point) {
        var frame = new Frame(owner.getId(), owner.getUUID(), owner.level().dimension().location(), kind,
                owner.level().getGameTime(), aim, point);
        try {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, frame);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Walloper presentation unavailable: {}", unavailable.toString());
        }
    }

    private static void writePoint(RegistryFriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    private static Vec3 readPoint(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
