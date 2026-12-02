package com.github.giannigr.racmc.client.novalis;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    @TempDir Path temp;

    @Test
    void ntscCityRenderInputs() throws Exception {
        verify("RACMC_KERWAN_LEVEL_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palCityRenderInputs() throws Exception {
        verify("RACMC_KERWAN_LEVEL_PAL", Rac1DiscRevision.PAL_V2_00);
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
            assertEquals(1_006 + 5_105 + 985, scene.parts().size(), "All supported static draw bounds");
            assertEquals(10_638, scene.visibility().maskCount());
            verifyLandingViews(scene);
            assertTrue(scene.pages().stream().allMatch(page -> page.bytes() <= NovalisLevelScene.PAGE_BYTES));
            assertNull(scene.originalPadBounds());
            assertTrue(scene.movingAnchors().isEmpty());
            assertNull(profile.hooks().firstDepartureTile());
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

        var projection = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9, 0.05f, 512);
        var eye = landing.add(0, 1.62, 0);
        boolean terrain = false;
        boolean props = false;
        for (int step = 0; step < 8; step++) {
            double yaw = step * Math.PI / 4;
            var camera = new Matrix4f().lookAlong(new Vector3f((float) Math.cos(yaw), -0.15f, (float) Math.sin(yaw)),
                    new Vector3f(0, 1, 0));
            var view = NovalisLevelView.from(eye, 8, scene.worldToSource(), scene.visibility(), camera, projection);
            terrain |= hasOpaqueGeometry(scene, view, Rac1LevelArt.TextureTable.TERRAIN);
            props |= hasOpaqueGeometry(scene, view, Rac1LevelArt.TextureTable.TIE);
        }
        assertTrue(terrain, "The landing draws original city terrain through the runtime frustum");
        assertTrue(props, "The landing draws original city props through the runtime frustum");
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
