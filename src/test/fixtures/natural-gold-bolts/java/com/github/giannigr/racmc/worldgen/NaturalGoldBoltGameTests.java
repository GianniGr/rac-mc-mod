package com.github.giannigr.racmc.worldgen;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.block.RacMcBlocks;
import com.github.giannigr.racmc.gold.Rac1GoldBoltBlockEntity;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.bus.api.SubscribeEvent;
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
    private static final String DESTINATION_TAG = "racmc:natural_gold_bolt_destination";
    private static final ChunkPos VILLAGE_ORIGIN = new ChunkPos(818, 987);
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
            var villageChunk = load(level, new ChunkPos(village));
            h.assertTrue(new ChunkPos(village).equals(destination(start(level))), "Saved start lost its routed chunk");
            h.runAfterDelay(10, () -> {
                h.assertTrue(level.getBlockState(cave).isAir() && bolts(caveChunk).isEmpty(),
                        "A native Gold Bolt reappeared in the cave chunk after restart");
                h.assertTrue(bolts(villageChunk).equals(List.of(village)),
                        "Uncollected native Gold Bolt did not survive restart");
                h.succeed();
            });
            return;
        }

        h.assertTrue(stage.equals("write"), "Unknown natural Gold Bolt fixture stage");
        var start = start(level);
        var destination = destination(start);
        var caveChunk = load(level, CAVE);
        var villageChunk = load(level, destination);
        var originChunk = load(level, VILLAGE_ORIGIN);
        RacMcMod.LOGGER.info("Natural Gold Bolt fixture: start={}, village={}, cave={}",
                start.getChunkPos(), destination, caveChunk.getPos());
        h.assertTrue(NaturalGoldBolts.caveRoll(level.getSeed(), VILLAGE_ORIGIN)
                && !originChunk.getAllReferences().isEmpty(), "Fixture did not exercise a structure/cave overlap");
        var context = StructurePieceSerializationContext.fromLevel(level);
        var vanillaStart = start.createTag(context, start.getChunkPos());
        h.assertTrue(vanillaStart.contains(DESTINATION_TAG), "New start was not marked by native generation");
        vanillaStart.remove(DESTINATION_TAG);
        var legacy = StructureStart.loadStaticStart(context, vanillaStart, level.getSeed());
        h.assertTrue(legacy != null && destination(legacy) == null,
                "A start saved before the feature became eligible again");

        h.succeedWhen(() -> {
            var villageBolts = bolts(villageChunk);
            var caveBolts = bolts(caveChunk);
            h.assertTrue(villageBolts.size() == 1 && caveBolts.size() == 1,
                    "Expected one natural Gold Bolt each: village=" + villageBolts
                    + " cave=" + caveBolts + " pending=" + NaturalGoldBolts.hasPending(villageChunk) + "/"
                    + NaturalGoldBolts.hasPending(caveChunk));
            BlockPos village = villageBolts.getFirst();
            BlockPos cave = caveBolts.getFirst();
            h.assertTrue(start.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().isInside(village)),
                    "Village placement is outside its start's pieces");
            h.assertTrue(village.getX() >= 13096 && village.getX() <= 13099 && village.getY() == 67
                    && village.getZ() >= 15735 && village.getZ() <= 15737, "Expected inside the snowy toolsmith");
            h.assertTrue(!level.canSeeSky(village) && !level.canSeeSky(cave), "Expected an indoor village and covered cave");
            h.assertTrue(caveChunk.getAllReferences().isEmpty() && bolts(originChunk).isEmpty()
                    && !NaturalGoldBolts.hasPending(caveChunk) && !NaturalGoldBolts.hasPending(villageChunk)
                    && !NaturalGoldBolts.hasPending(originChunk), "Structure/cave overlap or unconsumed jobs");
            RacMcMod.LOGGER.info("Native Gold Bolts: village={}, cave={}", village, cave);
            level.removeBlock(cave, false);
            var saved = new CompoundTag();
            saved.putLong("removed", cave.asLong());
            saved.putLong("retained", village.asLong());
            try {
                NbtIo.writeCompressed(saved, marker);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static StructureStart start(ServerLevel level) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        return level.getChunk(VILLAGE_ORIGIN.x, VILLAGE_ORIGIN.z, ChunkStatus.STRUCTURE_STARTS)
                .getAllStarts().values().stream().filter(StructureStart::isValid)
                .filter(start -> registry.wrapAsHolder(start.getStructure()).is(StructureSupplies.VILLAGES))
                .filter(start -> destination(start) != null).findFirst()
                .orElseThrow(() -> new IllegalStateException("Pinned village start did not win"));
    }

    private static ChunkPos destination(StructureStart start) {
        return ((NaturalGoldBoltStart) (Object) start).racmc$goldBoltDestination();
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
