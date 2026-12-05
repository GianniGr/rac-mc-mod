package com.github.giannigr.racmc.games.rac1.asset.morph;

import com.github.giannigr.racmc.games.rac1.audio.PsAdpcm;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** Cue 128's two tones straddle KEY_OFF_VOICES after 30 of the native 240 Hz grain ticks. */
final class MorphORayCue {
    private MorphORayCue() {}

    static Rac1AudioCatalog.Clip read(byte[] bank, Rac1SoundBank validated, Rac1SoundMap.Definition definition)
            throws IOException {
        var view = ByteBuffer.wrap(bank).order(ByteOrder.LITTLE_ENDIAN);
        int metadata = view.getInt(8);
        int cueTable = metadata + view.getInt(metadata + 0x1c);
        int grainTable = metadata + view.getInt(metadata + 0x20);
        int grains = Short.toUnsignedInt(view.getShort(metadata + 0x18));
        int startOfSamples = view.getInt(16);
        int sampleSize = view.getInt(20);
        int cue = cueTable + 128 * 12;
        if (definition.cue() != 128 || Short.toUnsignedInt(view.getShort(metadata + 0x16)) <= 128
                || grains <= 385 || bank[cue + 4] != 3 || view.getInt(cue + 8) != 383 * 40) {
            throw new IOException("Unexpected Morph-o-Ray held cue");
        }
        int release = grainTable + 384 * 40;
        if (view.getInt(release) != 41 || view.getInt(release + 4) != 30) {
            throw new IOException("Unexpected Morph-o-Ray held cue key-off");
        }

        byte[] samples = Arrays.copyOfRange(bank, startOfSamples, startOfSamples + sampleSize);
        var intro = tone(bank, view, samples, cue, grainTable, grains, 383);
        var loop = tone(bank, view, samples, cue, grainTable, grains, 385);
        if (intro.decoded().repeat() || intro.decoded().samples() != 17164
                || !loop.decoded().repeat() || loop.decoded().loopStart() != 56 || loop.decoded().loopEnd() != 11900) {
            throw new IOException("Unexpected Morph-o-Ray intro or repeat window");
        }

        // Approximate SPU2 key-off with a short taper before switching to the steady grain.
        // Keep the original delay and repeat bounds (including the second grain's lead-in).
        float rate = loop.sampleRate();
        int introSamples = Math.round(rate * (30f / 240));
        int fade = Math.round(rate * .004f);
        byte[] introPcm = intro.decoded().pcm(), repeatPcm = loop.decoded().pcm();
        var input = ByteBuffer.wrap(introPcm).order(ByteOrder.LITTLE_ENDIAN);
        var output = ByteBuffer.allocate(introSamples * 2 + repeatPcm.length).order(ByteOrder.LITTLE_ENDIAN);
        float ratio = intro.sampleRate() / rate;
        for (int i = 0; i < introSamples; i++) {
            float source = i * ratio;
            int sample = (int) source;
            float a = input.getShort(sample * 2), b = input.getShort((sample + 1) * 2);
            float gain = Math.min(1, (introSamples - 1 - i) / (float) fade);
            output.putShort((short) Math.round((a + (b - a) * (source - sample)) * gain));
        }
        output.put(repeatPcm);
        return new Rac1AudioCatalog.Clip(output.array(), rate, definition.metadata(), loop.rawCue(), loop.rawGrain(),
                validated.digest(), loop.adpcmHash(), definition.cue(),
                introSamples + loop.decoded().loopStart(), introSamples + loop.decoded().loopEnd(), true);
    }

    private static Rac1SoundBank.Tone tone(byte[] bank, ByteBuffer view, byte[] samples, int cue, int grainTable,
                                           int grains, int id) throws IOException {
        int grain = grainTable + id * 40;
        if (view.getInt(grain) != 1 || view.getInt(grain + 4) != 0) {
            throw new IOException("Unexpected Morph-o-Ray tone grain");
        }
        int start = view.getInt(grain + 24);
        int end = samples.length;
        for (int i = 0; i < grains; i++) {
            int other = grainTable + i * 40;
            if (view.getInt(other) == 1) {
                int offset = view.getInt(other + 24);
                if (offset > start && offset < end) end = offset;
            }
        }
        var decoded = PsAdpcm.decode(samples, start, end);
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(samples, start, decoded.frames() * 16);
            return new Rac1SoundBank.Tone(128, id, bank[cue] & 255, bank[grain + 9] & 255, bank[grain + 10],
                    bank[grain + 11] & 255, Short.toUnsignedInt(view.getShort(grain + 22)),
                    Arrays.copyOfRange(bank, cue, cue + 12), Arrays.copyOfRange(bank, grain, grain + 40),
                    HexFormat.of().formatHex(digest.digest()), decoded);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
