package com.github.giannigr.racmc.presentation.client.ryno;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source grip +X is upright and the common muzzle-face normal is +Z. */
public final class RynoView {
    public static final float HAND_SCALE = 1.331491f;
    public static final float SCREEN_X = .46f, SCREEN_Y = -.48f;
    static final float DRAW_SECONDS = .30f;
    static final int JOIN_TICKS = 5;
    // Measured class-457 tail, nose and cross-section at original full size.
    static final double TAIL = .261083, NOSE = .423925, RADIUS = .175108;

    public record Pose(float[] vertices, float[] normals, Vector3f[] sockets, Vector3f[] bores) {}
    record Socket(Vec3 lip, Vec3 bore, float scale) {}
    record Flight(Vec3 center, Vec3 heading, Vec3 exhaust, float scale) {}

    private RynoView() {}

    public static Pose sample(Rac1AnimatedAsset model, int sequence, float time) {
        var animation = model.animations()[sequence];
        var vertices = new float[model.mesh().positions().length];
        var normals = new float[vertices.length];
        var bones = Rac1AnimationEvaluator.evaluate(model.skeleton(), animation, time, 1);
        Rac1AnimationEvaluator.pose(model.mesh(), bones, vertices, normals);
        var attachments = Rac1AnimationEvaluator.evaluateChain(model.skeleton(), animation, time);
        var sockets = new Vector3f[9];
        var bores = new Vector3f[9];
        for (int i = 0; i < sockets.length; i++) {
            var chain = model.attachmentChain(i);
            int joint = chain[chain.length - 1] * 16;
            sockets[i] = new Vector3f(attachments[joint + 12], attachments[joint + 13], attachments[joint + 14]);
            bores[i] = new Vector3f(attachments[joint + 8], attachments[joint + 9], attachments[joint + 10]).normalize();
        }
        return new Pose(vertices, normals, sockets, bores);
    }

    public static Quaternionf aim(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    public static Quaternionf palmCorrection(Matrix4fc renderPalm, float yaw, float pitch) {
        return new Quaternionf().setFromUnnormalized(renderPalm).normalize().invert().mul(aim(yaw, pitch));
    }

    /** Solve the hand view around the center of the nine actual barrel centers. */
    public static Matrix4f firstPerson(Matrix4fc projection, boolean left, Pose idle, float[][] drawKeys) {
        float focalX = projection.m00(), focalY = projection.m11();
        if (!(focalX > 0) || !(focalY > 0) || !Float.isFinite(focalX) || !Float.isFinite(focalY)) return null;
        int side = left ? -1 : 1;
        var rotation = aim(180 - side * 15, -8);
        var pivot = idle.sockets()[4];
        float depth = fitDepth(idle.vertices(), rotation, pivot, focalX, focalY, side, 1.2f);
        for (float[] key : drawKeys) depth = fitDepth(key, rotation, pivot, focalX, focalY, side, depth);
        return new Matrix4f()
                .translation(side * SCREEN_X * depth / focalX, SCREEN_Y * depth / focalY, -depth)
                .rotate(rotation).scale(HAND_SCALE).translate(-pivot.x, -pivot.y, -pivot.z);
    }

    private static float fitDepth(float[] vertices, Quaternionf rotation, Vector3f pivot,
                                  float focalX, float focalY, int side, float depth) {
        var offset = new Vector3f();
        for (int i = 0; i < vertices.length; i += 3) {
            offset.set(vertices[i], vertices[i + 1], vertices[i + 2]).sub(pivot).mul(HAND_SCALE).rotate(rotation);
            // Only the bottom/outside can crop. The upper edge stays below the reticle.
            depth = Math.max(depth, offset.z + .28f);
            depth = Math.max(depth, (side * offset.x * focalX + 1.15f * offset.z) / (1.15f - SCREEN_X));
            depth = Math.max(depth, (-offset.y * focalY + 1.24f * offset.z) / (1.24f + SCREEN_Y));
            depth = Math.max(depth, (offset.y * focalY - .10f * offset.z) / (-.10f - SCREEN_Y));
        }
        return depth;
    }

    static Socket worldSocket(Matrix4fc matrix, Pose pose, int barrel, Vec3 camera, float scale) {
        var local = pose.sockets()[barrel];
        var lip = matrix.transformPosition(new Vector3f(local));
        var bore = matrix.transformDirection(new Vector3f(pose.bores()[barrel]));
        return new Socket(camera.add(vec(lip)), vec(bore).normalize(), scale);
    }

    static Socket liftSocket(Matrix4fc handProjection, Matrix4fc inverseWorld, Matrix4fc handPose, Pose pose,
                             int barrel, Vec3 eye, Vec3 forward, Vec3 accepted) {
        var local = pose.sockets()[barrel];
        var lip = handPose.transformPosition(new Vector3f(local));
        var probe = handPose.transformPosition(new Vector3f(pose.bores()[barrel]).mul(.24f).add(local));
        double depth = accepted.subtract(eye).dot(forward);
        if (depth < .10 || depth > 3 || lip.z > -.05f || probe.z > -.05f) return null;
        Vec3 worldLip = lift(handProjection, inverseWorld, lip, forward, depth);
        Vec3 worldProbe = lift(handProjection, inverseWorld, probe, forward, depth * probe.z / lip.z);
        if (worldLip == null || worldProbe == null) return null;
        Vec3 bore = worldProbe.subtract(worldLip);
        double scale = bore.length() / (.24 * HAND_SCALE);
        return scale > .06 && scale < 3 ? new Socket(eye.add(worldLip), bore.normalize(), (float) scale) : null;
    }

    private static Vec3 lift(Matrix4fc hand, Matrix4fc inverseWorld, Vector3f point, Vec3 forward, double depth) {
        var ndc = hand.transformProject(new Vector3f(point));
        if (!ndc.isFinite() || Math.abs(ndc.x) >= 1.05f || Math.abs(ndc.y) >= 1.05f) return null;
        var start = inverseWorld.transformProject(new Vector3f(ndc.x, ndc.y, -1));
        var end = inverseWorld.transformProject(new Vector3f(ndc.x, ndc.y, .9f));
        if (!start.isFinite() || !end.isFinite()) return null;
        var origin = vec(start);
        var span = vec(end).subtract(origin);
        double projection = span.dot(forward);
        return projection > 1e-6 ? origin.add(span.scale((depth - origin.dot(forward)) / projection)) : null;
    }

    static Flight join(Vec3 launch, Vec3 aim, Flight tracked, Socket socket, double age,
                       java.util.function.BiPredicate<Vec3, Vec3> clear,
                       java.util.function.Predicate<AABB> empty) {
        if (socket == null || age >= JOIN_TICKS || tracked.center().distanceToSqr(launch) > 9
                || socket.bore().dot(aim) < .55 || !clear.test(launch, socket.lip())) return tracked;
        var startCenter = socket.lip().add(socket.bore().scale(TAIL * tracked.scale() * socket.scale()));
        var offset = startCenter.subtract(launch);
        if (offset.lengthSqr() > 2.25) return tracked;
        double t = Math.clamp(age / JOIN_TICKS, 0, 1);
        double weight = 1 - t * t * (3 - 2 * t);
        var center = tracked.center().add(offset.scale(weight));
        var heading = tracked.heading().lerp(socket.bore(), weight).normalize();
        float scale = tracked.scale() * (float) (1 + (socket.scale() - 1) * weight);
        var tail = center.subtract(heading.scale(TAIL * scale));
        if (!clear.test(tracked.center(), center) || !clear.test(socket.lip(), tail)
                || !empty.test(bounds(center, heading, scale))) return tracked;
        return new Flight(center, heading, tail, scale);
    }

    static AABB bounds(Vec3 center, Vec3 heading, float scale) {
        return new AABB(center.subtract(heading.scale(TAIL * scale)), center.add(heading.scale(NOSE * scale)))
                .inflate(radial(heading.x) * scale, radial(heading.y) * scale, radial(heading.z) * scale);
    }

    private static double radial(double axis) { return RADIUS * Math.sqrt(Math.max(0, 1 - axis * axis)); }

    static Vec3 vec(Vector3f v) { return new Vec3(v.x, v.y, v.z); }
}
