package com.github.giannigr.racmc.games.rac1.asset;

import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import java.util.EnumMap;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Evaluated hand, body landmarks and animated wrench jaw in converted model space. */
public final class Rac1CrankRig {
    public static final int WRENCH_LATCH = 0x0b;
    private final EnumMap<Motion, Rac1AssetExtractor.RatchetRig> clips;
    private final Rac1AnimatedAsset wrench;
    private final int grip;

    public enum Motion {
        LATCH(0x44), HOLD(0x3f), TURN(0x40), FAST_TURN(0x41);

        private final int slot;

        Motion(int slot) {
            this.slot = slot;
        }
    }

    private Rac1CrankRig(Rac1LevelAssets assets) throws AssetFormatException {
        var chain = Rac1AssetExtractor.readHandChain(assets);
        if (chain.length < 2 || chain[chain.length - 1] != 56) {
            throw new AssetFormatException("Unexpected original crank hand chain");
        }
        grip = chain[chain.length - 1];
        clips = new EnumMap<>(Motion.class);
        for (var motion : Motion.values()) {
            var rig = Rac1AssetExtractor.readRatchetRig(assets, motion.slot);
            if (rig.skeleton().jointCount() != 111 || rig.animation().sourceTiming().sourceSeconds().length < 3) {
                throw new AssetFormatException("Unexpected original crank pose clip");
            }
            clips.put(motion, rig);
        }
        wrench = Rac1AssetExtractor.readGadgetAsset(assets, Rac1AssetExtractor.WRENCH_CLASS);
        if (wrench.attachmentChain(1).length == 0) {
            throw new AssetFormatException("Missing original wrench jaw joint");
        }
        sourceWrenchSeconds(2);
    }

    public static Rac1CrankRig read(Rac1LevelAssets assets) throws AssetFormatException {
        return new Rac1CrankRig(assets);
    }

    public float sourceSeconds(Motion motion, int key) {
        return clips.get(motion).animation().sourceTiming().sourceSeconds()[key];
    }

    public float sourceWrenchSeconds(int key) throws AssetFormatException {
        for (var clip : wrench.animations()) {
            if (clip.name().equals("sequence_" + WRENCH_LATCH)) {
                var seconds = clip.sourceTiming().sourceSeconds();
                if (key >= 0 && key < seconds.length) return seconds[key];
                break;
            }
        }
        throw new AssetFormatException("Missing original crank wrench key");
    }

    public Frame sample(Motion motion, float heroSeconds, float wrenchSeconds) {
        var rig = clips.get(motion);
        var palette = Rac1AnimationEvaluator.evaluateChain(rig.skeleton(), rig.animation(), heroSeconds);
        return new Frame(palette, grip, WrenchActionGeometry.head(wrench, WRENCH_LATCH, wrenchSeconds));
    }

    public Rac1AnimatedAsset wrench() {
        return wrench;
    }

    public static final class Frame {
        private final float[] palette;
        private final int grip;
        private final Matrix4f jaw;

        private Frame(float[] palette, int grip, Matrix4f jaw) {
            this.palette = palette;
            this.grip = grip;
            this.jaw = jaw;
        }

        public Vector3f joint(Rac1GoldBoltHeroRig.Joint joint) {
            return matrix(joint.index()).getTranslation(new Vector3f());
        }

        public Matrix4f hand() {
            return matrix(grip);
        }

        public Matrix4f jawInWrench() {
            return new Matrix4f(jaw);
        }

        private Matrix4f matrix(int joint) {
            return new Matrix4f().set(palette, joint * Rac1AnimationEvaluator.MATRIX_SIZE);
        }
    }
}
