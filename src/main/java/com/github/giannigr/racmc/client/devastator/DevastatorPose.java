package com.github.giannigr.racmc.client.devastator;

import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.asset.devastator.Rac1DevastatorModels;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source pose sampling and the explicit Minecraft hand-camera placement. */
final class DevastatorPose {
    static final double EQUIP_TICKS = 20;
    static final double RECOIL_TICKS = 10;
    static final float FIRST_PERSON_SCALE = .46f;
    record Sample(float[] vertices, float[] normals, Vector3f muzzle) {}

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
        return new Sample(points, normals, new Vector3f(chain[joint + 12], chain[joint + 13], chain[joint + 14]));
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

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Vector3f muzzle) {
        float focalX = projection.m00(), focalY = projection.m11();
        // Place the imported socket in frame at a depth that clears the full launcher body.
        // This camera-only placement has no input into the server's world muzzle.
        float depth = Math.max(1.24f, .80f * focalY);
        float side = left ? -1 : 1;
        return new Matrix4f().translation(side * .48f * depth / focalX, -.22f * depth / focalY, -depth)
                .rotateY((float) Math.PI).scale(FIRST_PERSON_SCALE).translate(-muzzle.x, -muzzle.y, -muzzle.z);
    }
}
