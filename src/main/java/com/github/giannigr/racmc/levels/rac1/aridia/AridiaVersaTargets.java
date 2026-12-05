package com.github.giannigr.racmc.levels.rac1.aridia;

import static com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind.PULL;
import static com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind.SWING;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets.Entry;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget;
import java.util.List;

/** Unconditional gameplay placements from both verified L02 revisions. No support blocks are generated. */
public final class AridiaVersaTargets {
    public static final AuthoredVersaTargets PLACEMENTS = new AuthoredVersaTargets(
            Rac1ArtLevel.ARIDIA, AridiaLevel.ORIGINAL_COLLISION, 0xa21d1a02L, AridiaLevel::sourceToWorld, List.of(
                    new Entry(629, PULL, 136.16592, 253, 34.999657),
                    new Entry(630, PULL, 110.200424, 290.8362, 40.325436),
                    new Entry(631, PULL, 109.93581, 307.72458, 41),
                    new Entry(632, PULL, 92.743866, 308, 45),
                    new Entry(633, PULL, 74.93352, 307.99994, 49),
                    new Entry(634, PULL, 55.353592, 261.73346, 56),
                    new Entry(635, PULL, 54.68763, 249.9737, 56),
                    new Entry(636, PULL, 55.293278, 233.73341, 55.297333),
                    new Entry(637, PULL, 96.41217, 217.20924, 60),
                    new Entry(638, PULL, 81.38954, 215.94434, 64),
                    new Entry(639, PULL, 98.0465, 274.07812, 68),
                    new Entry(701, SWING, 71, 280.07758, 53),
                    new Entry(702, SWING, 80.20642, 248.09203, 69),
                    new Entry(703, SWING, 72, 233, 58),
                    new Entry(704, SWING, 84, 233.09203, 58),
                    new Entry(705, SWING, 80.20642, 231.09203, 66),
                    new Entry(706, SWING, 136, 274, 39)));
    public static final List<SwingshotTarget> ALL = PLACEMENTS.targets();

    private AridiaVersaTargets() {}
}
