package com.github.giannigr.racmc.race;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.hoverboard.RaceFixtureInput;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.block.Blocks;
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
        test.assertTrue(command(player, "enter") == 0, "ordinary player admitted to operator test travel");
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(profile, 2, false));
        test.assertTrue(command(player, "enter") == 1, "operator request not accepted: " + connection.feedback);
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
                     loadFooting(destination, course.start().feet());
                     player.setOnGround(true);
                     test.assertTrue(command(player, "start") == 1 && player.getVehicle() instanceof Rac1Hoverboard,
                             "real command did not mount a real event board: " + connection.feedback);
                    test.assertTrue(connection.frame != null && connection.frame.phase() == RaceView.Phase.COUNTDOWN
                            && connection.frame.field() == 5 && connection.frame.rivals().size() == 4,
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
        var attempt = new RaceAttempt(course);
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
                var effect = attempt.tick(new RaceBoard.Sample(tick, 1, yaw, to,
                        List.of(new RaceMotion(position, to, 0, 1)), true, false));
                test.assertFalse(effect.recover(), "verified route replay left native race bounds at " + to);
                position = to;
                if (attempt.player().finished()) break;
            }
            if (attempt.player().finished()) break;
        }
        test.assertTrue(attempt.player().completedLaps() == 3 && attempt.player().finished(),
                "course gate order rejected complete path; laps " + attempt.player().completedLaps()
                        + ", next gate " + attempt.player().nextGate() + ", warning " + attempt.player().notice());
        for (int i = 0; i < 2500 && attempt.rivals().stream().anyMatch(rival -> !rival.progress().finished()); i++) {
            attempt.tick(null);
        }
        for (RaceRival rival : attempt.rivals()) {
            test.assertTrue(rival.progress().finished(), "Rival " + rival.number() + " failed the same course gates; next "
                    + rival.progress().nextGate() + ", laps " + rival.progress().completedLaps());
        }
        test.assertTrue(attempt.place() >= 1 && attempt.place() <= 5, "invalid completed field order");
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
        loadFooting(destination, course.start().feet());
        test.assertTrue(player.changeDimension(new DimensionTransition(destination, entry.feet(), Vec3.ZERO,
                entry.yaw(), 0, entity -> {})) == player, "could not stage the isolated full-lap rider");
        connection.acknowledge(player);
        player.setOnGround(true);
        var drive = new Drive(RilgarRaceCourse.rankLegs());
        observedRace = new RaceServer(List.of(course), (rider, start, listener) ->
                RilgarRaceInstallation.spawn(rider, start, (board, actor, sample) -> {
                    drive.resolved = sample;
                    listener.moved(board, actor, sample);
                }), (rider, view) -> connection.frame = view);
        var admission = observedRace.start(player);
        test.assertTrue(admission == RaceServer.Start.STARTED, "full native race start not accepted: " + admission);
        test.onEachTick(() -> {
            connection.acknowledge(player);
            if (connection.frame != null && connection.frame.phase() == RaceView.Phase.RESULT) {
                test.assertTrue(connection.frame.lap() == 3 && connection.frame.field() == 5
                        && connection.frame.milliseconds() > 0 && !player.isPassenger(),
                        "native finish did not contain three laps and the retail field");
                System.out.printf("P119 NATIVE FULL RIDE: place=%d/%d, ms=%d, controls=%d, rebases=%d%n",
                        connection.frame.place(), connection.frame.field(), connection.frame.milliseconds(),
                        drive.controls, drive.rebases);
                player.server.getPlayerList().remove(player);
                player.remove(Entity.RemovalReason.DISCARDED);
                observedRace.close();
                observedRace = null;
                test.succeed();
                return;
            }
            test.assertTrue(player.getVehicle() instanceof Rac1Hoverboard, "native event lost the board at " + drive.target);
            tickRiderChunk(player);
            var board = (Rac1Hoverboard) player.getVehicle();
            if (board.isReleased()) drive.tick(test, player, board, connection.frame);
        });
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

        private record Control(long epoch, long sequence, boolean brake, boolean left, boolean right, boolean jump) {}

        Drive(List<List<Vec3>> legs) {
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
            while (target < targets.size() - 1 && distance(feet, targets.get(target)) < 1.35) target++;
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
        private String feedback = "";
        private String feedbackKey = "";
        private int teleportId;

        Sink() { super(PacketFlow.SERVERBOUND); }

        @Override public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.payload() instanceof RaceNetwork.Frame update) frame = update.view();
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
            if (teleportId == 0) return;
            int current = teleportId;
            teleportId = 0;
            player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(current));
        }
    }
}
