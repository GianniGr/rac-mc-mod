package com.github.giannigr.racmc.games.rac1.asset.suckcannon;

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
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder.word;

/** Source geometry and presentation decoded only inside a verified local-media lease. */
public record SuckCannonMedia(String sha1, Rac1AnimatedAsset held, Rac1Texture emblem, Rac1Texture vortex,
                              Sprite smoke, Sprite trail, List<Rac1AudioCatalog.Clip> clips) {
    public static final int ITEM = 9, HELD_CLASS = 849, ICON = 60009, LEVEL = 1;
    public static final int VORTEX_FX = 0x15;
    public static final int SMOKE_TYPE = 23, TRAIL_TYPE = 18;
    private static final int[] LOOP_ENDS = {4424, 9660, 12208, 25256, 5880, 16184};

    public record Sprite(int id, Rac1Texture texture) {}

    public SuckCannonMedia { clips = List.copyOf(clips); }

    public static SuckCannonMedia load(Rac1DiscImage image, String imageSha1) throws Exception {
        var index = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, index.levelSector(LEVEL));
        var level = Rac1LevelAssets.load(image, LEVEL);
        var held = Rac1AssetExtractor.readGadgetAsset(level, HELD_CLASS);
        if (held.skeleton().jointCount() != 20 || held.animations().length != 7
                || held.mesh().positions().length != 1593 * 3 || held.mesh().triangleCount() != 1755
                || held.textures().length != 1 || held.textures()[0].width() != 128
                || held.textures()[0].height() != 128
                || !Arrays.equals(held.attachmentChain(0), new int[]{0, 1, 2, 3, 5, 6, 7})) {
            throw new AssetFormatException("Unexpected original Suck Cannon held model");
        }
        var banks = Rac1EffectBankImporter.read(level, imageSha1);
        int smoke = Byte.toUnsignedInt(banks.definitions().storedSpan(SMOKE_TYPE)[0]);
        int trail = Byte.toUnsignedInt(banks.definitions().storedSpan(TRAIL_TYPE)[0]);
        return new SuckCannonMedia(imageSha1, held, iconFrames(image, index.bytes()).getFirst(),
                banks.fx().decode(VORTEX_FX), new Sprite(smoke, banks.particles().decode(smoke)),
                new Sprite(trail, banks.particles().decode(trail)),
                clips(level, new Rac1SoundBank(Rac1LevelData.read(image, header).soundBank(image))));
    }

    static List<Rac1Texture> iconFrames(Rac1DiscImage image, byte[] toc)
            throws AssetFormatException, IOException, WadFormatException {
        byte[] header = sectors(image, toc, 0x14f8, 64 * 1024);
        byte[][] banks = new byte[5][];
        for (int i = 0; i < banks.length; i++) {
            int length = word(header, 0x54 + i * 4);
            if (length < 0 || length > 16 * 1024 * 1024) throw new AssetFormatException("Oversized HUD bank");
            banks[i] = WadDecoder.decode(sectors(image, toc, 0x1500 + i * 8, 4 * 1024 * 1024), length);
        }
        var frames = new Rac1HudBankDecoder(header, banks).decode(ICON);
        if (frames.isEmpty() || frames.stream().anyMatch(frame -> frame.width() != 32 || frame.height() != 32)) {
            throw new AssetFormatException("Missing original Suck Cannon icon");
        }
        return frames;
    }

    private static byte[] sectors(Rac1DiscImage image, byte[] toc, int at, int limit)
            throws AssetFormatException, IOException {
        int start = word(toc, at), count = word(toc, at + 4);
        if (start <= 0 || count <= 0 || count > limit / 2048) throw new AssetFormatException("Invalid HUD range");
        return image.readSectors(start, count);
    }

    private static List<Rac1AudioCatalog.Clip> clips(Rac1LevelAssets level, Rac1SoundBank bank) throws Exception {
        byte[] classData = level.gadgetClass(HELD_CLASS);
        byte[] index = level.coreIndex().bytes();
        String hash = bank.digest();
        var clips = new ArrayList<Rac1AudioCatalog.Clip>(LOOP_ENDS.length);
        for (int slot = 0; slot < LOOP_ENDS.length; slot++) {
            var map = Rac1SoundMap.resolve(index, classData, HELD_CLASS, slot);
            var tone = bank.tone(map.cue());
            var wave = tone.decoded();
            if (tone.cue() != 247 + slot || tone.grain() != 533 + slot
                    || wave.repeat() != (slot == 2) || wave.loopStart() != (slot == 2 ? 84 : -1)
                    || wave.loopEnd() != LOOP_ENDS[slot]) {
                throw new AssetFormatException("Unexpected original Suck Cannon cue " + slot);
            }
            clips.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), map.metadata(),
                    tone.rawCue(), tone.rawGrain(), hash, tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), wave.repeat()));
        }
        return clips;
    }
}
