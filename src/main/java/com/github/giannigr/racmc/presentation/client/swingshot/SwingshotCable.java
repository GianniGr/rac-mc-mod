package com.github.giannigr.racmc.presentation.client.swingshot;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Source-style camera-facing strip; each quad must fit entirely inside checked space. */
final class SwingshotCable {
    private static final double STEP = 0.2;
    private static final double HALF_WIDTH = 0.05;
    private static final double MAX_LENGTH = 32; // Native target search is bounded to 30 blocks.

    record CrossSection(Vec3 low, Vec3 high) {}

    private SwingshotCable() {}

    static List<CrossSection> strip(Vec3 heldJoint, Vec3 hook, Vec3 camera, double settledSeconds,
                                    boolean swing, Predicate<AABB> empty) {
        Vec3 span = hook.subtract(heldJoint);
        double length = span.length();
        if (!(length >= 0.01 && length <= MAX_LENGTH)) return List.of();
        Vec3 axis = span.scale(1 / length);
        Vec3 side = axis.cross(camera.subtract(heldJoint)).normalize();
        if (side.lengthSqr() == 0) side = axis.cross(new Vec3(0, 1, 0)).normalize();
        if (side.lengthSqr() == 0) side = new Vec3(1, 0, 0);

        double sourceTicks = Math.max(0, settledSeconds * 60);
        double amplitude = 0.28 * Math.pow(swing ? 0.4 : 0.9, sourceTicks);
        double phase = sourceTicks * Math.toRadians(40);
        Vec3 width = side.scale(HALF_WIDTH);
        int quads = (int) Math.ceil(length / STEP);
        var sections = new ArrayList<CrossSection>(quads + 1);
        CrossSection previous = null;
        for (int i = 0; i <= quads; i++) {
            double fraction = (double) i / quads;
            double wiggle = i == 0 || i == quads ? 0 : amplitude * Math.sin(Math.PI * fraction)
                    * Math.sin(Math.PI * fraction * length) * Math.cos(phase);
            Vec3 center = heldJoint.lerp(hook, fraction).add(side.scale(wiggle));
            var section = new CrossSection(center.subtract(width), center.add(width));
            if (previous != null) {
                var area = new AABB(previous.low(), previous.high()).minmax(new AABB(section.low(), section.high()));
                if (!empty.test(area.inflate(0.001))) return List.of();
            }
            sections.add(section);
            previous = section;
        }
        return sections;
    }

    /**
     * The held item has a separate projection/FOV. Match its projected joint on the
     * same world-screen ray and forward depth as the rendered joint. An old
     * frame cannot attach that joint to a server hand now far from it.
     */
    static Vec3 firstPersonJoint(Matrix4fc handProjection, Matrix4fc inverseWorld,
                                 Vector3f handJoint, Vec3 camera, Vec3 forward, Vec3 serverOrigin) {
        double depth = -handJoint.z;
        if (!(depth >= 0.1 && depth <= 3)) return null;
        var pixel = handProjection.transformProject(handJoint, new Vector3f());
        if (!pixel.isFinite() || Math.abs(pixel.x) > 1 || Math.abs(pixel.y) > 1) return null;
        var near = inverseWorld.transformProject(pixel.x, pixel.y, -1, new Vector3f());
        var far = inverseWorld.transformProject(pixel.x, pixel.y, 0.9f, new Vector3f());
        if (!near.isFinite() || !far.isFinite()) return null;
        Vec3 rayStart = new Vec3(near.x, near.y, near.z);
        Vec3 ray = new Vec3(far.x, far.y, far.z).subtract(rayStart);
        double forwardSpan = ray.dot(forward);
        if (forwardSpan <= 1e-6) return null;
        var joint = camera.add(rayStart.add(ray.scale((depth - rayStart.dot(forward)) / forwardSpan)));
        return joint.distanceToSqr(serverOrigin) <= 4 ? joint : null;
    }
}
