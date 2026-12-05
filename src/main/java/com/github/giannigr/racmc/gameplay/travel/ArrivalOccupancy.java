package com.github.giannigr.racmc.gameplay.travel;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Loaded-only player occupancy and short-lived reservations for synchronous native transfers. */
public final class ArrivalOccupancy implements AutoCloseable {
    private static final List<ArrivalOccupancy> RESERVED = new ArrayList<>();

    private final ServerLevel level;
    private final ServerPlayer player;
    private final AABB body;

    private ArrivalOccupancy(ServerLevel level, ServerPlayer player, AABB body) {
        this.level = level;
        this.player = player;
        this.body = body;
    }

    public static synchronized boolean clear(ServerLevel level, ServerPlayer player, AABB body) {
        // The entity section index can lag behind a native dimension change.
        return level.players().stream().noneMatch(other -> other != player
                    && other.isAlive() && !other.isRemoved() && !other.isSpectator()
                    && body.intersects(other.getBoundingBox()))
                && RESERVED.stream().noneMatch(other -> other.level == level && other.player != player
                    && body.intersects(other.body));
    }

    public static synchronized @Nullable ArrivalOccupancy reserve(ServerLevel level, ServerPlayer player, AABB body) {
        if (!clear(level, player, body)) return null;
        var reservation = new ArrivalOccupancy(level, player, body);
        RESERVED.add(reservation);
        return reservation;
    }

    @Override
    public void close() {
        synchronized (ArrivalOccupancy.class) {
            RESERVED.remove(this);
        }
    }
}
