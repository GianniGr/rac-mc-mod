package com.github.giannigr.racmc.presentation.client.crank;

import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig.Part;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/** Fits a rigid avatar arm and wrench to a common grip without stretching either. */
final class CrankGrip {
    private static final double EPSILON = 1e-8;

    private CrankGrip() {}

    record Fit(Part arm, Matrix4f itemAdjustment) {}

    /**
     * The jaw target and the preferred orientation are in the native avatar's model frame, before
     * its root tilt. Jaw offset and wrench scale must match the mesh actually rendered in hand.
     */
    static @Nullable Fit fit(Part preferredArm, boolean left, boolean slim, Vec3 jawTarget,
            Quaternionfc preferredWrench, Matrix4fc wrenchJaw, float wrenchScale) {
        if (!(wrenchScale > 0) || !preferredWrench.isFinite()) return null;
        float slimOffset = slim ? (left ? -.5f : .5f) : 0;
        var arm = WrenchSteveRig.modelPart(preferredArm, slimOffset);
        var socket = WrenchSteveRig.nativeSocket(new Matrix4f(), preferredArm, left, slim);
        var pivot = arm.getTranslation(new Vector3f());
        var naturalPalm = socket.getTranslation(new Vector3f());
        var jawFromPalm = wrenchJaw.getTranslation(new Vector3f()).mul(wrenchScale);
        Vec3 seated = palm(vec(pivot), vec(naturalPalm), jawTarget,
                pivot.distance(naturalPalm), jawFromPalm.length());
        if (seated == null) return null;

        var preferredArmRotation = arm.getNormalizedRotation(new Quaternionf());
        var armRotation = new Quaternionf()
                .rotationTo(naturalPalm.sub(pivot).normalize(), point(seated).sub(pivot).normalize())
                .mul(preferredArmRotation).normalize();
        var angles = euler(armRotation);
        var aimedArm = new Part(preferredArm.x(), preferredArm.y(), preferredArm.z(),
                angles.x, angles.y, angles.z);
        var aimedSocket = WrenchSteveRig.nativeSocket(new Matrix4f(), aimedArm, left, slim);
        var actualPalm = aimedSocket.getTranslation(new Vector3f());
        var toolDirection = preferredWrench.transform(new Vector3f(jawFromPalm)).normalize();
        var targetDirection = point(jawTarget).sub(actualPalm).normalize();
        var toolRotation = new Quaternionf().rotationTo(toolDirection, targetDirection)
                .mul(preferredWrench);
        var actualWrench = new Matrix4f().translation(actualPalm).rotate(toolRotation);
        return new Fit(aimedArm, aimedSocket.invert().mul(actualWrench));
    }

    static Vector3f euler(Quaternionf quaternion) {
        var rotation = new Matrix4f().rotate(quaternion);
        // The quaternion ZYX conversion in this runtime does not round-trip the arm's X angle.
        return Math.abs(rotation.m02()) < 1 ? rotation.getEulerAnglesZYX(new Vector3f())
                : new Vector3f((float) Math.atan2(-rotation.m21(), rotation.m11()),
                        Math.copySign((float) (Math.PI / 2), -rotation.m02()), 0);
    }

    /**
     * The palm lies on the intersection of two spheres: native shoulder-to-palm length
     * and evaluated wrench palm-to-jaw length. Prefer the side of the source hand pose.
     * Inputs use the same space and scale. The caller retains its normal pose when there is no fit.
     */
    static @Nullable Vec3 palm(Vec3 shoulder, Vec3 preferredPalm, Vec3 jaw,
            double armLength, double wrenchLength) {
        Vec3 separation = jaw.subtract(shoulder);
        double distance = separation.length();
        if (!Double.isFinite(distance) || !Double.isFinite(preferredPalm.lengthSqr())
                || !Double.isFinite(armLength) || !Double.isFinite(wrenchLength)
                || !(armLength > 0) || !(wrenchLength > 0)
                || distance > armLength + wrenchLength + EPSILON
                || distance < Math.abs(armLength - wrenchLength) - EPSILON) return null;
        if (distance < EPSILON) {
            Vec3 preferred = preferredPalm.subtract(shoulder).normalize();
            return preferred.lengthSqr() == 0 ? null : shoulder.add(preferred.scale(armLength));
        }
        Vec3 axis = separation.scale(1 / distance);
        double along = (armLength * armLength - wrenchLength * wrenchLength + distance * distance)
                / (2 * distance);
        Vec3 center = shoulder.add(axis.scale(along));
        var radial = preferredPalm.subtract(center);
        radial = radial.subtract(axis.scale(radial.dot(axis))).normalize();
        if (radial.lengthSqr() == 0) {
            radial = axis.cross(Math.abs(axis.y) < .9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
        }
        double radius = Math.sqrt(Math.max(0, armLength * armLength - along * along));
        return center.add(radial.scale(radius));
    }

    private static Vec3 vec(Vector3f point) {
        return new Vec3(point.x, point.y, point.z);
    }

    private static Vector3f point(Vec3 vector) {
        return new Vector3f((float) vector.x, (float) vector.y, (float) vector.z);
    }
}
