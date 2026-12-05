package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiquidGrid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiquidGridImage;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

/** Opaque Minecraft pass for admitted source liquid grids; one streaming mesh per visit. */
final class NovalisLevelLiquidGridRender implements AutoCloseable {
    private static final Matrix4f IDENTITY = new Matrix4f();
    private static final VertexFormat.Mode MODE = VertexFormat.Mode.TRIANGLE_STRIP;
    private static final VertexFormat FORMAT = DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL;

    record Frame(Vec3 sourceEye, long sourceTick, boolean hoverboard) {}

    record Group(Rac1LiquidGrid grid, Predicate<Frame> cameraAllows, ToDoubleFunction<Frame> height) {
        Group {
            Objects.requireNonNull(grid);
            Objects.requireNonNull(cameraAllows);
            Objects.requireNonNull(height);
        }
    }

    /** One animated, opaque material shared by its ordered groups. Fog distances are in source world units. */
    record Input(Rac1LiquidGridImage image, Rac1LevelFog fog, List<Group> groups) {
        Input {
            Objects.requireNonNull(image);
            Objects.requireNonNull(fog);
            groups = List.copyOf(groups);
        }
    }

    private record Range(AnimatedInput material, int first, int count) {}

    private final Matrix4dc worldToSource;
    private final Matrix4dc sourceToWorld;
    private final Vec3 origin;
    private final float sourceUnitsPerBlock;
    private final List<AnimatedInput> inputs;
    private final int stagingBytes;
    private final List<Range> ranges = new ArrayList<>();
    private final byte[] rgb = new byte[Rac1LiquidGridImage.RGB_BYTES];
    private ByteBuffer pixels;
    private ByteBufferBuilder staging;
    private VertexBuffer buffer;
    private long started = Long.MIN_VALUE;

    NovalisLevelLiquidGridRender(List<Input> inputs, Matrix4dc worldToSource, Vec3 origin, double blocksPerUnit) {
        this.worldToSource = worldToSource;
        sourceToWorld = new Matrix4d(worldToSource).invert();
        this.origin = origin;
        sourceUnitsPerBlock = (float) (1 / blocksPerUnit);
        this.inputs = inputs.stream().map(AnimatedInput::new).toList();
        long vertices = inputs.stream().flatMap(input -> input.groups().stream())
                .flatMap(group -> group.grid().blocks().stream()).mapToLong(block -> block.strip().size()).sum();
        stagingBytes = Math.toIntExact(vertices * FORMAT.getVertexSize());
    }

    void draw(RenderLevelStageEvent event, ShaderInstance shader, NovalisLevelView view, long worldTick,
              float partialTick, double sourceFramesPerTick, boolean hoverboard) {
        if (started == Long.MIN_VALUE) started = worldTick;
        long sourceTick = sourceTick(worldTick, started, partialTick, sourceFramesPerTick);
        Vec3 eye = view.eye();
        var source = worldToSource.transformPosition(new Vector3d(eye.x, eye.y, eye.z));
        var frame = new Frame(new Vec3(source.x, source.y, source.z), sourceTick, hoverboard);
        var vertices = prepare(frame, view.frustum());
        if (vertices == null) return;

        // AFTER_CUTOUT_BLOCKS still owns the main depth buffer. Fabulous copies it later
        // to the entity, translucent and particles targets; water therefore occludes them too.
        try (var state = new DrawState()) {
            try {
                if (buffer == null) buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                buffer.bind();
                buffer.upload(vertices.buildOrThrow());
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11C.GL_LEQUAL);
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();
                RenderSystem.disableCull();
                setUniforms(shader, event, origin.subtract(eye));
                AnimatedInput material = null;
                for (Range range : ranges) {
                    if (range.material != material) {
                        material = range.material;
                        updateTexture(material, sourceTick);
                        setMaterial(shader, material);
                    }
                    GL11C.glDrawArrays(GL11C.GL_TRIANGLE_STRIP, range.first, range.count);
                }
            } finally {
                shader.clear();
                shader.setSampler("Sampler0", null);
            }
        }
    }

    private BufferBuilder prepare(Frame frame, Predicate<AABB> frustum) {
        ranges.clear();
        BufferBuilder vertices = null;
        int first = 0;
        var position = new Vector3d();
        for (AnimatedInput input : inputs) {
            for (Group group : input.source.groups()) {
                if (!group.cameraAllows().test(frame)) continue;
                float height = (float) group.height().applyAsDouble(frame);
                for (var block : visibleBlocks(group.grid(), frame.sourceEye(), height, sourceToWorld, frustum)) {
                    if (vertices == null) {
                        if (staging == null) staging = new ByteBufferBuilder(stagingBytes);
                        vertices = new BufferBuilder(staging, MODE, FORMAT);
                    }
                    for (var v : block.strip()) {
                        sourceToWorld.transformDirection(position.set(v.x(), v.y(), height));
                        int rgba = v.gsRgba();
                        // The level shader applies GS RGB modulation (128 neutral). FIX 128 is fully opaque.
                        vertices.addVertex((float) position.x, (float) position.y, (float) position.z)
                                .setUv(v.s(), v.t()).setColor(rgba & 255, rgba >>> 8 & 255, rgba >>> 16 & 255, 255)
                                .setNormal(0, 1, 0);
                    }
                    int count = block.strip().size();
                    ranges.add(new Range(input, first, count));
                    first += count;
                }
            }
        }
        return vertices;
    }

    static List<Rac1LiquidGrid.Block> visibleBlocks(Rac1LiquidGrid grid, Vec3 eye, float height,
                                                   Matrix4dc sourceToWorld, Predicate<AABB> frustum) {
        return grid.blocksInRange((float) eye.x, (float) eye.y, (float) eye.z, height).stream()
                .filter(block -> frustum.test(NovalisLevelScene.worldBounds(bounds(block, height), sourceToWorld)))
                .toList();
    }

    private static Bounds bounds(Rac1LiquidGrid.Block block, float height) {
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (var v : block.strip()) {
            minX = Math.min(minX, v.x());
            minY = Math.min(minY, v.y());
            maxX = Math.max(maxX, v.x());
            maxY = Math.max(maxY, v.y());
        }
        return new Bounds(minX, minY, height, maxX, maxY, height);
    }

    static long sourceTick(long worldTick, long started, float partialTick, double sourceFramesPerTick) {
        return (long) ((Math.max(0, worldTick - started) + (double) partialTick) * sourceFramesPerTick);
    }

    private void setUniforms(ShaderInstance shader, RenderLevelStageEvent event, Vec3 sceneOffset) {
        shader.setDefaultUniforms(MODE, event.getModelViewMatrix(), event.getProjectionMatrix(),
                Minecraft.getInstance().getWindow());
        shader.safeGetUniform("SceneOffset").set((float) sceneOffset.x, (float) sceneOffset.y, (float) sceneOffset.z);
        shader.safeGetUniform("SceneTransform").set(IDENTITY);
        shader.safeGetUniform("SourceUnitsPerBlock").set(sourceUnitsPerBlock);
        shader.safeGetUniform("AlphaMode").set(0);
        shader.safeGetUniform("Chrome").set(0);
        shader.safeGetUniform("MipBias").set(0f);
        shader.safeGetUniform("WaterOpacity").set(-1f);
        shader.safeGetUniform("DepartureTiles").set(0);
    }

    private static void setMaterial(ShaderInstance shader, AnimatedInput input) {
        var fog = input.source.fog();
        int rgb = fog.rgb();
        shader.safeGetUniform("LevelFogDistance").set(fog.near(), fog.far());
        shader.safeGetUniform("LevelFogIntensity").set(fog.nearIntensity() / 255, fog.farIntensity() / 255);
        shader.safeGetUniform("LevelFogColor").set((rgb >>> 16 & 255) / 255f, (rgb >>> 8 & 255) / 255f, (rgb & 255) / 255f);
        shader.setSampler("Sampler0", input.texture);
        shader.apply();
    }

    private void updateTexture(AnimatedInput input, long tick) {
        if (input.tick == tick) return;
        input.source.image().writeRgb24(tick, rgb);
        if (pixels == null) pixels = MemoryUtil.memAlloc(rgb.length);
        pixels.clear().put(rgb).flip();
        int side = Rac1LiquidGridImage.SIDE;
        RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
        try (var unpack = new PixelUnpack()) {
            if (input.texture == 0) {
                input.texture = GlStateManager._genTexture();
                RenderSystem.bindTexture(input.texture);
                GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
                GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
                GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL11C.GL_REPEAT);
                GlStateManager._texParameter(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL11C.GL_REPEAT);
                GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGB8, side, side, 0,
                        GL11C.GL_RGB, GL11C.GL_UNSIGNED_BYTE, pixels);
            } else {
                RenderSystem.bindTexture(input.texture);
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, side, side,
                        GL11C.GL_RGB, GL11C.GL_UNSIGNED_BYTE, pixels);
            }
            input.tick = tick;
        }
    }

    @Override public void close() {
        RenderSystem.assertOnRenderThread();
        if (buffer != null) buffer.close();
        if (staging != null) staging.close();
        MemoryUtil.memFree(pixels);
        buffer = null;
        staging = null;
        pixels = null;
        ranges.clear();
        for (AnimatedInput input : inputs) {
            if (input.texture != 0) GlStateManager._deleteTexture(input.texture);
            input.texture = 0;
            input.tick = Long.MIN_VALUE;
        }
    }

    private static final class AnimatedInput {
        final Input source;
        int texture;
        long tick = Long.MIN_VALUE;

        AnimatedInput(Input source) { this.source = source; }
    }

    private static final class PixelUnpack implements AutoCloseable {
        private final int buffer = GL11C.glGetInteger(GL21C.GL_PIXEL_UNPACK_BUFFER_BINDING);
        private final int alignment = GL11C.glGetInteger(GL11C.GL_UNPACK_ALIGNMENT);
        private final int rowLength = GL11C.glGetInteger(GL11C.GL_UNPACK_ROW_LENGTH);
        private final int skipRows = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_ROWS);
        private final int skipPixels = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_PIXELS);

        PixelUnpack() {
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, 1);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, 0);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, 0);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
        }

        @Override public void close() {
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_UNPACK_BUFFER, buffer);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, alignment);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, rowLength);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, skipRows);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, skipPixels);
        }
    }

    private static final class DrawState implements AutoCloseable {
        private final int program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        private final int vao = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
        private final int arrayBuffer = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        private final boolean depthTest = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
        private final int depthFunc = GL11C.glGetInteger(GL11C.GL_DEPTH_FUNC);
        private final boolean depthWrite = GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
        private final boolean cull = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
        private final boolean blend = GL11C.glIsEnabled(GL11C.GL_BLEND);
        private final int activeTexture = GlStateManager._getActiveTexture();
        private final int texture;
        private final int sampler;

        DrawState() {
            RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
            texture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            var capabilities = GL.getCapabilities();
            sampler = capabilities.OpenGL33 || capabilities.GL_ARB_sampler_objects
                    ? GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING) : 0;
            if (sampler != 0) GL33C.glBindSampler(0, 0);
        }

        @Override public void close() {
            if (depthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthFunc(depthFunc);
            RenderSystem.depthMask(depthWrite);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            GlStateManager._glUseProgram(program);
            GlStateManager._glBindVertexArray(vao);
            GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, arrayBuffer);
            RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
            RenderSystem.bindTexture(texture);
            if (sampler != 0) GL33C.glBindSampler(0, sampler);
            RenderSystem.activeTexture(activeTexture);
        }
    }
}
