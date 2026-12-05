package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.Departure;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.Scenario;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.ServiceId;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiServices.ServiceKey;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiServices.Staged;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarTaxiDiscoveryTest {
    private static final Inputs COMPLETE_FIRST = new Inputs(Set.of(), Map.of(7, 0xff));
    private static final TaxiRoute.Deck DECK = new TaxiRoute.Deck() {
        @Override public AABB bounds(TaxiRoute.Pose pose) { return AABB.ofSize(pose.pivot(), 1, 1, 1); }
        @Override public boolean supports(TaxiRoute.Pose pose, AABB body) { return true; }
    };

    @Test
    void discoversIndependentOwnerListsEvenWhenStopsAndPvarsAreIdentical() throws Exception {
        var fixture = new Fixture();
        var owners = RilgarTaxiDiscovery.censusOwners(Rac1Gameplay.decode(fixture.bytes, Fixture.ROWS));
        assertEquals(List.of(0, 1, 2, 3), owners.services().stream().map(service -> service.id().ownerGroup()).toList());
        assertTrue(owners.services().stream().allMatch(service -> service.scenario().isEmpty()));
        assertEquals(List.of(4, 5, 6), owners.services().get(2).members().stream().map(Moby::row).toList());

        var result = fixture.resolve(COMPLETE_FIRST);
        assertEquals(List.of(0, 1, 2, 3), result.services().stream().map(service -> service.id().ownerGroup()).toList());
        var first = scenario(result, 0);
        var second = scenario(result, 1);
        assertEquals(List.of(0, 1), stops(first));
        assertEquals(stops(first), stops(second));
        assertEquals(first.departures().getFirst().from().parameterDigest(),
                second.departures().getFirst().from().parameterDigest());
        assertNotEquals(first.departures().getFirst().from().placement().row(),
                second.departures().getFirst().from().placement().row());
        var other = scenario(result, 3);
        assertEquals(List.of(6, 7), paths(other));
        assertEquals(new Point(130, 0, 2), other.departures().get(1).path().points().get(0).source());
        assertEquals(701, other.departures().get(1).path().points().get(1).auxiliaryWord());
    }

    @Test
    void resolvesBothMissionBranchesAndUsesOnlyTheActorsOwnDirectedSlots() throws Exception {
        var fixture = new Fixture();
        var hidden = scenario(fixture.resolve(new Inputs(Set.of(), Map.of(7, 1, 8, 0xfe))), 2);
        assertFalse(hidden.docks().getFirst().visible());
        assertTrue(hidden.docks().get(1).visible());
        assertEquals(List.of(3, 5), paths(hidden));
        assertTrue(hidden.departures().stream().allMatch(leg -> !leg.to().visible()));

        var primary = scenario(fixture.resolve(new Inputs(Set.of(), Map.of(7, 1, 8, 0xff))), 2);
        assertTrue(primary.docks().getFirst().visible());
        assertEquals(List.of(3, 2, 2), primary.departures().stream().map(leg -> leg.to().stop()).toList());
        assertEquals(List.of(2, 3, 5), paths(primary));

        var fallback = scenario(fixture.resolve(COMPLETE_FIRST), 2);
        assertEquals(List.of(4, 2, 2), fallback.departures().stream().map(leg -> leg.to().stop()).toList());
        assertEquals(List.of(4, 3, 5), paths(fallback));

        var unknown = fixture.resolve(new Inputs(Set.of(), Map.of(8, 0xff)));
        assertWithheld(unknown, 2, "Unresolved mission operand 7");
        assertEquals(List.of(4, 5, 6), unknown.services().get(2).members().stream().map(Moby::row).toList());
        assertWithheld(fixture.resolve(new Inputs(Set.of(), Map.of(7, 0x1ff))), 2, "Invalid mission byte");
        assertWithheld(fixture.resolve(new Inputs(Set.of(), Map.of(7, 0x01))), 2, "Unresolved mission operand 8");
        fixture.pvar(1, 0xb8, -1);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "Mission operand: authored none");
        fixture.pvar(1, 0xb8, 16);
        assertWithheld(fixture.resolve(new Inputs(Set.of(), Map.of(16, 0xff))), 2, "Invalid mission operand 16");
    }

    @Test
    void placementFilteringIsSeparateAndMustBeProvenBeforeItCanSupplyCounterparts() throws Exception {
        var fixture = new Fixture();
        assertWithheld(fixture.resolve(new Inputs(Set.of(1), COMPLETE_FIRST.missions())), 0, "No spawned counterpart");
        var allFiltered = scenario(fixture.resolve(new Inputs(Set.of(0, 1), COMPLETE_FIRST.missions())), 0);
        assertTrue(allFiltered.docks().isEmpty());
        assertWithheld(fixture.resolve(new Inputs(Set.of(), COMPLETE_FIRST.missions(), Set.of(1), Set.of())),
                0, "Unknown placement spawn");
        assertWithheld(fixture.resolve(new Inputs(Set.of(), COMPLETE_FIRST.missions(), Set.of(), Set.of(1))),
                0, "Unknown initialized source pose");
        fixture.bytes.putInt(Fixture.MOBYS + 0x10 + 5 * 0x78 + 0x18, 123);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "Spawned owner-list row 5 is not class 998");
        var fallbackOnly = scenario(fixture.resolve(new Inputs(Set.of(5), COMPLETE_FIRST.missions())), 2);
        assertEquals(List.of(4, 5), paths(fallbackOnly));
    }

    @Test
    void rejectsDuplicateCrossGroupAndOmittedMembersThroughNativeReader() throws Exception {
        var fixture = new Fixture();
        fixture.member(1, 0, true);
        var result = fixture.resolve(COMPLETE_FIRST);
        assertWithheld(result, 0, "Duplicate owner-list row");
        assertEquals(List.of(0, 1), stops(scenario(result, 1)));

        fixture.member(1, 2, true);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "Cross-group owner-list row");
        fixture.member(1, 1, true);
        fixture.bytes.putInt(Fixture.MOBYS + 0x10 + 0x78 + 0x18, 123);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "not class 998");
        fixture.bytes.putInt(Fixture.MOBYS + 0x10 + 0x78 + 0x18, 998);
        fixture.member(0, 0, true);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "missing from its authored owner list");
        fixture.groupOffset(0, -1);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "authored none");
        fixture.groupOffset(0, Integer.MAX_VALUE);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "Invalid MOBY group member offset");
        fixture.bytes.putInt(0x48, 0);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "missing gameplay block");
    }

    @Test
    void reportsUngroupedRowsWithoutCombiningThemIntoASpecialService() throws Exception {
        var fixture = new Fixture();
        fixture.bytes.putInt(Fixture.MOBYS + 0x10 + 0x48, -1);
        fixture.bytes.putInt(Fixture.MOBYS + 0x10 + 0x78 + 0x48, -2);
        var result = fixture.resolve(COMPLETE_FIRST);
        assertEquals(List.of(1, 2, 3), result.services().stream().map(service -> service.id().ownerGroup()).toList());
        assertEquals(List.of(new RilgarTaxiDiscovery.Unlinked(0, "Owner group: authored none"),
                new RilgarTaxiDiscovery.Unlinked(1, "Owner group: invalid index")), result.unlinked());
    }

    @Test
    void rejectsAmbiguousAndBoundaryPosesAndDuplicateLocalStops() throws Exception {
        var fixture = new Fixture();
        fixture.pose(0, 1);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "No cuboid within the initialized stop radius");
        fixture.pose(0, 0.999f);
        assertEquals(List.of(0, 1), stops(scenario(fixture.resolve(COMPLETE_FIRST), 0)));
        fixture.pose(1, 0);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "Duplicate initialized stop");
        fixture.pvar(0, 0x84, 0);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 0, "Ambiguous initialized stop");
    }

    @Test
    void distinguishesNoneMissingAndMalformedLocalLinks() throws Exception {
        var fixture = new Fixture();
        fixture.pvar(1, 0xa8, -1);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "Directed path slot 0xa8 at row 6: authored none");
        fixture.pvar(1, 0xa8, 8);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "Path index exceeds table count");
        fixture.pvar(1, 0xa8, 5);
        fixture.pvar(1, 0x90, -2);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "Invalid cuboid index");
        fixture.pvar(1, 0x90, 4);
        fixture.bytes.putInt(0x70, 0);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "missing gameplay block");
        fixture.bytes.putInt(0x70, Fixture.PATHS);
        fixture.bytes.putInt(Fixture.PARAMETERS + 8 + 4, 0xbc);
        assertWithheld(fixture.resolve(COMPLETE_FIRST), 2, "Short class-998 PVAR");
    }

    @Test
    void fitsIndependentPairsToTheExistingRuntimeWithoutSynthesizingBranchReturns() throws Exception {
        var resolved = new Fixture().resolve(COMPLETE_FIRST);
        var city = ResourceLocation.parse("racmc:rilgar");
        var first = new ServiceKey(city, 2, resolved.services().get(0).id());
        var second = new ServiceKey(city, 2, resolved.services().get(1).id());
        var branch = new ServiceKey(city, 2, resolved.services().get(2).id());
        var staged = new Staged(Map.of(first, resolved.services().get(0), second, resolved.services().get(1),
                branch, resolved.services().get(2)));
        var route = staged.fit(first, 0, DECK, RilgarTaxiDiscoveryTest::testRail).orElseThrow();
        assertEquals(1, route.departure(route.outbound().source()).destination().id());
        assertEquals(0, route.departure(route.inbound().source()).destination().id());
        assertEquals(route, staged.fit(second, 0, DECK, RilgarTaxiDiscoveryTest::testRail).orElseThrow());
        assertTrue(staged.fit(branch, 2, DECK, RilgarTaxiDiscoveryTest::testRail).isEmpty());
        assertTrue(staged.fit(new ServiceKey(city, 1, first.source()), 0, DECK,
                RilgarTaxiDiscoveryTest::testRail).isEmpty());
        assertTrue(staged.fit(first, 0, DECK, leg -> Optional.empty()).isEmpty());
        assertTrue(staged.fitPinned(first, DECK).isEmpty());
    }

    @Test
    void sourceArrivalUsesOriginPvarEvenWhenTheCounterpartIsAtADifferentCuboid() throws Exception {
        var fixture = new Fixture();
        fixture.pvar(2, 0x84, 5);
        var service = fixture.resolve(COMPLETE_FIRST).services().get(3);
        var departure = service.scenario().orElseThrow().departures().getFirst();
        assertEquals(5, departure.arrival().index());
        assertEquals(1, departure.to().cuboid().index());
        var key = new ServiceKey(ResourceLocation.parse("racmc:rilgar"), 2, service.id());
        var staged = new Staged(Map.of(key, service));
        assertTrue(staged.fit(key, 0, DECK, RilgarTaxiDiscoveryTest::testRail).isEmpty());
    }

    private static Optional<TaxiRoute.Rail> testRail(Departure leg) {
        var from = testStop(leg.from().stop());
        var to = testStop(leg.to().stop());
        var tick = new TaxiRoute.Motion(List.of(new TaxiRoute.Segment(from.pose(), to.pose(), 0)));
        return Optional.of(new TaxiRoute.Rail(from, to, List.of(tick)));
    }

    private static TaxiRoute.Stop testStop(int stop) {
        return new TaxiRoute.Stop(stop, new TaxiRoute.Pose(new Vec3(stop, 0, 0), 0));
    }

    private static Scenario scenario(RilgarTaxiDiscovery.Result result, int group) {
        var service = result.services().get(group);
        return service.scenario().orElseThrow(() -> new AssertionError(service.detail()));
    }

    private static void assertWithheld(RilgarTaxiDiscovery.Result result, int group, String detail) {
        var service = result.services().get(group);
        assertTrue(service.scenario().isEmpty());
        assertTrue(service.detail().contains(detail), service.detail());
    }

    private static List<Integer> stops(Scenario scenario) {
        return scenario.docks().stream().map(RilgarTaxiDiscovery.Dock::stop).toList();
    }

    private static List<Integer> paths(Scenario scenario) {
        return scenario.departures().stream().map(leg -> leg.path().index()).toList();
    }

    private record Inputs(Set<Integer> filtered, Map<Integer, Integer> missions, Set<Integer> unknownSpawn,
                          Set<Integer> unknownPose) implements RilgarTaxiDiscovery.Inputs {
        private Inputs(Set<Integer> filtered, Map<Integer, Integer> missions) {
            this(filtered, missions, Set.of(), Set.of());
        }

        @Override public Optional<Boolean> spawned(Moby placement) {
            return unknownSpawn.contains(placement.row()) ? Optional.empty()
                    : Optional.of(!filtered.contains(placement.row()));
        }

        @Override public Optional<Point> initializedPose(Moby placement) {
            return unknownPose.contains(placement.row()) ? Optional.empty() : Optional.of(placement.pivot());
        }

        @Override public OptionalInt missionByte(ServiceId service, int operand) {
            Integer value = missions.get(operand);
            return value == null ? OptionalInt.empty() : OptionalInt.of(value);
        }
    }

    /** Bounded synthetic gameplay, including native owner-list offsets and member terminator bits. */
    private static final class Fixture {
        private static final int MOBYS = 0x100;
        private static final int GROUPS = 0x600;
        private static final int PARAMETERS = 0x700;
        private static final int PVAR = 0x800;
        private static final int CUBOIDS = 0xac0;
        private static final int PATHS = 0xe00;
        private static final int ROWS = 9;
        private static final int PVAR_SIZE = 0xe0;
        private static final int PATH_COUNT = 8;
        private static final int PATH_BYTES = 0x30;
        private final ByteBuffer bytes = ByteBuffer.allocate(0x1000).order(ByteOrder.LITTLE_ENDIAN);

        private Fixture() {
            bytes.putInt(0x44, MOBYS).putInt(0x48, GROUPS).putInt(0x54, PARAMETERS).putInt(0x58, PVAR)
                    .putInt(0x60, CUBOIDS).putInt(0x70, PATHS);
            bytes.putInt(MOBYS, ROWS);
            moby(0, 0, 0, 0);
            moby(1, 0, 1, 0);
            moby(2, 1, 0, 0);
            moby(3, 1, 1, 0);
            moby(4, 2, 2, 1);
            moby(5, 2, 3, 1);
            moby(6, 2, 4, 1);
            moby(7, 3, 0, 2);
            moby(8, 3, 1, 1);
            bytes.putInt(GROUPS, 4).putInt(GROUPS + 4, ROWS * 2);
            groupOffset(0, 0);
            groupOffset(1, 4);
            groupOffset(2, 8);
            groupOffset(3, 14);
            for (int row = 0; row < ROWS; row++) {
                member(row, row, row == 1 || row == 3 || row == 6 || row == 8);
            }
            for (int parameter = 0; parameter < 3; parameter++) {
                bytes.putInt(PARAMETERS + parameter * 8, parameter * PVAR_SIZE)
                        .putInt(PARAMETERS + parameter * 8 + 4, PVAR_SIZE);
                for (int stop = 0; stop < 5; stop++) pvar(parameter, 0x80 + stop * 4, stop);
                for (int path = 0; path < 6; path++) pvar(parameter, 0x94 + path * 4, path);
                pvar(parameter, 0xb4, 4); // deliberately wrong for every initialized stop except 4
                pvar(parameter, 0xb8, 7);
                pvar(parameter, 0xbc, 8);
            }
            pvar(2, 0x94, 6);
            pvar(1, 0x98, 7);
            bytes.putInt(CUBOIDS, 6);
            for (int cuboid = 0; cuboid < 6; cuboid++) {
                bytes.putFloat(CUBOIDS + 0x10 + cuboid * 0x80 + 0x30, cuboid * 10);
            }
            int pathBase = 0x10 + PATH_COUNT * Integer.BYTES;
            bytes.putInt(PATHS, PATH_COUNT).putInt(PATHS + 4, pathBase).putInt(PATHS + 8, PATH_COUNT * PATH_BYTES);
            for (int path = 0; path < PATH_COUNT; path++) {
                bytes.putInt(PATHS + 0x10 + path * 4, path * PATH_BYTES);
                int record = PATHS + pathBase + path * PATH_BYTES;
                bytes.putInt(record, 2);
                // Neither endpoint is a dock; source order and auxiliary data are preserved.
                bytes.putFloat(record + 0x10, 200 - path * 10).putFloat(record + 0x18, 2);
                bytes.putFloat(record + 0x20, 198 - path * 10).putInt(record + 0x2c, 100 * path + 1);
            }
        }

        private void moby(int row, int group, int stop, int parameter) {
            int at = MOBYS + 0x10 + row * 0x78;
            bytes.putInt(at, 0x78).putInt(at + 0xc, 100 + row).putInt(at + 0x18, 998).putFloat(at + 0x1c, 1)
                    .putInt(at + 0x48, group).putInt(at + 0x58, parameter);
            pose(row, stop * 10);
        }

        private void pose(int row, float x) { bytes.putFloat(MOBYS + 0x10 + row * 0x78 + 0x30, x); }
        private void groupOffset(int group, int offset) { bytes.putInt(GROUPS + 0x10 + group * 4, offset); }
        private void member(int index, int row, boolean last) {
            bytes.putShort(GROUPS + 0x20 + index * 2, (short) (row | (last ? 0x8000 : 0)));
        }

        private void pvar(int parameter, int offset, int value) {
            bytes.putInt(PVAR + parameter * PVAR_SIZE + offset, value);
        }

        private RilgarTaxiDiscovery.Result resolve(Inputs inputs) throws AssetFormatException {
            return RilgarTaxiDiscovery.resolveNtsc(Rac1Gameplay.decode(bytes, ROWS), inputs);
        }
    }
}
