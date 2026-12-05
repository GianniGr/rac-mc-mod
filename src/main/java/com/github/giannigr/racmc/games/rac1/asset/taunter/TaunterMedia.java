package com.github.giannigr.racmc.games.rac1.asset.taunter;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** In-memory original Novalis class, HUD frames, FX and whistles. */
public record TaunterMedia(String sha1, Rac1AnimatedAsset held, Rac1Texture emblem, Rac1Texture ring,
                           List<Rac1AudioCatalog.Clip> whistles) {
    public static final int CLASS = 175;
    public static final int ITEM = 14;
    public static final int ICON = 60014;
    public static final int LEVEL = 1;
    public static final int RING = 8;

    public TaunterMedia {
        whistles = List.copyOf(whistles);
    }

    public static TaunterMedia read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    static TaunterMedia readVerified(Rac1DiscImage image, String sha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(LEVEL));
        var data = Rac1LevelData.read(image, header);
        var level = Rac1LevelAssets.load(image, LEVEL);
        var fx = Rac1EffectBankImporter.read(level, sha1).fx();
        return new TaunterMedia(sha1, held(level), readEmblem(image, tables.bytes()), fx.decode(RING),
                readWhistles(level, data.soundBank(image)));
    }

    public static Rac1AnimatedAsset held(Rac1LevelAssets level) throws AssetFormatException {
        if (level.level() != LEVEL) throw new AssetFormatException("Taunter requires Novalis class data");
        var model = Rac1AssetExtractor.readGadgetAsset(level, CLASS);
        if (model.skeleton().jointCount() != 35 || model.animations().length != 4
                || model.mesh().triangleCount() != 1788 || model.textures().length != 1
                || model.textures()[0].width() != 128 || model.textures()[0].height() != 128
                || !Arrays.equals(model.attachmentChain(0), new int[]{0, 1, 3, 4})) {
            throw new AssetFormatException("Unexpected original Taunter class");
        }
        return model;
    }

    private record Page(int bank, int offset) {}

    static Rac1Texture readEmblem(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] bytes = sectors(image, toc, 0x14f8, 64 * 1024);
        var header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int frames = header.getInt(8);
        int def = header.getInt(4);
        if (def != 0xb4 || frames <= def || frames > bytes.length - 4 || (frames - def) % 8 != 0) {
            throw new AssetFormatException("Invalid HUD icon table");
        }
        while (def < frames && Short.toUnsignedInt(header.getShort(def)) != ICON) def += 8;
        if (def >= frames || header.getShort(def + 2) != 2 || header.getShort(def + 4) != 71) {
            throw new AssetFormatException("Missing original Taunter HUD definition");
        }
        // Frame 0 is the weapon/Quick Select tile; do not decode frame 1.
        int ref = frames + 71 * 4;
        Rac1HudBankDecoder.range(bytes, ref, 4);
        var palette = page(header, 0x0c, 0x14, Short.toUnsignedInt(header.getShort(ref)), false);
        var pixels = page(header, 0x10, 0x34, Short.toUnsignedInt(header.getShort(ref + 2)), true);
        byte[] indices = hudBank(image, toc, header, pixels.bank());
        byte[] clut = pixels.bank() == palette.bank() ? indices : hudBank(image, toc, header, palette.bank());
        return Rac1HudBankDecoder.indexed(indices, pixels.offset(), 32, 32, clut, palette.offset());
    }

    private static Page page(ByteBuffer header, int table, int ends, int index, boolean checkDimensions)
            throws AssetFormatException {
        int bank = 0;
        while (bank < 5 && index >= header.getInt(ends + 4 * bank)) bank++;
        long offset = (long) header.getInt(table) + 8L * index;
        if (bank == 5 || offset < 0 || offset > header.capacity() - 8) {
            throw new AssetFormatException("Invalid Taunter HUD page");
        }
        int row = (int) offset;
        if (checkDimensions && (header.get(row + 6) != 5 || header.get(row + 7) != 5)) {
            throw new AssetFormatException("Unexpected Taunter emblem dimensions");
        }
        return new Page(bank, header.getInt(row) & 0x7fff_ffff);
    }

    private static byte[] hudBank(Rac1DiscImage image, byte[] toc, ByteBuffer header, int bank) throws Exception {
        int expected = header.getInt(0x54 + bank * 4);
        if (expected <= 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
        return WadDecoder.decode(sectors(image, toc, 0x1500 + bank * 8, 4 * 1024 * 1024), expected);
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int max)
            throws AssetFormatException, IOException {
        int start = Rac1HudBankDecoder.word(toc, offset), size = Rac1HudBankDecoder.word(toc, offset + 4);
        if (start <= 0 || size <= 0 || size > max / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, size);
    }

    private static List<Rac1AudioCatalog.Clip> readWhistles(Rac1LevelAssets level, byte[] rawBank) throws Exception {
        var bank = new Rac1SoundBank(rawBank);
        byte[] index = level.coreIndex().bytes(), blob = level.gadgetClass(CLASS);
        var result = new ArrayList<Rac1AudioCatalog.Clip>();
        String bankHash = bank.digest();
        for (int slot = 0; slot < 6; slot++) {
            var def = Rac1SoundMap.resolve(index, blob, CLASS, slot);
            var distances = ByteBuffer.wrap(def.metadata()).order(ByteOrder.LITTLE_ENDIAN);
            if ((int) (distances.getFloat(0) * 10) != 30 || (int) (distances.getFloat(4) * 10) != 30) {
                throw new AssetFormatException("Unexpected original Taunter sound range");
            }
            if (def.cue() != 108 + slot) throw new AssetFormatException("Unexpected Taunter whistle mapping");
            if (slot >= 3) {
                result.add(TaunterWhistlePrograms.read(rawBank, bankHash, def));
                continue;
            }
            var tone = bank.tone(def.cue());
            var wave = tone.decoded();
            if (wave.repeat()) throw new AssetFormatException("Unexpected repeating Taunter whistle");
            result.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), def.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), false));
        }
        return result;
    }
}
