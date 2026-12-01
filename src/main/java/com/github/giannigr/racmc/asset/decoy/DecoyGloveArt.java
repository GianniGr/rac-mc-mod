package com.github.giannigr.racmc.asset.decoy;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.asset.Rac1StaticAsset;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.asset.hud.Rac1HudBankDecoder;
import com.github.giannigr.racmc.disc.Rac1DiscTables;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.disc.Rac1LevelData;
import com.github.giannigr.racmc.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.iso.Rac1DiscImage;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.sound.Rac1AudioCatalog;
import com.github.giannigr.racmc.sound.Rac1SoundBank;
import com.github.giannigr.racmc.sound.Rac1SoundMap;
import com.github.giannigr.racmc.wad.WadDecoder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
        var data = ByteBuffer.wrap(bankBytes).order(ByteOrder.LITTLE_ENDIAN);
        int meta = data.getInt(8);
        int cueId = definition.cue();
        int cue = meta + data.getInt(meta + 0x1c) + cueId * 12;
        int originalOffset = data.getInt(cue + 8);
        int first = meta + data.getInt(meta + 0x20) + originalOffset;
        int grains = Short.toUnsignedInt(data.getShort(meta + 0x18));
        if (cueId != 90 || data.get(cue + 4) != 4 || originalOffset < 0 || originalOffset % 40 != 0
                || originalOffset / 40 + 4 > grains || data.getInt(first) != 27 || data.getInt(first + 4) != 0)
            throw new AssetFormatException("Unexpected original decoy burst cue");
        int bend = data.getShort(first + 8);
        if (bend < 0 || bend > 100) throw new AssetFormatException("Invalid decoy burst pitch range");
        var tones = new Rac1AudioCatalog.Clip[3];
        int[] delays = {0, 10, 30};
        for (int i = 1; i <= 3; i++) {
            int row = first + i * 40;
            if (data.getInt(row) != 1 || data.getInt(row + 4) != delays[i - 1])
                throw new AssetFormatException("Unexpected original decoy burst grain");
            // Present the selected grain as a single tone to the existing checked decoder.
            // This changes only the throwaway in-memory copy, never the verified disc.
            data.put(cue + 4, (byte) 1).putInt(cue + 8, originalOffset + i * 40);
            try {
                var bank = new Rac1SoundBank(bankBytes);
                tones[i - 1] = makeClip(bank, definition, bank.tone(cueId));
            } finally {
                data.put(cue + 4, (byte) 4).putInt(cue + 8, originalOffset);
            }
        }
        return new Burst(mix(tones, delays), bend);
    }

    private static byte[] mix(Rac1AudioCatalog.Clip[] tones, int[] delays) throws AssetFormatException {
        final int rate = 48_000;
        int tick = 0;
        var mix = new float[rate * 4];
        int length = 0;
        for (int i = 0; i < tones.length; i++) {
            var tone = tones[i];
            tick += delays[i];
            int start = tick * (rate / 240);
            var samples = ByteBuffer.wrap(tone.pcm()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int count = (int) Math.ceil(samples.limit() * (double) rate / tone.rate());
            if (tone.repeat() || start + count > mix.length)
                throw new AssetFormatException("Unbounded decoy burst tone");
            float gain = tone.gain();
            for (int n = 0; n < count; n++) {
                double index = n * (double) tone.rate() / rate;
                int left = Math.min((int) index, samples.limit() - 1);
                int right = Math.min(left + 1, samples.limit() - 1);
                double sample = samples.get(left) + (samples.get(right) - samples.get(left)) * (index - left);
                mix[start + n] += (float) sample * gain;
            }
            length = Math.max(length, start + count);
        }
        var pcm = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < length; i++) pcm.putShort((short) Math.clamp(Math.round(mix[i]), -32768, 32767));
        return pcm.array();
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
