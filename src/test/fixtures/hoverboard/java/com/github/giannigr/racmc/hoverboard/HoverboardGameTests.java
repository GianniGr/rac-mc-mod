package com.github.giannigr.racmc.hoverboard;

import static com.github.giannigr.racmc.hoverboard.HoverboardInput.*;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.bundle.PacketAndPayloadAcceptor;

@GameTestHolder("racmc_hoverboard_test")
@PrefixGameTestTemplate(false)
public final class HoverboardGameTests {
    @GameTest(template = "empty", timeoutTicks = 75)
    public static void checkedSeatServerAuthorityAndCountdownCancel(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos at = floor(test);
        Vec3 start = Vec3.atBottomCenterOf(at);
        var rider = player(level, start.add(-1.6, 0, 0), "board-rider");
        var other = player(level, start.add(2, 0, 0), "board-observer");
        var observation = new Observation(test, start);
        var board = Rac1Hoverboard.spawnForEvent(rider, start, 0, observation);
        test.assertTrue(board != null, "Supported event board did not mount");
        test.assertTrue(board.isMountedBy(rider) && board.getControllingPassenger() == null
                && rider.position().equals(start.add(0, Rac1Hoverboard.DECK_HEIGHT, 0)), "Native seat or rider position");
        test.assertFalse(board.shouldBeSaved() || board.saveAsPassenger(new CompoundTag()), "Transient board persisted");
        test.assertFalse(other.startRiding(board, true), "Forced mount bypassed the checked seat");
        test.assertFalse(new HoverboardPayload(board.inputEpoch(), 1, ACTIVE | FORWARD).apply(other), "Wrong rider admitted");
        test.assertFalse(new HoverboardPayload(board.inputEpoch(), 1, ACTIVE | FORWARD).apply(rider), "Countdown moved");

        var packets = new ArrayList<Packet<?>>();
        var tracker = new ServerEntity(level, board, 1, true, packets::add);
        tracker.sendPairingData(other, new PacketAndPayloadAcceptor<ClientGamePacketListener>(packets::add));
        test.assertTrue(packets.stream().anyMatch(packet -> packet instanceof ClientboundSetPassengersPacket seat
                        && seat.getVehicle() == board.getId() && seat.getPassengers()[0] == rider.getId())
                        && packets.stream().anyMatch(packet -> packet instanceof ClientboundSetEntityDataPacket state
                        && state.id() == board.getId()), "Pairing lacked seat and board state");

        var sink = (Sink) rider.connection;
        if (sink.teleport != 0) sink.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(sink.teleport));
        sink.tick();
        var forged = new Rac1Hoverboard(Hoverboards.TYPE.get(), level);
        forged.setPos(start.add(3, 0, 3));
        rider.connection.handlePlayerInput(new ServerboundPlayerInputPacket(1, 1, true, true));
        rider.rideTick();
        rider.connection.handleMoveVehicle(new ServerboundMoveVehiclePacket(forged));
        test.assertTrue(board.isMountedBy(rider) && board.position().equals(start), "Vanilla input moved/detached the board");
        rider.connection.handlePlayerInput(new ServerboundPlayerInputPacket(0, 0, false, false));
        test.assertTrue(new HoverboardPayload(board.inputEpoch(), 2, ACTIVE).apply(rider), "Could not arm exit");
        test.runAtTickTime(3, () -> {
            test.assertTrue(observation.samples == 0 && board.position().equals(start), "Countdown emitted progress");
            test.assertTrue(new HoverboardPayload(board.inputEpoch(), 3, ACTIVE | EXIT).apply(rider), "Checked exit input blocked");
        });
        test.runAtTickTime(6, () -> {
            test.assertTrue(board.isRemoved() && !rider.isPassenger() && observation.exits == 1, "Countdown exit leaked");
            test.assertTrue(rider.getDeltaMovement().horizontalDistance() == 0 && !board.isBoosting(), "Thrust survived exit");
            level.removePlayerImmediately(rider, Entity.RemovalReason.DISCARDED);
            level.removePlayerImmediately(other, Entity.RemovalReason.DISCARDED);
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 90)
    public static void mountedSweepRampCeilingJumpBoostAndRecovery(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos at = floor(test);
        Vec3 start = Vec3.atBottomCenterOf(at);
        for (int x = -2; x <= 2; x++) {
            level.setBlockAndUpdate(at.offset(x, 0, 2),
                    Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3));
            level.setBlockAndUpdate(at.offset(x, 2, 14), Blocks.GLASS.defaultBlockState());
            level.setBlockAndUpdate(at.offset(x, 1, 14), Blocks.GLASS.defaultBlockState());
        }
        var rider = player(level, start.add(1.7, 0, 0), "board-motion");
        var observation = new Observation(test, start);
        var board = Rac1Hoverboard.spawnForEvent(rider, start, 0, observation);
        test.assertTrue(board != null && board.setReleased(rider, true), "Could not release checked event seat");
        long epoch = board.inputEpoch();
        test.assertFalse(new HoverboardPayload(epoch ^ 2, 1, ACTIVE).apply(rider), "Stale epoch admitted");
        test.assertFalse(board.recover(rider, start.add(8000, 0, 0), 0), "Recovery accepted unloaded space");
        for (int tick = 2; tick < 54; tick++) {
            int current = tick;
            test.runAtTickTime(tick, () -> {
                int keys = ACTIVE | (current >= 22 && current <= 29 ? JUMP : 0);
                var frame = new HoverboardPayload(epoch, current, keys);
                test.assertTrue(frame.apply(rider) && !frame.apply(rider), "Duplicate input admitted");
                if (current == 15) test.assertTrue(board.grantPickupBoost(rider, 40), "Authorized pickup failed");
                if (current == 26) test.assertTrue(board.isBoosting(), "Pickup did not produce tracked boost");
                test.assertTrue(board.getZ() < at.getZ() + 14, "Rider/board crossed glass wall");
            });
        }
        test.runAtTickTime(56, () -> {
            test.assertTrue(observation.samples > 40 && observation.stepped && observation.jumped && observation.landed,
                    "Missing ramp/jump/landing in native sample");
            test.assertTrue(board.getZ() > start.z + 10, "Board did not cover meaningful distance");
            int session = board.mountSession();
            int samples = observation.samples;
            test.assertTrue(board.recover(rider, start, 90), "Checked loaded recovery failed");
            test.assertTrue(board.mountSession() == session && observation.samples == samples
                            && !board.isBoosting() && board.position().equals(start),
                    "Recovery changed mount identity/emitted a sweep/retained boost");
            test.assertFalse(new HoverboardPayload(epoch, 99, ACTIVE | FORWARD).apply(rider), "Pre-recovery input replay admitted");
            observation.last = start;
        });
        test.runAtTickTime(60, () -> {
            test.assertTrue(board.position().equals(start), "Unrefreshed input moved a recovered board");
            board.discard();
            test.assertTrue(observation.exits == 1 && !rider.isPassenger(), "Forced removal left a rider/duplicate exit");
            level.removePlayerImmediately(rider, Entity.RemovalReason.DISCARDED);
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 65)
    public static void standaloneInteractionClearanceSteeringAndLogout(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos at = floor(test);
        Vec3 start = Vec3.atBottomCenterOf(at);
        var rider = player(level, start.add(1.7, 0, 0), "board-standalone");
        var board = new Rac1Hoverboard(Hoverboards.TYPE.get(), level);
        board.setPos(start);
        test.assertTrue(level.addFreshEntity(board), "Could not place fixture board");
        level.setBlockAndUpdate(at.above(), Blocks.STONE.defaultBlockState());
        test.assertFalse(board.interact(rider, InteractionHand.MAIN_HAND).consumesAction(), "Mounted into low roof");
        level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
        test.assertTrue(board.interact(rider, InteractionHand.MAIN_HAND).consumesAction() && board.isMountedBy(rider)
                && board.isReleased(), "Ordinary interaction did not board the standalone vehicle");
        long epoch = board.inputEpoch();
        for (int tick = 2; tick < 21; tick++) {
            int current = tick;
            test.runAtTickTime(tick, () -> {
                var frame = new HoverboardPayload(epoch, current, ACTIVE | FORWARD | RIGHT | BOOST);
                test.assertTrue(frame.apply(rider), "Standalone input rejected");
            });
        }
        test.runAtTickTime(21, () -> {
            test.assertTrue(board.getX() < start.x - 1 && board.getYRot() > 90,
                    "Heading and actual right-steered motion disagreed");
            board.releaseForLogout(rider);
            test.assertTrue(!rider.isPassenger() && !board.isBoosting() && board.inputEpoch() == 0
                    && board.shouldBeSaved(), "Logout retained activity or lost the standalone board");
            var stopped = board.position();
            test.runAtTickTime(29, () -> {
                test.assertTrue(stopped.equals(board.position()) && rider.getDeltaMovement().horizontalDistance() == 0,
                        "A departing rider or board retained thrust");
                board.discard();
                level.removePlayerImmediately(rider, Entity.RemovalReason.DISCARDED);
                test.succeed();
            });
        });
    }

    private static BlockPos floor(GameTestHelper test) {
        BlockPos center = test.absolutePos(new BlockPos(7, 2, 5));
        for (int x = -5; x <= 5; x++) for (int z = -3; z < 22; z++) {
            test.getLevel().setBlockAndUpdate(center.offset(x, -1, z), Blocks.STONE.defaultBlockState());
        }
        return center;
    }

    private static ServerPlayer player(ServerLevel level, Vec3 point, String name) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var rider = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            private final io.netty.channel.embedded.EmbeddedChannel channel = new io.netty.channel.embedded.EmbeddedChannel();
            @Override public io.netty.channel.Channel channel() { return channel; }
        };
        rider.connection = new Sink(level, connection, rider, profile);
        rider.setPos(point);
        rider.setOnGround(true);
        level.addNewPlayer(rider);
        rider.connection.resetPosition();
        return rider;
    }

    private static final class Sink extends ServerGamePacketListenerImpl {
        private int teleport;

        Sink(ServerLevel level, Connection connection, ServerPlayer player, GameProfile profile) {
            super(level.getServer(), connection, player, CommonListenerCookie.createInitial(profile, false));
        }

        @Override public void send(Packet<?> packet) {
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket target) {
                teleport = target.getId();
            }
        }

        @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
        @Override public boolean isAcceptingMessages() { return true; }
    }

    private static final class Observation implements Rac1Hoverboard.RideListener {
        private final GameTestHelper test;
        private Vec3 last;
        private long previousTick = Long.MIN_VALUE;
        private int samples;
        private int exits;
        private boolean stepped;
        private boolean jumped;
        private boolean landed;

        Observation(GameTestHelper test, Vec3 start) {
            this.test = test;
            last = start;
        }

        @Override public void afterMove(Rac1Hoverboard board, ServerPlayer rider, Rac1Hoverboard.RideSample sample) {
            test.assertTrue(sample.gameTick() > previousTick && sample.gameTick() == rider.level().getGameTime()
                    && board.mountSession() == sample.mountSession(), "Sample clock/identity");
            previousTick = sample.gameTick();
            samples++;
            double fraction = 0;
            for (var piece : sample.pieces()) {
                test.assertTrue(last.distanceToSqr(piece.from()) < 1E-12 && piece.startFraction() >= fraction - 1E-9
                                && piece.endFraction() > piece.startFraction() && piece.endFraction() <= 1,
                        "Discontinuous or unordered sweep: from " + last + " prior time " + fraction + " piece " + piece);
                if (!jumped && !sample.jumped() && piece.to().y - piece.from().y > 0.24) stepped = true;
                last = piece.to();
                fraction = piece.endFraction();
            }
            test.assertTrue(last.distanceToSqr(board.position()) < 1E-12
                    && rider.position().distanceToSqr(last.add(0, Rac1Hoverboard.DECK_HEIGHT, 0)) < 1E-12,
                    "Native post-position differs from recorded sweep");
            jumped |= sample.jumped();
            landed |= sample.landed();
        }

        @Override public void onDismount(Rac1Hoverboard board, ServerPlayer rider) { exits++; }
    }
}
