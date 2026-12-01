package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Server-thread entry and return for the isolated Novalis room. */
public final class NovalisRoomVisit {
    private static final String ANCHOR_TAG = RacMcConstants.MOD_ID + ":novalis_test_return";
    private static final TicketType<UUID> ORIGIN_TICKET =
            TicketType.create("racmc_novalis_test_return", Comparator.<UUID>naturalOrder());
    private static final TicketType<ChunkPos> PREPARATION_TICKET =
            TicketType.create("racmc_novalis_room_prepare", Comparator.comparingLong(ChunkPos::toLong));
    private static final ChunkPos ROOM_CENTER_CHUNK = new ChunkPos(0, 0);
    private static final int TICKET_RADIUS = 2;
    private static final double SUPPORT_DEPTH = 1.0 / 32;
    // Admission lasts only through our synchronous native transfer, including its event callbacks.
    private static final Set<ServerPlayer> ENTERING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<ServerLevel> PREPARING = Collections.newSetFromMap(new IdentityHashMap<>());

    private NovalisRoomVisit() {}

    /** True when the authoritative fixture can be checked without preparing or loading it. */
    public static boolean isReady(MinecraftServer server) {
        if (!server.isSameThread()) {
            return false;
        }
        ServerLevel level = server.getLevel(NovalisGoldRoom.LEVEL);
        NovalisCollisionBlock block = NovalisCollisionBlock.registeredBlock();
        return level != null && block != null && !PREPARING.contains(level)
                && NovalisRoomInstallation.ready(block, chunk -> loaded(level, chunk), level::getBlockState);
    }

    /** Operator test seam. The source player, anchor and target are decided on the server. */
    public static Result tryEnter(ServerPlayer player) {
        ServerLevel source = player.serverLevel();
        if (!player.server.isSameThread() || !source.dimension().equals(Level.OVERWORLD)
                || !player.hasPermissions(2) || !canStand(player) || ENTERING.contains(player)) {
            return Result.ENTRY_DENIED;
        }
        ServerLevel target = player.server.getLevel(NovalisGoldRoom.LEVEL);
        if (!prepareRoom(target)) {
            return Result.ROOM_UNAVAILABLE;
        }
        // The bounded chunk load can service server tasks. Derive and check the anchor afterwards.
        if (player.serverLevel() != source || !player.hasPermissions(2) || !canStand(player) || player.isRemoved()) {
            return Result.ENTRY_DENIED;
        }
        var origin = new NovalisReturnAnchor(player.position(), player.getYRot(), player.getXRot());
        if (!origin.isValid() || !isSafeDestination(player, source, origin.feet())) {
            return Result.UNSAFE_ORIGIN;
        }
        AABB arriving = standingBody(player, NovalisRoomLayout.ARRIVAL);
        if (!NovalisRoomLayout.admits(arriving) || !isSafeDestination(player, target, NovalisRoomLayout.ARRIVAL)) {
            return Result.BLOCKED_LANDING;
        }

        clearVisit(player);
        player.getPersistentData().put(ANCHOR_TAG, origin.save());
        originTicket(player, origin, true);
        ENTERING.add(player);
        try {
            return transfer(player, target, NovalisRoomLayout.ARRIVAL, NovalisRoomLayout.ARRIVAL_YAW, 0)
                    ? Result.OK : Result.TRANSFER_DENIED;
        } finally {
            ENTERING.remove(player);
            if (!isInRoom(player)) {
                clearVisit(player);
            }
        }
    }

    static Result tryReturn(ServerPlayer player) {
        if (!isInRoom(player) || !canStand(player) || !NovalisRoomLayout.supportedOnPad(player.getBoundingBox())) {
            return Result.STAND_ON_PAD;
        }
        if (!isReady(player.server)) {
            return Result.ROOM_UNAVAILABLE;
        }
        NovalisReturnAnchor anchor = anchor(player);
        if (anchor == null) {
            return Result.NO_ANCHOR;
        }
        return returnTo(player, anchor);
    }

    private static Result returnTo(ServerPlayer player, NovalisReturnAnchor anchor) {
        ServerLevel target = player.server.overworld();
        if (!isSafeDestination(player, target, anchor.feet())) {
            return Result.BLOCKED_RETURN;
        }
        return transfer(player, target, anchor.feet(), anchor.yaw(), anchor.pitch())
                ? Result.OK : Result.TRANSFER_DENIED;
    }

    private static boolean transfer(ServerPlayer player, ServerLevel target, Vec3 feet, float yaw, float pitch) {
        return player.changeDimension(new DimensionTransition(target, feet, Vec3.ZERO, yaw, pitch,
                DimensionTransition.PLACE_PORTAL_TICKET)) == player && player.serverLevel() == target;
    }

    private static boolean prepareRoom(ServerLevel level) {
        NovalisCollisionBlock block = NovalisCollisionBlock.registeredBlock();
        if (level == null || block == null || !PREPARING.add(level)) {
            return false;
        }
        var chunks = level.getChunkSource();
        chunks.addRegionTicket(PREPARATION_TICKET, ROOM_CENTER_CHUNK, TICKET_RADIUS, ROOM_CENTER_CHUNK);
        try {
            for (ChunkPos pos : NovalisRoomLayout.CHUNKS) {
                level.getChunk(pos.x, pos.z);
            }
            return NovalisRoomInstallation.install(block, chunk -> loaded(level, chunk), level::getBlockState,
                    (pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS));
        } finally {
            chunks.removeRegionTicket(PREPARATION_TICKET, ROOM_CENTER_CHUNK, TICKET_RADIUS, ROOM_CENTER_CHUNK);
            PREPARING.remove(level);
        }
    }

    private static boolean loaded(ServerLevel level, ChunkPos pos) {
        return level.getChunkSource().getChunkNow(pos.x, pos.z) != null;
    }

    private static boolean canStand(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().flying && !player.isPassenger()
                && !player.isVehicle() && !player.isSleeping() && player.onGround();
    }

    private static AABB standingBody(ServerPlayer player, Vec3 feet) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(feet);
    }

    private static boolean isSafeDestination(ServerPlayer player, ServerLevel level, Vec3 feet) {
        AABB body = standingBody(player, feet);
        return !overlapsPlayer(player, level, body)
                && safeShape(level, player, body, pos -> loaded(level, pos));
    }

    private static boolean overlapsPlayer(ServerPlayer player, ServerLevel level, AABB body) {
        return !level.getEntitiesOfClass(Player.class, body, other -> other != player && !other.isSpectator()).isEmpty();
    }

    // Check chunk coverage first: collision queries alone silently ignore unavailable chunks.
    static boolean safeShape(CollisionGetter level, Player player, AABB body, Predicate<ChunkPos> loaded) {
        AABB support = new AABB(body.minX, body.minY - SUPPORT_DEPTH, body.minZ, body.maxX, body.minY, body.maxZ);
        if (support.minY < level.getMinBuildHeight() || body.maxY >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(body)) {
            return false;
        }
        ChunkPos first = new ChunkPos(BlockPos.containing(body.minX, body.minY, body.minZ));
        ChunkPos last = new ChunkPos(BlockPos.containing(Math.nextDown(body.maxX), body.minY,
                Math.nextDown(body.maxZ)));
        for (int x = first.x; x <= last.x; x++) {
            for (int z = first.z; z <= last.z; z++) {
                if (!loaded.test(new ChunkPos(x, z))) {
                    return false;
                }
            }
        }
        return level.noCollision(player, body) && level.getBlockCollisions(player, support).iterator().hasNext()
                && BlockPos.betweenClosedStream(body.expandTowards(0, -SUPPORT_DEPTH, 0).deflate(1e-7))
                        .noneMatch(pos -> EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos))
                                || !level.getFluidState(pos).isEmpty());
    }

    static boolean isInRoom(ServerPlayer player) {
        return player.level().dimension().equals(NovalisGoldRoom.LEVEL);
    }

    static boolean isEntering(ServerPlayer player) {
        return ENTERING.contains(player);
    }

    static void login(ServerPlayer player) {
        NovalisReturnAnchor anchor = anchor(player);
        if (!isInRoom(player)) {
            if (anchor == null || player.server.getLevel(NovalisGoldRoom.LEVEL) != null) {
                clearVisit(player);
                return;
            }
            // Vanilla may have loaded a former room save at its room coordinates in the Overworld.
            originTicket(player, anchor, true);
            if (returnTo(player, anchor) == Result.OK) {
                clearVisit(player);
                return;
            }
        } else if (anchor != null) {
            originTicket(player, anchor, true);
            if (canResume(player) || returnTo(player, anchor) == Result.OK) {
                return;
            }
        }
        player.connection.disconnect(Component.literal("Novalis test visit could not be safely restored."));
    }

    private static boolean canResume(ServerPlayer player) {
        if (player.isSpectator() || player.isPassenger() || player.isVehicle()
                || player.getAbilities().flying || !NovalisRoomLayout.admits(player.getBoundingBox())) {
            return false;
        }
        ServerLevel room = player.serverLevel();
        // A saved lane visitor may log in before any operator prepares this version of the room.
        return prepareRoom(room) && player.serverLevel() == room && !player.isRemoved() && isReady(player.server)
                && NovalisRoomLayout.admits(player.getBoundingBox()) && room.noCollision(player)
                && !overlapsPlayer(player, room, player.getBoundingBox());
    }

    static void logout(ServerPlayer player) {
        NovalisReturnAnchor anchor = anchor(player);
        if (anchor != null) {
            originTicket(player, anchor, false);
        }
    }

    static void clearVisit(ServerPlayer player) {
        logout(player);
        player.getPersistentData().remove(ANCHOR_TAG);
    }

    private static NovalisReturnAnchor anchor(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        return NovalisReturnAnchor.read(data.getCompound(ANCHOR_TAG));
    }

    private static void originTicket(ServerPlayer player, NovalisReturnAnchor anchor, boolean add) {
        var chunks = player.server.overworld().getChunkSource();
        var pos = new ChunkPos(BlockPos.containing(anchor.feet()));
        if (add) {
            chunks.addRegionTicket(ORIGIN_TICKET, pos, TICKET_RADIUS, player.getUUID());
        } else {
            chunks.removeRegionTicket(ORIGIN_TICKET, pos, TICKET_RADIUS, player.getUUID());
        }
    }

    public enum Result {
        OK(""),
        ENTRY_DENIED("Novalis test entry requires a grounded operator in the Overworld."),
        UNSAFE_ORIGIN("The current position is not a safe Novalis return anchor."),
        ROOM_UNAVAILABLE("The Novalis test route is unavailable."),
        BLOCKED_LANDING("The Novalis test landing is obstructed."),
        STAND_ON_PAD("Stand on the Novalis return pad before interacting."),
        NO_ANCHOR("There is no valid return anchor for this Novalis visit."),
        BLOCKED_RETURN("The Novalis return anchor is unloaded or obstructed."),
        TRANSFER_DENIED("The Novalis test transfer was denied.");

        final String message;

        Result(String message) {
            this.message = message;
        }
    }
}
