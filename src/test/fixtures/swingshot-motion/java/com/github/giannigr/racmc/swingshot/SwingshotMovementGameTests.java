package com.github.giannigr.racmc.swingshot;

import com.github.giannigr.racmc.block.RacMcBlocks;
import com.github.giannigr.racmc.item.RacMcItems;
import com.github.giannigr.racmc.swingshot.SwingshotFrame.Phase;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real ServerLevel/player/collision and movement mixins with a synthetic packet sink. */
@GameTestHolder("racmc_swingshot_motion")
@PrefixGameTestTemplate(false)
public final class SwingshotMovementGameTests {
    private SwingshotMovementGameTests() {}

    @GameTest(template = "empty", batch = "swingshot_raised_lip", timeoutTicks = 80)
    public static void survivalPullClearsTheCourseLip(GameTestHelper h) {
        BlockPos start = course(h, -128);
        Vec3 feet = Vec3.atBottomCenterOf(start);
        var rig = player(h, feet);
        lookAt(rig.player, Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL)));
        use(h, rig);
        for (int tick = 1; tick <= 53; tick++) h.runAtTickTime(tick, () -> step(rig, true));
        h.runAtTickTime(54, () -> {
            h.assertTrue(rig.cues().equals(List.of(Phase.FIRE, Phase.LATCH, Phase.PULL)),
                    "Pull fired, latched and started once: " + rig.cues());
            h.assertTrue(rig.frames.stream().anyMatch(frame -> frame.phase() == Phase.RETRACT && !frame.cue()),
                    "A natural pull finish must return its cable silently");
            h.assertTrue(rig.player.getX() >= start.getX() + 8.3 && rig.player.getY() >= start.getY() + 2,
                    "Pull did not reach top of the course lip: " + relative(rig, start));
            h.assertTrue(!SwingshotServer.ownsTravel(rig.player) && !rig.last().controlsTravel(),
                    "Finished pull retained travel authority");
            System.out.println("P106 COURSE PULL exit=" + relative(rig, start));
            finish(h, rig);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_chain", timeoutTicks = 115)
    public static void courseSwingReleaseReattachesAndPreservesMomentum(GameTestHelper h) {
        BlockPos start = course(h, 0);
        var rig = player(h, Vec3.atLowerCornerOf(start).add(15.1, 2, .5));
        var first = Vec3.atCenterOf(start.offset(SwingshotTestCourse.SWING_A));
        var second = Vec3.atCenterOf(start.offset(SwingshotTestCourse.SWING_B));
        var chain = new Chain(second);
        lookAt(rig.player, first);
        use(h, rig);
        for (int tick = 1; tick < 100; tick++) {
            h.runAtTickTime(tick, () -> {
                if (chain.finished) return;
                if (chain.stage == 1) coast(rig);
                step(rig, true);
                var frame = rig.last();
                if (frame == null || frame.phase() != Phase.SWING) return;
                if (chain.stage == 0 && rig.player.getX() >= first.x + 5.15
                        && rig.player.getY() >= start.getY() + 3.4 && rig.player.getDeltaMovement().y > 0) {
                    chain.firstSerial = frame.serial();
                    chain.firstExit = relative(rig, start);
                    release(h, rig);
                    lookAt(rig.player, chain.second);
                    use(h, rig);
                    chain.stage = 1;
                } else if (chain.stage == 1 && frame.serial() > chain.firstSerial) {
                    h.assertTrue(frame.anchor().equals(chain.second), "Forward re-attach selected the wrong target");
                    chain.stage = 2;
                } else if (chain.stage == 2 && rig.player.getX() >= chain.second.x + 2.25
                        && rig.player.getY() >= start.getY() + 2 && rig.player.getDeltaMovement().y > 0) {
                    var exit = relative(rig, start);
                    release(h, rig);
                    h.assertTrue(rig.cues().equals(List.of(Phase.FIRE, Phase.LATCH, Phase.FIRE, Phase.LATCH)),
                            "Swing chain emitted extra cues: " + rig.cues());
                    System.out.println("P106 COURSE CHAIN A exit=" + chain.firstExit + " B exit=" + exit);
                    chain.stage = 3;
                } else if (chain.stage == 3) {
                    throw new AssertionError("Released Swingshot resumed automatic swing");
                }
            });
        }
        for (int tick = 1; tick < 100; tick++) {
            h.runAtTickTime(tick, () -> {
                if (chain.stage != 3 || chain.finished) return;
                coast(rig);
                Vec3 local = relative(rig, start);
                if (!rig.player.onGround()) return;
                h.assertTrue(local.x >= 32 && local.x <= 40 && Math.abs(local.y - 2) < 1e-4,
                        "Chain missed the lime landing: " + local);
                System.out.println("P106 COURSE CHAIN landing=" + local);
                chain.finished = true;
                finish(h, rig);
            });
        }
        h.runAtTickTime(100, () -> h.fail("Chain did not land; stage " + chain.stage + " feet "
                + relative(rig, start) + " last frame " + rig.last()));
    }

    @GameTest(template = "empty", batch = "swingshot_termination", timeoutTicks = 75)
    public static void blockedCourseLaneAndReplacedAnchorCannotPull(GameTestHelper h) {
        BlockPos start = course(h, 128);
        var rig = player(h, Vec3.atBottomCenterOf(start));
        lookAt(rig.player, Vec3.atCenterOf(start.offset(SwingshotTestCourse.BLOCKED)));
        use(h, rig);
        for (int tick = 1; tick <= 7; tick++) h.runAtTickTime(tick, () -> step(rig, true));
        h.runAtTickTime(8, () -> {
            h.assertTrue(rig.frames.isEmpty(), "Blocked course lane acquired a tether");
            rig.player.releaseUsingItem();
            lookAt(rig.player, Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL)));
            use(h, rig);
        });
        for (int tick = 9; tick <= 22; tick++) h.runAtTickTime(tick, () -> step(rig, true));
        h.runAtTickTime(23, () -> {
            h.assertTrue(rig.last() != null && rig.last().phase() == Phase.PULL, "Pull was not active before removal");
            BlockPos target = start.offset(SwingshotTestCourse.PULL);
            h.getLevel().removeBlock(target, false);
            h.getLevel().setBlockAndUpdate(target, RacMcBlocks.SWINGSHOT_PULL_TARGET.get().defaultBlockState());
            Vec3 before = rig.player.position();
            step(rig, true);
            h.assertTrue(rig.last().phase() == Phase.RESET && !rig.last().cue()
                    && !SwingshotServer.ownsTravel(rig.player), "Removal must clear rather than retract or rebind");
            h.assertTrue(rig.player.position().distanceToSqr(before) < 1e-8, "Removal let the old rope move the player");
        });
        for (int tick = 24; tick <= 36; tick++) h.runAtTickTime(tick, () -> step(rig, true));
        h.runAtTickTime(37, () -> {
            h.assertTrue(rig.cues().equals(List.of(Phase.FIRE, Phase.LATCH, Phase.PULL)),
                    "Replacement rebound the old native hold: " + rig.cues());
            finish(h, rig);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_authority", timeoutTicks = 65)
    public static void actualMovePacketIsPinnedAndExpiredHeldInputCleansUp(GameTestHelper h) {
        BlockPos start = course(h, 256);
        var rig = player(h, Vec3.atBottomCenterOf(start));
        lookAt(rig.player, Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL)));
        use(h, rig);
        for (int tick = 1; tick <= 18; tick++) h.runAtTickTime(tick, () -> step(rig, true));
        h.runAtTickTime(19, () -> {
            step(rig, true);
            h.assertTrue(SwingshotServer.ownsTravel(rig.player), "Pull did not own travel");
            Vec3 feet = rig.player.position();
            rig.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(
                    feet.x - 3, feet.y + 2, feet.z + 2, -89, -12, false));
            h.assertTrue(rig.player.position().distanceToSqr(feet) < 1e-8,
                    "Client-supplied position penetrated the authoritative move path");
            h.assertTrue(Math.abs(rig.player.getYRot() - -89) < 1e-4, "Pin suppressed native camera aim");
        });
        for (int tick = 20; tick <= 27; tick++) h.runAtTickTime(tick, () -> step(rig, false));
        h.runAtTickTime(28, () -> {
            h.assertTrue(rig.last().phase() == Phase.RESET && !rig.last().cue() && !rig.player.isUsingItem()
                    && !SwingshotServer.ownsTravel(rig.player), "Lost held input retained cable/movement");
            finish(h, rig);
        });
    }

    private static final class Chain {
        final Vec3 second;
        long firstSerial;
        Vec3 firstExit;
        int stage;
        boolean finished;

        Chain(Vec3 second) {
            this.second = second;
        }
    }

    private static void release(GameTestHelper h, Rig rig) {
        Vec3 velocity = rig.player.getDeltaMovement();
        rig.player.releaseUsingItem();
        h.assertTrue(!SwingshotServer.ownsTravel(rig.player) && rig.player.getDeltaMovement().equals(velocity),
                "Release replaced native swing momentum or kept travel ownership");
        var frame = rig.last();
        h.assertTrue(frame.phase() == Phase.RETRACT && frame.handoff() && !frame.cue() && !frame.controlsTravel(),
                "Genuine release did not emit a silent passive retraction");
    }

    private static void coast(Rig rig) {
        if (SwingshotServer.ownsTravel(rig.player)) return;
        var player = rig.player;
        Vec3 before = player.position();
        Vec3 velocity = player.getDeltaMovement();
        var box = player.getBoundingBox();
        Vec3 clientResolved = Entity.collideBoundingBox(player, velocity, box, player.level(),
                player.level().getEntityCollisions(player, box.expandTowards(velocity)));
        boolean landed = velocity.y < 0 && clientResolved.y > velocity.y + 1e-5;
        Vec3 next = before.add(clientResolved);
        player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(next.x, next.y, next.z,
                player.getYRot(), player.getXRot(), landed));
        Vec3 actual = player.position().subtract(before);
        player.setDeltaMovement(actual.x * .91, landed ? 0 : (actual.y - .08) * .98, actual.z * .91);
    }

    private static BlockPos course(GameTestHelper h, int lane) {
        BlockPos start = h.absolutePos(new BlockPos(0, 40, lane));
        ChunkPos min = new ChunkPos(start.offset(SwingshotTestCourse.MIN).offset(-1, 0, -1));
        ChunkPos max = new ChunkPos(start.offset(SwingshotTestCourse.MAX).offset(1, 0, 1));
        for (int x = min.x; x <= max.x; x++) {
            for (int z = min.z; z <= max.z; z++) h.getLevel().getChunk(x, z);
        }
        h.assertTrue(SwingshotTestCourse.install(h.getLevel(), start), "Could not install exact P107 course");
        return start;
    }

    private static Rig player(GameTestHelper h, Vec3 feet) {
        var level = h.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "swingshot-probe");
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        var frames = new ArrayList<SwingshotFrame>();
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection(), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override
            public boolean isAcceptingMessages() {
                return true;
            }

            @Override
            public boolean hasChannel(CustomPacketPayload.Type<?> type) {
                return type.equals(SwingshotFrame.TYPE) || type.equals(SwingshotNetwork.Held.TYPE);
            }

            @Override
            public void send(Packet<?> packet) {
                if (packet instanceof ClientboundCustomPayloadPacket custom
                        && custom.payload() instanceof SwingshotFrame frame) frames.add(frame);
            }
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(feet);
        player.setOnGround(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.SWINGSHOT.get()));
        level.addNewPlayer(player);
        player.connection.resetPosition();
        return new Rig(player, frames);
    }

    private static Connection connection() {
        return new Connection(PacketFlow.SERVERBOUND) {
            private final EmbeddedChannel channel = new EmbeddedChannel();

            @Override
            public Channel channel() {
                return channel;
            }
        };
    }

    private static void lookAt(ServerPlayer player, Vec3 anchor) {
        Vec3 offset = anchor.subtract(player.getEyePosition());
        player.setYRot((float) Math.toDegrees(Math.atan2(-offset.x, offset.z)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(offset.y, offset.horizontalDistance())));
    }

    private static void use(GameTestHelper h, Rig rig) {
        h.assertTrue(rig.player.getMainHandItem().use(rig.player.level(), rig.player, InteractionHand.MAIN_HAND)
                .getResult().consumesAction(), "Native Survival use did not start");
    }

    private static void step(Rig rig, boolean refresh) {
        if (refresh) SwingshotServer.held(rig.player,
                new SwingshotNetwork.Held(InteractionHand.MAIN_HAND, SwingshotNetwork.FORWARD, false));
        rig.player.doTick();
    }

    private static Vec3 relative(Rig rig, BlockPos start) {
        return rig.player.position().subtract(Vec3.atLowerCornerOf(start));
    }

    private static void finish(GameTestHelper h, Rig rig) {
        SwingshotServer.invalidate(rig.player);
        rig.player.discard();
        h.succeed();
    }

    private record Rig(ServerPlayer player, List<SwingshotFrame> frames) {
        SwingshotFrame last() {
            return frames.isEmpty() ? null : frames.getLast();
        }

        List<Phase> cues() {
            return frames.stream().filter(SwingshotFrame::cue).map(SwingshotFrame::phase).toList();
        }
    }
}
