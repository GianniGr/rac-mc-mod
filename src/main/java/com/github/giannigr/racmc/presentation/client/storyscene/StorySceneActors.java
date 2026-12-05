package com.github.giannigr.racmc.presentation.client.storyscene;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.presentation.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopMetalGeometry;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Draws local rig meshes at absolute scene positions through the existing world depth buffer. */
final class StorySceneActors implements AutoCloseable {
    private record DrawRig(Rac1SkinnedMesh mesh, ResourceLocation[] textures, float[] positions, float[] normals,
                           Rac1ShopMetalGeometry metal, RenderType chrome) {}
    private final List<ResourceLocation> ownedTextures = new ArrayList<>();
    private final List<DrawRig> rigs = new ArrayList<>();
    private final StoryScene scene;

    StorySceneActors(StoryScene scene) {
        this.scene = scene;
        var levelTextures = new HashMap<Integer, ResourceLocation>();
        try {
            for (var rig : scene.rigs()) {
                int count = rig.materials().keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1;
                var mesh = rig.mesh();
                boolean untextured = Arrays.stream(mesh.materials()).anyMatch(selector -> selector < 0);
                var textures = new ResourceLocation[count + (untextured ? 1 : 0)];
                rig.materials().forEach((slot, material) -> textures[slot] = levelTextures.computeIfAbsent(
                        material.textureIndex(), index -> upload("moby_" + index, material.texture())));
                if (untextured) {
                    // Negative selectors in the ordinary pass have no color texture.
                    textures[count] = levelTextures.computeIfAbsent(-1, ignored ->
                            upload("untextured", new Rac1Texture(1, 1, new byte[]{-1, -1, -1, -1})));
                    int[] materials = Arrays.stream(mesh.materials()).map(i -> i < 0 ? count : i).toArray();
                    mesh = new Rac1SkinnedMesh(mesh.positions(), mesh.normals(), mesh.uvs(), mesh.indices(),
                            materials, mesh.joints(), mesh.weights());
                }
                Rac1ShopMetalGeometry metal = null;
                RenderType chrome = null;
                if (!rig.metal().isEmpty()) {
                    metal = Rac1ShopMetalGeometry.fromGadget(rig.classId(), rig.metalSource(), rig.metal());
                    chrome = RenderType.entityCutoutNoCull(upload("chrome_" + rig.classId(), rig.chrome()));
                }
                int coordinates = mesh.vertexCount() * 3;
                rigs.add(new DrawRig(mesh, textures, new float[coordinates], new float[coordinates], metal, chrome));
            }
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private ResourceLocation upload(String suffix, Rac1Texture pixels) {
        var texture = Rac1ClientTextures.register("story_scene/" + suffix, pixels);
        ownedTextures.add(texture);
        return texture;
    }

    void draw(int tick, Vec3 eye, Matrix4f view, PoseStack pose, MultiBufferSource.BufferSource buffers) {
        for (int slot = 0; slot < rigs.size(); slot++) {
            var actor = scene.actor(tick, slot);
            var draw = rigs.get(slot);
            var p = actor.position();
            var origin = NovalisLevel.sourceToWorld(p.x(), p.y(), p.z()).subtract(eye);
            var mesh = draw.mesh();
            Rac1AnimationEvaluator.pose(mesh, actor.skin(), draw.positions(), draw.normals());
            pose.pushPose();
            try {
                pose.translate(origin.x, origin.y, origin.z);
                float scale = (float) NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
                pose.scale(scale, scale, scale);
                pose.pushPose();
                try {
                    pose.mulPose(Axis.XN.rotationDegrees(90));
                    Rac1MeshRenderer.render(pose, buffers, mesh, draw.positions(), draw.normals(),
                            draw.textures(), Rac1MeshRenderer.FULL_LIGHT);
                } finally {
                    pose.popPose();
                }
                if (draw.metal() != null) drawMetal(draw, actor, pose, view, buffers);
            } finally {
                pose.popPose();
            }
        }
    }

    private static void drawMetal(DrawRig rig, StoryScene.Actor actor, PoseStack pose, Matrix4f view,
                                  MultiBufferSource.BufferSource buffers) {
        var packets = rig.metal().pose(actor.rig().classId(), actor.packedSkin());
        var consumer = buffers.getBuffer(rig.chrome());
        var cameraNormal = new Vector3f();
        try {
            for (var packet : packets) {
                for (var triangle : packet.triangles()) {
                    metalVertex(consumer, pose.last(), view, cameraNormal, packet.vertices().get(triangle.a()));
                    metalVertex(consumer, pose.last(), view, cameraNormal, packet.vertices().get(triangle.b()));
                    metalVertex(consumer, pose.last(), view, cameraNormal, packet.vertices().get(triangle.c()));
                    metalVertex(consumer, pose.last(), view, cameraNormal, packet.vertices().get(triangle.a()));
                }
            }
        } finally {
            buffers.endBatch(rig.chrome());
        }
    }

    private static void metalVertex(VertexConsumer consumer, PoseStack.Pose pose, Matrix4f view,
                                    Vector3f cameraNormal, Rac1ShopMetalGeometry.Vertex vertex) {
        cameraNormal.set(vertex.normalX(), vertex.normalY(), vertex.normalZ());
        view.transformDirection(cameraNormal);
        if (cameraNormal.lengthSquared() > 0) cameraNormal.normalize();
        consumer.addVertex(pose, vertex.x(), vertex.y(), vertex.z()).setColor(255, 255, 255, 255)
                .setUv(0.5f + 0.5f * cameraNormal.x, 0.5f - 0.5f * cameraNormal.y)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(Rac1MeshRenderer.FULL_LIGHT)
                .setNormal(pose, vertex.normalX(), vertex.normalY(), vertex.normalZ());
    }

    @Override public void close() {
        ownedTextures.forEach(Rac1ClientTextures::release);
        ownedTextures.clear();
    }
}
