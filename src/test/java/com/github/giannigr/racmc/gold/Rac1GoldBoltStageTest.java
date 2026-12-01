package com.github.giannigr.racmc.gold;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltStageTest {
    @Test
    void fixedWindowIncludesLastFinishingBeatAndRecoveryNeverContinuesProtection() {
        int start = 10_000;
        var window = new Rac1GoldBoltStage.Window(start);
        assertFalse(window.active(start - 1));
        for (int tick = start; tick <= start + 132; tick++) {
            assertTrue(window.active(tick));
            assertFalse(window.canRestart(tick));
        }
        for (int tick = start + 133; tick <= start + 152; tick++) {
            assertFalse(window.active(tick));
            assertFalse(window.canRestart(tick));
        }
        assertFalse(window.active(start + 153));
        assertTrue(window.canRestart(start + 153));
    }

    @Test
    void elapsedTimingHandlesTheNativeCounterWrap() {
        int start = Integer.MAX_VALUE - 30;
        var window = new Rac1GoldBoltStage.Window(start);
        assertTrue(window.active(start + 132));
        assertFalse(window.active(start + 133));
        assertTrue(window.canRestart(start + 153));
    }

    @Test
    void walkingCanStageButFastVerticalOrNonfiniteMotionCannot() {
        assertTrue(Rac1GoldBoltStage.stableMotion(new Vec3(.22, -.0784, 0), 180));
        assertFalse(Rac1GoldBoltStage.stableMotion(new Vec3(0, .42, 0), 0));
        assertFalse(Rac1GoldBoltStage.stableMotion(new Vec3(2, 0, 0), 0));
        assertFalse(Rac1GoldBoltStage.stableMotion(new Vec3(Double.NaN, 0, 0), 0));
        assertFalse(Rac1GoldBoltStage.stableMotion(Vec3.ZERO, Float.NaN));
    }

    @Test
    void packetKeepsNativeLookAndGroundStateWithoutApplyingRequestedTranslation() {
        var feet = new Vec3(4.5, 65, -19.5);
        var packet = new ServerboundMovePlayerPacket.PosRot(12, 88, -100, 19, -62, false);
        var owned = Rac1GoldBoltStage.pinPosition(packet, feet, 1, 2, true);
        assertEquals(feet.x, owned.getX(0));
        assertEquals(feet.y, owned.getY(0));
        assertEquals(feet.z, owned.getZ(0));
        assertEquals(19, owned.getYRot(0));
        assertEquals(-62, owned.getXRot(0));
        assertTrue(owned.isOnGround());

        var positionOnly = new ServerboundMovePlayerPacket.Pos(12, 88, -100, false);
        var currentView = Rac1GoldBoltStage.pinPosition(positionOnly, feet, 1, 2, true);
        assertEquals(1, currentView.getYRot(0));
        assertEquals(2, currentView.getXRot(0));
    }
}
