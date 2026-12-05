package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisExteriorRoute.Arrival;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisExteriorRoute.RoutePoint;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisExteriorRoute.UsePoint;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisVisitAnchor.Phase;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.travel.ArrivalOccupancy;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceEvents;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCity;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCityUpgrade;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.gameplay.ship.Rac1TravelShip;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Server-thread planetary visits, including the legacy Novalis room and linked pad travel. */
public final class NovalisRoomVisit {
    private static final String ANCHOR_TAG = RacMcConstants.MOD_ID + ":novalis_test_return";
    private static final TicketType<UUID> ORIGIN_TICKET =
            TicketType.create("racmc_novalis_test_return", Comparator.<UUID>naturalOrder());
    private static final TicketType<UUID> ARRIVAL_TICKET =
            TicketType.create("racmc_novalis_arrival", Comparator.<UUID>naturalOrder());
    private static final TicketType<UUID> RESPAWN_TICKET =
            TicketType.create("racmc_planet_respawn", Comparator.<UUID>naturalOrder());
    private static final int FULL_CHUNK = 0;
    private static final int BERTH_PREPARE_TICKS = 100;
    private static final double RILGAR_EXIT_REACH_SQR = 4;
    private static final ChunkPos RILGAR_LANDING_CHUNK = new ChunkPos(BlockPos.containing(RilgarCity.LANDING));
    private static final double SUPPORT_DEPTH = 1.0 / 32;
    // Chunk acquisition can service server tasks. Reserve before loading and hold through the native callbacks.
    private static final Set<ServerPlayer> BUSY = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<ServerLevel> PREPARING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<ServerPlayer, Transfer> TRANSFERS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, PendingPreparation> PENDING_PREPARATIONS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, PlanetCheckpoint> GROUNDED_CHECKPOINTS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, ArrivalOccupancy> RESPAWN_STANDS = new IdentityHashMap<>();

    // The visit phase supplies the dimension and saved identity. The route supplies only runtime policy.
    private record ShipRoute(ResourceLocation id, Phase phase, RoutePoint landing, Predicate<ServerLevel> admitted,
                             Predicate<ServerLevel> settled, LandingCheck safeStand, LandingCheck clearArrival,
                              BerthCheck clearBerth,
                              @Nullable DeparturePad pad) {
        @Nullable RoutePoint landingAt(ServerLevel level) {
            if (phase != Phase.RILGAR) return landing;
            var feet = RilgarCity.landing(level);
            return feet == null ? null : new RoutePoint(feet, landing.yaw());
        }

        Result checkArrival(ServerPlayer pilot, @Nullable ServerLevel level) {
            if (level == null || !admitted.test(level)) return Result.ROOM_UNAVAILABLE;
            var point = landingAt(level);
            if (point == null) return Result.ROOM_UNAVAILABLE;
            AABB body = standingBody(pilot, point.feet());
            boolean ready = phase.preparesBerthOnDemand() ? transferChunksReady(level, body) : exteriorLoaded(level, body);
            if (!ready || !settled.test(level)) return Result.ROOM_UNAVAILABLE;
            return safeStand.test(pilot, level, body) && clearArrival.test(pilot, level, body)
                    ? Result.OK : Result.BLOCKED_LANDING;
        }
    }

    @FunctionalInterface
    private interface LandingCheck {
        boolean test(ServerPlayer player, ServerLevel level, AABB body);
    }

    @FunctionalInterface
    private interface BerthCheck {
        boolean test(ServerPlayer player, ServerLevel level, NovalisReturnAnchor berth);
    }

    record DeparturePad(BiFunction<BlockPos, BlockState, UsePoint> useAt, PadSupport support, String destinationName) {
        @Nullable UsePoint use(BlockPos pos, BlockState state) {
            return useAt.apply(pos, state);
        }
    }

    @FunctionalInterface
    private interface PadSupport {
        boolean test(ServerPlayer player, ServerLevel level, UsePoint use);
    }

    private static DeparturePad returnMarker(BiPredicate<BlockPos, BlockState> matches, LandingCheck support,
                                              String destinationName) {
        return new DeparturePad((pos, state) -> matches.test(pos, state) ? UsePoint.OVERWORLD_DEPARTURE : null,
                (player, level, use) -> support.test(player, level, player.getBoundingBox()), destinationName);
    }

    private static final Predicate<ServerLevel> NO_EXTRA_READINESS = level -> true;
    private static final LandingCheck NO_EXTRA_CLEARANCE = (player, level, body) -> true;
    private static final ShipRoute NOVALIS_SHIP = new ShipRoute(ShipTravelNetwork.NOVALIS, Phase.EXTERIOR,
            NovalisExteriorRoute.point(Arrival.LANDING), NO_EXTRA_READINESS, NO_EXTRA_READINESS,
            NovalisRoomVisit::safeExterior, NO_EXTRA_CLEARANCE, NovalisRoomVisit::safeReturn,
            new DeparturePad(NovalisExteriorRoute::usePoint,
                    (player, level, use) -> NovalisExteriorRoute.supportedAt(level, use, player.getBoundingBox()),
                    "Novalis"));
    private static final ShipRoute KERWAN_SHIP = new ShipRoute(ShipTravelNetwork.KERWAN, Phase.KERWAN,
            new RoutePoint(KerwanLevel.ARRIVAL, KerwanLevel.ARRIVAL_YAW), NO_EXTRA_READINESS, NO_EXTRA_READINESS,
            NovalisRoomVisit::safeExterior, NO_EXTRA_CLEARANCE,
            (player, level, berth) -> safePreparedBerth(player, level, berth, false),
            returnMarker(KerwanLevel::isDeparture, NovalisRoomVisit::standingOnKerwanMarker, "Kerwan"));
    private static final ShipRoute RILGAR_SHIP = new ShipRoute(ShipTravelNetwork.RILGAR, Phase.RILGAR,
            new RoutePoint(RilgarCity.LANDING, RilgarCity.LANDING_YAW), NO_EXTRA_READINESS,
            NovalisRoomVisit::rilgarLandingSettled, NovalisRoomVisit::safeExterior, NovalisRoomVisit::clearRilgarLanding,
            (player, level, berth) -> safePreparedBerth(player, level, berth, true), null);
    private static final ShipRoute ARIDIA_SHIP = new ShipRoute(ShipTravelNetwork.ARIDIA, Phase.ARIDIA,
            new RoutePoint(AridiaLevel.ENTRY, AridiaLevel.ENTRY_YAW), NovalisRoomVisit::aridiaAdmitted, NO_EXTRA_READINESS,
            (player, level, body) -> AridiaLevel.canStandLoaded(level, player, body),
            (player, level, body) -> ArrivalOccupancy.clear(level, player, body),
            NovalisRoomVisit::safeAridiaBerth,
            returnMarker(AridiaLevel::isDeparture, NovalisRoomVisit::standingOnAridiaMarker, "Aridia"));
    private static final List<ShipRoute> SHIP_ROUTES = List.of(NOVALIS_SHIP, KERWAN_SHIP, RILGAR_SHIP, ARIDIA_SHIP);

    private static @Nullable ShipRoute shipRoute(ResourceLocation id) {
        for (var route : SHIP_ROUTES) {
            if (route.id.equals(id)) return route;
        }
        return null;
    }

    private static @Nullable ShipRoute shipRoute(ResourceKey<Level> dimension) {
        for (var route : SHIP_ROUTES) {
            if (route.phase.level.equals(dimension)) return route;
        }
        return null;
    }

    private static @Nullable ShipRoute shipRoute(Phase phase) {
        var route = shipRoute(phase.level);
        return route != null && route.phase == phase ? route : null;
    }

    static @Nullable DeparturePad departurePad(ResourceKey<Level> dimension) {
        var route = shipRoute(dimension);
        return route == null ? null : route.pad;
    }

    private static final class Transfer {
        final ServerLevel source;
        final DimensionTransition transition;
        final @Nullable NovalisVisitAnchor previous;
        final @Nullable NovalisVisitAnchor next;
        final @Nullable Rac1TravelShip ship;
        final Supplier<Result> verify;
        Result failure = Result.TRANSFER_DENIED;
        boolean detaching;
        boolean committed;

        Transfer(ServerLevel source, DimensionTransition transition, @Nullable NovalisVisitAnchor previous,
                 @Nullable NovalisVisitAnchor next, @Nullable Rac1TravelShip ship, Supplier<Result> verify) {
            this.source = source;
            this.transition = transition;
            this.previous = previous;
            this.next = next;
            this.ship = ship;
            this.verify = verify;
        }
    }

    /** A bounded lease owned by a single ship offer; closing it never loads a chunk. */
    public static final class ArrivalLease implements AutoCloseable {
        private final ServerLevel level;
        private final List<ChunkPos> chunks;
        private final UUID token;
        private final Predicate<ServerLevel> settled;
        private boolean open = true;

        private ArrivalLease(ServerLevel level, List<ChunkPos> chunks, UUID token) {
            this(level, chunks, token, NO_EXTRA_READINESS);
        }

        private ArrivalLease(ServerLevel level, List<ChunkPos> chunks, UUID token, Predicate<ServerLevel> settled) {
            this.level = level;
            this.chunks = List.copyOf(chunks);
            this.token = token;
            this.settled = settled;
            chunks.forEach(pos -> level.getChunkSource().addRegionTicket(ARRIVAL_TICKET, pos, FULL_CHUNK, token));
        }

        public boolean prepare() {
            if (!open) return false;
            for (ChunkPos pos : chunks) {
                if (!open) return false;
                level.getChunk(pos.x, pos.z);
            }
            return open && chunks.stream().allMatch(pos -> loaded(level, pos));
        }

        /** Readiness can take several ticks on a fresh dimension or across a saved entity load. */
        public boolean ready() {
            return open && chunks.stream().allMatch(pos -> readyForTransfer(level, pos))
                    && settled.test(level);
        }

        @Override
        public void close() {
            if (!open) return;
            open = false;
            chunks.forEach(pos -> level.getChunkSource().removeRegionTicket(ARRIVAL_TICKET, pos, FULL_CHUNK, token));
        }
    }

    private record PadUse(ServerLevel source, BlockPos pos, @Nullable UsePoint exteriorUse, BlockState state) {}

    private record PendingPreparation(ServerLevel source, ArrivalLease lease, long deadline, Consumer<Boolean> complete) {}

    private NovalisRoomVisit() {}

    /** True when the authoritative fixture can be checked without preparing or loading it. */
    public static boolean isReady(MinecraftServer server) {
        if (!server.isSameThread()) {
            return false;
        }
        ServerLevel level = server.getLevel(NovalisGoldRoom.LEVEL);
        NovalisCollisionBlock block = NovalisCollisionBlock.registeredBlock();
        return level != null && block != null && !PREPARING.contains(level)
                && NovalisRoomInstallation.ready(block, chunk -> loaded(level, chunk), level::getBlockState,
                        NovalisRoomLayout.cells(level));
    }

    /** A case may be used on either the legacy direct route or the current linked visit. */
    static @Nullable NovalisVisitAnchor goldRoomVisit(ServerPlayer player) {
        var visit = anchor(player);
        return visit != null && NovalisGoldRoom.LEVEL.equals(player.level().dimension())
                && (visit.phase() == Phase.LEGACY_ROOM || visit.phase() == Phase.LINKED_ROOM)
                && !BUSY.contains(player) && !PENDING_PREPARATIONS.containsKey(player) ? visit : null;
    }

    public static @Nullable ArrivalLease reserveShipArrival(ServerPlayer pilot, ResourceLocation route, UUID offer) {
        if (!pilot.server.isSameThread() || awaitingRecovery(pilot)) return null;
        var destination = shipRoute(route);
        if (destination == null) return null;
        var level = pilot.server.getLevel(destination.phase.level);
        if (level == null || !destination.admitted.test(level)) return null;
        var landing = destination.landingAt(level);
        return landing == null ? null : reservePose(pilot, level, landing.feet(), offer);
    }

    /** Loaded-state validation only: never load or repair terrain at approval or at commit. */
    public static Result checkShipArrival(ServerPlayer pilot, ResourceLocation route) {
        var destination = shipRoute(route);
        if (!pilot.server.isSameThread() || destination == null) return Result.ENTRY_DENIED;
        return destination.checkArrival(pilot, pilot.server.getLevel(destination.phase.level));
    }

    public static boolean checkShipBerth(ServerPlayer pilot, ResourceLocation route, Vec3 feet) {
        var berth = new NovalisReturnAnchor(feet, 0, 0, true);
        var destination = shipRoute(route);
        return pilot.server.isSameThread() && destination != null && berth.isValid()
                && destination.clearBerth.test(pilot, pilot.server.overworld(), berth);
    }

    /** Called once by the server's ready attempt with a final, loaded-only source recheck. */
    public static Result enterFromShip(ServerPlayer pilot, ResourceLocation route, Rac1TravelShip ship, Vec3 feet, float yaw,
                                       Supplier<Result> checkSource) {
        var berth = new NovalisReturnAnchor(feet, yaw, 0, true);
        var destination = shipRoute(route);
        if (!pilot.server.isSameThread() || destination == null
                || !berth.isValid() || pilot.serverLevel() != pilot.server.overworld() || awaitingRecovery(pilot)) {
            return Result.ENTRY_DENIED;
        }
        ServerLevel exterior = pilot.server.getLevel(destination.phase.level);
        if (exterior == null) return Result.ROOM_UNAVAILABLE;
        if (PENDING_PREPARATIONS.containsKey(pilot) || !BUSY.add(pilot)) return Result.BUSY;
        try {
            var landing = destination.landingAt(exterior);
            if (landing == null) return Result.ROOM_UNAVAILABLE;
            return transfer(pilot, exterior, landing.feet(), landing.yaw(), 0, anchor(pilot),
                    new NovalisVisitAnchor(berth, destination.phase), ship,
                    () -> checkBoth(checkSource, () -> pilot.server.getLevel(destination.phase.level) == exterior
                            ? destination.checkArrival(pilot, exterior) : Result.ROOM_UNAVAILABLE));
        } finally {
            BUSY.remove(pilot);
        }
    }

    /** The native hook has finished posting the cancellable dimension event; no packets were sent yet. */
    public static boolean allowNativeShipTransition(ServerPlayer pilot, DimensionTransition transition, boolean allowed) {
        var trip = TRANSFERS.get(pilot);
        if (trip == null) return allowed && !BUSY.contains(pilot) && !guardsVisitEntry(transition.newLevel().dimension());
        if (!allowed || transition != trip.transition || trip.detaching || trip.committed || !validSource(pilot, trip)) {
            return false;
        }
        if (trip.ship != null) {
            if (pilot.getVehicle() != trip.ship) {
                trip.failure = Result.ENTRY_DENIED;
                return false;
            }
            trip.detaching = true;
            try {
                // Native detach without source reposition; the next native move is the exterior arrival.
                pilot.removeVehicle();
            } finally {
                trip.detaching = false;
            }
            if (pilot.isPassenger() || trip.ship.getFirstPassenger() == pilot || !validSource(pilot, trip)) return false;
        } else {
            Result result = trip.verify.get();
            if (result != Result.OK) {
                trip.failure = result;
                return false;
            }
        }
        setVisit(pilot, trip.previous, trip.next);
        trip.committed = true;
        return true;
    }

    /** Last gate after cancellable dismount listeners, before the native seat or dimension is changed. */
    public static boolean allowNativeShipDismount(Entity rider, Entity vehicle, boolean allowed) {
        if (!allowed || !(rider instanceof ServerPlayer pilot)) return allowed;
        var trip = TRANSFERS.get(pilot);
        if (trip == null || !trip.detaching || vehicle != trip.ship) return true;
        if (!validSource(pilot, trip)) return false;
        Result result = trip.verify.get();
        if (result == Result.OK) return true;
        trip.failure = result;
        return false;
    }

    static Result tryEnterExterior(ServerPlayer player) {
        ServerLevel source = player.serverLevel();
        if (!player.server.isSameThread() || source != player.server.overworld()
                || !player.hasPermissions(2) || !canStand(player)) return Result.ENTRY_DENIED;
        if (awaitingRecovery(player)) return Result.RECOVERY_PENDING;
        if (PENDING_PREPARATIONS.containsKey(player) || !BUSY.add(player)) return Result.BUSY;
        try {
            var origin = new NovalisReturnAnchor(player.position(), player.getYRot(), player.getXRot());
            if (!origin.isValid() || !safeReturn(player, source, origin)) return Result.UNSAFE_ORIGIN;
            var landing = NovalisExteriorRoute.point(Arrival.LANDING);
            try (var lease = reserveExterior(player, Arrival.LANDING, UUID.randomUUID())) {
                if (lease == null || !lease.prepare()) return Result.ROOM_UNAVAILABLE;
                var body = standingBody(player, landing.feet());
                try (var reservation = ArrivalOccupancy.reserve(lease.level, player, body)) {
                    if (reservation == null) return Result.BLOCKED_LANDING;
                    return transfer(player, lease.level, landing.feet(), landing.yaw(), 0, anchor(player),
                            new NovalisVisitAnchor(origin, Phase.EXTERIOR), null, () -> {
                                if (player.serverLevel() != source || !player.hasPermissions(2) || !canStand(player)
                                        || !body.equals(standingBody(player, landing.feet()))) return Result.ENTRY_DENIED;
                                if (!player.position().equals(origin.feet()) || !safeReturn(player, source, origin)) {
                                    return Result.UNSAFE_ORIGIN;
                                }
                                if (!ArrivalOccupancy.clear(lease.level, player, body)) return Result.BLOCKED_LANDING;
                                return checkExterior(player, Arrival.LANDING);
                            });
                }
            }
        } finally {
            BUSY.remove(player);
        }
    }

    /** Operator shortcut to an admitted ship landing, without boarding or moving a ship. */
    static Result requestPlanetEntry(ServerPlayer player, ResourceLocation id, Consumer<Result> complete) {
        var route = shipRoute(id);
        var source = player.serverLevel();
        if (route != ARIDIA_SHIP && route != KERWAN_SHIP || !player.server.isSameThread()
                || source != player.server.overworld() || !player.hasPermissions(2) || !canStand(player)) {
            return Result.ENTRY_DENIED;
        }
        if (awaitingRecovery(player)) return Result.RECOVERY_PENDING;
        if (BUSY.contains(player) || PENDING_PREPARATIONS.containsKey(player)) return Result.BUSY;
        var target = player.server.getLevel(route.phase.level);
        if (target == null || NovalisCollisionWorld.activeOriginal(target).isEmpty()) return Result.ROOM_UNAVAILABLE;
        // These phases already persist a prepared Overworld berth, including after logout or death.
        var origin = new NovalisReturnAnchor(player.position(), player.getYRot(), player.getXRot(), true);
        if (!origin.isValid() || !route.clearBerth.test(player, source, origin)) return Result.UNSAFE_ORIGIN;
        var before = anchor(player);
        var landing = route.landing;
        return queuePreparation(player, target, landing.feet(), ready -> complete.accept(ready
                ? completePlanetEntry(player, route, target, origin, before) : Result.ROOM_UNAVAILABLE))
                ? Result.OK : Result.ROOM_UNAVAILABLE;
    }

    private static Result completePlanetEntry(ServerPlayer player, ShipRoute route, ServerLevel target,
                                             NovalisReturnAnchor origin, @Nullable NovalisVisitAnchor before) {
        if (!BUSY.add(player)) return Result.BUSY;
        try {
            var landing = route.landing;
            var body = standingBody(player, landing.feet());
            // Aridia already reserves its destination inside transfer().
            try (var reservation = route == KERWAN_SHIP ? ArrivalOccupancy.reserve(target, player, body) : null) {
                if (route == KERWAN_SHIP && reservation == null) return Result.BLOCKED_LANDING;
                return transfer(player, target, landing.feet(), landing.yaw(), 0, before,
                        new NovalisVisitAnchor(origin, route.phase), null, () -> {
                            var source = player.serverLevel();
                            if (source != player.server.overworld() || !player.hasPermissions(2) || !canStand(player)
                                    || !body.equals(standingBody(player, landing.feet()))) return Result.ENTRY_DENIED;
                            if (!player.position().equals(origin.feet()) || !route.clearBerth.test(player, source, origin)) {
                                return Result.UNSAFE_ORIGIN;
                            }
                            if (player.server.getLevel(route.phase.level) != target
                                    || NovalisCollisionWorld.activeOriginal(target).isEmpty()) return Result.ROOM_UNAVAILABLE;
                            if (!ArrivalOccupancy.clear(target, player, body)) return Result.BLOCKED_LANDING;
                            return route.checkArrival(player, target);
                        });
            }
        } finally {
            BUSY.remove(player);
        }
    }

    /** Legacy operator shortcut; it deliberately creates a direct-to-room Overworld return. */
    public static Result tryEnter(ServerPlayer player) {
        ServerLevel source = player.serverLevel();
        if (!player.server.isSameThread() || source != player.server.overworld()
                || !player.hasPermissions(2) || !canStand(player)) return Result.ENTRY_DENIED;
        if (awaitingRecovery(player)) return Result.RECOVERY_PENDING;
        if (PENDING_PREPARATIONS.containsKey(player) || !BUSY.add(player)) return Result.BUSY;
        ServerLevel target = player.server.getLevel(NovalisGoldRoom.LEVEL);
        try {
            // Derive the pose after preparation, which can run queued tasks.
            if (!prepareRoom(target)) return Result.ROOM_UNAVAILABLE;
            var origin = new NovalisReturnAnchor(player.position(), player.getYRot(), player.getXRot());
            if (!origin.isValid()) return Result.UNSAFE_ORIGIN;
            return transfer(player, target, NovalisRoomLayout.arrival(target), NovalisRoomLayout.ARRIVAL_YAW, 0,
                    anchor(player), new NovalisVisitAnchor(origin, Phase.LEGACY_ROOM), null, () -> {
                        if (player.serverLevel() != source || !player.hasPermissions(2) || !canStand(player)) {
                            return Result.ENTRY_DENIED;
                        }
                        if (!player.position().equals(origin.feet()) || !safeReturn(player, source, origin)) {
                            return Result.UNSAFE_ORIGIN;
                        }
                        return checkRoomArrival(player);
                    });
        } finally {
            BUSY.remove(player);
        }
    }

    static Result useGoldRoomPad(ServerPlayer player, BlockPos pos, BlockState state) {
        return usePad(player, new PadUse(player.serverLevel(), pos.immutable(), null, state));
    }

    static Result useExteriorPad(ServerPlayer player, BlockPos pos, BlockState state, UsePoint use) {
        return usePad(player, new PadUse(player.serverLevel(), pos.immutable(), use, state));
    }

    private static Result usePad(ServerPlayer player, PadUse use) {
        if (!player.server.isSameThread()) return Result.WRONG_USE;
        if (PENDING_PREPARATIONS.containsKey(player) || !BUSY.add(player)) return Result.BUSY;
        try {
            Result admission = checkPadUse(player, use);
            if (admission != Result.OK) return admission;
            var visit = anchor(player);
            if (visit == null || !use.source.dimension().equals(visit.phase().level)) return Result.NO_ANCHOR;
            Supplier<Result> verify = () -> checkPadUse(player, use);
            if (visit.phase().preparesBerthOnDemand()) {
                var pad = departurePad(use.source.dimension());
                if (pad == null) return Result.WRONG_USE;
                return queuePreparedReturn(player, visit, verify, result -> {
                    if (result != Result.OK) {
                        player.displayClientMessage(Component.literal(result.message(pad.destinationName)), true);
                    }
                }) ? Result.OK : Result.BLOCKED_RETURN;
            }
            if (use.exteriorUse == UsePoint.OVERWORLD_DEPARTURE || visit.phase() == Phase.LEGACY_ROOM) {
                return returnToOverworld(player, visit, verify);
            }
            if (visit.phase() == Phase.EXTERIOR) {
                ServerLevel room = player.server.getLevel(NovalisGoldRoom.LEVEL);
                if (!prepareRoom(room)) return Result.ROOM_UNAVAILABLE;
                return transfer(player, room, NovalisRoomLayout.arrival(room), NovalisRoomLayout.ARRIVAL_YAW, 0,
                        visit, new NovalisVisitAnchor(visit.overworld(), Phase.LINKED_ROOM, false, visit.checkpoint()), null,
                        () -> checkBoth(verify, () -> checkRoomArrival(player)));
            }
            return returnToExterior(player, visit, verify);
        } finally {
            BUSY.remove(player);
        }
    }

    public static boolean isRilgarShipVisitor(ServerPlayer player) {
        var visit = anchor(player);
        return visit != null && !visit.recovering() && visit.phase() == RILGAR_SHIP.phase;
    }

    /** A deliberate exit from a live visit, using the same persisted berth as the physical return route. */
    static Result requestReturn(ServerPlayer player, Consumer<Result> complete) {
        if (!player.server.isSameThread()) return Result.TRANSFER_DENIED;
        if (awaitingRecovery(player)) return Result.RECOVERY_PENDING;
        var visit = localVisit(player);
        if (visit == null) return Result.NO_ANCHOR;
        if (PENDING_PREPARATIONS.containsKey(player) || !BUSY.add(player)) return Result.BUSY;
        try {
            ServerLevel source = player.serverLevel();
            Vec3 departure = player.position();
            Supplier<Result> verify = () -> checkReturnDeparture(player, source, departure);
            Result admission = verify.get();
            if (admission != Result.OK) return admission;
            if (visit.phase().preparesBerthOnDemand()) {
                return queuePreparedReturn(player, visit, verify, complete) ? Result.OK : Result.BLOCKED_RETURN;
            }
            Result result = returnToOverworld(player, visit, verify);
            if (result == Result.OK) complete.accept(result);
            return result;
        } finally {
            BUSY.remove(player);
        }
    }

    private static Result checkReturnDeparture(ServerPlayer player, ServerLevel source, Vec3 departure) {
        if (player.serverLevel() != source || departure.distanceToSqr(player.position()) > 1.0E-8) {
            return Result.TRANSFER_DENIED;
        }
        var route = shipRoute(source.dimension());
        if (!NovalisCollisionWorld.matchesActiveGeometry(source) || (route != null && !route.admitted.test(source))) {
            return Result.ROOM_UNAVAILABLE;
        }
        if (route == RILGAR_SHIP && RilgarRaceEvents.hasActiveRace(player)) return Result.RACE_ACTIVE;
        return canStand(player) && safeExterior(player, source, standingBody(player, departure))
                ? Result.OK : Result.UNSAFE_DEPARTURE;
    }

    /** Grounded use at the city landing or original course exit, to the persisted ship berth. */
    public static Result requestRilgarReturn(ServerPlayer player) {
        if (!player.server.isSameThread()) return Result.WRONG_USE;
        var visit = anchor(player);
        if (visit == null || visit.phase() != RILGAR_SHIP.phase
                || !player.level().dimension().equals(RILGAR_SHIP.phase.level)) {
            return Result.NO_ANCHOR;
        }
        if (PENDING_PREPARATIONS.containsKey(player) || BUSY.contains(player)) return Result.BUSY;
        Result admission = checkRilgarExit(player);
        if (admission != Result.OK) return admission;
        Vec3 departure = player.position();
        return queuePreparedReturn(player, visit,
                () -> departure.distanceToSqr(player.position()) <= 1.0E-8
                        ? checkRilgarExit(player) : Result.TRANSFER_DENIED,
                result -> player.displayClientMessage(rilgarReturnMessage(result == Result.OK ? "returned"
                        : result.name().toLowerCase(Locale.ROOT)), false)) ? Result.OK : Result.BLOCKED_RETURN;
    }

    public static Component rilgarReturnMessage(String outcome) {
        return Component.translatable("command.racmc.rilgar.ship." + outcome);
    }

    private static Result checkRilgarExit(ServerPlayer player) {
        var source = player.serverLevel();
        return source.dimension().equals(RILGAR_SHIP.phase.level) && canStand(player)
                && (RilgarCity.nearReturnMarker(player.position())
                        || player.distanceToSqr(RilgarRaceCourse.exit().position()) <= RILGAR_EXIT_REACH_SQR)
                && NovalisTerrainSupport.hasSafeSupport(source, player, standingBody(player, player.position()))
                ? Result.OK : Result.STAND_ON_PAD;
    }

    private static Result returnToExterior(ServerPlayer player, NovalisVisitAnchor visit, Supplier<Result> verify) {
        var point = NovalisExteriorRoute.point(Arrival.FROM_GOLD_ROOM);
        try (var lease = reserveExterior(player, Arrival.FROM_GOLD_ROOM, UUID.randomUUID())) {
            if (lease == null || !lease.prepare()) return Result.ROOM_UNAVAILABLE;
            return transfer(player, lease.level, point.feet(), point.yaw(), 0, visit,
                    new NovalisVisitAnchor(visit.overworld(), Phase.EXTERIOR, false, visit.checkpoint()), null,
                    () -> checkBoth(verify, () -> checkExterior(player, Arrival.FROM_GOLD_ROOM)));
        }
    }

    private static Result returnToOverworld(ServerPlayer player, NovalisVisitAnchor visit, Supplier<Result> verify) {
        var berth = visit.overworld();
        ServerLevel source = player.serverLevel();
        ServerLevel target = player.server.overworld();
        AABB body = standingBody(player, berth.feet());
        List<ChunkPos> chunks = chunksCovering(body.inflate(1));
        if (chunks.isEmpty() || body.minY <= target.getMinBuildHeight() || body.maxY >= target.getMaxBuildHeight()
                || !target.getWorldBorder().isWithinBounds(body)) return Result.BLOCKED_RETURN;
        // After rejoin the persistent berth ticket may not have reached full status yet.
        // Prepare only the saved stand's halo, then recheck the original action and berth.
        try (var lease = new ArrivalLease(target, chunks, UUID.randomUUID())) {
            if (!lease.prepare()) return Result.BLOCKED_RETURN;
            if (player.serverLevel() != source) return Result.TRANSFER_DENIED;
            return transfer(player, target, berth.feet(), berth.yaw(), berth.pitch(), visit, null, null,
                    () -> checkBoth(verify, () -> safeReturn(player, target, berth) ? Result.OK : Result.BLOCKED_RETURN));
        }
    }

    private static boolean queuePreparedReturn(ServerPlayer player, NovalisVisitAnchor visit, Supplier<Result> verify,
                                                Consumer<Result> complete) {
        var route = shipRoute(visit.phase());
        if (route == null) return false;
        var target = player.server.overworld();
        var berth = visit.overworld();
        return queuePreparation(player, target, berth.feet(), ready -> {
            Result result = Result.BLOCKED_RETURN;
            if (ready && BUSY.add(player)) {
                try {
                    result = transfer(player, target, berth.feet(), berth.yaw(), berth.pitch(), visit, null, null,
                            () -> checkBoth(verify, () -> route.clearBerth.test(player, target, berth)
                                    ? Result.OK : Result.BLOCKED_RETURN));
                } finally {
                    BUSY.remove(player);
                }
            }
            complete.accept(result);
        });
    }

    private static boolean queuePreparation(ServerPlayer player, ServerLevel target, Vec3 feet,
                                            Consumer<Boolean> complete) {
        if (PENDING_PREPARATIONS.containsKey(player)) return false;
        var lease = reservePose(player, target, feet, UUID.randomUUID());
        if (lease == null) return false;
        PENDING_PREPARATIONS.put(player, new PendingPreparation(player.serverLevel(), lease,
                player.server.overworld().getGameTime() + BERTH_PREPARE_TICKS, complete));
        return true;
    }

    static void tick(MinecraftServer server) {
        for (var player : List.copyOf(PENDING_PREPARATIONS.keySet())) {
            if (player.server != server) continue;
            var pending = PENDING_PREPARATIONS.get(player);
            if (pending == null) continue;
            if (player.isRemoved() || !player.isAlive() || player.serverLevel() != pending.source
                    || player.connection == null || !player.connection.isAcceptingMessages()
                    || server.getPlayerList().getPlayer(player.getUUID()) != player) {
                cancelPreparation(player);
                continue;
            }
            boolean ready = pending.lease.ready();
            if (ready || server.overworld().getGameTime() >= pending.deadline) {
                PENDING_PREPARATIONS.remove(player);
                try (var lease = pending.lease) {
                    pending.complete.accept(ready);
                }
            }
        }
    }

    static void stopping(MinecraftServer server) {
        for (var player : List.copyOf(PENDING_PREPARATIONS.keySet())) {
            if (player.server == server) cancelPreparation(player);
        }
    }

    private static void cancelPreparation(ServerPlayer player) {
        var pending = PENDING_PREPARATIONS.remove(player);
        if (pending != null) pending.lease.close();
    }

    private static Result checkBoth(Supplier<Result> first, Supplier<Result> second) {
        Result result = first.get();
        return result == Result.OK ? second.get() : result;
    }

    private static Result transfer(ServerPlayer player, ServerLevel target, Vec3 feet, float yaw, float pitch,
                                   @Nullable NovalisVisitAnchor before, @Nullable NovalisVisitAnchor after,
                                   @Nullable Rac1TravelShip ship, Supplier<Result> verify) {
        var transition = new DimensionTransition(target, feet, Vec3.ZERO, yaw, pitch, entity -> {
            entity.setDeltaMovement(Vec3.ZERO);
            entity.resetFallDistance();
        });
        boolean rilgar = (before != null && before.phase() == Phase.RILGAR)
                || (after != null && after.phase() == Phase.RILGAR);
        boolean reserveStand = rilgar || (before != null && before.phase() == Phase.ARIDIA)
                || (after != null && after.phase() == Phase.ARIDIA);
        AABB body = standingBody(player, feet);
        Supplier<Result> finalCheck = reserveStand
                ? () -> body.equals(standingBody(player, feet)) ? verify.get() : Result.TRANSFER_DENIED
                : verify;
        var trip = new Transfer(player.serverLevel(), transition, before, after, ship, finalCheck);
        if (!validSource(player, trip)) return Result.TRANSFER_DENIED;
        Result preflight = verify.get();
        if (preflight != Result.OK) return preflight;
        try (var reservation = reserveStand ? ArrivalOccupancy.reserve(target, player, body) : null) {
            if (reserveStand && reservation == null) return after == null ? Result.BLOCKED_RETURN : Result.BLOCKED_LANDING;
            TRANSFERS.put(player, trip);
            try {
                if (player.changeDimension(transition) != player || !trip.committed || !moved(player, trip)) return trip.failure;
                if (after != null) rememberCheckpointRegion(player, after);
                return Result.OK;
            } finally {
                TRANSFERS.remove(player);
                if (trip.committed && !moved(player, trip)) setVisit(player, after, before);
            }
        }
    }

    private static boolean moved(ServerPlayer player, Transfer trip) {
        return player.serverLevel() == trip.transition.newLevel()
                && (trip.source != trip.transition.newLevel()
                    || player.position().distanceToSqr(trip.transition.pos()) < 1.0e-12);
    }

    private static boolean validSource(ServerPlayer player, Transfer trip) {
        return player.serverLevel() == trip.source && !player.isRemoved() && player.isAlive()
                && !player.isVehicle() && (trip.ship != null || !player.isPassenger())
                && player.connection != null && player.connection.isAcceptingMessages()
                && Objects.equals(trip.previous, anchor(player));
    }

    private static Result checkPadUse(ServerPlayer player, PadUse use) {
        ServerLevel source = use.source;
        if (player.serverLevel() != source || !player.getMainHandItem().isEmpty()
                || !source.isInWorldBounds(use.pos) || !source.getWorldBorder().isWithinBounds(use.pos)
                || !source.mayInteract(player, use.pos)) return Result.WRONG_USE;
        var clickedChunk = source.getChunkSource().getChunkNow(use.pos.getX() >> 4, use.pos.getZ() >> 4);
        if (clickedChunk == null || clickedChunk.getBlockState(use.pos) != use.state) return Result.WRONG_USE;

        VoxelShape shape;
        boolean onPad;
        if (use.exteriorUse != null) {
            var pad = departurePad(source.dimension());
            if (pad == null || pad.use(use.pos, use.state) != use.exteriorUse) return Result.WRONG_USE;
            shape = use.state.getCollisionShape(source, use.pos);
            onPad = pad.support.test(player, source, use.exteriorUse);
        } else if (source.dimension().equals(NovalisGoldRoom.LEVEL)) {
            NovalisCollisionBlock block = NovalisCollisionBlock.registeredBlock();
            Integer piece = NovalisRoomLayout.cells(source).get(use.pos);
            if (block == null || piece == null || use.state != block.stateFor(piece)) return Result.WRONG_USE;
            shape = NovalisRoomLayout.PIECES.get(piece).pad();
            onPad = NovalisRoomLayout.supportedOnPad(player.getBoundingBox());
            if (!isReady(player.server)) return Result.ROOM_UNAVAILABLE;
        } else {
            return Result.WRONG_USE;
        }
        if (!canStand(player) || !onPad) return Result.STAND_ON_PAD;
        return pointsAtPad(player, source, use.pos, shape) ? Result.OK : Result.WRONG_USE;
    }

    private static boolean pointsAtPad(ServerPlayer player, ServerLevel source, BlockPos pos, VoxelShape shape) {
        if (shape.isEmpty() || !player.canInteractWithBlock(pos, 0)) return false;
        Vec3 eye = player.getEyePosition();
        double reach = Math.min(6.0, player.blockInteractionRange());
        if (!(reach > 0)) return false;
        Vec3 look = player.getLookAngle();
        var aimedSurface = shape.clip(eye, eye.add(look.scale(reach)), pos);
        if (aimedSurface == null || aimedSurface.getDirection() != Direction.UP) return false;
        Vec3 end = aimedSurface.getLocation().add(look.scale(1.0e-5));
        List<ChunkPos> chunks = chunksCovering(new AABB(eye, end).inflate(1.0e-7));
        if (chunks.isEmpty() || chunks.stream().anyMatch(chunk -> !loaded(source, chunk))) return false;
        // The visible target must be the first solid hit, including unpickable walls.
        var actual = TriangleRays.clip(source, new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return TriangleRays.hitsBlock(actual, pos)
                && actual.getLocation().distanceToSqr(aimedSurface.getLocation()) < 1.0e-12;
    }

    private static Result checkRoomArrival(ServerPlayer player) {
        if (!isReady(player.server)) return Result.ROOM_UNAVAILABLE;
        ServerLevel room = player.server.getLevel(NovalisGoldRoom.LEVEL);
        Vec3 feet = NovalisRoomLayout.arrival(room);
        return NovalisRoomLayout.admits(standingBody(player, feet)) && isSafeDestination(player, room, feet)
                ? Result.OK : Result.BLOCKED_LANDING;
    }

    private static Result checkExterior(ServerPlayer player, Arrival arrival) {
        var point = NovalisExteriorRoute.point(arrival);
        ServerLevel level = player.server.getLevel(NovalisLevel.LEVEL);
        if (level == null) return Result.ROOM_UNAVAILABLE;
        AABB body = standingBody(player, point.feet());
        if (!exteriorLoaded(level, body)) return Result.ROOM_UNAVAILABLE;
        return safeExterior(player, level, body) ? Result.OK : Result.BLOCKED_LANDING;
    }

    private static boolean exteriorLoaded(ServerLevel level, AABB body) {
        List<ChunkPos> chunks = NovalisTerrainSupport.requiredChunks(body);
        return !chunks.isEmpty() && chunks.stream().allMatch(pos -> loaded(level, pos));
    }

    private static @Nullable ArrivalLease reserveExterior(ServerPlayer player, Arrival arrival, UUID token) {
        var point = NovalisExteriorRoute.point(arrival);
        return reservePose(player, player.server.getLevel(NovalisLevel.LEVEL), point.feet(), token);
    }

    private static @Nullable ArrivalLease reservePose(ServerPlayer player, @Nullable ServerLevel level, Vec3 feet,
                                                       UUID token) {
        if (level == null) return null;
        AABB body = standingBody(player, feet);
        if (!level.getWorldBorder().isWithinBounds(body) || body.minY <= level.getMinBuildHeight()
                || body.maxY >= level.getMaxBuildHeight()) return null;
        List<ChunkPos> chunks = NovalisTerrainSupport.requiredChunks(body);
        if (chunks.isEmpty() || chunks.size() > 4) return null;
        // Existing visits can resume at their saved dry stance while unrelated city work is pending.
        var route = shipRoute(level.dimension());
        var landing = route == null ? null : route.landingAt(level);
        var settled = landing != null && landing.feet().equals(feet) ? route.settled : NO_EXTRA_READINESS;
        return new ArrivalLease(level, chunks, token, settled);
    }

    private static boolean safeExterior(ServerPlayer player, ServerLevel level, AABB body) {
        return NovalisTerrainSupport.hasSafeSupport(level, player, body) && !overlapsLiving(player, level, body);
    }

    private static boolean clearRilgarLanding(ServerPlayer player, ServerLevel level, AABB body) {
        return ArrivalOccupancy.clear(level, player, body) && noPickableOccupants(player, level, body);
    }

    private static boolean noPickableOccupants(ServerPlayer player, ServerLevel level, AABB body) {
        return level.getEntities(player, body, entity -> entity.isAlive() && entity.isPickable()).isEmpty();
    }

    private static boolean safeReturn(ServerPlayer player, ServerLevel target, NovalisReturnAnchor berth) {
        return isSafeDestination(player, target, berth.feet())
                && (!berth.shipBerth() || Rac1TravelShip.clearRouteBerth(target, player, berth.feet()));
    }

    private static boolean safePreparedBerth(ServerPlayer player, ServerLevel target, NovalisReturnAnchor berth,
                                             boolean checkLivePlayers) {
        AABB body = standingBody(player, berth.feet());
        return transferChunksReady(target, body) && safeExterior(player, target, body)
                && (!checkLivePlayers || ArrivalOccupancy.clear(target, player, body))
                && Rac1TravelShip.clearRouteBerth(target, player, berth.feet());
    }

    private static boolean aridiaAdmitted(@Nullable ServerLevel level) {
        return level != null && NovalisCollisionWorld.identity(level.getServer(), AridiaLevel.KEY).original()
                && LevelTriangleMeshes.get(level).isPresent();
    }

    private static boolean standingOnKerwanMarker(ServerPlayer player, ServerLevel level, AABB body) {
        var support = BlockPos.containing(body.getCenter().x, body.minY - 1.0e-5, body.getCenter().z);
        var chunk = level.getChunkSource().getChunkNow(support.getX() >> 4, support.getZ() >> 4);
        return chunk != null && KerwanLevel.isDeparture(support, chunk.getBlockState(support))
                && safeExterior(player, level, body);
    }

    private static boolean standingOnAridiaMarker(ServerPlayer player, ServerLevel level, AABB body) {
        var support = BlockPos.containing(body.getCenter().x, body.minY - 1.0e-5, body.getCenter().z);
        if (!aridiaAdmitted(level) || !AridiaLevel.DEPARTURE_MARKER.equals(support)) return false;
        var chunk = level.getChunkSource().getChunkNow(support.getX() >> 4, support.getZ() >> 4);
        return chunk != null && AridiaLevel.isDeparture(support, chunk.getBlockState(support))
                && transferChunksReady(level, body) && safeExterior(player, level, body)
                && ArrivalOccupancy.clear(level, player, body)
                && level.getEntities(player, body, entity -> !entity.isSpectator() && !entity.isRemoved()).isEmpty();
    }

    private static boolean safeAridiaBerth(ServerPlayer player, ServerLevel target, NovalisReturnAnchor berth) {
        return safePreparedBerth(player, target, berth, true)
                && target.getEntities(player, standingBody(player, berth.feet()),
                        entity -> entity.isAlive() && !entity.isSpectator() && entity.isPickable()).isEmpty();
    }

    private static boolean transferChunksReady(@Nullable ServerLevel level, AABB body) {
        var chunks = NovalisTerrainSupport.requiredChunks(body);
        return level != null && !chunks.isEmpty() && chunks.size() <= 4
                && chunks.stream().allMatch(pos -> readyForTransfer(level, pos));
    }

    private static boolean readyForTransfer(ServerLevel level, ChunkPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                && level.areEntitiesLoaded(pos.toLong());
    }

    private static boolean rilgarLandingSettled(ServerLevel level) {
        var chunk = level.getChunkSource().getChunkNow(RILGAR_LANDING_CHUNK.x, RILGAR_LANDING_CHUNK.z);
        return chunk != null && RilgarCityUpgrade.settled(level, chunk);
    }

    private static boolean prepareRoom(ServerLevel level) {
        NovalisCollisionBlock block = NovalisCollisionBlock.registeredBlock();
        if (level == null || block == null || !PREPARING.add(level)) {
            return false;
        }
        try (var lease = new ArrivalLease(level, List.copyOf(NovalisRoomLayout.CHUNKS), UUID.randomUUID())) {
            if (!lease.prepare()) return false;
            if (NovalisGoldRoom.original(level)) {
                return NovalisRoomInstallation.ready(block, chunk -> loaded(level, chunk), level::getBlockState,
                        NovalisRoomLayout.ORIGINAL_PAD_CELLS);
            }
            return NovalisRoomInstallation.install(block, chunk -> loaded(level, chunk), level::getBlockState,
                    (pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS));
        } finally {
            PREPARING.remove(level);
        }
    }

    private static boolean loaded(ServerLevel level, ChunkPos pos) {
        return level.getChunkSource().getChunkNow(pos.x, pos.z) != null;
    }

    private static boolean canStand(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().flying && !player.isPassenger()
                && !player.isVehicle() && !player.isSleeping() && !player.isRemoved() && player.onGround();
    }

    private static AABB standingBody(ServerPlayer player, Vec3 feet) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(feet);
    }

    private static boolean isSafeDestination(ServerPlayer player, ServerLevel level, Vec3 feet) {
        AABB body = standingBody(player, feet);
        return safeShape(level, player, body, pos -> loaded(level, pos)) && !overlapsLiving(player, level, body);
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
        List<ChunkPos> chunks = chunksCovering(body.inflate(1));
        var mesh = level instanceof ServerLevel world && NovalisGoldRoom.original(world)
                ? LevelTriangleMeshes.get(world).orElseThrow() : null;
        return !chunks.isEmpty() && chunks.stream().allMatch(loaded)
                && level.noCollision(player, body) && (mesh == null || !mesh.overlaps(body))
                && (level.getBlockCollisions(player, support).iterator().hasNext()
                        || mesh != null && TriangleMovement.supported(mesh, body, SUPPORT_DEPTH))
                && BlockPos.betweenClosedStream(body.expandTowards(0, -SUPPORT_DEPTH, 0).deflate(1e-7))
                        .noneMatch(pos -> EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos))
                                || !level.getFluidState(pos).isEmpty());
    }

    private static List<ChunkPos> chunksCovering(AABB box) {
        if (!Double.isFinite(box.minX) || !Double.isFinite(box.minY) || !Double.isFinite(box.minZ)
                || !Double.isFinite(box.maxX) || !Double.isFinite(box.maxY) || !Double.isFinite(box.maxZ)
                || box.getXsize() > 16 || box.getYsize() > 16 || box.getZsize() > 16) return List.of();
        ChunkPos first = new ChunkPos(BlockPos.containing(box.minX, box.minY, box.minZ));
        ChunkPos last = new ChunkPos(BlockPos.containing(box.maxX, box.minY, box.maxZ));
        List<ChunkPos> chunks = new ArrayList<>(4);
        for (int x = first.x; x <= last.x; x++) {
            for (int z = first.z; z <= last.z; z++) chunks.add(new ChunkPos(x, z));
        }
        return chunks;
    }

    static boolean isVisitLevel(ResourceKey<Level> key) {
        return key.equals(NovalisLevel.LEVEL) || key.equals(NovalisGoldRoom.LEVEL) || key.equals(KerwanLevel.LEVEL);
    }

    static boolean guardsVisitEntry(ResourceKey<Level> key) {
        return AridiaLevel.KEY.equals(key) || isVisitLevel(key);
    }

    private static boolean awaitingRecovery(ServerPlayer player) {
        var visit = anchor(player);
        return visit != null && visit.recovering();
    }

    private static @Nullable NovalisVisitAnchor localVisit(ServerPlayer player) {
        var visit = anchor(player);
        return visit != null && !visit.recovering() && visit.phase().level.equals(player.serverLevel().dimension())
                ? visit : null;
    }

    static void updateCheckpoint(ServerPlayer player) {
        var visit = localVisit(player);
        if (visit == null || !canResumeOnFoot(player) || player.isSleeping() || BUSY.contains(player)) return;
        var inside = PlanetCheckpoint.inside(visit.phase(), player.position());
        if (inside == null) {
            GROUNDED_CHECKPOINTS.remove(player);
        } else if (inside != GROUNDED_CHECKPOINTS.get(player)
                && safeExterior(player, player.serverLevel(), standingBody(player, player.position()))
                && earnCheckpoint(player, visit, inside)) {
            GROUNDED_CHECKPOINTS.put(player, inside);
        }
    }

    static void earnChairmanCheckpoint(ServerPlayer player) {
        var visit = localVisit(player);
        if (visit != null && visit.phase() == Phase.EXTERIOR) earnCheckpoint(player, visit, PlanetCheckpoint.CHAIRMAN);
    }

    private static boolean earnCheckpoint(ServerPlayer player, NovalisVisitAnchor visit, PlanetCheckpoint checkpoint) {
        if (!NovalisCollisionWorld.matchesActiveGeometry(player.serverLevel())
                || !safeCheckpoint(player, player.serverLevel(), visit.phase(), checkpoint)) return false;
        if (visit.checkpoint() != checkpoint) {
            player.getPersistentData().put(ANCHOR_TAG, new NovalisVisitAnchor(
                    visit.overworld(), visit.phase(), false, checkpoint).save());
        }
        return true;
    }

    private static boolean safeCheckpoint(ServerPlayer player, ServerLevel level, Phase phase, PlanetCheckpoint site) {
        var route = shipRoute(phase);
        if (route == null || !site.appliesTo(phase)) return false;
        AABB body = standingBody(player, site.pose.feet());
        return transferChunksReady(level, body) && ArrivalOccupancy.clear(level, player, body)
                && route.safeStand.test(player, level, body) && noPickableOccupants(player, level, body);
    }

    private static @Nullable RoutePoint respawnLanding(ServerLevel level, @Nullable ShipRoute route) {
        // The two Gold Room phases use the installed room's own arrival.
        return route == null ? new RoutePoint(NovalisRoomLayout.arrival(level), NovalisRoomLayout.ARRIVAL_YAW)
                : route.landingAt(level);
    }

    /** Before vanilla checks a bed or spends a respawn-anchor charge. */
    public static @Nullable DimensionTransition deathDestination(ServerPlayer player,
                                                                  DimensionTransition.PostDimensionTransition post) {
        var visit = localVisit(player);
        if (visit == null) return null;
        ServerLevel level = player.serverLevel();
        if (NovalisCollisionWorld.matchesActiveGeometry(level)) {
            var checkpoint = visit.checkpoint();
            if (checkpoint != null && safeCheckpoint(player, level, visit.phase(), checkpoint)) {
                var target = reserveRespawnStand(player, level, checkpoint.pose, post);
                if (target != null) return target;
            }
            var route = shipRoute(visit.phase());
            var landing = respawnLanding(level, route);
            boolean safe = (route == null ? checkRoomArrival(player) : route.checkArrival(player, level)) == Result.OK;
            if (safe && landing != null && transferChunksReady(level, standingBody(player, landing.feet()))
                    && (visit.phase() != Phase.LINKED_ROOM || player.server.getLevel(NovalisLevel.LEVEL) != null)) {
                var target = reserveRespawnStand(player, level, landing, post);
                if (target != null) return target;
            }
        }
        // The player can recover the same berth after the obstruction is resolved.
        // A temporary world spawn must not consume or overwrite either saved anchor.
        return new DimensionTransition(player.server.overworld(), player, post);
    }

    private static @Nullable DimensionTransition reserveRespawnStand(ServerPlayer player, ServerLevel level,
            RoutePoint target, DimensionTransition.PostDimensionTransition post) {
        AABB body = standingBody(player, target.feet());
        if (!noPickableOccupants(player, level, body)) return null;
        var reservation = ArrivalOccupancy.reserve(level, player, body);
        if (reservation == null) return null;
        RESPAWN_STANDS.put(player, reservation);
        return new DimensionTransition(level, target.feet(), Vec3.ZERO, target.yaw(), 0, post);
    }

    public static void releaseRespawnStand(ServerPlayer player) {
        var reservation = RESPAWN_STANDS.remove(player);
        if (reservation != null) reservation.close();
    }

    static void cloneVisit(ServerPlayer original, ServerPlayer replacement, boolean death) {
        var local = death ? localVisit(original) : null;
        var visit = local != null ? local : anchor(original);
        if (death) clearVisit(original);
        if (visit == null || (local == null && !visit.recovering())) return;
        boolean recovering = visit.recovering() || !visit.phase().level.equals(replacement.serverLevel().dimension());
        replacement.getPersistentData().put(ANCHOR_TAG,
                new NovalisVisitAnchor(visit.overworld(), visit.phase(), recovering, visit.checkpoint()).save());
    }

    static void respawned(ServerPlayer player) {
        var visit = anchor(player);
        if (visit == null) {
            login(player);
        } else if (visit.recovering()) {
            showRecovery(player);
        } else {
            rememberCheckpointRegion(player, visit);
            var berth = retainedOrigin(visit);
            if (berth != null) originTicket(player, berth, true);
            landingTicket(player, visit, true);
        }
    }

    static Result requestDeathRecovery(ServerPlayer player) {
        var visit = anchor(player);
        if (visit == null || !visit.recovering() || player.serverLevel() != player.server.overworld()) {
            return Result.NO_ANCHOR;
        }
        if (PENDING_PREPARATIONS.containsKey(player) || !BUSY.add(player)) return Result.BUSY;
        try {
            if (!visit.phase().preparesBerthOnDemand()) return returnToOverworld(player, visit, () -> Result.OK);
            return queuePreparedReturn(player, visit, () -> Result.OK, result -> {
                if (result != Result.OK) player.displayClientMessage(Component.literal(result.message), false);
            }) ? Result.OK : Result.BLOCKED_RETURN;
        } finally {
            BUSY.remove(player);
        }
    }

    private static void showRecovery(ServerPlayer player) {
        player.displayClientMessage(Component.literal("Your planetary landing was unavailable. "
                + "Use /racmc_novalis recover in the Overworld to return to your saved berth."), false);
    }

    private static void rememberCheckpointRegion(ServerPlayer player, NovalisVisitAnchor visit) {
        if (visit.checkpoint() == null) return;
        var inside = PlanetCheckpoint.inside(visit.phase(), player.position());
        if (inside != null) GROUNDED_CHECKPOINTS.put(player, inside);
    }

    static boolean isEntering(ServerPlayer player, ResourceKey<Level> key) {
        Transfer trip = TRANSFERS.get(player);
        return trip != null && !trip.committed && trip.transition.newLevel().dimension().equals(key);
    }

    static void changedLevel(ServerPlayer player, ResourceKey<Level> from) {
        if ((guardsVisitEntry(from) || (RilgarRaceCourse.LEVEL.equals(from) && isRilgarShipVisitor(player)))
                && !TRANSFERS.containsKey(player)) clearVisit(player);
    }

    static void login(ServerPlayer player) {
        var visit = anchor(player);
        if (visit != null && visit.recovering()) {
            showRecovery(player);
            return;
        }
        ResourceKey<Level> current = player.serverLevel().dimension();
        boolean rilgarVisitor = visit != null && visit.phase() == Phase.RILGAR && current.equals(Phase.RILGAR.level);
        if (!rilgarVisitor && !guardsVisitEntry(current)
                && (visit == null || !current.equals(Level.OVERWORLD) || player.server.getLevel(visit.phase().level) != null)) {
            clearVisit(player);
            return;
        }
        // Missing dimensions make vanilla log the visitor in at their old coordinates in the Overworld.
        if (visit != null && current.equals(visit.phase().level)) {
            rememberCheckpointRegion(player, visit);
            landingTicket(player, visit, true);
            // A player can disconnect from the death screen before vanilla asks for a replacement.
            if (player.isDeadOrDying()) return;
        }
        if (visit != null && visit.phase().preparesBerthOnDemand()) {
            resumePreparedVisit(player, visit);
            return;
        }
        if (visit != null && BUSY.add(player)) {
            try {
                originTicket(player, visit.overworld(), true);
                if (current.equals(visit.phase().level) && canResume(player, visit)) return;
                if (returnToOverworld(player, visit, () -> Result.OK) == Result.OK) return;
            } finally {
                BUSY.remove(player);
            }
        }
        disconnectRecovery(player, current.equals(AridiaLevel.KEY) ? "Aridia"
                : current.equals(KerwanLevel.LEVEL) ? "Kerwan" : "Novalis");
    }

    private static void resumePreparedVisit(ServerPlayer player, NovalisVisitAnchor visit) {
        if (PENDING_PREPARATIONS.containsKey(player)) return;
        var source = player.serverLevel();
        var feet = player.position();
        if (source.dimension().equals(visit.phase().level) && queuePreparation(player, source, feet, ready -> {
            AABB body = standingBody(player, feet);
            if (visit.phase() == Phase.ARIDIA) {
                if (!ready || !canResumeOnFoot(player) || !player.position().equals(feet)
                        || !aridiaAdmitted(source) || !ArrivalOccupancy.clear(source, player, body)
                        || !(AridiaLevel.canStandLoaded(source, player, body)
                                || standingOnAridiaMarker(player, source, body))) {
                    recoverPreparedVisit(player, visit);
                }
                return;
            }
            if (!ready || !canResumeOnFoot(player) || !player.position().equals(feet) || !safeExterior(player, source, body)
                    || (visit.phase() == Phase.RILGAR && !ArrivalOccupancy.clear(source, player, body))) {
                recoverPreparedVisit(player, visit);
            }
        })) return;
        recoverPreparedVisit(player, visit);
    }

    private static void recoverPreparedVisit(ServerPlayer player, NovalisVisitAnchor visit) {
        String destination = visit.phase() == Phase.ARIDIA ? "Aridia" : visit.phase() == Phase.RILGAR ? "Rilgar" : "Kerwan";
        if (!queuePreparedReturn(player, visit, () -> Result.OK, result -> {
            if (result != Result.OK) disconnectRecovery(player, destination);
        })) disconnectRecovery(player, destination);
    }

    private static void disconnectRecovery(ServerPlayer player, String destination) {
        player.connection.disconnect(Component.literal("Your " + destination
                + " visit could not be safely restored. The saved Overworld return may be blocked or unavailable."));
    }

    private static boolean canResume(ServerPlayer player, NovalisVisitAnchor visit) {
        if (!canResumeOnFoot(player)) return false;
        ServerLevel level = player.serverLevel();
        if (visit.phase() == Phase.EXTERIOR) {
            Vec3 feet = player.position();
            AABB body = standingBody(player, feet);
            List<ChunkPos> chunks = NovalisTerrainSupport.requiredChunks(body);
            if (chunks.isEmpty() || !level.getWorldBorder().isWithinBounds(body)
                    || body.minY <= level.getMinBuildHeight() || body.maxY >= level.getMaxBuildHeight()) return false;
            try (var lease = new ArrivalLease(level, chunks, UUID.randomUUID())) {
                return lease.prepare() && player.serverLevel() == level && !player.isRemoved()
                        && player.position().equals(feet)
                        && (safeExterior(player, level, body) || NovalisPlatforms.hasSavedSupport(player));
            }
        }
        if (visit.phase() == Phase.LINKED_ROOM && player.server.getLevel(NovalisLevel.LEVEL) == null) return false;
        // A saved lane visitor may log in before any operator prepares this version of the room.
        return NovalisRoomLayout.admits(player.getBoundingBox()) && prepareRoom(level)
                && player.serverLevel() == level && !player.isRemoved() && isReady(player.server)
                && NovalisRoomLayout.admits(player.getBoundingBox()) && level.noCollision(player)
                && LevelTriangleMeshes.get(level).map(mesh -> !mesh.overlaps(player.getBoundingBox())).orElse(true)
                && !overlapsLiving(player, level, player.getBoundingBox());
    }

    private static boolean canResumeOnFoot(ServerPlayer player) {
        return !player.isSpectator() && !player.isPassenger() && !player.isVehicle()
                && !player.getAbilities().flying && !player.isRemoved() && player.isAlive();
    }

    static void logout(ServerPlayer player) {
        GROUNDED_CHECKPOINTS.remove(player);
        cancelPreparation(player);
        var visit = anchor(player);
        var berth = retainedOrigin(visit);
        if (berth != null) originTicket(player, berth, false);
        if (visit != null) landingTicket(player, visit, false);
    }

    static void clearVisit(ServerPlayer player) {
        logout(player);
        player.getPersistentData().remove(ANCHOR_TAG);
    }

    private static void setVisit(ServerPlayer player, @Nullable NovalisVisitAnchor before,
                                 @Nullable NovalisVisitAnchor after) {
        var oldBerth = retainedOrigin(before);
        var newBerth = retainedOrigin(after);
        if (!Objects.equals(oldBerth, newBerth)) {
            if (oldBerth != null) originTicket(player, oldBerth, false);
            if (newBerth != null) originTicket(player, newBerth, true);
        }
        if (before == null || after == null || before.phase() != after.phase() || before.recovering() != after.recovering()) {
            GROUNDED_CHECKPOINTS.remove(player);
            if (before != null) landingTicket(player, before, false);
            if (after != null) landingTicket(player, after, true);
        }
        if (after == null) player.getPersistentData().remove(ANCHOR_TAG);
        else player.getPersistentData().put(ANCHOR_TAG, after.save());
    }

    private static @Nullable NovalisVisitAnchor anchor(ServerPlayer player) {
        return NovalisVisitAnchor.read(player.getPersistentData().getCompound(ANCHOR_TAG));
    }

    private static @Nullable NovalisReturnAnchor retainedOrigin(@Nullable NovalisVisitAnchor visit) {
        return visit == null || visit.recovering() || visit.phase().preparesBerthOnDemand() ? null : visit.overworld();
    }

    private static void landingTicket(ServerPlayer player, NovalisVisitAnchor visit, boolean add) {
        ServerLevel level = player.server.getLevel(visit.phase().level);
        if (level == null || visit.recovering()) return;
        var pos = new ChunkPos(BlockPos.containing(respawnLanding(level, shipRoute(visit.phase())).feet()));
        // Keep the landing's neighboring support halo available even for a death far from it.
        if (add) level.getChunkSource().addRegionTicket(RESPAWN_TICKET, pos, 2, player.getUUID());
        else level.getChunkSource().removeRegionTicket(RESPAWN_TICKET, pos, 2, player.getUUID());
    }

    private static void originTicket(ServerPlayer player, NovalisReturnAnchor anchor, boolean add) {
        var chunks = player.server.overworld().getChunkSource();
        var pos = new ChunkPos(BlockPos.containing(anchor.feet()));
        if (add) {
            chunks.addRegionTicket(ORIGIN_TICKET, pos, 1, player.getUUID());
        } else {
            chunks.removeRegionTicket(ORIGIN_TICKET, pos, 1, player.getUUID());
        }
    }

    public enum Result {
        OK(""),
        ENTRY_DENIED("Novalis entry requires a valid, supported departure."),
        UNSAFE_ORIGIN("The current position is not a safe Novalis return anchor."),
        ROOM_UNAVAILABLE("The Novalis route is unavailable."),
        BLOCKED_LANDING("The Novalis arrival is obstructed."),
        STAND_ON_PAD("Stand on the pad before using it."),
        WRONG_USE("Look at the top of the pad and use it with an empty main hand."),
        BUSY("A Novalis transfer is already in progress."),
        NO_ANCHOR("There is no valid return anchor for this Novalis visit."),
        RECOVERY_PENDING("Your previous planetary visit awaits /racmc_novalis recover."),
        BLOCKED_RETURN("The Novalis return anchor is unloaded or obstructed."),
        UNSAFE_DEPARTURE("Stand on safe ground before returning to the Overworld."),
        RACE_ACTIVE("Finish or cancel the race before returning to the Overworld."),
        TRANSFER_DENIED("The Novalis transfer was denied.");

        final String message;

        Result(String message) {
            this.message = message;
        }

        String message(String destination) {
            return message.replace("Novalis", destination);
        }
    }
}
