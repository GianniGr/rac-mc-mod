package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisLevelImporter;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.time.Duration;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Private in-place source verification and CPU draw selection; does not initialize GL. */
class NovalisLevelRetailRenderTest {
    @TempDir Path temp;

    @Test
    void ntscLandingInteriorAndWaterRenderInputs() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palLandingInteriorAndWaterRenderInputs() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            assertTrue(media.isReady(), "Retail source failed complete media validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                long before = System.nanoTime();
                var art = NovalisLevelImporter.load(lease);
                long imported = System.nanoTime();
                var scene = NovalisLevelScene.prepare(art, NovalisLevelDisplay.sourceToWorld(),
                        NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
                long packed = System.nanoTime();
                lease.checkValid();
                assertEquals(128, scene.dryMotion().size());
                assertEquals(125, scene.dryMotion().values().stream().filter(NovalisDryMotionDraw.Binding::reactive).count());
                assertTrue(scene.pages().stream().flatMap(page -> page.spans().stream())
                        .anyMatch(span -> span.dryFrame() == 61));
                assertEquals(art.terrain().size() + art.instances().size() - 4, scene.parts().size());
                assertEquals(3, NovalisLevelScene.exteriorInstances(art).stream()
                        .filter(i -> i.parentPlacementId() == 961).count());
                assertEquals(0, NovalisLevelScene.exteriorInstances(art).stream()
                        .filter(i -> i.parentPlacementId() == 962).count());
                assertEquals(35, scene.waterSurfaces().size());
                assertEquals(art.waters().stream().flatMap(water -> water.layers().stream())
                        .map(Rac1LevelArt.WaterLayer::texture).distinct().count(), scene.textures().stream()
                        .filter(t -> t.key() != null && t.key().table() == TextureTable.FX).count());
                var liquid = new NovalisWaterVolume(Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID,
                        NovalisLevel.EXTERIOR_COLLISION));
                var fallback = NovalisWaterSurfaceFallback.prepare(liquid, art.waters(),
                        NovalisLevelDisplay.sourceToWorld(), scene.origin(), NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
                assertFalse(fallback.isEmpty());
                assertTrue(fallback.stream().allMatch(surface -> surface.points().size() <= 78));
                assertTrue(fallback.stream().noneMatch(surface -> surface.part().bounds().contains(NovalisLevel.WORLD_ORIGIN)));
                System.out.printf("%s bed-backed fallback batches: %d%n", revision, fallback.size());
                assertTrue(scene.pages().stream().allMatch(page -> page.bytes() <= NovalisLevelScene.PAGE_BYTES));
                assertTrue(scene.parts().stream().anyMatch(part -> part.bounds().maxY > 145.5));
                var room = art.terrain().stream().filter(f -> art.visibility().visible(1992, f.visibilityBit())).toList();
                assertEquals(24, room.size());
                assertEquals(1971, art.visibility().maskAt(253.863800, 128.129501, 56.27));
                assertEquals(2572, art.visibility().maskAt(253.863800, 128.129501, 83.3));
                assertTrue(room.stream().allMatch(f -> art.visibility().visible(1971, f.visibilityBit())));
                assertTrue(room.stream().noneMatch(f -> art.visibility().visible(2572, f.visibilityBit())));

                AABB pad = scene.originalPadBounds();
                assertNotNull(pad);
                var portal = NovalisLevel.sourceToWorld(158.973312, 139.313293, 60);
                assertTrue(pad.contains(portal));
                assertEquals(65 + .75 * .274747, pad.maxY - .001, .00001);
                Vec3 landing = NovalisLevel.WORLD_ORIGIN;
                var landingView = probe(scene, "landing to original pad", landing, portal);
                assertTrue(landingView.sees(scene.parts().stream().filter(part -> part.bounds() == pad)
                        .findFirst().orElseThrow()), "Actual #961 art is selected in the view from the landing");
                checkTieDrawDistance(art, scene);
                probe(scene, "Waterworks passage",
                        world(244.472, 125.022, 81.511), world(255.860, 143.616, 82.5));
                probe(scene, "Mushroom Cave",
                        world(109.813, 93.464, 57), world(112.73, 100.98, 56.9));
                probe(scene, "crater river",
                        world(173.754, 174.734, 40.786), world(159.505, 208.443, 40));
                checkDepartureSurface(scene);
                NovalisLevelBerthFit.verify(art, scene);
                NovalisLevelVisibilitySweep.report(scene);
                System.out.printf("%s verified CPU stages: %.1f ms decode/import; %.1f ms scene packing%n",
                        revision, (imported - before) / 1e6, (packed - imported) / 1e6);
                System.out.printf("%s CPU resident set: %,d parts, %,d pages, %,d textures, "
                                + "%,d geometry bytes, %,d texture bytes%n",
                        revision, scene.parts().size(), scene.pages().size(), scene.textures().size(),
                        scene.pages().stream().mapToLong(NovalisLevelScene.Page::bytes).sum(),
                        scene.textures().stream().mapToLong(NovalisLevelScene.Texture::bytes).sum());
            }
        }
    }

    private static Vec3 world(double x, double y, double z) {
        return NovalisLevel.sourceToWorld(x, y, z);
    }

    private static void checkTieDrawDistance(Rac1LevelArt art, NovalisLevelScene scene) {
        var landing = NovalisLevel.WORLD_ORIGIN;
        var east = probe(scene, "landing facing east", landing, landing.add(1, 1.62, 0));
        var cave = probe(scene, "cave approach", new Vec3(2, 66, 15), new Vec3(2, 67.62, 16));
        var instances = NovalisLevelScene.exteriorInstances(art);
        for (int i = 0; i < instances.size(); i++) {
            var instance = instances.get(i);
            if (instance.key().kind() != SceneryKind.TIE) {
                continue;
            }
            int id = instance.id();
            var part = scene.parts().get(art.terrain().size() + i);
            assertEquals(540, part.drawDistance(), "Level 01 tie " + id + " packed world cap");
            if (id < 4) {
                assertTrue(east.sees(part), "Landing tie " + id + " survives its decoded distance cap");
            } else if (id == 821) {
                assertTrue(cave.sees(part), "Cave tie 821 is already admitted before the camera reaches it");
            }
        }
    }

    private static NovalisLevelView probe(NovalisLevelScene scene, String label, Vec3 feet, Vec3 target) {
        Vec3 eye = feet.add(0, 1.62, 0);
        Vec3 forward = target.subtract(eye).normalize();
        var camera = new Matrix4f().lookAlong(forward.toVector3f(), new Vector3f(0, 1, 0));
        var projection = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9, 0.05f, 512);
        var frustum = new Frustum(camera, projection);
        frustum.prepare(eye.x, eye.y, eye.z);
        var view = NovalisLevelView.from(eye, forward, 8, scene.worldToSource(), scene.visibility(), frustum::isVisible);
        int opaquePages = 0;
        int alphaRanges = 0;
        int selectedFaces = 0;
        for (var page : scene.pages()) {
            int visible = 0;
            for (var span : page.spans()) {
                if (span.dryFrame() == 0 && view.sees(span.part())) {
                    visible++;
                    selectedFaces += span.count() / 3;
                }
            }
            if (page.material().alpha() == Alpha.BLEND) {
                alphaRanges += visible;
            } else if (visible > 0) {
                opaquePages++;
            }
        }
        long water = scene.waterSurfaces().stream().filter(surface -> view.sees(surface.part())).count();
        assertTrue(opaquePages > 0, label);
        assertTrue(selectedFaces > 100, label);
        System.out.printf("%s CPU draw selection: PVS %d, %d pages, %d alpha ranges, %,d faces, %d water strips%n",
                label, view.mask(), opaquePages, alphaRanges, selectedFaces, water);
        return view;
    }

    private static void checkDepartureSurface(NovalisLevelScene scene) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        int coplanar = 0;
        for (double x : new double[] {1.125, 1.5, 2, 2.5, 2.875}) {
            for (double z : new double[] {1.125, 1.5, 2, 2.5, 2.875}) {
                double height = terrainHeightNearDeparture(scene, x, z, false);
                assertTrue(Double.isFinite(height), "Original landing floor under the separate native departure marker");
                low = Math.min(height, low);
                high = Math.max(height, high);
                if (Math.abs(height - 65) < .001) {
                    coplanar++;
                }
            }
        }
        System.out.printf("Native departure artwork fit: terrain Y %.6f..%.6f, %d/25 coplanar samples%n",
                low, high, coplanar);
        assertEquals(25, coplanar, "All native marker squares share the thin intentional terrain mask");
    }

    static double terrainHeightNearDeparture(NovalisLevelScene scene, double x, double z, boolean opaqueOnly) {
        double best = Double.NEGATIVE_INFINITY;
        for (var page : scene.pages()) {
            var texture = page.material().texture();
            if (texture == null || texture.table() != TextureTable.TERRAIN
                    || opaqueOnly && page.material().alpha() == Alpha.BLEND) {
                continue;
            }
            var vertices = ByteBuffer.wrap(page.vertices()).order(ByteOrder.nativeOrder());
            var indices = ByteBuffer.wrap(page.indices()).order(ByteOrder.nativeOrder());
            for (var span : page.spans()) {
                AABB box = span.part().bounds();
                if (x < box.minX || x > box.maxX || z < box.minZ || z > box.maxZ
                        || box.maxY < 64.5 || box.minY > 65.5) {
                    continue;
                }
                for (int i = span.first(); i < span.first() + span.count(); i += 3) {
                    double y = height(vertices, indices, i, x - scene.origin().x, z - scene.origin().z)
                            + scene.origin().y;
                    if (y >= 64.5 && y <= 65.5) {
                        best = Math.max(y, best);
                    }
                }
            }
        }
        return best;
    }

    private static double height(ByteBuffer vertices, ByteBuffer indices, int index, double x, double z) {
        int a = offset(indices, index);
        int b = offset(indices, index + 1);
        int c = offset(indices, index + 2);
        double ax = vertices.getFloat(a), az = vertices.getFloat(a + 8);
        double bx = vertices.getFloat(b), bz = vertices.getFloat(b + 8);
        double cx = vertices.getFloat(c), cz = vertices.getFloat(c + 8);
        double determinant = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz);
        if (Math.abs(determinant) < 1e-8) {
            return Double.NaN;
        }
        double u = ((bz - cz) * (x - cx) + (cx - bx) * (z - cz)) / determinant;
        double v = ((cz - az) * (x - cx) + (ax - cx) * (z - cz)) / determinant;
        double w = 1 - u - v;
        return Math.min(u, Math.min(v, w)) < -1e-6 ? Double.NaN
                : u * vertices.getFloat(a + 4) + v * vertices.getFloat(b + 4) + w * vertices.getFloat(c + 4);
    }

    static int offset(ByteBuffer indices, int index) {
        return Short.toUnsignedInt(indices.getShort(index * Short.BYTES)) * NovalisLevelScene.VERTEX_BYTES;
    }
}
