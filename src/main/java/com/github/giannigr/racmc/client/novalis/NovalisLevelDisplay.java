package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksStoneEntity;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksStones;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;

/** Level 01's native integrations and the existing Novalis arrival status entry point. */
public final class NovalisLevelDisplay {
    public enum Status { STALE, PREPARING, READY, UNAVAILABLE }

    static final Rac1LevelPresentation PRESENTATION = new Rac1LevelPresentation(
            Rac1ArtLevel.NOVALIS, NovalisLevel.LEVEL, sourceToWorld(), NovalisLevel.BLOCKS_PER_SOURCE_UNIT,
            new BoundingBox(-106, 40, -145, 114, 110, 65),
            new Rac1LevelPresentation.Hooks() {
                @Override public boolean includes(Instance instance) {
                    // The linked room's body and generated arm group belong to its own display.
                    return instance.parentPlacementId() != 962 && !isPad(instance, 962)
                            && !isChairmanBridgeHalf(instance);
                }

                @Override public boolean isArrivalPad(Instance instance) {
                    return isPad(instance, 961);
                }

                @Override public int movingPlacement(Instance instance) {
                    if (instance.key().kind() == SceneryKind.MOBY && instance.key().id() == 701
                            && WaterworksStones.ROWS.contains(instance.id())) return instance.id();
                    var route = NovalisPlatformRenderPose.matches(instance);
                    return route == null ? -1 : route.placement();
                }

                @Override public boolean requiresTrackedPose(ClientLevel level, int placement) {
                    return WaterworksStones.attached(level) && WaterworksStones.ROWS.contains(placement);
                }

                @Override public Map<Integer, Vec3> trackedPoses(ClientLevel level, float partialTick) {
                    var positions = NovalisPlatformRenderPose.tracking(level, partialTick);
                    for (var entity : level.entitiesForRendering()) {
                        if (entity instanceof WaterworksStoneEntity stone && stone.placement() >= 0 && !stone.isRemoved()) {
                            positions.put(stone.placement(), stone.position());
                        }
                    }
                    return positions;
                }

                @Override public NovalisLevelDepartureAppearance.Marker departureMarker() {
                    return NovalisLevelDepartureAppearance.NOVALIS;
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    NovalisPlatformClient.publishOriginal(art, art.originalMovingPlacements());
                    NovalisLevelPadAppearance.cover(level, renderer, art.originalPadBounds());
                }

                @Override public void release(NovalisLevelRender art) {
                    NovalisPlatformClient.retireOriginal(art);
                    NovalisLevelPadAppearance.clearCoverage();
                }
            });

    private NovalisLevelDisplay() {}

    public static Status status(ClientLevel target, long generation) {
        return target != null && target.dimension().equals(NovalisLevel.LEVEL)
                ? Rac1LevelDisplay.status(target, generation) : Status.STALE;
    }

    static Matrix4d sourceToWorld() {
        return Rac1LevelPresentation.matrix(NovalisLevel.BLOCKS_PER_SOURCE_UNIT,
                NovalisLevel::sourceToWorld, NovalisLevel::sourceToWorldDirection);
    }

    private static boolean isPad(Instance instance, int placement) {
        return instance.key().kind() == SceneryKind.MOBY && instance.key().id() == 1135
                && instance.id() == placement;
    }

    // The rolling Original Novalis profiles do not enroll this mechanism. Its
    // static source transform draws a spanning deck without matching support.
    private static boolean isChairmanBridgeHalf(Instance instance) {
        return instance.key().kind() == SceneryKind.MOBY && instance.key().id() == 746
                && (instance.id() == 869 || instance.id() == 870);
    }
}
