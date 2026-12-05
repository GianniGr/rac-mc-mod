package com.github.giannigr.racmc.gameplay.weapons.morph;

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

/** Accepted server presentation only. The client sends ordinary item use. */
public record MorphORayAction(int actor, UUID owner, ResourceLocation dimension, long pull, Kind kind,
                             Vec3 start, Vec3 end, int charge, boolean gold) implements CustomPacketPayload {
    public enum Kind { BEAM, STOP, CONVERTED, CHICKEN_BURST }

    public static final Type<MorphORayAction> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "morph_o_ray_action"));

    public MorphORayAction(int actor, UUID owner, ResourceLocation dimension, long pull, Kind kind,
                            Vec3 start, Vec3 end, int charge) {
        this(actor, owner, dimension, pull, kind, start, end, charge, false);
    }

    public MorphORayAction {
        if (actor <= 0 || pull <= 0 || charge < 0 || charge > 100
                || (kind != Kind.BEAM && charge != 0)
                || (kind == Kind.CHICKEN_BURST && (!gold || !start.equals(end)))
                || !MorphORayAim.finite(start) || !MorphORayAim.finite(end)
                || start.distanceToSqr(end) > MorphORayAim.RANGE * MorphORayAim.RANGE + .01) {
            throw new IllegalArgumentException("Invalid Morph-o-Ray presentation sample");
        }
    }

    static final StreamCodec<RegistryFriendlyByteBuf, MorphORayAction> CODEC = StreamCodec.of(
            (buffer, frame) -> {
                buffer.writeVarInt(frame.actor()).writeUUID(frame.owner()).writeResourceLocation(frame.dimension());
                buffer.writeVarLong(frame.pull()).writeEnum(frame.kind()).writeBoolean(frame.gold());
                if (frame.kind() != Kind.STOP) {
                    point(buffer, frame.start());
                    point(buffer, frame.end());
                    buffer.writeByte(frame.charge());
                }
            },
            buffer -> {
                int actor = buffer.readVarInt();
                UUID owner = buffer.readUUID();
                ResourceLocation dimension = buffer.readResourceLocation();
                long pull = buffer.readVarLong();
                Kind kind = buffer.readEnum(Kind.class);
                boolean gold = buffer.readBoolean();
                boolean stop = kind == Kind.STOP;
                return new MorphORayAction(actor, owner, dimension, pull, kind, stop ? Vec3.ZERO : point(buffer),
                        stop ? Vec3.ZERO : point(buffer), stop ? 0 : buffer.readUnsignedByte(), gold);
            });

    private static BiConsumer<Level, MorphORayAction> client;

    @Override public Type<MorphORayAction> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(TYPE, CODEC, (frame, context) -> {
            if (client != null) client.accept(context.player().level(), frame);
        });
    }

    public static void installClient(BiConsumer<Level, MorphORayAction> receiver) {
        client = receiver;
    }

    static void send(ServerPlayer owner, long pull, Kind kind, Vec3 start, Vec3 end, int charge, boolean gold) {
        var frame = new MorphORayAction(owner.getId(), owner.getUUID(), owner.level().dimension().location(),
                pull, kind, start, end, charge, gold);
        try {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, frame);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Morph-o-Ray presentation unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }

    /** A world cue independent of the owner's active beam or held stack. */
    static void sendBurst(ServerLevel level, MorphORayChicken chicken, UUID owner, Vec3 at) {
        var frame = new MorphORayAction(chicken.getId(), owner, level.dimension().location(), chicken.getId(),
                Kind.CHICKEN_BURST, at, at, 0, true);
        try {
            PacketDistributor.sendToPlayersNear(level, null, at.x, at.y, at.z, 48, frame);
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Optional Morph-o-Ray chicken burst unavailable ({})",
                    unavailable.getClass().getSimpleName());
        }
    }

    private static void point(RegistryFriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    private static Vec3 point(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
