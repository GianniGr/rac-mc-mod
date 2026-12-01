package com.github.giannigr.racmc.worldgen;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.block.RacMcBlocks;
import com.github.giannigr.racmc.worldgen.NaturalGoldBoltStart.Search;
import com.github.giannigr.racmc.worldgen.StructureSupplyPlan.Cell;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Generation writes metadata only. The existing supplies queue consumes each destination's work after FULL. */
public final class NaturalGoldBolts {
    private static final long STRUCTURE_SALT = 0x676f6c645f737431L;
    private static final long CAVE_SALT = 0x676f6c645f637631L;
    // Matches the vanilla reference resolver's radius; destinations outside it cannot see this start.
    private static final int REFERENCE_RADIUS = 8;
    static final int MAX_PIECES = 1024;
    private static final Codec<NaturalGoldBoltSites.Piece> PIECE_CODEC = Codec.either(
            RecordCodecBuilder.<NaturalGoldBoltSites.Piece>create(
            instance -> instance.group(
                    BoundingBox.CODEC.fieldOf("bounds").forGetter(NaturalGoldBoltSites.Piece::bounds),
                    Codec.BOOL.fieldOf("room").forGetter(NaturalGoldBoltSites.Piece::allowsRoom),
                    Codec.BOOL.optionalFieldOf("building_floor", false).forGetter(NaturalGoldBoltSites.Piece::needsBuildingFloor)
            ).apply(instance, NaturalGoldBoltSites.Piece::new)), BoundingBox.CODEC).xmap(
                    piece -> piece.map(value -> value, box -> new NaturalGoldBoltSites.Piece(box, false)), Either::left);

    record StructureSite(ResourceLocation id, ChunkPos origin, List<NaturalGoldBoltSites.Piece> pieces, Search search) {
        static final Codec<StructureSite> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(StructureSite::id),
                NaturalGoldBoltStart.CHUNK_POS_CODEC.fieldOf("origin").forGetter(StructureSite::origin),
                PIECE_CODEC.sizeLimitedListOf(MAX_PIECES).fieldOf("pieces").forGetter(StructureSite::pieces),
                Search.CODEC.optionalFieldOf("search", Search.NONE).forGetter(StructureSite::search)
        ).apply(instance, StructureSite::new));

        NaturalGoldBoltDecisions.Key key() { return new NaturalGoldBoltDecisions.Key(id, origin); }
    }

    record Pending(boolean cave, List<StructureSite> structures, List<BlockPos> reservations) {
        static final Pending NONE = new Pending(false, List.of(), List.of());
        static final Codec<Pending> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("cave").forGetter(Pending::cave),
                StructureSite.CODEC.listOf().fieldOf("structures").forGetter(Pending::structures),
                BlockPos.CODEC.listOf().optionalFieldOf("reservations", List.of()).forGetter(Pending::reservations)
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
                        var search = search(start, village);
                        if (!search.chunks().isEmpty()) ((NaturalGoldBoltStart) (Object) start).racmc$setGoldBoltSearch(search);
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
            if (cave) chunk.setData(pendingType.get(), new Pending(true, List.of(), List.of()));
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
                if (start == null || !start.isValid()) continue;
                var search = ((NaturalGoldBoltStart) (Object) start).racmc$goldBoltSearch();
                if (search == null || !search.chunks().contains(chunk.getPos())) continue;
                boolean village = holder.is(StructureSupplies.VILLAGES);
                var pieces = new ArrayList<NaturalGoldBoltSites.Piece>();
                for (var piece : start.getPieces().stream().limit(MAX_PIECES).toList()) {
                    var box = piece.getBoundingBox();
                    if (footprintScore(box, chunk.getPos(), false) == 0) continue;
                    var bounds = new BoundingBox(box.minX(), box.minY(), box.minZ(),
                            box.maxX(), box.maxY(), box.maxZ());
                    pieces.add(new NaturalGoldBoltSites.Piece(bounds, !village || villageRoom(piece), village));
                }
                sites.add(new StructureSite(id, startPos, List.copyOf(pieces), search));
            }
        });
        if (!sites.isEmpty()) {
            sites.sort(Comparator.comparing(StructureSite::id).thenComparingInt(site -> site.origin().x)
                    .thenComparingInt(site -> site.origin().z));
            chunk.setData(pendingType.get(), new Pending(false, List.copyOf(sites), List.of()));
        }
    }

    private static boolean newGeneration(ServerLevel level, ChunkAccess chunk, ChunkStatus stage) {
        return level.dimension() == Level.OVERWORLD && chunk.getPersistedStatus().isBefore(stage)
                && !chunk.isUpgrading() && !chunk.isOldNoiseGeneration();
    }

    static Search search(StructureStart start, boolean village) {
        ChunkPos origin = start.getChunkPos();
        var ranks = new HashMap<ChunkPos, Integer>();
        var pieces = start.getPieces();
        for (var piece : pieces.stream().limit(MAX_PIECES).toList()) {
            var box = piece.getBoundingBox();
            boolean room = village && villageRoom(piece);
            for (int x = Math.max(origin.x - REFERENCE_RADIUS, box.minX() >> 4);
                     x <= Math.min(origin.x + REFERENCE_RADIUS, box.maxX() >> 4); x++) {
                for (int z = Math.max(origin.z - REFERENCE_RADIUS, box.minZ() >> 4);
                         z <= Math.min(origin.z + REFERENCE_RADIUS, box.maxZ() >> 4); z++) {
                    var chunk = new ChunkPos(x, z);
                    int score = footprintScore(box, chunk, room);
                    if (score > 0) ranks.merge(chunk, score, Math::max);
                }
            }
        }
        var ranked = ranks.entrySet().stream().sorted(Map.Entry.<ChunkPos, Integer>comparingByValue().reversed()
                .thenComparingInt(entry -> origin.getChessboardDistance(entry.getKey()))
                .thenComparingInt(entry -> entry.getKey().x).thenComparingInt(entry -> entry.getKey().z))
                .limit(NaturalGoldBoltStart.MAX_CHUNKS).map(Map.Entry::getKey).toList();
        return new Search(ranked, ranks.size() == ranked.size() && pieces.size() <= MAX_PIECES);
    }

    private static boolean villageRoom(StructurePiece piece) {
        return piece instanceof PoolElementStructurePiece pool && piece.getBoundingBox().getYSpan() >= 4
                && pool.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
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

    static Pending pending(LevelChunk chunk) {
        var pending = chunk.getExistingDataOrNull(pendingType.get());
        return pending == null ? Pending.NONE : pending;
    }

    static void suppliesReady(ServerLevel level, LevelChunk chunk, Set<Cell> supplyReserved) {
        var pending = pending(chunk);
        if (pending == Pending.NONE) return;
        var offers = pending.structures().stream().filter(site -> !site.search().chunks().isEmpty()).toList();
        var terrain = new NaturalGoldBoltSites.ChunkTerrain(chunk);
        if (offers.isEmpty()) {
            chunk.removeData(pendingType.get());
        } else if (!supplyReserved.isEmpty() || pending.cave() || offers.size() != pending.structures().size()) {
            var reservations = supplyReserved.isEmpty() ? pending.reservations()
                    : supplyReserved.stream().map(terrain::worldPos).sorted().toList();
            chunk.setData(pendingType.get(), new Pending(false, offers, reservations));
        }
        if (pending.cave() && offers.isEmpty()) write(level, chunk, NaturalGoldBoltSites.cave(terrain, supplyReserved::contains));
        if (!offers.isEmpty()) NaturalGoldBoltQueue.offer(level, chunk);
    }

    static void discard(LevelChunk chunk, NaturalGoldBoltDecisions.Key key) {
        var pending = pending(chunk);
        var remaining = pending.structures().stream().filter(site -> !site.key().equals(key)).toList();
        if (remaining.size() == pending.structures().size()) return;
        if (remaining.isEmpty()) chunk.removeData(pendingType.get());
        else chunk.setData(pendingType.get(), new Pending(false, remaining, pending.reservations()));
    }

    static Predicate<Cell> reservations(LevelChunk chunk) {
        var reserved = Set.copyOf(pending(chunk).reservations());
        var bolts = chunk.getBlockEntities().entrySet().stream()
                .filter(entry -> entry.getValue().getBlockState().is(RacMcBlocks.GOLD_BOLT.get()))
                .map(Map.Entry::getKey).toList();
        return cell -> {
            var pos = chunk.getPos().getBlockAt(cell.x(), cell.y(), cell.z());
            return reserved.contains(pos) || bolts.stream().anyMatch(bolt -> Math.abs(bolt.getX() - pos.getX()) <= 2
                    && Math.abs(bolt.getY() - pos.getY()) <= 2 && Math.abs(bolt.getZ() - pos.getZ()) <= 2);
        };
    }

    static boolean write(ServerLevel level, LevelChunk chunk, Cell cell) {
        if (cell == null) return false;
        var pos = chunk.getPos().getBlockAt(cell.x(), cell.y(), cell.z());
        return chunk.getBlockState(pos).isAir() && level.setBlock(pos, RacMcBlocks.GOLD_BOLT.get().defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
}
