package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import java.util.function.BiPredicate;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source class-190 grip, separate hand-camera and wearable player-model fits. */
public final class MineGloveView {
    private static final float FP_SCALE = 1.10f;
    private static final float OUTER_EDGE = 1.12f;
    private static final float CUFF_X = .017f;
    private static final float CUFF_Y = .019f;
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
        // Joint 0 is the wrist, 2 the palm and 3–14 the forward fingers
        // (+Z). They curl toward -Y; expose their +Y back to the wearer.
        var fingers = new Vector3f(-side * (.72f + .13f * load - .14f * cast),
                .18f + .18f * cast + .15f * follow, -.70f - .10f * cast).normalize();
        var back = new Vector3f(0, .90f, .52f);
        back.fma(-back.dot(fingers), fingers).normalize();
        var across = new Vector3f(back).cross(fingers);
        var rotation = new Matrix3f().setColumn(0, across).setColumn(1, back).setColumn(2, fingers)
                .getNormalizedRotation(new Quaternionf()).rotateZ(side * (-.04f + .20f * load - .10f * cast));
        float depth = .68f + .15f * load - .10f * cast;
        var vertex = new Vector3f();
        for (int i = 0; i < positions.length; i += 3) {
            vertex.set(positions[i], positions[i + 1], positions[i + 2]).sub(grip)
                    .mul(side * FP_SCALE, FP_SCALE, FP_SCALE).rotate(rotation);
            float outward = side * vertex.x * focalX;
            depth = Math.max(depth, vertex.z + .16f);
            // The outside of the cuff may leave the frame while the dorsal panel and fingers stay readable.
            depth = Math.max(depth, (outward + OUTER_EDGE * vertex.z) / (OUTER_EDGE - screenSide));
            depth = Math.max(depth, (-RETICLE_MARGIN * vertex.z - outward) / (screenSide - RETICLE_MARGIN));
            depth = Math.max(depth, (-focalY * vertex.y + 1.22f * vertex.z) / (1.22f + screenY));
            depth = Math.max(depth, (focalY * vertex.y + .85f * vertex.z) / (.85f - screenY));
        }
        return new Matrix4f().translation(side * screenSide * depth / focalX, screenY * depth / focalY, -depth)
                .rotate(rotation).scale(side * FP_SCALE, FP_SCALE, FP_SCALE).translate(-grip.x, -grip.y, -grip.z);
    }

    public static Matrix4f palm(boolean left, boolean slim) {
        float side = left ? -1 : 1;
        var scale = shellScale(slim);
        // In the native arm frame: +Z of the source remains distal (+Y),
        // +Y shows the shell's back (+Z), and the thumb mirrors to the other palm.
        // Scale about the actual cuff section at arm Y 4/16 or 5/16.
        return new Matrix4f().translate(0, -.125f, slim ? .3125f : .375f)
                .rotateX((float) Math.PI).scale(side * scale.x, scale.y, scale.z)
                .translate(-CUFF_X, -CUFF_Y, 0);
    }

    static Matrix4f loadedMine(Grip grip, boolean slim) {
        var scale = shellScale(slim);
        float previousPalm = slim ? .63f : .75f;
        // Use the rotated retail palm socket without enlarging the carried mine.
        return new Matrix4f().translation(grip.origin())
                .scale(previousPalm / scale.x, 1.18f / scale.y, previousPalm / scale.z)
                .rotate(grip.mineRotation()).scale(.5f);
    }

    private static Vector3f shellScale(boolean slim) {
        return slim ? new Vector3f(.98f, 1.17f, .92f) : new Vector3f(1.13f, 1.22f, 1.01f);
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
