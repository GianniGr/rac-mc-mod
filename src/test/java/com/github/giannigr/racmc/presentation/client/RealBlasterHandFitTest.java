package com.github.giannigr.racmc.presentation.client;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Optional read-only projection of imported animation using the production hand placement. */
class RealBlasterHandFitTest {
    @Test void importedReceiverAndAnimatedBoreUseTheFirstPersonCarryLane() throws Exception {
        String iso = System.getProperty("racmc.isoImage", "");
        assumeTrue(!iso.isBlank());
        try (var inspection = new Rac1DiscValidator().inspect(Path.of(iso))) {
            assertTrue(inspection.isSupported());
            var asset = Rac1AssetExtractor.readGadgetAsset(Rac1LevelAssets.load(inspection.image(), 1), 168);
            var ring = new ArrayList<Integer>();
            var unique = new HashSet<Vector3f>();
            var bind = asset.mesh().positions();
            for (int i = 0; i < bind.length; i += 3) {
                if (Math.abs(bind[i + 2] - .633463502) < .000001
                        && unique.add(new Vector3f(bind[i], bind[i + 1], bind[i + 2]))) ring.add(i);
            }
            assertEquals(12, ring.size());
            var display = BlasterWorldHandContractTest.display();
            var pose = new Rac1BlasterPose();
            for (boolean left : new boolean[]{false, true}) {
                for (float aspect : new float[]{1000 / 720f, 16 / 9f, 21 / 9f}) {
                    for (int fov : new int[]{65, 70, 90}) {
                        var projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 128);
                        var chain = Rac1BlasterAimTest.drawChain(display, projection, new Matrix4f(), left, true, 0);
                        var bore = chain.transformPosition(new Vector3f(.2305f, -.03f, .6335f));
                        for (float blend : new float[]{0, .5f, 1}) {
                            for (int key = 0; key < 15; key++) {
                                pose.update(asset, blend, key / 30f);
                                var correction = pose.muzzleCorrection();
                                var draw = new Matrix4f(chain).translate((float) correction.x(),
                                        (float) correction.y(), (float) correction.z());
                                var positions = pose.positions();
                                var center = new Vector3f();
                                for (int at : ring) center.add(positions[at], positions[at + 1], positions[at + 2]);
                                assertTrue(draw.transformPosition(center.div(12)).distance(bore) < 1e-5f);
                                float minX = 1, maxX = -1, minY = 1, maxY = -1;
                                for (int at = 0; at < positions.length; at += 3) {
                                    var vertex = draw.transformPosition(new Vector3f(
                                            positions[at], positions[at + 1], positions[at + 2]));
                                    assertTrue(vertex.z < -.05f);
                                    projection.transformProject(vertex);
                                    float outside = left ? -vertex.x : vertex.x;
                                    assertTrue(outside > .30f && outside < 1);
                                    assertTrue(vertex.y > -1 && vertex.y < .11f);
                                    minX = Math.min(minX, outside);
                                    maxX = Math.max(maxX, outside);
                                    minY = Math.min(minY, vertex.y);
                                    maxY = Math.max(maxY, vertex.y);
                                }
                                if (blend == 0 && key == 0 && fov == 70 && aspect == 16 / 9f) {
                                    assertTrue(maxX - minX > .37f && maxY - minY > .67f,
                                            "Held receiver must increase on screen as well as in camera space");
                                    assertTrue(minX > .40f && maxX > .78f && minY < -.76f && maxY < -.07f,
                                            "Held receiver must occupy the glove's low, outside carry area");
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
