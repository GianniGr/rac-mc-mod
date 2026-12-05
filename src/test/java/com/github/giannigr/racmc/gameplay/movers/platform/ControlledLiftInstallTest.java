package com.github.giannigr.racmc.gameplay.movers.platform;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.movers.platform.ControlledLiftInstall.Approval;
import com.github.giannigr.racmc.gameplay.movers.platform.ControlledLiftInstall.Fit;
import com.github.giannigr.racmc.gameplay.movers.platform.ControlledLiftInstall.Layout;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSourcesTest;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision.Result;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

class ControlledLiftInstallTest {
    private static final LevelId ARCHIVE = new LevelId(Game.RAC1, 2);
    private static final SourceNamespace NAMESPACE = new SourceNamespace(ARCHIVE, "synthetic-verified-l02");
    private static final Layout LAYOUT = new Layout(ARCHIVE, (x, y, z) -> new Vec3(x, z, -y), 1);
    private static final NovalisCollisionIdentity IDENTITY = new NovalisCollisionIdentity(2, "f".repeat(64));
    private static final OriginalCollisionProfile PROFILE = new OriginalCollisionProfile(
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("racmc", "lift_fit_fixture")),
            IDENTITY.profile(), new OriginalCollisionProfile.Footprint(-1, 5, -5, 1, 0, 96),
            Set.of(IDENTITY.digest()), lease -> fail("Synthetic fixture does not open a lease"));

    @Test
    void preparedAttachInstallsBothPerInstanceRoutesOnBothSidesAndRejectsAnotherOwner() throws Exception {
        var fixture = fixture();
        var server = level(ServerLevel.class);
        var client = level(ClientLevel.class);
        var secondCollision = collision(floors());
        var clientStage = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, secondCollision,
                fixture.approvals);
        var unloadServer = new LevelEvent.Unload(server);
        var unloadClient = new LevelEvent.Unload(client);
        try {
            assertNull(NovalisPlatforms.route(server, 17));
            prepared(fixture.collision, fixture.staged).attach(server, false, false, false);
            prepared(secondCollision, clientStage).attach(client, false, false, false);
            assertEquals(2, fixture.staged.fits().size());
            assertEquals(2, clientStage.fits().size());
            for (var fit : fixture.staged.fits().values()) {
                int row = fit.route().placement();
                assertSame(fit.route(), NovalisPlatforms.route(server, row));
                assertEquals(fit.route(), NovalisPlatforms.route(client, row));
                assertEquals(fit.layoutDigest(), clientStage.fits().get(row).layoutDigest());
            }
            var first = NovalisPlatforms.route(server, 17);
            var second = NovalisPlatforms.route(server, 41);
            assertEquals(List.of(new Vec3(10, 27.5, -11), new Vec3(10, 33.5, -11)), first.stops());
            assertEquals(List.of(new Vec3(26, 42.75, -22), new Vec3(26, 58.75, -22)), second.stops());
            assertEquals(8, first.travelTicks());
            assertEquals(20, second.travelTicks());
            assertNotEquals(first.deck(first.stop(false)).getXsize(), second.deck(second.stop(false)).getXsize());
            fixture.staged.attach(server); // Same owner retries idempotently; no second tracked view.
            var competing = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, fixture.collision,
                    fixture.approvals);
            assertThrows(IllegalStateException.class, () -> competing.attach(server));
            assertNull(NovalisPlatforms.route(server, 45));
            assertThrows(IllegalArgumentException.class, () -> prepared(secondCollision, fixture.staged));
            NovalisPlatforms.onLevelUnload(unloadServer);
            assertNull(NovalisPlatforms.route(server, 17));
            assertEquals(first, NovalisPlatforms.route(client, 17));
        } finally {
            NovalisPlatforms.onLevelUnload(unloadServer);
            NovalisPlatforms.onLevelUnload(unloadClient);
            releaseLevelMesh(unloadServer);
            releaseLevelMesh(unloadClient);
        }
    }

    @Test
    void fitRefusesWrongWitnessTransformExtentHullAndClientProofWithoutAffectingOtherInstance() throws Exception {
        var fixture = fixture();
        var first = fixture.approvals.getFirst();
        var second = fixture.approvals.getLast();
        var wrongClient = withProof(first, first.serverLayoutDigest(), "0".repeat(64));
        var shallowSweep = new Extent(first.sweep().min(), new Point(11, 12, 35));
        var wrongSweep = new Approval(first.source(), IDENTITY, first.area(), shallowSweep,
                first.capHalfWidth(), first.capDepth(), first.capAbovePivot(), first.lowerFooting(), first.upperFooting(),
                first.travelTicks(), first.rampTicks(), null, null);
        var wrongArea = new Approval(first.source(), IDENTITY,
                new Extent(new Point(-100, -100, 0), new Point(100, 100, 96)), first.sweep(),
                first.capHalfWidth(), first.capDepth(), first.capAbovePivot(), first.lowerFooting(), first.upperFooting(),
                first.travelTicks(), first.rampTicks(), null, null);
        for (var refused : List.of(wrongClient, proved(fixture.scan.candidates().getFirst(), wrongSweep),
                proved(fixture.scan.candidates().getFirst(), wrongArea),
                withProof(first, null, first.clientLayoutDigest()))) {
            var staged = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, fixture.collision,
                    List.of(refused, second));
            assertEquals(Set.of(41), staged.fits().keySet());
            assertReport(staged, 17, "EXACT_FIT_REFUSED");
        }
        var duplicate = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, fixture.collision,
                List.of(first, first, second));
        assertEquals(Set.of(41), duplicate.fits().keySet());
        var shifted = new Layout(ARCHIVE, (x, y, z) -> new Vec3(x + .25, z, -y), 1);
        var shiftedScan = Rac1LiftSources.scan(Rac1LiftSourcesTest.twoLiftGameplay(), NAMESPACE,
                shifted.area(PROFILE.footprint()));
        assertTrue(ControlledLiftInstall.stage(shiftedScan, shifted, PROFILE, IDENTITY, fixture.collision,
                fixture.approvals).fits().isEmpty());

        for (double y : new double[]{27.5, 33.5}) {
            var missingDock = floors();
            missingDock.removeIf(face -> face.a().y == y);
            assertOnlySecond(fixture, missingDock);
        }
        var blockedDeck = floors();
        floor(blockedDeck, 9.5, 30, -11, 1);
        assertOnlySecond(fixture, blockedDeck);
        var blockedRiderEdge = floors();
        floor(blockedRiderEdge, 10.96, 31, -11, .07);
        assertOnlySecond(fixture, blockedRiderEdge);

        var gated = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, fixture.collision, List.of());
        assertTrue(gated.fits().isEmpty());
        assertReport(gated, 17, "EXACT_FIT_NOT_APPROVED");
        assertTrue(gated.coverage().stream().anyMatch(row -> row.support() == Support.UNSUPPORTED));
        assertTrue(gated.coverage().stream().noneMatch(row -> row.support() == Support.PLAYABLE));
    }

    @Test
    void boundedReportPreservesMissingAndUnsupportedRowsWithoutTruncatingFitAdmission() throws Exception {
        var fixture = fixture();
        var scan = Rac1LiftSources.scan(Rac1LiftSourcesTest.denseLiftCensus(), NAMESPACE, LAYOUT.area(PROFILE.footprint()));
        var staged = ControlledLiftInstall.stage(scan, LAYOUT, PROFILE, IDENTITY, fixture.collision, fixture.approvals);
        assertEquals(Set.of(17, 41), staged.fits().keySet());
        assertEquals(33, staged.coverage().size());
        assertEquals(Support.UNRESOLVED, staged.coverage().getFirst().support());
        assertTrue(staged.coverage().getFirst().detail().contains("PARAMETERS_UNRESOLVED"));
        assertEquals(Support.UNSUPPORTED, staged.coverage().get(1).support());
        assertEquals("lifts/more", staged.coverage().getLast().scope());
        assertEquals("18 additional lift rows omitted", staged.coverage().getLast().detail());
    }

    @Test
    void blockedStepHasNoReceiptAndRetryUsesTheSameAuthoredControlAndTrajectory() throws Exception {
        var fixture = fixture();
        var state = new NovalisPlatforms(fixture.staged.fits());
        var first = fixture.staged.fits().get(17);
        var second = fixture.staged.fits().get(41);
        var lower = first.route().stop(false);
        var upper = first.route().stop(true);
        assertTrue(first.atOppositeDock(lower.add(19.99, .99, 0), lower));
        assertFalse(first.atOppositeDock(lower.add(20, 0, 0), lower));
        assertFalse(first.atOppositeDock(lower.add(0, 1, 0), lower));
        assertFalse(first.atOppositeDock(upper, lower));
        var secondLower = second.route().stop(false);
        assertTrue(second.atOppositeDock(secondLower.add(0, -.25, 0), secondLower));
        assertFalse(second.atOppositeDock(secondLower.add(0, .75, 0), secondLower));

        var calls = new AtomicInteger();
        assertFalse(NovalisPlatforms.initialClear(first, area -> false, area -> fail("Unloaded chunks were queried")));
        assertTrue(NovalisPlatforms.initialClear(first, area -> true, area -> {
            calls.incrementAndGet();
            return !area.intersects(new AABB(80, 31, -11, 81, 32, -10));
        }));
        assertEquals(3, calls.get());
        assertFalse(NovalisPlatforms.initialClear(first, area -> true, area -> area != first.upperDock()));
        var home = state.controlledState(first.route());
        var secondHome = state.controlledState(second.route());
        assertEquals(upper, first.route().at(home.progress()));
        var unchanged = NovalisPlatforms.stepControlled(first, home, false, false,
                (top, delta) -> fail("A stationary lift tried to move without its authored input"));
        assertSame(home, unchanged);
        var onDeck = new AABB(10.65, upper.y, -11.2, 11.02, upper.y + 1.8, -10.8);
        var obstruction = new AABB(10.93, upper.y - .35, -11.2, 11.02, upper.y + .025, -10.8);
        var commits = new ArrayList<Vec3>();
        var refused = NovalisPlatforms.stepControlled(first, home, true, false,
                (top, delta) -> move(fixture, first, upper, top, delta, onDeck, List.of(obstruction), commits));
        state.recordControlled(first, home, refused);
        assertSame(home, refused);
        assertTrue(commits.isEmpty());
        assertFalse(state.isDirty());
        assertEquals(Set.of("Version"), state.save(new CompoundTag(), null).getAllKeys());

        var accepted = NovalisPlatforms.stepControlled(first, home, true, false,
                (top, delta) -> move(fixture, first, upper, top, delta, onDeck, List.of(), commits));
        state.recordControlled(first, home, accepted);
        assertEquals(List.of(first.route().at(accepted.progress())), commits);
        assertEquals(-1, accepted.direction());
        assertTrue(state.isDirty());
        assertEquals(secondHome, state.controlledState(second.route()));
        var otherAccepted = NovalisPlatforms.stepControlled(second, secondHome, false, true, (top, delta) -> {
            assertNotEquals(upper.x, top.x);
            assertTrue(delta.y < 0);
            return true;
        });
        state.recordControlled(second, secondHome, otherAccepted);
        assertNotEquals(accepted.progress(), otherAccepted.progress());

        var saved = state.save(new CompoundTag(), null);
        assertEquals(Set.of("Version", "17", "41"), saved.getAllKeys());
        assertEquals(Set.of("Layout", "Progress", "Direction", "Wait", "Armed"), saved.getCompound("17").getAllKeys());
        var reopened = NovalisPlatforms.loadControlled(saved, fixture.staged.fits());
        assertEquals(accepted.progress(), reopened.controlledState(first.route()).progress());
        assertEquals(otherAccepted.progress(), reopened.controlledState(second.route()).progress());
        assertEquals(0, reopened.controlledState(first.route()).speed());
        assertFalse(reopened.isDirty());
        saved.getCompound("17").putString("Layout", second.layoutDigest());
        var changed = NovalisPlatforms.loadControlled(saved, fixture.staged.fits());
        assertEquals(home, changed.controlledState(first.route()));
        assertEquals(otherAccepted.progress(), changed.controlledState(second.route()).progress());

        assertEquals(lower, finishLeg(first, reopened.controlledState(first.route()), false));
        assertEquals(second.route().stop(false), finishLeg(second, reopened.controlledState(second.route()), false));
        var atLower = new PlatformMotion(0, 0, 0, false, 0);
        assertEquals(upper, finishLeg(first, atLower, true));
        assertEquals(second.route().stop(true), finishLeg(second, atLower, true));
    }

    private static Vec3 finishLeg(Fit fit, PlatformMotion initial, boolean callAtStart) {
        var state = initial;
        var route = fit.route();
        for (int tick = 0; tick <= route.travelTicks() + route.rampTicks(); tick++) {
            state = NovalisPlatforms.stepControlled(fit, state, false, tick == 0 && callAtStart,
                    (top, delta) -> delta.x == 0 && delta.z == 0 && delta.y != 0);
            if (state.direction() == 0) return route.at(state.progress());
        }
        return fail("Lift did not arrive at the opposite stop");
    }

    private static boolean move(Fixture fixture, Fit fit, Vec3 from, Vec3 top, Vec3 delta, AABB rider,
                                List<AABB> occupied, List<Vec3> commits) {
        if (!NovalisPlatforms.clearBodies(fit.route().deck(from), List.of(rider), box -> box, (entity, box) ->
                NovalisMeshContacts.clearSweep(fixture.collision.mesh(), box, delta)
                        && occupied.stream().noneMatch(body -> PlatformSweep.hits(box, delta, body)))) return false;
        commits.add(top);
        return true;
    }

    private static Prepared prepared(Result collision, ControlledLiftInstall.Staged staged) {
        return new Prepared(PROFILE, IDENTITY, collision, null, List.of(), List.of(), null, null, null, null,
                Optional.empty(), null, null, List.of(), staged, staged.coverage());
    }

    private static void assertOnlySecond(Fixture fixture, List<Triangle> triangles) {
        var staged = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, collision(triangles),
                fixture.approvals);
        assertEquals(Set.of(41), staged.fits().keySet());
        assertReport(staged, 17, "EXACT_FIT_REFUSED");
    }

    private static void assertReport(ControlledLiftInstall.Staged staged, int row, String reason) {
        assertTrue(staged.coverage().stream().anyMatch(item -> item.scope().equals("lift row " + row + " class 651")
                && item.support() == Support.UNRESOLVED && item.detail().equals(reason)), staged.coverage()::toString);
    }

    private record Fixture(Rac1LiftSources.LiftScan scan, Result collision, List<Approval> approvals,
                           ControlledLiftInstall.Staged staged) {}

    private static Fixture fixture() throws Exception {
        var area = LAYOUT.area(PROFILE.footprint());
        var scan = Rac1LiftSources.scan(Rac1LiftSourcesTest.twoLiftGameplay(), NAMESPACE, area);
        var candidates = scan.candidates();
        var first = candidates.getFirst();
        var second = candidates.getLast();
        assertEquals(List.of(17, 41), candidates.stream().map(source -> source.source().source().row()).toList());
        var approvals = List.of(
                proved(first, new Approval(first.source(), IDENTITY, area,
                        new Extent(new Point(8.95, 9.95, 27.25), new Point(11.05, 12.05, 35.3)),
                        .75, .25, 0, new Point(11.75, 11, 27.5), new Point(11.75, 11, 33.5), 8, 2, null, null)),
                proved(second, new Approval(second.source(), IDENTITY, area,
                        new Extent(new Point(24.575, 20.575, 42.5), new Point(27.425, 23.425, 60.55)),
                        1.125, .125, .25, new Point(28.125, 22, 42.75), new Point(28.125, 22, 58.75),
                        20, 0, null, null)));
        var collision = collision(floors());
        return new Fixture(scan, collision, approvals,
                ControlledLiftInstall.stage(scan, LAYOUT, PROFILE, IDENTITY, collision, approvals));
    }

    private static Approval proved(LiftImportSpec source, Approval inputs) {
        String digest = ControlledLiftInstall.layoutDigest(source, inputs, LAYOUT, PROFILE);
        return withProof(inputs, digest, digest);
    }

    private static Approval withProof(Approval inputs, String server, String client) {
        return new Approval(inputs.source(), inputs.collision(), inputs.area(), inputs.sweep(), inputs.capHalfWidth(),
                inputs.capDepth(), inputs.capAbovePivot(), inputs.lowerFooting(), inputs.upperFooting(),
                inputs.travelTicks(), inputs.rampTicks(), server, client);
    }

    private static List<Triangle> floors() {
        var triangles = new ArrayList<Triangle>();
        floor(triangles, 11.75, 27.5, -11, .6);
        floor(triangles, 11.75, 33.5, -11, .6);
        floor(triangles, 28.125, 42.75, -22, .6);
        floor(triangles, 28.125, 58.75, -22, .6);
        return triangles;
    }

    private static void floor(List<Triangle> triangles, double x, double y, double z, double radius) {
        var min = new Vec3(x - radius, y, z - radius);
        var xCorner = new Vec3(x + radius, y, z - radius);
        var zCorner = new Vec3(x - radius, y, z + radius);
        var max = new Vec3(x + radius, y, z + radius);
        triangles.add(new Triangle(min, zCorner, xCorner));
        triangles.add(new Triangle(xCorner, zCorner, max));
    }

    private static Result collision(List<Triangle> triangles) {
        return new Result(new TriangleMesh(triangles), Collections.nCopies(triangles.size(), 8), List.of(), List.of(),
                Optional.of(new AABB(8, 27, -24, 30, 60, -8)), IDENTITY.digest(), null, triangles.size(), 1);
    }

    private static <T extends Level> T level(Class<T> type) throws Exception {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var level = type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
        var dimension = Level.class.getDeclaredField("dimension");
        dimension.setAccessible(true);
        dimension.set(level, PROFILE.level());
        return level;
    }

    private static void releaseLevelMesh(LevelEvent.Unload event) throws Exception {
        var detach = LevelTriangleMeshes.class.getDeclaredMethod("onLevelUnload", LevelEvent.Unload.class);
        detach.setAccessible(true);
        detach.invoke(null, event);
        var wallJump = com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpRoutes.class
                .getDeclaredMethod("unload", LevelEvent.Unload.class);
        wallJump.setAccessible(true);
        wallJump.invoke(null, event);
    }
}
