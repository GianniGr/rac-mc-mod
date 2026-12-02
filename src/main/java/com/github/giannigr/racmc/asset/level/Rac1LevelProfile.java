package com.github.giannigr.racmc.asset.level;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import java.util.Set;

/** Measured invariants for the two retail level archives and their presentation subset. */
record Rac1LevelProfile(Rac1ArtLevel level, Archive ntsc, Archive pal, int terrain, int ties, int shrubs,
                        int shrubClasses, int mobys, int mappedMobys, int lightSets, int visibilityMasks,
                        Set<Integer> staticMobys) {
    private static final Rac1LevelProfile NOVALIS = new Rac1LevelProfile(Rac1ArtLevel.NOVALIS,
            new Archive(9113, 250, 12, 48_656, 794_368, 14_022_297, 23_908_288, 1_430_528),
            new Archive(9113, 250, 12, 48_736, 796_928, 14_015_525, 23_915_648, 1_431_104),
            1004, 1508, 1208, 51, 983, 398, 5, 2822,
            Set.of(66, 280, 304, 310, 695, 701, 703, 704, 705, 715, 726, 729, 746, 754, 768, 769, 778,
                    1135, 1456, 1457, 1458, 1459, 1460, 1461, 1462, 1463, 1464, 1465));
    private static final Rac1LevelProfile KERWAN = new Rac1LevelProfile(Rac1ArtLevel.KERWAN,
            new Archive(8349, 312, 26, 40_544, 723_968, 12_718_436, 22_492_032, 2_395_648),
            new Archive(8310, 312, 26, 40_832, 726_784, 12_631_167, 22_368_064, 2_396_160),
            1006, 5105, 985, 30, 1029, 422, 1, 10_638, Set.of(817, 1827)); // statue and lightposts

    static Rac1LevelProfile of(Rac1ArtLevel level) {
        return switch (level) {
            case NOVALIS -> NOVALIS;
            case KERWAN -> KERWAN;
        };
    }

    Archive archive(Rac1DiscRevision revision) throws AssetFormatException {
        return switch (revision) {
            case NTSC_U_V1_00 -> ntsc;
            case PAL_V2_00 -> pal;
            default -> throw new AssetFormatException("Unsupported RaC1 art disc revision.");
        };
    }

    record Archive(int containerSectors, int gameplaySectors, int mappingSectors, int indexBytes,
                   int gsBytes, int packedCoreBytes, int coreBytes, int gameplayBytes) {}
}
