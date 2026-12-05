package com.github.giannigr.racmc.presentation.collision;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Phase;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Keeps the input handshake separate from the permission to replay any particular endpoint. */
final class Rac1LedgePlayback {
    private @Nullable Frame current;
    private @Nullable Frame applied;
    private boolean interrupted;
    private boolean usable;

    @Nullable Frame current() {
        return current;
    }

    boolean receive(Frame frame, long sentSerial) {
        boolean opensEpoch = current == null || frame.epoch() != current.epoch();
        if (current != null && (!frame.follows(current) || !opensEpoch && !sameScope(frame, current))) return false;
        if (opensEpoch ? frame.phase() != Phase.IDLE || frame.acknowledged() != -1 : frame.acknowledged() > sentSerial) {
            return false;
        }
        if (opensEpoch || frame.phase() == Phase.IDLE) applied = null;
        current = frame;
        usable = !interrupted;
        return true;
    }

    void arbitrate(boolean blocked) {
        interrupted = blocked;
        // Freeing the incumbent does not reauthorize frames seen before or during its ownership.
        if (blocked) retire();
    }

    /** A newer server ledge frame supersedes an older wall arc on the same connection. */
    static boolean wallBlocks(Frame frame, long activeWallTick) {
        return activeWallTick >= frame.tick();
    }

    void retire() {
        usable = false;
        applied = null;
    }

    void clear() {
        current = null;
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

    @Nullable Frame endpoint(Vec3 feet) {
        if (!usable || current == null || current.phase() == Phase.IDLE) return null;
        if (current.phase() == Phase.RELEASE && (applied == null || applied.phase() != Phase.HOLD)) {
            retire();
            return null;
        }
        if (current == applied && !current.feet().equals(feet)) {
            retire();
            return null;
        }
        return current;
    }

    void applied(Frame frame) {
        applied = frame;
    }

    private static boolean sameScope(Frame a, Frame b) {
        return a.actorId() == b.actorId() && a.actor().equals(b.actor())
                && a.dimension().equals(b.dimension()) && a.geometry().equals(b.geometry());
    }
}
