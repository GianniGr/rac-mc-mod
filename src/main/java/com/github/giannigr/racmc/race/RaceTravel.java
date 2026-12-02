package com.github.giannigr.racmc.race;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Operator-only Overworld/test-course access; requests only the collision halo of the destination. */
final class RaceTravel {
    private static final String RETURN_TAG = RacMcConstants.MOD_ID + ":rilgar_test_return";
    private static final TicketType<UUID> TICKET =
            TicketType.create("racmc_rilgar_test_transfer", Comparator.<UUID>naturalOrder());
    private static final int TIMEOUT = 100;
    private static final int FULL_CHUNK = 0;

    private final RaceCourse course;
    private final Map<ServerPlayer, Transfer> pending = new IdentityHashMap<>();
    private final Map<Transfer, AABB> arrivals = new IdentityHashMap<>();

    RaceTravel(RaceCourse course) {
        this.course = course;
    }

    enum Request { WAITING, FORBIDDEN, BUSY, UNSAFE_SOURCE, UNAVAILABLE, NO_RETURN }

    Request request(ServerPlayer player, boolean enter) {
        var source = player.serverLevel();
        if (!player.hasPermissions(2) || (enter ? source != player.server.overworld()
                : !source.dimension().equals(course.level()))) return Request.FORBIDDEN;
        if (pending.containsKey(player)) return Request.BUSY;
        if (!grounded(player) || !RaceServer.safeStanding(source, player, player.position())) {
            return Request.UNSAFE_SOURCE;
        }

        var origin = new Berth(player.position(), player.getYRot(), player.getXRot());
        var target = enter ? player.server.getLevel(course.level()) : player.server.overworld();
        var destination = enter ? new Berth(course.entry().feet(), course.entry().yaw(), 0) : saved(player);
        if (destination == null) return Request.NO_RETURN;
        if (target == null || !origin.valid() || !destination.valid()) return Request.UNAVAILABLE;
        var box = standingAt(player, destination);
        var chunks = NovalisTerrainSupport.requiredChunks(box);
        if (chunks.isEmpty() || chunks.size() > 4 || !target.getWorldBorder().isWithinBounds(box)) {
            return Request.UNAVAILABLE;
        }
        var transfer = new Transfer(source, target, origin, destination, enter, chunks, UUID.randomUUID(),
                player.server.getTickCount());
        pending.put(player, transfer);
        for (ChunkPos chunk : chunks) target.getChunkSource().addRegionTicket(TICKET, chunk, FULL_CHUNK, transfer.token);
        return Request.WAITING;
    }

    void tick() {
        for (ServerPlayer player : List.copyOf(pending.keySet())) {
            Transfer transfer = pending.get(player);
            if (transfer == null || arrivals.containsKey(transfer)) continue;
            if (!validSource(player, transfer)) {
                fail(player, transfer, "source_changed");
            } else if (player.server.getTickCount() - transfer.startTick >= TIMEOUT) {
                fail(player, transfer, "timeout");
            } else if (readyChunks(transfer)) {
                commit(player, transfer);
            }
        }
    }

    private void commit(ServerPlayer player, Transfer transfer) {
        Berth destination = transfer.destination;
        AABB body = standingAt(player, destination);
        if (!validTarget(player, transfer, body)) {
            fail(player, transfer, "blocked");
            return;
        }
        // Hold only this footprint until the native transition publishes its new player.
        // Reentrant server callbacks may run during changeDimension.
        arrivals.put(transfer, body);
        try {
            var transition = new DimensionTransition(transfer.target, destination.feet, Vec3.ZERO, destination.yaw,
                    destination.pitch, entity -> entity.resetFallDistance());
            if (player.changeDimension(transition) != player || player.serverLevel() != transfer.target) {
                report(player, "blocked");
                return;
            }
            if (transfer.enter) player.getPersistentData().put(RETURN_TAG, transfer.origin.save());
            else player.getPersistentData().remove(RETURN_TAG);
            report(player, transfer.enter ? "entered" : "returned");
        } finally {
            arrivals.remove(transfer);
            close(player, transfer);
        }
    }

    private static boolean validSource(ServerPlayer player, Transfer transfer) {
        return player.hasPermissions(2) && grounded(player) && player.serverLevel() == transfer.source
                && player.position().distanceToSqr(transfer.origin.feet) <= 1e-6
                && RaceServer.safeStanding(transfer.source, player, transfer.origin.feet);
    }

    private boolean validTarget(ServerPlayer player, Transfer transfer, AABB body) {
        return transfer.chunks.equals(NovalisTerrainSupport.requiredChunks(body))
                && readyChunks(transfer)
                && transfer.target.players().stream().noneMatch(other -> other != player
                    && other.isAlive() && !other.isRemoved() && !other.isSpectator()
                    && body.intersects(other.getBoundingBox()))
                && arrivals.entrySet().stream().noneMatch(entry -> entry.getKey() != transfer
                    && entry.getKey().target == transfer.target && body.intersects(entry.getValue()))
                && RaceServer.safeStanding(transfer.target, player, transfer.destination.feet)
                && (!transfer.enter || course.ready(transfer.target, course.entry()));
    }

    boolean allowNativeTransfer(ServerPlayer player, ResourceKey<Level> target) {
        Transfer transfer = pending.get(player);
        AABB reserved = arrivals.get(transfer);
        return reserved == null || (target.equals(transfer.target.dimension()) && validSource(player, transfer)
                && reserved.equals(standingAt(player, transfer.destination)) && validTarget(player, transfer, reserved));
    }

    private static boolean grounded(ServerPlayer player) {
        return RaceServer.eligible(player) && !player.isPassenger() && !player.isVehicle() && player.onGround()
                && player.connection != null && player.connection.isAcceptingMessages();
    }

    private static AABB standingAt(ServerPlayer player, Berth berth) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(berth.feet);
    }

    private static boolean readyChunks(Transfer transfer) {
        ServerLevel level = transfer.target;
        // As with Novalis/Kerwan, FULL block data alone does not include saved entity storage.
        for (ChunkPos chunk : transfer.chunks) {
            var full = level.getChunkSource().getChunkNow(chunk.x, chunk.z);
            if (full == null || !full.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                    || !level.areEntitiesLoaded(chunk.toLong())) return false;
        }
        return true;
    }

    void dimensionChanged(ServerPlayer player) {
        Transfer transfer = pending.get(player);
        if (transfer != null && !arrivals.containsKey(transfer)) close(player, transfer);
    }

    void departed(ServerPlayer player) {
        Transfer transfer = pending.get(player);
        if (transfer != null) close(player, transfer);
    }

    void close() {
        for (ServerPlayer player : List.copyOf(pending.keySet())) departed(player);
    }

    private void fail(ServerPlayer player, Transfer transfer, String reason) {
        close(player, transfer);
        report(player, reason);
    }

    private static void report(ServerPlayer player, String reason) {
        player.displayClientMessage(Component.translatable("command.racmc.rilgar.travel." + reason), false);
    }

    private void close(ServerPlayer player, Transfer transfer) {
        if (!pending.remove(player, transfer)) return;
        for (ChunkPos chunk : transfer.chunks) {
            transfer.target.getChunkSource().removeRegionTicket(TICKET, chunk, FULL_CHUNK, transfer.token);
        }
    }

    @Nullable
    private static Berth saved(ServerPlayer player) {
        if (!player.getPersistentData().contains(RETURN_TAG, CompoundTag.TAG_COMPOUND)) return null;
        CompoundTag tag = player.getPersistentData().getCompound(RETURN_TAG);
        if (!tag.contains("version", CompoundTag.TAG_INT) || tag.getInt("version") != 1
                || !tag.contains("x", CompoundTag.TAG_DOUBLE) || !tag.contains("y", CompoundTag.TAG_DOUBLE)
                || !tag.contains("z", CompoundTag.TAG_DOUBLE) || !tag.contains("yaw", CompoundTag.TAG_FLOAT)
                || !tag.contains("pitch", CompoundTag.TAG_FLOAT)) return null;
        var berth = new Berth(new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z")),
                tag.getFloat("yaw"), tag.getFloat("pitch"));
        return berth.valid() ? berth : null;
    }

    private record Berth(Vec3 feet, float yaw, float pitch) {
        boolean valid() {
            return RaceGate.finite(feet) && Math.abs(feet.x) < Level.MAX_LEVEL_SIZE
                    && Math.abs(feet.z) < Level.MAX_LEVEL_SIZE && Math.abs(feet.y) < Level.MAX_ENTITY_SPAWN_Y
                    && Float.isFinite(yaw) && Math.abs(pitch) <= 90;
        }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putInt("version", 1);
            tag.putDouble("x", feet.x);
            tag.putDouble("y", feet.y);
            tag.putDouble("z", feet.z);
            tag.putFloat("yaw", yaw);
            tag.putFloat("pitch", pitch);
            return tag;
        }
    }

    private static final class Transfer {
        final ServerLevel source;
        final ServerLevel target;
        final Berth origin;
        final Berth destination;
        final boolean enter;
        final List<ChunkPos> chunks;
        final UUID token;
        final int startTick;

        Transfer(ServerLevel source, ServerLevel target, Berth origin, Berth destination,
                 boolean enter, List<ChunkPos> chunks, UUID token, int startTick) {
            this.source = source;
            this.target = target;
            this.origin = origin;
            this.destination = destination;
            this.enter = enter;
            this.chunks = chunks;
            this.token = token;
            this.startTick = startTick;
        }
    }
}
