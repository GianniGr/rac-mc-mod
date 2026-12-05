package com.github.giannigr.racmc.gameplay.weapons.decoy;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/** One-shot presentation only. Entity tracking and native use carry the authoritative state. */
public record DecoySignal(Kind kind, ResourceLocation dimension, Vec3 point, boolean gold) implements CustomPacketPayload {
    public enum Kind { DRY, RELEASE, BOUNCE, HIT, POP, BURST }

    public static final Type<DecoySignal> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "decoy_glove_event"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DecoySignal> CODEC = StreamCodec.of(
            (buffer, signal) -> buffer.writeEnum(signal.kind()).writeResourceLocation(signal.dimension())
                    .writeDouble(signal.point().x).writeDouble(signal.point().y).writeDouble(signal.point().z)
                    .writeBoolean(signal.gold()),
            buffer -> new DecoySignal(buffer.readEnum(Kind.class), buffer.readResourceLocation(),
                    new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readBoolean()));

    private static Consumer<DecoySignal> client;

    public DecoySignal {
        if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z))
            throw new IllegalArgumentException("Invalid decoy presentation point");
    }

    @Override public Type<DecoySignal> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(TYPE, CODEC, (signal, context) -> {
            if (client != null && signal.dimension().equals(context.player().level().dimension().location()))
                client.accept(signal);
        });
    }

    public static void installClient(Consumer<DecoySignal> receiver) { client = receiver; }

    static void dry(ServerPlayer player) {
        try {
            PacketDistributor.sendToPlayer(player,
                    new DecoySignal(Kind.DRY, player.level().dimension().location(), player.getEyePosition(), false));
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional decoy presentation unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }

    static void world(ServerLevel world, Vec3 point, Kind kind, @Nullable ServerPlayer owner, boolean gold) {
        try {
            var signal = new DecoySignal(kind, world.dimension().location(), point, gold);
            PacketDistributor.sendToPlayersNear(world, owner, point.x, point.y, point.z, 32, signal);
            if (owner != null) PacketDistributor.sendToPlayer(owner, signal);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional decoy presentation unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }
}
