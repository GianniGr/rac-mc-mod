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
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSourcesTest.AuthoredChange;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision.Result;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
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
    void exactAuthoredInputsBindBothProofsAndSavedProgressEvenWhenTheFittedRouteIsIdentical() throws Exception {
        var fixture = fixture();
        var approval = fixture.approvals.getFirst();
        var original = fixture.staged.fits().get(17);
        var initial = PlatformMotion.atHome(original.route());
        var accepted = NovalisPlatforms.stepControlled(original, initial, false, true, (top, delta) -> true);
        var state = new NovalisPlatforms(fixture.staged.fits());
        state.recordControlled(original, initial, accepted);
        var stored = state.save(new CompoundTag(), null);

        var same = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, collision(floors()),
                fixture.approvals);
        assertEquals(accepted.progress(), NovalisPlatforms.loadControlled(stored, same.fits())
                .controlledState(original.route()).progress());

        for (var change : AuthoredChange.values()) {
            var scan = Rac1LiftSources.scan(Rac1LiftSourcesTest.alteredFirstLift(change), NAMESPACE, fixture.scan.area());
            var source = scan.candidates().getFirst();
            assertEquals(original.source().source(), source.source(), change.name());
            assertEquals(original.source().witnessExtent(), source.witnessExtent(), change.name());
            assertEquals(original.source().lower(), source.lower(), change.name());
            assertEquals(original.source().upper(), source.upper(), change.name());
            assertNotEquals(original.source().authoredFitDigest(), source.authoredFitDigest(), change.name());
            assertEquals(fixture.scan.candidates().getLast(), scan.candidates().getLast(), change.name());

            var fresh = proved(source, approval);
            for (var refused : List.of(approval, withProof(approval, approval.serverLayoutDigest(), fresh.clientLayoutDigest()),
                    withProof(approval, fresh.serverLayoutDigest(), approval.clientLayoutDigest()))) {
                var staged = ControlledLiftInstall.stage(scan, LAYOUT, PROFILE, IDENTITY, fixture.collision,
                        List.of(refused, fixture.approvals.getLast()));
                assertEquals(Set.of(41), staged.fits().keySet(), change.name());
                assertReport(staged, 17, "EXACT_FIT_REFUSED");
            }
            var fit = assertOldProgressRefused(fixture, scan, fresh, stored, original);
            assertEquals(original.route(), fit.route(), change.name());
        }

        var otherEdition = new SourceNamespace(ARCHIVE, "synthetic-verified-l02-alt");
        var foreign = Rac1LiftSources.scan(Rac1LiftSourcesTest.twoLiftGameplay(), otherEdition, fixture.scan.area());
        assertTrue(ControlledLiftInstall.stage(foreign, LAYOUT, PROFILE, IDENTITY, fixture.collision,
                fixture.approvals).fits().isEmpty());
        var foreignSource = foreign.candidates().getFirst();
        assertEquals(original.source().authoredFitDigest(), foreignSource.authoredFitDigest());
        assertOldProgressRefused(fixture, foreign, proved(foreignSource, approval), stored, original);
    }

    @Test
    void attachedTallLiftWaitsForLoadedColumnsAndAFreeShaftThenSpawnsAndTraversesBothDocks() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        var fixture = fixture();
        var source = fixture.scan.candidates().getLast();
        var inputs = fixture.approvals.getLast();
        // Put both exact footing witnesses across the chunk boundary from the cap and the shaft.
        var approval = proved(source, new Approval(inputs.source(), IDENTITY, inputs.area(), inputs.sweep(),
                inputs.capHalfWidth(), inputs.capDepth(), inputs.capAbovePivot(),
                new Point(32.125, 22, 42.75), new Point(32.125, 22, 58.75),
                inputs.travelTicks(), inputs.rampTicks(), null, null));
        var faces = new ArrayList<Triangle>();
        floor(faces, 32.125, 42.75, -22, .6);
        floor(faces, 32.125, 58.75, -22, .6);
        var collision = collision(faces);
        var staged = ControlledLiftInstall.stage(fixture.scan, LAYOUT, PROFILE, IDENTITY, collision, List.of(approval));
        assertEquals(Set.of(41), staged.fits().keySet(), staged.coverage().toString());
        var fit = staged.fits().get(41);
        assertEquals(16, fit.route().stop(true).y - fit.route().stop(false).y);
        assertTrue(fit.sweep().getYsize() > 16);

        var level = level(TickLevel.class);
        level.chunks = allocate(TickChunks.class);
        level.chunks.loaded = allocate(TickChunk.class);
        level.border = new WorldBorder();
        level.clock = new TickRateManager();
        level.entities = new ArrayList<>();
        level.data = new DimensionDataStorage(null, null, null) {
            @Override @SuppressWarnings("unchecked")
            public <T extends SavedData> T computeIfAbsent(SavedData.Factory<T> factory, String name) {
                assertEquals("racmc_controlled_lifts", name);
                if (level.saved == null) level.saved = (NovalisPlatforms) factory.constructor().get();
                return (T) level.saved;
            }
        };
        var caller = allocate(TickPlayer.class);
        field(Entity.class, "level").set(caller, level);
        field(net.minecraft.world.entity.player.Player.class, "abilities").set(caller, new Abilities());
        level.players = List.of(caller);
        place(caller, new Vec3(70, 30, -22));
        var unload = new LevelEvent.Unload(level);
        try {
            prepared(collision, staged).attach(level, false, false, false);
            assertSame(fit.route(), NovalisPlatforms.route(level, 41));
            level.chunks.missing = new ChunkPos(2, -2);
            level.tickPlatforms();
            level.assertUnspawned();
            assertEquals(0, level.blockQueries, "Missing dock column must stop setup before collision reads");
            level.chunks.missing = null;
            level.entitiesLoading = new ChunkPos(2, -2);
            level.tickPlatforms();
            level.assertUnspawned();
            assertEquals(0, level.blockQueries, "Block availability alone does not establish occupant clearance");
            level.entitiesLoading = null;
            level.ticking = false;
            level.tickPlatforms();
            level.assertUnspawned();
            assertEquals(0, level.blockQueries);
            level.ticking = true;

            var occupant = allocate(TickPlayer.class);
            place(occupant, new Vec3(27.4, 59, -22)); // Rider space above the cap at the upper end.
            level.entities.add(occupant);
            level.tickPlatforms();
            level.assertUnspawned();
            assertEquals(new Vec3(27.4, 59, -22), occupant.position());
            level.entities.remove(occupant);

            level.obstacle = new AABB(25.75, 43, -22.25, 26.25, 43.5, -21.75); // Near the lower end.
            level.tickPlatforms();
            level.assertUnspawned();
            level.obstacle = null;
            level.tickPlatforms();
            assertEquals(1, level.entities.size());
            var view = assertInstanceOf(NovalisPlatformEntity.class, level.entities.getFirst());
            var route = fit.route();
            assertEquals(route.stop(true), view.position());
            assertFalse(level.saved.isDirty());

            var lowerCall = new Vec3(34, 42.75, -22);
            place(caller, lowerCall);
            level.tickPlatforms();
            assertTrue(view.position().y < route.stop(true).y && view.position().y > route.stop(false).y);
            assertTrue(level.saved.isDirty());
            for (int tick = 1; tick < route.travelTicks(); tick++) level.tickPlatforms();
            assertEquals(route.stop(false), view.position());
            assertEquals(lowerCall, caller.position());

            var upperCall = new Vec3(34, 58.75, -22);
            place(caller, upperCall);
            for (int tick = 0; tick < route.travelTicks(); tick++) level.tickPlatforms();
            assertEquals(route.stop(true), view.position());
            assertEquals(upperCall, caller.position());
            assertEquals(List.of(view), level.entities);
            assertFalse(NovalisPlatforms.hasCurrentDeckFooting(caller));
            place(caller, view.position());
            assertTrue(NovalisPlatforms.hasCurrentDeckFooting(caller),
                    "A live controlled deck supplies footing without a built-in dimension route");
            assertEquals(fit.layoutDigest(), level.saved.save(new CompoundTag(), null).getCompound("41").getString("Layout"));
        } finally {
            NovalisPlatforms.onLevelUnload(unload);
            releaseLevelMesh(unload);
        }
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
        return new Approval(source.source(), inputs.collision(), inputs.area(), inputs.sweep(), inputs.capHalfWidth(),
                inputs.capDepth(), inputs.capAbovePivot(), inputs.lowerFooting(), inputs.upperFooting(),
                inputs.travelTicks(), inputs.rampTicks(), digest, digest);
    }

    private static Approval withProof(Approval inputs, String server, String client) {
        return new Approval(inputs.source(), inputs.collision(), inputs.area(), inputs.sweep(), inputs.capHalfWidth(),
                inputs.capDepth(), inputs.capAbovePivot(), inputs.lowerFooting(), inputs.upperFooting(),
                inputs.travelTicks(), inputs.rampTicks(), server, client);
    }

    private static Fit assertOldProgressRefused(Fixture fixture, Rac1LiftSources.LiftScan scan, Approval fresh,
                                               CompoundTag stored, Fit original) {
        var staged = ControlledLiftInstall.stage(scan, LAYOUT, PROFILE, IDENTITY, fixture.collision, List.of(fresh));
        assertEquals(Set.of(17), staged.fits().keySet());
        var fit = staged.fits().get(17);
        assertNotEquals(original.layoutDigest(), fit.layoutDigest());
        var reopened = NovalisPlatforms.loadControlled(stored, staged.fits());
        assertEquals(PlatformMotion.atHome(fit.route()), reopened.controlledState(fit.route()));
        assertFalse(reopened.isDirty());
        return fit;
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
                Optional.of(new AABB(8, 27, -24, 33, 60, -8)), IDENTITY.digest(), null, triangles.size(), 1);
    }

    private static <T extends Level> T level(Class<T> type) throws Exception {
        var level = allocate(type);
        field(Level.class, "dimension").set(level, PROFILE.level());
        return level;
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        var unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void place(Entity entity, Vec3 feet) throws ReflectiveOperationException {
        field(Entity.class, "position").set(entity, feet);
        entity.setBoundingBox(new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3));
    }

    // In-memory boundaries only; the level event, platform spawn, clearance, movement and save dispatch are production.
    private static final class TickLevel extends ServerLevel {
        TickChunks chunks;
        WorldBorder border;
        TickRateManager clock;
        DimensionDataStorage data;
        NovalisPlatforms saved;
        List<Entity> entities;
        List<ServerPlayer> players;
        AABB obstacle;
        ChunkPos entitiesLoading;
        int blockQueries;
        boolean ticking;

        private TickLevel() { super(null, null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public TickRateManager tickRateManager() { return clock; }
        @Override public TickChunks getChunkSource() { return chunks; }
        @Override public DimensionDataStorage getDataStorage() { return data; }
        @Override public int getHeight() { return 96; }
        @Override public int getMinBuildHeight() { return 0; }
        @Override public boolean isPositionEntityTicking(BlockPos pos) { return ticking; }
        @Override public boolean areEntitiesLoaded(long chunk) {
            return entitiesLoading == null || entitiesLoading.toLong() != chunk;
        }
        @Override public boolean noBlockCollision(Entity entity, AABB area) {
            return !getBlockCollisions(entity, area).iterator().hasNext();
        }
        @Override public Iterable<VoxelShape> getBlockCollisions(Entity entity, AABB area) {
            blockQueries++;
            return obstacle != null && obstacle.intersects(area) ? List.of(Shapes.create(obstacle)) : List.of();
        }
        @Override public List<Entity> getEntities(Entity except, AABB area, Predicate<? super Entity> predicate) {
            return entities.stream().filter(entity -> entity != except && entity.getBoundingBox().intersects(area)
                    && predicate.test(entity)).toList();
        }
        @Override public boolean addFreshEntity(Entity entity) { return entities.add(entity); }
        @Override public Entity getEntity(UUID id) {
            return entities.stream().filter(entity -> id.equals(entity.getUUID())).findFirst().orElse(null);
        }
        @Override public List<ServerPlayer> players() { return players; }

        void tickPlatforms() { NovalisPlatforms.onLevelTick(new LevelTickEvent.Post(() -> true, this)); }
        void assertUnspawned() {
            assertTrue(entities.stream().noneMatch(NovalisPlatformEntity.class::isInstance));
            assertFalse(saved.isDirty());
            assertEquals(Set.of("Version"), saved.save(new CompoundTag(), null).getAllKeys());
        }
    }

    private static final class TickChunks extends ServerChunkCache {
        TickChunk loaded;
        ChunkPos missing;

        private TickChunks() { super(null, null, null, null, null, null, 0, 0, false, null, null, null); }
        @Override public LevelChunk getChunkNow(int x, int z) {
            return missing != null && missing.x == x && missing.z == z ? null : loaded;
        }
    }

    private static final class TickChunk extends LevelChunk {
        private TickChunk() { super(null, new ChunkPos(0, 0)); }
        @Override public FullChunkStatus getFullStatus() { return FullChunkStatus.ENTITY_TICKING; }
    }

    private static final class TickPlayer extends ServerPlayer {
        private TickPlayer() { super(null, null, null, null); }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isVehicle() { return false; }
        @Override public boolean isPassenger() { return false; }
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
