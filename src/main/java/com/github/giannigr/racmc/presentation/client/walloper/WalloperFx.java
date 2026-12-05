package com.github.giannigr.racmc.presentation.client.walloper;

import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.walloper.WalloperArt;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal.Point;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/** Source texture roles and phased glow, posed on the fist in the same pass as the glove. */
final class WalloperFx {
    private static EffectGpuCatalog gpu;
    // Keep ownership distinct from world FX (nonnegative) and Tesla (Long.MIN_VALUE upward).
    private static long generation = -0x0083_0000_0000_0000L;
    private static final int BURST_TICKS = 10;

    private record Burst(Vec3 point, long tick) {}
    private static final ArrayList<Burst> BURSTS = new ArrayList<>();

    private WalloperFx() {}

    static void clear() {
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }

    static void burst(Vec3 point, long tick) {
        if (BURSTS.size() < 32) BURSTS.add(new Burst(point, tick));
    }

    static void clearBursts() { BURSTS.clear(); }

    static void tick(long tick) { BURSTS.removeIf(burst -> tick - burst.tick() >= BURST_TICKS); }

    private static EffectGpuCatalog catalog(WalloperArt.Media media) {
        if (gpu == null) {
            gpu = new EffectGpuCatalog(++generation, List.of(
                    new EffectGpuCatalog.CpuTexture(ref(media, WalloperArt.ARC_CORE), media.core()),
                    new EffectGpuCatalog.CpuTexture(ref(media, WalloperArt.ARC_GLOW), media.glow()),
                    new EffectGpuCatalog.CpuTexture(ref(media, WalloperArt.FIST_GLOW), media.fist()),
                    new EffectGpuCatalog.CpuTexture(media.sparkleRef(), media.sparkle())), List.of());
        }
        return gpu;
    }

    static void drawBursts(RenderLevelStageEvent event, long time) {
        if (BURSTS.isEmpty()) return;
        var media = WalloperMedia.get();
        if (media == null) return;
        var camera = event.getCamera();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var draws = new ArrayList<EffectRuntime.Draw>();
        for (var burst : BURSTS) {
            float age = time - burst.tick() + partial;
            if (age < 0 || age >= BURST_TICKS || burst.point().distanceToSqr(camera.getPosition()) > 64 * 64) continue;
            int alpha = (int) (208 * (1 - age / BURST_TICKS));
            for (int i = 0; i < 4; i++) {
                double angle = i * 2.4 + (burst.tick() & 31);
                double outward = .08 + age * (.09 + .02 * i);
                var location = burst.point().add(Math.cos(angle) * outward, age * (.10 + .017 * i), Math.sin(angle) * outward);
                var rotation = new Point(0, 0, (i % 2 == 0 ? 1 : -1) * age * .28);
                float size = (.14f + i * .025f) * (1 - age / 20);
                draws.add(new EffectRuntime.Draw(0, media.sparkleRef(), EffectRuntime.Geometry.BILLBOARD, point(location),
                        size, rotation, 0xfefe40_00 | alpha, EffectMaterial.ADDITIVE, 0, 64));
                draws.add(new EffectRuntime.Draw(0, media.sparkleRef(), EffectRuntime.Geometry.BILLBOARD, point(location),
                        size * .7f, new Point(0, 0, -rotation.z()), 0xffffff_00 | alpha, EffectMaterial.ADDITIVE, 0, 64));
            }
        }
        EffectWorldRenderer.render(event.getPoseStack(), Minecraft.getInstance().renderBuffers().bufferSource(),
                catalog(media), draws, point(camera.getPosition()), camera.rotation());
    }

    private static Point point(Vec3 value) { return new Point(value.x, value.y, value.z); }

    static void draw(WalloperArt.Media media, PoseStack poses, MultiBufferSource buffers,
                     Vector3f fist, float age, boolean first) {
        float intensity = Math.min((age - 1.4f) / 2, (12 - age) / 5);
        if (!(intensity > 0) || !(buffers instanceof MultiBufferSource.BufferSource batch)) return;
        intensity = Math.min(1, intensity);
        var catalog = catalog(media);
        var coreType = catalog.type(ref(media, WalloperArt.ARC_CORE), EffectMaterial.ADDITIVE);
        var glowType = catalog.type(ref(media, WalloperArt.ARC_GLOW), EffectMaterial.ADDITIVE);
        var lightType = catalog.type(ref(media, WalloperArt.FIST_GLOW), EffectMaterial.ADDITIVE);
        var point = poses.last().pose().transformPosition(new Vector3f(fist));
        var right = new Vector3f(1, 0, 0);
        var up = new Vector3f(0, 1, 0);
        if (!first) {
            var rotation = Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
            right.rotate(rotation);
            up.rotate(rotation);
        }
        float scale = first ? .50f : .65f;
        int step = (int) (age * 1.5f);
        for (int pass = 0; pass < 2; pass++) {
            boolean outer = pass == 1;
            var type = outer ? glowType : coreType;
            var out = buffers.getBuffer(type);
            int color = (outer ? 0x0020207f : 0x00ffffff) | (int) (intensity * (outer ? 48 : 100)) << 24;
            for (int arc = 0; arc < 10; arc++) {
                var previous = new Vector3f(point);
                double angle = arc * 2.4 + step * 1.7;
                for (int segment = 0; segment < 4; segment++) {
                    angle += segment % 2 == 0 ? .50 : -.37;
                    float cosine = (float) Math.cos(angle);
                    float sine = (float) Math.sin(angle);
                    var direction = new Vector3f(right).mul(cosine).fma(sine, up);
                    var next = new Vector3f(previous).fma(.125f * scale, direction);
                    var normal = new Vector3f(right).mul(-sine).fma(cosine, up).mul((outer ? .11f : .022f) * scale);
                    quad(out, new Vector3f(previous).sub(normal), new Vector3f(next).sub(normal),
                            new Vector3f(next).add(normal), new Vector3f(previous).add(normal), color);
                    previous = next;
                }
            }
            batch.endBatch(type);
        }
        float radius = .28f * scale;
        if (point.lengthSquared() > .01f) point.fma(-.09f, new Vector3f(point).normalize());
        var out = buffers.getBuffer(lightType);
        int color = 0x0040407f | (int) (intensity * (step % 4 == 0 ? 127 : 48)) << 24;
        quad(out, new Vector3f(point).fma(-radius, right).fma(-radius, up),
                new Vector3f(point).fma(radius, right).fma(-radius, up),
                new Vector3f(point).fma(radius, right).fma(radius, up),
                new Vector3f(point).fma(-radius, right).fma(radius, up), color);
        batch.endBatch(lightType);
    }

    private static void quad(VertexConsumer out, Vector3f a, Vector3f b, Vector3f c, Vector3f d, int color) {
        vertex(out, a, 0, 1, color);
        vertex(out, b, 1, 1, color);
        vertex(out, c, 1, 0, color);
        vertex(out, d, 0, 0, color);
    }

    private static void vertex(VertexConsumer out, Vector3f point, float u, float v, int color) {
        out.addVertex(point.x, point.y, point.z).setUv(u, v).setColor(color);
    }

    private static EffectAssetRef ref(WalloperArt.Media media, int slot) {
        return new EffectAssetRef(media.imageSha1(), 1, EffectAssetRef.Bank.FX, slot);
    }
}
