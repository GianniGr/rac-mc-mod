package com.github.giannigr.racmc.novalis.terrain;

import com.github.giannigr.racmc.water.AuthoredWater;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

@GameTestHolder("racmc_novalis_test")
@PrefixGameTestTemplate(false)
public final class AuthoredWaterGameTests {
    @GameTest(template = "empty")
    public static void boundedWaterPreservesNativeBodyEyesAndSwimExit(GameTestHelper test) {
        var level = test.getLevel();
        var feet = new Vec3(-60.5, 18.3, -4.75);
        level.getChunk(BlockPos.containing(feet));
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "water-fixture"),
                ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
        var water = NeoForgeMod.WATER_TYPE.value();
        var basin = new HeldBasin();

        AuthoredWater.attach(level, basin, actor -> actor.isShiftKeyDown());
        try {
            player.setPos(feet);
            player.baseTick();
            test.assertTrue(player.isInWater() && player.isEyeInFluid(FluidTags.WATER)
                            && !player.isFree(0, 0, 0) && level.getFluidState(player.blockPosition()).isEmpty(),
                    "The body, eye and exit checks disagreed at the held Rilgar wet witness");
            player.setPos(feet.add(0, -4, 0));
            player.baseTick();
            double capped = player.getBoundingBox().deflate(.001).getYsize() + 1;
            test.assertTrue(Math.abs(player.getFluidTypeHeight(water) - capped) < 1E-9
                            && player.getDeltaMovement().equals(Vec3.ZERO),
                    "The shared adapter lost the held Rilgar height cap or invented a current");

            for (var dry : new Vec3[]{feet.add(0, 3, 0), feet.add(0, -8, 0), feet.add(0, 0, 2)}) {
                player.setPos(dry);
                player.baseTick();
                test.assertTrue(!player.isInWater() && !player.isEyeInFluid(FluidTags.WATER)
                                && player.isFree(0, 0, 0),
                        "Above-surface, below-bed or off-shore space took virtual water: " + dry);
            }

            player.setPos(feet.add(0, -2.5, 0));
            var eyeBlock = BlockPos.containing(player.getEyePosition());
            level.setBlockAndUpdate(eyeBlock, Blocks.LAVA.defaultBlockState());
            player.setShiftKeyDown(true);
            player.baseTick();
            test.assertTrue(player.isEyeInFluid(FluidTags.LAVA),
                    "Native eye fixture has " + level.getBlockState(eyeBlock) + " at " + player.getEyePosition());
            player.setShiftKeyDown(false);
            player.baseTick();
            test.assertTrue(player.isEyeInFluid(FluidTags.LAVA),
                    "Authored water overrode the native eye fluid with " + player.getEyeInFluidType());
            level.setBlockAndUpdate(eyeBlock, Blocks.AIR.defaultBlockState());

            player.setPos(feet);
            player.setShiftKeyDown(true);
            player.baseTick();
            test.assertTrue(!player.isInWater() && !player.isEyeInFluid(FluidTags.WATER)
                            && player.isFree(0, 0, 0),
                    "Source suppression did not cover body, eyes and swim exit");
            // Suppressing authored water must leave the native water path untouched.
            var nativeWater = player.blockPosition();
            level.setBlockAndUpdate(nativeWater, Blocks.WATER.defaultBlockState());
            player.baseTick();
            test.assertTrue(player.isInWater(), "Source suppression removed native water");
            level.setBlockAndUpdate(nativeWater, Blocks.AIR.defaultBlockState());

            player.setShiftKeyDown(false);
            player.setPos(feet.add(0, 1.8, 0));
            nativeWater = player.blockPosition();
            level.setBlockAndUpdate(nativeWater, Blocks.WATER.defaultBlockState());
            player.baseTick();
            test.assertTrue(player.getFluidTypeHeight(water) > .5, "Shallow authored water reduced native body depth");
            level.setBlockAndUpdate(nativeWater, Blocks.AIR.defaultBlockState());

            player.setPos(feet.add(0, -.2, 0));
            var boat = EntityType.BOAT.create(level);
            boat.setPos(feet);
            boat.setBoundingBox(boat.getBoundingBox().inflate(0, 2, 0));
            test.assertTrue(player.startRiding(boat, true) && basin.contains(player.getEyePosition()),
                    "Fixture boat did not overlap the authored-water eye witness");
            player.baseTick();
            test.assertTrue(!player.isEyeInFluid(FluidTags.WATER), "A dry boat failed to shield the eye");
            player.stopRiding();
            boat.discard();
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
        test.assertTrue(AuthoredWater.volume(level) == null, "Unload retained the exact level binding");
        player.setPos(feet);
        player.baseTick();
        test.assertTrue(!player.isInWater() && !player.isEyeInFluid(FluidTags.WATER) && player.isFree(0, 0, 0),
                "Unloaded level retained body or eye water state");
        test.succeed();
    }

    /**
     * Synthetic geometry at the published wet/dry coordinates; held Rilgar bfbb4bf1 / 5831bc2a
     * supplies the feet-only sampling, bounded column, epsilon and capped still-water result.
     */
    private static final class HeldBasin implements AuthoredWater.Volume {
        private static final double TOP = 20.25;
        private static final double BED = 13;

        @Override
        public @Nullable AuthoredWater.Contact contact(AABB body) {
            var center = body.getCenter();
            double depth = depth(new Vec3(center.x, body.minY, center.z));
            for (double x : new double[]{body.minX, body.maxX}) {
                for (double z : new double[]{body.minZ, body.maxZ}) {
                    depth = Math.max(depth, depth(new Vec3(x, body.minY, z)));
                }
            }
            return depth <= 0 ? null : new AuthoredWater.Contact(Math.min(body.getYsize() + 1, depth), Vec3.ZERO);
        }

        @Override
        public boolean contains(Vec3 point) {
            return depth(point) > 0;
        }

        private static double depth(Vec3 point) {
            return point.x >= -61 && point.x <= -60 && point.z >= -5.25 && point.z <= -4.25
                    && point.y >= Math.max(TOP - 12, BED - .001) && point.y < TOP - .001 ? TOP - point.y : 0;
        }
    }
}
