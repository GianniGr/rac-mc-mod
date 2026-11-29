package com.github.giannigr.racmc.ship;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Bounded control intent; nothing on the wire can describe a transform or velocity. */
final class ShipFlight {
    static final int FORWARD = 1, BRAKE = 2, LEFT = 4, RIGHT = 8, UP = 16, SNEAK = 32;
    static final int ACTIVE = 64, EXIT_PRESS = 128, BOOST_HELD = 256, RESET_CRUISE = 512;
    static final int BOOST_PRESS = 1024;
    static final int BOOST_SELECTED = 2048; // server-only resolved state, never accepted from the wire
    static final int MAX_MOUSE_TURN = 600; // hundredths of a degree per axis and control frame
    static final float MAX_PITCH = 7F;
    static final double MAX_TRAVEL_PITCH = 27;
    static final double NORMAL_SPEED = .40, BOOST_SPEED = 1.50;
    static final double MAX_CLIMB = .18, MAX_DESCENT = .14;
    static final int FRESH_TICKS = 4;

    record MouseTurn(int yaw, int pitch) {
        static final MouseTurn NONE = new MouseTurn(0, 0);
    }

    record Step(float yaw, float pitch, float turn, Vec3 velocity, boolean forward, boolean boost) {
        boolean deliveredForward(Vec3 moved) {
            double heading = Math.toRadians(yaw);
            return forward && moved.z * Math.cos(heading) - moved.x * Math.sin(heading) > 1e-7;
        }
    }

    static boolean valid(int flags, MouseTurn mouse) {
        return (flags & ~(BOOST_SELECTED - 1)) == 0 && (flags == 0 || (flags & ACTIVE) != 0)
                && ((flags & EXIT_PRESS) == 0 || (flags & SNEAK) != 0)
                && ((flags & BOOST_PRESS) == 0 || (flags & BOOST_HELD) != 0)
                && Math.abs((long) mouse.yaw) <= MAX_MOUSE_TURN && Math.abs((long) mouse.pitch) <= MAX_MOUSE_TURN
                && ((flags & ACTIVE) != 0 || mouse.equals(MouseTurn.NONE));
    }

    static Step step(int flags, MouseTurn mouse, float yaw, float pitch, Vec3 previous, boolean grounded,
                     boolean clearForCruise, boolean cruise) {
        float turn = grounded ? 0F : mouse.yaw != 0
                ? mouse.yaw / 100F : 3.5F * (held(flags, RIGHT) - held(flags, LEFT));
        if (!grounded) yaw = Mth.wrapDegrees(yaw + turn);
        // Use Minecraft's pitch sign: positive is nose down. Ground, guards and stale input level the hull.
        pitch = clearForCruise && !grounded && (flags & (ACTIVE | RESET_CRUISE)) == ACTIVE
                ? Mth.clamp(pitch + mouse.pitch / 100F, -MAX_PITCH, MAX_PITCH) : 0F;
        int lift = held(flags, UP) - (grounded ? 0 : held(flags, SNEAK));
        boolean thrust = cruise && clearForCruise && !grounded && (flags & (BRAKE | SNEAK)) == 0;
        boolean boost = thrust && (flags & BOOST_SELECTED) != 0;
        double heading = Math.toRadians(yaw);
        double speed = thrust ? (boost ? BOOST_SPEED : NORMAL_SPEED) : 0;
        double vertical = lift > 0 ? MAX_CLIMB : lift < 0 ? -MAX_DESCENT : 0;
        if (thrust && (flags & (UP | SNEAK)) == 0) {
            // Stronger travel authority without enlarging the tested visual/cockpit envelope.
            double slope = Math.toRadians(pitch * MAX_TRAVEL_PITCH / MAX_PITCH);
            vertical = Math.clamp(-Math.sin(slope) * speed, -MAX_DESCENT, MAX_CLIMB);
            speed *= Math.cos(slope);
        }
        double rate = thrust ? 0.27 : 0.65;
        double x = clearForCruise ? Mth.lerp(rate, previous.x, -Math.sin(heading) * speed) : 0;
        double z = clearForCruise ? Mth.lerp(rate, previous.z, Math.cos(heading) * speed) : 0;
        double horizontalSpeedSquared = x * x + z * z;
        if (horizontalSpeedSquared > BOOST_SPEED * BOOST_SPEED) {
            double limit = BOOST_SPEED / Math.sqrt(horizontalSpeedSquared);
            x *= limit;
            z *= limit;
        }
        double y = Mth.clamp(Mth.lerp(0.42, previous.y, vertical), -MAX_DESCENT, MAX_CLIMB);
        return new Step(yaw, pitch, turn, new Vec3(deadband(x), deadband(y), deadband(z)), thrust, boost);
    }

    private static double deadband(double v) {
        return Math.abs(v) < 0.004 ? 0 : v;
    }

    private static int held(int flags, int key) {
        return (flags & key) == 0 ? 0 : 1;
    }

    /** Cruise starts only after an observed W release and a subsequent eligible press. */
    static final class Cruise {
        private boolean armed;
        private boolean engaged;
        private boolean boosted;

        boolean update(int flags, boolean clearForCruise) {
            if ((flags & ACTIVE) == 0) {
                stop();
                return false;
            }
            boolean forward = (flags & FORWARD) != 0;
            if (!clearForCruise || (flags & (BRAKE | SNEAK | RESET_CRUISE)) != 0) {
                engaged = false;
            } else if (forward && armed) {
                engaged = true;
            }
            armed = !forward;
            if (!engaged) boosted = false;
            else if ((flags & BOOST_PRESS) != 0) boosted = !boosted;
            return engaged;
        }

        boolean boosted() { return boosted; }

        void stop() {
            armed = false;
            engaged = false;
            boosted = false;
        }
    }

    /** No debounce state survives an occupancy change. Ordinary movement and exit have separate gates. */
    static final class Input {
        private long last = Long.MIN_VALUE;
        private int sequence;
        private int controlEpoch;
        private int flags;
        private int armedGround;
        private int exitGround;
        private long exitAt;
        private MouseTurn mouse = MouseTurn.NONE;
        private boolean cruiseReset;

        boolean accept(int seq, int clientGround, int serverGround, int value, MouseTurn turn, int epoch, long tick) {
            if (!valid(value, turn) || tick <= last || seq <= sequence) return false;
            // A new packet can arrive before tick() samples the first stale game tick.
            int previous = fresh(tick);
            boolean continuous = previous != 0 && epoch == controlEpoch;
            cruiseReset |= !continuous || (value & ACTIVE) == 0;
            if (!continuous || seq != sequence + 1 || (previous & BOOST_HELD) != 0
                    || (value & (BRAKE | SNEAK | RESET_CRUISE)) != 0) {
                value &= ~BOOST_PRESS;
            }
            if (!continuous) {
                armedGround = 0;
                exitGround = 0;
            }
            boolean eligible = serverGround != 0 && clientGround == serverGround && (value & ACTIVE) != 0;
            if (!eligible) {
                armedGround = 0;
                exitGround = 0;
            } else if ((value & SNEAK) == 0) {
                // An accepted release with the current server-issued ground token arms the next press.
                armedGround = serverGround;
            } else {
                if ((value & EXIT_PRESS) != 0 && armedGround == serverGround
                        && seq == sequence + 1 && continuous && (previous & SNEAK) == 0) {
                    exitGround = serverGround;
                    exitAt = tick;
                }
                armedGround = 0;
            }
            sequence = seq;
            controlEpoch = epoch;
            flags = value;
            mouse = turn;
            last = tick;
            return true;
        }

        int fresh(long tick) {
            return last != Long.MIN_VALUE && tick >= last && tick - last <= FRESH_TICKS ? flags : 0;
        }

        boolean consumeExit(long tick, int groundSerial) {
            boolean requested = groundSerial != 0 && exitGround == groundSerial
                    && tick >= exitAt && tick - exitAt <= FRESH_TICKS;
            exitGround = 0;
            return requested;
        }

        MouseTurn consumeMouse(long tick) {
            MouseTurn turn = fresh(tick) != 0 ? mouse : MouseTurn.NONE;
            mouse = MouseTurn.NONE;
            return turn;
        }

        int consumeFlightFlags(long tick) {
            int current = fresh(tick);
            flags &= ~BOOST_PRESS;
            return current;
        }

        boolean consumeCruiseReset() {
            boolean reset = cruiseReset;
            cruiseReset = false;
            return reset;
        }

        void clearIntent() {
            // A rolled-back exit can return to piloting with the same seat session.
            // Retire the previous intent without reopening its packet sequence.
            flags = 0;
            mouse = MouseTurn.NONE;
            armedGround = 0;
            exitGround = 0;
            cruiseReset = true;
        }

        void clearSteering() {
            flags &= ~(LEFT | RIGHT);
            mouse = MouseTurn.NONE;
        }
    }
}
