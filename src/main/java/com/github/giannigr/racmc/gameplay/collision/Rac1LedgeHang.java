package com.github.giannigr.racmc.gameplay.collision;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source-clock grab and ordinary hang inputs. Every displacement is a request for the live actor sweep. */
public final class Rac1LedgeHang {
    private static final int DROP_LOCKOUT = 10;
    private static final int DROP_JUMP_BUFFER = 9;
    private static final int CLIMB_JUMP_BUFFER = 17;
    private static final double GRAB_END_KEY = 13.5;

    public enum Action { NONE, HOLD, DROP, CLIMB }

    public record Controls(boolean jumpDown, boolean crouchDown, boolean backIntent,
                           boolean forwardDown, boolean leftDown, boolean rightDown) {
        public Controls(boolean jumpDown, boolean crouchDown, boolean backIntent) {
            this(jumpDown, crouchDown, backIntent, false, false, false);
        }
    }

    /** Clip 0x20 enters the hang, 0x21 idles, and 0x22 is the subsequent climb phase. */
    public record Step(Action action, Vec3 displacement, int sequence, int key,
                       @Nullable Rac1LedgeProbe.Contact anchor) {}

    private static final Step NONE = new Step(Action.NONE, Vec3.ZERO, 0, 0, null);
    private @Nullable Rac1LedgeProbe.Contact anchor;
    private int grabKey;
    private int hangKey;
    private int lockout;
    private int jumpAge = CLIMB_JUMP_BUFFER + 1;
    private boolean jumpDown = true;
    private boolean crouchDown = true;
    private long lastSourceStep = -1;

    @Nullable Rac1LedgeProbe.Contact anchor() {
        return anchor;
    }

    void continueOn(Rac1LedgeProbe.Contact contact) {
        anchor = contact;
    }

    void cancel() {
        release(Action.DROP);
        clearControls();
    }

    void clearControls() {
        jumpAge = CLIMB_JUMP_BUFFER + 1;
        jumpDown = true;
        crouchDown = true;
    }

    /**
     * Call once per resolved source step per actor on fresh ordinary controls. The owner validates
     * the new contact or rechecks the existing anchor in this step before passing anchorLive.
     * A failed recheck releases the pose without transferring it to a different edge.
     */
    public Step step(Rac1LedgeProbe.Sample sample, @Nullable Rac1LedgeProbe.Contact contact,
                     boolean anchorLive, boolean eligible, Controls controls) {
        return step(sample.pose(), sample, contact, anchorLive, eligible, controls, 1);
    }

    Step observeNative(Rac1LedgeProbe.Sample sample, @Nullable Rac1LedgeProbe.Contact contact,
                       boolean anchorLive, Controls controls) {
        return step(sample.pose(), sample, contact, anchorLive, true, controls, 3);
    }

    Step continueAt(Rac1LedgeProbe.Pose pose, Controls controls) {
        return step(pose, null, null, true, true, controls, 1);
    }

    private Step step(Rac1LedgeProbe.Pose pose, @Nullable Rac1LedgeProbe.Sample sample,
                      @Nullable Rac1LedgeProbe.Contact contact, boolean anchorLive, boolean eligible, Controls controls,
                      int sourceStepsPerMove) {
        if (pose.sourceStep() <= lastSourceStep) return NONE;
        lastSourceStep = pose.sourceStep();
        boolean crouchPressed = controls.crouchDown() && !crouchDown;
        boolean jumpPressed = controls.jumpDown() && !jumpDown;
        jumpDown = controls.jumpDown();
        crouchDown = controls.crouchDown();
        if (lockout > 0) lockout--;
        if (!eligible) {
            jumpAge = CLIMB_JUMP_BUFFER + 1;
            return anchor == null ? NONE : release(Action.DROP);
        }
        jumpAge = jumpPressed ? 0 : Math.min(CLIMB_JUMP_BUFFER + 1, jumpAge + 1);
        if (anchor == null) {
            if (lockout > 0 || sample == null || contact == null || !anchorLive
                    || !contact.matches(sample) || !contact.isCurrent(pose)) return NONE;
            anchor = contact;
            double slow = 3.5 * anchor.blocksPerUnit() * sourceStepsPerMove / Rac1LedgeProbe.SOURCE_RATE;
            grabKey = sample.resolvedStep().horizontalDistance() <= slow ? 1 : 0;
            hangKey = 0;
        } else if (!anchorLive || !anchor.isCurrent(pose)) {
            return release(Action.DROP);
        }
        if (grabKey > GRAB_END_KEY) {
            if (crouchPressed || controls.backIntent() && jumpAge <= DROP_JUMP_BUFFER) return release(Action.DROP);
            if (jumpAge <= CLIMB_JUMP_BUFFER) return release(Action.CLIMB);
        }
        var toward = anchor.geometry().hangFeet().subtract(pose.feet());
        double limit = 4 * anchor.blocksPerUnit() / Rac1LedgeProbe.SOURCE_RATE;
        var request = toward.lengthSqr() > limit * limit ? toward.normalize().scale(limit) : toward;
        return grabKey <= GRAB_END_KEY
                ? new Step(Action.HOLD, request, 0x20, grabKey++, anchor)
                : new Step(Action.HOLD, request, 0x21, hangKey++, anchor);
    }

    private Step release(Action action) {
        var leaving = anchor;
        anchor = null;
        jumpAge = CLIMB_JUMP_BUFFER + 1;
        if (action == Action.DROP) lockout = DROP_LOCKOUT;
        return new Step(action, Vec3.ZERO, action == Action.CLIMB ? 0x22 : 0, 0, leaving);
    }
}
