package com.github.giannigr.racmc.gameplay.collision.rac1;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.loading.LevelLoader;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.MediaMatch;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EncounterCoverageTest {
    private static final OriginalCollisionProfile EXTERIOR = NovalisExteriorProfile.LEGACY;

    @TempDir Path temp;

    @Test
    void stagesOnlyNovalisExteriorOnServerAndReportsUnresolvedWithoutLeakingFailures() throws Exception {
        for (var profile : Rac1DiscCatalog.supported().profiles()) {
            var read = new AtomicBoolean();
            try (var lease = lease(profile, () -> true, () -> {
                read.set(true);
                throw new IOException("fixture exception text");
            })) {
                assertTrue(stage(lease, Slice.CLIENT_COLLISION, EXTERIOR, () -> true).isEmpty());
                assertFalse(read.get());
                var room = new OriginalCollisionProfile(NovalisGoldRoom.LEVEL, EXTERIOR.version(),
                        EXTERIOR.footprint(), EXTERIOR.digests(), ignored -> fail("No collision load"));
                assertTrue(stage(lease, Slice.SERVER_COLLISION, room, () -> true).isEmpty());
                assertFalse(read.get());
                var coverage = stage(lease, Slice.SERVER_COLLISION, EXTERIOR, () -> true);
                assertTrue(read.get());
                assertEquals(List.of(new Coverage("novalis-encounters/source", Support.UNRESOLVED,
                        "Encounter source could not be read")), coverage);
            }
        }
    }

    @Test
    void cancellationRevocationAndRetiredRequestsEscapeOptionalStage() throws Exception {
        var profile = Rac1DiscCatalog.supported().profiles().getFirst();
        var cancelled = new InterruptedIOException("cancelled during encounter staging");
        try (var lease = lease(profile, () -> true, () -> { throw cancelled; })) {
            assertSame(cancelled, assertThrows(InterruptedIOException.class,
                    () -> stage(lease, Slice.SERVER_COLLISION, EXTERIOR, () -> true)));
        }
        var current = new AtomicBoolean(true);
        try (var lease = lease(profile, current::get, () -> {
            current.set(false);
            throw new IOException("failed during revocation");
        })) {
            assertThrows(IOException.class,
                    () -> stage(lease, Slice.SERVER_COLLISION, EXTERIOR, () -> true));
            assertFalse(lease.isCurrent());
        }
        var requested = new AtomicBoolean(true);
        try (var lease = lease(profile, () -> true, () -> {
            requested.set(false);
            throw new IOException("failed during request retirement");
        })) {
            assertThrows(InterruptedIOException.class,
                    () -> stage(lease, Slice.SERVER_COLLISION, EXTERIOR, requested::get));
        }
    }

    private static List<Coverage> stage(Rac1MediaLease lease, Slice slice, OriginalCollisionProfile profile,
            BooleanSupplier request) throws Exception {
        var level = LevelId.rac1(Rac1ArtLevel.NOVALIS);
        return LevelLoader.loadLevel(level, Game.RAC1, slice, lease, new MediaMatch(Optional.empty(), 12), request,
                source -> new Data<>(Boolean.TRUE, NovalisCollisionMedia.prepareEncounterCoverage(source, profile)))
                .data().coverage();
    }

    private Rac1MediaLease lease(DiscProfile profile, BooleanSupplier current, Read read) throws Exception {
        // Test-only lease authority, using a stamped empty marker and an image that only emits synthetic failures.
        var marker = Files.createTempFile(temp, "encounter", ".stamp");
        var image = new FailureImage(marker, profile, read);
        var stampType = Class.forName(Rac1MediaLease.class.getName() + "$Stamp");
        var stampRead = stampType.getDeclaredMethod("read", Path.class);
        stampRead.setAccessible(true);
        var retainedType = Class.forName(Rac1MediaLease.class.getName() + "$Retained");
        var retainedCreate = retainedType.getDeclaredConstructor(Rac1DiscImage.class, String.class, stampType, Runnable.class);
        retainedCreate.setAccessible(true);
        var retained = retainedCreate.newInstance(image, Rac1DiscIdentity.key(profile.revision(), profile),
                stampRead.invoke(null, marker), (Runnable) () -> {});
        var create = Rac1MediaLease.class.getDeclaredConstructor(retainedType, long.class, BooleanSupplier.class);
        create.setAccessible(true);
        return create.newInstance(retained, 12L, current);
    }

    @FunctionalInterface
    private interface Read { byte[] read() throws IOException; }

    private record FailureImage(Path sourcePath, DiscProfile profile, Read failure) implements Rac1DiscImage {
        @Override public Rac1DiscRevision revision() { return profile.revision(); }
        @Override public long imageSizeBytes() { return profile.imageSize(); }
        @Override public List<String> listFilePaths() { return fail("No real media access"); }
        @Override public byte[] readFile(String path, long limit) throws IOException { return failure.read(); }
        @Override public InputStream openFile(String path) { return fail("No stream access"); }
        @Override public byte[] readBytes(long offset, int length) throws IOException { return failure.read(); }
        @Override public byte[] readSectors(long sector, int length) throws IOException { return failure.read(); }
        @Override public void close() {}
    }
}
