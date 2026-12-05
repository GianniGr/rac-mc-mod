package com.github.giannigr.racmc.games.rac1.asset;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.util.Arrays;

/** Novalis class 1134 only. Uses the existing verified-disc and sparse-key converters. */
public final class Rac1GoldBoltArt {
    public static final int CLASS = 1134;

    public record Pose(float[] positions, float[] normals) {}
    public record IdleBounds(float x, float y, float z, float diameter) {
        static IdleBounds of(float[] positions) {
            float[] low = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
            float[] high = {Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
            for (int i = 0; i < positions.length; i++) {
                int axis = i % 3;
                low[axis] = Math.min(low[axis], positions[i]);
                high[axis] = Math.max(high[axis], positions[i]);
            }
            float x = (low[0] + high[0]) * .5F;
            float y = (low[1] + high[1]) * .5F;
            float z = (low[2] + high[2]) * .5F;
            float radiusSquared = 0;
            for (int i = 0; i < positions.length; i += 3) {
                float dx = positions[i] - x, dy = positions[i + 1] - y, dz = positions[i + 2] - z;
                radiusSquared = Math.max(radiusSquared, dx * dx + dy * dy + dz * dz);
            }
            return new IdleBounds(x, y, z, 2 * (float) Math.sqrt(radiusSquared));
        }

        public boolean usable() { return Float.isFinite(diameter) && diameter > 0; }
    }

    private final Rac1AnimatedAsset asset;
    private final Rac1Animation pickup;
    private final Pose idle;
    private final IdleBounds idleBounds;
    private final float endSeconds;
    private final float[] firstJoint;

    private Rac1GoldBoltArt(Rac1AnimatedAsset asset, Rac1Animation idle, Rac1Animation pickup)
            throws AssetFormatException {
        this.asset = asset;
        this.pickup = pickup;
        this.idle = sample(idle, 0);
        this.idleBounds = IdleBounds.of(this.idle.positions());
        float[] times = pickup.times();
        int[] sourceKeys = pickup.sourceTiming().sampledSourceKeys();
        if (sourceKeys.length < 2) throw new AssetFormatException("Missing Gold Bolt pickup keys.");
        // Stop on the last authored pose, not the converter's synthetic wrap back to key zero.
        int last = times.length - 1;
        if (sourceKeys[last] == -1) last--;
        endSeconds = times[last];
        if (!(endSeconds > 0 && endSeconds < 10)) throw new AssetFormatException("Invalid Gold Bolt duration.");
        firstJoint = joint(0);
    }

    public static Rac1GoldBoltArt read(Rac1MediaLease image)
            throws IOException, DiscFormatException, WadFormatException, AssetFormatException {
        image.checkValid();
        var gold = read(Rac1LevelAssets.load(image, 1));
        image.checkValid();
        return gold;
    }

    public static Rac1GoldBoltArt read(Rac1LevelAssets level) throws AssetFormatException {
        var asset = Rac1AssetExtractor.readAnimatedAsset(level, CLASS);
        var gold = new Rac1GoldBoltArt(asset, sequence(asset, "sequence_0"), sequence(asset, "sequence_1"));
        return gold;
    }

    private static Rac1Animation sequence(Rac1AnimatedAsset asset, String name) throws AssetFormatException {
        return Arrays.stream(asset.animations()).filter(clip -> name.equals(clip.name())).findFirst()
                .orElseThrow(() -> new AssetFormatException("Missing Gold Bolt " + name + "."));
    }

    public Rac1AnimatedAsset asset() { return asset; }
    public Pose idle() { return idle; }
    public IdleBounds idleBounds() { return idleBounds; }
    public float endSeconds() { return endSeconds; }
    public float firstX() { return firstJoint[0]; }
    public float firstY() { return firstJoint[1]; }
    public float firstZ() { return firstJoint[2]; }

    public Pose pickup(float seconds) {
        return sample(pickup, Math.clamp(seconds, 0, endSeconds));
    }

    public float[] joint(float seconds) {
        var pose = Rac1AnimationEvaluator.evaluatePose(asset.skeleton(), pickup, Math.clamp(seconds, 0, endSeconds));
        return new float[] {pose[12], pose[13], pose[14]};
    }

    private Pose sample(Rac1Animation clip, float seconds) {
        var mesh = asset.mesh();
        var matrices = Rac1AnimationEvaluator.evaluate(asset.skeleton(), clip, seconds, Rac1AssetExtractor.UNIT_SCALE);
        var pose = new Pose(new float[mesh.vertexCount() * 3], new float[mesh.vertexCount() * 3]);
        Rac1AnimationEvaluator.pose(mesh, matrices, pose.positions, pose.normals);
        return pose;
    }
}
