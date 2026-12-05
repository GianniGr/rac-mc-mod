package com.github.giannigr.racmc.gameplay.collision;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source-rate pull-up arc to a receiving centre established by the live actor. */
final class Rac1LedgeClimb {
    private static final int TAKEOFF_KEY = 10;
    private static final double GRAVITY = 25;
    private static final double LAUNCH_SPEED = 10; // sqrt(2 * 25 * 2): two source units of rise.

    private final double scale;
    private final Vec3 landing;
    private int key;

    Rac1LedgeClimb(double scale, Vec3 landing) {
        this.scale = scale;
        this.landing = landing;
    }

    Vec3 landing() { return landing; }

    /**
     * The receiving centre can be inset from the retail capsule's landing point. Carry the bounded
     * forward speed until that centre is reached, but never start crossing before the feet clear the lip.
     * Null means the arc can no longer reach the verified receiver.
     */
    @Nullable Vec3 next(Vec3 feet, double lipY) {
        if (key++ < TAKEOFF_KEY) return Vec3.ZERO;
        double rate = Rac1LedgeProbe.SOURCE_RATE;
        double elapsed = (key - TAKEOFF_KEY - 1) / rate;
        double y = (LAUNCH_SPEED - GRAVITY * (elapsed + .5 / rate)) * scale / rate;
        var toward = new Vec3(landing.x - feet.x, 0, landing.z - feet.z);
        double rise = Math.max(lipY, landing.y);
        boolean atReceiver = TriangleMovement.reaches(toward, Vec3.ZERO);
        if (y < 0 && feet.y + y <= rise && !atReceiver) return null;
        if (y < 0) y = Math.max(y, landing.y - feet.y);
        // Respect both ends of a descending segment: Entity.move resolves Y before horizontal.
        if (Math.min(feet.y, feet.y + y) <= rise + 1e-5 || atReceiver) return new Vec3(0, y, 0);
        double speed = 2 * Math.clamp((key - 13) / 14.0, 0.0, 1.0) * scale / rate;
        var forward = toward.lengthSqr() > speed * speed ? toward.normalize().scale(speed) : toward;
        return forward.add(0, y, 0);
    }
}
