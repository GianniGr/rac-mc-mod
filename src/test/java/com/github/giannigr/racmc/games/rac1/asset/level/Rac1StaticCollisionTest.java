package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaState;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Rac1StaticCollisionTest {
    private static final int SECTOR = Rac1DiscTables.SECTOR_SIZE;
    private static final int FIRST_HEADER = 1600;
    private static final int SECOND_HEADER = 1620;
    private static final int INDEX = 0x80;
    private static final int PACKED_CORE = 0x400;
    private static final int MESH = 0x40;
    private static final int LEAF = 0x30;
    private static final Rac1CollisionProfile DEFAULT = profile(Vec3.ZERO, 1, 0, Set.of(31), false);

    @Test void selectsTwoLevelsAndAppliesDifferentTransformsAndFilters() throws Exception {
        var image = disc();
        var first = Rac1StaticCollision.read(image, 1, DEFAULT);
        assertEquals(4, first.mesh().size()); // One quad, one world duplicate, and one shared-offset quad elsewhere.
        assertEquals(MESH + 0xb0, first.census().blockBytes());
        assertEquals(3, first.census().cells());
        assertEquals(9, first.census().storedFaces());
        assertEquals(3, first.census().quads());
        assertEquals(Map.of(0x20, 2, 0x9f, 2, 31, 4), first.census().uniqueByType());
        assertEquals(List.of(31, 31, 31, 31), first.solidSurfaceTypes());
        assertEquals(2, first.waterFaces().size());
        assertEquals(0x20, first.waterFaces().getFirst().surfaceType());
        var water = first.waterFaces().getFirst().triangle();
        assertTrue(water.b().subtract(water.a()).cross(water.c().subtract(water.a())).y > 0);
        assertEquals(2.984375, water.a().y);
        assertEquals(1.984375, first.mesh().clip(new Vec3(8.5, 5, -8.5), new Vec3(8.5, 0, -8.5))
                .orElseThrow().point().y);
        assertTrue(first.mesh().clip(new Vec3(16.5, 5, -8.5), new Vec3(16.5, 0, -8.5)).isPresent());
        assertTrue(first.mesh().clip(new Vec3(12.5, 5, -8.5), new Vec3(12.5, 0, -8.5)).isEmpty());

        var transform = profile(new Vec3(30, 50, 60), .5, 90, Set.of(31), true);
        var second = Rac1StaticCollision.read(image, 2, transform);
        assertEquals(6, second.mesh().size());
        assertTrue(second.solidSurfaceTypes().contains(0x9f));
        assertEquals(51.9921875, second.mesh().clip(new Vec3(25.75, 52.2, 55.75), new Vec3(25.75, 49, 55.75))
                .orElseThrow().point().y, 1e-10);
        assertEquals(51.9921875, second.solidBounds().orElseThrow().minY, 1e-10);
        assertEquals(52.4921875, second.solidBounds().orElseThrow().maxY, 1e-10);
        var secondAtFirstTransform = Rac1StaticCollision.read(image, 2, DEFAULT);
        assertEquals(3.984375, secondAtFirstTransform.solidBounds().orElseThrow().minY);
        assertNotEquals(first.geometrySha256(), second.geometrySha256());
        assertNotEquals(second.geometrySha256(), secondAtFirstTransform.geometrySha256());
        assertEquals(first.geometrySha256(), Rac1StaticCollision.read(image, 1, DEFAULT).geometrySha256());
        var waterOnly = Rac1StaticCollision.read(image, 1, profile(Vec3.ZERO, 1, 0, Set.of(12), false));
        assertEquals(0, waterOnly.mesh().size());
        assertTrue(waterOnly.solidBounds().isEmpty());
        assertEquals(first.waterFaces(), waterOnly.waterFaces());
        assertNotEquals(first.geometrySha256(), waterOnly.geometrySha256());
    }

    @Test void rejectsBadArchiveIdentityRangesAndWad() throws Exception {
        var image = disc();
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, -1, DEFAULT));
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, 19, DEFAULT));
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, 3, DEFAULT));
        assertTrue(image.reads <= 1);
        image.data.putInt(FIRST_HEADER * SECTOR, 2);
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, 1, DEFAULT));
        int base = (FIRST_HEADER + 5) * SECTOR;
        image.data.putInt(FIRST_HEADER * SECTOR, 1);
        image.data.putInt(base + 0x10, Integer.MAX_VALUE);
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, 1, DEFAULT));
        image.data.putInt(base + 0x10, INDEX);
        image.data.putInt(base + 0x18, PACKED_CORE).putInt(base + 0x1c, 16);
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, 1, DEFAULT));
        image.data.putInt(base + 0x1c, 0);
        int size = image.data.getInt(base + INDEX + 0x8c);
        image.data.putInt(base + INDEX + 0x8c, Integer.MAX_VALUE);
        assertThrows(AssetFormatException.class, () -> Rac1StaticCollision.read(image, 1, DEFAULT));
        image.data.putInt(base + INDEX + 0x8c, size);
        image.data.put(base + PACKED_CORE, (byte) 'X');
        assertThrows(WadFormatException.class, () -> Rac1StaticCollision.read(image, 1, DEFAULT));
    }

    @Test void keepsOptInContactFacesOutOfSolidCollisionAndWater() throws Exception {
        int firstLeafType = MESH + LEAF + 4 + 8 * 4 + 11;
        var fixture = block(0).put(firstLeafType, (byte) 0x83);
        var plain = Rac1CollisionTree.decode(fixture, DEFAULT);
        var flagged = Rac1CollisionTree.decode(fixture,
                new Rac1CollisionProfile(DEFAULT.transform(), Set.of(31), true));
        var tracked = Rac1CollisionTree.decode(fixture,
                new Rac1CollisionProfile(DEFAULT.transform(), Set.of(31), true, Set.of(3)));
        assertEquals(plain.waterFaces(), tracked.waterFaces());
        assertEquals(flagged.solidSurfaceTypes(), tracked.solidSurfaceTypes());
        assertEquals(List.of(0x83, 0x83), tracked.contactFaces().stream()
                .map(Rac1StaticCollision.ContactFace::surfaceType).toList());
        var tagged = Rac1CollisionTree.decode(fixture,
                new Rac1CollisionProfile(DEFAULT.transform(), Set.of(31), false, Set.of(3)));
        assertTrue(tagged.contactFaces().isEmpty());
        assertEquals(plain.geometrySha256(), tagged.geometrySha256());
        assertNotEquals(flagged.geometrySha256(), tracked.geometrySha256());
        assertThrows(IllegalArgumentException.class,
                () -> new Rac1CollisionProfile(DEFAULT.transform(), Set.of(3), true, Set.of(3)));
    }

    @Test void rejectsTruncatedAndConflictingTreeRecords() {
        assertBadBlock(4, Integer.MAX_VALUE);
        assertBadBlock(4, MESH + LEAF + 16); // Leaf would cross the start of the hero section.
        assertBadBlock(MESH + 0x0c, 8); // Y node reinterpreted as X.
        assertBadBlock(MESH + 0x18, (LEAF << 8) | 2); // Second reference claims a different leaf span.
        assertBadBlock(MESH + LEAF, 0xffff); // More faces than fit.
        var malformed = block(0);
        malformed.put(MESH + LEAF + 4 + 8 * 4 + 12, (byte) 8); // Missing fourth quad corner.
        assertThrows(AssetFormatException.class, () -> Rac1CollisionTree.decode(malformed, DEFAULT));
        var outside = profile(new Vec3(30_000_000, 0, 0), 1, 0, Set.of(31), false);
        assertThrows(AssetFormatException.class, () -> Rac1CollisionTree.decode(block(0), outside));
        assertThrows(IllegalArgumentException.class, () -> profile(Vec3.ZERO, Double.NaN, 0, Set.of(31), false));
        assertThrows(IllegalArgumentException.class, () -> profile(Vec3.ZERO, 1, 361, Set.of(31), false));
        assertThrows(IllegalArgumentException.class, () -> profile(Vec3.ZERO, 1, 0, Set.of(0), true));
    }

    @Test void remainsOfflineWithoutASelection(@TempDir Path temp) throws Exception {
        Path selection = temp.resolve("unused.properties");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), selection)) {
            media.start();
            assertEquals(Rac1MediaState.UNCONFIGURED, media.state());
            assertEquals(NovalisLevel.WORLD_ORIGIN, NovalisLevel.EXTERIOR_COLLISION.transform()
                    .sourceToWorld(NovalisLevel.SOURCE_ORIGIN.x, NovalisLevel.SOURCE_ORIGIN.y,
                            NovalisLevel.SOURCE_ORIGIN.z));
            assertThrows(IOException.class, () -> media.lease(null, ""));
            assertFalse(Files.exists(selection));
        }
    }

    private static void assertBadBlock(int field, int value) {
        var malformed = block(0).putInt(field, value);
        assertThrows(AssetFormatException.class, () -> Rac1CollisionTree.decode(malformed, DEFAULT));
    }

    private static Rac1CollisionProfile profile(Vec3 origin, double scale, double turn, Set<Integer> types,
            boolean includeBit7) {
        return new Rac1CollisionProfile(new Rac1CollisionProfile.Transform(Vec3.ZERO, origin, scale, turn),
                types, includeBit7);
    }

    private static MemoryDisc disc() {
        var image = new MemoryDisc();
        int toc = Rac1DiscTables.TOC_SECTOR * SECTOR;
        image.data.putInt(toc, 1).putInt(toc + 4, Rac1DiscTables.TOC_SIZE);
        writeLevel(image.data, toc, 1, FIRST_HEADER, block(0));
        writeLevel(image.data, toc, 2, SECOND_HEADER, block(2));
        return image;
    }

    private static void writeLevel(ByteBuffer data, int toc, int id, int headerSector, ByteBuffer block) {
        int header = headerSector * SECTOR;
        int base = header + 5 * SECTOR;
        data.putInt(toc + Rac1DiscTables.LEVEL_TABLE_OFFSET + id * 8, headerSector);
        data.putInt(header, id).putInt(header + 4, Rac1LevelHeader.HEADER_SIZE);
        data.putInt(header + 8, headerSector + 5).putInt(header + 12, 1);
        int collisionAt = 0x40;
        byte[] core = new byte[collisionAt + block.capacity() + 16];
        System.arraycopy(block.array(), 0, core, collisionAt, block.capacity());
        byte[] wad = wad(core);
        data.putInt(base + 0x10, INDEX).putInt(base + 0x14, 0x100);
        data.putInt(base + 0x50, PACKED_CORE).putInt(base + 0x54, wad.length);
        int index = base + INDEX;
        data.putInt(index + 0x14, collisionAt);
        // The next block is a shrub, so neither the trailing bytes nor its pointer are collision.
        data.putInt(index + 0x28, 1).putInt(index + 0x2c, 0xc0);
        data.putInt(index + 0xc0, collisionAt + block.capacity());
        data.putInt(index + 0x88, wad.length).putInt(index + 0x8c, core.length);
        data.put(base + PACKED_CORE, wad);
    }

    private static ByteBuffer block(int lift) {
        var block = ByteBuffer.allocate(MESH + 0xb0).order(ByteOrder.LITTLE_ENDIAN);
        block.putInt(0, MESH);
        block.putShort(MESH + 2, (short) 1).putShort(MESH + 4, (short) 2); // Z points to byte 8.
        block.putShort(MESH + 8, (short) 2).putShort(MESH + 10, (short) 1).putInt(MESH + 12, 0x10);
        block.putShort(MESH + 16, (short) 2).putShort(MESH + 18, (short) 3);
        block.putInt(MESH + 20, LEAF << 8 | 4).putInt(MESH + 24, 0x70 << 8 | 4)
                .putInt(MESH + 28, LEAF << 8 | 4);
        leaf(block, LEAF, 2, lift, false);
        leaf(block, 0x70, 3, lift, true);
        return block;
    }

    private static void leaf(ByteBuffer block, int offset, int cellX, int lift, boolean rotated) {
        int start = MESH + offset;
        block.putShort(start, (short) 3).put(start + 2, (byte) 8).put(start + 3, (byte) 1);
        int at = start + 4;
        for (int height : new int[] {127 + 64 * lift, 191 + 64 * lift}) {
            for (int[] xy : new int[][] {{8, 8}, {8, 10}, {10, 10}, {10, 8}}) {
                int x = (xy[0] - (4 * cellX + 2)) * 16;
                int y = (xy[1] - 10) * 16;
                int z = height - 128;
                block.putInt(at, (z & 0xfff) << 20 | (y & 0x3ff) << 10 | (x & 0x3ff));
                at += 4;
            }
        }
        // Rotate by two corners to retain the diagonal, but change the face record's initial vertex.
        byte[] records = rotated
                ? new byte[] {2, 3, 0, 31, 5, 6, 4, 0x20, 5, 6, 4, (byte) 0x9f, 1}
                : new byte[] {0, 1, 2, 31, 4, 5, 6, 0x20, 4, 5, 6, (byte) 0x9f, 3};
        block.put(at, records);
    }

    private static byte[] wad(byte[] plain) {
        var packets = new ByteArrayOutputStream();
        for (int at = 0; at < plain.length; at += 128) {
            int count = Math.min(128, plain.length - at);
            if (at > 0) packets.writeBytes(new byte[] {0x11, 0, 0});
            packets.write(0);
            packets.write(count - 18);
            packets.write(plain, at, count);
        }
        return ByteBuffer.allocate(16 + packets.size()).order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[] {'W', 'A', 'D'}).putInt(16 + packets.size()).position(16)
                .put(packets.toByteArray()).array();
    }

    private static final class MemoryDisc implements Rac1DiscImage {
        final ByteBuffer data = ByteBuffer.allocate(1640 * SECTOR).order(ByteOrder.LITTLE_ENDIAN);
        int reads;

        @Override public Rac1DiscRevision revision() { return Rac1DiscRevision.NTSC_U_V1_00; }
        @Override public Path sourcePath() { throw new AssertionError("Unexpected path access"); }
        @Override public long imageSizeBytes() { return data.capacity(); }
        @Override public List<String> listFilePaths() { throw new AssertionError("Unexpected file listing"); }
        @Override public byte[] readFile(String path, long limit) { throw new AssertionError("Unexpected file read"); }
        @Override public InputStream openFile(String path) { throw new AssertionError("Unexpected file stream"); }
        @Override public void close() {}

        @Override public byte[] readBytes(long offset, int length) {
            reads++;
            assertTrue(offset >= 0 && length >= 0 && offset <= data.capacity() - length);
            return Arrays.copyOfRange(data.array(), (int) offset, (int) offset + length);
        }

        @Override public byte[] readSectors(long sector, int sectors) {
            return readBytes(sector * SECTOR, sectors * SECTOR);
        }
    }
}
