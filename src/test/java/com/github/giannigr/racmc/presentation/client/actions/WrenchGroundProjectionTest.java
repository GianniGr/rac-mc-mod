package com.github.giannigr.racmc.presentation.client.actions;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.gameplay.actions.ActionVector;
import com.github.giannigr.racmc.gameplay.actions.WrenchContact;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundArc;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundSwing;
import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.presentation.client.render.Rac1WrenchItemRenderer;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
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
import net.minecraft.util.Mth;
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
                    var actual = WrenchGroundViewmodel.prepare(end, WrenchGroundRendering.Mesh.HELD,
                            null, 25, .25F, projection(70, 16F / 9)).item();
                    var held = new Matrix4f().translation(left ? -.56F : .56F, -.67F, -.72F)
                            .mul(WrenchSteveRig.itemDisplay()).scale(.70F);
                    assertTrue(actual.equals(held, 1e-6F));
                }
            }
        }
    }

    @Test void nativeEquipLowersTheWholeLocalPoseWithoutBreakingTheGrip() {
        var rendering = new WrenchGroundRendering(null, null);
        var lens = projection(70, 768F / 414);
        for (boolean left : new boolean[] {false, true}) {
            var frame = frame(WrenchGroundSwing.A, 12, 0, left);
            var draw = rendering.pose(frame, true);
            var mesh = rendering.mesh(frame);
            var ready = WrenchGroundViewmodel.prepare(draw, mesh, null, 0, 0, lens);
            var equipping = WrenchGroundViewmodel.prepare(draw, mesh, null, 0, .4F, lens);
            var equipOffset = new Matrix4f().translation(0, -.24F, 0);
            assertTrue(new Matrix4f(equipOffset).mul(ready.item()).equals(equipping.item(), 1e-6F));
            assertTrue(new Matrix4f(equipOffset).mul(ready.main()).equals(equipping.main(), 1e-6F));
            assertTrue(new Matrix4f(equipOffset).mul(ready.support()).equals(equipping.support(), 1e-6F));
        }
    }

    @Test void normalViewmodelSubmissionDoublesOnlyWrenchDimensionsAboutTheSamePalm() {
        var rendering = new WrenchGroundRendering(null, null);
        for (boolean left : new boolean[] {false, true}) {
            for (boolean slim : new boolean[] {false, true}) {
                for (var swing : WrenchGroundSwing.values()) {
                    var frame = frame(swing, swing.firstActive(), outgoing(swing), left);
                    var pose = WrenchGroundViewmodel.prepare(rendering.pose(frame, slim), rendering.mesh(frame),
                            null, 25, .25F, projection(70, 16F / 9));
                    var main = new Matrix4f(pose.main());
                    var support = new Matrix4f(pose.support());
                    var poses = new PoseStack();
                    poses.translate(.04, -.03, .02);
                    var parent = new Matrix4f(poses.last().pose());
                    var baseline = new Matrix4f(parent).mul(pose.item());
                    poses.pushPose();
                    pose.placeWrench(poses);
                    var actual = poses.last().pose();
                    assertTrue(actual.equals(new Matrix4f(baseline).scale(2), 1e-6F));
                    assertTrue(actual.getTranslation(new Vector3f()).equals(
                            parent.mul(main, new Matrix4f()).transformPosition(WrenchGroundViewmodel.palm(left, slim)),
                            1e-6F));
                    poses.popPose();
                    assertEquals(parent, poses.last().pose());
                    assertEquals(main, pose.main());
                    assertEquals(support, pose.support());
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
            var framing = new HandFramingMeasurements();
            var projections = new Matrix4f[] {projection(60, 1), projection(70, 768F / 414),
                    projection(80, 21F / 9)};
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
                                for (var projection : projections) {
                                    var pose = WrenchGroundViewmodel.prepare(draw, rendering.mesh(frame),
                                            wrench, viewYaw, 0, projection);
                                    var grip = pose.item().getTranslation(new Vector3f());
                                    assertTrue(pose.main().transformPosition(WrenchGroundViewmodel.palm(left, slim))
                                            .equals(grip, 2e-6F));
                                    assertEquals(837 * 3, pose.wrench().sample().positions().length);
                                    if (draw.weight() == 1) framing.measure(draw, pose, projection);
                                }
                            }
                        }
                    }
                }
            }
            assertViewmodelMotion(rendering, wrench);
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
        }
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

    private static Matrix4f projection(float fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05F, 128);
    }

    static void assertViewmodelMotion(WrenchGroundRendering rendering, Rac1AnimatedAsset wrench) {
        var projection = projection(70, 768F / 414);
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
                        var one = WrenchGroundViewmodel.prepare(rendering.pose(outgoing, slim),
                                rendering.mesh(outgoing), wrench, 0, 0, projection);
                        var two = WrenchGroundViewmodel.prepare(rendering.pose(incoming, slim),
                                rendering.mesh(incoming), wrench, 0, 0, projection);
                        assertTrue(one.main().equals(two.main(), 1e-5F));
                        assertTrue(one.support().equals(two.support(), 1e-5F));
                        assertTrue(one.item().equals(two.item(), 1e-5F));
                        assertArrayEquals(one.wrench().sample().positions(), two.wrench().sample().positions(), 1e-5F);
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
        var pose = WrenchGroundViewmodel.prepare(draw, rendering.mesh(frame), wrench, 0, 0, projection);
        var item = new Matrix4f(pose.item()).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
        return projection.transformProject(item.transformPosition(pose.wrench().head(), new Vector3f()));
    }

    private static final class HandFramingMeasurements {
        float highest = -1;
        float extentX, extentY;
        float smallestSilhouette = 1;
        float narrowestSilhouette = 1;
        float shieldGap = Float.POSITIVE_INFINITY;
        float minGrip = 2, maxGrip;
        float furthestProximal;
        float highestProximal = -10;
        float lowestDistal = 2;
        float nearestVertex = 2;
        float narrowestSleeveEntry = 2;

        void measure(WrenchGroundRendering.Draw draw, WrenchGroundViewmodel.Pose pose, Matrix4fc projection) {
            float[] vertices = pose.wrench().sample().positions();
            // Walk/sprint bob and item sway are applied by the native hand pass, before the
            // renderer's camera matrix. Exercise opposite gait/aim offsets and a no-bob view.
            for (float stride : new float[] {-.07F, 0, .07F}) {
                var nativeHand = new Matrix4f();
                if (stride != 0) nativeHand.translation(stride, -.06F, 0)
                        .rotateZ(stride * .105F).rotateX(Math.copySign(.04F, stride)).rotateY(stride * .65F);
                float shieldEdge = idleShieldEdge(nativeHand, projection, draw.left());
                // Check the camera fit before the requested display-only enlargement.
                var item = new Matrix4f(nativeHand).mul(pose.item()).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
                float gripDepth = -item.m32();
                minGrip = Math.min(minGrip, gripDepth);
                maxGrip = Math.max(maxGrip, gripDepth);
                float minX = 1, maxX = -1, minY = 1, maxY = -1;
                var point = new Vector3f();
                for (int vertex = 0; vertex < vertices.length; vertex += 3) {
                    item.transformPosition(vertices[vertex], vertices[vertex + 1], vertices[vertex + 2], point);
                    assertTrue(point.z < -.05F, "wrench crosses the native near plane");
                    projection.transformProject(point);
                    extentX = Math.max(extentX, Math.abs(point.x));
                    extentY = Math.max(extentY, Math.abs(point.y));
                    highest = Math.max(highest, point.y);
                    shieldGap = Math.min(shieldGap, (draw.left() ? -point.x : point.x) - shieldEdge);
                    minX = Math.min(minX, point.x);
                    maxX = Math.max(maxX, point.x);
                    minY = Math.min(minY, point.y);
                    maxY = Math.max(maxY, point.y);
                }
                smallestSilhouette = Math.min(smallestSilhouette, Math.max(maxX - minX, maxY - minY));
                narrowestSilhouette = Math.min(narrowestSilhouette, Math.min(maxX - minX, maxY - minY));
                measureSleeve(new Matrix4f(nativeHand).mul(pose.main()), projection, draw.left(), draw.slim(), false);
                measureSleeve(new Matrix4f(nativeHand).mul(pose.support()), projection, !draw.left(), draw.slim(), true);
            }
        }

        private void measureSleeve(Matrix4f matrix, Matrix4fc projection, boolean left, boolean slim, boolean support) {
            // Minecraft PlayerModel sleeve cube, with its outer 0.25 pixel enlargement.
            float minX = (left ? -1.25F : slim ? -2.25F : -3.25F) / 16F;
            float maxX = (left ? slim ? 2.25F : 3.25F : 1.25F) / 16F;
            float center = (minX + maxX) / 2;
            var proximal = matrix.transformPosition(center, -2.25F / 16, 0, new Vector3f());
            furthestProximal = Math.max(furthestProximal, -proximal.z);
            projection.transformProject(proximal);
            highestProximal = Math.max(highestProximal, proximal.y);
            var distal = matrix.transformPosition(center, 10.25F / 16, 0, new Vector3f());
            projection.transformProject(distal);
            if (!support) lowestDistal = Math.min(lowestDistal, distal.y);
            // A continuous strip of sleeve enters the viewport from its lower edge, rather
            // than facing the camera as a disconnected short island.
            assertTrue(Math.copySign(1, distal.x) == (left ? -1 : 1), "arm crossed to the other hand");
            var corners = new Vector3f[8];
            for (int i = 0; i < corners.length; i++) {
                var vertex = matrix.transformPosition((i & 1) == 0 ? minX : maxX,
                        ((i & 2) == 0 ? -2.25F : 10.25F) / 16,
                        ((i & 4) == 0 ? -2.25F : 2.25F) / 16, new Vector3f());
                assertTrue(vertex.z < -.05F, "sleeve crosses the native near plane");
                nearestVertex = Math.min(nearestVertex, -vertex.z);
                corners[i] = projection.transformProject(vertex);
                highest = Math.max(highest, vertex.y);
            }
            float start = 1, end = -1;
            for (int axis : new int[] {1, 2, 4}) {
                for (int i = 0; i < corners.length; i++) {
                    if ((axis & i) != 0) continue;
                    var a = corners[i];
                    var b = corners[i | axis];
                    if ((a.y < -1) == (b.y < -1)) continue;
                    float x = Mth.lerp((-1 - a.y) / (b.y - a.y), a.x, b.x);
                    start = Math.min(start, x);
                    end = Math.max(end, x);
                }
            }
            // The free hand can leave the bottom of the view during bob; the
            // wrench hand must remain connected to a sleeve entering the viewport.
            if (!support) {
                narrowestSleeveEntry = Math.min(narrowestSleeveEntry, Math.min(1, end) - Math.max(-1, start));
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
                    "bob/sway wrench extent %.4f x %.4f, highest %.4f, silhouette %.4f x %.4f, shield gap %.4f;"
                            + " grip depth %.4f..%.4f, furthest proximal %.4f, prox/distal y %.4f/%.4f,"
                            + " near cube %.4f, narrowest visible sleeve entry %.4f%n",
                    extentX, extentY, highest, smallestSilhouette, narrowestSilhouette, shieldGap, minGrip, maxGrip,
                    furthestProximal, highestProximal, lowestDistal, nearestVertex, narrowestSleeveEntry);
            assertTrue(extentX < 1 && extentY < 1, "wrench clips the viewport: " + extentX + " x " + extentY);
            assertTrue(highest < -.06F, "viewmodel obstructs the reticle: " + highest);
            assertTrue(smallestSilhouette > .26F && narrowestSilhouette > .065F, "wrench loses its silhouette");
            assertTrue(shieldGap > .01F, "main swing overlaps the idle native shield: " + shieldGap);
            assertTrue(minGrip > .78F && maxGrip < 1.01F, "grip strayed from its active viewmodel depth");
            assertTrue(furthestProximal < .69F && highestProximal < -1 && lowestDistal > -1,
                    "proximal sleeves must connect below the viewport with the grip hand visible");
            assertTrue(narrowestSleeveEntry > .06F, "sleeve misses a visible strip of the bottom edge");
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
