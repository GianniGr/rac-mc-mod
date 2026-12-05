package com.github.giannigr.racmc.levels.rac1.rilgar.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby.Mode;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Client intent only; the validated host and audience are retained by the server's open menu. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public record RilgarHostSelection(UUID token, Mode mode) implements CustomPacketPayload {
    public static final Type<RilgarHostSelection> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar_race_mode"));
    private static final StreamCodec<FriendlyByteBuf, RilgarHostSelection> CODEC = StreamCodec.of(
            (buffer, request) -> {
                buffer.writeUUID(request.token);
                buffer.writeEnum(request.mode);
            }, buffer -> new RilgarHostSelection(buffer.readUUID(), buffer.readEnum(Mode.class)));

    @Override public Type<RilgarHostSelection> type() { return TYPE; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("rilgar-host-1").optional().playToServer(TYPE, CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof RilgarHostMenu menu) {
                menu.select(player, request);
            }
        });
    }
}
