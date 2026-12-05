package com.github.giannigr.racmc.presentation.client.effect;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.effect.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Quaternionf;

/** Bounded world backend; caller supplies object pose, with view/projection already in RenderSystem.
 * Sprite geometry uses source type0 projection adapted to the current MC camera, not a mesh.
 * Original framebuffer/colour parity still needs owner acceptance.
 * Stable normal sorting/interleaving is preserved by flushing each draw; additive follows.
 * Mesh material routing reuses Rac1MeshRenderer, but preserves tint/alpha and soft depth state. */
public final class EffectWorldRenderer {
    private EffectWorldRenderer() {}
    public static void render(PoseStack pose, MultiBufferSource.BufferSource buffers,
                              EffectGpuCatalog catalog, List<EffectRuntime.Draw> draws,
                              EffectSignal.Point camera, Quaternionf cameraOrientation) {
        if (draws.size() > 4096) throw new IllegalArgumentException("Draw budget exceeded");
        for (EffectRuntime.Draw draw : draws) {
            pose.pushPose();
            try {
                pose.translate(draw.position().x() - camera.x(), draw.position().y() - camera.y(),
                        draw.position().z() - camera.z());
                if (draw.geometry() == EffectRuntime.Geometry.BILLBOARD) {
                    RenderType type = catalog.type(draw.asset(), draw.material());
                    if (type == null) continue;
                    pose.mulPose(cameraOrientation);
                    var forward = new org.joml.Vector3f(0, 0, -1).rotate(cameraOrientation);
                    double depth = (draw.position().x() - camera.x()) * forward.x
                            + (draw.position().y() - camera.y()) * forward.y
                            + (draw.position().z() - camera.z()) * forward.z;
                    double globalFar = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera()
                            .getFluidInCamera() == net.minecraft.world.level.material.FogType.WATER ? 64 : 500;
                    if (billboard(pose, buffers, type, draw.size(), draw.rotation().z(), depth,
                            draw.near(), Math.min(globalFar, draw.far()), draw.rgba())) {
                        buffers.endBatch(type);
                    }
                } else {
                    var asset = catalog.mesh(draw.asset());
                    if (asset == null) continue;
                    pose.mulPose(meshRotation(draw.geometry(), draw.rotation()));
                    pose.scale(draw.size(), draw.size(), draw.size());
                    Rac1Mesh mesh = asset.mesh();
                    for (var run : Rac1MeshRenderer.materialRuns(mesh.indices(), mesh.materials(),
                            asset.textures().size())) {
                        RenderType type = catalog.meshType(draw.asset(), run.slot(), draw.material());
                        if (type == null) continue;
                        VertexConsumer vertex = buffers.getBuffer(type);
                        for (int triangle : run.triangles())
                            for (int corner = 0; corner < 4; corner++) {
                                int id = mesh.indices()[triangle * 3 + corner % 3];
                                put(vertex, pose, mesh.positions()[id * 3], mesh.positions()[id * 3 + 1],
                                        mesh.positions()[id * 3 + 2], mesh.uvs()[id * 2],
                                        mesh.uvs()[id * 2 + 1], draw.rgba());
                            }
                        buffers.endBatch(type);
                    }
                }
            } finally {
                pose.popPose();
            }
        }
    }

    /** Submit a sprite with the pose already centered and rotated to face the camera. */
    public static boolean billboard(PoseStack pose, MultiBufferSource buffers, RenderType type, float size,
                                    double angle, double depth, double near, double far, int tint) {
        var window = net.minecraft.client.Minecraft.getInstance().getWindow();
        var quad = EffectSpriteProjection.project(size, angle, depth,
                window.getWidth() / (double) window.getHeight(), near, far);
        if (quad == null) return false;
        int rgba = (tint & ~255) | (int) ((tint & 255) * quad.alpha());
        VertexConsumer vertex = buffers.getBuffer(type);
        for (int corner = 0; corner < 4; corner++) {
            put(vertex, pose, quad.xy()[corner * 2], quad.xy()[corner * 2 + 1], 0,
                    quad.uv()[corner * 2], quad.uv()[corner * 2 + 1], rgba);
        }
        return true;
    }
    static Quaternionf meshRotation(EffectRuntime.Geometry geometry, EffectSignal.Point rotation) {
        float x = (float) rotation.x(), y = (float) rotation.y(), z = (float) rotation.z();
        // Source Rz * Ry * Rx conjugated by the importer's (x,z,-y) basis change.
        return geometry == EffectRuntime.Geometry.SOURCE_EULER_MESH
                ? new Quaternionf().rotationY(z).rotateZ(-y).rotateX(x)
                : new Quaternionf().rotationXYZ(x, y, z);
    }
    private static void put(VertexConsumer vertex, PoseStack pose, float x, float y, float z,
                             float u, float v, int rgba) {
        vertex.addVertex(pose.last(), x, y, z).setUv(u, v)
                .setColor(rgba >>> 24, rgba >>> 16 & 255, rgba >>> 8 & 255, rgba & 255);
    }
}
