package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.Rac1TextureReader;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Level-local indexed textures, interned by table and ID rather than by placement or material. */
public final class Rac1LevelTextures {
    private static final long MAX_TEXELS = 16_000_000;
    private final Rac1LevelMedia media;
    private final Map<TextureKey, List<Rac1Texture>> textures = new LinkedHashMap<>();
    private final Map<TextureKey, Alpha> alpha = new LinkedHashMap<>();
    private final Map<Material, Material> materials = new LinkedHashMap<>();
    private long texels;

    public Rac1LevelTextures(Rac1LevelMedia media) {
        this.media = media;
    }

    Map<TextureKey, List<Rac1Texture>> textures() {
        return textures;
    }

    Material material(TextureKey key, boolean clampS, boolean clampT, int mipBias, boolean chrome)
            throws AssetFormatException {
        if (key != null && !alpha.containsKey(key)) {
            alpha.put(key, classify(lookup(key).getFirst()));
        }
        var material = new Material(key, clampS, clampT, mipBias, alpha.getOrDefault(key, Alpha.OPAQUE), chrome);
        return materials.computeIfAbsent(material, value -> value);
    }

    public List<Rac1Texture> lookup(TextureKey key) throws AssetFormatException {
        var chain = textures.get(key);
        if (chain == null) {
            chain = read(key, false);
            textures.put(key, chain);
        }
        return chain;
    }

    /** The Gold Room's props render at the base level only. */
    public Rac1Texture lookupBase(TextureKey key) throws AssetFormatException {
        var chain = textures.get(key);
        return chain == null ? read(key, true).getFirst() : chain.getFirst();
    }

    /** Native class assets already hold graphics; keep their single-level texture contract. */
    public static Rac1Texture classTexture(Rac1LevelAssets assets, TextureKey key) throws AssetFormatException {
        var index = assets.coreIndex();
        var entries = switch (key.table()) {
            case MOBY -> index.mobyTextures();
            case TIE -> index.tieTextures();
            default -> throw new IllegalArgumentException("Expected a MOBY or TIE class texture");
        };
        require(key.id() >= 0 && key.id() < entries.size(), "Missing class texture descriptor " + key);
        return Rac1TextureReader.read(assets.coreData(), index.texturesBase(), assets.gsRam(), entries.get(key.id()));
    }

    private List<Rac1Texture> read(TextureKey key, boolean baseOnly) throws AssetFormatException {
        var index = media.index();
        if (key.table() == TextureTable.CHROME) {
            require(key.id() == 0, "invalid chrome texture selector");
            return List.of(decode(media.gsBytes(), index.getInt(0x90), 128, 128, index.getInt(0x94)));
        }
        if (key.table() == TextureTable.FX) return List.of(fx(key.id()));
        int field = switch (key.table()) {
            case TERRAIN -> 0x30;
            case MOBY -> 0x38;
            case TIE -> 0x40;
            case SHRUB -> 0x48;
            case CHROME, FX -> throw new AssertionError();
        };
        int table = index.getInt(field + 4);
        int id = key.id();
        require(id >= 0 && id < index.getInt(field) && table > 0
                && fits(index, table + (long) id * 16, 16), "missing texture descriptor " + key);
        int at = table + id * 16;
        int width = u16(index, at + 4), height = u16(index, at + 6);
        require(width > 0 && width <= 256 && height > 0 && height <= 256, "invalid dimensions for " + key);
        int pixelOffset = index.getInt(at);
        int palette = u16(index, at + 10) * 256;
        int base = media.coreIndex().texturesBase();
        int levels = baseOnly ? 1 : u16(index, at + 8);
        require(levels >= 1 && levels <= 4 && width >= 1 << (levels - 1) && height >= 1 << (levels - 1),
                "invalid mip descriptor for " + key);
        int pixels = width * height;
        require(base > 0 && base < media.coreBytes().length && pixelOffset >= 0
                && pixelOffset <= media.coreIndex().blockSize(base) - pixels - (levels > 1 ? pixels / 4 : 0),
                "core pixels outside texture block for " + key);
        var result = new ArrayList<Rac1Texture>(levels);
        result.add(decode(media.coreBytes(), base + pixelOffset, width, height, palette));
        if (levels > 1) {
            result.add(decode(media.coreBytes(), base + pixelOffset + pixels, width / 2, height / 2, palette));
        }
        for (int level = 2; level < levels; level++) {
            result.add(decode(media.gsBytes(), u16(index, at + 8 + level * 2) * 256,
                    width >> level, height >> level, palette));
        }
        return List.copyOf(result);
    }

    private Rac1Texture fx(int id) throws AssetFormatException {
        var image = fxImage(id);
        texels += (long) image.width * image.height;
        require(texels <= MAX_TEXELS, "texture pixel budget exceeded");
        return Rac1TextureReader.readIndexed(media.coreBytes(), image.pixels, image.width, image.height,
                media.coreBytes(), image.palette);
    }

    Rac1LiquidGridImage.Frame liquidGridFrame(int id) throws AssetFormatException {
        var image = fxImage(id);
        require(image.width == Rac1LiquidGridImage.SIDE && image.height == Rac1LiquidGridImage.SIDE,
                "Unexpected liquid grid FX frame size");
        return new Rac1LiquidGridImage.Frame(media.coreBytes(), image.pixels, image.palette);
    }

    private record FxImage(int width, int height, int pixels, int palette) {}

    private FxImage fxImage(int id) throws AssetFormatException {
        var index = media.index();
        int table = index.getInt(0x5c);
        require(id >= 0 && id < index.getInt(0x58) && table > 0 && fits(index, table + (long) id * 16, 16),
                "missing FX texture descriptor");
        int at = table + id * 16;
        int width = index.getInt(at + 8), height = index.getInt(at + 12);
        int base = index.getInt(0x68);
        int palette = index.getInt(at), pixels = index.getInt(at + 4);
        require(width > 0 && width <= 256 && height > 0 && height <= 256
                && base > 0 && base < media.coreBytes().length && palette >= 0 && pixels >= 0,
                "invalid FX texture descriptor");
        int size = media.coreIndex().blockSize(base);
        require(size > 0 && (long) base + size <= media.coreBytes().length
                && palette <= size - 1024 && pixels <= size - width * height, "FX texture outside bank");
        return new FxImage(width, height, base + pixels, base + palette);
    }

    private Rac1Texture decode(byte[] bytes, int start, int width, int height, int palette)
            throws AssetFormatException {
        texels += (long) width * height;
        require(texels <= MAX_TEXELS, "texture pixel budget exceeded");
        return Rac1TextureReader.readIndexed(bytes, start, width, height, media.gsBytes(), palette);
    }

    private static Alpha classify(Rac1Texture texture) {
        boolean cutout = false;
        byte[] bytes = texture.pixels();
        for (int i = 0; i < bytes.length; i += 4) {
            int alpha = Byte.toUnsignedInt(bytes[i]);
            if (alpha > 0 && alpha < 255) return Alpha.BLEND;
            cutout |= alpha == 0;
        }
        return cutout ? Alpha.CUTOUT : Alpha.OPAQUE;
    }
}
