package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Problem.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.EulerX;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Problem;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Translation;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisCrankSourceFit;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.junit.jupiter.api.Test;

class Rac1CrankSourcesTest {
    @Test
    void discoversTwoIndependentTranslationPairsInPlacementOrderWithReorderedParameters() throws Exception {
        var fixture = new Fixture(7, 6, 4, 2);
        fixture.crank(4, 0, 40, 50, 60, .4f, 3.5f, 0, 1, 2);
        fixture.crank(1, 4, 10, 20, 30, -.2f, 1.5f, 1, -1, 0);
        fixture.slider(6, 1, 4, 6, 7, 8, .1f, 1, 3, 5);
        fixture.slider(2, 5, 1, -3, -4, 11, .6f, 2, -10, -20);
        fixture.slider(3, 2, 4, 50, 60, 70, .2f, 1, 37, 45);
        fixture.slider(0, 3, 1, 9, 8, 7, .3f, .5f, 20, 25);
        fixture.fixup(0, 5, 0).fixup(1, 1, 0).fixup(2, 2, 0).fixup(3, 3, 0);
        var census = Rac1CrankSources.inspect(fixture.decode());
        assertTrue(census.unlinked().isEmpty());
        assertEquals(List.of(1, 4), census.groups().stream().map(g -> g.crank().placement().row()).toList());
        var first = census.groups().getFirst();
        var other = census.groups().getLast();
        assertEquals(List.of(0, 2), first.receivers().stream().map(r -> r.placement().row()).toList());
        assertEquals(List.of(3, 6), other.receivers().stream().map(r -> r.placement().row()).toList());
        assertEquals(new Point(9, 8, 7), first.receivers().getFirst().placement().pivot());
        assertEquals(new Translation(20, 25), first.receivers().getFirst().motion().orElseThrow());
        assertEquals(new Translation(-10, -20), first.receivers().getLast().motion().orElseThrow());
        assertEquals(new Translation(37, 45), other.receivers().getFirst().motion().orElseThrow());

        var settings = other.crank().settings().orElseThrow();
        assertEquals(3.5f, settings.turns());
        assertEquals(2, settings.rearm());
        // Cuboid #1 is also the first crank's row number; that's irrelevant to a cuboid role.
        assertEquals(1, settings.checkpoint().index());
        assertEquals(new Point(101, 0, 0), settings.checkpoint().lookup().value().orElseThrow().centre());
        assertEquals(0, settings.camera().lookup().value().orElseThrow().index());
        assertEquals(1.25f, settings.cameraStartSlope());
        assertEquals(-.5f, settings.cameraEndSlope());
        assertEquals(LinkState.AUTHORED_NONE, first.crank().settings().orElseThrow().checkpoint().lookup().state());
        assertThrows(UnsupportedOperationException.class, () -> first.receivers().clear());
    }

    @Test
    void acceptsOnlyTheMarkedReceiverRoleAndDistinguishesAuthoredNone() throws Exception {
        var wrongOffset = pair().fixup(0, 1, 8);
        assertUnlinked(MISSING_MOBY_FIXUP, wrongOffset);
        assertUnlinked(MISSING_MOBY_FIXUP, pair().fixup(0, 0, 0)); // Marked on the other record.
        assertUnlinked(MISSING_MOBY_FIXUP, pair().withoutBlock(0x50));
        assertUnlinked(AUTHORED_NONE, wrongOffset.word(1, 0, -1));
        assertUnlinked(NO_PARAMETERS, pair().placementWord(1, 0x58, -1));
        assertUnlinked(MISSING_PARAMETERS, pair().withoutBlock(0x58));
        assertUnlinked(WRONG_TARGET_CLASS, pair().word(1, 0, 2));
    }

    @Test
    void rejectsMalformedLinkAndParameterExtents() throws Exception {
        assertUnlinked(MALFORMED_MOBY_LINK, pair().word(1, 0, -2));
        assertUnlinked(MALFORMED_MOBY_LINK, pair().word(1, 0, 3));
        assertUnlinked(MALFORMED_MOBY_LINK, pair().fixup(1, 1, 0)); // Duplicate fixup.
        var unterminated = pair().fixup(1, 0, 4);
        unterminated.bytes.putInt(unterminated.table - Integer.BYTES, 0); // Last entry lacks both field and sentinel.
        assertUnlinked(MALFORMED_MOBY_LINK, unterminated);
        assertUnlinked(MALFORMED_PARAMETERS, pair().length(1, Integer.MAX_VALUE));
        assertUnlinked(SHORT_RECORD, pair().length(1, 3));
    }

    @Test
    void linkedShortNonfiniteInactiveAndSharedReceiversStayInTheirGroup() throws Exception {
        assertLinkedProblem(SHORT_RECORD, pair().length(1, 0x1b));
        assertLinkedProblem(NONFINITE_FIELD, pair().decimal(1, 0x0c, Float.NaN));
        assertLinkedProblem(NONFINITE_FIELD, pair().decimal(1, 0x10, Float.NEGATIVE_INFINITY));
        assertLinkedProblem(INACTIVE_ENDPOINT, pair().decimal(1, 0x10, 0));
        assertLinkedProblem(SHARED_PARAMETERS, pair().placementWord(2, 0x58, 1));
        assertLinkedProblem(SHORT_RECORD, pair().placementWord(1, 0x18, 641).length(1, 0x0b));
        assertLinkedProblem(NONFINITE_FIELD, pair().placementWord(1, 0x18, 641).decimal(1, 8, Float.NaN));
    }

    @Test
    void crankFieldsAreBoundedAndNeverUsedAsReceiverFixups() throws Exception {
        assertCrankProblem(SHORT_RECORD, pair().length(0, 0x3f));
        assertCrankProblem(NONFINITE_FIELD, pair().decimal(0, 0x30, Float.POSITIVE_INFINITY));
        assertCrankProblem(INVALID_TURNS, pair().decimal(0, 0x30, 0));
        assertCrankProblem(NONFINITE_FIELD, pair().decimal(0, 0x28, Float.NaN));
        assertCrankProblem(MALFORMED_CUBOID, pair().word(0, 0x34, 1));
        assertCrankProblem(MALFORMED_CUBOID, pair().word(0, 0x20, -2));
        assertCrankProblem(SHARED_PARAMETERS, pair().placementWord(2, 0x58, 0));
        var fixture = pair().word(0, 0x34, 0).fixup(1, 0, 0x34).withoutBlock(0x60);
        var crank = Rac1CrankSources.inspect(fixture.decode()).groups().getFirst().crank();
        assertEquals(LinkState.MISSING, crank.settings().orElseThrow().checkpoint().lookup().state());
        assertEquals(LinkState.MISSING, crank.settings().orElseThrow().camera().lookup().state());
    }

    @Test
    void stagesOnlyTheExactNovalisTranslationGroupAndHoldsTheWholeMixedGroup() throws Exception {
        var data = NovalisCrankSourceFit.stage(novalis().decode());
        assertEquals(2, data.value().census().groups().size());
        var mixed = data.value().census().groups().getLast();
        // Source order places the rotator first. Incumbent application order places it last.
        assertEquals(List.of(672, 685, 686), mixed.receivers().stream().map(r -> r.placement().row()).toList());
        assertEquals(new EulerX(75.745003f), mixed.receivers().getFirst().motion().orElseThrow());
        assertEquals(55, mixed.crank().settings().orElseThrow().checkpoint().index());
        var fit = assertSingleNovalisFit(data);
        assertEquals(List.of(683, 684), fit.receivers().stream().map(r -> r.placement()).toList());
        for (int i = 0; i < fit.receivers().size(); i++) {
            var actual = fit.receivers().get(i).track();
            var legacy = NovalisMechanismTracks.RECEIVERS.get(i).track();
            for (double progress : List.of(0.0, .35, 1.0)) {
                assertTrue(actual.sample(progress).pivot().distanceTo(legacy.sample(progress).pivot()) < 1e-4);
                assertTrue(actual.sample(progress).axisX().distanceTo(legacy.sample(progress).axisX()) < 1e-4);
            }
            assertEquals(legacy.localPieces(), actual.localPieces());
        }
        assertEquals(Support.SCENERY_ONLY, coverageFor(data.coverage(), 296));
        assertEquals(Support.UNSUPPORTED, coverageFor(data.coverage(), 297));
        assertNoLiveClaim(data.coverage());
    }

    @Test
    void mixedRosterNeverDegradesToItsSlidersWhenTheRotatorChangesOrIsMissing() throws Exception {
        for (var fixture : List.of(novalis().decimal(6, 8, 90), novalis().word(6, 0, -1),
                novalis().length(6, 8), novalis().placementWord(672, 0x18, 0))) {
            var data = NovalisCrankSourceFit.stage(fixture.decode());
            assertSingleNovalisFit(data);
            assertEquals(Support.UNRESOLVED, coverageFor(data.coverage(), 297));
            assertNoLiveClaim(data.coverage());
        }
    }

    @Test
    void firstAdapterRejectsDifferentShapeRosterAmbiguousLinksAndUnsupportedCrankSettings() throws Exception {
        var extra = novalis();
        extra.slider(650, 7, 296, 50, 60, 70, 0, 1, 30, 40);
        extra.fixup(5, 7, 0);
        var unrelatedUnresolved = novalis();
        unrelatedUnresolved.slider(650, 7, 297, 50, 60, 70, 0, 1, 30, 40);
        for (var fixture : List.of(novalis().decimal(0, 0x0c, 160), novalis().word(0, 0, 297),
                novalis().fixup(5, 0, 0), novalis().length(0, 0x14),
                novalis().decimal(1, 0x30, 1.5f), novalis().word(1, 0x38, 1),
                novalis().word(1, 0x34, 55), novalis().withoutBlock(0x60), extra, unrelatedUnresolved)) {
            var data = NovalisCrankSourceFit.stage(fixture.decode());
            assertTrue(data.value().translationFits().isEmpty());
            assertNoLiveClaim(data.coverage());
        }
    }

    private static NovalisCrankSourceFit.TranslationFit assertSingleNovalisFit(
            Data<NovalisCrankSourceFit.Staged> data) {
        assertEquals(1, data.value().translationFits().size());
        var fit = data.value().translationFits().getFirst();
        assertEquals(NovalisCranks.id(296), fit.crankId());
        return fit;
    }

    private static Support coverageFor(List<Coverage> coverage, int row) {
        return coverage.stream().filter(entry -> entry.scope().endsWith("/" + row)).findFirst().orElseThrow().support();
    }

    private static void assertNoLiveClaim(List<Coverage> coverage) {
        assertTrue(coverage.stream().noneMatch(entry -> entry.support() == Support.PLAYABLE));
    }

    private static void assertUnlinked(Problem problem, Fixture fixture) throws Exception {
        var census = Rac1CrankSources.inspect(fixture.decode());
        assertTrue(census.groups().stream().allMatch(group -> group.receivers().isEmpty()));
        assertEquals(1, census.unlinked().size());
        var receiver = census.unlinked().getFirst();
        assertEquals(problem, receiver.problem().orElseThrow());
        assertTrue(receiver.crankRow().isEmpty());
        assertTrue(receiver.motion().isEmpty());
    }

    private static void assertLinkedProblem(Problem problem, Fixture fixture) throws Exception {
        var census = Rac1CrankSources.inspect(fixture.decode());
        assertTrue(census.unlinked().isEmpty());
        var receiver = census.groups().getFirst().receivers().getFirst();
        assertEquals(0, receiver.crankRow().orElseThrow());
        assertEquals(problem, receiver.problem().orElseThrow());
        assertTrue(receiver.motion().isEmpty());
    }

    private static void assertCrankProblem(Problem problem, Fixture fixture) throws Exception {
        var group = Rac1CrankSources.inspect(fixture.decode()).groups().getFirst();
        assertEquals(1, group.receivers().size());
        assertEquals(problem, group.crank().problem().orElseThrow());
        assertTrue(group.crank().settings().isEmpty());
    }

    private static Fixture pair() {
        var fixture = new Fixture(3, 2, 2, 1);
        fixture.crank(0, 0, 1, 2, 3, 0, 1, 0, -1, 0);
        fixture.slider(1, 1, 0, 10, 20, 30, 0, 1, 40, 50);
        return fixture.fixup(0, 1, 0);
    }

    /** Public L01 reference literals from the incumbent; all other rows/cuboids are synthetic padding. */
    private static Fixture novalis() {
        return novalis(687);
    }

    static ByteBuffer novalisGameplay(int rows, boolean crowded) {
        var fixture = novalis(rows);
        if (crowded) {
            for (int row = 10; row < 30; row++) fixture.placementWord(row, 0x18, Rac1CrankSources.CRANK);
        }
        return fixture.bytes;
    }

    private static Fixture novalis(int rows) {
        var fixture = new Fixture(rows, 8, 6, 56);
        fixture.crank(296, 1, 172.849899f, 90.588112f, 62, -1.005348f, 1, 0, -1, 0);
        fixture.crank(297, 4, 109.812523f, 93.463760f, 57, 1.226804f, 1, 1, 55, 0);
        fixture.slider(683, 0, 296, 174.561996f, 87.790001f, 62, .610865f, 1.1f, 173, 87);
        fixture.slider(684, 5, 296, 175, 87, 62, -2.530727f, 1.1f, 176.274002f, 87.891998f);
        fixture.slider(685, 2, 297, 112.725998f, 100.975998f, 57, 2.879793f, 1.25f, 114.384003f, 100.334999f);
        fixture.slider(686, 3, 297, 113, 102, 57, -.261799f, 1.25f, 111.292f, 102.458f);
        fixture.place(672, 6, 641, 153.835007f, 136, 66.815002f, -.889769f, 1, 0x0c);
        fixture.word(6, 0, 297).decimal(6, 8, 75.745003f);
        return fixture.fixup(0, 3, 0).fixup(1, 6, 0).fixup(2, 0, 0).fixup(3, 2, 0).fixup(4, 5, 0);
    }

    private static final class Fixture {
        private static final int MOBYS = 0xa0;
        private static final int MOBY_SIZE = 0x78;
        private static final int PVAR_SLOT = 0x40;
        private final ByteBuffer bytes;
        private final int rows;
        private final int links;
        private final int table;
        private final int pvars;

        Fixture(int rows, int parameters, int fixups, int cuboids) {
            this.rows = rows;
            links = MOBYS + 0x10 + rows * MOBY_SIZE;
            table = links + fixups * 8 + Integer.BYTES;
            pvars = table + parameters * 8;
            int cuboidBlock = pvars + parameters * PVAR_SLOT;
            bytes = ByteBuffer.allocate(cuboidBlock + 0x10 + cuboids * 0x80).order(ByteOrder.LITTLE_ENDIAN);
            bytes.putInt(0x44, MOBYS).putInt(MOBYS, rows).putInt(0x50, links).putInt(0x54, table)
                    .putInt(0x58, pvars).putInt(0x60, cuboidBlock).putInt(cuboidBlock, cuboids);
            bytes.putInt(links, -1);
            for (int row = 0; row < rows; row++) placementWord(row, 0, MOBY_SIZE).placementWord(row, 0x58, -1);
            for (int index = 0; index < cuboids; index++) bytes.putFloat(cuboidBlock + 0x40 + index * 0x80, 100 + index);
        }

        Fixture fixup(int slot, int parameter, int field) {
            bytes.putInt(links + slot * 8, parameter).putInt(links + slot * 8 + 4, field)
                    .putInt(links + (slot + 1) * 8, -1);
            return this;
        }

        Fixture withoutBlock(int directoryField) {
            bytes.putInt(directoryField, 0);
            return this;
        }

        Fixture placementWord(int row, int field, int word) {
            bytes.putInt(MOBYS + 0x10 + row * MOBY_SIZE + field, word);
            return this;
        }

        void place(int row, int parameter, int sourceClass, float x, float y, float z, float yaw,
                   float scale, int size) {
            placementWord(row, 0x18, sourceClass).placementWord(row, 0x58, parameter);
            int at = MOBYS + 0x10 + row * MOBY_SIZE;
            bytes.putFloat(at + 0x1c, scale).putFloat(at + 0x30, x).putFloat(at + 0x34, y)
                    .putFloat(at + 0x38, z).putFloat(at + 0x44, yaw);
            bytes.putInt(table + parameter * 8, parameter * PVAR_SLOT);
            length(parameter, size);
        }

        void crank(int row, int parameter, float x, float y, float z, float yaw, float turns,
                   int camera, int checkpoint, int rearm) {
            place(row, parameter, 280, x, y, z, yaw, 1, 0x40);
            word(parameter, 0x20, camera).decimal(parameter, 0x28, 1.25f).decimal(parameter, 0x2c, -.5f)
                    .decimal(parameter, 0x30, turns).word(parameter, 0x34, checkpoint).word(parameter, 0x38, rearm);
        }

        void slider(int row, int parameter, int crank, float x, float y, float z, float yaw,
                    float scale, float endX, float endY) {
            place(row, parameter, 665, x, y, z, yaw, scale, 0x1c);
            word(parameter, 0, crank).decimal(parameter, 4, Float.NaN).decimal(parameter, 8, Float.NaN)
                    .decimal(parameter, 0x0c, endX).decimal(parameter, 0x10, endY);
        }

        Fixture length(int parameter, int length) {
            bytes.putInt(table + parameter * 8 + 4, length);
            return this;
        }

        Fixture word(int parameter, int field, int word) {
            bytes.putInt(pvars + parameter * PVAR_SLOT + field, word);
            return this;
        }

        Fixture decimal(int parameter, int field, float value) {
            return word(parameter, field, Float.floatToRawIntBits(value));
        }

        Rac1Gameplay decode() throws Exception {
            return Rac1Gameplay.decode(bytes, rows);
        }
    }
}
