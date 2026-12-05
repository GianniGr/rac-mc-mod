package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia.Frame;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgePose;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4dc;

/** Reposition the existing art exactly once, at the same sample used for contact. */
final class ChairmanBridgeRenderPose {
    private ChairmanBridgeRenderPose() {}

    record Binding(int row, Bounds bounds, Matrix4dc rest) {
        @Nullable NovalisCrankRenderPose.Draw draw(NovalisLevelScene.Part part, @Nullable Frame accepted, Vec3 origin) {
            if (accepted == null || !accepted.poses().containsKey(NovalisChairmanBridgePose.FIRST_HALF)
                    || !accepted.poses().containsKey(NovalisChairmanBridgePose.SECOND_HALF)) return null;
            var moved = NovalisLevelScene.instanceMatrix(NovalisLevelDisplay.PRESENTATION.sourceToWorld(), accepted.poses().get(row));
            return NovalisCrankRenderPose.transform(part, bounds, rest, moved, origin);
        }
    }

    static boolean matches(Instance instance) {
        return instance.key().kind() == SceneryKind.MOBY && instance.key().id() == NovalisChairmanBridgePose.MOBY_CLASS
                && (instance.id() == NovalisChairmanBridgePose.FIRST_HALF || instance.id() == NovalisChairmanBridgePose.SECOND_HALF);
    }
}
