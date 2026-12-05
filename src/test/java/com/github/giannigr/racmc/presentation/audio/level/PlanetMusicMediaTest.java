package com.github.giannigr.racmc.presentation.audio.level;

import static com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables.SECTOR_SIZE;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PlanetMusicMediaTest {
    private static final NovalisMusicBox.Request EXTERIOR = new NovalisMusicBox.Request(0, 8);
    private static final NovalisMusicBox.Request SIDE_PROGRAM = new NovalisMusicBox.Request(4, 7);
    private static final NovalisMusicBox.Request ARIDIA_ALTERNATE = new NovalisMusicBox.Request(2, 6);

    private record Row(Vec3 center, Vec3 x, Vec3 y, Vec3 z, NovalisMusicBox.Request negative,
                       NovalisMusicBox.Request positive) {}

    // Synthetic volumes include shear and tilt. Rilgar's second local X points up, not along the ground.
    private static final List<Row> ARIDIA_ROWS = List.of(
            new Row(new Vec3(140, 228, 35), new Vec3(-0.9, 0.1, 0), new Vec3(-0.2, -0.25, 0),
                    new Vec3(0, 0, 0.2), EXTERIOR, SIDE_PROGRAM),
            new Row(new Vec3(193, 126, 29), new Vec3(0.25, -0.9, 0), new Vec3(0.1, 0.03, 0),
                    new Vec3(0, 0, 0.2), EXTERIOR, ARIDIA_ALTERNATE),
            new Row(new Vec3(254, 143, 37), new Vec3(-0.6, 0.7, -0.01), new Vec3(-0.08, -0.06, -0.003),
                    new Vec3(-0.002, 0, 0.08), ARIDIA_ALTERNATE, EXTERIOR));
    private static final List<Row> RILGAR_ROWS = List.of(
            new Row(new Vec3(232, 266, 17), new Vec3(-2.3, 0.01, 0), new Vec3(-0.003, -0.45, 0),
                    new Vec3(0, 0, 0.43), EXTERIOR, SIDE_PROGRAM),
            new Row(new Vec3(253, 238, 89), new Vec3(0, 0, 1), new Vec3(0.15, -0.15, 0),
                    new Vec3(0.16, 0.16, 0), SIDE_PROGRAM, EXTERIOR));

    @ParameterizedTest
    @EnumSource(Rac1DiscRevision.class)
    void acceptsOnlyTheSurveyedTrackTableAndGameplayExtent(Rac1DiscRevision revision) throws Exception {
        boolean pal = revision == Rac1DiscRevision.PAL_V2_00;
        checkHeader(PlanetMusicMedia.ARIDIA, revision, 2, pal ? 1_910_937 : 1_910_559, pal ? 258 : 257,
                pal ? 1_550_979 : 1_550_994, new int[]{0, 48, 1442, 1530, 3018, 3097, 4673, 4747, 4821});
        checkHeader(PlanetMusicMedia.RILGAR, revision, 5, pal ? 1_937_808 : 1_937_447, 282,
                pal ? 1_564_988 : 1_565_003, new int[]{0, 84, 1509, 1546, 2728, 2770, 4195, 4269, 4343});
    }

    private static void checkHeader(PlanetMusicMedia planet, Rac1DiscRevision revision, int id, int gameplaySector,
                                    int gameplaySectors, int firstTrack, int[] relativeSectors) throws Exception {
        var edition = planet.edition(revision);
        var header = ByteBuffer.allocate(5 * SECTOR_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0, id).putInt(4, Rac1LevelHeader.HEADER_SIZE).putInt(8, 42).putInt(12, 1);
        int field = revision == Rac1DiscRevision.PAL_V2_00 ? 0x18 : 0x10;
        header.putInt(field, gameplaySector).putInt(field + 4, gameplaySectors);
        for (int i = 0; i < relativeSectors.length; i++) header.putInt(0x148 + 4 * i, firstTrack + relativeSectors[i]);
        long limit = (gameplaySector + (long) gameplaySectors) * SECTOR_SIZE;
        assertArrayEquals(Arrays.stream(relativeSectors).mapToLong(lba -> (firstTrack + (long) lba) * SECTOR_SIZE)
                .toArray(), planet.trackOffsets(header.array(), edition, limit));
        header.putInt(0, id == 2 ? 5 : 2);
        assertThrows(IOException.class, () -> planet.trackOffsets(header.array(), edition, limit));
        header.putInt(0, id);
        assertThrows(IOException.class, () -> planet.trackOffsets(header.array(), edition, limit - 1));
        header.putInt(field, gameplaySector + 1);
        assertThrows(IOException.class, () -> planet.trackOffsets(header.array(), edition, limit + SECTOR_SIZE));
        header.putInt(field, gameplaySector).putInt(0x148 + 9 * 4, firstTrack);
        assertThrows(IOException.class, () -> planet.trackOffsets(header.array(), edition, limit));
        header.putInt(0x148 + 9 * 4, 0).putInt(0x148 + 4, firstTrack);
        assertThrows(IOException.class, () -> planet.trackOffsets(header.array(), edition, limit));
    }

    @ParameterizedTest
    @EnumSource(Rac1DiscRevision.class)
    void readsBothEditionsPvarsAndRoutesAcrossFullSourceBasis(Rac1DiscRevision revision) throws Exception {
        boolean pal = revision == Rac1DiscRevision.PAL_V2_00;
        checkBoxes(PlanetMusicMedia.ARIDIA, ARIDIA_ROWS, 24, 28,
                pal ? 0x7b6c0 : 0x7b4b0, pal ? 0x932a0 : 0x93090, pal ? 0x94870 : 0x94660);
        checkBoxes(PlanetMusicMedia.RILGAR, RILGAR_ROWS, 30, 36,
                pal ? 0x7c7d0 : 0x7c5b0, pal ? 0xa7a80 : 0xa7860, pal ? 0xaa810 : 0xaa5f0);
    }

    private static void checkBoxes(PlanetMusicMedia planet, List<Row> rows, int count, int firstPvar,
                                   int sounds, int table, int data) throws Exception {
        var gameplay = ByteBuffer.allocate(data + 512).order(ByteOrder.LITTLE_ENDIAN);
        gameplay.putInt(0x0c, sounds).putInt(0x54, table).putInt(0x58, data).putInt(sounds, count);
        int first = sounds + 0x10 + (count - rows.size()) * 0x90;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int at = first + i * 0x90;
            int pvar = firstPvar + i;
            int config = data + 16 * i;
            gameplay.putShort(at, (short) 6).putInt(at + 8, pvar);
            put(gameplay, at + 0x40, row.center());
            put(gameplay, at + 0x50, new Vec3(row.x().x, row.y().x, row.z().x));
            put(gameplay, at + 0x60, new Vec3(row.x().y, row.y().y, row.z().y));
            put(gameplay, at + 0x70, new Vec3(row.x().z, row.y().z, row.z().z));
            gameplay.putInt(table + pvar * 8, 16 * i).putInt(table + pvar * 8 + 4, 16);
            gameplay.putInt(config, row.negative().track()).putInt(config + 4, row.positive().track())
                    .putShort(config + 12, (short) row.negative().stinger())
                    .putShort(config + 14, (short) row.positive().stinger());
        }
        var boxes = planet.boxes(gameplay);
        assertEquals(rows.size(), boxes.size());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            var box = boxes.get(i);
            assertEquals(world(planet, row.center()), box.center());
            var step = new Vec3(0.2, 0.4, 0.6);
            var local = box.local(world(planet, row.center().add(step)));
            assertEquals(row.x().dot(step), local.x, 1e-6);
            assertEquals(row.y().dot(step), local.y, 1e-6);
            assertEquals(row.z().dot(step), local.z, 1e-6);

            var xAxis = row.y().cross(row.z());
            xAxis = xAxis.scale(1.05 / row.x().dot(xAxis));
            var route = new NovalisMusicRoute(boxes);
            assertNull(route.sample(box.center()).request());
            assertEquals(row.negative(), route.sample(world(planet, row.center().subtract(xAxis))).request());
            assertNull(route.sample(box.center()).request());
            assertEquals(row.positive(), route.sample(world(planet, row.center().add(xAxis))).request());
        }

        gameplay.putShort(data + 14, (short) 6);
        assertThrows(IOException.class, () -> planet.boxes(gameplay));
        gameplay.putShort(data + 14, (short) rows.getFirst().positive().stinger())
                .putInt(table + firstPvar * 8, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> planet.boxes(gameplay));
        gameplay.putInt(table + firstPvar * 8, 0).putFloat(first + 0x60, Float.NaN);
        assertThrows(IOException.class, () -> planet.boxes(gameplay));
        gameplay.putFloat(first + 0x60, (float) rows.getFirst().x().y).putInt(data + 8, 1);
        assertThrows(IOException.class, () -> planet.boxes(gameplay));
        gameplay.putInt(data + 8, 0).putShort(data + 12, (short) -1);
        assertThrows(IOException.class, () -> planet.boxes(gameplay));
        gameplay.putShort(data + 12, (short) rows.getFirst().negative().stinger());

        if (planet == PlanetMusicMedia.RILGAR) {
            gameplay.putInt(data + 4, 2);
            assertThrows(IOException.class, () -> planet.boxes(gameplay), "Race opening stays held");
            gameplay.putInt(data + 4, 3);
            assertThrows(IOException.class, () -> planet.boxes(gameplay), "Race loop stays held");
            gameplay.putInt(data + 4, 4).putShort(data + 14, (short) 6);
            assertThrows(IOException.class, () -> planet.boxes(gameplay), "Race cue stays held");
            gameplay.putShort(data + 14, (short) 7);
        }
        // A structurally valid class-6 row with the original PVAR is still not the surveyed row.
        gameplay.put(first - 0x90, gameplay, first, 0x90).putShort(first, (short) 0);
        assertThrows(IOException.class, () -> planet.boxes(gameplay));
    }

    private static void put(ByteBuffer bytes, int at, Vec3 vector) {
        bytes.putFloat(at, (float) vector.x).putFloat(at + 4, (float) vector.y).putFloat(at + 8, (float) vector.z);
    }

    private static Vec3 world(PlanetMusicMedia planet, Vec3 source) {
        return planet == PlanetMusicMedia.ARIDIA ? AridiaLevel.sourceToWorld(source.x, source.y, source.z)
                : RilgarCourseTransform.sourceToWorld(source.x, source.y, source.z);
    }
}
