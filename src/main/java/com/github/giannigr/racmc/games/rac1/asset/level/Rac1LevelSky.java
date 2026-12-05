package com.github.giannigr.racmc.games.rac1.asset.level;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Camera-local level sky; see ReRAC ae1e343, {@code docs/plan/sky_render_notes.md}.
 * Use the world projection with camera rotation only. Draw shells, clusters and faces
 * in list order, without fog, depth testing or face culling. The Gouraud pass writes
 * far depth; textured passes do not write depth. Texture slots are table indices.
 * The backdrop is the level settings' display RGB, independent of fog and shell colors.
 */
public record Rac1LevelSky(int backdropRgb, boolean clearEveryFrame, List<Shell> shells,
                           List<Texture> textures, Fx fx) {
    public Rac1LevelSky {
        shells = List.copyOf(shells);
        textures = List.copyOf(textures);
    }

    /** A zero rotation period means identity. The retail counter starts at 1 per visit (60 Hz). */
    public record Shell(int flags, int rotationPeriodTicks, List<Cluster> clusters) {
        public Shell {
            clusters = List.copyOf(clusters);
        }

        public boolean gouraud() { return flags != 0; }

        /** Native counter-clockwise angle about source +Z, before camera rotation. */
        public double angleRadians(long logicTick) {
            if (rotationPeriodTicks == 0) return 0;
            return Math.TAU * Math.floorMod(logicTick, rotationPeriodTicks) / rotationPeriodTicks - Math.PI;
        }
    }

    public record Sphere(float x, float y, float z, float radius) {}

    public record Cluster(Sphere sphere, List<Vertex> vertices, Attributes attributes, List<Face> faces) {
        public Cluster {
            vertices = List.copyOf(vertices);
            faces = List.copyOf(faces);
        }
    }

    /** Unscaled Z-up direction. Textured shells use only the low byte of the signed alpha field. */
    public record Vertex(short x, short y, short z, short rawAlpha) {
        public int gsAlpha() { return rawAlpha & 0xff; }
    }

    /** One attribute per vertex. ST and RGBA interpolate affinely across the triangle. */
    public sealed interface Attributes permits TextureCoordinates, GouraudColors {}

    public record TextureCoordinates(List<ST> st) implements Attributes {
        public TextureCoordinates { st = List.copyOf(st); }
    }

    public record GouraudColors(List<Rgba> rgba) implements Attributes {
        public GouraudColors { rgba = List.copyOf(rgba); }
    }

    /** Unsigned 4.12 fixed point on disc; neither clamped nor wrapped. */
    public record ST(int rawS, int rawT) {
        public float s() { return rawS / 4096f; }
        public float t() { return rawT / 4096f; }
    }

    /** Raw GS channels, with 0x80 alpha equal to full source contribution. */
    public record Rgba(int r, int g, int b, int a) {}

    /** Vertex indices are cluster-local. The Gouraud pass ignores the stored texture byte. */
    public record Face(int a, int b, int c, int textureSlot) {}

    /**
     * PSMT8 pixels with their CSM1 CLUT already in logical order. Sample bilinear/clamped,
     * with no mipmaps. Textured alpha modulation uses (texel alpha * vertex alpha) >> 7.
     */
    public static final class Texture {
        private final int width, height;
        private final byte[] indices;
        private final int[] palette;

        // The decoder owns these arrays and shares them only with other immutable textures.
        Texture(int width, int height, byte[] indices, int[] palette) {
            this.width = width;
            this.height = height;
            this.indices = indices;
            this.palette = palette;
        }

        public int width() { return width; }
        public int height() { return height; }

        public int gsArgb(int x, int y) {
            return pixel(Objects.checkIndex(y, height) * width + Objects.checkIndex(x, width));
        }

        /** New row-major RGBA upload buffer; the alpha channel is the raw GS byte (0x80 = 1). */
        public ByteBuffer rgba() {
            ByteBuffer rgba = ByteBuffer.allocate(indices.length * 4);
            for (int i = 0; i < indices.length; i++) {
                int argb = pixel(i);
                rgba.put((byte) (argb >>> 16)).put((byte) (argb >>> 8))
                        .put((byte) argb).put((byte) (argb >>> 24));
            }
            return rgba.flip().asReadOnlyBuffer();
        }

        private int pixel(int index) { return palette[Byte.toUnsignedInt(indices[index])]; }
    }

    /**
     * Sprite scratch capacity and texture references only. The level's procedural star
     * pass has no authored mesh and is unsupported. Its order slot precedes the named
     * shell ordinal (or follows the mesh if that shell is absent).
     */
    public record Fx(List<Integer> textureSlots, int initialSpriteCount, int spriteCapacity,
                     OptionalInt starBeforeShell) {
        public Fx {
            textureSlots = List.copyOf(textureSlots);
        }
    }
}
