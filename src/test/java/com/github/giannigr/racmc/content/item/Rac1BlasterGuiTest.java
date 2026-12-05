package com.github.giannigr.racmc.content.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.cache.Rac1AssetCacheManager;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent;
import com.github.giannigr.racmc.presentation.client.Rac1BlasterPose;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.BlasterItemRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Records the geometry sent by the real GUI item renderer, with no disc or graphics device. */
class Rac1BlasterGuiTest {
    private static final float TOLERANCE = 1e-5f;
    private static final float X_SPAN = (float) (Rac1BlasterGrip.MESH_MAX_X - Rac1BlasterGrip.MESH_MIN_X);
    private static final float Y_SPAN = (float) (Rac1BlasterGrip.MESH_MAX_Y - Rac1BlasterGrip.MESH_MIN_Y);
    private static final float Z_SPAN = (float) (Rac1BlasterGrip.MESH_MAX_Z - Rac1BlasterGrip.MESH_MIN_Z);
    private static final float EXTENDED_BORE = .18f;
    private static final int[] TRIANGLES = {0, 1, 2, 0, 4, 5, 3, 6, 7};
    private static Vector3f[] points;

    @BeforeAll
    static void renderGui() throws Exception {
        var path = Path.of(System.getProperty("racmc.projectDir"),
                "src/main/resources/assets/racmc/models/item/blaster.json");
        var model = BlockModel.fromString(Files.readString(path));
        var poses = new PoseStack();
        model.getTransforms().getTransform(ItemDisplayContext.GUI).apply(false, poses);
        // ItemRenderer applies the baked display transform, then shifts from the item cube origin.
        poses.translate(-.5f, -.5f, -.5f);
        var before = new Matrix4f(poses.last().pose());
        var cache = RacMcClient.assets();
        var content = Rac1AssetCacheManager.class.getDeclaredField("content");
        content.setAccessible(true);
        var previous = content.get(cache);
        var recording = new RecordingBuffer();
        try {
            content.set(cache, new Rac1CacheContent("blaster-gui-fixture", null, null, weapon(), 0));
            new BlasterItemRenderer(null, null).renderByItem(new ItemStack(RacMcItems.BLASTER.get()),
                    ItemDisplayContext.GUI, poses, recording, 0, 0);
        } finally {
            content.set(cache, previous);
        }
        assertEquals(before, poses.last().pose(), "The renderer must restore the incoming pose");
        assertEquals(4 * TRIANGLES.length / 3, recording.vertices.size(), "Every triangle must be submitted");
        points = new Vector3f[8];
        for (int i = 0; i < TRIANGLES.length; i++) {
            points[TRIANGLES[i]] = recording.vertices.get(i / 3 * 4 + i % 3);
        }
    }

    @Test
    void pictureStandsUpright() {
        var up = edge(1).normalize();
        assertEquals(0, up.x, TOLERANCE);
        assertEquals(1, up.y, TOLERANCE, "The original +X up axis stays upright in the slot");
        assertEquals(0, up.z, TOLERANCE);
    }

    @Test
    void boreRunsToTheRight() {
        var bore = edge(4).normalize();
        assertTrue(bore.x > .7f, "The original +Z bore points right");
        assertTrue(bore.z > 0, "The bore is angled towards the viewer");
        assertEquals(0, bore.y, TOLERANCE);
    }

    @Test
    void pictureKeepsTheShapeOfTheWeapon() {
        var x = edge(1);
        var y = edge(2);
        var bore = edge(4);
        float scale = x.length() / X_SPAN;
        assertTrue(scale > 0);
        assertEquals(scale, y.length() / Y_SPAN, TOLERANCE);
        assertEquals(scale, bore.length() / (Z_SPAN + EXTENDED_BORE), TOLERANCE,
                "Fit preserves the posed bore, including the neutral animation's extension");
        assertEquals(0, x.dot(y), TOLERANCE);
        assertEquals(0, x.dot(bore), TOLERANCE);
        assertEquals(0, y.dot(bore), TOLERANCE);
    }

    @Test
    void pictureFitsIntoItsPlace() {
        // P91 fits the posed box diagonal to 80% of a slot; projected dimensions vary with shape.
        assertEquals(.8f, edge(7).length(), TOLERANCE);
        for (var point : points) {
            assertTrue(Math.abs(point.x) <= .5f && Math.abs(point.y) <= .5f, "Vertex outside the 16px slot");
        }
    }

    @Test
    void pictureStandsInTheMiddleOfItsPlace() {
        // The posed bounds have opposite corners. Every pair must center on the item-slot origin.
        for (int corner = 0; corner < 4; corner++) {
            assertEquals(0, new Vector3f(points[corner]).add(points[7 - corner]).length(), TOLERANCE);
        }
    }

    private static Vector3f edge(int to) {
        return new Vector3f(points[to]).sub(points[0]);
    }

    private static Rac1AnimatedAsset weapon() {
        float[] positions = new float[24];
        float[] normals = new float[24];
        int[] joints = new int[24];
        float[] weights = new float[24];
        for (int corner = 0; corner < 8; corner++) {
            int at = 3 * corner;
            boolean muzzle = (corner & 4) != 0;
            positions[at] = (float) Rac1BlasterGrip.MESH_MIN_X + ((corner & 1) == 0 ? 0 : X_SPAN);
            positions[at + 1] = (float) Rac1BlasterGrip.MESH_MIN_Y + ((corner & 2) == 0 ? 0 : Y_SPAN);
            positions[at + 2] = (float) Rac1BlasterGrip.MESH_MIN_Z + (muzzle ? Z_SPAN : 0);
            joints[at] = muzzle ? 1 : 0;
            weights[at] = 1;
            normals[at + 2] = 1;
        }
        var mesh = new Rac1SkinnedMesh(positions, normals, new float[16], TRIANGLES,
                new int[] {-1, -1, -1}, joints, weights);
        float[] inverseBind = new float[32];
        new Matrix4f().get(inverseBind);
        new Matrix4f().get(inverseBind, 16);
        var skeleton = new Rac1Skeleton(inverseBind, new int[] {-1, 0}, new float[6]);
        var idle = sequence(Rac1BlasterPose.HELD_SEQUENCE, EXTENDED_BORE);
        var fire = sequence(Rac1BlasterPose.FIRE_SEQUENCE, -.25f);
        return new Rac1AnimatedAsset(168, "fixture", mesh, skeleton,
                new Rac1Animation[] {idle, fire}, new Rac1Texture[0]);
    }

    private static Rac1Animation sequence(String name, float muzzleExtension) {
        return new Rac1Animation(name, new float[] {0}, false, new float[] {0, 0, 0, 1, 0, 0, 0, 1},
                new int[] {0}, new int[] {1}, new float[] {0, 0, muzzleExtension},
                new int[0], new int[0], new float[0], new boolean[0]);
    }

    private static final class RecordingBuffer extends MultiBufferSource.BufferSource implements VertexConsumer {
        final List<Vector3f> vertices = new ArrayList<>();

        RecordingBuffer() { super(null, new LinkedHashMap<>()); }
        @Override public VertexConsumer getBuffer(RenderType type) { return this; }
        @Override public void endBatch(RenderType type) {}
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            vertices.add(new Vector3f(x, y, z));
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
