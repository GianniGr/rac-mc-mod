package com.github.giannigr.racmc.gameplay.weapons.ryno;

import com.github.giannigr.racmc.RacMcConstants;
import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Accepted presentation edges only. Entity tracking supplies all ongoing flight. */
public record RynoPayload(Kind kind, ResourceLocation dimension, UUID owner, long tick, int barrel,
                          UUID missile, Vec3 point, Vec3 direction, Vec3 normal) implements CustomPacketPayload {
    public static final Type<RynoPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "ryno_event_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RynoPayload> STREAM_CODEC =
            StreamCodec.ofMember(RynoPayload::write, RynoPayload::read);
    public static final UUID NO_MISSILE = new UUID(0, 0);
    private static Consumer<RynoPayload> receiver = ignored -> {};

    public enum Kind {
        DRAW, DRAW_FIRST, DRAW_SECOND, LOCK, LAUNCH, IMPACT;

        boolean flight() { return this == LAUNCH || this == IMPACT; }
    }

    public RynoPayload {
        if (tick < 0 || !finite(point, 31_000_000) || !unitOrZero(normal)
                || !unitOrZero(direction) || (kind != Kind.IMPACT && !normal.equals(Vec3.ZERO))) {
            throw new IllegalArgumentException("Invalid R.Y.N.O. event");
        }
        if (kind.flight() ? barrel < 1 || barrel > RynoBallistics.SALVO_SIZE || NO_MISSILE.equals(missile)
                || direction.equals(Vec3.ZERO) : barrel != 0 || !NO_MISSILE.equals(missile)
                || !direction.equals(Vec3.ZERO)) {
            throw new IllegalArgumentException("Invalid R.Y.N.O. event identity");
        }
    }

    @Override public Type<RynoPayload> type() { return TYPE; }

    /** Bound from the client extension registration; the payload handler itself is common-side. */
    public static void setClientReceiver(Consumer<RynoPayload> client) { receiver = client; }

    public static void handle(RynoPayload packet, IPayloadContext context) {
        context.enqueueWork(() -> receiver.accept(packet));
    }

    static void owner(Kind kind, ServerLevel level, ServerPlayer player, Vec3 point) {
        var packet = new RynoPayload(kind, level.dimension().location(), player.getUUID(), level.getGameTime(),
                0, NO_MISSILE, point, Vec3.ZERO, Vec3.ZERO);
        send(player, packet);
    }

    static void flight(Kind kind, ServerLevel level, ServerPlayer owner, RynoMissile missile,
                       Vec3 point, Vec3 direction, Vec3 normal) {
        var packet = new RynoPayload(kind, level.dimension().location(), owner.getUUID(), level.getGameTime(),
                missile.barrel(), missile.getUUID(), point, direction, normal);
        for (var player : level.players()) {
            if (player == owner || player.distanceToSqr(point) <= 64 * 64) send(player, packet);
        }
    }

    private static void send(ServerPlayer player, RynoPayload packet) {
        if (!player.hasDisconnected() && player.connection != null && player.connection.hasChannel(TYPE)) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    private void write(RegistryFriendlyByteBuf out) {
        out.writeByte(kind.ordinal());
        out.writeResourceLocation(dimension);
        out.writeUUID(owner);
        out.writeVarLong(tick);
        out.writeByte(barrel);
        if (kind.flight()) {
            out.writeUUID(missile);
            writeVec(out, direction);
        }
        writeVec(out, point);
        if (kind == Kind.IMPACT) writeVec(out, normal);
    }

    private static RynoPayload read(RegistryFriendlyByteBuf in) {
        int ordinal = in.readUnsignedByte();
        if (ordinal >= Kind.values().length) throw new DecoderException("Unknown R.Y.N.O. event");
        var kind = Kind.values()[ordinal];
        var dimension = in.readResourceLocation();
        var owner = in.readUUID();
        long tick = in.readVarLong();
        int barrel = in.readUnsignedByte();
        var missile = kind.flight() ? in.readUUID() : NO_MISSILE;
        var direction = kind.flight() ? readVec(in) : Vec3.ZERO;
        var point = readVec(in);
        var normal = kind == Kind.IMPACT ? readVec(in) : Vec3.ZERO;
        try {
            return new RynoPayload(kind, dimension, owner, tick, barrel, missile, point, direction, normal);
        } catch (IllegalArgumentException ex) {
            throw new DecoderException(ex);
        }
    }

    static boolean finite(Vec3 vector, double limit) {
        return Math.abs(vector.x) <= limit && Math.abs(vector.y) <= limit && Math.abs(vector.z) <= limit;
    }

    private static boolean unitOrZero(Vec3 vector) {
        return vector.equals(Vec3.ZERO) || Math.abs(vector.lengthSqr() - 1) <= .002;
    }

    private static void writeVec(RegistryFriendlyByteBuf out, Vec3 point) {
        out.writeDouble(point.x);
        out.writeDouble(point.y);
        out.writeDouble(point.z);
    }

    private static Vec3 readVec(RegistryFriendlyByteBuf in) {
        return new Vec3(in.readDouble(), in.readDouble(), in.readDouble());
    }
}
