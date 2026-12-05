package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.Rac1TextureReader;
import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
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

    Material entityCutout(TextureKey key) throws AssetFormatException {
        lookup(key);
        // The placed target's entity texture repeats and samples only the original base image.
        var material = new Material(key, false, false, 0, Alpha.ENTITY_CUTOUT, false);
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

    /** Authenticated indexed animation whose original blend uses one palette across its frames. */
    static Rac1LiquidGridImage verifiedSharedPaletteAnimation(ByteBuffer index, Rac1CoreIndex coreIndex, byte[] core,
            int first, int count, int ticksPerFrame, String expectedCensus) throws AssetFormatException {
        require(fits(index, 0, 0x6c) && first >= 0 && count > 0 && count <= 64 && ticksPerFrame > 0
                && first <= index.getInt(0x58) - (long) count, "Invalid liquid grid FX range");
        int base = index.getInt(0x68);
        var frames = new ArrayList<Rac1LiquidGridImage.Frame>(count);
        var census = new StringBuilder();
        var sha = newSha256();
        var hex = HexFormat.of();
        String palette = null;
        int side = Rac1LiquidGridImage.SIDE;
        for (int id = first; id < first + count; id++) {
            var frame = fxImage(index, coreIndex, core, id);
            require(frame.width == side && frame.height == side, "Unexpected liquid grid FX frame size");
            int pixelsOffset = frame.pixels - base, paletteOffset = frame.palette - base;
            require(((pixelsOffset | paletteOffset) & 15) == 0
                    && (pixelsOffset >>> 4) <= 0xffff && (paletteOffset >>> 4) <= 0xffff,
                    "Liquid grid FX offsets cannot be represented in the original frame table");
            sha.update(core, frame.pixels, side * side);
            String pixelHash = hex.formatHex(sha.digest());
            sha.update(core, frame.palette, 1024);
            String paletteHash = hex.formatHex(sha.digest());
            require(palette == null || palette.equals(paletteHash), "Liquid grid palette is not shared");
            palette = paletteHash;
            // Same canonical row used by the closed L02 reader: ID, bank-relative offsets,
            // then digests of the stored indexed pixels and palette.
            census.append(id).append(':').append(pixelsOffset).append(':').append(paletteOffset)
                    .append(':').append(pixelHash).append(':').append(paletteHash).append('\n');
            frames.add(new Rac1LiquidGridImage.Frame(core, frame.pixels, frame.palette));
        }
        require(expectedCensus.equals(hex.formatHex(sha.digest(census.toString().getBytes(StandardCharsets.US_ASCII)))),
                "Unverified liquid grid FX census");
        return new Rac1LiquidGridImage(ticksPerFrame, frames);
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private record FxImage(int width, int height, int pixels, int palette) {}

    private FxImage fxImage(int id) throws AssetFormatException {
        return fxImage(media.index(), media.coreIndex(), media.coreBytes(), id);
    }

    private static FxImage fxImage(ByteBuffer index, Rac1CoreIndex coreIndex, byte[] core, int id)
            throws AssetFormatException {
        int table = index.getInt(0x5c);
        require(id >= 0 && id < index.getInt(0x58) && table > 0 && fits(index, table + (long) id * 16, 16),
                "missing FX texture descriptor");
        int at = table + id * 16;
        int width = index.getInt(at + 8), height = index.getInt(at + 12);
        int base = index.getInt(0x68);
        int palette = index.getInt(at), pixels = index.getInt(at + 4);
        require(width > 0 && width <= 256 && height > 0 && height <= 256
                && base > 0 && base < core.length && palette >= 0 && pixels >= 0,
                "invalid FX texture descriptor");
        int size = coreIndex.blockSize(base);
        require(size > 0 && (long) base + size <= core.length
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
