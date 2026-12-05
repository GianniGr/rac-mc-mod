package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.audio.Rac1GoldBoltCue.Wave;
import com.github.giannigr.racmc.games.rac1.audio.Rac1GoldBoltMix.Bend;
import com.github.giannigr.racmc.games.rac1.audio.Rac1GoldBoltMix.Start;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Rac1GoldBoltCueTest {
    @Test void exactStartsAndSameTickUpdates() {
        var events = Rac1GoldBoltMix.schedule(71);
        var starts = events.stream().filter(Start.class::isInstance).map(Start.class::cast).toList();
        var opening = starts.stream().filter(start -> start.slot() == -1).toList();
        List<Integer> expected = new ArrayList<>();
        expected.add(0);
        for (int tick = 560; tick <= 1020; tick += 20) expected.add(tick);
        expected.addAll(List.of(1040, 1075, 1110, 1145));
        for (int tick = 1180; tick <= 1315; tick += 15) expected.add(tick);
        expected.add(1315);
        assertEquals(40, opening.size());
        assertEquals(expected, opening.stream().map(Start::tick).toList());
        assertEquals(Wave.A, opening.getFirst().tone().wave());
        assertTrue(opening.subList(1, 25).stream().allMatch(start -> start.tone().wave() == Wave.B));
        assertTrue(opening.subList(25, 29).stream().allMatch(start -> start.tone().wave() == Wave.C));
        assertTrue(opening.subList(29, 39).stream().allMatch(start -> start.tone().wave() == Wave.A));
        assertEquals(Wave.D, opening.getLast().tone().wave());
        assertInstanceOf(Bend.class, events.get(events.indexOf(opening.get(25)) + 1));
        assertEquals(new Bend(1165, -32512), events.stream().filter(e -> e.tick() == 1165).findFirst().orElseThrow());
        assertEquals(List.of(Start.class, Bend.class, Start.class),
                events.stream().filter(e -> e.tick() == 1315).map(Object::getClass).toList());

        var hero = starts.stream().filter(start -> start.slot() >= 0).toList();
        assertEquals(List.of(26, 30, 63, 42, 49), hero.stream().map(Start::slot).toList());
        assertEquals(List.of(280, 304, 528, 696, 864), hero.stream().map(Start::tick).toList());
        assertEquals(Wave.C, hero.get(2).tone().wave());
        assertNotEquals(Rac1GoldBoltMix.pitch(hero.get(2).tone(), 0),
                Rac1GoldBoltMix.pitch(hero.get(2).tone(), hero.get(2).bend()));
        assertEquals(events, Rac1GoldBoltMix.schedule(71));
        assertNotEquals(events, Rac1GoldBoltMix.schedule(72));
    }

    @Test void rejectsUnsupportedHeroSequenceAndBank() throws Exception {
        var keys = SoundBytes.view(new byte[28 + (43 + 5) * 4]);
        keys.put(16, (byte) 43).put(17, (byte) 255).put(18, (byte) 5);
        keys.putFloat(24, 0.125f);
        int at = 28 + 43 * 4;
        for (int word : new int[]{140 << 16 | 26, 152 << 16 | 30, 264 << 16 | 63, 348 << 16 | 42, 432 << 16 | 49}) {
            keys.putInt(at, word);
            at += 4;
        }
        Rac1GoldBoltCue.verifyHeroKeys(keys.array());
        keys.put(17, (byte) 0);
        assertThrows(IOException.class, () -> Rac1GoldBoltCue.verifyHeroKeys(keys.array()));
        keys.put(17, (byte) 255);
        byte[] truncated = Arrays.copyOf(keys.array(), at - 1);
        assertThrows(IOException.class, () -> Rac1GoldBoltCue.verifyHeroKeys(truncated));
        keys.putFloat(24, 0.25f);
        assertThrows(IOException.class, () -> Rac1GoldBoltCue.verifyHeroKeys(keys.array()));

        var bank = SoundBytes.view(new byte[64]);
        bank.putInt(0, 3).putInt(4, 2).putInt(8, 24).putInt(12, 40).putInt(16, 64);
        bank.putInt(24, 0x6b6c4253).putInt(28, 1);
        assertThrows(IOException.class, () -> Rac1GoldBoltCue.readBank(new Rac1SoundBank(bank.array())));
    }

    @Test void dryMixKeepsOnsetGapsOverlapAndNaturalEnd() throws Exception {
        var waves = new EnumMap<Wave, short[]>(Wave.class);
        for (Wave wave : Wave.values()) {
            var source = new short[wave.frames * 28];
            Arrays.fill(source, 28, source.length, (short) 4000);
            waves.put(wave, source);
        }
        var result = Rac1GoldBoltMix.render(waves, 71);
        var samples = SoundBytes.view(result.pcm()).asShortBuffer();
        assertEquals(0, samples.get(0));
        assertTrue(samples.get(10_000) > 0);
        assertEquals(0, samples.get(528 * 200 - 1));
        assertEquals(0, samples.get(528 * 200));
        assertTrue(samples.get(560 * 200 + 400) > 0);
        assertTrue(result.maxVoices() >= 10 && result.maxVoices() <= 12);
        assertTrue(samples.limit() > 1315 * 200 && samples.limit() < 133 * 2400);
        assertArrayEquals(result.pcm(), Rac1GoldBoltMix.render(waves, 71).pcm());
        assertFalse(Arrays.equals(result.pcm(), Rac1GoldBoltMix.render(waves, 72).pcm()));
        waves.put(Wave.D, new short[28]);
        assertThrows(IOException.class, () -> Rac1GoldBoltMix.render(waves, 71));
    }

    @Test void envelopeUsesAuthoredAttackAndSustain() {
        var instant = new Rac1GoldBoltMix.Envelope(0x80ff, 0x9fc0);
        for (int expected : new int[]{14336, 28672, 28672, 28672, 28672, 32767}) {
            instant.advance();
            assertEquals(expected, instant.level);
        }
        var slow = new Rac1GoldBoltMix.Envelope(0xa5ff, 0xca80);
        for (int i = 0; i < 10; i++) slow.advance();
        assertTrue(slow.level < instant.level);
    }
}
