package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.disc.Rac1ClassEntry;
import java.nio.ByteBuffer;
import java.util.ArrayList;

/** Source pose sampling for three verified level-01 classes without a collision blob. */
final class NovalisDryMotion {
    private NovalisDryMotion() {}

    static boolean includes(int type) {
        return type == 724 || type == 725 || type == 747;
    }

    static Mesh read(ByteBuffer blob, Rac1ClassEntry entry, Rac1LevelScenery scenery, Rac1LevelMobys.Tint tint)
            throws AssetFormatException {
        var reader = Rac1LevelMobys.reader(blob);
        require(blob.getInt(0x10) == 0, "expected a non-colliding dry scenery class");
        boolean reactive = entry.classNumber() != 747;
        var keys = reader.readSequence(reader.sequenceOffset(reactive ? 1 : 0));
        float[] times = keys.times();
        require(times.length == (reactive ? 14 : 62), "unexpected dry scenery frame count");
        var geometry = reader.readMesh();
        var skeleton = Rac1LevelMobys.skeleton(reader);
        var skin = Rac1LevelMobys.skin(geometry);
        var animation = Rac1LevelMobys.animation(keys);
        var original = Rac1LevelMobys.mesh(reader, geometry, entry, scenery, tint,
                geometry.positions(), geometry.normals());
        var bounds = original.bounds();
        var poses = new ArrayList<DryPose>(times.length - 1);
        // The last source key closes the loop. The other keys are drawn with their original intervals.
        for (int i = 0; i < times.length - 1; i++) {
            var matrices = Rac1AnimationEvaluator.evaluate(skeleton, animation, times[i], reader.scale());
            float[] positions = new float[geometry.positions().length];
            float[] normals = new float[geometry.normals().length];
            Rac1AnimationEvaluator.pose(skin, matrices, positions, normals);
            var sampled = Rac1LevelMobys.mesh(reader, geometry, entry, scenery, tint, positions, normals);
            poses.add(new DryPose(times[i], sampled));
            bounds = bounds.union(sampled.bounds());
        }
        return new Mesh(original.vertices(), original.faces(), bounds,
                new DryMotion(reactive, poses, times[times.length - 1]));
    }
}
