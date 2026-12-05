package com.github.giannigr.racmc.gameplay.enemy;

import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberRetired;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceKey;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side Amoeboid state transitions. The caller owns admission, tick order, collision,
 * combat acceptance and the ordered, currently eligible pool from this placement's source group.
 */
public final class AmoeboidFamily {
    private AmoeboidFamily() {}

    public enum Size {
        LARGE(572), MEDIUM(865), SMALL(866);

        private final int classId;

        Size(int classId) { this.classId = classId; }

        public int classId() { return classId; }

        public static Optional<Size> forClass(int classId) {
            return switch (classId) {
                case 572 -> Optional.of(LARGE);
                case 865 -> Optional.of(MEDIUM);
                case 866 -> Optional.of(SMALL);
                default -> Optional.empty();
            };
        }

        private Optional<Size> next() {
            return switch (this) {
                case LARGE -> Optional.of(MEDIUM);
                case MEDIUM -> Optional.of(SMALL);
                case SMALL -> Optional.empty();
            };
        }
    }

    public enum Start { AWAKE, SPLIT_DORMANT, CUBOID_WAIT }
    public enum Phase { ACTIVE, SPLIT_DORMANT, CUBOID_WAIT, WINDUP, LUNGING, RECOVERY, LAUNCHED, RETIRED }

    /** Fitted server tuning: blocks, blocks per tick and ticks. No retail numerical parity is assumed. */
    public record Parameters(Size size, int initialHealth, double chaseStep, double lungeStep,
            double strikeReach, double verticalReach, int windupTicks, int recoveryTicks, float strikeDamage,
            double launchOut, double launchUp) {
        public Parameters {
            Objects.requireNonNull(size);
            if (initialHealth <= 0 || !positive(chaseStep) || !positive(lungeStep) || !positive(strikeReach)
                    || !positive(verticalReach) || windupTicks <= 0 || recoveryTicks <= 0
                    || !positive(strikeDamage) || !positive(launchOut) || !positive(launchUp)) {
                throw new IllegalArgumentException("Invalid Amoeboid tuning");
            }
        }
    }

    public record Body(MemberInstance instance, Parameters parameters, Optional<MemberSpec> targetGate, Vec3 home,
            int health, double range, Phase phase, int ticksLeft, Optional<UUID> strikeTarget) {
        public Body {
            Objects.requireNonNull(phase);
            Objects.requireNonNull(targetGate);
            checkVector(home);
            boolean aiming = phase == Phase.WINDUP || phase == Phase.LUNGING;
            boolean timed = phase == Phase.WINDUP || phase == Phase.RECOVERY;
            if (instance.member().classId() != parameters.size().classId() || !positive(range)
                    || (phase == Phase.RETIRED ? health != 0 : health <= 0) || aiming != strikeTarget.isPresent()
                    || (timed ? ticksLeft <= 0 : ticksLeft != 0)
                    || targetGate.filter(gate -> !gate.source().namespace().equals(
                            instance.member().source().namespace())).isPresent()) {
                throw new IllegalArgumentException("Invalid Amoeboid state");
            }
        }

        private Body phase(Phase next, int ticks, Optional<UUID> target) {
            return new Body(instance, parameters, targetGate, home, health, range, next, ticks, target);
        }

        private Body retired() {
            return new Body(instance, parameters, targetGate, home, 0, range, Phase.RETIRED, 0, Optional.empty());
        }
    }

    /** Call only for admitted members; a linked gate requires live authority and a matching command each frame. */
    public static Body start(MemberInstance instance, Parameters parameters, Start start, Optional<MemberSpec> gate,
            Vec3 home, double range) {
        var phase = switch (start) {
            case AWAKE -> Phase.ACTIVE;
            case CUBOID_WAIT -> Phase.CUBOID_WAIT;
            case SPLIT_DORMANT -> Phase.SPLIT_DORMANT;
        };
        return new Body(instance, parameters, gate, home, parameters.initialHealth(), range, phase, 0, Optional.empty());
    }

    public record GateCommand(MemberInstance source, boolean enabled) {
        public GateCommand { Objects.requireNonNull(source); }
    }

    /** Upstream has already attributed this live target; visibility and arena admission are explicit. */
    public record Target(UUID id, Vec3 position, boolean visible, boolean insideArena) {
        public Target {
            Objects.requireNonNull(id);
            checkVector(position);
        }
    }

    /**
     * Resolve liveGate from the owner's current loaded actors independently of gateCommand.
     * An absent, removed or unloaded linked actor has no liveGate.
     */
    public record Frame(Vec3 position, Optional<MemberInstance> liveGate, Optional<GateCommand> gateCommand,
            List<Target> targets) {
        public Frame {
            checkVector(position);
            Objects.requireNonNull(liveGate);
            Objects.requireNonNull(gateCommand);
            targets = List.copyOf(targets);
        }
    }

    public record Strike(MemberInstance attacker, UUID target, float damage) {}
    public record Step(Body next, Vec3 desiredDisplacement, Optional<Strike> strike) {}

    /**
     * Request a sweep through the owner's collision/arena system. The following tick receives the actual
     * post-sweep position; a strike is checked there against the same target, leash and current visibility.
     */
    public static Step tick(Body body, Frame frame) {
        return switch (body.phase()) {
            case ACTIVE -> activeStep(body, frame);
            case WINDUP -> windupStep(body, frame);
            case LUNGING -> strikeStep(body, frame);
            case RECOVERY -> still(body.ticksLeft() == 1
                    ? body.phase(Phase.ACTIVE, 0, Optional.empty())
                    : body.phase(Phase.RECOVERY, body.ticksLeft() - 1, Optional.empty()));
            default -> still(body);
        };
    }

    private static Step activeStep(Body body, Frame frame) {
        var target = targets(body, frame).min(Comparator
                .comparingDouble((Target candidate) -> frame.position().distanceToSqr(candidate.position()))
                .thenComparing(Target::id));
        if (target.isEmpty()) return walk(body, frame.position(), body.home(), body.parameters().chaseStep());
        var selected = target.orElseThrow();
        if (inStrikeReach(body.parameters(), frame.position(), selected.position())) {
            return still(body.phase(Phase.WINDUP, body.parameters().windupTicks(), Optional.of(selected.id())));
        }
        return walk(body, frame.position(), selected.position(), body.parameters().chaseStep());
    }

    private static Step windupStep(Body body, Frame frame) {
        var target = lockedTarget(body, frame);
        if (target.isEmpty()) return still(recover(body));
        if (body.ticksLeft() > 1) {
            return still(body.phase(Phase.WINDUP, body.ticksLeft() - 1, body.strikeTarget()));
        }
        return walk(body.phase(Phase.LUNGING, 0, body.strikeTarget()), frame.position(),
                target.orElseThrow().position(), body.parameters().lungeStep());
    }

    private static Step strikeStep(Body body, Frame frame) {
        var strike = lockedTarget(body, frame)
                .filter(target -> inStrikeReach(body.parameters(), frame.position(), target.position()))
                .map(target -> new Strike(body.instance(), target.id(), body.parameters().strikeDamage()));
        return new Step(recover(body), Vec3.ZERO, strike);
    }

    private static Stream<Target> targets(Body body, Frame frame) {
        if (!gateOpen(body, frame)) return Stream.empty();
        if (body.home().distanceTo(frame.position()) > body.range()) return Stream.empty();
        return frame.targets().stream().filter(target -> target.visible() && target.insideArena()
                && body.home().distanceTo(target.position()) <= body.range()
                && Math.abs(frame.position().y - target.position().y) <= body.parameters().verticalReach());
    }

    private static boolean gateOpen(Body body, Frame frame) {
        if (body.targetGate().isEmpty()) return true;
        var live = frame.liveGate().orElse(null);
        var command = frame.gateCommand().orElse(null);
        return live != null && command != null && command.enabled() && live.equals(command.source())
                && live.sameAttempt(body.instance()) && body.targetGate().orElseThrow().equals(live.member());
    }

    private static Optional<Target> lockedTarget(Body body, Frame frame) {
        return targets(body, frame).filter(target -> body.strikeTarget().orElseThrow().equals(target.id())).findFirst();
    }

    private static boolean inStrikeReach(Parameters parameters, Vec3 position, Vec3 target) {
        return position.distanceTo(target) <= parameters.strikeReach();
    }

    private static Body recover(Body body) {
        return body.phase(Phase.RECOVERY, body.parameters().recoveryTicks(), Optional.empty());
    }

    private static Step walk(Body body, Vec3 from, Vec3 to, double maxStep) {
        var delta = new Vec3(to.x - from.x, 0, to.z - from.z);
        double length = delta.length();
        if (length > maxStep) delta = delta.scale(maxStep / length);
        return new Step(body, delta, Optional.empty());
    }

    private static Step still(Body body) { return new Step(body, Vec3.ZERO, Optional.empty()); }

    /** Input is a hit already accepted by existing combat (including attribution, LOS and cooldown). */
    public record AcceptedHit(MemberInstance victim, Optional<UUID> attacker, Vec3 position, Vec3 push,
            double facingRadians) {
        public AcceptedHit {
            Objects.requireNonNull(victim);
            Objects.requireNonNull(attacker);
            checkVector(position);
            checkVector(push);
            if (!Double.isFinite(facingRadians)) throw new IllegalArgumentException("Invalid facing");
        }
    }

    /** Activate this already placed slot at the hit point. Movement and landing are owned upstream. */
    public record Launch(Body previous, Body next, Vec3 position, double facingRadians, Vec3 velocity) {}
    public record DropIntent(MemberInstance source, Optional<UUID> attacker, Vec3 position) {}

    public record End(Body previous, Body next, MemberRetired event) {}

    /** Every accepted combat ending requests a burst. Commit parent and children together before publishing. */
    public record HitResult(End parent, Vec3 burstPosition, List<Launch> launches, Optional<DropIntent> drop) {
        public HitResult { launches = List.copyOf(launches); }
    }

    /**
     * Use the owner's current snapshots in authored source-group order. Omit unadmitted,
     * unavailable and unloaded slots. Apply only if the parent and selected slots are still
     * current; reuse their logical incarnations when waking them.
     */
    public static Optional<HitResult> damage(Body body, AcceptedHit hit, List<Body> orderedAvailablePool) {
        if (!body.instance().equals(hit.victim())) return Optional.empty();
        switch (body.phase()) {
            case ACTIVE, WINDUP, LUNGING, RECOVERY -> { }
            default -> { return Optional.empty(); }
        }
        int remaining = body.health() - 1;
        List<Launch> launches = remaining == 0 ? List.of() : split(body, hit, remaining, orderedAvailablePool);
        var reason = launches.isEmpty() ? Retirement.ACCEPTED_COMBAT : Retirement.SPLIT;
        var drop = remaining == 0 ? Optional.<DropIntent>empty()
                : Optional.of(new DropIntent(body.instance(), hit.attacker(), hit.position()));
        return Optional.of(new HitResult(end(body, reason, hit.attacker()), hit.position(), launches, drop));
    }

    private static List<Launch> split(Body parent, AcceptedHit hit, int health, List<Body> pool) {
        var next = parent.parameters().size().next();
        if (next.isEmpty()) return List.of();
        var launches = new ArrayList<Launch>(2);
        var selected = new HashSet<SourceKey>();
        var namespace = parent.instance().member().source().namespace();
        double heading = hit.push().x == 0 && hit.push().z == 0
                ? hit.facingRadians() : Math.atan2(hit.push().z, hit.push().x);
        for (var child : pool) {
            var key = child.instance().member().source();
            if (child.phase() != Phase.SPLIT_DORMANT || child.parameters().size() != next.orElseThrow()
                    || !child.instance().sameAttempt(parent.instance()) || !key.namespace().equals(namespace)
                    || !selected.add(key)) continue;
            double angle = heading + (launches.isEmpty() ? -Math.PI / 4 : Math.PI / 4);
            var velocity = new Vec3(Math.cos(angle) * parent.parameters().launchOut(), parent.parameters().launchUp(),
                    Math.sin(angle) * parent.parameters().launchOut());
            var launched = new Body(child.instance(), child.parameters(), child.targetGate(), hit.position(), health,
                    parent.range(), Phase.LAUNCHED, 0, Optional.empty());
            launches.add(new Launch(child, launched, hit.position(), hit.facingRadians(), velocity));
            if (launches.size() == 2) break;
        }
        return launches;
    }

    /** Caller has observed entry into this member's resolved cuboid in the current attempt. */
    public static Body wakeCuboid(Body body, MemberInstance instance) {
        return body.instance().equals(instance) && body.phase() == Phase.CUBOID_WAIT
                ? body.phase(Phase.ACTIVE, 0, Optional.empty()) : body;
    }

    /** Upstream supplies a collision- and arena-admitted landing for the current launch. */
    public static Body landed(Body body, MemberInstance instance, Vec3 position) {
        if (!body.instance().equals(instance) || body.phase() != Phase.LAUNCHED) return body;
        return new Body(instance, body.parameters(), body.targetGate(), position, body.health(), body.range(),
                Phase.ACTIVE, 0, Optional.empty());
    }

    public static Optional<End> retire(Body body, MemberInstance instance, Retirement reason) {
        if (reason != Retirement.UNLOAD && reason != Retirement.DESPAWN) {
            throw new IllegalArgumentException("Combat retirement requires an accepted hit");
        }
        if (!body.instance().equals(instance) || body.phase() == Phase.RETIRED) return Optional.empty();
        return Optional.of(end(body, reason, Optional.empty()));
    }

    private static End end(Body body, Retirement reason, Optional<UUID> attacker) {
        return new End(body, body.retired(), new MemberRetired(body.instance(), reason, attacker));
    }

    private static boolean positive(double value) { return Double.isFinite(value) && value > 0; }

    private static void checkVector(Vec3 vector) {
        if (!Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z)) {
            throw new IllegalArgumentException("Nonfinite position or motion");
        }
    }
}
