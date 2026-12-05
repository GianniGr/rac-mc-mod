package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.KerwanTowerMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanTowerNetwork;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanTowerPreview;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanVersaTargets;
import java.lang.ref.WeakReference;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Level 03's city geometry, authored Versa-Targets and native fallback footprint. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class KerwanLevelPresentation {
    private static WeakReference<LocalPlayer> viewer = new WeakReference<>(null);
    private static WeakReference<ClientLevel> visitLevel = new WeakReference<>(null);
    private static long visit;
    private static NovalisLevelRender reportedArt;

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
                    return KerwanTowerPreview.trackedPoses(level);
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    if (currentVisit() && visitLevel.get() == level && reportedArt != art
                            && KerwanTowerPreview.hasMoverArt(level, art.originalMovingPlacements())) {
                        reportedArt = art;
                        KerwanTowerNetwork.ready(visit, true);
                    }
                }

                @Override public void release(NovalisLevelRender art) {
                    if (reportedArt == art) {
                        reportedArt = null;
                        if (currentVisit()) KerwanTowerNetwork.ready(visit, false);
                    }
                }

                @Override public NovalisLevelDepartureAppearance.Marker departureMarker() {
                    return DEPARTURE;
                }
            });

    private KerwanLevelPresentation() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        KerwanTowerNetwork.setClient((recipient, ticket) -> {
            if (recipient instanceof LocalPlayer player && player.level() instanceof ClientLevel level
                    && KerwanTowerPreview.attached(level) && ticket.visit() > 0) {
                viewer = new WeakReference<>(player);
                visitLevel = new WeakReference<>(level);
                visit = ticket.visit();
                reportedArt = null;
            }
        });
    }

    private static boolean currentVisit() {
        var client = Minecraft.getInstance();
        var player = viewer.get();
        return player != null && player == client.player && visitLevel.get() == client.level
                && player.connection.getConnection().isConnected();
    }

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
