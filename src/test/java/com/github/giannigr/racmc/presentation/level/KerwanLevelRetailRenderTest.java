package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanVersaTargets;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectiond;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** In-place verified Level 03 preparation. No window, GL context or retail export. */
class KerwanLevelRetailRenderTest {
    private static final int TERRAIN_FRAGMENTS = 1_006;
    private static final int CITY_TIES = 5_105;
    private static final int CITY_SHRUBS = 985;
    private static final int STATIC_LIGHTPOSTS = 4;
    private static final Matrix4f PROJECTION = new Matrix4f()
            .perspective((float) Math.toRadians(70), 16f / 9, 0.05f, 512);

    @TempDir Path temp;

    @Test
    void ntscCityRenderInputs() throws Exception {
        verify("RACMC_KERWAN_LEVEL_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palCityRenderInputs() throws Exception {
        verify("RACMC_KERWAN_LEVEL_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    @Test
    void cutoutRequiresTheExactLoadedMarkerAndExcludesBlendedTerrain() {
        var marker = KerwanLevelPresentation.PROFILE.hooks().departureMarker();
        var expected = KerwanLevel.DEPARTURE_FLOOR;
        assertEquals(expected, marker.firstTile());
        assertTrue(marker.appliesInPass(false));
        assertFalse(marker.appliesInPass(true));
        assertEquals(1, marker.presentTiles(pos -> true, expected::equals));
        assertEquals(1, marker.presentTiles(pos -> true, pos -> true), "Cannot cover surrounding tiles");
        assertEquals(0, marker.presentTiles(pos -> true, pos -> !expected.equals(pos)), "Marker absent or edited");
        assertEquals(0, marker.presentTiles(pos -> false, pos -> {
            throw new AssertionError("Must not query an unloaded block");
        }));
    }

    @Test
    void returnLabelFollowsTheLiveNativeMarkerWithoutMedia() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var eye = KerwanLevel.ARRIVAL.add(0, 1.62, 0);
        var floor = KerwanLevel.DEPARTURE_FLOOR;
        var nativeBlock = Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
        var anchor = KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye, floor::equals, pos -> {
            assertEquals(floor, pos);
            return nativeBlock;
        });
        assertEquals(new Vec3(-2.5, 65.875, 1.5), anchor);
        assertNull(KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye, floor::equals,
                pos -> Blocks.STONE_BRICKS.defaultBlockState()));
        assertNull(KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye, floor::equals,
                pos -> Blocks.AIR.defaultBlockState()));
        assertNull(KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye,
                floor.east()::equals, pos -> { throw new AssertionError("Queried an unloaded tile"); }));
        assertEquals(anchor, KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye, floor::equals,
                pos -> nativeBlock), "The current marker is recognized after the chunk loads again");
        assertNull(KerwanReturnAppearance.anchor(Level.OVERWORLD, eye, pos -> {
            throw new AssertionError("Queried another level");
        }, pos -> nativeBlock));
        assertNull(KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye.add(0, 0, 17), floor::equals,
                pos -> nativeBlock));
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete validation");
            assertEquals(revision, media.attemptResult().orElseThrow().revision());

            var profile = KerwanLevelPresentation.PROFILE;
            assertEquals(Rac1ArtLevel.KERWAN, profile.artLevel());
            assertEquals(KerwanLevel.LEVEL, profile.dimension());
            var selected = media.configuredPath().orElseThrow();
            long generation = media.generation();
            var scene = Rac1LevelDisplay.prepare(profile, media, selected, generation);
            var targets = scene.parts().stream().map(NovalisLevelScene.Part::versaTarget)
                    .filter(Objects::nonNull).toList();
            assertEquals(KerwanVersaTargets.PLACEMENTS.targets(), targets, "Only the admitted pair has target art");
            var pull = scene.parts().stream().filter(part -> targets.getFirst().equals(part.versaTarget()))
                    .findFirst().orElseThrow();
            var swing = scene.parts().stream().filter(part -> targets.getLast().equals(part.versaTarget()))
                    .findFirst().orElseThrow();
            var pullMotion = scene.dryMotion().get(pull.ordinal());
            assertNotNull(pullMotion, "Pull art must supply its local sequence");
            assertEquals(36, pullMotion.times().size());
            assertEquals(.6, pullMotion.duration(), .0001);
            assertEquals(Set.of(swing.ordinal()), scene.swingTargets().keySet(), "Only Swing follows player bearing");
            assertTrue(scene.swingGlints().containsKey(swing.ordinal()));
            verifyTargetCoverage(scene, pull, SwingshotMedia.PULL_TARGET_TRIANGLES, 36);
            verifyTargetCoverage(scene, swing, SwingshotMedia.SWING_TARGET_TRIANGLES, 0);
            assertEquals(TERRAIN_FRAGMENTS + CITY_TIES + CITY_SHRUBS + STATIC_LIGHTPOSTS + targets.size(),
                    scene.parts().size(), "All supported scene draw bounds");
            assertEquals(10_638, scene.visibility().maskCount());
            verifyLandingViews(scene);
            verifySkyline(scene);
            verifyDeparture(scene);
            verifyReturnLabelSightlines(scene);
            assertTrue(scene.pages().stream().allMatch(page -> page.bytes() <= NovalisLevelScene.PAGE_BYTES));
            assertTrue(scene.waterSurfaces().isEmpty(), "Kerwan's liquid grid is not a Novalis overlay");
            assertNull(scene.originalPadBounds());
            assertTrue(scene.movingAnchors().isEmpty());
            System.out.printf("%s Kerwan: %,d parts, %,d pages, %,d textures, %d water strips%n",
                    revision, scene.parts().size(), scene.pages().size(), scene.textures().size(),
                    scene.waterSurfaces().size());

            media.invalidateLeases();
            assertThrows(IOException.class, () -> Rac1LevelDisplay.prepare(profile, media, selected, generation),
                    "A prepared frame cannot reuse the previous media generation");
        }
    }

    private static void verifyTargetCoverage(NovalisLevelScene scene, NovalisLevelScene.Part part,
                                             int triangles, int lastFrame) {
        int[] indicesPerFrame = new int[lastFrame + 1];
        for (var page : scene.pages()) {
            for (var span : page.spans()) {
                if (span.part() != part) continue;
                var material = page.material();
                assertEquals(Rac1LevelArt.Alpha.ENTITY_CUTOUT, material.alpha());
                assertFalse(material.clampS());
                assertFalse(material.clampT());
                assertEquals(0, material.mipBias());
                indicesPerFrame[span.dryFrame()] += span.count();
            }
        }
        for (int indices : indicesPerFrame) {
            assertEquals(triangles * 3, indices, "Each submitted pose contains the entire authored class mesh");
        }
    }

    private static void verifyLandingViews(NovalisLevelScene scene) {
        Vec3 landing = KerwanLevel.WORLD_ORIGIN;
        var source = scene.worldToSource().transformPosition(new Vector3d(landing.x, landing.y, landing.z));
        assertEquals(0, new Vec3(source.x, source.y, source.z).distanceTo(KerwanLevel.SOURCE_ORIGIN), 1e-8);

        var eye = landing.add(0, 1.62, 0);
        boolean terrain = false;
        boolean props = false;
        for (int step = 0; step < 8; step++) {
            double yaw = step * Math.PI / 4;
            var view = view(scene, eye, new Vec3(Math.cos(yaw), -0.15, Math.sin(yaw)));
            terrain |= hasOpaqueGeometry(scene, view, Rac1LevelArt.TextureTable.TERRAIN);
            props |= hasOpaqueGeometry(scene, view, Rac1LevelArt.TextureTable.TIE);
        }
        assertTrue(terrain, "The landing draws original city terrain through the runtime frustum");
        assertTrue(props, "The landing draws original city props through the runtime frustum");
    }

    private static void verifySkyline(NovalisLevelScene scene) {
        var landingEye = KerwanLevel.WORLD_ORIGIN.add(0, 1.62, 0);
        assertTower(scene, landingEye, 3_034, 834, 95.79);
        assertTower(scene, landingEye, 3_034, 830, 111.85);
        var plazaEye = KerwanLevel.sourceToWorld(264, 141, 52.16);
        assertTower(scene, plazaEye, 2_105, 830, 111.85);
    }

    private static void verifyDeparture(NovalisLevelScene scene) {
        var tile = KerwanLevel.DEPARTURE_FLOOR;
        for (double dx : new double[] {0.125, 0.5, 0.875}) {
            for (double dz : new double[] {0.125, 0.5, 0.875}) {
                double height = NovalisLevelRetailRenderTest.terrainHeightNearDeparture(scene,
                        tile.getX() + dx, tile.getZ() + dz, true);
                assertEquals(tile.getY() + 1, height, 1e-6, "Original opaque terrain is coplanar with the marker");
            }
        }
    }

    private static void verifyReturnLabelSightlines(NovalisLevelScene scene) {
        var landingEye = KerwanLevel.ARRIVAL.add(0, 1.62, 0);
        for (var eye : new Vec3[] {landingEye, landingEye.add(0, 0, -2)}) {
            var anchor = KerwanReturnAppearance.anchor(KerwanLevel.LEVEL, eye, KerwanLevel.DEPARTURE_FLOOR::equals,
                    pos -> Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
            var right = anchor.subtract(eye).cross(new Vec3(0, 1, 0)).normalize();
            for (double across : new double[] {-0.875, 0, 0.875}) {
                for (double up : new double[] {-0.12, 0, 0.12}) {
                    var target = anchor.add(right.scale(across)).add(0, up, 0);
                    assertFalse(intersectsArt(scene, eye, target),
                            () -> "Imported geometry obscures the return label from " + eye + " to " + target);
                }
            }
        }
    }

    private static boolean intersectsArt(NovalisLevelScene scene, Vec3 eye, Vec3 target) {
        var bounds = new AABB(eye, target);
        var start = vector(eye.subtract(scene.origin()));
        var end = vector(target.subtract(scene.origin()));
        var direction = end.sub(start, new Vector3d());
        var a = new Vector3d();
        var b = new Vector3d();
        var c = new Vector3d();
        for (var page : scene.pages()) {
            var vertices = ByteBuffer.wrap(page.vertices()).order(ByteOrder.nativeOrder());
            var indices = ByteBuffer.wrap(page.indices()).order(ByteOrder.nativeOrder());
            for (var span : page.spans()) {
                if (!span.part().bounds().intersects(bounds)) continue;
                for (int i = span.first(); i < span.first() + span.count(); i += 3) {
                    readVertex(vertices, indices, i, a);
                    readVertex(vertices, indices, i + 1, b);
                    readVertex(vertices, indices, i + 2, c);
                    double hit = Intersectiond.intersectRayTriangle(start, direction, a, b, c, 1e-8);
                    if (hit > 0 && hit <= 1) return true;
                }
            }
        }
        return false;
    }

    private static Vector3d vector(Vec3 point) {
        return new Vector3d(point.x, point.y, point.z);
    }

    private static void readVertex(ByteBuffer vertices, ByteBuffer indices, int index, Vector3d out) {
        int offset = NovalisLevelRetailRenderTest.offset(indices, index);
        out.set(vertices.getFloat(offset), vertices.getFloat(offset + 4), vertices.getFloat(offset + 8));
    }

    private static void assertTower(NovalisLevelScene scene, Vec3 eye, int mask, int tiePlacement, double sourceTop) {
        // The packer orders terrain first, then the supported TIEs by native ordinal.
        var tower = scene.parts().get(TERRAIN_FRAGMENTS + tiePlacement);
        double expectedHeight = KerwanLevel.sourceToWorld(0, 0, sourceTop).y;
        assertEquals(expectedHeight, tower.bounds().maxY, 0.02, "Surveyed original tower " + tiePlacement);
        var forward = tower.bounds().getCenter().subtract(eye).normalize();
        var toward = view(scene, eye, forward);
        assertEquals(mask, toward.mask());
        assertTrue(scene.visibility().visible(mask, tower.visibilityBit()));
        assertTrue(toward.sees(tower), "Skyline tower is drawn within the native 8-chunk viewport");
        assertFalse(view(scene, eye, forward.scale(-1)).sees(tower), "Looking away culls the same tower");
    }

    private static NovalisLevelView view(NovalisLevelScene scene, Vec3 eye, Vec3 forward) {
        var camera = new Matrix4f().lookAlong(forward.toVector3f(), new Vector3f(0, 1, 0));
        return NovalisLevelView.from(eye, 8, scene.worldToSource(), scene.visibility(), camera, PROJECTION);
    }

    private static boolean hasOpaqueGeometry(NovalisLevelScene scene, NovalisLevelView view,
                                              Rac1LevelArt.TextureTable table) {
        return scene.pages().stream().anyMatch(page -> {
            var texture = page.material().texture();
            return texture != null && texture.table() == table
                    && page.material().alpha() != Rac1LevelArt.Alpha.BLEND
                    && page.spans().stream().anyMatch(span -> view.sees(span.part()));
        });
    }
}
