package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Source texture cards along the jet, rendered in the ordinary depth-tested world pass. */
final class PyrocitorJetDrawing {
    private static final int MAX_JETS = 12;
    private static Map<Long, PyrocitorJet.Socket> tailSockets = Map.of();
    private static EffectGpuCatalog gpu;
    private static PyrocitorMedia gpuArt;

    private PyrocitorJetDrawing() {}

    static void clear() {
        if (gpu != null) gpu.close();
        gpu = null;
        gpuArt = null;
        tailSockets = Map.of();
    }

    static void render(RenderLevelStageEvent event, PyrocitorMedia media,
                       Collection<PyrocitorSignal> latestSamples, long tick) {
        var mc = Minecraft.getInstance();
        var camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        double now = tick + (double) event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var jets = latestSamples.stream()
                .filter(sample -> now - sample.tick() < PyrocitorJet.life(sample.gold())
                        && eye.distanceToSqr(sample.from()) <= 48 * 48)
                .sorted(Comparator.comparingDouble(
                        (PyrocitorSignal sample) -> eye.distanceToSqr(sample.from())).thenComparingLong(PyrocitorSignal::revision))
                .limit(MAX_JETS).toList().reversed();
        var nextTails = new HashMap<Long, PyrocitorJet.Socket>();
        if (jets.isEmpty()) {
            tailSockets = nextTails;
            return;
        }
        ensureGpu(media);
        var buffers = mc.renderBuffers().bufferSource();
        for (var sample : jets) {
            Player owner = mc.level.getPlayerByUUID(sample.owner());
            // Freeze the last visible socket as the sample fades; a tail cannot follow an
            // unrelated turn or snap back to the native muzzle just because it aged.
            double age = Math.max(0, now - sample.tick());
            PyrocitorJet.Socket socket = null;
            if (age >= 3) socket = tailSockets.get(sample.revision());
            else if (owner != null) socket = PyrocitorView.socket(mc, event, owner, sample.from(), sample.end(), media);
            Player context = owner == null ? mc.player : owner;
            var span = PyrocitorJet.fit(sample.from(), sample.end(), socket,
                    (from, to) -> collision(context, from, to));
            if (span == null) continue;
            if (socket != null && span.from().equals(socket.lip())) nextTails.put(sample.revision(), socket);
            drawJet(buffers, media, context, eye, span, now, age, sample.owner().getLeastSignificantBits(), sample.gold());
        }
        tailSockets = nextTails;
    }

    private static void drawJet(MultiBufferSource.BufferSource buffers, PyrocitorMedia media, Player owner,
                                Vec3 eye, PyrocitorJet.Span span, double now, double age, long seed, boolean gold) {
        var frames = gold && !media.goldFlame().isEmpty() ? media.goldFlame() : media.flame();
        for (var cell : span.cells(now, age, seed, gold).reversed()) {
            Vec3 from = span.at(cell.begin());
            Vec3 to = span.at(cell.end());
            Vec3 towardEye = eye.subtract(from.lerp(to, .5));
            Vec3 axis = span.paidAxis();
            Vec3 side = axis.cross(towardEye).normalize();
            if (side.lengthSqr() < 1e-8) {
                Vec3 reference = Math.abs(axis.y) > .9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
                side = axis.cross(reference).normalize();
            }
            float startWidth = span.width(cell.begin()), endWidth = span.width(cell.end());
            var texture = gpu.type(ref(media, frames.get(cell.frame())), EffectMaterial.NORMAL);
            int green = 141 + cell.frame() * 9;
            card(buffers, texture, owner, eye, from, to, side.scale(startWidth), side.scale(endWidth),
                    255, green, 96, Math.round(186 * cell.fade()));
            // Both widths lie in the paid planes even for a diagonal lip-to-tip line.
            var cross = axis.cross(side);
            card(buffers, texture, owner, eye, from, to, cross.scale(startWidth), cross.scale(endWidth),
                    255, green, 96, Math.round(123 * cell.fade()));
            if (texture != null) buffers.endBatch(texture);
            if ((cell.frame() & 1) == 0) {
                var glow = gpu.type(ref(media, media.glow()), EffectMaterial.ADDITIVE);
                card(buffers, glow, owner, eye, from, to, side.scale(startWidth * 1.17), side.scale(endWidth * 1.17),
                        255, 155, 65, Math.round(42 * cell.fade()));
                if (glow != null) buffers.endBatch(glow);
            }
        }
        if (gold && media.spark() != null) {
            var axis = span.paidAxis();
            var side = axis.cross(eye.subtract(span.from())).normalize().scale(.025);
            var begin = span.at(span.length() * Math.min(.9, .15 + age * .07));
            var end = span.at(span.length() * Math.min(1, .23 + age * .07));
            var type = gpu.type(ref(media, media.spark()), EffectMaterial.ADDITIVE);
            // Type 25 cools its red channel faster in the Gold branch.
            int visualAge = Math.clamp((int) (age * 3), 0, 31);
            card(buffers, type, owner, eye, begin, end, side, side, 255 - 7 * visualAge,
                    255 - 2 * visualAge, Math.max(0, 255 - 12 * visualAge), 115 - 3 * visualAge);
            if (type != null) buffers.endBatch(type);
        }
    }

    private static void card(MultiBufferSource.BufferSource buffers, RenderType type, Player owner,
                             Vec3 eye, Vec3 from, Vec3 to, Vec3 startSide, Vec3 endSide,
                              int red, int green, int blue, int alpha) {
        if (type == null || alpha == 0) return;
        Vec3 a = from.subtract(startSide), b = from.add(startSide);
        Vec3 c = to.add(endSide), d = to.subtract(endSide);
        var corners = List.of(a, b, c, d);
        // The small pad also queries perfectly axis-aligned, zero-thickness cards.
        var bounds = new AABB(a, b).minmax(new AABB(c, d)).inflate(1e-7);
        for (var shape : owner.level().getBlockCollisions(owner, bounds)) {
            for (var box : shape.toAabbs()) {
                if (PyrocitorJet.intersectsCard(corners, box)) return;
            }
        }
        var vertex = buffers.getBuffer(type);
        vertex.addVertex((float) (a.x - eye.x), (float) (a.y - eye.y), (float) (a.z - eye.z))
                .setUv(0, 1).setColor(red, green, blue, alpha);
        vertex.addVertex((float) (b.x - eye.x), (float) (b.y - eye.y), (float) (b.z - eye.z))
                .setUv(1, 1).setColor(red, green, blue, alpha);
        vertex.addVertex((float) (c.x - eye.x), (float) (c.y - eye.y), (float) (c.z - eye.z))
                .setUv(1, 0).setColor(red, green, blue, alpha);
        vertex.addVertex((float) (d.x - eye.x), (float) (d.y - eye.y), (float) (d.z - eye.z))
                .setUv(0, 0).setColor(red, green, blue, alpha);
    }

    private static Vec3 collision(Player owner, Vec3 from, Vec3 to) {
        if (from.distanceToSqr(to) < 1e-10) return null;
        var hit = TriangleRays.clip(owner.level(), new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
    }

    private static EffectAssetRef ref(PyrocitorMedia media, PyrocitorMedia.Sprite sprite) {
        return new EffectAssetRef(media.ammo().source().discSha1(), PyrocitorMedia.LEVEL,
                EffectAssetRef.Bank.PARTICLE, sprite.id());
    }

    private static void ensureGpu(PyrocitorMedia media) {
        if (gpuArt == media) return;
        clear();
        var sprites = new java.util.LinkedHashMap<EffectAssetRef, EffectGpuCatalog.CpuTexture>();
        var art = new ArrayList<>(media.flame());
        art.addAll(media.goldFlame());
        art.add(media.glow());
        if (media.spark() != null) art.add(media.spark());
        for (var sprite : art) {
            var ref = ref(media, sprite);
            sprites.putIfAbsent(ref, new EffectGpuCatalog.CpuTexture(ref, sprite.texture()));
        }
        gpu = new EffectGpuCatalog(RacMcClient.media().generation(), List.copyOf(sprites.values()), List.of());
        gpuArt = media;
    }
}
