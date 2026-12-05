package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.sounds.AudioStream;
import org.junit.jupiter.api.Test;

class NovalisMusicPlaybackTest {
    private static final NovalisMusicRoute.Sample IDLE = new NovalisMusicRoute.Sample(false, null);
    private static final NovalisMusicRoute.Sample RESET = new NovalisMusicRoute.Sample(true, null);
    private static final NovalisMusicRoute.Sample RETURN = request(0, 8);
    private static final NovalisMusicRoute.Sample CAVE = request(2, 6);
    private static final NovalisMusicRoute.Sample WATER = request(4, 7);

    @Test void startBodyJoinDoesNotRepeatOpeningOrSplitASample() throws Exception {
        var score = score();
        try (AudioStream theme = score.main(0, true)) {
            assertArrayEquals(new byte[]{1, 0, 2, 0, 2, 0}, copy(theme.read(7)));
            assertEquals(1024 * 1024, theme.read(Integer.MAX_VALUE).remaining());
            assertArrayEquals(new byte[]{2, 0, 2, 0}, copy(theme.read(4)));
        }
        try (AudioStream theme = score.main(0, false)) {
            assertArrayEquals(new byte[]{2, 0, 2, 0}, copy(theme.read(4)));
        }
        try (AudioStream stinger = score.stinger(6)) {
            assertEquals(2 * NovalisVag.RATE * 6, stinger.read(Integer.MAX_VALUE).remaining());
            assertNull(stinger.read(10));
        }
    }

    @Test void acknowledgedStingerFadesOldProgramThenPlaysDestinationDuringLastQuarter() throws Exception {
        var output = new Output();
        var playback = new NovalisMusicPlayback(score(), output::play, 0, true);
        playback.tick(0, IDLE);
        var old = output.voices.getFirst();
        assertFalse(playback.audible()); // Track is prepared but not yet attached.
        assertTrue(playback.reserved()); // The actual reservation can already exclude a competing default.
        old.started = true;
        assertTrue(playback.audible());

        playback.tick(ms(10), CAVE);
        var stinger = output.voices.get(1);
        assertEquals(7, stinger.firstSample());
        playback.tick(ms(20), IDLE);
        assertEquals(1, old.gain);
        stinger.started = true;
        playback.tick(ms(30), IDLE);
        playback.tick(ms(780), IDLE);
        assertEquals(0.5f, old.gain);
        playback.tick(ms(1530), IDLE);
        assertFalse(old.active);
        assertTrue(playback.audible());
        assertEquals(2, output.voices.size());
        playback.tick(ms(4529), IDLE);
        assertEquals(2, output.voices.size());
        playback.tick(ms(4530), IDLE);
        var cave = output.voices.get(2);
        assertEquals(3, cave.firstSample());
        cave.started = true;
        playback.tick(ms(6030), IDLE);
        assertFalse(stinger.active);
        assertEquals(2, playback.currentTrack());
        assertTrue(playback.audible());
    }

    @Test void keepsOnlyLatestRequestDuringDebounceAndDoesNotRepeatTheCurrentTarget() {
        var output = new Output();
        var playback = new NovalisMusicPlayback(score(), output::play, 0, false);
        playback.tick(0, IDLE);
        output.voices.getFirst().started = true;
        playback.tick(ms(10), CAVE);
        output.voices.get(1).started = true;
        playback.tick(ms(20), IDLE);
        playback.tick(ms(25), CAVE); // Same in-flight destination.
        playback.tick(ms(30), WATER);
        playback.tick(ms(40), RETURN); // Replaces Waterworks, does not queue historical requests.
        playback.tick(ms(4520), IDLE);
        output.voices.get(2).started = true;
        playback.tick(ms(6020), IDLE);
        playback.tick(ms(7019), IDLE);
        assertEquals(3, output.voices.size());
        playback.tick(ms(7020), IDLE);
        assertEquals(4, output.voices.size());
        assertEquals(9, output.voices.getLast().firstSample());
    }

    @Test void failedAdmissionAndRelocationDoNotCutOrReplayTheMainProgram() {
        var output = new Output();
        var playback = new NovalisMusicPlayback(score(), output::play, 0, true);
        playback.tick(0, IDLE);
        var main = output.voices.getFirst();
        main.started = true;
        playback.tick(ms(10), CAVE);
        output.voices.getLast().stop(); // Native streaming pool rejected the stinger.
        playback.tick(ms(20), IDLE);
        assertEquals(1, main.gain);
        assertTrue(main.active);
        playback.tick(ms(30), WATER);
        var stinger = output.voices.getLast();
        stinger.started = true;
        playback.tick(ms(40), IDLE);
        playback.tick(ms(790), RETURN);
        assertEquals(0.5f, main.gain);
        playback.tick(ms(800), RESET);
        assertEquals(1, main.gain);
        assertTrue(main.active);
        assertFalse(stinger.active);
        playback.tick(ms(9000), IDLE);
        assertEquals(3, output.voices.size());
        assertEquals(0, playback.currentTrack());
    }

    @Test void unacknowledgedStingerExpiresAtOneSecondWithoutFadingOrRetrying() {
        var output = new Output();
        var playback = new NovalisMusicPlayback(score(), output::play, 0, true);
        playback.tick(0, IDLE);
        var main = output.voices.getFirst();
        main.started = true;
        playback.tick(ms(10), CAVE);
        var stinger = output.voices.getLast();
        playback.tick(ms(1009), IDLE);
        assertTrue(stinger.active);
        playback.tick(ms(1010), IDLE);
        assertFalse(stinger.active);
        playback.tick(ms(1011), IDLE);
        assertEquals(2, output.voices.size());
        assertTrue(main.active);
        assertEquals(1, main.gain);
        assertEquals(0, playback.currentTrack());
    }

    @Test void suspensionClosesAllSoundsAndResumesBodyWithoutAQueuedStinger() {
        var output = new Output();
        var playback = new NovalisMusicPlayback(score(), output::play, 0, true);
        playback.tick(0, IDLE);
        output.voices.getFirst().started = true;
        playback.tick(ms(10), CAVE);
        output.voices.getLast().started = true;
        playback.tick(ms(20), WATER);
        playback.suspend();
        assertTrue(output.voices.stream().noneMatch(voice -> voice.active));
        assertFalse(playback.audible());
        assertFalse(playback.reserved());
        playback.tick(ms(10_000), IDLE);
        assertEquals(3, output.voices.size());
        assertEquals(2, output.voices.getLast().firstSample());
        assertFalse(playback.audible());
    }

    @Test void freshPlayableAttachStartsTheExteriorIntroEvenWhenPreviouslyCovered() {
        var output = new Output();
        var playback = new NovalisMusicPlayback(score(), output::play, 0, true);
        playback.suspend(); // Presentation or mute held playback before its first playable tick.
        assertTrue(output.voices.isEmpty());
        playback.tick(0, IDLE);
        assertEquals(1, output.voices.size());
        assertEquals(1, output.voices.getFirst().firstSample());
    }

    private static NovalisMusicRoute.Sample request(int track, int stinger) {
        return new NovalisMusicRoute.Sample(false, new NovalisMusicBox.Request(track, stinger));
    }

    private static NovalisMusicScore score() {
        var pcm = new HashMap<Integer, byte[]>();
        for (int i = 0; i < 9; i++) {
            var bytes = new byte[i < 6 ? 2 : 2 * NovalisVag.RATE * 6];
            bytes[0] = (byte) (i + 1);
            pcm.put(i, bytes);
        }
        return new NovalisMusicScore(0, List.of(), pcm);
    }

    private static long ms(long millis) {
        return TimeUnit.MILLISECONDS.toNanos(millis);
    }

    private static byte[] copy(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    private static final class Output {
        final List<Voice> voices = new ArrayList<>();

        Voice play(AudioStream stream) {
            var voice = new Voice(stream);
            voices.add(voice);
            return voice;
        }
    }

    private static final class Voice implements NovalisMusicPlayback.Voice {
        final AudioStream stream;
        boolean active = true;
        boolean started;
        float gain = 1;

        Voice(AudioStream stream) {
            this.stream = stream;
        }

        int firstSample() {
            try {
                return stream.read(2).get();
            } catch (IOException failure) {
                throw new AssertionError(failure);
            }
        }

        @Override public boolean active() { return active; }
        @Override public boolean started() { return started; }
        @Override public void gain(float gain) { this.gain = gain; }
        @Override public void stop() {
            active = false;
            try {
                stream.close();
            } catch (IOException failure) {
                throw new AssertionError(failure);
            }
        }
    }
}
