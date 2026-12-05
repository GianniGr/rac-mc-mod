package com.github.giannigr.racmc.presentation.client.swingshot;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Class d0 starts at Ratchet's wrist, points +Z to his palm, and has its launcher on +Y. */
final class SwingshotWrist {
    private static final float HALF_PI = (float) (Math.PI / 2);
    static final float WRIST_Y = 7.25f / 16;
    // Both discs: d0's worn collar near bind joint 16, in converted model axes.
    static final float CUFF_X = .01315f;
    static final float CUFF_Y = .01962f;
    static final float CUFF_HALF_WIDTH = .07289f;
    static final float CUFF_HALF_DEPTH = .06493f;
    private static final float LENGTH = 1.34f;
    private static final float EPSILON = .0001f;

    private SwingshotWrist() {}

    static boolean slim(Player player) {
        return player instanceof AbstractClientPlayer avatar && avatar.getSkin().model() == PlayerSkin.Model.SLIM;
    }

    static float armCenter(boolean left, boolean slim) {
        return (left ? 1 : -1) * (slim ? .5f : 1f) / 16;
    }

    static Matrix4f inArm(boolean left, boolean slim) {
        return new Matrix4f().translation(armCenter(left, slim), WRIST_Y, 0)
                .rotateX(-HALF_PI).scale(left ? -1 : 1, 1, 1);
    }

    /**
     * Map the measured oval collar onto the native square sleeve. Beyond the
     * contact surface retain the source offsets, instead of stretching the launcher.
     * The same map is applied to the moving cable socket.
     */
    static Vector3f fitPoint(float x, float y, float z, boolean slim, Vector3f out) {
        float u = (x - CUFF_X) / CUFF_HALF_WIDTH;
        float v = (y - CUFF_Y) / CUFF_HALF_DEPTH;
        float axis = Math.max(Math.abs(u), Math.abs(v));
        if (axis == 0) return out.set(0, 0, z * LENGTH);
        float radius = (float) Math.hypot(u, v);
        float towardEdge = Math.min(radius, 1) / axis;
        float beyondEdge = Math.max(0, 1 - 1 / radius);
        // Include the vanilla .25-pixel sleeve and .1 pixel of clearance per face.
        float halfWidth = (slim ? 1.85f : 2.35f) / 16;
        float halfDepth = 2.35f / 16;
        return out.set(u * halfWidth * towardEdge + (x - CUFF_X) * beyondEdge,
                v * halfDepth * towardEdge + (y - CUFF_Y) * beyondEdge, z * LENGTH);
    }

    static SwingshotPose.Sample worn(SwingshotPose.Sample source, boolean slim) {
        float[] points = source.points().clone();
        float[] normals = source.normals().clone();
        var point = new Vector3f();
        var dx = new Vector3f();
        var dy = new Vector3f();
        var normal = new Vector3f();
        for (int i = 0; i < points.length; i += 3) {
            float x = points[i], y = points[i + 1], z = points[i + 2];
            fitPoint(x, y, z, slim, point);
            fitPoint(x + EPSILON, y, z, slim, dx).sub(point).div(EPSILON);
            fitPoint(x, y + EPSILON, z, slim, dy).sub(point).div(EPSILON);
            points[i] = point.x;
            points[i + 1] = point.y;
            points[i + 2] = point.z;
            float determinant = dx.x * dy.y - dx.y * dy.x;
            if (determinant > 1e-4f) {
                normal.set((dy.y * normals[i] - dx.y * normals[i + 1]) / determinant,
                        (dx.x * normals[i + 1] - dy.x * normals[i]) / determinant, normals[i + 2] / LENGTH);
                if (normal.lengthSquared() > 0) normal.normalize();
                normals[i] = normal.x;
                normals[i + 1] = normal.y;
                normals[i + 2] = normal.z;
            }
        }
        var joint = source.joint();
        return new SwingshotPose.Sample(points, normals, fitPoint(joint.x, joint.y, joint.z, slim, new Vector3f()));
    }

    static Matrix4f inThirdPerson(boolean left, boolean slim, ModelPart arm) {
        float side = left ? -1 : 1;
        var slimShift = new Vector3f(slim ? side / 32 : 0, 0, 0);
        if (slim && arm != null) {
            // PlayerModel adds the half pixel to the pivot before arm rotation and scale.
            // Express that parent-space displacement in arm space before undoing the grip.
            var armPose = new PoseStack();
            arm.translateAndRotate(armPose);
            armPose.last().pose().invert().transformDirection(slimShift);
        }
        return new Matrix4f().translation(slimShift)
                .rotateX(-HALF_PI).rotateY(2 * HALF_PI).translate(side / 16, .125f, -.625f)
                .invert().mul(inArm(left, slim));
    }

    /** A posed view of the same raw vanilla arm cubes used by the worn item. */
    static Matrix4f firstPersonArm(boolean left, boolean slim) {
        int side = left ? -1 : 1;
        return new Matrix4f().translation(.50f * side, -.49f, -1.02f)
                .rotateY((float) Math.toRadians(23 * side))
                .rotateX((float) Math.toRadians(-76))
                // Match the native first-person arm's roll about the fitted reach.
                .rotateY((float) Math.toRadians(116 * side))
                .translate(-armCenter(left, slim), -WRIST_Y, 0);
    }

    static Matrix4f inFirstPerson(boolean left, boolean slim) {
        return firstPersonArm(left, slim).mul(inArm(left, slim));
    }
}
