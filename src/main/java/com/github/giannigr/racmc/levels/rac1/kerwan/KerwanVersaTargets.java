package com.github.giannigr.racmc.levels.rac1.kerwan;

import static com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind.PULL;
import static com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind.SWING;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets.Entry;
import java.util.List;

/** L03 Helga return placements verified in the R42 NTSC-U and PAL censuses. */
public final class KerwanVersaTargets {
    public static final AuthoredVersaTargets PLACEMENTS = new AuthoredVersaTargets(
            Rac1ArtLevel.KERWAN, KerwanLevel.ORIGINAL_COLLISION, 0xa21d1a03L, KerwanLevel::sourceToWorld, List.of(
                    // Both have zero source rotation and unit scale.
                    new Entry(909, 401, PULL, 138.5959930419922, 94.03266143798828, 72),
                    new Entry(914, 403, SWING, 137.50466918945312, 104.68003845214844, 75)));

    private KerwanVersaTargets() {}
}
