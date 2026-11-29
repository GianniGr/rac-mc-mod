package com.github.giannigr.racmc.ship;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Bounded control intent; nothing on the wire can describe a transform or velocity. */
final class ShipFlight {
    static final int FORWARD = 1, BRAKE = 2, LEFT = 4, RIGHT = 8, UP = 16, SNEAK = 32;
    static final int ACTIVE = 64, EXIT_PRESS = 128, BOOST_HELD = 256, RESET_CRUISE = 512;
    static final int MAX_MOUSE_YAW = 600; // hundredths of a degree per control frame
    static final double NORMAL_SPEED = .40, BOOST_SPEED = 1.50;
    static final double MAX_CLIMB = .18, MAX_DESCENT = .14;
    static final int FRESH_TICKS = 4;

    record Step(float yaw, float turn, Vec3 velocity, boolean forward, boolean boost) {
        boolean deliveredForward(Vec3 moved) {
            double heading = Math.toRadians(yaw);
            return forward && moved.z * Math.cos(heading) - moved.x * Math.sin(heading) > 1e-7;
        }
    }

    static boolean valid(int flags, int mouseYaw) {
        return (flags & ~1023) == 0 && (flags == 0 || (flags & ACTIVE) != 0)
                && ((flags & EXIT_PRESS) == 0 || (flags & SNEAK) != 0)
                && (mouseYaw == 0 || ((flags & ACTIVE) != 0 && Math.abs((long) mouseYaw) <= MAX_MOUSE_YAW));
    }

    static Step step(int flags, int mouseYaw, float yaw, Vec3 previous, boolean grounded,
                     boolean clearForCruise, boolean cruise) {
        float turn = mouseYaw != 0 ? mouseYaw / 100F : 3.5F * (held(flags, RIGHT) - held(flags, LEFT));
        yaw = Mth.wrapDegrees(yaw + turn);
        int lift = held(flags, UP) - (grounded ? 0 : held(flags, SNEAK));
        boolean thrust = cruise && clearForCruise && (flags & (BRAKE | SNEAK)) == 0;
        boolean boost = thrust && (flags & BOOST_HELD) != 0;
        double heading = Math.toRadians(yaw);
        double speed = thrust ? (boost ? BOOST_SPEED : NORMAL_SPEED) : 0;
        double vertical = lift > 0 ? MAX_CLIMB : lift < 0 ? -MAX_DESCENT : 0;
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
        return new Step(yaw, turn, new Vec3(deadband(x), deadband(y), deadband(z)), thrust, boost);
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
            return engaged;
        }

        void stop() {
            armed = false;
            engaged = false;
        }
    }

    /** No debounce state survives an occupancy change. Ordinary movement and exit have separate gates. */
    static final class Input {
        private long last = Long.MIN_VALUE;
        private int sequence;
        private int flags;
        private int armedGround;
        private int exitGround;
        private long exitAt;
        private int mouseYaw;
        private boolean cruiseReset;

        boolean accept(int seq, int clientGround, int serverGround, int value, int turn, long tick) {
            if (!valid(value, turn) || tick <= last || seq <= sequence) return false;
            // A new packet can arrive before tick() samples the first stale game tick.
            cruiseReset |= fresh(tick) == 0 || (value & ACTIVE) == 0;
            boolean eligible = serverGround != 0 && clientGround == serverGround && (value & ACTIVE) != 0;
            if (!eligible) {
                armedGround = 0;
                exitGround = 0;
            } else if ((value & SNEAK) == 0) {
                // An accepted release with the current server-issued ground token arms the next press.
                armedGround = serverGround;
            } else {
                if ((value & EXIT_PRESS) != 0 && armedGround == serverGround
                        && seq == sequence + 1 && fresh(tick) != 0 && (flags & SNEAK) == 0) {
                    exitGround = serverGround;
                    exitAt = tick;
                }
                armedGround = 0;
            }
            sequence = seq;
            flags = value;
            mouseYaw = turn;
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

        int consumeMouseYaw(long tick) {
            int turn = fresh(tick) != 0 ? mouseYaw : 0;
            mouseYaw = 0;
            return turn;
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
            mouseYaw = 0;
            armedGround = 0;
            exitGround = 0;
            cruiseReset = true;
        }
    }
}
