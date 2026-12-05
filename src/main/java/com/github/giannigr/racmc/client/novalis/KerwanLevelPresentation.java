package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.KerwanTowerMedia;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.kerwan.KerwanTowerPreview;
import com.github.giannigr.racmc.kerwan.KerwanVersaTargets;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatformEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.phys.Vec3;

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
                        case MOBY -> isNearbyLightpost(instance) || tower(instance)
                                || KerwanVersaTargets.PLACEMENTS.forInstance(instance) != null;
                    };
                }

                @Override public int movingPlacement(Instance instance) {
                    return tower(instance) ? instance.id() : -1;
                }

                @Override public boolean showUntrackedSupport() {
                    return false;
                }

                @Override public Map<Integer, Vec3> trackedPoses(ClientLevel level, float partialTick) {
                    var positions = new HashMap<Integer, Vec3>();
                    if (!KerwanTowerPreview.attached(level)) return positions;
                    for (var entity : level.entitiesForRendering()) {
                        if (entity instanceof NovalisPlatformEntity view && !view.isRemoved()
                                && KerwanTowerMedia.isMoverRow(view.placement())) {
                            positions.put(view.placement(), view.position());
                        }
                    }
                    return positions;
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    var local = Minecraft.getInstance().getSingleplayerServer();
                    if (local != null && KerwanTowerPreview.attached(level)
                            && art.originalMovingPlacements().containsAll(KerwanTowerMedia.ROWS)) {
                        var kerwan = local.getLevel(KerwanLevel.LEVEL);
                        if (kerwan != null) KerwanTowerPreview.artReady(kerwan, art, art.originalMovingPlacements());
                    }
                }

                @Override public void release(NovalisLevelRender art) {
                    var local = Minecraft.getInstance().getSingleplayerServer();
                    if (local != null) {
                        var kerwan = local.getLevel(KerwanLevel.LEVEL);
                        if (kerwan != null) KerwanTowerPreview.retireArt(kerwan, art);
                    }
                }

                @Override public NovalisLevelDepartureAppearance.Marker departureMarker() {
                    return DEPARTURE;
                }
            });

    private KerwanLevelPresentation() {}

    private static boolean tower(Instance instance) {
        return KerwanTowerMedia.matchesArt(instance.id(), instance.key().id());
    }

    private static boolean isNearbyLightpost(Instance instance) {
        return instance.key().id() == 1827 && switch (instance.id()) {
            case 990, 994, 1019, 1020 -> true;
            default -> false;
        };
    }
}
