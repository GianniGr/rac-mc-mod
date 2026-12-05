package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Camera;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Camera math in original scene units and axes; the Minecraft camera is never consulted. */
final class ShipTravelCamera {
    private static final float SOURCE_NEAR = 16.0f;
    private static final float SOURCE_FAR = 524_288.0f;

    record View(Vector3f eye, Matrix4f view, float horizontalTan, float skyTan) {
        Matrix4f project(float aspect, boolean sky) {
            float tan = sky ? skyTan : horizontalTan;
            return new Matrix4f().perspective(verticalFov(tan, aspect), aspect, SOURCE_NEAR,
                    SOURCE_FAR).mul(view);
        }
    }

    private ShipTravelCamera() {}

    static View sample(Camera current, Camera next, float fraction) {
        float blend = next.cut() ? 0 : fraction;
        Quaternionf rotation = rotation(current);
        if (blend != 0) rotation.slerp(rotation(next), blend);
        Matrix3f axes = new Matrix3f().rotation(rotation);
        var first = current.eye();
        var second = next.eye();
        Vector3f eye = new Vector3f(first.x(), first.y(), first.z())
                .lerp(new Vector3f(second.x(), second.y(), second.z()), blend);
        // Source columns are the authored axes: camera right = -X, up = Y, forward = -Z.
        // The GL camera looks down -Z; keep the source's handedness rather than rebuilding up.
        Matrix4f view = new Matrix4f()
                .m00(-axes.m00()).m10(-axes.m01()).m20(-axes.m02())
                .m01(axes.m10()).m11(axes.m11()).m21(axes.m12())
                .m02(axes.m20()).m12(axes.m21()).m22(axes.m22())
                .translate(-eye.x, -eye.y, -eye.z);
        float tan = lerp(current.horizontalHalfTangent(), next.horizontalHalfTangent(), blend);
        float skyTan = lerp(current.skyHorizontalHalfTangent(), next.skyHorizontalHalfTangent(), blend);
        return new View(eye, view, tan, skyTan);
    }

    private static Quaternionf rotation(Camera key) {
        var angles = key.euler();
        return new Quaternionf().rotationZYX(angles.z(), angles.y(), angles.x());
    }

    private static float lerp(float from, float to, float blend) {
        return from + (to - from) * blend;
    }

    static float verticalFov(float horizontalTan, float aspect) {
        return (float) (2 * Math.atan(horizontalTan / aspect));
    }

    static float projectionAspect(int sourceHz) {
        // The original uses non-square output pixels. Keep these tangents inside a 4:3 picture.
        return 1 / (sourceHz == 50 ? .756f : .775f);
    }
}
