package com.github.giannigr.racmc.games.rac1.asset.bigal;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BigAlArtTest {
    @Test void parentsReceiveHalfYawAndOnlyTheHeadReceivesPitch() {
        int[] parents = {-1, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        float[] bind = new float[parents.length * 16];
        float[] rotations = new float[parents.length * 4];
        float[] translations = new float[parents.length * 3];
        for (int joint = 0; joint < parents.length; joint++) {
            for (int axis = 0; axis < 4; axis++) bind[joint * 16 + axis * 5] = 1;
            rotations[joint * 4 + 3] = 1;
        }
        translations[6 * 3] = 1;
        translations[10 * 3 + 1] = 2;
        translations[11 * 3] = 1;
        var rig = new Rac1Skeleton(bind, parents, translations);
        var idle = new Rac1Animation("idle", new float[]{0}, true, rotations,
                new int[0], new int[0], new float[0], new int[0], new int[0], new float[0], new boolean[0]);
        var actor = new Rac1AnimatedAsset(909, "synthetic", null, rig, new Rac1Animation[]{idle}, new Rac1Texture[0]);
        var art = new BigAlArt(actor, idle);
        float[] neutral = art.skin(0, 0, 0);
        float[] look = art.skin(0, 90, 30);
        float[] mirrored = art.skin(0, -90, -30);

        assertArrayEquals(new float[]{1, 0, 0}, axes(neutral, 6, 12), 1e-5f);
        assertArrayEquals(axes(neutral, 6, 12), axes(look, 6, 12), 1e-5f);
        assertArrayEquals(axes(neutral, 10, 12), axes(look, 10, 12), 1e-5f);
        float half = (float) Math.sqrt(.5);
        assertArrayEquals(new float[]{half, 0, half}, axes(look, 6, 0), 1e-5f);
        assertArrayEquals(new float[]{0, -.5f, (float) Math.sqrt(.75)}, axes(look, 10, 0), 1e-5f);
        assertArrayEquals(new float[]{0, .5f, -(float) Math.sqrt(.75)}, axes(mirrored, 10, 0), 1e-5f);
        assertEquals(1.5f, look[11 * 16 + 13], 1e-5f, "the head's child inherits downward pitch");
    }

    private static float[] axes(float[] matrices, int joint, int offset) {
        int at = joint * 16 + offset;
        return new float[]{matrices[at], matrices[at + 1], matrices[at + 2]};
    }
}
