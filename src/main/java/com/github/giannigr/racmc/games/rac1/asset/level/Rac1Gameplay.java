package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only RaC1 structural data. Class-specific link and activation meanings belong to the consumer.
 * Gameplay directory facts: Wrench 46e8043, instancemgr/gameplay.cpp. Record facts also used by
 * Rac1MobyPlacement, RilgarSewerMedia and RilgarTaxiRailSource.
 */
public final class Rac1Gameplay {
    private static final int HEADER_BYTES = 0x90;
    private static final int MOBY_BYTES = 0x78;
    private static final int CUBOID_BYTES = 0x80;
    private static final int CYLINDER_BYTES = 0x80;

    public record Point(float x, float y, float z) {}

    /** identityWord is +0x0c, and is a UID only for classes/rows for which that is independently verified. */
    public record Moby(int row, int classId, int visitFlags, int identityWord, float scale, Point pivot,
                       Point rotation, int groupIndex, int rootedWord, int parameterIndex, int mode) {}

    /** Raw words from the validated static placement. Branch operands are not resolved links. */
    public record SpawnOperands(int missionWord, int flags, int spawnIdentityWord,
                                int beforeBranchWord, int afterBranchWord) {}

    public record Cuboid(int index, Point centre, Point rotation, String sha256) {}
    public record Axes(Point x, Point y, Point z) {}
    public record Cylinder(int index, Axes axes, Point centre, Axes inverseAxes, Point rotation, String sha256) {}
    public record PathPoint(Point source, int auxiliaryWord) {}
    public record Path(int index, List<PathPoint> points, String sha256) {
        public Path { points = List.copyOf(points); }
    }

    public enum LinkState { PRESENT, AUTHORED_NONE, MISSING }

    /** MISSING means an absent block. A bad index or out-of-bounds record throws AssetFormatException. */
    public record Lookup<T>(LinkState state, Optional<T> value) {
        public Lookup {
            Objects.requireNonNull(state);
            Objects.requireNonNull(value);
            if ((state == LinkState.PRESENT) != value.isPresent()) {
                throw new IllegalArgumentException("Invalid structural lookup");
            }
        }
    }

    public static final class Parameters {
        private final ByteBuffer values;

        private Parameters(ByteBuffer values) {
            this.values = values.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        }

        public int size() { return values.limit(); }

        /** The caller decides which offsets and types are valid for its source class. */
        public int word(int offset) throws AssetFormatException {
            require(fits(values, offset, Integer.BYTES), "PVAR field extends outside its record");
            return values.getInt(offset);
        }

        public float floatWord(int offset) throws AssetFormatException {
            return Float.intBitsToFloat(word(offset));
        }

        public String sha256() { return digest(values); }
    }

    private final ByteBuffer bytes;
    private final List<Moby> mobys;

    private Rac1Gameplay(ByteBuffer bytes, List<Moby> mobys) {
        this.bytes = bytes;
        this.mobys = List.copyOf(mobys);
    }

    public static Rac1Gameplay read(Rac1MediaLease lease, Rac1ArtLevel level)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var result = decode(Rac1LevelMedia.readGameplay(lease, level), Rac1LevelProfile.of(level).mobys());
        lease.checkValid();
        return result;
    }

    static Rac1Gameplay decode(ByteBuffer source, int expectedMobys) throws AssetFormatException {
        // Callers can also decode gameplay already held by the art import without doing another media read.
        var copy = ByteBuffer.allocate(source.limit());
        copy.put(source.duplicate().position(0)).flip();
        var bytes = copy.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        require(bytes.limit() >= HEADER_BYTES, "Short gameplay directory");
        var block = block(bytes, 0x44);
        require(block != null && block.limit() >= 0x10, "Missing MOBY header");
        int count = block.getInt(0);
        require(count == expectedMobys && fits(block, 0x10, (long) count * MOBY_BYTES), "Invalid MOBY count");
        var mobys = new ArrayList<Moby>(count);
        for (int row = 0; row < count; row++) {
            int at = 0x10 + row * MOBY_BYTES;
            require(block.getInt(at) == MOBY_BYTES, "Invalid MOBY stride at row " + row);
            mobys.add(new Moby(row, block.getInt(at + 0x18), block.getInt(at + 8), block.getInt(at + 0x0c),
                    finite(block, at + 0x1c), point(block, at + 0x30), point(block, at + 0x3c),
                    block.getInt(at + 0x48), block.getInt(at + 0x4c), block.getInt(at + 0x58),
                    block.getInt(at + 0x60)));
        }
        return new Rac1Gameplay(bytes, mobys);
    }

    /** Reuse the gameplay bytes from the same verified art read, including the measured MOBY count. */
    public static Rac1Gameplay fromArt(Rac1LevelMedia media) throws AssetFormatException {
        return decode(media.gameplay(), media.profile().mobys());
    }

    public List<Moby> mobys() { return mobys; }

    Optional<Rac1GrindPathSource.Table> grindPaths(Rac1GrindPathSource.Archive archive) throws AssetFormatException {
        return Rac1GrindPathSource.decode(archive, bytes);
    }

    public SpawnOperands spawnOperands(int row) {
        var moby = mobys.get(row);
        int at = bytes.getInt(0x44) + 0x10 + row * MOBY_BYTES;
        return new SpawnOperands(bytes.getInt(at + 4), moby.visitFlags(), moby.identityWord(),
                bytes.getInt(at + 0x10), bytes.getInt(at + 0x14));
    }

    /**
     * Resolve a class-selected PVAR field as a disk placement link only when 0x50 marks it
     * for MOBY remapping. This result says nothing about whether the destination spawned.
     */
    Lookup<Moby> parameterMobyLink(int parameterIndex, int field, int raw) throws AssetFormatException {
        if (raw == -1) return absent(LinkState.AUTHORED_NONE);
        require(raw >= 0 && raw < mobys.size(), "PVAR MOBY link exceeds placement count");
        var links = block(bytes, 0x50);
        if (links == null) return absent(LinkState.MISSING);
        boolean found = false;
        for (int at = 0; fits(links, at, Integer.BYTES); at += 8) {
            int index = links.getInt(at);
            if (index < 0) return found ? present(mobys.get(raw)) : absent(LinkState.MISSING);
            require(fits(links, at, 8), "Truncated PVAR MOBY fixup");
            if (index == parameterIndex && links.getInt(at + 4) == field) {
                require(!found, "Duplicate PVAR MOBY fixup");
                found = true;
            }
        }
        throw new AssetFormatException("RaC1 level: PVAR MOBY fixup list has no terminator.");
    }

    /**
     * Serialized MOBY placement rows in authored list order. Negative table offsets mark absent
     * groups. Visit filtering, runtime remapping and agreement with {@link Moby#groupIndex()} are
     * outside this lookup.
     */
    public Lookup<List<Integer>> mobyGroup(int groupIndex) throws AssetFormatException {
        if (groupIndex == -1) return absent(LinkState.AUTHORED_NONE);
        require(groupIndex >= 0, "Invalid MOBY group index");
        var block = block(bytes, 0x48);
        if (block == null) return absent(LinkState.MISSING);
        int count = count(block, Integer.BYTES);
        require(groupIndex < count, "MOBY group index exceeds table count");
        // Native member data immediately follows the offset table (Lombyte 5497cf4,
        // load_level_gameplay.c:1194–1248; ReRAC ae1e343, scheduler.rs:58–100).
        int base = 0x10 + count * Integer.BYTES;
        int size = block.getInt(4);
        require((size & 1) == 0 && fits(block, base, size), "Invalid MOBY group member extent");
        var members = slice(block, base, size);
        int offset = block.getInt(0x10 + groupIndex * Integer.BYTES);
        if (offset < 0) return absent(LinkState.AUTHORED_NONE);
        require(groupMemberFits(members, offset), "Invalid MOBY group member offset");
        int end = size;
        for (int i = 0; i < count; i++) {
            int other = block.getInt(0x10 + i * Integer.BYTES);
            if (other > offset && other < end && groupMemberFits(members, other)) end = other;
        }
        var rows = new ArrayList<Integer>();
        for (int at = offset; at < end; at += Short.BYTES) {
            int member = Short.toUnsignedInt(members.getShort(at));
            int row = member & 0x7fff;
            require(row < mobys.size(), "MOBY group member exceeds placement count");
            rows.add(row);
            if ((member & 0x8000) != 0) return present(List.copyOf(rows));
        }
        throw new AssetFormatException("RaC1 level: MOBY group has no final member within its extent.");
    }

    private static boolean groupMemberFits(ByteBuffer members, int offset) {
        return (offset & 1) == 0 && fits(members, offset, Short.BYTES);
    }

    public Lookup<Parameters> parameters(int index) throws AssetFormatException {
        if (index == -1) return absent(LinkState.AUTHORED_NONE);
        require(index >= 0 && mobys.stream().anyMatch(moby -> moby.parameterIndex() == index),
                "PVAR index is not referenced by a static MOBY");
        var table = block(bytes, 0x54);
        var data = block(bytes, 0x58);
        if (table == null || data == null) return absent(LinkState.MISSING);
        long at = 8L * index;
        require(fits(table, at, 8), "PVAR index exceeds table extent");
        int offset = table.getInt((int) at);
        int length = table.getInt((int) at + 4);
        return present(new Parameters(slice(data, offset, length)));
    }

    public Lookup<Cuboid> cuboid(int index) throws AssetFormatException {
        if (index == -1) return absent(LinkState.AUTHORED_NONE);
        require(index >= 0, "Invalid cuboid index");
        var block = block(bytes, 0x60);
        if (block == null) return absent(LinkState.MISSING);
        int count = count(block, CUBOID_BYTES);
        require(index < count, "Cuboid index exceeds table count");
        var record = slice(block, 0x10 + index * CUBOID_BYTES, CUBOID_BYTES);
        return present(new Cuboid(index, point(record, 0x30), point(record, 0x70), digest(record)));
    }

    /** Raw distance bits at +0x50; the loader uses this only when grounding the placement. */
    public int rootedOperand(int row) {
        int at = bytes.getInt(0x44) + 0x10 + mobys.get(row).row() * MOBY_BYTES;
        return bytes.getInt(at + 0x50);
    }

    /**
     * RaC1 gameplay cylinder table at 0x68 (ReRAC ae1e343, rc-formats/src/volumes.rs).
     * The basis and centre occupy 0x00–0x3f; the inverse acts on the centre-relative point.
     */
    public Lookup<Cylinder> cylinder(int index) throws AssetFormatException {
        if (index == -1) return absent(LinkState.AUTHORED_NONE);
        require(index >= 0, "Invalid cylinder index");
        var block = block(bytes, 0x68);
        if (block == null) return absent(LinkState.MISSING);
        int count = count(block, CYLINDER_BYTES);
        require(index < count, "Cylinder index exceeds table count");
        var record = slice(block, 0x10 + index * CYLINDER_BYTES, CYLINDER_BYTES);
        return present(new Cylinder(index, axes(record, 0), point(record, 0x30),
                axes(record, 0x40), point(record, 0x70), digest(record)));
    }

    private static Axes axes(ByteBuffer bytes, int at) throws AssetFormatException {
        return new Axes(point(bytes, at), point(bytes, at + 0x10), point(bytes, at + 0x20));
    }

    public Lookup<Path> path(int index) throws AssetFormatException {
        if (index == -1) return absent(LinkState.AUTHORED_NONE);
        require(index >= 0, "Invalid path index");
        var block = block(bytes, 0x70);
        if (block == null) return absent(LinkState.MISSING);
        int count = count(block, Integer.BYTES);
        require(index < count, "Path index exceeds table count");
        int base = block.getInt(4);
        int size = block.getInt(8);
        require(base >= 0x10L + count * 4L && fits(block, base, size), "Invalid path data extent");
        var data = slice(block, base, size);
        int offset = block.getInt(0x10 + index * 4);
        require(fits(data, offset, 0x10), "Path header exceeds data extent");
        int end = size;
        for (int i = 0; i < count; i++) {
            int other = block.getInt(0x10 + i * 4);
            require(fits(data, other, 0x10), "Path header exceeds data extent");
            if (other > offset && other < end) end = other;
        }
        int points = data.getInt(offset);
        long length = 0x10L + points * 16L;
        require(points >= 0 && length <= end - offset, "Invalid path point count");
        var record = slice(data, offset, (int) length);
        var decoded = new ArrayList<PathPoint>(points);
        for (int i = 0; i < points; i++) {
            int at = 0x10 + i * 16;
            decoded.add(new PathPoint(point(record, at), record.getInt(at + 12)));
        }
        return present(new Path(index, decoded, digest(record)));
    }

    private static int count(ByteBuffer block, int stride) throws AssetFormatException {
        require(block.limit() >= 0x10, "Short gameplay table header");
        int count = block.getInt(0);
        require(count >= 0 && fits(block, 0x10, (long) count * stride), "Invalid gameplay table count");
        return count;
    }

    private static ByteBuffer block(ByteBuffer bytes, int field) throws AssetFormatException {
        int start = bytes.getInt(field);
        if (start == 0) return null;
        require(start >= HEADER_BYTES && start < bytes.limit(), "Gameplay block starts outside its container");
        int end = bytes.limit();
        for (int at = 0; at < HEADER_BYTES; at += Integer.BYTES) {
            int offset = bytes.getInt(at);
            if (offset > start && offset < end) end = offset;
        }
        return slice(bytes, start, end - start);
    }

    private static Point point(ByteBuffer bytes, int at) throws AssetFormatException {
        return new Point(finite(bytes, at), finite(bytes, at + 4), finite(bytes, at + 8));
    }

    private static float finite(ByteBuffer bytes, int at) throws AssetFormatException {
        float value = bytes.getFloat(at);
        require(Float.isFinite(value), "Nonfinite gameplay coordinate or scale");
        return value;
    }

    private static <T> Lookup<T> present(T value) {
        return new Lookup<>(LinkState.PRESENT, Optional.of(value));
    }

    private static <T> Lookup<T> absent(LinkState state) {
        return new Lookup<>(state, Optional.empty());
    }

    private static String digest(ByteBuffer bytes) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(bytes.duplicate());
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
