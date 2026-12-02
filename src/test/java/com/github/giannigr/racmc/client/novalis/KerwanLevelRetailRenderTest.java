package com.github.giannigr.racmc.client.novalis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.kerwan.KerwanLevel;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import net.minecraft.world.phys.Vec3;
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
            assertEquals(TERRAIN_FRAGMENTS + CITY_TIES + CITY_SHRUBS + STATIC_LIGHTPOSTS, scene.parts().size(),
                    "All supported static draw bounds");
            assertEquals(10_638, scene.visibility().maskCount());
            verifyLandingViews(scene);
            verifySkyline(scene);
            verifyDeparture(scene);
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
