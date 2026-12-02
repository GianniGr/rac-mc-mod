package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.require;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1TextureReader;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/** CPU equivalent of the directional sets; retains GS RGB modulation units. */
final class NovalisLevelLights {
    private static final int SETS = 5;
    private static final Directional NONE = new Directional(0, 0, 0, 0, 0, 0, 0);
    private final Directional[][] sets = new Directional[16][2];
    private final Map<Integer, Directional[]> blended = new HashMap<>();
    private final ByteBuffer lookup;

    NovalisLevelLights(NovalisRoomMedia media) throws AssetFormatException {
        var records = NovalisLevelDecode.table(media.gameplay(), 4, SETS, 64);
        lookup = media.normalTable();
        for (int at = 0; at < records.limit(); at += 4) {
            require(Float.isFinite(records.getFloat(at)), "non-finite directional light");
        }
        for (int i = 0; i < sets.length; i++) {
            sets[i][0] = i < SETS ? directional(records, i * 64) : NONE;
            sets[i][1] = i < SETS ? directional(records, i * 64 + 32) : NONE;
        }
    }

    float[] normal(int azimuth, int elevation) {
        float c = lookup.getFloat(elevation * 8);
        return new float[] {lookup.getFloat(azimuth * 8) * c, lookup.getFloat(azimuth * 8 + 4) * c,
                lookup.getFloat(elevation * 8 + 4)};
    }

    int packed(int selector, int ambient, float x, float y, float z) throws AssetFormatException {
        return shade(selector, (ambient & 31) << 3, (ambient >> 5 & 31) << 3, (ambient >> 10 & 31) << 3,
                Rac1TextureReader.alpha((ambient >> 15) * 128), x, y, z, 255);
    }

    int sceneryPacked(int selector, int ambient, float[] n) throws AssetFormatException {
        return scenery(selector, (ambient & 31) << 3, (ambient >> 5 & 31) << 3,
                (ambient >> 10 & 31) << 3, Rac1TextureReader.alpha((ambient >> 15) * 128), n);
    }

    int scenery(int selector, int r, int g, int b, int alpha, float[] n) throws AssetFormatException {
        require(((r | g | b) & ~255) == 0 && (selector & ~0xffff) == 0,
                "invalid scenery lighting input");
        return shade(selector, r, g, b, alpha, n[0], n[1], n[2], 243);
    }

    private int shade(int selector, int r, int g, int b, int alpha, float x, float y, float z, int max) {
        int first = selector & 15;
        var pair = selector < 256 ? sets[first] : blended.computeIfAbsent(selector, this::blend);
        var key = pair[0];
        var fill = pair[1];
        float ka = key.amount(x, y, z), fa = fill.amount(x, y, z);
        return alpha << 24 | channel(r, key.r(), ka, fill.r(), fa, max) << 16
                | channel(g, key.g(), ka, fill.g(), fa, max) << 8
                | channel(b, key.b(), ka, fill.b(), fa, max);
    }

    private Directional[] blend(int selector) {
        var a = sets[selector & 15];
        var b = sets[selector >> 4 & 15];
        float weight = (selector >>> 8) / 256f;
        return new Directional[] {a[0].blend(b[0], weight), a[1].blend(b[1], weight)};
    }

    private static Directional directional(ByteBuffer records, int at) {
        return new Directional(records.getFloat(at), records.getFloat(at + 4), records.getFloat(at + 8),
                records.getFloat(at + 12), records.getFloat(at + 16), records.getFloat(at + 20),
                records.getFloat(at + 24));
    }

    private static int channel(int base, float key, float keyAmount, float fill, float fillAmount, int max) {
        return Math.clamp((int) (base + key * keyAmount + fill * fillAmount), 0, max);
    }

    private record Directional(float r, float g, float b, float back, float x, float y, float z) {
        float amount(float nx, float ny, float nz) {
            float dot = -(x * nx + y * ny + z * nz);
            return 128 * Math.max(dot, dot * back);
        }

        Directional blend(Directional next, float t) {
            float u = 1 - t;
            float dx = u * x + t * next.x, dy = u * y + t * next.y, dz = u * z + t * next.z;
            float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float norm = length > 0 ? 1 / length : 0;
            return new Directional(u * r + t * next.r, u * g + t * next.g, u * b + t * next.b,
                    u * back + t * next.back, norm * dx, norm * dy, norm * dz);
        }
    }
}
