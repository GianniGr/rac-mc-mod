package com.github.giannigr.racmc.content.bigal;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BigAlFacingTest {
    @Test void greetingUsesVisitorPositionAndKeepsIdleFacingForAZeroHorizontalOffset() {
        assertEquals(0f, BigAl.yawToward(new Vec3(0, 0, 2), 37f), 1e-5f);
        assertEquals(-90f, BigAl.yawToward(new Vec3(2, 0, 0), 37f));
        assertEquals(-180f, BigAl.yawToward(new Vec3(0, 0, -2), 37f));
        assertEquals(90f, BigAl.yawToward(new Vec3(-2, 0, 0), 37f));
        assertEquals(37f, BigAl.yawToward(new Vec3(0, 2, 0), 37f));
    }

    @Test void sharedTurnCrossesTheYawSeamAndSettlesAtTheGreetingFacing() {
        assertEquals(170f, BigAl.turnFacing(170f, -170f, -1), 1e-5f);
        assertEquals(179f, BigAl.turnFacing(170f, -170f, 4.5f), 1e-5f);
        assertEquals(-179f, BigAl.turnFacing(170f, -170f, 5.5f), 1e-5f);
        assertEquals(-170f, BigAl.turnFacing(170f, -170f, 10), 1e-5f);
        assertEquals(-170f, BigAl.turnFacing(170f, -170f, 24), 1e-5f);
    }
}
