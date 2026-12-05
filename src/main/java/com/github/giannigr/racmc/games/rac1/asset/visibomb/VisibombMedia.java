package com.github.giannigr.racmc.games.rac1.asset.visibomb;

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
import java.util.List;

/** Source assets for the base weapon, read in memory under the selected verified disc lease. */
public record VisibombMedia(String disc, Rac1AnimatedAsset weapon, Rac1StaticAsset ammo,
                            Rac1AnimatedAsset missile, Rac1StaticAsset glow, List<Rac1Texture> icons,
                            Rac1Texture staticNoise, Rac1Texture blastParticle,
                            List<Rac1AudioCatalog.Clip> weaponSounds, List<Rac1AudioCatalog.Clip> missileSounds) {
    public static final int ITEM_ID = 13;
    public static final int WEAPON_CLASS = 163;
    public static final int AMMO_CLASS = 222;
    public static final int MISSILE_CLASS = 172;
    public static final int GLOW_CLASS = 179;
    public static final int ICON = 60_013;
    public static final int WEAPON_OFFER_FRAME = 0;
    public static final int AMMO_OFFER_FRAME = 2;
    public static final int ACTIVE_FRAME = 3;
    public static final int LEVEL = 1;
    public static final int STATIC_FX = 0x1e;
    public static final int BLAST_TEXTURE = 0;

    public VisibombMedia {
        icons = List.copyOf(icons);
        weaponSounds = List.copyOf(weaponSounds);
        missileSounds = List.copyOf(missileSounds);
    }

    public static VisibombMedia read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == lease.revision()).findFirst().orElseThrow();
        var result = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return result;
    }

    public static VisibombMedia readVerified(Rac1DiscImage image, String imageSha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var level = Rac1LevelAssets.load(image, LEVEL);
        var header = Rac1LevelHeader.read(image, tables.levelSector(LEVEL));
        var bank = new Rac1SoundBank(Rac1LevelData.read(image, header).soundBank(image));
        var effects = Rac1EffectBankImporter.read(level, imageSha1);
        var missileBlob = level.classBlob(level.coreIndex().mobyClass(MISSILE_CLASS).offset());
        var product = new VisibombMedia(imageSha1, readWeapon(level),
                Rac1AssetExtractor.readJointlessMoby(level, AMMO_CLASS),
                Rac1AssetExtractor.readAnimatedAsset(level, MISSILE_CLASS),
                Rac1AssetExtractor.readJointlessMoby(level, GLOW_CLASS), readIcons(image, tables.bytes()),
                effects.fx().decode(STATIC_FX), effects.particles().decode(BLAST_TEXTURE),
                clips(level, bank, WEAPON_CLASS, level.gadgetClass(WEAPON_CLASS)),
                clips(level, bank, MISSILE_CLASS, missileBlob));
        if (product.missile.mesh().triangleCount() != 320 || product.ammo.mesh().indices().length != 624
                || product.glow.mesh().indices().length != 648
                || !product.weaponSounds.stream().map(Rac1AudioCatalog.Clip::cueId).toList().equals(List.of(97, 98, 99))
                || !product.missileSounds.stream().map(Rac1AudioCatalog.Clip::cueId).toList().equals(List.of(105, 106))
                || !product.missileSounds.getFirst().repeat()
                || product.missileSounds.getFirst().loopStart() != 28
                || product.missileSounds.getFirst().loopEnd() != 21_784) {
            throw new AssetFormatException("Unexpected original Visibomb Novalis profile");
        }
        return product;
    }

    public static Rac1AnimatedAsset readWeapon(Rac1LevelAssets level) throws AssetFormatException {
        var weapon = Rac1AssetExtractor.readGadgetAsset(level, WEAPON_CLASS);
        if (level.level() != LEVEL || weapon.mesh().triangleCount() != 1596 || weapon.animations().length != 4) {
            throw new AssetFormatException("Unexpected original Visibomb class-163 model");
        }
        return weapon;
    }

    /** Sequence 0 fires class sound 1 at key16 32 and sound 2 at key16 128. */
    public int drawCueTick(int slot) {
        int key = switch (slot) {
            case 1 -> 32;
            case 2 -> 128;
            default -> throw new IllegalArgumentException("Invalid Visibomb draw cue slot");
        };
        var timing = weapon.animations()[0].sourceTiming();
        int[] keys = timing.headerTimes16();
        float[] time = timing.sourceSeconds();
        for (int i = 1; i < keys.length; i++) {
            if (keys[i] >= key && keys[i] > keys[i - 1]) {
                float fraction = (key - keys[i - 1]) / (float) (keys[i] - keys[i - 1]);
                return (int) Math.ceil(20 * (time[i - 1] + fraction * (time[i] - time[i - 1])) - .0001F);
            }
        }
        return -1;
    }

    private static List<Rac1AudioCatalog.Clip> clips(Rac1LevelAssets level, Rac1SoundBank bank, int classId,
                                                    byte[] blob) throws Exception {
        byte[] index = level.coreIndex().bytes();
        var clips = new ArrayList<Rac1AudioCatalog.Clip>();
        String bankHash = bank.digest();
        for (int slot = 0; slot < (blob[13] & 255); slot++) {
            var definition = Rac1SoundMap.resolve(index, blob, classId, slot);
            var tone = bank.tone(definition.cue());
            var wave = tone.decoded();
            clips.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), wave.repeat()));
        }
        return clips;
    }

    private static List<Rac1Texture> readIcons(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int expected = Rac1HudBankDecoder.word(header, 0x54 + i * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), expected);
        }
        var icons = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (icons.size() != 4 || icons.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32)) {
            throw new AssetFormatException("Invalid Visibomb HUD emblem series: "
                    + icons.stream().map(frame -> frame.width() + "x" + frame.height()).toList());
        }
        return icons;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int at, int limit)
            throws AssetFormatException, IOException {
        int start = Rac1HudBankDecoder.word(toc, at);
        int count = Rac1HudBankDecoder.word(toc, at + 4);
        if (start <= 0 || count <= 0 || count > limit / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, count);
    }
}
