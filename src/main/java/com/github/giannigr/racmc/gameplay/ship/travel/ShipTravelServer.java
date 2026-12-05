package com.github.giannigr.racmc.gameplay.ship.travel;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCity;
import com.github.giannigr.racmc.gameplay.ship.Rac1TravelShip;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelOffer.Phase;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelOffer.Tick;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** Server-thread state for parked departures. Offers and cinematic progress are never saved. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class ShipTravelServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ARRIVAL_PREPARE_TICKS = 90;
    private static final Map<MinecraftServer, ShipTravelServer> SERVERS = new IdentityHashMap<>();

    private static final class Session {
        final Connection connection;
        UUID lastRequest;
        UUID lastOffer;
        long lastProbe = Long.MIN_VALUE;
        Trip trip;

        Session(Connection connection) { this.connection = connection; }
    }

    private record Trip(ShipTravelOffer offer, Rac1TravelShip ship, Rac1TravelShip.RoutePose pose, Vec3 berth,
                        @Nullable NovalisRoomVisit.ArrivalLease arrival, long prepareUntil) {
        ResourceLocation route() { return offer.request.route(); }
        boolean usesAsyncArrival() { return ShipTravelNetwork.usesAsyncArrival(route()); }
    }

    private final Map<ServerPlayer, Session> sessions = new IdentityHashMap<>();
    private final MinecraftServer server;

    private ShipTravelServer(MinecraftServer server) {
        this.server = server;
    }

    static void handle(ServerPlayer pilot, Connection connection, Probe packet) {
        if (canReceive(pilot, connection)) service(pilot.server).probe(pilot, connection, packet);
    }

    static void handle(ServerPlayer pilot, Connection connection, BlastOff packet) {
        if (canReceive(pilot, connection)) service(pilot.server).blastOff(pilot, connection, packet);
    }

    static void handle(ServerPlayer pilot, Connection connection, Presentation packet) {
        if (canReceive(pilot, connection)) service(pilot.server).presentation(pilot, connection, packet);
    }

    private void probe(ServerPlayer pilot, Connection connection, Probe packet) {
        if (!ShipTravelNetwork.supportsRoute(packet.route())) {
            reject(pilot, connection, packet, Failure.UNSUPPORTED_ROUTE);
            return;
        }
        if (ShipTravelNetwork.NO_OFFER.equals(packet.requestId())) {
            reject(pilot, connection, packet, Failure.STALE);
            return;
        }
        Session session = sessions.get(pilot);
        if (session == null || session.connection != connection) {
            if (session != null) drop(session);
            session = new Session(connection);
            sessions.put(pilot, session);
        }
        if (packet.requestId().equals(session.lastRequest)) return;
        long now = now();
        if (session.lastProbe == now || (session.trip != null && session.trip.offer.phase() != Phase.OFFERED)) {
            reject(pilot, connection, packet, Failure.BUSY);
            return;
        }
        session.lastRequest = packet.requestId();
        session.lastOffer = null;
        session.lastProbe = now;
        drop(session);
        if (!(pilot.getVehicle() instanceof Rac1TravelShip ship) || !matchesPilot(pilot, ship, packet.seat())) {
            reject(pilot, connection, packet, Failure.INVALID_PILOT);
            return;
        }
        var pose = ship.routePose(pilot);
        if (pose == null) {
            reject(pilot, connection, packet, Failure.NOT_PARKED);
            return;
        }
        Vec3 berth = ship.findRouteBerth(pilot, candidate -> NovalisRoomVisit.checkShipBerth(pilot, packet.route(), candidate));
        if (berth == null) {
            reject(pilot, connection, packet, Failure.UNSAFE_BERTH);
            return;
        }
        var offer = new ShipTravelOffer(packet);
        var trip = new Trip(offer, ship, pose, berth, NovalisRoomVisit.reserveShipArrival(pilot, packet.route(), offer.id),
                now + ARRIVAL_PREPARE_TICKS);
        session.lastOffer = trip.offer.id;
        session.trip = trip;
        if (trip.usesAsyncArrival()) {
            pollArrival(pilot, session, trip, now);
            return;
        }
        boolean prepared;
        try {
            // Chunk preparation may pump server tasks; the PREPARING offer reserves this generation.
            prepared = trip.arrival != null && trip.arrival.prepare();
        } catch (RuntimeException failure) {
            LOGGER.warn("Failed to prepare the Novalis ship arrival", failure);
            prepared = false;
        }
        if (!isCurrent(pilot, session, trip)) return;
        publishArrival(pilot, session, trip, prepared);
    }

    private void pollArrival(ServerPlayer pilot, Session session, Trip trip, long now) {
        Failure failure = sourceFailure(pilot, session, trip);
        if (failure != Failure.NONE) {
            denyPreparation(pilot, session, trip, failure);
        } else if (trip.arrival == null || now >= trip.prepareUntil) {
            denyPreparation(pilot, session, trip, Failure.ROOM_UNAVAILABLE);
        } else if (trip.arrival.ready()) {
            publishArrival(pilot, session, trip, true);
        }
    }

    private void publishArrival(ServerPlayer pilot, Session session, Trip trip, boolean prepared) {
        Failure failure = sourceFailure(pilot, session, trip);
        if (failure == Failure.NONE) failure = prepared ? checkEnds(pilot, trip) : Failure.ROOM_UNAVAILABLE;
        if (failure != Failure.NONE) {
            denyPreparation(pilot, session, trip, failure);
            return;
        }
        long availableAt = now();
        trip.offer.publish(availableAt);
        status(pilot, session, trip, Stage.AVAILABLE, Failure.NONE, availableAt);
    }

    private void denyPreparation(ServerPlayer pilot, Session session, Trip trip, Failure failure) {
        drop(session);
        reject(pilot, session.connection, trip.offer.request, failure);
    }

    private void blastOff(ServerPlayer pilot, Connection connection, BlastOff packet) {
        Session session = sessions.get(pilot);
        Trip trip = session == null ? null : session.trip;
        if (trip == null && session != null && session.connection == connection
                && packet.requestId().equals(session.lastRequest) && packet.offerId().equals(session.lastOffer)) return;
        if (session == null || session.connection != connection || trip == null
                || !trip.offer.matches(packet.seat(), packet.route(), packet.requestId(), packet.offerId())) {
            send(pilot, connection, new Status(packet.seat(), packet.route(), packet.requestId(), packet.offerId(),
                    Stage.DENIED, ShipTravelNetwork.supportsRoute(packet.route())
                            ? Failure.STALE : Failure.UNSUPPORTED_ROUTE, now()));
            return;
        }
        if (trip.offer.phase() != Phase.OFFERED) return;
        long now = now();
        Failure failure = trip.offer.onTick(now) == Tick.EXPIRE ? Failure.EXPIRED : sourceFailure(pilot, session, trip);
        if (failure == Failure.NONE) failure = checkEnds(pilot, trip);
        if (failure != Failure.NONE) {
            finish(pilot, session, trip, Stage.DENIED, failure);
        } else if (trip.offer.accept(now)) {
            status(pilot, session, trip, Stage.ACCEPTED, Failure.NONE, now);
        }
    }

    private void presentation(ServerPlayer pilot, Connection connection, Presentation packet) {
        Session session = sessions.get(pilot);
        if (session == null || session.connection != connection || session.trip == null) return;
        Trip trip = session.trip;
        if (!packet.complete() && trip.usesAsyncArrival() && ShipTravelNetwork.NO_OFFER.equals(packet.offerId())
                && (trip.offer.phase() == Phase.PREPARING || trip.offer.phase() == Phase.OFFERED)
                && trip.offer.matchesRequest(packet.seat(), packet.route(), packet.requestId())) {
            // The client may abandon a probe before the AVAILABLE reply reaches it.
            drop(session);
            return;
        }
        if (!trip.offer.matches(packet.seat(), packet.route(), packet.requestId(), packet.offerId())) return;
        if (packet.complete()) {
            trip.offer.completePresentation();
        } else if (trip.offer.phase() == Phase.ACCEPTED) {
            finish(pilot, session, trip, Stage.CANCELLED, Failure.CLIENT_ABORT);
        } else if (trip.offer.phase() == Phase.OFFERED) {
            finish(pilot, session, trip, Stage.DENIED, Failure.CLIENT_ABORT);
        }
    }

    private void tick() {
        for (ServerPlayer pilot : new ArrayList<>(sessions.keySet())) {
            Session session = sessions.get(pilot);
            if (session == null) continue;
            if (!canReceive(pilot, session.connection)) {
                sessions.remove(pilot);
                drop(session);
                continue;
            }
            Trip trip = session.trip;
            if (trip == null || trip.offer.phase() == Phase.COMMITTING) continue;
            long now = now();
            if (trip.offer.phase() == Phase.PREPARING) {
                if (trip.usesAsyncArrival()) pollArrival(pilot, session, trip, now);
                continue;
            }
            Tick tick = trip.offer.onTick(now);
            Failure failure = tick == Tick.EXPIRE ? Failure.EXPIRED : sourceFailure(pilot, session, trip);
            if (failure != Failure.NONE) {
                Stage stage = trip.offer.phase() == Phase.OFFERED ? Stage.DENIED : Stage.CANCELLED;
                finish(pilot, session, trip, stage, failure);
            } else if (tick == Tick.COMMIT) {
                commit(pilot, session, trip, now);
            }
        }
    }

    private void commit(ServerPlayer pilot, Session session, Trip trip, long now) {
        if (!trip.offer.beginCommit(now)) return;
        Failure failure = checkEnds(pilot, trip);
        if (failure != Failure.NONE) {
            finish(pilot, session, trip, Stage.CANCELLED, failure);
            return;
        }
        var result = NovalisRoomVisit.enterFromShip(pilot, trip.route(), trip.ship, trip.berth, trip.pose.yaw(),
                () -> finalSource(pilot, session, trip));
        if (!isCurrent(pilot, session, trip)) return;
        if (result == NovalisRoomVisit.Result.OK) {
            finish(pilot, session, trip, Stage.ARRIVED, Failure.NONE);
            if (ShipTravelNetwork.RILGAR.equals(trip.route())) {
                var exit = BlockPos.containing(RilgarCity.LANDING);
                pilot.displayClientMessage(Component.translatable("command.racmc.rilgar.ship.arrived",
                        exit.getX(), exit.getY(), exit.getZ()), false);
            }
        } else {
            finish(pilot, session, trip, Stage.CANCELLED, failureFor(result));
        }
    }

    private NovalisRoomVisit.Result finalSource(ServerPlayer pilot, Session session, Trip trip) {
        if (!isCurrent(pilot, session, trip) || sourceFailure(pilot, session, trip) != Failure.NONE) {
            return NovalisRoomVisit.Result.ENTRY_DENIED;
        }
        return safeBerth(pilot, trip) ? NovalisRoomVisit.Result.OK : NovalisRoomVisit.Result.UNSAFE_ORIGIN;
    }

    private boolean isCurrent(ServerPlayer pilot, Session session, Trip trip) {
        return sessions.get(pilot) == session && session.trip == trip;
    }

    private static Failure sourceFailure(ServerPlayer pilot, Session session, Trip trip) {
        if (!canReceive(pilot, session.connection) || !matchesPilot(pilot, trip.ship, trip.offer.request.seat())) {
            return Failure.INVALID_PILOT;
        }
        var current = trip.ship.routePose(pilot);
        if (current == null) return Failure.NOT_PARKED;
        return trip.pose.equals(current) ? Failure.NONE : Failure.STALE;
    }

    private static boolean matchesPilot(ServerPlayer pilot, Rac1TravelShip ship, Seat seat) {
        return seat.shipId() == ship.getId() && seat.shipUuid().equals(ship.getUUID())
                && seat.seatSession() != 0 && seat.seatSession() == ship.seatSession() && ship.isRoutePilot(pilot);
    }

    private static boolean safeBerth(ServerPlayer pilot, Trip trip) {
        return trip.ship.isRouteBerth(pilot, trip.berth) && NovalisRoomVisit.checkShipBerth(pilot, trip.route(), trip.berth);
    }

    private static Failure checkEnds(ServerPlayer pilot, Trip trip) {
        if (!safeBerth(pilot, trip)) return Failure.UNSAFE_BERTH;
        return failureFor(NovalisRoomVisit.checkShipArrival(pilot, trip.route()));
    }

    private static Failure failureFor(NovalisRoomVisit.Result result) {
        return switch (result) {
            case OK -> Failure.NONE;
            case ENTRY_DENIED -> Failure.STALE;
            case UNSAFE_ORIGIN -> Failure.UNSAFE_BERTH;
            case ROOM_UNAVAILABLE -> Failure.ROOM_UNAVAILABLE;
            case BLOCKED_LANDING -> Failure.ARRIVAL_BLOCKED;
            case BUSY -> Failure.BUSY;
            default -> Failure.TRANSFER_DENIED;
        };
    }

    private void drop(Session session) {
        Trip trip = session.trip;
        if (trip != null) {
            session.trip = null;
            trip.offer.close();
            if (trip.arrival != null) trip.arrival.close();
        }
    }

    private void finish(ServerPlayer pilot, Session session, Trip trip, Stage stage, Failure failure) {
        drop(session);
        status(pilot, session, trip, stage, failure, now());
    }

    private static void status(ServerPlayer pilot, Session session, Trip trip, Stage stage, Failure failure, long now) {
        var request = trip.offer.request;
        send(pilot, session.connection,
                new Status(request.seat(), request.route(), request.requestId(), trip.offer.id, stage, failure, now));
    }

    private void reject(ServerPlayer pilot, Connection connection, Probe packet, Failure failure) {
        send(pilot, connection, new Status(packet.seat(), packet.route(), packet.requestId(), ShipTravelNetwork.NO_OFFER,
                Stage.DENIED, failure, now()));
    }

    private static void send(ServerPlayer pilot, Connection connection, Status status) {
        if (!canReceive(pilot, connection)) return;
        try {
            PacketDistributor.sendToPlayer(pilot, status);
        } catch (RuntimeException failure) {
            LOGGER.warn("Could not send ship travel status {}", status.stage(), failure);
        }
    }

    private static boolean canReceive(ServerPlayer pilot, Connection connection) {
        return pilot.server.isSameThread() && pilot.connection != null && pilot.connection.getConnection() == connection
                && pilot.connection.isAcceptingMessages() && pilot.connection.hasChannel(Status.TYPE)
                && pilot.server.getPlayerList().getPlayer(pilot.getUUID()) == pilot;
    }

    private long now() { return server.overworld().getGameTime(); }

    private static synchronized ShipTravelServer service(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, ShipTravelServer::new);
    }

    private static synchronized ShipTravelServer existing(MinecraftServer server) {
        return SERVERS.get(server);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var service = existing(event.getServer());
        if (service != null) service.tick();
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer pilot)) return;
        var service = existing(pilot.server);
        if (service == null) return;
        Session session = service.sessions.remove(pilot);
        if (session != null) service.drop(session);
    }

    @SubscribeEvent
    public static synchronized void stopping(ServerStoppingEvent event) {
        var service = SERVERS.remove(event.getServer());
        if (service != null) service.sessions.values().forEach(service::drop);
    }
}
