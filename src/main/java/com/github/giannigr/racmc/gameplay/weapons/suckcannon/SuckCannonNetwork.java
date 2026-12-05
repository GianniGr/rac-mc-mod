package com.github.giannigr.racmc.gameplay.weapons.suckcannon;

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

/** Native item use carries input. This optional payload only carries accepted presentation. */
public final class SuckCannonNetwork {
    public enum Kind { WINDUP, SUCTION, STOP, SWALLOW, SHOT, IMPACT, DRAW }

    public record Frame(int entityId, UUID owner, ResourceLocation dimension, Kind kind, Vec3 start, Vec3 end, boolean gold)
            implements CustomPacketPayload {
        private static final Type<Frame> TYPE = new Type<>(id("suck_cannon_frame"));

        public Frame(int entityId, UUID owner, ResourceLocation dimension, Kind kind, Vec3 start, Vec3 end) {
            this(entityId, owner, dimension, kind, start, end, false);
        }

        public Frame {
            if (!SuckCannonAim.finite(start) || !SuckCannonAim.finite(end) || start.distanceToSqr(end) > 17 * 17 + .01) {
                throw new IllegalArgumentException("Invalid Suck Cannon presentation span");
            }
        }

        @Override public Type<Frame> type() { return TYPE; }
    }

    static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
            (buffer, frame) -> {
                buffer.writeVarInt(frame.entityId()).writeUUID(frame.owner()).writeResourceLocation(frame.dimension());
                buffer.writeEnum(frame.kind());
                writePoint(buffer, frame.start());
                writePoint(buffer, frame.end());
                buffer.writeBoolean(frame.gold());
            },
            buffer -> new Frame(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(),
                    buffer.readEnum(Kind.class), readPoint(buffer), readPoint(buffer), buffer.readBoolean()));

    private static BiConsumer<Level, Frame> client;

    private SuckCannonNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(Frame.TYPE, CODEC, (frame, context) -> {
            if (client != null) client.accept(context.player().level(), frame);
        });
    }

    public static void installClient(BiConsumer<Level, Frame> receiver) { client = receiver; }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }

    static void send(ServerPlayer owner, Kind kind, Vec3 point) {
        send(owner, kind, point, point, false);
    }

    static void send(ServerPlayer owner, Kind kind, Vec3 start, Vec3 end, boolean gold) {
        var frame = new Frame(owner.getId(), owner.getUUID(), owner.level().dimension().location(), kind, start, end, gold);
        try {
            if (kind == Kind.DRAW) PacketDistributor.sendToPlayer(owner, frame);
            else if (kind == Kind.IMPACT && gold) {
                PacketDistributor.sendToPlayersNear(owner.serverLevel(), owner, start.x, start.y, start.z, 48, frame);
                PacketDistributor.sendToPlayer(owner, frame);
            }
            else PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, frame);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Suck Cannon presentation unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }

    private static void writePoint(RegistryFriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    private static Vec3 readPoint(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
