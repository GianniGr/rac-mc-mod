package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Source geometry from the RaC1 gameplay directory's 0x74 section.
 * Disk layout: ReRAC ae1e343, rc-formats/src/volumes.rs:118–127,179–202.
 * Closure and chord use: rc-game/src/hero/boots.rs and rc-game/src/spline.rs.
 */
public final class Rac1GrindPathSource {
    private static final int DIRECTORY_BYTES = 0x90;
    private static final int POINTER = 0x74;
    private static final int HEADER_BYTES = 0x10;
    private static final int RECORD_BYTES = 0x20;
    private static final int POINT_BYTES = 0x10;

    /** Verified source identity supplied by the caller; independent of the current media lease generation. */
    public record Archive(LevelId level, String verifiedEdition) {
        public Archive {
            if (level.game() != Game.RAC1) throw new IllegalArgumentException("Expected a RaC1 archive");
            if (verifiedEdition.isBlank()) throw new IllegalArgumentException("Missing archive edition");
        }
    }

    public record Key(Archive archive, int index) {}
    public record Sphere(Point centre, float radius) {}

    /** The serialized w is the chord to the next vertex; the last chord is used for closed paths. */
    public record Vertex(Point position, float chord) {}

    /** Positions, radii and chords are in source coordinates/units. Order is the authored forward direction. */
    public record Path(Key key, Sphere sphere, boolean closed, List<Vertex> vertices) {
        public Path { vertices = List.copyOf(vertices); }
    }

    public record Table(Archive archive, List<Path> paths) {
        public Table { paths = List.copyOf(paths); }
    }

    private Rac1GrindPathSource() {}

    /**
     * Decode the full table in archive index order. An absent pointer returns Optional.empty();
     * a valid zero-count table is present, and malformed bytes throw. This is a geometry census.
     */
    public static Optional<Table> decode(Archive archive, ByteBuffer gameplay) throws AssetFormatException {
        Objects.requireNonNull(archive);
        var bytes = gameplay.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        require(fits(bytes, 0, DIRECTORY_BYTES), "Short grind path gameplay directory");
        int start = bytes.getInt(POINTER);
        if (start == 0) return Optional.empty();
        require(start >= DIRECTORY_BYTES && fits(bytes, start, HEADER_BYTES), "Invalid grind path section pointer");
        int end = bytes.limit();
        for (int field = 0; field < DIRECTORY_BYTES; field += Integer.BYTES) {
            if (field == POINTER) continue;
            int other = bytes.getInt(field);
            require(other != start, "Aliased grind path section pointer");
            if (other > start && other < end) end = other;
        }
        var section = slice(bytes, start, end - start);
        require(fits(section, 0, HEADER_BYTES), "Truncated grind path header");
        int count = section.getInt(0);
        int dataOffset = section.getInt(4);
        int dataSize = section.getInt(8);
        long tableEnd = HEADER_BYTES + (long) count * (RECORD_BYTES + Integer.BYTES);
        require(count >= 0 && fits(section, 0, tableEnd), "Invalid grind path record count");
        if (count == 0 && dataOffset == 0 && dataSize == 0) return Optional.of(new Table(archive, List.of()));
        require(dataOffset >= tableEnd && fits(section, dataOffset, dataSize), "Invalid grind path spline data extent");
        var data = slice(section, dataOffset, dataSize);

        int offsetsStart = HEADER_BYTES + count * RECORD_BYTES;
        int[] offsets = new int[count];
        for (int index = 0; index < count; index++) {
            int offset = section.getInt(offsetsStart + index * Integer.BYTES);
            require(fits(data, offset, HEADER_BYTES), "Invalid grind path spline offset at index " + index);
            offsets[index] = offset;
        }
        // Bound each spline by its next physical neighbour without changing archive index order.
        int[] physicalOrder = offsets.clone();
        Arrays.sort(physicalOrder);
        for (int index = 1; index < count; index++) {
            require(physicalOrder[index - 1] < physicalOrder[index], "Aliased grind path spline offsets");
        }
        var paths = new ArrayList<Path>(count);
        for (int index = 0; index < count; index++) {
            int offset = offsets[index];
            int next = Arrays.binarySearch(physicalOrder, offset) + 1;
            int splineEnd = next < count ? physicalOrder[next] : dataSize;
            int points = data.getInt(offset);
            require(points >= 2 && HEADER_BYTES + (long) points * POINT_BYTES <= splineEnd - offset,
                    "Invalid or overlapping grind path spline at index " + index);
            int record = HEADER_BYTES + index * RECORD_BYTES;
            var centre = point(section, record);
            float radius = section.getFloat(record + 12);
            require(Float.isFinite(radius) && radius > 0, "Invalid grind path sphere at index " + index);
            int flag = section.getInt(record + 16);
            require(flag == 0 || flag == 1, "Invalid grind path closed flag at index " + index);
            var vertices = new ArrayList<Vertex>(points);
            for (int vertex = 0; vertex < points; vertex++) {
                int at = offset + HEADER_BYTES + vertex * POINT_BYTES;
                float chord = data.getFloat(at + 12);
                require(Float.isFinite(chord) && chord >= 0, "Invalid grind path chord at index " + index);
                vertices.add(new Vertex(point(data, at), chord));
            }
            paths.add(new Path(new Key(archive, index), new Sphere(centre, radius), flag == 1, vertices));
        }
        return Optional.of(new Table(archive, paths));
    }

    private static Point point(ByteBuffer bytes, int at) throws AssetFormatException {
        float x = bytes.getFloat(at);
        float y = bytes.getFloat(at + 4);
        float z = bytes.getFloat(at + 8);
        require(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "Nonfinite grind path position");
        return new Point(x, y, z);
    }
}
