package com.github.giannigr.racmc.gameplay.collision.rac1;

import static com.github.giannigr.racmc.games.rac1.asset.level.SyntheticGameplayArchive.PathTable.*;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.gold.Rac1AuthoredGoldBoltSites;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage.State;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects.Key;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.SyntheticGameplayArchive;
import com.github.giannigr.racmc.games.rac1.asset.level.SyntheticGameplayArchive.PathTable;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollisionSourcePreparationTest {
    private static final LevelId ARCHIVE = LevelId.rac1(Rac1ArtLevel.NOVALIS);
    private static final long GENERATION = 34;
    private static final String DIGEST = "0".repeat(64);
    private static final OriginalCollisionProfile EXTERIOR = NovalisExteriorProfile.LEGACY;
    private static final OriginalCollisionProfile PROFILE = profile(EXTERIOR.level(), EXTERIOR.footprint(),
            new AABB(0, 60, 0, 1, 61, 1), .75);
    private static final NovalisCollisionIdentity IDENTITY = new NovalisCollisionIdentity(PROFILE.version(), DIGEST);

    @TempDir Path temp;

    @Test
    void stagesCrankFitsOnTheServerExteriorAndSharesBytesWithOtherEvidenceInBothEditions() throws Exception {
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var image = archive(disc, PRESENT, true);
            try (var lease = image.lease(GENERATION, () -> true)) {
                var loaded = prepare(lease, Slice.SERVER_COLLISION, PROFILE, IDENTITY, GENERATION, () -> true);
                var prepared = loaded.data().value();
                var evidence = prepared.cranks().orElseThrow();
                assertSame(PROFILE, prepared.profile());
                assertEquals(IDENTITY, prepared.identity());
                assertEquals(loaded.source(), evidence.source());
                assertEquals(ARCHIVE, evidence.source().level());
                assertEquals(disc.revision(), evidence.source().revision());
                var fits = evidence.staged().translationFits();
                assertEquals(List.of(NovalisCranks.id(296)), fits.stream().map(fit -> fit.crankId()).toList());
                assertEquals(List.of(683, 684), fits.getFirst().receivers().stream().map(receiver -> receiver.placement()).toList());
                var coverage = prepared.coverage();
                assertEquals(coverage, loaded.data().coverage());
                assertEquals(Support.SCENERY_ONLY, entry(coverage, "novalis-cranks/novalis/296").support());
                assertEquals(Support.UNSUPPORTED, entry(coverage, "novalis-cranks/novalis/297").support());
                assertEquals("6 additional crank entries omitted", entry(coverage, "novalis-cranks/more").detail());
                assertEquals(Support.UNRESOLVED, entry(coverage, "novalis-cranks/admission").support());
                assertEquals(Support.UNSUPPORTED, entry(coverage, "traversal/0x74").support());
                assertTrue(coverage.stream().anyMatch(row -> row.scope().startsWith("novalis-encounters/")));
                assertTrue(coverage.stream().noneMatch(row -> row.support() == Support.PLAYABLE));
                assertTrue(prepared.cables().isEmpty());
                assertEquals(1, image.gameplayReads);
                assertEquals(0, image.indexReads);
            }
        }
    }

    @Test
    void otherReferencesCanReportArchiveGeometryWithoutClaimingTraversalOrCrankOwnership() throws Exception {
        var bounds = new AABB(0, 60, 0, 1, 61, 1);
        var aridia = AridiaLevel.ORIGINAL_COLLISION;
        var kerwan = KerwanLevel.BAKED_COLLISION;
        var rilgar = RilgarCollisionProfile.ORIGINAL;
        var fixtures = Map.of(
                Rac1ArtLevel.ARIDIA, profile(aridia.level(), aridia.footprint(), bounds, 1),
                Rac1ArtLevel.KERWAN, profile(kerwan.level(), kerwan.footprint(), bounds, .75),
                Rac1ArtLevel.RILGAR_RACE_COURSE, profile(rilgar.level(), rilgar.footprint(), bounds, .75));
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            for (var fixture : fixtures.entrySet()) {
                var image = new SyntheticGameplayArchive(Files.createTempFile(temp, "synthetic", ".stamp"),
                        disc, fixture.getKey(), PRESENT, false);
                try (var lease = image.lease(GENERATION, () -> true)) {
                    var loaded = prepare(lease, Slice.SERVER_COLLISION, fixture.getValue(), IDENTITY, GENERATION, () -> true);
                    assertNoCrankEvidence(loaded);
                    assertTrue(loaded.data().value().cables().isEmpty());
                    assertEquals(1, image.gameplayReads);
                    assertEquals(0, image.indexReads);
                }
            }
        }
    }

    @Test
    void retainsEveryPickupAssessmentOnAllFourExteriorReferencesWithoutActivation() throws Exception {
        var bounds = new AABB(0, 60, 0, 1, 61, 1);
        var fixtures = List.of(
                new PickupFixture(Rac1ArtLevel.NOVALIS, EXTERIOR, NovalisLevel.SOURCE_ORIGIN, .75, NovalisLevel::sourceToWorld),
                new PickupFixture(Rac1ArtLevel.ARIDIA, AridiaLevel.ORIGINAL_COLLISION, AridiaLevel.SOURCE_ORIGIN, 1,
                        AridiaLevel::sourceToWorld),
                new PickupFixture(Rac1ArtLevel.KERWAN, KerwanLevel.ORIGINAL_COLLISION, KerwanLevel.SOURCE_ORIGIN, .75,
                        KerwanLevel::sourceToWorld),
                new PickupFixture(Rac1ArtLevel.RILGAR_RACE_COURSE, RilgarCollisionProfile.ORIGINAL, new Vec3(247, 287, 76), .75,
                        RilgarCourseTransform::sourceToWorld));
        var legacy = Rac1AuthoredGoldBoltSites.forDimension(NovalisLevel.LEVEL.location());
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            for (var fixture : fixtures) {
                var area = fixture.area();
                var profile = profile(area.level(), area.footprint(), bounds, fixture.scale());
                var archive = fixture.archive();
                var pivot = fixture.origin().add(3, -4, 5);
                var image = pickupArchive(disc, archive, pivot);
                try (var lease = image.lease(GENERATION, () -> true)) {
                    var loaded = prepare(lease, Slice.SERVER_COLLISION, profile, IDENTITY, GENERATION, () -> true);
                    var prepared = loaded.data().value();
                    var assessments = prepared.goldBolts();
                    assertEquals(22, assessments.size());
                    assertEquals(State.OUTSIDE_AREA, assessments.getFirst().state());
                    assertEquals(State.INVALID_PROJECTION, assessments.getLast().state());
                    assertEquals(20, assessments.stream().filter(a -> a.state() == State.FIT_UNVERIFIED).count());
                    assertTrue(assessments.stream().allMatch(a -> a.witness().isEmpty()));
                    var row = assessments.get(20).placement();
                    assertEquals(new Key(archive.number(), 319), row.key());
                    assertEquals(row.key().receiptId(area.level().location()), row.receipt());
                    assertEquals(loaded.source(), row.area().source());
                    assertEquals(GENERATION, row.area().source().generation());
                    assertEquals(lease.discKey(), row.area().source().discKey());
                    assertEquals(area.level().location(), row.area().dimension());
                    assertEquals(IDENTITY, row.area().collision());
                    assertEquals(area.footprint(), row.area().footprint());
                    assertEquals(fixture.projection().project((float) pivot.x, (float) pivot.y, (float) pivot.z),
                            row.worldPivot());

                    var report = prepared.coverage().stream().filter(c -> c.scope().startsWith("gold-bolt/")).toList();
                    assertEquals(17, report.size());
                    assertEquals("Source rows: 22; states: {OUTSIDE_AREA=1, INVALID_PROJECTION=1, FIT_UNVERIFIED=20}; "
                            + "omitted from report: 6", report.getLast().detail());
                    assertTrue(report.stream().allMatch(c -> c.support() == Support.UNRESOLVED));
                    assertEquals(prepared.coverage(), loaded.data().coverage());
                    assertEquals(1, image.gameplayReads);
                    assertEquals(0, image.indexReads);
                }
            }
        }
        assertEquals(3, legacy.size());
        assertSame(legacy, Rac1AuthoredGoldBoltSites.forDimension(NovalisLevel.LEVEL.location()));
        for (var site : legacy) {
            assertSame(site, Rac1AuthoredGoldBoltSites.matchingSite(
                    NovalisLevel.LEVEL.location(), site.sceneCell(), site.receipt()));
        }
    }

    @Test
    void keepsClientAndGoldRoomOutOfExteriorStagingAndRequiresTheMatchingArchive() throws Exception {
        var roomPivot = new Vec3(253.863800, 128.129501, 54.468517);
        var room = profile(NovalisGoldRoom.LEVEL, new OriginalCollisionProfile.Footprint(-1, 0, -1, 0, 63, 70),
                new AABB(8, 65, 8, 9, 66, 9), .5);
        var kerwan = profile(KerwanLevel.LEVEL, KerwanLevel.BAKED_COLLISION.footprint(),
                new AABB(0, 60, 0, 1, 61, 1), .75);
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var image = pickupArchive(disc, Rac1ArtLevel.NOVALIS, roomPivot);
            try (var lease = image.lease(GENERATION, () -> true)) {
                var client = prepare(lease, Slice.CLIENT_COLLISION, PROFILE, IDENTITY, GENERATION, () -> true).data().value();
                assertTrue(client.goldBolts().isEmpty());
                assertTrue(client.coverage().stream().noneMatch(c -> c.scope().startsWith("gold-bolt/")));

                var insideRoom = prepare(lease, Slice.SERVER_COLLISION, room, IDENTITY, GENERATION, () -> true).data().value();
                assertTrue(insideRoom.goldBolts().isEmpty());
                assertEquals("Gold Room source placement scope has not been verified",
                        entry(insideRoom.coverage(), "gold-bolt/class-1134").detail());

                var exterior = loadLevel(ARCHIVE, Game.RAC1, Slice.SERVER_COLLISION, lease,
                        new MediaMatch(Optional.of(lease.discKey()), GENERATION), () -> true,
                        source -> NovalisCollisionMedia.prepare(source, kerwan, IDENTITY, false, false, false))
                        .data().value();
                assertEquals(IDENTITY, exterior.identity());
                assertTrue(exterior.goldBolts().isEmpty());
                assertEquals("Archive does not match the admitted collision profile",
                        entry(exterior.coverage(), "gold-bolt/class-1134").detail());
                assertEquals(3, image.gameplayReads);
            }
        }
    }

    @Test
    void reportsDistinctArchiveStatesWithoutExpandingAdmission() throws Exception {
        var expected = Map.of(
                ABSENT, new Coverage("traversal/0x74", Support.UNRESOLVED, "Archive grind path pointer absent"),
                EMPTY, new Coverage("traversal/0x74", Support.SCENERY_ONLY, "Verified empty archive grind path table"),
                MALFORMED, new Coverage("traversal/0x74", Support.UNRESOLVED, "Archive grind path source could not be decoded"),
                PRESENT, new Coverage("traversal/0x74", Support.UNSUPPORTED,
                        "Verified archive grind paths: 1; no traversal binding admitted for this profile"));
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            for (var table : PathTable.values()) {
                var image = archive(disc, table, false);
                try (var lease = image.lease(GENERATION, () -> true)) {
                    var prepared = prepare(lease, Slice.SERVER_COLLISION, PROFILE, IDENTITY, GENERATION, () -> true).data().value();
                    assertEquals(IDENTITY, prepared.identity());
                    assertEquals(expected.get(table), entry(prepared.coverage(), "traversal/0x74"));
                    assertTrue(prepared.cables().isEmpty());
                    assertEquals(1, image.gameplayReads);
                }
            }
        }
    }

    @Test
    void preservesSliceExtentAndExactIdentityGates() throws Exception {
        var room = profile(NovalisGoldRoom.LEVEL, PROFILE.footprint(), new AABB(0, 60, 0, 1, 61, 1), .5);
        var outside = profile(PROFILE.level(), PROFILE.footprint(), new AABB(0, 5, 0, 1, 6, 1), .75);
        var differentExtent = profile(PROFILE.level(), new OriginalCollisionProfile.Footprint(-1, 1, -1, 1, 16, 144),
                new AABB(0, 60, 0, 1, 61, 1), .75);
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var image = archive(disc, PRESENT, true);
            try (var lease = image.lease(GENERATION, () -> true)) {
                assertThrows(IOException.class, () -> prepare(lease, Slice.SERVER_COLLISION, outside, IDENTITY, GENERATION, () -> true));
                var wrong = new NovalisCollisionIdentity(PROFILE.version(), "1".repeat(64));
                assertThrows(IOException.class, () -> prepare(lease, Slice.SERVER_COLLISION, PROFILE, wrong, GENERATION, () -> true));
                assertEquals(0, image.gameplayReads);
                for (var profile : List.of(room, differentExtent)) {
                    assertNoCrankEvidence(prepare(lease, Slice.SERVER_COLLISION, profile, IDENTITY, GENERATION, () -> true));
                }
                assertNoCrankEvidence(prepare(lease, Slice.CLIENT_COLLISION, PROFILE, IDENTITY, GENERATION, () -> true));
                assertEquals(3, image.gameplayReads);
            }
        }
    }

    @Test
    void optionalArchiveFailureKeepsTheExactProfileAndReportsBoundedDetail() throws Exception {
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var image = archive(disc, PRESENT, true);
            image.invalidGameplayExtent = true;
            try (var lease = image.lease(GENERATION, () -> true)) {
                var prepared = prepare(lease, Slice.SERVER_COLLISION, PROFILE, IDENTITY, GENERATION, () -> true).data().value();
                assertEquals(IDENTITY, prepared.identity());
                assertTrue(prepared.cranks().isEmpty());
                assertEquals("Crank source could not be decoded", entry(prepared.coverage(), "novalis-cranks/source").detail());
                assertEquals("Encounter source could not be read", entry(prepared.coverage(), "novalis-encounters/source").detail());
                assertEquals("AUTHORED_LIFT_SOURCE_UNAVAILABLE", entry(prepared.coverage(), "lifts/source").detail());
                assertEquals("Archive grind path source could not be decoded", entry(prepared.coverage(), "traversal/0x74").detail());
                assertTrue(prepared.goldBolts().isEmpty());
                assertEquals("Gold Bolt source could not be decoded", entry(prepared.coverage(), "gold-bolt/class-1134").detail());
                assertEquals(0, image.gameplayReads);
            }
        }
    }

    @Test
    void revocationAndCancellationEscapeBothBeforeReadsAndDuringOptionalFailure() throws Exception {
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var image = archive(disc, MALFORMED, true);
            var live = new AtomicBoolean(true);
            var requested = new AtomicBoolean(true);
            try (var lease = image.lease(GENERATION, live::get)) {
                assertThrows(IOException.class, () -> stage(lease, GENERATION + 1, requested::get));
                assertThrows(InterruptedIOException.class, () -> stage(lease, GENERATION, () -> false));
                live.set(false);
                assertThrows(IOException.class, () -> stage(lease, GENERATION, requested::get));
                assertEquals(0, image.gameplayReads);
                live.set(true);

                var cancel = new InterruptedIOException("cancelled");
                image.onGameplay = () -> { throw cancel; };
                assertSame(cancel, assertThrows(InterruptedIOException.class, () -> stage(lease, GENERATION, requested::get)));
                image.onGameplay = () -> requested.set(false);
                assertThrows(InterruptedIOException.class, () -> stage(lease, GENERATION, requested::get));
                requested.set(true);
                image.onGameplay = () -> {
                    live.set(false);
                    throw new IOException("revoked while reading");
                };
                assertThrows(IOException.class, () -> stage(lease, GENERATION, requested::get));
                assertFalse(lease.isCurrent());
                assertEquals(3, image.gameplayReads);
            }
        }
    }

    private static Loaded<NovalisCollisionMedia.Prepared> stage(Rac1MediaLease lease, long generation, BooleanSupplier request)
            throws Exception {
        return prepare(lease, Slice.SERVER_COLLISION, PROFILE, IDENTITY, generation, request);
    }

    private static Loaded<NovalisCollisionMedia.Prepared> prepare(Rac1MediaLease lease, Slice slice,
            OriginalCollisionProfile profile, NovalisCollisionIdentity identity, long generation, BooleanSupplier request)
            throws Exception {
        return loadLevel(OriginalCollisionProfiles.archive(profile), Game.RAC1, slice, lease,
                new MediaMatch(Optional.of(lease.discKey()), generation), request,
                source -> NovalisCollisionMedia.prepare(source, profile, identity, false, false, false));
    }

    private static void assertNoCrankEvidence(Loaded<NovalisCollisionMedia.Prepared> loaded) {
        assertTrue(loaded.data().value().cranks().isEmpty());
        assertTrue(loaded.data().coverage().stream().noneMatch(row -> row.scope().startsWith("novalis-cranks/")));
        assertEquals(Support.UNSUPPORTED, entry(loaded.data().coverage(), "traversal/0x74").support());
    }

    private SyntheticGameplayArchive archive(DiscProfile disc, PathTable table, boolean cranks) throws Exception {
        return new SyntheticGameplayArchive(Files.createTempFile(temp, "synthetic", ".stamp"), disc,
                Rac1ArtLevel.NOVALIS, table, cranks);
    }

    private SyntheticGameplayArchive pickupArchive(DiscProfile disc, Rac1ArtLevel level, Vec3 pivot) throws Exception {
        return new SyntheticGameplayArchive(Files.createTempFile(temp, "synthetic", ".stamp"), disc, level, PRESENT, false,
                data -> {
                    writePickup(data, 299, pivot.add(0, 0, 1024)); // Bounded projection outside the profile.
                    for (int row = 300; row < 320; row++) writePickup(data, row, pivot);
                    writePickup(data, 321, new Vec3(Float.MAX_VALUE, 0, 0));
                });
    }

    private static void writePickup(ByteBuffer data, int row, Vec3 pivot) {
        int at = 0xa0 + row * 0x78;
        data.putInt(at + 0x18, 1134);
        data.putFloat(at + 0x30, (float) pivot.x).putFloat(at + 0x34, (float) pivot.y).putFloat(at + 0x38, (float) pivot.z);
    }

    @FunctionalInterface
    private interface Projection {
        Vec3 project(double x, double y, double z);
    }

    private record PickupFixture(Rac1ArtLevel archive, OriginalCollisionProfile area, Vec3 origin, double scale,
                                 Projection projection) {}

    private static Coverage entry(List<Coverage> coverage, String scope) {
        return coverage.stream().filter(row -> row.scope().equals(scope)).findFirst().orElseThrow();
    }

    private static OriginalCollisionProfile profile(ResourceKey<Level> level, OriginalCollisionProfile.Footprint footprint,
            AABB bounds, double scale) {
        var triangle = new TriangleMesh.Triangle(new Vec3(bounds.minX, bounds.minY, bounds.minZ),
                new Vec3(bounds.maxX, bounds.minY, bounds.minZ), new Vec3(bounds.minX, bounds.maxY, bounds.maxZ));
        var collision = new Rac1StaticCollision.Result(new TriangleMesh(List.of(triangle)), List.of(0),
                List.of(), List.of(), Optional.of(bounds), DIGEST,
                new Rac1StaticCollision.Census(0, 0, 1, 0, 0, 0, Map.of(0, 1)), 1, scale);
        return new OriginalCollisionProfile(level, EXTERIOR.version(), footprint, Set.of(DIGEST), ignored -> collision);
    }
}
