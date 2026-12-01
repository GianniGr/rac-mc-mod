package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisRoomArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.Rac1TextureReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** ReRAC ae1e343 tfrag_rac1.md §2.5.1 and OpenRAC 84bd565 tools/extract/level.py. */
final class NovalisRoomTextures {
    private final NovalisRoomMedia media;
    private final Map<TextureKey, List<Rac1Texture>> textures = new LinkedHashMap<>();
    private final HashSet<TextureKey> blended = new HashSet<>();

    NovalisRoomTextures(NovalisRoomMedia media) {
        this.media = media;
    }

    void add(TextureKey key) throws AssetFormatException {
        if (key != null && !textures.containsKey(key)) {
            var chain = switch (key.table()) {
                case TERRAIN -> terrain(key.id());
                case MOBY -> List.of(moby(key.id()));
                case CHROME -> List.of(indexed(media.gsBytes(), media.index().getInt(0x90), 128, 128,
                        media.gsBytes(), media.index().getInt(0x94)));
            };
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

    private List<Rac1Texture> terrain(int id) throws AssetFormatException {
        var index = media.index();
        int table = index.getInt(0x34);
        require(id >= 0 && id < index.getInt(0x30) && table > 0
                && fits(index, table + (long) id * 16, 16), "Missing terrain texture descriptor");
        int at = table + id * 16;
        require(u16(index, at + 4) == 128 && u16(index, at + 6) == 128
                && u16(index, at + 8) == 4, "Unexpected terrain mip descriptor");
        int pixelOffset = index.getInt(at);
        int base = media.coreIndex().texturesBase();
        require(base > 0 && pixelOffset >= 0 && pixelOffset <= media.coreIndex().blockSize(base) - 20480,
                "Terrain pixels outside the core texture block");
        int palette = u16(index, at + 10) * 256;
        byte[] gs = media.gsBytes();
        var mips = new ArrayList<Rac1Texture>(4);
        mips.add(indexed(media.coreBytes(), base + pixelOffset, 128, 128, gs, palette));
        mips.add(indexed(media.coreBytes(), base + pixelOffset + 16384, 64, 64, gs, palette));
        mips.add(indexed(gs, u16(index, at + 12) * 256, 32, 32, gs, palette));
        mips.add(indexed(gs, u16(index, at + 14) * 256, 16, 16, gs, palette));
        return List.copyOf(mips);
    }

    private Rac1Texture moby(int id) throws AssetFormatException {
        var entries = media.coreIndex().mobyTextures();
        require(id >= 0 && id < entries.size(), "Missing prop texture descriptor");
        var entry = entries.get(id);
        require(entry.width() > 0 && entry.height() > 0 && entry.width() <= 256 && entry.height() <= 256
                && entry.pixelOffset() >= 0 && entry.pixelOffset() <= media.coreIndex().blockSize(
                        media.coreIndex().texturesBase()) - entry.width() * entry.height(),
                "Missing prop texture pixels");
        return Rac1TextureReader.read(media.coreBytes(), media.coreIndex().texturesBase(), media.gsBytes(), entry);
    }

    static Rac1Texture indexed(byte[] pixels, int start, int width, int height, byte[] gs, int palette)
            throws AssetFormatException {
        int size = width * height;
        require(start >= 0 && start <= pixels.length - size && palette >= 0 && palette <= gs.length - 1024,
                "Missing indexed pixels or GS palette");
        byte[] argb = new byte[size * 4];
        for (int i = 0; i < size; i++) {
            int entry = Byte.toUnsignedInt(pixels[start + i]);
            int swapped = (entry & 0xe7) | ((entry & 8) << 1) | ((entry & 16) >> 1);
            int color = palette + swapped * 4;
            argb[i * 4] = (byte) Rac1TextureReader.alpha(Byte.toUnsignedInt(gs[color + 3]));
            System.arraycopy(gs, color, argb, i * 4 + 1, 3);
        }
        return new Rac1Texture(width, height, argb);
    }
}
