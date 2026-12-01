package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.ship.Rac1TravelShip;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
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
    private static final TicketType<UUID> SHIP_ROOM_TICKET =
            TicketType.create("racmc_novalis_ship_room", Comparator.<UUID>naturalOrder());
    private static final ChunkPos ROOM_CENTER_CHUNK = new ChunkPos(0, 0);
    private static final int TICKET_RADIUS = 2;
    private static final double SUPPORT_DEPTH = 1.0 / 32;
    // Admission lasts only through our synchronous native transfer, including its event callbacks.
    private static final Set<ServerPlayer> ENTERING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<ServerLevel> PREPARING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<ServerPlayer, ShipEntry> SHIP_ENTRIES = new IdentityHashMap<>();
    private static final Map<ServerPlayer, ShipReturn> SHIP_RETURNS = new IdentityHashMap<>();

    private static final class ShipEntry {
        final Rac1TravelShip ship;
        final DimensionTransition transition;
        final NovalisReturnAnchor berth;
        final Supplier<Result> checkSource;
        Result failure = Result.TRANSFER_DENIED;
        boolean detaching;
        boolean installed;

        ShipEntry(Rac1TravelShip ship, DimensionTransition transition, NovalisReturnAnchor berth,
                  Supplier<Result> checkSource) {
            this.ship = ship;
            this.transition = transition;
            this.berth = berth;
            this.checkSource = checkSource;
        }
    }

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

    private static final class ShipReturn {
        final ServerLevel source;
        final DimensionTransition transition;
        final NovalisReturnAnchor berth;
        final boolean fromPad;
        Result failure = Result.TRANSFER_DENIED;

        ShipReturn(ServerLevel source, DimensionTransition transition, NovalisReturnAnchor berth, boolean fromPad) {
            this.source = source;
            this.transition = transition;
            this.berth = berth;
            this.fromPad = fromPad;
        }
    }

    /** Prepare the native room off the operator path and retain it only for this bounded offer. */
    public static boolean prepareForShip(MinecraftServer server, UUID offer) {
        ServerLevel room = server.getLevel(NovalisGoldRoom.LEVEL);
        if (!server.isSameThread() || room == null) return false;
        room.getChunkSource().addRegionTicket(SHIP_ROOM_TICKET, ROOM_CENTER_CHUNK, TICKET_RADIUS, offer);
        return isReady(server) || prepareRoom(room);
    }

    public static void releaseShipRoom(MinecraftServer server, UUID offer) {
        ServerLevel room = server.getLevel(NovalisGoldRoom.LEVEL);
        if (room != null) {
            room.getChunkSource().removeRegionTicket(SHIP_ROOM_TICKET, ROOM_CENTER_CHUNK, TICKET_RADIUS, offer);
        }
    }

    /** Loaded-state validation only: never load or repair the room at approval or at commit. */
    public static Result checkShipArrival(ServerPlayer pilot) {
        if (!isReady(pilot.server)) return Result.ROOM_UNAVAILABLE;
        ServerLevel room = pilot.server.getLevel(NovalisGoldRoom.LEVEL);
        AABB arriving = standingBody(pilot, NovalisRoomLayout.ARRIVAL);
        return NovalisRoomLayout.admits(arriving) && isSafeDestination(pilot, room, NovalisRoomLayout.ARRIVAL)
                && !overlapsLiving(pilot, room, arriving) ? Result.OK : Result.BLOCKED_LANDING;
    }

    public static boolean checkShipBerth(ServerPlayer pilot, Vec3 feet) {
        var berth = new NovalisReturnAnchor(feet, 0, 0, true);
        return berth.isValid() && safeReturn(pilot, pilot.server.overworld(), berth);
    }

    /** Called once by the server's ready attempt with a final, loaded-only source recheck. */
    public static Result enterFromShip(ServerPlayer pilot, Rac1TravelShip ship, Vec3 feet, float yaw,
                                       Supplier<Result> checkSource) {
        ServerLevel room = pilot.server.getLevel(NovalisGoldRoom.LEVEL);
        var berth = new NovalisReturnAnchor(feet, yaw, 0, true);
        if (!pilot.server.isSameThread() || room == null || !berth.isValid() || !ENTERING.add(pilot)) {
            return Result.ENTRY_DENIED;
        }
        var transition = new DimensionTransition(room, NovalisRoomLayout.ARRIVAL, Vec3.ZERO,
                NovalisRoomLayout.ARRIVAL_YAW, 0, DimensionTransition.PLACE_PORTAL_TICKET);
        var entry = new ShipEntry(ship, transition, berth, checkSource);
        SHIP_ENTRIES.put(pilot, entry);
        try {
            return pilot.changeDimension(transition) == pilot && pilot.serverLevel() == room && !pilot.isPassenger()
                    ? Result.OK : entry.failure;
        } finally {
            SHIP_ENTRIES.remove(pilot);
            ENTERING.remove(pilot);
            if (entry.installed && !isInRoom(pilot)) clearVisit(pilot);
        }
    }

    /** The native hook has finished posting the cancellable dimension event; no packets were sent yet. */
    public static boolean allowNativeShipTransition(ServerPlayer pilot, DimensionTransition transition, boolean allowed) {
        var departure = SHIP_RETURNS.get(pilot);
        if (departure != null && transition.newLevel().dimension().equals(Level.OVERWORLD)) {
            return allowed && transition == departure.transition && checkNativeShipReturn(pilot, departure);
        }
        var entry = SHIP_ENTRIES.get(pilot);
        if (entry == null || !transition.newLevel().dimension().equals(NovalisGoldRoom.LEVEL)) return allowed;
        if (!allowed || transition != entry.transition || entry.detaching || entry.installed) return false;
        if (pilot.getVehicle() != entry.ship) {
            entry.failure = Result.ENTRY_DENIED;
            return false;
        }
        entry.detaching = true;
        try {
            // Deliberate native detach without a source-world reposition. The next native move is the room arrival.
            pilot.removeVehicle();
        } finally {
            entry.detaching = false;
        }
        if (pilot.isPassenger() || entry.ship.getFirstPassenger() == pilot) return false;
        clearVisit(pilot);
        pilot.getPersistentData().put(ANCHOR_TAG, entry.berth.save());
        originTicket(pilot, entry.berth, true);
        entry.installed = true;
        return true;
    }

    /** Last gate after cancellable dismount listeners, before the native seat or dimension is changed. */
    public static boolean allowNativeShipDismount(Entity rider, Entity vehicle, boolean allowed) {
        if (!allowed || !(rider instanceof ServerPlayer pilot)) return allowed;
        var entry = SHIP_ENTRIES.get(pilot);
        if (entry == null || !entry.detaching || vehicle != entry.ship) return true;
        Result result = entry.checkSource.get();
        if (result == Result.OK) result = checkShipArrival(pilot);
        if (result == Result.OK) return true;
        entry.failure = result;
        return false;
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
        return returnTo(player, anchor, true);
    }

    private static Result returnTo(ServerPlayer player, NovalisReturnAnchor anchor, boolean fromPad) {
        ServerLevel target = player.server.overworld();
        if (!safeReturn(player, target, anchor)) {
            return Result.BLOCKED_RETURN;
        }
        if (anchor.shipBerth()) {
            if (SHIP_RETURNS.containsKey(player)) return Result.TRANSFER_DENIED;
            var transition = new DimensionTransition(target, anchor.feet(), Vec3.ZERO, anchor.yaw(), anchor.pitch(),
                    DimensionTransition.PLACE_PORTAL_TICKET);
            var departure = new ShipReturn(player.serverLevel(), transition, anchor, fromPad);
            SHIP_RETURNS.put(player, departure);
            try {
                return player.changeDimension(transition) == player && player.serverLevel() == target
                        ? Result.OK : departure.failure;
            } finally {
                SHIP_RETURNS.remove(player);
            }
        }
        return transfer(player, target, anchor.feet(), anchor.yaw(), anchor.pitch())
                ? Result.OK : Result.TRANSFER_DENIED;
    }

    private static boolean checkNativeShipReturn(ServerPlayer player, ShipReturn departure) {
        if (player.serverLevel() != departure.source || player.isRemoved() || !player.isAlive()
                || player.isPassenger() || player.isVehicle() || !departure.berth.equals(anchor(player))) return false;
        if (departure.fromPad) {
            if (!canStand(player) || !NovalisRoomLayout.supportedOnPad(player.getBoundingBox())) {
                departure.failure = Result.STAND_ON_PAD;
                return false;
            }
            if (!isReady(player.server)) {
                departure.failure = Result.ROOM_UNAVAILABLE;
                return false;
            }
        }
        if (safeReturn(player, departure.transition.newLevel(), departure.berth)) return true;
        departure.failure = Result.BLOCKED_RETURN;
        return false;
    }

    private static boolean safeReturn(ServerPlayer player, ServerLevel target, NovalisReturnAnchor anchor) {
        return isSafeDestination(player, target, anchor.feet())
                && (!anchor.shipBerth() || Rac1TravelShip.clearRouteBerth(target, player, anchor.feet()));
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

    private static boolean overlapsLiving(ServerPlayer player, ServerLevel level, AABB body) {
        return !level.getEntitiesOfClass(LivingEntity.class, body,
                other -> other != player && other.isAlive() && !other.isSpectator()).isEmpty();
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
            if (returnTo(player, anchor, false) == Result.OK) {
                clearVisit(player);
                return;
            }
        } else if (anchor != null) {
            originTicket(player, anchor, true);
            if (canResume(player) || returnTo(player, anchor, false) == Result.OK) {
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
