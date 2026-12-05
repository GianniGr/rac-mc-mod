package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.opengl.GL32C.*;
import static org.lwjgl.opengl.GL33C.GL_SAMPLER_BINDING;
import static org.lwjgl.opengl.GL33C.glBindSampler;

/** A bounded off-screen color/depth target; neither drawing nor teardown borrows world depth. */
final class ShipTravelGraphics implements AutoCloseable {
    private static final String SHADER_PATH = "/assets/racmc/shaders/shiptravel/";
    private static final int MAX_WIDTH = 1600;
    private static final int MAX_HEIGHT = 1200;
    private static final int MAX_VERTICES = 65_536;
    private static final int MAX_TEXTURE_PIXELS = 4 * 1024 * 1024;
    private static final int VERTEX_FLOATS = 9;
    private static final int[] FLAGS = {
            GL_BLEND, GL_DEPTH_TEST, GL_CULL_FACE, GL_SCISSOR_TEST, GL_STENCIL_TEST,
            GL_FRAMEBUFFER_SRGB, GL_POLYGON_OFFSET_FILL, GL_RASTERIZER_DISCARD,
            GL_COLOR_LOGIC_OP, GL_SAMPLE_ALPHA_TO_COVERAGE, GL_SAMPLE_COVERAGE,
            GL_PRIMITIVE_RESTART, GL_DEPTH_CLAMP
    };

    enum Pass { OVER, OPAQUE_HULL, TRAIL, CANOPY }

    record Viewport(int x, int y, int width, int height) {
        static Viewport fit(int x, int y, int width, int height) {
            int scale = Math.min(width / 4, height / 3);
            return new Viewport(x + (width - scale * 4) / 2, y + (height - scale * 3) / 2,
                    scale * 4, scale * 3);
        }
    }

    private final List<Integer> textures = new ArrayList<>();
    private FloatBuffer vertices;
    private int program;
    private int vao;
    private int buffer;
    private int framebuffer;
    private int color;
    private int depth;
    private int width;
    private int height;
    private int transformUniform;
    private int texturedUniform;
    private int alphaTestUniform;
    private int rgbScaleUniform;
    private int texturePixels;
    private boolean closed;

    ShipTravelGraphics() throws IOException {
        RenderSystem.assertOnRenderThread();
        try (Bindings ignored = new Bindings()) {
            program = link(shaderSource("scene.vsh"), shaderSource("scene.fsh"));
            transformUniform = glGetUniformLocation(program, "Transform");
            texturedUniform = glGetUniformLocation(program, "Textured");
            alphaTestUniform = glGetUniformLocation(program, "AlphaTest");
            rgbScaleUniform = glGetUniformLocation(program, "RgbScale");
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "Picture"), 0);

            vao = glGenVertexArrays();
            buffer = glGenBuffers();
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glBufferData(GL_ARRAY_BUFFER, (long) MAX_VERTICES * VERTEX_FLOATS * Float.BYTES, GL_STREAM_DRAW);
            attribute(0, 3, 0);
            attribute(1, 2, 3);
            attribute(2, 4, 5);
            vertices = MemoryUtil.memAllocFloat(MAX_VERTICES * VERTEX_FLOATS);
        } catch (IOException | RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    static String shaderSource(String name) throws IOException {
        try (InputStream source = ShipTravelGraphics.class.getResourceAsStream(SHADER_PATH + name)) {
            if (source == null) throw new IOException("Missing ship travel shader: " + name);
            return new String(source.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void attribute(int index, int size, int offset) {
        glEnableVertexAttribArray(index);
        glVertexAttribPointer(index, size, GL_FLOAT, false, VERTEX_FLOATS * Float.BYTES,
                (long) offset * Float.BYTES);
    }

    int upload(Rac1Texture texture, boolean repeat) {
        RenderSystem.assertOnRenderThread();
        int w = texture.width(), h = texture.height();
        if (closed || textures.size() >= 24 || w > 1024 || h > 1024
                || texturePixels + w * h > MAX_TEXTURE_PIXELS) {
            throw new IllegalArgumentException("Invalid ship travel texture budget");
        }
        byte[] source = texture.pixels();
        ByteBuffer rgba = MemoryUtil.memAlloc(source.length);
        try (Bindings ignored = new Bindings()) {
            for (int i = 0; i < source.length; i += 4) {
                rgba.put(source[i + 1]).put(source[i + 2]).put(source[i + 3]).put(source[i]);
            }
            rgba.flip();
            int name = glGenTextures();
            textures.add(name);
            configureTexture(name, repeat);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
            if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) != w
                    || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT) != h) {
                throw new IllegalStateException("Ship travel texture upload failed");
            }
            texturePixels += w * h;
            return name;
        } finally {
            MemoryUtil.memFree(rgba);
        }
    }

    private static void configureTexture(int name, boolean repeat) {
        glBindTexture(GL_TEXTURE_2D, name);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        int wrap = repeat ? GL_REPEAT : GL_CLAMP_TO_EDGE;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap);
    }

    void frame(Runnable draw) {
        RenderSystem.assertOnRenderThread();
        if (closed) throw new IllegalStateException("Closed ship travel target");
        try (Bindings previous = new Bindings()) {
            int[] view = previous.viewport;
            Viewport box = Viewport.fit(view[0], view[1], view[2], view[3]);
            if (box.width() == 0) return;
            resize(Math.min(MAX_WIDTH, box.width()), Math.min(MAX_HEIGHT, box.height()));
            for (int flag : FLAGS) glDisable(flag);
            for (int i = 0; i < previous.clipDistances.length; i++) glDisable(GL_CLIP_DISTANCE0 + i);
            glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
            glColorMask(true, true, true, true);
            glDepthMask(true);
            glDepthFunc(GL_LEQUAL);
            glBlendEquation(GL_FUNC_ADD);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
            glViewport(0, 0, width, height);
            glClearBufferfv(GL_COLOR, 0, new float[]{0, 0, 0, 1});
            glClearBufferfv(GL_DEPTH, 0, new float[]{1});
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            draw.run();

            glBindFramebuffer(GL_READ_FRAMEBUFFER, framebuffer);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, previous.drawFramebuffer);
            glClearBufferfv(GL_COLOR, 0, new float[]{0, 0, 0, 1});
            glBlitFramebuffer(0, 0, width, height, box.x(), box.y(), box.x() + box.width(),
                    box.y() + box.height(), GL_COLOR_BUFFER_BIT, GL_LINEAR);
        }
    }

    private void resize(int newWidth, int newHeight) {
        if (width == newWidth && height == newHeight) return;
        destroyTarget();
        width = newWidth;
        height = newHeight;
        color = glGenTextures();
        configureTexture(color, false);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
        depth = glGenRenderbuffers();
        glBindRenderbuffer(GL_RENDERBUFFER, depth);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, width, height);
        framebuffer = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Incomplete ship travel framebuffer");
        }
    }

    void vertex(float x, float y, float z, float u, float v, int argb) {
        if (vertices.remaining() < VERTEX_FLOATS) {
            throw new IllegalStateException("Ship travel geometry exceeded its draw budget");
        }
        vertices.put(x).put(y).put(z).put(u).put(v)
                .put(((argb >>> 16) & 255) / 255f).put(((argb >>> 8) & 255) / 255f)
                .put((argb & 255) / 255f).put((argb >>> 24) / 255f);
    }

    void draw(Matrix4f transform, int texture, Pass pass) {
        int count = vertices.position() / VERTEX_FLOATS;
        if (count == 0) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            glUniformMatrix4fv(transformUniform, false, transform.get(stack.mallocFloat(16)));
        }
        boolean hull = pass == Pass.OPAQUE_HULL;
        boolean depthTest = pass != Pass.OVER;
        flag(GL_DEPTH_TEST, depthTest);
        glDepthMask(hull);
        flag(GL_BLEND, !hull);
        glBlendFuncSeparate(GL_SRC_ALPHA, pass == Pass.TRAIL ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA,
                GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        glUniform1i(texturedUniform, texture == 0 ? 0 : 1);
        glUniform1f(alphaTestUniform, hull ? 1f / 255f : 0f);
        glUniform1f(rgbScaleUniform, pass == Pass.TRAIL || pass == Pass.CANOPY ? 255f / 128f : 1);
        glBindTexture(GL_TEXTURE_2D, texture);
        glBufferSubData(GL_ARRAY_BUFFER, 0, vertices.flip());
        glDrawArrays(GL_TRIANGLES, 0, count);
        vertices.clear();
    }

    private static int link(String vertexSource, String fragmentSource) {
        int vertex = compile(GL_VERTEX_SHADER, vertexSource);
        int fragment = 0;
        int program = 0;
        try {
            fragment = compile(GL_FRAGMENT_SHADER, fragmentSource);
            program = glCreateProgram();
            glAttachShader(program, vertex);
            glAttachShader(program, fragment);
            glBindAttribLocation(program, 0, "Position");
            glBindAttribLocation(program, 1, "TexCoord");
            glBindAttribLocation(program, 2, "Color");
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
                throw new IllegalStateException("Ship travel shader link: " + glGetProgramInfoLog(program));
            }
            return program;
        } catch (RuntimeException | Error failure) {
            if (program != 0) glDeleteProgram(program);
            throw failure;
        } finally {
            glDeleteShader(vertex);
            if (fragment != 0) glDeleteShader(fragment);
        }
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            String log = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IllegalStateException("Ship travel shader compile: " + log);
        }
        return shader;
    }

    private void destroyTarget() {
        glDeleteFramebuffers(framebuffer);
        glDeleteRenderbuffers(depth);
        glDeleteTextures(color);
        framebuffer = depth = color = 0;
    }

    @Override public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed) return;
        closed = true;
        destroyTarget();
        textures.forEach(texture -> glDeleteTextures(texture));
        textures.clear();
        glDeleteVertexArrays(vao);
        glDeleteBuffers(buffer);
        if (program != 0) glDeleteProgram(program);
        MemoryUtil.memFree(vertices);
        vertices = null;
    }

    private static void flag(int cap, boolean enabled) {
        if (enabled) glEnable(cap);
        else glDisable(cap);
    }

    /** Restore actual bindings used by the game without changing its cached RenderSystem state. */
    private static final class Bindings implements AutoCloseable {
        private final int drawFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        private final int readFramebuffer = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        private final int renderbuffer = glGetInteger(GL_RENDERBUFFER_BINDING);
        private final int program = glGetInteger(GL_CURRENT_PROGRAM);
        private final int vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        private final int arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        private final int unpackBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
        private final int texture;
        private final boolean samplers = GL.getCapabilities().OpenGL33;
        private final int sampler;
        private final int[] viewport = new int[4];
        private final int[] polygonMode = new int[2];
        private final boolean[] flags = new boolean[FLAGS.length];
        private final boolean[] clipDistances = new boolean[glGetInteger(GL_MAX_CLIP_DISTANCES)];
        private final byte[] mask = new byte[4];
        private final boolean depthWrite = glGetBoolean(GL_DEPTH_WRITEMASK);
        private final int depthFunc = glGetInteger(GL_DEPTH_FUNC);
        private final int rgbEquation = glGetInteger(GL_BLEND_EQUATION_RGB);
        private final int alphaEquation = glGetInteger(GL_BLEND_EQUATION_ALPHA);
        private final int srcRgb = glGetInteger(GL_BLEND_SRC_RGB);
        private final int dstRgb = glGetInteger(GL_BLEND_DST_RGB);
        private final int srcAlpha = glGetInteger(GL_BLEND_SRC_ALPHA);
        private final int dstAlpha = glGetInteger(GL_BLEND_DST_ALPHA);
        private final int[] unpack = {
                glGetInteger(GL_UNPACK_ALIGNMENT), glGetInteger(GL_UNPACK_ROW_LENGTH),
                glGetInteger(GL_UNPACK_SKIP_ROWS), glGetInteger(GL_UNPACK_SKIP_PIXELS)
        };

        private Bindings() {
            glGetIntegerv(GL_VIEWPORT, viewport);
            glGetIntegerv(GL_POLYGON_MODE, polygonMode);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                // glGetBooleanv does not update the position.
                ByteBuffer colorMask = stack.malloc(4);
                glGetBooleanv(GL_COLOR_WRITEMASK, colorMask);
                colorMask.get(mask);
            }
            for (int i = 0; i < flags.length; i++) flags[i] = glIsEnabled(FLAGS[i]);
            for (int i = 0; i < clipDistances.length; i++) {
                clipDistances[i] = glIsEnabled(GL_CLIP_DISTANCE0 + i);
            }
            glActiveTexture(GL_TEXTURE0);
            texture = glGetInteger(GL_TEXTURE_BINDING_2D);
            sampler = samplers ? glGetInteger(GL_SAMPLER_BINDING) : 0;
            if (samplers) glBindSampler(0, 0);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        }

        @Override public void close() {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, readFramebuffer);
            glBindRenderbuffer(GL_RENDERBUFFER, renderbuffer);
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            glPixelStorei(GL_UNPACK_ALIGNMENT, unpack[0]);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, unpack[1]);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, unpack[2]);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, unpack[3]);
            glBindTexture(GL_TEXTURE_2D, texture);
            if (samplers) glBindSampler(0, sampler);
            glActiveTexture(activeTexture);
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            glPolygonMode(GL_FRONT_AND_BACK, polygonMode[0]);
            glColorMask(mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
            glDepthMask(depthWrite);
            glDepthFunc(depthFunc);
            glBlendEquationSeparate(rgbEquation, alphaEquation);
            glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            for (int i = 0; i < flags.length; i++) flag(FLAGS[i], flags[i]);
            for (int i = 0; i < clipDistances.length; i++) flag(GL_CLIP_DISTANCE0 + i, clipDistances[i]);
        }
    }
}
