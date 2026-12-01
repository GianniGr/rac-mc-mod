package com.github.giannigr.racmc.client.walloper;

import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.item.weapon.walloper.WalloperPunch;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

final class WalloperView {
    static final float PALM_SCALE = .62f;
    static final float HAND_SCALE = .83f;
    private static final float START_KEY = 4;

    record Sample(float[] vertices, float[] normals, Vector3f fist) {}

    private WalloperView() {}

    static Sample pose(Rac1AnimatedAsset art, int sequence, float time) {
        var animation = art.animations()[sequence];
        var skin = Rac1AnimationEvaluator.evaluate(art.skeleton(), animation, time, 1);
        float[] vertices = new float[art.mesh().positions().length], normals = new float[vertices.length];
        Rac1AnimationEvaluator.pose(art.mesh(), skin, vertices, normals);
        var chain = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), animation, time);
        int tip = 4 * Rac1AnimationEvaluator.MATRIX_SIZE + 12;
        int piston = 3 * Rac1AnimationEvaluator.MATRIX_SIZE + 12;
        var fist = new Vector3f(chain[tip], chain[tip + 1], chain[tip + 2]);
        var axis = new Vector3f(fist).sub(chain[piston], chain[piston + 1], chain[piston + 2]);
        if (axis.lengthSquared() > 1e-6f) fist.fma(.080f, axis.normalize());
        return new Sample(vertices, normals, fist);
    }

    static Sample at(Rac1AnimatedAsset art, Sample idle, float age, float drawAge) {
        if (age >= 0 && age < WalloperPunch.RECOVERY_TICKS) {
            float blend = Math.min(age / 1.3f, (WalloperPunch.RECOVERY_TICKS - age) / 3);
            return blend(pose(art, 3, (START_KEY + age * 1.5f) / 30), idle, blend);
        }
        float duration = 4f / 15;
        return drawAge >= 0 && drawAge < duration
                ? blend(pose(art, 0, drawAge), idle, (duration - drawAge) * 20) : idle;
    }

    private static Sample blend(Sample animated, Sample idle, float weight) {
        if (weight >= 1) return animated;
        for (int i = 0; i < animated.vertices().length; i++) {
            animated.vertices()[i] = idle.vertices()[i] + weight * (animated.vertices()[i] - idle.vertices()[i]);
            animated.normals()[i] = idle.normals()[i] + weight * (animated.normals()[i] - idle.normals()[i]);
        }
        animated.fist().lerp(idle.fist(), 1 - weight);
        return animated;
    }

    static float thrust(float age) {
        if (!Float.isFinite(age)) return 0;
        float value = Math.clamp(Math.min((age - 1) / 3, (13 - age) / 6), 0, 1);
        return value * value * (3 - 2 * value);
    }

    static Matrix4f firstPerson(Matrix4fc lens, boolean left, float age, float equip) {
        float side = left ? -1 : 1;
        float thrust = thrust(age);
        float fy = lens.m11(), fx = lens.m00();
        if (!(fy > 0) || !(fx > 0) || !Float.isFinite(fy) || !Float.isFinite(fx)) return new Matrix4f();
        float depth = 1.03f * fy / 1.428148f + .18f * thrust;
        float x = side * (.52f - .06f * thrust);
        float y = -.63f + .12f * thrust - .30f * equip;
        return new Matrix4f().translation((x + lens.m20()) * depth / fx, (y + lens.m21()) * depth / fy, -depth)
                .rotateY((float) Math.PI - side * .14f * (1 - thrust))
                .rotateX(-.16f * (1 - thrust)).rotateZ((float) (Math.PI / 2)).scale(HAND_SCALE);
    }

    static Matrix4f thirdPerson(boolean left, boolean slim) {
        float side = left ? -1 : 1;
        // Undo ItemInHandLayer's grip offset, then fit the actual classic or slim wrist.
        return new Matrix4f().translation(-side / 16, -.125f, .625f)
                .rotateY(-(float) Math.PI).rotateX((float) (Math.PI / 2))
                .translate(-side / 16, slim ? .48f : .50f, 0)
                .rotateX(-(float) (Math.PI / 2)).rotateZ((float) (Math.PI / 2)).scale(PALM_SCALE);
    }

    static Matrix4f firstPersonArm(boolean left, boolean slim) {
        float side = left ? -1 : 1;
        // The native forearm runs up from off-screen; its distal face seats just inside the cuff.
        return new Matrix4f().translate(0, 0, -.025f)
                .rotateZ(-(float) (Math.PI / 2)).rotateX((float) (Math.PI / 2))
                .scale(.82f, .94f, .82f).translate(side * (slim ? .5f : 1f) / 16, -.60f, 0);
    }
}
