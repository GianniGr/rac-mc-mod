package com.github.giannigr.racmc.gameplay.crank;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Echo a recent accepted snapshot's identity. Sequence is strictly increasing per connection
 * across all crank requests. PRESS is a fresh attack edge, SNEAK an emergency edge, and MOVE
 * a continuous sample in the displayed camera basis (+side left, +forward ahead).
 */
public record CrankRequest(ResourceLocation level, ResourceLocation placement, UUID run, long observedChange,
        long observedTick, long sequence, Action action, float side, float forward, float cameraYaw)
        implements CustomPacketPayload {
    public enum Action { PRESS, SNEAK, MOVE }

    public static final Type<CrankRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("racmc", "crank_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CrankRequest> CODEC =
            StreamCodec.of(CrankRequest::encode, CrankRequest::decode);

    public static CrankRequest from(CrankSnapshot frame, long sequence, Action action,
            float side, float forward, float cameraYaw) {
        return new CrankRequest(frame.level(), frame.placement(), frame.run(), frame.change(), frame.tick(),
                sequence, action, side, forward, cameraYaw);
    }

    @Override
    public Type<CrankRequest> type() {
        return TYPE;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, CrankRequest request) {
        buffer.writeResourceLocation(request.level);
        buffer.writeResourceLocation(request.placement);
        buffer.writeUUID(request.run);
        buffer.writeVarLong(request.observedChange).writeVarLong(request.observedTick)
                .writeVarLong(request.sequence);
        buffer.writeEnum(request.action).writeFloat(request.side).writeFloat(request.forward)
                .writeFloat(request.cameraYaw);
    }

    private static CrankRequest decode(RegistryFriendlyByteBuf buffer) {
        return new CrankRequest(buffer.readResourceLocation(), buffer.readResourceLocation(), buffer.readUUID(),
                buffer.readVarLong(), buffer.readVarLong(), buffer.readVarLong(), buffer.readEnum(Action.class),
                buffer.readFloat(), buffer.readFloat(), buffer.readFloat());
    }
}
