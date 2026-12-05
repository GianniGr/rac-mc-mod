package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source-timed consequence shared by authority and prediction. */
final class NovalisWallJump {
    static final int WINDUP_STEPS = 9;
    private static final double SOURCE_RATE = 60.0;
    private static final double MAX_CHAIN_DOT = Math.cos(Math.toRadians(170));
    static final int FALL_HANDOFF_STEP = 80;

    record Face(int id, Vec3 inward) {}
    record State(int previousFace, int takeoffFace, boolean released, int age, double verticalStep) {}

    private final double planarStep;
    private final double scale;
    private final double windupStep;
    private final double gravityStep;
    private final double takeoffStep;
    private @Nullable Face lastContact;
    private @Nullable Face takeoff;
    private boolean released;
    private int age;
    private double verticalStep;

    NovalisWallJump() {
        this(NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
    }

    NovalisWallJump(double scale) {
        this.scale = scale;
        planarStep = 4.9 * scale / SOURCE_RATE;
        windupStep = -48 * scale / (SOURCE_RATE * SOURCE_RATE);
        gravityStep = 29 * scale / (SOURCE_RATE * SOURCE_RATE);
        takeoffStep = Math.sqrt(2 * 3.3 * scale * gravityStep);
    }

    boolean chained() {
        return takeoff != null;
    }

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
        if (!pressed || live == null || previous == null || live.inward().dot(previous.inward()) < .95
                || takeoff != null && (takeoff.inward().dot(live.inward()) > MAX_CHAIN_DOT || age < WINDUP_STEPS)) {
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

    boolean canCatchLedge(Vec3 accepted) {
        return takeoff != null && age > WINDUP_STEPS && !accepted.equals(Vec3.ZERO)
                && Rac1LedgeProbe.slowEnoughToCatch(verticalStep, scale, 1);
    }

    void handoffToLedge() {
        endArc();
        takeoff = null;
        lastContact = null;
    }

    Vec3 step() {
        if (!active()) return Vec3.ZERO;
        int frame = age++;
        if (frame < WINDUP_STEPS) return new Vec3(0, windupStep, 0);
        if (frame == WINDUP_STEPS) verticalStep = takeoffStep;
        verticalStep -= gravityStep;
        return takeoff.inward().scale(planarStep).add(0, verticalStep, 0);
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
