package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/** The native return tiles share a measured plane with the imported landing pavement. */
final class NovalisLevelDepartureAppearance {
    // P101's four authored floor cells are one block forward and right of the shared landing cell.
    static final BlockPos FIRST_TILE = BlockPos.containing(NovalisLevel.WORLD_ORIGIN).offset(1, -1, 1);
    static final Marker NOVALIS = new Marker(FIRST_TILE, 0b1111, true);

    private NovalisLevelDepartureAppearance() {}

    static int tiles(Predicate<BlockPos> isNativeTile) {
        return NOVALIS.presentTiles(pos -> true, isNativeTile);
    }

    /** A subset of the existing 2-by-2 shader footprint, anchored in the native level. */
    record Marker(BlockPos firstTile, int eligibleTiles, boolean coversBlendedTerrain) {
        boolean appliesInPass(boolean alphaPass) {
            return !alphaPass || coversBlendedTerrain;
        }

        int presentTiles(Predicate<BlockPos> isLoaded, Predicate<BlockPos> isNativeTile) {
            int present = 0;
            for (int cell = 0; cell < 4; cell++) {
                int bit = 1 << cell;
                if ((eligibleTiles & bit) == 0) continue;
                var pos = firstTile.offset(cell % 2, 0, cell / 2);
                if (isLoaded.test(pos) && isNativeTile.test(pos)) {
                    present |= bit;
                }
            }
            return present;
        }
    }

    static int terrainTiles(Material material, int present) {
        var texture = material.texture();
        return texture != null && texture.table() == TextureTable.TERRAIN ? present : 0;
    }
}
