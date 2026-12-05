package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableFixture;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableGameTest;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame.Phase;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real ServerLevel/player/collision and movement mixins with a synthetic packet sink. */
@GameTestHolder("racmc_swingshot_motion")
@PrefixGameTestTemplate(false)
public final class SwingshotMovementGameTests {
    private SwingshotMovementGameTests() {}

    @GameTest(template = "empty", batch = "kerwan_cable", timeoutTicks = 80)
    public static void kerwanCableConsequence(GameTestHelper h) {
        BlockPos start = course(h, 1408);
        Vec3 line = Vec3.atBottomCenterOf(start).add(0, 12, 0);
        var rig = player(h, line);
        KerwanCableGameTest.verify(h, rig.player, line, GameType.SURVIVAL);
        rig.player.getInventory().clearContent();
        KerwanCableGameTest.verify(h, rig.player, line, GameType.CREATIVE);
        finish(h, rig, start);
    }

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
            finish(h, rig, start);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_chain", timeoutTicks = 115)
    public static void courseSwingReleaseReattachesAndPreservesMomentum(GameTestHelper h) {
        chain(h, 0, 3.65);
    }

    @GameTest(template = "empty", batch = "swingshot_later_chain", timeoutTicks = 115)
    public static void courseAlsoLandsWithALaterRelease(GameTestHelper h) {
        chain(h, 384, 4.12);
    }

    private static void chain(GameTestHelper h, int lane, double firstReleaseHeight) {
        BlockPos start = course(h, lane);
        var rig = player(h, Vec3.atLowerCornerOf(start).add(15.1, 2, .5));
        var first = Vec3.atCenterOf(start.offset(SwingshotTestCourse.SWING_A));
        var second = Vec3.atCenterOf(start.offset(SwingshotTestCourse.SWING_B));
        var chain = new Chain(second);
        lookAt(rig.player, first);
        use(h, rig);
        for (int tick = 1; tick < 100; tick++) {
            h.runAtTickTime(tick, () -> {
                if (chain.finished) return;
                step(rig, true);
                var frame = rig.last();
                if (chain.stage == 3 && rig.player.onGround()) {
                    Vec3 local = relative(rig, start);
                    h.assertTrue(local.x >= 32 && local.x <= 40 && Math.abs(local.y - 2) < 1e-4,
                            "Chain missed the lime landing: " + local);
                    h.assertTrue(frame.phase() == Phase.RESET && !SwingshotServer.ownsTravel(rig.player),
                            "Landing retained stale cable/travel authority");
                    System.out.println("P106 COURSE CHAIN landing=" + local);
                    chain.finished = true;
                    finish(h, rig, start);
                    return;
                }
                if (frame == null || frame.phase() != Phase.SWING) return;
                if (chain.stage == 0 && rig.player.getX() >= first.x + 5.15
                        && rig.player.getY() >= start.getY() + firstReleaseHeight && rig.player.getDeltaMovement().y > 0) {
                    chain.firstSerial = frame.serial();
                    chain.firstExit = relative(rig, start);
                    release(h, rig);
                    lookAt(rig.player, chain.second);
                    use(h, rig);
                    chain.stage = 1;
                } else if (chain.stage == 1 && frame.serial() > chain.firstSerial) {
                    h.assertTrue(frame.anchor().equals(chain.second), "Forward re-attach selected the wrong target");
                    chain.stage = 2;
                } else if (chain.stage == 2 && rig.player.getX() >= chain.second.x + 1.65
                        && rig.player.getY() >= start.getY() + 1.83 && rig.player.getDeltaMovement().y > 0) {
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
        h.runAtTickTime(100, () -> h.fail("Chain did not land; stage " + chain.stage + ", A release="
                + chain.firstExit + ", feet=" + relative(rig, start) + ", last checkpoints=" + trace(rig, start)));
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
            h.assertTrue(rig.last().feet().distanceToSqr(before) < 1e-8,
                    "Removal let the old rope move the player before handing off native travel");
        });
        for (int tick = 24; tick <= 36; tick++) h.runAtTickTime(tick, () -> step(rig, true));
        h.runAtTickTime(37, () -> {
            h.assertTrue(rig.cues().equals(List.of(Phase.FIRE, Phase.LATCH, Phase.PULL)),
                    "Replacement rebound the old native hold: " + rig.cues());
            finish(h, rig, start);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_authority", timeoutTicks = 75)
    public static void actualMovePacketIsPinnedAndExpiredHeldInputCleansUp(GameTestHelper h) {
        BlockPos start = course(h, 256);
        var rig = player(h, Vec3.atBottomCenterOf(start));
        lookAt(rig.player, Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL)));
        use(h, rig);
        int[] probeTick = {-1};
        for (int tick = 1; tick <= 60; tick++) {
            int now = tick;
            h.runAtTickTime(now, () -> {
                step(rig, probeTick[0] < 0);
                if (probeTick[0] < 0 && SwingshotServer.ownsTravel(rig.player)) {
                    h.assertTrue(!KerwanCableFixture.sharedTraversalFree(rig.player),
                            "Kerwan cable did not defer to real Swingshot travel ownership");
                    Vec3 feet = rig.player.position();
                    rig.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(
                            feet.x - 3, feet.y + 2, feet.z + 2, -89, -12, false));
                    h.assertTrue(rig.player.position().distanceToSqr(feet) < 1e-8,
                            "Client-supplied position penetrated the authoritative move path");
                    h.assertTrue(Math.abs(rig.player.getYRot() - -89) < 1e-4, "Pin suppressed native camera aim");
                    probeTick[0] = now;
                } else if (probeTick[0] >= 0 && now - probeTick[0] == 8) {
                    h.assertTrue(rig.last().phase() == Phase.RESET && !rig.last().cue() && !rig.player.isUsingItem()
                            && !SwingshotServer.ownsTravel(rig.player), "Lost held input retained cable/movement");
                    finish(h, rig, start);
                }
            });
        }
        h.runAtTickTime(61, () -> h.fail("No authoritative Pull for packet/lease check: " + trace(rig, start)));
    }

    @GameTest(template = "empty", batch = "swingshot_body_collision", timeoutTicks = 65)
    public static void nativeBodyCollisionRetiresAClearCable(GameTestHelper h) {
        BlockPos start = course(h, -256);
        var rig = player(h, Vec3.atBottomCenterOf(start));
        Vec3 pull = Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL));
        lookAt(rig.player, pull);
        use(h, rig);
        boolean[] obstructionPlaced = {false};
        for (int tick = 1; tick <= 52; tick++) {
            h.runAtTickTime(tick, () -> {
                step(rig, true);
                SwingshotFrame frame = rig.last();
                if (!obstructionPlaced[0] && frame != null && frame.phase() == Phase.PULL) {
                    h.getLevel().setBlockAndUpdate(start.offset(3, 2, 0), Blocks.STONE_SLAB.defaultBlockState()
                            .setValue(SlabBlock.TYPE, SlabType.TOP));
                    h.assertTrue(SwingshotSpace.clear(rig.player, SwingshotSpace.lineOrigin(rig.player), pull)
                                    && SwingshotSpace.clear(rig.player, frame.origin(), pull),
                            "The source and hand rays must both clear the body-only obstacle");
                    obstructionPlaced[0] = true;
                } else if (obstructionPlaced[0] && frame.phase() == Phase.RESET) {
                    h.assertTrue(rig.cues().equals(List.of(Phase.FIRE, Phase.LATCH, Phase.PULL))
                                    && frame.handoff() && !SwingshotServer.ownsTravel(rig.player),
                            "Slab did not interrupt the powered body after the three original cues");
                    h.assertTrue(Math.abs(frame.feet().x - start.getX() - 2.7) < .02 && rig.player.horizontalCollision,
                            "Expected actual native shoulder-width contact: " + trace(rig, start));
                    finish(h, rig, start);
                }
            });
        }
        h.runAtTickTime(53, () -> h.fail("No native body obstruction terminal: " + trace(rig, start)));
    }

    @GameTest(template = "empty", batch = "swingshot_live_pull", timeoutTicks = 75)
    public static void offAxisPullSurvivesNativeConnectionTicks(GameTestHelper h) {
        BlockPos start = course(h, 512);
        var rig = player(h, Vec3.atLowerCornerOf(start).add(.5, 0, .62));
        connectedUse(h, rig, Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL)));
        for (int tick = 1; tick <= 50; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> connectedStep(rig, now));
        }
        h.runAtTickTime(51, () -> {
            h.assertTrue(rig.frames.stream().anyMatch(frame -> frame.phase() == Phase.RETRACT),
                    "Off-axis Pull dropped before a normal finish: " + trace(rig, start)
                            + " native velocity changes=" + rig.nativeVelocityChanges);
            checkNativeCheckpoint(h, rig, start, .62);
            h.assertTrue(relative(rig, start).x > 8.3, "Off-axis Pull missed the cyan ledge");
            finish(h, rig, start);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_live_swing", timeoutTicks = 65)
    public static void offAxisSwingSurvivesNativeConnectionTicks(GameTestHelper h) {
        BlockPos start = course(h, 640);
        var rig = player(h, Vec3.atLowerCornerOf(start).add(15.1, 2, .52));
        connectedUse(h, rig, Vec3.atCenterOf(start.offset(SwingshotTestCourse.SWING_A)));
        for (int tick = 1; tick <= 18; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> connectedStep(rig, now));
        }
        h.runAtTickTime(19, () -> {
            h.assertTrue(SwingshotServer.ownsTravel(rig.player) && relative(rig, start).x > 19.5,
                    "Off-axis Swing lost the rope before forward rise: " + trace(rig, start)
                            + " native velocity changes=" + rig.nativeVelocityChanges);
            checkNativeCheckpoint(h, rig, start, .52);
            release(h, rig);
            finish(h, rig, start);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_live_support", timeoutTicks = 65)
    public static void swingFromWithinLedgeSurvivesNativeConnectionTicks(GameTestHelper h) {
        BlockPos start = course(h, 768);
        var rig = player(h, Vec3.atLowerCornerOf(start).add(13.5, 2, .5));
        Vec3 anchor = Vec3.atCenterOf(start.offset(SwingshotTestCourse.SWING_A));
        connectedUse(h, rig, anchor);
        for (int tick = 1; tick <= 16; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                connectedStep(rig, now);
                var frame = rig.last();
                if (frame != null && frame.phase() == Phase.RESET && rig.player.verticalCollisionBelow
                        && !rig.player.horizontalCollision) {
                    h.fail("Downward-only native support retired an otherwise clear Swing: " + trace(rig, start));
                }
            });
        }
        h.runAtTickTime(17, () -> {
            h.assertTrue(SwingshotServer.ownsTravel(rig.player) && relative(rig, start).x > 16,
                    "Swing did not continue from the ledge: " + trace(rig, start));
            finish(h, rig, start);
        });
    }

    @GameTest(template = "empty", batch = "swingshot_live_slot", timeoutTicks = 65)
    public static void actualNativeSlotChangeStillTerminatesPull(GameTestHelper h) {
        stopForNativeChange(h, 896, player -> {
            player.getInventory().setItem(1, new ItemStack(RacMcItems.SWINGSHOT.get()));
            player.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(1));
            h.assertTrue(player.getInventory().selected == 1 && !player.isUsingItem(),
                    "The native slot change did not invalidate the original Use");
        });
    }

    @GameTest(template = "empty", batch = "swingshot_live_impulse", timeoutTicks = 65)
    public static void externalVelocityStillTerminatesPull(GameTestHelper h) {
        stopForNativeChange(h, 1024, player -> player.push(.05, 0, .02));
    }

    @GameTest(template = "empty", batch = "swingshot_live_position", timeoutTicks = 65)
    public static void externalPositionStillTerminatesPull(GameTestHelper h) {
        stopForNativeChange(h, 1152, player -> {
            player.setPos(player.position().add(.01, 0, 0));
            player.connection.resetPosition();
        });
    }

    private static void stopForNativeChange(GameTestHelper h, int lane, Consumer<ServerPlayer> change) {
        BlockPos start = course(h, lane);
        var rig = player(h, Vec3.atBottomCenterOf(start));
        connectedUse(h, rig, Vec3.atCenterOf(start.offset(SwingshotTestCourse.PULL)));
        int[] changed = {-1};
        for (int tick = 1; tick <= 40; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                connectedStep(rig, now);
                var frame = rig.last();
                if (changed[0] < 0 && frame != null && frame.controlsTravel()) {
                    change.accept(rig.player);
                    changed[0] = now;
                } else if (changed[0] == now - 1) {
                    h.assertTrue(frame.phase() == Phase.RESET && !frame.handoff()
                                    && !SwingshotServer.ownsTravel(rig.player),
                            "A genuine invalidation did not retire the rope: " + trace(rig, start));
                    finish(h, rig, start);
                }
            });
        }
        h.runAtTickTime(41, () -> h.fail("Native invalidation control never reached powered Pull"));
    }

    private static void connectedUse(GameTestHelper h, Rig rig, Vec3 anchor) {
        lookAt(rig.player, anchor);
        rig.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1,
                rig.player.getYRot(), rig.player.getXRot()));
        h.assertTrue(rig.player.isUsingItem(), "Native UseItem packet did not establish the item hold");
    }

    private static void checkNativeCheckpoint(GameTestHelper h, Rig rig, BlockPos start, double startZ) {
        var first = rig.frames.stream().filter(SwingshotFrame::controlsTravel).findFirst().orElseThrow();
        h.assertTrue(first.feet().z - start.getZ() < startZ - .0005 && first.velocity().z == 0,
                "The source step must still resolve the small lateral motion while the issued checkpoint rounds it");
        h.assertTrue(rig.nativeVelocityChanges.isEmpty(), "A checkpoint diverged during native connection ticks");
    }

    private static void connectedStep(Rig rig, int tick) {
        var player = rig.player;
        if (tick % 2 == 0) SwingshotServer.held(player,
                new SwingshotNetwork.Held(InteractionHand.MAIN_HAND, SwingshotNetwork.FORWARD, false));
        if (SwingshotServer.ownsTravel(player)) {
            // The real handler replays a movement packet between the server-authored checkpoints.
            var feet = player.position();
            player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(
                    feet.x - .10, feet.y, feet.z + .05, player.getYRot(), player.getXRot(), player.onGround()));
        }
        player.connection.tick();
        var frame = rig.last();
        if (frame != null && frame.controlsTravel() && !frame.velocity().equals(player.getDeltaMovement())) {
            rig.nativeVelocityChanges.add(frame.velocity() + " -> " + player.getDeltaMovement());
        }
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

    private static List<String> trace(Rig rig, BlockPos start) {
        Vec3 origin = Vec3.atLowerCornerOf(start);
        return rig.frames.stream().skip(Math.max(0, rig.frames.size() - 6))
                .map(frame -> frame.phase() + " " + frame.feet().subtract(origin) + " v=" + frame.velocity()).toList();
    }

    private static BlockPos course(GameTestHelper h, int lane) {
        BlockPos start = h.absolutePos(new BlockPos(0, 40, lane));
        keepCourseLoaded(h, start, true);
        h.assertTrue(SwingshotTestCourse.install(h.getLevel(), start), "Could not install exact P107 course");
        System.out.println("P106 COURSE fixture origin=" + start.toShortString());
        return start;
    }

    private static void keepCourseLoaded(GameTestHelper h, BlockPos start, boolean loaded) {
        ChunkPos min = new ChunkPos(start.offset(SwingshotTestCourse.MIN).offset(-1, 0, -1));
        ChunkPos max = new ChunkPos(start.offset(SwingshotTestCourse.MAX).offset(1, 0, 1));
        for (int x = min.x; x <= max.x; x++) {
            for (int z = min.z; z <= max.z; z++) {
                // This headless fixture is far from spawn and has no genuine tracking client.
                // Keep its prepared positive-control site loaded; the Swingshot never requests tickets.
                h.getLevel().setChunkForced(x, z, loaded);
            }
        }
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
        return new Rig(player, frames, new ArrayList<>());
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

    private static void finish(GameTestHelper h, Rig rig, BlockPos start) {
        SwingshotServer.invalidate(rig.player);
        rig.player.discard();
        keepCourseLoaded(h, start, false);
        h.succeed();
    }

    private record Rig(ServerPlayer player, List<SwingshotFrame> frames, List<String> nativeVelocityChanges) {
        SwingshotFrame last() {
            return frames.isEmpty() ? null : frames.getLast();
        }

        List<Phase> cues() {
            return frames.stream().filter(SwingshotFrame::cue).map(SwingshotFrame::phase).toList();
        }
    }
}
