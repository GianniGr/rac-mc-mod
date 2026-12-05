package com.github.giannigr.racmc.gameplay.weapons.doom;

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

/** Accepted transient cues; native entity tracking owns all durable presentation state. */
public record DoomCue(int ownerId, UUID owner, ResourceLocation dimension, Kind kind,
                      Vec3 position, boolean gold) implements CustomPacketPayload {
    public enum Kind { DRY, RELEASE, POP, BLAST, READY, EMPTY }

    private static final Type<DoomCue> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "glove_of_doom_cue"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DoomCue> CODEC = StreamCodec.of(
            (out, cue) -> {
                out.writeVarInt(cue.ownerId()).writeUUID(cue.owner()).writeResourceLocation(cue.dimension());
                out.writeEnum(cue.kind());
                out.writeDouble(cue.position().x).writeDouble(cue.position().y).writeDouble(cue.position().z)
                        .writeBoolean(cue.gold());
            }, in -> new DoomCue(in.readVarInt(), in.readUUID(), in.readResourceLocation(), in.readEnum(Kind.class),
                    new Vec3(in.readDouble(), in.readDouble(), in.readDouble()), in.readBoolean()));

    private static BiConsumer<Level, DoomCue> client;

    public DoomCue(int ownerId, UUID owner, ResourceLocation dimension, Kind kind, Vec3 position) {
        this(ownerId, owner, dimension, kind, position, false);
    }

    public DoomCue {
        if (ownerId <= 0 || !coordinate(position.x) || !coordinate(position.y) || !coordinate(position.z))
            throw new IllegalArgumentException("Invalid Glove of Doom cue origin");
    }

    private static boolean coordinate(double value) { return Double.isFinite(value) && Math.abs(value) <= 32_000_000; }

    @Override public Type<DoomCue> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(TYPE, CODEC, (cue, context) -> {
            if (client != null) client.accept(context.player().level(), cue);
        });
    }

    public static void installClient(BiConsumer<Level, DoomCue> handler) { client = handler; }

    static void send(ServerPlayer owner, Kind kind, Vec3 origin) {
        send(owner, kind, origin, false);
    }

    static void send(ServerPlayer owner, Kind kind, Vec3 origin, boolean gold) {
        var level = owner.serverLevel();
        if (!DoomRules.active(owner, level)) return;
        var cue = new DoomCue(owner.getId(), owner.getUUID(), level.dimension().location(), kind, origin, gold);
        try {
            if (kind == Kind.DRY) PacketDistributor.sendToPlayer(owner, cue);
            else if (kind == Kind.READY || kind == Kind.EMPTY)
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, cue);
            else PacketDistributor.sendToPlayersNear(level, null, origin.x, origin.y, origin.z, 48, cue);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Glove of Doom cue unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }

    static void sendHeld(ServerPlayer watcher, ServerPlayer owner) {
        try {
            PacketDistributor.sendToPlayer(watcher, new DoomCue(owner.getId(), owner.getUUID(),
                    owner.level().dimension().location(), Kind.READY, owner.position()));
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Glove of Doom held snapshot unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }
}
