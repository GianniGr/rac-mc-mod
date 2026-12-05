package com.github.giannigr.racmc.presentation.client.gold;

import static com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig.Joint.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig.Frame;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig.Joint;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Fits the authored landmarks to the flat native Steve parts, in model pixels and radians. */
final class Rac1GoldBoltPose {
    static final float PLAYER_RENDER_SCALE = 0.9375f;
    static final float MODEL_ORIGIN_Y = 1.501f;
    private static final float LEG_LENGTH = 12;

    record Part(Vector3f pivot, Quaternionf rotation) {
        Vector3f at(float x, float y, float z) {
            return rotation.transform(new Vector3f(x, y, z)).add(pivot);
        }
    }

    record Pose(Part body, Part head, Part rightArm, Part leftArm, Part rightLeg, Part leftLeg,
                Vector3f rightPalm) {}

    private Rac1GoldBoltPose() {}

    static Pose fit(Frame first, Frame frame, boolean slim) {
        var pelvisMotion = toModel(relative(frame, ROOT, PELVIS).sub(relative(first, ROOT, PELVIS)));
        var pelvis = new Vector3f(clamp(pelvisMotion.x * 7, 1.1f), 12, clamp(pelvisMotion.z * 7, 1.1f));
        float dip = Math.clamp(pelvisMotion.y * 14, -0.5f, 2.5f);
        Part rightLeg = leg(first, frame, pelvis, dip, RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE, -1.9f);
        Part leftLeg = leg(first, frame, pelvis, dip, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 1.9f);
        // The leg pivots follow the stance but each sole stays on the native ground plane.
        // Collapse the pelvis-to-chest chain to a single torso about its bottom edge.
        pelvis.y = (rightLeg.pivot.y + leftLeg.pivot.y) / 2 + dip * .42f;
        var torso = torso(frame).mul(torso(first).conjugate());
        var body = new Part(pelvis.sub(torso.transform(new Vector3f(0, 12, 0))), torso);
        var headTilt = toModel(relative(frame, NECK, HEAD).sub(relative(first, NECK, HEAD)));
        var head = new Part(body.at(0, 0, 0), new Quaternionf(torso)
                .rotateX(clamp(-headTilt.z * 3, .25f))
                .rotateZ(clamp(headTilt.x * 3, .25f)));
        Part rightArm = arm(first, frame, body, slim, RIGHT_SHOULDER, RIGHT_ELBOW, RIGHT_WRIST, RIGHT_PALM, -5);
        Part leftArm = arm(first, frame, body, slim, LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST, LEFT_PALM, 5);
        // Native right cube centers are -1px (wide) and -.5px (slim) from their pivots.
        return new Pose(body, head, rightArm, leftArm, rightLeg, leftLeg, rightArm.at(slim ? -.5f : -1, 9.5f, 0));
    }

    private static Quaternionf torso(Frame frame) {
        var down = toModel(relative(frame, CHEST, PELVIS));
        var left = toModel(relative(frame, RIGHT_SHOULDER, LEFT_SHOULDER));
        return orientation(down, left);
    }

    private static Part arm(Frame first, Frame frame, Part body, boolean slim,
                            Joint shoulder, Joint elbow, Joint wrist, Joint palm, float across) {
        var shoulderMotion = toModel(relative(frame, CHEST, shoulder).sub(relative(first, CHEST, shoulder)));
        var pivot = body.at(across + clamp(shoulderMotion.x * 6, .9f),
                (slim ? 2.5f : 2) + clamp(shoulderMotion.y * 6, .9f),
                clamp(shoulderMotion.z * 6, .9f));
        // A rigid Minecraft arm follows the whole reach, with separate upper/lower directional
        // input and bounded socket roll. Use a fixed side reference even when pointing upward.
        var reach = unit(toModel(relative(frame, shoulder, palm)), 0, 1, 0).mul(.72f)
                .add(unit(toModel(relative(frame, shoulder, elbow)), 0, 1, 0).mul(.13f))
                .add(unit(toModel(relative(frame, elbow, wrist)), 0, 1, 0).mul(.15f));
        reach = unit(reach, 0, 1, 0);
        reach.x = clamp(reach.x, .85f);
        var rotation = orientation(reach, new Vector3f(1, 0, 0));
        var socket = unit(toModel(relative(frame, wrist, palm)), 0, 0, -1);
        float roll = socket.dot(rotation.transform(new Vector3f(1, 0, 0))) * .5f;
        return new Part(pivot, rotation.rotateY(roll));
    }

    private static Part leg(Frame first, Frame frame, Vector3f pelvis, float dip,
                            Joint hip, Joint knee, Joint ankle, float across) {
        var ankleMotion = toModel(relative(frame, ROOT, ankle).sub(relative(first, ROOT, ankle)));
        var legMotion = toModel(relative(frame, hip, knee).sub(relative(first, hip, knee)));
        float hipX = pelvis.x + across;
        float hipZ = pelvis.z;
        float footX = across + clamp(ankleMotion.x * 9, 3.2f);
        float footZ = clamp(ankleMotion.z * 9 + Math.signum(-across) * Math.max(dip, 0)
                + legMotion.z * 4, 5.7f);
        float x = footX - hipX;
        float z = footZ - hipZ;
        float y = (float) Math.sqrt(LEG_LENGTH * LEG_LENGTH - x * x - z * z);
        var down = new Vector3f(x, y, z);
        return new Part(new Vector3f(hipX, 24 - y, hipZ), orientation(down, new Vector3f(1, 0, 0)));
    }

    private static Vector3f relative(Frame frame, Joint from, Joint to) {
        return frame.joint(to).sub(frame.joint(from));
    }

    static Vector3f toModel(Vector3f point) {
        return new Vector3f(-point.z, -point.y, -point.x);
    }

    /** Inverse basis, including the native model scale and ground-relative Y origin. */
    static Vector3f toStage(Vector3f model) {
        return new Vector3f(-model.z / 16, MODEL_ORIGIN_Y - model.y / 16, -model.x / 16)
                .mul(PLAYER_RENDER_SCALE);
    }

    private static Quaternionf orientation(Vector3f down, Vector3f left) {
        unit(down, 0, 1, 0);
        left.fma(-left.dot(down), down);
        if (left.lengthSquared() < 1e-6f) {
            if (Math.abs(down.x) < .9f) left.set(1, 0, 0).fma(-down.x, down);
            else left.set(0, 0, 1).fma(-down.z, down);
        }
        left.normalize();
        return new Matrix3f().setColumn(0, left).setColumn(1, down)
                .setColumn(2, left.cross(down, new Vector3f())).getNormalizedRotation(new Quaternionf());
    }

    private static Vector3f unit(Vector3f direction, float x, float y, float z) {
        return direction.lengthSquared() > 1e-6f ? direction.normalize() : direction.set(x, y, z);
    }

    private static float clamp(float value, float limit) {
        return Math.clamp(value, -limit, limit);
    }

    static float weight(float seconds, float end) {
        return smooth(seconds / .28f) * smooth((end - seconds) / .27f);
    }

    /**
     * Keeps the independent intro and release from bolt sequence 1. In the gather/lift the
     * measured palm-to-bolt difference guides the original path toward the shorter native rig.
     */
    static Vector3f guide(Vector3f free, Vector3f sourceBolt, Frame frame, Pose pose, float seconds, float playerScale) {
        float contact = .82f * smooth((seconds - .78f) / .75f) * smooth((5.56f - seconds) / .28f);
        var separation = sourceBolt.sub(frame.joint(RIGHT_PALM), new Vector3f());
        separation.x = clamp(separation.x * .8f, .85f);
        separation.y = Math.clamp(separation.y * .53f, -.55f, 1.32f);
        separation.z = clamp(separation.z * .85f, .85f);
        return free.lerp(toStage(pose.rightPalm).mul(playerScale).add(separation), contact, new Vector3f());
    }

    private static float smooth(float fraction) {
        float t = Math.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
