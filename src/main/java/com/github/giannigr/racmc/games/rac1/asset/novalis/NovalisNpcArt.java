package com.github.giannigr.racmc.games.rac1.asset.novalis;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSite;
import java.util.Arrays;
import java.util.Map;

/** Original L01 resident rigs. Chairman uses class 811, which is not an authored MOBY row. */
public record NovalisNpcArt(Rac1AnimatedAsset actor, Rac1Animation idle) {
    public static Map<NovalisNpcSite, NovalisNpcArt> read(Rac1MediaLease lease) throws Exception {
        var assets = Rac1LevelAssets.load(lease, NovalisLevel.SOURCE_LEVEL_ID);
        var art = Map.of(NovalisNpcSite.PLUMBER, read(assets, NovalisNpcSite.PLUMBER, 90, 2832),
                NovalisNpcSite.CHAIRMAN, read(assets, NovalisNpcSite.CHAIRMAN, 99, 2877));
        lease.checkValid();
        return art;
    }

    private static NovalisNpcArt read(Rac1LevelAssets assets, NovalisNpcSite site, int joints, int vertices)
            throws AssetFormatException {
        var actor = Rac1AssetExtractor.readAnimatedAsset(assets, site.classId());
        var idle = Arrays.stream(actor.animations())
                .filter(animation -> animation.name().equals("sequence_" + site.idleSequence()))
                .findFirst().orElseThrow(() -> new AssetFormatException("Missing Novalis actor pose: " + site));
        if (actor.skeleton().jointCount() != joints || actor.mesh().vertexCount() != vertices || idle.keyCount() == 0) {
            throw new AssetFormatException("Unexpected Novalis actor rig: " + site);
        }
        return new NovalisNpcArt(actor, idle);
    }
}
