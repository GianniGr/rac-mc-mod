package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltDecisions.Finding;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltDecisions.Progress;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.Kind;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltSites.Piece;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltStart.Search;
import com.github.giannigr.racmc.gameplay.worldgen.StructureSupplyPlan.Cell;
import com.mojang.serialization.JsonOps;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NaturalGoldBoltWorldgenTest {
    private static final ChunkPos CHUNK = new ChunkPos(0, 0);
    private static final BoundingBox HOUSE = new BoundingBox(7, 0, 5, 13, 5, 12);
    private static final BoundingBox YARD = new BoundingBox(2, 0, 5, 7, 2, 12);
    private static final ResourceLocation VILLAGE = ResourceLocation.withDefaultNamespace("village_plains");
    private static final ResourceLocation MANSION = ResourceLocation.withDefaultNamespace("mansion");

    @Test
    void ratesArePerSeedStructureAndChunkWithSeparateCaveDraw() {
        int village = 0, structure = 0, cave = 0, otherSeedCave = 0, overlappingCaves = 0;
        long seed = 0x346ab07aedL;
        for (int i = 0; i < 100_000; i++) {
            var chunk = new ChunkPos(i - 50_000, -i % 173);
            if (NaturalGoldBolts.structureRoll(seed, VILLAGE, chunk, true)) village++;
            if (NaturalGoldBolts.structureRoll(seed, MANSION, chunk, false)) structure++;
            boolean rolledCave = NaturalGoldBolts.caveRoll(seed, chunk);
            assertEquals(rolledCave, NaturalGoldBolts.caveRoll(seed, chunk));
            if (rolledCave) cave++;
            if (NaturalGoldBolts.caveRoll(seed - 1, chunk)) {
                otherSeedCave++;
                if (rolledCave) overlappingCaves++;
            }
        }
        assertEquals(1_000, village, 110);
        assertEquals(5_000, structure, 220);
        assertEquals(100_000 / 128.0, cave, 95);
        assertEquals(100_000 / 128.0, otherSeedCave, 95);
        assertTrue(overlappingCaves < 30);
        assertNotEquals(NaturalGoldBolts.footprintScore(HOUSE, CHUNK, true),
                NaturalGoldBolts.footprintScore(HOUSE, CHUNK, false));
        assertTrue(NaturalGoldBolts.footprintScore(HOUSE, CHUNK, true)
                > NaturalGoldBolts.footprintScore(YARD, CHUNK, false));
    }

    @Test
    void reachableInteriorBeatsEarlierOutdoorAndNeverLeavesPieceContext() {
        var terrain = new Terrain();
        terrain.house();
        var pieces = List.of(YARD, HOUSE);
        var interior = scan(terrain, pieces, unused -> false).cell();
        assertNotNull(interior);
        assertTrue(interior.x() > 7 && interior.x() < 13 && interior.z() > 5 && interior.z() < 12);
        assertEquals(interior, scan(terrain, pieces, unused -> false).cell());

        var fallback = scan(terrain, pieces, cell -> cell.x() >= 7).cell();
        assertNotNull(fallback);
        assertTrue(fallback.x() >= 2 && fallback.x() < 7 && fallback.z() >= 5 && fallback.z() <= 12);
        assertNull(scan(terrain, List.of(HOUSE), unused -> true).cell());

        terrain.wallAtDoor();
        assertNull(scan(terrain, List.of(HOUSE), unused -> false).cell());
        assertEquals(fallback, scan(terrain, pieces, unused -> false).cell());
    }

    @Test
    void enclosedRoomBeatsAnEarlierCoveredPorch() {
        var terrain = new Terrain();
        terrain.house();
        for (int x = 4; x <= 6; x++) {
            for (int z = 7; z <= 9; z++) terrain.set(x, 4, z, Material.ROCK);
        }
        var porch = new BoundingBox(4, 0, 7, 6, 4, 9);
        var site = scan(terrain, List.of(YARD, porch, HOUSE), unused -> false).cell();
        assertNotNull(site);
        assertTrue(site.x() > 7 && site.x() < 13);
    }

    @Test
    void caveNeedsDryNaturalFloorAndAnActualWalkingConnectionToTheSurface() {
        var terrain = new Terrain();
        for (int x = 2; x < 16; x++) {
            for (int z = 0; z < 16; z++) terrain.set(x, 8, z, Material.ROCK);
        }
        terrain.naturalFloor = false;
        assertNull(NaturalGoldBoltSites.cave(terrain, unused -> false));
        terrain.naturalFloor = true;
        var cave = NaturalGoldBoltSites.cave(terrain, unused -> false);
        assertNotNull(cave);
        assertEquals(1, cave.y());
        assertTrue(cave.x() >= 8 && cave.inside(2));
        assertNotEquals(cave, NaturalGoldBoltSites.cave(terrain, cave::equals));

        for (int z = 0; z < 16; z++) {
            for (int y = 1; y < 8; y++) terrain.set(2, y, z, Material.WATER);
        }
        assertNull(NaturalGoldBoltSites.cave(terrain, unused -> false));
    }

    @Test
    void rejectsHazardsAndCapsTheVolumeBeforeTerrainSearch() {
        var terrain = new Terrain();
        terrain.house();
        terrain.set(10, 1, 8, Material.WATER);
        assertNull(scan(terrain, List.of(HOUSE), cell -> !cell.equals(new Cell(10, 1, 9))).cell());
        assertEquals(Kind.INCOMPLETE, scan(terrain, List.of(new BoundingBox(0, 1, 0, 15, 120, 15)),
                unused -> false).kind());
    }

    @Test
    void pendingHasAnExactRoundTripIncludingNegativeOriginsAndPieceBounds() {
        var plan = new Search(List.of(new ChunkPos(-71, 8), CHUNK), false);
        var request = new NaturalGoldBolts.Pending(false, List.of(new NaturalGoldBolts.StructureSite(
                VILLAGE, new ChunkPos(-71, 8), List.of(new Piece(HOUSE, true), new Piece(YARD, false)), plan)),
                List.of(new BlockPos(-1121, 71, 137)));
        var saved = NaturalGoldBolts.Pending.CODEC.encodeStart(JsonOps.INSTANCE, request).getOrThrow();
        assertEquals(request, NaturalGoldBolts.Pending.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        var cave = new NaturalGoldBolts.Pending(true, List.of(), List.of());
        assertEquals(cave, NaturalGoldBolts.Pending.CODEC.parse(JsonOps.INSTANCE,
                NaturalGoldBolts.Pending.CODEC.encodeStart(JsonOps.INSTANCE, cave).getOrThrow()).getOrThrow());
    }

    @Test
    void startPriorityDoesNotDependOnWhichChunkReportsFirst() {
        var top = new ChunkPos(-622, 662);
        var next = new ChunkPos(-623, 663);
        var last = new ChunkPos(-621, 664);
        var search = new Search(List.of(top, next, last), true);
        var outdoor = new Finding(Kind.OUTDOOR, new BlockPos(-9950, 81, 10597));
        var indoor = new Finding(Kind.INDOOR, new BlockPos(-9955, 82, 10612));
        var progress = new Progress();
        progress.findings.put(top, outdoor);
        assertNull(progress.decide(search));
        progress.findings.put(next, indoor);
        assertEquals(indoor, progress.decide(search));

        var reversed = new Progress();
        reversed.findings.put(last, Finding.NONE);
        reversed.findings.put(next, indoor);
        assertNull(reversed.decide(search));
        reversed.findings.put(top, outdoor);
        assertEquals(indoor, reversed.decide(search));

        reversed.findings.put(next, Finding.NONE);
        assertEquals(outdoor, reversed.decide(search));
        reversed.findings.put(next, NaturalGoldBoltDecisions.Finding.INCOMPLETE);
        assertEquals(Finding.NONE, reversed.decide(search));
    }

    private static NaturalGoldBoltSites.Scan scan(Terrain terrain, List<BoundingBox> boxes, Predicate<Cell> reserved) {
        return NaturalGoldBoltSites.structure(terrain, CHUNK, boxes.stream().map(box -> new Piece(box, true)).toList(),
                reserved);
    }

    private enum Material { AIR, ROCK, DOOR, WATER }

    private static final class Terrain implements NaturalGoldBoltSites.Terrain {
        private final Map<Cell, Material> blocks = new HashMap<>();
        private boolean naturalFloor = true;

        void house() {
            for (int x = 7; x <= 13; x++) {
                for (int z = 5; z <= 12; z++) {
                    set(x, 4, z, Material.ROCK);
                    if (x == 7 || x == 13 || z == 5 || z == 12) {
                        for (int y = 1; y <= 3; y++) set(x, y, z, Material.ROCK);
                    }
                }
            }
            set(7, 1, 8, Material.DOOR);
            set(7, 2, 8, Material.DOOR);
        }

        void wallAtDoor() {
            set(7, 1, 8, Material.ROCK);
            set(7, 2, 8, Material.ROCK);
        }

        void set(int x, int y, int z, Material material) {
            blocks.put(new Cell(x, y, z), material);
        }

        Material get(Cell cell) {
            return blocks.getOrDefault(cell, cell.y() <= 0 ? Material.ROCK : Material.AIR);
        }

        @Override public int minY() { return -16; }
        @Override public int maxY() { return 128; }
        @Override public boolean air(Cell cell) { return get(cell) == Material.AIR; }
        @Override public boolean passable(Cell cell) { return air(cell) || get(cell) == Material.DOOR; }
        @Override public boolean support(Cell cell) { return get(cell) == Material.ROCK; }
        @Override public boolean roof(Cell cell) { return support(cell); }
        @Override public boolean natural(Cell cell) { return naturalFloor && cell.y() == 0 && support(cell); }
        @Override public boolean hazard(Cell cell) { return get(cell) == Material.WATER; }
        @Override public Direction door(Cell cell) { return get(cell) == Material.DOOR ? Direction.WEST : null; }

        @Override
        public int surface(int x, int z) {
            for (int y = 16; y >= 0; y--) {
                if (!air(new Cell(x, y, z))) return y + 1;
            }
            return 1;
        }
    }
}
