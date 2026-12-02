package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.Instance;
import com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.SceneryKind;
import com.github.giannigr.racmc.asset.novalis.NovalisLevelImporter;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;

/** Level 01's native integrations and the existing Novalis arrival status entry point. */
public final class NovalisLevelDisplay {
    public enum Status { STALE, PREPARING, READY, UNAVAILABLE }

    static final Rac1LevelPresentation PRESENTATION = new Rac1LevelPresentation(
            NovalisLevel.LEVEL, sourceToWorld(), NovalisLevel.BLOCKS_PER_SOURCE_UNIT,
            new BoundingBox(-106, 40, -145, 114, 110, 65), NovalisLevelImporter::load,
            new Rac1LevelPresentation.Hooks() {
                @Override public boolean includes(Instance instance) {
                    // The linked room's body and generated arm group belong to its own display.
                    return instance.parentPlacementId() != 962 && !isPad(instance, 962);
                }

                @Override public boolean isArrivalPad(Instance instance) {
                    return isPad(instance, 961);
                }

                @Override public int movingPlacement(Instance instance) {
                    var route = NovalisPlatformRenderPose.matches(instance);
                    return route == null ? -1 : route.placement();
                }

                @Override public Map<Integer, Vec3> trackedPoses(ClientLevel level, float partialTick) {
                    return NovalisPlatformRenderPose.tracking(level, partialTick);
                }

                @Override public BlockPos firstDepartureTile() {
                    return NovalisLevelDepartureAppearance.FIRST_TILE;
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
}
