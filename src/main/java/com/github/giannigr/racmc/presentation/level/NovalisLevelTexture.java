package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;

/** Owned by one render visit. Neither the texture manager nor a staging image retains its pixels. */
final class NovalisLevelTexture extends AbstractTexture {
    private final boolean mipmapped;
    private int minFilter;
    private boolean clampS;
    private boolean clampT;

    NovalisLevelTexture(List<Rac1Texture> chain) {
        RenderSystem.assertOnRenderThread();
        byteSize(chain);
        mipmapped = chain.size() > 1;
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        try {
            var base = chain.getFirst();
            TextureUtil.prepareImage(getId(), chain.size() - 1, base.width(), base.height());
            for (int level = 0; level < chain.size(); level++) {
                var source = chain.get(level);
                try (var image = new NativeImage(source.width(), source.height(), false)) {
                    for (int y = 0; y < source.height(); y++) {
                        for (int x = 0; x < source.width(); x++) {
                            int argb = source.pixel(x, y);
                            image.setPixelRGBA(x, y, (argb & 0xff00ff00)
                                    | ((argb & 255) << 16) | ((argb >>> 16) & 255));
                        }
                    }
                    image.upload(level, 0, 0, false);
                }
            }
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            minFilter = minFilter(mipmapped, Alpha.OPAQUE);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, minFilter);
            setWrap(GL11.GL_TEXTURE_WRAP_S, false);
            setWrap(GL11.GL_TEXTURE_WRAP_T, false);
        } catch (RuntimeException | Error failure) {
            releaseId();
            throw failure;
        } finally {
            GlStateManager._bindTexture(0);
        }
    }

    /** Checked on the worker before allocating or queuing GPU resources. */
    static int byteSize(List<Rac1Texture> chain) {
        if (chain.isEmpty() || chain.size() > 11) {
            throw new IllegalArgumentException("Invalid Novalis texture mip count.");
        }
        var base = chain.getFirst();
        if (base.width() > 1024 || base.height() > 1024) {
            throw new IllegalArgumentException("Novalis texture exceeds the level upload limit.");
        }
        int bytes = 0;
        for (int i = 0; i < chain.size(); i++) {
            var mip = chain.get(i);
            if (mip.width() != (base.width() >> i) || mip.height() != (base.height() >> i)) {
                throw new IllegalArgumentException("Invalid Novalis texture mip dimensions.");
            }
            bytes += mip.width() * mip.height() * 4;
        }
        return bytes;
    }

    void bind(Material material) {
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        bind();
        int filter = minFilter(mipmapped, material.alpha());
        if (minFilter != filter) {
            minFilter = filter;
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER,
                    filter == GL11.GL_NEAREST ? GL11.GL_NEAREST : GL11.GL_LINEAR);
        }
        if (clampS != material.clampS()) {
            clampS = material.clampS();
            setWrap(GL11.GL_TEXTURE_WRAP_S, clampS);
        }
        if (clampT != material.clampT()) {
            clampT = material.clampT();
            setWrap(GL11.GL_TEXTURE_WRAP_T, clampT);
        }
    }

    static int minFilter(boolean mipmapped, Alpha alpha) {
        // entityCutoutNoCull binds the placed texture with blur and mipmapping disabled.
        if (alpha == Alpha.ENTITY_CUTOUT) return GL11.GL_NEAREST;
        return mipmapped ? GL11.GL_LINEAR_MIPMAP_NEAREST : GL11.GL_LINEAR;
    }

    float mipBias(Material material) {
        return mipmapped ? desktopMipBias(material.mipBias()) : 0;
    }

    static float desktopMipBias(int authored) {
        // The large negative GS Q bias is relative to the console's projection. A zero
        // or small explicit bias already uses the host baseline and must not force coarse mips.
        float bias = authored / 16f;
        return bias <= -4 ? bias + 8 : bias;
    }

    private static void setWrap(int axis, boolean clamps) {
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, axis, clamps ? GL12.GL_CLAMP_TO_EDGE : GL11.GL_REPEAT);
    }

    @Override public void load(ResourceManager resources) {}

    @Override public void close() {
        releaseId();
    }
}
