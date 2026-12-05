package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltBlockEntity;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltDecisions.Key;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.ChunkTerrain;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.Kind;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.Piece;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltStart.Search;
import com.github.giannigr.racmc.gameplay.worldgen.StructureSupplyPlan.Cell;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Separate processes use the same scratch world to test native saves without a network listener. */
@GameTestHolder("racmc_natural_gold")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NaturalGoldBoltGameTests {
    private static final String SEARCH_TAG = "racmc:natural_gold_bolt_search";
    private static final ResourceLocation PLAINS_VILLAGE = ResourceLocation.withDefaultNamespace("village_plains");
    private static final ChunkPos VILLAGE_ORIGIN = new ChunkPos(-622, 664);
    private static final ChunkPos OLD_DESTINATION = new ChunkPos(-622, 662);
    private static final BlockPos KNOWN_ROOM = new BlockPos(-9955, 82, 10612);
    private static final BlockPos SELECTED_ROOM = new BlockPos(-9940, 74, 10660);
    private static final ChunkPos ROOM_CHUNK = new ChunkPos(KNOWN_ROOM);
    private static final ChunkPos OVERLAP = new ChunkPos(818, 987);
    private static final ChunkPos CAVE = new ChunkPos(-83, 37);
    private static final TicketType<ChunkPos> FIXTURE_TICKET =
            TicketType.create("racmc_natural_gold_fixture", Comparator.comparingLong(ChunkPos::toLong), 220);

    private NaturalGoldBoltGameTests() {}

    @SubscribeEvent
    public static void useStructuresInFixture(ServerAboutToStartEvent event) throws ReflectiveOperationException {
        if (!(event.getServer() instanceof GameTestServer)) return;
        // The GameTest server has no flag for this. The fixture's pack supplies the real Overworld
        // noise preset in place of its flat test world; leave all production worlds unchanged.
        var generateStructures = WorldOptions.class.getDeclaredField("generateStructures");
        generateStructures.setAccessible(true);
        generateStructures.setBoolean(event.getServer().getWorldData().worldGenOptions(), true);
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void generationAndRestart(GameTestHelper h) throws IOException {
        var level = h.getLevel();
        h.assertTrue(level.getServer() instanceof GameTestServer && level.getSeed() == 0L
                && level.getServer().getWorldData().worldGenOptions().generateStructures(), "Wrong test world");
        Path marker = Path.of(System.getProperty("racmc.naturalGoldMarker"));
        String stage = System.getProperty("racmc.naturalGoldStage");
        if (stage.equals("legacy")) {
            var oldChunk = level.getChunk(CAVE.x, CAVE.z, ChunkStatus.CARVERS);
            var stamp = NeoForgeRegistries.ATTACHMENT_TYPES.get(
                    ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "fresh_natural_gold_bolt_chunk"));
            // Model a pre-feature protochunk from the same world before its first decoration.
            h.assertTrue(stamp != null && Boolean.TRUE.equals(oldChunk.removeData(stamp)),
                    "Legacy control wasn't a real cave winner");
            var loaded = load(level, CAVE);
            h.runAfterDelay(10, () -> {
                h.assertTrue(bolts(loaded).isEmpty() && !NaturalGoldBolts.hasPending(loaded),
                        "A pre-feature protochunk generated a natural Gold Bolt");
                h.succeed();
            });
            return;
        }
        if (stage.equals("read")) {
            var saved = NbtIo.readCompressed(marker, NbtAccounter.unlimitedHeap());
            BlockPos cave = BlockPos.of(saved.getLong("removed"));
            BlockPos village = BlockPos.of(saved.getLong("retained"));
            var caveChunk = load(level, new ChunkPos(cave));
            var search = search(start(level));
            var villageChunks = loadCandidates(level, search.chunks().reversed());
            h.assertTrue(progress(level).durable && progress(level).spent && BlockPos.of(saved.getLong("retained")).equals(
                    progress(level).choice.pos()), "Saved start lost its durable choice");
            h.runAfterDelay(60, () -> {
                h.assertTrue(level.getBlockState(cave).isAir() && bolts(caveChunk).isEmpty(),
                        "A native Gold Bolt reappeared in the cave chunk after restart");
                h.assertTrue(search.chunks().stream().flatMap(pos -> bolts(villageChunks.get(pos)).stream()).toList()
                                .equals(List.of(village)),
                        "Uncollected native Gold Bolt did not survive restart");
                // Emulate a chunk snapshot from before consumption alongside the saved spent start.
                level.removeBlock(village, false);
                var target = villageChunks.get(new ChunkPos(village));
                restoreOffer(target, saved);
                NaturalGoldBolts.suppliesReady(level, target, Set.of());
                h.runAfterDelay(10, () -> {
                    h.assertTrue(bolts(target).isEmpty() && !NaturalGoldBolts.hasPending(target),
                            "A stale chunk offer replayed a spent start");
                    h.succeed();
                });
            });
            return;
        }

        var start = start(level);
        var search = search(start);
        h.assertTrue(search.chunks().containsAll(List.of(ROOM_CHUNK, OLD_DESTINATION)),
                "The start-wide search did not consider the counterexample chunks");
        load(level, VILLAGE_ORIGIN);
        if (stage.equals("early")) {
            var first = search.chunks().reversed().stream()
                    .filter(pos -> pos.getChessboardDistance(ROOM_CHUNK) > 1).findFirst().orElseThrow();
            var early = loadCandidates(level, List.of(first));
            var previous = load(level, OLD_DESTINATION);
            h.succeedWhen(() -> {
                h.assertTrue(progress(level).findings.containsKey(first), "Waiting for a candidate report");
                h.assertTrue(level.getChunkSource().getChunkNow(ROOM_CHUNK.x, ROOM_CHUNK.z) == null,
                        "A not-yet-explored room chunk was loaded");
                h.assertTrue(progress(level).choice == null && bolts(previous).isEmpty()
                        && early.values().stream().allMatch(chunk -> bolts(chunk).isEmpty()),
                        "The undecided start placed a premature bolt");
                RacMcMod.LOGGER.info("Native Gold Bolt before restart: {} unchanged reports", progress(level).findings.size());
            });
            return;
        }

        h.assertTrue(stage.equals("write") || stage.equals("resume"), "Unknown natural Gold Bolt fixture stage");
        if (stage.equals("resume")) {
            h.assertTrue(progress(level).choice == null && !progress(level).findings.isEmpty(),
                    "Pending structure reports did not survive restart");
        }
        var region = loadCandidates(level, stage.equals("resume") ? search.chunks().reversed() : search.chunks());
        var caveChunk = load(level, CAVE);
        var overlap = load(level, OVERLAP);
        h.assertTrue(NaturalGoldBolts.caveRoll(level.getSeed(), OVERLAP)
                && !overlap.getAllReferences().isEmpty(), "Fixture did not exercise a structure/cave overlap");
        var context = StructurePieceSerializationContext.fromLevel(level);
        var vanillaStart = start.createTag(context, start.getChunkPos());
        h.assertTrue(vanillaStart.contains(SEARCH_TAG), "New start was not marked by native generation");
        vanillaStart.remove(SEARCH_TAG);
        var legacy = StructureStart.loadStaticStart(context, vanillaStart, level.getSeed());
        h.assertTrue(legacy != null && search(legacy) == null, "A legacy start became eligible again");
        var room = region.get(ROOM_CHUNK);
        var offer = NaturalGoldBolts.pending(room).structures().stream()
                .filter(site -> site.key().equals(villageKey())).findFirst().orElseThrow();
        var local = new Cell(KNOWN_ROOM.getX() & 15, KNOWN_ROOM.getY(), KNOWN_ROOM.getZ() & 15);
        var known = NaturalGoldBoltSites.structure(new ChunkTerrain(room, region), ROOM_CHUNK, offer.pieces(),
                cell -> !cell.equals(local));
        h.assertTrue(known.kind() == Kind.INDOOR, "T45's exact cross-chunk room could not be confirmed: " + known);
        var oldOffer = NaturalGoldBolts.pending(region.get(new ChunkPos(SELECTED_ROOM)));
        h.assertTrue(oldOffer.structures().stream().anyMatch(site -> site.key().equals(villageKey())),
                "Missing pre-consumption offer for the stale-snapshot check");

        h.succeedWhen(() -> {
            var villageBolts = search.chunks().stream().flatMap(pos -> bolts(region.get(pos)).stream()).toList();
            var caveBolts = bolts(caveChunk);
            h.assertTrue(villageBolts.size() == 1 && caveBolts.size() == 1,
                    "Expected one natural Gold Bolt each: village=" + villageBolts
                    + " cave=" + caveBolts + " selected=" + progress(level).choice);
            BlockPos village = villageBolts.getFirst();
            BlockPos cave = caveBolts.getFirst();
            h.assertTrue(start.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().isInside(village)),
                    "Village placement is outside its start's pieces");
            h.assertTrue(progress(level).durable && progress(level).spent && progress(level).choice.kind() == Kind.INDOOR
                    && !level.canSeeSky(village) && !level.canSeeSky(cave), "Expected an indoor village and covered cave");
            var floor = level.getBlockState(village.below());
            h.assertTrue(SELECTED_ROOM.equals(village) && (floor.is(BlockTags.PLANKS) || floor.is(Blocks.COBBLESTONE)),
                    "Expected the same real village room regardless of arrival order: " + village + " on " + floor);
            h.assertTrue(caveChunk.getAllReferences().isEmpty() && bolts(overlap).isEmpty()
                    && !NaturalGoldBolts.hasPending(caveChunk), "Structure/cave overlap or unconsumed cave work");
            RacMcMod.LOGGER.info("Native Gold Bolts: village={}, cave={}", village, cave);
            level.removeBlock(cave, false);
            var saved = new CompoundTag();
            saved.putLong("removed", cave.asLong());
            saved.putLong("retained", village.asLong());
            saved.put("old_offer", NaturalGoldBolts.Pending.CODEC.encodeStart(NbtOps.INSTANCE, oldOffer).getOrThrow());
            try {
                NbtIo.writeCompressed(saved, marker);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static void restoreOffer(LevelChunk chunk, CompoundTag saved) {
        var type = (AttachmentType<NaturalGoldBolts.Pending>) NeoForgeRegistries.ATTACHMENT_TYPES.get(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "pending_natural_gold_bolts"));
        chunk.setData(type, NaturalGoldBolts.Pending.CODEC.parse(NbtOps.INSTANCE, saved.get("old_offer")).getOrThrow());
    }

    @GameTest(template = "empty")
    public static void blockedSeam(GameTestHelper h) {
        var west = new LevelChunk(h.getLevel(), new ChunkPos(10_031, 11_032));
        var east = new LevelChunk(h.getLevel(), new ChunkPos(10_032, 11_032));
        int y = 168;
        for (var chunk : List.of(west, east)) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    stone(chunk, x, y - 1, z);
                    if (chunk == east) continue;
                    stone(chunk, x, y + 6, z);
                    if (z == 0 || z == 15 || x == 0 || x == 15 && z != 8) {
                        for (int height = y; height < y + 6; height++) stone(chunk, x, height, z);
                    }
                }
            }
        }
        var piece = new Piece(new BoundingBox(west.getPos().getMinBlockX(), y - 1, west.getPos().getMinBlockZ(),
                east.getPos().getMinBlockX(), y + 6, west.getPos().getMaxBlockZ()), true);
        var across = Map.of(west.getPos(), west, east.getPos(), east);
        h.assertTrue(NaturalGoldBoltSites.structure(new ChunkTerrain(west, across), west.getPos(),
                List.of(piece), unused -> false).cell() != null, "Open cross-chunk control was not walkable");
        stone(east, 0, y, 8);
        stone(east, 0, y + 1, 8);
        h.assertTrue(NaturalGoldBoltSites.structure(new ChunkTerrain(west, across), west.getPos(),
                List.of(piece), unused -> false).cell() == null, "Solid far side still counted as a route");
        h.assertTrue(NaturalGoldBoltSites.structure(new ChunkTerrain(west), west.getPos(),
                List.of(piece), unused -> false).cell() == null, "Unloaded side still counted as a route");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void structureRouteCutoff(GameTestHelper h) {
        var center = new ChunkPos(10_042, 11_034);
        var region = new HashMap<ChunkPos, LevelChunk>();
        ChunkPos.rangeClosed(center, 1).forEach(pos -> region.put(pos, new LevelChunk(h.getLevel(), pos)));
        int floorY = 170;
        int feetY = floorY + 1;
        var tunnel = new HashSet<Cell>();
        for (int x = -14; x <= 28; x++) tunnel.add(new Cell(x, feetY, -14));
        for (int z = -14; z <= -9; z++) tunnel.add(new Cell(28, feetY, z));
        for (int x = 0; x <= 28; x++) tunnel.add(new Cell(x, feetY, -9));
        for (int z = -9; z <= 8; z++) tunnel.add(new Cell(0, feetY, z));
        for (int x = 0; x <= 9; x++) tunnel.add(new Cell(x, feetY, 8));
        for (int x = -16; x < 32; x++) {
            for (int z = -16; z < 32; z++) {
                var chunk = region.get(new ChunkPos(center.x + (x >> 4), center.z + (z >> 4)));
                stone(chunk, x & 15, floorY, z & 15);
                boolean entrance = x == -14 && z == -14;
                boolean yard = x >= 2 && x <= 4 && z >= 12 && z <= 14;
                if (entrance || yard) continue;
                stone(chunk, x & 15, floorY + 4, z & 15);
                if (!tunnel.contains(new Cell(x, feetY, z))) {
                    for (int y = feetY; y < floorY + 4; y++) stone(chunk, x & 15, y, z & 15);
                }
            }
        }
        var pieces = List.of(
                new Piece(new BoundingBox(center.getBlockX(7), floorY, center.getBlockZ(8),
                        center.getBlockX(8), floorY + 4, center.getBlockZ(8)), true),
                new Piece(new BoundingBox(center.getBlockX(2), floorY, center.getBlockZ(12),
                        center.getBlockX(4), floorY + 4, center.getBlockZ(14)), false));
        var target = region.get(center);
        var longRoute = NaturalGoldBoltSites.structure(new ChunkTerrain(target, region), center, pieces, unused -> false);
        h.assertTrue(longRoute.kind() == Kind.INCOMPLETE, "An open route beyond 64 steps allowed fallback: " + longRoute);

        // The turning corridor reaches x=11 at step 64. Seal x=10; x=12 is already visited.
        var north = region.get(new ChunkPos(center.x, center.z - 1));
        stone(north, 10, feetY, 7);
        stone(north, 10, feetY + 1, 7);
        var deadEnd = NaturalGoldBoltSites.structure(new ChunkTerrain(target, region), center, pieces, unused -> false);
        h.assertTrue(deadEnd.kind() == Kind.OUTDOOR, "A capped dead end suppressed a valid fallback: " + deadEnd);
        north.setBlockState(north.getPos().getBlockAt(10, feetY, 7), Blocks.AIR.defaultBlockState(), false);
        north.setBlockState(north.getPos().getBlockAt(10, feetY + 1, 7), Blocks.AIR.defaultBlockState(), false);

        // This entrance moves 36 steps into the existing route. The room at x=8 is now exactly
        // 64 steps away, and the still-open x=9 beyond it cannot veto that confirmed room.
        var northeast = region.get(new ChunkPos(center.x + 1, center.z - 1));
        northeast.setBlockState(northeast.getPos().getBlockAt(6, floorY + 4, 2), Blocks.AIR.defaultBlockState(), false);
        var room = new Cell(8, feetY, 8);
        var shortcut = NaturalGoldBoltSites.structure(new ChunkTerrain(target, region), center, pieces,
                cell -> !room.equals(cell));
        h.assertTrue(shortcut.kind() == Kind.INDOOR && room.equals(shortcut.cell()),
                "The cutoff vetoed a room reached at exactly 64 steps: " + shortcut);
        h.succeed();
    }

    private static void stone(LevelChunk chunk, int x, int y, int z) {
        chunk.setBlockState(chunk.getPos().getBlockAt(x, y, z), Blocks.STONE.defaultBlockState(), false);
    }

    private static StructureStart start(ServerLevel level) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        return level.getChunk(VILLAGE_ORIGIN.x, VILLAGE_ORIGIN.z, ChunkStatus.STRUCTURE_STARTS)
                .getAllStarts().values().stream().filter(StructureStart::isValid)
                .filter(start -> PLAINS_VILLAGE.equals(registry.getKey(start.getStructure())))
                .filter(start -> search(start) != null).findFirst()
                .orElseThrow(() -> new IllegalStateException("Pinned village start did not win"));
    }

    private static Search search(StructureStart start) {
        return ((NaturalGoldBoltStart) (Object) start).racmc$goldBoltSearch();
    }

    private static Key villageKey() { return new Key(PLAINS_VILLAGE, VILLAGE_ORIGIN); }

    private static NaturalGoldBoltDecisions.Progress progress(ServerLevel level) {
        return NaturalGoldBoltDecisions.get(level, villageKey()).progress(villageKey());
    }

    private static Map<ChunkPos, LevelChunk> loadCandidates(ServerLevel level, List<ChunkPos> candidates) {
        var region = new LinkedHashMap<ChunkPos, LevelChunk>();
        for (var center : candidates) {
            ChunkPos.rangeClosed(center, 1).forEach(pos -> region.computeIfAbsent(pos, p -> load(level, p)));
        }
        return region;
    }

    private static LevelChunk load(ServerLevel level, ChunkPos chunk) {
        level.getChunkSource().addRegionTicket(FIXTURE_TICKET, chunk, 0, chunk);
        return level.getChunk(chunk.x, chunk.z);
    }

    private static List<BlockPos> bolts(LevelChunk chunk) {
        return chunk.getBlockEntities().entrySet().stream()
                .filter(entry -> entry.getValue() instanceof Rac1GoldBoltBlockEntity
                        && chunk.getBlockState(entry.getKey()).is(RacMcBlocks.GOLD_BOLT.get()))
                .map(Map.Entry::getKey).toList();
    }
}
