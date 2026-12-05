package com.github.giannigr.racmc.games.rac1.asset.shifty;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Class 925 rests on sequence 0, occasionally plays sequence 1, and looks with two joint lists.
 * The world update and joint modifier order follow the pinned ReRAC Rilgar and talking-NPC
 * references; the two list targets and clips come from the verified Level05 class itself.
 */
public final class ShiftyWorldPose {
    private static final float DEGREES_TO_RADIANS = (float) (Math.PI / 180);

    private ShiftyWorldPose() {}

    static int restSeconds(long actorSeed) {
        // A deterministic wait in the retail 20–40 second range also works for late trackers.
        return 20 + Math.floorMod(actorSeed, 21);
    }

    public static float[] skin(ShiftyActorArt art, long actorSeed, double seconds, boolean idle,
                               float relativeYaw, float pitch) {
        var model = art.model();
        var rest = model.animations()[0];
        var fidget = model.animations()[1];
        int wait = restSeconds(actorSeed);
        float fidgetSeconds = fidget.times()[fidget.keyCount() - 1];
        double time = Double.isFinite(seconds)
                ? Math.max(0, seconds) % (idle ? wait + (double) fidgetSeconds : 1) : 0;
        boolean usingFidget = idle && time >= wait;
        var clip = usingFidget ? fidget : rest;
        // Delay the fidget by an integral number of rest loops. The two clips have the same
        // starting pose, and the fidget's closure key lands there once before returning to rest.
        float at = (float) (usingFidget ? time - wait : time % 1);
        var skeleton = model.skeleton();
        float[] skin = Rac1AnimationEvaluator.evaluate(skeleton, clip, at, Rac1AssetExtractor.UNIT_SCALE);
        if (usingFidget || !Float.isFinite(relativeYaw) || !Float.isFinite(pitch)
                || (relativeYaw == 0 && pitch == 0)) {
            return skin;
        }

        // Minecraft positive yaw turns clockwise. Source positive yaw turns counterclockwise;
        // source positive pitch already points down. Its converted pitch axis is -Z.
        float yaw = -Math.clamp(relativeYaw, -90, 90) * DEGREES_TO_RADIANS;
        float down = Math.clamp(pitch * DEGREES_TO_RADIANS, -.5236f, .5236f);
        float[] chains = Rac1AnimationEvaluator.evaluateChain(skeleton, clip, at);
        int[] parents = skeleton.parents();
        int neck = art.neckJoint(), head = art.headJoint();
        var neckMotion = aroundPivot(chains, parents[neck], neck,
                new Quaternionf().rotateY(yaw * .4f));
        var headMotion = new Matrix4f(neckMotion).mul(aroundPivot(chains, parents[head], head,
                new Quaternionf().rotateY(yaw * .6f).rotateZ(-down)));

        var matrix = new Matrix4f();
        // Parents precede children. Mark affected branches without changing any source matrix or
        // applying a modifier to siblings outside its chain.
        var motions = new Matrix4f[parents.length];
        for (int joint = 0; joint < parents.length; joint++) {
            int parent = parents[joint];
            var motion = joint == neck ? neckMotion : joint == head ? headMotion
                    : parent < 0 ? null : motions[parent];
            motions[joint] = motion;
            if (motion != null) {
                int offset = joint * 16;
                motion.mul(matrix.set(skin, offset), matrix).get(skin, offset);
            }
        }
        return skin;
    }

    private static Matrix4f aroundPivot(float[] chains, int parent, int joint, Quaternionf turn) {
        int at = joint * 16;
        // Compose in the parent's basis about the *animated* joint's own origin. This preserves
        // the pivot and lets the children inherit the rotation before inverse bind is applied.
        var basis = new Matrix4f().set(chains, parent * 16)
                .setTranslation(chains[at + 12], chains[at + 13], chains[at + 14]);
        return new Matrix4f(basis).rotate(turn).mul(basis.invert());
    }
}
