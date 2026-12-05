package com.github.giannigr.racmc.games.rac1.asset;

import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import org.joml.Vector3f;

/** Compact landmark track for the Novalis Ratchet Gold Bolt sequence (0x82). */
public final class Rac1GoldBoltHeroRig {
    public enum Joint {
        ROOT(0), PELVIS(1), CHEST(6), NECK(7), HEAD(8),
        RIGHT_SHOULDER(53), RIGHT_ELBOW(54), RIGHT_WRIST(55), RIGHT_PALM(56),
        LEFT_SHOULDER(73), LEFT_ELBOW(74), LEFT_WRIST(75), LEFT_PALM(76),
        RIGHT_HIP(92), RIGHT_KNEE(93), RIGHT_ANKLE(94),
        LEFT_HIP(98), LEFT_KNEE(99), LEFT_ANKLE(100);

        private final int index;

        Joint(int index) {
            this.index = index;
        }

        int index() {
            return index;
        }
    }

    private static final Joint[] LANDMARKS = Joint.values();
    private static final int SAMPLES_PER_SECOND = 60;
    private final float[][] landmarks;
    private final float endSeconds;

    private Rac1GoldBoltHeroRig(Rac1Skeleton skeleton, Rac1Animation animation) throws AssetFormatException {
        if (skeleton.jointCount() != 111 || animation.keyCount() < 2) {
            throw new AssetFormatException("Unexpected Ratchet Gold Bolt rig.");
        }
        int last = animation.keyCount() - 1;
        int[] sourceKeys = animation.sourceTiming().sampledSourceKeys();
        if (sourceKeys[last] == -1) last--;
        endSeconds = animation.times()[last];
        if (!(endSeconds > 5 && endSeconds < 6)) {
            throw new AssetFormatException("Invalid Ratchet Gold Bolt duration.");
        }
        // Evaluate the source chains off the render thread, including their sparse channels.
        // Interpolation of these closely spaced landmarks preserves the last authored pose.
        landmarks = new float[(int) Math.ceil(endSeconds * SAMPLES_PER_SECOND) + 1][LANDMARKS.length * 3];
        for (int sample = 0; sample < landmarks.length; sample++) {
            float time = endSeconds * sample / (landmarks.length - 1);
            float[] chain = Rac1AnimationEvaluator.evaluateChain(skeleton, animation, time);
            for (Joint joint : LANDMARKS) {
                for (int axis = 0; axis < 3; axis++) {
                    float value = chain[joint.index * Rac1AnimationEvaluator.MATRIX_SIZE + 12 + axis];
                    if (!Float.isFinite(value) || Math.abs(value) > 8) {
                        throw new AssetFormatException("Invalid Ratchet Gold Bolt landmark.");
                    }
                    landmarks[sample][joint.ordinal() * 3 + axis] = value;
                }
            }
        }
    }

    public static Rac1GoldBoltHeroRig read(Rac1LevelAssets level) throws AssetFormatException {
        var rig = Rac1AssetExtractor.readRatchetRig(level, 0x82);
        return new Rac1GoldBoltHeroRig(rig.skeleton(), rig.animation());
    }

    public float endSeconds() {
        return endSeconds;
    }

    public Frame sample(float seconds) {
        float cursor = Float.isFinite(seconds)
                ? (Math.clamp(seconds, 0, endSeconds) / endSeconds) * (landmarks.length - 1)
                : 0;
        int lower = (int) cursor;
        int upper = Math.min(lower + 1, landmarks.length - 1);
        return new Frame(landmarks[lower], landmarks[upper], cursor - lower);
    }

    public static final class Frame {
        private final float[] lower;
        private final float[] upper;
        private final float weight;

        private Frame(float[] lower, float[] upper, float weight) {
            this.lower = lower;
            this.upper = upper;
            this.weight = weight;
        }

        /** The already converted point: +X forward, +Y up, +Z right. */
        public Vector3f joint(Joint joint) {
            int i = joint.ordinal() * 3;
            return new Vector3f(lower[i], lower[i + 1], lower[i + 2])
                    .lerp(new Vector3f(upper[i], upper[i + 1], upper[i + 2]), weight);
        }
    }
}
