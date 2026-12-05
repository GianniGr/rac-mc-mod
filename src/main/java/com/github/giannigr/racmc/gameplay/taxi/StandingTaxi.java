package com.github.giannigr.racmc.gameplay.taxi;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.CarryStep;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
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
    private record CheckedCarry(ServerPlayer player, Scope scope, PlatformMovement movement,
                                Vec3 destination, Vec3 displacement) {}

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
        /** Read-only preflight of the receipt the publisher would send for this exact transition. */
        boolean validCarry(Scope scope, Accepted predecessor, Accepted next, Vec3 displacement);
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
    private final double deckRadius;
    private Accepted accepted;
    private Offer offer;
    private @Nullable Rail trip;
    private List<ServerPlayer> riders = List.of();
    private @Nullable Motion remaining;
    private int tick;
    private boolean departed;

    public StandingTaxi(ServerLevel level, Entity view, TaxiRoute route, Stop start, World world) {
        this.level = level;
        this.view = view;
        this.route = route;
        this.world = world;
        deckRadius = route.deck().horizontalRadius(start.pose());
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
        departed = false;
        updateRiders(roster);
        phase(Phase.TRAVELLING);
        return Status.READY;
    }

    /** Hold on any rejected step and retry from a fresh loaded snapshot. */
    public Status tick() {
        if (!live()) return Status.STALE;
        if (trip == null) return Status.READY;

        Motion planned = remaining == null ? trip.ticks().get(tick) : remaining;
        var predecessor = accepted;
        if (!planned.from().equals(predecessor.pose())) return Status.STALE;
        var standing = TaxiRiders.onDeck(level, route.deck(), predecessor.pose(), world);
        var roster = players(standing);
        if (!departed) {
            Stop source = trip.source();
            if (standing.isEmpty()) {
                updateRiders(roster);
                trip = null;
                remaining = null;
                offer = offerAt(source);
                accepted = new Accepted(accepted.revision(), accepted.pose(), Phase.DOCKED, source);
                world.departureCancelled(source);
                return Status.UNSUPPORTED;
            }
            var sourceStatus = world.dock(source, roster);
            if (sourceStatus != Status.READY) return hold(sourceStatus, roster);
        }
        double radius = deckRadius;
        // A standing footprint can overlap the deck while its feet anchor overhangs its bounds.
        for (var rider : standing) {
            double footprint = Math.hypot(rider.body().getXsize() / 2, rider.body().getZsize() / 2);
            double anchor = rider.feet().subtract(predecessor.pose().pivot()).horizontalDistance();
            radius = Math.max(radius, Math.max(deckRadius + footprint, anchor));
        }
        var step = planned.carryStep(radius);
        if (step == null) return Status.STALE;
        var motion = step.head();
        Stop arrival = step.tail() == null && tick + 1 == trip.ticks().size() ? trip.destination() : null;
        if (!departed || arrival != null) {
            var dock = world.dock(trip.destination(), roster);
            if (dock != Status.READY) return hold(dock, roster);
        }
        var clear = check(motion, standing, roster);
        if (clear != Status.READY) return hold(clear, roster);

        boolean moving = !motion.to().equals(predecessor.pose());
        if (moving && predecessor.revision() == Long.MAX_VALUE) return Status.STALE;
        var next = new Accepted(predecessor.revision() + (moving ? 1 : 0), motion.to(),
                arrival == null ? Phase.TRAVELLING : Phase.DOCKED, arrival);
        var status = acceptBatch(moving ? standing : List.of(), rider -> preflight(rider, motion, predecessor, next),
                checked -> acceptStep(step, roster, checked, predecessor, next));
        // Current deck footing still determines recovery ownership while carry is unavailable.
        if (status == Status.UNAVAILABLE) updateRiders(roster);
        return status;
    }

    private @Nullable CheckedCarry preflight(TaxiRiders.Rider rider, Motion motion, Accepted predecessor, Accepted next) {
        var player = rider.player();
        var destination = rider.at(motion);
        var displacement = destination.subtract(rider.feet());
        if (displacement.x == 0 && displacement.y == 0 && displacement.z == 0) displacement = Vec3.ZERO;
        var scope = world.carryScope(player, predecessor);
        if (scope == null || scope.source() != Source.TAXI || !scope.level().equals(level.dimension())
                || !(player.connection instanceof PlatformMovement movement) || !movement.canCarryOnPlatform(scope)
                || !world.validCarry(scope, predecessor, next, displacement)) return null;
        return new CheckedCarry(player, scope, movement, destination, displacement);
    }

    /** Run the entire read-only preflight before any part of the batch is accepted. */
    static <R, C> Status acceptBatch(List<R> riders, Function<R, @Nullable C> preflight, Consumer<List<C>> commit) {
        var checked = new ArrayList<C>(riders.size());
        for (var rider : riders) {
            var carry = preflight.apply(rider);
            if (carry == null) return Status.UNAVAILABLE;
            checked.add(carry);
        }
        commit.accept(checked);
        return Status.READY;
    }

    private void acceptStep(CarryStep step, List<ServerPlayer> roster, List<CheckedCarry> checked,
                            Accepted predecessor, Accepted next) {
        updateRiders(roster);
        departed = true;
        remaining = step.tail();
        if (remaining == null) ++tick;
        accepted = next;
        var arrival = next.dock();
        if (arrival != null) {
            trip = null;
            offer = offerAt(arrival);
            riders = List.of();
        }
        carry(checked, predecessor, next);
        if (arrival != null) world.arrived(arrival, roster);
    }

    private void carry(List<CheckedCarry> checked, Accepted predecessor, Accepted next) {
        for (var step : checked) {
            if (step.displacement().equals(Vec3.ZERO)) continue;
            var player = step.player();
            player.setPos(step.destination());
            player.setOnGround(true);
            player.resetFallDistance();
        }
        world.publish(accepted);
        for (var step : checked) {
            var player = step.player();
            long sequence = 0;
            if (!step.displacement().equals(Vec3.ZERO)) {
                sequence = step.movement().recordPlatformStep(step.scope(), step.displacement());
                player.connection.resetPosition();
                level.getChunkSource().move(player);
            }
            world.carry(player, new Carry(step.scope(), predecessor, next, sequence, step.displacement()));
        }
    }

    /** Stop using a withdrawn live view; the caller retains each outstanding recovery independently. */
    public List<ServerPlayer> retire() {
        phase(Phase.RETIRED);
        trip = null;
        remaining = null;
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

    private Status hold(Status reason, List<ServerPlayer> roster) {
        updateRiders(roster);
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
