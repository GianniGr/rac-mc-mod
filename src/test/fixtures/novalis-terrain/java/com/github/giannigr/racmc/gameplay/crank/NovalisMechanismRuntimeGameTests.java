package com.github.giannigr.racmc.gameplay.crank;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionServerAccess;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlideFixture;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneFixture;
import com.mojang.authlib.GameProfile;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_novalis_mechanism_runtime")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisMechanismRuntimeGameTests {
    private NovalisMechanismRuntimeGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void conditionedGroupAndReconstruction(GameTestHelper test) throws Exception {
        var server = test.getLevel().getServer();
        ServerLevel level = server.getLevel(NovalisLevel.LEVEL);
        test.assertTrue(level != null, "Private Novalis fixture missing");
        boolean read = "read".equals(System.getProperty("racmc.novalisTerrainTestStage"));
        boolean duringStones = Boolean.getBoolean("racmc.novalisWaterworksDuring");
        boolean original = System.getenv("RACMC_P146_ORIGINAL_ISO") != null;
        int expectedVersion = original ? NovalisExteriorProfile.CAVE_WALL.version() : 0;
        test.assertTrue(NovalisCollisionWorld.identity(server).profile() == expectedVersion,
                "The production startup path did not select the expected Novalis profile");
        if (original) WaterworksStoneFixture.verifyUnloaded(test, level);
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
            if (original) WaterworksStoneFixture.reopen(test, level, duringStones);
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
        if (LevelTriangleMeshes.get(level).isPresent()) checkVirtualWater(test, level);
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
        Vec3 approach = checkOperators(test, level, mechanism);
        checkMovementAndRays(test, level, first, durable);
        durable.accept(first.id(), 0);
        CrankServer.unload(new LevelEvent.Unload(level));
        checkInteraction(test, level, first, approach, () -> {
            // Stage reader seeds the exact durable states with no holder or chunk-local copy.
            durable.accept(first.id(), 1);
            durable.accept(second.id(), .5);
            level.setBlockAndUpdate(added, Blocks.OBSIDIAN.defaultBlockState());
            CrankServer.unload(new LevelEvent.Unload(level));
            if (original) {
                WaterworksStoneFixture.verify(test, level, duringStones);
                WaterworksSlideFixture.verify(test, level);
            }
            test.succeed();
        });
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

    private static Vec3 checkOperators(GameTestHelper test, ServerLevel level, CrankMechanism mechanism) {
        var actor = player(level);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.OMNIWRENCH.get()));
        Vec3 approach = null;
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
                if (CrankEngagement.canApproach(actor, crank)) {
                    if (approach == null) approach = feet;
                    approaches++;
                }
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
        return approach;
    }

    private static void checkInteraction(GameTestHelper test, ServerLevel level, CrankPlacement crank,
                                         Vec3 approach, Runnable done) {
        var actor = player(level);
        actor.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                actor, CommonListenerCookie.createInitial(actor.getGameProfile(), false));
        actor.getInventory().setItem(0, RacMcItems.OMNIWRENCH.get().getDefaultInstance());
        actor.getInventory().setItem(1, RacMcItems.OMNIWRENCH.get().getDefaultInstance());
        actor.setGameMode(GameType.CREATIVE);
        actor.setPos(approach);
        level.addNewPlayer(actor);
        var snapshot = CrankServer.snapshot(level, crank.id());
        var sequence = new java.util.concurrent.atomic.AtomicLong();
        java.util.function.Consumer<CrankRequest.Action> edge = action -> CrankServer.request(actor,
                CrankRequest.from(CrankServer.snapshot(level, crank.id()), sequence.incrementAndGet(), action, 0, 0, 0));
        Runnable approachCrank = () -> {
            actor.setPos(approach);
            actor.setOnGround(true);
            Vec3 toward = crank.anchor().subtract(approach);
            actor.setYRot((float) Math.toDegrees(Math.atan2(-toward.x, toward.z)));
        };
        test.runAfterDelay(12, () -> {
            approachCrank.run();
            actor.getAbilities().flying = true;
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(!CrankServer.ownsTravel(actor), "Flying Creative player latched");
            actor.getAbilities().flying = false;
        });
        test.runAfterDelay(13, () -> {
            approachCrank.run();
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(CrankServer.ownsTravel(actor), "Grounded Creative player did not latch");
            var mine = BlockPos.containing(approach.add(0, 2, 0));
            var previous = level.getBlockState(mine);
            level.setBlockAndUpdate(mine, Blocks.STONE.defaultBlockState());
            actor.gameMode.handleBlockBreakAction(mine, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                    Direction.DOWN, level.getMaxBuildHeight(), 0);
            test.assertTrue(level.getBlockState(mine).is(Blocks.STONE), "Creative branch mined during the latch");
            level.setBlockAndUpdate(mine, previous);
        });
        for (int tick = 14; tick <= 36; tick++) {
            test.runAfterDelay(tick, () -> {
                var frame = CrankServer.snapshot(level, crank.id());
                Vec3 direction = crank.tangent(frame.orbitAngle());
                CrankServer.request(actor, CrankRequest.from(frame, sequence.incrementAndGet(),
                        CrankRequest.Action.MOVE, (float) direction.x, (float) direction.z, 0));
            });
        }
        test.runAfterDelay(37, () -> {
            var turning = CrankServer.snapshot(level, crank.id());
            test.assertTrue(turning.progress() > snapshot.progress() && turning.phase().operating(),
                    "Creative movement did not wind the real receiver");
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(!CrankServer.ownsTravel(actor), "Creative Attack did not release");
        });
        test.runAfterDelay(60, () -> {
            actor.setGameMode(GameType.SURVIVAL);
            approachCrank.run();
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(CrankServer.ownsTravel(actor), "Survival player did not latch");
            edge.accept(CrankRequest.Action.SNEAK);
            test.assertTrue(!CrankServer.ownsTravel(actor), "Survival Sneak did not release");
        });
        var raw = new ServerboundMovePlayerPacket.Pos(approach.x, approach.y, approach.z, true);
        test.runAfterDelay(72, () -> {
            approachCrank.run();
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(CrankServer.ownsTravel(actor), "Survival relatch failed");
            actor.setGameMode(GameType.CREATIVE);
            test.assertTrue(CrankServer.authoritativePacket(actor, raw) == raw && !CrankServer.ownsTravel(actor),
                    "Gamemode change left the server in control");
        });
        test.runAfterDelay(84, () -> {
            approachCrank.run();
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(CrankServer.ownsTravel(actor), "Creative relatch failed");
            actor.getInventory().selected = 1;
            test.assertTrue(CrankServer.authoritativePacket(actor, raw) == raw && !CrankServer.ownsTravel(actor),
                    "Switching to an identical wrench left the server in control");
        });
        test.runAfterDelay(96, () -> {
            approachCrank.run();
            edge.accept(CrankRequest.Action.PRESS);
            test.assertTrue(CrankServer.ownsTravel(actor), "Creative relatch after slot switch failed");
            actor.getAbilities().flying = true;
            test.assertTrue(CrankServer.authoritativePacket(actor, raw) == raw && !CrankServer.ownsTravel(actor),
                    "Starting Creative flight left the server in control");
            actor.discard();
            done.run();
        });
    }

    private static ServerPlayer player(ServerLevel level) {
        return new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "mechanism-fixture"),
                ClientInformation.createDefault());
    }

    private static void checkVirtualWater(GameTestHelper test, ServerLevel level) {
        var swimmer = player(level);
        for (var feet : java.util.List.of(new Vec3(-6.775, 62, 33.870), new Vec3(8, 45.75, -29),
                new Vec3(-65.148, 45.75, -74.475))) {
            swimmer.setPos(feet);
            load(level, swimmer.getBoundingBox().inflate(2));
            test.assertTrue(level.getFluidState(swimmer.blockPosition()).isEmpty(), "Generated a water block");
            swimmer.baseTick();
            test.assertTrue(swimmer.isInWater() && swimmer.isEyeInFluid(FluidTags.WATER),
                    "Real body and eye water state absent at " + feet);
            Vec3 across = new Vec3(.06, 0, .04);
            for (int step = 0; step < 5; step++) {
                Vec3 target = swimmer.position().add(across);
                swimmer.move(MoverType.SELF, across);
                swimmer.baseTick();
                test.assertTrue(swimmer.position().distanceToSqr(target) < 1e-8 && swimmer.isInWater(),
                        "Short swim hit a solid or dry seam at " + target);
            }
            swimmer.setPos(feet.add(0, 5, 0));
            swimmer.baseTick();
            test.assertTrue(!swimmer.isInWater() && !swimmer.isEyeInFluid(FluidTags.WATER),
                    "Water persisted above the surface at " + feet);
        }
        load(level, new AABB(-4, 63, -4, 4, 68, 4));
        long blocks = BlockPos.betweenClosedStream(new BlockPos(-4, 63, -4), new BlockPos(4, 68, 4))
                .filter(pos -> !level.getBlockState(pos).isAir()).count();
        test.assertTrue(blocks == 10, "Expected six teleporter pieces and four travel markers, found " + blocks);
        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, swimmer, new AABB(.2, 65, .2, .8, 66.8, .8)),
                "Marker-only arrival lost dry support");
    }

    /** GameTestServer bypasses Minecraft's integrated/dedicated launch entry points. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void preparePrivateLaunch(ServerAboutToStartEvent event) throws Exception {
        var server = event.getServer();
        if (!(server instanceof GameTestServer) || !Boolean.getBoolean("racmc.novalisMechanismRuntime")) return;
        var storage = ((NovalisCollisionServerAccess) server).racmc$novalisStorage();
        boolean fresh = !"read".equals(System.getProperty("racmc.novalisTerrainTestStage"));
        String selection = System.getenv("RACMC_P146_ORIGINAL_ISO");
        if (selection == null) {
            NovalisCollisionWorld.integratedLaunch(storage, fresh, () -> null);
            return;
        }
        var config = server.getWorldPath(LevelResource.ROOT).resolve("unused-mechanism-media.properties");
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), config)) {
            manager.verifyTemporarily(Path.of(selection)).get(3, TimeUnit.MINUTES);
            NovalisCollisionWorld.integratedLaunch(storage, fresh, manager::leaseCurrent);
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
