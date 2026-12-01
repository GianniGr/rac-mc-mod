package com.github.giannigr.racmc.client.pyrocitor;

import com.github.giannigr.racmc.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.effect.EffectMaterial;
import com.github.giannigr.racmc.item.weapon.pyrocitor.PyrocitorSignal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Source texture cards along the jet, rendered in the ordinary depth-tested world pass. */
final class PyrocitorJetDrawing {
    private static final int MAX_JETS = 12;
    private static EffectGpuCatalog gpu;
    private static PyrocitorMedia gpuArt;

    private PyrocitorJetDrawing() {}

    static void clear() {
        if (gpu != null) gpu.close();
        gpu = null;
        gpuArt = null;
    }

    static void render(RenderLevelStageEvent event, PyrocitorMedia media,
                       Iterable<PyrocitorSignal> samples, long tick) {
        var mc = Minecraft.getInstance();
        var camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        double now = tick + (double) event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var latest = new HashMap<UUID, PyrocitorSignal>();
        for (var sample : samples) {
            if (now - sample.tick() >= PyrocitorJet.LIFE || eye.distanceToSqr(sample.from()) > 48 * 48) continue;
            latest.merge(sample.owner(), sample, (old, next) -> old.revision() > next.revision() ? old : next);
        }
        if (latest.isEmpty()) return;
        var jets = latest.values().stream().sorted(Comparator.comparingDouble(
                        (PyrocitorSignal sample) -> eye.distanceToSqr(sample.from())).thenComparingLong(PyrocitorSignal::revision))
                .limit(MAX_JETS).toList().reversed();
        ensureGpu(media);
        var buffers = mc.renderBuffers().bufferSource();
        for (var sample : jets) {
            Player owner = mc.level.getPlayerByUUID(sample.owner());
            // New/occluded/out-of-view actors still use the server span. A held socket only
            // corrects the fresh nozzle segment, never the older tail while a player turns.
            double age = Math.max(0, now - sample.tick());
            var socket = age < 3 && owner != null
                    ? PyrocitorView.socket(mc, event, owner, sample.from(), sample.end(), media) : null;
            Player context = owner == null ? mc.player : owner;
            var span = PyrocitorJet.fit(sample.from(), sample.end(), socket,
                    (from, to) -> collision(context, from, to));
            if (span == null) continue;
            drawJet(buffers, media, context, eye, span, now, age, sample.owner().getLeastSignificantBits());
        }
    }

    private static void drawJet(MultiBufferSource.BufferSource buffers, PyrocitorMedia media, Player owner,
                                Vec3 eye, PyrocitorJet.Span span, double now, double age, long seed) {
        for (var cell : span.cells(now, age, seed).reversed()) {
            Vec3 from = span.at(cell.begin());
            Vec3 to = span.at(cell.end());
            if (collision(owner, from, to) != null) continue;
            Vec3 towardEye = eye.subtract(from.lerp(to, .5));
            Vec3 side = span.axis().cross(towardEye).normalize();
            if (side.lengthSqr() < 1e-8) {
                Vec3 reference = Math.abs(span.axis().y) > .9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
                side = span.axis().cross(reference).normalize();
            }
            float startWidth = span.width(cell.begin()), endWidth = span.width(cell.end());
            var texture = gpu.type(ref(media, media.flame().get(cell.frame())), EffectMaterial.NORMAL);
            int green = 141 + cell.frame() * 9;
            card(buffers, texture, owner, eye, from, to, side.scale(startWidth), side.scale(endWidth),
                    green, 96, Math.round(186 * cell.fade()));
            // A second source pass adds volume when seen along the bore; no transverse extension
            // can pass the accepted endpoint because both side axes are perpendicular to it.
            var cross = span.axis().cross(side);
            card(buffers, texture, owner, eye, from, to, cross.scale(startWidth), cross.scale(endWidth),
                    green, 96, Math.round(123 * cell.fade()));
            if (texture != null) buffers.endBatch(texture);
            if ((cell.frame() & 1) == 0) {
                var glow = gpu.type(ref(media, media.glow()), EffectMaterial.ADDITIVE);
                card(buffers, glow, owner, eye, from, to, side.scale(startWidth * 1.17), side.scale(endWidth * 1.17),
                        155, 65, Math.round(42 * cell.fade()));
                if (glow != null) buffers.endBatch(glow);
            }
        }
    }

    private static void card(MultiBufferSource.BufferSource buffers, RenderType type, Player owner,
                             Vec3 eye, Vec3 from, Vec3 to, Vec3 startSide, Vec3 endSide,
                             int green, int blue, int alpha) {
        if (type == null || alpha == 0) return;
        Vec3 a = from.subtract(startSide), b = from.add(startSide);
        Vec3 c = to.add(endSide), d = to.subtract(endSide);
        if (collision(owner, from, a) != null || collision(owner, from, b) != null
                || collision(owner, to, c) != null || collision(owner, to, d) != null
                || collision(owner, a, d) != null || collision(owner, b, c) != null) return;
        var vertex = buffers.getBuffer(type);
        vertex.addVertex((float) (a.x - eye.x), (float) (a.y - eye.y), (float) (a.z - eye.z))
                .setUv(0, 1).setColor(255, green, blue, alpha);
        vertex.addVertex((float) (b.x - eye.x), (float) (b.y - eye.y), (float) (b.z - eye.z))
                .setUv(1, 1).setColor(255, green, blue, alpha);
        vertex.addVertex((float) (c.x - eye.x), (float) (c.y - eye.y), (float) (c.z - eye.z))
                .setUv(1, 0).setColor(255, green, blue, alpha);
        vertex.addVertex((float) (d.x - eye.x), (float) (d.y - eye.y), (float) (d.z - eye.z))
                .setUv(0, 0).setColor(255, green, blue, alpha);
    }

    private static Vec3 collision(Player owner, Vec3 from, Vec3 to) {
        if (from.distanceToSqr(to) < 1e-10) return null;
        var hit = owner.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
    }

    private static EffectAssetRef ref(PyrocitorMedia media, PyrocitorMedia.Sprite sprite) {
        return new EffectAssetRef(media.ammo().source().discSha1(), PyrocitorMedia.LEVEL,
                EffectAssetRef.Bank.PARTICLE, sprite.id());
    }

    private static void ensureGpu(PyrocitorMedia media) {
        if (gpuArt == media) return;
        clear();
        var sprites = new ArrayList<EffectGpuCatalog.CpuTexture>();
        for (var sprite : media.flame()) sprites.add(new EffectGpuCatalog.CpuTexture(ref(media, sprite),
                sprite.texture()));
        sprites.add(new EffectGpuCatalog.CpuTexture(ref(media, media.glow()), media.glow().texture()));
        gpu = new EffectGpuCatalog(RacMcClient.media().generation(), sprites, List.of());
        gpuArt = media;
    }
}
