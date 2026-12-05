package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class WaterworksSlideFixture {
    private WaterworksSlideFixture() {}

    public static void verify(GameTestHelper test, ServerLevel level) {
        var slide = WaterworksSlide.get(level);
        test.assertTrue(slide != null, "Waterworks paths were not attached");
        for (var mode : new GameType[]{GameType.CREATIVE, GameType.SURVIVAL}) {
            run(test, level, slide, mode, 0);
            run(test, level, slide, mode, 1);
        }
        var actor = actor(level, GameType.CREATIVE);
        var entry = slide.route().paths().getFirst().getFirst();
        land(level, actor, entry);
        test.assertTrue(!slide.advance(actor).equals(Vec3.ZERO), "Abort fixture failed to engage slide");
        actor.getAbilities().flying = true;
        var before = actor.position();
        test.assertTrue(slide.advance(actor).equals(Vec3.ZERO) && slide.activePath(actor) == -1
                && actor.position().equals(before), "Creative flight did not give control back");
        actor.getAbilities().flying = false;
        land(level, actor, entry);
        test.assertTrue(!slide.advance(actor).equals(Vec3.ZERO), "Spectator abort fixture failed to engage slide");
        actor.setGameMode(GameType.SPECTATOR);
        test.assertTrue(slide.advance(actor).equals(Vec3.ZERO) && slide.activePath(actor) == -1,
                "Spectator retained slide motion");
        actor.setGameMode(GameType.CREATIVE);
        actor.getAbilities().flying = false;
        land(level, actor, entry);
        double height = actor.getY();
        BlockPos wall = BlockPos.containing(actor.getX() + 1, height + .6, actor.getZ());
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        try {
            var start = actor.position();
            for (int tick = 0; tick < 16; tick++) slide.advance(actor);
            test.assertTrue(slide.activePath(actor) == -1 && actor.getX() > start.x && actor.getX() < wall.getX(),
                    "Slide entered or continued pushing at placed obstruction: " + actor.position());
        } finally {
            level.removeBlock(wall, false);
        }
        land(level, actor, slide.route().paths().getFirst().getLast());
        test.assertTrue(actor.onGround() && slide.surface(actor.position()) == 31, "Dry bypass witness was not grounded");
        for (int tick = 0; tick < 8; tick++) {
            actor.move(MoverType.SELF, new Vec3(-.12, -.04, 0));
            test.assertTrue(slide.advance(actor).equals(Vec3.ZERO), "Walking across dry ground acquired the slide");
        }
        var other = actor(level, GameType.SURVIVAL);
        enter(test, level, slide, actor, 0);
        enter(test, level, slide, other, 1);
        slide.advance(actor);
        slide.advance(other);
        test.assertTrue(slide.activePath(actor) == 0 && slide.activePath(other) == 1, "Two actors shared slide state");
        other.discard();
        actor.discard();
    }

    private static void run(GameTestHelper test, ServerLevel level, WaterworksSlide slide, GameType mode, int path) {
        var actor = actor(level, mode);
        var points = slide.route().paths().get(path);
        enter(test, level, slide, actor, path);
        test.assertTrue(!slide.advance(actor).equals(Vec3.ZERO) && slide.activePath(actor) == path,
                mode + " did not enter Waterworks path " + path + " at " + actor.position());
        test.assertTrue(WaterworksSlide.suppressBasinContact(actor), "Grounded chute was taking basin fluid physics");
        actor.baseTick();
        test.assertTrue(!actor.isInWater() && !actor.isEyeInFluid(FluidTags.WATER),
                "The grounded Waterworks handoff exposed virtual water to native entity state");
        int ticks = 1;
        boolean crossedType10 = false;
        while (slide.activePath(actor) >= 0 && ticks < 1500) {
            load(level, actor.position());
            slide.advance(actor);
            crossedType10 |= slide.surface(actor.position()) == 10;
            ticks++;
        }
        test.assertTrue(ticks < 1500 && actor.position().distanceTo(points.getLast()) < 2,
                mode + " Waterworks path " + path + " ended after " + ticks + " steps at " + actor.position());
        var released = actor.position();
        test.assertTrue(slide.advance(actor).equals(Vec3.ZERO) && released.equals(actor.position()),
                "Runout failed to restore ordinary movement");
        test.assertTrue(path != 0 || crossedType10, "The upper path never crossed the intervening surface");
        System.out.printf("Waterworks %s spline %d: %d collision-checked ticks to %s%n", mode, 43 + path, ticks, released);
        actor.discard();
    }

    private static void enter(GameTestHelper test, ServerLevel level, WaterworksSlide slide, ServerPlayer actor, int path) {
        var points = slide.route().paths().get(path);
        for (int i = 0; i < 4; i++) {
            for (double dx : new double[]{0, -.35, .35, -.7, .7}) {
                for (double dz : new double[]{0, -.35, .35, -.7, .7}) {
                    land(level, actor, points.get(i).add(dx, 0, dz));
                    var sample = slide.entry(actor);
                    if (sample != null && sample.path() == path) return;
                }
            }
        }
        test.fail("Could not find grounded rim contact for authored Waterworks path " + path);
    }

    static ServerPlayer actor(ServerLevel level, GameType mode) {
        var actor = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "waterworks-fixture"),
                ClientInformation.createDefault());
        actor.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                actor, CommonListenerCookie.createInitial(actor.getGameProfile(), false)) {
            @Override
            public boolean isAcceptingMessages() { return true; }
        };
        actor.setGameMode(mode);
        return actor;
    }

    static void land(ServerLevel level, ServerPlayer player, Vec3 point) {
        load(level, point);
        player.setPos(point.add(0, .7, 0));
        player.setDeltaMovement(Vec3.ZERO);
        player.move(MoverType.SELF, new Vec3(0, -1.5, 0));
    }

    static void load(ServerLevel level, Vec3 point) {
        var chunk = new net.minecraft.world.level.ChunkPos(BlockPos.containing(point));
        for (int x = chunk.x - 1; x <= chunk.x + 1; x++) {
            for (int z = chunk.z - 1; z <= chunk.z + 1; z++) level.getChunk(x, z);
        }
    }
}
