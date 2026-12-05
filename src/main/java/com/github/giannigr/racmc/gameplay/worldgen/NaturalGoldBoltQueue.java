package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltDecisions.Finding;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltDecisions.Key;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltDecisions.Progress;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.ChunkTerrain;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltStart.Search;
import com.github.giannigr.racmc.gameplay.worldgen.StructureSupplyPlan.Cell;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

/** Watches ordinary FULL arrivals. Persistent progress is activated only by a loaded candidate offer. */
final class NaturalGoldBoltQueue {
    private static final int CANDIDATES_PER_TICK = 2;
    private static final Map<ServerLevel, NaturalGoldBoltQueue> LEVELS = new HashMap<>();
    private final Map<Key, Active> starts = new HashMap<>();
    private final Map<ChunkPos, Set<Key>> watching = new HashMap<>();
    private final Set<Key> ready = new LinkedHashSet<>();

    private record Active(Search search, Map<ChunkPos, LevelChunk> supporters) {}

    private NaturalGoldBoltQueue() {}

    static boolean observes(ServerLevel level, ChunkPos pos) {
        var state = LEVELS.get(level);
        return state != null && state.watching.containsKey(pos);
    }

    static void offer(ServerLevel level, LevelChunk chunk) {
        var queue = LEVELS.computeIfAbsent(level, unused -> new NaturalGoldBoltQueue());
        for (var site : NaturalGoldBolts.pending(chunk).structures()) {
            var key = site.key();
            var progress = NaturalGoldBoltDecisions.get(level, key).progress(key);
            if (progress.durable && (progress.spent || progress.choice.pos() == null
                    || !chunk.getPos().equals(new ChunkPos(progress.choice.pos())))) {
                NaturalGoldBolts.discard(chunk, key);
                continue;
            }
            var active = queue.starts.computeIfAbsent(key, unused -> {
                footprint(site.search()).forEach(pos -> queue.watching
                        .computeIfAbsent(pos, ignored -> new LinkedHashSet<>()).add(key));
                return new Active(site.search(), new HashMap<>());
            });
            active.supporters().put(chunk.getPos(), chunk);
            queue.ready.add(key);
        }
    }

    static void available(ServerLevel level, ChunkPos pos) {
        var state = LEVELS.get(level);
        if (state != null) state.ready.addAll(state.watching.getOrDefault(pos, Set.of()));
    }

    static void unloaded(ServerLevel level, LevelChunk chunk) {
        var state = LEVELS.get(level);
        if (state == null) return;
        var pos = chunk.getPos();
        for (var key : List.copyOf(state.watching.getOrDefault(pos, Set.of()))) {
            var active = state.starts.get(key);
            if (active.supporters().remove(pos, chunk) && active.supporters().isEmpty()) state.stop(key, active);
        }
    }

    static void unloadLevel(ServerLevel level) {
        LEVELS.remove(level);
    }

    static void tick(ServerLevel level) {
        var queue = LEVELS.get(level);
        if (queue == null) return;
        int budget = Math.min(CANDIDATES_PER_TICK, queue.ready.size());
        for (int i = 0; i < budget && !queue.ready.isEmpty(); i++) {
            var next = queue.ready.iterator();
            Key key = next.next();
            next.remove();
            if (queue.advance(level, key, queue.starts.get(key))) queue.ready.add(key);
        }
    }

    private boolean advance(ServerLevel level, Key key, Active active) {
        var data = NaturalGoldBoltDecisions.get(level, key);
        var progress = data.progress(key);
        if (progress.choice == null) {
            boolean evaluated = evaluate(level, key, active.search(), progress);
            if (evaluated) data.setDirty();
            Finding choice = progress.decide(active.search());
            if (choice == null) return evaluated;
            data.choose(progress, choice);
        }
        apply(level, key, active, data, progress);
        return false;
    }

    private static boolean evaluate(ServerLevel level, Key key, Search search, Progress progress) {
        for (var pos : search.chunks()) {
            if (progress.findings.containsKey(pos)) continue;
            var chunk = readyChunk(level, pos);
            if (chunk == null) continue;
            var offer = matching(chunk, key);
            if (offer == null) {
                // A decorated legacy chunk (or a chunk without this start's offer) is never a target.
                progress.findings.put(pos, Finding.NONE);
                return true;
            }
            var region = region(level, pos);
            if (region == null) continue;
            var terrain = new ChunkTerrain(chunk, region);
            var result = NaturalGoldBoltSites.structure(terrain, pos, offer.pieces(), NaturalGoldBolts.reservations(chunk));
            var report = switch (result.kind()) {
                case NONE -> Finding.NONE;
                case INCOMPLETE -> Finding.INCOMPLETE;
                default -> new Finding(result.kind(), terrain.worldPos(result.cell()));
            };
            progress.findings.put(pos, report);
            return true;
        }
        return false;
    }

    private void apply(ServerLevel level, Key key, Active active, NaturalGoldBoltDecisions data, Progress progress) {
        var choice = progress.choice;
        var target = progress.spent || choice.pos() == null ? null : new ChunkPos(choice.pos());
        var region = target != null && active.supporters().containsKey(target) ? region(level, target) : null;
        Cell placement = null;
        if (region != null) {
            var chunk = region.get(target);
            var offer = matching(chunk, key);
            if (offer != null) {
                var point = choice.pos();
                var cell = new Cell(point.getX() & 15, point.getY(), point.getZ() & 15);
                var reserved = NaturalGoldBolts.reservations(chunk);
                var current = NaturalGoldBoltSites.structure(new ChunkTerrain(chunk, region), target, offer.pieces(),
                        candidate -> !candidate.equals(cell) || reserved.test(candidate));
                if (current.cell() != null && current.kind().ordinal() >= choice.kind().ordinal()) placement = cell;
            }
            // A crash between the decision checkpoint and chunk save can lose a bolt, but must
            // not place a second incarnation after a player could already have collected it.
            data.spend(progress);
        }
        if (!progress.durable) data.checkpoint(level, key);
        if (!progress.durable) return;

        var waitingFor = progress.spent ? null : target;
        for (var pos : List.copyOf(active.supporters().keySet())) {
            if (pos.equals(waitingFor)) continue;
            var chunk = readyChunk(level, pos);
            if (chunk != null) NaturalGoldBolts.discard(chunk, key);
            active.supporters().remove(pos);
        }
        if (region != null && placement != null) {
            NaturalGoldBolts.write(level, region.get(target), placement);
        }
        if (active.supporters().isEmpty()) stop(key, active);
    }

    private static NaturalGoldBolts.StructureSite matching(LevelChunk chunk, Key key) {
        return NaturalGoldBolts.pending(chunk).structures().stream()
                .filter(site -> site.key().equals(key)).findFirst().orElse(null);
    }

    private static Map<ChunkPos, LevelChunk> region(ServerLevel level, ChunkPos center) {
        var region = new HashMap<ChunkPos, LevelChunk>();
        for (int x = center.x - 1; x <= center.x + 1; x++) {
            for (int z = center.z - 1; z <= center.z + 1; z++) {
                var pos = new ChunkPos(x, z);
                var chunk = readyChunk(level, pos);
                if (chunk == null) return null;
                region.put(pos, chunk);
            }
        }
        return region;
    }

    private static LevelChunk readyChunk(ServerLevel level, ChunkPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        return chunk != null && !StructureSupplies.awaitingPlacement(chunk) ? chunk : null;
    }

    private static Set<ChunkPos> footprint(Search search) {
        var watched = new HashSet<ChunkPos>();
        for (var center : search.chunks()) ChunkPos.rangeClosed(center, 1).forEach(watched::add);
        return watched;
    }

    private void stop(Key key, Active active) {
        starts.remove(key);
        ready.remove(key);
        for (var pos : footprint(active.search())) {
            var keys = watching.get(pos);
            if (keys != null && keys.remove(key) && keys.isEmpty()) watching.remove(pos);
        }
    }
}
