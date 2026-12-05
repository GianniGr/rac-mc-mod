package com.github.giannigr.racmc.games.rac1.asset.mine;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.ParticleFrameLists;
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
import java.util.LinkedHashSet;
import java.util.List;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.word;

/** Original base item, payload and sound roles from the validated local Novalis data. */
public final class MineGloveArt {
    public static final int ITEM_ID = 17;
    public static final int GLOVE_CLASS = 190;
    public static final int MINE_CLASS = 74;
    public static final int AMMO_CLASS = 225;
    public static final int ICON = 60017;
    public static final int ACTIVE_FRAME = 3;

    public record Sprite(EffectAssetRef source, Rac1Texture texture) {}

    public record Media(String sha1, Rac1AnimatedAsset glove, Rac1AnimatedAsset mine, Rac1StaticAsset ammo,
                        List<Rac1Texture> icons, List<Sprite> sprites, List<Integer> airPuffFrames, int spark,
                        Rac1AudioCatalog.Clip dry, Rac1AudioCatalog.Clip seek, Rac1AudioCatalog.Clip seekLoop,
                        Rac1AudioCatalog.Clip detonate, Rac1AudioCatalog.Clip throwVoice,
                        Rac1AudioCatalog.Clip pickup) {
        public Media {
            icons = List.copyOf(icons);
            sprites = List.copyOf(sprites);
            airPuffFrames = List.copyOf(airPuffFrames);
        }

        public Rac1Texture activeIcon() { return icons.get(ACTIVE_FRAME); }
    }

    private MineGloveArt() {}

    public static Media read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    static Media readVerified(Rac1DiscImage image, String sha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        var container = Rac1LevelData.read(image, header);
        var level = Rac1LevelAssets.load(image, 1);
        var glove = Rac1AssetExtractor.readGadgetAsset(level, GLOVE_CLASS);
        var mine = Rac1AssetExtractor.readAnimatedAsset(level, MINE_CLASS);
        var ammo = Rac1AssetExtractor.readJointlessMoby(level, AMMO_CLASS);
        if (glove.skeleton().jointCount() != 17 || glove.mesh().triangleCount() != 826
                || !Arrays.equals(glove.attachmentChain(0), new int[]{0, 1, 2})
                || glove.animations().length < 2 || mine.animations().length < 3)
            throw new AssetFormatException("Unexpected original Mine Glove geometry");
        var fx = Rac1EffectBankImporter.read(level, sha1);
        var sprites = new ArrayList<Sprite>();
        byte[] span = fx.definitions().storedSpan(16);
        if (!Arrays.equals(span, new byte[]{30, 31, 29}))
            throw new AssetFormatException("Unexpected original Mine Glove smoke roles");
        if (fx.definitions().storedSpan(34)[0] != 34 || fx.definitions().storedSpan(35)[0] != 35)
            throw new AssetFormatException("Unexpected original Mine Glove water roles");
        var puffFrames = sourceFrames(fx.definitions(), 8, 11);
        int spark = Byte.toUnsignedInt(fx.definitions().storedSpan(11)[0]);
        var particleSlots = new LinkedHashSet<>(List.of(spark, 29, 30, 31, 34, 35));
        particleSlots.addAll(puffFrames);
        for (int id : particleSlots)
            sprites.add(new Sprite(new EffectAssetRef(sha1, 1, EffectAssetRef.Bank.PARTICLE, id),
                    fx.particles().decode(id)));
        for (int id : new int[]{17, 18})
            sprites.add(new Sprite(new EffectAssetRef(sha1, 1, EffectAssetRef.Bank.FX, id), fx.fx().decode(id)));
        var bank = new Rac1SoundBank(container.soundBank(image));
        var index = level.coreIndex().bytes();
        var projectile = level.classBlob(level.coreIndex().mobyClass(MINE_CLASS).offset());
        var sounds = new Rac1AudioCatalog.Clip[3];
        for (int slot = 0; slot < sounds.length; slot++) {
            sounds[slot] = clip(bank, Rac1SoundMap.resolve(index, projectile, MINE_CLASS, slot));
            if (sounds[slot].cueId() != 85 + slot || sounds[slot].repeat() != (slot == 1))
                throw new AssetFormatException("Unexpected original class-74 audio");
        }
        var dry = clip(bank, Rac1SoundMap.resolve(index, level.gadgetClass(GLOVE_CLASS), GLOVE_CLASS, 0));
        var hero = level.classBlob(level.coreIndex().mobyClass(0).offset());
        var voice = clip(bank, Rac1SoundMap.resolve(index, hero, 0, 0x1a));
        var pickupClass = level.classBlob(level.coreIndex().mobyClass(213).offset());
        var pickup = clip(bank, Rac1SoundMap.resolve(index, pickupClass, 213, 0));
        if (dry.cueId() != 137 || voice.cueId() != 42 || pickup.cueId() != 149
                || dry.repeat() || voice.repeat() || pickup.repeat())
            throw new AssetFormatException("Unexpected original Mine Glove cast audio");
        return new Media(sha1, glove, mine, ammo, icons(image, tables.bytes()), sprites, puffFrames, spark,
                dry, sounds[0], sounds[1], sounds[2], voice, pickup);
    }

    private static List<Integer> sourceFrames(ParticleFrameLists definitions, int type, int count) throws AssetFormatException {
        byte[] bytes = definitions.bytes();
        int first = word(bytes, 16 + type * 4);
        if (first < word(bytes, 8) || first > bytes.length - count)
            throw new AssetFormatException("Missing original air burst frames");
        // The original type-8 update indexes eleven entries. Other effect definitions
        // can point into that same sequence, so the next pointer is not an end sentinel.
        var frames = new ArrayList<Integer>(count);
        for (int i = 0; i < count; i++) frames.add(Byte.toUnsignedInt(bytes[first + i]));
        return frames;
    }

    private static Rac1AudioCatalog.Clip clip(Rac1SoundBank bank, Rac1SoundMap.Definition def) throws IOException {
        var tone = bank.tone(def.cue());
        var wave = tone.decoded();
        return new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), def.metadata(),
                tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(), tone.cue(),
                wave.loopStart(), wave.loopEnd(), wave.repeat());
    }

    static List<Rac1Texture> icons(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int size = word(header, 0x54 + i * 4);
            if (size < 0 || size > 16 * 1024 * 1024) throw new AssetFormatException("Invalid HUD bank size");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), size);
        }
        var icons = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (icons.size() != 5 || icons.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32))
            throw new AssetFormatException("Unexpected original Mine Glove icon");
        return icons;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int cap) throws Exception {
        int start = word(toc, offset), size = word(toc, offset + 4);
        if (start <= 0 || size <= 0 || size > cap / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, size);
    }
}
