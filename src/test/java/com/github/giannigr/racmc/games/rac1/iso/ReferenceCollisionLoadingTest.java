package com.github.giannigr.racmc.games.rac1.iso;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelReader;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.levels.loading.LevelLoader;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReferenceCollisionLoadingTest {
    private static final String PAL_DISTRICT_DIGEST =
            "10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1";
    private static final LevelLoader.LevelId RILGAR = LevelLoader.LevelId.rac1(Rac1ArtLevel.RILGAR_RACE_COURSE);

    @TempDir Path root;

    @Test
    void launchAndReconnectRejectASelectedNoncanonicalDiscRatherThanFallingBack() throws Exception {
        var disc = SyntheticDisc.create(Rac1DiscRevision.PAL_V2_00, "SCES_509.16", SyntheticIso.elf(4096));
        var image = Files.write(root.resolve("synthetic.iso"), disc.image());
        try (var media = new Rac1MediaManager(disc.validator(), root.resolve("media.properties"))) {
            media.verifyTemporarily(image).get(20, TimeUnit.SECONDS);
            assertTrue(media.isReady());
            var opens = new AtomicInteger();
            NovalisCollisionMedia.Source source = () -> {
                opens.incrementAndGet();
                return media.leaseCurrent();
            };
            try (var storage = LevelStorageSource.createDefault(root).validateAndCreateAccess("reference")) {
                var failed = assertThrows(IllegalStateException.class,
                        () -> NovalisCollisionWorld.integratedLaunch(storage, true, source));
                assertEquals("Novalis collision startup refused: Verified local collision could not be prepared",
                        failed.getMessage());
                assertEquals(1, opens.get());
            }
            List<OriginalCollisionProfile> profiles = List.of(NovalisExteriorProfile.LEGACY,
                    AridiaLevel.ORIGINAL_COLLISION, KerwanLevel.BAKED_COLLISION, RilgarCollisionProfile.ORIGINAL);
            for (var profile : profiles) {
                var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
                var failed = assertThrows(IOException.class,
                        () -> NovalisCollisionMedia.loadMatching(source, Map.of(profile.level(), identity)));
                assertEquals("Unsupported verified RaC1 media identity", failed.getMessage());
            }
            assertEquals(1 + profiles.size(), opens.get());
        }
    }

    @Test
    void districtDiscoveryFailsClosedAndReportsEachConsumerWithoutSourcePaths() throws Exception {
        var reportCoverage = NovalisCollisionWorld.class.getDeclaredMethod(
                "reportCoverage", ResourceKey.class, List.class, Consumer.class);
        reportCoverage.setAccessible(true);
        var messages = new ArrayList<String>();
        Consumer<String> report = messages::add;
        var level = RilgarCollisionProfile.DISTRICT.level();
        reportCoverage.invoke(null, level, List.of(), report);
        assertTrue(messages.isEmpty());

        var pal = Rac1DiscRevision.PAL_V2_00;
        try (var lease = discoveryLease(pal, new AtomicBoolean(true), count -> new byte[count])) {
            var data = discoverDistrict(lease, LevelLoader.Slice.SERVER_COLLISION);
            assertTrue(data.value().isEmpty()); // Malformed synthetic gameplay cannot enroll any targets.
            assertEquals(List.of("rilgar-sewer/versa-targets", "rilgar-taxi/class-998"),
                    data.coverage().stream().map(LevelLoader.Coverage::scope).toList());
            reportCoverage.invoke(null, level, data.coverage(), report);
            assertEquals(List.of("Original collision coverage for racmc:rilgar_race_course: "
                    + "UNRESOLVED rilgar-sewer/versa-targets: Exact District target catalog could not be verified; "
                    + "UNRESOLVED rilgar-taxi/class-998: PAL class-998 callback and owner-list equivalence are unproven"),
                    messages);
        }
        messages.clear();
        try (var lease = discoveryLease(Rac1DiscRevision.NTSC_U_V1_00, new AtomicBoolean(true), count -> {
            throw new IOException("Synthetic read error containing a private path: " + root);
        })) {
            // PAL collision digest with NTSC source: sewer verification rejects the edition before any read.
            // The taxi discovery I/O error is optional and its diagnostic exposes no raw exception message.
            var data = discoverDistrict(lease, LevelLoader.Slice.SERVER_COLLISION);
            assertTrue(data.value().isEmpty());
            reportCoverage.invoke(null, level, data.coverage(), report);
            assertEquals(List.of("Original collision coverage for racmc:rilgar_race_course: "
                    + "UNRESOLVED rilgar-sewer/versa-targets: Exact District target catalog could not be verified; "
                    + "UNRESOLVED rilgar-taxi/class-998: Authored taxi services could not be read"), messages);
        }
    }

    @Test
    void optionalTaxiFailureDoesNotHideCancellationOrGenerationRevocation() throws Exception {
        var ntsc = Rac1DiscRevision.NTSC_U_V1_00;
        var cancelled = new InterruptedIOException("Synthetic discovery cancellation");
        try (var lease = discoveryLease(ntsc, new AtomicBoolean(true), count -> { throw cancelled; })) {
            assertSame(cancelled, assertThrows(InterruptedIOException.class,
                    () -> discoverDistrict(lease, LevelLoader.Slice.SERVER_COLLISION)));
        }
        var current = new AtomicBoolean(true);
        try (var lease = discoveryLease(ntsc, current, count -> {
            current.set(false);
            throw new IOException("Synthetic discovery read failed while selection retired");
        })) {
            var failure = assertThrows(IOException.class,
                    () -> discoverDistrict(lease, LevelLoader.Slice.CLIENT_COLLISION));
            assertTrue(failure.getMessage().contains("generation expired"));
        }
    }

    private static LevelLoader.Data<Optional<AuthoredVersaTargets>> discoverDistrict(Rac1MediaLease lease,
            LevelLoader.Slice slice) throws Exception {
        var collision = new Rac1StaticCollision.Result(new TriangleMesh(List.of()), List.of(), List.of(),
                List.of(), Optional.of(new AABB(0, 60, 0, 1, 61, 1)), PAL_DISTRICT_DIGEST,
                new Rac1StaticCollision.Census(0, 0, 0, 0, 0, 0, Map.of()), 0, 1);
        var prepare = NovalisCollisionMedia.class.getDeclaredMethod("prepareDistrictDiscovery",
                Rac1LevelReader.Source.class, OriginalCollisionProfile.class, Rac1StaticCollision.Result.class);
        prepare.setAccessible(true);
        return LevelLoader.loadLevel(RILGAR, LevelLoader.Game.RAC1, slice, lease,
                new LevelLoader.MediaMatch(Optional.empty(), lease.generation()), () -> true, source -> {
                    try {
                        @SuppressWarnings("unchecked")
                        var data = (LevelLoader.Data<Optional<AuthoredVersaTargets>>) prepare.invoke(null, source,
                                RilgarCollisionProfile.DISTRICT, collision);
                        return data;
                    } catch (InvocationTargetException failure) {
                        if (failure.getCause() instanceof Exception cause) throw cause;
                        throw (Error) failure.getCause();
                    }
                }).data();
    }

    private Rac1MediaLease discoveryLease(Rac1DiscRevision revision, AtomicBoolean current, SectorRead read)
            throws IOException {
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(item -> item.revision() == revision).findFirst().orElseThrow();
        var marker = Files.createTempFile(root, "selection", ".stamp");
        var image = new DiscoveryImage(marker, profile, read);
        var owner = new Rac1MediaLease.Retained(image, Rac1DiscIdentity.key(revision, profile),
                Rac1MediaLease.Stamp.read(marker), () -> {});
        return new Rac1MediaLease(owner, 12, current::get);
    }

    @FunctionalInterface
    private interface SectorRead {
        byte[] read(int count) throws IOException;
    }

    /** Metadata and synthetic sector reads only; it has no disc image to open. */
    private record DiscoveryImage(Path sourcePath, DiscProfile profile, SectorRead read) implements Rac1DiscImage {
        @Override public Rac1DiscRevision revision() { return profile.revision(); }
        @Override public long imageSizeBytes() { return profile.imageSize(); }
        @Override public List<String> listFilePaths() { return fail("No test filesystem"); }
        @Override public byte[] readFile(String path, long limit) { return fail("No test filesystem"); }
        @Override public InputStream openFile(String path) { return fail("No test filesystem"); }
        @Override public byte[] readBytes(long offset, int length) throws IOException { return read.read(length); }
        @Override public byte[] readSectors(long sector, int length) { return fail("Lease owns sector translation"); }
        @Override public void close() {}
    }
}
