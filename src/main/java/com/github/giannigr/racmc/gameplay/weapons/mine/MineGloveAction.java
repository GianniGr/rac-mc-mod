package com.github.giannigr.racmc.gameplay.weapons.mine;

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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Cosmetic facts only. Mine lifetime and movement use native tracked entities. */
public record MineGloveAction(Kind kind, ResourceLocation dimension, UUID actor, Vec3 point, UUID projectile,
                              boolean palmOrigin, boolean gold)
        implements CustomPacketPayload {
    public enum Kind { DRY, RELEASE, SEEK, WATER_ENTRY, WATER_BURST, BLAST, RETIRE, READY, EMPTY, PICKUP, AIR_BLAST }

    public static final Type<MineGloveAction> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "mine_glove_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MineGloveAction> CODEC = StreamCodec.of(
            (buffer, action) -> {
                buffer.writeEnum(action.kind()).writeResourceLocation(action.dimension()).writeUUID(action.actor())
                        .writeDouble(action.point().x).writeDouble(action.point().y).writeDouble(action.point().z)
                        .writeBoolean(action.gold());
                if (action.kind() == Kind.RELEASE) buffer.writeUUID(action.projectile()).writeBoolean(action.palmOrigin());
            },
            buffer -> {
                var kind = buffer.readEnum(Kind.class);
                var dimension = buffer.readResourceLocation();
                var actor = buffer.readUUID();
                var point = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
                boolean gold = buffer.readBoolean();
                return new MineGloveAction(kind, dimension, actor, point, kind == Kind.RELEASE ? buffer.readUUID() : null,
                        kind == Kind.RELEASE && buffer.readBoolean(), gold);
            });
    private static BiConsumer<Level, MineGloveAction> client;

    public MineGloveAction(Kind kind, ResourceLocation dimension, UUID actor, Vec3 point, UUID projectile,
                           boolean palmOrigin) {
        this(kind, dimension, actor, point, projectile, palmOrigin, false);
    }

    public MineGloveAction {
        if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z))
            throw new IllegalArgumentException("Invalid Mine Glove action position");
        if ((kind == Kind.RELEASE) != (projectile != null) || kind != Kind.RELEASE && palmOrigin)
            throw new IllegalArgumentException("Missing or unexpected Mine Glove flight identity");
    }

    @Override public Type<MineGloveAction> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(TYPE, CODEC, (action, context) -> {
            var level = context.player().level();
            if (client != null && level.dimension().location().equals(action.dimension())) client.accept(level, action);
        });
    }

    public static void installClient(BiConsumer<Level, MineGloveAction> receiver) { client = receiver; }

    static void dry(ServerPlayer owner) {
        personal(owner, Kind.DRY, owner.position());
    }

    static void personal(ServerPlayer owner, Kind kind, Vec3 point) {
        try {
            PacketDistributor.sendToPlayer(owner, new MineGloveAction(kind,
                    owner.level().dimension().location(), owner.getUUID(), point, null, false));
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Mine Glove personal cue unavailable: {}", unavailable.toString());
        }
    }

    static void near(ServerLevel level, Kind kind, UUID actor, Vec3 point, UUID projectile, boolean palmOrigin,
                     boolean gold) {
        try {
            PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, 48,
                    new MineGloveAction(kind, level.dimension().location(), actor, point, projectile, palmOrigin, gold));
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Mine Glove action unavailable: {}", unavailable.toString());
        }
    }

    static void ready(ServerPlayer owner, ServerPlayer observer, boolean loaded) {
        var action = new MineGloveAction(loaded ? Kind.READY : Kind.EMPTY, owner.level().dimension().location(),
                owner.getUUID(), Vec3.ZERO, null, false);
        try {
            if (observer != null) PacketDistributor.sendToPlayer(observer, action);
            else PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, action);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Mine Glove pose unavailable: {}", unavailable.toString());
        }
    }
}
