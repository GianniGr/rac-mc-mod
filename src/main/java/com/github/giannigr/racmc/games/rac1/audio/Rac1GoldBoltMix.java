package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.audio.Rac1GoldBoltCue.Tone;
import com.github.giannigr.racmc.games.rac1.audio.Rac1GoldBoltCue.Wave;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Finite dry render of the guarded Gold Bolt recipe. No general grain interpretation. */
final class Rac1GoldBoltMix {
    private static final int SAMPLES_PER_GRAIN_TICK = Rac1GoldBoltCue.RATE / 240;
    private static final int MAX_SAMPLES = Rac1GoldBoltCue.WINDOW_TICKS * (Rac1GoldBoltCue.RATE / 20);
    private static final int MAX_VOICES = 12;
    private static final double HEADROOM = 0.35;

    sealed interface Event permits Start, Bend {
        int tick();
    }

    // slot == -1 identifies the Gold program; each character slot has its own pitch.
    record Start(int tick, int slot, Tone tone, int bend, int classGain, int cueVolume) implements Event {}
    record Bend(int tick, int value) implements Event {}
    record Result(byte[] pcm, int maxVoices) {}

    private Rac1GoldBoltMix() {}

    static List<Event> schedule(long seed) {
        var rng = new Random(seed);
        var events = new ArrayList<Event>(85);
        var tones = Rac1GoldBoltCue.OPENING_TONES;
        events.add(opening(0, tones.get(0), 0));
        for (var hero : Rac1GoldBoltCue.HERO) {
            int bend = hero.bendMin() == hero.bendMax() ? hero.bendMin() : rng.nextInt(hero.bendMin(), hero.bendMax());
            if (hero.slot() == 63) bend = randomBend(rng, 100);
            events.add(new Start(hero.tick(), hero.slot(), hero.tone(), bend, hero.gain(), hero.cueVolume()));
        }

        int tick = 560;
        for (int i = 0; i < 24; i++, tick += 20) {
            int bend = randomBend(rng, 70);
            events.add(new Bend(tick, bend));
            events.add(opening(tick, tones.get(1), bend));
        }
        // The last B iteration still waits at its conditional check. The next three
        // rerolls execute at the preceding C start, before waiting for their own tone.
        int bend = randomBend(rng, 70);
        events.add(new Bend(tick, bend));
        for (int i = 2; i < 6; i++) {
            events.add(opening(tick, tones.get(i), bend));
            if (i < 5) {
                bend = randomBend(rng, 70);
                events.add(new Bend(tick, bend));
                tick += 35;
            }
        }

        tick += 20;
        bend = -127 * 32768 / 128;
        events.add(new Bend(tick, bend));
        for (int i = 0; i < 10; i++) {
            tick += 15;
            events.add(opening(tick, tones.get(6), bend));
            bend = Math.clamp(bend + 32767 * 25 / 127, -32768, 32767);
            events.add(new Bend(tick, bend));
        }
        events.add(opening(tick, tones.get(7), bend));
        events.sort(Comparator.comparingInt(Event::tick));
        return events;
    }

    private static Start opening(int tick, Tone tone, int bend) {
        return new Start(tick, -1, tone, bend, Rac1GoldBoltCue.OPENING_GAIN, 127);
    }

    private static int randomBend(Random rng, int percent) {
        return percent * (65535 * rng.nextInt(32767) / 32767 - 32768) / 100;
    }

    static Result render(Map<Wave, short[]> waves, long seed) throws IOException {
        var events = schedule(seed);
        byte[] pcm = new byte[MAX_SAMPLES * 2];
        var active = new Voice[MAX_VOICES];
        int nextEvent = 0;
        int count = 0;
        int peakVoices = 0;
        for (int frame = 0; frame < MAX_SAMPLES; frame++) {
            if (frame % SAMPLES_PER_GRAIN_TICK == 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Gold Bolt mix cancelled");
                while (nextEvent < events.size()
                        && events.get(nextEvent).tick() * SAMPLES_PER_GRAIN_TICK == frame) {
                    switch (events.get(nextEvent++)) {
                        case Start start -> {
                            if (count == MAX_VOICES) throw new IOException("Gold Bolt voice bound exceeded");
                            short[] source = waves.get(start.tone.wave());
                            if (source == null || source.length != start.tone.wave().frames * 28) {
                                throw new IOException("Missing or invalid Gold Bolt source wave");
                            }
                            active[count++] = new Voice(start, source);
                            peakVoices = Math.max(peakVoices, count);
                        }
                        case Bend change -> {
                            for (int n = 0; n < count; n++) {
                                if (active[n].start.slot == -1) active[n].bend(change.value);
                            }
                        }
                    }
                }
            }
            if (count == 0 && nextEvent == events.size()) {
                return new Result(Arrays.copyOf(pcm, frame * 2), peakVoices);
            }
            double sum = 0;
            for (int n = 0; n < count;) {
                Voice voice = active[n];
                sum += voice.sample();
                if (voice.ended()) {
                    active[n] = active[--count];
                    active[count] = null;
                } else {
                    n++;
                }
            }
            int sample = (int) Math.clamp(Math.round(sum * HEADROOM), Short.MIN_VALUE, Short.MAX_VALUE);
            pcm[frame * 2] = (byte) sample;
            pcm[frame * 2 + 1] = (byte) (sample >> 8);
        }
        throw new IOException("Gold Bolt mix exceeded the stage window");
    }

    /** libsd-style pitch table arithmetic for the admitted note and bend ranges. */
    static int pitch(Tone tone, int bend) {
        int scale = bend < 0 ? 32768 : 32767;
        int relative = (60 - Math.abs(tone.center())) * 128 + tone.fine() + tone.bendRange() * bend * 128 / scale;
        int octave = Math.floorDiv(relative, 12 * 128);
        int within = Math.floorMod(relative, 12 * 128);
        long semitone = (long) (32768 * StrictMath.pow(2, (within / 128) / 12.0));
        long fraction = (long) (32768 * StrictMath.pow(2, (within % 128) / 1536.0));
        int shift = 2 - octave;
        long unscaled = semitone * fraction / 65536;
        long tuned = (unscaled + (1L << (shift - 1))) >> shift;
        if (tone.center() >= 0) tuned = tuned * 44100 / 48000;
        return (int) Math.clamp(tuned, 1, 0x3fff);
    }

    private static final class Voice {
        private final Start start;
        private final short[] source;
        private final Envelope envelope;
        private final double gain;
        private int cursor;
        private int step;

        Voice(Start start, short[] source) {
            this.start = start;
            this.source = source;
            envelope = new Envelope(start.tone.adsr1(), start.tone.adsr2());
            double cueGain = Math.min(127, start.cueVolume * start.classGain / 1024) / 127.0;
            gain = cueGain * start.tone.volume() / 127.0;
            bend(start.bend);
        }

        void bend(int bend) {
            step = pitch(start.tone, bend);
        }

        double sample() {
            int index = cursor >> 12;
            int first = source[index];
            int second = index + 1 < source.length ? source[index + 1] : 0;
            double interpolated = first + (second - first) * (cursor & 4095) / 4096.0;
            double current = interpolated * envelope.level * gain / 32768.0;
            cursor += step;
            envelope.advance();
            return current;
        }

        boolean ended() {
            return (cursor >> 12) >= source.length;
        }
    }

    /** SPU envelope rate/step approximation for key-on voices; these non-repeating tones have no key-off grain. */
    static final class Envelope {
        private final int attackDecay;
        private final int sustain;
        private int phase;
        private int shift;
        private int step;
        private int elapsed;
        private boolean exponential;
        int level;

        Envelope(int adsr1, int adsr2) {
            attackDecay = adsr1;
            sustain = adsr2;
            setRate((adsr1 >> 10) & 31, 7 - ((adsr1 >> 8) & 3), (adsr1 & 0x8000) != 0);
        }

        private void setRate(int shift, int step, boolean exp) {
            this.shift = shift;
            this.step = step << Math.max(0, 11 - shift);
            exponential = exp;
            elapsed = 0;
        }

        void advance() {
            int period = 1 << Math.max(0, shift - 11);
            if (exponential && step > 0 && level > 0x6000) period *= 4;
            if (++elapsed >= period) {
                elapsed = 0;
                int delta = exponential && step < 0 ? step * level >> 15 : step;
                level = Math.clamp(level + delta, 0, 0x7fff);
            }
            if (phase == 0 && level == 0x7fff) {
                phase = 1;
                setRate((attackDecay >> 4) & 15, -8, true);
            } else if (phase == 1 && level <= ((attackDecay & 15) + 1) * 2048) {
                phase = 2;
                int bits = (sustain >> 6) & 3;
                int sustainStep = (sustain & 0x4000) == 0 ? 7 - bits : -8 + bits;
                setRate((sustain >> 8) & 31, sustainStep, (sustain & 0x8000) != 0);
            }
        }
    }
}
