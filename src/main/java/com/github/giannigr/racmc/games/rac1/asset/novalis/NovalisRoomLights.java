package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1TextureReader;
import java.nio.ByteBuffer;

/** Source directional sets, using the original normal lookup, with host float arithmetic. */
final class NovalisRoomLights {
    private final ByteBuffer sets;
    private final ByteBuffer lookup;

    NovalisRoomLights(NovalisRoomMedia media) throws AssetFormatException {
        var gameplay = media.gameplay();
        int offset = gameplay.getInt(4);
        require(offset > 0 && fits(gameplay, offset, 16) && gameplay.getInt(offset) == 5,
                "Missing Novalis directional light sets");
        sets = slice(gameplay, offset + 16, 5 * 64);
        lookup = media.normalTable();
        for (int at = 0; at < sets.limit(); at += 4) {
            require(Float.isFinite(sets.getFloat(at)), "Invalid directional light component");
        }
    }

    float[] normal(int azimuth, int elevation) {
        float c = lookup.getFloat(elevation * 8);
        return new float[] {lookup.getFloat(azimuth * 8) * c, lookup.getFloat(azimuth * 8 + 4) * c,
                lookup.getFloat(elevation * 8 + 4)};
    }

    int terrain(int selector, int packed, float[] normal) throws AssetFormatException {
        require(selector == 0 || selector == 4, "Unexpected terrain light selector");
        return shade(selector, normal, (packed & 31) << 3, ((packed >> 5) & 31) << 3,
                ((packed >> 10) & 31) << 3, Rac1TextureReader.alpha((packed >> 15) * 128), false);
    }

    int prop(int selector, float[] normal, int r, int g, int b, boolean chrome) {
        return shade(selector, normal, r, g, b, 255, chrome);
    }

    private int shade(int selector, float[] n, int r, int g, int b, int alpha, boolean chrome) {
        int key = selector * 64;
        int fill = key + 32;
        float keyAmount = amount(key, n, chrome);
        float fillAmount = amount(fill, n, chrome);
        return alpha << 24 | channel(r, key, keyAmount, fill, fillAmount) << 16
                | channel(g, key + 4, keyAmount, fill + 4, fillAmount) << 8
                | channel(b, key + 8, keyAmount, fill + 8, fillAmount);
    }

    private float amount(int light, float[] normal, boolean chrome) {
        float dot = -(sets.getFloat(light + 16) * normal[0]
                + sets.getFloat(light + 20) * normal[1] + sets.getFloat(light + 24) * normal[2]);
        return chrome ? 32 * Math.max(dot, 0) : 128 * Math.max(dot, dot * sets.getFloat(light + 12));
    }

    private int channel(int base, int key, float keyAmount, int fill, float fillAmount) {
        return Math.clamp(base + (int) (sets.getFloat(key) * keyAmount)
                + (int) (sets.getFloat(fill) * fillAmount), 0, 255);
    }
}
