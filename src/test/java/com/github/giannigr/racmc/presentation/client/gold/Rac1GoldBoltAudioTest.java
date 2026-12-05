package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltAudio.Context;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltAudio.Scene;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Rac1GoldBoltAudioTest {
    @Test void tracksTrustedReceiptAgeAndExpiresAt133Ticks() {
        var scene = new Scene(1, 132, 100, null);
        assertEquals(-1, scene.cursor(99));
        assertEquals(132 * 2400, scene.cursor(100));
        assertEquals(133 * 2400 - 1, scene.cursor(100 + 49_999_999));
        assertEquals(-1, scene.cursor(100 + 50_000_000));
        assertEquals(-1, new Scene(1, 133, 100, null).cursor(100));
        assertEquals(-1, new Scene(1, -1, 100, null).cursor(100));
    }

    @Test void onlyCurrentSceneAndGenerationMayPublish() {
        var world = new Object();
        var player = new Object();
        var path = Path.of("synthetic.iso");
        var media = new Context(world, player, path, "disc", 7);
        var scene = new Scene(1, 0, 100, media);
        assertTrue(scene.admits(scene, media, 100));
        assertFalse(scene.admits(new Scene(2, 0, 100, media), media, 100));
        assertFalse(scene.admits(new Scene(1, 0, 100, media), media, 100));
        assertFalse(scene.admits(scene, new Context(world, player, path, "disc", 8), 100));
        assertFalse(scene.admits(scene, new Context(world, new Object(), path, "disc", 7), 100));
        assertFalse(scene.admits(scene, new Context(new Object(), player, path, "disc", 7), 100));
        assertFalse(scene.admits(scene, null, 100));
    }

    @Test void lateStreamSkipsPrefixWithoutLoopsAndClosesIdempotently() {
        byte[] source = {1, 2, 3, 4, 5, 6, 7, 8};
        var original = new Rac1PcmStream(source, 48_000);
        assertEquals(1, original.read(2).get());
        var late = new Rac1PcmStream(source, 48_000, 2);
        var tail = late.read(6);
        byte[] bytes = new byte[tail.remaining()];
        tail.get(bytes);
        assertArrayEquals(new byte[]{5, 6, 7, 8}, bytes);
        assertEquals(0, late.read(2).remaining());
        late.close();
        late.close();
        assertEquals(0, late.read(2).remaining());
        assertThrows(IllegalArgumentException.class, () -> new Rac1PcmStream(source, 48_000, 5));
    }
}
