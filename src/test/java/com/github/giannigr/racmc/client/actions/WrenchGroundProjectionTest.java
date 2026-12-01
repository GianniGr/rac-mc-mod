package com.github.giannigr.racmc.client.actions;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.actions.ActionVector;
import com.github.giannigr.racmc.actions.SteveWrenchPose;
import com.github.giannigr.racmc.actions.WrenchContact;
import com.github.giannigr.racmc.actions.WrenchGroundArc;
import com.github.giannigr.racmc.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.actions.WrenchGroundSwing;
import com.github.giannigr.racmc.actions.WrenchSteveRig;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.client.render.Rac1WrenchItemRenderer;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectionf;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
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
                    var prepared = WrenchGroundRendering.firstPerson(end, 25);
                    var actual = WrenchGroundRendering.fitFirstPerson(end, prepared, new float[0], .25F,
                            projection(70, 16F / 9)).mul(prepared.socket());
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
            double maxPalm = 0;
            double maxTip = 0;
            var framing = new HandFramingMeasurements();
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
                            for (float viewYaw : new float[] {-30, 0, 30}) {
                                var prepared = WrenchGroundRendering.firstPerson(draw, viewYaw);
                                var hand = prepared.body();
                                var socket = prepared.socket();
                                var fitted = Rac1WrenchItemRenderer.fitGrounded(wrench, rendering.mesh(frame),
                                        prepared.head(), draw.weight());
                                var mesh = fitted.sample();
                                assertEquals(837 * 3, mesh.positions().length);
                                float offset = slim ? (left ? -.5F : .5F) : 0;
                                var arm = WrenchSteveRig.modelPart(left ? hand.left() : hand.right(), offset)
                                        .scale(1, prepared.armLength(), 1);
                                var nativeGrip = new Matrix4f(hand.root()).mul(SteveWrenchPose.socket(arm, left));
                                assertTrue(socket.getTranslation(new Vector3f())
                                        .equals(nativeGrip.getTranslation(new Vector3f()), 1e-6F));
                                if (draw.weight() < .25F) continue; // The partial fade eases from stock framing.
                                var camera = WrenchGroundRendering.fitFirstPerson(draw, prepared, mesh.positions(),
                                        0, projection(70, 1));
                                var item = new Matrix4f(camera).mul(socket).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
                                if (age >= swing.firstActive() && age <= swing.lastActive()) {
                                    // Undo only the viewmodel yaw so the head is measured at the
                                    // same canonical actor-relative target as the world pose.
                                    var unfaced = WrenchGroundRendering.firstPerson(draw, draw.yaw());
                                    var actor = WrenchSteveRig.world(0, 0, 0, draw.yaw())
                                            .mul(unfaced.socket()).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
                                    assertTrue(actor.transformPosition(fitted.head(), new Vector3f())
                                            .distance(point(draw.arc().head())) < 2e-5F);
                                    if (viewYaw == 0) {
                                        var surface = new Surface(actor, mesh.positions(), wrench.mesh().indices());
                                        maxPalm = Math.max(maxPalm,
                                                surface.distance(actor.getTranslation(new Vector3f())));
                                        maxTip = Math.max(maxTip, surface.distance(point(draw.arc().head())));
                                    }
                                }
                                for (int vertex = 0; vertex < mesh.positions().length; vertex += 3) {
                                    maximum = Math.max(maximum, outside(item, mesh.positions()[vertex],
                                            mesh.positions()[vertex + 1], mesh.positions()[vertex + 2]));
                                }
                                var root = new Matrix4f(camera).mul(hand.root());
                                maximum = Math.max(maximum, armBounds(root, hand.left(),
                                        left ? prepared.armLength() : 1));
                                maximum = Math.max(maximum, armBounds(root, hand.right(),
                                        left ? 1 : prepared.armLength()));
                                if (draw.weight() == 1) {
                                    for (var projection : new Matrix4f[] {projection(60, 1), projection(70, 16F / 9),
                                            projection(70, 21F / 9)}) {
                                        framing.measure(draw, prepared, mesh.positions(), projection);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            assertViewmodelMotion(rendering, wrench);
            System.out.printf(java.util.Locale.ROOT,
                    "%s first person max normalized extent %.4f, palm %.4f, tip surface %.4f%n",
                    disc.result().productCode(), maximum, maxPalm, maxTip);
            assertTrue(maximum < .92, "70 degree square viewmodel envelope with margin: " + maximum);
            assertTrue(maxPalm < .13, "first-person mesh must stay in the palm: " + maxPalm);
            assertTrue(maxTip <= WrenchGroundArc.TIP_RADIUS, "first-person source mesh misses fitted head: " + maxTip);
            framing.verify();
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "racmc.isoImage", matches = ".+")
    void submittedWorldMeshMatchesTheAuthoritativeSweptArc() throws Exception {
        try (var disc = new Rac1DiscValidator().inspect(Path.of(System.getProperty("racmc.isoImage")))) {
            assertTrue(disc.isSupported(), disc.result().message());
            assertEquals(System.getProperty("racmc.isoExpectedRevision"), disc.result().productCode());
            var assets = Rac1LevelAssets.load(disc.image(), Rac1AssetExtractor.LEVEL);
            var hero = Rac1AssetExtractor.readAnimatedAsset(assets, Rac1AssetExtractor.ANIMATED_CLASS);
            var wrench = Rac1AssetExtractor.readGadgetAsset(assets, Rac1AssetExtractor.WRENCH_CLASS);
            var rendering = new WrenchGroundRendering(hero, wrench);
            var display = JsonParser.parseString(Files.readString(Path.of(System.getProperty("racmc.projectDir"),
                    "src/main/resources/assets/racmc/models/item/omniwrench.json"))).getAsJsonObject()
                    .getAsJsonObject("display");
            var gson = new GsonBuilder().registerTypeAdapter(ItemTransform.class, new ItemTransform.Deserializer())
                    .create();
            var world = new Bounds();
            var viewmodel = new Bounds();
            for (var swing : WrenchGroundSwing.values()) {
                for (boolean left : new boolean[] {false, true}) {
                    var transform = gson.fromJson(display.get(left ? "thirdperson_lefthand" : "thirdperson_righthand"),
                            ItemTransform.class);
                    for (boolean slim : new boolean[] {false, true}) {
                        var layer = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64);
                        var model = new PlayerModel<>(layer.bakeRoot(), slim);
                        for (float yaw : new float[] {0, 90, -135}) {
                            var forward = Vec3.directionFromRotation(0, yaw);
                            for (int age = swing.firstActive(); age <= swing.lastActive(); age++) {
                                var current = WrenchGroundArc.sample(swing, age, left, Vec3.ZERO, yaw);
                                var previous = WrenchGroundArc.sample(swing, age - 1, left, Vec3.ZERO, yaw);
                                var segments = WrenchContact.sweep(previous.hand(), previous.head(),
                                        current.hand(), current.head());
                                for (int sub = 0; sub < segments.size(); sub++) {
                                    double progress = (sub + 1.0) / segments.size();
                                    double sampleAge = age - 1 + progress;
                                    var frame = frame(swing, sampleAge, outgoing(swing), left, yaw, yaw);
                                    var ray = segments.get(sub);
                                    var tip = point(previous.head().lerp(current.head(), progress));
                                    world.measure(thirdPerson(rendering, wrench, model, transform, frame, slim,
                                            yaw - 37), wrench, ray, tip, forward);
                                    viewmodel.measure(firstPerson(rendering, wrench, frame, slim),
                                            wrench, ray, tip, forward);
                                }
                            }
                            for (var next : new WrenchGroundSwing[] {WrenchGroundSwing.B, WrenchGroundSwing.C}) {
                                int age = outgoing(next);
                                var before = frame(next.previous(), age, outgoing(next.previous()), left, yaw, yaw);
                                var after = frame(next, 0, age, left, yaw + 45, yaw);
                                var one = thirdPerson(rendering, wrench, model, transform, before, slim, yaw - 37);
                                var two = thirdPerson(rendering, wrench, model, transform, after, slim, yaw - 37);
                                assertTrue(one.matrix.equals(two.matrix, 1e-5F));
                                assertArrayEquals(one.geometry.sample().positions(), two.geometry.sample().positions(),
                                        1e-5F);
                                one = firstPerson(rendering, wrench, before, slim);
                                two = firstPerson(rendering, wrench, after, slim);
                                assertTrue(one.matrix.equals(two.matrix, 1e-5F));
                                assertArrayEquals(one.geometry.sample().positions(), two.geometry.sample().positions(),
                                        1e-5F);
                                for (double handoff = .5; handoff <= next.bodyBlend; handoff += .5) {
                                    var entry = frame(next, handoff, age, left, yaw + 45, yaw);
                                    var pose = thirdPerson(rendering, wrench, model, transform, entry, slim, yaw - 37);
                                    var surface = new Surface(pose.matrix, pose.geometry.sample().positions(),
                                            wrench.mesh().indices());
                                    assertTrue(surface.horizontalReach() < 1.90, "handoff extends past the local arc");
                                    assertTrue(surface.distance(pose.matrix.getTranslation(new Vector3f())) < .13,
                                            "handoff separated the mesh from the palm");
                                }
                            }
                        }
                    }
                }
            }
            world.verify(disc.result().productCode() + " third person");
            viewmodel.verify(disc.result().productCode() + " first person before camera transform");
        }
    }

    private static Submission firstPerson(WrenchGroundRendering rendering, Rac1AnimatedAsset wrench,
            WrenchGroundClient.Frame frame, boolean slim) {
        var draw = rendering.pose(frame, slim);
        // Measure the submitted viewmodel in its actor-relative frame before deliberate camera fitting.
        var held = WrenchGroundRendering.firstPerson(draw, draw.yaw());
        var matrix = WrenchSteveRig.world(0, 0, 0, draw.yaw()).mul(held.socket())
                .scale(WrenchActionGeometry.STEVE_MESH_SCALE);
        return new Submission(matrix, Rac1WrenchItemRenderer.fitGrounded(wrench, rendering.mesh(frame),
                held.head(), draw.weight()));
    }

    private static Submission thirdPerson(WrenchGroundRendering rendering,
            Rac1AnimatedAsset wrench, PlayerModel<?> model, ItemTransform transform,
            WrenchGroundClient.Frame frame, boolean slim, float nativeYaw) {
        var saved = WrenchModelPoseSnapshot.capture(model);
        boolean left = frame.snapshot().left();
        try {
            var placement = WrenchPlayerPoseHook.applyGround(model, rendering.pose(frame, slim), nativeYaw, 1, false);
            var stack = new PoseStack();
            stack.mulPose(WrenchSteveRig.world(0, 0, 0, nativeYaw));
            var target = placement.item(stack.last().pose());
            stack.mulPose(placement.root());
            // Use the real slim/default hand transform and baked item JSON, with the
            // native ItemInHandLayer rotations and ItemRenderer cube translation.
            model.translateToHand(left ? HumanoidArm.LEFT : HumanoidArm.RIGHT, stack);
            stack.mulPose(Axis.XP.rotationDegrees(-90));
            stack.mulPose(Axis.YP.rotationDegrees(180));
            stack.translate((left ? -1 : 1) / 16F, .125F, -.625F);
            transform.apply(left, stack);
            var nativePalm = stack.last().pose().getTranslation(new Vector3f());
            stack.translate(-.5F, -.5F, -.5F);
            var geometry = Rac1WrenchItemRenderer.placeGroundedThirdPerson(wrench, rendering.mesh(frame), stack,
                    left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                    target);
            var matrix = new Matrix4f(stack.last().pose());
            assertTrue(matrix.getTranslation(new Vector3f()).equals(nativePalm, 1e-6F));
            return new Submission(matrix, geometry);
        } finally {
            saved.restore();
        }
    }

    private static Vector3f point(ActionVector vector) {
        return new Vector3f((float) vector.x(), (float) vector.y(), (float) vector.z());
    }

    private record Submission(Matrix4fc matrix, Rac1WrenchItemRenderer.GroundedGeometry geometry) {}

    private static final class Bounds {
        double head, tip, segment, grip, hand, reach, forward;

        void measure(Submission mesh, Rac1AnimatedAsset wrench, WrenchContact.Segment ray, Vector3f target,
                Vec3 direction) {
            var cloud = new Surface(mesh.matrix, mesh.geometry.sample().positions(), wrench.mesh().indices());
            var palm = mesh.matrix.getTranslation(new Vector3f());
            grip = Math.max(grip, cloud.distance(palm));
            hand = Math.max(hand, palm.distance(point(ray.from())));
            head = Math.max(head, target.distance(mesh.matrix.transformPosition(mesh.geometry.head(), new Vector3f())));
            tip = Math.max(tip, cloud.distance(target));
            reach = Math.max(reach, cloud.horizontalReach());
            for (var vertex : cloud.vertices) {
                forward = Math.max(forward, vertex.x * direction.x + vertex.z * direction.z);
            }
            for (double fraction : new double[] {.25, .50, .75, 1}) {
                segment = Math.max(segment, cloud.distance(point(ray.from().lerp(ray.to(), fraction))));
            }
        }

        void verify(String name) {
            System.out.printf(java.util.Locale.ROOT,
                    "%s: head %.4f, tip surface %.4f, sweep surface %.4f, palm surface %.4f,"
                            + " authored-to-rigid hand %.4f, horizontal %.4f, forward %.4f%n",
                    name, head, tip, segment, grip, hand, reach, forward);
            assertTrue(head < .07, name + " fitted attachment versus interpolated authority: " + head);
            assertTrue(tip <= WrenchGroundArc.TIP_RADIUS, name + " tip sphere must touch a triangle: " + tip);
            assertTrue(segment <= WrenchGroundArc.TIP_RADIUS, name + " swept shaft must follow the visible mesh: "
                    + segment);
            assertTrue(grip < .13, name + " mesh must stay in the native palm: " + grip);
            assertTrue(reach < 1.90 && forward < 1.90, name + " mesh projects past the local arc: "
                    + reach + " / " + forward);
        }
    }

    private static final class Surface {
        private final Vector3f[] vertices;
        private final int[] indices;

        Surface(Matrix4fc matrix, float[] positions, int[] indices) {
            vertices = new Vector3f[positions.length / 3];
            for (int i = 0; i < vertices.length; i++) {
                int p = i * 3;
                vertices[i] = matrix.transformPosition(positions[p], positions[p + 1], positions[p + 2], new Vector3f());
            }
            this.indices = indices;
        }

        double distance(Vector3f point) {
            float nearest = Float.POSITIVE_INFINITY;
            var v1 = new Vector3f();
            var v2 = new Vector3f();
            var hit = new Vector3f();
            for (int i = 0; i < indices.length; i += 3) {
                var a = vertices[indices[i]];
                var b = vertices[indices[i + 1]];
                var c = vertices[indices[i + 2]];
                if (v1.set(b).sub(a).cross(v2.set(c).sub(a)).lengthSquared() < 1e-12F) continue;
                Intersectionf.findClosestPointOnTriangle(a, b, c, point, hit);
                assertTrue(hit.isFinite());
                nearest = Math.min(nearest, point.distanceSquared(hit));
            }
            return Math.sqrt(nearest);
        }

        double horizontalReach() {
            double radius = 0;
            for (var point : vertices) radius = Math.max(radius, point.x * point.x + point.z * point.z);
            return Math.sqrt(radius);
        }
    }

    private static double armBounds(Matrix4f root, WrenchSteveRig.Part arm, float length) {
        var frame = new Matrix4f(root).mul(WrenchSteveRig.modelPart(arm, 0)).scale(1, length, 1);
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

    private static Matrix4f projection(float fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05F, 128);
    }

    private static void assertViewmodelMotion(WrenchGroundRendering rendering, Rac1AnimatedAsset wrench) {
        var projection = projection(70, 16F / 9);
        float largestStep = 0;
        float smallestGesture = Float.POSITIVE_INFINITY;
        for (boolean left : new boolean[] {false, true}) {
            for (boolean slim : new boolean[] {false, true}) {
                for (var swing : WrenchGroundSwing.values()) {
                    Vector3f previous = null;
                    Vector3f firstActive = null;
                    float gesture = 0;
                    for (int step = 0; step <= 8 * swing.recoveryEnd(); step++) {
                        double age = step / 8.0;
                        var frame = frame(swing, age, outgoing(swing), left);
                        var head = submittedHead(rendering, wrench, frame, slim, projection);
                        if (previous != null) largestStep = Math.max(largestStep, previous.distance(head));
                        previous = head;
                        if (age == swing.firstActive()) firstActive = head;
                        if (firstActive != null && age <= swing.lastActive()) {
                            gesture = Math.max(gesture, firstActive.distance(head));
                        }
                    }
                    smallestGesture = Math.min(smallestGesture, gesture);
                    if (swing != WrenchGroundSwing.A) {
                        int handoff = outgoing(swing);
                        var outgoing = frame(swing.previous(), handoff, outgoing(swing.previous()), left);
                        var incoming = frame(swing, 0, handoff, left, 45, 0);
                        assertTrue(submittedHead(rendering, wrench, outgoing, slim, projection).equals(
                                submittedHead(rendering, wrench, incoming, slim, projection), 1e-5F));
                    }
                }
            }
        }
        System.out.printf(java.util.Locale.ROOT, "projected head: largest 1/8-update step %.4f, "
                + "smallest active gesture %.4f%n", largestStep, smallestGesture);
        assertTrue(largestStep < .14F, "viewmodel head jumped between adjacent substeps: " + largestStep);
        assertTrue(smallestGesture > .10F, "active swing flattened into the held pose: " + smallestGesture);
    }

    private static Vector3f submittedHead(WrenchGroundRendering rendering, Rac1AnimatedAsset wrench,
            WrenchGroundClient.Frame frame, boolean slim, Matrix4fc projection) {
        var draw = rendering.pose(frame, slim);
        var held = WrenchGroundRendering.firstPerson(draw, 0);
        var geometry = Rac1WrenchItemRenderer.fitGrounded(wrench, rendering.mesh(frame), held.head(), draw.weight());
        var item = WrenchGroundRendering.fitFirstPerson(draw, held, geometry.sample().positions(), 0, projection)
                .mul(held.socket()).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
        return projection.transformProject(item.transformPosition(geometry.head(), new Vector3f()));
    }

    private static final class HandFramingMeasurements {
        float highest = -1;
        float inner = 1;
        float extent;
        float smallestSilhouette = 1;
        float shieldGap = Float.POSITIVE_INFINITY;
        float shieldEdge;

        void measure(WrenchGroundRendering.Draw draw, WrenchGroundRendering.FirstPerson held,
                float[] vertices, Matrix4fc projection) {
            var camera = WrenchGroundRendering.fitFirstPerson(draw, held, vertices, 0, projection);
            // Walk/sprint bob and item sway are applied by the native hand pass, before the
            // renderer's camera matrix. Exercise opposite gait/aim offsets and a no-bob view.
            for (float stride : new float[] {-.07F, 0, .07F}) {
                var nativeHand = new Matrix4f();
                if (stride != 0) nativeHand.translation(stride, -.06F, 0)
                        .rotateZ(stride * .105F).rotateX(Math.copySign(.04F, stride)).rotateY(stride * .65F);
                shieldEdge = idleShieldEdge(nativeHand, projection, draw.left());
                var submit = nativeHand.mul(camera);
                var item = new Matrix4f(submit).mul(held.socket()).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
                float minX = 1, maxX = -1, minY = 1, maxY = -1;
                var point = new Vector3f();
                for (int vertex = 0; vertex < vertices.length; vertex += 3) {
                    item.transformPosition(vertices[vertex], vertices[vertex + 1], vertices[vertex + 2], point);
                    assertTrue(point.z < -.05F, "wrench crosses the native near plane");
                    projection.transformProject(point);
                    check(point, draw.left(), true);
                    minX = Math.min(minX, point.x);
                    maxX = Math.max(maxX, point.x);
                    minY = Math.min(minY, point.y);
                    maxY = Math.max(maxY, point.y);
                }
                smallestSilhouette = Math.min(smallestSilhouette, Math.max(maxX - minX, maxY - minY));
                var root = submit.mul(held.body().root());
                measureSleeve(root, projection, held.body().left(), draw.left(),
                        draw.left() ? held.armLength() : 1, draw.left());
                measureSleeve(root, projection, held.body().right(), !draw.left(),
                        draw.left() ? 1 : held.armLength(), draw.left());
            }
        }

        private void measureSleeve(Matrix4f root, Matrix4fc projection, WrenchSteveRig.Part arm,
                boolean main, float length, boolean left) {
            var matrix = new Matrix4f(root).mul(WrenchSteveRig.modelPart(arm, 0)).scale(1, length, 1);
            var point = new Vector3f();
            for (float x : new float[] {-.22F, .22F})
                for (float y : new float[] {-.16F, .68F})
                    for (float z : new float[] {-.16F, .16F}) {
                        matrix.transformPosition(x, y, z, point);
                        assertTrue(point.z < -.05F, "sleeve crosses the native near plane");
                        check(projection.transformProject(point), left, main);
                    }
        }

        private void check(Vector3f point, boolean left, boolean main) {
            extent = Math.max(extent, Math.max(Math.abs(point.x), Math.abs(point.y)));
            highest = Math.max(highest, point.y);
            if (main) {
                float x = left ? -point.x : point.x;
                inner = Math.min(inner, x);
                shieldGap = Math.min(shieldGap, x - shieldEdge);
            }
        }

        private static float idleShieldEdge(Matrix4fc nativeHand, Matrix4fc projection, boolean mainLeft) {
            // Same native equip translation, shield item JSON and built-in renderer's cube
            // transform used at neutral equip. A shield in use invalidates the grounded pose.
            var poses = new PoseStack();
            poses.mulPose(new Matrix4f(nativeHand));
            poses.translate(mainLeft ? .56F : -.56F, -.52F, -.72F);
            var translation = mainLeft ? new Vector3f(-10, 2, -10) : new Vector3f(10, 0, -10);
            new ItemTransform(new Vector3f(0, 180, 5), translation.div(16), new Vector3f(1.25F))
                    .apply(!mainLeft, poses);
            poses.translate(-.5F, -.5F, -.5F);
            poses.scale(1, -1, -1);
            var frame = poses.last().pose();
            // Bounds of ShieldModel's plate and handle, in native model pixels.
            return Math.max(shieldEdge(frame, projection, mainLeft, -6, 6, -11, 11, -2, -1),
                    shieldEdge(frame, projection, mainLeft, -1, 1, -3, 3, -1, 5));
        }

        private static float shieldEdge(Matrix4fc frame, Matrix4fc projection, boolean mainLeft,
                int x0, int x1, int y0, int y1, int z0, int z1) {
            float edge = Float.NEGATIVE_INFINITY;
            var point = new Vector3f();
            for (float x : new float[] {x0, x1})
                for (float y : new float[] {y0, y1})
                    for (float z : new float[] {z0, z1}) {
                        frame.transformPosition(x / 16F, y / 16F, z / 16F, point);
                        projection.transformProject(point);
                        edge = Math.max(edge, mainLeft ? -point.x : point.x);
                    }
            return edge;
        }

        void verify() {
            System.out.printf(java.util.Locale.ROOT,
                    "bob/sway extent %.4f, highest %.4f, main side %.4f, smallest silhouette %.4f, shield gap %.4f%n",
                    extent, highest, inner, smallestSilhouette, shieldGap);
            assertTrue(extent < 1, "full-weight viewmodel clips the viewport: " + extent);
            assertTrue(highest < -.06F, "viewmodel obstructs the reticle: " + highest);
            assertTrue(inner > 0, "main swing reaches into the native offhand half: " + inner);
            assertTrue(smallestSilhouette > .15F, "wrench shrinks to a speck: " + smallestSilhouette);
            assertTrue(shieldGap > .01F, "main swing overlaps the idle native shield: " + shieldGap);
        }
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
        return frame(swing, age, outgoing, left, 0, 0);
    }

    private static WrenchGroundClient.Frame frame(WrenchGroundSwing swing, double age, int outgoing, boolean left,
            float yaw, float outgoingYaw) {
        return new WrenchGroundClient.Frame(new WrenchGroundNetwork.Snapshot(
                ResourceLocation.withDefaultNamespace("overworld"), new UUID(0, 1), 1, 2, 1,
                swing, (int) age, outgoing, yaw, outgoingYaw, left), age);
    }
}
