package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.gameplay.weapons.Rac1DamageConversion;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DevastatorRulesTest {
    @Test void drawCueCrossingsPrecedeTheReadyThreshold() {
        var clock = new DevastatorTiming();
        assertEquals(1, DevastatorTiming.EQUIP_FIRST_TICK);
        assertEquals(6, DevastatorTiming.EQUIP_SECOND_TICK);
        for (long now = 40; now < 48; now++) assertFalse(clock.canAttempt(now, 40));
        assertTrue(clock.canAttempt(48, 40));
    }

    @Test void acceptedOrDryAttemptLocksOutEveryPullAndEquipUntilTheNextInterval() {
        var clock = new DevastatorTiming();
        clock.beginAttempt(48);
        clock.lockout(48);
        assertFalse(clock.canAttempt(48, 40));
        assertFalse(clock.canAttempt(59, 49)); // new equip was already ready
        assertTrue(clock.canAttempt(60, 49));
        assertFalse(clock.canAttempt(60, 55)); // later replacement has its own readiness
        assertTrue(clock.canAttempt(63, 55));
        assertTrue(new DevastatorTiming().canAttempt(48, 40)); // separate shooter
    }

    @Test void refusedAdmissionCanRetryWithoutInventingACooldownOrRepeatingTheSameTick() {
        var clock = new DevastatorTiming();
        clock.beginAttempt(48);
        assertFalse(clock.canAttempt(48, 40));
        assertFalse(clock.canAttempt(49, 40));
        assertTrue(clock.canAttempt(50, 40));
    }

    @Test void rocketAcceleratesAndTurnsAtMostEighteenDegreesPerTick() {
        var initial = new Vec3(0, 0, DevastatorFlight.INITIAL_SPEED);
        var straight = DevastatorFlight.stepVelocity(initial, null);
        assertEquals(1 - (2.0 / 3.0) * Math.pow(.9, 3), straight.z, 1e-12);
        var turned = DevastatorFlight.stepVelocity(initial, new Vec3(1, 0, 0));
        assertEquals(straight.length(), turned.length(), 1e-12);
        assertEquals(18, Math.toDegrees(Math.acos(turned.normalize().dot(initial.normalize()))), 1e-9);
        var unguided = DevastatorFlight.stepVelocity(turned, null);
        assertEquals(1, unguided.normalize().dot(turned.normalize()), 1e-12);
        assertTrue(unguided.length() > turned.length());
        assertTrue(unguided.length() < 1);
    }

    @Test void originalThreeDamageConvertsOnceWithExplicitDevastatorBoost() {
        assertEquals(22.5F, Rac1DamageConversion.rawHp(3));
        assertEquals(18.75F, Rac1DamageConversion.rawHp(3, 1.25F));
    }
}
