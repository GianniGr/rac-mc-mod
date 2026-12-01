package com.github.giannigr.racmc.worldgen;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.block.RacMcBlocks;
import com.github.giannigr.racmc.worldgen.StructureSupplyPlan.Cell;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Generation writes metadata only. The existing supplies queue consumes each destination's work after FULL. */
public final class NaturalGoldBolts {
    private static final long STRUCTURE_SALT = 0x676f6c645f737431L;
    private static final long CAVE_SALT = 0x676f6c645f637631L;
    // Matches the vanilla reference resolver's radius; destinations outside it cannot see this start.
    private static final int REFERENCE_RADIUS = 8;
    private static final Codec<ChunkPos> CHUNK_POS_CODEC = Codec.LONG.xmap(ChunkPos::new, ChunkPos::toLong);

    record StructureSite(ResourceLocation id, ChunkPos origin, List<BoundingBox> pieces) {
        static final Codec<StructureSite> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(StructureSite::id),
                CHUNK_POS_CODEC.fieldOf("origin").forGetter(StructureSite::origin),
                BoundingBox.CODEC.listOf().fieldOf("pieces").forGetter(StructureSite::pieces)
        ).apply(instance, StructureSite::new));
    }

    record Pending(boolean cave, List<StructureSite> structures) {
        static final Pending NONE = new Pending(false, List.of());
        static final Codec<Pending> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("cave").forGetter(Pending::cave),
                StructureSite.CODEC.listOf().fieldOf("structures").forGetter(Pending::structures)
        ).apply(instance, Pending::new));
    }

    private static Supplier<AttachmentType<Boolean>> freshChunkType;
    private static Supplier<AttachmentType<Pending>> pendingType;

    private NaturalGoldBolts() {}

    static void register(DeferredRegister<AttachmentType<?>> attachments) {
        freshChunkType = attachments.register("fresh_natural_gold_bolt_chunk", () -> AttachmentType.builder(() -> false)
                .serialize(Codec.BOOL).build());
        pendingType = attachments.register("pending_natural_gold_bolts", () -> AttachmentType.builder(() -> Pending.NONE)
                .serialize(Pending.CODEC).build());
    }

    static void structureStartsGenerated(ServerLevel level, ChunkAccess chunk) {
        if (!newGeneration(level, chunk, ChunkStatus.STRUCTURE_STARTS)) return;
        // Presence is the generation-era stamp, including for a chunk that lost its cave roll.
        chunk.setData(freshChunkType.get(), caveRoll(level.getSeed(), chunk.getPos()));
        if (level.getServer().getWorldData().worldGenOptions().generateStructures()) {
            var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            chunk.getAllStarts().forEach((type, start) -> {
                if (!start.isValid() || !start.getChunkPos().equals(chunk.getPos())) return;
                var holder = registry.wrapAsHolder(type);
                if (!holder.is(StructureSupplies.ELIGIBLE)) return;
                holder.unwrapKey().ifPresent(key -> {
                    boolean village = holder.is(StructureSupplies.VILLAGES);
                    if (structureRoll(level.getSeed(), key.location(), chunk.getPos(), village)) {
                        ((NaturalGoldBoltStart) (Object) start).racmc$setGoldBoltDestination(destination(start, village));
                    }
                });
            });
        }
    }

    /** Read only the starts vanilla's FEATURES task already depends on, including their winning destination. */
    public static void featuresGenerated(ServerLevel level, StaticCache2D<GenerationChunkHolder> cache,
                                         ChunkAccess chunk) {
        if (!newGeneration(level, chunk, ChunkStatus.FEATURES) || !chunk.hasData(freshChunkType.get())) return;
        boolean cave = Boolean.TRUE.equals(chunk.removeData(freshChunkType.get()));
        var references = chunk.getAllReferences();
        if (references.isEmpty() && chunk.getAllStarts().values().stream().noneMatch(StructureStart::isValid)) {
            if (cave) chunk.setData(pendingType.get(), new Pending(true, List.of()));
            return;
        }
        if (!level.getServer().getWorldData().worldGenOptions().generateStructures()) return;

        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var sites = new ArrayList<StructureSite>();
        references.forEach((type, origins) -> {
            var holder = registry.wrapAsHolder(type);
            if (!holder.is(StructureSupplies.ELIGIBLE)) return;
            var id = registry.getKey(type);
            if (id == null) return;
            for (long origin : origins) {
                ChunkPos startPos = new ChunkPos(origin);
                if (startPos.getChessboardDistance(chunk.getPos()) > REFERENCE_RADIUS) continue;
                ChunkAccess startChunk = startPos.equals(chunk.getPos()) ? chunk
                        : cache.get(startPos.x, startPos.z).getChunkIfPresentUnchecked(ChunkStatus.STRUCTURE_STARTS);
                var start = startChunk == null ? null : startChunk.getStartForStructure(type);
                if (start == null || !start.isValid()
                        || !chunk.getPos().equals(((NaturalGoldBoltStart) (Object) start).racmc$goldBoltDestination())) {
                    continue;
                }
                var pieces = start.getPieces().stream().map(piece -> piece.getBoundingBox())
                        .filter(box -> box.intersects(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ(),
                                chunk.getPos().getMaxBlockX(), chunk.getPos().getMaxBlockZ()))
                        .map(box -> new BoundingBox(box.minX(), box.minY(), box.minZ(),
                                box.maxX(), box.maxY(), box.maxZ())).toList();
                if (!pieces.isEmpty()) sites.add(new StructureSite(id, startPos, pieces));
            }
        });
        if (!sites.isEmpty()) {
            sites.sort(Comparator.comparing(StructureSite::id).thenComparingInt(site -> site.origin().x)
                    .thenComparingInt(site -> site.origin().z));
            chunk.setData(pendingType.get(), new Pending(false, List.copyOf(sites)));
        }
    }

    private static boolean newGeneration(ServerLevel level, ChunkAccess chunk, ChunkStatus stage) {
        return level.dimension() == Level.OVERWORLD && chunk.getPersistedStatus().isBefore(stage)
                && !chunk.isUpgrading() && !chunk.isOldNoiseGeneration();
    }

    private static ChunkPos destination(StructureStart start, boolean village) {
        ChunkPos destination = start.getChunkPos();
        int best = 0;
        for (var piece : start.getPieces()) {
            var box = piece.getBoundingBox();
            var center = new ChunkPos(box.getCenter());
            boolean building = village && piece instanceof PoolElementStructurePiece pool
                    && pool.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
            int score = footprintScore(box, center, building);
            if (score > best && center.getChessboardDistance(start.getChunkPos()) <= REFERENCE_RADIUS) {
                best = score;
                destination = center;
            }
        }
        return destination;
    }

    static int footprintScore(BoundingBox box, ChunkPos chunk, boolean villageBuilding) {
        int width = usableSpan(box.minX(), box.maxX(), chunk.getMinBlockX());
        int length = usableSpan(box.minZ(), box.maxZ(), chunk.getMinBlockZ());
        if (width <= 0 || length <= 0) return 0;
        // A roomy building chunk is more promising than a street, field or bell platform.
        int building = villageBuilding && width >= 3 && length >= 3 && box.getYSpan() >= 4 ? 1024 : 0;
        return building + width * length * Math.min(7, box.getYSpan());
    }

    private static int usableSpan(int min, int max, int chunkMin) {
        return Math.min(max, chunkMin + 13) - Math.max(min, chunkMin + 2) + 1;
    }

    static boolean structureRoll(long seed, ResourceLocation id, ChunkPos origin, boolean village) {
        return new SplittableRandom(StructureSupplyPlan.seededKey(seed, id.toString(), origin.x, origin.z)
                ^ STRUCTURE_SALT).nextInt(100) < (village ? 1 : 5);
    }

    static boolean caveRoll(long seed, ChunkPos chunk) {
        return new SplittableRandom(StructureSupplyPlan.seededKey(seed, "", chunk.x, chunk.z)
                ^ CAVE_SALT).nextInt(128) == 0;
    }

    static boolean hasPending(LevelChunk chunk) {
        return chunk.hasData(pendingType.get());
    }

    static void place(ServerLevel level, LevelChunk chunk, Predicate<Cell> supplyReserved) {
        // Removal and all writes share this chunk save. A missing site or failed write is final.
        if (!hasPending(chunk)) return;
        var pending = chunk.removeData(pendingType.get());
        var terrain = new NaturalGoldBoltSites.ChunkTerrain(chunk);
        var placed = new ArrayList<Cell>();
        Predicate<Cell> reserved = cell -> supplyReserved.test(cell) || placed.stream().anyMatch(other ->
                Math.abs(other.x() - cell.x()) <= 2 && Math.abs(other.y() - cell.y()) <= 2
                        && Math.abs(other.z() - cell.z()) <= 2);
        for (var site : pending.structures()) {
            Cell cell = NaturalGoldBoltSites.structure(terrain, chunk.getPos(), site.pieces(), reserved);
            if (write(level, terrain, cell)) placed.add(cell);
        }
        if (pending.cave()) write(level, terrain, NaturalGoldBoltSites.cave(terrain, reserved));
    }

    private static boolean write(ServerLevel level, NaturalGoldBoltSites.ChunkTerrain terrain, Cell cell) {
        if (cell == null) return false;
        var pos = terrain.worldPos(cell);
        return terrain.air(cell) && level.setBlock(pos, RacMcBlocks.GOLD_BOLT.get().defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
}
