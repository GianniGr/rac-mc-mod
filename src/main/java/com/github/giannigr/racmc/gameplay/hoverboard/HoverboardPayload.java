package com.github.giannigr.racmc.gameplay.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public record HoverboardPayload(long epoch, long sequence, int flags) implements CustomPacketPayload {
    public static final Type<HoverboardPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "hoverboard_input"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HoverboardPayload> CODEC = StreamCodec.of(
            (buf, input) -> {
                buf.writeLong(input.epoch);
                buf.writeVarLong(input.sequence);
                buf.writeByte(input.flags);
            },
            buf -> new HoverboardPayload(buf.readLong(), buf.readVarLong(), buf.readUnsignedByte()));

    @Override public Type<HoverboardPayload> type() { return TYPE; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("hoverboard-1").playToServer(TYPE, CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer rider) packet.apply(rider);
        });
    }

    boolean apply(ServerPlayer rider) {
        return rider.getVehicle() instanceof Rac1Hoverboard board && board.receive(rider, this);
    }

    public static int keys(boolean forward, boolean brake, boolean left, boolean right,
                           boolean jump, boolean boost, boolean exit) {
        int flags = HoverboardInput.ACTIVE;
        if (forward) flags |= HoverboardInput.FORWARD;
        if (brake) flags |= HoverboardInput.BRAKE;
        if (left) flags |= HoverboardInput.LEFT;
        if (right) flags |= HoverboardInput.RIGHT;
        if (jump) flags |= HoverboardInput.JUMP;
        if (boost) flags |= HoverboardInput.BOOST;
        if (exit) flags |= HoverboardInput.EXIT;
        return flags;
    }
}
