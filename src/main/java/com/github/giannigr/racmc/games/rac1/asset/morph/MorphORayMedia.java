package com.github.giannigr.racmc.games.rac1.asset.morph;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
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
import java.util.List;

/** Source roles from verified Novalis media; this product stays in client memory. */
public record MorphORayMedia(Rac1AnimatedAsset held, Rac1AnimatedAsset chicken, Rac1Texture emblem,
                            List<Texture> effects, Rac1AudioCatalog.Clip loop, Rac1AudioCatalog.Clip conversion,
                            List<Rac1AudioCatalog.Clip> draw) {
    public static final int ITEM = 21, HELD_CLASS = 185, CHICKEN_CLASS = 270, ICON = 60021;
    public static final int TUBE = 0, CORE = 1, GLOW = 2, PULSE = 3, MUZZLE = 4, FLASH = 5, SPARK = 6, TRAVEL_SPARK = 7;

    public record Texture(EffectAssetRef ref, Rac1Texture image) {}

    public MorphORayMedia {
        effects = List.copyOf(effects);
        draw = List.copyOf(draw);
    }

    public static MorphORayMedia read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    static MorphORayMedia readVerified(Rac1DiscImage image, String imageSha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var level = Rac1LevelAssets.load(image, 1);
        var data = Rac1LevelData.read(image, Rac1LevelHeader.read(image, tables.levelSector(1)));
        byte[] soundBank = data.soundBank(image);
        var bank = new Rac1SoundBank(soundBank);
        var held = Rac1AssetExtractor.readGadgetAsset(level, HELD_CLASS);
        var chicken = Rac1AssetExtractor.readAnimatedAsset(level, CHICKEN_CLASS);
        if (held.attachmentChain(0).length != 3 || held.animations().length != 5 || chicken.animations().length != 4) {
            throw new AssetFormatException("Missing original Morph-o-Ray attachments or poses");
        }
        var fx = Rac1EffectBankImporter.read(level, imageSha1);
        var textures = new ArrayList<Texture>();
        for (int id : new int[]{13, 14, 16, 8, 11}) {
            textures.add(new Texture(new EffectAssetRef(imageSha1, 1, EffectAssetRef.Bank.FX, id), fx.fx().decode(id)));
        }
        for (int definition : new int[]{5, 53, 78}) {
            int id = Byte.toUnsignedInt(fx.definitions().storedSpan(definition)[0]);
            textures.add(new Texture(new EffectAssetRef(imageSha1, 1, EffectAssetRef.Bank.PARTICLE, id),
                    fx.particles().decode(id)));
        }
        var chickenClass = level.coreIndex().mobyClass(CHICKEN_CLASS);
        byte[] index = level.coreIndex().bytes();
        byte[] weapon = level.gadgetClass(HELD_CLASS);
        return new MorphORayMedia(held, chicken, emblem(image, tables.bytes()), textures,
                MorphORayCue.read(soundBank, bank, Rac1SoundMap.resolve(index, weapon, HELD_CLASS, 0)),
                cue(bank, index, level.classBlob(chickenClass.offset()), CHICKEN_CLASS, 1),
                List.of(cue(bank, index, weapon, HELD_CLASS, 1), cue(bank, index, weapon, HELD_CLASS, 2),
                        cue(bank, index, weapon, HELD_CLASS, 3)));
    }

    private static Rac1AudioCatalog.Clip cue(Rac1SoundBank bank, byte[] index, byte[] blob, int classId,
                                             int slot) throws Exception {
        var definition = Rac1SoundMap.resolve(index, blob, classId, slot);
        var tone = bank.tone(definition.cue());
        var wave = tone.decoded();
        if (wave.repeat()) throw new AssetFormatException("Unexpected original Morph-o-Ray conversion cue loop");
        return new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(), tone.cue(),
                wave.loopStart(), wave.loopEnd(), wave.repeat());
    }

    private static Rac1Texture emblem(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int expected = Rac1HudBankDecoder.word(header, 0x54 + i * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), expected);
        }
        var frames = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (frames.size() <= 3 || frames.get(3).width() != 32 || frames.get(3).height() != 32) {
            throw new AssetFormatException("Missing original Morph-o-Ray active emblem");
        }
        return frames.get(3);
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int max)
            throws AssetFormatException, IOException {
        int start = Rac1HudBankDecoder.word(toc, offset), size = Rac1HudBankDecoder.word(toc, offset + 4);
        if (start <= 0 || size <= 0 || size > max / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, size);
    }
}
