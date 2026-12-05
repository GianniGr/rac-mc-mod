package com.github.giannigr.racmc.gameplay.taxi;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Level-thread authority for one live taxi. The route and publisher have the same lifetime as the view. */
public final class StandingTaxi {
    public enum Status { READY, UNAVAILABLE, BLOCKED, UNSUPPORTED, STALE, IN_TRANSIT }
    public enum Phase { DOCKED, TRAVELLING, HELD, RETIRED }
    public record Offer(UUID dockVisit, Stop source, Stop destination) {}
    public record Accepted(long revision, Pose pose, Phase phase, @Nullable Stop dock) {}
    public record Carry(Scope scope, Accepted predecessor, Accepted accepted, long sequence, Vec3 displacement) {}
    private record CheckedCarry(TaxiRiders.Rider rider, Scope scope, PlatformMovement movement, Vec3 destination) {}

    /** The live networked entity delegates support to its runtime and aligns the same pose on the client. */
    public interface View {
        boolean hasTaxiFooting(ServerPlayer player);
        /** False if this client cannot attach the carry to this exact accepted collision pose. */
        boolean alignTaxiCarry(long revision, Pose pose);
    }

    public interface World {
        /** Includes admission and the real, loaded, usable adjoining dock. */
        Status dock(Stop stop, List<ServerPlayer> riders);
        /** Independent whole-hull sweep. May exclude these riders only after their separate body checks. */
        Status hull(Motion motion, List<ServerPlayer> riders);
        /** Check the upright body against the moving hull and profile-specific world hazards. */
        Status rider(Motion motion, ServerPlayer player, AABB uprightBody);
        /** Publish the admitted pose to the live view (including the collision and art pose). */
        void publish(Accepted accepted);
        /** The tracked client must have acknowledged this watcher and exact predecessor. */
        @Nullable Scope carryScope(ServerPlayer player, Accepted predecessor);
        /** Deliver the checked receipt to that same watch and cab; the recipient does not supply a pose. */
        void carry(ServerPlayer player, Carry carry);
        /** Update individually owned recovery state before any supported player moves. */
        void ridersChanged(Stop origin, List<ServerPlayer> previous, List<ServerPlayer> current);
        /** Clear completed recovery state for just the riders that reached this dock. */
        void arrived(Stop stop, List<ServerPlayer> riders);
        /** The last stander left before the first movement; release the pending link reservation. */
        default void departureCancelled(Stop stop) {}
        default boolean eligible(ServerPlayer player) { return true; }
        /** The authored contextual footprint and input ownership apply only to confirmation. */
        default boolean canConfirm(ServerPlayer player, Pose pose) { return true; }
    }

    private final ServerLevel level;
    private final Entity view;
    private final TaxiRoute route;
    private final World world;
    private Accepted accepted;
    private Offer offer;
    private @Nullable Rail trip;
    private List<ServerPlayer> riders = List.of();
    private int tick;

    public StandingTaxi(ServerLevel level, Entity view, TaxiRoute route, Stop start, World world) {
        this.level = level;
        this.view = view;
        this.route = route;
        this.world = world;
        accepted = new Accepted(0, start.pose(), Phase.DOCKED, start);
        offer = offerAt(start);
    }

    public Accepted accepted() { return accepted; }

    public @Nullable Offer offer(ServerPlayer player) {
        if (accepted.phase() != Phase.DOCKED || !promptEligible(player)
                || world.dock(offer.source(), List.of(player)) != Status.READY) return null;
        return offer;
    }

    /** The input adapter sends only an explicit confirmation for the current dock visit. */
    public Status confirm(ServerPlayer player, Offer input) {
        if (!live() || !offer.equals(input)) return Status.STALE;
        if (trip != null) return Status.IN_TRANSIT;
        if (!promptEligible(player)) return Status.UNSUPPORTED;

        var standing = TaxiRiders.onDeck(level, route.deck(), accepted.pose(), world);
        var roster = players(standing);
        if (!roster.contains(player)) return Status.UNSUPPORTED;
        var source = world.dock(offer.source(), roster);
        if (source != Status.READY) return source;
        var destination = world.dock(offer.destination(), roster);
        if (destination != Status.READY) return destination;
        var here = check(Motion.stationary(accepted.pose()), standing, roster);
        if (here != Status.READY) return here;
        var there = world.hull(Motion.stationary(offer.destination().pose()), List.of());
        if (there != Status.READY) return there;

        trip = route.departure(offer.source());
        tick = 0;
        updateRiders(roster);
        phase(Phase.TRAVELLING);
        return Status.READY;
    }

    /** Hold on any rejected step and retry from a fresh loaded snapshot. */
    public Status tick() {
        if (!live()) return Status.STALE;
        if (trip == null) return Status.READY;

        Motion motion = trip.ticks().get(tick);
        var predecessor = accepted;
        if (!motion.from().equals(predecessor.pose())) return hold(Status.STALE);
        var standing = TaxiRiders.onDeck(level, route.deck(), accepted.pose(), world);
        var roster = players(standing);
        updateRiders(roster);
        if (tick == 0) {
            Stop source = trip.source();
            if (standing.isEmpty()) {
                trip = null;
                offer = offerAt(source);
                accepted = new Accepted(accepted.revision(), accepted.pose(), Phase.DOCKED, source);
                world.departureCancelled(source);
                return Status.UNSUPPORTED;
            }
            var sourceStatus = world.dock(source, roster);
            if (sourceStatus != Status.READY) return hold(sourceStatus);
        }
        Stop arrival = tick + 1 == trip.ticks().size() ? trip.destination() : null;
        if (tick == 0 || arrival != null) {
            var dock = world.dock(trip.destination(), roster);
            if (dock != Status.READY) return hold(dock);
        }
        var clear = check(motion, standing, roster);
        if (clear != Status.READY) return hold(clear);

        boolean moving = !motion.to().equals(predecessor.pose());
        var next = new Accepted(predecessor.revision() + (moving ? 1 : 0), motion.to(),
                arrival == null ? Phase.TRAVELLING : Phase.DOCKED, arrival);
        var checked = new ArrayList<CheckedCarry>(standing.size());
        if (moving) {
            for (var rider : standing) {
                var player = rider.player();
                var scope = world.carryScope(player, predecessor);
                var destination = rider.at(motion);
                if (scope == null || scope.source() != Source.TAXI || !scope.level().equals(level.dimension())
                        || destination.equals(rider.feet())
                        || !(player.connection instanceof PlatformMovement movement)
                        || !movement.canCarryOnPlatform(scope)) return hold(Status.UNAVAILABLE);
                checked.add(new CheckedCarry(rider, scope, movement, destination));
            }
        }
        // All guards above are read-only on the level thread; do not move or publish a rejected batch.
        ++tick;
        accepted = next;
        if (arrival != null) {
            trip = null;
            offer = offerAt(arrival);
            riders = List.of();
        }
        if (moving) {
            carry(checked, predecessor, next);
        } else {
            world.publish(accepted);
        }
        if (arrival != null) world.arrived(arrival, roster);
        return Status.READY;
    }

    private void carry(List<CheckedCarry> checked, Accepted predecessor, Accepted next) {
        for (var step : checked) {
            var player = step.rider().player();
            player.setPos(step.destination());
            player.setOnGround(true);
            player.resetFallDistance();
        }
        world.publish(accepted);
        for (var step : checked) {
            var player = step.rider().player();
            var displacement = step.destination().subtract(step.rider().feet());
            long sequence = step.movement().recordPlatformStep(step.scope(), displacement);
            player.connection.resetPosition();
            level.getChunkSource().move(player);
            world.carry(player, new Carry(step.scope(), predecessor, next, sequence, displacement));
        }
    }

    /** Stop using a withdrawn live view; the caller retains each outstanding recovery independently. */
    public List<ServerPlayer> retire() {
        phase(Phase.RETIRED);
        trip = null;
        var outstanding = riders;
        riders = List.of();
        return outstanding;
    }

    /** Used by walk/support hooks for the live accepted deck only. */
    public boolean supported(ServerPlayer player) {
        return player.serverLevel() == level && live() && world.eligible(player)
                && TaxiRiders.hasFooting(player, route.deck(), accepted.pose());
    }

    private boolean promptEligible(ServerPlayer player) {
        return player.onGround() && supported(player) && world.canConfirm(player, accepted.pose());
    }

    private boolean live() {
        return level.getServer().isSameThread() && accepted.phase() != Phase.RETIRED && !view.isRemoved()
                && view.level() == level && level.getEntity(view.getUUID()) == view
                && accepted.pose().pivot().equals(view.position())
                && accepted.pose().yaw() == Mth.wrapDegrees(view.getYRot());
    }

    private Status check(Motion motion, List<TaxiRiders.Rider> standing, List<ServerPlayer> roster) {
        for (var interval : motion.segments()) {
            if (!level.isPositionEntityTicking(BlockPos.containing(interval.to().pivot()))) return Status.UNAVAILABLE;
        }
        var hull = world.hull(motion, roster);
        if (hull != Status.READY) return hull;
        for (var rider : standing) {
            var body = TaxiRiders.check(level, view, route.deck(), motion, rider, roster);
            if (body != Status.READY) return body;
            body = world.rider(motion, rider.player(), rider.body());
            if (body != Status.READY) return body;
        }
        return TaxiRiders.separated(motion, standing) ? Status.READY : Status.BLOCKED;
    }

    private static List<ServerPlayer> players(List<TaxiRiders.Rider> standing) {
        return standing.stream().map(TaxiRiders.Rider::player).toList();
    }

    private void updateRiders(List<ServerPlayer> current) {
        if (!riders.equals(current)) {
            world.ridersChanged(trip.source(), riders, current);
            riders = current;
        }
    }

    private Status hold(Status reason) {
        phase(Phase.HELD);
        return reason;
    }

    private void phase(Phase phase) {
        accepted = new Accepted(accepted.revision(), accepted.pose(), phase, null);
    }

    private Offer offerAt(Stop stop) {
        return new Offer(UUID.randomUUID(), stop, route.departure(stop).destination());
    }
}
