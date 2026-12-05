package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.util.Set;

/** Measured invariants for supported retail level archives and their presentation subsets. */
record Rac1LevelProfile(Rac1ArtLevel level, Archive ntsc, Archive pal, int terrain, int ties, int shrubs,
                        int shrubClasses, int mobys, int mappedMobys, int lightSets, int visibilityMasks,
                        Set<Integer> staticMobys) {
    private static final Rac1LevelProfile NOVALIS = new Rac1LevelProfile(Rac1ArtLevel.NOVALIS,
            new Archive(9113, 250, 12, 48_656, 794_368, 14_022_297, 23_908_288, 1_430_528),
            new Archive(9113, 250, 12, 48_736, 796_928, 14_015_525, 23_915_648, 1_431_104),
            1004, 1508, 1208, 51, 983, 398, 5, 2822,
            Set.of(66, 280, 304, 310, 687, 695, 701, 703, 704, 705, 715, 724, 725, 726, 729, 746, 747,
                    754, 768, 769, 778,
                    1135, 1456, 1457, 1458, 1459, 1460, 1461, 1462, 1463, 1464, 1465));
    private static final Rac1LevelProfile ARIDIA = new Rac1LevelProfile(Rac1ArtLevel.ARIDIA,
            new Archive(8027, 257, 19, 39_744, 668_672, 12_053_025, 20_684_480, 1_894_592),
            new Archive(8027, 258, 19, 39_808, 670_208, 12_046_235, 20_691_776, 1_895_104),
            695, 3751, 1199, 32, 775, 293, 1, 4570, Set.of(651, 652, 653));
    private static final Rac1LevelProfile KERWAN = new Rac1LevelProfile(Rac1ArtLevel.KERWAN,
            new Archive(8349, 312, 26, 40_544, 723_968, 12_718_436, 22_492_032, 2_395_648),
            new Archive(8310, 312, 26, 40_832, 726_784, 12_631_167, 22_368_064, 2_396_160),
            1006, 5105, 985, 30, 1029, 422, 1, 10_638, Set.of(817, 1827)); // statue and lightposts
    // Boost pads and rings are course scenery. The race owns their effects and encounter state.
    private static final Rac1LevelProfile RILGAR_RACE_COURSE = new Rac1LevelProfile(Rac1ArtLevel.RILGAR_RACE_COURSE,
            new Archive(9033, 282, 14, 42_192, 716_800, 13_826_007, 24_005_248, 1_810_176),
            new Archive(9019, 282, 14, 41_936, 711_424, 13_797_532, 23_971_712, 1_810_688),
            847, 1855, 1216, 23, 1431, 677, 6, 3731, Set.of(877, 1139, 1140));

    static Rac1LevelProfile of(Rac1ArtLevel level) {
        return switch (level) {
            case NOVALIS -> NOVALIS;
            case ARIDIA -> ARIDIA;
            case KERWAN -> KERWAN;
            case RILGAR_RACE_COURSE -> RILGAR_RACE_COURSE;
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
