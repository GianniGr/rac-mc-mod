package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.gameplay.gold.Rac1AuthoredGoldBoltSites.Site;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import java.util.List;

/** Level 01 class 1134 rows; both supported editions use these same source anchors. */
public final class NovalisGoldBoltSites {
    public static final List<Site> SITES = List.of(
            site(958, 94.514671, 103.085724, 56.795090),
            site(959, 241.518494, 103.589874, 87.5),
            site(960, 36.737316, 117.654739, 46.581749));

    private NovalisGoldBoltSites() {}

    private static Site site(int row, double x, double y, double z) {
        var key = new Rac1AuthoredObjects.Key(Rac1ArtLevel.NOVALIS.number(), row);
        // The visible bolt is above the placement pivot, which may sit below the floor.
        return Site.moby(NovalisLevel.LEVEL.location(), key, NovalisLevel.sourceToWorld(x, y, z).add(0, .45, 0),
                (float) NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
    }
}
