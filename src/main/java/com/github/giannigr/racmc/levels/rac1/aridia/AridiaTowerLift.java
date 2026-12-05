package com.github.giannigr.racmc.levels.rac1.aridia;

import net.minecraft.world.phys.Vec3;

/** Source binding for L02 row 564. Kept outside the admitted platform list. */
public final class AridiaTowerLift {
    public static final int PLACEMENT = 564;
    public static final int SOURCE_CLASS = 651;
    public static final double MAX_SOURCE_UNITS_PER_SECOND = 6;
    public static final double SOURCE_ACCELERATION = 12; // source units / second squared before braking
    static final double LOWER_Z = 25.75;
    static final double UPPER_Z = 61.25;

    private AridiaTowerLift() {}

    /** Cylinder 0 endpoints with the original +0.5 deck offset; the lift starts at the upper stop. */
    public static Vec3 stop(boolean upper) {
        return center(upper ? UPPER_Z : LOWER_Z);
    }

    static Vec3 center(double sourceHeight) {
        return AridiaLevel.sourceToWorld(124, 274, sourceHeight);
    }

    /** Geometry for the authored call input after the lift has completed its first descent. */
    public static boolean withinOppositeDock(boolean liftAtUpper, Vec3 feet) {
        var offset = feet.subtract(stop(!liftAtUpper));
        return offset.horizontalDistanceSqr() < 20 * 20 && Math.abs(offset.y) < 1;
    }
}
