package com.github.giannigr.racmc.presentation.level;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;

/** A resident indexed triangle page. No global collection holds onto these buffers. */
final class NovalisLevelGpuPage implements AutoCloseable {
    private int vao;
    private int buffer;
    private int indexBuffer;

    NovalisLevelGpuPage(ByteBuffer vertices, ByteBuffer indices) {
        RenderSystem.assertOnRenderThread();
        var format = DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL;
        if (format.getVertexSize() != NovalisLevelScene.VERTEX_BYTES) {
            throw new IllegalStateException("Novalis vertex packing disagrees with the host layout.");
        }
        try {
            vao = GlStateManager._glGenVertexArrays();
            buffer = GlStateManager._glGenBuffers();
            indexBuffer = GlStateManager._glGenBuffers();
            bind();
            GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
            format.setupBufferState();
            RenderSystem.glBufferData(GL15C.GL_ARRAY_BUFFER, vertices, GL15C.GL_STATIC_DRAW);
            GlStateManager._glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
            RenderSystem.glBufferData(GL15C.GL_ELEMENT_ARRAY_BUFFER, indices, GL15C.GL_STATIC_DRAW);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        } finally {
            GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
            unbind();
        }
    }

    void bind() {
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(vao);
    }

    static void unbind() {
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(0);
    }

    void draw(PointerBuffer offsets, IntBuffer count) {
        bind();
        GL14C.glMultiDrawElements(GL11C.GL_TRIANGLES, count, GL11C.GL_UNSIGNED_SHORT, offsets);
    }

    void draw(int first, int count) {
        GL11C.glDrawElements(GL11C.GL_TRIANGLES, count, GL11C.GL_UNSIGNED_SHORT, (long) first * Short.BYTES);
    }

    @Override public void close() {
        RenderSystem.assertOnRenderThread();
        if (buffer != 0) {
            RenderSystem.glDeleteBuffers(buffer);
            buffer = 0;
        }
        if (indexBuffer != 0) {
            RenderSystem.glDeleteBuffers(indexBuffer);
            indexBuffer = 0;
        }
        if (vao != 0) {
            RenderSystem.glDeleteVertexArrays(vao);
            vao = 0;
        }
    }
}
