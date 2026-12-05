package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterCoverage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

class RilgarSeaMediaTest {
    private static final int BASE = 0x1cb280;
    private static final int STATE = 0x211b20;
    private static final int FLAGS = STATE + 0x40;
    private static final int COLORS = FLAGS + 32;
    private static final int DATA_END = at(COLORS) + 30 * 0x200;
    private static final int CLASS_TABLE = DATA_END + 2 * 20 + 16;
    private static final int TEXT_ADDRESS = 0x2775c8;
    private static final int TEXT_OFFSET = CLASS_TABLE + 36 + 2 * 20 + 16;

    @Test
    void frameCensusPinsBothStoredComponentsAndFrameOrder() throws Exception {
        var stored = new byte[2 * 5120];
        stored[0] = 4;
        stored[4096] = 5;
        stored[5120] = 6;
        stored[9216] = 7;
        var hash = MessageDigest.getInstance("SHA-256");
        hash.update(stored, 0, 5120);
        byte[] firstHash = hash.digest();
        hash.update(stored, 5120, 5120);
        byte[] secondHash = hash.digest();
        hash.update(firstHash);
        String census = HexFormat.of().formatHex(hash.digest(secondHash));
        var first = new Rac1LiquidGridImage.Frame(stored, 0, 4096);
        var second = new Rac1LiquidGridImage.Frame(stored, 5120, 9216);
        RilgarSeaMedia.verifyStoredFrames(List.of(first, second), census);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.verifyStoredFrames(List.of(second, first), census));
        for (int changed : List.of(0, 4096)) {
            stored[changed] ^= 1;
            var changedFrame = new Rac1LiquidGridImage.Frame(stored, 0, 4096);
            assertThrows(AssetFormatException.class,
                    () -> RilgarSeaMedia.verifyStoredFrames(List.of(changedFrame, second), census));
            stored[changed] ^= 1;
        }
    }

    @Test
    void retainsOnlyEnabledBayBlocksWithOriginalStripOrderUvColorAndFrameReferences() throws Exception {
        var sea = RilgarSeaMedia.decode(overlay(), List.of(3, 5));
        assertEquals(List.of(0, 7), sea.blocks().stream().map(Rac1LiquidGrid.Block::id).toList());
        var strip = sea.blocks().getLast().strip();
        assertEquals(124, strip.size());
        assertEquals(new Rac1LiquidGrid.Vertex(240, 150, .25f, .75f, 0x80604020), strip.getFirst());
        assertEquals(new Rac1LiquidGrid.Vertex(210, 180, 0, 0, 0), strip.get(1));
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
    void requiresClass879AndItsExpectedNtscCallSites() {
        var wrongUpdate = overlay().putInt(CLASS_TABLE + 4, 0x3175d8);
        var missing = overlay().putInt(CLASS_TABLE, 831);
        var duplicate = overlay().putInt(CLASS_TABLE + 12, 879).putInt(CLASS_TABLE + 16, 0x316110)
                .putInt(CLASS_TABLE + 24, -1);
        var unterminated = overlay().putInt(CLASS_TABLE + 12, 831);
        var differentStrip = overlay().putInt(textAt(0x2ce864), jal(0x2775c8));
        for (var input : List.of(wrongUpdate, missing, duplicate, unterminated, differentStrip)) {
            assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(input, List.of()));
        }
    }

    @Test
    void palDecodesItsOwnVerifiedFeedAndRefusesUnpinnedOrCrossEditionMedia() throws Exception {
        var pal = RilgarSeaMedia.requireEdition(Rac1DiscRevision.PAL_V2_00);
        assertEquals(0x1cb580, pal.feed().order());
        assertEquals(0x1cb690, pal.feed().st());
        assertEquals("9bcf6a8f160b7149694620e537e34a165f8e14ca20bc643e6a216a3e9bb5d750", pal.feed().orderSha256());
        assertEquals("5e9594dae50065df4174d7df246df4aaf3fc50b3150f1360bd38ca8a90b5b065", pal.feed().stSha256());
        assertEquals("5cc7f71eb464de4bb7ad9c0356a7fe564e4e9ea0df09364c54f495d0dc2c12e6", pal.feed().flagsSha256());

        var input = palOverlay();
        var sections = Rac1LevelWater.overlay(input);
        var ids = List.of(11, 12, 27);
        // Generated data cannot match the retail hashes. Pin this fixture independently and
        // exercise the same edition decoder with the PAL addresses and controller call sites.
        var fixture = new RilgarSeaMedia.Edition(pal.descriptor(), pal.update(), pal.calls(),
                new RilgarSeaMedia.Identity(input.limit(), sha256(input), 0x219000, 0x219510,
                        sha256(sections.get(3).data()), null, null),
                new RilgarSeaMedia.Feed(pal.feed().order(), pal.feed().st(),
                        sha256(Rac1LevelWater.section(sections, 0x1cb580, 248)),
                        sha256(Rac1LevelWater.section(sections, 0x1cb690, 992)),
                        sha256(Rac1LevelWater.section(sections, 0x211e40, 30))));
        var sea = RilgarSeaMedia.decode(input, ids, fixture);
        assertEquals(30, sea.blocks().size());
        assertEquals(new Rac1LiquidGrid.Vertex(-230, -220, .25f, .75f, 0x80604020),
                sea.blocks().getFirst().strip().getFirst());
        assertEquals(60f, sea.initialHeight());
        assertEquals(15, sea.animation().ticksPerFrame());
        assertEquals(new TextureKey(TextureTable.FX, 43), sea.animation().frames().getFirst());
        assertEquals(new TextureKey(TextureTable.FX, 58), sea.animation().frames().getLast());
        assertEquals(ids, sea.cameraExclusionCuboids());

        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(bytes(0), ids, pal));
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(overlay(), ids, pal));
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(input, ids, pal));
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(input, ids));
        var feed = fixture.feed();
        var mismatch = new RilgarSeaMedia.Edition(fixture.descriptor(), fixture.update(), fixture.calls(), fixture.identity(),
                new RilgarSeaMedia.Feed(feed.order(), feed.st(), feed.orderSha256(), pal.feed().stSha256(), feed.flagsSha256()));
        var failure = assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.decode(input, ids, mismatch));
        assertTrue(failure.getMessage().contains("Unverified Rilgar sea order, ST or block flags"));
    }

    @Test
    void rangePreparationUsesAuthoredCentersAndRuntimeHeight() throws Exception {
        var sea = RilgarSeaMedia.decode(overlay(), List.of(11));
        assertEquals(List.of(0, 7), sea.grid().blocksInRange(105, 45, 72, 60)
                .stream().map(Rac1LiquidGrid.Block::id).toList());
        assertEquals(List.of(0), sea.grid().blocksInRange(105, 45, 460, 61)
                .stream().map(Rac1LiquidGrid.Block::id).toList());
        assertEquals(List.of(), sea.grid().blocksInRange(105, 45, 460, 60));
        assertEquals(List.of(), sea.grid().blocksInRange(105, Float.NaN, 72, 60));
    }

    @Test
    void sharedStripAssemblyAcceptsDifferentGridShapeAndAlreadyScaledSt() throws Exception {
        var flags = bytes(2).put(1, (byte) 1);
        var colors = bytes(2 * Rac1LiquidGrid.COLOR_BLOCK_BYTES).putInt(0x210, 0x80607080);
        var order = bytes(Rac1LiquidGrid.ORDER_BYTES).putShort(0, (short) 16);
        var st = bytes(Rac1LiquidGrid.ST_BYTES).putFloat(0, 3.5f).putFloat(4, -2f);
        var grid = Rac1LiquidGrid.decode(100, 200, 30, 2, 4, 7, 14, 25, flags, colors, order, st);
        assertEquals(1, grid.blocks().size());
        var block = grid.blocks().getFirst();
        assertEquals(1, block.id());
        assertEquals(107, block.centerX());
        assertEquals(242, block.centerY());
        assertEquals(new Rac1LiquidGrid.Vertex(104, 228, 3.5f, -2f, 0x80607080), block.strip().getFirst());
        assertThrows(AssetFormatException.class, () -> Rac1LiquidGrid.decode(
                100, 200, 30, 2, 4, 7, 14, 25, flags, colors, order, bytes(Rac1LiquidGrid.ST_BYTES - 4)));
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

        var coverage = Rac1LevelWater.coverage(Rac1ArtLevel.RILGAR_RACE_COURSE, false);
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID, coverage.get(879));
        assertEquals(WaterCoverage.MASKED_RIPPLE_COVERAGE_ONLY, coverage.get(831));
        assertEquals(WaterCoverage.UNSUPPORTED_LIQUID_GRID,
                Rac1LevelWater.coverage(Rac1ArtLevel.ARIDIA, false).get(854));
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
        var digest = MessageDigest.getInstance("SHA-256");
        digest.update(gameplay.array(), box, 128);
        String pin = HexFormat.of().formatHex(digest.digest());
        RilgarSeaMedia.verifyCuboids(gameplay, List.of(0), pin);
        assertTrue(cameraGate.contains(10, 20, 30));
        assertTrue(cameraGate.contains(7, 22, 34));
        assertFalse(cameraGate.contains(10, 22.01f, 30));
        gameplay.putFloat(box + 0x50, .25f);
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.verifyCuboids(gameplay, List.of(0), pin));
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.cameraExclusions(gameplay, List.of(0)));
        assertTrue(RilgarSeaMedia.supports(Rac1DiscRevision.NTSC_U_V1_00));
        assertTrue(RilgarSeaMedia.supports(Rac1DiscRevision.PAL_V2_00));
        assertThrows(AssetFormatException.class, () -> RilgarSeaMedia.requireEdition(null));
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
        var data = bytes(textAt(0x316150));
        section(data, 0, BASE, DATA_END - 16);
        section(data, DATA_END, 0x190000, 4);
        section(data, DATA_END + 20, 0x190010, 4);
        section(data, CLASS_TABLE - 16, 0x190020, 36);
        section(data, CLASS_TABLE + 36, 0x190050, 4);
        section(data, CLASS_TABLE + 56, 0x190060, 4);
        section(data, TEXT_OFFSET - 16, TEXT_ADDRESS, data.limit() - TEXT_OFFSET);
        data.putInt(CLASS_TABLE, 879).putInt(CLASS_TABLE + 4, 0x316110).putInt(CLASS_TABLE + 12, -1);
        data.putInt(textAt(0x316148), jal(0x2ce110)).putInt(textAt(0x3160e4), jal(0x2ce830));
        data.putInt(textAt(0x2ce83c), jal(0x2ce130)).putInt(textAt(0x2ce85c), jal(0x2775c8));
        data.putInt(textAt(0x2ce864), jal(0x277900)).putInt(textAt(0x2ce86c), jal(0x2ce720));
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

    private static ByteBuffer palOverlay() {
        int base = 0x1cb580, descriptor = 0x211e60, flags = 0x211e40, colors = 0x20e240;
        int dataEnd = 16 + descriptor + 0x40 - base;
        int table = dataEnd + 2 * 20 + 16, tableSize = 0x528;
        int text = table + tableSize + 2 * 20 + 16, textAddress = 0x228490;
        var data = bytes(1_905_144);
        section(data, 0, base, dataEnd - 16);
        section(data, dataEnd, 0x190000, 4);
        section(data, dataEnd + 20, 0x190010, 4);
        section(data, table - 16, 0x219000, tableSize);
        section(data, table + tableSize, 0x21a000, 4);
        section(data, table + tableSize + 20, 0x21a010, 4);
        section(data, text - 16, textAddress, data.limit() - text);
        data.putInt(table + 0x510, 879).putInt(table + 0x514, 0x3175d8).putInt(table + 0x51c, -1);
        data.putInt(text + 0x317708 - textAddress, jal(0x228490));
        data.putInt(text + 0x31758c - textAddress, jal(0x28acd8));
        data.putInt(text + 0x3175ac - textAddress, jal(0x2cfa68));
        data.putInt(text + 0x2cfa8c - textAddress, jal(0x22dde8));
        int state = 16 + descriptor - base;
        data.putFloat(state, -260).putFloat(state + 4, -220).putFloat(state + 8, 60).putFloat(state + 0xc, 160_000);
        data.putFloat(state + 0x10, 30).putFloat(state + 0x14, 30);
        data.putShort(state + 0x18, (short) 42).putShort(state + 0x1a, (short) 35);
        data.putFloat(state + 0x20, 10_000).putFloat(state + 0x24, 260_080).putFloat(state + 0x28, 255);
        data.put(state + 0x32, (byte) 0x14).put(state + 0x33, (byte) 15);
        data.putInt(state + 0x34, colors).putInt(state + 0x38, flags);
        data.putShort(state + 0x3c, (short) 43).put(state + 0x3e, (byte) 16);
        data.putShort(16, (short) 8);
        data.putFloat(16 + 0x110, .25f).putFloat(16 + 0x114, .75f);
        data.putInt(16 + colors - base + 0x10, 0x80604020);
        for (int i = 0; i < 30; i++) data.put(16 + flags - base + i, (byte) 1);
        return data;
    }

    private static String sha256(ByteBuffer data) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        digest.update(data.duplicate());
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void section(ByteBuffer data, int at, int address, int length) {
        data.putInt(at, address).putInt(at + 4, length).putInt(at + 8, 1).putInt(at + 12, 1);
    }

    private static int jal(int address) { return 0x0c000000 | address >>> 2; }

    private static int textAt(int address) { return TEXT_OFFSET + address - TEXT_ADDRESS; }

    private static int at(int address) { return 16 + address - BASE; }

    private static ByteBuffer bytes(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }
}
