package com.github.giannigr.racmc.games.rac1.asset.walloper;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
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

/** Original Walloper products, decoded in memory from the local verified Novalis profile. */
public final class WalloperArt {
    public static final int ITEM = 18;
    public static final int HELD_CLASS = 180;
    public static final int ICON = 60018;
    public static final int RETAIL_STOCK_LEVEL = 9;
    public static final int WEAPON_PRICE = 7_500;
    public static final int PERSUADER_PRICE = 5_000;
    public static final int ARC_CORE = 14;
    public static final int ARC_GLOW = 16;
    public static final int FIST_GLOW = 8;

    public record Media(String imageSha1, Rac1AnimatedAsset held, List<Rac1Texture> icons,
                        Rac1Texture core, Rac1Texture glow, Rac1Texture fist, EffectAssetRef sparkleRef,
                        Rac1Texture sparkle, List<Rac1AudioCatalog.Clip> sounds) {
        public Media {
            icons = List.copyOf(icons);
            sounds = List.copyOf(sounds);
        }

        /** Walloper has two opaque tiles and no equipped ammo-HUD emblem. */
        public Rac1Texture itemIcon() { return icons.getFirst(); }
        public Rac1Texture offerIcon() { return icons.getFirst(); }
    }

    private WalloperArt() {}

    public static Media read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    static Media readVerified(Rac1DiscImage image, String imageSha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        var container = Rac1LevelData.read(image, header);
        var level = Rac1LevelAssets.load(image, 1);
        var held = held(level);
        var banks = Rac1EffectBankImporter.read(level, imageSha1);
        var effects = banks.fx();
        int sparkle = Byte.toUnsignedInt(banks.definitions().storedSpan(53)[0]);
        var bank = new Rac1SoundBank(container.soundBank(image));
        return new Media(imageSha1, held, icons(image, tables.bytes()), effects.decode(ARC_CORE),
                effects.decode(ARC_GLOW), effects.decode(FIST_GLOW),
                new EffectAssetRef(imageSha1, 1, EffectAssetRef.Bank.PARTICLE, sparkle),
                banks.particles().decode(sparkle), sounds(level, bank));
    }

    /** Also used by the shop's asset worker, which already owns the decoded level. */
    public static Rac1AnimatedAsset held(Rac1LevelAssets level) throws AssetFormatException {
        var held = Rac1AssetExtractor.readGadgetAsset(level, HELD_CLASS);
        if (held.mesh().triangleCount() != 902 || held.skeleton().jointCount() != 5
                || held.animations().length != 4 || held.textures().length != 1
                || held.animations()[3].sourceTiming().headerTimes16().length != 35) {
            throw new AssetFormatException("Unexpected original Walloper rig");
        }
        return held;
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
        if (frames.size() != 2 || frames.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32)) {
            throw new AssetFormatException("Unexpected original Walloper icon");
        }
        return frames;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int max)
            throws AssetFormatException, IOException {
        int start = Rac1HudBankDecoder.word(toc, offset), size = Rac1HudBankDecoder.word(toc, offset + 4);
        if (start <= 0 || size <= 0 || size > max / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, size);
    }

    private static List<Rac1AudioCatalog.Clip> sounds(Rac1LevelAssets level, Rac1SoundBank bank) throws Exception {
        byte[] index = level.coreIndex().bytes(), blob = level.gadgetClass(HELD_CLASS);
        if ((blob[13] & 255) != 3) throw new AssetFormatException("Unexpected original Walloper sound count");
        var clips = new ArrayList<Rac1AudioCatalog.Clip>(3);
        String bankHash = bank.digest();
        for (int slot = 0; slot < 3; slot++) {
            var definition = Rac1SoundMap.resolve(index, blob, HELD_CLASS, slot);
            var tone = bank.tone(definition.cue());
            var wave = tone.decoded();
            if (definition.cue() != 125 + slot || wave.repeat()) {
                throw new AssetFormatException("Unexpected original Walloper cue");
            }
            clips.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), wave.repeat()));
        }
        return clips;
    }
}
