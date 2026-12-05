package com.github.giannigr.racmc.gameplay.hoverboard;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Source rates from ReRAC ae1e343 hero/hoverboard.rs, on R43's 0.75 block/unit scale. */
final class HoverboardMotion {
    static final int STEPS = 3;
    private static final double STEP_SECONDS = 1.0 / 60;
    private static final double SCALE = 0.75;
    static final double CRUISE = 15 * SCALE;
    private static final double EXTRA_BOOST = 11 * SCALE;
    private static final double GRAVITY = 22 * SCALE;
    private static final double SPEED_UP = 17 * SCALE;
    private static final double BOOST_UP = 20 * SCALE;
    private static final double BOOST_DOWN = 10 * SCALE;
    private static final double JUMP = 5.5 * SCALE;
    private static final double RAMP_JUMP = 14.7 * SCALE;
    private static final double HELD_LIFT = 0.59 * 60 * SCALE;
    private static final int MAX_PICKUP_TICKS = 180;
    // A one-second manual boost reserve for the standalone board. Rilgar's first race uses pickups.
    private static final int FREE_RIDE_FUEL = 20;

    private double speed;
    private double extra;
    private double vertical;
    private float turn;
    private float heading;
    private int rampWindow;
    private double slopeLift;
    private int jumpHold;
    private int jumpBuffer;
    private int landingLock;
    private int airSteps;
    private int pickup;
    private int fuel;
    private boolean boosting;
    private boolean rampJump;

    void reset(float yaw, boolean standalone) {
        speed = extra = vertical = 0;
        turn = 0;
        heading = yaw;
        rampWindow = jumpHold = jumpBuffer = landingLock = airSteps = pickup = 0;
        slopeLift = 0;
        fuel = standalone ? FREE_RIDE_FUEL : 0;
        boosting = false;
        rampJump = false;
    }

    void beginTick(HoverboardInput.Keys keys, boolean automatic) {
        if (keys.jumpPressed()) jumpBuffer = 9;
        if (!keys.active()) {
            jumpBuffer = 0;
            speed = extra = 0;
            turn = 0;
        }
        boolean driving = keys.active() && !keys.brake() && (automatic || keys.forward());
        boosting = driving && (pickup > 0 || keys.boost() && fuel > 0);
        if (pickup > 0) pickup--;
        else if (boosting) fuel--;
    }

    boolean advance(HoverboardInput.Keys keys, boolean grounded, boolean automatic) {
        boolean drive = keys.active() && !keys.brake() && (automatic || keys.forward());
        speed = approach(speed, drive ? CRUISE : 0, (drive ? SPEED_UP : 24 * SCALE) * STEP_SECONDS);
        extra = approach(extra, boosting ? EXTRA_BOOST : 0, (boosting ? BOOST_UP : BOOST_DOWN) * STEP_SECONDS);
        turn = (float) approach(turn, keys.steer(), 0.17);
        heading = Mth.wrapDegrees(heading + turn * (grounded ? 170 : 100) / 60);
        boolean jump = jumpBuffer > 0 && (grounded || airSteps < 4) && jumpHold == 0 && landingLock == 0;
        if (jump) {
            rampJump = rampWindow > 0 && speed > CRUISE * 0.5;
            vertical = (rampJump ? RAMP_JUMP : JUMP) + (rampWindow > 0 ? slopeLift : 0);
            jumpHold = rampJump ? -1 : 1;
            jumpBuffer = 0;
            rampWindow = 0;
        } else {
            vertical = Math.max(-18, (grounded ? 0 : vertical) - GRAVITY * STEP_SECONDS);
            if (jumpHold > 0 && jumpHold < 17 && (keys.jumpHeld() || jumpHold < 4)) {
                vertical += HELD_LIFT * STEP_SECONDS;
            }
            if (jumpHold > 0) jumpHold++;
        }
        if (rampWindow > 0) rampWindow--;
        if (jumpBuffer > 0) jumpBuffer--;
        if (landingLock > 0) landingLock--;
        return jump;
    }

    Vec3 displacement() {
        return Vec3.directionFromRotation(0, heading).scale((speed + extra) * STEP_SECONDS)
                .add(0, vertical * STEP_SECONDS, 0);
    }

    void contacts(boolean grounded, double requestedY, double movedY, boolean blocked) {
        if (grounded) {
            if (airSteps > 0 && jumpHold != 0) landingLock = 5;
            jumpHold = 0;
            rampJump = false;
            vertical = 0;
            // Small deck risers represent ramps; climbing a curb does not prime a ramp jump.
            if (!blocked && movedY > 0.04 && movedY <= HoverboardSpace.RAMP_STEP + 1.0E-6 && requestedY < 0) {
                rampWindow = 7;
                slopeLift = Math.min((speed + extra) * 0.5, movedY / STEP_SECONDS);
            }
        } else if (requestedY > 0 && movedY < requestedY - 1.0E-6) {
            jumpHold = -1;
            vertical = 0;
        }
        airSteps = grounded ? 0 : airSteps + 1;
        if (blocked) {
            speed *= 0.72;
            extra *= 0.72;
        }
    }

    void grantPickup(int ticks) { pickup += Math.min(ticks, MAX_PICKUP_TICKS - pickup); }
    void scrub(double fraction) { speed *= fraction; extra *= fraction; }
    float heading() { return heading; }
    float bank() { return turn * 18 * (float) Math.min(1, (speed + extra) / CRUISE); }
    boolean boosting() { return boosting; }
    boolean rampJump() { return rampJump; }

    private static double approach(double from, double to, double step) {
        return from + Mth.clamp(to - from, -step, step);
    }
}
