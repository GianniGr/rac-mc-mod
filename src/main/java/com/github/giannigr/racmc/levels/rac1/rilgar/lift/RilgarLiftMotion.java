package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import net.minecraft.world.phys.Vec3;

/** Source-clock state of the authored L05 class-877 scripted carrier. One step is one 60 Hz task tick. */
public final class RilgarLiftMotion {
    private static final float DT = 1f / 60;
    private static final float PI = (float) Math.PI;
    private static final float FADE_STEP = Float.intBitsToFloat(0x3e083127);
    private static final float ARRIVAL_VELOCITY = Float.intBitsToFloat(0x3aa3d70a);
    private static final double BLOCKS = RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;

    public enum Lift {
        DISTRICT(1323, 292, 71), PLAZA(1324, 293, 73), SEWER(1327, 650, 69);

        public final int row;
        public final int uid;
        public final int cuboid;

        Lift(int row, int uid, int cuboid) {
            this.row = row;
            this.uid = uid;
            this.cuboid = cuboid;
        }
    }

    public record Route(Lift lift, float x, float y, float bottom, float top, float homeYaw, float targetYaw) {
        public Route {
            if (lift == null || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(bottom)
                    || !Float.isFinite(top) || top <= bottom || !angle(homeYaw) || !angle(targetYaw)) {
                throw new IllegalArgumentException("Invalid class-877 route");
            }
        }

        public float signedTurn() {
            return wrap(targetYaw - homeYaw);
        }

        public Pose pose(float progress) {
            float height = (top - bottom) * progress + bottom;
            return new Pose(RilgarCourseTransform.sourceToWorld(x, y, height), wrap(unwrappedYaw(progress)));
        }

        float unwrappedYaw(float progress) {
            return homeYaw + signedTurn() * progress;
        }

        boolean call(Input input, boolean atTop) {
            double oppositeY = pose(atTop ? 0 : 1).pivot.y;
            return input.grounded && Math.abs(input.feet.y - oppositeY) < 2 * BLOCKS
                    && input.distance > 5 * BLOCKS && input.distance < 32 * BLOCKS;
        }
    }

    /** Anchor for collision, rendering and local point conversion; local triples are world-axis block units. */
    public record Pose(Vec3 pivot, double yaw) {
        public Vec3 worldPoint(Vec3 local) {
            double cos = Math.cos(yaw);
            double sin = Math.sin(yaw);
            return pivot.add(cos * local.x + sin * local.z, local.y, cos * local.z - sin * local.x);
        }

        public Vec3 localPoint(Vec3 world) {
            Vec3 offset = world.subtract(pivot);
            double cos = Math.cos(yaw);
            double sin = Math.sin(yaw);
            return new Vec3(cos * offset.x - sin * offset.z, offset.y, cos * offset.z + sin * offset.x);
        }
    }

    public enum Phase { INITIAL, IDLE, FADING, MOVING, ALIGHT }

    public record State(Phase phase, boolean up, boolean cutaway, float progress, float velocity, float fade, int timer) {
        public State {
            // On a cutaway reversal the source brakes its retained arrival velocity before
            // accelerating back. The longest verified rise can momentarily overrun a stop.
            float overrun = phase == Phase.MOVING ? .04f : 0;
            boolean settled = phase == Phase.ALIGHT || phase == Phase.IDLE || phase == Phase.FADING;
            float settledStop = phase == Phase.FADING ? (up ? 0 : 1) : (up ? 1 : 0);
            if (phase == null || !(progress >= -overrun && progress <= 1 + overrun) || !(Math.abs(velocity) <= DT)
                    || !(fade >= 0 && fade <= 1) || timer < 0 || timer > 120 || phase != Phase.ALIGHT && timer != 0
                    || (phase == Phase.FADING || phase == Phase.ALIGHT) && !cutaway
                    || (phase == Phase.INITIAL || phase == Phase.IDLE) && cutaway
                    || settled && (Math.abs(progress - settledStop) >= .01f || Math.abs(velocity) > ARRIVAL_VELOCITY)) {
                throw new IllegalArgumentException("Invalid class-877 state");
            }
        }

        public static State initial(float progress, float velocity) {
            return new State(Phase.INITIAL, false, false, progress, velocity, 0, 0);
        }
    }

    /** Qualification comes from an exact loaded support query, never from proximity alone. */
    record Input(Vec3 feet, double distance, boolean grounded, boolean onThisDeck) {
        boolean middle() {
            return onThisDeck && grounded && distance < .5 * BLOCKS;
        }
    }

    private RilgarLiftMotion() {}

    static State advance(Route route, State old, Input input) {
        return switch (old.phase) {
            case INITIAL -> next(old, Phase.MOVING, false, false, 0, 0);
            case IDLE -> {
                if (input.middle()) yield next(old, Phase.FADING, !old.up, true, 0, 0);
                if (route.call(input, old.up)) yield next(old, Phase.MOVING, !old.up, false, 0, 0);
                yield old;
            }
            case FADING -> {
                float fade = Math.min(1, old.fade + FADE_STEP);
                yield next(old, fade == 1 ? Phase.MOVING : Phase.FADING, old.up, true, fade, 0);
            }
            case MOVING -> spring(route, old);
            case ALIGHT -> alight(old, input);
        };
    }

    private static State next(State old, Phase phase, boolean up, boolean cutaway, float fade, int timer) {
        return new State(phase, up, cutaway, old.progress, old.velocity, fade, timer);
    }

    private static State alight(State old, Input input) {
        int timer = old.timer;
        if (timer > 0 && (timer > 30 || input.distance > .5 * BLOCKS)) timer--;
        if (!input.onThisDeck) return next(old, Phase.IDLE, old.up, false, 0, 0);
        if (timer == 0 && input.middle()) return next(old, Phase.MOVING, !old.up, true, old.fade, 0);
        return next(old, Phase.ALIGHT, old.up, true, old.fade, timer);
    }

    private static State spring(Route route, State old) {
        float target = old.up ? 1 : 0;
        float accel = DT * DT;
        float max = DT;
        float fade = old.fade;
        if (old.cutaway) {
            float k = 1f / (route.top - route.bottom);
            accel = DT * DT * 6 * k;
            max = DT * 6 * k;
            fade = Math.max(0, fade - FADE_STEP);
        }
        float progress = old.progress;
        float velocity = old.velocity;
        float distance = target - progress;
        if (velocity * distance < 0 || distance == 0) {
            velocity += Math.clamp(-velocity, -accel, accel);
            progress += velocity;
        } else {
            float stop = velocity * velocity / accel * .5f;
            if (Math.abs(distance) < stop) {
                float brake = stop < Math.abs(distance) + Math.abs(velocity) ? accel : accel * 1.1f;
                velocity += Math.clamp(-velocity, -brake, brake);
            } else {
                float speed = Math.min((float) Math.sqrt(Math.abs(2 * accel * distance)), max);
                velocity += Math.clamp(Math.copySign(speed, distance) - velocity, -accel, accel);
            }
            progress = Math.abs(distance) <= Math.abs(velocity) ? target : progress + velocity;
        }
        if (Math.abs(progress - target) >= .01f) {
            return new State(Phase.MOVING, old.up, old.cutaway, progress, velocity, fade, 0);
        }
        velocity = Math.clamp(velocity, -ARRIVAL_VELOCITY, ARRIVAL_VELOCITY);
        return new State(old.cutaway ? Phase.ALIGHT : Phase.IDLE, old.up, old.cutaway, progress,
                velocity, fade, old.cutaway ? 120 : 0);
    }

    private static boolean angle(float angle) {
        return angle >= -PI && angle <= PI;
    }

    private static float wrap(float angle) {
        if (angle >= PI) return (angle - PI) - PI;
        if (angle < -PI) return (angle + PI) + PI;
        return angle;
    }
}
