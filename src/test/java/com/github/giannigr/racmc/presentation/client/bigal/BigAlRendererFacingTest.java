package com.github.giannigr.racmc.presentation.client.bigal;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BigAlRendererFacingTest {
    @Test void bothModelsFaceTheSameWorldDirectionAtEveryQuadrant() {
        for (float yaw : new float[] {0, 37, 90, -90, -143, 180}) {
            var forward = Vec3.directionFromRotation(0, yaw);
            var expected = new Vector3f((float) forward.x, 0, (float) forward.z);
            for (boolean original : new boolean[] {false, true}) {
                var poses = new PoseStack();
                BigAlRenderer.applyFacing(poses, yaw, original);
                var modelForward = original ? new Vector3f(1, 0, 0) : new Vector3f(0, 0, -1);
                var actual = poses.last().pose().transformDirection(modelForward);
                assertTrue(actual.equals(expected, 1e-4f),
                        () -> "yaw " + yaw + ", original " + original + ": " + actual + " vs " + expected);
            }
        }
    }
}
