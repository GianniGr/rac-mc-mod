package com.github.giannigr.racmc.loot;

import com.github.giannigr.racmc.item.weapon.Rac1AmmoPolicy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlasterAmmoCratePolicyTest {
    @Test
    void uniformFiveWayRollProducesOneDoubleAndFourSingleBundles() {
        assertEquals(5, BlasterAmmoCratePolicy.ROLL_BOUND);
        assertPayouts(Rac1AmmoPolicy.BLASTER.pickupUnits(), 25, 50);
        assertPayouts(Rac1AmmoPolicy.BOMB_GLOVE.pickupUnits(), 3, 6);
        assertPayouts(2, 2, 4);
        assertPayouts(20, 20, 40);
        assertThrows(IllegalArgumentException.class, () -> BlasterAmmoCratePolicy.unitsForRoll(-1, 25));
        assertThrows(IllegalArgumentException.class, () -> BlasterAmmoCratePolicy.unitsForRoll(5, 25));
    }

    @Test
    void admissionRequiresBothRollsToFitTheNativeStack() {
        for (var stock : Rac1AmmoPolicy.values()) {
            int maxStackSize = stock.ammo().orElseThrow().getDefaultMaxStackSize();
            assertTrue(BlasterAmmoCratePolicy.fitsNativeStack(stock.pickupUnits(), maxStackSize), stock.name());
        }
        assertTrue(BlasterAmmoCratePolicy.fitsNativeStack(32, 64));
        assertTrue(BlasterAmmoCratePolicy.fitsNativeStack(3, 6));
        assertFalse(BlasterAmmoCratePolicy.fitsNativeStack(3, 5));
        assertFalse(BlasterAmmoCratePolicy.fitsNativeStack(33, 64));
        assertFalse(BlasterAmmoCratePolicy.fitsNativeStack(Integer.MAX_VALUE, 64));
        assertFalse(BlasterAmmoCratePolicy.fitsNativeStack(0, 64));
        assertFalse(BlasterAmmoCratePolicy.fitsNativeStack(-1, 64));
    }

    private static void assertPayouts(int bundle, int single, int doubleBundle) {
        assertEquals(doubleBundle, BlasterAmmoCratePolicy.unitsForRoll(0, bundle));
        for (int roll = 1; roll < BlasterAmmoCratePolicy.ROLL_BOUND; roll++) {
            assertEquals(single, BlasterAmmoCratePolicy.unitsForRoll(roll, bundle));
        }
    }
}
