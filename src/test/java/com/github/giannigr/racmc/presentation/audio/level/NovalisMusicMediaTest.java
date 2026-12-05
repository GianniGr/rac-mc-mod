package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

class NovalisMusicMediaTest {
    @Test void decodesMonoLittleEndianThroughEndButExcludesPad() throws Exception {
        byte[] source = vag();
        byte[] pcm = NovalisVag.decode(source);
        assertEquals(56 * 2, pcm.length);
        var samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        assertEquals(0, samples.get(27));
        assertEquals(-4096, samples.get(28));
        assertEquals(28672, samples.get(29));
    }

    @Test void rejectsMalformedVagBeforeUsingItsAudio() {
        assertBadWord(0, 0x56414769);
        assertBadWord(4, 0x21);
        assertBadWord(12, 47);
        assertBadWord(12, Integer.MAX_VALUE);
        assertBadWord(12, 64);
        assertBadWord(16, 48_000);
        assertBadByte(0x1e, 2);
        assertBadByte(0x30, 1);
        assertBadByte(0x41, 0);
        assertBadByte(0x41, 3);
        assertBadByte(0x51, 0);
        assertBadByte(0x40, 0x50);
        assertBadByte(0x40, 13);
    }

    @Test void boundsEverySectorBeforeTrackReads() throws Exception {
        ByteBuffer table = ByteBuffer.allocate(0x184).order(ByteOrder.LITTLE_ENDIAN);
        int[] relativeSectors = {0, 48, 1419, 1514, 2837, 2932, 4775, 4849, 4923};
        for (int i = 0; i < relativeSectors.length; i++) table.putInt(0x148 + 4 * i, 1600 + relativeSectors[i]);
        long limit = (1600 + 4923 + 75) * 2048L;
        var extents = NovalisMusicMedia.trackOffsets(table, limit);
        assertEquals(1600 * 2048L, extents[0]);
        assertEquals((1600 + 4923) * 2048L, extents[8]);
        assertThrows(IOException.class, () -> NovalisMusicMedia.trackOffsets(table, limit - 2049));
        table.putInt(0x148 + 9 * 4, 1700);
        assertThrows(IOException.class, () -> NovalisMusicMedia.trackOffsets(table, limit));
        table.putInt(0x148 + 9 * 4, 0);
        table.putInt(0x14c, 1600);
        assertThrows(IOException.class, () -> NovalisMusicMedia.trackOffsets(table, limit));
        table.putInt(0x148, -1);
        assertThrows(IOException.class, () -> NovalisMusicMedia.trackOffsets(table, limit));
    }

    @Test void boundsClass6PvarsAndHandlesRetailSentinels() throws Exception {
        ByteBuffer gameplay = gameplay();
        assertEquals(4, NovalisMusicMedia.boxes(gameplay).size());
        gameplay.putShort(0x1f00 + 12, (short) -1);
        var first = NovalisMusicMedia.boxes(gameplay).getFirst();
        assertEquals(0, first.negative().track());
        assertEquals(2, first.positive().track());
        assertEquals(6, first.negative().stinger());
        assertEquals(6, first.positive().stinger());
        gameplay.putShort(0x1f00 + 14, (short) -1);
        assertEquals(3, NovalisMusicMedia.boxes(gameplay).size());
        gameplay.putInt(0x1f00 + 8, 1);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
        gameplay.putInt(0x1f00 + 8, 0).putShort(0x1f00 + 12, (short) 8);
        first = NovalisMusicMedia.boxes(gameplay).getFirst();
        assertEquals(8, first.negative().stinger());
        assertEquals(8, first.positive().stinger());
        gameplay.putShort(0x1f00 + 14, (short) -2);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
        gameplay.putShort(0x1f00 + 14, (short) 6);
        gameplay.putInt(0x1f00 + 4, 5);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
        gameplay.putInt(0x1f00 + 4, 2);
        gameplay.putInt(0x1d00 + 52 * 8, 0x201);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
    }

    @Test void rejectsMalformedVolumeEvenIfItsRequestWouldBeValid() {
        ByteBuffer gameplay = gameplay();
        int row = 0xa0 + 0x10 + 45 * 0x90;
        gameplay.putFloat(row + 0x50, 0);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
        gameplay.putFloat(row + 0x50, 1);
        gameplay.putFloat(row + 0x40, Float.NaN);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
        gameplay.putFloat(row + 0x40, 0);
        gameplay.putInt(row + 8, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> NovalisMusicMedia.boxes(gameplay));
    }

    private static byte[] vag() {
        ByteBuffer source = ByteBuffer.allocate(0x60);
        source.putInt(0, 0x56414770).putInt(4, 0x20).putInt(12, 48).putInt(16, 44_100);
        source.put(0x41, (byte) 1).put(0x42, (byte) 0x7f).put(0x51, (byte) 7);
        return source.array();
    }

    private static void assertBadWord(int at, int value) {
        byte[] bytes = vag();
        ByteBuffer.wrap(bytes).putInt(at, value);
        assertThrows(IOException.class, () -> NovalisVag.decode(bytes));
    }

    private static void assertBadByte(int at, int value) {
        byte[] bytes = vag();
        bytes[at] = (byte) value;
        assertThrows(IOException.class, () -> NovalisVag.decode(bytes));
    }

    private static ByteBuffer gameplay() {
        ByteBuffer gameplay = ByteBuffer.allocate(0x2200).order(ByteOrder.LITTLE_ENDIAN);
        gameplay.putInt(0x0c, 0xa0).putInt(0x54, 0x1d00).putInt(0x58, 0x1f00).putInt(0x60, 0x2100);
        gameplay.putInt(0xa0, 49);
        for (int i = 0; i < 4; i++) {
            int row = 0xa0 + 0x10 + (45 + i) * 0x90;
            gameplay.putShort(row, (short) 6).putInt(row + 8, 52 + i);
            gameplay.putFloat(row + 0x50, 1).putFloat(row + 0x64, 1).putFloat(row + 0x78, 1);
            int entry = 0x1d00 + (52 + i) * 8, block = 0x1f00 + 16 * i;
            gameplay.putInt(entry, 16 * i).putInt(entry + 4, 16);
            gameplay.putInt(block, 0).putInt(block + 4, 2).putShort(block + 12, (short) 8)
                    .putShort(block + 14, (short) 6);
        }
        return gameplay;
    }
}
