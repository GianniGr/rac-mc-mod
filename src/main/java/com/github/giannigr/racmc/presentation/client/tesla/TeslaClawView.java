package com.github.giannigr.racmc.presentation.client.tesla;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Class-177 grip and current pose, with separate hand-camera and world-palm scales. */
final class TeslaClawView {
    static final float PALM_SCALE = .62f;
    static final float HAND_CAMERA_SCALE = 1.10f;
    static final float SIDE = .36f, HEIGHT = -.36f;
    private static final float INNER_LIMIT = .83f, OUTER_LIMIT = 1.03f, BOTTOM_LIMIT = 1.20f, TOP_LIMIT = .90f;

    record Sample(float[] vertices, float[] normals, float[] skin, Vector3f emitter) {}

    private TeslaClawView() {}

    static Sample pose(Rac1AnimatedAsset art, int sequence, float time) {
        var animation = art.animations()[sequence];
        float[] vertices = new float[art.mesh().positions().length], normals = new float[vertices.length];
        var skin = Rac1AnimationEvaluator.evaluate(art.skeleton(), animation, time, 1);
        Rac1AnimationEvaluator.pose(art.mesh(), skin, vertices, normals);
        int[] list = art.attachmentChain(0);
        int emitter = list[list.length - 1] * 16;
        var chain = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), animation, time);
        return new Sample(vertices, normals, skin,
                new Vector3f(chain[emitter + 12], chain[emitter + 13], chain[emitter + 14]));
    }

    static Quaternionf aim(float yaw, float pitch) {
        // Class-177 points +Z through the paw. Its authored grip has +X up.
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample neutral) {
        float focalX = projection.m00(), focalY = projection.m11();
        if (!(focalX > 0) || !(focalY > 0) || !Float.isFinite(focalX) || !Float.isFinite(focalY)) return null;
        float side = left ? -1 : 1;
        // Turn the claw slightly inward to expose its emitter and side profile from either hand.
        var rotation = aim(180 - side * 12, -6);
        var pivot = neutral.emitter();
        var vertex = new Vector3f();
        float depth = .80f;
        for (int i = 0; i < neutral.vertices().length; i += 3) {
            vertex.set(neutral.vertices()[i], neutral.vertices()[i + 1], neutral.vertices()[i + 2])
                    .sub(pivot).mul(HAND_CAMERA_SCALE).rotate(rotation);
            // Solve the screen margins relative to the emitter. Only the outside/bottom grip can crop.
            depth = Math.max(depth, vertex.z + .28f);
            float outward = side * vertex.x * focalX;
            depth = Math.max(depth, (outward + OUTER_LIMIT * vertex.z) / (OUTER_LIMIT - SIDE));
            depth = Math.max(depth, (-outward + INNER_LIMIT * vertex.z) / (INNER_LIMIT + SIDE));
            depth = Math.max(depth, (-vertex.y * focalY + BOTTOM_LIMIT * vertex.z) / (BOTTOM_LIMIT + HEIGHT));
            depth = Math.max(depth, (vertex.y * focalY + TOP_LIMIT * vertex.z) / (TOP_LIMIT - HEIGHT));
        }
        return new Matrix4f().translation(side * SIDE * depth / focalX, HEIGHT * depth / focalY, -depth)
                .rotate(rotation).scale(HAND_CAMERA_SCALE).translate(-pivot.x, -pivot.y, -pivot.z);
    }

    static Quaternionf palmCorrection(Matrix4fc itemSocket, float yaw, float pitch) {
        return new Quaternionf().setFromUnnormalized(itemSocket).normalize().invert().mul(aim(yaw, pitch));
    }

    /** Match the hand's screen point at the accepted muzzle depth in the world pass. */
    static Vec3 lift(Matrix4fc handProjection, Matrix4fc inverseWorldClip, Vector3f emitter,
                     Vec3 camera, Vec3 forward, Vec3 acceptedStart) {
        double depth = acceptedStart.subtract(camera).dot(forward);
        if (depth < .10 || depth > 2 || emitter.z >= -.05f) return null;
        var screen = handProjection.transformProject(new Vector3f(emitter));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        var near = inverseWorldClip.transformProject(new Vector3f(screen.x, screen.y, -1));
        var far = inverseWorldClip.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!near.isFinite() || !far.isFinite()) return null;
        var origin = vec(near);
        var line = vec(far).subtract(origin);
        double span = line.dot(forward);
        if (span <= 1e-6) return null;
        return camera.add(origin.add(line.scale((depth - origin.dot(forward)) / span)));
    }

    static Vec3 vec(Vector3f v) { return new Vec3(v.x, v.y, v.z); }
}
