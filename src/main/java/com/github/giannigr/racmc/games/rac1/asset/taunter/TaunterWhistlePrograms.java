package com.github.giannigr.racmc.games.rac1.asset.taunter;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.audio.PsAdpcm;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

/** Bounded host render of the three admitted multi-grain whistle cues. */
final class TaunterWhistlePrograms {
    private static final int BANK_TICKS = 240;
    private static final int RATE = 24_000;
    private static final int RELEASE = RATE / 12;

    private record Wave(PsAdpcm.Decoded decoded, java.nio.ShortBuffer pcm, float rate, String hash, byte[] tone) {}

    private TaunterWhistlePrograms() {}

    static Rac1AudioCatalog.Clip read(byte[] bank, String hash, Rac1SoundMap.Definition def) throws Exception {
        int id = def.cue();
        if (id < 111 || id > 113) throw new AssetFormatException("Unknown Taunter program");
        // The shared sound-bank constructor has already validated these complete table ranges.
        var view = ByteBuffer.wrap(bank).order(ByteOrder.LITTLE_ENDIAN);
        int data = view.getInt(8);
        int sounds = Short.toUnsignedInt(view.getShort(data + 0x16));
        int grains = Short.toUnsignedInt(view.getShort(data + 0x18));
        int grainBase = data + view.getInt(data + 0x20);
        int samples = view.getInt(16), sampleSize = view.getInt(20);
        if (id >= sounds) throw new AssetFormatException("Missing Taunter program");
        int cue = data + view.getInt(data + 0x1c) + id * 12;
        int start = view.getInt(cue + 8);
        if (start < 0 || start % 40 != 0 || start / 40 > grains - 6 || bank[cue + 4] != 6) {
            throw new AssetFormatException("Unexpected Taunter sound program extent");
        }
        int program = grainBase + start;
        boolean retrigger = id == 112;
        int[] opcodes = retrigger ? new int[]{27, 1, 26, 41, 1, 24} : new int[]{27, 4, 1, 26, 41, 24};
        int randomDelay = retrigger ? 2 : 3;
        for (int i = 0; i < opcodes.length; i++) {
            int scheduledDelay = i == randomDelay ? (retrigger ? 160 : 120)
                    : i == 5 ? (retrigger ? 180 : id == 111 ? 100 : 80) : 0;
            int grain = program + i * 40;
            if (view.getInt(grain) != opcodes[i] || view.getInt(grain + 4) != scheduledDelay) {
                throw new AssetFormatException("Unexpected Taunter grain sequence");
            }
        }
        int randomMax = view.getInt(program + randomDelay * 40 + 8);
        if (randomMax != (retrigger ? 80 : 120) || view.getShort(program + 8) != 100) {
            throw new AssetFormatException("Unexpected Taunter variation settings");
        }
        int tone = program + (retrigger ? 40 : 80);
        var rawCue = Arrays.copyOfRange(bank, cue, cue + 12);
        var first = decodeWave(bank, view, grainBase, grains, samples, sampleSize, tone, rawCue, id);
        var second = retrigger
                ? decodeWave(bank, view, grainBase, grains, samples, sampleSize, program + 4 * 40, rawCue, id) : null;
        int keyOff = view.getInt(program + randomDelay * 40 + 4) + randomMax / 2;
        int stop = keyOff + view.getInt(program + 5 * 40 + 4);
        double depth = 0, lfoHz = 0;
        if (!retrigger) {
            int lfo = program + 40 + 8;
            if (view.getInt(lfo) != 0x01000300 || view.getShort(lfo + 6) != 204) {
                throw new AssetFormatException("Unexpected Taunter pitch LFO");
            }
            depth = 6096 * (view.getShort(lfo + 6) & 65535) / 1024.0 / 128.0;
            lfoHz = BANK_TICKS * Integer.toUnsignedLong(view.getInt(lfo + 12)) / (2048.0 * 65536.0);
        }
        var pcm = render(first, second, keyOff, stop, depth, lfoHz);
        return new Rac1AudioCatalog.Clip(pcm, RATE, def.metadata(), rawCue, first.tone(), hash, first.hash(),
                id, -1, pcm.length / 2, false);
    }

    private static Wave decodeWave(byte[] bank, ByteBuffer view, int grainBase, int grains,
                                   int samples, int sampleSize, int tone, byte[] rawCue, int id) throws Exception {
        int sample = view.getInt(tone + 24);
        if (sample < 0 || sample % 16 != 0 || sample >= sampleSize) {
            throw new AssetFormatException("Unexpected Taunter tone sample");
        }
        int next = sampleSize;
        for (int i = 0; i < grains; i++) {
            int grain = grainBase + i * 40;
            if (view.getInt(grain) == 1) {
                int offset = view.getInt(grain + 24);
                if (offset > sample) next = Math.min(next, offset);
            }
        }
        int limit = Math.min(next, sample + 64 * 1024);
        var adpcmBytes = Arrays.copyOfRange(bank, samples + sample, samples + limit);
        var wave = PsAdpcm.decode(adpcmBytes, 0, adpcmBytes.length);
        var rawTone = Arrays.copyOfRange(bank, tone, tone + 40);
        String adpcm = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Arrays.copyOf(adpcmBytes, wave.frames() * 16)));
        float rate = new Rac1SoundBank.Tone(id, (tone - grainBase) / 40, rawCue[0] & 255, rawTone[9] & 255,
                rawTone[10], rawTone[11] & 255, Short.toUnsignedInt(view.getShort(tone + 22)),
                rawCue, rawTone, adpcm, wave).sampleRate();

        return new Wave(wave, ByteBuffer.wrap(wave.pcm()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(),
                rate, adpcm, rawTone);
    }

    private static byte[] render(Wave first, Wave second, int keyOff, int stop, double depth, double lfoHz) {
        int split = keyOff * RATE / BANK_TICKS, end = stop * RATE / BANK_TICKS;
        var output = ByteBuffer.allocate(end * 2).order(ByteOrder.LITTLE_ENDIAN);
        double phase = 0, restart = 0;
        for (int i = 0; i < end; i++) {
            // Host envelope with a bounded release; original SPU2 envelopes and reverb are not simulated.
            double gate = Math.clamp((RELEASE - (i - split)) / (double) RELEASE, 0, 1);
            double value = waveform(first, phase) * gate;
            phase += first.rate() / RATE * Math.pow(2, depth * Math.cos(2 * Math.PI * lfoHz * i / RATE) / 12);
            if (second != null && i >= split) {
                value += waveform(second, restart) * Math.clamp((end - i) / (double) RELEASE, 0, 1);
                restart += second.rate() / RATE;
            }
            output.putShort((short) Math.clamp(Math.round(value), Short.MIN_VALUE, Short.MAX_VALUE));
        }
        return output.array();
    }

    private static short waveform(Wave voice, double position) {
        var wave = voice.decoded();
        int sample = (int) position;
        if (sample >= wave.loopEnd()) {
            if (!wave.repeat()) return 0;
            // In the absence of an explicit loop-start flag, loop back to the keyed sample start.
            int loop = Math.max(0, wave.loopStart());
            sample = loop + (sample - loop) % (wave.loopEnd() - loop);
        }
        return voice.pcm().get(sample);
    }
}
