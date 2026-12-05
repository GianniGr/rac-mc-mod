package com.github.giannigr.racmc.games.rac1.asset.hoverboard;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/** Rilgar L05, class 439 only. Resolve the local class/texture/sound tables on the verified lease. */
public record HoverboardMedia(@Nullable Rac1AnimatedAsset art, Map<Cue, Clip> clips) {
    public static final int CLASS = 439;
    private static final int LEVEL = 5;

    public enum Cue {
        HUM(159, 425, 22050, 1094, 28, "1366ba684977d693aa0f436c9a8f536e26380ef6cf2c82376c0ca72706b9e8de"),
        PICKUP(160, 426, 16474.17F, 745, -1, "d8b22b1d2f246725a9c3a90b44c166fc210afc69cd2b0927910c73ee7b07effe"),
        BOOST(161, 427, 22050, 773, 56, "77f65b815455bbeeadba62712657d04922172e9fe4a1890d1eeb29d4af08e8cb");

        private final int bankCue;
        private final int grain;
        private final float rate;
        private final int frames;
        private final int loopStart;
        private final String hash;

        Cue(int bankCue, int grain, float rate, int frames, int loopStart, String hash) {
            this.bankCue = bankCue;
            this.grain = grain;
            this.rate = rate;
            this.frames = frames;
            this.loopStart = loopStart;
            this.hash = hash;
        }
    }

    public record Clip(byte[] pcm, float rate, int loopStart, int loopEnd) {
        public boolean loops() { return loopStart >= 0; }
    }

    public HoverboardMedia {
        clips = Map.copyOf(clips);
    }

    public static HoverboardMedia load(Rac1MediaLease lease) throws IOException {
        lease.checkValid();
        try {
            long sector = Rac1DiscTables.read(lease).levelSector(LEVEL);
            if (sector <= 0) throw new IOException("Missing Rilgar level");
            var header = Rac1LevelHeader.read(lease, sector);
            if (header.id() != LEVEL) throw new IOException("Wrong hoverboard source level");
            var level = Rac1LevelAssets.load(lease, LEVEL);
            var entry = level.coreIndex().mobyClass(CLASS);
            if (entry == null || level.coreIndex().blockSize(entry.offset()) != 54_400
                    || entry.textureCount() != 1 || Byte.toUnsignedInt(entry.textureSlots()[0]) != 72) {
                throw new IOException("Unexpected Rilgar hoverboard class span");
            }
            Rac1AnimatedAsset model = readArt(level);
            var clips = new EnumMap<Cue, Clip>(Cue.class);
            try {
                var bank = new Rac1SoundBank(Rac1LevelData.read(lease, header).soundBank(lease));
                var blob = level.classBlob(entry.offset());
                for (Cue cue : Cue.values()) {
                    try {
                        clips.put(cue, readClip(level, blob, bank, cue));
                    } catch (IOException unavailable) {
                        // Keep other independently verified cues.
                    }
                }
            } catch (Exception unavailable) {
                // The board model is independent of audio decoding.
                clips.clear();
            }
            lease.checkValid();
            return new HoverboardMedia(model, clips);
        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IOException("Could not read the verified Rilgar hoverboard", failure);
        }
    }

    private static @Nullable Rac1AnimatedAsset readArt(Rac1LevelAssets level) {
        try {
            var model = Rac1AssetExtractor.readAnimatedAsset(level, CLASS);
            if (model.mesh().vertexCount() == 772 && model.mesh().triangleCount() == 762
                    && model.skeleton().jointCount() == 14 && model.animations().length == 7
                    && model.textures().length == 1) return model;
        } catch (Exception unavailable) {
            // The authored fallback deck has no dependency on original art.
        }
        return null;
    }

    private static Clip readClip(Rac1LevelAssets level, byte[] blob, Rac1SoundBank bank, Cue cue)
            throws IOException {
        var remap = Rac1SoundMap.resolve(level.coreIndex().bytes(), blob, CLASS, cue.ordinal());
        if (remap.cue() != cue.bankCue) throw new IOException("Unverified board cue remap");
        var tone = bank.tone(remap.cue());
        var wave = tone.decoded();
        if (tone.grain() != cue.grain || Math.abs(tone.sampleRate() - cue.rate) > 0.02F
                || wave.frames() != cue.frames || wave.loopStart() != cue.loopStart
                || wave.repeat() != (cue.loopStart >= 0) || !cue.hash.equals(tone.adpcmHash())) {
            throw new IOException("Unverified board cue metadata");
        }
        return new Clip(wave.pcm(), tone.sampleRate(), wave.loopStart(), wave.loopEnd());
    }
}
