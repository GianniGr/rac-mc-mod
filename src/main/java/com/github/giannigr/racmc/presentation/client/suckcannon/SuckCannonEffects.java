package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.suckcannon.SuckCannonMedia;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonNetwork.Frame;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/** Source texture roles on a bounded, additive Minecraft vortex and creature trail. */
final class SuckCannonEffects {
    static final int RINGS = 10, SIDES = 20;
    private static final EffectMaterial VORTEX = new EffectMaterial(EffectMaterial.Blend.ADDITIVE, true, false,
            true, EffectMaterial.Address.REPEAT);
    private static EffectGpuCatalog gpu;
    private static long generation = Long.MIN_VALUE / 2;

    private SuckCannonEffects() {}

    static void clear() {
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }

    private static EffectGpuCatalog textures(SuckCannonMedia media) {
        if (gpu == null) {
            var entries = new ArrayList<EffectGpuCatalog.CpuTexture>();
            entries.add(new EffectGpuCatalog.CpuTexture(vortex(media), media.vortex()));
            entries.add(new EffectGpuCatalog.CpuTexture(sprite(media, media.smoke()), media.smoke().texture()));
            if (media.trail().id() != media.smoke().id()) {
                entries.add(new EffectGpuCatalog.CpuTexture(sprite(media, media.trail()), media.trail().texture()));
            }
            gpu = new EffectGpuCatalog(++generation, entries, List.of());
        }
        return gpu;
    }

    private static EffectAssetRef vortex(SuckCannonMedia media) {
        return new EffectAssetRef(media.sha1(), SuckCannonMedia.LEVEL, EffectAssetRef.Bank.FX, SuckCannonMedia.VORTEX_FX);
    }

    private static EffectAssetRef sprite(SuckCannonMedia media, SuckCannonMedia.Sprite sheet) {
        return new EffectAssetRef(media.sha1(), SuckCannonMedia.LEVEL, EffectAssetRef.Bank.PARTICLE, sheet.id());
    }

    static Vec3 joined(Vec3 start, Vec3 end, Vec3 mouth, double along, BiPredicate<Vec3, Vec3> clear) {
        Vec3 accepted = start.lerp(end, along);
        double length = start.distanceTo(end);
        if (mouth == null || length < .15 || mouth.distanceToSqr(start) > 2.25) return accepted;
        double joinLength = Math.min(1.45, length);
        Vec3 join = start.lerp(end, joinLength / length);
        if (!clear.test(mouth, start) || !clear.test(mouth, join)) return accepted;
        double weight = Math.max(0, 1 - along * length / joinLength);
        return accepted.add(mouth.subtract(start).scale(weight * weight));
    }

    static void vortex(RenderLevelStageEvent event, SuckCannonMedia media, Player owner, Frame frame, Vec3 socket,
                       double age, double fade) {
        var camera = event.getCamera().getPosition();
        Vec3 axis = frame.end().subtract(frame.start());
        double length = axis.length();
        if (length < .15 || frame.start().distanceToSqr(camera) > 64 * 64) return;
        Vec3 forward = axis.scale(1 / length);
        Vec3 reference = Math.abs(forward.y) > .95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 side = forward.cross(reference).normalize(), up = side.cross(forward);
        double phase = (age + event.getPartialTick().getGameTimeDeltaPartialTick(false)) * 3;
        Vec3 mouth = socket;
        Vec3 blendEnd = frame.start().lerp(frame.end(), Math.min(1, 1.45 / length));
        if (mouth != null && (!SuckCannonView.clear(owner, mouth, frame.start())
                || !SuckCannonView.clear(owner, mouth, blendEnd))) mouth = null;
        var rings = new Vec3[RINGS][SIDES];
        var alpha = new int[RINGS];
        for (int ring = 0; ring < RINGS; ring++) {
            double t = ring / (double) (RINGS - 1);
            Vec3 center = joined(frame.start(), frame.end(), mouth, t, (a, b) -> true).subtract(camera);
            double radius = .10 + (.176 * length + .08 * Math.sin(phase * .10 + ring * .7)) * t;
            alpha[ring] = (int) (Math.min(96, Math.max(0, 28 + phase * 7 - ring * 9)) * (1 - t) * fade);
            for (int segment = 0; segment < SIDES; segment++) {
                double angle = 2 * Math.PI * segment / SIDES;
                rings[ring][segment] = center.add(side.scale(radius * Math.cos(angle))).add(up.scale(radius * Math.sin(angle)));
            }
        }
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var type = textures(media).type(vortex(media), VORTEX);
        var out = buffers.getBuffer(type);
        for (int ring = 1; ring < RINGS; ring++) {
            float u = (float) (phase * .001 + ring * .3);
            for (int segment = 0; segment < SIDES; segment++) {
                int next = (segment + 1) % SIDES;
                float v = (float) (phase * .006 + segment / (double) SIDES);
                Vec3 a = rings[ring][segment], b = rings[ring][next];
                Vec3 c = rings[ring - 1][next], d = rings[ring - 1][segment];
                if (b.subtract(a).cross(c.subtract(a)).dot(a) > 0) continue;
                vertex(out, a, u, v, alpha[ring]);
                vertex(out, b, u, v + .05f, alpha[ring]);
                vertex(out, c, u - .3f, v + .05f, alpha[ring - 1]);
                vertex(out, d, u - .3f, v, alpha[ring - 1]);
            }
        }
        buffers.endBatch(type);
        if (phase < 9 || fade < .08) return;
        var smoke = gpu.type(sprite(media, media.smoke()), EffectMaterial.ADDITIVE);
        var cards = buffers.getBuffer(smoke);
        for (int i = 0; i < 9; i++) {
            double t = (i / 9.0 - phase * .027 + 100_000) % 1;
            int ring = (int) (t * (RINGS - 1));
            int segment = Math.floorMod((int) (i * 3 + phase * .45), SIDES);
            card(event, cards, rings[ring][segment], .12 + .25 * t, (int) (100 * fade * (1 - t)));
        }
        buffers.endBatch(smoke);
    }

    static void flash(RenderLevelStageEvent event, SuckCannonMedia media, Vec3 point, long age,
                      boolean impact, boolean gold) {
        var relative = point.subtract(event.getCamera().getPosition());
        if (relative.lengthSqr() > 64 * 64 || age >= (impact ? 7 : 3)) return;
        var type = textures(media).type(sprite(media, media.trail()), EffectMaterial.ADDITIVE);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        double size = impact ? .15 + age * (gold ? .475 : .14) : .095 + age * .035;
        card(event, buffers.getBuffer(type), relative, size,
                (int) ((impact ? 150 : 100) * (1 - age / (impact ? 7.0 : 3.0))));
        buffers.endBatch(type);
    }

    static void trails(RenderLevelStageEvent event, SuckCannonMedia media, List<SuckCannonClient.Trail> trails) {
        if (trails.isEmpty()) return;
        var type = textures(media).type(sprite(media, media.trail()), EffectMaterial.ADDITIVE);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var out = buffers.getBuffer(type);
        for (var trail : trails) {
            var center = trail.point().subtract(event.getCamera().getPosition());
            for (int i = 1; i <= 3; i++) {
                double distance = Math.min(trail.age(), i * .38);
                card(event, out, center.subtract(trail.velocity().scale(distance)), .08 + .036 * i, 130 - 30 * i);
            }
        }
        buffers.endBatch(type);
    }

    private static void card(RenderLevelStageEvent event, VertexConsumer out, Vec3 center, double radius, int alpha) {
        Vec3 x = SuckCannonClient.vec(event.getCamera().rotation().transform(new Vector3f((float) radius, 0, 0)));
        Vec3 y = SuckCannonClient.vec(event.getCamera().rotation().transform(new Vector3f(0, (float) radius, 0)));
        vertex(out, center.subtract(x).add(y), 0, 0, alpha);
        vertex(out, center.add(x).add(y), 1, 0, alpha);
        vertex(out, center.add(x).subtract(y), 1, 1, alpha);
        vertex(out, center.subtract(x).subtract(y), 0, 1, alpha);
    }

    private static void vertex(VertexConsumer out, Vec3 point, float u, float v, int alpha) {
        out.addVertex((float) point.x, (float) point.y, (float) point.z).setUv(u, v).setColor(128, 128, 128, alpha);
    }
}
