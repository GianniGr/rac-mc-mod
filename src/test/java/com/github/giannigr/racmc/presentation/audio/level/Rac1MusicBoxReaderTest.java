package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1MusicBoxReaderTest {
    private static final int SOUNDS = 0xa0;
    private static final int TABLE = 0x300;
    private static final int DATA = 0x380;

    @Test
    void discoversInterleavedRowsWithSparsePvarsAndNoMobyReference() throws Exception {
        var buffer = gameplay().asReadOnlyBuffer().position(23);
        var source = Rac1MusicBoxReader.read(buffer);
        assertEquals(23, buffer.position());
        assertEquals(ByteOrder.BIG_ENDIAN, buffer.order());
        assertEquals(4, source.rowCount());
        assertEquals(5, source.soundClass(0));
        assertEquals(3, source.soundClass(2));
        var rows = source.musicRows();
        assertEquals(List.of(1, 3), rows.stream().map(Rac1MusicBoxReader.Row::index).toList());
        assertEquals(List.of(11, 2), rows.stream().map(Rac1MusicBoxReader.Row::pvarIndex).toList());
        assertEquals(new Rac1MusicBoxReader.Parameters(4, 2, 1, -1, 8), rows.getFirst().parameters());
        assertEquals(new Rac1MusicBoxReader.Parameters(0, -1, 0, 7, -2), rows.getLast().parameters());
        assertEquals(new Rac1MusicBoxReader.Volume(new Vec3(12, -6, 8), new Vec3(0, -1, 0),
                new Vec3(1, 0.5, 0), new Vec3(0.25, 0, 1)), rows.getFirst().volume());
    }

    @Test
    void rejectsTruncatedAndMalformedSoundDirectories() {
        var buffer = gameplay();
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer.duplicate().limit(0x93)));
        buffer.putInt(0x0c, -1);
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer));
        buffer.putInt(0x0c, SOUNDS).putInt(0x10, SOUNDS + 0x0f);
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer));
        buffer.putInt(0x10, rowOffset(4) - 1);
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer));
        buffer.putInt(0x10, rowOffset(4)).putInt(SOUNDS, -1);
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer));
        buffer.putInt(SOUNDS, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer));
    }

    @Test
    void rejectsPvarIndicesAndRecordsOutsideTheirOwnSections() throws Exception {
        var buffer = gameplay();
        buffer.putInt(rowOffset(1) + 8, -1);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(rowOffset(1) + 8, Integer.MAX_VALUE);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(rowOffset(1) + 8, 11).putInt(0x50, TABLE + 11 * 8 + 7);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(0x50, 0).putInt(TABLE + 11 * 8, -1);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(TABLE + 11 * 8, 49);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(TABLE + 11 * 8, 48).putInt(TABLE + 11 * 8 + 4, 15);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(TABLE + 11 * 8 + 4, 17);
        assertThrows(IOException.class, firstBox(buffer)::parameters);
        buffer.putInt(0x58, TABLE);
        assertThrows(IOException.class, () -> Rac1MusicBoxReader.read(buffer));
    }

    @Test
    void rejectsNonFiniteCenterAndInverseOrSingularGeometry() throws Exception {
        var buffer = gameplay();
        int at = rowOffset(1);
        buffer.putFloat(at + 0x48, Float.NaN);
        assertThrows(IOException.class, firstBox(buffer)::volume);
        buffer.putFloat(at + 0x48, 8).putFloat(at + 0x78, Float.NEGATIVE_INFINITY);
        assertThrows(IOException.class, firstBox(buffer)::volume);
        buffer.putFloat(at + 0x78, 0);
        assertThrows(IOException.class, firstBox(buffer)::volume);
    }

    @Test
    void decodedInverseUsesLocalXSignOnAnyExitAndArmExpiresOnDiscontinuity() throws Exception {
        var volume = firstBox(gameplay()).volume();
        var a = new NovalisMusicBox.Request(4, 8);
        var b = new NovalisMusicBox.Request(2, 8);
        var box = new NovalisMusicBox(volume.center(), volume.inverseX(), volume.inverseY(), volume.inverseZ(), a, b);
        var route = new NovalisMusicRoute(List.of(box));
        var center = box.center();

        assertNull(route.sample(center.add(0, -1, 0)).request()); // Inclusive local +X face.
        assertEquals(b, route.sample(center.add(0, -1, 1.25)).request()); // Local Z exit, X positive.
        assertNull(route.sample(center).request());
        assertEquals(a, route.sample(center.add(0, 0, 1.25)).request()); // X exactly zero.
        assertNull(route.sample(center).request());
        var exactStep = route.sample(center.add(0, -4, 0));
        assertFalse(exactStep.relocated());
        assertEquals(b, exactStep.request());

        route.reset();
        assertNull(route.sample(center).request());
        var distant = center.add(0, -4.01, 0);
        assertTrue(route.sample(distant).relocated());
        assertNull(route.sample(distant).request());
        assertNull(route.sample(center.add(0, -1.25, 0)).request());
    }

    private static Rac1MusicBoxReader.Row firstBox(ByteBuffer buffer) throws IOException {
        return Rac1MusicBoxReader.read(buffer).musicRows().getFirst();
    }

    private static ByteBuffer gameplay() {
        var buffer = ByteBuffer.allocate(0x400).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(0x0c, SOUNDS).putInt(0x54, TABLE).putInt(0x58, DATA).putInt(0x60, 0x3c0);
        buffer.putInt(SOUNDS, 4);
        buffer.putShort(rowOffset(0), (short) 5).putInt(rowOffset(0) + 8, Integer.MAX_VALUE);
        buffer.putShort(rowOffset(2), (short) 3).putFloat(rowOffset(2) + 0x40, Float.NaN);
        musicRow(buffer, 1, 11, 48, 4, 2, 1, -1, 8);
        musicRow(buffer, 3, 2, 0, 0, -1, 0, 7, -2);
        return buffer;
    }

    private static void musicRow(ByteBuffer buffer, int row, int pvar, int offset,
                                 int trackA, int trackB, int arm, int stingerA, int stingerB) {
        int at = rowOffset(row);
        buffer.putShort(at, (short) 6).putInt(at + 8, pvar);
        buffer.putFloat(at + 0x40, 12).putFloat(at + 0x44, -6).putFloat(at + 0x48, 8);
        buffer.putFloat(at + 0x54, 1).putFloat(at + 0x58, 0.25f);
        buffer.putFloat(at + 0x60, -1).putFloat(at + 0x64, 0.5f).putFloat(at + 0x78, 1);
        buffer.putInt(TABLE + pvar * 8, offset).putInt(TABLE + pvar * 8 + 4, 16);
        int block = DATA + offset;
        buffer.putInt(block, trackA).putInt(block + 4, trackB).putInt(block + 8, arm)
                .putShort(block + 12, (short) stingerA).putShort(block + 14, (short) stingerB);
    }

    private static int rowOffset(int row) {
        return SOUNDS + 0x10 + row * 0x90;
    }
}
