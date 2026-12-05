package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisLevelImporter;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisLevelImporterTest {
    @TempDir Path temp;

    @Test
    void teleporterArmsStayOnTheirOwnRadialAxesInTheFoldedAndExtendedPoses() {
        double x = 158.973312, y = 139.313293, z = 60; // Exterior pad #961.
        double radius = 1.2 * Math.cos(Math.toRadians(20));
        double rise = 1.2 * Math.sin(Math.toRadians(20));
        for (int arm = 0; arm < 3; arm++) {
            double yaw = arm * (2 * Math.PI / 3);
            var folded = NovalisLevelExtras.armTransform(x, y, z, 0, arm, 0, 0);
            var extended = NovalisLevelExtras.armTransform(x, y, z, 0, arm, 1, 1);
            assertEquals(x - radius * Math.cos(yaw), folded.x(), 1e-8);
            assertEquals(y - radius * Math.sin(yaw), folded.y(), 1e-8);
            assertEquals(z - .4 - rise, folded.z(), 1e-8);
            assertEquals(x + radius * Math.cos(yaw), extended.x(), 1e-8);
            assertEquals(y + radius * Math.sin(yaw), extended.y(), 1e-8);
            assertEquals(z - .4 + rise, extended.z(), 1e-8);
            assertEquals(Math.sin(Math.toRadians(80)), extended.zx(), 1e-8);
        }
    }

    @Test
    void rippleMasksReadTheLowHalfOfEachFourByteEntry() {
        var masks = view(new byte[12]).putInt(0, 0xffff0123).putInt(4, 0x12340000).putInt(8, 0x8000);
        assertEquals(0x0123, Rac1LevelWater.rippleMask(masks, 0));
        assertEquals(0, Rac1LevelWater.rippleMask(masks, 1));
        assertEquals(0x8000, Rac1LevelWater.rippleMask(masks, 2));
    }

    @Test
    void levelSectionsMustStayInsideTheProfileAndImage() throws Exception {
        Rac1LevelMedia.section(0x58, 64, 0x98);
        assertThrows(AssetFormatException.class, () -> Rac1LevelMedia.section(0x57, 64, 0x98));
        assertThrows(AssetFormatException.class, () -> Rac1LevelMedia.section(0x58, 65, 0x98));
        assertThrows(AssetFormatException.class, () -> Rac1LevelMedia.section(Integer.MAX_VALUE, 64, 0x98));
        var header = view(new byte[8]).putInt(0, 20).putInt(4, 2);
        Rac1LevelMedia.checkRange(22L * 2048, header, 0, 20, 2);
        assertThrows(AssetFormatException.class, () -> Rac1LevelMedia.checkRange(22L * 2048 - 1, header, 0, 20, 2));
        assertThrows(AssetFormatException.class, () -> Rac1LevelMedia.checkRange(22L * 2048, header, 0, 19, 2));
        assertThrows(AssetFormatException.class, () -> Rac1LevelMedia.checkRange(22L * 2048, header, 0, 20, 1));
    }

    @Test
    void tieAndShrubDistanceFieldsUseDifferentEncodings() throws Exception {
        var placement = view(new byte[24]);
        placement.putInt(12, 720);
        assertEquals(720, Rac1LevelScenery.tieDistance(placement, 8));
        placement.putInt(12, 0);
        assertEquals(0, Rac1LevelScenery.tieDistance(placement, 8));
        placement.putInt(12, 125);
        assertEquals(125, Rac1LevelScenery.tieDistance(placement, 8));
        placement.putInt(12, -1);
        assertThrows(AssetFormatException.class, () -> Rac1LevelScenery.tieDistance(placement, 8));
        placement.putInt(12, 4097);
        assertThrows(AssetFormatException.class, () -> Rac1LevelScenery.tieDistance(placement, 8));

        placement.putFloat(12, 37.5f);
        assertEquals(37.5f, Rac1LevelScenery.shrubDistance(placement, 8));
        placement.putFloat(12, Float.NaN);
        assertThrows(AssetFormatException.class, () -> Rac1LevelScenery.shrubDistance(placement, 8));
    }

    @Test
    void nestedVisibilityUsesOriginalFourUnitCellsAndConservativeFallback() throws Exception {
        var bytes = view(new byte[28 + 128]);
        bytes.putInt(0, 28);
        bytes.putShort(4, (short) 2).putShort(6, (short) 1).putShort(8, (short) 3);
        bytes.putShort(12, (short) 3).putShort(14, (short) 1).putShort(16, (short) 5);
        bytes.putShort(20, (short) 5).putShort(22, (short) 1).putShort(24, (short) 0);
        bytes.put(28 + 4, (byte) 32);
        var visibility = Rac1LevelVisibility.read(bytes, 1);
        assertEquals(1, visibility.cellCount());
        assertEquals(0, visibility.maskAt(20, 12, 8));
        assertEquals(0, visibility.maskAt(23.999, 15.999, 11.999));
        assertEquals(Rac1LevelVisibility.ALL_VISIBLE, visibility.maskAt(24, 12, 8));
        assertEquals(Rac1LevelVisibility.ALL_VISIBLE, visibility.maskAt(Double.NaN, 12, 8));
        assertTrue(visibility.visible(0, 37));
        assertFalse(visibility.visible(0, 36));
        assertTrue(visibility.visible(0, Rac1LevelVisibility.ALWAYS_VISIBLE));
        assertTrue(visibility.visible(Rac1LevelVisibility.ALL_VISIBLE, 36));
        bytes.putShort(24, (short) 1);
        assertThrows(AssetFormatException.class, () -> Rac1LevelVisibility.read(bytes, 1));
        bytes.putShort(16, (short) 8);
        assertThrows(AssetFormatException.class, () -> Rac1LevelVisibility.read(bytes, 1));
    }

    @Test
    void boundaryAllowanceAndBracketedMissUseOnlyKnownMasks() throws Exception {
        int masks = 32;
        var bytes = view(new byte[masks + 3 * 128]);
        bytes.putInt(0, masks);
        bytes.putShort(4, (short) 2).putShort(6, (short) 1).putShort(8, (short) 3);
        bytes.putShort(12, (short) 3).putShort(14, (short) 1).putShort(16, (short) 5);
        bytes.putShort(20, (short) 5).putShort(22, (short) 4);
        bytes.putShort(24, (short) 0).putShort(26, (short) 1)
                .putShort(28, (short) 0xffff).putShort(30, (short) 2);
        bytes.put(masks + 64, (byte) 1);          // bit 512
        bytes.put(masks + 128 + 4, (byte) 32);    // bit 37
        bytes.put(masks + 256 + 37, (byte) 16);  // bit 300
        var visibility = Rac1LevelVisibility.read(bytes, 3);

        assertEquals(BitSet.valueOf(new long[] {1L << 37}), visibility.boundaryBits(23.9, 14, 10, 0));
        var otherSide = visibility.boundaryBits(24.1, 14, 10, 1);
        assertEquals(1, otherSide.cardinality());
        assertTrue(otherSide.get(512));
        assertNull(visibility.boundaryBits(23.5, 14, 10, 0));
        assertNull(visibility.boundaryBits(27.9, 14, 10, 1), "A missing neighbor must not import an ALL mask");

        assertEquals(Rac1LevelVisibility.ALL_VISIBLE, visibility.maskAt(30, 14, 10));
        var hole = visibility.bracketedBits(30, 14, 10);
        assertEquals(2, hole.cardinality());
        assertTrue(hole.get(37) && hole.get(300));
        assertNull(visibility.bracketedBits(36.1, 14, 10), "One-sided miss outside the grid");
        assertNull(visibility.bracketedBits(80, 14, 10), "No previous mask can follow a detached camera");
        assertNull(visibility.bracketedBits(Double.NaN, 14, 10));
    }

    @Test
    void terrainStripsKeepWindingMaterialAndCheckedIndices() throws Exception {
        var first = new Material(new TextureKey(TextureTable.TERRAIN, 1), false, false, -128, Alpha.OPAQUE, false);
        var second = new Material(new TextureKey(TextureTable.TERRAIN, 2), true, false, -137, Alpha.CUTOUT, false);
        byte[] raw = {-124, 0, 0, 0, -125, -128, 5, 0, -125, -128, -1, 0, 0, 0, 0, 0};
        byte[] indices = {0, 1, 2, 3, 0, 2, 3, 1, 2, 3, 0, 0};
        var strips = view(raw);
        var materials = new Material[] {first, second};
        assertEquals(List.of(new Face(0, 1, 2, first), new Face(2, 1, 3, first),
                new Face(0, 2, 3, second), new Face(1, 2, 3, second)),
                Rac1LevelTerrain.faces(strips, indices, 4, materials, 4));
        indices[9] = -1;
        assertThrows(AssetFormatException.class, () -> Rac1LevelTerrain.faces(strips, indices, 4, materials, 4));
        raw[6] = 4;
        assertThrows(AssetFormatException.class, () -> Rac1LevelTerrain.faces(strips, indices, 4, materials, 4));
    }

    @Test
    void ntscFullLevelFromVerifiedLease() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palFullLevelFromVerifiedLease() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        var key = Rac1DiscIdentity.key(revision, profile);
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            Path iso = Path.of(path);
            assertThrows(IOException.class, () -> media.lease(iso, key));
            media.select(iso);
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete media validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), key)) {
                var art = NovalisLevelImporter.load(lease);
                assertEquals(Rac1ArtLevel.NOVALIS, art.level());
                assertEquals(lease.generation(), art.generation());
                assertEquals(revision, art.revision());
                verifyCoverage(art);
                var kerwan = Rac1LevelImporter.load(lease, Rac1ArtLevel.KERWAN);
                assertEquals(art.generation(), kerwan.generation());
                assertEquals(art.revision(), kerwan.revision());
                verifyKerwan(kerwan);
                long old = media.generation();
                media.invalidateLeases();
                assertThrows(IOException.class, () -> NovalisLevelImporter.load(lease));
                assertThrows(IOException.class, () -> Rac1LevelImporter.load(lease, Rac1ArtLevel.KERWAN));
                try (var next = media.lease(media.configuredPath().orElseThrow(), key)) {
                    assertTrue(next.generation() > old);
                    assertEquals(art.terrain().size(), NovalisLevelImporter.load(next).terrain().size());
                    media.unset();
                    assertThrows(IOException.class, () -> NovalisLevelImporter.load(next));
                }
            }
        }
    }

    private static void verifyKerwan(Rac1LevelArt art) {
        assertEquals(Rac1ArtLevel.KERWAN, art.level());
        assertEquals(3, art.level().number());
        assertEquals(1006, art.terrain().size());
        assertEquals(61_624, art.terrain().stream().mapToInt(fragment -> fragment.mesh().faces().size()).sum());
        assertEquals(new Rac1LevelFog(0x4b6496, 0.5f, 240, 255, 153), art.fog());
        var counts = new EnumMap<SceneryKind, Integer>(SceneryKind.class);
        var faces = new EnumMap<SceneryKind, Integer>(SceneryKind.class);
        int nearDistanceTies = 0;
        var ties = new HashMap<Integer, Instance>();
        var lightposts = new HashSet<Integer>();
        boolean statue = false;
        for (var instance : art.instances()) {
            var kind = instance.key().kind();
            counts.merge(kind, 1, Integer::sum);
            var mesh = art.scenery().get(instance.key());
            assertNotNull(mesh);
            faces.merge(kind, mesh.faces().size(), Integer::sum);
            assertEquals(-1, instance.parentPlacementId());
            switch (kind) {
                case TIE -> {
                    ties.put(instance.id(), instance);
                    if (instance.drawDistance() == 140) nearDistanceTies++;
                    else assertEquals(720, instance.drawDistance());
                }
                case MOBY -> {
                    if (instance.id() == 922) {
                        assertEquals(817, instance.key().id());
                        statue = true;
                    } else {
                        assertEquals(1827, instance.key().id());
                        assertTrue(instance.id() >= 990 && instance.id() <= 1028);
                        assertTrue(lightposts.add(instance.id()));
                    }
                }
                case SHRUB -> assertEquals(Rac1LevelVisibility.ALWAYS_VISIBLE, instance.visibilityBit());
            }
        }
        assertEquals(5105, counts.get(SceneryKind.TIE));
        assertEquals(985, counts.get(SceneryKind.SHRUB));
        assertEquals(40, counts.get(SceneryKind.MOBY));
        assertTrue(statue);
        assertEquals(39, lightposts.size());
        assertEquals(56, nearDistanceTies);
        assertEquals(1_347_532, faces.get(SceneryKind.TIE));
        assertEquals(8_984, faces.get(SceneryKind.MOBY));
        boolean ntsc = art.revision() == Rac1DiscRevision.NTSC_U_V1_00;
        assertEquals(ntsc ? 239_946 : 235_544, faces.get(SceneryKind.SHRUB));
        assertEquals(ntsc ? 256 : 258, art.textures().size());
        assertTrue(art.waters().isEmpty());
        assertEquals(Map.of(994, WaterCoverage.UNSUPPORTED_LIQUID_GRID), art.waterCoverage());
        assertEquals(16_445, art.visibility().cellCount());
        assertEquals(10_638, art.visibility().maskCount());
        int arrival = art.visibility().maskAt(263.981964, 102.092476, 56.66);
        int plaza = art.visibility().maskAt(264, 141, 52.16);
        assertEquals(3034, arrival);
        assertEquals(2105, plaza);
        assertEquals(297, art.terrain().stream().filter(f -> art.visibility().visible(arrival, f.visibilityBit())).count());
        assertEquals(1110, ties.values().stream().filter(i -> art.visibility().visible(arrival, i.visibilityBit())).count());
        verifyTower(art, ties.get(834), 861, 95.78998, arrival);
        verifyTower(art, ties.get(830), 861, 111.85112, arrival);
        verifyTower(art, ties.get(830), 861, 111.85112, plaza);
        verifyTower(art, ties.get(615), 854, 229.94329, arrival);
    }

    private static void verifyTower(Rac1LevelArt art, Instance tie, int classId, double top, int view) {
        assertNotNull(tie);
        assertEquals(classId, tie.key().id());
        assertEquals(top, tie.bounds().maxZ(), 0.00001);
        assertTrue(art.visibility().visible(view, tie.visibilityBit()));
    }

    private void verifyCoverage(Rac1LevelArt art) {
        assertEquals(1004, art.terrain().size());
        var used = new HashSet<TextureKey>();
        var faces = new EnumMap<SceneryKind, Integer>(SceneryKind.class);
        var instances = new EnumMap<SceneryKind, Integer>(SceneryKind.class);
        var placedFaces = new EnumMap<SceneryKind, Integer>(SceneryKind.class);
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        int terrainFaces = 0;
        for (int id = 0; id < art.terrain().size(); id++) {
            var fragment = art.terrain().get(id);
            assertEquals(id, fragment.id());
            assertTrue(fragment.visibilityBit() >= 0 && fragment.visibilityBit() < Rac1LevelVisibility.ALWAYS_VISIBLE);
            checked(fragment.mesh(), art, used);
            terrainFaces += fragment.mesh().faces().size();
            low = Math.min(low, fragment.mesh().bounds().minZ());
            high = Math.max(high, fragment.mesh().bounds().maxZ());
        }
        assertEquals(61_919, terrainFaces);
        assertEquals(86, used.size());
        assertEquals(29.6162109375, low);
        assertEquals(112.2294921875, high);
        for (var entry : art.scenery().entrySet()) {
            checked(entry.getValue(), art, used);
            faces.merge(entry.getKey().kind(), entry.getValue().faces().size(), Integer::sum);
        }
        var checkedIds = new HashSet<String>();
        var pads = new ArrayList<Instance>();
        var arms = new ArrayList<Instance>();
        Instance ship = null;
        for (var instance : art.instances()) {
            var kind = instance.key().kind();
            assertTrue(checkedIds.add(kind + ":" + instance.id()));
            var mesh = art.scenery().get(instance.key());
            assertNotNull(mesh);
            int slots = switch (kind) { case TIE -> 64; case SHRUB -> 24; case MOBY -> 0; };
            assertEquals(slots, instance.lightArgb().size());
            if (kind == SceneryKind.TIE) {
                assertEquals(720f, instance.drawDistance(), "Level 01 tie " + instance.id());
            }
            placedFaces.merge(kind, mesh.faces().size(), Integer::sum);
            if (instance.key().equals(new ClassKey(SceneryKind.MOBY, 1135))) pads.add(instance);
            if (instance.key().equals(new ClassKey(SceneryKind.MOBY, 315))) arms.add(instance);
            if (instance.key().equals(new ClassKey(SceneryKind.MOBY, 531))) ship = instance;
            instances.merge(kind, 1, Integer::sum);
        }
        assertEquals(95, art.scenery().keySet().stream().filter(k -> k.kind() == SceneryKind.TIE).count());
        assertEquals(51, art.scenery().keySet().stream().filter(k -> k.kind() == SceneryKind.SHRUB).count());
        assertEquals(1508, instances.get(SceneryKind.TIE));
        assertEquals(1208, instances.get(SceneryKind.SHRUB));
        assertEquals(214, instances.get(SceneryKind.MOBY));
        for (var entry : Map.of(687, 1, 724, 89, 725, 36, 747, 3).entrySet()) {
            var key = new ClassKey(SceneryKind.MOBY, entry.getKey());
            assertEquals(entry.getValue().longValue(),
                    art.instances().stream().filter(instance -> instance.key().equals(key)).count());
            var mesh = art.scenery().get(key);
            if (entry.getKey() == 687) {
                assertNull(mesh.dryMotion());
            } else {
                var motion = mesh.dryMotion();
                boolean grass = entry.getKey() != 747;
                assertEquals(grass, motion.reactsToRunning());
                assertEquals(grass ? 13 : 61, motion.poses().size());
                assertEquals(grass ? 13 / 15f : 61 / 15f, motion.duration(), 0.00001);
                assertNotEquals(motion.poses().getFirst().mesh().vertices(), motion.poses().get(6).mesh().vertices());
                for (var pose : motion.poses()) checked(pose.mesh(), art, used);
            }
        }
        assertEquals(624_706, placedFaces.get(SceneryKind.TIE));
        assertEquals(430_644, placedFaces.get(SceneryKind.SHRUB));
        assertTrue(art.bounds().maxZ() >= 167.442825 && art.bounds().maxZ() < 200,
                "retain high scenery without the distant water controller pivot");
        assertEquals(2, pads.size());
        var exterior = pads.getFirst();
        assertEquals(961, exterior.id());
        assertEquals(158.973312, exterior.transform().x(), 0.00001);
        assertEquals(139.313293, exterior.transform().y(), 0.00001);
        assertEquals(60, exterior.transform().z(), 0.00001);
        assertEquals(962, pads.getLast().id());
        assertEquals(60.274747, exterior.bounds().maxZ(), 0.00001);
        assertEquals(List.of(961, 961, 961, 962, 962, 962), arms.stream().map(Instance::parentPlacementId).toList());
        assertEquals(List.of(984, 985, 986, 987, 988, 989), arms.stream().map(Instance::id).toList());
        assertNotNull(ship);
        assertEquals(983, ship.id());
        assertEquals(167.226563, ship.transform().x(), 0.00001);
        assertEquals(125.846519, ship.transform().y(), 0.00001);
        assertEquals(61.154892, ship.transform().z(), 0.00001);
        assertEquals(1992, art.visibility().maskAt(253.863800, 128.129501, 54.468517));
        assertEquals(2822, art.visibility().maskCount());
        assertEquals(6039, art.visibility().cellCount());
        assertEquals(24, art.terrain().stream().filter(f -> art.visibility().visible(1992, f.visibilityBit())).count());
        for (double[] eye : new double[][] {{162.53, 136.39, 62}, {173.75, 174.73, 42},
                {159.51, 208.44, 42}, {143.90, 60.90, 67}, {251.52, 187.86, 97}}) {
            int mask = art.visibility().maskAt(eye[0], eye[1], eye[2]);
            assertNotEquals(Rac1LevelVisibility.ALL_VISIBLE, mask, "surveyed routes must have native masks");
            assertTrue(art.terrain().stream().anyMatch(f -> art.visibility().visible(mask, f.visibilityBit())));
        }
        assertEquals(new Rac1LevelFog(0x697fb4, 0, 240, 255, 102), art.fog());
        verifyWater(art);
        System.out.printf("%s source LOD0: %d terrain faces; %s unique scenery faces; %s placements; "
                         + "%s placed scenery faces; %d mesh-referenced textures; %d water surfaces%n",
                 art.revision(), terrainFaces, faces, instances, placedFaces, used.size(), art.waters().size());
    }

    private void verifyWater(Rac1LevelArt art) {
        var strips = art.waters().stream().filter(w -> w.classId() != 751).toList();
        var ripples = art.waters().stream().filter(w -> w.classId() == 751).toList();
        assertEquals(WaterCoverage.MASKED_RIPPLE_SURFACES, art.waterCoverage().get(751));
        assertEquals(18, ripples.size());
        assertEquals(180, ripples.stream().mapToInt(patch -> (patch.vertices().size() + 2) / 6).sum());
        for (var patch : ripples) {
            assertEquals(WaterMotion.FLAT_RIPPLE, patch.motion());
            assertEquals(2, patch.layers().size());
            assertTrue(patch.vertices().stream().allMatch(v -> v.z0() == v.z1()));
            assertTrue(patch.layers().stream().allMatch(layer -> art.textures().containsKey(layer.texture())));
        }
        assertEquals(List.of(38, 30, 38, 30, 38, 30, 38, 30, 4, 4, 48, 48, 48, 40, 94, 70, 82),
                 strips.stream().map(w -> w.vertices().size()).toList());
        assertEquals(38.463, strips.stream().filter(w -> w.classId() == 676)
                .mapToDouble(w -> w.bounds().minZ()).min().orElseThrow(), 0.001);
        assertEquals(82.25, strips.get(8).bounds().minZ());
        assertEquals(WaterMotion.RAPIDS_BOB, strips.get(10).motion());
        assertTrue(strips.get(10).vertices().stream().allMatch(v -> Math.abs(v.z0() - v.z1()) > 0.09f));
        var rapids = strips.get(10).vertices();
        assertTrue(rapids.get(0).z0() < rapids.get(0).z1());
        assertTrue(rapids.get(1).z0() > rapids.get(1).z1());
        assertTrue(rapids.get(2).z0() > rapids.get(2).z1());
        assertTrue(strips.get(11).vertices().getFirst().z0() > strips.get(11).vertices().getFirst().z1());
        assertEquals(WaterMotion.DARK_POOL_BOB, strips.getLast().motion());
        for (var water : strips) {
            assertEquals(WaterCoverage.AUTHORED_STRIPS, art.waterCoverage().get(water.classId()));
            assertEquals(2, water.layers().size());
            for (var layer : water.layers()) {
                assertEquals(water.classId() == 761 ? 40 : 48, layer.fix());
                assertEquals(new TextureKey(TextureTable.FX, water.classId() == 1225 ? 43 : 44), layer.texture());
                var texture = art.textures().get(layer.texture()).getFirst();
                assertEquals(128, texture.width());
                assertNotEquals(1, java.util.Arrays.stream(texture.colours()).distinct().count());
            }
        }
    }

    private void checked(Mesh mesh, Rac1LevelArt art, Set<TextureKey> used) {
        assertFalse(mesh.faces().isEmpty());
        for (var v : mesh.vertices()) {
            assertTrue(Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z()));
            assertTrue(Float.isFinite(v.u()) && Float.isFinite(v.v()) && Float.isFinite(v.nx())
                    && Float.isFinite(v.ny()) && Float.isFinite(v.nz()));
        }
        for (var face : mesh.faces()) {
            int vertices = mesh.vertices().size();
            assertTrue(face.a() >= 0 && face.a() < vertices && face.b() >= 0 && face.b() < vertices
                    && face.c() >= 0 && face.c() < vertices);
            var key = face.material().texture();
            if (key != null && used.add(key)) {
                var chain = art.textures().get(key);
                assertNotNull(chain);
                assertFalse(chain.isEmpty());
                for (int i = 1; i < chain.size(); i++) {
                    assertEquals(chain.get(i - 1).width() / 2, chain.get(i).width());
                    assertEquals(chain.get(i - 1).height() / 2, chain.get(i).height());
                }
            }
        }
    }
}
