package com.github.giannigr.racmc.gameplay.weapons.taunter;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-authored presentation only. The client resolves its own illustrated horn socket. */
public record TaunterFrame(int actor, UUID owner, ResourceLocation dimension, long tick, boolean ring, int cue)
        implements CustomPacketPayload {
    public static final int STOP = -2;
    public static final int NO_CUE = -1;
    public static final Type<TaunterFrame> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "taunter_frame"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaunterFrame> CODEC = StreamCodec.of(
            (out, frame) -> out.writeVarInt(frame.actor()).writeUUID(frame.owner())
                    .writeResourceLocation(frame.dimension()).writeVarLong(frame.tick())
                    .writeBoolean(frame.ring()).writeByte(frame.cue()),
            in -> new TaunterFrame(in.readVarInt(), in.readUUID(), in.readResourceLocation(),
                    in.readVarLong(), in.readBoolean(), in.readByte()));
    private static BiConsumer<Level, TaunterFrame> client;

    public TaunterFrame {
        if (actor <= 0 || tick < 0 || cue < STOP || cue >= TaunterUse.WHISTLES
                || (cue == STOP && ring) || (cue == NO_CUE && !ring)) {
            throw new IllegalArgumentException("Invalid Taunter presentation");
        }
    }

    @Override public Type<TaunterFrame> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC, (frame, context) -> {
            if (client != null) client.accept(context.player().level(), frame);
        });
    }

    public static void installClient(BiConsumer<Level, TaunterFrame> receiver) { client = receiver; }

    static void send(ServerPlayer owner, ServerLevel level, boolean ring, int cue) {
        if (owner.level() != level || owner.hasDisconnected()) return;
        var frame = new TaunterFrame(owner.getId(), owner.getUUID(), level.dimension().location(),
                level.getGameTime(), ring, cue);
        try {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, frame);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Taunter presentation unavailable: {}", unavailable.toString());
        }
    }
}
