package com.github.giannigr.racmc.levels.rac1.rilgar.host;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;

/** Local-only art decoded from authenticated L05 media. */
public record RilgarHostArt(Rac1AnimatedAsset actor, Rac1Animation idle) {
    private static final int LEVEL = 5;
    public static final int CLASS = 918;

    public static RilgarHostArt read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var level = Rac1LevelAssets.load(lease, LEVEL);
        var row = level.coreIndex().mobyClass(CLASS);
        int first = lease.revision() == Rac1DiscRevision.NTSC_U_V1_00 ? 163 : 161;
        if (row == null || row.textureCount() != 2 || Byte.toUnsignedInt(row.textureSlots()[0]) != first
                || Byte.toUnsignedInt(row.textureSlots()[1]) != first + 1) {
            throw new AssetFormatException("Missing original Race Girl material slots");
        }
        var model = Rac1AssetExtractor.readAnimatedAsset(level, CLASS);
        if (model.skeleton().jointCount() != 91 || model.mesh().vertexCount() != 2553
                || model.mesh().triangleCount() != 3420 || model.textures().length != 2
                || !square(model, 0, 64) || !square(model, 1, 128)) {
            throw new AssetFormatException("Unexpected original Race Girl mesh or texture layout");
        }
        var animations = model.animations();
        if (animations.length == 0 || !animations[0].name().equals("sequence_0")
                || !animations[0].loop() || animations[0].keyCount() != 59) {
            throw new AssetFormatException("Missing original Race Girl idle sequence");
        }
        lease.checkValid();
        return new RilgarHostArt(model, animations[0]);
    }

    private static boolean square(Rac1AnimatedAsset model, int slot, int size) {
        var texture = model.textures()[slot];
        return texture != null && texture.width() == size && texture.height() == size;
    }
}
