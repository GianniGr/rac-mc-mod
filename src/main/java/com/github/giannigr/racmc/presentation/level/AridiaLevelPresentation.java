package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLiftRoutes;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import java.util.List;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/** Level 02 uses the same source transform as its admitted collision. */
final class AridiaLevelPresentation {
    static final Rac1LevelPresentation PROFILE = new Rac1LevelPresentation(
            Rac1ArtLevel.ARIDIA, AridiaLevel.KEY,
            Rac1LevelPresentation.matrix(1, AridiaLevel::sourceToWorld, AridiaLevel::sourceToWorldDirection),
            1, BoundingBox.fromCorners(AridiaLevel.DEPARTURE_MARKER, AridiaLevel.DEPARTURE_MARKER),
            new Rac1LevelPresentation.Hooks() {
                 @Override public List<NovalisLevelLiquidGridRender.Input> liquidGrids(Rac1LevelArt art) {
                     return art.aridiaMud().flatMap(mud -> mud.image().map(image -> {
                         var groups = mud.geometry().groups().stream().map(group ->
                                 new NovalisLevelLiquidGridRender.Group(group.grid(), frame -> {
                                     var eye = frame.sourceEye();
                                     return group.cameraAllows((float) eye.x, (float) eye.y, (float) eye.z);
                                 }, frame -> group.grid().initialHeight())).toList();
                         return new NovalisLevelLiquidGridRender.Input(image, mud.fog(), groups);
                     })).stream().toList();
                 }

                 @Override public boolean available(ClientLevel level) {
                     return LevelTriangleMeshes.get(level).isPresent();
                 }

                 @Override public boolean includes(Instance instance) {
                    // The third lift's upper door and release conditions are not admitted.
                    return instance.key().kind() != SceneryKind.MOBY || instance.key().id() != 651
                            || AridiaLiftRoutes.byPlacement(instance.id()) != null;
                }

                @Override public int movingPlacement(Instance instance) {
                    if (instance.key().kind() != SceneryKind.MOBY || instance.key().id() != 651) return -1;
                    return AridiaLiftRoutes.byPlacement(instance.id()) == null ? -1 : instance.id();
                }

                @Override public Vec3 movingAnchor(Vec3 placedOrigin) {
                    return placedOrigin.add(0, .05692, 0); // top of L02 class-651 draw mesh, relative to its pivot
                }

                @Override public boolean showUntrackedSupport() {
                    return false;
                }

                @Override public Map<Integer, Vec3> trackedPoses(ClientLevel level, float partialTick) {
                    return NovalisPlatformRenderPose.tracking(level, partialTick);
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    NovalisPlatformClient.publishOriginal(art, art.originalMovingPlacements());
                }

                @Override public void release(NovalisLevelRender art) {
                    NovalisPlatformClient.retireOriginal(art);
                }
            });

    private AridiaLevelPresentation() {}
}
