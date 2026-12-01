package com.github.giannigr.racmc.client.actions;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.actions.WrenchGroundSwing;
import com.github.giannigr.racmc.actions.WrenchSteveRig;
import com.github.giannigr.racmc.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.client.render.Rac1WrenchItemRenderer;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

class WrenchGroundProjectionTest {
    @Test void noMediaKeepsAllThreeDistinctMirroredGesturesAndTheHeldSocket() {
        var rendering = new WrenchGroundRendering(null, null);
        var a = rendering.pose(frame(WrenchGroundSwing.A, 12, 0, false), false);
        var b = rendering.pose(frame(WrenchGroundSwing.B, 12, 24, false), false);
        var c = rendering.pose(frame(WrenchGroundSwing.C, 12, 16, false), false);
        assertNotEquals(a.body().right(), b.body().right());
        assertNotEquals(b.body().right(), c.body().right());
        var mirror = rendering.pose(frame(WrenchGroundSwing.A, 12, 0, true), false);
        assertEquals(-a.body().right().x(), mirror.body().left().x());
        assertEquals(-a.body().right().yRot(), mirror.body().left().yRot());
        assertEquals(1, rendering.mesh(frame(WrenchGroundSwing.C, 30, 16, false)).current().sequence());
        assertAdmittedHandoff(rendering, false, false);
    }

    @Test void cameraCrossfadeStartsAndEndsAtTheStockHeldGrip() {
        var rendering = new WrenchGroundRendering(null, null);
        for (boolean left : new boolean[] {false, true}) {
            for (boolean slim : new boolean[] {false, true}) {
                for (var swing : WrenchGroundSwing.values()) {
                    var end = rendering.pose(frame(swing, swing.recoveryEnd(), outgoing(swing), left), slim);
                    assertEquals(0, end.weight());
                    var body = WrenchGroundRendering.firstPersonBody(end, 25);
                    var actual = WrenchGroundRendering.firstPersonFrame(end, .25F)
                            .mul(WrenchGroundRendering.firstPersonSocket(body, left, slim));
                    var held = new Matrix4f().translation(left ? -.56F : .56F, -.67F, -.72F)
                            .mul(WrenchSteveRig.itemDisplay()).scale(.70F);
                    assertTrue(actual.equals(held, 1e-6F));
                }
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "racmc.isoImage", matches = ".+")
    void realGroundedTracksFitIndependentHandFrameAndKeepGrip() throws Exception {
        try (var disc = new Rac1DiscValidator().inspect(Path.of(System.getProperty("racmc.isoImage")))) {
            assertTrue(disc.isSupported(), disc.result().message());
            assertEquals(System.getProperty("racmc.isoExpectedRevision"), disc.result().productCode());
            var assets = Rac1LevelAssets.load(disc.image(), Rac1AssetExtractor.LEVEL);
            var hero = Rac1AssetExtractor.readAnimatedAsset(assets, Rac1AssetExtractor.ANIMATED_CLASS);
            var wrench = Rac1AssetExtractor.readGadgetAsset(assets, Rac1AssetExtractor.WRENCH_CLASS);
            var rendering = new WrenchGroundRendering(hero, wrench);
            var noChild = new WrenchGroundRendering(hero, null);
            var noBody = new WrenchGroundRendering(null, wrench);
            double maximum = 0;
            for (var swing : WrenchGroundSwing.values()) {
                var start = frame(swing, 0, outgoing(swing), false);
                assertEquals(swing.childSequence, rendering.mesh(start).current().sequence());
                assertEquals(swing.childIndex / 30.0, rendering.mesh(start).current().seconds(), 1e-6);
                assertEquals(1, noChild.mesh(start).current().sequence());
                assertEquals(swing.childSequence, noBody.mesh(start).current().sequence());
                for (boolean left : new boolean[] {false, true}) {
                    for (boolean slim : new boolean[] {false, true}) {
                        assertAdmittedHandoff(rendering, left, slim);
                        for (double age = 0; age <= swing.recoveryEnd(); age += .5) {
                            var frame = frame(swing, age, outgoing(swing), left);
                            var draw = rendering.pose(frame, slim);
                            var authored = noBody.pose(frame, slim);
                            if (age == 12) assertNotEquals(authored.body().right(), draw.body().right());
                            assertEquals(draw.body(), noChild.pose(frame, slim).body());
                            var mesh = Rac1WrenchItemRenderer.groundedMesh(wrench, rendering.mesh(frame));
                            assertEquals(837 * 3, mesh.positions().length);
                            for (float viewYaw : new float[] {-30, 0, 30}) {
                                var hand = WrenchGroundRendering.firstPersonBody(draw, viewYaw);
                                var socket = WrenchGroundRendering.firstPersonSocket(hand, left, slim);
                                var nativeGrip = WrenchSteveRig.nativeSocket(hand.root(),
                                        left ? hand.left() : hand.right(), left, slim);
                                assertTrue(socket.getTranslation(new Vector3f())
                                        .equals(nativeGrip.getTranslation(new Vector3f()), 1e-6F));
                                if (draw.weight() < .25F) continue; // The partial fade eases from stock framing.
                                var camera = WrenchGroundRendering.fitFirstPerson(draw, hand, socket,
                                        mesh.positions(), 0, 1);
                                var item = new Matrix4f(camera).mul(socket).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
                                for (int vertex = 0; vertex < mesh.positions().length; vertex += 3) {
                                    maximum = Math.max(maximum, outside(item, mesh.positions()[vertex],
                                            mesh.positions()[vertex + 1], mesh.positions()[vertex + 2]));
                                }
                                var root = new Matrix4f(camera).mul(hand.root());
                                maximum = Math.max(maximum, armBounds(root, hand.left()));
                                maximum = Math.max(maximum, armBounds(root, hand.right()));
                            }
                        }
                    }
                }
            }
            System.out.printf("%s grounded item and sleeve projection max normalized extent %.4f%n",
                    disc.result().productCode(), maximum);
            assertTrue(maximum < .92, "70 degree square viewmodel envelope with margin: " + maximum);
        }
    }

    private static double armBounds(Matrix4f root, WrenchSteveRig.Part arm) {
        var frame = new Matrix4f(root).mul(WrenchSteveRig.modelPart(arm, 0));
        double bound = 0;
        // Conservative vanilla/slim sleeve swing-local cuboid (including outer layer).
        for (float x : new float[] {-.22F, .22F})
            for (float y : new float[] {-.16F, .68F})
                for (float z : new float[] {-.16F, .16F}) bound = Math.max(bound, outside(frame, x, y, z));
        return bound;
    }

    private static double outside(Matrix4f projection, float x, float y, float z) {
        var point = projection.transformPosition(new Vector3f(x, y, z));
        assertTrue(point.isFinite() && point.z < -.05F, "viewmodel crossed the near plane");
        return Math.max(Math.abs(point.x), Math.abs(point.y)) / (-point.z * Math.tan(Math.toRadians(35)));
    }

    private static void assertAdmittedHandoff(WrenchGroundRendering rendering, boolean left, boolean slim) {
        for (var next : new WrenchGroundSwing[] {WrenchGroundSwing.B, WrenchGroundSwing.C}) {
            int age = outgoing(next);
            var before = rendering.pose(frame(next.previous(), age, outgoing(next.previous()), left), slim);
            var after = rendering.pose(frame(next, 0, age, left), slim);
            assertEquals(before.weight(), after.weight());
            assertTrue(before.body().root().equals(after.body().root(), 1e-6F));
            assertTrue(WrenchSteveRig.modelPart(before.body().right(), 0)
                    .equals(WrenchSteveRig.modelPart(after.body().right(), 0), 1e-6F));
        }
    }

    private static int outgoing(WrenchGroundSwing swing) {
        return switch (swing) { case A -> 0; case B -> 24; case C -> 16; };
    }

    private static WrenchGroundClient.Frame frame(WrenchGroundSwing swing, double age, int outgoing, boolean left) {
        return new WrenchGroundClient.Frame(new WrenchGroundNetwork.Snapshot(
                ResourceLocation.withDefaultNamespace("overworld"), new UUID(0, 1), 1, 2, 1,
                swing, (int) age, outgoing, 0, 0, left), age);
    }
}
