package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** CPU-only sky commands, in the source's shell, cluster and face order. */
record Rac1SkyPlan(int backdropRgb, boolean clearEveryFrame, List<Pass> passes, byte[] vertices,
                   Map<Integer, Texture> textures) {
    static final int VERTEX_BYTES = 24;
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_PASSES = 2048;

    sealed interface Pass permits Run, Stars {}

    /** One consecutive triangle run; a negative slot is the untextured Gouraud pass. */
    record Run(int shell, int period, int textureSlot, int first, int count) implements Pass {
        boolean gouraud() { return textureSlot < 0; }

        double angle(long counter) {
            return period == 0 ? 0 : Math.TAU * Math.floorMod(counter, period) / period - Math.PI;
        }
    }

    /** P227: insert the ordered additive sprite commands here, even if the named shell has no runs. */
    record Stars(Rac1LevelSky.Fx fx) implements Pass {}

    record Texture(int width, int height, byte[] rgba, int maxAlpha) {}

    boolean complete() {
        return passes.stream().noneMatch(Stars.class::isInstance);
    }

    boolean backdrop(boolean firstFrame) {
        return clearEveryFrame || firstFrame;
    }

    static Matrix4f viewProjection(Matrix4fc view, Matrix4fc projection, double angle) {
        // The raw source directions were packed as (x,z,-y). Source +Z rotation becomes +Y.
        return new Matrix4f(projection).mul(new Matrix4f(view).setTranslation(0, 0, 0).rotateY((float) angle));
    }

    static @Nullable Rac1SkyPlan prepare(Rac1ArtLevel level, Rac1LevelSky sky) {
        var fx = sky.fx();
        int starsBefore = fx.starBeforeShell().orElse(-1);
        boolean needsStars = level == Rac1ArtLevel.ARIDIA || level == Rac1ArtLevel.RILGAR_RACE_COURSE;
        if ((needsStars || fx.spriteCapacity() > 0) && starsBefore < 0) return null;

        var passes = new ArrayList<Pass>();
        var textures = new HashMap<Integer, Texture>();
        var geometry = new ByteArrayOutputStream();
        var vertex = ByteBuffer.allocate(VERTEX_BYTES).order(ByteOrder.nativeOrder());
        int textureBytes = 0;
        for (int ordinal = 0; ordinal < sky.shells().size(); ordinal++) {
            if (ordinal == starsBefore) passes.add(new Stars(fx));
            var shell = sky.shells().get(ordinal);
            int currentSlot = Integer.MIN_VALUE;
            int first = geometry.size() / VERTEX_BYTES;
            for (var cluster : shell.clusters()) {
                for (var face : cluster.faces()) {
                    if (Thread.currentThread().isInterrupted() || geometry.size() >= MAX_BYTES - 3 * VERTEX_BYTES
                            || passes.size() >= MAX_PASSES) return null;
                    int slot = shell.gouraud() ? -1 : face.textureSlot();
                    int next = geometry.size() / VERTEX_BYTES;
                    if (currentSlot != slot && next != first) {
                        passes.add(new Run(ordinal, shell.rotationPeriodTicks(), currentSlot, first, next - first));
                        first = next;
                    }
                    currentSlot = slot;
                    var texture = textures.get(slot);
                    if (!shell.gouraud() && texture == null) {
                        var decoded = sky.textures().get(slot);
                        int size = decoded.width() * decoded.height() * 4;
                        if (size > MAX_BYTES - textureBytes) return null;
                        texture = texture(decoded, size);
                        textures.put(slot, texture);
                        textureBytes += size;
                    }
                    int maxTexAlpha = texture == null ? 128 : texture.maxAlpha();
                    if (!pack(cluster, face.a(), maxTexAlpha, vertex, geometry)
                            || !pack(cluster, face.b(), maxTexAlpha, vertex, geometry)
                            || !pack(cluster, face.c(), maxTexAlpha, vertex, geometry)) return null;
                }
            }
            int end = geometry.size() / VERTEX_BYTES;
            if (end != first) passes.add(new Run(ordinal, shell.rotationPeriodTicks(), currentSlot, first, end - first));
        }
        if (starsBefore >= sky.shells().size()) passes.add(new Stars(fx));
        if (geometry.size() == 0) return null;
        return new Rac1SkyPlan(sky.backdropRgb(), sky.clearEveryFrame(), List.copyOf(passes),
                geometry.toByteArray(), Map.copyOf(textures));
    }

    private static Texture texture(Rac1LevelSky.Texture source, int bytes) {
        byte[] rgba = new byte[bytes];
        source.rgba().get(rgba);
        int maxAlpha = 0;
        for (int i = 3; i < rgba.length; i += 4) maxAlpha = Math.max(maxAlpha, Byte.toUnsignedInt(rgba[i]));
        return new Texture(source.width(), source.height(), rgba, maxAlpha);
    }

    private static boolean pack(Rac1LevelSky.Cluster cluster, int index, int maxTexAlpha, ByteBuffer out,
                                ByteArrayOutputStream geometry) {
        var v = cluster.vertices().get(index);
        out.clear().putFloat(v.x()).putFloat(v.z()).putFloat(-v.y());
        if (cluster.attributes() instanceof Rac1LevelSky.GouraudColors colors) {
            var c = colors.rgba().get(index);
            if (c.a() > 128) return false;
            out.putFloat(0).putFloat(0).put((byte) c.r()).put((byte) c.g()).put((byte) c.b()).put((byte) c.a());
        } else {
            var st = ((Rac1LevelSky.TextureCoordinates) cluster.attributes()).st().get(index);
            int alpha = v.gsAlpha();
            // Fixed-point GL blending cannot extrapolate when the GS source weight exceeds one.
            if ((maxTexAlpha * alpha >> 7) > 128) return false;
            out.putFloat(st.s()).putFloat(st.t()).put((byte) 128).put((byte) 128).put((byte) 128).put((byte) alpha);
        }
        geometry.writeBytes(out.array());
        return true;
    }
}
