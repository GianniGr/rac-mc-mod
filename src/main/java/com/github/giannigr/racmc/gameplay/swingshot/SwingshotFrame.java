package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/** Server-authored presentation and owner motion checkpoint; never accepted from clients. */
public record SwingshotFrame(UUID actor, int entity, ResourceLocation dimension, long serial,
                             long phaseTick, long serverTick, InteractionHand hand, Phase phase,
                             SwingshotTarget.Kind kind, boolean cue, Vec3 origin, Vec3 hook, Vec3 anchor,
                             boolean controlsTravel, boolean handoff, Vec3 feet, Vec3 velocity, boolean grounded)
        implements CustomPacketPayload {
    public enum Phase { FIRE, LATCH, PULL, SWING, RETRACT, RESET }

    public static final Type<SwingshotFrame> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "swingshot_frame"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SwingshotFrame> CODEC = StreamCodec.of(
            (buffer, frame) -> {
                buffer.writeUUID(frame.actor).writeVarInt(frame.entity);
                buffer.writeResourceLocation(frame.dimension).writeVarLong(frame.serial)
                        .writeVarLong(frame.phaseTick).writeVarLong(frame.serverTick);
                buffer.writeEnum(frame.hand).writeEnum(frame.phase).writeEnum(frame.kind)
                        .writeBoolean(frame.cue);
                writePoint(buffer, frame.origin);
                writePoint(buffer, frame.hook);
                writePoint(buffer, frame.anchor);
                buffer.writeBoolean(frame.controlsTravel).writeBoolean(frame.handoff);
                writePoint(buffer, frame.feet);
                writePoint(buffer, frame.velocity);
                buffer.writeBoolean(frame.grounded);
            }, buffer -> new SwingshotFrame(buffer.readUUID(), buffer.readVarInt(), buffer.readResourceLocation(),
                    buffer.readVarLong(), buffer.readVarLong(), buffer.readVarLong(),
                    buffer.readEnum(InteractionHand.class), buffer.readEnum(Phase.class),
                    buffer.readEnum(SwingshotTarget.Kind.class), buffer.readBoolean(),
                    readPoint(buffer), readPoint(buffer), readPoint(buffer), buffer.readBoolean(), buffer.readBoolean(),
                    readPoint(buffer), readPoint(buffer), buffer.readBoolean()));

    public SwingshotFrame {
        if (entity < 0 || serial <= 0 || phaseTick < 0 || phaseTick > serverTick
                || !validPoint(origin) || !validPoint(hook) || !validPoint(anchor) || !validPoint(feet)
                || !validPoint(velocity) || velocity.lengthSqr() > 16
                || (phase == Phase.RETRACT || phase == Phase.RESET) && (cue || controlsTravel)
                || handoff && phase != Phase.RETRACT && phase != Phase.RESET
                || phase == Phase.FIRE && controlsTravel
                || phase == Phase.PULL && kind != SwingshotTarget.Kind.PULL
                || phase == Phase.SWING && (cue || kind != SwingshotTarget.Kind.SWING)) {
            throw new IllegalArgumentException("Invalid Swingshot frame");
        }
    }

    @Override
    public Type<SwingshotFrame> type() {
        return TYPE;
    }

    static boolean validPoint(Vec3 point) {
        return Math.abs(point.x) <= 32_000_000 && Math.abs(point.y) <= 32_000_000
                && Math.abs(point.z) <= 32_000_000;
    }

    private static Vec3 readPoint(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    private static void writePoint(RegistryFriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }
}
