package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomRules;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Class 229 uses +Z cuff-to-fingers, +Y dorsal and +X across the right wrist. */
public final class DoomGloveView {
    private static final float PALM_SCALE = 1.12f;
    private static final float SLIM_PALM_SCALE = 1.05f;
    private static final float SCREEN_SCALE = 1.22f;
    private static final float HALF_PI = (float) (Math.PI / 2);

    public record Motion(float back, float cast, float follow) {}

    private DoomGloveView() {}

    public static Motion motion(float windup, float sinceRelease) {
        if (sinceRelease >= 0 && sinceRelease < 6) {
            float t = sinceRelease / 6;
            return new Motion(0, 1 - ease(t), (float) Math.sin(Math.PI * t));
        }
        if (windup < 0 || windup > DoomRules.WINDUP) return new Motion(0, 0, 0);
        float progress = Math.clamp(windup / (DoomRules.WINDUP - 1), 0, 1);
        float cast = ease((progress - .52f) / .48f);
        float back = progress < .52f ? ease(progress / .52f) : 1 - cast;
        return new Motion(back, cast, 0);
    }

    static float ease(float input) {
        float t = Math.clamp(input, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static Matrix4f firstPerson(Matrix4fc lens, boolean left, Motion motion, float equip) {
        if (!(lens.m00() > 0) || !(lens.m11() > 0)) throw new IllegalArgumentException("Invalid hand projection");
        int side = left ? -1 : 1;
        double depth = Math.max(.96, lens.m11() * (1.10 + .09 * motion.back() - .08 * motion.cast()));
        double x = side * (.62 + .09 * motion.back() - .11 * motion.cast() - .06 * motion.follow());
        double y = -.51 - .27 * equip - .05 * motion.back() + .10 * motion.cast() + .11 * motion.follow();
        var length = new Vector3f(-side * .68f, .29f + .2f * motion.cast(), -.69f + .19f * motion.cast()).normalize();
        var dorsal = new Vector3f(0, 1, .2f);
        dorsal.sub(new Vector3f(length).mul(dorsal.dot(length))).normalize();
        var across = new Vector3f(dorsal).cross(length).normalize();
        var frame = new Matrix3f().setColumn(0, across).setColumn(1, dorsal).setColumn(2, length);
        return new Matrix4f().translation((float) ((x + lens.m20()) * depth / lens.m00()),
                        (float) ((y + lens.m21()) * depth / lens.m11()), (float) -depth)
                .mul(new Matrix4f(frame)).scale(left ? -SCREEN_SCALE : SCREEN_SCALE, SCREEN_SCALE, SCREEN_SCALE);
    }

    /** Inverse of the physical ItemInHandLayer suffix, including translateToHand's slim correction. */
    static Matrix4f vanillaHand(boolean left, boolean slim) {
        float side = left ? -1 : 1;
        return new Matrix4f().translation(slim ? side / 32 : 0, 0, 0)
                .rotateX(-HALF_PI).rotateY((float) Math.PI).translate(side / 16, .125f, -.625f);
    }

    static Matrix4f inPalm(boolean left, boolean slim) {
        float side = left ? -1 : 1;
        float scale = palmScale(slim);
        // Center the measured asymmetric mesh over the actual Steve/Alex cuff.
        float armCenter = -side * (slim ? 1f / 32 : 1f / 16);
        return vanillaHand(left, slim).invert()
                .translate(armCenter + side * .025f, .215f, .032f)
                .rotateY((float) Math.PI).rotateX(-HALF_PI)
                .scale(left ? -scale : scale, scale, scale);
    }

    static float palmScale(boolean slim) { return slim ? SLIM_PALM_SCALE : PALM_SCALE; }

    static float carriedCanisterScale(boolean first, boolean slim) {
        return .5f * (first ? .92f / SCREEN_SCALE : .94f / palmScale(slim));
    }

    static Vector3f socket(Rac1AnimatedAsset art, int sequence, float seconds) {
        int joint = art.attachmentChain(0)[2];
        float[] chain = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), art.animations()[sequence], seconds);
        return new Matrix4f().set(chain, joint * 16).transformPosition(.01f, -.05f, .14f, new Vector3f());
    }

    static Vec3 vector(Vector3f point) { return new Vec3(point.x, point.y, point.z); }
}
