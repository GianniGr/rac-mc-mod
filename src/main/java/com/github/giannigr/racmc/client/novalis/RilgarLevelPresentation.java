package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.client.rilgar.RilgarTrackAppearance;
import com.github.giannigr.racmc.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;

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
                        // Only course decorations. Taxi, host, board, rivals and lifts
                        // have their own presentation and must never draw here.
                        case MOBY -> instance.key().id() == 1139 || instance.key().id() == 1140;
                    };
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
