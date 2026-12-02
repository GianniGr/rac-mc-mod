package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.Material;
import com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.TextureTable;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/** The native return tiles share a measured plane with the imported landing pavement. */
final class NovalisLevelDepartureAppearance {
    // P101's four authored floor cells are one block forward and right of the shared landing cell.
    static final BlockPos FIRST_TILE = BlockPos.containing(NovalisLevel.WORLD_ORIGIN).offset(1, -1, 1);

    private NovalisLevelDepartureAppearance() {}

    static int tiles(Predicate<BlockPos> isNativeTile) {
        return tiles(FIRST_TILE, isNativeTile);
    }

    static int tiles(BlockPos firstTile, Predicate<BlockPos> isNativeTile) {
        int present = 0;
        for (int z = 0; z < 2; z++) {
            for (int x = 0; x < 2; x++) {
                if (isNativeTile.test(firstTile.offset(x, 0, z))) {
                    present |= 1 << (x + 2 * z);
                }
            }
        }
        return present;
    }

    static int terrainTiles(Material material, int present) {
        var texture = material.texture();
        return texture != null && texture.table() == TextureTable.TERRAIN ? present : 0;
    }
}
