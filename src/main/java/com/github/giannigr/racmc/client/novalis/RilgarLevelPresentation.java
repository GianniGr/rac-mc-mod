package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.asset.level.RilgarFloorButtonMedia;
import com.github.giannigr.racmc.asset.level.RilgarSewerMedia;
import com.github.giannigr.racmc.client.rilgar.RilgarButtonClient;
import com.github.giannigr.racmc.client.rilgar.RilgarLiftClient;
import com.github.giannigr.racmc.client.rilgar.RilgarTrackAppearance;
import com.github.giannigr.racmc.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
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
                @Override public boolean includes(Instance instance) {
                    return switch (instance.key().kind()) {
                        case TIE, SHRUB -> true;
                        case MOBY -> isAcceptedRigidPart(instance) || instance.key().id() == 1139
                                || instance.key().id() == 1140 || RilgarSewerMedia.PLACEMENTS.forInstance(instance) != null;
                    };
                }

                @Override public boolean isAcceptedRigidPart(Instance instance) {
                    if (instance.key().kind() == SceneryKind.MOBY
                            && RilgarFloorButtonMedia.isBoundPart(instance.id(), instance.key().id())) return true;
                    if (instance.key().id() != 877) return false;
                    return switch (instance.id()) {
                        case 1323, 1324, 1327 -> true;
                        default -> false;
                    };
                }

                @Override public Matrix4dc acceptedRigidPose(ClientLevel level, int placement, Matrix4dc rest) {
                    if (RilgarFloorButtonMedia.isBoundPart(placement, 830)
                            || RilgarFloorButtonMedia.isBoundPart(placement, 895)) {
                        return RilgarButtonClient.artPose(level, placement);
                    }
                    return RilgarLiftClient.artPose(level, placement, rest);
                }

                @Override public void opaqueDrawn(ClientLevel level, LevelRenderer renderer, NovalisLevelRender art) {
                    RilgarTrackAppearance.artDrawn(level, renderer);
                }

                @Override public void release(NovalisLevelRender art) {
                    RilgarTrackAppearance.artReleased();
                }
            });

    private RilgarLevelPresentation() {}
}
