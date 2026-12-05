package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarSewerMedia;
import com.github.giannigr.racmc.levels.rac1.rilgar.client.RilgarLiftClient;
import com.github.giannigr.racmc.levels.rac1.rilgar.client.RilgarTrackAppearance;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4dc;

/** Full Level 05 scenery in the existing course transform and original PVS. */
final class RilgarLevelPresentation {
    static final Rac1LevelPresentation PROFILE = new Rac1LevelPresentation(
            Rac1ArtLevel.RILGAR_RACE_COURSE, RilgarRaceCourse.LEVEL,
            Rac1LevelPresentation.matrix(RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT,
                    RilgarCourseTransform::sourceToWorld, RilgarCourseTransform::sourceToWorldDirection),
            RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT, RilgarRaceCourse.nativeBounds(),
            new Rac1LevelPresentation.Hooks() {
                @Override public List<NovalisLevelLiquidGridRender.Input> liquidGrids(Rac1LevelArt art) {
                    return art.rilgarSea().stream().map(sea -> {
                        var fog = sea.sea().fog();
                        // The descriptor stores 1/1024 source distance units.
                        var bayFog = new Rac1LevelFog(fog.rgb(), fog.near() / 1024, fog.far() / 1024,
                                fog.nearIntensity(), fog.farIntensity());
                        var group = new NovalisLevelLiquidGridRender.Group(sea.sea().grid(), frame -> {
                            var eye = frame.sourceEye();
                            return sea.cameraAllows((float) eye.x, (float) eye.y, (float) eye.z);
                        }, frame -> bayHeight(art.revision(), sea.sea().initialHeight(), frame.sourceTick(), frame.hoverboard()));
                        return new NovalisLevelLiquidGridRender.Input(sea.image(), bayFog, List.of(group));
                    }).toList();
                }

                @Override public boolean includes(Instance instance) {
                    return switch (instance.key().kind()) {
                        case TIE, SHRUB -> true;
                        case MOBY -> isAcceptedRigidPart(instance) || instance.key().id() == 1139
                                || instance.key().id() == 1140 || RilgarSewerMedia.PLACEMENTS.forInstance(instance) != null;
                    };
                }

                @Override public boolean isAcceptedRigidPart(Instance instance) {
                    if (instance.key().id() != 877) return false;
                    return switch (instance.id()) {
                        case 1323, 1324, 1327 -> true;
                        default -> false;
                    };
                }

                @Override public Matrix4dc acceptedRigidPose(ClientLevel level, int placement, Matrix4dc rest) {
                    return RilgarLiftClient.artPose(level, placement, rest);
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    RilgarTrackAppearance.artDrawn(level, renderer);
                }

                @Override public void release(NovalisLevelRender art) {
                    RilgarTrackAppearance.artReleased();
                }
            });

    static float bayHeight(long sourceTick, boolean hoverboard) {
        float angle = (sourceTick % 360) * .017444444f - 3.14f;
        return (hoverboard ? 61.5f : 59.5f) + .25f * (float) Math.sin(angle);
    }

    static float bayHeight(Rac1DiscRevision revision, float authoredHeight, long sourceTick, boolean hoverboard) {
        // PAL r8730 binds the height store and raw counter, but not the bob expression or mode offset.
        // Minecraft keeps the authored PAL height and plays the FX at its nominal 50 Hz source clock.
        return revision == Rac1DiscRevision.PAL_V2_00 ? authoredHeight : bayHeight(sourceTick, hoverboard);
    }

    private RilgarLevelPresentation() {}
}
