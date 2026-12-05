package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.gameplay.gold.Rac1AuthoredGoldBoltSites;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage.Fit;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage.State;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage.Visit;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GoldBoltSource.Census;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GoldBoltSource.Location;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.SourceIdentity;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltSourceTest {
    private static final ResourceLocation DIMENSION = ResourceLocation.parse("racmc:test_pickups");
    private static final String DIGEST = "1".repeat(64);
    private static final NovalisCollisionIdentity COLLISION = new NovalisCollisionIdentity(1, DIGEST);
    private static final OriginalCollisionProfile PROFILE = new OriginalCollisionProfile(
            ResourceKey.create(Registries.DIMENSION, DIMENSION), 1, new Footprint(0, 0, 0, 0, 64, 80),
            Set.of(DIGEST), lease -> { throw new AssertionError("Census must not load collision"); });
    private static final Rac1CollisionProfile.Transform PROJECTION = new Rac1CollisionProfile.Transform(
            new Vec3(20, 40, 60), new Vec3(8, 70, 8), .5, 0);
    private static final SourceIdentity SOURCE = selection(Rac1ArtLevel.ARIDIA, Rac1DiscRevision.PAL_V2_00);

    @Test
    void enumeratesTheClassAndProjectsBeforeApplyingExactFootprintBounds() throws Exception {
        var fixture = gameplay(7);
        write(fixture, 0, 1134, 24, 42, 62);
        write(fixture, 1, 1135, 24, 42, 62);
        write(fixture, 2, 1134, 25, 41, 62.5f);
        write(fixture, 3, 1134, 36, 40, 60); // x = 16, exact upper chunk boundary
        write(fixture, 4, 1134, 4, 40, 48); // x = 0 and y = 64, inclusive lower bounds
        write(fixture, 5, 1134, 20, 40, 80); // y = 80, exclusive upper bound
        write(fixture, 6, 1134, Float.MAX_VALUE, 40, 60);
        var census = census(fixture, 7, SOURCE);

        assertEquals(List.of(0, 2, 3, 4, 5, 6), census.placements().stream().map(p -> p.key().row()).toList());
        assertEquals(List.of(Location.IN_AREA, Location.IN_AREA, Location.OUTSIDE_AREA, Location.IN_AREA,
                Location.OUTSIDE_AREA, Location.INVALID_PROJECTION),
                census.placements().stream().map(Rac1GoldBoltSource.Placement::location).toList());
        assertEquals(new Vec3(10, 71, 7), census.placements().getFirst().worldPivot());
        assertEquals(new Vec3(10.5, 71.25, 7.5), census.placements().get(1).worldPivot());
        assertEquals(7, census.placements().getFirst().spawn().missionWord());
        assertEquals(3, census.placements().getFirst().spawn().flags());
        assertEquals(91, census.placements().get(1).spawn().spawnIdentityWord());

        var outside = census.placements().get(2);
        var result = Rac1GoldBoltCoverage.stage(census, List.of(new Fit(outside, new Vec3(15, 70, 8), .5f)),
                List.of(new Visit(outside, true)));
        assertEquals(State.OUTSIDE_AREA, result.value().get(2).state());
        assertTrue(result.value().get(2).witness().isEmpty());
        assertEquals(Support.UNRESOLVED, result.coverage().get(2).support());
        assertEquals(State.INVALID_PROJECTION, result.value().getLast().state());
    }

    @Test
    void onlyStagesWithIndependentFitAndVisitAndRejectsBadFits() throws Exception {
        var census = twoPlacements(false, SOURCE);
        var first = census.placements().getFirst();
        var fit = new Fit(first, first.worldPivot().add(0, .45, 0), .5f);
        var visit = new Visit(first, true);
        assertEquals(State.FIT_UNVERIFIED, firstState(census, List.of(), List.of(visit)));
        assertEquals(State.VISIT_UNVERIFIED, firstState(census, List.of(fit), List.of()));
        var blocked = Rac1GoldBoltCoverage.stage(census, List.of(fit), List.of(new Visit(first, false)));
        assertEquals(State.VISIT_BLOCKED, blocked.value().getFirst().state());
        assertEquals(Support.UNRESOLVED, blocked.coverage().getFirst().support());
        assertTrue(blocked.value().getFirst().witness().isEmpty());
        for (var invalid : List.of(
                new Fit(first, new Vec3(Double.NaN, 70, 8), .5f),
                new Fit(first, fit.point(), Float.POSITIVE_INFINITY),
                new Fit(first, fit.point(), 0),
                new Fit(first, new Vec3(16, 70, 8), .5f),
                new Fit(first, new Vec3(15.9, 70, 8), .5f))) { // Centre inside, clearance crosses edge.
            var result = Rac1GoldBoltCoverage.stage(census, List.of(invalid), List.of(visit)).value().getFirst();
            assertEquals(State.INVALID_FIT, result.state());
            assertTrue(result.witness().isEmpty());
        }
        assertEquals(State.STAGED, firstState(census, List.of(fit), List.of(visit)));
    }

    @Test
    void twoSameCellSitesUseTheirOwnServerReceiptAndClientAssociationWithoutEnrollment() throws Exception {
        var census = twoPlacements(false, SOURCE);
        var first = census.placements().getFirst();
        var second = census.placements().getLast();
        var firstFit = new Fit(first, first.worldPivot().add(.15, .45, .12), .5f);
        var secondFit = new Fit(second, second.worldPivot().add(.1, .30, .15), .7f);
        var firstVisit = new Visit(first, true);
        var secondVisit = new Visit(second, true);
        var ordered = Rac1GoldBoltCoverage.stage(census, List.of(firstFit, secondFit), List.of(firstVisit, secondVisit));
        var reordered = Rac1GoldBoltCoverage.stage(census, List.of(secondFit, firstFit, secondFit),
                List.of(secondVisit, firstVisit, firstVisit));
        assertEquals(ordered, reordered);
        assertEquals(List.of("gold-bolt/2/moby/0", "gold-bolt/2/moby/2"),
                ordered.coverage().stream().map(Coverage::scope).toList());
        assertTrue(ordered.coverage().stream().allMatch(item -> item.support() == Support.UNRESOLVED));

        var firstSite = ordered.value().getFirst().witness().orElseThrow();
        var secondSite = ordered.value().getLast().witness().orElseThrow();
        assertEquals(firstFit.point(), firstSite.pickupPoint());
        assertEquals(secondFit.point(), secondSite.pickupPoint());
        assertEquals(firstSite.sceneCell(), secondSite.sceneCell());
        assertEquals(first.receipt(), firstSite.receipt());
        assertEquals(second.receipt(), secondSite.receipt());
        assertNotEquals(firstSite.receipt(), secondSite.receipt());
        assertTrue(firstSite.matches(DIMENSION, firstSite.sceneCell(), first.receipt()));
        assertTrue(secondSite.matches(DIMENSION, firstSite.sceneCell(), second.receipt()));
        assertFalse(secondSite.matches(DIMENSION, firstSite.sceneCell(), first.receipt()));
        assertFalse(firstSite.matches(NovalisLevel.LEVEL.location(), firstSite.sceneCell(), first.receipt()));
        assertFalse(firstSite.matches(DIMENSION, firstSite.sceneCell().above(), first.receipt()));
        assertTrue(Rac1AuthoredGoldBoltSites.forDimension(DIMENSION).isEmpty());
        assertNull(Rac1AuthoredGoldBoltSites.matchingSite(DIMENSION, firstSite.sceneCell(), first.receipt()));
    }

    @Test
    void rejectsConflictsAndDoesNotReuseEvidenceAcrossReauthoredRowsOrDiscSelections() throws Exception {
        var census = twoPlacements(false, SOURCE);
        var first = census.placements().getFirst();
        var fits = List.of(new Fit(first, first.worldPivot(), .5f));
        var visits = List.of(new Visit(first, true));

        assertEquals(State.CONFLICTING_EVIDENCE, firstState(census,
                List.of(fits.getFirst(), new Fit(first, first.worldPivot().add(0, .5, 0), .5f)), visits));
        assertEquals(State.CONFLICTING_EVIDENCE, firstState(census, fits,
                List.of(new Visit(first, false), visits.getFirst())));
        var swapped = twoPlacements(true, SOURCE);
        var otherEdition = twoPlacements(false, selection(Rac1ArtLevel.ARIDIA, Rac1DiscRevision.NTSC_U_V1_00));
        var reselected = twoPlacements(false,
                new SourceIdentity(SOURCE.level(), SOURCE.revision(), SOURCE.discKey(), SOURCE.generation() + 1));
        var shifted = new Rac1CollisionProfile.Transform(new Vec3(20, 40, 60), new Vec3(9, 70, 8), .5, 0);
        var reprojected = twoPlacements(false, SOURCE, shifted);
        for (var other : List.of(swapped, otherEdition, reselected, reprojected)) {
            assertEquals(first.receipt(), other.placements().getFirst().receipt());
            assertEquals(State.FIT_UNVERIFIED, firstState(other, fits, visits));
        }
        assertNotEquals(first.receipt(), swapped.placements().getLast().receipt());
        var otherArchive = twoPlacements(false, selection(Rac1ArtLevel.KERWAN, Rac1DiscRevision.PAL_V2_00));
        assertNotEquals(first.receipt(), otherArchive.placements().getFirst().receipt());
    }

    @Test
    void keepsAllThreeLegacySitesAsExactServerAndObserverParityWitnesses() throws Exception {
        var legacy = NovalisGoldBoltSites.SITES;
        var dimension = NovalisLevel.LEVEL.location();
        assertEquals(ResourceLocation.parse("racmc:novalis"), dimension);
        assertEquals(List.of(958, 959, 960), legacy.stream().map(site -> site.row()).toList());
        // Incumbent NovalisGoldBoltSites anchors. The synthetic rows use floats; the fit retains the exact doubles.
        var anchors = List.of(new Vec3(94.514671, 103.085724, 56.795090),
                new Vec3(241.518494, 103.589874, 87.5), new Vec3(36.737316, 117.654739, 46.581749));
        var fixture = gameplay(961);
        for (int i = 0; i < anchors.size(); i++) {
            var source = anchors.get(i);
            write(fixture, 958 + i, 1134, (float) source.x, (float) source.y, (float) source.z);
            assertEquals(NovalisLevel.sourceToWorld(source.x, source.y, source.z).add(0, .45, 0),
                    legacy.get(i).pickupPoint());
        }
        var data = Rac1Gameplay.decode(fixture, 961);
        var profile = NovalisExteriorProfile.CHAIRMAN_BRIDGE;
        var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
        for (var edition : Rac1DiscRevision.values()) {
            var census = Rac1GoldBoltSource.census(data, selection(Rac1ArtLevel.NOVALIS, edition),
                    profile, identity, NovalisLevel.EXTERIOR_COLLISION.transform());
            assertEquals(legacy.size(), census.placements().size());
            var fits = new ArrayList<Fit>();
            for (int i = 0; i < legacy.size(); i++) {
                var server = legacy.get(i);
                var row = census.placements().get(i);
                var observer = Rac1AuthoredGoldBoltSites.matchingSite(dimension, server.sceneCell(), server.receipt());
                assertSame(server, observer);
                assertEquals(dimension, row.area().dimension());
                assertEquals(0, row.worldPivot().add(0, .45, 0).distanceTo(server.pickupPoint()), 1e-5);
                assertEquals(.75f, server.renderScale());
                var name = dimension + "/1/moby/" + server.row();
                assertEquals(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), row.receipt());
                fits.add(new Fit(row, server.pickupPoint(), server.renderScale()));
            }
            var visits = census.placements().stream().map(row -> new Visit(row, true)).toList();
            var result = Rac1GoldBoltCoverage.stage(census, fits, visits);
            assertEquals(legacy, result.value().stream().map(item -> item.witness().orElseThrow()).toList());
        }
        assertSame(legacy, Rac1AuthoredGoldBoltSites.forDimension(dimension));
    }

    @Test
    void rejectsMismatchedProfilesAndMalformedPlacementTables() throws Exception {
        var fixture = gameplay(1);
        write(fixture, 0, 1134, 20, 40, 60);
        var data = Rac1Gameplay.decode(fixture, 1);
        for (var identity : List.of(NovalisCollisionIdentity.NATIVE, new NovalisCollisionIdentity(2, DIGEST),
                new NovalisCollisionIdentity(1, "2".repeat(64)))) {
            assertThrows(IllegalArgumentException.class,
                    () -> Rac1GoldBoltSource.census(data, SOURCE, PROFILE, identity, PROJECTION));
        }
        var wrongGame = new SourceIdentity(new LevelId(Game.RAC2, 2), SOURCE.revision(), SOURCE.discKey(), 1);
        assertThrows(IllegalArgumentException.class,
                () -> Rac1GoldBoltSource.census(data, wrongGame, PROFILE, COLLISION, PROJECTION));
        assertThrows(AssetFormatException.class, () -> census(fixture, 2, SOURCE));
        write(fixture, 0, 1134, Float.NaN, 40, 60);
        assertThrows(AssetFormatException.class, () -> census(fixture, 1, SOURCE));
    }

    private static State firstState(Census census, List<Fit> fits, List<Visit> visits) {
        return Rac1GoldBoltCoverage.stage(census, fits, visits).value().getFirst().state();
    }

    private static SourceIdentity selection(Rac1ArtLevel level, Rac1DiscRevision edition) {
        return new SourceIdentity(LevelId.rac1(level), edition, "fixture:" + edition.name(), 1);
    }

    private static Census twoPlacements(boolean swapPivots, SourceIdentity source) throws AssetFormatException {
        return twoPlacements(swapPivots, source, PROJECTION);
    }

    private static Census twoPlacements(boolean swapPivots, SourceIdentity source, Rac1CollisionProfile.Transform projection)
            throws AssetFormatException {
        var fixture = gameplay(3);
        write(fixture, swapPivots ? 2 : 0, 1134, 24, 42, 62);
        write(fixture, swapPivots ? 0 : 2, 1134, 25, 41, 62.5f);
        return Rac1GoldBoltSource.census(Rac1Gameplay.decode(fixture, 3), source, PROFILE, COLLISION, projection);
    }

    private static Census census(ByteBuffer bytes, int rows, SourceIdentity source) throws AssetFormatException {
        return Rac1GoldBoltSource.census(Rac1Gameplay.decode(bytes, rows), source, PROFILE, COLLISION, PROJECTION);
    }

    private static ByteBuffer gameplay(int rows) {
        var data = ByteBuffer.allocate(0xa0 + rows * 0x78).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x44, 0x90).putInt(0x90, rows);
        for (int row = 0; row < rows; row++) write(data, row, 0, 0, 0, 0);
        return data;
    }

    private static void write(ByteBuffer data, int row, int classId, float x, float y, float z) {
        int at = 0xa0 + row * 0x78;
        data.putInt(at, 0x78).putInt(at + 4, 7).putInt(at + 8, 3).putInt(at + 0x0c, 91);
        data.putInt(at + 0x18, classId).putFloat(at + 0x1c, 1);
        data.putFloat(at + 0x30, x).putFloat(at + 0x34, y).putFloat(at + 0x38, z);
        data.putInt(at + 0x48, -1).putInt(at + 0x58, -1);
    }
}
