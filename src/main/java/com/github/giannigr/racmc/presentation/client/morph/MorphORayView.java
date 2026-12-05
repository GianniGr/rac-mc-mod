package com.github.giannigr.racmc.presentation.client.morph;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import java.util.function.BiPredicate;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source joint pose, independent hand-camera framing, and a collision-checked visual join. */
final class MorphORayView {
    static final int POINTS = 13;
    static final float PALM_SCALE = .62f, HAND_SCALE = 1.22f;
    static final float SIDE = .43f, HEIGHT = -.42f;
    static final float BORE_FACE_OFFSET = .230f;
    // Center of the rear trigger grip, below the bore rather than the class origin.
    static final float GRIP_X = -.185f, GRIP_Y = -.045f, GRIP_Z = .202f;

    record Sample(float[] vertices, float[] normals, float[] skin, Vector3f emitter) {}
    record Emitter(Vec3 position, Vec3 bore) {}

    private MorphORayView() {}

    static Sample idle(Rac1AnimatedAsset art) {
        return pose(art, 1, 0);
    }

    static Sample pose(Rac1AnimatedAsset art, int sequence, float time) {
        var animation = art.animations()[sequence];
        var skin = Rac1AnimationEvaluator.evaluate(art.skeleton(), animation, time, 1);
        float[] vertices = new float[art.mesh().positions().length], normals = new float[vertices.length];
        Rac1AnimationEvaluator.pose(art.mesh(), skin, vertices, normals);
        int[] chain = art.attachmentChain(0);
        int tip = chain[chain.length - 1] * 16;
        var pose = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), animation, time);
        // Joint 22 is the source emitter. Place the visible start on its bore just
        // ahead of the center plate that Minecraft's depth-tested model would hide.
        return new Sample(vertices, normals, skin,
                new Vector3f(pose[tip + 12], pose[tip + 13], pose[tip + 14] + BORE_FACE_OFFSET));
    }

    static Quaternionf aim(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Quaternionf palmCorrection(Matrix4fc socket, float yaw, float pitch) {
        return new Quaternionf().setFromUnnormalized(socket).normalize().invert().mul(aim(yaw, pitch));
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample idle) {
        float focalX = projection.m00(), focalY = projection.m11();
        if (!(focalX > 0) || !(focalY > 0) || !Float.isFinite(focalX) || !Float.isFinite(focalY)) return null;
        float side = left ? -1 : 1;
        var rotation = aim(180 - side * 8, -3);
        var pivot = idle.emitter();
        var vertex = new Vector3f();
        float depth = .8f;
        for (int i = 0; i < idle.vertices().length; i += 3) {
            vertex.set(idle.vertices()[i], idle.vertices()[i + 1], idle.vertices()[i + 2])
                    .sub(pivot).mul(HAND_SCALE).rotate(rotation);
            float outward = side * vertex.x * focalX;
            depth = Math.max(depth, vertex.z + .28f);
            // Clip only the rear at the bottom/outside; keep the silhouette off the reticle.
            depth = Math.max(depth, (outward + 1.07f * vertex.z) / (1.07f - SIDE));
            depth = Math.max(depth, (-outward - .06f * vertex.z) / (SIDE - .06f));
            depth = Math.max(depth, (-vertex.y * focalY + 1.11f * vertex.z) / (1.11f + HEIGHT));
            depth = Math.max(depth, (vertex.y * focalY + .75f * vertex.z) / (.75f - HEIGHT));
        }
        return new Matrix4f().translation(side * SIDE * depth / focalX, HEIGHT * depth / focalY, -depth)
                .rotate(rotation).scale(HAND_SCALE).translate(-pivot.x, -pivot.y, -pivot.z);
    }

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
        return span > 1e-6 ? camera.add(origin.add(line.scale((depth - origin.dot(forward)) / span))) : null;
    }

    static Emitter liftEmitter(Matrix4fc handProjection, Matrix4fc inverseWorldClip, Vector3f tip, Vector3f ahead,
                               Vec3 camera, Vec3 forward, Vec3 acceptedStart) {
        Vec3 a = lift(handProjection, inverseWorldClip, tip, camera, forward, acceptedStart);
        if (a == null) return null;
        // Use the same depth scale for both projected bore points. A fixed world
        // offset at the second point makes a close muzzle flare outward at wide FOV.
        double depth = acceptedStart.subtract(camera).dot(forward);
        Vec3 aheadDepth = camera.add(forward.scale(depth * ahead.z / tip.z));
        Vec3 b = lift(handProjection, inverseWorldClip, ahead, camera, forward, aheadDepth);
        return b == null ? null : new Emitter(a, b.subtract(a));
    }

    static Vec3[] chain(Vec3 start, Vec3 end, Emitter emitter, Vec3 eye, Vec3 camera,
                        BiPredicate<Vec3, Vec3> clear) {
        Vec3[] points = new Vec3[POINTS];
        for (int i = 0; i < POINTS; i++) points[i] = start.lerp(end, i / (double) (POINTS - 1));
        if (emitter == null || emitter.position().distanceToSqr(start) > .81
                || !clear.test(eye, emitter.position()) || !clear.test(camera, emitter.position())
                || !clear.test(emitter.position(), start)) return points;
        double length = start.distanceTo(end);
        int steps = length < 1.35 ? POINTS - 1 : Math.clamp(
                (int) Math.ceil(1.35 / length * (POINTS - 1)), 3, POINTS - 2);
        Vec3 goal = points[steps];
        Vec3 tangent = emitter.bore().normalize();
        Vec3 toGoal = goal.subtract(emitter.position());
        double forward = tangent.dot(toGoal);
        if (forward <= .01) return points;
        Vec3 handle = emitter.position().add(tangent.scale(Math.min(.27, forward * .7)));
        Vec3[] joined = points.clone();
        joined[0] = emitter.position();
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            Vec3 mid = handle.lerp(goal, t);
            joined[i] = i == steps ? goal : emitter.position().lerp(handle, t).lerp(mid, t);
            if (!clear.test(joined[i - 1], joined[i])) return points;
        }
        return joined;
    }

    static Vec3 vec(Vector3f v) {
        return new Vec3(v.x, v.y, v.z);
    }
}
