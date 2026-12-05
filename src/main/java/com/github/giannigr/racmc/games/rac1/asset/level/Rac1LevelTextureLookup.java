package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * CPU-only lookup for one admitted level and verified lease. Open once for a batch; the bounded
 * source and the decoder's texel budget are shared across its entries. Use on the asset worker.
 * The caller owns the lease and rechecks it before publishing or uploading any returned pixels.
 */
public final class Rac1LevelTextureLookup {
    private final Rac1MediaLease lease;
    private final Rac1LevelMedia source;
    private final Rac1LevelTextures decoder;

    private Rac1LevelTextureLookup(Rac1MediaLease lease, Rac1LevelMedia source) {
        this.lease = lease;
        this.source = source;
        this.decoder = new Rac1LevelTextures(source);
    }

    public static Rac1LevelTextureLookup open(Rac1MediaLease lease, Rac1ArtLevel level)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return new Rac1LevelTextureLookup(lease, Rac1LevelMedia.read(lease, Objects.requireNonNull(level)));
    }

    public static List<Rac1Texture> read(Rac1MediaLease lease, Rac1ArtLevel level, TextureKey key)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        checkKey(key);
        return open(lease, level).read(level, key);
    }

    public List<Rac1Texture> read(Rac1ArtLevel level, TextureKey key)
            throws AssetFormatException, IOException {
        if (level != source.profile().level()) {
            throw new IllegalArgumentException("Texture lookup belongs to a different level");
        }
        checkKey(key);
        lease.checkValid();
        var chain = decoder.lookup(key);
        lease.checkValid();
        return chain;
    }

    Rac1LevelMedia source() {
        return source;
    }

    private static void checkKey(TextureKey key) {
        if (key == null || key.table() == null || key.id() < 0) {
            throw new IllegalArgumentException("A typed texture table and nonnegative entry are required");
        }
    }
}
