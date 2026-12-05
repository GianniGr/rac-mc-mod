package com.github.giannigr.racmc.presentation.level;

import static org.lwjgl.opengl.GL32C.*;

import org.lwjgl.opengl.ARBDrawBuffersBlend;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL40C;

/** Raw GL transaction: leave both Minecraft's cached state and its underlying bindings as found. */
final class Rac1SkyGlState implements AutoCloseable {
    private final int drawFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFramebuffer = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
    private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
    private final int arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
    private final int vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
    private final int program = glGetInteger(GL_CURRENT_PROGRAM);
    private final int unpackAlignment = glGetInteger(GL_UNPACK_ALIGNMENT);
    private final boolean depthTest = glIsEnabled(GL_DEPTH_TEST);
    private final boolean depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
    private final int depthFunction = glGetInteger(GL_DEPTH_FUNC);
    private final boolean cull = glIsEnabled(GL_CULL_FACE);
    private final boolean blend = glIsEnabledi(GL_BLEND, 0);
    private final boolean dither = glIsEnabled(GL_DITHER);
    private final int blendSrcRgb = glGetInteger(GL_BLEND_SRC_RGB);
    private final int blendDstRgb = glGetInteger(GL_BLEND_DST_RGB);
    private final int blendSrcAlpha = glGetInteger(GL_BLEND_SRC_ALPHA);
    private final int blendDstAlpha = glGetInteger(GL_BLEND_DST_ALPHA);
    private final int blendEqRgb = glGetInteger(GL_BLEND_EQUATION_RGB);
    private final int blendEqAlpha = glGetInteger(GL_BLEND_EQUATION_ALPHA);
    private final int texture0;

    Rac1SkyGlState() {
        glActiveTexture(GL_TEXTURE0);
        texture0 = glGetInteger(GL_TEXTURE_BINDING_2D);
    }

    @Override public void close() {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, readFramebuffer);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
        glUseProgram(program);
        glPixelStorei(GL_UNPACK_ALIGNMENT, unpackAlignment);
        glBindTexture(GL_TEXTURE_2D, texture0);
        glActiveTexture(activeTexture);
        glDepthMask(depthMask);
        glDepthFunc(depthFunction);
        blend(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha, blendEqRgb, blendEqAlpha);
        restore(GL_DEPTH_TEST, depthTest);
        restore(GL_CULL_FACE, cull);
        restore(GL_DITHER, dither);
        if (blend) glEnablei(GL_BLEND, 0);
        else glDisablei(GL_BLEND, 0);
    }

    static void blend(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha, int eqRgb, int eqAlpha) {
        var caps = GL.getCapabilities();
        if (caps.OpenGL40) {
            GL40C.glBlendFuncSeparatei(0, srcRgb, dstRgb, srcAlpha, dstAlpha);
            GL40C.glBlendEquationSeparatei(0, eqRgb, eqAlpha);
        } else if (caps.GL_ARB_draw_buffers_blend) {
            ARBDrawBuffersBlend.glBlendFuncSeparateiARB(0, srcRgb, dstRgb, srcAlpha, dstAlpha);
            ARBDrawBuffersBlend.glBlendEquationSeparateiARB(0, eqRgb, eqAlpha);
        } else {
            glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            glBlendEquationSeparate(eqRgb, eqAlpha);
        }
    }

    private static void restore(int capability, boolean enabled) {
        if (enabled) glEnable(capability);
        else glDisable(capability);
    }
}
