package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Class 163 has a short, wide receiver and a separate hand-camera and palm fit. */
final class VisibombHeldPose {
    static final float PALM_SCALE = .93F;
    static final float HAND_SCALE = 1.06F;
    static final float SIDE = .43F;
    static final float LOW = -.43F;
    private static final float GRIP_X = -.037F, GRIP_Y = -.021F, GRIP_Z = .155F;

    record Sample(float[] vertices, float[] normals, Vector3f mouth) {}

    private VisibombHeldPose() {}

    static Sample sample(Rac1AnimatedAsset weapon, int sequence, float age) {
        var animation = weapon.animations()[sequence];
        float[] vertices = new float[weapon.mesh().positions().length], normals = new float[vertices.length];
        var bones = Rac1AnimationEvaluator.evaluate(weapon.skeleton(), animation, age, 1);
        Rac1AnimationEvaluator.pose(weapon.mesh(), bones, vertices, normals);
        float front = -Float.MAX_VALUE;
        for (int i = 2; i < vertices.length; i += 3) front = Math.max(front, vertices[i]);
        // Center the visible forward rim, not the attachment list inside the receiver.
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < vertices.length; i += 3) {
            if (vertices[i + 2] < front - .025F) continue;
            minX = Math.min(minX, vertices[i]);
            maxX = Math.max(maxX, vertices[i]);
            minY = Math.min(minY, vertices[i + 1]);
            maxY = Math.max(maxY, vertices[i + 1]);
        }
        return new Sample(vertices, normals, new Vector3f((minX + maxX) / 2, (minY + maxY) / 2, front));
    }

    static float duration(Rac1AnimatedAsset weapon, int sequence) {
        var times = weapon.animations()[sequence].times();
        return times[times.length - 1];
    }

    static Quaternionf direction(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static void alignPalm(Matrix4f socket, float yaw, float pitch) {
        socket.rotate(palmRotation(socket, yaw, pitch)).scale(PALM_SCALE).translate(-GRIP_X, -GRIP_Y, -GRIP_Z);
    }

    static Quaternionf palmRotation(Matrix4fc socket, float yaw, float pitch) {
        return new Quaternionf().setFromUnnormalized(socket).normalize().invert().mul(direction(yaw, pitch));
    }

    static Vector3f grip() { return new Vector3f(GRIP_X, GRIP_Y, GRIP_Z); }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample idle) {
        float fx = projection.m00(), fy = projection.m11();
        if (!(fx > 0) || !(fy > 0) || !Float.isFinite(fx) || !Float.isFinite(fy)) return null;
        float hand = left ? -1 : 1;
        var rotation = direction(180 - hand * 7, -4);
        var mouth = idle.mouth();
        var point = new Vector3f();
        float depth = .90F;
        for (int i = 0; i < idle.vertices().length; i += 3) {
            point.set(idle.vertices()[i], idle.vertices()[i + 1], idle.vertices()[i + 2])
                    .sub(mouth).mul(HAND_SCALE).rotate(rotation);
            float outward = hand * point.x * fx;
            depth = Math.max(depth, point.z + .28F);
            depth = Math.max(depth, (outward + 1.10F * point.z) / (1.10F - SIDE));
            depth = Math.max(depth, (-outward + .68F * point.z) / (.68F + SIDE));
            depth = Math.max(depth, (-point.y * fy + 1.15F * point.z) / (1.15F + LOW));
            depth = Math.max(depth, (point.y * fy + .65F * point.z) / (.65F - LOW));
        }
        return new Matrix4f().translation(hand * SIDE * depth / fx, LOW * depth / fy, -depth)
                .rotate(rotation).scale(HAND_SCALE).translate(-mouth.x, -mouth.y, -mouth.z);
    }

    static Vec3 lift(Matrix4fc handProjection, Matrix4fc inverseWorld, Vector3f mouth, Vec3 eye,
                     Vec3 forward, Vec3 accepted) {
        double depth = accepted.subtract(eye).dot(forward);
        if (depth < .10 || depth > 2 || mouth.z > -.05F) return null;
        var screen = handProjection.transformProject(new Vector3f(mouth));
        if (!screen.isFinite() || Math.abs(screen.x) >= 1 || Math.abs(screen.y) >= 1) return null;
        var near = inverseWorld.transformProject(new Vector3f(screen.x, screen.y, -1));
        var far = inverseWorld.transformProject(new Vector3f(screen.x, screen.y, .9F));
        if (!near.isFinite() || !far.isFinite()) return null;
        var ray = vec(far).subtract(vec(near));
        var span = ray.dot(forward);
        return span <= 1e-6 ? null : eye.add(vec(near)).add(ray.scale((depth - vec(near).dot(forward)) / span));
    }

    static Vec3 join(Vec3 rendered, Vec3 accepted, Vec3 mouth) {
        double t = Math.clamp(rendered.distanceTo(accepted) / 1.4, 0, 1);
        return rendered.add(mouth.subtract(accepted).scale(1 - t * t * (3 - 2 * t)));
    }

    static Vec3 vec(Vector3f point) { return new Vec3(point.x, point.y, point.z); }
}
