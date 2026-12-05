package com.github.giannigr.racmc.presentation.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltPlaybackTest {
    @Test
    void duplicateTokensAndLateEndsDoNotReplayTheScene() {
        var client = new Rac1GoldBoltPlayback();
        assertFalse(client.acceptStage(0));
        assertTrue(client.acceptStage(24));
        assertFalse(client.acceptStage(24));
        client.endStage(23);
        assertFalse(client.acceptStage(23));
        client.endStage(25);
        assertFalse(client.acceptStage(25));
        assertTrue(client.acceptStage(26));
        assertFalse(client.banner(0));
    }

    @Test
    void contextChangeClearsBannerButOnlyReconnectResetsTheReplayWatermark() {
        var client = new Rac1GoldBoltPlayback();
        assertTrue(client.acceptStage(Long.MAX_VALUE));
        client.showBanner(14);
        client.clearBanner();
        assertFalse(client.banner(14));
        assertFalse(client.acceptStage(Long.MAX_VALUE));
        client.disconnect();
        assertFalse(client.banner(14));
        assertTrue(client.acceptStage(1));
    }

    @Test
    void fallbackAcknowledgementHasBoundedLifetime() {
        var client = new Rac1GoldBoltPlayback();
        client.showBanner(100);
        assertFalse(client.banner(99));
        assertTrue(client.banner(100));
        assertTrue(client.banner(2_000_000_099L));
        assertFalse(client.banner(2_000_000_100L));
        client.showBanner(5_000_000_100L);
        client.clearBanner();
        assertFalse(client.banner(5_000_000_100L));
    }

    @Test
    void lateReceiptSeeksAndTickCorrectionsCannotReplayOrExtendAuthoredTime() {
        assertEquals(26, Rac1GoldBoltStageClock.ageAtReceipt(100, 126));
        assertEquals(0, Rac1GoldBoltStageClock.ageAtReceipt(100, 98));
        assertEquals(132, Rac1GoldBoltStageClock.ageAtReceipt(100, 232));
        assertEquals(133, Rac1GoldBoltStageClock.ageAtReceipt(100, 233));
        assertEquals(133, Rac1GoldBoltStageClock.ageAtReceipt(0, Long.MAX_VALUE));
        assertEquals(133, Rac1GoldBoltStageClock.ageAtReceipt(-1, 200));
        var clock = new Rac1GoldBoltStageClock(100, 26);
        assertEquals(26.5f, clock.age(126, .5f));
        assertEquals(26.9f, clock.age(122, .9f), 1e-5f);
        assertEquals(30, clock.age(130, Float.NaN));
        assertEquals(133, clock.age(233, 0));
        assertEquals(133, clock.age(210, 0));
    }

    @Test
    void finishingBeatAndFallbackSurviveAStalledWorldClock() {
        var clock = new Rac1GoldBoltStageClock(100, 110);
        for (int i = 0; i < 23; i++) clock.tick();
        assertEquals(133, clock.age(205, 0));
        assertFalse(clock.timedOut());
        for (int i = 0; i < 9; i++) clock.tick();
        assertFalse(clock.timedOut());
        clock.tick();
        assertTrue(clock.timedOut());
    }

    @Test
    void inputIsNeutralWithoutChangingKeyMappingsAndSameAnchorCorrectionIsNotATeleport() {
        var input = new Input();
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = true;
        input.leftImpulse = -1;
        input.forwardImpulse = 1;
        Rac1GoldBoltClient.clearInput(input);
        assertEquals(0, input.leftImpulse);
        assertEquals(0, input.forwardImpulse);
        assertFalse(input.up || input.down || input.left || input.right || input.jumping || input.shiftKeyDown);
        var feet = new Vec3(200, 66, -13.5);
        assertTrue(Rac1GoldBoltClient.sameAnchor(feet, feet));
        assertTrue(Rac1GoldBoltClient.sameAnchor(feet, feet.add(1.0 / 1024, 0, 0)));
        assertFalse(Rac1GoldBoltClient.sameAnchor(feet, feet.add(0, 0, .125)));
        assertFalse(Rac1GoldBoltClient.movementLocked(null));
    }

    @Test
    void inputMixinUsesThePinnedNeoForgePlayerDescriptor() throws Exception {
        var nativeMethod = ClientHooks.class.getDeclaredMethod("onMovementInputUpdate", Player.class, Input.class);
        String target = "L" + ClientHooks.class.getName().replace('.', '/') + ";onMovementInputUpdate"
                + MethodType.methodType(nativeMethod.getReturnType(), nativeMethod.getParameterTypes()).descriptorString();
        try (var bytes = getClass().getResourceAsStream("mixin/GoldBoltLocalMovementMixin.class")) {
            assertNotNull(bytes);
            assertTrue(new String(bytes.readAllBytes(), StandardCharsets.ISO_8859_1).contains(target));
        }
    }
}
