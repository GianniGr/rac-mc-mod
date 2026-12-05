package com.github.giannigr.racmc.gameplay.weapons.pyrocitor;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Accepted facts only: a flame sample refreshes a session, and no client can request effects. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public record PyrocitorSignal(Kind kind, UUID owner, ResourceLocation dimension, long tick,
                              long revision, long session, Vec3 from, Vec3 end, boolean gold)
        implements CustomPacketPayload {
    public enum Kind { SAMPLE, STOP, DRY, DRAW_START, DRAW_FINISH }

    public static final Type<PyrocitorSignal> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "pyrocitor_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PyrocitorSignal> CODEC = StreamCodec.of(
            (buffer, signal) -> {
                buffer.writeEnum(signal.kind);
                buffer.writeUUID(signal.owner);
                buffer.writeResourceLocation(signal.dimension);
                buffer.writeLong(signal.tick);
                buffer.writeLong(signal.revision);
                buffer.writeLong(signal.session);
                buffer.writeVec3(signal.from);
                buffer.writeVec3(signal.end);
                buffer.writeBoolean(signal.gold);
            }, buffer -> new PyrocitorSignal(buffer.readEnum(Kind.class), buffer.readUUID(),
                    buffer.readResourceLocation(), buffer.readLong(), buffer.readLong(), buffer.readLong(),
                    buffer.readVec3(), buffer.readVec3(), buffer.readBoolean()));

    private static Consumer<PyrocitorSignal> receiver = ignored -> {};

    public PyrocitorSignal(Kind kind, UUID owner, ResourceLocation dimension, long tick,
                          long revision, long session, Vec3 from, Vec3 end) {
        this(kind, owner, dimension, tick, revision, session, from, end, false);
    }

    public PyrocitorSignal {
        if (revision <= 0 || session < 0 || session > revision || kind == null || owner == null
                || dimension == null || !bounded(from) || !bounded(end)
                || gold && kind != Kind.SAMPLE
                || from.distanceToSqr(end) > Math.pow((gold ? PyrocitorFlame.GOLD_RANGE : PyrocitorFlame.RANGE) + .001, 2)
                || ((kind == Kind.SAMPLE || kind == Kind.STOP) != (session > 0))) {
            throw new IllegalArgumentException("Invalid Pyrocitor action");
        }
    }

    private static boolean bounded(Vec3 point) {
        return point != null && Math.abs(point.x) <= 30_000_001
                && Math.abs(point.y) <= 30_000_001 && Math.abs(point.z) <= 30_000_001;
    }

    static void send(ServerPlayer owner, ServerLevel level, Kind kind, long revision, long session,
                     Vec3 from, Vec3 end, boolean gold) {
        var signal = new PyrocitorSignal(kind, owner.getUUID(), level.dimension().location(),
                level.getGameTime(), revision, session, from, end, gold);
        try {
            if (owner.level() != level || owner.hasDisconnected() || owner.isRemoved()) return;
            if (kind == Kind.DRAW_START || kind == Kind.DRAW_FINISH) {
                PacketDistributor.sendToPlayer(owner, signal);
            } else {
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(owner, signal);
            }
        } catch (RuntimeException unavailable) {
            RacMcMod.LOGGER.debug("Pyrocitor presentation packet unavailable");
        }
    }

    public static void setClientReceiver(Consumer<PyrocitorSignal> receive) {
        receiver = receive;
    }

    @Override public Type<PyrocitorSignal> type() { return TYPE; }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(TYPE, CODEC,
                (signal, context) -> context.enqueueWork(() -> receiver.accept(signal)));
    }
}
