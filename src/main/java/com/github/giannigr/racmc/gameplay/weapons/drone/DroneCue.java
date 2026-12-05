package com.github.giannigr.racmc.gameplay.weapons.drone;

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

/** Clientbound action beats only. Tracking owns drone transforms and state. */
public record DroneCue(int ownerId, UUID owner, ResourceLocation dimension, Kind kind, Vec3 point)
        implements CustomPacketPayload {
    public enum Kind {
        DEPLOY(-1), STRIKE(1), ACQUIRE_FIRST(0), ACQUIRE_SECOND(2), ACQUIRE_THIRD(3);

        private final int soundSlot;
        Kind(int soundSlot) { this.soundSlot = soundSlot; }
        public int soundSlot() { return soundSlot; }
    }

    private static final Type<DroneCue> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "drone_device_cue"));
    static final StreamCodec<RegistryFriendlyByteBuf, DroneCue> CODEC = StreamCodec.of(
            (buffer, frame) -> {
                buffer.writeVarInt(frame.ownerId).writeUUID(frame.owner).writeResourceLocation(frame.dimension);
                buffer.writeEnum(frame.kind).writeDouble(frame.point.x).writeDouble(frame.point.y).writeDouble(frame.point.z);
            },
            buffer -> new DroneCue(buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(),
                    buffer.readEnum(Kind.class), new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble())));
    private static BiConsumer<Level, DroneCue> client;

    public DroneCue {
        if (ownerId <= 0 || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z))
            throw new IllegalArgumentException("Invalid Drone Device cue position or owner");
    }

    @Override public Type<DroneCue> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC, (cue, context) -> {
            if (client != null) client.accept(context.player().level(), cue);
        });
    }

    public static void installClient(BiConsumer<Level, DroneCue> receiver) { client = receiver; }

    static void send(ServerPlayer owner, Kind kind, Vec3 point) {
        var cue = new DroneCue(owner.getId(), owner.getUUID(), owner.level().dimension().location(), kind, point);
        try {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, cue);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Drone Device presentation unavailable ({})", unavailable.getClass().getSimpleName());
        }
    }
}
