package com.github.giannigr.racmc.games.rac1.iso;

import static com.github.giannigr.racmc.levels.loading.LevelLoader.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LevelLoaderTest {
    private static final LevelId NOVALIS = LevelId.rac1(Rac1ArtLevel.NOVALIS);
    private static final MediaMatch CURRENT = new MediaMatch(Optional.empty(), 12);

    @TempDir
    Path root;

    @Test
    void preparesOnlyRequestedSliceForBothCanonicalIdentities() throws Exception {
        for (var profile : Rac1DiscCatalog.supported().profiles()) {
            var live = new AtomicBoolean(true);
            try (var lease = lease(profile, canonicalKey(profile), live)) {
                var coverage = new ArrayList<>(List.of(new Coverage("music", Support.SCENERY_ONLY, "Presentation")));
                var loaded = loadLevel(NOVALIS, Game.RAC1, Slice.CLIENT_AUDIO, lease, CURRENT, live::get, source -> {
                    assertEquals(Rac1ArtLevel.NOVALIS, source.level());
                    assertSame(lease, source.lease());
                    assertThrows(IllegalStateException.class, source::gameplay);
                    return new Data<>("prepared audio", coverage);
                });
                coverage.clear();
                assertEquals(profile.revision(), loaded.source().revision());
                assertEquals(NOVALIS, loaded.source().level());
                assertEquals(Slice.CLIENT_AUDIO, loaded.slice());
                assertEquals("prepared audio", loaded.data().value());
                assertEquals(1, loaded.data().coverage().size());
                assertTrue(lease.isCurrent());
            }
        }
    }

    @Test
    void rejectsWrongGameEditionAndGenerationBeforePreparation() throws Exception {
        var profile = Rac1DiscCatalog.supported().profiles().getFirst();
        var live = new AtomicBoolean(true);
        try (var lease = lease(profile, canonicalKey(profile), live)) {
            rejectsBeforePreparation(NOVALIS, Game.RAC2, lease, CURRENT);
            rejectsBeforePreparation(new LevelId(Game.RAC2, 1), Game.RAC2, lease, CURRENT);
            rejectsBeforePreparation(NOVALIS, Game.RAC1, lease, new MediaMatch(Optional.of("other edition"), 12));
            rejectsBeforePreparation(NOVALIS, Game.RAC1, lease, new MediaMatch(Optional.empty(), 11));
            assertTrue(lease.isCurrent());
        }
        try (var lease = lease(profile, "noncanonical validated test profile", live)) {
            rejectsBeforePreparation(NOVALIS, Game.RAC1, lease, CURRENT);
        }
    }

    @Test
    void checksRetirementAndRevocationAfterPreparation() throws Exception {
        var profile = Rac1DiscCatalog.supported().profiles().getFirst();
        var leaseCurrent = new AtomicBoolean(true);
        var requestCurrent = new AtomicBoolean(true);
        try (var lease = lease(profile, canonicalKey(profile), leaseCurrent)) {
            assertThrows(InterruptedIOException.class,
                    () -> loadLevel(NOVALIS, Game.RAC1, Slice.CLIENT_AUDIO, lease, CURRENT, requestCurrent::get, source -> {
                        requestCurrent.set(false);
                        return Data.of("retired audio");
                    }));
            assertEquals(1, loadLevel(NOVALIS, Game.RAC1, Slice.CLIENT_ART, lease, CURRENT, () -> true,
                    source -> Data.of(1)).data().value());
            assertThrows(IOException.class,
                    () -> loadLevel(NOVALIS, Game.RAC1, Slice.SERVER_COLLISION, lease, CURRENT, () -> true, source -> {
                        leaseCurrent.set(false);
                        return Data.of("revoked collision");
                    }));
        }
    }

    private static void rejectsBeforePreparation(LevelId level, Game game, Rac1MediaLease lease, MediaMatch match) {
        assertThrows(IOException.class, () -> loadLevel(level, game, Slice.CLIENT_ART, lease, match, () -> true,
                source -> fail("Mismatched request reached preparation")));
    }

    private static String canonicalKey(DiscProfile profile) {
        return Rac1DiscIdentity.key(profile.revision(), profile);
    }

    private Rac1MediaLease lease(DiscProfile profile, String key, AtomicBoolean current) throws IOException {
        var marker = Files.createTempFile(root, "selection", ".stamp");
        var image = new MetadataOnlyImage(marker, profile);
        return new Rac1MediaLease(new Rac1MediaLease.Retained(image, key, Rac1MediaLease.Stamp.read(marker), () -> {}),
                12, current::get);
    }

    /** Test authority created inside the lease package. It cannot provide any media bytes. */
    private record MetadataOnlyImage(Path sourcePath, DiscProfile profile) implements Rac1DiscImage {
        @Override public Rac1DiscRevision revision() { return profile.revision(); }
        @Override public long imageSizeBytes() { return profile.imageSize(); }
        @Override public List<String> listFilePaths() { return fail("No test media access"); }
        @Override public byte[] readFile(String path, long limit) { return fail("No test media access"); }
        @Override public InputStream openFile(String path) { return fail("No test media access"); }
        @Override public byte[] readBytes(long offset, int length) { return fail("No test media access"); }
        @Override public byte[] readSectors(long sector, int length) { return fail("No test media access"); }
        @Override public void close() {}
    }
}
