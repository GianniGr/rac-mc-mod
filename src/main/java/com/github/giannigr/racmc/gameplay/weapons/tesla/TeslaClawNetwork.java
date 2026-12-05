package com.github.giannigr.racmc.gameplay.weapons.tesla;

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
import org.jetbrains.annotations.Nullable;

/** Present-tense presentation snapshots; no client-to-server input and no original media data. */
public final class TeslaClawNetwork {
    public enum Kind {
        BEAM, LOCK, STOP, DRY, DRAW_START, DRAW_FIRST_SOUND, DRAW_FINISH;

        public boolean active() {
            return this == BEAM || this == LOCK;
        }
    }

    public record Frame(int entityId, UUID owner, ResourceLocation dimension, Kind kind,
                        Vec3 start, Vec3 end, boolean gold, @Nullable Vec3 chainedEnd) implements CustomPacketPayload {
        private static final Type<Frame> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "tesla_claw_frame"));

        public Frame(int entityId, UUID owner, ResourceLocation dimension, Kind kind, Vec3 start, Vec3 end) {
            this(entityId, owner, dimension, kind, start, end, false, null);
        }

        public Frame {
            if (kind.active() && (!TeslaClawAim.finite(start) || !TeslaClawAim.finite(end)
                    || start.distanceToSqr(end) > TeslaClawAim.KEEP_RANGE * TeslaClawAim.KEEP_RANGE + .01)) {
                throw new IllegalArgumentException("Invalid Tesla Claw beam bounds");
            }
            if (!kind.active() && gold || chainedEnd != null && (!gold || !TeslaClawAim.finite(chainedEnd)
                    || start.distanceTo(end) + end.distanceTo(chainedEnd) > TeslaClawAim.SEARCH_RANGE + .01)) {
                throw new IllegalArgumentException("Invalid Tesla Claw chain");
            }
        }

        @Override public Type<Frame> type() {
            return TYPE;
        }
    }

    private static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
            (buffer, frame) -> {
                buffer.writeVarInt(frame.entityId()).writeUUID(frame.owner()).writeResourceLocation(frame.dimension());
                buffer.writeEnum(frame.kind());
                if (frame.kind().active()) {
                    writePoint(buffer, frame.start());
                    writePoint(buffer, frame.end());
                    buffer.writeBoolean(frame.gold());
                    buffer.writeBoolean(frame.chainedEnd() != null);
                    if (frame.chainedEnd() != null) writePoint(buffer, frame.chainedEnd());
                }
            },
            buffer -> {
                int entity = buffer.readVarInt();
                UUID owner = buffer.readUUID();
                ResourceLocation dimension = buffer.readResourceLocation();
                Kind kind = buffer.readEnum(Kind.class);
                if (!kind.active()) return new Frame(entity, owner, dimension, kind, Vec3.ZERO, Vec3.ZERO);
                return new Frame(entity, owner, dimension, kind, readPoint(buffer), readPoint(buffer),
                        buffer.readBoolean(), buffer.readBoolean() ? readPoint(buffer) : null);
            });

    private static BiConsumer<Level, Frame> client;

    private TeslaClawNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(Frame.TYPE, CODEC, (frame, context) -> {
            if (client != null) client.accept(context.player().level(), frame);
        });
    }

    public static void installClient(BiConsumer<Level, Frame> receiver) {
        client = receiver;
    }

    static void ownerCue(ServerPlayer owner, Kind kind) {
        publish(owner, new Frame(owner.getId(), owner.getUUID(), owner.level().dimension().location(),
                kind, Vec3.ZERO, Vec3.ZERO), true);
    }

    static void broadcast(ServerPlayer owner, Kind kind, Vec3 start, Vec3 end) {
        broadcast(owner, kind, start, end, false, null);
    }

    static void broadcast(ServerPlayer owner, Kind kind, Vec3 start, Vec3 end, boolean gold, @Nullable Vec3 chainedEnd) {
        publish(owner, new Frame(owner.getId(), owner.getUUID(), owner.level().dimension().location(),
                kind, start, end, gold, chainedEnd), false);
    }

    private static void publish(ServerPlayer owner, Frame frame, boolean ownerOnly) {
        try {
            if (ownerOnly) PacketDistributor.sendToPlayer(owner, frame);
            else PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, frame);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Tesla Claw presentation unavailable: {}", unavailable.toString());
        }
    }

    private static void writePoint(RegistryFriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    private static Vec3 readPoint(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
