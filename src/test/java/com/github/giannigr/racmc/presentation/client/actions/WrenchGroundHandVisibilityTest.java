package com.github.giannigr.racmc.presentation.client.actions;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundSwing;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SourceTiming;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WrenchGroundHandVisibilityTest {
    private static final ResourceLocation SHAFT = ResourceLocation.fromNamespaceAndPath("racmc", "test_shaft");
    private static final ResourceLocation HEAD = ResourceLocation.fromNamespaceAndPath("racmc", "test_head");

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bakedSleevesLeaveTheShaftAndHeadReadable(boolean doubled) {
        var fixture = wrench();
        var rendering = new WrenchGroundRendering(null, fixture);
        float[][] lenses = {{60, 1}, {70, 16F / 9}, {70, 2000F / 736}, {85, 2000F / 736}};
        float minShaft = 1, minHead = 1, maxArms = 0;
        int minShaftPixels = Integer.MAX_VALUE, minHeadPixels = Integer.MAX_VALUE;
        int minJawOpening = Integer.MAX_VALUE;
        for (boolean slim : new boolean[] {false, true}) {
            var layer = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64);
            var model = new PlayerModel<>(layer.bakeRoot(), slim);
            for (boolean left : new boolean[] {false, true}) {
                for (var swing : WrenchGroundSwing.values()) {
                    for (int age = swing.firstActive(); age <= swing.lastActive(); age++) {
                        var frame = frame(swing, age, left);
                        var draw = rendering.pose(frame, slim);
                        var clips = rendering.mesh(frame);
                        assertEquals(swing.childSequence, clips.current().sequence());
                        for (float[] lens : lenses) {
                            var projection = new Matrix4f().perspective((float) Math.toRadians(lens[0]),
                                    lens[1], .05F, 128);
                            var pose = WrenchGroundViewmodel.prepare(draw, clips, fixture, 0, 0, projection);
                            assertPalm(pose, left, slim);
                            for (float stride : new float[] {-.07F, 0, .07F}) {
                                var hand = new Matrix4f().translation(stride, -.06F * Math.abs(stride / .07F), 0)
                                        .rotateX(stride * .57F).rotateY(stride * -.65F);
                                var mesh = new DepthFrame(lens[1]);
                                submitWrench(fixture, pose, hand, projection, mesh, doubled);
                                int shaft = mesh.count(2);
                                int head = mesh.count(3);
                                submitArm(left ? model.leftArm : model.rightArm,
                                        left ? model.leftSleeve : model.rightSleeve, pose.main(), hand, projection, mesh);
                                submitArm(left ? model.rightArm : model.leftArm,
                                        left ? model.rightSleeve : model.leftSleeve, pose.support(), hand, projection, mesh);
                                int visibleShaft = mesh.count(2);
                                int visibleHead = mesh.count(3);
                                minShaft = Math.min(minShaft, (float) visibleShaft / Math.max(1, shaft));
                                minHead = Math.min(minHead, (float) visibleHead / Math.max(1, head));
                                minShaftPixels = Math.min(minShaftPixels, visibleShaft);
                                minHeadPixels = Math.min(minHeadPixels, visibleHead);
                                minJawOpening = Math.min(minJawOpening, mesh.jawOpening());
                                maxArms = Math.max(maxArms, (float) mesh.count(1) / mesh.depth.length);
                            }
                        }
                    }
                }
            }
        }
        System.out.printf(Locale.ROOT,
                "%s: visible shaft %.3f (%d pixels), head %.3f (%d pixels), jaw gap %d pixels, arm coverage %.3f%n",
                doubled ? "2x submission" : "Camera fit", minShaft, minShaftPixels, minHead, minHeadPixels,
                minJawOpening, maxArms);
        assertTrue(minShaft > .55F && minShaftPixels >= 15, "sleeves swallow the shaft");
        assertTrue(minHead > .90F && minHeadPixels >= 20, "head loses its silhouette");
        assertTrue(maxArms < .10F, "sleeves dominate the hand pass");
        if (!doubled) {
            // These are pre-enlargement framing bounds. Doubling about the fixed palm can crop the jaw opening.
            assertTrue(minJawOpening >= 2, "wrench head is edge-on");
            WrenchGroundProjectionTest.assertViewmodelMotion(rendering, fixture);
        }
    }

    private static void assertPalm(WrenchGroundViewmodel.Pose pose, boolean left, boolean slim) {
        var grip = pose.item().getTranslation(new Vector3f());
        var local = new Matrix4f(pose.main()).invert().transformPosition(grip).mul(16);
        // Independent limits from the player's baked limb: grip inside the last
        // pixel and near the camera-facing face, including the slim pivot.
        assertTrue(local.y > 9 && local.y < 10 && local.z > -2 && local.z < -1);
        float center = (left ? 1 : -1) * (slim ? .5F : 1F);
        assertEquals(center, local.x, 1e-4F);
    }

    private static void submitWrench(Rac1AnimatedAsset fixture, WrenchGroundViewmodel.Pose pose,
            Matrix4fc hand, Matrix4fc projection, DepthFrame frame, boolean doubled) {
        var stack = new PoseStack();
        stack.mulPose(new Matrix4f(hand));
        if (doubled) pose.placeWrench(stack);
        else stack.mulPose(pose.item());
        float scale = WrenchActionGeometry.STEVE_MESH_SCALE;
        stack.scale(scale, scale, scale);
        var shaft = new QuadSink(projection, frame, 2);
        var head = new QuadSink(projection, frame, 3);
        var sample = pose.wrench().sample();
        Rac1MeshRenderer.render(stack, type -> type == RenderType.entityCutoutNoCull(SHAFT) ? shaft : head,
                fixture.mesh(), sample.positions(), sample.normals(), new ResourceLocation[] {SHAFT, HEAD},
                Rac1MeshRenderer.FULL_LIGHT, false);
    }

    private static void submitArm(ModelPart arm, ModelPart sleeve, Matrix4fc placement, Matrix4fc hand,
            Matrix4fc projection, DepthFrame frame) {
        arm.setPos(0, 0, 0);
        arm.setRotation(0, 0, 0);
        sleeve.copyFrom(arm);
        var stack = new PoseStack();
        stack.mulPose(new Matrix4f(hand).mul(placement));
        var sink = new QuadSink(projection, frame, 1);
        arm.render(stack, sink, Rac1MeshRenderer.FULL_LIGHT, OverlayTexture.NO_OVERLAY);
        sleeve.render(stack, sink, Rac1MeshRenderer.FULL_LIGHT, OverlayTexture.NO_OVERLAY);
    }

    private static WrenchGroundClient.Frame frame(WrenchGroundSwing swing, int age, boolean left) {
        int outgoing = switch (swing) { case A -> 0; case B -> 24; case C -> 16; };
        var snapshot = new WrenchGroundNetwork.Snapshot(ResourceLocation.withDefaultNamespace("overworld"),
                new UUID(0, 1), 1, 2, 1, swing, age, outgoing, 0, 0, left);
        return new WrenchGroundClient.Frame(snapshot, age);
    }

    /** A synthetic socket at the origin with a narrow handle and a distinct, open jaw. */
    private static Rac1AnimatedAsset wrench() {
        var points = new ArrayList<Vector3f>();
        var triangles = new ArrayList<Integer>();
        box(points, triangles, -.035F, .035F, -.035F, .035F, -.10F, .43F);
        box(points, triangles, -.105F, .105F, -.040F, .040F, .39F, .49F);
        box(points, triangles, -.135F, -.058F, -.040F, .040F, .46F, .64F);
        box(points, triangles, .058F, .135F, -.040F, .040F, .46F, .64F);
        var positions = new float[points.size() * 3];
        var normals = new float[positions.length];
        var joints = new int[positions.length];
        var weights = new float[positions.length];
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            positions[i * 3] = point.x;
            positions[i * 3 + 1] = point.y;
            positions[i * 3 + 2] = point.z;
            normals[i * 3 + 1] = 1;
            joints[i * 3] = i < 8 ? 0 : 1;
            weights[i * 3] = 1;
        }
        var materials = new int[triangles.size() / 3];
        Arrays.fill(materials, 12, materials.length, 1);
        var mesh = new Rac1SkinnedMesh(positions, normals, new float[points.size() * 2],
                triangles.stream().mapToInt(Integer::intValue).toArray(), materials, joints, weights);
        var bind = new float[32];
        new Matrix4f().get(bind, 0);
        new Matrix4f().translation(0, 0, -.49F).get(bind, 16);
        var skeleton = new Rac1Skeleton(bind, new int[] {-1, 0}, new float[] {0, 0, 0, 0, 0, .49F});
        return new Rac1AnimatedAsset(71, "synthetic_wrench", mesh, skeleton,
                new Rac1Animation[] {clip(1, 0), clip(3, .04F), clip(4, -.04F), clip(5, .065F)},
                new Rac1Texture[0], new int[][] {{0}, {0, 1}});
    }

    private static void box(List<Vector3f> points, List<Integer> indices,
            float x0, float x1, float y0, float y1, float z0, float z1) {
        int start = points.size();
        for (int i = 0; i < 8; i++) {
            points.add(new Vector3f((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1));
        }
        for (int index : new int[] {0, 1, 3, 0, 3, 2, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4,
                2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 3, 7, 1, 7, 5}) {
            indices.add(start + index);
        }
    }

    private static Rac1Animation clip(int sequence, float shift) {
        var rotations = new float[32];
        for (int i = 3; i < rotations.length; i += 4) rotations[i] = 1;
        int rate = Float.floatToIntBits(1);
        var timing = new Rac1SourceTiming(rate, new int[] {0, 16, 32, 480}, new int[] {rate, rate, rate, rate},
                new float[] {0, 1F / 30, 2F / 30, 1}, new int[] {0, 1, 2, 3});
        return new Rac1Animation("sequence_" + sequence, timing.sourceSeconds(), false, rotations,
                new int[] {0, 1, 2, 3}, new int[] {1, 1, 1, 1},
                new float[] {0, 0, .49F, 0, shift, .49F, 0, shift, .49F, 0, -shift, .49F},
                new int[0], new int[0], new float[0], new boolean[0], timing);
    }

    /** CPU depth test over the positions written by the model and mesh renderers. */
    private static final class DepthFrame {
        private static final int HEIGHT = 120;
        private final int width;
        private final float[] depth;
        private final byte[] layer;

        DepthFrame(float aspect) {
            width = Math.round(HEIGHT * aspect);
            depth = new float[width * HEIGHT];
            Arrays.fill(depth, 1);
            layer = new byte[depth.length];
        }

        void triangle(Vector3f a, Vector3f b, Vector3f c, int material) {
            float area = edge(a, b, c.x, c.y);
            if (Math.abs(area) < 1e-6F) return;
            int xMax = Math.min(width - 1, (int) Math.ceil(Math.max(a.x, Math.max(b.x, c.x))));
            int yMax = Math.min(HEIGHT - 1, (int) Math.ceil(Math.max(a.y, Math.max(b.y, c.y))));
            for (int y = Math.max(0, (int) Math.floor(Math.min(a.y, Math.min(b.y, c.y)))); y <= yMax; y++) {
                for (int x = Math.max(0, (int) Math.floor(Math.min(a.x, Math.min(b.x, c.x)))); x <= xMax; x++) {
                    float u = edge(b, c, x + .5F, y + .5F) / area;
                    float v = edge(c, a, x + .5F, y + .5F) / area;
                    float w = 1 - u - v;
                    if (Math.min(u, Math.min(v, w)) < 0) continue;
                    float z = u * a.z + v * b.z + w * c.z;
                    int i = y * width + x;
                    if (z <= depth[i]) {
                        depth[i] = z;
                        layer[i] = (byte) material;
                    }
                }
            }
        }

        private static float edge(Vector3f a, Vector3f b, float x, float y) {
            return (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x);
        }

        int count(int material) {
            int result = 0;
            for (byte value : layer) if (value == material) result++;
            return result;
        }

        int jawOpening() {
            int widest = 0;
            for (int y = 0; y < HEIGHT; y++) {
                boolean seenJaw = false;
                int gap = 0;
                for (int x = 0; x < width; x++) {
                    switch (layer[y * width + x]) {
                        case 3 -> {
                            widest = Math.max(widest, gap);
                            seenJaw = true;
                            gap = 0;
                        }
                        case 0 -> { if (seenJaw) gap++; }
                        default -> { seenJaw = false; gap = 0; }
                    }
                }
            }
            return widest;
        }
    }

    private static final class QuadSink implements VertexConsumer {
        private final Matrix4fc projection;
        private final DepthFrame frame;
        private final int material;
        private final Vector3f[] quad = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        private int corner;

        QuadSink(Matrix4fc projection, DepthFrame frame, int material) {
            this.projection = projection;
            this.frame = frame;
            this.material = material;
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            assertTrue(z < -.05F, "submitted vertex crossed the hand near plane");
            var projected = projection.transformProject(quad[corner].set(x, y, z));
            projected.x = (projected.x + 1) * .5F * frame.width;
            projected.y = (1 - projected.y) * .5F * DepthFrame.HEIGHT;
            if (++corner == 4) {
                frame.triangle(quad[0], quad[1], quad[2], material);
                frame.triangle(quad[0], quad[2], quad[3], material);
                corner = 0;
            }
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
