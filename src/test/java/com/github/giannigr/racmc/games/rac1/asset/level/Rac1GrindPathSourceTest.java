package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Archive;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Key;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Vertex;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class Rac1GrindPathSourceTest {
    static final int SECTION = 0x100;
    private static final Archive ARCHIVE = new Archive(new LevelId(Game.RAC1, 21), "synthetic edition");
    private static final Rail OPEN = new Rail(new Point(18, 2, 4), 7, false,
            List.of(new Point(18, 2, 5), new Point(15, 2, 1)));
    private static final Rail CLOSED = new Rail(new Point(-1, 8, 2), 9, true,
            List.of(new Point(0, 7, 3), new Point(3, 7, 3), new Point(3, 11, 3)));

    @Test
    void retainsArchiveOrderAndNativeDirection() throws Exception {
        var bytes = gameplay(OPEN, CLOSED);
        // Prove the decoder uses the authored value; the source float can differ by rounding.
        bytes.putFloat(spline(bytes, 0) + 0x1c, Math.nextUp(5.0f));
        bytes.position(12);
        var table = Rac1GrindPathSource.decode(ARCHIVE, bytes.asReadOnlyBuffer()).orElseThrow();
        assertEquals(12, bytes.position());
        assertEquals(ARCHIVE, table.archive());
        var open = table.paths().getFirst();
        var closed = table.paths().getLast();
        assertEquals(new Key(ARCHIVE, 0), open.key());
        assertEquals(new Key(ARCHIVE, 1), closed.key());
        assertTrue(spline(bytes, 0) > spline(bytes, 1));
        assertFalse(open.closed());
        assertTrue(closed.closed());
        assertEquals(OPEN.centre(), open.sphere().centre());
        assertEquals(OPEN.radius(), open.sphere().radius());
        assertEquals(List.of(new Vertex(OPEN.points().getFirst(), Math.nextUp(5.0f)),
                new Vertex(OPEN.points().getLast(), 5)), open.vertices());
        assertEquals(List.of(new Vertex(CLOSED.points().get(0), 3),
                new Vertex(CLOSED.points().get(1), 4), new Vertex(CLOSED.points().get(2), 5)), closed.vertices());

        assertNotEquals(open.key(), Rac1GrindPathSource.decode(new Archive(ARCHIVE.level(), "other edition"), bytes)
                .orElseThrow().paths().getFirst().key());
        assertNotEquals(open.key(), Rac1GrindPathSource.decode(
                new Archive(new LevelId(Game.RAC1, 22), ARCHIVE.verifiedEdition()), bytes)
                .orElseThrow().paths().getFirst().key());
        bytes.putInt(spline(bytes, 0) + 0x10, 0);
        assertEquals(OPEN.points().getFirst(), open.vertices().getFirst().position());
        assertThrows(UnsupportedOperationException.class, () -> open.vertices().clear());
        assertThrows(UnsupportedOperationException.class, () -> table.paths().clear());
    }

    @Test
    void distinguishesVerifiedEmptyFromAbsentAndTruncated() throws Exception {
        var bytes = Rac1LevelBytes.view(new byte[0x110]);
        assertTrue(Rac1GrindPathSource.decode(ARCHIVE, bytes).isEmpty());
        bytes.putInt(0x74, SECTION);
        assertTrue(Rac1GrindPathSource.decode(ARCHIVE, bytes).orElseThrow().paths().isEmpty());
        bytes.limit(0x10f);
        assertThrows(AssetFormatException.class, () -> Rac1GrindPathSource.decode(ARCHIVE, bytes));
    }

    @Test
    void ordinarySplineHasItsOwnDirectoryAndType() throws Exception {
        var bytes = Rac1LevelBytes.view(new byte[0x160]);
        bytes.putInt(0x44, 0x90); // empty MOBY table
        bytes.putInt(0x70, SECTION);
        bytes.putInt(SECTION, 1).putInt(SECTION + 4, 0x20).putInt(SECTION + 8, 0x30);
        writeSpline(bytes, SECTION + 0x20, OPEN);
        assertEquals(2, Rac1Gameplay.decode(bytes, 0).path(0).value().orElseThrow().points().size());
        assertTrue(Rac1GrindPathSource.decode(ARCHIVE, bytes).isEmpty());
        bytes.putInt(0x74, SECTION);
        assertThrows(AssetFormatException.class, () -> Rac1GrindPathSource.decode(ARCHIVE, bytes));
        bytes.putInt(0x70, 0);
        assertThrows(AssetFormatException.class, () -> Rac1GrindPathSource.decode(ARCHIVE, bytes));
    }

    @Test
    void boundsHeaderAndTablesToDirectorySections() {
        rejects(b -> b.limit(0x8f));
        rejects(b -> b.putInt(0x74, 0x70));
        rejects(b -> b.putInt(0x74, -1));
        rejects(b -> b.putInt(0x78, SECTION + 12));
        rejects(b -> b.putInt(0x78, b.limit() - 1));
        rejects(b -> b.putInt(SECTION, Integer.MAX_VALUE));
        rejects(b -> b.putInt(SECTION, -1));
        rejects(b -> b.putInt(SECTION + 4, 0x50));
        rejects(b -> b.putInt(SECTION + 4, Integer.MAX_VALUE));
        rejects(b -> b.putInt(SECTION + 8, -1));
        rejects(b -> b.putInt(SECTION + 8, Integer.MAX_VALUE));
    }

    @Test
    void boundsEachSplineAndRejectsSharedOrOverlappingOffsets() {
        rejects(b -> b.putInt(SECTION + 0x50, -1));
        rejects(b -> b.putInt(SECTION + 0x50, b.getInt(SECTION + 8) - 15));
        rejects(b -> b.putInt(SECTION + 0x50, 0));
        rejects(b -> b.putInt(SECTION + 0x50, 0x30));
        rejects(b -> b.putInt(spline(b, 1), Integer.MAX_VALUE));
        rejects(b -> b.putInt(spline(b, 0), 1));
    }

    @Test
    void validatesSphereClosureAndFiniteXyzw() {
        rejects(b -> b.putFloat(SECTION + 0x10, Float.NaN));
        rejects(b -> b.putFloat(SECTION + 0x1c, 0));
        rejects(b -> b.putFloat(SECTION + 0x1c, Float.POSITIVE_INFINITY));
        rejects(b -> b.putInt(SECTION + 0x20, 2));
        rejects(b -> b.putFloat(spline(b, 0) + 0x18, Float.NEGATIVE_INFINITY));
        rejects(b -> b.putFloat(spline(b, 0) + 0x1c, Float.NaN));
        rejects(b -> b.putFloat(spline(b, 1) + 0x3c, -1));
    }

    private static void rejects(Consumer<ByteBuffer> corrupt) {
        var bytes = gameplay(OPEN, CLOSED);
        corrupt.accept(bytes);
        assertThrows(AssetFormatException.class, () -> Rac1GrindPathSource.decode(ARCHIVE, bytes));
    }

    record Rail(Point centre, float radius, boolean closed, List<Point> points) {}

    static ByteBuffer gameplay(Rail... rails) {
        int dataOffset = 0x10 + 0x24 * rails.length;
        int dataSize = 0;
        for (var rail : rails) dataSize += 0x10 + 0x10 * rail.points().size();
        int dataStart = SECTION + dataOffset;
        var bytes = ByteBuffer.allocate(dataStart + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x74, SECTION);
        bytes.putInt(SECTION, rails.length).putInt(SECTION + 4, dataOffset).putInt(SECTION + 8, dataSize);
        int offset = 0;
        for (int i = rails.length - 1; i >= 0; i--) {
            var rail = rails[i];
            int record = SECTION + 0x10 + 0x20 * i;
            writePoint(bytes, record, rail.centre());
            bytes.putFloat(record + 12, rail.radius()).putInt(record + 16, rail.closed() ? 1 : 0);
            bytes.putInt(SECTION + 0x10 + 0x20 * rails.length + 4 * i, offset);
            writeSpline(bytes, dataStart + offset, rail);
            offset += 0x10 + 0x10 * rail.points().size();
        }
        return bytes;
    }

    private static int spline(ByteBuffer bytes, int index) {
        return SECTION + bytes.getInt(SECTION + 4)
                + bytes.getInt(SECTION + 0x10 + 0x20 * bytes.getInt(SECTION) + 4 * index);
    }

    private static void writeSpline(ByteBuffer bytes, int start, Rail rail) {
        bytes.putInt(start, rail.points().size());
        for (int i = 0; i < rail.points().size(); i++) {
            var point = rail.points().get(i);
            var next = rail.points().get((i + 1) % rail.points().size());
            int at = start + 0x10 + 0x10 * i;
            writePoint(bytes, at, point);
            float dx = next.x() - point.x(), dy = next.y() - point.y(), dz = next.z() - point.z();
            bytes.putFloat(at + 12, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
    }

    private static void writePoint(ByteBuffer bytes, int at, Point point) {
        bytes.putFloat(at, point.x()).putFloat(at + 4, point.y()).putFloat(at + 8, point.z());
    }
}
