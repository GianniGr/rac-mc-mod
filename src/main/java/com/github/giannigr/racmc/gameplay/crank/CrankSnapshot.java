package com.github.giannigr.racmc.gameplay.crank;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Accepted state; installation ID and normalized progress also identify every linked pose. */
public record CrankSnapshot(ResourceLocation level, ResourceLocation placement, UUID run, long change,
        long tick, long phaseTick, long latchTick, Phase phase, double previousProgress, double progress,
        UUID actor, int entityId, Vec3 feet, float yaw, double orbitAngle, double speed,
        float startViewYaw, float startViewPitch) implements CustomPacketPayload {
    public enum Phase {
        READY, LATCH, HOLD, TURN, ROLLBACK, COMPLETE;

        public boolean operating() {
            return this == LATCH || this == HOLD || this == TURN;
        }
    }

    public static final Type<CrankSnapshot> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("racmc", "crank_snapshot"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CrankSnapshot> CODEC =
            StreamCodec.of(CrankSnapshot::encode, CrankSnapshot::decode);

    @Override
    public Type<CrankSnapshot> type() {
        return TYPE;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, CrankSnapshot frame) {
        buffer.writeResourceLocation(frame.level);
        buffer.writeResourceLocation(frame.placement);
        buffer.writeUUID(frame.run);
        buffer.writeVarLong(frame.change).writeVarLong(frame.tick)
                .writeVarLong(frame.phaseTick).writeVarLong(frame.latchTick);
        buffer.writeEnum(frame.phase).writeDouble(frame.previousProgress).writeDouble(frame.progress);
        buffer.writeBoolean(frame.actor != null);
        if (frame.actor != null) buffer.writeUUID(frame.actor);
        buffer.writeVarInt(frame.entityId);
        buffer.writeDouble(frame.feet.x).writeDouble(frame.feet.y).writeDouble(frame.feet.z);
        buffer.writeFloat(frame.yaw).writeDouble(frame.orbitAngle).writeDouble(frame.speed);
        buffer.writeFloat(frame.startViewYaw).writeFloat(frame.startViewPitch);
    }

    private static CrankSnapshot decode(RegistryFriendlyByteBuf buffer) {
        return new CrankSnapshot(buffer.readResourceLocation(), buffer.readResourceLocation(), buffer.readUUID(),
                buffer.readVarLong(), buffer.readVarLong(), buffer.readVarLong(), buffer.readVarLong(),
                buffer.readEnum(Phase.class), buffer.readDouble(), buffer.readDouble(),
                buffer.readBoolean() ? buffer.readUUID() : null, buffer.readVarInt(),
                new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readFloat(),
                buffer.readDouble(), buffer.readDouble(), buffer.readFloat(), buffer.readFloat());
    }
}
