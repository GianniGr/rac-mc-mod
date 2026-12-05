package com.github.giannigr.racmc.presentation.collision;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.MovingFrame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Phase;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Keeps the input handshake separate from the permission to replay any particular endpoint. */
final class Rac1LedgePlayback {
    private @Nullable Frame current;
    private @Nullable Frame applied;
    private @Nullable MovingFrame moving;
    private boolean appliedMoving;
    private boolean movingRetired;
    private boolean usable;

    @Nullable Frame current() {
        return current;
    }

    boolean receive(Frame frame, long sentSerial, boolean blocked) {
        return receive(frame, null, sentSerial, blocked);
    }

    boolean receive(Frame frame, @Nullable MovingFrame movingFrame, long sentSerial, boolean blocked) {
        boolean opensEpoch = current == null || frame.epoch() != current.epoch();
        if (current != null && (!frame.follows(current) || !opensEpoch && !sameScope(frame, current))) return false;
        if (opensEpoch ? frame.phase() != Phase.IDLE || frame.acknowledged() != -1 : frame.acknowledged() > sentSerial) {
            return false;
        }
        if (!opensEpoch && moving != null && frame.phase() != Phase.IDLE
                && (movingFrame == null || !continuesMover(moving, movingFrame))) return false;
        if (opensEpoch || frame.phase() == Phase.IDLE) movingRetired = false;
        if (blocked && movingFrame != null) movingRetired = true;
        if (blocked || opensEpoch || frame.phase() == Phase.IDLE) {
            applied = null;
            appliedMoving = false;
        }
        current = frame;
        moving = movingFrame;
        usable = !blocked && (movingFrame == null || !movingRetired);
        return true;
    }

    void arbitrate(boolean blocked) {
        // Freeing the incumbent does not reauthorize frames seen before or during its ownership.
        if (blocked) retire();
    }

    /** A newer server ledge frame supersedes an older wall arc on the same connection. */
    static boolean wallBlocks(Frame frame, long activeWallTick) {
        return activeWallTick >= frame.tick();
    }

    void retire() {
        usable = false;
        if (moving != null) movingRetired = true;
        applied = null;
        appliedMoving = false;
    }

    void clear() {
        current = null;
        moving = null;
        movingRetired = false;
        retire();
    }

    boolean holding() {
        return usable && current != null && current.phase() == Phase.HOLD
                && applied != null && applied.phase() == Phase.HOLD;
    }

    boolean usable() {
        return usable;
    }

    long appliedHoldTick() {
        return holding() ? applied.tick() : -1;
    }

    long appliedMovingHoldTick() {
        return moving != null && appliedMoving && current == applied ? appliedHoldTick() : -1;
    }

    @Nullable MovingFrame moving() {
        return moving;
    }

    boolean alreadyApplied(Frame endpoint) {
        return applied == endpoint;
    }

    boolean atAppliedMovingFeet(Vec3 feet) {
        return usable && appliedMoving && applied != null && applied.phase() == Phase.HOLD && applied.feet().equals(feet);
    }

    @Nullable Frame endpoint(Vec3 feet) {
        if (!usable || current == null || current.phase() == Phase.IDLE) return null;
        if (current.phase() == Phase.RELEASE && (applied == null || applied.phase() != Phase.HOLD)) {
            retire();
            return null;
        }
        if ((current == applied || moving != null && appliedMoving) && applied != null && !applied.feet().equals(feet)) {
            retire();
            return null;
        }
        return current;
    }

    void applied(Frame frame) {
        applied = frame;
        appliedMoving = moving != null && moving.base() == frame;
    }

    private static boolean sameScope(Frame a, Frame b) {
        return a.actorId() == b.actorId() && a.actor().equals(b.actor())
                && a.dimension().equals(b.dimension()) && a.geometry().equals(b.geometry());
    }

    private static boolean continuesMover(MovingFrame earlier, MovingFrame next) {
        var old = earlier.pose();
        var now = next.pose();
        return old.key().equals(now.key()) && (now.revision() > old.revision() || now.equals(old));
    }
}
