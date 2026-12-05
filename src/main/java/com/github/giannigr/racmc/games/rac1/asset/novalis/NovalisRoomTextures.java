package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelTextures;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Gold Room sampler and alpha policy over the shared level texture decoder. */
final class NovalisRoomTextures {
    private final Rac1LevelTextures decoder;
    private final Map<TextureKey, List<Rac1Texture>> textures = new LinkedHashMap<>();
    private final HashSet<TextureKey> blended = new HashSet<>();

    NovalisRoomTextures(NovalisRoomMedia media) {
        this.decoder = new Rac1LevelTextures(media.source());
    }

    void add(TextureKey key) throws AssetFormatException {
        if (key != null && !textures.containsKey(key)) {
            var table = switch (key.table()) {
                case TERRAIN -> Rac1LevelArt.TextureTable.TERRAIN;
                case MOBY -> Rac1LevelArt.TextureTable.MOBY;
                case CHROME -> Rac1LevelArt.TextureTable.CHROME;
            };
            var levelKey = new Rac1LevelArt.TextureKey(table, key.id());
            var chain = key.table() == TextureTable.MOBY ? List.of(decoder.lookupBase(levelKey))
                    : decoder.lookup(levelKey);
            if (key.table() == TextureTable.TERRAIN) {
                require(chain.size() == 4 && chain.getFirst().width() == 128 && chain.getFirst().height() == 128,
                        "Unexpected terrain mip descriptor");
            }
            textures.put(key, chain);
            if (key.table() == TextureTable.MOBY && hasPartialAlpha(chain.getFirst())) {
                blended.add(key);
            }
        }
    }

    boolean blends(TextureKey key) {
        return blended.contains(key);
    }

    private static boolean hasPartialAlpha(Rac1Texture texture) {
        for (int color : texture.colours()) {
            int alpha = color >>> 24;
            if (alpha > 0 && alpha < 255) {
                return true;
            }
        }
        return false;
    }

    Map<TextureKey, List<Rac1Texture>> textures() {
        return textures;
    }

}
