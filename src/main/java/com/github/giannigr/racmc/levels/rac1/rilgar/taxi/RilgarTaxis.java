package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.travel.ArrivalOccupancy;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTerrain;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.TaxiRoute.Stop;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** One reservation for the two-way link. A second waiting car is present only while the link is idle. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarTaxis {
    private static final TicketType<UUID> TICKET =
            TicketType.create("racmc_rilgar_taxi", Comparator.<UUID>naturalOrder());
    private static final int ENTITY_TICKING = 2;
    private static final int LOAD_LIMIT = 100;
    private static final int OBSTRUCTION_LIMIT = 80;
    private static final Set<ChunkPos> TERMINALS = terminalChunks();
    private static final Map<ServerLevel, RilgarTaxis> LEVELS = new IdentityHashMap<>();

    private final ServerLevel level;
    private final Map<Stop, Vec3> pads = new EnumMap<>(Stop.class);
    private final Map<Stop, RilgarTaxiEntity> waiting = new EnumMap<>(Stop.class);
    private final Map<ServerPlayer, Recovery> recoveries = new IdentityHashMap<>();
    private final @Nullable RilgarStandingRide standing;
    private Trip trip;

    private RilgarTaxis(ServerLevel level) {
        this.level = level;
        for (var stop : Stop.values()) pads.put(stop, TaxiSpace.fitPad(level, stop.pad));
        var original = RilgarStandingRide.ENABLED && level.getServer().isSingleplayer()
                ? NovalisCollisionWorld.activeOriginal(level).orElse(null) : null;
        var media = original == null ? null : original.rilgarStandingTaxi();
        standing = media == null ? null : new RilgarStandingRide(level, media, this);
    }

    private static RilgarTaxis get(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, RilgarTaxis::new);
    }

    @SubscribeEvent public static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && RilgarRaceCourse.LEVEL.equals(level.dimension())
                && level.tickRateManager().runsNormally()) get(level).tick();
    }

    @SubscribeEvent public static void mount(EntityMountEvent event) {
        if (event.getLevel().isClientSide) return;
        var rider = event.getEntityMounting();
        if (event.isMounting() && rider.getVehicle() instanceof RilgarTaxiEntity) {
            event.setCanceled(true);
        } else if (event.getEntityBeingMounted() instanceof RilgarTaxiEntity taxi) {
            if (event.isMounting() ? !taxi.accepts(rider) : rider.isAlive() && !taxi.allowsRelease()) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && origin(player) != null) {
            if (RilgarRaceCourse.LEVEL.equals(player.level().dimension()) && player.isAlive()) {
                var service = get(player.serverLevel());
                if (RilgarTaxiRecovery.standing(player.getPersistentData())) {
                    if (!service.restore(player, origin(player), null)) {
                        player.connection.disconnect(Component.literal(
                                "Your Rilgar taxi return requires a loaded, clear dock. Retry once one is available."));
                    }
                } else {
                    service.recover(player, origin(player));
                }
            } else {
                clearOrigin(player);
            }
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            RilgarTaxiPromptNetwork.clear(player);
            var service = LEVELS.get(player.serverLevel());
            if (service != null) service.depart(player, true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            RilgarTaxiPromptNetwork.clear(player);
            if (RilgarTaxiRecovery.standing(player.getPersistentData())) clearOrigin(player);
            var service = LEVELS.get(player.serverLevel());
            if (service != null) service.depart(player, false);
        }
    }

    @SubscribeEvent public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            RilgarTaxiPromptNetwork.clear(player);
            if (RilgarTaxiRecovery.standing(player.getPersistentData())) clearOrigin(player);
            var service = LEVELS.get(player.server.getLevel(event.getFrom()));
            if (service != null) service.depart(player, false);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void teleported(EntityTeleportEvent.TeleportCommand event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var service = LEVELS.get(player.serverLevel());
            if (service != null && origin(player) != null && player.getVehicle() instanceof RilgarTaxiEntity taxi
                    && service.restore(player, origin(player), taxi)) service.depart(player, false);
        }
    }

    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        for (var level : event.getServer().getAllLevels()) close(level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) close(level);
    }

    private static void close(ServerLevel level) {
        var service = LEVELS.remove(level);
        if (service == null) return;
        if (service.trip != null) service.depart(service.trip.rider, true);
        for (var player : List.copyOf(service.recoveries.keySet())) service.depart(player, true);
        if (service.standing != null) service.standing.close();
        service.waiting.values().forEach(RilgarTaxiEntity::discard);
        service.waiting.clear();
    }

    static void interact(ServerPlayer player, RilgarTaxiEntity taxi) {
        var service = LEVELS.get(player.serverLevel());
        if (service != null) service.request(player, taxi);
    }

    private void request(ServerPlayer rider, RilgarTaxiEntity taxi) {
        if (standing != null && standing.active()) {
            if (rider.canInteractWithEntity(taxi, 0)) tell(rider, "The Rilgar taxi is busy.");
            return;
        }
        if (trip != null && trip.started && taxi == trip.taxi && live(taxi)) {
            if (rider != trip.rider && rider.canInteractWithEntity(taxi, 0) && rider.hasLineOfSight(taxi)) {
                tell(rider, "The Rilgar taxi is busy.");
            }
            return;
        }
        var source = waiting.entrySet().stream().filter(entry -> entry.getValue() == taxi)
                .map(Map.Entry::getKey).findFirst().orElse(null);
        if (trip != null && taxi == trip.taxi && rider == trip.rider) return;
        if (source == null || !canBoard(rider, taxi, source)) return;
        if (trip != null) {
            tell(rider, "The Rilgar taxi is busy.");
            return;
        }
        trip = new Trip(rider, taxi, source);
        trip.tickets.set(TERMINALS);
        tell(rider, "Preparing taxi to the " + source.destination + "…");
    }

    private boolean canBoard(ServerPlayer rider, RilgarTaxiEntity taxi, Stop stop) {
        var pad = pads.get(stop);
        return pad != null && rider.serverLevel() == level && rider.isAlive() && !rider.isRemoved()
                && !rider.isSpectator() && !rider.isSleeping() && !rider.isFallFlying() && !rider.getAbilities().flying
                && !rider.isPassenger() && !rider.isVehicle() && !rider.isShiftKeyDown() && rider.onGround()
                && rider.connection != null && rider.connection.isAcceptingMessages()
                && origin(rider) == null && (taxi.position().equals(stop.dock)
                        || standing != null && taxi.standingFrame() != null && taxi.standingFrame().docked()) && live(taxi)
                && rider.position().distanceToSqr(pad) <= 1.65 * 1.65
                && Math.abs(rider.getY() - pad.y) <= .34
                && TaxiSpace.safeStand(level, rider, rider.position()) && TaxiSpace.canReach(level, rider, taxi);
    }

    private void tick() {
        for (var recovery : List.copyOf(recoveries.values())) tickRecovery(recovery);
        if (trip != null) {
            if (trip.started) travel(trip);
            else departWhenReady(trip);
        }
        if (standing != null) {
            standing.tick();
            if (standing.active()) return;
        }
        for (var stop : Stop.values()) {
            if (trip == null || !trip.started) refreshWaiting(stop);
        }
    }

    private void refreshWaiting(Stop stop) {
        var taxi = waiting.get(stop);
        var preview = RilgarParkedTaxiPreview.get(level);
        if (TaxiSpace.padPresent(level, pads.get(stop)) && level.isPositionEntityTicking(BlockPos.containing(stop.dock))) {
            if (taxi == null || !live(taxi)) {
                if (taxi != null) taxi.discard();
                waiting.remove(stop);
                var parked = RilgarTaxiEntity.create(level, stop.departure().pose(0));
                if (!level.addFreshEntity(parked)) return;
                waiting.put(stop, parked);
                taxi = parked;
            }
            if (preview != null) preview.enable(level, stop, taxi);
            if (standing != null) standing.park(stop, taxi);
        } else {
            if (preview != null && preview.occupied(taxi) || standing != null && standing.occupied(taxi)) return;
            if (standing != null && taxi != null) standing.unpark(taxi);
            if (taxi != null) taxi.discard();
            waiting.remove(stop);
        }
    }

    private void departWhenReady(Trip travel) {
        var rider = travel.rider;
        var source = travel.route.source;
        var taxi = travel.taxi;
        if (!canBoard(rider, taxi, source)) {
            finish(travel, null);
            return;
        }
        if (!TaxiSpace.ready(level, TERMINALS)) {
            if (++travel.waited >= LOAD_LIMIT) {
                finish(travel, "The other dock is unavailable. Try again.");
            }
            return;
        }
        var preview = RilgarParkedTaxiPreview.get(level);
        if (preview != null && (preview.occupied(taxi) || preview.occupied(waiting.get(source.other())))) {
            finish(travel, "The taxi deck is occupied. Try again when it's clear.");
            return;
        }
        if (standing != null && (standing.occupied(taxi) || standing.occupied(waiting.get(source.other())))) {
            finish(travel, "The taxi deck is occupied. Try again when it's clear.");
            return;
        }
        var from = travel.route.pose(0);
        var to = travel.route.pose(travel.route.length);
        var arrival = pads.get(source.other());
        if (arrival == null || !TaxiSpace.safeStand(level, rider, arrival)
                || !TaxiSpace.clearStep(level, taxi, rider, from, from)
                || !TaxiSpace.clearStep(level, taxi, rider, to, to)) {
            finish(travel, "A taxi dock is blocked. Try again when it clears.");
            return;
        }
        // Arm saved recovery before attaching; a dimension save can never resume an old flight.
        remember(rider, source);
        if (!taxi.board(rider)) {
            clearOrigin(rider);
            finish(travel, "The taxi cannot board you right now.");
            return;
        }
        travel.started = true;
        travel.waited = 0;
        if (standing != null) {
            standing.unpark(taxi);
            var other = waiting.get(source.other());
            if (other != null) standing.unpark(other);
            taxi.apply(from);
        }
        taxi.parkedDeck(null);
        taxi.travelling(true);
        waiting.remove(source);
        var counter = waiting.remove(source.other());
        if (counter != null) counter.discard();
        tell(rider, "Taxi to the " + source.destination + ". Sneak to cancel safely.");
    }

    private void travel(Trip travel) {
        var rider = travel.rider;
        var taxi = travel.taxi;
        if (rider.serverLevel() != level || !rider.isAlive() || rider.isRemoved()) {
            depart(rider, false);
            return;
        }
        if (rider.getVehicle() != taxi || !live(taxi)) {
            finish(travel, null);
            recover(rider, travel.route.source);
            return;
        }
        final TaxiRoute route = travel.route;
        if (!rider.isShiftKeyDown()) travel.cancelArmed = true;
        if (travel.cancelArmed && rider.isShiftKeyDown() || rider.isSpectator()
                || !rider.connection.isAcceptingMessages()) travel.returning = true;
        if (travel.returning) {
            travel.tickets.set(rideChunks(taxi.position(), taxi.position()));
            taxi.travelling(false);
            if (restore(rider, route.source, taxi)) finish(travel, "Taxi ride ended safely.");
            else if (++travel.waited % 40 == 1) tell(rider, "Both taxi exits are blocked. Remain aboard.");
            return;
        }
        if (travel.distance >= route.length) {
            if (stand(rider, taxi, pads.get(route.source.other()))) {
                taxi.travelling(false);
                waiting.put(route.source.other(), taxi);
                finish(travel, "Arrived at the " + route.source.destination + ".");
            } else {
                delayed(travel);
            }
            return;
        }
        double next = route.advance(travel.distance);
        TaxiRoute.Pose target = route.pose(next);
        travel.tickets.set(rideChunks(taxi.position(), route.pose(Math.min(route.length, next + 4)).pivot()));
        if (!level.isPositionEntityTicking(BlockPos.containing(target.pivot())) || !stepClear(travel, next)) {
            delayed(travel);
            return;
        }
        travel.distance = next;
        travel.waited = 0;
        taxi.travelling(true);
        taxi.apply(target);
    }

    private boolean stepClear(Trip travel, double next) {
        var from = travel.route.pose(travel.distance);
        for (int step = 1; step <= TaxiRoute.SWEEP_STEPS; step++) {
            var to = travel.route.pose(TaxiRoute.sweepDistance(travel.distance, next, step));
            if (!TaxiSpace.clearStep(level, travel.taxi, travel.rider, from, to)) return false;
            from = to;
        }
        return true;
    }

    private void delayed(Trip travel) {
        travel.taxi.travelling(false);
        if (++travel.waited == 12) tell(travel.rider, "Taxi waiting for a clear route or exit.");
        if (travel.waited >= OBSTRUCTION_LIMIT) travel.returning = true;
    }

    private boolean live(RilgarTaxiEntity taxi) {
        return !taxi.isRemoved() && level.getEntity(taxi.getUUID()) == taxi;
    }

    boolean standingAvailable() { return trip == null; }

    @Nullable Vec3 shore(Stop stop) { return pads.get(stop); }

    void standingArrived(Stop stop, RilgarTaxiEntity taxi) {
        waiting.values().removeIf(previous -> previous == taxi || !live(previous));
        waiting.put(stop, taxi);
    }

    private void finish(Trip travel, String message) {
        if (trip != travel) return;
        trip = null;
        travel.tickets.close();
        if (travel.started && !waiting.containsValue(travel.taxi) && !travel.taxi.isVehicle()) travel.taxi.discard();
        if (message != null) tell(travel.rider, message);
    }

    private boolean stand(ServerPlayer player, RilgarTaxiEntity taxi, @Nullable Vec3 feet) {
        if (feet == null) return false;
        var box = TaxiSpace.standing(player, feet);
        if (!TaxiSpace.safeStand(level, player, feet)) return false;
        try (var reservation = ArrivalOccupancy.reserve(level, player, box)) {
            if (reservation == null || taxi != null && !taxi.release(player, feet)) return false;
            if (player.connection.isAcceptingMessages()) player.teleportTo(feet.x, feet.y, feet.z);
            else player.setPos(feet);
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            player.setOnGround(true);
            clearOrigin(player);
            return true;
        }
    }

    private boolean restore(ServerPlayer player, Stop origin, RilgarTaxiEntity taxi) {
        // Only use nearby stands at the same authored surface, never arbitrary terrain below an airborne car.
        for (var stop : List.of(origin, origin.other())) {
            if (stand(player, taxi, pads.get(stop))) return true;
            for (var offset : List.of(new Vec3(1, 0, 0), new Vec3(-1, 0, 0),
                    new Vec3(0, 0, 1), new Vec3(0, 0, -1))) {
                if (stand(player, taxi, TaxiSpace.fitPad(level, stop.pad.add(offset)))) return true;
            }
        }
        return false;
    }

    private void depart(ServerPlayer rider, boolean preserve) {
        if (trip != null && trip.rider == rider) {
            var travel = trip;
            if (travel.started) endRide(rider, travel.taxi, travel.route.source, preserve);
            finish(travel, null);
        }
        var recovery = recoveries.remove(rider);
        if (recovery != null) {
            endRide(rider, recovery.seat, recovery.origin, preserve);
            recovery.tickets.close();
            recovery.seat.discard();
        }
    }

    private void endRide(ServerPlayer rider, RilgarTaxiEntity taxi, Stop source, boolean preserve) {
        if (preserve && rider.isAlive() && rider.serverLevel() == level && restore(rider, source, taxi)) return;
        taxi.release(rider, rider.position());
        if (!preserve) clearOrigin(rider);
    }

    private void recover(ServerPlayer rider, Stop origin) {
        if (recoveries.containsKey(rider) || restore(rider, origin, null)) return;
        // There is no persisted moving entity. Hold on a temporary seat while the fixed return pads load.
        var pivot = rider.position().add(0, -TaxiSpace.SEAT_HEIGHT, 0);
        var seat = recoverySeat(rider, pivot);
        if (seat == null) seat = recoverySeat(rider, pivot.add(0, 3, 0));
        if (seat == null) {
            rider.connection.disconnect(Component.literal("Your Rilgar taxi return cannot be restored safely. "
                    + "Retry once the dock is available."));
            return;
        }
        var recovery = new Recovery(rider, origin, seat);
        var chunks = new HashSet<>(TERMINALS);
        chunks.addAll(NovalisTerrainSupport.requiredChunks(AABB.ofSize(seat.position(), 2, 4, 2)));
        recovery.tickets.set(chunks);
        recoveries.put(rider, recovery);
    }

    private RilgarTaxiEntity recoverySeat(ServerPlayer rider, Vec3 pivot) {
        var box = TaxiSpace.standing(rider, TaxiSpace.seat(pivot));
        var chunks = NovalisTerrainSupport.requiredChunks(box);
        if (chunks.isEmpty() || !level.getWorldBorder().isWithinBounds(box)
                || box.minY <= level.getMinBuildHeight() || box.maxY >= level.getMaxBuildHeight()) return null;
        for (var chunk : chunks) level.getChunk(chunk.x, chunk.z);
        var seat = RilgarTaxiEntity.create(level, new TaxiRoute.Pose(pivot, rider.getYRot()));
        seat.setInvisible(true);
        // Saved entity storage may not have loaded yet. The hold does not cross chunks and remains
        // unavailable for disembark until the full pad and its occupants have been checked.
        var mesh = RilgarTerrain.mesh(level);
        if (!level.noBlockCollision(seat, box) || (mesh != null && mesh.overlaps(box))
                || !level.addFreshEntity(seat)) return null;
        if (seat.board(rider)) return seat;
        seat.discard();
        return null;
    }

    private void tickRecovery(Recovery recovery) {
        var rider = recovery.rider;
        if (!rider.isAlive() || rider.isRemoved() || rider.serverLevel() != level) {
            depart(rider, false);
        } else if (restore(rider, recovery.origin, recovery.seat)) {
            recoveries.remove(rider);
            recovery.tickets.close();
            recovery.seat.discard();
            tell(rider, "Returned safely to a Rilgar taxi dock.");
        } else if (rider.connection.isAcceptingMessages() && (++recovery.waited >= LOAD_LIMIT
                || !live(recovery.seat) || rider.getVehicle() != recovery.seat)) {
            // Logout releases the hold and tickets. Keep the saved recovery marker for a retry.
            rider.connection.disconnect(Component.literal("The Rilgar taxi docks are blocked. Retry once a dock is clear."));
        }
    }

    private static void tell(ServerPlayer rider, String message) {
        rider.displayClientMessage(Component.literal(message), true);
    }

    private static void remember(ServerPlayer rider, Stop source) {
        RilgarTaxiRecovery.remember(rider.getPersistentData(), source == Stop.LANDING ? 2 : 4, false);
    }

    private static Stop origin(ServerPlayer rider) {
        return RilgarTaxiRecovery.origin(rider.getPersistentData());
    }

    private static void clearOrigin(ServerPlayer rider) { RilgarTaxiRecovery.clear(rider.getPersistentData()); }

    private static Set<ChunkPos> terminalChunks() {
        var chunks = new HashSet<ChunkPos>();
        for (var stop : Stop.values()) {
            chunks.addAll(NovalisTerrainSupport.requiredChunks(AABB.ofSize(stop.pad, 5, 5, 5)));
            chunks.addAll(NovalisTerrainSupport.requiredChunks(AABB.ofSize(stop.dock, 6, 5, 6)));
        }
        return Set.copyOf(chunks);
    }

    private static Set<ChunkPos> rideChunks(Vec3 current, Vec3 ahead) {
        var chunks = new HashSet<>(TERMINALS);
        chunks.addAll(NovalisTerrainSupport.requiredChunks(
                new AABB(current, ahead).inflate(3, 2, 3)));
        return chunks;
    }

    private final class Tickets implements AutoCloseable {
        private final UUID token = UUID.randomUUID();
        private Set<ChunkPos> held = Set.of();

        void set(Set<ChunkPos> next) {
            for (var chunk : next) {
                if (!held.contains(chunk)) level.getChunkSource().addRegionTicket(TICKET, chunk, ENTITY_TICKING, token);
            }
            for (var chunk : held) {
                if (!next.contains(chunk)) level.getChunkSource().removeRegionTicket(TICKET, chunk, ENTITY_TICKING, token);
            }
            held = next;
        }

        @Override public void close() { set(Set.of()); }
    }

    private final class Trip {
        final ServerPlayer rider;
        final RilgarTaxiEntity taxi;
        final TaxiRoute route;
        final Tickets tickets = new Tickets();
        boolean started;
        boolean cancelArmed;
        boolean returning;
        int waited;
        double distance;

        Trip(ServerPlayer rider, RilgarTaxiEntity taxi, Stop source) {
            this.rider = rider;
            this.taxi = taxi;
            route = source.departure();
        }
    }

    private final class Recovery {
        final ServerPlayer rider;
        final Stop origin;
        final RilgarTaxiEntity seat;
        final Tickets tickets = new Tickets();
        int waited;

        Recovery(ServerPlayer rider, Stop origin, RilgarTaxiEntity seat) {
            this.rider = rider;
            this.origin = origin;
            this.seat = seat;
        }
    }
}
