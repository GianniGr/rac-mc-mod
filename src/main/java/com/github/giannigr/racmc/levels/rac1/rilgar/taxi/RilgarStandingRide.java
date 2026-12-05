package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleSweep;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarLiquid;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiRideNetwork.Ack;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiRideNetwork.Update;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Accepted;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Carry;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Phase;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Status;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRiders;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** Local standing-ride owner: admission, dock readiness, and exact rider/cab receipts. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarStandingRide implements RilgarStandingLink.Geometry, AutoCloseable {
    static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("racmc.rilgarStandingTaxiPreview", "true"));
    private static final AtomicLong NEXT_WATCH = new AtomicLong();
    private static final Map<ServerLevel, RilgarStandingRide> SERVER = new IdentityHashMap<>();
    private static final Map<Level, ClientRide> CLIENT = new IdentityHashMap<>();
    private static final double EDGE_SAMPLE = .10;

    private static final class Watch {
        final Scope scope;
        final Entity cab;
        final long incarnation;
        final int teleport;
        final ServerGamePacketListenerImpl connection;
        long revision = -1;
        long refresh;
        @Nullable Update pending;
        boolean rejected;
        boolean retired;

        Watch(Scope scope, Entity cab, long incarnation, int teleport, ServerGamePacketListenerImpl connection) {
            this.scope = scope;
            this.cab = cab;
            this.incarnation = incarnation;
            this.teleport = teleport;
            this.connection = connection;
        }
    }

    private static final class ClientRide {
        final RilgarTaxiCollision collision;
        @Nullable Player player;
        @Nullable Update applied;

        ClientRide(RilgarTaxiCollision collision) { this.collision = collision; }
    }

    private final ServerLevel level;
    private final RilgarTaxis service;
    private final RilgarTaxiCollision collision;
    private final RilgarStandingLink link;
    private final com.github.giannigr.racmc.gameplay.taxi.TaxiRoute route;
    private final Map<ServerPlayer, Watch> watches = new IdentityHashMap<>();

    RilgarStandingRide(ServerLevel level, RilgarTaxiMedia media, RilgarTaxis service) {
        this.level = level;
        this.service = service;
        collision = media.collision(level);
        route = media.fittedRoute(collision);
        link = new RilgarStandingLink(level, route, this, collision);
        SERVER.put(level, this);
    }

    static void attachClient(Level level, RilgarTaxiMedia media) {
        CLIENT.computeIfAbsent(level, key -> new ClientRide(media.collision(key)));
    }

    static @Nullable RilgarTaxiCollision clientCollision(Level level) {
        var client = CLIENT.get(level);
        return client == null ? null : client.collision;
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            var client = CLIENT.remove(level);
            if (client != null) client.collision.close();
        }
    }

    boolean active() { return link.active(); }

    void tick() {
        watches.entrySet().removeIf(entry -> entry.getKey().isRemoved() || entry.getKey().serverLevel() != level
                || entry.getKey().connection != entry.getValue().connection
                || !entry.getKey().connection.isAcceptingMessages());
        for (var entry : watches.entrySet()) {
            var player = entry.getKey();
            var watch = entry.getValue();
            if (watch.rejected && watch.pending != null && watch.pending.sequence() != 0
                    && ((PlatformMovement) player.connection).correctPlatformStep(watch.scope, watch.pending.sequence())) {
                watch.pending = null;
            }
        }
        link.tick();
        // A no-save cab cannot be the recovery point. Keep the dock until the player reaches real shore.
        if (!link.active()) {
            for (var player : level.players()) {
                if (player.onGround() && RilgarTaxiRecovery.standing(player.getPersistentData())
                        && TaxiSpace.safeStand(level, player, player.position())) {
                    RilgarTaxiRecovery.clear(player.getPersistentData());
                }
            }
        }
    }

    void park(TaxiRoute.Stop stop, RilgarTaxiEntity taxi) {
        if (taxi.standingFrame() != null || taxi.isVehicle() || !available()) return;
        var target = dockFor(stop);
        var pose = target.pose();
        var still = Motion.stationary(pose);
        if (collision.bakedClearance(still) != Status.READY) return;
        var supported = level.players().stream().filter(player -> TaxiRiders.occupant(player)
                && collision.supports(pose, player.getBoundingBox())).toList();
        if (hull(taxi, null, still, supported) != Status.READY) return;
        taxi.apply(new TaxiRoute.Pose(pose.pivot(), pose.yaw()));
        link.park(target, taxi);
    }

    boolean occupied(@Nullable RilgarTaxiEntity taxi) {
        var frame = taxi == null ? null : taxi.standingFrame();
        if (frame == null) return false;
        var geometry = collision.hull().pose(frame.pose());
        var area = geometry.bounds().inflate(.01);
        return !level.getEntities(taxi, area, actor -> TaxiRiders.occupant(actor)
                && (geometry.supports(actor.getBoundingBox()) || geometry.solid().overlaps(actor.getBoundingBox()))).isEmpty()
                || level.players().stream().anyMatch(player -> area.intersects(player.getBoundingBox())
                        && TaxiRiders.occupant(player) && geometry.supports(player.getBoundingBox()));
    }

    void unpark(RilgarTaxiEntity taxi) { link.unpark(taxi); }

    private Stop dockFor(TaxiRoute.Stop stop) {
        return stop == TaxiRoute.Stop.LANDING ? route.outbound().source() : route.inbound().source();
    }

    private static TaxiRoute.Stop seatedStop(Stop stop) {
        return stop.id() == 2 ? TaxiRoute.Stop.LANDING : TaxiRoute.Stop.PLAZA;
    }

    @Override public boolean available() { return service.standingAvailable(); }

    @Override public Status dock(Stop stop, List<ServerPlayer> riders) {
        var feet = service.shore(seatedStop(stop));
        if (feet == null || !TaxiSpace.padPresent(level, feet)) return Status.UNAVAILABLE;
        for (var rider : riders) {
            if (!TaxiSpace.safeStand(level, rider, feet)) return Status.BLOCKED;
        }
        return Status.READY;
    }

    @Override public Status hull(Entity cab, @Nullable Entity counterpart, Motion motion, List<ServerPlayer> riders) {
        for (var segment : motion.segments()) {
            var hull = collision.hull();
            var envelope = hull.sweptEnvelope(segment);
            var ready = TaxiRiders.readiness(level, envelope);
            if (ready != Status.READY) return ready;
            if (RilgarLiquid.depth(level, envelope) > 0) return Status.BLOCKED;
            for (var shape : level.getBlockCollisions(cab, envelope)) {
                if (shape.toAabbs().stream().anyMatch(envelope::intersects)) return Status.BLOCKED;
            }
            if (BlockPos.betweenClosedStream(envelope.deflate(1e-7))
                    .anyMatch(pos -> !level.getFluidState(pos).isEmpty())) return Status.BLOCKED;
            if (!level.getEntities(cab, envelope, actor -> actor != counterpart && TaxiRiders.occupant(actor)
                    && !riders.contains(actor) && hull.hitsActor(segment, actor.getBoundingBox())).isEmpty()
                    || level.players().stream().anyMatch(player -> TaxiRiders.occupant(player) && !riders.contains(player)
                            && player.getBoundingBox().intersects(envelope)
                            && hull.hitsActor(segment, player.getBoundingBox()))) return Status.BLOCKED;
            for (var surface : MovingTriangleViews.candidates(level, envelope)) {
                if (ownSurface(surface, cab) || ownSurface(surface, counterpart)) continue;
                if (surface.mesh() == null) return Status.UNAVAILABLE;
                if (hull.sweep(new TriangleSweep(surface.mesh()), segment) != null) return Status.BLOCKED;
            }
        }
        return Status.READY;
    }

    private static boolean ownSurface(MovingTriangleViews.Surface surface, @Nullable Entity entity) {
        return entity instanceof RilgarTaxiEntity taxi && taxi.standingFrame() != null
                && surface.identity().placement() == taxi.standingFrame().placement()
                && surface.identity().generation() == taxi.standingFrame().incarnation();
    }

    @Override public Status rider(Motion motion, ServerPlayer player, AABB body) {
        var startPose = motion.from();
        for (var segment : motion.segments()) {
            var start = startPose.carryTo(segment.from(), player.position());
            var end = startPose.carryTo(segment.to(), player.position());
            var delta = end.subtract(start);
            var startBox = body.move(start.subtract(player.position()));
            double radius = start.subtract(segment.from().pivot()).horizontalDistance();
            double sine = Math.sin(Math.toRadians(segment.signedTurn()) / 4);
            var swept = startBox.inflate(2 * radius * sine * sine, 0, 2 * radius * sine * sine);
            var area = swept.expandTowards(delta);
            if (RilgarLiquid.depth(level, area) > 0) return Status.BLOCKED;
            for (var surface : MovingTriangleViews.candidates(level, area)) {
                // The exact cab is handled by the taxi controller's posed deck checks.
                if (surface.identity().placement() == RilgarTaxiCollision.WATERFRONT_CAB
                        || surface.identity().placement() == RilgarTaxiCollision.PLAZA_CAB) continue;
                if (surface.mesh() == null) return Status.UNAVAILABLE;
                if (!NovalisMeshContacts.clearSweep(surface.mesh(), swept, delta)) return Status.BLOCKED;
            }
        }
        return Status.READY;
    }

    @Override public void publish(Entity cab, int placement, long incarnation, Accepted accepted) {
        ((RilgarTaxiEntity) cab).publishStanding(new RilgarCabFrame(placement, incarnation, accepted.revision(),
                accepted.pose(), accepted.phase() == Phase.DOCKED));
    }

    @Override public void withdraw(Entity cab) {
        ((RilgarTaxiEntity) cab).retireStanding();
        for (var watch : watches.values()) {
            if (watch.cab == cab) watch.retired = true;
        }
    }

    @Override public void arrived(Entity cab, Stop stop) { service.standingArrived(seatedStop(stop), (RilgarTaxiEntity) cab); }

    @Override public void observe(ServerPlayer player, Entity cab, Accepted accepted) {
        if (!RilgarTaxiRideNetwork.available(player) || !(player.connection instanceof PlatformMovement movement)) return;
        var frame = ((RilgarTaxiEntity) cab).standingFrame();
        if (frame == null || frame.revision() != accepted.revision() || !frame.pose().equals(accepted.pose())) return;
        var watch = watches.get(player);
        long now = level.getGameTime();
        if (watch != null && !watch.retired && watch.cab == cab && watch.incarnation == frame.incarnation()
                && watch.connection == player.connection && watch.teleport == movement.platformTeleportId() && !watch.rejected) {
            if (watch.revision == frame.revision()) return;
            if (watch.pending != null) {
                if (watch.pending.sequence() != 0 || now < watch.refresh) return;
                if (watch.revision >= 0) {
                    // Retry a frame-only advance on the same watch, just as a carry keeps its watch.
                    watch.refresh = now + 20;
                    PacketDistributor.sendToPlayer(player, watch.pending);
                    return;
                }
            }
        }
        if (!movement.canCarryOnPlatform() || movement.hasPendingPlatformCarry()) return;
        var scope = new Scope(level.dimension(), Source.TAXI, collision.generation(), NEXT_WATCH.incrementAndGet());
        watch = new Watch(scope, cab, frame.incarnation(), movement.platformTeleportId(), player.connection);
        watches.put(player, watch);
        watch.refresh = now + 20;
        watch.pending = new Update(scope.generation(), scope.watch(), cab.getId(), frame, -1, 0, Vec3.ZERO);
        PacketDistributor.sendToPlayer(player, watch.pending);
    }

    @Override public @Nullable Scope carryScope(Entity cab, ServerPlayer player, Accepted predecessor) {
        var watch = watches.get(player);
        var frame = ((RilgarTaxiEntity) cab).standingFrame();
        return watch != null && watch.cab == cab && !watch.rejected && !watch.retired && watch.pending == null
                && watch.connection == player.connection && watch.revision == predecessor.revision()
                && player.serverLevel() == level && !cab.isRemoved() && cab.level() == level
                && level.getEntity(cab.getId()) == cab && frame != null && frame.incarnation() == watch.incarnation
                && frame.revision() == predecessor.revision() && frame.pose().equals(predecessor.pose())
                && RilgarTaxiRideNetwork.available(player)
                && player.connection instanceof PlatformMovement movement
                && watch.teleport == movement.platformTeleportId() ? watch.scope : null;
    }

    @Override public boolean validCarry(Entity cab, Scope scope, Accepted predecessor, Accepted next, Vec3 displacement) {
        boolean frameOnly = displacement.equals(Vec3.ZERO);
        return next.revision() - 1 == predecessor.revision()
                && Update.validFields(scope.generation(), scope.watch(), cab.getId(), next.revision(),
                        frameOnly ? -1 : predecessor.revision(), frameOnly, displacement);
    }

    @Override public void carry(Entity cab, ServerPlayer player, Carry carry) {
        var watch = watches.get(player);
        var frame = ((RilgarTaxiEntity) cab).standingFrame();
        // A rider at a fixed anchor needs the new frame but no movement offset or carry receipt.
        if (carry.sequence() == 0) watch.refresh = level.getGameTime() + 20;
        watch.pending = new Update(carry.scope().generation(), carry.scope().watch(), cab.getId(), frame,
                carry.sequence() == 0 ? -1 : carry.predecessor().revision(), carry.sequence(), carry.displacement());
        PacketDistributor.sendToPlayer(player, watch.pending);
    }

    public static boolean hasCurrentScope(ServerPlayer player, Scope scope) {
        if (scope.source() != Source.TAXI || !scope.level().equals(player.level().dimension())) return false;
        var ride = SERVER.get(player.serverLevel());
        var watch = ride == null ? null : ride.watches.get(player);
        if (watch == null || watch.connection != player.connection || !watch.scope.equals(scope) || player.isRemoved()) return false;
        if (watch.pending != null && watch.pending.sequence() != 0) return true; // Drain the exact receipt.
        return !watch.retired && watch.cab instanceof RilgarTaxiEntity taxi && !taxi.isRemoved()
                && player.serverLevel().getEntity(taxi.getId()) == taxi && taxi.standingFrame() != null
                && taxi.standingFrame().incarnation() == watch.incarnation;
    }

    static void acknowledge(ServerPlayer player, Ack ack) {
        var ride = SERVER.get(player.serverLevel());
        var watch = ride == null ? null : ride.watches.get(player);
        var pending = watch == null ? null : watch.pending;
        if (pending == null || watch.connection != player.connection
                || pending.generation() != ack.generation() || pending.watch() != ack.watch()
                || pending.frame().revision() != ack.revision() || pending.sequence() != ack.sequence()
                || !(player.connection instanceof PlatformMovement movement)) return;
        if (ack.accepted() && (pending.sequence() == 0 || movement.acknowledgePlatformStep(watch.scope, ack.sequence()))) {
            watch.revision = ack.revision();
            watch.pending = null;
        } else if (pending.sequence() == 0) {
            // Retry the baseline after entity tracking catches up.
            watch.refresh = ride.level.getGameTime() + 10;
        } else {
            watch.rejected = true;
        }
    }

    static void receive(Player player, Update update) {
        var client = CLIENT.get(player.level());
        var entity = player.level().getEntity(update.entity());
        if (client == null || !(entity instanceof RilgarTaxiEntity cab)) {
            reply(update, false);
            return;
        }
        if (client.player != player) {
            client.player = player;
            client.applied = null;
        }
        var previous = client.applied;
        if (update.equals(previous)) {
            reply(update, true);
            return;
        }
        if (previous != null && update.watch() < previous.watch()) return;
        boolean carry = update.sequence() != 0;
        boolean ready = (!carry || previous != null && previous.watch() == update.watch()
                && previous.entity() == update.entity() && previous.generation() == update.generation()
                && previous.frame().incarnation() == update.frame().incarnation()
                && previous.frame().revision() == update.predecessor() && previous.sequence() < update.sequence())
                && cab.installStandingFrame(update.frame())
                && cab.alignTaxiCarry(update.frame().revision(), update.frame().pose());
        if (ready && carry) {
            var target = player.getBoundingBox().move(update.carry());
            ready = player.level().noCollision(player, target) && client.collision.supports(update.frame().pose(), target);
            if (ready) {
                player.setPos(player.position().add(update.carry()));
                player.setOnGround(true);
                player.resetFallDistance();
            }
        }
        if (ready) client.applied = update;
        reply(update, ready);
    }

    private static void reply(Update update, boolean accepted) {
        PacketDistributor.sendToServer(new Ack(update.generation(), update.watch(), update.frame().revision(),
                update.sequence(), accepted));
    }

    static boolean supports(RilgarTaxiEntity taxi, ServerPlayer player) {
        var ride = SERVER.get(player.serverLevel());
        return ride != null && ride.link.supports(taxi, player);
    }

    /** Keep an in-flight stander on the accepted deck while leaving ordinary on-deck walking intact. */
    public static Vec3 keepOnDeck(Entity entity, Vec3 movement) {
        if (!(entity instanceof Player player) || player.noPhysics || movement.equals(Vec3.ZERO)) return movement;
        var level = player.level();
        var ride = level instanceof ServerLevel server ? SERVER.get(server) : null;
        var collision = ride == null ? clientCollision(level) : ride.collision;
        if (collision == null) return movement;
        var body = player.getBoundingBox();
        for (var cab : level.getEntitiesOfClass(RilgarTaxiEntity.class, body.inflate(3),
                taxi -> taxi.standingFrame() != null && !taxi.standingFrame().docked())) {
            var frame = cab.standingFrame();
            if (!collision.supports(frame.pose(), body)) continue;
            // Keep the collision solver's path intact. Reusing an individual axis could bypass
            // an obstacle that the solver cleared only after moving on its other axis.
            return movement.y <= .001 && keepsFooting(collision, frame, body, movement) ? movement : Vec3.ZERO;
        }
        return movement;
    }

    private static boolean keepsFooting(RilgarTaxiCollision collision, RilgarCabFrame frame, AABB body, Vec3 movement) {
        int samples = Math.max(1, (int) Math.ceil(movement.length() / EDGE_SAMPLE));
        if (samples > 16) return false;
        for (int step = 1; step <= samples; step++) {
            if (!collision.supports(frame.pose(), body.move(movement.scale(step / (double) samples)))) return false;
        }
        return true;
    }

    @Override public void close() {
        link.close();
        watches.clear();
        SERVER.remove(level);
    }
}
