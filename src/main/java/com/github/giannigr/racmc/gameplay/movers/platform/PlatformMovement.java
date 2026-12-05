package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import net.minecraft.world.phys.Vec3;

/** Per-connection bridge between native movement input and server-committed deck displacement. */
public interface PlatformMovement {
    boolean canCarryOnPlatform();
    long recordPlatformStep(Vec3 displacement);
    void acknowledgePlatformStep(long sequence);
    default boolean hasPendingPlatformCarry() { return false; }
    boolean hasPlatformStep(long sequence);
    int platformTeleportId();

    default boolean canCarryOnPlatform(Scope scope) { return false; }
    default long recordPlatformStep(Scope scope, Vec3 displacement) {
        throw new UnsupportedOperationException("Connection has no scoped carry");
    }
    default boolean acknowledgePlatformStep(Scope scope, long sequence) { return false; }
    /** Corrects the owned FIFO head or resumes from its exact acknowledged vanilla retirement. */
    default boolean correctPlatformStep(Scope scope, long sequence) { return false; }
    default boolean hasPendingPlatformCarry(Scope scope) { return false; }
    default boolean hasPlatformStep(Scope scope, long sequence) { return false; }
}
