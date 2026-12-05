package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Water;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterLayer;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.WaterMotion;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Part;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4dc;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11C;

/** Authored water surfaces and layers, with one reused streaming buffer for their motion. */
final class NovalisLevelWaterRender implements AutoCloseable {
    private static final double SOURCE_DRAW_DISTANCE = 400;
    private final List<Surface> surfaces;
    private final int stagingBytes;
    private final List<Draw> draws = new ArrayList<>();
    private final double[] wobbleS = new double[8];
    private final double[] wobbleT = new double[8];
    private ByteBufferBuilder staging;
    private VertexBuffer buffer;

    record Point(float x, float y0, float y1, float z, float u, float v, int wobble) {}
    record Layer(WaterLayer source, Material material) {}
    record Surface(Part part, List<Point> points, List<Layer> layers, WaterMotion motion,
                   float zBlend, float wobbleAmplitude, int phaseStep, int argb) {}

    NovalisLevelWaterRender(List<Surface> surfaces) {
        this.surfaces = surfaces;
        stagingBytes = surfaces.stream().mapToInt(s ->
                s.points().size() * s.layers().size() * NovalisLevelScene.VERTEX_BYTES).sum();
    }

    static List<Surface> prepare(List<Water> incoming, Matrix4dc sourceToWorld, Vec3 origin, double blocksPerUnit) {
        if (incoming.size() > 38) { // 17 strips and at most 21 ripple patches.
            throw new IllegalArgumentException("Too many imported water surfaces.");
        }
        var surfaces = new ArrayList<Surface>(incoming.size());
        var point = new Vector3d();
        for (Water water : incoming) {
            if (water.vertices().size() < 3 || water.vertices().size() > 128
                    || water.layers().isEmpty() || water.layers().size() > 2) {
                throw new IllegalArgumentException("Invalid Novalis water strip size.");
            }
            var points = new ArrayList<Point>(water.vertices().size());
            for (var v : water.vertices()) {
                sourceToWorld.transformPosition(point.set(v.x(), v.y(), v.z0()));
                float x = (float) (point.x - origin.x);
                float y0 = (float) (point.y - origin.y);
                float z = (float) (point.z - origin.z);
                sourceToWorld.transformPosition(point.set(v.x(), v.y(), v.z1()));
                points.add(new Point(x, y0, (float) (point.y - origin.y), z, v.u(), v.v(),
                        NovalisLevelWaterMotion.wobbleGroup(v.x(), v.y())));
            }
            var layers = water.layers().stream().map(layer ->
                    new Layer(layer, new Material(layer.texture(), false, false, 0, Alpha.BLEND, false))).toList();
            var part = new Part(-1, NovalisLevelScene.worldBounds(water.bounds(), sourceToWorld),
                    Rac1LevelVisibility.ALWAYS_VISIBLE, SOURCE_DRAW_DISTANCE * blocksPerUnit);
            surfaces.add(new Surface(part, List.copyOf(points), layers, water.motion(),
                    water.zBlend(), water.wobbleAmplitude(), water.phaseStep(), water.argb()));
        }
        return List.copyOf(surfaces);
    }

    void draw(NovalisLevelView view, Vec3 relativeEye, double sourceFrame, @Nullable RenderTarget blockTranslucency,
              @Nullable RenderTarget particles, BiConsumer<Material, Float> apply) {
        draws.clear();
        BufferBuilder vertices = null;
        int first = 0;
        for (Surface surface : surfaces) {
            if (!view.sees(surface.part())) {
                continue;
            }
            if (vertices == null) {
                if (staging == null) {
                    staging = new ByteBufferBuilder(stagingBytes);
                    buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                }
                // Upload once; the ranges below retain each original triangle strip's order.
                vertices = new BufferBuilder(staging, VertexFormat.Mode.TRIANGLES,
                        DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            }
            boolean ripple = surface.motion() == WaterMotion.FLAT_RIPPLE;
            double weight = switch (surface.motion()) {
                case STATIC, FLAT_RIPPLE -> surface.zBlend();
                case RAPIDS_BOB -> NovalisLevelWaterMotion.bobWeight(sourceFrame);
                case DARK_POOL_BOB -> sourceFrame < 1 ? surface.zBlend()
                        : NovalisLevelWaterMotion.bobWeight(sourceFrame - 1);
            };
            for (int group = 0; group < wobbleS.length; group++) {
                double angle = ripple ? Math.PI / 2 + sourceFrame * .02
                        : NovalisLevelWaterMotion.wobbleAngle(group, surface.phaseStep(), sourceFrame);
                wobbleS[group] = surface.wobbleAmplitude() * Math.sin(angle);
                wobbleT[group] = surface.wobbleAmplitude() * Math.cos(angle);
            }
            int sign = 1;
            for (Layer layer : surface.layers()) {
                var source = layer.source();
                double s = NovalisLevelWaterMotion.scroll(source.speed(), source.directionS(), sourceFrame);
                double t = NovalisLevelWaterMotion.scroll(source.speed(), source.directionT(), sourceFrame);
                for (Point v : surface.points()) {
                    float y = (float) NovalisLevelWaterMotion.height(v.y0(), v.y1(), weight);
                    float u = (float) (v.u() + s + sign * wobbleS[v.wobble()]);
                    float texV = (float) (v.v() + t + sign * wobbleT[v.wobble()]);
                    if (ripple && sign < 0) {
                        // Reflecting about a flat surface leaves the horizontal components
                        // unchanged. The Novalis basis maps original XY to world X,-Z.
                        double dx = relativeEye.x - v.x(), dy = relativeEye.y - y, dz = relativeEye.z - v.z();
                        double scale = .45 / Math.max(1e-8, Math.sqrt(dx * dx + dy * dy + dz * dz));
                        u = (float) (.5 + dx * scale);
                        texV = (float) (.5 - dz * scale);
                    }
                    vertices.addVertex(v.x(), y, v.z()).setUv(u, texV)
                            .setColor(surface.argb()).setNormal(0, 1, 0);
                }
                int count = surface.points().size();
                draws.add(new Draw(layer, first, count));
                first += count;
                sign = -1;
            }
        }
        if (vertices != null) {
            buffer.bind();
            buffer.upload(vertices.buildOrThrow());
            withNativeFluidDepth(blockTranslucency, particles, () -> {
                for (Draw draw : draws) {
                    apply.accept(draw.layer().material(), draw.layer().source().fix() / 128f);
                    GL11C.glDrawArrays(GL11C.GL_TRIANGLE_STRIP, draw.first(), draw.count());
                }
            });
        }
    }

    /**
     * Fabulous's particles depth omits native translucent blocks. Use their target for the water
     * overlay so a nearer native fluid rejects the rear strip just as it does in ordinary graphics.
     * The caller keeps depth writes off and the two targets share the current viewport.
     */
    static void withNativeFluidDepth(@Nullable RenderTarget blockTranslucency,
                                     @Nullable RenderTarget particles, Runnable draw) {
        if (blockTranslucency == null || particles == null) {
            draw.run();
            return;
        }
        try {
            blockTranslucency.bindWrite(false);
            draw.run();
        } finally {
            particles.bindWrite(false);
        }
    }

    @Override public void close() {
        if (buffer != null) {
            buffer.close();
            buffer = null;
        }
        if (staging != null) {
            staging.close();
            staging = null;
        }
        draws.clear();
    }

    private record Draw(Layer layer, int first, int count) {}
}
