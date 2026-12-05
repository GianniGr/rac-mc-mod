package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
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
        var eligible = java.util.Arrays.stream(Rac1AmmoPolicy.values()).filter(Rac1AmmoPolicy::ordinaryCrate).toList();
        assertEquals(java.util.List.of(Rac1AmmoPolicy.BLASTER, Rac1AmmoPolicy.BOMB_GLOVE, Rac1AmmoPolicy.DEVASTATOR,
                Rac1AmmoPolicy.PYROCITOR, Rac1AmmoPolicy.TESLA_CLAW, Rac1AmmoPolicy.MINE_GLOVE,
                Rac1AmmoPolicy.GLOVE_OF_DOOM, Rac1AmmoPolicy.DECOY_GLOVE, Rac1AmmoPolicy.DRONE_DEVICE,
                Rac1AmmoPolicy.VISIBOMB_GUN), eligible);
        for (var stock : eligible) {
            int maxStackSize = stock.ammo().orElseThrow().getDefaultMaxStackSize();
            assertTrue(BlasterAmmoCratePolicy.fitsNativeStack(stock.pickupUnits(), maxStackSize), stock.name());
            assertPayouts(stock.pickupUnits(), stock.pickupUnits(), 2 * stock.pickupUnits());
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
