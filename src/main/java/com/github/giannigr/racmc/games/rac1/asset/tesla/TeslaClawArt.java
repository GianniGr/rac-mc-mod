package com.github.giannigr.racmc.games.rac1.asset.tesla;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1StaticAsset;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Curated Novalis roles from an already verified retail image. The result is memory-only. */
public final class TeslaClawArt {
    public static final int HELD_CLASS = 177;
    public static final int AMMO_CLASS = 213;
    public static final int ICON = 60019;
    public static final int ACTIVE_WEAPON_ICON_FRAME = 3;
    public static final int BEAM_CORE = 14;
    public static final int BEAM_GLOW = 16;
    public static final int CLAW_GLOW = 11;

    public record Media(String imageSha1, Rac1AnimatedAsset held, Rac1StaticAsset ammo, List<Rac1Texture> icons,
                        Rac1Texture core, Rac1Texture glow, Rac1Texture claw, List<Rac1AudioCatalog.Clip> sounds) {
        public Media {
            icons = List.copyOf(icons);
            sounds = List.copyOf(sounds);
        }

        /** The transparent base weapon HUD art, not the framed Quick Select or ammo offer. */
        public Rac1Texture activeWeaponIcon() { return icons.get(ACTIVE_WEAPON_ICON_FRAME); }
    }

    private TeslaClawArt() {}

    public static Rac1AnimatedAsset held(Rac1LevelAssets level) throws AssetFormatException {
        requireClass(level, HELD_CLASS, 33, 128);
        var result = Rac1AssetExtractor.readGadgetAsset(level, HELD_CLASS);
        if (result.skeleton().jointCount() != 13 || result.mesh().triangleCount() != 1954
                || result.animations().length != 6 || result.animations()[0].sourceTiming().headerTimes16().length != 10
                || result.animations()[1].keyCount() != 1
                || !Arrays.equals(result.attachmentChain(0), new int[]{0, 1, 8, 9, 10})) {
            throw new AssetFormatException("Unexpected original class-177 geometry or pose");
        }
        return result;
    }

    public static Rac1StaticAsset ammo(Rac1LevelAssets level) throws AssetFormatException {
        requireClass(level, AMMO_CLASS, 47, 64);
        var result = Rac1AssetExtractor.readJointlessMoby(level, AMMO_CLASS);
        if (result.mesh().triangleCount() != 252) throw new AssetFormatException("Unexpected original class-213 mesh");
        return result;
    }

    private static void requireClass(Rac1LevelAssets level, int id, int texture, int width) throws AssetFormatException {
        var table = level.coreIndex();
        var row = table.mobyClass(id);
        if (level.level() != 1 || row == null || row.textureCount() != 1 || (row.textureSlots()[0] & 255) != texture
                || table.mobyTextures().size() <= texture || table.mobyTextures().get(texture).width() != width
                || table.mobyTextures().get(texture).height() != width) {
            throw new AssetFormatException("Unverified original Tesla Claw class " + id);
        }
    }

    public static Media read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    /** Caller owns a validator-issued image; used by the headless both-region fixture. */
    static Media readVerified(Rac1DiscImage image, String imageSha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        var container = Rac1LevelData.read(image, header);
        var level = Rac1LevelAssets.load(image, 1);
        var fx = Rac1EffectBankImporter.read(level, imageSha1).fx();
        var bank = new Rac1SoundBank(container.soundBank(image));
        return new Media(imageSha1, held(level), ammo(level), icons(image, tables.bytes()), fx.decode(BEAM_CORE),
                fx.decode(BEAM_GLOW), fx.decode(CLAW_GLOW), sounds(level, bank));
    }

    public static List<Rac1Texture> icons(Rac1DiscImage image, byte[] toc) throws IOException, AssetFormatException,
            com.github.giannigr.racmc.games.rac1.wad.WadFormatException {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int expected = Rac1HudBankDecoder.word(header, 0x54 + i * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), expected);
        }
        var icons = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (icons.size() != 5 || icons.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32)) {
            throw new AssetFormatException("Unexpected original Tesla Claw icons");
        }
        return icons;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int max)
            throws AssetFormatException, IOException {
        int start = Rac1HudBankDecoder.word(toc, offset), size = Rac1HudBankDecoder.word(toc, offset + 4);
        if (start <= 0 || size <= 0 || size > max / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, size);
    }

    private static List<Rac1AudioCatalog.Clip> sounds(Rac1LevelAssets level, Rac1SoundBank bank) throws Exception {
        byte[] index = level.coreIndex().bytes(), blob = level.gadgetClass(HELD_CLASS);
        var clips = new ArrayList<Rac1AudioCatalog.Clip>(5);
        String bankHash = bank.digest();
        for (int slot = 0; slot < 5; slot++) {
            var definition = Rac1SoundMap.resolve(index, blob, HELD_CLASS, slot);
            var tone = bank.tone(definition.cue());
            var wave = tone.decoded();
            boolean loop = slot == 4;
            if (definition.cue() != 120 + slot || wave.repeat() != loop
                    || wave.loopStart() != (loop ? 28 : -1) || (loop && wave.loopEnd() != 16_548)) {
                throw new AssetFormatException("Unverified original Tesla Claw sound role " + slot);
            }
            clips.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), wave.repeat()));
        }
        return clips;
    }
}
