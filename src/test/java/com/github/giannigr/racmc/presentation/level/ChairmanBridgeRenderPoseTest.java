package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia.Frame;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Transform;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class ChairmanBridgeRenderPoseTest {
    @Test
    void cullingAndPackedVerticesFollowTheAcceptedRigidFrame() {
        var bounds = new Bounds(-1, -1, -1, 1, 1, 1);
        var source = NovalisLevelDisplay.PRESENTATION.sourceToWorld();
        var rest = NovalisLevelScene.instanceMatrix(source, new Transform(
                1, 0, 0, 173.754, 0, 1, 0, 174.734, 0, 0, 1, 40.786));
        var part = new NovalisLevelScene.Part(1, NovalisLevelScene.worldBounds(bounds, rest), 30, 30);
        var accepted = new Frame(Map.of(
                869, new Transform(0, -1, 0, 175, 1, 0, 0, 180, 0, 0, 1, 39),
                870, new Transform(0, 1, 0, 172, -1, 0, 0, 170, 0, 0, 1, 39)), List.of());
        var origin = new Vec3(.5, 65, .5);
        for (int row : new int[] {869, 870}) {
            var binding = new ChairmanBridgeRenderPose.Binding(row, bounds, rest);
            var draw = binding.draw(part, accepted, origin);
            var moved = NovalisLevelScene.instanceMatrix(source, accepted.poses().get(row));
            assertEquals(NovalisLevelScene.worldBounds(bounds, moved), draw.part().bounds());
            var packed = rest.transformPosition(new Vector3d(.4, -.1, .2)).sub(origin.x, origin.y, origin.z);
            var transformed = new org.joml.Matrix4d(draw.transform()).transformPosition(packed).add(origin.x, origin.y, origin.z);
            assertEquals(0, transformed.distance(moved.transformPosition(new Vector3d(.4, -.1, .2))), 1e-5);
        }
    }

    @Test
    void neitherHalfDrawsWithoutACompleteAcceptedPair() {
        var bounds = new Bounds(-1, -1, -1, 1, 1, 1);
        var source = NovalisLevelDisplay.PRESENTATION.sourceToWorld();
        var pose = new Transform(1, 0, 0, 173.754, 0, 1, 0, 174.734, 0, 0, 1, 40.786);
        var rest = NovalisLevelScene.instanceMatrix(source, pose);
        var oneHalf = new Frame(Map.of(869, pose), List.of());
        var part = new NovalisLevelScene.Part(1, NovalisLevelScene.worldBounds(bounds, rest), 30, 30);
        for (int row : new int[] {869, 870}) {
            var binding = new ChairmanBridgeRenderPose.Binding(row, bounds, rest);
            assertNull(binding.draw(part, null, Vec3.ZERO));
            assertNull(binding.draw(part, oneHalf, Vec3.ZERO));
        }
    }
}
