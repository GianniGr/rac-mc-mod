package com.github.giannigr.racmc.games.rac1.asset.shipmap;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudFont;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.indexed;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.range;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.word;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter.overlayRange;

/**
 * Retail Novalis browse profile. The layouts and addresses are format facts from OpenRAC
 * 84bd565ff5d079384f1b673ac8e39ea3e06c68b7 (pause.c, pause_menu.c) and ReRAC
 * ae1e3432a0d5e21bd08d3872d3b04afef98be666 (menus.md, disc_layout.md, strings.rs, pif.rs).
 */
public final class GalacticMapImporter {
    static final int FRAME_CLASS = 0x472;
    private static final int NOVALIS = 1;
    private static final int TITLE = 20208;
    private static final int PLANETS = 0x788;
    private static final int PORTRAIT_BYTES = 0x10420;
    private static final int MIB = 1024 * 1024;
    private static final int GLYPH_BYTES = 232 * 4;
    // Fixed reference itinerary, in story order. Minecraft has no retail acquisition state.
    // Aridia/Kerwan, Gaspar/Orxon and Pokitaru/Hoven each admit an alternate acquisition order.
    private static final int[] REFERENCE_ORDER = {1, 2, 3, 4, 6, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18};

    private GalacticMapImporter() {}

    public record Prepared(GalacticMapAssets visuals, GalacticMapAudio audio) {}

    public static Prepared read(Rac1MediaLease lease, String language)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        lease.checkValid();
        boolean pal = lease.revision() == Rac1DiscRevision.PAL_V2_00;
        var toc = Rac1DiscTables.read(lease);
        long levelSector = toc.levelSector(NOVALIS);
        var header = Rac1LevelHeader.read(lease, levelSector);
        if (header.id() != NOVALIS) throw new AssetFormatException("Missing Novalis map source");
        var container = Rac1LevelData.read(lease, header);
        var level = Rac1LevelAssets.load(lease, NOVALIS);
        byte[] overlay = readOverlay(lease, container.base(), header.dataSectors());
        byte[] page = overlayRange(overlay, pal ? 0x1b6808 : 0x1b6508, 0x84);
        if (word(page, 0x3c) != 0xf) throw new AssetFormatException("Missing original Galactic Map page");
        byte[] portraitWidget = overlayRange(overlay, word(page, 0x54), 0x40);
        int portraitWidth = word(portraitWidget, 0x38), portraitHeight = word(portraitWidget, 0x3c);
        if (portraitWidth != 306 || portraitHeight != 108)
            throw new AssetFormatException("Unexpected original portrait sampling region");

        byte[] names = overlayRange(overlay, pal ? 0x1c25c0 : 0x1c22c0, 20 * 12);
        byte[] points = overlayRange(overlay, pal ? 0x1c26b8 : 0x1c23b8, 19 * 16);
        Set<Integer> textIds = new HashSet<>();
        textIds.add(TITLE);
        for (int id : REFERENCE_ORDER) {
            textIds.add(word(names, id * 12) & 0xffff);
            textIds.add(word(names, id * 12 + 4) & 0xffff);
        }
        byte[] gameplay = decodeLump(sectors(lease, lease.readSectors(levelSector, 5), pal ? 0x18 : 0x10,
                8 * MIB), 16 * MIB);
        var text = readText(gameplay, languageSlot(language), textIds);
        List<GalacticMapAssets.Destination> destinations = new ArrayList<>();
        for (int id : REFERENCE_ORDER) {
            int point = (id - 1) * 16;
            int x = word(points, point), y = word(points, point + 4);
            int dx = word(points, point + 8), dy = word(points, point + 12);
            if (x <= 0 || x >= 512 || y <= 0 || y >= 416 || Math.abs((long) dx) > 512
                    || Math.abs((long) dy) > 416)
                throw new AssetFormatException("Invalid Galactic Map point");
            var portrait = decodePortrait(WadDecoder.decode(sectors(lease, toc.bytes(), PLANETS + id * 8,
                    512 * 1024), PORTRAIT_BYTES));
            destinations.add(new GalacticMapAssets.Destination(id, text.get(word(names, id * 12) & 0xffff),
                    text.get(word(names, id * 12 + 4) & 0xffff), x, pal ? y * 448 / 416 : y, dx, dy, portrait));
        }

        var hud = readHud(lease, toc.bytes());
        var galaxy = hud.decode(0xe99a);
        var monitors = hud.decode(0xe99e);
        if (galaxy.size() <= 15 || monitors.size() <= 7) throw new AssetFormatException("Missing map HUD frames");
        requireSize(galaxy.get(12), 32, 32);
        requireSize(galaxy.get(13), 64, 64);
        requireSize(galaxy.get(14), 256, 256);
        requireSize(galaxy.get(15), 256, 256);
        requireSize(monitors.get(7), 128, 128);

        int glyphTable = pal ? 0x1c38d0 : 0x1c35d0;
        var frame = GalacticMapFrame.project(Rac1AssetExtractor.readAnimatedAsset(level, FRAME_CLASS), page, pal);
        var visuals = new GalacticMapAssets(pal, text.get(TITLE), destinations, galaxy.get(14), galaxy.get(15),
                galaxy.get(12), galaxy.get(13), monitors.get(7), effect(level, 0x1c, 16, 16),
                effect(level, 0x19, 64, 64), font(level, overlay, 1, glyphTable),
                font(level, overlay, 2, glyphTable + GLYPH_BYTES),
                font(level, overlay, 3, glyphTable + GLYPH_BYTES * 2), frame, portraitWidth, portraitHeight);
        var audio = GalacticMapAudio.read(lease, container, level);
        lease.checkValid();
        return new Prepared(visuals, audio);
    }

    static Rac1Texture decodePortrait(byte[] pif) throws AssetFormatException {
        if (pif.length != PORTRAIT_BYTES || word(pif, 0) != 0x50494632
                || word(pif, 8) != 512 || word(pif, 12) != 128 || word(pif, 16) != 0x13)
            throw new AssetFormatException("Unexpected Galactic Map 2FIP portrait");
        return indexed(pif, 0x420, 512, 128, pif, 0x20);
    }

    private static Rac1HudBankDecoder readHud(Rac1MediaLease lease, byte[] toc)
            throws AssetFormatException, WadFormatException, IOException {
        byte[] header = sectors(lease, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int bank = 0; bank < banks.length; bank++) {
            int expected = word(header, 0x54 + bank * 4);
            if (expected < 0 || expected > 16 * MIB) throw new AssetFormatException("Oversized HUD bank");
            banks[bank] = WadDecoder.decode(sectors(lease, toc, 0x1500 + bank * 8, 4 * MIB), expected);
        }
        return new Rac1HudBankDecoder(header, banks);
    }

    private static byte[] readOverlay(Rac1MediaLease lease, long base, int sectors)
            throws AssetFormatException, WadFormatException, IOException {
        byte[] header = lease.readBytes(base, Rac1LevelData.HEADER_SIZE);
        int offset = word(header, 0), size = word(header, 4);
        if (offset < Rac1LevelData.HEADER_SIZE || size <= 0 || size > 4 * MIB
                || offset + (long) size > sectors * 2048L)
            throw new AssetFormatException("Invalid Novalis overlay extent");
        return decodeLump(lease.readBytes(base + offset, size), 8 * MIB);
    }

    private static byte[] decodeLump(byte[] source, int maxBytes)
            throws AssetFormatException, WadFormatException {
        byte[] decoded = WadDecoder.isWad(source) ? WadDecoder.decode(source, -1) : source;
        if (decoded.length > maxBytes) throw new AssetFormatException("Oversized Galactic Map source lump");
        return decoded;
    }

    private static byte[] sectors(Rac1MediaLease lease, byte[] table, int offset, int maxBytes)
            throws AssetFormatException, IOException {
        int start = word(table, offset), count = word(table, offset + 4);
        if (start <= 0 || count <= 0 || count > maxBytes / 2048)
            throw new AssetFormatException("Invalid Galactic Map sector extent");
        return lease.readSectors(start, count);
    }

    private static Rac1HudFont font(Rac1LevelAssets level, byte[] overlay, int slot, int address)
            throws AssetFormatException {
        Rac1Texture atlas = effect(level, slot, 256, 128);
        byte[] pixels = atlas.pixels().clone();
        // The GS font CLUT uses RGB 128 as neutral; Minecraft modulates against 255.
        for (int i = 0; i < pixels.length; i++) {
            if (i % 4 != 0) pixels[i] = (byte) Math.min(255, (pixels[i] & 255) * 2);
        }
        return new Rac1HudFont(new Rac1Texture(atlas.width(), atlas.height(), pixels),
                overlayRange(overlay, address, GLYPH_BYTES));
    }

    private static Rac1Texture effect(Rac1LevelAssets level, int slot, int width, int height)
            throws AssetFormatException {
        byte[] index = level.coreIndex().bytes(), core = level.coreData();
        int count = word(index, 0x58), table = word(index, 0x5c), base = word(index, 0x68);
        if (count <= slot || count > 256) throw new AssetFormatException("Missing Galactic Map FX");
        range(index, table, count * 16);
        int row = table + slot * 16;
        int palette = word(index, row), pixels = word(index, row + 4);
        if (base < 0 || base > core.length || palette < 0 || palette > core.length - base
                || pixels < 0 || pixels > core.length - base || word(index, row + 8) != width
                || word(index, row + 12) != height)
            throw new AssetFormatException("Invalid Galactic Map FX extent");
        return indexed(core, base + pixels, width, height, core, base + palette);
    }

    private static void requireSize(Rac1Texture texture, int width, int height) throws AssetFormatException {
        if (texture.width() != width || texture.height() != height)
            throw new AssetFormatException("Unexpected Galactic Map HUD dimensions");
    }

    private static int languageSlot(String locale) {
        return switch (locale.toLowerCase(Locale.ROOT).split("[_-]", 2)[0]) {
            case "fr" -> 2;
            case "de" -> 3;
            case "es" -> 4;
            case "it" -> 5;
            default -> 0;
        };
    }

    /** Gameplay text block offsets are region-independent inside the regional gameplay lump. */
    static Map<Integer, String> readText(byte[] gameplay, int language, Set<Integer> ids)
            throws AssetFormatException {
        int block = word(gameplay, 0x10 + language * 4);
        range(gameplay, block, 8);
        int count = word(gameplay, block), size = word(gameplay, block + 4);
        if (block < 0x30 || count < 0 || count > 20_000 || size < 8 + count * 16)
            throw new AssetFormatException("Invalid Novalis text block");
        range(gameplay, block, size);
        Map<Integer, String> result = new HashMap<>();
        for (int row = 0; row < count; row++) {
            int at = block + 8 + row * 16, id = word(gameplay, at + 4);
            if (!ids.contains(id) || result.containsKey(id)) continue;
            int offset = word(gameplay, at);
            if (offset < 8 + count * 16 || offset >= size)
                throw new AssetFormatException("Invalid Galactic Map string offset");
            int length = 0;
            while (offset + length < size && gameplay[block + offset + length] != 0 && length < 128) length++;
            if (length == 0 || offset + length >= size || gameplay[block + offset + length] != 0)
                throw new AssetFormatException("Invalid Galactic Map string extent");
            String glyphs = new String(gameplay, block + offset, length, StandardCharsets.ISO_8859_1)
                    .replace('\u0001', ' ').replaceAll("[\\x00-\\x1f]", "");
            if (glyphs.isBlank() || glyphs.chars().anyMatch(glyph -> glyph >= 232))
                throw new AssetFormatException("Invalid Galactic Map glyph sequence");
            result.put(id, glyphs);
        }
        if (!result.keySet().containsAll(ids)) throw new AssetFormatException("Missing original Galactic Map text");
        return Map.copyOf(result);
    }
}
