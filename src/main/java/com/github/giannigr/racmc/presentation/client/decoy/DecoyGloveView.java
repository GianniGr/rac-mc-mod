package com.github.giannigr.racmc.presentation.client.decoy;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Separate camera and native palm fits. The product keeps its source aspect ratio in both. */
public final class DecoyGloveView {
    static final float PALM_SCALE = 1.01f;
    static final float SLIM_PALM_SCALE = .93f;
    static final float FIRST_SCALE = 1.09f;
    static final float HELD_SCALE = .5f;

    record Sample(float[] vertices, float[] normals, Vector3f seat) {}
    record Cast(float draw, float release, float follow) {}

    private DecoyGloveView() {}

    static Cast cast(float ticks) {
        float progress = Math.clamp(ticks / (BombGlovePose.WINDUP_TICKS - 1), 0, 1);
        float release = smooth((progress - .54f) / .46f);
        float draw = progress < .54f ? smooth(progress / .54f) : 1 - release;
        if (ticks <= BombGlovePose.WINDUP_TICKS - 1) return new Cast(draw, release, 0);
        float t = Math.clamp((ticks - BombGlovePose.WINDUP_TICKS + 1) / 6, 0, 1);
        return new Cast(0, 1 - smooth(t), (float) Math.sin(Math.PI * t));
    }

    private static float smooth(float t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static Sample sample(Rac1AnimatedAsset art, int sequence, float seconds, boolean glove) {
        var animation = art.animations()[sequence];
        var skin = Rac1AnimationEvaluator.evaluate(art.skeleton(), animation, seconds, 1);
        var vertices = new float[art.mesh().positions().length];
        var normals = new float[vertices.length];
        Rac1AnimationEvaluator.pose(art.mesh(), skin, vertices, normals);
        var seat = new Vector3f();
        if (glove) {
            var list = art.attachmentChain(0);
            var transforms = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), animation, seconds);
            // Region-independent joint-local (0, -.19, -.11) in source axes.
            int offset = list[list.length - 1] * 16;
            seat.set(transforms[offset + 12] - .11f * transforms[offset + 4] + .19f * transforms[offset + 8],
                    transforms[offset + 13] - .11f * transforms[offset + 5] + .19f * transforms[offset + 9],
                    transforms[offset + 14] - .11f * transforms[offset + 6] + .19f * transforms[offset + 10]);
        }
        return new Sample(vertices, normals, seat);
    }

    static Sample deflate(Rac1AnimatedAsset art, float progress) {
        var full = sample(art, 2, 0, false);
        var folded = sample(art, 0, 0, false);
        float weight = smooth(progress);
        for (int i = 0; i < full.vertices.length; i++) {
            full.vertices[i] += (folded.vertices[i] - full.vertices[i]) * weight;
            full.normals[i] += (folded.normals[i] - full.normals[i]) * weight;
        }
        return full;
    }

    static Quaternionf upright(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Matrix4f firstPerson(Matrix4fc lens, boolean left, Sample glove, Cast cast) {
        float fx = lens.m00(), fy = lens.m11();
        if (!(fx > 0) || !(fy > 0) || !Float.isFinite(fx) || !Float.isFinite(fy)) return null;
        int side = left ? -1 : 1;
        float x = .54f + .10f * cast.draw - .08f * cast.follow;
        float y = -.47f - .04f * cast.draw + .10f * cast.follow;
        var rotation = upright(180 - side * (19 + 10 * cast.draw), -8 - 13 * cast.release);
        var vertex = new Vector3f();
        // Keep the accepted close-range profile as the camera-space palm converges on flight.
        float scale = FIRST_SCALE + (.85f - FIRST_SCALE) * cast.release;
        float depth = Math.max(.85f, fy * 1.08f) - .08f * cast.release;
        for (int i = 0; i < glove.vertices.length; i += 3) {
            vertex.set(glove.vertices[i], glove.vertices[i + 1], glove.vertices[i + 2])
                    .sub(glove.seat).mul(scale).rotate(rotation);
            float outward = side * fx * vertex.x;
            // Keep the entire glove beyond ±.13, below the center line, and in front of the near plane.
            depth = Math.max(depth, vertex.z + .16f);
            depth = Math.max(depth, (-outward - .13f * vertex.z) / (x - .13f));
            depth = Math.max(depth, (fy * vertex.y - .08f * vertex.z) / (-.08f - y));
            depth = Math.max(depth, (outward + 1.03f * vertex.z) / (1.03f - x));
            depth = Math.max(depth, (-fy * vertex.y + 1.08f * vertex.z) / (1.08f + y));
        }
        return new Matrix4f().translation((side * x + lens.m20()) * depth / fx,
                (y + lens.m21()) * depth / fy, -depth).rotate(rotation).scale(scale)
                .translate(-glove.seat.x, -glove.seat.y, -glove.seat.z);
    }

    static Matrix4f palm(Sample glove, boolean left, boolean slim) {
        // ItemInHandLayer handles the half-pixel Slim wrist offset. A Steve
        // shell needs only a small outward seating at the actual rendered joint.
        float side = left ? -1 : 1;
        float scale = palmScale(slim);
        // After the vanilla hand-layer rotations, source +Z runs from the
        // wrist toward the fingers and the shell's +Y faces the dorsal side.
        return new Matrix4f().translation(side * (slim ? .018f : .024f), .02f, .02f)
                .rotateX((float) Math.PI).scale(scale)
                .translate(-glove.seat.x, -glove.seat.y, -glove.seat.z);
    }

    static float palmScale(boolean slim) { return slim ? SLIM_PALM_SCALE : PALM_SCALE; }
}
