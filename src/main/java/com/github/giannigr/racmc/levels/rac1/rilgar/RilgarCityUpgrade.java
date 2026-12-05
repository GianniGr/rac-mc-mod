package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.Codec;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** One-time extension of untouched feature cells in already generated Rilgar chunks. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarCityUpgrade {
    private static final int CHUNKS_PER_TICK = 8;
    private static final int LOADING_RETRY_TICKS = 5;
    private static final int OCCUPIED_RETRY_TICKS = 20;
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, RacMcConstants.MOD_ID);
    private static final Supplier<AttachmentType<Boolean>> PROCESSED = ATTACHMENTS.register(
            "rilgar_city_extension_processed", () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL).build());
    private static final Map<ServerLevel, LinkedHashMap<ChunkPos, Long>> PENDING = new IdentityHashMap<>();

    private RilgarCityUpgrade() {}

    public static void register(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    static void generated(ChunkAccess chunk) {
        if (RilgarCityTerrain.hasFeatures(chunk.getPos())) chunk.setData(PROCESSED, true);
    }

    /** Availability only; callers still have to check the actual blocks and occupants. */
    public static boolean settled(ServerLevel level, LevelChunk chunk) {
        return !RilgarRaceCourse.LEVEL.equals(level.dimension())
                || (level.getChunkSource().getGenerator() instanceof RilgarTrackGenerator generator
                    && generator.usesOriginalCollision())
                || !RilgarCityTerrain.hasFeatures(chunk.getPos()) || chunk.hasData(PROCESSED);
    }

    @SubscribeEvent
    public static void loaded(ChunkEvent.Load event) {
        // The load event precedes FULL promotion. Only queue coordinates; never request or retain a chunk.
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk
                && !settled(level, chunk)) {
            PENDING.computeIfAbsent(level, key -> new LinkedHashMap<>()).put(chunk.getPos(), 0L);
        }
    }

    @SubscribeEvent
    public static void unloaded(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var pending = PENDING.get(level);
            if (pending != null && event.getChunk() instanceof LevelChunk) pending.remove(event.getChunk().getPos());
        }
    }

    @SubscribeEvent
    public static void levelUnloaded(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) PENDING.remove(level);
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var pending = PENDING.get(level);
        if (pending == null) return;
        long now = level.getGameTime();
        int budget = Math.min(CHUNKS_PER_TICK, pending.size());
        for (int i = 0; i < budget && !pending.isEmpty(); i++) {
            var entry = pending.pollFirstEntry();
            var pos = entry.getKey();
            if (entry.getValue() > now) {
                pending.putIfAbsent(pos, entry.getValue());
                continue;
            }
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                    || !level.areEntitiesLoaded(pos.toLong())) {
                pending.putIfAbsent(pos, now + LOADING_RETRY_TICKS);
            } else if (!settled(level, chunk) && !extend(level, chunk)) {
                pending.putIfAbsent(pos, now + OCCUPIED_RETRY_TICKS);
            }
        }
        if (pending.isEmpty()) PENDING.remove(level);
    }

    private static boolean extend(ServerLevel level, LevelChunk chunk) {
        var cells = RilgarCityTerrain.cells(chunk.getPos());
        // A nonempty feature cell means this chunk's extension is unsafe as a whole; in particular
        // never install only part of a retaining wall. Empty cells outside the feature are irrelevant.
        if (!cells.isEmpty() && cells.keySet().stream().allMatch(pos -> chunk.getBlockState(pos).isAir())) {
            var pos = chunk.getPos();
            var volume = new AABB(pos.getMinBlockX(), 16, pos.getMinBlockZ(),
                    pos.getMaxBlockX() + 1, 108, pos.getMaxBlockZ() + 1);
            var occupants = level.getEntitiesOfClass(Entity.class, volume, entity -> entity.isAlive() && !entity.isSpectator());
            if (occupants.stream().anyMatch(entity -> cells.keySet().stream()
                    .anyMatch(cell -> entity.getBoundingBox().intersects(new AABB(cell))))) {
                return false;
            }
            // Install solid containment before any water. Avoid cascaded neighbor updates or chunk loads.
            int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            cells.forEach((cell, state) -> {
                if (state.getFluidState().isEmpty()) level.setBlock(cell, state, flags);
            });
            cells.forEach((cell, state) -> {
                if (!state.getFluidState().isEmpty()) level.setBlock(cell, state, flags);
            });
        }
        // This is a migration decision, not an integrity repair: later edits and removals stay saved.
        chunk.setData(PROCESSED, true);
        chunk.setUnsaved(true);
        return true;
    }
}
