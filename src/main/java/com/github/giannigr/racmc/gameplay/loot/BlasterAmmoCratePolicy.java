package com.github.giannigr.racmc.gameplay.loot;

/** Reviewed class-511 pickup-count draw, shared by all routed ammo types. */
public final class BlasterAmmoCratePolicy {
    public static final int UNITS_PER_PICKUP = com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy.BLASTER.pickupUnits();
    public static final int ROLL_BOUND = 5;

    private BlasterAmmoCratePolicy() {}

    public static int pickups(int roll) {
        if (roll < 0 || roll >= ROLL_BOUND) throw new IllegalArgumentException("Invalid ammo drop roll");
        return roll == 0 ? 2 : 1;
    }

    static int unitsForRoll(int roll, int bundleUnits) {
        return Math.multiplyExact(pickups(roll), bundleUnits);
    }

    static boolean fitsNativeStack(int bundleUnits, int maxStackSize) {
        // Admit a stock type only if either roll can fit in one ordinary stack.
        return bundleUnits > 0 && bundleUnits <= maxStackSize / 2;
    }
}
