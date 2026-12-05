package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ReadOnlyBufferException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class Rac1SkyDecoderTest {
    private static final int SKY = 0x80;
    private static final int SKY_END = 0xbc0;

    @Test
    void decodesGouraudAndTexturedClustersAndKeepsFaceAndTextureSlotOrder() throws Exception {
        var core = layeredCore();
        var sky = Rac1SkyDecoder.read(Rac1ArtLevel.NOVALIS, index(core.length, SKY, SKY + SKY_END), core, gameplay())
                .sky().orElseThrow();
        assertEquals(0x1a75e3, sky.backdropRgb());
        assertFalse(sky.clearEveryFrame());
        assertEquals(List.of(0x01000000, 0, 0), sky.shells().stream().map(Shell::flags).toList());
        assertEquals(List.of(0, 0, 0x40000), sky.shells().stream().map(Shell::rotationPeriodTicks).toList());
        assertEquals(-Math.PI, sky.shells().get(2).angleRadians(0x40000), 1e-10);
        assertEquals(0, sky.shells().get(2).angleRadians(0x20000), 1e-10);
        assertEquals(OptionalInt.empty(), sky.fx().starBeforeShell());

        var dome = sky.shells().getFirst().clusters().getFirst();
        assertTrue(sky.shells().getFirst().gouraud());
        assertEquals(new Sphere(1, -2, 3, 64), dome.sphere());
        assertEquals(new Vertex((short) -32768, (short) 4, (short) 300, (short) -128), dome.vertices().getFirst());
        assertEquals(0x80, dome.vertices().getFirst().gsAlpha());
        assertEquals(List.of(new Rgba(0x4d, 0x28, 0x19, 0x80), new Rgba(0x80, 0xff, 0x3f, 0x44),
                new Rgba(0x12, 0xb7, 0x98, 0xc3)), ((GouraudColors) dome.attributes()).rgba());
        assertEquals(List.of(new Face(2, 0, 1, 0xff)), dome.faces());

        var clouds = sky.shells().get(1).clusters();
        var st = ((TextureCoordinates) clouds.getFirst().attributes()).st().getFirst();
        assertEquals(new ST(0x8001, 0xfffe), st);
        assertEquals(8 + 1 / 4096f, st.s());
        assertEquals(16 - 2 / 4096f, st.t());
        assertEquals(List.of(new Face(1, 2, 0, 2), new Face(0, 2, 1, 0), new Face(2, 1, 0, 2)),
                clouds.getFirst().faces());
        assertEquals(List.of(new Face(0, 1, 2, 1)), clouds.getLast().faces());

        assertEquals(3, sky.textures().size());
        var first = sky.textures().getFirst();
        var alias = sky.textures().getLast();
        assertNotSame(first, alias);
        assertEquals(8, first.width());
        assertEquals(4, first.height());
        assertEquals(0xc3412312, first.gsArgb(0, 0)); // index 8 uses CLUT entry 16
        assertEquals(0x80563478, first.gsArgb(1, 0)); // index 16 uses CLUT entry 8
        assertEquals(0x3f214365, first.gsArgb(1, 2)); // index 17, at the same row-major position
        assertEquals(first.rgba(), alias.rgba());
        assertEquals(0x7f102030, sky.textures().get(1).gsArgb(0, 0)); // another CLUT, same indices
        assertEquals(0x412312c3, first.rgba().getInt(0));
        assertThrows(ReadOnlyBufferException.class, () -> first.rgba().put(0, (byte) 0));
        assertThrows(UnsupportedOperationException.class, sky.shells()::clear);
        assertThrows(UnsupportedOperationException.class, dome.faces()::clear);
        Arrays.fill(core, (byte) 0);
        assertEquals(0xc3412312, first.gsArgb(0, 0));
    }

    @Test
    void rilgarBackdropAndStarMetadataAreIndependentOfTideAndExteriorArt() throws Exception {
        var core = rilgarCore();
        var gameplay = gameplay();
        var level = Rac1ArtLevel.RILGAR_RACE_COURSE;
        var sky = Rac1SkyDecoder.read(level, index(core.length, SKY, 0), core, gameplay).sky().orElseThrow();
        assertEquals(0x1a75e3, sky.backdropRgb());
        assertEquals(0x102030, Rac1LevelFog.read(gameplay).rgb());
        assertTrue(sky.clearEveryFrame());
        assertEquals(List.of(false, false), sky.shells().stream().map(Shell::gouraud).toList());
        assertEquals(List.of(0, 50_000), sky.shells().stream().map(Shell::rotationPeriodTicks).toList());
        assertEquals(Math.PI / 2, sky.shells().get(1).angleRadians(37_500), 1e-10);
        assertEquals(new Fx(List.of(0), 0, 128, OptionalInt.of(1)), sky.fx());
        var aridia = Rac1SkyDecoder.read(Rac1ArtLevel.ARIDIA, index(core.length, SKY, 0), core, gameplay)
                .sky().orElseThrow();
        assertFalse(aridia.clearEveryFrame());
        assertEquals(OptionalInt.of(2), aridia.fx().starBeforeShell());

        var sea = new RilgarSeaMedia.Sea(new Rac1LiquidGrid(59.5f, 160_000, List.of()),
                new RilgarSeaMedia.Animation(15, List.of()), new RilgarSeaMedia.Fog(10, 260, 255, 0, 0x14),
                List.of());
        var image = new Rac1LiquidGridImage(15, List.of(new Rac1LiquidGridImage.Frame(new byte[5120], 0, 4096)));
        var tide = new RilgarSeaMedia.Presentation(sea, image, List.of());
        var fog = Rac1LevelFog.read(gameplay);
        var absent = Rac1SkyDecoder.read(level, index(core.length, 0, 0), core, ByteBuffer.allocate(0));
        assertFalse(absent.malformed());
        assertTrue(absent.sky().isEmpty());
        skyBlock(core).putInt(0x18, 0); // Missing required FX list; the tide and exterior still have their data.
        var malformed = Rac1SkyDecoder.read(level, index(core.length, SKY, 0), core, gameplay);
        assertTrue(malformed.malformed());
        var priorArt = artWithTide(tide, fog, absent.sky());
        var fallbackArt = artWithTide(tide, fog, malformed.sky());
        var skyArt = artWithTide(tide, fog, Optional.of(sky));
        assertEquals(priorArt, fallbackArt);
        assertTrue(fallbackArt.sky().isEmpty());
        assertSame(tide, skyArt.rilgarSea().orElseThrow());
        assertEquals(59.5f, fallbackArt.rilgarSea().orElseThrow().sea().initialHeight());
        assertEquals(priorArt.waterCoverage(), skyArt.waterCoverage());
        assertEquals(priorArt.terrain(), skyArt.terrain());
        assertEquals(priorArt.bounds(), skyArt.bounds());
        assertEquals(priorArt.fog(), skyArt.fog());
    }

    @Test
    void rejectsTruncatedAndOverflowedSpansAndMissingPointers() throws Exception {
        var core = layeredCore();
        assertRejected(core, index(core.length, SKY, SKY + 0xb8a)); // Entire DMA span must fit the sky.
        assertRejected(Arrays.copyOf(core, SKY + 0xb8a), index(core.length, SKY, 0));
        assertRejected(core, index(core.length, SKY, SKY + 0x3f));
        assertRejected(core, index(core.length, Integer.MAX_VALUE, 0));

        int[][] invalidInts = {
                {0x10, 0}, // texture definitions
                {0x14, 0}, // texture data
                {0x20, 0}, // first shell
                {0x24, Integer.MAX_VALUE}, // overflowed shell span
                {0xa00, Integer.MAX_VALUE}, // overflowed cluster count
                {0xa20, 0}, // cluster payload
                {0xa20, Integer.MAX_VALUE},
                {0xa20, 0xb40}, // alias into another cluster's payload
                {0x80, Integer.MAX_VALUE}, // palette relative offset
                {0x84, Integer.MAX_VALUE}, // pixel relative offset
                {0x88, Integer.MAX_VALUE}, // dimension product
        };
        for (int[] mutation : invalidInts) {
            byte[] altered = core.clone();
            skyBlock(altered).putInt(mutation[0], mutation[1]);
            assertRejected(altered, index(core.length, SKY, 0));
        }

        int[][] invalidShorts = {
                {6, 9}, // too many shells
                {0xa2e, 0x20}, // valid in sky, arrays lie beyond this cluster's DMA span
                {0xa2e, 0x2f}, // DMA only copies whole quadwords
                {0xa2a, 0xffff}, // negative attribute offset
                {0xa2c, 0x7fff}, // out-of-cluster face array
        };
        for (int[] mutation : invalidShorts) {
            byte[] altered = core.clone();
            skyBlock(altered).putShort(mutation[0], (short) mutation[1]);
            assertRejected(altered, index(core.length, SKY, 0));
        }
        assertRejected(changeByte(core, 0xb40 + 36, 3), index(core.length, SKY, 0));
        assertRejected(changeByte(core, 0xb40 + 39, 3), index(core.length, SKY, 0));

        var rilgar = rilgarCore();
        skyBlock(rilgar).putInt(0x1c, 0); // Nonempty scratch needs its own valid span.
        assertRejected(rilgar, index(rilgar.length, SKY, 0));
        var badBackdrop = Rac1SkyDecoder.read(Rac1ArtLevel.NOVALIS, index(core.length, SKY, 0), core,
                gameplay().putInt(0x30, 256));
        assertTrue(badBackdrop.malformed());
        assertTrue(badBackdrop.sky().isEmpty());
    }

    private static Rac1LevelArt artWithTide(RilgarSeaMedia.Presentation tide, Rac1LevelFog fog,
                                            Optional<Rac1LevelSky> sky) {
        var bounds = new Rac1LevelArt.Bounds(1, 2, 3, 5, 6, 7);
        var terrain = List.of(new Rac1LevelArt.Fragment(4, 17,
                new Rac1LevelArt.Mesh(List.of(), List.of(), bounds)));
        return new Rac1LevelArt(Rac1ArtLevel.RILGAR_RACE_COURSE, 8, Rac1DiscRevision.NTSC_U_V1_00,
                bounds, terrain, Map.of(), List.of(), Map.of(), null, fog, List.of(),
                Optional.of(tide), Optional.empty(), Optional.empty(), sky);
    }

    private static void assertRejected(byte[] core, Rac1CoreIndex index) {
        var result = Rac1SkyDecoder.read(Rac1ArtLevel.NOVALIS, index, core, gameplay());
        assertTrue(result.malformed());
        assertTrue(result.sky().isEmpty());
    }

    private static byte[] changeByte(byte[] core, int at, int value) {
        byte[] altered = core.clone();
        skyBlock(altered).put(at, (byte) value);
        return altered;
    }

    private static Rac1CoreIndex index(int declaredSize, int sky, int next) throws Exception {
        return Rac1CoreIndex.parse(view(new byte[Rac1CoreIndex.HEADER_SIZE])
                .putInt(0x8c, declaredSize).putInt(0x10, sky).putInt(0x14, next).array());
    }

    private static ByteBuffer gameplay() {
        return view(new byte[0x60]).putInt(0, 0x30)
                .putInt(0x30, 0x1a).putInt(0x34, 0x75).putInt(0x38, 0xe3)
                .putInt(0x3c, 0x10).putInt(0x40, 0x20).putInt(0x44, 0x30)
                .putFloat(0x48, 1024).putFloat(0x4c, 4096).putFloat(0x50, 255).putFloat(0x54, 100);
    }

    private static ByteBuffer skyBlock(byte[] core) {
        return view(core).slice(SKY, core.length - SKY).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] layeredCore() {
        byte[] core = new byte[SKY + 0xc00];
        var sky = skyBlock(core);
        sky.putInt(0, 0x80818283).putShort(6, (short) 3).putShort(0xc, (short) 3);
        sky.putInt(0x10, 0x80).putInt(0x14, 0xc0);
        sky.putInt(0x20, 0xa00).putInt(0x24, 0x960).putInt(0x28, 0x9d0); // Authored order differs from file order.
        texture(sky, 0x80, 0, 0x800, 8, 4);
        texture(sky, 0x90, 0x400, 0x800, 8, 4);
        texture(sky, 0xa0, 0, 0x800, 8, 4);
        sky.putInt(0xc0 + 16 * 4, 0xc3122341).putInt(0xc0 + 8 * 4, 0x80783456)
                .putInt(0xc0 + 9 * 4, 0x3f654321).putInt(0x4c0 + 16 * 4, 0x7f302010);
        sky.put(0x8c0, (byte) 8).put(0x8c1, (byte) 16).put(0x8d1, (byte) 17);
        sky.putInt(0xa00, 1).putInt(0xa04, 0x01000000).putInt(0x960, 2);
        cluster(sky, 0xa10, 0xb00, 1);
        cluster(sky, 0x970, 0xb40, 3);
        cluster(sky, 0x990, 0xb80, 1);
        sky.putInt(0xb18, 0x8019284d).putInt(0xb1c, 0x443fff80).putInt(0xb20, 0xc398b712);
        sky.putInt(0xb58, 0xfffe8001);
        sky.putInt(0xb24, 0xff010002);
        sky.putInt(0xb64, 0x02000201).putInt(0xb68, 0x00010200).putInt(0xb6c, 0x02000102);
        sky.putInt(0xba4, 0x01020100);
        return core;
    }

    private static byte[] rilgarCore() {
        byte[] core = new byte[SKY + 0x1700];
        var sky = skyBlock(core);
        sky.putInt(0, 0x80c79057).putShort(6, (short) 2).putShort(0xa, (short) 128)
                .putShort(0xc, (short) 1).putShort(0xe, (short) 1);
        sky.putInt(0x10, 0x50).putInt(0x14, 0x80).putInt(0x18, 0x40).putInt(0x1c, 0x500);
        sky.putInt(0x20, 0x1500).putInt(0x24, 0x1540);
        texture(sky, 0x50, 0, 0x400, 4, 4);
        sky.putInt(0x80, 0x80112233).putInt(0x1500, 1).putInt(0x1540, 1);
        cluster(sky, 0x1510, 0x1600, 1);
        cluster(sky, 0x1550, 0x1640, 1);
        sky.putInt(0x1624, 0x00020100).putInt(0x1664, 0x00000201);
        return core;
    }

    private static void texture(ByteBuffer sky, int at, int palette, int pixels, int width, int height) {
        sky.putInt(at, palette).putInt(at + 4, pixels).putInt(at + 8, width).putInt(at + 12, height);
    }

    private static void cluster(ByteBuffer sky, int at, int data, int faces) {
        sky.putFloat(at, 1).putFloat(at + 4, -2).putFloat(at + 8, 3).putFloat(at + 12, 64);
        sky.putInt(at + 0x10, data).putShort(at + 0x14, (short) 3).putShort(at + 0x16, (short) faces);
        sky.putShort(at + 0x1a, (short) 24).putShort(at + 0x1c, (short) 36).putShort(at + 0x1e, (short) 48);
        sky.putShort(data, Short.MIN_VALUE).putShort(data + 2, (short) 4).putShort(data + 4, (short) 300)
                .putShort(data + 6, (short) -128).putShort(data + 8, (short) 100).putShort(data + 18, (short) 100);
    }
}
