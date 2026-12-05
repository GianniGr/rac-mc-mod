package com.github.giannigr.racmc.gameplay.weapons.tesla;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TeslaClawClockTest {
    @Test void warmupAndDuplicateUseCallbacksCannotSpendEarly() {
        var clock = new TeslaClawClock(100);
        for (long time = 100; time <= 105; time++) assertFalse(clock.update(time));
        assertTrue(clock.update(106));
        assertEquals(0, clock.step());
        assertFalse(clock.update(106));
        assertFalse(clock.update(105));
    }

    @Test void theTenCountIntervalDoesNotRoundEveryRoundToFourMinecraftTicks() {
        var clock = new TeslaClawClock(0);
        var paidCounts = new ArrayList<Integer>();
        for (int tick = 6; tick < 26; tick++) {
            assertTrue(clock.update(tick));
            int wake = clock.step();
            if (wake >= 0) paidCounts.add(3 * (tick - 6) + wake);
        }
        assertEquals(List.of(0, 10, 20, 30, 40, 50), paidCounts);
    }

    @Test void releaseResetsVisibleReachButDoesNotReprimeTheAmmoOrHitGuard() {
        var clock = new TeslaClawClock(0);
        assertTrue(clock.update(6));
        assertEquals(0, clock.step());
        assertTrue(clock.targetReady());
        clock.guardTarget();
        clock.resetBeam();
        assertEquals(.8, clock.reach(), 0.00001);
        clock.equip(94); // another stack uses the same player's cadence and target guard
        assertFalse(clock.update(99));
        assertTrue(clock.update(100));
        assertEquals(-1, clock.step());
        int wakes = 0;
        for (int tick = 101; tick < 125 && wakes < 5; tick++) {
            assertTrue(clock.update(tick));
            if (clock.step() >= 0) wakes++;
            assertEquals(wakes == 5, clock.targetReady());
            assertTrue(clock.reach() > .8 && clock.reach() < 12);
        }
        assertEquals(5, wakes);
    }

    @Test void activeWireRangeIsFiniteAndBoundedBeforeItCanEnterClientState() {
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var owner = new java.util.UUID(1, 2);
        var kind = TeslaClawNetwork.Kind.BEAM;
        assertDoesNotThrow(() -> new TeslaClawNetwork.Frame(1, owner, dimension, kind, Vec3.ZERO, new Vec3(20, 0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new TeslaClawNetwork.Frame(1, owner, dimension, kind, Vec3.ZERO, new Vec3(21, 0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new TeslaClawNetwork.Frame(1, owner, dimension, kind, Vec3.ZERO, new Vec3(Double.NaN, 0, 0)));
        assertEquals(15, TeslaClawUse.CONTACT_HP);
    }
}
