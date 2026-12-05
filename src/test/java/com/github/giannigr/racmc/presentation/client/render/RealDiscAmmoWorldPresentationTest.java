package com.github.giannigr.racmc.presentation.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.BlasterAmmoPickupArt;
import com.github.giannigr.racmc.games.rac1.asset.BombGloveArt;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.content.block.Rac1CrateFit;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.mojang.blaze3d.vertex.PoseStack;
import java.nio.file.Path;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "racmc.isoImage", matches = ".+")
class RealDiscAmmoWorldPresentationTest {
    private static final float TOLERANCE = 0.000002f;

    @Test
    void indexedRetailScaleAndSupportMatchTheClass511Crate() throws Exception {
        try (var outcome = new Rac1DiscValidator().inspect(Path.of(System.getProperty("racmc.isoImage")))) {
            assertTrue(outcome.isSupported(), outcome.result().message());
            var level = Rac1LevelAssets.load(outcome.image(), 1);
            var crate = Rac1AssetExtractor.readCrateAsset(level, Rac1Crates.AMMO);
            String sha1 = Rac1DiscCatalog.supported().byProductCode(outcome.result().productCode()).orElseThrow().imageSha1();
            var blaster = BlasterAmmoPickupArt.read(level, sha1);
            var bomb = BombGloveArt.ammo(level, sha1);
            assertEquals(0.041666668f, classScale(level, 511), TOLERANCE);
            assertEquals(0.025481286f, classScale(level, blaster.source().sourceId()), TOLERANCE);
            assertEquals(0.029134477f, classScale(level, bomb.source().sourceId()), TOLERANCE);
            assertEquals(1f, Rac1CrateFit.place(crate.mesh()).scale(), TOLERANCE);
            assertArrayEquals(new float[]{-0.5f, 0, -0.5f, 0.5f, 1, 0.5f},
                    bounds(crate.mesh(), new PoseStack()), TOLERANCE);

            var blasterFit = Rac1AmmoDrawing.BLASTER.worldFit(blaster);
            var bombFit = Rac1AmmoDrawing.BOMB_GLOVE.worldFit(bomb);
            assertEquals(-0.000024884f, blasterFit.supportY(), TOLERANCE);
            assertEquals(0, bombFit.supportY(), TOLERANCE);

            float[] blasterBounds = {-0.32152703f, 0, -0.32152703f, 0.32152703f, 0.61157572f, 0.32152703f};
            float[] bombBounds = {-0.38361344f, 0, -0.34309828f, 0.34309828f, 0.69922745f, 0.34309828f};
            for (float scale : new float[]{1f, 1.2f, .3f}) {
                var blasterPose = new PoseStack();
                blasterFit.apply(blasterPose, scale);
                assertArrayEquals(scaled(blasterBounds, scale), bounds(blaster.mesh(), blasterPose), TOLERANCE);
                var bombPose = new PoseStack();
                bombFit.apply(bombPose, scale);
                assertArrayEquals(scaled(bombBounds, scale), bounds(bomb.mesh(), bombPose), TOLERANCE);
            }
        }
    }

    private static float classScale(Rac1LevelAssets level, int id) throws Exception {
        return MobyClassReader.of(level.classBlob(level.coreIndex().mobyClass(id).offset())).scale();
    }

    private static float[] bounds(Rac1Mesh mesh, PoseStack pose) {
        var result = new float[]{Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (int vertex : mesh.indices()) {
            int i = vertex * 3;
            var point = pose.last().pose().transformPosition(
                    new Vector3f(mesh.positions()[i], mesh.positions()[i + 1], mesh.positions()[i + 2]));
            for (int axis = 0; axis < 3; axis++) {
                result[axis] = Math.min(result[axis], point.get(axis));
                result[axis + 3] = Math.max(result[axis + 3], point.get(axis));
            }
        }
        return result;
    }

    private static float[] scaled(float[] bounds, float scale) {
        var result = bounds.clone();
        for (int i = 0; i < result.length; i++) result[i] *= scale;
        return result;
    }
}
