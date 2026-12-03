package com.github.giannigr.racmc.novalis.traversal;

import com.github.giannigr.racmc.novalis.NovalisLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source-timed consequence shared by authority and prediction; contacts must come from the live route. */
final class NovalisWallJump {
    static final int WINDUP_STEPS = 9;
    private static final double SCALE = NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final double SOURCE_RATE = 60.0;
    private static final double PLANAR_STEP = 4.9 * SCALE / SOURCE_RATE;
    private static final double WINDUP_STEP = -48 * SCALE / (SOURCE_RATE * SOURCE_RATE);
    private static final double GRAVITY_STEP = 29 * SCALE / (SOURCE_RATE * SOURCE_RATE);
    private static final double TAKEOFF_STEP = Math.sqrt(2 * 3.3 * SCALE * GRAVITY_STEP);
    static final int FALL_HANDOFF_STEP = 80;

    record Face(int id, Vec3 inward) {}
    record State(int previousFace, int takeoffFace, boolean released, int age, double verticalStep) {}

    private @Nullable Face lastContact;
    private @Nullable Face takeoff;
    private boolean released;
    private int age;
    private double verticalStep;

    State state() {
        return new State(lastContact == null ? -1 : lastContact.id(), takeoff == null ? -1 : takeoff.id(),
                released, age, verticalStep);
    }

    void restore(State state, WallJumpRoutes.Route route) {
        lastContact = route.face(state.previousFace());
        takeoff = route.face(state.takeoffFace());
        released = state.released();
        age = state.age();
        verticalStep = state.verticalStep();
    }

    /**
     * The previous sample must already have been in contact. This deliberately does not buffer a
     * press before contact, including a press sampled on the first contact tick.
     */
    boolean input(@Nullable Face live, boolean jump, boolean grounded, boolean compatible) {
        boolean pressed = jump && released;
        released = !jump;
        var previous = lastContact;
        lastContact = compatible && !grounded ? live : null;
        if (grounded || !compatible) {
            endArc();
            if (grounded) takeoff = null;
            return false;
        }
        if (!pressed || live == null || previous == null || live.id() != previous.id()
                || takeoff != null && (takeoff.id() == live.id() || age < WINDUP_STEPS)) {
            return false;
        }
        takeoff = live;
        age = 0;
        verticalStep = 0;
        return true;
    }

    void suppressInput() {
        released = false;
        lastContact = null;
    }

    boolean active() {
        return takeoff != null && age < FALL_HANDOFF_STEP;
    }

    Vec3 step() {
        if (!active()) return Vec3.ZERO;
        int frame = age++;
        if (frame < WINDUP_STEPS) return new Vec3(0, WINDUP_STEP, 0);
        if (frame == WINDUP_STEPS) verticalStep = TAKEOFF_STEP;
        verticalStep -= GRAVITY_STEP;
        return takeoff.inward().scale(PLANAR_STEP).add(0, verticalStep, 0);
    }

    void resolved(Vec3 requested, Vec3 accepted, boolean grounded) {
        if (grounded) {
            endArc();
            takeoff = null;
        } else if (requested.y > 0 && accepted.y < requested.y - 1e-5) {
            verticalStep = Math.min(0, accepted.y);
        }
    }

    private void endArc() {
        age = FALL_HANDOFF_STEP;
        verticalStep = 0;
    }
}
