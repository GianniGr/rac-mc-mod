package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The class-483 pivot is the palm; class +X runs forward under the device's face. */
public final class DroneFit {
    static final float PALM_SCALE = .62f;
    static final float CAMERA_SCALE = 1.18f;
    static final float SIDE = .43f;
    static final float HEIGHT = -.47f;
    private static final float PITCH_DOWN = 13;

    // Explicit Minecraft release socket on the front edge of the held class. The original
    // Drone Device deployment starts in front of the owner, not at a class-483 joint.
    static Vector3f socket() { return new Vector3f(.606f, -.024f, .163f); }

    record Sample(float[] vertices, float[] normals, Vector3f[] trails) {}

    private DroneFit() {}

    static Sample sample(Rac1AnimatedAsset art, int sequence, boolean flight) {
        var clip = art.animations()[sequence];
        var positions = new float[art.mesh().positions().length];
        var normals = new float[positions.length];
        Rac1AnimationEvaluator.pose(art.mesh(), Rac1AnimationEvaluator.evaluate(art.skeleton(), clip, 0, 1),
                positions, normals);
        var trails = new Vector3f[flight ? 2 : 0];
        if (flight) {
            var matrices = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), clip, 0);
            for (int i = 0; i < trails.length; i++) {
                var joints = art.attachmentChain(i);
                int at = joints[joints.length - 1] * 16;
                trails[i] = new Vector3f(matrices[at + 12], matrices[at + 13], matrices[at + 14]);
            }
        }
        return new Sample(positions, normals, trails);
    }

    static Quaternionf direction(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateY((float) -Math.PI / 2);
    }

    static Matrix4f palm(Matrix4fc hand, float yaw, float pitch, boolean aiming) {
        var facing = direction(yaw, aiming ? pitch : PITCH_DOWN);
        var heldBasis = new Quaternionf().setFromUnnormalized(hand).normalize();
        return new Matrix4f().rotation(heldBasis.invert().mul(facing)).scale(PALM_SCALE);
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample pose) {
        float focalX = projection.m00(), focalY = projection.m11();
        if (!(focalX > 0) || !(focalY > 0) || !Float.isFinite(focalX) || !Float.isFinite(focalY)) return null;
        float side = left ? -1 : 1;
        var rotation = direction(180 - 12 * side, -12);
        var pivot = socket();
        var point = new Vector3f();
        float depth = .80f;
        for (int i = 0; i < pose.vertices().length; i += 3) {
            point.set(pose.vertices()[i], pose.vertices()[i + 1], pose.vertices()[i + 2])
                    .sub(pivot).mul(CAMERA_SCALE).rotate(rotation);
            float outward = side * point.x * focalX;
            depth = Math.max(depth, point.z + .28f);
            depth = Math.max(depth, (outward + 1.08f * point.z) / (1.08f - SIDE));
            depth = Math.max(depth, (-outward - .12f * point.z) / (SIDE - .12f));
            depth = Math.max(depth, (-point.y * focalY + 1.18f * point.z) / (1.18f + HEIGHT));
        }
        return new Matrix4f().translation(side * SIDE * depth / focalX, HEIGHT * depth / focalY, -depth)
                .rotate(rotation).scale(CAMERA_SCALE).translate(-pivot.x, -pivot.y, -pivot.z);
    }

    static Vec3 lift(Vector3f screen, Matrix4fc inverseWorldClip, Vec3 eye, Vec3 forward, Vec3 accepted) {
        double depth = accepted.subtract(eye).dot(forward);
        if (depth < .10 || depth > 2 || !screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1)
            return null;
        var close = inverseWorldClip.transformProject(new Vector3f(screen.x, screen.y, -1));
        var far = inverseWorldClip.transformProject(new Vector3f(screen.x, screen.y, .9f));
        if (!close.isFinite() || !far.isFinite()) return null;
        Vec3 origin = vector(close);
        Vec3 ray = vector(far).subtract(origin);
        double span = ray.dot(forward);
        return span <= 1e-6 ? null : eye.add(origin.add(ray.scale((depth - origin.dot(forward)) / span)));
    }

    static Vec3 vector(Vector3f v) { return new Vec3(v.x, v.y, v.z); }
}
