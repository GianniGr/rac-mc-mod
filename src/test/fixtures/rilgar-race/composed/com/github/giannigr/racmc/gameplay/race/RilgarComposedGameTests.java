package com.github.giannigr.racmc.gameplay.race;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.gameplay.hoverboard.RaceFixtureInput;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCity;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.host.RilgarRaceHost;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder("p119race")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarComposedGameTests {
    private static final TicketType<UUID> TEST_TICKING =
            TicketType.create("p119_fixture_rider_ticking", Comparator.<UUID>naturalOrder(), 5);
    private static RaceServer observedRace;

    @SubscribeEvent
    public static void tickObservedRace(ServerTickEvent.Post event) {
        if (observedRace != null) observedRace.tick();
    }

    @GameTest(template = "empty", batch = "p155WaterfrontCreative", timeoutTicks = 220)
    public static void operatorWaterfrontRoundTripCreative(GameTestHelper test) {
        waterfrontRoundTrip(test, GameType.CREATIVE);
    }

    @GameTest(template = "empty", batch = "p155WaterfrontSurvival", timeoutTicks = 220)
    public static void operatorWaterfrontRoundTripSurvival(GameTestHelper test) {
        waterfrontRoundTrip(test, GameType.SURVIVAL);
    }

    private static void waterfrontRoundTrip(GameTestHelper test, GameType mode) {
        var source = test.getLevel();
        var destination = source.getServer().getLevel(RilgarRaceCourse.LEVEL);
        var client = NativeClient.login(source, "P155Waterfront");
        var player = client.player;
        var profile = player.getGameProfile();
        var start = test.absolutePos(new BlockPos(5, 2, 5));
        source.setBlockAndUpdate(start.below(), Blocks.STONE.defaultBlockState());
        var origin = Vec3.atBottomCenterOf(start);
        player.setGameMode(mode);
        player.moveTo(origin.x, origin.y, origin.z, 18, 12);
        player.setOnGround(true);
        player.connection.resetPosition();
        test.assertTrue(command(player, "enter") == 0, "ordinary player used operator waterfront travel");
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(profile, 2, false));
        test.assertTrue(command(player, "enter") == 1 && player.serverLevel() == source,
                "plain enter did not queue waterfront travel");
        loadFooting(destination, RilgarCity.LANDING);
        test.onEachTick(() -> client.sink.acknowledge(player));
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(player.serverLevel() == destination, "waiting for waterfront"))
                .thenExecute(() -> {
                    test.assertTrue(player.position().distanceToSqr(RilgarCity.LANDING) < 1e-8
                                    && Math.abs(Mth.wrapDegrees(player.getYRot() - RilgarCity.LANDING_YAW)) < .001
                                    && !player.isPassenger() && client.sink.frame == null,
                            "plain enter did not land at the ship approach without starting a race: " + player.position());
                    player.setOnGround(true);
                    test.assertTrue(command(player, "enter") == 0 && command(player, "leave") == 1,
                            "waterfront allowed a nested enter or did not queue the return");
                })
                .thenWaitUntil(() -> test.assertTrue(player.serverLevel() == source, "waiting for exact Overworld return"))
                .thenExecute(() -> {
                    test.assertTrue(player.position().distanceToSqr(origin) < 1e-8
                                    && player.getYRot() == 18 && player.getXRot() == 12,
                            "Overworld berth position or orientation changed");
                    System.out.printf("P155 WATERFRONT COMMAND ROUND TRIP: %s%n", mode);
                    player.server.getPlayerList().deop(profile);
                    client.remove();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 250)
    public static void liveCommandsTravelMountReleaseAndRetry(GameTestHelper test) {
        var source = test.getLevel();
        var course = new RilgarRaceInstallation();
        ServerLevel destination = source.getServer().getLevel(course.level());
        test.assertTrue(destination != null, "production Rilgar dimension missing");
        BlockPos at = test.absolutePos(new BlockPos(5, 2, 5));
        source.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
        Vec3 origin = Vec3.atBottomCenterOf(at);
        var profile = new GameProfile(UUID.randomUUID(), "P119Native");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(source.getServer(), source, profile, cookie.clientInformation());
        var connection = new Sink();
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        player.server.getPlayerList().placeNewPlayer(connection, player, cookie);
        connection.acknowledge(player);
        player.moveTo(origin.x, origin.y, origin.z, 18, 12);
        player.setOnGround(true);
        player.connection.resetPosition();
        var targetBody = player.getDimensions(Pose.STANDING).makeBoundingBox(course.entry().feet());
        var required = NovalisTerrainSupport.requiredChunks(targetBody);
        test.assertTrue(required.stream().noneMatch(chunk -> destination.getChunkSource().getChunkNow(chunk.x, chunk.z) != null),
                "fixture should start with unloaded Rilgar");
        test.assertTrue(command(player, "enter course") == 0, "ordinary player admitted to operator test travel");
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(profile, 2, false));
        test.assertTrue(command(player, "enter course") == 1, "operator request not accepted: " + connection.feedback);
        test.assertTrue(player.serverLevel() == source, "command performed a synchronous transfer");
        // Fixture stages the exact requested chunks so the GameTestServer's turbo tick loop cannot
        // run down the real transfer deadline ahead of asynchronous generation.
        for (var chunk : required) destination.getChunk(chunk.x, chunk.z);
        var exitBody = player.getDimensions(Pose.STANDING).makeBoundingBox(course.exit().feet());
        for (var chunk : NovalisTerrainSupport.requiredChunks(exitBody)) destination.getChunk(chunk.x, chunk.z);
        final long[] sequence = {0};

        test.startSequence().thenWaitUntil(() -> test.assertTrue(player.serverLevel() == destination,
                "async transfer did not commit"))
                 .thenExecute(() -> {
                     connection.acknowledge(player);
                     course.grid().forEach(pose -> loadFooting(destination, pose.feet()));
                     player.setOnGround(true);
                     test.assertTrue(command(player, "start") == 1 && player.getVehicle() instanceof Rac1Hoverboard,
                             "real command did not mount a real event board: " + connection.feedback);
                    test.assertTrue(connection.frame != null && connection.frame.phase() == RaceView.Phase.COUNTDOWN
                             && connection.frame.field() == 5,
                            "owner did not receive staged native race and four rivals");
                    var board = (Rac1Hoverboard) player.getVehicle();
                    test.assertFalse(RaceFixtureInput.send(player, board.inputEpoch(), 1, true, false,
                            false, false, false, false), "early movement accepted");
                    test.assertTrue(board.position().equals(course.start().feet()), "countdown lost grid pose");
                })
                .thenWaitUntil(() -> test.assertTrue(player.getVehicle() instanceof Rac1Hoverboard board && board.isReleased(),
                        "countdown failed to release native board"))
                .thenExecute(() -> {
                    var board = (Rac1Hoverboard) player.getVehicle();
                    test.assertTrue(connection.frame.phase() == RaceView.Phase.RACING, "GO not sent");
                    test.assertTrue(RaceFixtureInput.send(player, board.inputEpoch(), ++sequence[0], false, false,
                            false, false, false, false), "native controlled motion denied");
                })
                .thenWaitUntil(() -> {
                    var board = (Rac1Hoverboard) player.getVehicle();
                    test.assertTrue(board.position().distanceToSqr(course.start().feet()) > .01
                            && connection.frame.milliseconds() >= 150, "waiting for native entity motion");
                })
                .thenExecute(() -> {
                    var board = (Rac1Hoverboard) player.getVehicle();
                    boolean moved = board.position().distanceToSqr(course.start().feet()) > .01
                            && connection.frame.milliseconds() >= 150 && connection.frame.lap() == 1;
                    String diagnostics = "ticks=" + board.tickCount + ", inputs=" + sequence[0]
                            + ", board=" + board.position() + ", phase=" + connection.frame.phase()
                            + ", ms=" + connection.frame.milliseconds();
                    test.assertTrue(command(player, "cancel") == 1 && board.isRemoved() && !player.isPassenger(),
                            "cancel did not retire the race-owned board");
                    sequence[0] = 0;
                    test.assertTrue(moved, "native sweep callback did not run with the race clock: " + diagnostics);
                    player.setOnGround(true);
                    test.assertTrue(command(player, "retry") == 1 && player.getVehicle() instanceof Rac1Hoverboard fresh
                            && fresh != board && !fresh.isReleased() && connection.frame.milliseconds() == 0,
                            "retry did not create an isolated attempt");
                    test.assertTrue(command(player, "cancel") == 1, "retry could not retire");
                    player.setOnGround(true);
                    source.setBlockAndUpdate(at, Blocks.GLASS.defaultBlockState());
                    test.assertTrue(command(player, "leave") == 1, "return was not scheduled");
                })
                 .thenWaitUntil(() -> test.assertTrue(connection.feedbackKey.equals("command.racmc.rilgar.travel.blocked"),
                         "waiting for the blocked return decision"))
                .thenExecute(() -> {
                    test.assertTrue(player.serverLevel() == destination, "blocked return moved the player");
                    source.removeBlock(at, false);
                    player.setOnGround(true);
                    test.assertTrue(command(player, "leave") == 1, "blocked return discarded the saved berth");
                })
                .thenWaitUntil(() -> test.assertTrue(player.serverLevel() == source, "retry did not return"))
                .thenExecute(() -> {
                    test.assertTrue(player.position().distanceToSqr(origin) < 1e-8, "return pose changed");
                    player.server.getPlayerList().deop(profile);
                    player.server.getPlayerList().remove(player);
                    player.remove(Entity.RemovalReason.DISCARDED);
                })
                .thenSucceed();
        test.onEachTick(() -> {
            connection.acknowledge(player);
            if (player.serverLevel() == destination) tickRiderChunk(player);
            if (sequence[0] > 0 && player.getVehicle() instanceof Rac1Hoverboard board && board.isReleased()) {
                test.assertTrue(RaceFixtureInput.send(player, board.inputEpoch(), ++sequence[0], true, false,
                        false, false, false, false), "follow-up control rejected");
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 30)
    public static void completeVerifiedGateOrderForPlayerAndAllRilgarRivals(GameTestHelper test) {
        var course = new RilgarRaceInstallation();
        var route = course.route();
        var attempt = new RaceAttempt(course, course.rivals());
        var rider = new RaceAttempt.Rider(route);
        Vec3 position = course.start().feet();
        int tick = 0;
        var targets = new ArrayList<Vec3>();
        targets.add(route.gates().getLast().center());
        var circuit = RilgarRaceCourse.rankLegs();
        for (int lap = 0; lap < 3; lap++) {
            for (List<Vec3> leg : circuit) targets.addAll(leg.subList(1, leg.size()));
        }
        targets.add(circuit.getFirst().get(1));
        for (var target : targets) {
            int steps = (int) Math.ceil(position.distanceTo(target) / .7);
            Vec3 from = position;
            for (int i = 1; i <= steps; i++) {
                var to = from.lerp(target, i / (double) steps);
                Vec3 delta = to.subtract(position);
                float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
                tick++;
                attempt.advance(List.of(rider));
                var effect = attempt.apply(rider, new RaceBoard.Sample(tick, 1, yaw, to,
                        List.of(new RaceMotion(position, to, 0, 1)), true, false));
                test.assertFalse(effect.recover(), "verified route replay left native race bounds at " + to);
                position = to;
                if (rider.progress().finished()) break;
            }
            if (rider.progress().finished()) break;
        }
        test.assertTrue(rider.progress().completedLaps() == 3 && rider.progress().finished(),
                "course gate order rejected complete path; laps " + rider.progress().completedLaps()
                        + ", next gate " + rider.progress().nextGate() + ", warning " + rider.notice());
        for (int i = 0; i < 2500 && attempt.rivals().stream().anyMatch(rival -> !rival.progress().finished()); i++) {
            attempt.advance(List.of(rider));
        }
        for (RaceRival rival : attempt.rivals()) {
            test.assertTrue(rival.progress().finished(), "Rival " + rival.number() + " failed the same course gates; next "
                    + rival.progress().nextGate() + ", laps " + rival.progress().completedLaps());
        }
        int place = attempt.place(rider.progress(), List.of(rider));
        test.assertTrue(place >= 1 && place <= 5, "invalid completed field order");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "p119nativeRide", timeoutTicks = 9000)
    public static void ridesThreeLapsUsingOnlyNativeInput(GameTestHelper test) {
        var source = test.getLevel();
        var course = new RilgarRaceInstallation();
        ServerLevel destination = source.getServer().getLevel(course.level());
        var profile = new GameProfile(UUID.randomUUID(), "P119FullRide");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(source.getServer(), source, profile, cookie.clientInformation());
        var connection = new Sink();
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        player.server.getPlayerList().placeNewPlayer(connection, player, cookie);
        connection.acknowledge(player);
        var entry = course.entry();
        loadFooting(destination, entry.feet());
        course.grid().forEach(pose -> loadFooting(destination, pose.feet()));
        test.assertTrue(player.changeDimension(new DimensionTransition(destination, entry.feet(), Vec3.ZERO,
                entry.yaw(), 0, entity -> {})) == player, "could not stage the isolated full-lap rider");
        connection.acknowledge(player);
        player.setOnGround(true);
        var legs = RilgarRaceCourse.rankLegs();
        var gridChunk = new ChunkPos(BlockPos.containing(course.start().feet()));
        var heldChunks = stageNativeDrive(destination, legs, gridChunk);
        test.startSequence().thenWaitUntil(() -> {
            connection.acknowledge(player);
            var chunk = destination.getChunkSource().getChunkNow(gridChunk.x, gridChunk.z);
            test.assertTrue(chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.ENTITY_TICKING)
                    && destination.areEntitiesLoaded(gridChunk.toLong())
                    && destination.isPositionEntityTicking(BlockPos.containing(course.start().feet())),
                    "waiting for the native grid to tick entities");
        }).thenExecute(() -> startFullRide(test, player, connection, course, new Drive(legs), heldChunks));
    }

    private static Set<ChunkPos> stageNativeDrive(ServerLevel level, List<List<Vec3>> legs, ChunkPos grid) {
        var needed = new LinkedHashSet<ChunkPos>();
        for (int x = grid.x - 1; x <= grid.x + 1; x++) {
            for (int z = grid.z - 1; z <= grid.z + 1; z++) needed.add(new ChunkPos(x, z));
        }
        for (var leg : legs) {
            for (int i = 1; i < leg.size(); i++) {
                var from = leg.get(i - 1);
                var to = leg.get(i);
                int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) / 4));
                for (int step = 0; step <= steps; step++) {
                    var point = from.lerp(to, step / (double) steps);
                    needed.addAll(NovalisTerrainSupport.requiredChunks(
                            new AABB(point.add(-3, 0, -3), point.add(3, 2, 3))));
                }
            }
        }
        needed.removeIf(chunk -> !level.setChunkForced(chunk.x, chunk.z, true));
        return needed;
    }

    @GameTestHolder("p151race")
    @PrefixGameTestTemplate(false)
    public static final class HostedRampTests {
        @GameTest(template = "empty", batch = "p151creative", timeoutTicks = 4500)
        public static void hostedCreativeRampRide(GameTestHelper test) {
            hostedRampRide(test, GameType.CREATIVE);
        }

        @GameTest(template = "empty", batch = "p151survival", timeoutTicks = 4500)
        public static void hostedSurvivalRampRide(GameTestHelper test) {
            hostedRampRide(test, GameType.SURVIVAL);
        }
    }

    private static void hostedRampRide(GameTestHelper test, GameType mode) {
        var client = NativeClient.login(test.getLevel(), "P151" + mode.getName());
        var player = client.player;
        var course = new RilgarRaceInstallation();
        var level = player.server.getLevel(course.level());
        player.setGameMode(mode);
        client.transfer(level, RilgarCourseTransform.sourceToWorld(294.51, 222.5, 100), 180);
        var gridChunk = new ChunkPos(BlockPos.containing(course.start().feet()));
        var legs = new ArrayList<>(RilgarRaceCourse.rankLegs());
        var interiorApproach = new ArrayList<>(legs.get(5));
        interiorApproach.removeLast();
        interiorApproach.add(RilgarCourseTransform.sourceToWorld(225.9, 431.65, 73.43));
        interiorApproach.add(RilgarCourseTransform.sourceToWorld(233.2, 433.35, 67.55));
        legs.set(5, interiorApproach);
        var heldChunks = stageNativeDrive(level, legs, gridChunk);
        var drive = new Drive(legs, true);
        Runnable cleanup = () -> {
            RilgarRaceEvents.race(player.server).departed(player);
            client.remove();
            heldChunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        };
        test.startSequence().thenWaitUntil(() -> {
            tickRiderChunk(player);
            client.sink.acknowledge(player);
            var host = RilgarRaceHost.find(level);
            test.assertTrue(host.isPresent() && host.get().canInteract(player)
                    && level.isPositionEntityTicking(BlockPos.containing(course.start().feet())),
                    "waiting for native host and race grid");
        }).thenExecute(() -> {
            test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, player, player.getBoundingBox()),
                    "fixture approach must stand on native plaza support");
            test.assertTrue(player.gameMode.getGameModeForPlayer() == mode && !player.getAbilities().flying,
                    "fixture rider must be in the requested game mode on the ground");
            player.setOnGround(true);
            var result = RilgarRaceLobby.open(player, RilgarRaceHost.find(level).orElseThrow(), RilgarRaceLobby.Mode.SOLO);
            test.assertTrue(result.status() == RilgarRaceLobby.Status.STARTED, "hosted race: " + result.status());
            test.onEachTick(() -> {
                client.sink.acknowledge(player);
                var frame = client.sink.frame;
                if (frame != null && frame.phase() == RaceView.Phase.RESULT) {
                    var ledger = Rac1BoltLedger.get(level);
                    int prize = Rac1BoltLedger.racePrize(frame.place());
                    test.assertTrue(frame.hostOrigin() && frame.lap() == 3 && frame.field() == 5 && frame.milliseconds() > 0
                            && !player.isPassenger() && frame.bolts() == prize
                            && ledger.balance(player.getUUID()) == prize
                            && ledger.revision(player.getUUID()) == (prize == 0 ? 0 : 1), "hosted finish or payout changed");
                    test.assertTrue(drive.highInteriorCrossings == 3 && drive.boostedInteriorCrossings > 0,
                            "expected three real high interior jumps and at least one boosted jump");
                    System.out.printf("P151 HOSTED %s: place=%d/%d, ms=%d, controls=%d, rebases=%d, jumps=%d (boosted=%d)%n",
                            mode, frame.place(), frame.field(), frame.milliseconds(), drive.controls, drive.rebases,
                            drive.highInteriorCrossings, drive.boostedInteriorCrossings);
                    cleanup.run();
                    test.succeed();
                    return;
                }
                test.assertTrue(player.getVehicle() instanceof Rac1Hoverboard, "hosted event lost board: " + frame);
                tickRiderChunk(player);
                var board = (Rac1Hoverboard) player.getVehicle();
                if (frame.warning() != RaceView.Warning.NONE || frame.phase() == RaceView.Phase.RECOVERING) {
                    var message = "forward native line received " + frame + " at " + board.position()
                            + " aiming for " + drive.targets.get(drive.target);
                    cleanup.run();
                    test.fail(message);
                    return;
                }
                if (board.isReleased()) {
                    drive.tick(test, player, board, frame);
                    test.assertTrue(drive.rebases == 0, "forward native line rebased at " + board.position());
                }
            });
        });
    }

    private static void startFullRide(GameTestHelper test, ServerPlayer player, Sink connection,
                                      RilgarRaceInstallation course, Drive drive, Set<ChunkPos> heldChunks) {
        var destination = player.serverLevel();
        player.setOnGround(true);
        observedRace = new RaceServer(List.of(course), (rider, start, listener) ->
                RilgarRaceInstallation.spawn(rider, start, (board, actor, sample) -> {
                    drive.resolved = sample;
                    listener.moved(board, actor, sample);
                 }), (rider, view) -> connection.frame = view, new RaceAudience(RaceNetwork::sendPublic));
        var admission = observedRace.start(player);
        test.assertTrue(admission == RaceServer.Start.STARTED, "full native race start not accepted: " + admission);
        test.onEachTick(() -> {
            connection.acknowledge(player);
            if (connection.frame != null && connection.frame.phase() == RaceView.Phase.RESULT) {
                test.assertTrue(connection.frame.lap() == 3 && connection.frame.field() == 5
                        && connection.frame.milliseconds() > 0 && !player.isPassenger(),
                        "native finish did not contain three laps and the retail field");
                var ledger = Rac1BoltLedger.get(destination);
                int expected = Rac1BoltLedger.racePrize(connection.frame.place());
                test.assertTrue(ledger.balance(player.getUUID()) == expected && connection.frame.bolts() == expected
                        && ledger.revision(player.getUUID()) == (expected == 0 ? 0 : 1),
                        "native finish awarded the wrong wallet value");
                System.out.printf("P119 NATIVE FULL RIDE: place=%d/%d, ms=%d, controls=%d, rebases=%d%n",
                        connection.frame.place(), connection.frame.field(), connection.frame.milliseconds(),
                        drive.controls, drive.rebases);
                player.server.getPlayerList().remove(player);
                player.remove(Entity.RemovalReason.DISCARDED);
                observedRace.close();
                observedRace = null;
                heldChunks.forEach(chunk -> destination.setChunkForced(chunk.x, chunk.z, false));
                test.succeed();
                return;
            }
            test.assertTrue(player.getVehicle() instanceof Rac1Hoverboard, "native event lost the board at " + drive.target);
            tickRiderChunk(player);
            var board = (Rac1Hoverboard) player.getVehicle();
            if (board.isReleased()) drive.tick(test, player, board, connection.frame);
        });
    }

    @GameTest(template = "empty", batch = "p117friends", timeoutTicks = 450)
    public static void sharedFriendsNativeFallAndScopedObserver(GameTestHelper test) {
        var source = test.getLevel();
        var course = new RilgarRaceInstallation();
        var level = source.getServer().getLevel(course.level());
        var first = NativeClient.login(source, "FriendsOwner");
        var second = NativeClient.login(source, "FriendsRider");
        var observer = NativeClient.login(source, "RaceObserver");
        observer.player.setNoGravity(true);
        var host = new RilgarRaceLobby.Host() {
            private final UUID id = UUID.randomUUID();

            @Override public UUID id() { return id; }
            @Override public boolean canInteract(ServerPlayer player) {
                return player.serverLevel() == level && player.distanceToSqr(course.entry().feet()) < 36;
            }
            @Override public Optional<RilgarRaceLobby.ReturnSpot> returnSpot(ServerPlayer player) {
                return Optional.of(new RilgarRaceLobby.ReturnSpot(course.entry().feet(), course.entry().yaw()));
            }
        };
        var heldGrid = new LinkedHashSet<ChunkPos>();
        for (var pose : course.grid()) {
            var feet = pose.feet();
            for (var chunk : NovalisTerrainSupport.requiredChunks(
                    new AABB(feet.add(-.45, 0, -.45), feet.add(.45, 2, .45)))) {
                if (level.setChunkForced(chunk.x, chunk.z, true)) heldGrid.add(chunk);
            }
        }
        first.transfer(level, course.entry().feet(), course.entry().yaw());
        second.transfer(level, course.exit().feet(), course.exit().yaw());
        test.assertTrue(RilgarRaceLobby.available(first.player, host), "production backend not installed");
        var opened = RilgarRaceLobby.open(first.player, host, RilgarRaceLobby.Mode.FRIENDS);
        test.assertTrue(opened.status() == RilgarRaceLobby.Status.OPEN && opened.view().capacity() == 5
                && opened.view().confirmed().equals(List.of(first.player.getUUID())), "Friends owner was not confirmed");
        var id = opened.view().id();
        test.assertTrue(RilgarRaceLobby.start(first.player, host, id).status() == RilgarRaceLobby.Status.NOT_ENOUGH_RIDERS,
                "owner could start without invitee consent");
        test.assertTrue(RilgarRaceLobby.inspect(second.player, host).view().confirmed().size() == 1
                && command(second.player, "lobby join " + UUID.randomUUID()) == 0
                && command(second.player, "lobby join " + id) == 1, "private consent failed or admitted a stale ID");
        test.assertTrue(RilgarRaceLobby.start(second.player, host, id).status() == RilgarRaceLobby.Status.NOT_OWNER,
                "invitee could start");
        var result = RilgarRaceLobby.start(first.player, host, id);
        test.assertTrue(result.status() == RilgarRaceLobby.Status.STARTED, "native Friends admission: " + result.status());
        test.assertTrue(first.player.getVehicle() instanceof Rac1Hoverboard
                && second.player.getVehicle() instanceof Rac1Hoverboard, "lobby did not allocate two native mounts");
        var board = (Rac1Hoverboard) first.player.getVehicle();
        var otherBoard = (Rac1Hoverboard) second.player.getVehicle();
        test.assertTrue(board.position().equals(course.grid().get(0).feet())
                && otherBoard.position().equals(course.grid().get(1).feet()), "distinct authored positions not used");
        test.assertTrue(first.sink.frame.raceId().equals(id) && second.sink.frame.raceId().equals(id)
                && first.sink.frame.countdown() == 3 && second.sink.frame.countdown() == 3
                && first.sink.frame.field() == 5 && second.sink.frame.field() == 5, "Friends did not share the countdown");
        var near = course.entry().feet().add(0, 3, 0);
        var far = near.add(130, 0, 0);
        var probe = new FriendsFall(test, course, first, second, board, otherBoard);
        var soloObserver = new NativeClient[1];
        test.onEachTick(() -> {
            first.sink.acknowledge(first.player);
            second.sink.acknowledge(second.player);
            observer.tickTracking();
            if (soloObserver[0] != null) soloObserver[0].tickTracking();
            tickRiderChunk(first.player);
            tickRiderChunk(second.player);
            probe.tick();
        });
        test.startSequence()
                .thenExecute(() -> observer.transfer(level, near, 0))
                .thenWaitUntil(() -> assertScene(test, observer, id, 3, 2))
                .thenExecute(() -> observer.transfer(level, far, 0))
                .thenWaitUntil(() -> test.assertTrue(observer.sink.scene.racers().isEmpty(),
                        "same-dimension untrack did not clear the scene"))
                .thenExecute(() -> observer.transfer(level, near, 0))
                .thenWaitUntil(() -> {
                    var scene = observer.sink.scene;
                    test.assertTrue(scene != null && scene.raceId().equals(id)
                            && scene.racers().stream().anyMatch(racer -> racer.boardId() == otherBoard.getId())
                            && observer.sink.frame == null, "near observer did not reacquire the still-local Friends rider: " + scene);
                })
                .thenExecute(() -> {
                    System.out.println("P127 NATIVE FRIENDS OBSERVER: initial field and untrack/retrack passed");
                    observer.transfer(source, observer.origin, 0);
                    test.assertTrue(observer.player.serverLevel() == source, "observer did not leave the race dimension");
                    probe.crossDimensionCount = observer.sink.scenes;
                })
                .thenWaitUntil(() -> test.assertTrue(probe.rebased && probe.continued(), "waiting for post-rebase native motion"))
                .thenExecute(() -> {
                    test.assertTrue(observer.sink.scenes == probe.crossDimensionCount && observer.sink.frame == null,
                            "race pose or private HUD leaked to another dimension");
                    first.player.kill();
                })
                .thenWaitUntil(() -> test.assertTrue(first.sink.frame.phase() == RaceView.Phase.CLOSED && board.isRemoved()
                        && otherBoard.isReleased() && !otherBoard.isRemoved()
                        && second.sink.frame.phase() == RaceView.Phase.RACING
                        && second.sink.frame.milliseconds() > probe.rebaseClock + 100, "death stopped the other racer"))
                .thenExecute(() -> {
                    var wallet = Rac1BoltLedger.get(level);
                    test.assertTrue(wallet.balance(first.player.getUUID()) == 0
                            && wallet.balance(second.player.getUUID()) == 0, "fall or death issued a prize");
                    test.assertTrue(command(second.player, "cancel") == 1, "remaining racer could not abandon");
                    second.transfer(level, course.entry().feet(), course.entry().yaw());
                    var solo = RilgarRaceLobby.open(second.player, host, RilgarRaceLobby.Mode.SOLO);
                    test.assertTrue(solo.status() == RilgarRaceLobby.Status.STARTED
                            && !second.sink.frame.raceId().equals(id) && second.sink.frame.countdown() == 3,
                            "Solo retry inherited Friends state: " + solo.status());
                    soloObserver[0] = NativeClient.login(source, "SoloObserver");
                    soloObserver[0].player.setNoGravity(true);
                    soloObserver[0].transfer(level, near, 0);
                    test.assertTrue(soloObserver[0].player.serverLevel() == level,
                            "new Solo observer did not enter the race dimension");
                })
                .thenWaitUntil(() -> assertScene(test, soloObserver[0], second.sink.frame.raceId(), 4, 1))
                .thenExecute(() -> test.assertTrue(command(second.player, "cancel") == 1, "Solo cancel failed"))
                .thenWaitUntil(() -> test.assertTrue(soloObserver[0].sink.scene.racers().isEmpty(),
                        "retirement left public rivals"))
                .thenExecute(() -> {
                    test.assertTrue(observer.sink.scenes == probe.crossDimensionCount,
                            "new race leaked its scene to the old cross-dimension observer");
                    System.out.println("P127 NATIVE OBSERVER PASS: Friends late tracking, untrack and retrack, cross-level isolation, "
                            + "new Solo public field and retirement without private HUD");
                    first.remove();
                    second.remove();
                    observer.remove();
                    soloObserver[0].remove();
                    heldGrid.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
                })
                .thenSucceed();
    }

    private static void assertScene(GameTestHelper test, NativeClient observer, UUID id, long ai, long humans) {
        var scene = observer.sink.scene;
        test.assertTrue(scene != null && scene.raceId().equals(id)
                && scene.racers().stream().filter(RaceScene.Racer::rival).count() == ai
                && scene.racers().size() == ai + humans && observer.sink.frame == null,
                "observer has not received public field " + id + " with " + ai + " AI and " + humans
                        + " humans; scene=" + scene + "; player=" + observer.player.position()
                        + "; level=" + observer.player.serverLevel().dimension().location());
    }

    private record NativeClient(ServerPlayer player, Sink sink, Vec3 origin) {
        static NativeClient login(ServerLevel level, String name) {
            var profile = new GameProfile(UUID.randomUUID(), name);
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            var sink = new Sink();
            new EmbeddedChannel(sink);
            NetworkRegistry.configureMockConnection(sink);
            player.server.getPlayerList().placeNewPlayer(sink, player, cookie);
            sink.acknowledge(player);
            return new NativeClient(player, sink, player.position());
        }

        void transfer(ServerLevel level, Vec3 feet, float yaw) {
            loadFooting(level, feet);
            if (player.serverLevel() == level) player.connection.teleport(feet.x, feet.y, feet.z, yaw, 0);
            else player.changeDimension(new DimensionTransition(level, feet, Vec3.ZERO, yaw, 0, entity -> {}));
            player.setOnGround(true);
            sink.acknowledge(player);
        }

        void tickTracking() {
            sink.acknowledge(player);
            // A mock client sends no ordinary movement packet after acknowledging its teleport.
            // Update the same vanilla chunk/entity trackers that a stationary movement packet would touch.
            player.serverLevel().getChunkSource().move(player);
        }

        void remove() {
            player.server.getPlayerList().remove(player);
            player.remove(Entity.RemovalReason.DISCARDED);
        }
    }

    private static final class FriendsFall {
        final GameTestHelper test;
        final RilgarRaceInstallation course;
        final NativeClient owner;
        final NativeClient other;
        final Rac1Hoverboard board;
        final Rac1Hoverboard otherBoard;
        final Map<BlockPos, BlockState> obstructed = new LinkedHashMap<>();
        long sequence;
        long epoch;
        int crossDimensionCount;
        int rebaseClock;
        int parked;
        int checkpoint;
        int lap;
        boolean rebased;
        Vec3 rebasedAt;

        FriendsFall(GameTestHelper test, RilgarRaceInstallation course, NativeClient owner, NativeClient other,
                    Rac1Hoverboard board, Rac1Hoverboard otherBoard) {
            this.test = test;
            this.course = course;
            this.owner = owner;
            this.other = other;
            this.board = board;
            this.otherBoard = otherBoard;
        }

        void tick() {
            if (board.isRemoved() || continued()) return;
            var frame = owner.sink.frame;
            if (frame.phase() == RaceView.Phase.COUNTDOWN) return;
            test.assertTrue(otherBoard.isReleased() && other.sink.frame.milliseconds() == frame.milliseconds(),
                    "Friends did not share one active clock");
            var level = owner.player.serverLevel();
            var feet = board.position();
            var lead = feet.add(Vec3.directionFromRotation(0, board.getYRot()).scale(2));
            loadFooting(level, feet);
            loadFooting(level, lead);
            tickChunk(owner.player, new ChunkPos(BlockPos.containing(lead)));
            if (epoch == 0) epoch = board.inputEpoch();
            if (frame.phase() == RaceView.Phase.RECOVERING) {
                test.assertTrue(!board.isReleased() && board.isMountedBy(owner.player) && otherBoard.isReleased(),
                        "one parked board froze or canceled the shared race");
                if (++parked == 1) {
                    checkpoint = progress().nextGate();
                    lap = progress().completedLaps();
                    test.assertTrue(course.outOfBounds(feet), "fixture did not observe a dry out-of-bounds fall");
                }
                if (parked == 8) {
                    obstructed.forEach((pos, state) -> level.setBlock(pos, state, 2));
                    obstructed.clear();
                }
                return;
            }
            if (board.inputEpoch() != epoch) {
                test.assertTrue(parked >= 8, "fixture did not block every checked fall recovery (parked " + parked + ")");
                test.assertTrue(progress().nextGate() == checkpoint && progress().completedLaps() == lap,
                        "rebase credited or erased a gate");
                test.assertFalse(RaceFixtureInput.send(owner.player, epoch, sequence + 1,
                        true, false, false, false, false, false), "pre-rebase input epoch accepted");
                epoch = board.inputEpoch();
                sequence = 0;
                rebased = true;
                rebasedAt = feet;
                rebaseClock = frame.milliseconds();
                System.out.printf("P127 NATIVE FRIENDS RECOVERY: parked=%d checkpoint=%d lap=%d epoch=%d ms=%d%n",
                        parked, checkpoint, lap, epoch, rebaseClock);
            }
            var recoverySpots = RilgarRaceCourse.recoverySpots();
            if (frame.milliseconds() >= 750 && parked == 0 && obstructed.isEmpty()
                    && recoverySpots.stream().noneMatch(pose -> pose.position().distanceToSqr(feet) <= 9)) {
                for (var recovery : recoverySpots) {
                    var point = recovery.position();
                    var block = BlockPos.containing(point.add(0, 1, 0));
                    loadFooting(level, point);
                    obstructed.put(block, level.getBlockState(block));
                    level.setBlock(block, Blocks.GLASS.defaultBlockState(), 2);
                }
            }
            test.assertTrue(RaceFixtureInput.send(owner.player, epoch, ++sequence, true, false,
                    false, false, false, false), "native forward without Sneak denied");
        }

        boolean continued() {
            return rebased && owner.sink.frame.milliseconds() >= rebaseClock + 300
                    && board.position().distanceToSqr(rebasedAt) > .04;
        }

        private RaceProgress progress() {
            try {
                var server = RilgarRaceEvents.race(owner.player.server);
                var field = RaceServer.class.getDeclaredField("running");
                field.setAccessible(true);
                var run = ((Map<?, ?>) field.get(server)).get(course.level());
                var entrants = run.getClass().getDeclaredField("entrants");
                entrants.setAccessible(true);
                var entrant = ((List<?>) entrants.get(run)).getFirst();
                var state = entrant.getClass().getDeclaredField("state");
                state.setAccessible(true);
                return ((RaceAttempt.Rider) state.get(entrant)).progress();
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    private static void tickRiderChunk(ServerPlayer player) {
        // The turbo GameTest server has no ordinary multiplayer simulation-distance management
        // for its mock input stream. Ghost-free physics still uses the normal entity ticks.
        tickChunk(player, player.chunkPosition());
    }

    private static void tickChunk(ServerPlayer player, ChunkPos chunk) {
        player.serverLevel().getChunkSource().addRegionTicket(TEST_TICKING, chunk, 2, player.getUUID());
    }

    private static void loadFooting(ServerLevel world, Vec3 point) {
        var body = new AABB(point.add(-.45, 0, -.45), point.add(.45, 2, .45));
        for (var chunk : NovalisTerrainSupport.requiredChunks(body)) {
            if (world.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) world.getChunk(chunk.x, chunk.z);
        }
    }

    private static final class Drive {
        final List<Vec3> targets = new ArrayList<>();
        int target;
        int controls;
        int rebases;
        int stalled;
        long sequence;
        long epoch;
        long lastResolvedTick = Long.MIN_VALUE;
        Vec3 lastFeet;
        RaceBoard.Sample resolved;
        Control lastControl;
        int staleTicks;
        final boolean rampLine;
        int highInteriorCrossings;
        int boostedInteriorCrossings;

        private record Control(long epoch, long sequence, boolean brake, boolean left, boolean right, boolean jump) {}

        Drive(List<List<Vec3>> legs) {
            this(legs, false);
        }

        Drive(List<List<Vec3>> legs, boolean rampLine) {
            this.rampLine = rampLine;
            targets.add(legs.getFirst().getFirst());
            for (int lap = 0; lap < 3; lap++) {
                for (List<Vec3> leg : legs) targets.addAll(leg.subList(1, leg.size()));
            }
            targets.add(legs.getFirst().get(1));
        }

        void tick(GameTestHelper test, ServerPlayer player, Rac1Hoverboard board, RaceView frame) {
            Vec3 feet = board.position();
            if (epoch != board.inputEpoch()) {
                if (epoch != 0) {
                    rebases++;
                    int closest = target;
                    for (int i = Math.max(0, target - 24); i <= target; i++) {
                        if (distance(feet, targets.get(i)) < distance(feet, targets.get(closest))) closest = i;
                    }
                    target = closest;
                }
                epoch = board.inputEpoch();
                sequence = 0;
                stalled = 0;
                lastControl = null;
            }
            while (target < targets.size() - 1) {
                var waypoint = targets.get(target);
                // Give the wider west turn room for the board's turning radius; chasing a
                // waypoint already passed on its outside line would make the driver double back.
                double reach = rampLine && distance(waypoint, RilgarRaceCourse.gates().get(2).center()) < 8
                        ? 2.2 : 1.35;
                if (distance(feet, waypoint) >= reach) break;
                target++;
            }
            Vec3 aim = targets.get(target);
            Vec3 delta = aim.subtract(feet);
            // Fixture-only demand: check the next collision neighborhood before native motion; no
            // production race or board code creates travel or force-load tickets along the course.
            if (delta.horizontalDistance() > 0) {
                Vec3 lead = feet.add(delta.multiply(1, 0, 1).normalize().scale(1.75));
                loadFooting(player.serverLevel(), lead);
                tickChunk(player, new ChunkPos(BlockPos.containing(lead)));
            }
            if (resolved != null && resolved.gameTick() == lastResolvedTick && lastControl != null) {
                if (++staleTicks == 20) trace(player, board, feet, aim, lastControl.jump);
                send(test, player, lastControl.brake, lastControl.left, lastControl.right, lastControl.jump);
                return;
            }
            staleTicks = 0;
            if (resolved != null) lastResolvedTick = resolved.gameTick();
            float desired = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
            float error = Mth.wrapDegrees(desired - board.getYRot());
            boolean brake = Math.abs(error) > 35;
            stalled = !brake && lastFeet != null && distance(lastFeet, feet) < .02 ? stalled + 1 : 0;
            boolean jump = board.isBoardGrounded() && stalled >= 10 && stalled % 18 < 16;
            if (rampLine && feet.z < -104 && feet.z > -111) {
                if (board.isBoardGrounded() && feet.x > -17.5 && feet.x < -15 && feet.y >= 62) jump = true;
                var gate = RilgarRaceCourse.gates().get(5);
                if (board.isRampJump() && lastFeet != null && feet.y > gate.maxY()
                        && lastFeet.subtract(gate.center()).dot(gate.forward()) < 0
                        && feet.subtract(gate.center()).dot(gate.forward()) >= 0) {
                    highInteriorCrossings++;
                    if (board.isBoosting()) boostedInteriorCrossings++;
                    System.out.printf("P151 HIGH INTERIOR pos=%s yaw=%.2f oldMaxY=%.3f boost=%s%n",
                            feet, board.getYRot(), gate.maxY(), board.isBoosting());
                }
            }
            if ((target % 84 <= 3 && stalled == 10) || stalled == 40 || stalled == 100
                    || (stalled > 10 && lastControl != null && lastControl.jump != jump && stalled < 35)) {
                trace(player, board, feet, aim, jump);
            }
            send(test, player, brake, error < -4, error > 4, jump);
            lastFeet = feet;
            test.assertTrue(controls != 100 || board.tickCount > 30,
                    "fixture failed to give native entity ticking to " + new ChunkPos(board.blockPosition()));
            test.assertTrue(controls < 8700, "native drive stalled at route sample " + target + " (" + aim
                    + "), feet=" + feet + ", heading=" + board.getYRot() + ", rebases=" + rebases + ", lap="
                    + (frame == null ? "unknown" : frame.lap() + ", " + frame.warning()));
        }

        private static double distance(Vec3 a, Vec3 b) {
            return a.subtract(b).horizontalDistance();
        }

        private void send(GameTestHelper test, ServerPlayer player, boolean brake, boolean left,
                          boolean right, boolean jump) {
            test.assertTrue(RaceFixtureInput.send(player, epoch, ++sequence, true, brake,
                    left, right, jump, false), "native frame rejected at route sample " + target);
            lastControl = new Control(epoch, sequence, brake, left, right, jump);
            controls++;
        }

        private void trace(ServerPlayer player, Rac1Hoverboard board, Vec3 feet, Vec3 aim, boolean nextJump) {
            Vec3 delta = lastFeet == null ? Vec3.ZERO : feet.subtract(lastFeet);
            var hull = board.getBoundingBox().minmax(player.getBoundingBox());
            Vec3 advance = aim.subtract(feet).multiply(1, 0, 1).normalize().scale(.6);
            var collision = new ArrayList<AABB>();
            for (var shape : player.serverLevel().getBlockCollisions(player, hull.expandTowards(advance))) {
                for (AABB box : shape.toAabbs()) {
                    if (box.intersects(hull.expandTowards(advance)) && collision.size() < 6) collision.add(box);
                }
            }
            var chunk = player.serverLevel().getChunkSource().getChunkNow(board.chunkPosition().x, board.chunkPosition().z);
            System.out.printf("P119 NATIVE DRIVE target=%d aim=%s feet=%s delta=%s grounded=%s yaw=%s "
                            + "rampJump=%s lastAccepted=%s jumpNext=%s hull=%s encountered=%s stale=%d chunk=%s sample=%s%n",
                    target, aim, feet, delta, board.isBoardGrounded(), board.getYRot(), board.isRampJump(),
                    lastControl, nextJump, hull, collision, staleTicks, chunk == null ? "missing" : chunk.getFullStatus(), resolved);
        }
    }

    private static int command(ServerPlayer player, String subcommand) {
        try {
            return player.server.getCommands().getDispatcher().execute("racmc_rilgar " + subcommand,
                    player.createCommandSourceStack());
        } catch (CommandSyntaxException denied) {
            return 0;
        }
    }

    private static final class Sink extends Connection {
        private RaceView frame;
        private RaceScene scene;
        private int scenes;
        private String feedback = "";
        private String feedbackKey = "";
        private int teleportId;
        private int chunkBatches;

        Sink() { super(PacketFlow.SERVERBOUND); }

        @Override public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
            if (packet instanceof ClientboundLevelChunkWithLightPacket) return;
            if (packet instanceof ClientboundChunkBatchFinishedPacket) chunkBatches++;
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.payload() instanceof RaceNetwork.Frame update) frame = update.view();
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.payload() instanceof RaceNetwork.Scene update) {
                scene = update.view();
                scenes++;
            }
            if (packet instanceof ClientboundPlayerPositionPacket teleport) teleportId = teleport.getId();
            if (packet instanceof ClientboundSystemChatPacket chat) {
                feedback = chat.content().getString();
                if (chat.content().getContents() instanceof TranslatableContents contents) {
                    feedbackKey = contents.getKey();
                }
            }
            super.send(packet, listener, flush);
        }

        private void acknowledge(ServerPlayer player) {
            if (teleportId != 0) {
                int current = teleportId;
                teleportId = 0;
                player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(current));
            }
            while (chunkBatches > 0) {
                chunkBatches--;
                player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64));
            }
        }
    }
}
