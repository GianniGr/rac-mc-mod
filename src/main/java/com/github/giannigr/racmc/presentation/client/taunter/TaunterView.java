package com.github.giannigr.racmc.presentation.client.taunter;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Converted class-175 grip and joint-list-0 horn, with independent camera and palm dimensions. */
final class TaunterView {
    static final float PALM_SCALE = .88f;
    private static final float HAND_SCALE = 1.15f;
    private static final float SIDE = .43f, HEIGHT = -.42f;

    record Sample(float[] vertices, float[] normals, Vector3f horn) {}
    record Socket(Vec3 origin, Vec3 axis) {}

    private TaunterView() {}

    static Sample sample(Rac1AnimatedAsset art, int sequence, float time) {
        var animation = art.animations()[sequence];
        float[] vertices = new float[art.mesh().positions().length], normals = new float[vertices.length];
        Rac1AnimationEvaluator.pose(art.mesh(), Rac1AnimationEvaluator.evaluate(art.skeleton(), animation, time, 1),
                vertices, normals);
        var chain = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), animation, time);
        int[] list = art.attachmentChain(0);
        int start = list[list.length - 1] * 16;
        return new Sample(vertices, normals, new Vector3f(chain[start + 12], chain[start + 13], chain[start + 14]));
    }

    static Quaternionf aim(float yaw, float pitch) {
        // Taunter's source −row 1 becomes +Z forward; the shared Ratchet sequence 51 places +X up.
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Quaternionf palmCorrection(Matrix4fc palm, float yaw, float pitch) {
        return new Quaternionf().setFromUnnormalized(palm).normalize().invert().mul(aim(yaw, pitch));
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample neutral, Sample[] samples) {
        float focalX = projection.m00(), focalY = projection.m11();
        if (!(focalX > 0) || !(focalY > 0) || !Float.isFinite(focalX) || !Float.isFinite(focalY)) return null;
        float side = left ? -1 : 1;
        var rotation = aim(180 - side * 13, -4);
        var horn = neutral.horn();
        var vertex = new Vector3f();
        float depth = .80f;
        for (var sample : samples) {
            for (int i = 0; i < sample.vertices().length; i += 3) {
                vertex.set(sample.vertices()[i], sample.vertices()[i + 1], sample.vertices()[i + 2])
                        .sub(horn).mul(HAND_SCALE).rotate(rotation);
                depth = Math.max(depth, vertex.z + .28f);
                float out = side * vertex.x * focalX;
                depth = Math.max(depth, (out + 1.05f * vertex.z) / (1.05f - SIDE));
                depth = Math.max(depth, (-out - .12f * vertex.z) / (SIDE - .12f));
                depth = Math.max(depth, (-vertex.y * focalY + 1.15f * vertex.z) / (1.15f + HEIGHT));
                depth = Math.max(depth, (vertex.y * focalY - .10f * vertex.z) / (-.10f - HEIGHT));
            }
        }
        return new Matrix4f().translation(side * SIDE * depth / focalX, HEIGHT * depth / focalY, -depth)
                .rotate(rotation).scale(HAND_SCALE).translate(-horn.x, -horn.y, -horn.z);
    }

    /** Align the world effect with the hand buffer's actual screen-space horn despite differing FOV. */
    static Socket lift(Matrix4fc handProjection, Matrix4fc inverseWorldClip, Vector3f horn, Vector3f axis,
                       Vec3 camera, Quaternionf cameraRotation) {
        if (horn.z >= -.05f) return null;
        var screen = handProjection.transformProject(new Vector3f(horn));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        var near = inverseWorldClip.transformProject(new Vector3f(screen.x, screen.y, -1));
        var far = inverseWorldClip.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!near.isFinite() || !far.isFinite()) return null;
        Vec3 forward = vec(new Vector3f(0, 0, -1).rotate(cameraRotation));
        Vec3 start = vec(near), line = vec(far).subtract(start);
        double span = line.dot(forward);
        if (span <= 1e-6) return null;
        // The hand's depth is screen-framing only. Render the born effect a real block out from the eye.
        Vec3 origin = camera.add(start.add(line.scale((.90 - start.dot(forward)) / span)));
        return new Socket(origin, vec(new Vector3f(axis).rotate(cameraRotation)).normalize());
    }

    static Vec3 vec(Vector3f value) { return new Vec3(value.x, value.y, value.z); }
}
