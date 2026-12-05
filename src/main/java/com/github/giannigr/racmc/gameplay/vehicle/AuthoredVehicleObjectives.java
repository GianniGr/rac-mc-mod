package com.github.giannigr.racmc.gameplay.vehicle;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources.Candidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources.Fighter;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources.Station;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberRetired;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Server-thread event boundary for one authored vehicle attempt. No mode or mission effects are installed here. */
public final class AuthoredVehicleObjectives {
    private static final int PILOT_HELMET_ITEM = 7;

    public record Binding(AuthoredKey objective, Candidate candidate) {
        public Binding {
            var vehicle = candidate.vehicle();
            var source = vehicle.source().namespace();
            var targets = requiredTargets(candidate);
            int vehicleClass = candidate instanceof Fighter ? Rac1VehicleSources.JET_CLASS : Rac1VehicleSources.STATION_CLASS;
            int targetClass = candidate instanceof Fighter ? Rac1VehicleSources.CONVOY_CLASS : Rac1VehicleSources.CARRIER_CLASS;
            if (objective.kind() != AuthoredKind.MISSION || !objective.level().equals(source.level())
                    || vehicle.classId() != vehicleClass || targets.isEmpty()
                    || targets.stream().map(MemberSpec::source).distinct().count() != targets.size()
                    || targets.stream().anyMatch(target -> target.classId() != targetClass
                            || target.source().equals(vehicle.source()) || !target.source().namespace().equals(source))) {
                throw new IllegalArgumentException("Invalid authored vehicle objective");
            }
        }
    }

    /** The installation and attempt are in the exact vehicle instance; rideSession is unique per rider entry. */
    public record Session(UUID world, UUID rider, UUID rideSession, MemberInstance vehicle) {
        public Session {
            Objects.requireNonNull(world);
            Objects.requireNonNull(rider);
            Objects.requireNonNull(rideSession);
            Objects.requireNonNull(vehicle);
        }
    }

    public record Context(Binding binding, Session session) {
        public Context {
            Objects.requireNonNull(binding);
            Objects.requireNonNull(session);
        }
    }

    public sealed interface Entry permits JetEntry, StationEntry {}

    /** Server inventory and contact observations at the approved Fly action. */
    public record JetEntry(Set<Integer> ownedItems, boolean inContact, boolean approvedFlyAction) implements Entry {
        public JetEntry { ownedItems = Set.copyOf(ownedItems); }
    }

    /** Horizontal distance in source units; scaleTicks(15) is supplied by the station owner. */
    public record StationEntry(double horizontalDistance, int groundedFrames, int scaledFifteenFrames) implements Entry {}

    /** Server-owned observations, resolved independently of incoming event payloads. */
    public interface Live {
        /** Exact active binding and rider session, retained through the successful exit. */
        Optional<Context> current();

        Optional<Entry> entry();

        /** Exact current installed actor, including its incarnation, before its terminal cleanup. */
        Optional<MemberInstance> currentMember(MemberSpec member);
    }

    public sealed interface Event permits ConvoyRetired, CarrierTerminal, JetLanded, StationExited, Aborted {}

    public record ConvoyRetired(MemberRetired retirement) implements Event {}

    /** Emitted on accepted combat terminal state by the linked carrier controller, before cleanup. */
    public record CarrierTerminal(MemberInstance carrier) implements Event {}

    /** Timed landing/fade and return to normal rider control at the authored exit. */
    public record JetLanded(int parkCuboid, int exitCuboid, boolean landingSequenceComplete, boolean riderExited)
            implements Event {}

    /** The terminal carrier's cinematic and the station's normal exit have finished. */
    public record StationExited(MemberInstance carrier, boolean carrierCinematicComplete, boolean riderExited)
            implements Event {}

    public enum Aborted implements Event { QUIT, WRECK }

    /** In-memory fixture result. It has no grant or save behavior. */
    public static final class Completion {
        private final Context context;

        private Completion(Context context) { this.context = context; }

        public Context context() { return context; }
    }

    private final Thread owner = Thread.currentThread();
    private final Live live;
    private Context context;
    private final Set<MemberSpec> pending = new HashSet<>();
    private MemberInstance terminalCarrier;
    private boolean closed;

    /** Create one boundary per uniquely allocated attempt. A started boundary cannot be started again. */
    public AuthoredVehicleObjectives(Live live) {
        this.live = Objects.requireNonNull(live);
    }

    public boolean begin(Context requested) {
        if (Thread.currentThread() != owner || context != null || !current(requested)) return false;
        var candidate = requested.binding().candidate();
        var vehicle = requested.session().vehicle();
        var required = requiredTargets(candidate);
        if (!candidate.vehicle().equals(vehicle.member()) || !owns(requested, vehicle)
                || !entryAllowed(candidate, live.entry().orElse(null))
                || !required.stream().allMatch(target -> live.currentMember(target)
                        .filter(instance -> instance.member().equals(target) && vehicle.sameAttempt(instance)).isPresent())) {
            return false;
        }
        context = requested;
        pending.addAll(required);
        return true;
    }

    /** Reports originate from the server owner for this exact session, including through its exit sequence. */
    public Optional<Completion> accept(Context origin, Event event) {
        if (Thread.currentThread() != owner || closed || context == null || !context.equals(origin)) {
            return Optional.empty();
        }
        if (!current(context) || !owns(context, context.session().vehicle()) || event instanceof Aborted) {
            closed = true;
            return Optional.empty();
        }
        boolean finished = switch (context.binding().candidate()) {
            case Fighter fighter -> flight(fighter, event);
            case Station station -> station(station, event);
        };
        if (!finished) return Optional.empty();
        closed = true;
        return Optional.of(new Completion(context));
    }

    private boolean flight(Fighter fighter, Event event) {
        if (event instanceof ConvoyRetired retired) {
            var report = retired.retirement();
            if (report.reason() == Retirement.ACCEPTED_COMBAT
                    && report.attacker().filter(context.session().rider()::equals).isPresent()
                    && pending.contains(report.instance().member()) && owns(context, report.instance())) {
                pending.remove(report.instance().member());
            }
        }
        return event instanceof JetLanded landed && pending.isEmpty()
                && landed.landingSequenceComplete() && landed.riderExited()
                && landed.parkCuboid() == fighter.park().index() && landed.exitCuboid() == fighter.exit().index();
    }

    private boolean station(Station station, Event event) {
        if (event instanceof CarrierTerminal terminal && pending.contains(station.carrier())
                && station.carrier().equals(terminal.carrier().member()) && owns(context, terminal.carrier())) {
            terminalCarrier = terminal.carrier();
            pending.remove(station.carrier());
        }
        return event instanceof StationExited exit && terminalCarrier != null && terminalCarrier.equals(exit.carrier())
                && exit.carrierCinematicComplete() && exit.riderExited();
    }

    private boolean current(Context requested) {
        return live.current().filter(requested::equals).isPresent();
    }

    private boolean owns(Context scope, MemberInstance instance) {
        return scope.session().vehicle().sameAttempt(instance)
                && live.currentMember(instance.member()).filter(instance::equals).isPresent();
    }

    private static boolean entryAllowed(Candidate candidate, Entry entry) {
        return switch (candidate) {
            case Fighter ignored -> entry instanceof JetEntry jet && jet.inContact() && jet.approvedFlyAction()
                    && jet.ownedItems().contains(PILOT_HELMET_ITEM);
            case Station ignored -> entry instanceof StationEntry station && station.horizontalDistance() >= 0
                    && station.horizontalDistance() < 1.3 && station.scaledFifteenFrames() > 0
                    && station.groundedFrames() > station.scaledFifteenFrames();
        };
    }

    private static List<MemberSpec> requiredTargets(Candidate candidate) {
        return switch (candidate) {
            case Fighter fighter -> fighter.convoys().stream().map(Rac1VehicleSources.Convoy::head).toList();
            case Station station -> List.of(station.carrier());
        };
    }
}
