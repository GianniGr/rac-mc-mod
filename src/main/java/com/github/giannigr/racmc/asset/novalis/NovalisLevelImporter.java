package com.github.giannigr.racmc.asset.novalis;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.asset.level.Rac1LevelImporter;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;

/** Entry point for the existing Novalis exterior client. */
public final class NovalisLevelImporter {
    private NovalisLevelImporter() {}

    public static Rac1LevelArt load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return Rac1LevelImporter.load(lease, Rac1ArtLevel.NOVALIS);
    }
}
