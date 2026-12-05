package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeActor.AcceptedEndpoint;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeActor.Step;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A server driver's one-shot record of already applied ledge travel. No movement or packet side effects. */
final class Rac1LedgeHandoff {
    private static final AtomicLong NEXT_EPOCH = new AtomicLong();

    record Scope(Object level, @Nullable Object connection, @Nullable Object admission) {
        boolean matches(Scope current) {
            return connection != null && admission != null
                    && level == current.level && connection == current.connection && admission == current.admission;
        }
    }

    record Pose(Scope scope, long tick, Vec3 feet, AABB body, boolean onGround) {
        boolean sameEndpoint(Pose current) {
            return feet.equals(current.feet) && body.equals(current.body) && onGround == current.onGround;
        }
    }

    private final Scope scope;
    private final long epoch = NEXT_EPOCH.incrementAndGet();
    private long tick = Long.MIN_VALUE;
    private long lastStep = -1;
    private boolean closed;
    private @Nullable Pose accepted;
    private boolean moved;
    private boolean released;

    Rac1LedgeHandoff(Scope scope) {
        this.scope = scope;
    }

    long epoch() {
        return epoch;
    }

    void followed(Pose current) {
        if (current.tick() <= tick || !scope.matches(current.scope())) return;
        enterTick(current.tick());
        accepted = current;
        moved = true;
    }

    void observe(Pose current, long sourceStep, Step step) {
        if (current.tick() < tick || sourceStep <= lastStep) return;
        enterTick(current.tick());
        lastStep = sourceStep;
        if (closed) return;
        if (!scope.matches(current.scope())) {
            suppress(current.tick());
            return;
        }
        boolean translated = step.accepted().lengthSqr() > 0;
        switch (step.action()) {
            case HANG, CLIMB -> {
                accepted = current;
                moved |= translated;
                released = false;
            }
            case LAND, DROP -> {
                // A zero-motion release may retain an earlier real move, only at its unchanged endpoint.
                if (translated || moved && accepted != null && accepted.sameEndpoint(current)) {
                    accepted = current;
                    moved = true;
                    released = true;
                } else {
                    clear();
                }
            }
            case ORDINARY, GRAB -> clear(); // GRAB's displacement was still the ordinary approach.
            case YIELDED, UNAVAILABLE -> suppress(current.tick());
        }
    }

    void suppress(long currentTick) {
        if (currentTick < tick) return;
        enterTick(currentTick);
        clear();
        closed = true;
    }

    boolean hasCandidate(long currentTick) {
        return currentTick == tick && !closed && accepted != null;
    }

    Optional<AcceptedEndpoint> finish(Pose current, boolean allowed) {
        var endpoint = accepted;
        if (current.tick() != tick || closed || endpoint == null) return Optional.empty();
        boolean terminal = released;
        suppress(current.tick());
        if (!allowed || !scope.matches(current.scope()) || !endpoint.sameEndpoint(current)) return Optional.empty();
        return Optional.of(new AcceptedEndpoint(epoch, tick, lastStep, endpoint.feet(), endpoint.onGround(), terminal));
    }

    private void enterTick(long currentTick) {
        if (currentTick == tick) return;
        tick = currentTick;
        closed = false;
        clear();
    }

    private void clear() {
        accepted = null;
        moved = false;
        released = false;
    }
}
