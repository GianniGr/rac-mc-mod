package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomArt.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1TextureReader;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectiond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisRoomImporterTest {
    @TempDir Path temp;

    @Test
    void stripsKeepWindingAndKickMaterialChanges() throws Exception {
        Vertex[] vertices = {vertex(0), vertex(1), vertex(2), vertex(3)};
        var first = new Material(new TextureKey(TextureTable.TERRAIN, 47), false, true, -137, false, false);
        var second = new Material(new TextureKey(TextureTable.TERRAIN, 48), false, true, -128, false, false);
        byte[] strips = {-124, 0, 0, 0, -125, -128, 5, 0, -125, -128, -1, 0, 0, 0, 0, 0};
        byte[] indices = {0, 1, 2, 3, 0, 2, 3, 1, 2, 3, 0, 0};
        var triangles = new ArrayList<Triangle>();
        NovalisRoomTerrain.strips(NovalisRoomMedia.view(strips), indices, vertices,
                new Material[] {first, second}, 4, triangles);
        assertEquals(new Triangle(vertices[0], vertices[1], vertices[2], first), triangles.get(0));
        assertEquals(new Triangle(vertices[2], vertices[1], vertices[3], first), triangles.get(1));
        assertEquals(second, triangles.get(2).material());
        assertEquals(second, triangles.get(3).material());
        strips[6] = 4;
        assertThrows(AssetFormatException.class, () -> NovalisRoomTerrain.strips(NovalisRoomMedia.view(strips),
                indices, vertices, new Material[] {first, second}, 4, new ArrayList<>()));
    }

    @Test
    void signedTerrainUvUsesItsGsBiasAndPaletteUsesClutOrder() throws Exception {
        assertEquals(1f, NovalisRoomTerrain.uv((short) 4096));
        assertEquals(-0.5f, NovalisRoomTerrain.uv((short) -4096));
        byte[] palette = new byte[1024];
        palette[64] = 1;
        palette[65] = 2;
        palette[66] = 3;
        palette[67] = 64;
        var image = Rac1TextureReader.readIndexed(new byte[] {8}, 0, 1, 1, palette, 0);
        assertEquals(0x80010203, image.pixel(0, 0));
        assertThrows(AssetFormatException.class, () ->
                Rac1TextureReader.readIndexed(new byte[] {8}, 1, 1, 1, palette, 0));
        assertThrows(AssetFormatException.class, () ->
                Rac1TextureReader.readIndexed(new byte[] {8}, 0, 1, 1, palette, 1));
    }

    @Test
    void fogProfileReadsDisplayColorAndSourceDistances() throws Exception {
        var gameplay = NovalisRoomMedia.view(new byte[64]);
        int settings = 16;
        gameplay.putInt(0, settings);
        gameplay.putInt(settings + 0x0c, 12);
        gameplay.putInt(settings + 0x10, 34);
        gameplay.putInt(settings + 0x14, 56);
        gameplay.putFloat(settings + 0x18, 12 * 1024);
        gameplay.putFloat(settings + 0x1c, 19.5f * 1024);
        gameplay.putFloat(settings + 0x20, 200);
        gameplay.putFloat(settings + 0x24, 50);
        assertEquals(new NovalisRoomFog(0x0c2238, 12, 19.5f, 200, 50), NovalisRoomFog.read(gameplay));
        gameplay.putFloat(settings + 0x1c, 12 * 1024);
        assertThrows(AssetFormatException.class, () -> NovalisRoomFog.read(gameplay));
        gameplay.putInt(0, 41);
        assertThrows(AssetFormatException.class, () -> NovalisRoomFog.read(gameplay));
    }

    @Test
    void ntscRoomFromVerifiedLease() throws Exception {
        String pointer = System.getenv("RACMC_NOVALIS_NTSC_PROPERTIES");
        assumeTrue(pointer != null, "Approved NTSC pointer not supplied");
        Path iso;
        try {
            var config = Rac1MediaConfig.read(Path.of(pointer));
            assertNotNull(config, "Approved NTSC pointer did not resolve");
            iso = config.path();
        } catch (IOException failure) {
            throw new AssertionError("Approved NTSC pointer could not be read");
        }
        verify(iso, Rac1DiscRevision.NTSC_U_V1_00, List.of(688, 693, 692));
    }

    @Test
    void palRoomFromVerifiedLease() throws Exception {
        String pointer = System.getenv("RACMC_NOVALIS_PAL_POINTER");
        assumeTrue(pointer != null, "Approved PAL pointer not supplied");
        var isoPattern = Pattern.compile("(?i)[a-z]:[\\\\/][^\"\\r\\n]*?\\.iso(?=$|[\"\\s,;])");
        try (var reader = Files.newBufferedReader(Path.of(pointer))) {
            String firstLine = reader.readLine();
            var iso = isoPattern.matcher(firstLine == null ? "" : firstLine);
            assertTrue(iso.find(), "Approved PAL pointer did not resolve");
            verify(Path.of(iso.group()), Rac1DiscRevision.PAL_V2_00, List.of(692, 697, 696));
        } catch (IOException failure) {
            throw new AssertionError("Approved PAL pointer could not be read");
        }
    }

    private void verify(Path iso, Rac1DiscRevision revision, List<Integer> blocks) throws Exception {
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        var key = Rac1DiscIdentity.key(revision, profile);
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            assertThrows(IOException.class, () -> media.lease(iso, key));
            media.select(iso);
            long deadline = System.nanoTime() + Duration.ofMinutes(2).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            assertTrue(media.isReady(), "Approved retail revision did not pass complete media validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), key)) {
                assertEquals(revision, lease.revision());
                var art = NovalisRoomImporter.load(lease);
                assertEquals(new NovalisRoomFog(0x697fb4, 0, 240, 255, 102), art.fog());
                assertEquals(1528, art.terrain().size());
                assertEquals(List.of(8, 96, 128, 528, 768), componentSizes(art.terrain()));
                assertEquals(23, art.props().size());
                assertEquals(1135, art.props().getFirst().classId());
                assertEquals(962, art.props().getFirst().placementId());
                assertEquals(10, art.props().stream().filter(p -> p.classId() == 304).count());
                assertEquals(10, art.props().stream().filter(p -> p.triangles().stream()
                        .anyMatch(t -> t.material().chrome())).count());
                assertEquals(253.863800, art.pad().x(), 0.00001);
                assertEquals(128.129501, art.pad().y(), 0.00001);
                assertEquals(54.468517, art.pad().z(), 0.00001);
                assertEquals(1.838649, art.pad().sourceYaw(), 0.00001);
                var pad = art.props().getFirst().triangles().stream()
                        .flatMap(t -> List.of(t.a(), t.b(), t.c()).stream()).toList();
                double nearest = pad.stream().mapToDouble(v -> Math.hypot(v.x() - art.pad().x(),
                        v.y() - art.pad().y())).min().orElseThrow();
                double farthest = pad.stream().mapToDouble(v -> Math.hypot(v.x() - art.pad().x(),
                        v.y() - art.pad().y())).max().orElseThrow();
                double highest = pad.stream().mapToDouble(Vertex::z).max().orElseThrow();
                double lowest = pad.stream().mapToDouble(Vertex::z).min().orElseThrow();
                System.out.printf("%s room pad visual: radial %.6f..%.6f, z offset %.6f..%.6f%n",
                        revision, nearest, farthest, lowest - art.pad().z(), highest - art.pad().z());
                assertEquals(0, nearest, 0.00001);
                assertEquals(2.085928, farthest, 0.00001);
                assertEquals(-0.008026, lowest - art.pad().z(), 0.00001);
                assertEquals(0.274747, highest - art.pad().z(), 0.00001);
                var anchor = NovalisGoldRoom.sourceToWorld(art.pad().x(), art.pad().y(), art.pad().z());
                assertEquals(0, anchor.distanceTo(NovalisGoldRoom.PAD_POSITION), 0.00001);
                assertEquals(NovalisGoldRoom.PAD_YAW, NovalisGoldRoom.sourceToWorldYaw(art.pad().sourceYaw()), 0.00001);
                verifyArrivalView(art, anchor, revision);
                var header = Rac1LevelHeader.read(lease, Rac1DiscTables.read(lease).levelSector(1));
                var data = Rac1LevelData.read(lease, header);
                var index = NovalisRoomMedia.view(lease.readBytes(data.base() + data.coreIndexOffset(),
                        data.coreIndexSize()));
                int at = index.getInt(0x34) + 72 * 16;
                assertEquals(blocks, List.of(NovalisRoomMedia.u16(index, at + 10),
                        NovalisRoomMedia.u16(index, at + 12), NovalisRoomMedia.u16(index, at + 14)));
                var mips = art.textures().get(new TextureKey(TextureTable.TERRAIN, 72));
                assertEquals(List.of(128, 64, 32, 16), mips.stream().map(t -> t.width()).toList());
                assertTrue(mips.stream().allMatch(t -> Arrays.stream(t.colours()).distinct().count() > 1),
                        "All four imported texture 72 levels must have nonuniform source pixels");
                media.invalidateLeases();
                assertThrows(IOException.class, () -> NovalisRoomImporter.load(lease));
            }
        }
    }

    /** Bounded CPU sample of the textured terrain seen from the native test pad, without a GPU. */
    private static void verifyArrivalView(NovalisRoomArt art, Vec3 anchor, Rac1DiscRevision revision) {
        var eye = anchor.add(0, 1.62, 0);
        var triangles = art.terrain().stream().map(t ->
                new ViewTriangle(t, position(t.a()), position(t.b()), position(t.c()))).toList();
        var eyeVector = vector(eye);
        var seenMaterials = new HashSet<Integer>();
        var seenPixels = new HashSet<Integer>();
        for (double offset : new double[] {-0.45, 0, 0.45}) {
            double yaw = art.pad().sourceYaw() + offset;
            for (float rise : new float[] {-0.42f, 0, 0.42f}) {
                var ray = NovalisGoldRoom.sourceToWorldDirection((float) Math.cos(yaw), (float) Math.sin(yaw), rise);
                var direction = vector(ray);
                ViewTriangle nearest = null;
                double distance = 18;
                for (var candidate : triangles) {
                    double hit = Intersectiond.intersectRayTriangle(eyeVector, direction, vector(candidate.a()),
                            vector(candidate.b()), vector(candidate.c()), 0.0000001);
                    if (hit > 0 && hit < distance) {
                        nearest = candidate;
                        distance = hit;
                    }
                }
                assertNotNull(nearest, "Controlled arrival sightline missed the original room terrain");
                var texture = nearest.source().material().texture();
                seenMaterials.add(texture.id());
                var sample = nearest.pixel(art, eye.add(ray.scale(distance)));
                assertTrue((sample >>> 24) > 0 && (sample & 0x00ffffff) != 0,
                        "A controlled sightline samples a visible lit texel");
                seenPixels.add(sample);
            }
        }
        assertTrue(seenMaterials.size() >= 3 && seenPixels.size() >= 4,
                "Controlled view should show several original surfaces and nonuniform colors");
        System.out.printf("%s arrival CPU probe: 9 terrain hits, %d materials, %d distinct lit texel samples%n",
                revision, seenMaterials.size(), seenPixels.size());
    }

    private record ViewTriangle(Triangle source, Vec3 a, Vec3 b, Vec3 c) {
        int pixel(NovalisRoomArt art, Vec3 hit) {
            var ab = b.subtract(a);
            var ac = c.subtract(a);
            var ap = hit.subtract(a);
            double ab2 = ab.dot(ab), ac2 = ac.dot(ac), mix = ab.dot(ac), determinant = ab2 * ac2 - mix * mix;
            double weightB = (ac2 * ap.dot(ab) - mix * ap.dot(ac)) / determinant;
            double weightC = (ab2 * ap.dot(ac) - mix * ap.dot(ab)) / determinant;
            double weightA = 1 - weightB - weightC;
            var state = source.material();
            var texture = art.textures().get(state.texture()).getFirst();
            double u = source.a().u() * weightA + source.b().u() * weightB + source.c().u() * weightC;
            double v = source.a().v() * weightA + source.b().v() * weightB + source.c().v() * weightC;
            int texel = texture.pixel(texel(u, texture.width(), state.clampS()),
                    texel(v, texture.height(), state.clampT()));
            int out = texel & 0xff000000;
            for (int shift = 0; shift <= 16; shift += 8) {
                double lit = ((source.a().argb() >> shift) & 255) * weightA
                        + ((source.b().argb() >> shift) & 255) * weightB
                        + ((source.c().argb() >> shift) & 255) * weightC;
                out |= Math.clamp((int) (lit * ((texel >> shift) & 255) / 128), 0, 255) << shift;
            }
            return out;
        }

        private static int texel(double uv, int size, boolean clamp) {
            int position = (int) Math.floor(uv * size);
            return clamp ? Math.clamp(position, 0, size - 1) : Math.floorMod(position, size);
        }
    }

    private static Vec3 position(Vertex source) {
        return NovalisGoldRoom.sourceToWorld(source.x(), source.y(), source.z());
    }

    private static Vector3d vector(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    private record Point(double x, double y, double z) implements Comparable<Point> {
        Point(Vertex p) { this(p.x(), p.y(), p.z()); }
        @Override public int compareTo(Point p) {
            int order = Double.compare(x, p.x);
            if (order == 0) order = Double.compare(y, p.y);
            return order == 0 ? Double.compare(z, p.z) : order;
        }
    }

    private record Edge(Point first, Point second) {
        static Edge of(Vertex a, Vertex b) {
            Point left = new Point(a), right = new Point(b);
            return left.compareTo(right) < 0 ? new Edge(left, right) : new Edge(right, left);
        }
    }

    private static List<Integer> componentSizes(List<Triangle> triangles) {
        var edges = new HashMap<Edge, Integer>();
        int[] parents = new int[triangles.size()];
        for (int i = 0; i < parents.length; i++) parents[i] = i;
        for (int i = 0; i < parents.length; i++) {
            var t = triangles.get(i);
            for (Edge edge : List.of(Edge.of(t.a(), t.b()), Edge.of(t.b(), t.c()), Edge.of(t.c(), t.a()))) {
                Integer previous = edges.putIfAbsent(edge, i);
                if (previous != null) parents[root(parents, i)] = root(parents, previous);
            }
        }
        var counts = new HashMap<Integer, Integer>();
        for (int i = 0; i < parents.length; i++) counts.merge(root(parents, i), 1, Integer::sum);
        return counts.values().stream().sorted().toList();
    }

    private static int root(int[] parents, int i) {
        while (parents[i] != i) i = parents[i];
        return i;
    }

    private static Vertex vertex(double x) {
        return new Vertex(x, 0, 0, 0, 0, 0xff808080, 0, 0, 1);
    }
}
