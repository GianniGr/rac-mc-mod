package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import org.joml.Vector3f;

final class SwingshotPose {
    record Sample(float[] points, float[] normals, Vector3f joint) {}

    private SwingshotPose() {}

    static Sample item(Rac1AnimatedAsset item, boolean deployed, float seconds) {
        int transition = deployed ? 3 : 0;
        int hold = deployed ? 4 : 1;
        float duration = duration(sequence(item, transition));
        return seconds < duration ? sample(item, transition, seconds, true) : sample(item, hold, 0, true);
    }

    static Sample hook(Rac1AnimatedAsset hook, boolean deployed, boolean contact, float seconds) {
        if (contact) return sample(hook, 5, Math.min(seconds, end(sequence(hook, 5))), false);
        int transition = deployed ? 3 : 0;
        int hold = deployed ? 4 : 1;
        float unfold = duration(sequence(hook, transition));
        return seconds < unfold ? sample(hook, transition, seconds, false) : sample(hook, hold, 0, false);
    }

    static Sample sample(Rac1AnimatedAsset art, int sequence, float seconds, boolean anchor) {
        var clip = sequence(art, sequence);
        float[] matrices = Rac1AnimationEvaluator.evaluate(art.skeleton(), clip, seconds, Rac1AssetExtractor.UNIT_SCALE);
        var mesh = art.mesh();
        var points = new float[mesh.positions().length];
        var normals = new float[points.length];
        Rac1AnimationEvaluator.pose(mesh, matrices, points, normals);
        Vector3f joint = null;
        if (anchor) {
            int[] chain = art.attachmentChain(0);
            int offset = chain[chain.length - 1] * 16;
            float[] attachments = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), clip, seconds);
            joint = new Vector3f(attachments[offset + 12], attachments[offset + 13], attachments[offset + 14]);
        }
        return new Sample(points, normals, joint);
    }

    private static Rac1Animation sequence(Rac1AnimatedAsset art, int sequence) {
        String name = "sequence_" + sequence;
        for (var clip : art.animations()) {
            if (clip.name().equals(name)) return clip;
        }
        throw new IllegalStateException("Swingshot art was not admitted with " + name);
    }

    private static float end(Rac1Animation clip) {
        var times = clip.times();
        int last = times.length - 1;
        if (clip.sourceTiming().sampledSourceKeys()[last] == -1) last--;
        return times[last];
    }

    private static float duration(Rac1Animation clip) {
        return clip.times()[clip.times().length - 1];
    }

    static Sample pullTarget(Rac1AnimatedAsset art, long tick, float partial) {
        float cycle = duration(sequence(art, 0));
        float age = cycle > 0 ? (float) (((tick + (double) partial) / 20) % cycle) : 0;
        return sample(art, 0, age, false);
    }
}
