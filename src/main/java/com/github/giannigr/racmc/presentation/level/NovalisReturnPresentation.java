package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay.Status;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.concurrent.TimeUnit;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Covers the Gold Room return while that exact exterior visit has no usable draw. */
final class NovalisReturnPresentation {
    private static final long ATTACH_GAP = TimeUnit.SECONDS.toNanos(5);
    // Fall back to the native view if terrain preparation stalls or there is no drawable camera.
    private static final long MAX_COVER = TimeUnit.SECONDS.toNanos(15);
    private Object connection;
    private Object target;
    private long generation;
    private long lastRoom;
    private long attached;

    void observe(Object nextConnection, Object level, ResourceKey<Level> dimension, long mediaGeneration,
                 boolean mediaReady, long now) {
        if (!mediaReady || mediaGeneration != generation || nextConnection != null && connection != nextConnection) {
            clear();
        }
        if (!mediaReady) return;
        if (NovalisGoldRoom.LEVEL.equals(dimension) && nextConnection != null) {
            connection = nextConnection;
            generation = mediaGeneration;
            target = null;
            lastRoom = now;
        } else if (connection != null && target == null && now - lastRoom < ATTACH_GAP
                && (level == null || nextConnection == null)) {
            // Vanilla can briefly detach during the same connection's dimension transition.
        } else if (connection != null && nextConnection == connection && NovalisLevel.LEVEL.equals(dimension)) {
            if (target == null && now - lastRoom < ATTACH_GAP) {
                target = level;
                attached = now;
            } else if (target != level) {
                clear();
            }
        } else {
            clear();
        }
    }

    boolean covers(Object level, Status status, long now) {
        if (target == null || target != level) return false;
        if (status != Status.PREPARING || now - attached >= MAX_COVER) {
            clear();
            return false;
        }
        return true;
    }

    void clear() {
        connection = null;
        target = null;
    }
}
