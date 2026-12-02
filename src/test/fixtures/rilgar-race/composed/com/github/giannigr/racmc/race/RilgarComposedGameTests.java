package com.github.giannigr.racmc.race;

import com.github.giannigr.racmc.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.hoverboard.RaceFixtureInput;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder("p119race")
@PrefixGameTestTemplate(false)
public final class RilgarComposedGameTests {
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
        player.moveTo(origin.x, origin.y, origin.z, 18, 12);
        player.setOnGround(true);
        player.connection.resetPosition();
        var targetBody = player.getDimensions(Pose.STANDING).makeBoundingBox(course.entry().feet());
        var required = NovalisTerrainSupport.requiredChunks(targetBody);
        test.assertTrue(required.stream().noneMatch(chunk -> destination.getChunkSource().getChunkNow(chunk.x, chunk.z) != null),
                "fixture should start with unloaded Rilgar");
        test.assertTrue(command(player, "enter") == 0, "ordinary player admitted to operator test travel");
        player.server.getPlayerList().op(profile);
        test.assertTrue(command(player, "enter") == 1, "operator request not accepted");
        test.assertTrue(player.serverLevel() == source, "command performed a synchronous transfer");
        // Fixture stages the exact requested chunks so the GameTestServer's turbo tick loop cannot
        // run down the real transfer deadline ahead of asynchronous generation.
        for (var chunk : required) destination.getChunk(chunk.x, chunk.z);
        var startBody = player.getDimensions(Pose.STANDING).makeBoundingBox(course.start().feet());
        for (var chunk : NovalisTerrainSupport.requiredChunks(startBody)) destination.getChunk(chunk.x, chunk.z);
        var exitBody = player.getDimensions(Pose.STANDING).makeBoundingBox(course.exit().feet());
        for (var chunk : NovalisTerrainSupport.requiredChunks(exitBody)) destination.getChunk(chunk.x, chunk.z);

        test.startSequence().thenWaitUntil(() -> test.assertTrue(player.serverLevel() == destination,
                "async transfer did not commit"))
                .thenExecute(() -> {
                    player.setOnGround(true);
                    test.assertTrue(command(player, "start") == 1 && player.getVehicle() instanceof Rac1Hoverboard,
                            "real command did not mount a real event board");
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
                    test.assertTrue(RaceFixtureInput.send(player, board.inputEpoch(), 1, false, false,
                            false, false, false, false), "native controlled motion denied");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    var board = (Rac1Hoverboard) player.getVehicle();
                    test.assertTrue(board.position().distanceToSqr(course.start().feet()) > .01
                            && connection.frame.milliseconds() >= 150 && connection.frame.lap() == 1,
                            "native sweep callback did not run with the race clock");
                    test.assertTrue(command(player, "cancel") == 1 && board.isRemoved() && !player.isPassenger(),
                            "cancel did not retire the race-owned board");
                    player.setOnGround(true);
                    test.assertTrue(command(player, "retry") == 1 && player.getVehicle() instanceof Rac1Hoverboard fresh
                            && fresh != board && !fresh.isReleased() && connection.frame.milliseconds() == 0,
                            "retry did not create an isolated attempt");
                    test.assertTrue(command(player, "cancel") == 1, "retry could not retire");
                    player.setOnGround(true);
                    source.setBlockAndUpdate(at, Blocks.GLASS.defaultBlockState());
                    test.assertTrue(command(player, "leave") == 1, "return was not scheduled");
                })
                .thenIdle(3)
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
        var circuit = com.github.giannigr.racmc.rilgar.RilgarRaceCourse.rankLegs();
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

        Sink() { super(PacketFlow.SERVERBOUND); }

        @Override public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.payload() instanceof RaceNetwork.Frame update) frame = update.view();
            super.send(packet, listener, flush);
        }
    }
}
