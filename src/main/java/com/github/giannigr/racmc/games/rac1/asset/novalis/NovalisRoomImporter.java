package com.github.giannigr.racmc.games.rac1.asset.novalis;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;

/** Builds only the Gold Weapons room from a caller-owned verified lease. No output is persisted. */
public final class NovalisRoomImporter {
    private NovalisRoomImporter() {}

    public static NovalisRoomArt load(Rac1MediaLease lease)
            throws IOException, AssetFormatException, DiscFormatException, WadFormatException {
        lease.checkValid();
        var media = NovalisRoomMedia.read(lease);
        var fog = NovalisRoomFog.read(media.gameplay());
        var lights = new NovalisRoomLights(media);
        var placements = Rac1MobyPlacement.table(media.source());
        var pad = NovalisRoomProps.pad(media.gameplay(), placements);
        var terrain = NovalisRoomTerrain.read(media, lights, pad);
        var textures = new NovalisRoomTextures(media);
        for (var triangle : terrain) {
            textures.add(triangle.material().texture());
        }
        var props = NovalisRoomProps.read(media, placements, lights, textures);
        lease.checkValid();
        return new NovalisRoomArt(terrain, props, textures.textures(), pad, fog);
    }
}
