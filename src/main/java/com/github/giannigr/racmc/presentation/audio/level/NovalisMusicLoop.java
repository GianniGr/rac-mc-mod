package com.github.giannigr.racmc.presentation.audio.level;

import java.nio.ByteBuffer;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/** Gapless start/body hand-off in a single native stream; the body repeats from sample zero. */
final class NovalisMusicLoop implements AudioStream {
    private static final AudioFormat FORMAT = new AudioFormat(NovalisVag.RATE, 16, 1, true, false);
    private byte[] current;
    private byte[] body;
    private int cursor;

    NovalisMusicLoop(byte[] start, byte[] body) {
        if (body.length == 0 || (body.length & 1) != 0 || (start != null && (start.length & 1) != 0)) {
            throw new IllegalArgumentException("Invalid Novalis PCM pair");
        }
        this.body = body;
        current = start == null || start.length == 0 ? body : start;
    }

    @Override public AudioFormat getFormat() {
        return FORMAT;
    }

    @Override public synchronized ByteBuffer read(int requested) {
        int length = Math.min(requested & ~1, 1024 * 1024);
        if (current == null || length <= 0) return null;
        ByteBuffer output = ByteBuffer.allocateDirect(length);
        while (output.hasRemaining()) {
            int count = Math.min(output.remaining(), current.length - cursor);
            output.put(current, cursor, count);
            cursor += count;
            if (cursor == current.length) {
                current = body;
                cursor = 0;
            }
        }
        return output.flip();
    }

    @Override public synchronized void close() {
        current = null;
        body = null;
    }
}
