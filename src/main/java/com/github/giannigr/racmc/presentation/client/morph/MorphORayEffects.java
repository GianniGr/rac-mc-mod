package com.github.giannigr.racmc.presentation.client.morph;

import com.github.giannigr.racmc.games.rac1.asset.morph.MorphORayMedia;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.LinkedHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import static com.github.giannigr.racmc.games.rac1.asset.morph.MorphORayMedia.*;

/** Source tube, opposing helix strands, pulses, spark and conversion flash. */
final class MorphORayEffects {
    private static final int RING_SIDES = 12;
    private static final Vec3 UP = new Vec3(0, 1, 0), X = new Vec3(1, 0, 0);
    // Keep distinct from global world FX and Tesla's texture handles.
    private static long generation = Long.MIN_VALUE / 2;
    private static EffectGpuCatalog gpu;

    private MorphORayEffects() {}

    static void clear() {
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }

    static void beam(RenderLevelStageEvent event, MorphORayMedia media, Vec3[] points, float ticks,
                      int charge, boolean nearHand, boolean gold) {
        Vec3 camera = event.getCamera().getPosition();
        Vec3[] centers = new Vec3[points.length];
        for (int i = 0; i < points.length; i++) centers[i] = points[i].subtract(camera);
        Vec3 axis = centers[centers.length - 1].subtract(centers[0]).normalize();
        Vec3 side = axis.cross(Math.abs(axis.y) >= .9 ? X : UP).normalize();
        Vec3 rise = side.cross(axis);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var tube = type(media, TUBE);
        var core = type(media, CORE);
        var glow = type(media, GLOW);
        var pulse = type(media, PULSE);
        var muzzle = type(media, MUZZLE);
        var spark = type(media, SPARK);
        var movingSpark = type(media, TRAVEL_SPARK);
        tube(buffers.getBuffer(tube), centers, side, rise, ticks, gold);
        buffers.endBatch(tube);

        for (int strand = 0; strand < 2; strand++) {
            int sign = strand == 0 ? 1 : -1;
            Vec3[] helix = new Vec3[centers.length];
            for (int i = 0; i < helix.length; i++) {
                double f = i / (double) (helix.length - 1);
                double width = .36 * f * Math.sin(Math.PI * f);
                double phase = ticks * .602 + i * .39968;
                helix[i] = centers[i].add(side.scale(Math.sin(phase) * width))
                        .add(rise.scale(sign * Math.cos(phase) * width));
            }
            ribbon(buffers.getBuffer(core), helix, .021, 0xb4fff2ff, ticks);
            ribbon(buffers.getBuffer(glow), helix, .11, strand == 0 ? 0x784c43ff : 0x78ff434c, ticks);
        }
        buffers.endBatch(core);
        buffers.endBatch(glow);

        double length = centers[centers.length - 1].distanceTo(centers[0]);
        for (int earlier = 0; earlier < 2; earlier++) {
            float age = ticks % 15 + earlier * 15;
            double distance = age * .4;
            if (age > 20 || distance > length) continue;
            float fade = 1 - age / 20;
            var at = sample(centers, distance / length);
            billboard(event, buffers.getBuffer(pulse), at, .055 + .31 * distance / 8,
                    gold ? color((int) (125 * fade), 0, 254, 0) : color((int) (125 * fade), 255, 91, 255));
            var sparkAt = sample(centers, Math.max(0, distance - .38) / length);
            billboard(event, buffers.getBuffer(movingSpark), sparkAt.add(rise.scale(.10)), .058, 0xcaff88ee);
        }
        buffers.endBatch(pulse);
        buffers.endBatch(movingSpark);
        double shimmer = .027 + .018 * (1 + Math.cos(ticks * .62));
        billboard(event, buffers.getBuffer(spark), centers[centers.length - 1], shimmer, 0x86ff9be5);
        buffers.endBatch(spark);
        billboard(event, buffers.getBuffer(muzzle), centers[0], nearHand ? .055 : .13, 0xcaffec67);
        billboard(event, buffers.getBuffer(muzzle), centers[0], nearHand ? .020 : .04, 0xf0ffffff);
        if (charge > 0) {
            billboard(event, buffers.getBuffer(muzzle), centers[centers.length - 1],
                    .055 + charge * .0014, 0xbfff7bfc);
        }
        buffers.endBatch(muzzle);
    }

    static void flash(RenderLevelStageEvent event, MorphORayMedia media, Vec3 position, float ticks, boolean burst) {
        var type = type(media, FLASH);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        float progress = Math.clamp(ticks / (burst ? 10 : 5), 0, 1);
        int alpha = (int) ((burst ? 96 : 235) * (1 - progress));
        billboard(event, buffers.getBuffer(type), position.subtract(event.getCamera().getPosition()),
                burst ? .25 + progress * 3.75 : .25 + ticks * .09,
                burst ? color(alpha, 120, 254, 0) : color(alpha, 255, 255, 255));
        buffers.endBatch(type);
    }

    private static RenderType type(MorphORayMedia media, int role) {
        if (gpu == null) {
            var textures = new LinkedHashMap<EffectAssetRef, EffectGpuCatalog.CpuTexture>();
            for (var entry : media.effects()) {
                textures.putIfAbsent(entry.ref(), new EffectGpuCatalog.CpuTexture(entry.ref(), entry.image()));
            }
            gpu = new EffectGpuCatalog(++generation, List.copyOf(textures.values()), List.of());
        }
        return gpu.type(media.effects().get(role).ref(), EffectMaterial.ADDITIVE);
    }

    private static void tube(VertexConsumer out, Vec3[] centers, Vec3 side, Vec3 up, float ticks, boolean gold) {
        for (int i = 1; i < centers.length; i++) {
            double t = i / (double) (centers.length - 1);
            double prev = (i - 1) / (double) (centers.length - 1);
            int alpha = gold ? 108 : 72; // original alpha 0x60 vs 0x40
            int inner = tubeColor((int) (alpha * (1 - prev)), gold);
            int outer = tubeColor((int) (alpha * (1 - t)), gold);
            for (int k = 0; k < RING_SIDES; k++) {
                float v0 = k / (float) RING_SIDES, v1 = (k + 1) / (float) RING_SIDES;
                Vec3 a = ring(side, up, v0), b = ring(side, up, v1);
                double narrow = .035 + .38 * prev, wide = .035 + .38 * t;
                Vec3 p = centers[i - 1].add(a.scale(narrow)), q = centers[i].add(a.scale(wide));
                Vec3 r = centers[i].add(b.scale(wide)), s = centers[i - 1].add(b.scale(narrow));
                for (int layer = -1; layer <= 1; layer += 2) {
                    float u0 = wrapped((float) prev + ticks * .035f * layer);
                    float u1 = Math.min(1, u0 + (float) (t - prev));
                    vertex(out, p, u0, v0, inner);
                    vertex(out, q, u1, v0, outer);
                    vertex(out, r, u1, v1, outer);
                    vertex(out, s, u0, v1, inner);
                }
            }
        }
    }

    private static int tubeColor(int alpha, boolean gold) {
        // The beam strands remain red/blue. Retail changes the tube and pulse RGB to 0x007f00.
        return gold ? color(alpha, 0, 254, 0) : color(alpha, 255, 61, 255);
    }

    private static Vec3 ring(Vec3 side, Vec3 up, float turn) {
        double angle = turn * 2 * Math.PI;
        return side.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
    }

    private static void ribbon(VertexConsumer out, Vec3[] points, double width, int color, float ticks) {
        for (int i = 1; i < points.length; i++) {
            Vec3 a = points[i - 1], b = points[i];
            Vec3 side = b.subtract(a).cross(a.add(b)).normalize().scale(width);
            float u = wrapped(i * .133f - ticks * .18f);
            quad(out, a.subtract(side), b.subtract(side), b.add(side), a.add(side), u, Math.min(1, u + .24f), color);
        }
    }

    private static Vec3 sample(Vec3[] points, double fraction) {
        double index = Math.clamp(fraction, 0, 1) * (points.length - 1);
        int next = Math.min((int) index + 1, points.length - 1);
        return points[(int) index].lerp(points[next], index % 1);
    }

    private static void billboard(RenderLevelStageEvent event, VertexConsumer out, Vec3 point, double size, int tint) {
        var rotation = event.getCamera().rotation();
        var right = MorphORayView.vec(rotation.transform(new org.joml.Vector3f((float) size, 0, 0)));
        var up = MorphORayView.vec(rotation.transform(new org.joml.Vector3f(0, (float) size, 0)));
        quad(out, point.subtract(right).add(up), point.add(right).add(up), point.add(right).subtract(up),
                point.subtract(right).subtract(up), 0, 1, tint);
    }

    private static void quad(VertexConsumer out, Vec3 a, Vec3 b, Vec3 c, Vec3 d, float u0, float u1, int color) {
        vertex(out, a, u0, 0, color);
        vertex(out, b, u1, 0, color);
        vertex(out, c, u1, 1, color);
        vertex(out, d, u0, 1, color);
    }

    private static void vertex(VertexConsumer out, Vec3 p, float u, float v, int color) {
        out.addVertex((float) p.x, (float) p.y, (float) p.z).setUv(u, v).setColor(color);
    }

    private static float wrapped(float value) {
        return value - (float) Math.floor(value);
    }

    private static int color(int alpha, int red, int green, int blue) {
        return alpha << 24 | red << 16 | green << 8 | blue;
    }
}
