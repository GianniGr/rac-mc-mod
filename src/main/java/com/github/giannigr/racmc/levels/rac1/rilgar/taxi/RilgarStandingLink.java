package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Accepted;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Carry;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Status;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRiders;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Rilgar policy for the 2–4 link, attached only after its deck and dock geometry is admitted. */
final class RilgarStandingLink implements AutoCloseable {
    private static final AtomicLong NEXT_CAB = new AtomicLong();
    private static final Pose WATERFRONT = neutralPose(
            61.976768493652344, 55.999876976013184, 122.32255744934082, 1.6123393F);
    private static final Pose PLAZA = neutralPose(
            45.530029296875, 82.97717475891113, 61.24696731567383, .6021386F);

    interface Geometry {
        Status dock(Stop stop, List<ServerPlayer> riders);
        Status hull(Entity cab, @Nullable Entity counterpart, Motion motion, List<ServerPlayer> riders);
        Status rider(Motion motion, ServerPlayer player, AABB body);
        void publish(Entity cab, int placement, long incarnation, Accepted accepted);
        void withdraw(Entity cab);
        void observe(ServerPlayer player, Entity cab, Accepted accepted);
        void arrived(Entity cab, Stop stop);
        boolean available();
        @Nullable Scope carryScope(Entity cab, ServerPlayer player, Accepted predecessor);
        boolean validCarry(Entity cab, Scope scope, Accepted predecessor, Accepted next, Vec3 displacement);
        void carry(Entity cab, ServerPlayer player, Carry carry);
    }

    private final ServerLevel level;
    private final TaxiRoute route;
    private final Geometry geometry;
    private final RilgarTaxiCollision collision;
    private final Map<Stop, Cab> parked = new HashMap<>();
    private @Nullable Cab trip;
    private @Nullable Stop destination;
    private boolean closed;
    private int heldTicks;

    /** The explicit original-hull path for the admitted district. */
    RilgarStandingLink(ServerLevel level, TaxiRoute route, Geometry geometry, RilgarTaxiCollision collision) {
        if (!RilgarRaceCourse.LEVEL.equals(level.dimension())
                || route.outbound().source().id() != 2 || route.outbound().destination().id() != 4) {
            throw new IllegalArgumentException("Only Rilgar taxi stops 2 and 4 are enrolled");
        }
        if (route.deck() != collision || !collision.belongsTo(level)
                || !route.outbound().source().pose().equals(WATERFRONT)
                || !route.outbound().destination().pose().equals(PLAZA)) {
            throw new IllegalArgumentException("Original standing taxi requires its accepted hull and exact docks");
        }
        this.level = level;
        this.route = route;
        this.geometry = geometry;
        this.collision = collision;
    }

    void park(Stop stop, Entity entity) {
        route.departure(stop); // Reject any stop other than these two authored route endpoints.
        var existing = parked.get(stop);
        if (closed || trip != null || existing != null && !existing.entity.isRemoved()
                || entity.level() != level || level.getEntity(entity.getUUID()) != entity || entity.isRemoved()
                || !(entity instanceof StandingTaxi.View)) {
            throw new IllegalStateException("Rilgar taxi dock already in service or view unavailable");
        }
        if (existing != null) retire(existing);
        var cab = new Cab(stop, entity);
        if (!collision.publish(cab.placement, cab.incarnation, entity, cab.runtime.accepted())) {
            throw new IllegalStateException("Rilgar taxi's starting collision pose is not available");
        }
        geometry.publish(entity, cab.placement, cab.incarnation, cab.runtime.accepted());
        parked.put(stop, cab);
    }

    void unpark(Entity entity) {
        parked.values().removeIf(cab -> {
            if (cab.entity != entity) return false;
            retire(cab);
            return true;
        });
    }

    boolean active() { return trip != null; }

    boolean supports(Entity entity, ServerPlayer player) {
        if (trip != null && trip.entity == entity) return trip.runtime.supported(player);
        return parked.values().stream().anyMatch(cab -> cab.entity == entity && cab.runtime.supported(player));
    }

    private static Pose neutralPose(double x, double y, double z, float sourceYaw) {
        return new Pose(new Vec3(x, y, z), RilgarCourseTransform.sourceToWorldYaw(sourceYaw));
    }

    void tick() {
        if (closed) return;
        var moving = trip;
        if (moving != null) {
            for (var player : level.players()) {
                if (moving.runtime.supported(player)) geometry.observe(player, moving.entity, moving.runtime.accepted());
            }
        }
        if (moving != null) {
            var status = moving.runtime.tick();
            if (status == Status.STALE) {
                retire(moving);
                moving.entity.discard();
                parked.values().remove(moving);
                trip = null;
                destination = null;
            } else if (status == Status.READY) {
                heldTicks = 0;
            } else if (trip != null && ++heldTicks == 20) {
                for (var player : level.players()) {
                    if (moving.runtime.supported(player)) {
                        player.displayClientMessage(Component.translatable("hud.racmc.taxi.standing_wait"), true);
                    }
                }
            }
        }
        for (var player : level.players()) refresh(player);
    }

    void refresh(ServerPlayer player) {
        if (!closed && trip == null && geometry.available() && RilgarTaxiPromptNetwork.available(player)) {
            for (var cab : parked.values()) {
                if (!cab.collisionReady() || !cab.runtime.supported(player)) continue;
                geometry.observe(player, cab.entity, cab.runtime.accepted());
                if (geometry.carryScope(cab.entity, player, cab.runtime.accepted()) == null) continue;
                var offer = cab.runtime.offer(player);
                if (offer != null) {
                    RilgarTaxiPromptNetwork.offer(player, offer, cab::confirm);
                    return;
                }
            }
        }
        RilgarTaxiPromptNetwork.clear(player);
    }

    private void retire(Cab cab) {
        cab.runtime.retire();
        collision.withdraw(cab.entity);
        geometry.withdraw(cab.entity);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (var cab : parked.values()) retire(cab);
        if (trip != null && !parked.containsValue(trip)) retire(trip);
        parked.clear();
        trip = null;
        destination = null;
        collision.close();
        for (var player : level.players()) RilgarTaxiPromptNetwork.clear(player);
    }

    private @Nullable Entity counterpart(Stop stop, Cab cab) {
        var other = parked.get(stop);
        return other == null || other == cab || other.entity.isRemoved() ? null : other.entity;
    }

    private boolean occupied(Stop stop, Entity counterpart) {
        if (counterpart == null) return false;
        var pose = stop.pose();
        var deck = route.deck();
        var area = deck.bounds(pose).inflate(0, .001, 0);
        return level.players().stream().anyMatch(player -> onDeck(counterpart, pose, player))
                || !level.getEntities(counterpart, area, entity -> onDeck(counterpart, pose, entity)).isEmpty();
    }

    private boolean onDeck(Entity counterpart, Pose pose, Entity entity) {
        return entity != counterpart && TaxiRiders.occupant(entity)
                && route.deck().supports(pose, entity.getBoundingBox());
    }

    static boolean withinPrompt(Pose pose, Vec3 feet) {
        var forward = Vec3.directionFromRotation(0, pose.yaw());
        var side = new Vec3(-forward.z, 0, forward.x);
        var offset = feet.subtract(pose.pivot());
        double scale = RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;
        double along = offset.dot(forward);
        return along > -.75 * scale && along < scale && Math.abs(offset.dot(side)) < 1.2 * scale;
    }

    private final class Cab implements StandingTaxi.World {
        private final Entity entity;
        private final int placement;
        private final long incarnation = NEXT_CAB.incrementAndGet();
        private final StandingTaxi runtime;
        private final Set<ServerPlayer> recoveryOwners = new HashSet<>();

        private Cab(Stop stop, Entity entity) {
            this.entity = entity;
            placement = stop.id() == 2 ? RilgarTaxiCollision.WATERFRONT_CAB : RilgarTaxiCollision.PLAZA_CAB;
            runtime = new StandingTaxi(level, entity, route, stop, this);
        }

        private boolean collisionReady() {
            return collision.published(placement, incarnation, entity, runtime.accepted());
        }

        private boolean confirm(ServerPlayer player, StandingTaxi.Offer offer) {
            if (closed || trip != null || !geometry.available() || parked.get(offer.source()) != this || !collisionReady()
                    || !RilgarTaxiPromptNetwork.available(player)) return false;
            if (runtime.confirm(player, offer) != Status.READY) {
                player.displayClientMessage(Component.translatable("hud.racmc.taxi.standing_wait"), true);
                return false;
            }
            trip = this;
            destination = offer.destination();
            heldTicks = 0;
            for (var other : level.players()) RilgarTaxiPromptNetwork.clear(other);
            return true;
        }

        @Override public Status dock(Stop stop, List<ServerPlayer> riders) {
            if (!collisionReady()) return Status.UNAVAILABLE;
            var ready = TaxiRiders.readiness(level, route.deck().bounds(stop.pose()));
            if (ready != Status.READY) return ready;
            if (occupied(stop, counterpart(stop, this))) return Status.BLOCKED;
            return geometry.dock(stop, riders);
        }

        @Override public Status hull(Motion motion, List<ServerPlayer> riders) {
            if (!collisionReady()) return Status.UNAVAILABLE;
            var baked = collision.bakedClearance(motion);
            if (baked != Status.READY) return baked;
            // Confirm validates the destination before the link is reserved.
            var target = destination;
            if (target == null && runtime.accepted().dock() != null) {
                target = route.departure(runtime.accepted().dock()).destination();
            }
            return geometry.hull(entity, target == null ? null : counterpart(target, this), motion, riders);
        }

        @Override public Status rider(Motion motion, ServerPlayer player, AABB body) {
            return geometry.rider(motion, player, body);
        }

        @Override public @Nullable Scope carryScope(ServerPlayer player, Accepted predecessor) {
            if (predecessor != runtime.accepted() || !collisionReady()) return null;
            var scope = geometry.carryScope(entity, player, predecessor);
            return scope != null && collision.generation() == scope.generation() ? scope : null;
        }

        @Override public void carry(ServerPlayer player, Carry carry) {
            geometry.carry(entity, player, carry);
        }

        @Override public boolean validCarry(Scope scope, Accepted predecessor, Accepted next, Vec3 displacement) {
            return geometry.validCarry(entity, scope, predecessor, next, displacement);
        }

        @Override public void publish(Accepted accepted) {
            // The common runtime rechecked both docks immediately before this first accepted step.
            if (trip == this && parked.values().remove(this)) {
                var other = parked.remove(destination);
                if (other != null) {
                    retire(other);
                    other.entity.discard();
                }
            }
            geometry.publish(entity, placement, incarnation, accepted);
            if (!collision.publish(placement, incarnation, entity, accepted)) {
                throw new IllegalStateException("Rilgar standing view did not commit its accepted pose");
            }
        }

        @Override public void ridersChanged(Stop origin, List<ServerPlayer> previous, List<ServerPlayer> current) {
            for (var player : current) {
                if (recoveryOwners.add(player)) RilgarTaxiRecovery.remember(player.getPersistentData(), origin.id(), true);
            }
            for (var player : previous) {
                if (!current.contains(player) && player.serverLevel() == level && player.isAlive()
                        && !player.isRemoved() && player.onGround() && player.connection.isAcceptingMessages()
                        && TaxiRiders.readiness(level, TaxiSpace.standing(player, player.position())) == Status.READY
                        && TaxiSpace.safeStand(level, player, player.position())) {
                    recoveryOwners.remove(player);
                    RilgarTaxiRecovery.clear(player.getPersistentData());
                }
            }
        }

        @Override public void arrived(Stop stop, List<ServerPlayer> riders) {
            for (var player : riders) RilgarTaxiRecovery.remember(player.getPersistentData(), stop.id(), true);
            recoveryOwners.clear();
            parked.put(stop, this);
            geometry.arrived(entity, stop);
            trip = null;
            destination = null;
        }

        @Override public void departureCancelled(Stop stop) {
            recoveryOwners.clear();
            trip = null;
            destination = null;
        }

        @Override public boolean eligible(ServerPlayer player) {
            var data = player.getPersistentData();
            var origin = RilgarTaxiRecovery.origin(data);
            var dock = runtime.accepted().dock();
            return recoveryOwners.contains(player) || origin == null || dock != null && RilgarTaxiRecovery.standing(data)
                    && origin == (dock.id() == 2 ? com.github.giannigr.racmc.levels.rac1.rilgar.taxi.TaxiRoute.Stop.LANDING
                                                 : com.github.giannigr.racmc.levels.rac1.rilgar.taxi.TaxiRoute.Stop.PLAZA);
        }

        @Override public boolean canConfirm(ServerPlayer player, Pose pose) {
            return !player.isShiftKeyDown() && withinPrompt(pose, player.position());
        }
    }
}
