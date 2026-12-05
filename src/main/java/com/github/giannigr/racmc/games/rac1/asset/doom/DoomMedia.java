package com.github.giannigr.racmc.games.rac1.asset.doom;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectMeshImporter;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectMeshAsset;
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
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Two-region Novalis source roles, decoded in memory under the selected verified disc lease. */
public record DoomMedia(String discSha1, boolean pal, Rac1AnimatedAsset glove, Rac1StaticAsset canister, Rac1AnimatedAsset bot,
                        Rac1StaticAsset ammo, List<Rac1Texture> icons, Map<Integer, Rac1Texture> particles,
                        List<Rac1Texture> reticle, EffectMeshAsset flash, EffectMeshAsset debris,
                        Rac1AudioCatalog.Clip dry, Rac1AudioCatalog.Clip release, Rac1AudioCatalog.Clip blast) {
    public static final int ITEM_ID = 20;
    public static final int GLOVE_CLASS = 229;
    public static final int CANISTER_CLASS = 230;
    public static final int BOT_CLASS = 186;
    public static final int AMMO_CLASS = 223;
    public static final int ICON = 60_020;
    public static final int ACTIVE_FRAME = 3;
    public static final int PUFF = 1;
    public static final int SPARK = 0;
    public static final int STREAK = 7;
    public static final int RETICLE_A = 17;
    public static final int RETICLE_B = 18;
    public static final int FLASH_CLASS = 1192;
    public static final int DEBRIS_CLASS = 122;

    public DoomMedia {
        icons = List.copyOf(icons);
        particles = Map.copyOf(particles);
        reticle = List.copyOf(reticle);
    }

    public Rac1Texture activeIcon() { return icons.get(ACTIVE_FRAME); }

    public static Rac1AnimatedAsset readGlove(Rac1LevelAssets level) throws AssetFormatException {
        var glove = Rac1AssetExtractor.readGadgetAsset(level, GLOVE_CLASS);
        if (glove.skeleton().jointCount() != 17 || glove.mesh().triangleCount() != 780
                || glove.animations().length != 3 || glove.animations()[0].keyCount() != 12
                || glove.animations()[1].keyCount() != 1
                || !Arrays.equals(glove.attachmentChain(0), new int[]{0, 1, 2})) {
            throw new AssetFormatException("Unexpected original Glove of Doom model or pose");
        }
        return glove;
    }

    public static DoomMedia read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var result = readVerified(lease);
        lease.checkValid();
        return result;
    }

    static DoomMedia readVerified(Rac1DiscImage image) throws Exception {
        String sha1 = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == image.revision()).findFirst().orElseThrow().imageSha1();
        var tables = Rac1DiscTables.read(image);
        var level = Rac1LevelAssets.load(image, 1);
        var data = Rac1LevelData.read(image, Rac1LevelHeader.read(image, tables.levelSector(1)));
        var bank = new Rac1SoundBank(data.soundBank(image));
        var capsule = Rac1AssetExtractor.readJointlessMoby(level, CANISTER_CLASS);
        var bot = Rac1AssetExtractor.readAnimatedAsset(level, BOT_CLASS);
        var ammo = Rac1AssetExtractor.readJointlessMoby(level, AMMO_CLASS);
        if (capsule.mesh().triangleCount() != 144 || bot.mesh().triangleCount() != 1392
                || bot.skeleton().jointCount() != 38 || bot.animations().length != 8
                || ammo.mesh().triangleCount() != 58) {
            throw new AssetFormatException("Unexpected original canister, Agent of Doom or ammo model");
        }
        var fx = Rac1EffectBankImporter.read(level, sha1);
        for (int type : new int[]{5, 8, 11, 15}) {
            int expected = switch (type) { case 11 -> SPARK; case 15 -> STREAK; default -> PUFF; };
            if (Byte.toUnsignedInt(fx.definitions().storedSpan(type)[0]) != expected)
                throw new AssetFormatException("Unexpected original Glove of Doom FX role");
        }
        return new DoomMedia(sha1, image.revision() == com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision.PAL_V2_00,
                readGlove(level), capsule, bot, ammo, icons(image, tables.bytes()),
                Map.of(PUFF, fx.particles().decode(PUFF), SPARK, fx.particles().decode(SPARK),
                        STREAK, fx.particles().decode(STREAK)),
                List.of(fx.fx().decode(RETICLE_A), fx.fx().decode(RETICLE_B)),
                Rac1EffectMeshImporter.read(level, sha1, FLASH_CLASS),
                Rac1EffectMeshImporter.read(level, sha1, DEBRIS_CLASS),
                sound(level, bank, GLOVE_CLASS, 0, 151),
                sound(level, bank, 0, 26, 42),
                sound(level, bank, BOT_CLASS, 0, 132));
    }

    private static Rac1AudioCatalog.Clip sound(Rac1LevelAssets level, Rac1SoundBank bank,
                                               int classId, int slot, int cue) throws Exception {
        byte[] blob = classId == GLOVE_CLASS ? level.gadgetClass(classId)
                : level.classBlob(level.coreIndex().mobyClass(classId).offset());
        var definition = Rac1SoundMap.resolve(level.coreIndex().bytes(), blob, classId, slot);
        var tone = bank.tone(definition.cue());
        var wave = tone.decoded();
        if (definition.cue() != cue || wave.repeat() || wave.pcm().length == 0)
            throw new AssetFormatException("Unverified original Glove of Doom sound role");
        return new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(), tone.cue(),
                wave.loopStart(), wave.loopEnd(), false);
    }

    private static List<Rac1Texture> icons(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int expected = Rac1HudBankDecoder.word(header, 0x54 + i * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), expected);
        }
        var frames = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (frames.size() != 5 || frames.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32))
            throw new AssetFormatException("Unexpected original Glove of Doom icon");
        return frames;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int at, int limit)
            throws AssetFormatException, IOException {
        int sector = Rac1HudBankDecoder.word(toc, at), count = Rac1HudBankDecoder.word(toc, at + 4);
        if (sector <= 0 || count <= 0 || count > limit / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(sector, count);
    }
}
