package com.github.giannigr.racmc.client.mine;

import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import java.util.function.BiPredicate;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source class-190 grip, separate hand-camera and wearable player-model fits. */
public final class MineGloveView {
    public static final float FP_SCALE = 1.10f;
    public static final float WIDE_SCALE = .75f;
    public static final float SLIM_SCALE = .63f;
    private static final float RETICLE_MARGIN = .135f;
    private static final Vector3f HELD_OFFSET = new Vector3f(0, -.02f, .09f);

    public record Grip(Vector3f origin, Quaternionf mineRotation) {}
    private MineGloveView() {}

    public static Grip grip(Rac1AnimatedAsset glove) {
        int[] chain = glove.attachmentChain(0);
        var matrices = Rac1AnimationEvaluator.evaluateChain(glove.skeleton(), glove.animations()[1], 0);
        var frame = new Matrix4f().set(matrices, chain[chain.length - 1] * 16);
        var point = frame.transformPosition(new Vector3f(HELD_OFFSET));
        var mine = frame.getNormalizedRotation(new Quaternionf()).rotateX((float) Math.PI);
        return new Grip(point, mine);
    }

    public static Matrix4f hand(Matrix4fc projection, boolean left, float equip,
                                float windup, float recovery, float[] positions, Vector3f grip) {
        float focalX = projection.m00(), focalY = projection.m11();
        if (!(focalX > 0) || !(focalY > 0) || !Float.isFinite(focalX) || !Float.isFinite(focalY)) return null;
        float side = left ? -1 : 1;
        float cast = recovery > 0 ? 1 - smooth(recovery) : smooth((windup - .44f) / .56f);
        float load = smooth(windup / .44f) * (1 - cast);
        float follow = (float) Math.sin(Math.PI * smooth(recovery));
        float screenSide = .46f + .065f * load - .065f * cast - .06f * follow;
        float screenY = -.49f - .082f * load + .14f * cast + .16f * follow - .14f * smooth(equip);
        var rotation = new Quaternionf()
                .rotateY((float) Math.PI + side * (.24f + .18f * load - .12f * cast))
                .rotateX(.13f - .28f * load + .1f * cast - .22f * follow)
                .rotateZ(side * (.12f + .25f * load - .12f * cast));
        float depth = .68f + .15f * load - .10f * cast;
        var vertex = new Vector3f();
        for (int i = 0; i < positions.length; i += 3) {
            vertex.set(positions[i], positions[i + 1], positions[i + 2]).sub(grip)
                    .mul(side * FP_SCALE, FP_SCALE, FP_SCALE).rotate(rotation);
            float outward = side * vertex.x * focalX;
            depth = Math.max(depth, vertex.z + .16f);
            depth = Math.max(depth, (outward + 1.03f * vertex.z) / (1.03f - screenSide));
            depth = Math.max(depth, (RETICLE_MARGIN * vertex.z - outward) / (screenSide - RETICLE_MARGIN));
            depth = Math.max(depth, (-focalY * vertex.y + 1.22f * vertex.z) / (1.22f + screenY));
            depth = Math.max(depth, (focalY * vertex.y + .85f * vertex.z) / (.85f - screenY));
        }
        return new Matrix4f().translation(side * screenSide * depth / focalX, screenY * depth / focalY, -depth)
                .rotate(rotation).scale(side * FP_SCALE, FP_SCALE, FP_SCALE).translate(-grip.x, -grip.y, -grip.z);
    }

    public static Matrix4f palm(boolean left, boolean slim) {
        float side = left ? -1 : 1;
        float scale = slim ? SLIM_SCALE : WIDE_SCALE;
        // The native layer starts at arm Y 10/16, with its axes rotated. Re-seat
        // the cuff at arm Y 4/16 (standard) or 5/16 (slim) and center on the skin.
        // Preserve the class outline along the arm; leave depth room for its sleeve.
        // PlayerModel.translateToHand already moves a slim socket by half a pixel.
        return new Matrix4f().translate(0, -.125f, slim ? .3125f : .375f)
                .rotateY((float) Math.PI).scale(side * scale, 1.18f, scale)
                .translate(-.0768f, -.0167f, 0);
    }

    static float smooth(float input) {
        float t = Math.clamp(input, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static Vec3 lift(Matrix4fc handProjection, Matrix4fc inverseWorld, Vector3f point,
                     Vec3 camera, Vec3 forward, Vec3 accepted) {
        double depth = accepted.subtract(camera).dot(forward);
        if (depth < .10 || depth > 2 || point.z >= -.05f) return null;
        var screen = handProjection.transformProject(new Vector3f(point));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        var near = inverseWorld.transformProject(new Vector3f(screen.x, screen.y, -1));
        var far = inverseWorld.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!near.isFinite() || !far.isFinite()) return null;
        var origin = new Vec3(near.x, near.y, near.z);
        var line = new Vec3(far.x, far.y, far.z).subtract(origin);
        double span = line.dot(forward);
        if (span <= 1e-6) return null;
        return camera.add(origin.add(line.scale((depth - origin.dot(forward)) / span)));
    }

    static Vec3 join(Vec3 acceptedCenter, Vec3 visible, Vec3 tracked, Vec3 eye, float elapsed,
                     BiPredicate<Vec3, Vec3> clear) {
        if (visible == null || visible.distanceToSqr(acceptedCenter) > 1 || elapsed >= 4) return Vec3.ZERO;
        var offset = visible.subtract(acceptedCenter).scale(1 - smooth(elapsed / 4));
        var corrected = tracked.add(offset);
        return clear.test(tracked, corrected) && clear.test(eye, corrected) ? offset : Vec3.ZERO;
    }
}
