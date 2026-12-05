package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1ClassEntry;
import java.nio.ByteBuffer;
import java.util.Arrays;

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
        var original = Rac1LevelMobys.mesh(reader, geometry, entry, scenery, tint,
                geometry.positions(), geometry.normals());
        // The last source key closes the loop. The other keys are drawn with their original intervals.
        return Rac1LevelMobys.animatedMesh(reader, geometry, entry, scenery, tint, original, keys,
                Arrays.copyOf(times, times.length - 1), times[times.length - 1], reactive);
    }
}
