package com.github.giannigr.racmc.levels.rac1.novalis.client;

import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomArt.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomArt;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomFog;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

/** Render-thread owner of one room's disposable resident textures and bounded draw batches. */
final class NovalisRoomRender implements AutoCloseable {
    private static final Vec3 ORIGIN = NovalisGoldRoom.sourceToWorld(0, 0, 0);
    private static final double BLOCKS_PER_SOURCE_UNIT = NovalisGoldRoom.sourceToWorld(1, 0, 0).distanceTo(ORIGIN);
    private final ByteBufferBuilder staging = new ByteBufferBuilder(32 * 1024);
    private final Map<TextureKey, RoomTexture> textures = new HashMap<>();
    private final List<Batch> opaque = new ArrayList<>();
    private final List<Batch> blended = new ArrayList<>();
    private final AABB bounds;
    private final NovalisRoomFog fog;

    NovalisRoomRender(NovalisRoomArt art) {
        fog = art.fog();
        try {
            art.textures().forEach((key, chain) -> textures.put(key, new RoomTexture(chain)));
            textures.put(null, new RoomTexture(List.of(new Rac1Texture(1, 1, new byte[] {-1, -1, -1, -1}))));
            var terrain = addBatches(art.terrain());
            AABB area = terrain.getFirst().bounds();
            for (Batch batch : terrain) {
                area = area.minmax(batch.bounds());
            }
            for (Prop prop : art.props()) {
                for (Batch batch : addBatches(prop.triangles())) {
                    area = area.minmax(batch.bounds());
                }
            }
            bounds = area;
        } catch (RuntimeException failed) {
            close();
            throw failed;
        }
    }

    private List<Batch> addBatches(List<Triangle> triangles) {
        var groups = new LinkedHashMap<Material, List<WorldVertex>>();
        for (var t : triangles) {
            var vertices = groups.computeIfAbsent(t.material(), unused -> new ArrayList<>());
            vertices.add(WorldVertex.from(t.a()));
            vertices.add(WorldVertex.from(t.b()));
            vertices.add(WorldVertex.from(t.c()));
        }
        var result = new ArrayList<Batch>(groups.size());
        groups.forEach((state, vertices) -> {
            Vec3 first = vertices.getFirst().point();
            var bounds = new AABB(first, first);
            for (WorldVertex v : vertices) {
                bounds = bounds.minmax(new AABB(v.point(), v.point()));
            }
            var texture = textures.get(state.texture());
            if (texture == null) {
                throw new IllegalStateException("Missing resolved Novalis room texture.");
            }
            var batch = new Batch(List.copyOf(vertices), bounds, bounds.getCenter(), state.chrome(),
                    RoomRenderType.of(texture, state));
            (state.blend() ? blended : opaque).add(batch);
            result.add(batch);
        });
        return result;
    }

    void draw(RenderLevelStageEvent event) {
        if (!event.getFrustum().isVisible(bounds)) {
            return;
        }
        Vec3 eye = event.getCamera().getPosition();
        Comparator<Batch> farFirst = Comparator.comparingDouble(batch -> -batch.center().distanceToSqr(eye));
        float[] currentColor = RenderSystem.getShaderColor().clone();
        int currentTexture = RenderSystem.getShaderTexture(0);
        try {
            // GS MODULATE uses 128 = unity. Apply the full range after multiplying the texture
            // by the normalized vertex bytes in the vanilla position/texture/color shader.
            float gsModulation = 255f / 128;
            RenderSystem.setShaderColor(gsModulation, gsModulation, gsModulation, 1);
            NovalisRoomFogShader.setFog(fog, (float) BLOCKS_PER_SOURCE_UNIT);
            for (Batch batch : opaque) {
                batch.draw(event, eye, staging);
            }
            blended.stream().sorted(farFirst).forEach(batch -> batch.draw(event, eye, staging));
        } finally {
            RenderSystem.setShaderColor(currentColor[0], currentColor[1], currentColor[2], currentColor[3]);
            RenderSystem.setShaderTexture(0, currentTexture);
        }
    }

    @Override public void close() {
        textures.values().forEach(RoomTexture::close);
        textures.clear();
        opaque.clear();
        blended.clear();
        staging.close();
    }

    private record WorldVertex(Vec3 point, Vec3 normal, float u, float v, int argb) {
        static WorldVertex from(Vertex source) {
            var point = NovalisGoldRoom.sourceToWorld(source.x(), source.y(), source.z());
            var normal = NovalisGoldRoom.sourceToWorldDirection(source.nx(), source.ny(), source.nz());
            return new WorldVertex(point, normal, source.u(), source.v(), source.argb());
        }
    }

    private record Batch(List<WorldVertex> vertices, AABB bounds, Vec3 center, boolean chrome, RenderType type) {
        void draw(RenderLevelStageEvent event, Vec3 eye, ByteBufferBuilder staging) {
            if (!event.getFrustum().isVisible(bounds.inflate(0.01))) {
                return;
            }
            double alpha = 1;
            Vector3f chromeAxis = null;
            if (chrome) {
                // Source chrome falls off between 8 and 24 source units in the position's view depth.
                Vector3f depth = event.getModelViewMatrix().transformDirection(center.subtract(eye).toVector3f());
                double nearest = -depth.z / BLOCKS_PER_SOURCE_UNIT - bounds.getSize() / (2 * BLOCKS_PER_SOURCE_UNIT);
                alpha = Math.clamp((24 - nearest) / 16, 0, 1);
                if (alpha == 0) {
                    return;
                }
                chromeAxis = depth.lengthSquared() > 0.000001f
                        ? sourceView(depth).normalize() : new Vector3f(0, 0, 1);
            }
            try {
                type.setupRenderState();
                var buffer = new BufferBuilder(staging, VertexFormat.Mode.TRIANGLES,
                        DefaultVertexFormat.POSITION_TEX_COLOR);
                for (WorldVertex vertex : vertices) {
                    emit(event, eye, buffer, vertex, alpha, chromeAxis);
                }
                BufferUploader.drawWithShader(buffer.buildOrThrow());
            } finally {
                type.clearRenderState();
            }
        }

        private void emit(RenderLevelStageEvent event, Vec3 eye, BufferBuilder buffer, WorldVertex vertex,
                          double alpha, Vector3f chromeAxis) {
            Vec3 relative = vertex.point().subtract(eye);
            float s = vertex.u();
            float t = vertex.v();
            if (chromeAxis != null) {
                // RAC1 maps normals through two view-axis turns toward the object. Use the
                // decoded batch center in place of its live moby sphere and the original CLUT.
                Vector3f normal = sourceView(event.getModelViewMatrix().transformDirection(vertex.normal().toVector3f()));
                float vertical = chromeAxis.z * normal.y - chromeAxis.y * normal.z;
                float intermediateDepth = chromeAxis.y * normal.y + chromeAxis.z * normal.z;
                float horizontal = chromeAxis.z * normal.x - chromeAxis.x * intermediateDepth;
                s = (horizontal + 1) * 0.5f;
                t = (vertical + 1) * 0.5f;
                relative = relative.subtract(relative.normalize().scale(0.004));
            }
            int color = vertex.argb();
            int a = (int) ((color >>> 24) * alpha);
            buffer.addVertex((float) relative.x, (float) relative.y, (float) relative.z)
                    .setUv(s, t).setColor((color >> 16) & 255, (color >> 8) & 255, color & 255, a);
        }

        private static Vector3f sourceView(Vector3f minecraftView) {
            return minecraftView.set(minecraftView.x, -minecraftView.y, -minecraftView.z);
        }
    }

    private static final class RoomTexture extends AbstractTexture {
        private final boolean mipmapped;

        RoomTexture(List<Rac1Texture> chain) {
            mipmapped = chain.size() > 1;
            try {
                var base = chain.getFirst();
                TextureUtil.prepareImage(getId(), chain.size() - 1, base.width(), base.height());
                for (int level = 0; level < chain.size(); level++) {
                    var texture = chain.get(level);
                    try (var image = new NativeImage(texture.width(), texture.height(), false)) {
                        for (int y = 0; y < texture.height(); y++) {
                            for (int x = 0; x < texture.width(); x++) {
                                int argb = texture.pixel(x, y);
                                int abgr = (argb & 0xff00ff00) | ((argb & 255) << 16) | ((argb >> 16) & 255);
                                image.setPixelRGBA(x, y, abgr);
                            }
                        }
                        image.upload(level, 0, 0, false);
                    }
                }
            } catch (RuntimeException failed) {
                releaseId();
                throw failed;
            }
        }

        void bind(Material state) {
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            bind();
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S,
                    state.clampS() ? GL12.GL_CLAMP_TO_EDGE : GL11.GL_REPEAT);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T,
                    state.clampT() ? GL12.GL_CLAMP_TO_EDGE : GL11.GL_REPEAT);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER,
                    mipmapped ? GL11.GL_LINEAR_MIPMAP_NEAREST : GL11.GL_LINEAR);
            if (mipmapped) {
                // Desktop uses UV derivatives, not a PS2 Q value. Keep the relative authored K
                // differences around the desktop's LOD baseline.
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_LOD_BIAS, state.mipBias() / 16f + 8);
            }
            RenderSystem.setShaderTexture(0, getId());
        }

        @Override public void load(ResourceManager resources) {}

        @Override public void close() {
            releaseId();
        }
    }

    private static final class RoomRenderType extends RenderType {
        private RoomRenderType() {
            super("novalis_gold_room", DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.TRIANGLES,
                    32768, false, false, () -> {}, () -> {});
        }

        static RenderType of(RoomTexture texture, Material state) {
            return create("novalis_gold_room", DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.TRIANGLES,
                    32768, false, false, CompositeState.builder()
                            .setShaderState(new ShaderStateShard(NovalisRoomFogShader::program))
                            .setTextureState(new EmptyTextureStateShard(() -> texture.bind(state), () -> {}))
                            .setCullState(NO_CULL)
                            .setTransparencyState(state.blend() ? TRANSLUCENT_TRANSPARENCY : NO_TRANSPARENCY)
                            .setWriteMaskState(state.blend() ? COLOR_WRITE : COLOR_DEPTH_WRITE)
                            .createCompositeState(false));
        }
    }
}
