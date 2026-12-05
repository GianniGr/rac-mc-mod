package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources.Problem.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources.LinkedWitness;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources.Row;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources.WitnessKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

public class Rac1LiftSourcesTest {
    public static Rac1Gameplay twoLiftGameplay() throws Exception {
        return gameplay(fixture());
    }

    public enum AuthoredChange { YAW, SCALE, PIVOT_Z, MODE, CYLINDER_LINK, CYLINDER_RECORD, STARTUP, BRANCH, PARAMETERS }

    public static Rac1Gameplay alteredFirstLift(AuthoredChange change) throws Exception {
        var fixture = fixture();
        int first = placement(17);
        switch (change) {
            case YAW -> fixture.putFloat(first + 0x44, 1);
            case SCALE -> fixture.putFloat(first + 0x1c, 1.5f);
            case PIVOT_Z -> fixture.putFloat(first + 0x38, 33.125f);
            case MODE -> fixture.putInt(first + 0x60, 0x20);
            case CYLINDER_LINK -> {
                fixture.putInt(CYLINDERS, 4);
                volume(fixture, 3, 10, 11, 30, 3);
                fixture.putInt(pvar(0) + 0xa0, 3); // A different record with identical bytes.
            }
            case CYLINDER_RECORD -> fixture.putFloat(cylinder(1) + 0x78, .5f);
            case STARTUP -> fixture.putInt(pvar(0) + 0xa4, 9);
            case BRANCH -> fixture.putInt(first + 0x14, 457);
            case PARAMETERS -> fixture.putInt(pvar(0) + 4, 1);
        }
        return gameplay(fixture);
    }

    public static Rac1Gameplay denseLiftCensus() throws Exception {
        var fixture = fixture();
        for (int row = 0; row < ROW_COUNT; row++) {
            int kind = placement(row) + 0x18;
            if (fixture.getInt(kind) == 123) fixture.putInt(kind, 715);
        }
        fixture.putInt(placement(0) + 0x18, 651); // In-area actor with missing PVAR.
        return gameplay(fixture);
    }
    private static final int PLACEMENTS = 0xa0;
    private static final int GROUPS = 0x2100;
    private static final int PVAR_TABLE = 0x2140;
    private static final int PVAR_DATA = 0x2200;
    private static final int CYLINDERS = 0x2800;
    private static final int ROW_COUNT = 50;
    private static final int PVAR_BYTES = 0x110;
    private static final SourceNamespace ARIDIA = new SourceNamespace(new LevelId(Game.RAC1, 2), "fixture-us");
    private static final Extent AREA = area(0, 0, 20, 50, 50, 70);

    @Test
    void discoversPerPlacementControlsAndKeepsEvidenceEvenWithIdenticalRawIdentityWords() throws Exception {
        var fixture = fixture();
        var scan = scan(fixture);
        var lifts = scan.candidates();
        assertEquals(List.of(17, 41), lifts.stream().map(lift -> lift.source().source().row()).toList());
        assertEquals(new Point(10, 11, 27.5), lifts.get(0).lower());
        assertEquals(new Point(10, 11, 33.5), lifts.get(0).upper());
        assertEquals(new Point(26, 22, 42.5), lifts.get(1).lower());
        assertEquals(new Point(26, 22, 58.5), lifts.get(1).upper());
        assertEquals(LiftImportSpec.Dock.UPPER, lifts.getFirst().initialDock());
        assertEquals(LiftImportSpec.Departure.RIDER_OR_OPPOSITE_DOCK, lifts.getLast().departure());
        assertEquals(20, lifts.getFirst().departure().horizontalRange());
        assertEquals(1, lifts.getFirst().departure().heightTolerance());
        assertEquals(lifts.getFirst().source().spawnIdentityWord(), lifts.getLast().source().spawnIdentityWord());
        assertNotEquals(lifts.getFirst().source().source(), lifts.getLast().source().source());

        var first = row(scan, 17);
        var control = first.cylinderControl().orElseThrow();
        assertEquals(1, control.cylinderWord());
        assertEquals(6, control.startupWord());
        assertEquals(0x1234, control.riderWords().getFirst());
        assertEquals(16, control.riderWords().size());
        assertEquals(0, row(scan, 41).cylinderControl().orElseThrow().cylinderWord());
        assertEquals(new Rac1Gameplay.SpawnOperands(44, 0, -117, -123, 456), first.spawn());
        assertEquals(new Rac1Gameplay.Point(10, 11, 33.25f), first.placement().pivot());
        assertEquals(new Rac1Gameplay.Point(0, 0, 0.75f), first.placement().rotation());
        assertEquals(1.25f, first.placement().scale());
        assertEquals(List.of(41, 17), first.groupMembers().stream().map(member -> member.source().row()).toList());
        assertEquals(List.of(4, 17, 20, 24, 41, 44, 45), scan.rows().stream().map(row -> row.placement().row()).toList());
        assertEquals(List.of(ROTATING_CONTROL, ARCHIVE_HANDLER_UNVERIFIED), row(scan, 4).problems());
        assertEquals(List.of(PATH_PLATFORM_CONTROL, ARCHIVE_HANDLER_UNVERIFIED), row(scan, 20).problems());
        assertEquals(List.of(CRANK_JOINT_CONTROL, ARCHIVE_HANDLER_UNVERIFIED), row(scan, 44).problems());
        assertEquals(Support.UNRESOLVED, scan.coverage().get(1).support());
        assertEquals("EXACT_FIT_PENDING", scan.coverage().get(1).detail());
        assertEquals(Support.UNRESOLVED, scan.coverage().get(6).support());
        assertEquals(List.of(OUTSIDE_AREA), row(scan, 45).problems());
        assertTrue(scan.coverage().stream().noneMatch(entry -> entry.support() == Support.PLAYABLE));
        assertThrows(UnsupportedOperationException.class, () -> scan.rows().clear());
        assertThrows(UnsupportedOperationException.class, () -> first.groupMembers().clear());
        assertThrows(UnsupportedOperationException.class, () -> control.riderWords().clear());

        // Different encounter ordering cannot renumber or select a lift by its position in the result.
        fixture.putInt(placement(4) + 0x18, 123).putInt(placement(30) + 0x18, 877);
        assertEquals(lifts, scan(fixture).candidates());
        fixture.putFloat(cylinder(1) + 0x38, 31);
        var changed = scan(fixture).candidates();
        assertEquals(lifts.getFirst().source(), changed.getFirst().source());
        assertEquals(new Point(10, 11, 28.5), changed.getFirst().lower());
        assertEquals(lifts.getLast(), changed.getLast());
        var pal = new SourceNamespace(ARIDIA.level(), "fixture-pal");
        assertNotEquals(lifts.getFirst().source(), Rac1LiftSources.scan(gameplay(fixture), pal, AREA)
                .candidates().getFirst().source());
    }

    @Test
    void stagesExactSubPvarModeInBothEditionNamespaces() throws Exception {
        var original = twoLiftGameplay();
        var changed = alteredFirstLift(AuthoredChange.MODE);
        for (String edition : List.of("PAL_V2_00", "NTSC_U_V1_00")) {
            var namespace = new SourceNamespace(ARIDIA.level(), edition);
            var baseline = Rac1LiftSources.scan(original, namespace, AREA);
            var scan = Rac1LiftSources.scan(changed, namespace, AREA);
            var first = row(scan, 17);
            assertEquals(0x20, first.placement().mode());
            assertTrue(first.problems().isEmpty());
            var candidate = first.candidate().orElseThrow();
            var zeroMode = row(baseline, 17).candidate().orElseThrow();
            assertEquals(zeroMode.lower(), candidate.lower());
            assertEquals(zeroMode.upper(), candidate.upper());
            assertEquals(zeroMode.initialDock(), candidate.initialDock());
            assertEquals(zeroMode.departure(), candidate.departure());
            assertEquals(zeroMode.witnessExtent(), candidate.witnessExtent());
            assertNotEquals(zeroMode.authoredFitDigest(), candidate.authoredFitDigest());
            assertEquals(row(baseline, 41), row(scan, 41));
            assertEquals("EXACT_FIT_PENDING", scan.coverage().get(1).detail());
        }
    }

    @Test
    void rejectsUnsupportedSerializedModesEvenWhenTheirLowBitsMatch() throws Exception {
        for (int mode : new int[]{
                0x01, 0x21, 0x100, 0x120, 0x8000, 0x8020, 0x10000, 0x10020, 0x200000, 0x80000020}) {
            assertRejected(fixture().putInt(placement(17) + 0x60, mode), PLACEMENT_MODE_UNSUPPORTED);
        }
    }

    @Test
    void neverInventsMissingRequiredCylinderAndRetainsOtherRows() throws Exception {
        var fixture = fixture().putInt(pvar(0) + 0xa0, -1);
        assertRejected(fixture, CYLINDER_UNRESOLVED);
        var absent = row(scan(fixture), 17).cylinderControl().orElseThrow();
        assertEquals(-1, absent.cylinderWord());
        assertEquals(LinkState.AUTHORED_NONE, absent.linkState());
        assertRejected(fixture.putInt(pvar(0) + 0xa0, 99), CYLINDER_UNRESOLVED);
        assertEquals(LinkState.INVALID, row(scan(fixture), 17).cylinderControl().orElseThrow().linkState());
        assertRejected(fixture.putInt(pvar(0) + 0xa0, -2), CYLINDER_UNRESOLVED);
        assertRejected(fixture.putInt(pvar(0) + 0xa0, 1).putFloat(cylinder(1) + 0x28, Float.NaN), CYLINDER_UNRESOLVED);
        assertRejected(fixture.putFloat(cylinder(1) + 0x28, 3).putInt(PVAR_TABLE + 4, 0xa4), PARAMETERS_UNRESOLVED);
        assertRejected(fixture.putInt(PVAR_TABLE + 4, PVAR_BYTES).putInt(placement(17) + 0x58, -1),
                PARAMETERS_UNRESOLVED);
        var missing = scan(fixture().putInt(0x68, 0));
        assertTrue(missing.candidates().isEmpty());
        assertEquals(List.of(CYLINDER_UNRESOLVED), row(missing, 17).problems());
        assertEquals(LinkState.MISSING, row(missing, 17).cylinderControl().orElseThrow().linkState());
    }

    @Test
    void holdsTiltShearDegenerateAxesAndVisitFlags() throws Exception {
        assertRejected(fixture().putFloat(cylinder(1) + 0x20, 0.5f), TILTED_CYLINDER);
        assertRejected(fixture().putFloat(cylinder(1) + 0x10, 0.5f), CYLINDER_SHAPE_UNSUPPORTED);
        assertRejected(fixture().putFloat(cylinder(1) + 0x28, 0), CYLINDER_SHAPE_UNSUPPORTED);
        assertRejected(fixture().putFloat(cylinder(1) + 0x68, 0), CYLINDER_SHAPE_UNSUPPORTED);
        assertRejected(fixture().putFloat(cylinder(1) + 0x40, -1), CYLINDER_SHAPE_UNSUPPORTED);
        assertRejected(fixture().putFloat(cylinder(1) + 0x14, 3), CYLINDER_SHAPE_UNSUPPORTED);
        assertRejected(fixture().putFloat(cylinder(1) + 0x38, Float.MAX_VALUE)
                .putFloat(cylinder(1) + 0x28, Float.MAX_VALUE).putFloat(cylinder(1) + 0x68, 1 / Float.MAX_VALUE),
                CYLINDER_SHAPE_UNSUPPORTED, AREA_BOUNDARY);
        assertRejected(fixture().putInt(placement(17) + 8, 1), VISIT_FLAGS_UNSUPPORTED);
    }

    @Test
    void exactModeStillRequiresNormalStartAndValidAridiaSourceShape() throws Exception {
        int first = placement(17);
        var fixture = fixture().putInt(first + 0x60, 0x20);
        assertRejected(fixture.putInt(pvar(0) + 0xa4, 0), SPECIAL_START_CONTROL);
        fixture.putInt(pvar(0) + 0xa4, 1);
        assertRejected(fixture.putInt(first + 0x4c, 1), ROOTED_PLACEMENT);
        fixture.putInt(first + 0x4c, 0);
        assertRejected(fixture.putFloat(first + 0x3c, 0.25f), PLACEMENT_TRANSFORM_UNSUPPORTED);
        fixture.putFloat(first + 0x3c, 0);
        assertRejected(fixture.putFloat(first + 0x1c, 0), PLACEMENT_TRANSFORM_UNSUPPORTED);
        fixture.putFloat(first + 0x1c, 1.25f);
        assertRejected(fixture.putInt(pvar(0) + 0xa0, -1), CYLINDER_UNRESOLVED);
        fixture.putInt(pvar(0) + 0xa0, 1);
        assertRejected(fixture.putFloat(cylinder(1) + 0x10, 0.5f), CYLINDER_SHAPE_UNSUPPORTED);
        fixture.putFloat(cylinder(1) + 0x10, 0);
        assertRejected(fixture.putFloat(cylinder(1) + 0x30, 50), AREA_BOUNDARY);
        fixture.putFloat(cylinder(1) + 0x30, 10);
        var otherArchive = new SourceNamespace(new LevelId(Game.RAC1, 1), ARIDIA.verifiedEdition());
        var otherScan = Rac1LiftSources.scan(gameplay(fixture), otherArchive, AREA);
        assertEquals(List.of(ARCHIVE_HANDLER_UNVERIFIED), row(otherScan, 17).problems());
        assertTrue(otherScan.candidates().isEmpty());
    }

    @Test
    void verifiesGroupAgreementAndRejectsDuplicateMembersWithoutTreatingGroupAsActivation() throws Exception {
        var duplicate = scan(fixture().putShort(GROUPS + 0x14, (short) 17));
        assertTrue(duplicate.candidates().isEmpty());
        assertEquals(List.of(GROUP_UNRESOLVED), row(duplicate, 17).problems());
        assertEquals(List.of(GROUP_UNRESOLVED), row(duplicate, 41).problems());
        var undeclaredMember = scan(fixture().putInt(placement(41) + 0x48, -1));
        assertEquals(List.of(GROUP_UNRESOLVED), row(undeclaredMember, 17).problems());
        assertTrue(row(undeclaredMember, 41).candidate().isPresent());
        assertRejected(fixture().putInt(placement(17) + 0x48, 4)
                .putShort(GROUPS + 0x14, (short) 0x8029), GROUP_UNRESOLVED);
    }

    @Test
    void includesLinkedWitnessesAndExplainsCrossingAndDistantRows() throws Exception {
        var fixture = fixture().putFloat(placement(17) + 0x38, 40);
        var crossing = Rac1LiftSources.scan(gameplay(fixture), ARIDIA, area(8, 8, 28, 12, 14, 29));
        assertEquals(List.of(AREA_BOUNDARY), row(crossing, 17).problems());
        assertEquals(List.of(OUTSIDE_AREA), row(crossing, 41).problems());
        assertTrue(crossing.candidates().isEmpty());

        var cylinderOutside = fixture().putFloat(cylinder(1) + 0x30, 50);
        assertRejected(cylinderOutside, AREA_BOUNDARY);
        var stopsOutside = Rac1LiftSources.scan(gameplay(fixture()), ARIDIA, area(0, 0, 20, 50, 50, 58));
        assertEquals(List.of(AREA_BOUNDARY), row(stopsOutside, 41).problems()); // Cylinder ends at 58, stop is 58.5.
    }

    @Test
    void rotatingCensusUsesStopsWallAndYawWitnessWithoutOfferingTravel() throws Exception {
        var fixture = fixture();
        int at = placement(4);
        int wall = 0x2a00;
        int yaw = 0x2b00;
        fixture.putInt(0x70, wall).putInt(0x60, yaw)
                .putInt(at + 0x58, 2).putFloat(at + 0x30, 99);
        fixture.putInt(PVAR_TABLE + 16, 2 * PVAR_BYTES).putInt(PVAR_TABLE + 20, PVAR_BYTES);
        fixture.putFloat(pvar(2) + 0x60, 33).putFloat(pvar(2) + 0x64, 21)
                .putInt(pvar(2) + 0x68, 0).putInt(pvar(2) + 0x6c, 0);
        fixture.putInt(wall, 1).putInt(wall + 4, 0x20).putInt(wall + 8, 0x30)
                .putInt(wall + 0x20, 2)
                .putFloat(wall + 0x30, -10).putFloat(wall + 0x34, 20).putFloat(wall + 0x38, 30)
                .putFloat(wall + 0x40, 100).putFloat(wall + 0x44, 20).putFloat(wall + 0x48, 30);
        fixture.putInt(yaw, 1).putFloat(yaw + 0x40, 25).putFloat(yaw + 0x44, 20).putFloat(yaw + 0x48, 30);
        var rilgar = new SourceNamespace(new LevelId(Game.RAC1, 5), "fixture-us");
        var crossing = Rac1LiftSources.scan(gameplay(fixture), rilgar, AREA);
        assertEquals(List.of(ROTATING_CONTROL, AREA_BOUNDARY), row(crossing, 4).problems());
        assertTrue(crossing.candidates().isEmpty());

        fixture.putInt(pvar(2) + 0x68, 3); // Malformed wall cannot hide the valid yaw cube.
        var malformedWall = Rac1LiftSources.scan(gameplay(fixture), rilgar, AREA);
        assertEquals(List.of(ROTATING_CONTROL, LINKED_WITNESS_UNRESOLVED, AREA_BOUNDARY),
                row(malformedWall, 4).problems());
        fixture.putInt(pvar(2) + 0x68, -1);
        var wallAbsent = row(Rac1LiftSources.scan(gameplay(fixture), rilgar, AREA), 4);
        assertEquals(List.of(ROTATING_CONTROL, AREA_BOUNDARY), wallAbsent.problems());
        assertEquals(new LinkedWitness(WitnessKind.WALL_SPLINE, -1, LinkState.AUTHORED_NONE),
                wallAbsent.links().getFirst());
    }

    @Test
    void pathCensusDistinguishesInertFromMissingAndUsesAuthoredEndpointsAndSeparateGates() throws Exception {
        var fixture = fixture();
        int at = placement(20);
        int travel = 0x2a00;
        int activation = 0x2b00;
        fixture.putInt(0x70, travel).putInt(0x60, activation).putInt(at + 0x58, 2).putFloat(at + 0x30, 99);
        fixture.putInt(PVAR_TABLE + 16, 2 * PVAR_BYTES).putInt(PVAR_TABLE + 20, PVAR_BYTES);
        fixture.putInt(pvar(2) + 0xb4, 0).putInt(pvar(2) + 0xc0, 0).putInt(pvar(2) + 0xcc, -1);
        fixture.putInt(travel, 1).putInt(travel + 4, 0x20).putInt(travel + 8, 0x30)
                .putInt(travel + 0x20, 2)
                .putFloat(travel + 0x30, 5).putFloat(travel + 0x34, 20).putFloat(travel + 0x38, 30)
                .putFloat(travel + 0x40, 100).putFloat(travel + 0x44, 20).putFloat(travel + 0x48, 30);
        fixture.putInt(activation, 1).putFloat(activation + 0x40, 110)
                .putFloat(activation + 0x44, 20).putFloat(activation + 0x48, 30);
        var novalis = namespace(1);
        var scan = Rac1LiftSources.scan(gameplay(fixture), novalis, AREA);
        var path = row(scan, 20);
        assertEquals(List.of(PATH_PLATFORM_CONTROL, AREA_BOUNDARY), path.problems());
        assertEquals(5, path.observedExtent().min().x()); // The points already occupy source space.
        assertEquals(110, path.observedExtent().max().x());
        assertEquals(List.of(new LinkedWitness(WitnessKind.TRAVEL_PATH, 0, LinkState.PRESENT),
                new LinkedWitness(WitnessKind.ACTIVATE_CUBOID, 0, LinkState.PRESENT),
                new LinkedWitness(WitnessKind.APPEAR_CUBOID, -1, LinkState.AUTHORED_NONE)), path.links());
        assertTrue(path.candidate().isEmpty());

        fixture.putFloat(at + 0x30, 25).putInt(pvar(2) + 0xb4, -1);
        scan = Rac1LiftSources.scan(gameplay(fixture), novalis, AREA);
        assertEquals(List.of(PATH_PLATFORM_CONTROL, NO_TRAVEL_PATH), row(scan, 20).problems());
        assertEquals(Support.SCENERY_ONLY,
                scan.coverage().stream().filter(c -> c.scope().startsWith("lift row 20 ")).findFirst().orElseThrow().support());
        fixture.putInt(pvar(2) + 0xb4, 0).putInt(0x70, 0);
        assertTrue(row(Rac1LiftSources.scan(gameplay(fixture), novalis, AREA), 20)
                .problems().contains(LINKED_WITNESS_UNRESOLVED));
    }

    @Test
    void crankWitnessesRequireRemapClassAndUnconditionalTargetWithoutInstallingAnUnportedLevel() throws Exception {
        var fixture = fixture();
        int at = placement(44);
        int fixups = 0x2120;
        fixture.putInt(0x50, fixups).putInt(at + 0x58, 2).putInt(placement(43) + 0x18, 280);
        fixture.putInt(PVAR_TABLE + 16, 2 * PVAR_BYTES).putInt(PVAR_TABLE + 20, PVAR_BYTES);
        fixture.putInt(pvar(2), 43).putInt(pvar(2) + 4, 42);
        fixture.putInt(fixups, 2).putInt(fixups + 4, 0).putInt(fixups + 8, 2)
                .putInt(fixups + 12, 4).putInt(fixups + 16, -1);
        fixture.putInt(placement(7) + 0x18, 432).putInt(placement(7) + 0x58, 2)
                .putInt(placement(8) + 0x18, 1052).putInt(placement(8) + 0x58, 2);
        var eudora = namespace(4);
        var scan = Rac1LiftSources.scan(gameplay(fixture), eudora, AREA);
        assertEquals(List.of(CRANK_JOINT_CONTROL), row(scan, 44).problems());
        assertEquals(List.of(new LinkedWitness(WitnessKind.CRANK, 43, LinkState.PRESENT),
                new LinkedWitness(WitnessKind.CARRIED_MOBY, 42, LinkState.PRESENT)), row(scan, 44).links());
        for (int follower : new int[]{7, 8}) {
            assertEquals(List.of(CRANK_FOLLOWER_CONTROL), row(scan, follower).problems());
            assertEquals(List.of(new LinkedWitness(WitnessKind.CRANK, 43, LinkState.PRESENT)),
                    row(scan, follower).links());
        }
        assertTrue(scan.candidates().isEmpty());

        fixture.putInt(placement(43) + 0x18, 123).putInt(placement(42) + 8, 1);
        var wrong = row(Rac1LiftSources.scan(gameplay(fixture), eudora, AREA), 44);
        assertEquals(List.of(CRANK_JOINT_CONTROL, LINKED_WITNESS_UNRESOLVED), wrong.problems());
        assertEquals(LinkState.WRONG_CLASS, wrong.links().getFirst().state());
        assertEquals(LinkState.CONDITIONAL_TARGET, wrong.links().getLast().state());
        assertEquals(LinkState.WRONG_CLASS,
                row(Rac1LiftSources.scan(gameplay(fixture), eudora, AREA), 7).links().getFirst().state());
        fixture.putInt(fixups + 12, 0); // Duplicate crank fixup; absent carried fixup.
        var missing = row(Rac1LiftSources.scan(gameplay(fixture), eudora, AREA), 44);
        assertEquals(LinkState.INVALID, missing.links().getFirst().state());
        assertEquals(LinkState.MISSING, missing.links().getLast().state());
    }

    @Test
    void additionalRegisteredControlFamiliesAreCensusedWithoutNewMotion() throws Exception {
        var fixture = fixture();
        fixture.putInt(placement(5) + 0x18, 703).putInt(placement(6) + 0x18, 715)
                .putInt(placement(7) + 0x18, 432).putInt(placement(8) + 0x18, 1052)
                .putInt(placement(9) + 0x18, 424).putInt(placement(10) + 0x18, 240);
        fixture.putInt(placement(9) + 0x58, 2).putInt(placement(10) + 0x58, 2);
        fixture.putInt(PVAR_TABLE + 16, 2 * PVAR_BYTES).putInt(PVAR_TABLE + 20, PVAR_BYTES);
        fixture.putInt(pvar(2) + 0x80, -1).putInt(pvar(2) + 0xe4, 3)
                .putInt(pvar(2) + 0xdc, -1).putInt(pvar(2) + 0xfc, -1);
        var data = gameplay(fixture);
        var novalis = Rac1LiftSources.scan(data, namespace(1), AREA);
        assertEquals(List.of(CYCLIC_PISTON_CONTROL), row(novalis, 5).problems());
        assertEquals(List.of(CYCLIC_PISTON_CONTROL), row(novalis, 6).problems());
        var eudora = Rac1LiftSources.scan(data, namespace(4), AREA);
        assertEquals(List.of(CRANK_FOLLOWER_CONTROL, PARAMETERS_UNRESOLVED), row(eudora, 7).problems());
        assertEquals(List.of(CRANK_FOLLOWER_CONTROL, PARAMETERS_UNRESOLVED), row(eudora, 8).problems());
        var batalia = Rac1LiftSources.scan(data, namespace(8), AREA);
        assertEquals(List.of(FERRY_CONTROL, NO_TRAVEL_PATH), row(batalia, 9).problems());
        var hoven = Rac1LiftSources.scan(data, namespace(12), AREA);
        assertEquals(List.of(HOVER_PLATFORM_CONTROL, STATIC_HOVER_MODE), row(hoven, 10).problems());
        assertTrue(List.of(novalis, eudora, batalia, hoven).stream().allMatch(scan -> scan.candidates().isEmpty()));
    }

    @Test
    void fitAdmissionRequiresTheSelectedSourceAndExactAreaAndSweepBeforeCallingOwner() throws Exception {
        var scan = scan(fixture());
        var expected = scan.candidates().getFirst();
        var source = expected.source();
        var sweep = area(9, 10, 27, 11, 12, 34);
        LiftImportSpec.ExactFit<String> shouldNotCall = (candidate, extent) -> fail("fit called for a denied request");
        assertTrue(scan.admit(source, area(0, 0, 20, 49, 50, 70), sweep, shouldNotCall).isEmpty());
        assertTrue(scan.admit(source, AREA, area(9, 10, 28, 11, 12, 34), shouldNotCall).isEmpty());
        assertTrue(scan.admit(source, AREA, area(-1, 10, 27, 11, 12, 34), shouldNotCall).isEmpty());
        assertTrue(scan.admit(new MemberSpec(source.source(), 877, source.spawnIdentityWord()),
                AREA, sweep, shouldNotCall).isEmpty());
        assertTrue(scan.admit(new MemberSpec(source.source(), 651, 99), AREA, sweep, shouldNotCall).isEmpty());
        assertTrue(scan.admit(row(scan, 4).source(), AREA, sweep, shouldNotCall).isEmpty());
        assertTrue(scan.admit(source, AREA, sweep, (candidate, extent) -> Optional.empty()).isEmpty());
        assertEquals(Optional.of("verified"), scan.admit(source, AREA, sweep, (candidate, extent) -> {
            assertSame(expected, candidate);
            assertEquals(sweep, extent);
            return Optional.of("verified");
        }));
    }

    private static void assertRejected(ByteBuffer fixture, Rac1LiftSources.Problem... reasons) throws Exception {
        var scan = scan(fixture);
        assertEquals(List.of(reasons), row(scan, 17).problems());
        assertEquals(List.of(41), scan.candidates().stream().map(lift -> lift.source().source().row()).toList());
    }

    private static Rac1LiftSources.LiftScan scan(ByteBuffer fixture) throws Exception {
        return Rac1LiftSources.scan(gameplay(fixture), ARIDIA, AREA);
    }

    private static SourceNamespace namespace(int archive) {
        return new SourceNamespace(new LevelId(Game.RAC1, archive), ARIDIA.verifiedEdition());
    }

    private static Rac1Gameplay gameplay(ByteBuffer fixture) throws Exception {
        return Rac1Gameplay.decode(fixture, ROW_COUNT);
    }

    private static Row row(Rac1LiftSources.LiftScan scan, int row) {
        return scan.rows().stream().filter(entry -> entry.source().source().row() == row).findFirst().orElseThrow();
    }

    private static Extent area(double x0, double y0, double z0, double x1, double y1, double z1) {
        return new Extent(new Point(x0, y0, z0), new Point(x1, y1, z1));
    }

    private static int placement(int row) { return PLACEMENTS + 0x10 + row * 0x78; }
    private static int pvar(int index) { return PVAR_DATA + index * PVAR_BYTES; }
    private static int cylinder(int index) { return CYLINDERS + 0x10 + index * 0x80; }

    private static ByteBuffer fixture() {
        var bytes = ByteBuffer.allocate(0x2c00).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, PLACEMENTS).putInt(0x48, GROUPS).putInt(0x54, PVAR_TABLE)
                .putInt(0x58, PVAR_DATA).putInt(0x68, CYLINDERS).putInt(PLACEMENTS, ROW_COUNT);
        for (int row = 0; row < ROW_COUNT; row++) {
            int at = placement(row);
            bytes.putInt(at, 0x78).putInt(at + 0x18, 123).putFloat(at + 0x1c, 1)
                    .putFloat(at + 0x30, 10).putFloat(at + 0x38, 35)
                    .putInt(at + 0x48, -1).putInt(at + 0x58, -1);
        }
        bytes.putInt(placement(4) + 0x18, 877).putInt(placement(20) + 0x18, 726)
                .putInt(placement(24) + 0x18, 1141).putInt(placement(44) + 0x18, 434)
                .putInt(placement(45) + 0x18, 651).putFloat(placement(45) + 0x30, 100);
        lift(bytes, 17, 0, 10, 11, 33.25f);
        lift(bytes, 41, 1, 26, 22, 57);
        lift(bytes, 45, 3, 100, 11, 35);
        bytes.putInt(placement(45) + 0x48, -1);
        int first = placement(17);
        bytes.putInt(first + 4, 44).putInt(first + 0x10, -123).putInt(first + 0x14, 456)
                .putFloat(first + 0x1c, 1.25f).putFloat(first + 0x44, 0.75f);
        bytes.putInt(GROUPS, 1).putInt(GROUPS + 4, 4)
                .putShort(GROUPS + 0x14, (short) 41).putShort(GROUPS + 0x16, (short) 0x8011);
        bytes.putInt(pvar(0) + 0x60, 0x1234).putInt(pvar(0) + 0xa0, 1).putInt(pvar(0) + 0xa4, 6);
        bytes.putInt(pvar(1) + 0xa0, 0).putInt(pvar(1) + 0xa4, 7);
        bytes.putInt(pvar(3) + 0xa0, 2).putInt(pvar(3) + 0xa4, 1);
        bytes.putInt(CYLINDERS, 3);
        volume(bytes, 0, 25.75f, 22, 50, 8);
        volume(bytes, 1, 10, 11, 30, 3);
        volume(bytes, 2, 100, 11, 35, 3);
        return bytes;
    }

    private static void lift(ByteBuffer bytes, int row, int index, float x, float y, float z) {
        int at = placement(row);
        bytes.putInt(at + 0x0c, -117).putInt(at + 0x18, 651).putFloat(at + 0x30, x)
                .putFloat(at + 0x34, y).putFloat(at + 0x38, z).putInt(at + 0x48, 0).putInt(at + 0x58, index);
        bytes.putInt(PVAR_TABLE + index * 8, index * PVAR_BYTES).putInt(PVAR_TABLE + index * 8 + 4, PVAR_BYTES);
    }

    private static void volume(ByteBuffer bytes, int index, float x, float y, float z, float halfHeight) {
        int at = cylinder(index);
        bytes.putFloat(at, -2).putFloat(at + 0x14, -2).putFloat(at + 0x28, halfHeight)
                .putFloat(at + 0x30, x).putFloat(at + 0x34, y).putFloat(at + 0x38, z)
                .putFloat(at + 0x40, -0.5f).putFloat(at + 0x54, -0.5f).putFloat(at + 0x68, 1 / halfHeight);
    }
}
