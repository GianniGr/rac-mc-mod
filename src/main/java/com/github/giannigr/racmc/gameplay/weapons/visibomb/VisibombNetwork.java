package com.github.giannigr.racmc.gameplay.weapons.visibomb;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class VisibombNetwork {
    public static final int BOOST = 1;
    public static final int DETONATE = 2;
    public static final int CANCEL = 4;
    private static final UUID NO_TOKEN = new UUID(0, 0);

    public record Control(UUID token, int yawDelta, int pitchDelta, int actions) implements CustomPacketPayload {
        // The old optional channel carried keyboard directions. Peers must negotiate mouse deltas explicitly.
        public static final Type<Control> TYPE = new Type<>(id("visibomb_mouse_control"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Control> CODEC = StreamCodec.of(
                (b, p) -> b.writeUUID(p.token).writeByte(p.yawDelta).writeByte(p.pitchDelta).writeByte(p.actions),
                b -> new Control(b.readUUID(), b.readByte(), b.readByte(), b.readUnsignedByte()));

        public Control {
            if (token.equals(NO_TOKEN) || !validDelta(yawDelta) || !validDelta(pitchDelta)
                    || actions < 0 || (actions & ~(BOOST | DETONATE | CANCEL)) != 0) {
                throw new IllegalArgumentException("Invalid Visibomb control");
            }
        }

        private static boolean validDelta(int delta) {
            return delta >= -VisibombMotion.MAX_STEER_UNITS && delta <= VisibombMotion.MAX_STEER_UNITS;
        }

        @Override public Type<Control> type() { return TYPE; }
        public boolean has(int flag) { return (actions & flag) != 0; }
    }

    public enum Kind { START, VIEW, STOP, LAUNCH, BLAST, DRY, DRAW }

    /** Entity and owner UUIDs prevent an old frame from following a reused entity ID. */
    public record Frame(Kind kind, UUID owner, UUID token, int entity, ResourceLocation dimension,
                        long tick, Vec3 point) implements CustomPacketPayload {
        public static final Type<Frame> TYPE = new Type<>(id("visibomb_flight"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeEnum(p.kind).writeUUID(p.owner).writeUUID(p.token).writeVarInt(p.entity)
                            .writeResourceLocation(p.dimension).writeVarLong(p.tick);
                    b.writeDouble(p.point.x).writeDouble(p.point.y).writeDouble(p.point.z);
                }, b -> new Frame(b.readEnum(Kind.class), b.readUUID(), b.readUUID(), b.readVarInt(),
                        b.readResourceLocation(), b.readVarLong(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble())));

        public Frame {
            if (entity < 0 || tick < 0 || !coordinate(point.x) || !coordinate(point.y) || !coordinate(point.z)
                    || ((kind == Kind.DRY || kind == Kind.DRAW) != token.equals(NO_TOKEN))) {
                throw new IllegalArgumentException("Invalid Visibomb flight frame");
            }
        }

        @Override public Type<Frame> type() { return TYPE; }
    }

    private static BiConsumer<Level, Frame> client = (level, frame) -> {};
    private static BiConsumer<Player, ItemStack> launchAttempt = (player, stack) -> {};

    private VisibombNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Control.TYPE, Control.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer owner) VisibombServer.control(owner, packet);
        });
        registrar.playToClient(Frame.TYPE, Frame.CODEC, (packet, context) ->
                client.accept(context.player().level(), packet));
    }

    public static void installClient(BiConsumer<Level, Frame> receiver, BiConsumer<Player, ItemStack> onLaunchAttempt) {
        client = receiver;
        launchAttempt = onLaunchAttempt;
    }

    static void localLaunchAttempt(Player player, ItemStack stack) { launchAttempt.accept(player, stack); }

    static boolean supported(ServerPlayer owner) {
        return owner.connection != null && owner.connection.hasChannel(Control.TYPE)
                && owner.connection.hasChannel(Frame.TYPE);
    }

    static void owner(ServerPlayer owner, ServerLevel level, VisibombMissile missile, Kind kind) {
        if (!owner.hasDisconnected() && owner.connection != null && owner.connection.hasChannel(Frame.TYPE)) {
            PacketDistributor.sendToPlayer(owner, frame(owner, level, missile, kind, owner.position()));
        }
    }

    static void nearby(ServerPlayer owner, ServerLevel level, VisibombMissile missile, Kind kind, Vec3 point) {
        var frame = frame(owner, level, missile, kind, point);
        var chunk = new ChunkPos(net.minecraft.core.BlockPos.containing(point));
        boolean ownerSent = false;
        for (var player : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
            if (!player.hasDisconnected() && player.connection.hasChannel(Frame.TYPE)) {
                PacketDistributor.sendToPlayer(player, frame);
                ownerSent |= player == owner;
            }
        }
        if (!ownerSent && !owner.hasDisconnected() && owner.connection.hasChannel(Frame.TYPE)) {
            PacketDistributor.sendToPlayer(owner, frame);
        }
    }

    private static Frame frame(ServerPlayer owner, ServerLevel level, VisibombMissile missile, Kind kind, Vec3 point) {
        return new Frame(kind, owner.getUUID(), missile == null ? NO_TOKEN : missile.getUUID(),
                missile == null ? owner.getId() : missile.getId(), level.dimension().location(), level.getGameTime(), point);
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }

    private static boolean coordinate(double value) {
        return Double.isFinite(value) && Math.abs(value) <= 32_000_000;
    }
}
