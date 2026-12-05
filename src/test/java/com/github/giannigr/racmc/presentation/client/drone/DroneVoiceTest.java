package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.gameplay.weapons.drone.DroneCue;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog.Clip;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class DroneVoiceTest {
    @Test void authoredLoopMarkerWithoutRepeatStillPlaysExactlyOnce() throws Exception {
        var clip = clip();
        checkPlayback(clip);
    }

    @Test void explicitReleaseAlsoStopsAnUnattachedOrPartlyReadVoice() throws Exception {
        var voice = new DroneVoice(clip(), Vec3.ZERO);
        voice.close();
        assertTrue(voice.isStopped());
        assertFalse(voice.canPlaySound());
        assertNull(voice.getStream(null, null, false).join().read(4));

        var partial = new DroneVoice(clip(), Vec3.ZERO);
        var stream = partial.getStream(null, null, false).join();
        assertEquals(2, stream.read(2).remaining());
        partial.close();
        partial.close();
        assertTrue(partial.isStopped());
        assertNull(stream.read(4));
    }

    public static void checkRetail(List<Clip> clips) throws Exception {
        for (var cue : DroneCue.Kind.values()) {
            if (cue == DroneCue.Kind.DEPLOY) continue;
            var clip = clips.get(cue.soundSlot());
            assertEquals(169 + cue.soundSlot(), clip.cueId());
            assertFalse(clip.repeat());
            checkPlayback(clip);
            System.out.printf("Drone cue %d: %d samples, %s Hz, marker %d, repeat %s%n",
                    clip.cueId(), clip.loopEnd(), clip.rate(), clip.loopStart(), clip.repeat());
        }
    }

    private static void checkPlayback(Clip clip) throws Exception {
        var voice = new DroneVoice(clip, new Vec3(1, 2, 3));
        assertFalse(voice.isLooping());
        assertTrue(voice.canPlaySound());
        var stream = voice.getStream(null, null, false).join();
        try (stream) {
            var format = stream.getFormat();
            assertEquals(clip.rate(), format.getSampleRate());
            assertEquals(1, format.getChannels());
            assertEquals(16, format.getSampleSizeInBits());
            assertFalse(format.isBigEndian());
            byte[] expected = clip.pcm();
            assertEquals(expected.length / 2, clip.loopEnd());
            var played = stream.read(expected.length + 2);
            assertEquals(expected.length, played.remaining());
            byte[] actual = new byte[played.remaining()];
            played.get(actual);
            assertArrayEquals(expected, actual);
            assertNull(stream.read(32));
            assertFalse(voice.isStopped(), "EOF must leave queued audio playing until the channel closes");
        }
        assertTrue(voice.isStopped());
        assertFalse(voice.canPlaySound());
    }

    private static Clip clip() {
        String digest = "0".repeat(64);
        return new Clip(new byte[]{1, 2, 3, 4, 5, 6}, 22_050, new byte[32], new byte[12], new byte[40],
                digest, digest, 169, 1, 3, false);
    }
}
