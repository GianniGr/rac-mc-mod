package com.github.giannigr.racmc.asset.level;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.WaterCoverage;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.junit.jupiter.api.Test;

class RilgarSeaMediaTest {
    private static final int BASE = 0x1cb280;
    private static final int STATE = 0x211b20;
    private static final int FLAGS = STATE + 0x40;
    private static final int COLORS = FLAGS + 32;

    @Test
    void retainsOnlyEnabledBayBlocksWithOriginalStripOrderUvColorAndFrameReferences() throws Exception {
        var sea = RilgarSeaMedia.decode(overlay(), List.of(3, 5));
        assertEquals(List.of(0, 7), sea.blocks().stream().map(RilgarSeaMedia.Block::id).toList());
        var strip = sea.blocks().getLast().strip();
        assertEquals(124, strip.size());
        assertEquals(new RilgarSeaMedia.Vertex(240, 150, .25f, .75f, 0x80604020), strip.getFirst());
        assertEquals(new RilgarSeaMedia.Vertex(210, 180, 0, 0, 0), strip.get(1));
        assertEquals(59.5f, sea.initialHeight());
        assertEquals(160_000f, sea.cullDistanceSquared());
        assertEquals(new RilgarSeaMedia.Fog(10_000, 260_080, 255, 0, 0x14), sea.fog());
        assertEquals(15, sea.animation().ticksPerFrame());
        assertEquals(16, sea.animation().frames().size());
        assertEquals(new TextureKey(TextureTable.FX, 43), sea.animation().frames().getFirst());
        assertEquals(new TextureKey(TextureTable.FX, 58), sea.animation().frames().getLast());
        assertEquals(List.of(3, 5), sea.cameraExclusionCuboids());
    }

    @Test
    void rejectsUnboundedTablesAndInvalidStripOrDescriptor() {
        var badFlags = overlay().putInt(at(STATE) + 0x38, Integer.MAX_VALUE);
        var badColor = overlay().putInt(at(STATE) + 0x34, COLORS + 1);
        var badPoint = overlay().putShort(at(BASE), (short) 512);
        var badUv = overlay().putFloat(at(BASE + 0x110), Float.NaN);
        var badAnimation = overlay().put(at(STATE) + 0x3e, (byte) 15);
        for (var input : List.of(badFlags, badColor, badPoint, badUv, badAnimation, bytes(4))) {
            assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(input, List.of()));
        }
    }

    @Test
    void cameraExclusionsAreBoundedToClass879AndCoverageDoesNotClaimRendering() throws Exception {
        var rows = bytes(2 * Rac1LevelMobys.STRIDE);
        rows.putInt(0x18, 831).putInt(Rac1LevelMobys.STRIDE + 0x18, 879);
        var gameplay = bytes(0x300);
        gameplay.putInt(0x54, 0xa0).putInt(0x58, 0xb0).putInt(0x60, 0x100);
        gameplay.putInt(0xa4, 32).putInt(0x100, 2);
        for (int i = 0; i < 8; i++) gameplay.putInt(0xb0 + i * 4, -1);
        gameplay.putInt(0xb4, 1);
        assertEquals(List.of(1), RilgarSeaMedia.exclusions(gameplay, rows));
        gameplay.putInt(0xb4, 2);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.exclusions(gameplay, rows));
        gameplay.putInt(0xb4, 1).putInt(0xa4, 0x51);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.exclusions(gameplay, rows));
        rows.putInt(0x18, 879);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.exclusions(gameplay, rows));

        var coverage = Rac1LevelWater.coverage(Rac1ArtLevel.RILGAR_RACE_COURSE);
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID, coverage.get(879));
        assertEquals(WaterCoverage.MASKED_RIPPLE_COVERAGE_ONLY, coverage.get(831));
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID,
                Rac1LevelWater.coverage(Rac1ArtLevel.ARIDIA).get(854));
    }

    @Test
    void cameraExclusionUsesRotatedCuboidAndIncludesItsBoundary() throws Exception {
        var gameplay = bytes(0x140);
        gameplay.putInt(0x60, 0x80).putInt(0x80, 1);
        int box = 0x90;
        gameplay.putFloat(box + 4, 2).putFloat(box + 0x10, -3).putFloat(box + 0x28, 4);
        gameplay.putFloat(box + 0x30, 10).putFloat(box + 0x34, 20).putFloat(box + 0x38, 30);
        gameplay.putFloat(box + 0x44, -1f / 3).putFloat(box + 0x50, .5f).putFloat(box + 0x68, .25f);
        var cameraGate = RilgarSeaMedia.cameraExclusions(gameplay, List.of(0)).getFirst();
        assertTrue(cameraGate.contains(10, 20, 30));
        assertTrue(cameraGate.contains(7, 22, 34));
        assertFalse(cameraGate.contains(10, 22.01f, 30));
        gameplay.putFloat(box + 0x50, .25f);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.cameraExclusions(gameplay, List.of(0)));
        RilgarSeaMedia.requireEdition(Rac1DiscRevision.NTSC_U_V1_00);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.requireEdition(Rac1DiscRevision.PAL_V2_00));
    }

    @Test
    void gridImageBlendsStoredPaletteBytesTruncatesAndWraps() {
        var first = indexedFrame(8, 201, 60, 0);
        var last = indexedFrame(16, 0, 61, 255);
        var image = new Rac1LiquidGridImage(2, List.of(first, last));
        var rgb = new byte[Rac1LiquidGridImage.RGB_BYTES];
        image.writeRgb24(0, rgb);
        assertPixel(rgb, 201, 60, 0);
        image.writeRgb24(1, rgb);
        assertPixel(rgb, 100, 60, 127);
        image.writeRgb24(2, rgb);
        assertPixel(rgb, 0, 61, 255);
        image.writeRgb24(3, rgb);
        assertPixel(rgb, 100, 60, 127);
        image.writeRgb24(4, rgb);
        assertPixel(rgb, 201, 60, 0);
        assertThrows(IllegalArgumentException.class, () -> image.writeRgb24(-1, rgb));
        assertThrows(IllegalArgumentException.class, () -> image.writeRgb24(0, new byte[3]));
    }

    private static Rac1LiquidGridImage.Frame indexedFrame(int index, int red, int green, int blue) {
        int palette = 64 * 64;
        var stored = new byte[palette + 1024];
        stored[0] = (byte) index;
        int color = palette + 4 * index;
        stored[color] = (byte) red;
        stored[color + 1] = (byte) green;
        stored[color + 2] = (byte) blue;
        var frame = new Rac1LiquidGridImage.Frame(stored, 0, palette);
        stored[color] = 0;
        return frame;
    }

    private static void assertPixel(byte[] rgb, int r, int g, int b) {
        assertArrayEquals(new byte[]{(byte) r, (byte) g, (byte) b}, new byte[]{rgb[0], rgb[1], rgb[2]});
    }

    private static ByteBuffer overlay() {
        var data = bytes(at(COLORS) + 30 * 0x200);
        data.putInt(0, BASE).putInt(4, data.limit() - 16).putInt(8, 1).putInt(12, 1);
        int state = at(STATE);
        data.putFloat(state + 4, -60).putFloat(state + 8, 59.5f).putFloat(state + 0xc, 160_000);
        data.putFloat(state + 0x10, 30).putFloat(state + 0x14, 30);
        data.putShort(state + 0x18, (short) 42).putShort(state + 0x1a, (short) 35);
        data.putFloat(state + 0x20, 10_000).putFloat(state + 0x24, 260_080).putFloat(state + 0x28, 255);
        data.put(state + 0x32, (byte) 0x14).put(state + 0x33, (byte) 15);
        data.putInt(state + 0x34, COLORS).putInt(state + 0x38, FLAGS);
        data.putShort(state + 0x3c, (short) 43).put(state + 0x3e, (byte) 16);
        data.putShort(at(BASE), (short) 8).putShort(at(BASE) + 2, (short) 64);
        data.putFloat(at(BASE + 0x110), .25f).putFloat(at(BASE + 0x114), .75f);
        data.put(at(FLAGS), (byte) 1).put(at(FLAGS) + 7, (byte) 2);
        data.putInt(at(COLORS) + 7 * 0x200 + 0x10, 0x80604020);
        return data;
    }

    private static int at(int address) { return 16 + address - BASE; }

    private static ByteBuffer bytes(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }
}
