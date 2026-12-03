package com.github.giannigr.racmc.crank;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.item.RacMcItems;
import com.github.giannigr.racmc.mechanism.MechanismTrack;
import com.github.giannigr.racmc.novalis.NovalisCrankWorld;
import com.github.giannigr.racmc.novalis.NovalisCranks;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.novalis.mechanism.NovalisMechanismTracks;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainGenerator;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.mojang.authlib.GameProfile;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_novalis_mechanism_runtime")
@PrefixGameTestTemplate(false)
public final class NovalisMechanismRuntimeGameTests {
    private NovalisMechanismRuntimeGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void conditionedGroupAndReconstruction(GameTestHelper test) throws Exception {
        var server = test.getLevel().getServer();
        ServerLevel level = server.getLevel(NovalisLevel.LEVEL);
        test.assertTrue(level != null, "Private Novalis fixture missing");
        boolean read = "read".equals(System.getProperty("racmc.novalisTerrainTestStage"));
        installOriginalIfSelected(level);
        NovalisCrankWorld.launch(server, server.getWorldPath(LevelResource.ROOT), !read);
        NovalisMechanismCollision.enableTerrain(new LevelEvent.Load(level));
        var registration = CrankRegistry.get(level);
        test.assertTrue(registration != null, "Production crank group did not register");
        var mechanism = registration.mechanism();
        var first = NovalisCranks.PLACEMENTS.getFirst();
        var second = NovalisCranks.PLACEMENTS.getLast();
        var remote = NovalisMechanismTracks.RECEIVERS.getLast().track();
        AABB remoteBounds = bounds(remote, 0, 1);
        AABB localPassage = new AABB(7, 66, 35, 12, 71, 40);
        AABB nearSecond = new AABB(-41, 62, 24, -32, 68, 29);
        if (read) {
            test.assertTrue(CrankServer.progress(level, first.id()) == 1, "Completion did not survive fresh reader");
            test.assertTrue(CrankServer.progress(level, second.id()) == .5, "Blocked rollback position did not survive reader");
            var before = NovalisMechanismCollision.pieces(level, remoteBounds);
            test.assertTrue(before.equals(remote.pieces(.5)), "Reader did not sample the exact persisted receiver pose");
            assertUnloaded(test, level, remoteBounds);
            CrankServer.tick(new LevelTickEvent.Post(() -> true, level));
            test.assertTrue(CrankServer.progress(level, second.id()) == .5, "Reader advanced absent remote");
            load(level, remoteBounds);
            test.assertTrue(before.equals(NovalisMechanismCollision.pieces(level, remoteBounds)),
                    "Receiver pose changed on re-tracking at accepted progress");
            test.succeed();
            return;
        }

        var durable = CrankProgress.get(level);
        durable.accept(second.id(), .5);
        CrankServer.unload(new LevelEvent.Unload(level));
        load(level, localPassage);
        load(level, nearSecond);
        assertUnloaded(test, level, remoteBounds);
        test.assertTrue(mechanism.tryApply(level, second, .5, .6, null, null).isEmpty(),
                "Missing remote opening should hold both local panels");
        var missingLink = new CrankPlacement(second.level(), second.id(), second.anchor(), second.restYaw(),
                second.turns(), second.radialZero(), second.positiveTangent(), second.radius(),
                second.targets().subList(0, 2), second.camera());
        test.assertTrue(mechanism.tryApply(level, missingLink, .5, .6, null, null).isEmpty(),
                "Unlinked remote must fail closed even when its local pair is present");
        CrankServer.tick(new LevelTickEvent.Post(() -> true, level));
        test.assertTrue(CrankServer.progress(level, second.id()) == .5, "Missing remote also holds rollback");
        assertUnloaded(test, level, remoteBounds);
        var absentPose = NovalisMechanismCollision.pieces(level, remoteBounds);
        load(level, remoteBounds);
        test.assertTrue(absentPose.equals(NovalisMechanismCollision.pieces(level, remoteBounds)),
                "Remote pose reconstruction depends on chunk tracking");
        test.assertTrue(mechanism.tryApply(level, first, 0, 1, null, null).isPresent(),
                "First group treats authored recesses as terrain, not edits");
        test.assertTrue(mechanism.tryApply(level, second, .5, .6, null, null).isPresent(),
                "Second group treats authored recesses as terrain, not edits");

        var obstruction = remote.pieces(.5).get(2).center();
        var blocker = new ArmorStand(level, obstruction.x, obstruction.y - .7, obstruction.z);
        level.addFreshEntity(blocker);
        var previousLocal = NovalisMechanismCollision.pieces(level, nearSecond);
        test.assertTrue(mechanism.tryApply(level, second, .5, .6, null, null).isEmpty(),
                "Occupied remote path did not block winding");
        test.assertTrue(mechanism.tryApply(level, first, 0, .1, null, null).isPresent(),
                "A blocked remote must not pause the other crank");
        CrankServer.tick(new LevelTickEvent.Post(() -> true, level));
        test.assertTrue(CrankServer.progress(level, second.id()) == .5
                && previousLocal.equals(NovalisMechanismCollision.pieces(level, nearSecond)),
                "Remote occupied sweep changed local receiver poses during rollback");
        blocker.discard();
        double rollback = .5 - 1.0 / CrankControl.WIND_DOWN_TICKS;
        test.assertTrue(mechanism.tryApply(level, second, .5, rollback, null, null).isPresent(),
                "Rollback terrain/occupancy check remained blocked after the entity left");
        CrankServer.tick(new LevelTickEvent.Post(() -> true, level));
        test.assertTrue(CrankServer.progress(level, second.id()) < .5, "Cleared rollback did not resume: "
                + CrankServer.snapshot(level, second.id()).phase() + ", ticking=" + level.tickRateManager().runsNormally());

        var added = BlockPos.containing(obstruction);
        var authored = level.getBlockState(added);
        level.setBlockAndUpdate(added, Blocks.OBSIDIAN.defaultBlockState());
        test.assertTrue(mechanism.tryApply(level, second, .4, .6, null, null).isEmpty()
                && mechanism.tryApply(level, second, .6, .4, null, null).isEmpty(),
                "Changed voxel should block both sweep directions");
        level.setBlockAndUpdate(added, authored);
        checkOperators(test, level, mechanism);
        checkMovementAndRays(test, level, first, durable);
        // Stage reader seeds the exact durable states with no holder or chunk-local copy.
        durable.accept(first.id(), 1);
        durable.accept(second.id(), .5);
        level.setBlockAndUpdate(added, Blocks.OBSIDIAN.defaultBlockState());
        CrankServer.unload(new LevelEvent.Unload(level));
        test.succeed();
    }

    private static void checkMovementAndRays(GameTestHelper test, ServerLevel level, CrankPlacement first,
                                             CrankProgress durable) {
        var mover = player(level);
        boolean original = LevelTriangleMeshes.get(level).isPresent();
        Vec3 from = new Vec3(10.02005, original ? 66.8125 : 67, 39.03064);
        Vec3 toward = new Vec3(0, 0, -2.7);
        // An axis-aligned probe exercises the real movement hook; compare identical terrain at each accepted pose.
        mover.setPos(from);
        mover.move(MoverType.SELF, toward);
        double closed = mover.position().distanceTo(from);
        Vec3 returned = from.add(0, 0, -closed - .03);
        mover.setPos(returned);
        mover.move(MoverType.SELF, new Vec3(0, 0, -.05));
        test.assertTrue(mover.position().distanceToSqr(returned) < 1e-10,
                "A returning body could move deeper into a closed receiver");
        mover.move(MoverType.SELF, new Vec3(0, 0, .1));
        test.assertTrue(mover.getZ() > returned.z + .09, "Returning body could not step out without a teleport");
        var rayFrom = from.add(0, 1, 0);
        var rayTo = rayFrom.add(toward);
        test.assertTrue(NovalisMechanismCollision.blocksRay(level, rayFrom, rayTo), "Closed receiver ray missed");
        durable.accept(first.id(), 1);
        test.assertFalse(NovalisMechanismCollision.blocksRay(level, rayFrom, rayTo), "Open receiver blocked the same ray");
        mover.setPos(from);
        mover.move(MoverType.SELF, toward);
        test.assertTrue(mover.position().distanceTo(from) > closed + .1,
                "Accepted pose did not change real body motion: closed=" + closed + ", open=" + mover.position());
        System.out.printf("P146 body movement: closed %.6f, open %.6f%n", closed, mover.position().distanceTo(from));
    }

    private static void checkOperators(GameTestHelper test, ServerLevel level, CrankMechanism mechanism) {
        var actor = player(level);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.OMNIWRENCH.get()));
        for (var crank : NovalisCranks.PLACEMENTS) {
            var anchor = crank.anchor();
            load(level, new AABB(anchor, anchor).inflate(2, 1, 2));
            Vec3 previous = null;
            Vec3 first = null;
            int approaches = 0;
            for (int i = 0; i < 36; i++) {
                var radial = crank.radial(i * Math.TAU / 36).scale(crank.radius());
                Vec3 ring = anchor.add(radial);
                Vec3 from = previous == null ? ring.add(radial.scale(.01)).add(0, .55, 0) : previous;
                actor.setPos(from);
                var accepted = mechanism.tryApply(level, crank, 0, 0, actor,
                        new CrankMechanism.Motion(from, new Vec3(ring.x, from.y, ring.z)));
                test.assertTrue(accepted.isPresent(), "Unsupported operator path " + crank.id() + " at sample " + i);
                Vec3 feet = accepted.get();
                if (first == null) first = feet;
                test.assertTrue(feet.y > anchor.y + .075 && feet.y < anchor.y + .375,
                        "Resolved feet are outside strict placement threshold: " + crank.id() + " " + feet);
                actor.setPos(feet);
                actor.setOnGround(true);
                Vec3 toward = anchor.subtract(feet);
                actor.setYRot((float) Math.toDegrees(Math.atan2(-toward.x, toward.z)));
                if (CrankEngagement.canApproach(actor, crank)) approaches++;
                test.assertTrue(mechanism.tryApply(level, crank, 0, 0, actor,
                        new CrankMechanism.Motion(feet, feet)).isPresent(),
                        "Zero-motion stance lost at " + crank.id() + " sample " + i);
                previous = feet;
            }
            actor.setPos(previous);
            test.assertTrue(mechanism.tryApply(level, crank, 0, 0, actor,
                    new CrankMechanism.Motion(previous, new Vec3(first.x, previous.y, first.z))).isPresent(),
                    "Full orbit closure failed");
            test.assertTrue(approaches > 0, "No original approach within the normal gameplay threshold: " + crank.id());
            System.out.printf("P146 %s: 36 steps and stationary checks, start feet %.6f, %d legal approaches%n",
                    crank.id(), first.y, approaches);
        }
    }

    private static ServerPlayer player(ServerLevel level) {
        return new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "mechanism-fixture"),
                ClientInformation.createDefault());
    }

    private static void installOriginalIfSelected(ServerLevel level) throws Exception {
        String selection = System.getenv("RACMC_P146_ORIGINAL_ISO");
        if (selection == null) return;
        var config = level.getServer().getWorldPath(LevelResource.ROOT).resolve("unused-mechanism-media.properties");
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), config)) {
            manager.verifyTemporarily(Path.of(selection)).get(3, TimeUnit.MINUTES);
            try (var lease = manager.leaseCurrent()) {
                var baked = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);
                ((NovalisTerrainGenerator) level.getChunkSource().getGenerator()).enableOriginal(
                        new NovalisCollisionIdentity(NovalisCollisionIdentity.ORIGINAL, baked.geometrySha256()));
                LevelTriangleMeshes.register(level, baked.mesh());
            }
        }
    }

    private static AABB bounds(MechanismTrack track, double from, double to) {
        return track.sweep(from, to).stream().map(MechanismTrack.SweptPiece::bounds).reduce(AABB::minmax).orElseThrow();
    }

    private static void load(ServerLevel level, AABB area) {
        for (var chunk : NovalisTerrainSupport.requiredChunks(area)) {
            level.getChunk(chunk.x, chunk.z);
        }
    }

    private static void assertUnloaded(GameTestHelper test, ServerLevel level, AABB area) {
        test.assertTrue(NovalisTerrainSupport.requiredChunks(area).stream()
                .noneMatch(chunk -> level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null),
                "A remote chunk was loaded by validation or a pose query");
    }
}
