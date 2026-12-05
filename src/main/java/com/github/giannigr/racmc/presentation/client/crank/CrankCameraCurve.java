package com.github.giannigr.racmc.presentation.client.crank;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCrankArt;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import net.minecraft.world.phys.Vec3;

/** Source mode-3 swing, sampled on the source clock and interpolated for display. */
public final class CrankCameraCurve {
    private static final double STEP = 1.0 / 60;
    private static final int SWING_STEPS = 180;
    private static final double SWING_LIMIT = Math.toRadians(20);
    private static final double TURN = 2 * Math.PI;
    private static final double RETURN_RATE = .01;
    private final Pose destination;
    private final double startSlope;
    private final double endSlope;
    private Vec3 anchor;
    private Orbit orbit;
    private Pose current;
    private Pose previous;
    private int steps;

    public CrankCameraCurve(Pose initial, Vec3 feet, NovalisCrankArt.Camera camera) {
        destination = new Pose(NovalisLevel.sourceToWorld(camera.x(), camera.y(), camera.z()),
                wrap(-camera.yaw() - Math.PI / 2), camera.pitch(), camera.roll());
        startSlope = camera.startSlope();
        endSlope = camera.endSlope();
        anchor = feet;
        orbit = Orbit.relative(initial.eye(), anchor);
        current = previous = initial;
    }

    /** Call on the accepted clock with the latest accepted feet; never advance from frame delta. */
    public void advance(double elapsedSeconds, Vec3 feet) {
        if (!Double.isFinite(elapsedSeconds)) return;
        int next = (int) Math.clamp(Math.floor(elapsedSeconds / STEP + 1e-8), 0, SWING_STEPS);
        while (steps < next) {
            previous = current;
            if (++steps == SWING_STEPS) {
                current = destination;
                break;
            }
            double t = (double) steps / SWING_STEPS;
            double ease = eased(t);
            Orbit goal = Orbit.relative(destination.eye(), feet);
            double swing = wrap(goal.bearing - orbit.bearing);
            double facing = wrap(current.yaw() - destination.yaw());
            double bearing;
            if (Math.abs(swing) > SWING_LIMIT && Math.abs(facing) > SWING_LIMIT && swing * facing < 0) {
                bearing = orbit.bearing + Math.copySign(Math.abs(goal.bearing - orbit.bearing), facing) * ease;
            } else {
                bearing = wrap(orbit.bearing + swing * ease);
            }
            // The curve takes the adjacent values H(start, 0, 1, end), not direct tangents.
            double distanceWeight = t * t * (3 - 2 * t)
                    + t * (1 - t) * ((1 - startSlope) * (1 - t) - endSlope * t);
            orbit = new Orbit(bearing,
                    lerp(orbit.elevation, goal.elevation, ease),
                    lerp(orbit.distance, goal.distance, distanceWeight));
            anchor = anchor.lerp(feet, ease);
            current = new Pose(orbit.position(anchor), angle(current.yaw(), destination.yaw(), ease),
                    angle(current.pitch(), destination.pitch(), ease), angle(current.roll(), destination.roll(), ease));
        }
    }

    /** Fraction of one source step, for display only. */
    public Pose sample(double fraction) {
        return steps == SWING_STEPS ? destination : previous.lerp(current, Math.clamp(fraction, 0, 1));
    }

    public Pose acceptedPose() {
        return current;
    }

    /** The follow camera's progress advances .01 per source step and is cosine eased. */
    public static Pose returning(Pose from, Pose normal, double elapsedSeconds) {
        if (!(elapsedSeconds > 0)) return from;
        double progress = elapsedSeconds * RETURN_RATE / STEP;
        return progress >= 1 ? normal : from.lerp(normal, eased(progress));
    }

    private static double eased(double t) {
        return (1 - Math.cos(Math.PI * t)) / 2;
    }

    private static double wrap(double angle) {
        return Math.IEEEremainder(angle, TURN);
    }

    private static double angle(double from, double to, double weight) {
        return wrap(from + wrap(to - from) * weight);
    }

    private static double lerp(double from, double to, double weight) {
        return from + (to - from) * weight;
    }

    /** World position and Minecraft yaw/pitch/roll in radians. */
    public record Pose(Vec3 eye, double yaw, double pitch, double roll) {
        /** Render-only horizon roll in degrees; steering still uses the sampled yaw. */
        public float displayRoll(boolean reducedMotion) {
            return reducedMotion ? 0 : (float) Math.toDegrees(roll);
        }

        private Pose lerp(Pose to, double weight) {
            return new Pose(eye.lerp(to.eye, weight), angle(yaw, to.yaw, weight),
                    angle(pitch, to.pitch, weight), angle(roll, to.roll, weight));
        }
    }

    private record Orbit(double bearing, double elevation, double distance) {
        static Orbit relative(Vec3 eye, Vec3 anchor) {
            Vec3 offset = eye.subtract(anchor);
            return new Orbit(Math.atan2(-offset.z, offset.x),
                    Math.atan2(offset.y, offset.horizontalDistance()), offset.length());
        }

        Vec3 position(Vec3 anchor) {
            double horizontal = distance * Math.cos(elevation);
            return anchor.add(horizontal * Math.cos(bearing), distance * Math.sin(elevation),
                    -horizontal * Math.sin(bearing));
        }
    }
}
