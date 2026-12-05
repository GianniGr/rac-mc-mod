package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef.Bank;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.gameplay.effect.EffectClock;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal.Point;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCue;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomRules;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Source texture/mesh roles and schedules; all geometry stays graphical and depth tested. */
final class DoomVisuals {
    private static final Point STATIONARY = new Point(0, 0, 0);
    private static long generation = Long.MIN_VALUE / 2;
    private static EffectGpuCatalog gpu;
    private static DoomMedia prepared;
    private static EffectRuntime effects;

    private DoomVisuals() {}

    static void invalidate() {
        if (gpu != null) gpu.close();
        gpu = null;
        prepared = null;
        effects = null;
    }

    static void clearEffects() { if (effects != null) effects.clear(); }

    private static void prepare(DoomMedia media) {
        if (prepared == media) return;
        invalidate();
        var textures = new ArrayList<EffectGpuCatalog.CpuTexture>();
        media.particles().forEach((id, image) ->
                textures.add(new EffectGpuCatalog.CpuTexture(ref(media, Bank.PARTICLE, id), image)));
        textures.add(new EffectGpuCatalog.CpuTexture(ref(media, Bank.FX, DoomMedia.RETICLE_A), media.reticle().get(0)));
        textures.add(new EffectGpuCatalog.CpuTexture(ref(media, Bank.FX, DoomMedia.RETICLE_B), media.reticle().get(1)));
        gpu = new EffectGpuCatalog(++generation, textures, List.of(media.flash(), media.debris()));
        effects = new EffectRuntime(media.pal() ? EffectClock.Profile.PAL : EffectClock.Profile.NTSC, 384);
        prepared = media;
    }

    static void burst(DoomMedia media, DoomCue cue, long tick, Vec3 camera) {
        prepare(media);
        var point = point(cue.position());
        var rng = new Random(tick ^ cue.owner().getLeastSignificantBits() ^ cue.position().hashCode());
        if (cue.kind() == DoomCue.Kind.POP) {
            for (int i = 0; i < 20; i++) {
                var at = point.add(rng.nextDouble(-.5, .5), rng.nextDouble(0, .55), rng.nextDouble(-.5, .5));
                sprite(media, cue.owner(), at, STATIONARY, DoomMedia.PUFF, rng.nextInt(35_000, 70_000),
                        0x7f45346a, rng.nextInt(12, 42), 1.045f);
            }
            return;
        }
        if (cue.position().distanceToSqr(camera) > 81) {
            flash(media, cue.owner(), point, rng, 2, 16, cue.gold() ? 0x20469646 : 0x20969696);
            flash(media, cue.owner(), point, rng, 2, 22, cue.gold() ? 0x20507f3c : 0x20507f7f);
        }
        flash(media, cue.owner(), point, rng, 2, 30, cue.gold() ? 0x30007f3c : 0x30007f7f);
        flash(media, cue.owner(), point, rng, 1, 27, 0x20ffffff);
        for (int i = 0; i < 5; i++) {
            var direction = velocity(rng, .15, .12);
            sprite(media, cue.owner(), point, direction, DoomMedia.STREAK, 40_000,
                    burstColor(0x4f007fff, cue.gold()), 64, .985f);
            effects.spawn(new EffectRuntime.Spawn(cue.owner(), media.debris().source(), EffectRuntime.Geometry.MESH,
                    EffectRuntime.Program.SMOKE23_END, point, direction, .6f, .98f, velocity(rng, 1, 1), .08f,
                    0x7f7f7f7f, effects.profile().ticks(26), 0, EffectMaterial.NORMAL_REPEAT));
        }
        for (int i = 0; i < 4; i++) {
            sprite(media, cue.owner(), point, velocity(rng, .04, .025), DoomMedia.PUFF, 170_000,
                    burstColor(0x325f3780, cue.gold()), rng.nextInt(30, 46), 1.014f);
            sprite(media, cue.owner(), point, velocity(rng, .10, .03), DoomMedia.SPARK, 45_000,
                    burstColor(0x7f8fffaf, cue.gold()), rng.nextInt(8, 24), .976f);
        }
    }

    private static int burstColor(int abgr, boolean gold) {
        return gold ? (abgr & 0xffff0000) | (abgr & 0xff) << 8 | (abgr >>> 8 & 0xff) : abgr;
    }

    private static void flash(DoomMedia media, UUID owner, Point at, Random rng, float size, int ticks, int colour) {
        effects.spawn(new EffectRuntime.Spawn(owner, media.flash().source(), EffectRuntime.Geometry.MESH,
                EffectRuntime.Program.FLASH1192, at, STATIONARY, size, 1, velocity(rng, Math.PI, 1),
                .06f, colour, effects.profile().ticks(ticks), 0, EffectMaterial.NORMAL_REPEAT));
    }

    private static void sprite(DoomMedia media, UUID owner, Point at, Point velocity, int texture,
                               float size, int colour, int ticks, float growth) {
        long spawn = effects.spawn(new EffectRuntime.Spawn(owner, ref(media, Bank.PARTICLE, texture),
                EffectRuntime.Geometry.BILLBOARD, EffectRuntime.Program.SMOKE23_END, at, velocity, size, growth,
                STATIONARY, .035f, colour, effects.profile().ticks(ticks), 0, EffectMaterial.ADDITIVE));
        effects.bounds(spawn, .2, 48);
    }

    private static Point velocity(Random rng, double horizontal, double up) {
        return new Point(rng.nextDouble(-horizontal, horizontal), rng.nextDouble(0, up), rng.nextDouble(-horizontal, horizontal));
    }

    static void glow(DoomMedia media, PoseStack pose, MultiBufferSource buffers, float ticks, float size) {
        prepare(media);
        pose.pushPose();
        try {
            pose.translate(0, .14, 0);
            pose.mulPose(Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
            float pulse = .38f + .12f * (float) Math.sin(ticks * .62);
            quad(buffers.getBuffer(gpu.type(ref(media, Bank.PARTICLE, DoomMedia.PUFF), EffectMaterial.ADDITIVE)),
                    pose, .30f * size, 125, 162, 255, (int) (pulse * 255));
        } finally {
            pose.popPose();
        }
    }

    static void render(RenderLevelStageEvent event, long tick) {
        var mc = Minecraft.getInstance();
        var camera = event.getCamera();
        var buffers = mc.renderBuffers().bufferSource();
        if (mc.player != null && DoomClient.showsCanister(mc.player, 0) && !mc.player.isSpectator()
                && camera.getEntity() == mc.player && mc.screen == null) {
            var art = DoomResources.get();
            if (art != null) {
                prepare(art);
                preview(art, mc.player, camera.getPosition(), tick, buffers);
            }
        }
        if (prepared == null || DoomResources.get() != prepared) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var step = effects.advance((tick + partial) / 20, mc.isPaused());
        var from = point(camera.getPosition());
        EffectWorldRenderer.render(new PoseStack(), buffers, gpu, effects.snapshot(from, step.interpolation()),
                from, camera.rotation());
    }

    private static void preview(DoomMedia media, Player player, Vec3 camera, long tick,
                                MultiBufferSource.BufferSource buffers) {
        var origin = DoomRules.palm(player.position(), player.getEyeHeight(), player.getYRot(), player.getMainArm());
        var world = player.level();
        var root = DoomRules.palmRoot(player.position(), player.getEyeHeight());
        if (world.clip(new ClipContext(root, origin, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                .getType() != HitResult.Type.MISS) return;
        var velocity = DoomRules.launch(player.getYRot(), player.getXRot());
        for (int i = 0; i < 40; i++) {
            velocity = velocity.add(0, -DoomRules.GRAVITY, 0);
            var to = origin.add(velocity);
            if (!world.hasChunkAt(BlockPos.containing(to))) return;
            var hit = world.clip(new ClipContext(origin, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
            if (hit.getType() != HitResult.Type.MISS) {
                var normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
                var at = hit.getLocation().add(normal.scale(.025)).subtract(camera);
                var pose = new PoseStack();
                pose.translate(at.x, at.y, at.z);
                pose.mulPose(new org.joml.Quaternionf().rotationTo(0, 0, 1,
                        (float) normal.x, (float) normal.y, (float) normal.z));
                int[] layers = {DoomMedia.RETICLE_A, DoomMedia.RETICLE_B};
                for (int layer = 0; layer < layers.length; layer++) {
                    if (layer == 1) pose.mulPose(com.mojang.math.Axis.ZP.rotation(
                            (float) ((tick % 60) * Math.TAU / 60)));
                    var type = gpu.type(ref(media, Bank.FX, layers[layer]), EffectMaterial.ADDITIVE);
                    quad(buffers.getBuffer(type), pose, .73f, 175, 175, 175, 144);
                    buffers.endBatch(type);
                }
                return;
            }
            origin = to;
        }
    }

    private static void quad(VertexConsumer out, PoseStack pose, float half, int red, int green, int blue, int alpha) {
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            out.addVertex(pose.last(), (2 * u - 1) * half, (1 - 2 * v) * half, 0)
                    .setUv(u, v).setColor(red, green, blue, alpha);
        }
    }

    private static Point point(Vec3 vector) { return new Point(vector.x, vector.y, vector.z); }
    private static EffectAssetRef ref(DoomMedia media, Bank bank, int id) {
        return new EffectAssetRef(media.discSha1(), 1, bank, id);
    }
}
