package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.visibomb.VisibombMedia;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.settings.RacClientPreferences;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombGunItem;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMissile;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Frame;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Vector3f;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
final class VisibombEffects {
    private static final int LIMIT = 32;
    private static final int BLAST_TICKS = 12;
    private static final Map<VisibombMissile, VisibombSound> FLYING = new IdentityHashMap<>();
    private static final List<Blast> BLASTS = new ArrayList<>();
    private static final List<OneShot> SOUNDS = new ArrayList<>();
    private static final Rac1ItemTextureLease<net.minecraft.resources.ResourceLocation> NOISE =
            new Rac1ItemTextureLease<>((ignored, texture) -> Rac1ClientTextures.registerClamped("visibomb_static", texture),
                    Rac1ClientTextures::release);
    private static VisibombMedia ready;
    private static Draw draw;
    private static EffectGpuCatalog gpu;
    private static long gpuGeneration = Long.MIN_VALUE / 2;

    private record Blast(Vec3 center, long tick, long pattern) {}
    private record OneShot(VisibombSound voice, long expires) {}
    private record Draw(ItemStack stack, VisibombMedia media, long born, int first, int second) {}

    private VisibombEffects() {}

    static void track(VisibombMissile missile) {
        if (FLYING.size() < LIMIT) FLYING.putIfAbsent(missile, null);
    }

    static void untrack(Minecraft mc, VisibombMissile missile) {
        stop(mc, FLYING.remove(missile));
    }

    static void scheduleDraw(Minecraft mc) {
        var media = refreshMedia(mc);
        if (media == null || mc.player == null) return;
        draw = new Draw(mc.player.getMainHandItem(), media, VisibombClient.ticks(),
                media.drawCueTick(1), media.drawCueTick(2));
    }

    static void weaponCue(Minecraft mc, int clip, Vec3 point) {
        var media = refreshMedia(mc);
        if (media != null && clip < media.weaponSounds().size()) play(mc, media.weaponSounds().get(clip), point);
    }

    static void blast(Minecraft mc, Frame frame) {
        var media = refreshMedia(mc);
        if (media == null || BLASTS.size() >= LIMIT) return;
        BLASTS.add(new Blast(frame.point(), VisibombClient.ticks(), frame.token().getMostSignificantBits()));
        play(mc, media.missileSounds().get(1), frame.point());
    }

    private static void play(Minecraft mc, Rac1AudioCatalog.Clip clip, Vec3 point) {
        if (SOUNDS.size() >= LIMIT) return;
        var voice = new VisibombSound(clip, point);
        SOUNDS.add(new OneShot(voice, VisibombClient.ticks() + 100));
        mc.getSoundManager().play(voice);
    }

    static void tick(Minecraft mc) {
        boolean held = mc.player != null && mc.player.getMainHandItem().getItem() instanceof VisibombGunItem;
        var media = held || !FLYING.isEmpty() || ready != null ? refreshMedia(mc) : null;
        var it = FLYING.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var missile = entry.getKey();
            var voice = entry.getValue();
            if (missile.isRemoved() || mc.level != missile.level()) {
                stop(mc, voice);
                it.remove();
            } else if (voice != null) {
                voice.move(missile.position());
            } else if (missile.committed() && media != null && mc.getCameraEntity() != null
                    && missile.distanceToSqr(mc.getCameraEntity()) <= 32 * 32) {
                var loop = new VisibombSound(media.missileSounds().getFirst(), missile.position());
                entry.setValue(loop);
                mc.getSoundManager().play(loop);
            }
        }
        long now = VisibombClient.ticks();
        if (draw != null) {
            if (mc.player == null || draw.stack() != mc.player.getMainHandItem() || draw.media() != media) {
                draw = null;
            } else {
                long age = now - draw.born();
                if (age == draw.first()) play(mc, media.weaponSounds().get(1), mc.player.position());
                if (age == draw.second()) play(mc, media.weaponSounds().get(2), mc.player.position());
                if (age >= draw.second()) draw = null;
            }
        }
        BLASTS.removeIf(blast -> now - blast.tick() >= BLAST_TICKS);
        SOUNDS.removeIf(sound -> {
            if (sound.expires() > now) return false;
            stop(mc, sound.voice());
            return true;
        });
    }

    private static VisibombMedia refreshMedia(Minecraft mc) {
        var media = VisibombResources.get();
        if (ready != media) {
            clearPresentation(mc);
            FLYING.replaceAll((missile, voice) -> {
                stop(mc, voice);
                return null;
            });
            ready = media;
        }
        return media;
    }

    static void clear(Minecraft mc) {
        FLYING.values().forEach(voice -> stop(mc, voice));
        FLYING.clear();
        clearPresentation(mc);
        ready = null;
    }

    private static void clearPresentation(Minecraft mc) {
        SOUNDS.forEach(sound -> stop(mc, sound.voice()));
        SOUNDS.clear();
        BLASTS.clear();
        draw = null;
        NOISE.clear();
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }

    private static void stop(Minecraft mc, VisibombSound voice) {
        if (voice == null) return;
        mc.getSoundManager().stop(voice);
        voice.close();
    }

    @SubscribeEvent public static void fog(ViewportEvent.ComputeFogColor event) {
        if (!VisibombClient.following()) return;
        event.setRed(.25F);
        event.setGreen(.38F);
        event.setBlue(.25F);
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        if (!VisibombClient.following()) return;
        var gui = event.getGuiGraphics();
        int width = gui.guiWidth(), height = gui.guiHeight();
        gui.fill(0, 0, width, height, 0x20304020);
        for (int y = 0; y < height; y += 4) gui.fill(0, y, width, y + 1, 0x26000800);
        if (ready == null) return;
        var texture = NOISE.get(ready, Rac1ImportedItemDrawing.epoch(), new Rac1Texture[]{ready.staticNoise()}).getFirst();
        var render = gui.pose();
        render.pushPose();
        try {
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            float fringe = (float) Math.max(0, VisibombClient.distanceFraction() - .68) * .8F;
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(.45F, .70F, .54F, .12F + fringe);
            boolean reducedMotion = RacClientPreferences.snapshot().reducedCameraMotion();
            long tick = VisibombClient.ticks();
            int x = staticScroll(tick, 7, reducedMotion);
            int y = staticScroll(tick, 3, reducedMotion);
            int tile = Math.max(32, Math.max((width + 15) / 16, (height + 12) / 13));
            for (int row = -y; row < height; row += tile) {
                for (int col = -x; col < width; col += tile) gui.blit(texture, col, row, 0, 0, tile, tile, tile, tile);
            }
        } finally {
            gui.flush();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, 1);
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            render.popPose();
        }
    }

    static int staticScroll(long tick, int speed, boolean reducedMotion) {
        return reducedMotion ? 0 : (int) (tick * speed % 16);
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ready == null || BLASTS.isEmpty()) return;
        var atlas = new EffectAssetRef(ready.disc(), VisibombMedia.LEVEL, EffectAssetRef.Bank.PARTICLE,
                VisibombMedia.BLAST_TEXTURE);
        if (gpu == null) gpu = new EffectGpuCatalog(++gpuGeneration, List.of(
                new EffectGpuCatalog.CpuTexture(atlas, ready.blastParticle())), List.of());
        var sparkType = gpu.type(atlas, EffectMaterial.ADDITIVE);
        var puffType = gpu.type(atlas, EffectMaterial.NORMAL);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var camera = event.getCamera();
        var right = new Vector3f(1, 0, 0).rotate(camera.rotation());
        var up = new Vector3f(0, 1, 0).rotate(camera.rotation());
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (var blast : BLASTS) {
            var center = blast.center().subtract(camera.getPosition());
            if (center.lengthSqr() > 64 * 64) continue;
            float t = (VisibombClient.ticks() - blast.tick() + partial) / BLAST_TICKS;
            var out = buffers.getBuffer(sparkType);
            quad(out, center, right, up, .4F + 1.6F * t, color(Math.max(0, 1 - 2 * t), 0xffc478));
            double phase = (blast.pattern() & 255) * .0245;
            for (int i = 0; i < 10; i++) {
                double angle = phase + 2.39996 * i;
                var radial = new Vec3(Math.cos(angle), (i % 5 - 2) * .36, Math.sin(angle)).normalize();
                quad(out, center.add(radial.scale(2.5 * t)), right, up, .11F + .13F * t,
                        color(1 - t, i % 2 == 0 ? 0xfec561 : 0x9fe0ff));
            }
            out = buffers.getBuffer(puffType);
            for (int i = 0; i < 10; i++) {
                double angle = phase + 2.39996 * i;
                var drift = new Vec3(Math.cos(angle) * t * 1.7, .15 + (i % 3 + 1) * t * .32,
                        Math.sin(angle) * t * 1.7);
                quad(out, center.add(drift), right, up, .22F + .76F * t, color((1 - t) * .65F, 0x857867));
            }
        }
        buffers.endBatch(sparkType);
        buffers.endBatch(puffType);
    }

    private static int color(float alpha, int rgb) {
        return ((int) (Math.clamp(alpha, 0, 1) * 255) << 24) | rgb;
    }

    static void quad(VertexConsumer out, Vec3 center, Vector3f right, Vector3f up, float size, int color) {
        for (int corner = 0; corner < 4; corner++) {
            float u = corner == 1 || corner == 2 ? 1 : 0;
            float v = corner < 2 ? 1 : 0;
            float x = (2 * u - 1) * size, y = (1 - 2 * v) * size;
            out.addVertex((float) center.x + x * right.x + y * up.x,
                    (float) center.y + x * right.y + y * up.y,
                    (float) center.z + x * right.z + y * up.z).setUv(u, v).setColor(color);
        }
    }
}
