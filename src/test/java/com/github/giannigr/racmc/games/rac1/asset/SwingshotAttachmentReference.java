package com.github.giannigr.racmc.games.rac1.asset;

import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static org.junit.jupiter.api.Assertions.*;

/** Source geometry and anchor checks on the already admitted retail image. */
public final class SwingshotAttachmentReference {
    public record Cuff(float centerX, float centerY, float halfWidth, float halfDepth) {}

    private SwingshotAttachmentReference() {}

    public static Cuff verify(Rac1MediaLease lease, Rac1AnimatedAsset item, float[] idlePoints) throws Exception {
        var level = Rac1LevelAssets.load(lease, 2);
        var hero = MobyClassReader.of(level.classBlob(level.coreIndex().mobyClass(0).offset()));
        byte[] chain = hero.readJointLists().get(1).chain();
        assertArrayEquals(new byte[] {0, 1, 2, 3, 4, 5, 6, 52, 53, 54, 55}, chain);
        for (int seq : new int[] {10, 47, 48, 52, 53}) {
            var rig = Rac1AssetExtractor.readRatchetRig(level, seq);
            float[] poses = Rac1AnimationEvaluator.evaluateChain(rig.skeleton(), rig.animation(), 0);
            var intoItem = new Matrix4f().set(poses, 55 * 16).invert();
            var elbow = intoItem.transformPosition(new Matrix4f().set(poses, 54 * 16).getTranslation(new Vector3f()));
            var palm = intoItem.transformPosition(new Matrix4f().set(poses, 56 * 16).getTranslation(new Vector3f()));
            assertTrue(elbow.z < -.04f && Math.abs(elbow.x) < .01f && Math.abs(elbow.y) < .01f);
            assertTrue(palm.z > .12f && Math.abs(palm.x) < .06f && Math.abs(palm.y) < .06f);
        }
        var origin = new Matrix4f().set(item.skeleton().inverseBind(), 0).invert().getTranslation(new Vector3f());
        var cuff = new Matrix4f().set(item.skeleton().inverseBind(), 16).invert().getTranslation(new Vector3f());
        assertTrue(origin.lengthSquared() < 1e-8);
        assertEquals(.01315f, cuff.x, .00003f);
        assertEquals(.04502f, cuff.z, .00003f);
        float[] across = contact(idlePoints, 0, cuff);
        float[] depth = contact(idlePoints, 1, cuff);
        return new Cuff(cuff.x, (depth[1] + depth[0]) / 2, (across[1] - across[0]) / 2,
                (depth[1] - depth[0]) / 2);
    }

    private static float[] contact(float[] points, int axis, Vector3f cuff) {
        float negative = Float.NEGATIVE_INFINITY;
        float positive = Float.POSITIVE_INFINITY;
        for (int i = 0; i < points.length; i += 3) {
            if (Math.abs(points[i + 2] - cuff.z) > .09f || Math.abs(points[i + 1 - axis]) > .024f) continue;
            float channel = points[i + axis] - (axis == 0 ? cuff.x : 0);
            if (channel < -.024f) negative = Math.max(negative, channel);
            if (channel > .024f) positive = Math.min(positive, channel);
        }
        assertTrue(Float.isFinite(negative) && Float.isFinite(positive));
        return new float[] {negative, positive};
    }
}
