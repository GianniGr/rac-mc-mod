package com.github.giannigr.racmc.aridia;

import static com.github.giannigr.racmc.swingshot.SwingshotTarget.Kind.PULL;
import static com.github.giannigr.racmc.swingshot.SwingshotTarget.Kind.SWING;

import com.github.giannigr.racmc.swingshot.SwingshotTarget;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Unconditional gameplay placements from both verified L02 revisions. No support blocks are generated. */
public final class AridiaVersaTargets {
    public static final List<SwingshotTarget> ALL = List.of(
            target(629, PULL, 136.16592, 253, 34.999657),
            target(630, PULL, 110.200424, 290.8362, 40.325436),
            target(631, PULL, 109.93581, 307.72458, 41),
            target(632, PULL, 92.743866, 308, 45),
            target(633, PULL, 74.93352, 307.99994, 49),
            target(634, PULL, 55.353592, 261.73346, 56),
            target(635, PULL, 54.68763, 249.9737, 56),
            target(636, PULL, 55.293278, 233.73341, 55.297333),
            target(637, PULL, 96.41217, 217.20924, 60),
            target(638, PULL, 81.38954, 215.94434, 64),
            target(639, PULL, 98.0465, 274.07812, 68),
            target(701, SWING, 71, 280.07758, 53),
            target(702, SWING, 80.20642, 248.09203, 69),
            target(703, SWING, 72, 233, 58),
            target(704, SWING, 84, 233.09203, 58),
            target(705, SWING, 80.20642, 231.09203, 66),
            target(706, SWING, 136, 274, 39));

    private AridiaVersaTargets() {}

    private static SwingshotTarget target(int row, SwingshotTarget.Kind kind, double x, double y, double z) {
        Vec3 anchor = AridiaLevel.sourceToWorld(x, y, z);
        var identity = new SwingshotTarget.Identity(AridiaLevel.KEY, BlockPos.containing(anchor),
                new UUID(0xa21d1a02L, row));
        return new SwingshotTarget(identity, kind, anchor);
    }
}
