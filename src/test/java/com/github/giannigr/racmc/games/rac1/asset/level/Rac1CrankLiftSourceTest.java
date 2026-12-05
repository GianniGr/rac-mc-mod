package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Change;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.CheckedSweep;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.CollisionFit;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.FitKey;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Frame;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Grip;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.JointPath;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.JointPathKey;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.LoadedArea;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Phase;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Result;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Rider;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Snapshot;
import com.github.giannigr.racmc.gameplay.crank.CrankLiftCoupling.Sweep;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource.Candidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource.Problem;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource.Row;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

public class Rac1CrankLiftSourceTest {
    private static final int PLACEMENTS = 0x90;
    private static final int FIXUPS = 0x700;
    private static final int PVAR_TABLE = 0x740;
    private static final int PVAR_DATA = 0x780;
    private static final int COUNT = 12;
    private static final SourceNamespace EUDORA = new SourceNamespace(new LevelId(Game.RAC1, 4), "synthetic-us");
    private static final Extent AREA = new Extent(new Point(0, 0, 0), new Point(96, 96, 96));
    private static final LoadedArea LOADED = new LoadedArea(AREA, "a".repeat(64), "b".repeat(64));
    private static final Extent FIRST_SWEEP = new Extent(new Point(12, 10, 10), new Point(18, 19, 20));
    private static final Extent SECOND_SWEEP = new Extent(new Point(50, 32, 24), new Point(61, 43, 33));
    private static final UUID OPERATOR = new UUID(0, 1);
    private static final UUID RIDER = new UUID(0, 2);
    private static final UUID LEASE = new UUID(0, 3);
    private static final Point CRANK_FEET = new Point(8, 12, 15);
    private static final Point GRIP_FEET = new Point(9, 12, 15);

    @Test
    void censusesAll434RowsWithoutCountingCylinderOrOtherFollowers() throws Exception {
        var rows = scan(fixture());
        assertEquals(List.of(1, 6, 10), rows.stream().map(row -> row.lift().moby().row()).toList());
        var first = rows.getFirst();
        var second = rows.get(1);
        assertEquals(first.lift().member().spawnIdentityWord(), second.lift().member().spawnIdentityWord());
        assertNotEquals(first.lift().member().source(), second.lift().member().source());
        assertEquals(2, first.control().orElseThrow().crank().word());
        assertEquals(3, first.control().orElseThrow().carried().word());
        assertEquals(8, first.control().orElseThrow().voiceSlotWord());
        assertEquals(0, first.control().orElseThrow().inhibitSelfReturnWord());
        assertEquals(1.25, first.candidate().orElseThrow().identity().turns());
        assertEquals(7, second.control().orElseThrow().crank().word());
        assertEquals(5, second.control().orElseThrow().carried().word());
        assertEquals(2.5, second.candidate().orElseThrow().identity().turns());
        assertEquals(-11, second.candidate().orElseThrow().identity().inhibitSelfReturnWord());
        assertEquals(List.of(Problem.PARAMETERS_UNRESOLVED, Problem.OUTSIDE_WITNESSES), rows.getLast().problems());
        assertEquals(Support.UNRESOLVED, first.coverage().support());
        assertEquals("JOINT_AND_COLLISION_FIT_PENDING", first.coverage().detail());
        assertThrows(UnsupportedOperationException.class, () -> rows.clear());
    }

    @Test
    void requiresBothTypedFixupsAndDistinctCarriedOccupant() throws Exception {
        assertLink(fixture().putInt(PVAR_DATA, -1), LinkState.AUTHORED_NONE, LinkState.PRESENT);
        assertLink(fixture().putInt(PVAR_DATA + 4, -1), LinkState.PRESENT, LinkState.AUTHORED_NONE);
        assertLink(fixture().putInt(PVAR_DATA + 4, 99), LinkState.PRESENT, LinkState.MALFORMED);
        assertLink(fixture().putInt(PVAR_DATA + 4, 1), LinkState.PRESENT, LinkState.ALIASED);
        assertLink(fixture().putInt(PVAR_DATA + 4, 2), LinkState.PRESENT, LinkState.ALIASED);
        assertLink(fixture().putInt(placement(2) + 0x18, 123), LinkState.WRONG_CLASS, LinkState.PRESENT);
        assertLink(fixture().putInt(placement(3) + 8, 1), LinkState.PRESENT, LinkState.CONDITIONAL);
        assertLink(fixture().putInt(FIXUPS + 12, 0), LinkState.MALFORMED, LinkState.UNMARKED);
        assertLink(fixture().putInt(FIXUPS + 12, 0x0c), LinkState.PRESENT, LinkState.UNMARKED);
        assertLink(fixture().putInt(FIXUPS + 4, 0x0c), LinkState.UNMARKED, LinkState.PRESENT);
    }

    @Test
    void reportsUnresolvedTurnsAndShortLiftWithoutLosingNeighbour() throws Exception {
        for (float turns : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY, Float.MAX_VALUE}) {
            var rows = scan(fixture().putFloat(PVAR_DATA + 0x50, turns));
            assertEquals(List.of(Problem.CRANK_TURNS_UNRESOLVED), rows.getFirst().problems());
            assertTrue(rows.getFirst().candidate().isEmpty());
            assertTrue(rows.get(1).candidate().isPresent());
        }
        assertEquals(List.of(Problem.CRANK_TURNS_UNRESOLVED),
                scan(fixture().putInt(PVAR_TABLE + 12, 0x33)).getFirst().problems());
        assertEquals(List.of(Problem.PARAMETERS_UNRESOLVED),
                scan(fixture().putInt(PVAR_TABLE + 4, 0x0c)).getFirst().problems());
    }

    @Test
    void boundsPlacementWitnessesAndHoldsCompetingEndpoints() throws Exception {
        var moved = scan(fixture().putFloat(placement(3) + 0x30, 101));
        assertEquals(List.of(Problem.AREA_BOUNDARY), moved.getFirst().problems());
        var outside = new Extent(new Point(-10, -10, -10), new Point(0, 0, 0));
        var noWitness = Rac1CrankLiftSource.scan(gameplay(fixture()), EUDORA, outside);
        assertEquals(Support.UNRESOLVED, noWitness.getFirst().coverage().support());
        assertEquals("OUTSIDE_WITNESSES", noWitness.getFirst().coverage().detail());
        assertTrue(noWitness.stream().allMatch(row -> row.candidate().isEmpty()));
        var otherArchive = new SourceNamespace(new LevelId(Game.RAC1, 2), EUDORA.verifiedEdition());
        var elsewhere = Rac1CrankLiftSource.scan(gameplay(fixture()), otherArchive, AREA);
        assertEquals(List.of(Problem.ARCHIVE_HANDLER_UNVERIFIED), elsewhere.getFirst().problems());
        assertTrue(elsewhere.getFirst().control().isEmpty());
        assertEquals(Support.UNSUPPORTED, elsewhere.getFirst().coverage().support());
        assertEquals(List.of(Problem.CONDITIONAL_LIFT),
                scan(fixture().putInt(placement(1) + 8, 8)).getFirst().problems());

        for (int field : List.of(0, 4)) {
            var shared = scan(fixture().putInt(PVAR_DATA + 0x60 + field, field == 0 ? 2 : 3));
            for (var row : shared.subList(0, 2)) {
                assertEquals(List.of(Problem.SHARED_ENDPOINT), row.problems());
                assertTrue(row.candidate().isEmpty());
            }
        }
        var carriedLift = scan(fixture().putInt(PVAR_DATA + 4, 6));
        for (var row : carriedLift.subList(0, 2)) {
            assertEquals(List.of(Problem.SHARED_ENDPOINT), row.problems());
            assertTrue(row.candidate().isEmpty());
        }
    }

    @Test
    void stableIdentityBindsEditionPlacementTurnsAndInhibitionButNotRuntimeVoiceSlot() throws Exception {
        var first = candidates().getFirst().identity();
        assertEquals(first, candidate(fixture().putInt(PVAR_DATA + 8, -9)).identity());
        assertNotEquals(first, candidate(fixture().putInt(PVAR_DATA + 0x0c, -9)).identity());
        assertNotEquals(first, candidate(fixture().putFloat(PVAR_DATA + 0x50, 1.5f)).identity());
        assertNotEquals(first, candidate(fixture().putInt(placement(3) + 0x0c, 55)).identity());
        assertNotEquals(first, candidate(fixture().putFloat(placement(1) + 0x44, 1.25f)).identity());
        assertNotEquals(first, candidate(fixture().putInt(placement(2) + 0x14, 17)).identity());
        var pal = new SourceNamespace(EUDORA.level(), "synthetic-pal");
        assertNotEquals(first, Rac1CrankLiftSource.scan(gameplay(fixture()), pal, AREA)
                .getFirst().candidate().orElseThrow().identity());
    }

    @Test
    void stagesOnlyTheExactPlacedJointAndCollisionProof() throws Exception {
        var cases = candidates();
        var source = cases.getFirst();
        var joint = joint(source, false);
        var key = new FitKey(joint.key(), LOADED, FIRST_SWEEP, "d".repeat(64));
        var fit = new CollisionFit(key, sweep -> fail("Staging must not check or move live participants"));
        assertTrue(CrankLiftCoupling.stage(source, joint, LOADED, fit).isPresent());
        assertTrue(CrankLiftCoupling.stage(cases.getLast(), joint, LOADED, fit).isEmpty());
        for (var other : List.of(new JointPathKey(source.identity(), 0, 0, joint.key().pathSha256()),
                new JointPathKey(source.identity(), 1, 1, joint.key().pathSha256()),
                new JointPathKey(source.identity(), 1, 0, "e".repeat(64)))) {
            // Sequence and joint are checked even if the submitted collision key agrees.
            var otherFit = other.pathSha256().equals(joint.key().pathSha256())
                    ? new CollisionFit(new FitKey(other, LOADED, FIRST_SWEEP, key.deckFitSha256()), fit.sweep()) : fit;
            assertTrue(CrankLiftCoupling.stage(source, new JointPath(other, joint.sampler()), LOADED, otherFit).isEmpty());
        }
        for (var area : List.of(new LoadedArea(AREA, "e".repeat(64), LOADED.collisionSha256()),
                new LoadedArea(AREA, LOADED.transformSha256(), "e".repeat(64)),
                new LoadedArea(FIRST_SWEEP, LOADED.transformSha256(), LOADED.collisionSha256()))) {
            assertTrue(CrankLiftCoupling.stage(source, joint, area, fit).isEmpty());
        }
        var smaller = new LoadedArea(FIRST_SWEEP, LOADED.transformSha256(), LOADED.collisionSha256());
        var wrongAreaFit = new CollisionFit(new FitKey(joint.key(), smaller, FIRST_SWEEP, key.deckFitSha256()), fit.sweep());
        assertTrue(CrankLiftCoupling.stage(source, joint, smaller, wrongAreaFit).isEmpty());
        var outside = new FitKey(joint.key(), LOADED, new Extent(AREA.min(), new Point(97, 96, 96)), key.deckFitSha256());
        assertTrue(CrankLiftCoupling.stage(source, joint, LOADED, new CollisionFit(outside, fit.sweep())).isEmpty());
    }

    @Test
    void followsAndBackdrivesTwoDistinctFittedPaths() throws Exception {
        var cases = candidates();
        var first = coupling(cases.getFirst(), false, LOADED, Rac1CrankLiftSourceTest::clear);
        var second = coupling(cases.getLast(), true, LOADED, Rac1CrankLiftSourceTest::clear);
        var firstOwner = new Owner(first.observe(LEASE, 0, Phase.FOLLOW, 0, 0).orElseThrow());
        var secondOwner = new Owner(second.observe(LEASE, 0, Phase.FOLLOW, 0, 0).orElseThrow());
        assertPose(firstOwner, Phase.FOLLOW, 0, 0, 1.25, new Point(13, 12, 18));
        assertEquals(Result.COMMITTED, firstOwner.step(first, grip(0.5)));
        assertEquals(Result.COMMITTED, secondOwner.step(second, grip(0.5)));
        assertPose(firstOwner, Phase.FOLLOW, 0.5, 0.5, 1.25, new Point(13, 13, 16));
        assertPose(secondOwner, Phase.FOLLOW, 0.5, 0.5, 2.5, new Point(55, 37, 29));
        assertEquals(Map.of(OPERATOR, GRIP_FEET), firstOwner.state().get().acceptedFeet());
        assertEquals(Result.REJECTED, firstOwner.step(second, grip(0.25)));

        assertEquals(Result.COMMITTED, firstOwner.step(first, released(12)));
        assertEquals(Result.COMMITTED, secondOwner.step(second, released(12)));
        assertPose(firstOwner, Phase.RETURNING, 0.5, 0.5, 1.25, new Point(13, 13, 16));
        assertPose(secondOwner, Phase.RETURNING, 0.5, 0.5, 2.5, new Point(55, 37, 29));
        assertEquals(Result.COMMITTED, firstOwner.step(first, released(0.5)));
        assertPose(firstOwner, Phase.RETURNING, 0.25, 0.75, 1.25, new Point(13, 14.25, 15));
        assertEquals(Result.COMMITTED, firstOwner.step(first, released(3)));
        assertPose(firstOwner, Phase.RETURNING, 0, 1, 1.25, new Point(13, 16, 14));
        assertEquals(Result.UNCHANGED, firstOwner.step(first, released(1)));
        assertEquals(Result.COMMITTED, secondOwner.step(second, released(0.5)));
        assertPose(secondOwner, Phase.RETURNING, 0.25, 0.75, 2.5, new Point(57, 38.5, 27.75));
        assertEquals(Result.COMMITTED, secondOwner.step(second, grip(0.75)));
        assertPose(secondOwner, Phase.FOLLOW, 0.75, 0.25, 2.5, new Point(53, 35.5, 29.75));
    }

    @Test
    void releasedFullCrankRequiresCheckedSupportAndHonorsInhibition() throws Exception {
        var cases = candidates();
        var source = cases.getFirst();
        var supported = new AtomicBoolean();
        var observed = new AtomicReference<Sweep>();
        var first = coupling(source, false, LOADED, sweep -> {
            observed.set(sweep);
            return supported.get() ? clear(sweep) : Optional.empty();
        });
        var full = first.observe(LEASE, 0, Phase.FOLLOW, 1, 0).orElseThrow();
        var owner = new Owner(full);
        assertEquals(Result.UNCHANGED, owner.step(first, released(1)));
        assertEquals(Result.UNCHANGED, owner.step(first, contact(cases.getLast(), 1, 1)));
        assertEquals(Result.UNCHANGED, owner.step(first, contact(source, 2, 1)));
        assertNull(observed.get());
        assertEquals(Result.REJECTED, owner.step(first, contact(source, 1, 1)));
        assertEquals(full, owner.state().get().next());
        assertEquals(full.pose(), observed.get().proposed());
        assertEquals(RIDER, observed.get().rider().orElseThrow().actor());

        supported.set(true);
        for (int group : List.of(0, 1, 9, 0x0c)) {
            var fresh = new Owner(full);
            assertEquals(Result.COMMITTED, fresh.step(first, contact(source, group, 1)));
            assertPose(fresh, Phase.RETURNING, 1, 0, 1.25, new Point(13, 12, 18));
            assertEquals(Map.of(RIDER, new Point(13, 12, 19)), fresh.state().get().acceptedFeet());
            assertEquals(Result.COMMITTED, fresh.step(first, contact(source, group, 0.5)));
            assertPose(fresh, Phase.RETURNING, 0.75, 0.25, 1.25, new Point(13, 12.25, 17));
            assertEquals(Map.of(RIDER, new Point(13, 12.25, 18)), fresh.state().get().acceptedFeet());
            assertEquals(Result.COMMITTED, fresh.step(first, released(0.5)));
            assertPose(fresh, Phase.RETURNING, 0.5, 0.5, 1.25, new Point(13, 13, 16));
        }
        var inhibited = cases.getLast();
        var second = coupling(inhibited, true, LOADED, sweep -> fail("An inhibited full crank must stay put"));
        var secondOwner = new Owner(second.observe(LEASE, 0, Phase.FOLLOW, 1, 0).orElseThrow());
        assertEquals(Result.UNCHANGED, secondOwner.step(second, contact(inhibited, 1, 1)));
    }

    @Test
    void rejectsBlockedDirectedSweepAndInvalidActorResultsBeforeCommit() throws Exception {
        var source = candidates().getFirst();
        var expectedFeet = Map.of(OPERATOR, GRIP_FEET, RIDER, new Point(13, 13, 16));
        var checked = new AtomicReference<Optional<Map<UUID, Point>>>(Optional.empty());
        var coupling = coupling(source, false, LOADED, sweep -> {
            assertEquals(1, sweep.expected().pose().animationTime());
            assertEquals(0, sweep.proposed().animationTime());
            assertEquals(new Point(13, 13, 16), sweep.joint().sample(0.5).orElseThrow());
            return checked.get(); // Simulated obstruction on that interval, then successive clearance results.
        });
        var initial = coupling.observe(LEASE, 0, Phase.RETURNING, 0, 1).orElseThrow();
        var owner = new Owner(initial);
        var frame = new Frame(grip(1).heldCrank(), contact(source, 1, 0).groundContact(), 0);
        assertEquals(Result.REJECTED, owner.step(coupling, frame));
        for (var feet : List.of(Map.of(OPERATOR, GRIP_FEET),
                Map.of(OPERATOR, GRIP_FEET, RIDER, new Point(97, 13, 16)),
                Map.of(OPERATOR, GRIP_FEET, RIDER, new Point(13, 13, 16), LEASE, CRANK_FEET))) {
            checked.set(Optional.of(feet));
            assertEquals(Result.REJECTED, owner.step(coupling, frame));
            assertEquals(new Change(initial, Map.of()), owner.state().get());
        }
        checked.set(Optional.of(expectedFeet));
        assertEquals(Result.COMMITTED, owner.step(coupling, frame));
        assertEquals(expectedFeet, owner.state().get().acceptedFeet());
        assertPose(owner, Phase.FOLLOW, 1, 0, 1.25, new Point(13, 12, 18));
    }

    @Test
    void rejectsAnInFlightCheckAfterFitAndLeaseChangeThenRetriesFromCurrentObservation() throws Exception {
        var source = candidates().getFirst();
        var checking = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var stale = coupling(source, false, LOADED, sweep -> {
            checking.countDown();
            await(resume);
            return clear(sweep);
        });
        var initial = stale.observe(LEASE, 0, Phase.FOLLOW, 0, 0).orElseThrow();
        var owner = new Owner(initial);
        var reloaded = new LoadedArea(AREA, LOADED.transformSha256(), "e".repeat(64));
        var current = coupling(source, false, reloaded, Rac1CrankLiftSourceTest::clear);
        var replacement = current.observe(new UUID(0, 4), 1, Phase.FOLLOW, 0, 0).orElseThrow();
        try (var worker = Executors.newSingleThreadExecutor()) {
            var pending = worker.submit(() -> owner.step(stale, grip(0.25)));
            try {
                await(checking);
                assertTrue(owner.replaceIfCurrent(initial, new Change(replacement, Map.of())));
                assertEquals(Result.REJECTED, owner.step(stale, grip(0.25)));
                assertEquals(Result.COMMITTED, owner.step(current, grip(0.5)));
            } finally {
                resume.countDown();
            }
            assertEquals(Result.REJECTED, pending.get(5, TimeUnit.SECONDS));
        }
        var committed = owner.state().get();
        assertEquals(2, committed.next().revision());
        assertEquals(Result.REJECTED, current.transact(replacement, grip(0.25), owner));
        assertEquals(committed, owner.state().get());
        assertEquals(Result.COMMITTED, owner.step(current, grip(0.25)));
        assertPose(owner, Phase.FOLLOW, 0.25, 0.75, 1.25, new Point(13, 14.25, 15));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for the fit transaction");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private static void assertPose(Owner owner, Phase phase, double progress, double t, double turns, Point pivot) {
        var snapshot = owner.state().get().next();
        assertEquals(phase, snapshot.phase());
        assertEquals(progress, snapshot.pose().progress());
        assertEquals(t, snapshot.pose().animationTime());
        assertEquals(progress * turns * Math.TAU, snapshot.pose().angleRadians());
        assertEquals(pivot, snapshot.pose().carriedPivot());
    }

    private static Frame grip(double progress) {
        return new Frame(Optional.of(new Grip(OPERATOR, progress, CRANK_FEET, GRIP_FEET)), Optional.empty(), 0);
    }

    private static Frame released(double seconds) {
        return new Frame(Optional.empty(), Optional.empty(), seconds);
    }

    private static Frame contact(Candidate source, int group, double seconds) {
        var ground = new Rider(RIDER, source.identity().carried().member(), group, new Point(13, 12, 19));
        return new Frame(Optional.empty(), Optional.of(ground), seconds);
    }

    private static Optional<Map<UUID, Point>> clear(Sweep sweep) {
        var feet = new HashMap<UUID, Point>();
        sweep.grip().ifPresent(grip -> feet.put(grip.operator(), grip.desiredFeet()));
        sweep.rider().ifPresent(rider -> {
            var before = sweep.expected().pose().carriedPivot();
            var after = sweep.proposed().carriedPivot();
            feet.put(rider.actor(), new Point(rider.feet().x() + after.x() - before.x(),
                    rider.feet().y() + after.y() - before.y(), rider.feet().z() + after.z() - before.z()));
        });
        return Optional.of(feet);
    }

    private static JointPath joint(Candidate source, boolean second) {
        if (second) {
            return new JointPath(new JointPathKey(source.identity(), 1, 0, "2".repeat(64)),
                    t -> Optional.of(new Point(51 + 8 * t, 34 + 6 * t, 30 - 4 * t * t)));
        }
        return new JointPath(new JointPathKey(source.identity(), 1, 0, "1".repeat(64)),
                t -> Optional.of(new Point(13, 12 + 4 * t * t, 18 - 4 * t)));
    }

    private static CrankLiftCoupling coupling(Candidate source, boolean second, LoadedArea area, CheckedSweep sweep) {
        var joint = joint(source, second);
        var key = new FitKey(joint.key(), area, second ? SECOND_SWEEP : FIRST_SWEEP, "d".repeat(64));
        return CrankLiftCoupling.stage(source, joint, area, new CollisionFit(key, sweep)).orElseThrow();
    }

    private record Owner(AtomicReference<Change> state) implements CrankLiftCoupling.CurrentOwner {
        private Owner(Snapshot initial) { this(new AtomicReference<>(new Change(initial, Map.of()))); }

        @Override
        public boolean replaceIfCurrent(Snapshot expected, Change accepted) {
            var current = state.get();
            return expected.equals(current.next()) && state.compareAndSet(current, accepted);
        }

        private Result step(CrankLiftCoupling coupling, Frame frame) {
            return coupling.transact(state.get().next(), frame, this);
        }
    }

    private static List<Candidate> candidates() throws Exception {
        return scan(fixture()).stream().flatMap(row -> row.candidate().stream()).toList();
    }

    private static Candidate candidate(ByteBuffer bytes) throws Exception {
        return scan(bytes).getFirst().candidate().orElseThrow();
    }

    private static void assertLink(ByteBuffer bytes, LinkState crank, LinkState carried) throws Exception {
        var rows = scan(bytes);
        assertTrue(rows.getFirst().candidate().isEmpty());
        var control = rows.getFirst().control().orElseThrow();
        assertEquals(crank, control.crank().state());
        assertEquals(carried, control.carried().state());
        assertTrue(rows.get(1).candidate().isPresent());
    }

    private static List<Row> scan(ByteBuffer bytes) throws Exception {
        return Rac1CrankLiftSource.scan(gameplay(bytes), EUDORA, AREA);
    }

    private static Rac1Gameplay gameplay(ByteBuffer bytes) throws Exception {
        return Rac1Gameplay.decode(bytes, COUNT);
    }

    private static ByteBuffer fixture() {
        var bytes = ByteBuffer.allocate(0x900).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, PLACEMENTS).putInt(PLACEMENTS, COUNT);
        bytes.putInt(0x50, FIXUPS).putInt(0x54, PVAR_TABLE).putInt(0x58, PVAR_DATA);
        for (int row = 0; row < COUNT; row++) placement(bytes, row, 12, -1, 12, 12, 12);
        placement(bytes, 1, 434, 0, 10, 12, 16);
        placement(bytes, 2, 280, 1, 8, 12, 16);
        placement(bytes, 3, 999, -1, 13, 12, 18);
        placement(bytes, 4, 651, -1, 24, 19, 20);
        placement(bytes, 5, 151, -1, 51, 34, 30);
        placement(bytes, 6, 434, 2, 50, 32, 28);
        bytes.putFloat(placement(6) + 0x44, 0.75f).putFloat(placement(6) + 0x1c, 1.25f);
        placement(bytes, 7, 280, 3, 48, 34, 27);
        placement(bytes, 8, 432, -1, 30, 30, 30);
        placement(bytes, 9, 1052, -1, 40, 40, 40);
        placement(bytes, 10, 434, -1, 110, 110, 110);
        bytes.putInt(FIXUPS, 0).putInt(FIXUPS + 4, 0).putInt(FIXUPS + 8, 0).putInt(FIXUPS + 12, 4);
        bytes.putInt(FIXUPS + 16, 2).putInt(FIXUPS + 20, 0).putInt(FIXUPS + 24, 2).putInt(FIXUPS + 28, 4);
        bytes.putInt(FIXUPS + 32, 0).putInt(FIXUPS + 36, 8).putInt(FIXUPS + 40, -1);
        bytes.putInt(PVAR_TABLE, 0).putInt(PVAR_TABLE + 4, 0x10);
        bytes.putInt(PVAR_TABLE + 8, 0x20).putInt(PVAR_TABLE + 12, 0x34);
        bytes.putInt(PVAR_TABLE + 16, 0x60).putInt(PVAR_TABLE + 20, 0x10);
        bytes.putInt(PVAR_TABLE + 24, 0x80).putInt(PVAR_TABLE + 28, 0x34);
        bytes.putInt(PVAR_DATA, 2).putInt(PVAR_DATA + 4, 3).putInt(PVAR_DATA + 8, 8);
        bytes.putFloat(PVAR_DATA + 0x50, 1.25f);
        bytes.putInt(PVAR_DATA + 0x60, 7).putInt(PVAR_DATA + 0x64, 5).putInt(PVAR_DATA + 0x68, -1)
                .putInt(PVAR_DATA + 0x6c, -11).putFloat(PVAR_DATA + 0xb0, 2.5f);
        return bytes;
    }

    private static void placement(ByteBuffer bytes, int row, int type, int pvar, float x, float y, float z) {
        int at = placement(row);
        bytes.putInt(at, 0x78).putInt(at + 0x0c, -117).putInt(at + 0x18, type).putFloat(at + 0x1c, 1);
        bytes.putFloat(at + 0x30, x).putFloat(at + 0x34, y).putFloat(at + 0x38, z)
                .putInt(at + 0x48, -1).putInt(at + 0x58, pvar);
    }

    private static int placement(int row) { return PLACEMENTS + 0x10 + row * 0x78; }
}
