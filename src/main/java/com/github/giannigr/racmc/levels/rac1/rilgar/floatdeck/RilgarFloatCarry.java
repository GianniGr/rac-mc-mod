package com.github.giannigr.racmc.levels.rac1.rilgar.floatdeck;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/**
 * One float watcher bound to one connection's normal movement queue. The owner moves the body
 * and delivers receipts; a valid NACK delegates to the shared vanilla correction path.
 */
public final class RilgarFloatCarry {
    public record Receipt(long watcher, long generation, long predecessor, long revision, long sequence, int teleport) {}

    private enum State { READY, DRAINING, REBASE, RETIRED }

    private final RilgarFloatMotion motion;
    private final PlatformMovement movement;
    private final Scope scope;
    private final int teleport;
    private Receipt pending;
    private State state = State.READY;
    private long revision;

    /** Construct only after the watcher has acknowledged this accepted baseline. */
    public RilgarFloatCarry(RilgarFloatMotion motion, RilgarFloatMotion.Frame baseline,
                            PlatformMovement movement, long watcher) {
        if (baseline == null || motion.accepted().orElse(null) != baseline) {
            throw new IllegalArgumentException("Expected a ready float watcher");
        }
        this.scope = new Scope(RilgarRaceCourse.LEVEL, Source.FLOAT, baseline.surface().identity().generation(), watcher);
        if (!movement.canCarryOnPlatform(scope)) throw new IllegalArgumentException("Expected an admitted float watcher");
        this.motion = motion;
        this.movement = movement;
        this.teleport = movement.platformTeleportId();
        this.revision = baseline.surface().identity().revision();
    }

    public boolean canCarry(RilgarFloatMotion.Frame predecessor) {
        return predecessor != null && motion.accepted().orElse(null) == predecessor
                && predecessor.surface().identity().revision() == revision && ready();
    }

    /** Check the exact proposed rider and native queue before applying any body displacement. */
    public boolean canCarry(RilgarFloatMotion.Transition step, RilgarFloatClearance.Rider rider) {
        if (step == null || !step.cleared(rider) || !canCarry(step.before())) return false;
        var feet = rider.feet();
        var destination = step.carriedFeet(feet);
        // The current receipt protocol acknowledges a movement offset, not a pose-only frame.
        return finite(feet) && finite(destination) && !destination.subtract(feet).equals(Vec3.ZERO);
    }

    private boolean ready() {
        return state == State.READY && pending == null
                && movement.platformTeleportId() == teleport && movement.canCarryOnPlatform(scope);
    }

    /**
     * Record inside the checked commit callback after the body moves, before the pose is published.
     * The owner must preflight the whole batch before moving or recording any rider.
     */
    public Optional<Receipt> recordChecked(RilgarFloatMotion.Transition step, RilgarFloatClearance.Rider rider,
                                           Vec3 acceptedFeet) {
        if (!motion.committing(step) || !canCarry(step, rider)) return Optional.empty();
        var from = rider.feet();
        var before = step.before().surface().identity();
        var after = step.after().surface().identity();
        if (!step.carriedFeet(from).equals(acceptedFeet)) return Optional.empty();
        var displacement = acceptedFeet.subtract(from);
        long sequence = movement.recordPlatformStep(scope, displacement);
        revision = after.revision();
        pending = new Receipt(scope.watch(), after.generation(), before.revision(), revision, sequence, teleport);
        return Optional.of(pending);
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }

    public boolean acknowledge(Receipt receipt) {
        if (!matches(receipt) || !movement.acknowledgePlatformStep(scope, receipt.sequence())) return false;
        pending = null;
        if (state == State.DRAINING) state = State.RETIRED;
        return true;
    }

    /** Correct only the owned head; the next watcher must use an acknowledged accepted baseline. */
    public boolean reject(Receipt receipt) {
        if (!matches(receipt) || !movement.correctPlatformStep(scope, receipt.sequence())) return false;
        state = State.REBASE;
        return true;
    }

    private boolean matches(Receipt receipt) {
        return (state == State.READY || state == State.DRAINING)
                && pending != null && pending.equals(receipt)
                && movement.platformTeleportId() == teleport && movement.hasPlatformStep(scope, receipt.sequence());
    }

    /** Departure stops further carries but does not silently discard a movement offset. */
    public void retire() {
        if (state == State.READY) state = pending == null ? State.RETIRED : State.DRAINING;
    }

    /**
     * A vanilla teleport clears the queue. Wait for its acknowledgement, and retire rather than
     * letting an old receipt acknowledge a different positional baseline.
     */
    public boolean retireAfterRebase() {
        if (movement.platformTeleportId() == teleport || !movement.canCarryOnPlatform()
                || pending != null && movement.hasPlatformStep(scope, pending.sequence())) return false;
        pending = null;
        state = State.RETIRED;
        return true;
    }

    public boolean retired() { return state == State.RETIRED; }
}
