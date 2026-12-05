package com.github.giannigr.racmc.presentation.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class Rac1AmmoWorldPresentationTest {
    @Test
    void launchIsRepeatableMostlyVerticalAndReachableInEveryQuadrant() {
        var seed = RandomSource.create(1249);
        int quadrants = 0;
        double minUp = 100;
        double maxOut = 0;
        for (int i = 0; i < 256; i++) {
            Vec3 launch = Rac1CrateAmmoDrop.launch(seed).scale(20);
            assertTrue(launch.y >= 4 && launch.y < 6);
            assertTrue(launch.horizontalDistance() < 2.5);
            minUp = Math.min(minUp, launch.y);
            maxOut = Math.max(maxOut, launch.horizontalDistance());
            quadrants |= 1 << ((launch.x < 0 ? 1 : 0) | (launch.z < 0 ? 2 : 0));
        }
        assertTrue(minUp < 4.1 && maxOut > 2.4);
        assertEquals(15, quadrants);
        assertEquals(Rac1CrateAmmoDrop.launch(RandomSource.create(1249)),
                Rac1CrateAmmoDrop.launch(RandomSource.create(1249)));
    }

    @Test
    void groundAndTakeUseIndexedBaseAndPreserveHorizontalOrigin() {
        var mesh = new Rac1Mesh(new float[]{1, -2, 3, 5, 6, 9, -1, -2, 2, 0, -80, 0},
                new float[12], new float[8], new int[]{0, 1, 2}, new int[]{0});
        for (float scale : new float[]{1f, 0.3f, 1.2f}) {
            var pose = new PoseStack();
            Rac1AmmoGroundFit.of(mesh, 0.75f).apply(pose, scale);
            var foot = pose.last().pose().transformPosition(new Vector3f(1, -2, 3));
            assertEquals(0f, foot.y, 1e-6);
            assertEquals(0.75f * scale, foot.x, 1e-6);
            assertEquals(2.25f * scale, foot.z, 1e-6);
            var top = pose.last().pose().transformPosition(new Vector3f(5, 6, 9));
            assertEquals(6f * scale, top.y, 1e-6);
        }
    }

    @Test
    void takeGrowsThenRisesAndHomesToThePhysicalEndpoint() {
        var origin = new Vec3(3, 0.5, 4);
        var destination = origin.add(0.7, 0.9, 0.3);
        var motion = new Rac1AmmoTakeMotion(origin);
        assertEquals(origin, motion.sample().point());
        assertEquals(1.2f, motion.sample().scale());
        motion.tick(destination);
        var rising = motion.sample();
        assertEquals(0.3786, rising.point().y - origin.y, .03);
        assertTrue(rising.point().x > origin.x && rising.point().x - origin.x < 0.06);
        assertTrue(rising.scale() < 1.2f);
        assertFalse(motion.arrived());

        var movedDestination = destination.add(0.3, 0, 0);
        int ticks = 1;
        for (; ticks < 15 && !motion.arrived(); ticks++) {
            var previous = motion.sample();
            motion.tick(movedDestination);
            assertTrue(motion.sample().scale() <= previous.scale());
        }
        assertTrue(motion.arrived() && ticks >= 4 && ticks < 12);
        assertEquals(movedDestination, motion.sample().point());
        assertEquals(0f, motion.sample().scale());
    }

    @Test
    void observerWithoutCollectorEntityUsesTheServerBodyPoint() {
        var at = new Vec3(39.1, 63.5, -12.6);
        var body = at.add(-0.2, 0.9, 0.1);
        var message = new Rac1AmmoPresentationNetwork.Take(Rac1AmmoPresentationNetwork.Art.BOMB_GLOVE,
                ResourceLocation.withDefaultNamespace("overworld"), at, body, 204, UUID.randomUUID());
        assertEquals(body, Rac1AmmoPresentationClient.endpoint(message, null));
    }
}
