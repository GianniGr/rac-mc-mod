package com.github.giannigr.racmc.games.rac1.asset.shifty;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;

/** Level05 class 925 world model, using the class row and material bank of the selected edition. */
public record ShiftyActorArt(Rac1AnimatedAsset model, int headJoint, int neckJoint) {
    public static final int LEVEL = 5;
    public static final int CLASS_ID = 925;

    public static ShiftyActorArt read(Rac1MediaLease lease)
            throws IOException, DiscFormatException, WadFormatException, AssetFormatException {
        lease.checkValid();
        var level = Rac1LevelAssets.load(lease, LEVEL);
        var row = level.coreIndex().mobyClass(CLASS_ID);
        int firstMaterial = switch (lease.revision()) {
            case NTSC_U_V1_00 -> 170;
            case PAL_V2_00 -> 168;
        };
        require(row != null && row.offset() > 0 && row.textureCount() == 3, "class row");
        for (int slot = 0; slot < 3; slot++) {
            require(Byte.toUnsignedInt(row.textureSlots()[slot]) == firstMaterial + slot, "material binding");
        }

        var lists = MobyClassReader.of(level.classBlob(row.offset())).readJointLists();
        require(lists.size() == 2, "look-at lists");
        int head = target(lists.get(0));
        int neck = target(lists.get(1));
        require(head == 13 && neck == 6, "look-at targets");

        var model = Rac1AssetExtractor.readAnimatedAsset(level, CLASS_ID);
        var mesh = model.mesh();
        require(mesh.vertexCount() == 3474 && mesh.triangleCount() == 3910
                && model.skeleton().jointCount() == 95, "geometry and rig");
        for (int material : mesh.materials()) require(material >= 0 && material < 3, "triangle material");
        for (int slot = 0; slot < 3; slot++) {
            var texture = model.textures()[slot];
            int size = slot == 0 ? 128 : 256;
            require(texture != null && texture.width() == size && texture.height() == size, "texture size");
        }
        require(model.animations().length == 2, "world sequences");
        verifyClip(model.animations()[0], "sequence_0", 10, 1);
        verifyClip(model.animations()[1], "sequence_1", 26, 121f / 30);
        lease.checkValid();
        return new ShiftyActorArt(model, head, neck);
    }

    private static int target(MobyClassReader.JointList list) throws AssetFormatException {
        var targets = list.target();
        require(targets.length > 0, "missing joint-list target");
        return Byte.toUnsignedInt(targets[0]);
    }

    private static void verifyClip(Rac1Animation clip, String name, int authoredKeys, float duration)
            throws AssetFormatException {
        require(clip.name().equals(name) && clip.keyCount() == authoredKeys + 1
                && clip.sourceTiming().headerTimes16().length == authoredKeys && clip.loop()
                && Math.abs(clip.times()[authoredKeys] - duration) < .00001f, name);
    }

    private static void require(boolean valid, String piece) throws AssetFormatException {
        if (!valid) throw new AssetFormatException("Unexpected original Rilgar class 925 " + piece);
    }
}
