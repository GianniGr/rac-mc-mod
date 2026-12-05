package com.github.giannigr.racmc.games.rac1.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** The two measured Novalis burst programs: pitch bend followed by three delayed tones. */
public final class Rac1LayeredBurst {
    public static final int RATE = 48_000;

    public record Wave(byte[] pcm, int pitchBendPercent) {
        public Wave { pcm = pcm.clone(); }
        @Override public byte[] pcm() { return pcm.clone(); }
    }

    private Rac1LayeredBurst() {}

    public static Wave read(byte[] source, Rac1SoundMap.Definition definition) throws IOException {
        int cueId = definition.cue();
        int[] delays = switch (cueId) {
            case 88 -> new int[]{0, 20, 30};
            case 90 -> new int[]{0, 10, 30};
            default -> throw new IOException("Unverified layered burst cue");
        };
        // Validate the bank first; the one-tone projection below only changes this private copy.
        var original = new Rac1SoundBank(source);
        var header = original.cueHeader(cueId);
        byte[] bytes = source.clone();
        var data = SoundBytes.view(bytes);
        int metadata = data.getInt(8);
        int cue = metadata + data.getInt(metadata + 0x1c) + cueId * 12;
        int offset = header.getInt(8);
        int first = metadata + data.getInt(metadata + 0x20) + offset;
        int count = Short.toUnsignedInt(data.getShort(metadata + 0x18));
        if (header.get(4) != 4 || offset < 0 || offset % 40 != 0 || offset / 40 + 4 > count
                || data.getInt(first) != 27 || data.getInt(first + 4) != 0)
            throw new IOException("Unexpected layered burst program");
        int bend = data.getShort(first + 8);
        if (bend < 0 || bend > 100) throw new IOException("Invalid layered burst pitch bend");
        var tones = new Rac1AudioCatalog.Clip[3];
        for (int i = 0; i < tones.length; i++) {
            int row = first + (i + 1) * 40;
            if (data.getInt(row) != 1 || data.getInt(row + 4) != delays[i])
                throw new IOException("Unexpected layered burst tone");
            data.put(cue + 4, (byte) 1).putInt(cue + 8, offset + (i + 1) * 40);
            var bank = new Rac1SoundBank(bytes);
            var tone = bank.tone(cueId);
            var wave = tone.decoded();
            tones[i] = new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition.metadata(),
                    tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(), tone.cue(),
                    wave.loopStart(), wave.loopEnd(), wave.repeat());
        }
        return new Wave(mix(tones, delays), bend);
    }

    /** Use the shared one-shot player; the mix has already applied near, cue and tone gains. */
    public static Rac1AudioCatalog.OneShot oneShot(byte[] source, Rac1SoundMap.Definition definition) throws IOException {
        var wave = read(source, definition);
        byte[] pcm = wave.pcm();
        var definitionGain = SoundBytes.view(definition.metadata());
        definitionGain.putInt(12, 1024);
        byte[] cueGain = new byte[12], grainGain = new byte[40];
        cueGain[0] = 127;
        grainGain[9] = 127;
        var clip = new Rac1AudioCatalog.Clip(pcm, RATE, definitionGain.array(), cueGain, grainGain,
                SoundBytes.hash(source), SoundBytes.hash(pcm), definition.cue(), -1, pcm.length / 2, false);
        return new Rac1AudioCatalog.OneShot(clip, wave.pitchBendPercent());
    }

    private static byte[] mix(Rac1AudioCatalog.Clip[] tones, int[] delays) throws IOException {
        var mix = new float[RATE * 4];
        int tick = 0, length = 0;
        for (int i = 0; i < tones.length; i++) {
            var tone = tones[i];
            tick += delays[i];
            int start = tick * (RATE / 240);
            var samples = ByteBuffer.wrap(tone.pcm()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int count = (int) Math.ceil(samples.limit() * (double) RATE / tone.rate());
            if (tone.repeat() || start + count > mix.length)
                throw new IOException("Unbounded layered burst tone");
            float gain = tone.gain();
            for (int n = 0; n < count; n++) {
                double index = n * (double) tone.rate() / RATE;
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
}
