package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Reconciles legacy tombstones even in loaded chunks outside the simulation distance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class Rac1GoldBoltChunkLoad {
    private static final Map<LevelChunk, List<BlockPos>> PENDING = new IdentityHashMap<>();

    private Rac1GoldBoltChunkLoad() {}

    @SubscribeEvent
    public static void load(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        // This event runs before full promotion. Inspect only the provided chunk; defer world mutation.
        var sites = chunk.getBlockEntitiesPos().stream()
                .filter(pos -> chunk.getBlockState(pos).getBlock() instanceof Rac1GoldBoltBlock).toList();
        if (!sites.isEmpty()) PENDING.put(chunk, sites);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        for (var chunk : new ArrayList<>(PENDING.keySet())) {
            if (!(chunk.getLevel() instanceof ServerLevel level) || level.getServer() != event.getServer()) continue;
            var pos = chunk.getPos();
            if (level.captureBlockSnapshots || level.restoringBlockSnapshots
                    || level.getChunkSource().getChunkNow(pos.x, pos.z) != chunk) continue;
            var sites = PENDING.remove(chunk);
            if (sites == null) continue;
            for (BlockPos site : sites) {
                var state = chunk.getBlockState(site);
                if (state.getBlock() instanceof Rac1GoldBoltBlock
                        && chunk.getBlockEntity(site) instanceof Rac1GoldBoltBlockEntity bolt) {
                    bolt.reconcile(level, chunk, state);
                }
            }
        }
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel && event.getChunk() instanceof LevelChunk chunk) {
            PENDING.remove(chunk);
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        PENDING.keySet().removeIf(chunk -> chunk.getLevel() instanceof ServerLevel level
                && level.getServer() == event.getServer());
    }
}
