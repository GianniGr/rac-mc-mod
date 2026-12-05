package com.github.giannigr.racmc.gameplay.race;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

/** Publishes a full scoped snapshot every tick and an empty snapshot on untrack. */
final class RaceAudience {
    private static final double MAX_DISTANCE_SQR = 80 * 80;

    interface Tracking {
        List<ServerPlayer> players(ServerLevel level, RaceScene.Racer racer);
    }

    private final BiConsumer<ServerPlayer, RaceScene> send;
    private final Tracking tracking;
    private long sequence;

    RaceAudience(BiConsumer<ServerPlayer, RaceScene> send) {
        this(send, RaceAudience::trackingPlayers);
    }

    RaceAudience(BiConsumer<ServerPlayer, RaceScene> send, Tracking tracking) {
        this.send = send;
        this.tracking = tracking;
    }

    void publish(ServerLevel level, UUID raceId, long elapsed, List<RaceScene.Racer> racers,
                 Map<ServerPlayer, List<RaceScene.Racer>> previous) {
        var current = new HashMap<ServerPlayer, List<RaceScene.Racer>>();
        for (var racer : racers) {
            for (var player : tracking.players(level, racer)) {
                if (player.serverLevel() == level && !player.isRemoved()
                        && player.distanceToSqr(racer.feet()) <= MAX_DISTANCE_SQR) {
                    current.computeIfAbsent(player, ignored -> new ArrayList<>()).add(racer);
                }
            }
        }
        long serial = ++sequence;
        long now = level.getGameTime();
        var dimension = level.dimension().location();
        var empty = new RaceScene(dimension, raceId, serial, now, (int) elapsed, List.of());
        for (var player : previous.keySet()) {
            if (player.serverLevel() == level && !player.isRemoved() && !current.containsKey(player)) {
                send.accept(player, empty);
            }
        }
        current.forEach((player, visible) -> send.accept(player,
                new RaceScene(dimension, raceId, serial, now, (int) elapsed, visible)));
        previous.clear();
        previous.putAll(current);
    }

    private static List<ServerPlayer> trackingPlayers(ServerLevel level, RaceScene.Racer racer) {
        var cache = level.getChunkSource();
        var chunk = new ChunkPos(BlockPos.containing(racer.feet()));
        if (cache.getChunkNow(chunk.x, chunk.z) == null) return List.of();
        if (racer.rival()) return cache.chunkMap.getPlayers(chunk, false);
        var board = level.getEntity(racer.boardId());
        if (board == null) return List.of();
        var players = new ArrayList<>(cache.chunkMap.getPlayersWatching(board));
        if (board.getFirstPassenger() instanceof ServerPlayer rider && !players.contains(rider)) players.add(rider);
        return players;
    }
}
