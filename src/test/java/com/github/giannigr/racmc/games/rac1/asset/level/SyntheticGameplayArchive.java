package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Sparse in-memory archive with edition-shaped headers. The path is only a lease stamp marker. */
public final class SyntheticGameplayArchive implements Rac1DiscImage {
    public enum PathTable { ABSENT, EMPTY, MALFORMED, PRESENT }
    @FunctionalInterface public interface ReadHook { void run() throws IOException; }

    private static final int HEADER_SECTOR = 1600;
    private static final int BASE_SECTOR = HEADER_SECTOR + 5;
    private static final int INDEX = 0x1000;
    private static final int PATHS = 0x30000;
    private final Path marker;
    private final DiscProfile disc;
    private final Rac1ArtLevel level;
    private final Rac1LevelProfile.Archive shape;
    private final byte[] gameplay;
    private final int gs;
    private final int core;
    private final int ntscGameplay;
    private final int palGameplay;
    private final int mapping;
    public int gameplayReads;
    public int indexReads;
    public int bootReads;
    public boolean invalidBoot;
    public boolean invalidGameplayExtent;
    public ReadHook onGameplay = () -> {};

    public SyntheticGameplayArchive(Path marker, DiscProfile disc, Rac1ArtLevel level,
            PathTable table, boolean crankRows) throws Exception {
        this(marker, disc, level, table, crankRows, ignored -> {});
    }

    public SyntheticGameplayArchive(Path marker, DiscProfile disc, Rac1ArtLevel level,
            PathTable table, boolean crankRows, Consumer<ByteBuffer> placements) throws Exception {
        this(marker, disc, level, switch (table) {
            case ABSENT, MALFORMED -> ByteBuffer.allocate(0);
            case EMPTY -> Rac1GrindPathSourceTest.gameplay();
            case PRESENT -> Rac1GrindPathSourceTest.gameplay(new Rac1GrindPathSourceTest.Rail(
                    new Rac1Gameplay.Point(10, 0, 0), 4, false,
                    List.of(new Rac1Gameplay.Point(10, 0, 2), new Rac1Gameplay.Point(8, 0, 1))));
        }, table == PathTable.MALFORMED, crankRows, true, placements);
    }

    SyntheticGameplayArchive(Path marker, DiscProfile disc, ByteBuffer rails, boolean validMobys) throws Exception {
        this(marker, disc, Rac1ArtLevel.KERWAN, rails, false, false, validMobys, ignored -> {});
    }

    private SyntheticGameplayArchive(Path marker, DiscProfile disc, Rac1ArtLevel level,
            ByteBuffer rails, boolean malformedPaths, boolean crankRows, boolean validMobys,
            Consumer<ByteBuffer> placements) throws Exception {
        this.marker = marker;
        this.disc = disc;
        this.level = level;
        var profile = Rac1LevelProfile.of(level);
        shape = profile.archive(disc.revision());
        gs = INDEX + shape.indexBytes();
        core = gs + shape.gsBytes();
        ntscGameplay = BASE_SECTOR + shape.containerSectors();
        palGameplay = ntscGameplay + shape.gameplaySectors();
        mapping = palGameplay + shape.gameplaySectors();
        var plain = buffer(shape.gameplayBytes());
        if (crankRows) {
            var crankGameplay = Rac1CrankSourcesTest.novalisGameplay(profile.mobys(), true);
            plain.put(0, crankGameplay, 0, crankGameplay.limit());
        } else if (validMobys) {
            plain.putInt(0x44, 0x90).putInt(0x90, profile.mobys());
            for (int row = 0; row < profile.mobys(); row++) {
                int at = 0xa0 + row * 0x78;
                plain.putInt(at, 0x78).putInt(at + 0x58, -1);
            }
        }
        placements.accept(plain);
        if (rails.hasRemaining()) {
            int section = Rac1GrindPathSourceTest.SECTION;
            plain.putInt(0x74, PATHS).put(PATHS, rails, section, rails.limit() - section);
        }
        if (malformedPaths) plain.putInt(0x74, plain.limit() - 8);
        gameplay = wad(plain.array(), shape.gameplaySectors() * SECTOR_SIZE);
    }

    public Rac1MediaLease lease(long generation, BooleanSupplier current) throws Exception {
        // Test-only authority on generated arrays; production verification is exercised by LevelLoader.
        var stamp = Class.forName(Rac1MediaLease.class.getName() + "$Stamp");
        var read = stamp.getDeclaredMethod("read", Path.class);
        read.setAccessible(true);
        var owner = Class.forName(Rac1MediaLease.class.getName() + "$Retained");
        var retain = owner.getDeclaredConstructor(Rac1DiscImage.class, String.class, stamp, Runnable.class);
        retain.setAccessible(true);
        var retained = retain.newInstance(this, Rac1DiscIdentity.key(revision(), disc),
                read.invoke(null, marker), (Runnable) () -> {});
        var open = Rac1MediaLease.class.getDeclaredConstructor(owner, long.class, BooleanSupplier.class);
        open.setAccessible(true);
        return open.newInstance(retained, generation, current);
    }

    @Override public Path sourcePath() { return marker; }
    @Override public Rac1DiscRevision revision() { return disc.revision(); }
    @Override public long imageSizeBytes() { return disc.imageSize(); }
    @Override public List<String> listFilePaths() { return fail("No filesystem from synthetic media"); }
    @Override public InputStream openFile(String path) { return fail("No stream from synthetic media"); }
    @Override public void close() {}

    @Override public byte[] readSectors(long sector, int length) throws IOException {
        return readBytes(sector * SECTOR_SIZE, length * SECTOR_SIZE);
    }

    @Override public byte[] readBytes(long offset, int length) throws IOException {
        long base = BASE_SECTOR * (long) SECTOR_SIZE;
        if (offset == TOC_SECTOR * (long) SECTOR_SIZE) {
            return buffer(length).putInt(0, 1).putInt(4, TOC_SIZE)
                    .putInt(LEVEL_TABLE_OFFSET + 8 * level.number(), HEADER_SECTOR).array();
        }
        if (offset == HEADER_SECTOR * (long) SECTOR_SIZE) {
            return buffer(length).putInt(0, level.number()).putInt(4, Rac1LevelHeader.HEADER_SIZE)
                    .putInt(8, BASE_SECTOR).putInt(12, shape.containerSectors())
                    .putInt(16, ntscGameplay).putInt(20, shape.gameplaySectors())
                    .putInt(24, palGameplay).putInt(28, shape.gameplaySectors())
                    .putInt(32, mapping).putInt(36, shape.mappingSectors() + (invalidGameplayExtent ? 1 : 0)).array();
        }
        if (offset == base) {
            assertEquals(Rac1LevelData.HEADER_SIZE, length);
            return buffer(length).putInt(0, 0x100).putInt(4, 0x100)
                    .putInt(0x10, INDEX).putInt(0x14, shape.indexBytes())
                    .putInt(0x18, gs).putInt(0x1c, shape.gsBytes())
                    .putInt(0x50, core).putInt(0x54, shape.packedCoreBytes()).array();
        }
        if (offset == base + INDEX) {
            indexReads++;
            return buffer(length).putInt(0x8c, shape.coreBytes()).array();
        }
        if (offset == base + core) return wad(new byte[shape.coreBytes()], length);
        if (offset == base + gs || offset == mapping * (long) SECTOR_SIZE) return new byte[length];
        long selected = revision() == Rac1DiscRevision.NTSC_U_V1_00 ? ntscGameplay : palGameplay;
        assertEquals(selected * SECTOR_SIZE, offset);
        assertEquals(gameplay.length, length);
        gameplayReads++;
        onGameplay.run();
        return gameplay.clone();
    }

    @Override public byte[] readFile(String path, long limit) {
        bootReads++;
        var boot = buffer(64 + 2048);
        if (invalidBoot) return boot.array();
        boot.putInt(0, 0x464c457f).put(4, (byte) 1).put(5, (byte) 1).putShort(42, (short) 32);
        for (int step = 0; step < 256; step++) {
            double angle = step * (Math.PI / 128);
            boot.putFloat(64 + 8 * step, (float) Math.cos(angle));
            boot.putFloat(68 + 8 * step, (float) Math.sin(angle));
        }
        return boot.array();
    }

    private static ByteBuffer buffer(int length) {
        return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] wad(byte[] plain, int capacity) {
        var packets = new ByteArrayOutputStream();
        for (int at = 0; at < plain.length;) {
            int zeros = 0;
            while (zeros < 288 && at + zeros < plain.length && plain[at + zeros] == 0) zeros++;
            if (at > 0 && plain[at - 1] == 0 && zeros >= 35) {
                packets.write(0x20);
                packets.write(zeros - 33);
                packets.write(0);
                packets.write(0);
                at += zeros;
            } else {
                packets.write(0x11); // Dummy match with one literal.
                packets.write(1);
                packets.write(0);
                packets.write(plain[at++]);
            }
        }
        int size = 0x10 + packets.size();
        assertTrue(size <= capacity);
        return buffer(capacity).put(0, (byte) 'W').put(1, (byte) 'A').put(2, (byte) 'D')
                .putInt(3, size).put(0x10, packets.toByteArray()).array();
    }
}
