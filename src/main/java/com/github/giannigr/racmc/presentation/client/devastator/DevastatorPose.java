package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.devastator.Rac1DevastatorModels;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source pose sampling and the explicit Minecraft hand-camera placement. */
final class DevastatorPose {
    static final double EQUIP_TICKS = 20;
    static final double RECOIL_TICKS = 10;
    // Same neutral sole-to-crown comparison as the Blaster, measured from both regional leases.
    static final float HAND_CAMERA_SCALE = (float) (1.875 / 1.408196092);
    // The pre-d27c813 carry used .70 in the native .9375 player palm,
    // putting the 1.21876-unit launcher at about .80 blocks long.
    static final float PALM_SCALE = .70f;
    static final float LIP_FROM_JOINT = .10748f;
    private static final float LIP_SIDE = .38f, LIP_HEIGHT = -.47f;
    private static final float INNER_EDGE = .86f, OUTER_CROP = 1.12f, BOTTOM_CROP = 1.38f;
    record Sample(float[] vertices, float[] normals, float[] skin, Vector3f muzzle, Vector3f bore) {
        Vector3f lip() { return new Vector3f(muzzle).fma(LIP_FROM_JOINT, bore); }
    }

    private DevastatorPose() {}

    static Sample sample(Rac1AnimatedAsset launcher, double equipAge, float authoredHz) {
        boolean equipping = equipAge >= 0 && equipAge < EQUIP_TICKS;
        float time = equipping ? (float) Math.max(0, equipAge / 20 - 1 / authoredHz) : 0;
        var clip = Rac1DevastatorModels.sequence(launcher, equipping ? 0 : 1);
        if (equipping) {
            // Sequence 0 wraps in the generic reader; held presentation is one take-out pass.
            int authoredCount = clip.sourceTiming().headerTimes16().length;
            time = Math.min(time, clip.times()[authoredCount - 1]);
        }
        float[] points = new float[launcher.mesh().positions().length];
        float[] normals = new float[points.length];
        float[] skin = Rac1AnimationEvaluator.evaluate(launcher.skeleton(), clip, time, 1);
        Rac1AnimationEvaluator.pose(launcher.mesh(), skin, points, normals);
        var chain = Rac1AnimationEvaluator.evaluateChain(launcher.skeleton(), clip, time);
        int joint = launcher.attachmentChain(0)[2] * 16;
        var muzzle = new Vector3f(chain[joint + 12], chain[joint + 13], chain[joint + 14]);
        var bore = new Vector3f(chain[joint], chain[joint + 1], chain[joint + 2]).normalize();
        return new Sample(points, normals, skin, muzzle, bore);
    }

    static Sample takeOut(Rac1AnimatedAsset launcher, Sample idle, double equipAge, double readyAge, float hz) {
        if (equipAge < 0 || equipAge >= EQUIP_TICKS) return idle;
        if (readyAge < 0) return sample(launcher, equipAge, hz);
        float weight = (float) Math.min(1, readyAge * hz / (20 * 4));
        if (weight == 1) return idle;
        // Snapshot the authored draw pose on the first attempt, as the original switches to seq 1.
        Sample draw = sample(launcher, equipAge - readyAge, hz);
        for (int i = 0; i < draw.vertices().length; i++) {
            draw.vertices()[i] += (idle.vertices()[i] - draw.vertices()[i]) * weight;
            draw.normals()[i] += (idle.normals()[i] - draw.normals()[i]) * weight;
        }
        draw.muzzle().lerp(idle.muzzle(), weight);
        draw.bore().lerp(idle.bore(), weight).normalize();
        return draw;
    }

    static Quaternionf recoil(Rac1AnimatedAsset hero, int hand, double age, boolean running) {
        if (hero == null || hand != 56 || age < 0 || age >= RECOIL_TICKS) return new Quaternionf();
        var clips = hero.animations();
        var standing = Arrays.stream(clips).filter(clip -> clip.name().equals("ratchet_sequence_54"))
                .findFirst().orElse(null);
        var action = running ? Arrays.stream(clips).filter(clip -> clip.name().equals("ratchet_sequence_73"))
                .findFirst().orElse(null) : standing;
        if (standing == null || action == null) return new Quaternionf();
        var reference = Rac1AnimationEvaluator.evaluateChain(hero.skeleton(), standing, 0);
        var posed = Rac1AnimationEvaluator.evaluateChain(hero.skeleton(), action, running ? 0 : (float) (age / 20));
        Quaternionf rest = rotation(reference, hand), now = rotation(posed, hand);
        // Item-local delta only. The vanilla player keeps its own body and arm skeleton.
        Quaternionf relative = rest.invert().mul(now).normalize();
        float weight = (float) Math.min(1, Math.min(age / 2, (RECOIL_TICKS - age) / 3));
        return new Quaternionf().slerp(relative, weight);
    }

    private static Quaternionf rotation(float[] chain, int joint) {
        return new Quaternionf().setFromUnnormalized(
                new Matrix4f().set(chain, joint * Rac1AnimationEvaluator.MATRIX_SIZE));
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample idle) {
        float focalX = projection.m00(), focalY = projection.m11();
        float side = left ? -1 : 1;
        var lip = idle.lip();
        // X is up in the grip frame; +Z points away from the Minecraft hand camera.
        var rotation = aimedBasis(180, 0);
        var vertex = new Vector3f();
        float depth = .75f * HAND_CAMERA_SCALE;
        for (int i = 0; i < idle.vertices().length; i += 3) {
            vertex.set(idle.vertices()[i], idle.vertices()[i + 1], idle.vertices()[i + 2])
                    .sub(lip).mul(HAND_CAMERA_SCALE).rotate(rotation);
            // Solve each perspective border for the minimum lip depth. The grip may leave
            // the bottom/outer borders; the rear stays roughly half a receiver width from the camera.
            depth = Math.max(depth, vertex.z + .30f * HAND_CAMERA_SCALE);
            float outward = side * vertex.x * focalX;
            depth = Math.max(depth, (outward + OUTER_CROP * vertex.z) / (OUTER_CROP - LIP_SIDE));
            depth = Math.max(depth, (-outward + INNER_EDGE * vertex.z) / (INNER_EDGE + LIP_SIDE));
            depth = Math.max(depth, (-vertex.y * focalY + BOTTOM_CROP * vertex.z) / (BOTTOM_CROP + LIP_HEIGHT));
        }
        return new Matrix4f().translation(side * LIP_SIDE * depth / focalX, LIP_HEIGHT * depth / focalY, -depth)
                .rotate(rotation).scale(HAND_CAMERA_SCALE).translate(-lip.x, -lip.y, -lip.z);
    }

    static Quaternionf aimedBasis(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Matrix4f thirdPerson(Matrix4fc itemSocket, float yaw, float pitch) {
        // Keep the real ItemInHandLayer palm (including arm motion), but replace its
        // carry rotation with a proper grip basis aligned to the resolved head look.
        var aim = new Quaternionf().setFromUnnormalized(itemSocket).normalize().invert().mul(aimedBasis(yaw, pitch));
        return new Matrix4f().rotation(aim).scale(PALM_SCALE);
    }
}
