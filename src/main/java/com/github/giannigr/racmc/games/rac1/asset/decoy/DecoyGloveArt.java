package com.github.giannigr.racmc.games.rac1.asset.decoy;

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
import com.github.giannigr.racmc.games.rac1.audio.Rac1LayeredBurst;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.io.IOException;
import java.util.List;

/** Original Novalis reference data; no writes to the selected media or to a persistent cache. */
public final class DecoyGloveArt {
    public static final int ITEM_ID = 25;
    public static final int GLOVE_CLASS = 562;
    public static final int DECOY_CLASS = 203;
    public static final int AMMO_CLASS = 1449;
    public static final int ICON = 60025;
    public static final int ACTIVE_ICON = 3;
    public static final int POP_DEFINITION = 5;
    public static final int RETICLE_INNER = 0x11;
    public static final int RETICLE_OUTER = 0x12;

    public record Media(String imageSha1, Rac1AnimatedAsset glove, Rac1AnimatedAsset decoy, Rac1StaticAsset ammo,
                        List<Rac1Texture> icons, Rac1Texture puff, int puffSlot, Rac1StaticAsset flash,
                        Rac1Texture reticleInner, Rac1Texture reticleOuter,
                        Rac1AudioCatalog.Clip dry, Rac1AudioCatalog.Clip release,
                        Rac1AudioCatalog.Clip bounceOrHit, Burst burst) {
        public Media { icons = List.copyOf(icons); }
    }

    public record Burst(byte[] pcm, int pitchBendPercent) {
        public Burst { pcm = pcm.clone(); }
        @Override public byte[] pcm() { return pcm.clone(); }
    }

    private DecoyGloveArt() {}

    public static Rac1AnimatedAsset glove(Rac1LevelAssets level) throws AssetFormatException {
        var glove = Rac1AssetExtractor.readGadgetAsset(level, GLOVE_CLASS);
        if (glove.mesh().triangleCount() != 1418 || glove.animations().length != 3
                || glove.attachmentChain(0).length == 0) throw new AssetFormatException("Unexpected original Decoy Glove mesh");
        return glove;
    }

    public static Media read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(row -> row.revision() == lease.revision()).findFirst().orElseThrow();
        var media = readVerified(lease, profile.imageSha1());
        lease.checkValid();
        return media;
    }

    static Media readVerified(Rac1DiscImage image, String imageSha1) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        var container = Rac1LevelData.read(image, header);
        var level = Rac1LevelAssets.load(image, 1);
        var decoy = Rac1AssetExtractor.readAnimatedAsset(level, DECOY_CLASS);
        var ammo = Rac1AssetExtractor.readJointlessMoby(level, AMMO_CLASS);
        if (decoy.mesh().triangleCount() != 879 || decoy.animations().length != 3 || ammo.mesh().triangleCount() != 300)
            throw new AssetFormatException("Unexpected original Decoy Glove deployment or ammo mesh");
        var effects = Rac1EffectBankImporter.read(level, imageSha1);
        int puffSlot = Byte.toUnsignedInt(effects.definitions().storedSpan(POP_DEFINITION)[0]);
        byte[] bankBytes = container.soundBank(image);
        var bank = new Rac1SoundBank(bankBytes);
        byte[] index = level.coreIndex().bytes();
        byte[] decoyBlob = level.classBlob(level.coreIndex().mobyClass(DECOY_CLASS).offset());
        byte[] heroBlob = level.classBlob(level.coreIndex().mobyClass(0).offset());
        return new Media(imageSha1, glove(level), decoy, ammo, icons(image, tables.bytes()), effects.particles().decode(puffSlot),
                puffSlot, Rac1AssetExtractor.readJointlessMoby(level, 112),
                effects.fx().decode(RETICLE_INNER), effects.fx().decode(RETICLE_OUTER),
                clip(bank, index, level.gadgetClass(GLOVE_CLASS), GLOVE_CLASS, 0),
                clip(bank, index, heroBlob, 0, 0x1a),
                clip(bank, index, decoyBlob, DECOY_CLASS, 0),
                burst(bankBytes, index, decoyBlob));
    }

    private static Burst burst(byte[] bankBytes, byte[] index, byte[] blob) throws Exception {
        var definition = Rac1SoundMap.resolve(index, blob, DECOY_CLASS, 2);
        if (definition.cue() != 90)
            throw new AssetFormatException("Unexpected original decoy burst cue");
        var wave = Rac1LayeredBurst.read(bankBytes, definition);
        return new Burst(wave.pcm(), wave.pitchBendPercent());
    }

    private static Rac1AudioCatalog.Clip clip(Rac1SoundBank bank, byte[] index, byte[] blob, int classId, int slot)
            throws Exception {
        var definition = Rac1SoundMap.resolve(index, blob, classId, slot);
        return makeClip(bank, definition, bank.tone(definition.cue()));
    }

    private static Rac1AudioCatalog.Clip makeClip(Rac1SoundBank bank, Rac1SoundMap.Definition definition,
                                                   Rac1SoundBank.Tone tone) throws IOException {
        var wave = tone.decoded();
        return new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(), tone.cue(),
                wave.loopStart(), wave.loopEnd(), wave.repeat());
    }

    private static List<Rac1Texture> icons(Rac1DiscImage image, byte[] toc) throws Exception {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int expected = Rac1HudBankDecoder.word(header, 0x54 + i * 4);
            if (expected < 0 || expected > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), expected);
        }
        var icons = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (icons.size() != 5 || icons.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32))
            throw new AssetFormatException("Unexpected original Decoy Glove icons");
        return icons;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int offset, int max)
            throws AssetFormatException, IOException {
        int start = Rac1HudBankDecoder.word(toc, offset), size = Rac1HudBankDecoder.word(toc, offset + 4);
        if (start <= 0 || size <= 0 || size > max / 2048) throw new AssetFormatException("Invalid HUD source range");
        return image.readSectors(start, size);
    }
}
