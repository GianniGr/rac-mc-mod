package com.github.giannigr.racmc.presentation.client.ryno;

import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef.Bank;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectMeshAsset;
import com.github.giannigr.racmc.games.rac1.asset.ryno.RynoArt;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal.Point;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoAim;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

/** Source texture/mesh roles with bounded Minecraft world-space billboards and collision. */
final class RynoEffects {
    private enum Style { TRAIL, STREAK, SPARK, PUFF, FLASH }
    private record Particle(Style style, Vec3 point, Vec3 drift, long birth, int life, float size, int rgba) {}

    private final RynoArt.Media media;
    private final List<Particle> particles = new ArrayList<>();
    private final EffectAssetRef flash;
    private EffectGpuCatalog gpu;
    private static long generation = Long.MIN_VALUE / 2;

    RynoEffects(RynoArt.Media media) {
        this.media = media;
        this.flash = ref(Bank.MOBY, RynoArt.FLASH_CLASS);
    }

    void clear() {
        particles.clear();
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }

    void prune(long tick) { particles.removeIf(p -> tick - p.birth() >= p.life()); }

    void trail(Vec3 tail, Vec3 direction, long tick, long seed) {
        var noise = RandomSource.create(seed ^ tick);
        add(Style.TRAIL, tail, direction.scale(-.016), tick, 9 + noise.nextInt(5), .08f,
                EffectMaterial.rgba(0x6f00afff));
    }

    void impact(RynoPayload edge, long tick) {
        var rng = RandomSource.create(edge.missile().getLeastSignificantBits());
        var point = edge.point().add(edge.normal().scale(.018));
        add(Style.FLASH, point, Vec3.ZERO, tick, 10, .7f, EffectMaterial.rgba(0x567f7fff));
        for (int i = 0; i < 10; i++) {
            var velocity = outward(rng, edge.normal()).scale(.10 + rng.nextDouble() * .07);
            add(Style.STREAK, point, velocity, tick, 20 + rng.nextInt(20), .048f, EffectMaterial.rgba(0x4f007fff));
        }
        for (int i = 0; i < 3; i++) {
            var velocity = outward(rng, edge.normal()).scale(.16);
            add(Style.SPARK, point, velocity, tick, 6, .13f, EffectMaterial.rgba(0x7f8888ff));
            add(Style.SPARK, point, velocity.scale(.5), tick, 4, .18f, EffectMaterial.rgba(0x7fffffff));
        }
        for (int i = 0; i < 9; i++) {
            var direction = outward(rng, edge.normal());
            add(Style.PUFF, point, direction.scale(.008 + rng.nextDouble() * .07), tick,
                    10 + rng.nextInt(6), .18f, EffectMaterial.rgba(0x60b5d5ff));
        }
    }

    private void add(Style style, Vec3 center, Vec3 drift, long tick, int life, float size, int color) {
        if (particles.size() < 768) particles.add(new Particle(style, center, drift, tick, life, size, color));
    }

    private static Vec3 outward(RandomSource rng, Vec3 normal) {
        var raw = new Vec3(rng.nextDouble() - .5, rng.nextDouble() * .8, rng.nextDouble() - .5).normalize();
        double into = raw.dot(normal);
        return into < 0 ? raw.subtract(normal.scale(2 * into)) : raw;
    }

    void render(RenderLevelStageEvent event, long tick, RynoPayload lock) {
        if (particles.isEmpty() && lock == null) return;
        var mc = Minecraft.getInstance();
        var camera = event.getCamera();
        Entity viewer = camera.getEntity();
        if (mc.level == null || viewer == null) return;
        if (gpu == null) {
            var textures = media.effects().entrySet().stream()
                    .map(entry -> new EffectGpuCatalog.CpuTexture(entry.getKey(), entry.getValue())).toList();
            gpu = new EffectGpuCatalog(++generation, textures,
                    List.of(new EffectMeshAsset(flash, media.flash().mesh(), List.of(media.flash().textures()))));
        }
        var origin = camera.getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var poses = new PoseStack();
        List<EffectRuntime.Draw> flashes = new ArrayList<>();
        for (var p : particles) {
            double age = tick - p.birth() + partial;
            if (age < 0 || age >= p.life() || origin.distanceToSqr(p.point()) > 64 * 64) continue;
            double fraction = age / p.life();
            Vec3 at = p.point().add(p.drift().scale(age));
            if (!RynoAim.visible(mc.level, viewer, p.point(), at)) continue;
            float size = (float) (p.size() * (1 + fraction * .8));
            int color = fade(p.rgba(), fraction);
            if (p.style() == Style.FLASH) {
                flashes.add(new EffectRuntime.Draw(0, flash, EffectRuntime.Geometry.MESH, point(at), size,
                        new Point(0, 0, 0), color, EffectMaterial.NORMAL_REPEAT));
                continue;
            }
            int tile = switch (p.style()) {
                case STREAK -> RynoArt.STREAK;
                case PUFF -> RynoArt.puffFrame(fraction);
                default -> RynoArt.TRAIL;
            };
            float stretch = p.style() == Style.STREAK ? 2.8f : 1;
            quad(poses, buffers, ref(Bank.PARTICLE, tile), at.subtract(origin), size, size * stretch,
                    color, camera.rotation());
        }
        if (!flashes.isEmpty()) EffectWorldRenderer.render(poses, buffers, gpu, flashes, point(origin), camera.rotation());
        if (lock != null && RynoAim.visible(mc.level, viewer, origin, lock.point())) {
            double distance = origin.distanceTo(lock.point());
            if (distance > 1) {
                float radius = (float) (.4 * Math.abs(.9 - distance * .65 / 150));
                quad(poses, buffers, ref(Bank.FX, RynoArt.MARKER), lock.point().subtract(origin), radius, radius,
                        EffectMaterial.rgba(0xff0fff0f), camera.rotation());
            }
        }
    }

    private void quad(PoseStack pose, MultiBufferSource.BufferSource buffers, EffectAssetRef sprite,
                      Vec3 relative, float width, float height, int color, Quaternionf camera) {
        var type = gpu.type(sprite, EffectMaterial.ADDITIVE);
        if (type == null) return;
        var out = buffers.getBuffer(type);
        pose.pushPose();
        try {
            pose.translate(relative.x, relative.y, relative.z);
            pose.mulPose(camera);
            for (int i = 0; i < 4; i++) {
                int u = i == 1 || i == 2 ? 1 : 0;
                int v = i < 2 ? 1 : 0;
                out.addVertex(pose.last(), (2 * u - 1) * width, (1 - 2 * v) * height, 0).setUv(u, v)
                        .setColor(color >>> 24, color >>> 16 & 255, color >>> 8 & 255, color & 255);
            }
        } finally {
            pose.popPose();
        }
        buffers.endBatch(type);
    }

    private EffectAssetRef ref(Bank bank, int index) { return new EffectAssetRef(media.discSha1(), 1, bank, index); }
    private static Point point(Vec3 at) { return new Point(at.x, at.y, at.z); }
    private static int fade(int rgba, double fraction) { return (rgba & ~255) | (int) ((rgba & 255) * (1 - fraction)); }
}
