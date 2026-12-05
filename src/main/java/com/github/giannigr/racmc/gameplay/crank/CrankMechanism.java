package com.github.giannigr.racmc.gameplay.crank;

import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Synchronous validation on the level thread, before either feet or progress are committed. */
@FunctionalInterface
public interface CrankMechanism {
    /**
     * Validate the whole sweep from previous to proposed progress, including the operator's feet
     * path. Resolve only the candidate feet Y; XZ and normalized progress are all-or-nothing.
     * No side effects or chunk loads. Empty rejects the entire step. Null operator/motion means
     * only the linked targets are moving (rollback); return {@link Vec3#ZERO} to accept that step.
     * A latch uses identical progress endpoints and a motion from the approach to the grip ring.
     * Identical feet and progress validate current standing support; an obstruction in a future
     * pose should not reject this stationary check.
     */
    Optional<Vec3> tryApply(ServerLevel level, CrankPlacement placement, double previous, double proposed,
            ServerPlayer operator, Motion motion);

    record Motion(Vec3 fromFeet, Vec3 desiredFeet) {}
}
