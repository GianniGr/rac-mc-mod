package com.github.giannigr.racmc.presentation.level;

import static org.lwjgl.opengl.GL32C.*;

import com.mojang.blaze3d.pipeline.MainTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Owns GPU resources for one exact visit. No draw reaches the main target before all passes succeed. */
final class Rac1SkyRender implements AutoCloseable {
    private static final int SKY_BUFFERS = GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT;
    private final Rac1SkyPlan plan;
    private final @Nullable Rac1SkyPlan.Stars stars;
    private final Map<Integer, Integer> textures = new HashMap<>();
    private int vao;
    private int vertices;
    private int starVao;
    private int starVertices;
    private @Nullable ByteBuffer starStaging;
    private int framebuffer;
    private int color;
    private int depth;
    private int width;
    private int height;

    Rac1SkyRender(Rac1SkyPlan plan) {
        this.plan = plan;
        this.stars = plan.stars();
    }

    boolean draw(RenderTarget main, ShaderInstance shader, ShaderInstance vanilla, Matrix4fc view, Matrix4fc projection,
                 long counter, boolean firstFrame, BooleanSupplier current) {
        RenderSystem.assertOnRenderThread();
        if (!supportedTarget(main) || !view.isFinite() || !supportedProjection(projection)
                || glGetError() != GL_NO_ERROR) return false;
        int program = shader.getId();
        int currentProgram = glGetInteger(GL_CURRENT_PROGRAM);
        if (currentProgram != 0 && currentProgram != vanilla.getId()) return false;
        if (!glIsProgram(program) || glGetProgrami(program, GL_LINK_STATUS) != GL_TRUE) return false;
        int matrix = glGetUniformLocation(program, "SkyViewProjection");
        int passMode = glGetUniformLocation(program, "SkyPass");
        int sampler = glGetUniformLocation(program, "Sampler0");
        if (matrix < 0 || passMode < 0 || sampler < 0
                || glGetAttribLocation(program, "Position") != 0 || glGetAttribLocation(program, "UV0") != 1
                || glGetAttribLocation(program, "Color") != 2) return false;

        try (var state = new Rac1SkyGlState(); var stack = MemoryStack.stackPush()) {
            // Sampler objects (when supported) override the sky textures' clamp/linear state.
            var caps = GL.getCapabilities();
            if ((caps.OpenGL33 || caps.GL_ARB_sampler_objects) && glGetInteger(GL33C.GL_SAMPLER_BINDING) != 0) return false;
            glBindFramebuffer(GL_READ_FRAMEBUFFER, main.frameBufferId);
            if (glGetInteger(GL_READ_BUFFER) != GL_COLOR_ATTACHMENT0) return false;
            upload();
            var starRuns = uploadStarFrame(view, projection, main.width, main.height, counter - 1);
            prepareTarget(main.width, main.height);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
            blit();
            check("staging the frame");

            if (plan.backdrop(firstFrame)) {
                int rgb = plan.backdropRgb();
                glClearBufferfv(GL_COLOR, 0, stack.floats((rgb >>> 16 & 255) / 255f,
                        (rgb >>> 8 & 255) / 255f, (rgb & 255) / 255f, 1));
            }
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_ALWAYS);
            glDisable(GL_CULL_FACE);
            glDisable(GL_DITHER);
            glEnablei(GL_BLEND, 0);
            shellBlend();
            glUseProgram(program);
            glUniform1i(sampler, 0);
            glBindVertexArray(vao);
            var values = stack.mallocFloat(16);
            int currentShell = -1;
            for (var pass : plan.passes()) {
                if (pass instanceof Rac1SkyPlan.Stars) {
                    if (!starRuns.isEmpty()) drawStars(starRuns, passMode);
                    continue;
                }
                var run = (Rac1SkyPlan.Run) pass;
                if (currentShell != run.shell()) {
                    var transform = Rac1SkyPlan.viewProjection(view, projection, run.angle(counter));
                    glUniformMatrix4fv(matrix, false, transform.get(values));
                    currentShell = run.shell();
                }
                glUniform1i(passMode, run.gouraud() ? 0 : 1);
                glDepthMask(run.gouraud()); // GL_ALWAYS must remain enabled for Gouraud far-depth writes.
                glBindTexture(GL_TEXTURE_2D, run.gouraud() ? 0 : textures.get(run.textureSlot()));
                glDrawArrays(GL_TRIANGLES, run.first(), run.count());
            }
            check("drawing all sky passes");
            if (!current.getAsBoolean()) return false;
            glBindFramebuffer(GL_READ_FRAMEBUFFER, framebuffer);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, main.frameBufferId);
            blit();
            check("publishing the sky");
            return true;
        }
    }

    private static boolean supportedTarget(RenderTarget main) {
        if (!(main instanceof MainTarget) || !main.useDepth || main.isStencilEnabled() || main.frameBufferId <= 0
                || !fullViewport(main.width, main.height, main.viewWidth, main.viewHeight)
                || glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) != main.frameBufferId
                || glGetInteger(GL_DRAW_BUFFER0) != GL_COLOR_ATTACHMENT0 || glGetInteger(GL_DRAW_BUFFER1) != GL_NONE
                || glGetInteger(GL_SAMPLES) != 0 || glIsEnabled(GL_SCISSOR_TEST) || glIsEnabled(GL_STENCIL_TEST)
                || glIsEnabled(GL_FRAMEBUFFER_SRGB) || glIsEnabled(GL_COLOR_LOGIC_OP)
                || glIsEnabled(GL_RASTERIZER_DISCARD) || glIsEnabled(GL_DEPTH_CLAMP)
                || glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) != 0 || glGetInteger(GL_UNPACK_ROW_LENGTH) != 0
                || glGetInteger(GL_UNPACK_SKIP_ROWS) != 0 || glGetInteger(GL_UNPACK_SKIP_PIXELS) != 0) return false;
        try (var stack = MemoryStack.stackPush()) {
            var viewport = stack.mallocInt(4);
            // A forward-compatible core context may only write the shared front/back mode.
            var polygon = stack.ints(0, GL_FILL);
            var mask = stack.malloc(4);
            var range = stack.mallocFloat(2);
            glGetIntegerv(GL_VIEWPORT, viewport);
            glGetIntegerv(GL_POLYGON_MODE, polygon);
            glGetBooleanv(GL_COLOR_WRITEMASK, mask);
            glGetFloatv(GL_DEPTH_RANGE, range);
            return viewport.get(0) == 0 && viewport.get(1) == 0
                    && fullViewport(main.width, main.height, viewport.get(2), viewport.get(3))
                    && polygon.get(0) == GL_FILL && polygon.get(1) == GL_FILL && range.get(0) == 0 && range.get(1) == 1
                    && mask.get(0) != 0 && mask.get(1) != 0 && mask.get(2) != 0 && mask.get(3) != 0;
        }
    }

    static boolean fullViewport(int width, int height, int viewWidth, int viewHeight) {
        return width > 0 && height > 0 && width == viewWidth && height == viewHeight;
    }

    static boolean supportedProjection(Matrix4fc projection) {
        // GameRenderer multiplies view bob and screen effects into the frame projection.
        return projection.isFinite() && (projection.m03() != 0 || projection.m13() != 0 || projection.m23() != 0);
    }

    private void upload() {
        if (vao != 0) return;
        vao = glGenVertexArrays();
        vertices = glGenBuffers();
        bindLayout(vao, vertices);
        var buffer = MemoryUtil.memAlloc(plan.vertices().length);
        try {
            glBufferData(GL_ARRAY_BUFFER, buffer.put(plan.vertices()).flip(), GL_STATIC_DRAW);
        } finally {
            MemoryUtil.memFree(buffer);
        }
        if (stars != null) {
            starVao = glGenVertexArrays();
            starVertices = glGenBuffers();
            bindLayout(starVao, starVertices);
            int size = stars.capacity() * Rac1SkyBillboards.VERTICES_PER_STAR * Rac1SkyPlan.VERTEX_BYTES;
            starStaging = MemoryUtil.memAlloc(size);
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        for (var entry : plan.textures().entrySet()) {
            int id = glGenTextures();
            textures.put(entry.getKey(), id);
            var source = entry.getValue();
            bindTexture(id, GL_LINEAR);
            var rgba = MemoryUtil.memAlloc(source.rgba().length);
            try {
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, source.width(), source.height(), 0, GL_RGBA,
                        GL_UNSIGNED_BYTE, rgba.put(source.rgba()).flip());
            } finally {
                MemoryUtil.memFree(rgba);
            }
        }
        check("uploading the sky");
    }

    private static void bindLayout(int vao, int buffer) {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, Rac1SkyPlan.VERTEX_BYTES, 0L);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, Rac1SkyPlan.VERTEX_BYTES, 12L);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, Rac1SkyPlan.VERTEX_BYTES, 20L);
    }

    private List<Rac1SkyBillboards.Run> uploadStarFrame(Matrix4fc view, Matrix4fc projection,
                                                        int width, int height, long frameIndex) {
        if (stars == null) return List.of();
        var frame = stars.simulation().frame(frameIndex);
        if (frame.beforeShell() != stars.beforeShell() || frame.sprites().size() != stars.capacity()) {
            throw new IllegalStateException("RaC1 sky star frame does not match the prepared pass");
        }
        var runs = Rac1SkyBillboards.write(frame, view, projection, width, height, starStaging);
        for (var run : runs) {
            if (!textures.containsKey(run.slot())) throw new IllegalStateException("Missing RaC1 sky star texture");
        }
        if (!runs.isEmpty()) {
            glBindBuffer(GL_ARRAY_BUFFER, starVertices);
            glBufferData(GL_ARRAY_BUFFER, starStaging, GL_STREAM_DRAW);
            check("uploading the sky star frame");
        }
        return runs;
    }

    private void drawStars(List<Rac1SkyBillboards.Run> runs, int passMode) {
        glUniform1i(passMode, 2);
        glDepthMask(false);
        glDisable(GL_DEPTH_TEST);
        glBindVertexArray(starVao);
        Rac1SkyGlState.blend(GL_ONE, GL_ONE, GL_ZERO, GL_ONE, GL_FUNC_ADD, GL_FUNC_ADD);
        for (var run : runs) {
            glBindTexture(GL_TEXTURE_2D, textures.get(run.slot()));
            glDrawArrays(GL_TRIANGLES, run.first(), run.count());
        }
        glBindVertexArray(vao);
        shellBlend();
        glEnable(GL_DEPTH_TEST); // The next shell sets its own depth write mask.
    }

    private static void shellBlend() {
        Rac1SkyGlState.blend(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA,
                GL_FUNC_ADD, GL_FUNC_ADD);
    }

    private void prepareTarget(int newWidth, int newHeight) {
        if (framebuffer != 0 && width == newWidth && height == newHeight) return;
        closeTarget();
        width = newWidth;
        height = newHeight;
        framebuffer = glGenFramebuffers();
        color = glGenTextures();
        depth = glGenTextures();
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
        bindTexture(color, GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
        bindTexture(depth, GL_NEAREST);
        // Match MainTarget's stock depth format and allocation exactly for the depth blit.
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT, width, height, 0, GL_DEPTH_COMPONENT, GL_FLOAT, 0L);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth, 0);
        if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("RaC1 sky framebuffer is incomplete");
        }
        check("allocating the sky target");
    }

    private static void bindTexture(int id, int filter) {
        glBindTexture(GL_TEXTURE_2D, id);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }

    private void blit() {
        glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, SKY_BUFFERS, GL_NEAREST);
    }

    private static void check(String stage) {
        int error = glGetError();
        if (error != GL_NO_ERROR) throw new IllegalStateException("GL error " + error + " while " + stage);
    }

    @Override public void close() {
        if (vao == 0 && vertices == 0 && starVao == 0 && starVertices == 0 && starStaging == null
                && textures.isEmpty() && framebuffer == 0 && color == 0 && depth == 0) return;
        RenderSystem.assertOnRenderThread();
        textures.values().forEach(id -> glDeleteTextures(id));
        textures.clear();
        if (vertices != 0) glDeleteBuffers(vertices);
        if (vao != 0) glDeleteVertexArrays(vao);
        if (starVertices != 0) glDeleteBuffers(starVertices);
        if (starVao != 0) glDeleteVertexArrays(starVao);
        MemoryUtil.memFree(starStaging);
        starStaging = null;
        starVertices = starVao = 0;
        vertices = vao = 0;
        closeTarget();
    }

    private void closeTarget() {
        if (framebuffer != 0) glDeleteFramebuffers(framebuffer);
        if (color != 0) glDeleteTextures(color);
        if (depth != 0) glDeleteTextures(depth);
        framebuffer = color = depth = 0;
    }
}
