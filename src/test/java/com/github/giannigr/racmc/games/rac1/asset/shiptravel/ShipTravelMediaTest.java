package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.Data;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShipTravelMediaTest {
    @Test
    void decodesOnlyTheFourFlightDestinationsFromThePictureTable() throws Exception {
        int levels = Rac1DiscTables.LEVEL_COUNT;
        int entries = levels * 7;
        var destinations = List.of(1, 2, 3, 5);
        int imageStart = 4 + entries * 4;
        int planetBytes = 0x420 + 128 * 128;
        int captionBytes = 0x420 + 256 * 32;
        var pictures = ByteBuffer.allocate(imageStart + destinations.size() * (planetBytes + captionBytes))
                .order(ByteOrder.LITTLE_ENDIAN).putInt(0, entries);
        int at = imageStart;
        for (int i = 0; i < entries; i++) {
            pictures.putInt(4 + i * 4, at);
            if (i < levels && destinations.contains(i)) {
                pictures.putInt(at, 0x50494632).putInt(at + 8, 128).putInt(at + 12, 128).putInt(at + 16, 0x13);
                at += planetBytes;
            } else if (destinations.contains(i - levels)) {
                pictures.putInt(at, 0x50494632).putInt(at + 8, 256).putInt(at + 12, 32).putInt(at + 16, 0x13);
                at += captionBytes;
            }
        }
        var artwork = TransitionArchive.arrivals(new Data(pictures.array()), 1);
        assertEquals(destinations, artwork.keySet().stream().map(Rac1ArtLevel::number).toList());
        assertEquals(List.of(20, 21, 22, 24), artwork.values().stream()
                .map(ShipTravelMedia.ArrivalArtwork::captionEntry).toList());
    }

    @Test
    void rejectsNegativeOverflowingAndTruncatedSectionOffsets() {
        var data = new Data(new byte[64]);
        assertThrows(IOException.class, () -> data.span(-1, 1));
        assertThrows(IOException.class, () -> data.span(Integer.MAX_VALUE, 16));
        assertThrows(IOException.class, () -> data.relative(Integer.MAX_VALUE, Integer.MAX_VALUE, 1));
        assertThrows(IOException.class, () -> data.i32(61));
        assertThrows(IOException.class, () -> TransitionArchive.decode(new byte[103], 0, 60, 1, List.of()));
        byte[] archive = new byte[128];
        ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN).putInt(0, 104).putInt(4, -1);
        assertThrows(IOException.class, () -> TransitionArchive.decode(archive, 0, 60, 1, List.of()));
    }

    @Test
    void rejectsMalformedWadBeforeSharedDecoderCanReadOrGrowPastBounds() {
        assertThrows(IOException.class, () -> TransitionArchive.wad(wad((byte) 0), 64, -1));
        assertThrows(IOException.class, () -> TransitionArchive.wad(wad((byte) 0x40), 64, -1));
        assertThrows(IOException.class, () -> TransitionArchive.wad(wad((byte) 0, (byte) 100), 64, -1));
        assertThrows(IOException.class, () -> TransitionArchive.wad(
                wad((byte) 1, (byte) 1, (byte) 1, (byte) 1, (byte) 1), 3, -1));
    }

    @Test
    void preservesLiteralsThatCrossTheSharedDecoderAllocationBoundary() throws Exception {
        byte[] expected = new byte[66];
        expected[0] = 4;
        expected[1] = 3;
        expected[2] = 2;
        Arrays.fill(expected, 3, 63, (byte) 1);
        expected[63] = 6;
        expected[64] = 7;
        expected[65] = 8;
        assertArrayEquals(expected, TransitionArchive.wad(
                wad((byte) 1, (byte) 4, (byte) 3, (byte) 2, (byte) 1,
                        (byte) 0x20, (byte) 26, (byte) 3, (byte) 0, (byte) 6, (byte) 7, (byte) 8),
                66, 66));
    }

    @Test
    void rejectsChunkDirectoryAndStreamPointerDamage() {
        var scene = ByteBuffer.allocate(0x820).order(ByteOrder.LITTLE_ENDIAN);
        scene.putInt(0, -1).putInt(4, 0x10);
        assertThrows(IOException.class, () -> FlightTracks.decode(0, new Data(scene.array()), null, null, 60));
        scene.putInt(0, 0x18);
        assertThrows(IOException.class, () -> FlightTracks.decode(0, new Data(scene.array()), null, null, 60));
        scene.putInt(4, 0);
        assertThrows(IOException.class, () -> FlightTracks.decode(0, new Data(scene.array()), null, null, 60));

        var chunk = ByteBuffer.allocate(192).order(ByteOrder.LITTLE_ENDIAN);
        chunk.putShort(0xc, (short) 1).putInt(0x14, 0x20).putInt(0x20, 533).putInt(0x2c, 160);
        chunk.put(0x40, (byte) 2).put(0x42, (byte) 0xff).putInt(0x4c, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> FlightTracks.keys(new Data(chunk.array()), 2));
        chunk.put(0x42, (byte) 0).putInt(0x4c, 0x3c);
        assertThrows(IOException.class, () -> FlightTracks.keys(new Data(chunk.array()), 2));
    }

    @Test
    void rejectsTruncatedCanopyTablesAndOutOfBoundsCanopyIndices() {
        int address = 0x1000;
        int data = 0x60;
        var elf = ByteBuffer.allocate(data + 0x800).order(ByteOrder.LITTLE_ENDIAN);
        elf.putInt(0, 0x464c457f).put(4, (byte) 1).put(5, (byte) 1).putInt(28, 52)
                .putShort(42, (short) 32).putShort(44, (short) 1);
        elf.putInt(52, 1).putInt(56, data).putInt(60, address).putInt(68, 0x800);
        assertThrows(IOException.class, () -> CanopySource.decode(Arrays.copyOf(elf.array(), data + 32), address));
        elf.putInt(data + 0x14, 39).putInt(data + 0x24, 24)
                .putInt(data + 0x34, 0x1300).putInt(data + 0x44, -1).putInt(data + 0x54, 0x1600);
        assertThrows(IOException.class, () -> CanopySource.decode(elf.array(), address));
        elf.putInt(data + 0x44, 0x1060).putShort(data + 0x600, (short) 39);
        assertThrows(IOException.class, () -> CanopySource.decode(elf.array(), address));
    }

    private static byte[] wad(byte... packets) {
        return ByteBuffer.allocate(16 + packets.length).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 'W').put((byte) 'A').put((byte) 'D').putInt(16 + packets.length)
                .position(16).put(packets).array();
    }
}
