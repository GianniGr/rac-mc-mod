package com.github.giannigr.racmc.games.rac1.asset.ryno;

import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.audio.PsAdpcm;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** Exactly the two draw, single launch, and three layered impact tones of classes 454/457. */
public record RynoAudio(Rac1AudioCatalog.Clip drawFirst, Rac1AudioCatalog.Clip drawSecond,
                        Rac1AudioCatalog.Clip launch, List<Layer> impact) {
    public record Layer(Rac1AudioCatalog.Clip clip, int delay240, int bendDown, int bendUp) {
        public float pitch(double signedBend) {
            return (float) Math.pow(2, signedBend * (signedBend < 0 ? bendDown : bendUp) / 12d);
        }
    }

    public RynoAudio { impact = List.copyOf(impact); }

    static RynoAudio read(Rac1LevelAssets level, byte[] bytes) throws Exception {
        var index = level.coreIndex().bytes();
        var launcher = level.gadgetClass(RynoArt.LAUNCHER_CLASS);
        var missile = level.classBlob(level.coreIndex().mobyClass(RynoArt.MISSILE_CLASS).offset());
        var bank = new Rac1SoundBank(bytes);
        String hash = bank.digest();
        var impact = definition(index, missile, RynoArt.MISSILE_CLASS, 0, 159);
        return new RynoAudio(
                one(bank, hash, definition(index, launcher, RynoArt.LAUNCHER_CLASS, 0, 157)),
                one(bank, hash, definition(index, launcher, RynoArt.LAUNCHER_CLASS, 1, 158)),
                one(bank, hash, definition(index, missile, RynoArt.MISSILE_CLASS, 1, 160)),
                impact(bytes, hash, impact));
    }

    private static Rac1SoundMap.Definition definition(byte[] index, byte[] blob, int id, int slot, int cue)
            throws IOException {
        var entry = Rac1SoundMap.resolve(index, blob, id, slot);
        if (entry.cue() != cue) throw new IOException("Unexpected R.Y.N.O. sound role");
        return entry;
    }

    private static Rac1AudioCatalog.Clip one(Rac1SoundBank bank, String hash, Rac1SoundMap.Definition entry)
            throws IOException {
        return clip(bank.tone(entry.cue()), hash, entry);
    }

    private static Rac1AudioCatalog.Clip clip(Rac1SoundBank.Tone tone, String hash, Rac1SoundMap.Definition entry)
            throws IOException {
        var wave = tone.decoded();
        if (wave.repeat()) throw new IOException("Unexpected looping R.Y.N.O. tone");
        return new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), entry.metadata(), tone.rawCue(),
                tone.rawGrain(), hash, tone.adpcmHash(), tone.cue(), wave.loopStart(), wave.loopEnd(), false);
    }

    private static List<Layer> impact(byte[] bytes, String hash, Rac1SoundMap.Definition def) throws IOException {
        // The conventional bank reader has already bounds-checked both tables and the sample region.
        var b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int base = b.getInt(8), samples = b.getInt(16), sampleSize = b.getInt(20);
        int cues = Short.toUnsignedInt(b.getShort(base + 22)), grains = Short.toUnsignedInt(b.getShort(base + 24));
        int table = base + b.getInt(base + 32), cue = base + b.getInt(base + 28) + def.cue() * 12;
        int first = 433, program = table + first * 40;
        if (def.cue() >= cues || first + 4 > grains || b.getInt(cue + 8) != first * 40
                || b.get(cue + 4) != 4 || b.getInt(program) != 27 || b.getInt(program + 4) != 0
                || b.get(program + 8) != 100) {
            throw new IOException("Unexpected R.Y.N.O. impact program");
        }
        byte[] rawCue = Arrays.copyOfRange(bytes, cue, cue + 12);
        byte[] waves = Arrays.copyOfRange(bytes, samples, samples + sampleSize);
        int[] delays = {0, 20, 30};
        int at = 0;
        List<Layer> layers = new ArrayList<>(3);
        for (int i = 0; i < delays.length; i++) {
            int grain = first + i + 1, row = table + grain * 40;
            if (b.getInt(row) != 1 || b.getInt(row + 4) != delays[i]) {
                throw new IOException("Unexpected R.Y.N.O. impact grain");
            }
            at += delays[i];
            int start = b.getInt(row + 24), end = sampleSize;
            for (int g = 0; g < grains; g++) {
                int candidate = table + g * 40;
                int offset = b.getInt(candidate + 24);
                if (b.getInt(candidate) == 1 && offset > start && offset < end) end = offset;
            }
            var wave = PsAdpcm.decode(waves, start, end);
            var tone = new Rac1SoundBank.Tone(def.cue(), grain, Byte.toUnsignedInt(b.get(cue)),
                    Byte.toUnsignedInt(b.get(row + 9)), b.get(row + 10), Byte.toUnsignedInt(b.get(row + 11)),
                    Short.toUnsignedInt(b.getShort(row + 22)), rawCue, Arrays.copyOfRange(bytes, row, row + 40),
                    waveHash(waves, start, wave.frames() * 16), wave);
            layers.add(new Layer(clip(tone, hash, def), at, b.get(row + 16), b.get(row + 17)));
        }
        return layers;
    }

    private static String waveHash(byte[] waves, int start, int length) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(waves, start, length);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException("SHA-256 unavailable", ex);
        }
    }
}
