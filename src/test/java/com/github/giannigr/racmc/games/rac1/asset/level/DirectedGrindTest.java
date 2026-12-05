package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Approach.DESCENDING_JUMP;
import static com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Approach.FALLING;
import static com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Approach.GROUND;
import static com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Approach.INELIGIBLE;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSourceTest.gameplay;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformSweep;
import com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind;
import com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Fit;
import com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Move;
import com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Rider;
import com.github.giannigr.racmc.gameplay.traversal.grind.DirectedGrind.Volume;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Archive;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Key;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Table;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSourceTest.Rail;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

final class DirectedGrindTest {
    // Oltanis14 rail 2 is the behavior reference. All route vertices, sphere radii and Minecraft evidence here
    // are hand-authored; only the first mount coordinate/radius and state rules come from public source.
    private static final Archive ARCHIVE = new Archive(new LevelId(Game.RAC1, 14), "fixture-edition");
    private static final Point OPEN_MOUNT = new Point(157, 265, 51);
    private static final Point LOOP_MOUNT = new Point(157, 249, 51);
    private static final Rail OPEN = new Rail(OPEN_MOUNT, 14, false,
            List.of(OPEN_MOUNT, new Point(159, 265, 51), new Point(159, 268, 52)));
    private static final Rail LOOP = new Rail(LOOP_MOUNT, 5, true,
            List.of(LOOP_MOUNT, new Point(158, 249, 51), new Point(158, 252, 51), new Point(157, 252, 51)));
    private static final Fit OPEN_FIT = new Fit(new Key(ARCHIVE, 2), List.of(OPEN_MOUNT), 12, .25, 4);
    private static final Fit LOOP_FIT = new Fit(new Key(ARCHIVE, 3), List.of(LOOP_MOUNT), 3, .125, 4);
    private static final float FIRST_W = 2.001F;
    private static final float LAST_W = (float) Math.sqrt(10);
    private static final Vec3 A = new Vec3(40, 20.25, 60);
    private static final Vec3 B = new Vec3(40, 20.25, 56);
    private static final Vec3 C = new Vec3(34, 22.25, 56);
    private static final Vec3 DROP = new Vec3(40, 20.6, 60);
    private static final Vec3 WRAP_START = new Vec3(71, 20.25, 60);
    private static final Vec3 LOOP_START = new Vec3(72, 20.125, 60);
    private static final AABB BEND_BLOCK = new AABB(38.4, 20, 55.8, 38.6, 24, 56.2);
    private static final AABB EXIT_BLOCK = new AABB(32, 22, 55.8, 32.2, 26, 56.2);

    @Test
    void typedGeometryRequiresExplicitFitInItsOwnArchiveAndEdition() throws Exception {
        var fixture = new Fixture();
        var table = table(ARCHIVE);
        assertEquals(4, table.paths().size());
        assertFalse(fixture.enter(OPEN_FIT, DROP));
        assertFalse(fixture.grind.fit(table(new Archive(ARCHIVE.level(), "other")), OPEN_FIT));
        assertFalse(fixture.grind.fit(table, new Fit(new Key(ARCHIVE, 4), List.of(OPEN_MOUNT), 12, 0, 4)));
        assertTrue(fixture.grind.fit(table, OPEN_FIT));
        assertFalse(fixture.grind.fit(table, OPEN_FIT));
        assertFalse(fixture.enter(LOOP_FIT, WRAP_START));
        assertTrue(fixture.enter(OPEN_FIT, DROP));
        assertVec(A, fixture.lastFeet());
        assertThrows(AssetFormatException.class, () -> Rac1LevelReader.select(14, Slice.SERVER_GAMEPLAY, null));
    }

    @Test
    void fitRequiresUsableChordsFootprintSupportResidencyAndClearanceIncludingRelease() throws Exception {
        var fixture = new Fixture();
        var table = table(ARCHIVE);
        assertFalse(fixture.grind.fit(table(ARCHIVE, 0, LAST_W), OPEN_FIT));
        assertFalse(fixture.grind.fit(table(ARCHIVE, 2, 8), OPEN_FIT));
        assertFalse(fixture.grind.fit(table, new Fit(OPEN_FIT.key(), List.of(OPEN_MOUNT), 12, 130, 4)));
        fixture.unsupported = 1;
        assertFalse(fixture.grind.fit(table, OPEN_FIT));
        fixture.unsupported = -1;
        fixture.resident = area -> area.minX > 35;
        assertFalse(fixture.grind.fit(table, OPEN_FIT));
        fixture.resident = area -> true;
        fixture.block = EXIT_BLOCK;
        assertFalse(fixture.grind.fit(table, OPEN_FIT));
        assertFalse(fixture.enter(OPEN_FIT, DROP));
        fixture.block = null;
        assertTrue(fixture.grind.fit(table, OPEN_FIT));
    }

    @Test
    void staticTrianglesRejectAPathEvenWhenItsEndpointsAreClear() throws Exception {
        var wall = new Triangle(new Vec3(37.5, 19, 54), new Vec3(37.5, 25, 54), new Vec3(37.5, 23, 58));
        var mesh = new TriangleMesh(List.of(wall));
        assertFalse(mesh.overlaps(body(B)));
        assertFalse(mesh.overlaps(body(C)));
        assertFalse(new Fixture(mesh).grind.fit(table(ARCHIVE), OPEN_FIT));
    }

    @Test
    void entryChecksBootsPoseCompetingTravelSourceWindowsAndCheckedAlignment() throws Exception {
        var fixture = new Fixture();
        assertTrue(fixture.grind.fit(table(ARCHIVE), OPEN_FIT));
        assertFalse(fixture.grind.enter(OPEN_FIT.key(), new Rider(fixture.owner, DROP, body(DROP), i -> i == 28, true),
                FALLING, fixture::commit));
        assertFalse(fixture.grind.enter(OPEN_FIT.key(), rider(fixture.owner, DROP, false), FALLING, fixture::commit));
        assertFalse(fixture.grind.enter(OPEN_FIT.key(), new Rider(fixture.owner, DROP, body(DROP).inflate(.1),
                i -> i == 29, true), FALLING, fixture::commit));
        assertFalse(fixture.grind.enter(OPEN_FIT.key(), rider(fixture.owner, DROP, true), INELIGIBLE, fixture::commit));
        assertFalse(fixture.enter(OPEN_FIT, DROP.add(0, .6, 0)));
        assertFalse(fixture.enter(OPEN_FIT, DROP.add(0, -1.7, 0)));
        assertFalse(fixture.enter(OPEN_FIT, C));
        var side = DROP.add(1, 0, 0);
        assertFalse(fixture.grind.enter(OPEN_FIT.key(), rider(fixture.owner, side, true), GROUND, fixture::commit));
        fixture.occupied = List.of(new AABB(39.8, 20.3, 59.8, 40.1, 20.5, 60.1));
        assertFalse(fixture.enter(OPEN_FIT, side));
        fixture.occupied = List.of();
        fixture.unsupported = 0;
        assertFalse(fixture.enter(OPEN_FIT, side));
        fixture.unsupported = -1;
        fixture.accept = false;
        assertFalse(fixture.enter(OPEN_FIT, side));
        assertFalse(fixture.grind.ownsTravel(fixture.owner));
        fixture.accept = true;
        assertTrue(fixture.grind.enter(OPEN_FIT.key(), rider(fixture.owner, side, true), DESCENDING_JUMP, fixture::commit));
        assertVec(A, fixture.lastFeet());
    }

    @Test
    void mountAndSphereAreIndependentOfFitAlignment() throws Exception {
        var fixture = new Fixture();
        var table = table(ARCHIVE);
        var misplaced = new Fit(OPEN_FIT.key(), List.of(new Point(200, 200, 51)), 12, .25, 4);
        assertFalse(fixture.grind.fit(table, misplaced));
        var narrowMount = new Fit(OPEN_FIT.key(), OPEN_FIT.mounts(), .2, .25, 4);
        assertTrue(fixture.grind.fit(table, narrowMount));
        assertFalse(fixture.enter(narrowMount, new Vec3(40, 20.25, 59)));
        assertTrue(fixture.enter(narrowMount, A));
        fixture.grind.leave(fixture.owner);
        var narrowSphere = new Fixture();
        assertTrue(narrowSphere.grind.fit(table(ARCHIVE, FIRST_W, LAST_W, .2F), OPEN_FIT));
        assertFalse(narrowSphere.enter(OPEN_FIT, new Vec3(40, 20.25, 59)));
        assertTrue(narrowSphere.enter(OPEN_FIT, A));
        assertTrue(fixture.grind.fit(table, LOOP_FIT));
        assertFalse(fixture.enter(LOOP_FIT, DROP));
        assertTrue(fixture.enter(LOOP_FIT, WRAP_START));
    }

    @Test
    void openBendChecksOrderedPiecesAndRetriesWithoutConsumingAnyCursor() throws Exception {
        var fixture = new Fixture();
        assertTrue(fixture.grind.fit(table(ARCHIVE), OPEN_FIT));
        assertTrue(fixture.enter(OPEN_FIT, DROP));
        var target = B.lerp(C, (3.5 - FIRST_W) / LAST_W);
        assertFalse(body(target).intersects(BEND_BLOCK));
        assertFalse(PlatformSweep.hits(body(A), target.subtract(A), BEND_BLOCK));
        fixture.block = BEND_BLOCK;
        fixture.checkedSegments.clear();
        assertFalse(fixture.step(3.5));
        assertEquals(List.of(0), fixture.checkedSegments);
        assertEquals(1, fixture.moves.size());
        assertTrue(fixture.grind.ownsTravel(fixture.owner));
        fixture.block = null;
        fixture.checkedSegments.clear();
        assertTrue(fixture.step(3.5));
        assertEquals(List.of(0, 1), fixture.checkedSegments);
        assertEquals(2, fixture.lastMove().endpoints().size());
        assertVec(B, fixture.lastMove().endpoints().getFirst());
        assertVec(target, fixture.lastFeet());
    }

    @Test
    void releaseChecksContinuationAndKeepsTheFinalAcceptedTangentAndVelocity() throws Exception {
        var fixture = new Fixture();
        assertTrue(fixture.grind.fit(table(ARCHIVE), OPEN_FIT));
        assertTrue(fixture.enter(OPEN_FIT, DROP));
        assertTrue(fixture.step(FIRST_W));
        assertVec(B, fixture.lastFeet());
        fixture.block = EXIT_BLOCK;
        assertFalse(fixture.step(LAST_W));
        assertVec(B, fixture.lastFeet());
        fixture.block = null;
        fixture.accept = false;
        assertFalse(fixture.step(LAST_W));
        assertTrue(fixture.grind.ownsTravel(fixture.owner));
        fixture.accept = true;
        assertTrue(fixture.step(LAST_W));
        assertVec(C, fixture.lastFeet());
        var release = fixture.lastMove().release().orElseThrow();
        assertVec(C.subtract(B).normalize(), release.tangent());
        assertVec(C.subtract(B), release.velocity());
        assertFalse(fixture.grind.ownsTravel(fixture.owner));
        assertFalse(fixture.step(1));
    }

    @Test
    void closedRailConsumesClosingChordAndWrapsForwardWhileRecheckingResidency() throws Exception {
        var fixture = new Fixture();
        assertTrue(fixture.grind.fit(table(ARCHIVE), LOOP_FIT));
        assertTrue(fixture.enter(LOOP_FIT, WRAP_START));
        assertVec(new Vec3(71, 20.125, 60), fixture.lastFeet());
        fixture.resident = area -> area.minZ > 59;
        assertFalse(fixture.step(1.25));
        assertFalse(fixture.step(-1));
        assertFalse(fixture.step(Double.NaN));
        assertFalse(fixture.step(4.01));
        fixture.resident = area -> true;
        fixture.unsupported = 0;
        assertFalse(fixture.step(1.25));
        assertVec(new Vec3(71, 20.125, 60), fixture.lastFeet());
        fixture.unsupported = -1;
        fixture.checkedSegments.clear();
        assertTrue(fixture.step(1.25));
        assertEquals(List.of(3, 0), fixture.checkedSegments);
        assertVec(LOOP_START, fixture.lastMove().endpoints().getFirst());
        assertVec(new Vec3(72, 20.125, 58.5), fixture.lastFeet());
        assertTrue(fixture.lastMove().release().isEmpty());
        assertTrue(fixture.grind.ownsTravel(fixture.owner));
    }

    @Test
    void ownerIdentityCompetingRidesDepartureAndRetirementCannotReuseACursor() throws Exception {
        var fixture = new Fixture();
        var table = table(ARCHIVE);
        assertTrue(fixture.grind.fit(table, OPEN_FIT));
        assertTrue(fixture.grind.fit(table, LOOP_FIT));
        assertTrue(fixture.enter(OPEN_FIT, DROP));
        var equalButDifferentOwner = new String("rider");
        assertEquals(fixture.owner, equalButDifferentOwner);
        assertFalse(fixture.grind.step(rider(equalButDifferentOwner, A, true), 1, fixture::commit));
        fixture.grind.leave(equalButDifferentOwner);
        assertTrue(fixture.grind.ownsTravel(fixture.owner));
        assertFalse(fixture.enter(LOOP_FIT, WRAP_START));
        assertFalse(fixture.grind.step(rider(fixture.owner, A, false), 1, fixture::commit));
        assertFalse(fixture.grind.ownsTravel(fixture.owner));
        assertTrue(fixture.enter(LOOP_FIT, WRAP_START));
        var aligned = fixture.lastFeet();
        assertFalse(fixture.grind.step(new Rider(fixture.owner, aligned, body(aligned), i -> false, true),
                1, fixture::commit));
        assertFalse(fixture.grind.ownsTravel(fixture.owner));
        assertTrue(fixture.enter(LOOP_FIT, WRAP_START));
        fixture.grind.leave(fixture.owner);
        assertFalse(fixture.step(1));
        assertTrue(fixture.enter(LOOP_FIT, WRAP_START));
        fixture.admitted.set(false);
        assertFalse(fixture.step(1));
        fixture.admitted.set(true);
        assertFalse(fixture.grind.ownsTravel(fixture.owner));
        assertFalse(fixture.grind.fit(table, LOOP_FIT));
        fixture.grind.retire();
        assertFalse(fixture.enter(LOOP_FIT, WRAP_START));
    }

    private static Table table(Archive archive) throws Exception {
        return table(archive, FIRST_W, LAST_W);
    }

    private static Table table(Archive archive, float firstW, float lastW) throws Exception {
        return table(archive, firstW, lastW, OPEN.radius());
    }

    private static Table table(Archive archive, float firstW, float lastW, float openSphereRadius) throws Exception {
        var raw = gameplay(OPEN, OPEN, OPEN, LOOP);
        int section = raw.getInt(0x74);
        int spline = section + raw.getInt(section + 4) + raw.getInt(section + 0x10 + 0x20 * 4 + 4 * 2);
        raw.putFloat(section + 0x10 + 0x20 * 2 + 12, openSphereRadius);
        raw.putFloat(spline + 0x1c, firstW).putFloat(spline + 0x2c, lastW).putFloat(spline + 0x3c, 0);
        var bytes = ByteBuffer.allocate(raw.limit() + 0x10).order(ByteOrder.LITTLE_ENDIAN);
        bytes.put(raw).putInt(0x44, raw.limit());
        return Rac1Gameplay.decode(bytes, 0).grindPaths(archive).orElseThrow();
    }

    private static Rider rider(Object owner, Vec3 feet, boolean travelAvailable) {
        return new Rider(owner, feet, body(feet), i -> i == 29, travelAvailable);
    }

    private static AABB body(Vec3 feet) {
        return new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
    }

    private static void assertVec(Vec3 expected, Vec3 actual) {
        assertTrue(TriangleMovement.reaches(actual, expected), () -> "expected " + expected + ", got " + actual);
    }

    private static final class Fixture implements DirectedGrind.Space {
        final Object owner = new String("rider");
        final AtomicBoolean admitted = new AtomicBoolean(true);
        final List<Move> moves = new ArrayList<>();
        final List<Integer> checkedSegments = new ArrayList<>();
        final DirectedGrind grind;
        Predicate<AABB> resident = area -> true;
        int unsupported = -1;
        AABB block;
        List<AABB> occupied = List.of();
        boolean accept = true;

        Fixture() { this(new TriangleMesh(List.of())); }

        Fixture(TriangleMesh mesh) {
            var profile = new OriginalCollisionProfile(Level.OVERWORLD, 1,
                    new OriginalCollisionProfile.Footprint(0, 7, 0, 7, 0, 100), Set.of("0".repeat(64)),
                    lease -> { throw new AssertionError("Synthetic profile never opens media"); });
            var transform = new Rac1CollisionProfile.Transform(new Vec3(157, 265, 51), new Vec3(40, 20, 60), 2, 90);
            grind = new DirectedGrind(ARCHIVE, profile, transform, mesh, admitted::get, this);
        }

        @Override public Optional<Volume> observe(Key key, Object rider, AABB area) {
            if (!resident.test(area)) return Optional.empty();
            return Optional.of(new Volume(block == null ? List.of() : List.of(Shapes.create(block)),
                    List.of(), List.of(), occupied));
        }

        @Override public boolean railSupports(Key key, int segment, AABB body, Vec3 displacement) {
            checkedSegments.add(segment);
            return segment != unsupported;
        }

        boolean enter(Fit fit, Vec3 feet) { return grind.enter(fit.key(), rider(owner, feet, true), FALLING, this::commit); }
        boolean step(double distance) { return grind.step(rider(owner, lastFeet(), true), distance, this::commit); }
        Move lastMove() { return moves.getLast(); }
        Vec3 lastFeet() { return lastMove().endpoints().getLast(); }

        boolean commit(Object rider, Move move) {
            assertSame(owner, rider);
            if (!accept) return false;
            moves.add(move);
            return true;
        }
    }
}
