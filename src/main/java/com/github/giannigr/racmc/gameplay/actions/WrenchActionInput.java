package com.github.giannigr.racmc.gameplay.actions;

/** The crosshair selects native mining priority; it never tells the server what to hit. */
public final class WrenchActionInput {
    private WrenchActionInput() {}
    public enum Target { MISS, ENTITY, BLOCK, CRATE, UTILITY_ENTITY }
    public enum Route { NATIVE, SLAM, THROW, GROUND }

    public static Route route(boolean available, boolean grounded, boolean crouching,
            int airborneTicks, boolean descending, double clearance, Target observedTarget) {
        return route(available, false, grounded, crouching, airborneTicks, descending,
                clearance, observedTarget);
    }

    public static Route route(boolean available, boolean groundAvailable, boolean grounded,
            boolean crouching, int airborneTicks, boolean descending, double clearance, Target observedTarget) {
        if (observedTarget == null || !Double.isFinite(clearance)) {
            throw new IllegalArgumentException("Invalid input observation");
        }
        if (crouching) return available ? Route.THROW : Route.NATIVE;
        if (grounded) return groundAvailable && observedTarget != Target.BLOCK
                && observedTarget != Target.UTILITY_ENTITY
                ? Route.GROUND : Route.NATIVE;
        // Original near-ground/state-age eligibility remains; no crosshair/entity requirement.
        return available && airborneTicks >= 4 && clearance >= (descending ? 0.57 : 0.1)
                ? Route.SLAM : Route.NATIVE;
    }
}
