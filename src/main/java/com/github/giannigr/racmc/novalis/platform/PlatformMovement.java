package com.github.giannigr.racmc.novalis.platform;

import net.minecraft.world.phys.Vec3;

/** Per-connection bridge between native movement input and server-committed deck displacement. */
public interface PlatformMovement {
    boolean canCarryOnPlatform();
    long recordPlatformStep(Vec3 displacement);
    void acknowledgePlatformStep(long sequence);
    default boolean hasPendingPlatformCarry() { return false; }
    boolean hasPlatformStep(long sequence);
    int platformTeleportId();
}
