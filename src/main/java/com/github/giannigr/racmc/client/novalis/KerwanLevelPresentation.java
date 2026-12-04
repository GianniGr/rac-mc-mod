package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.kerwan.KerwanVersaTargets;

/** Level 03's city geometry, authored Versa-Targets and native fallback footprint. */
final class KerwanLevelPresentation {
    private static final NovalisLevelDepartureAppearance.Marker DEPARTURE =
            new NovalisLevelDepartureAppearance.Marker(KerwanLevel.DEPARTURE_FLOOR, 0b0001, false);
    static final Rac1LevelPresentation PROFILE = new Rac1LevelPresentation(
            Rac1ArtLevel.KERWAN, KerwanLevel.LEVEL,
            Rac1LevelPresentation.matrix(KerwanLevel.BLOCKS_PER_SOURCE_UNIT,
                    KerwanLevel::sourceToWorld, KerwanLevel::sourceToWorldDirection),
            KerwanLevel.BLOCKS_PER_SOURCE_UNIT, KerwanLevel.nativeArtBounds(), new Rac1LevelPresentation.Hooks() {
                @Override public boolean includes(Instance instance) {
                    return switch (instance.key().kind()) {
                        case TIE, SHRUB -> true;
                        case MOBY -> isNearbyLightpost(instance)
                                || KerwanVersaTargets.PLACEMENTS.forInstance(instance) != null;
                    };
                }

                @Override public NovalisLevelDepartureAppearance.Marker departureMarker() {
                    return DEPARTURE;
                }
            });

    private KerwanLevelPresentation() {}

    private static boolean isNearbyLightpost(Instance instance) {
        return instance.key().id() == 1827 && switch (instance.id()) {
            case 990, 994, 1019, 1020 -> true;
            default -> false;
        };
    }
}
