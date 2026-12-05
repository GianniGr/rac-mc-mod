package com.github.giannigr.racmc.presentation.client.decoy;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.decoy.DecoyGloveArt;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.presentation.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.presentation.client.sound.Rac1BurstPitch;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoyGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoySignal;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Bounded, client-local original sounds and visual-only pop/flash envelopes. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class DecoyPresentation {
    private static final ResourceLocation SOUND = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "decoy");
    private static final Rac1ItemTextureLease<ResourceLocation> FLASH = Rac1ImportedItemDrawing.textures("decoy_flash");
    private static final Rac1ItemTextureLease<ResourceLocation> GOLD_FLASH =
            Rac1ImportedItemDrawing.textures("decoy_gold_flash");
    private static final int CAP = 64;
    private static final RandomSource RANDOM = RandomSource.create();

    private record Effect(Vec3 at, long tick, DecoySignal.Kind kind, long seed, boolean gold) {}
    private record Playing(Voice voice, long end) {}

    private static final ArrayDeque<Effect> EFFECTS = new ArrayDeque<>();
    private static final ArrayDeque<Playing> VOICES = new ArrayDeque<>();
    private static ClientLevel world;
    private static DecoyGloveArt.Media media;
    private static EffectGpuCatalog gpu;
    private static long gpuGeneration = Long.MIN_VALUE / 2;
    private static long reload = -1;
    private static Rac1Texture[] goldFlash;

    private DecoyPresentation() {}

    public static void accept(DecoySignal signal) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !signal.dimension().equals(mc.level.dimension().location())
                || signal.point().distanceToSqr(mc.player.position()) > 34 * 34) return;
        boolean ready = refresh(mc);
        var at = signal.point();
        long tick = world.getGameTime();
        var kind = signal.kind();
        if (kind == DecoySignal.Kind.POP || kind == DecoySignal.Kind.BURST) {
            if (EFFECTS.size() == CAP) EFFECTS.removeFirst();
            EFFECTS.addLast(new Effect(at, tick, kind, RANDOM.nextLong(), signal.gold()));
        }
        if (!ready) return;
        var clip = switch (kind) {
            case DRY -> media.dry();
            case RELEASE -> media.release();
            case BOUNCE, HIT -> media.bounceOrHit();
            case POP, BURST -> null;
        };
        if (clip != null) {
            play(mc, tick, at, clip.pcm(), clip.rate(), clip.gain(), 1);
        } else if (kind == DecoySignal.Kind.BURST) {
            var burst = media.burst();
            play(mc, tick, at, burst.pcm(), 48_000, 1, Rac1BurstPitch.sample(burst.pitchBendPercent(), RANDOM));
        }
    }

    private static void play(Minecraft mc, long tick, Vec3 point, byte[] pcm, float rate, float gain, float pitch) {
        var manager = mc.getSoundManager();
        if (VOICES.size() == CAP) manager.stop(VOICES.removeFirst().voice());
        var voice = new Voice(point, pcm, rate, gain, pitch);
        manager.play(voice);
        VOICES.addLast(new Playing(voice, tick + (long) Math.ceil(pcm.length * 10 / (rate * pitch)) + 5));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != world || media != null || !EFFECTS.isEmpty() || mc.player != null
                && mc.player.getMainHandItem().getItem() instanceof DecoyGloveItem) refresh(mc);
        if (world == null) return;
        long tick = world.getGameTime();
        EFFECTS.removeIf(effect -> tick - effect.tick() >= 16);
        VOICES.removeIf(voice -> tick >= voice.end());
    }

    private static boolean refresh(Minecraft mc) {
        long epoch = Rac1ImportedItemDrawing.epoch();
        var current = mc.level == null ? null : DecoyMedia.get();
        if (world != mc.level) EFFECTS.clear();
        if (world != mc.level || reload != epoch || media != current) {
            VOICES.forEach(voice -> mc.getSoundManager().stop(voice.voice()));
            VOICES.clear();
            if (gpu != null) gpu.close();
            gpu = null;
            DecoyGloveRendering.clearMedia();
            DecoyRenderer.clearMedia();
            FLASH.clear();
            GOLD_FLASH.clear();
            goldFlash = null;
            world = mc.level;
            reload = epoch;
            media = current;
        }
        return media != null;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || EFFECTS.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (!refresh(mc)) return;
        var type = gpu().type(ref(EffectAssetRef.Bank.PARTICLE, media.puffSlot()), EffectMaterial.ADDITIVE);
        var buffers = mc.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var poses = event.getPoseStack();
        for (var effect : EFFECTS) {
            float age = world.getGameTime() - effect.tick() + partial;
            Vec3 point = effect.at().subtract(camera);
            if (effect.kind() == DecoySignal.Kind.BURST) {
                if (age >= 7) continue;
                var art = media.flash();
                var textures = flashTextures(effect.gold());
                poses.pushPose();
                try {
                    poses.translate(point.x, point.y + .40, point.z);
                    float scale = .42f + .11f * age;
                    poses.scale(scale, scale, scale);
                    Rac1MeshRenderer.render(poses, buffers, art.mesh(), textures, Rac1MeshRenderer.FULL_LIGHT, false);
                } finally {
                    poses.popPose();
                }
            } else {
                var out = buffers.getBuffer(type);
                var rng = RandomSource.create(effect.seed());
                poses.pushPose();
                try {
                    poses.translate(point.x, point.y + .25, point.z);
                    poses.mulPose(event.getCamera().rotation());
                    int alpha = Math.clamp((int) ((16 - age) * 11), 0, 180);
                    for (int i = 0; i < 10; i++) {
                        float x = (rng.nextFloat() - .5f) * (.4f + .03f * age);
                        float y = (rng.nextFloat() - .5f) * (.4f + .03f * age) + .014f * age;
                        quad(out, poses.last(), x, y, .06f + .013f * age, alpha);
                    }
                } finally {
                    poses.popPose();
                }
                buffers.endBatch(type);
            }
        }
    }

    private static ResourceLocation[] flashTextures(boolean gold) {
        var source = media.flash().textures();
        if (!gold) return FLASH.get(media, reload, source).toArray(ResourceLocation[]::new);
        if (goldFlash == null) {
            goldFlash = new Rac1Texture[source.length];
            for (int i = 0; i < source.length; i++) {
                var base = source[i];
                byte[] shifted = base.pixels().clone();
                // The original Gold beam explosion applies shift bit 1: swap red/green.
                for (int at = 0; at < shifted.length; at += 4) {
                    byte red = shifted[at + 1];
                    shifted[at + 1] = shifted[at + 2];
                    shifted[at + 2] = red;
                }
                goldFlash[i] = new Rac1Texture(base.width(), base.height(), shifted);
            }
        }
        return GOLD_FLASH.get(media, reload, goldFlash).toArray(ResourceLocation[]::new);
    }

    static void reticle(RenderLevelStageEvent event, LocalPlayer player) {
        var mc = Minecraft.getInstance();
        if (!refresh(mc)) return;
        var hit = DecoyGloveItem.preview(player);
        if (hit == null) return;
        var normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        var at = hit.getLocation().add(normal.scale(.017)).subtract(event.getCamera().getPosition());
        var axis = new Vector3f((float) normal.x, (float) normal.y, (float) normal.z);
        var phase = (world.getGameTime() % 60 + event.getPartialTick().getGameTimeDeltaPartialTick(false)) / 60;
        var poses = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        for (int i = 0; i < 2; i++) {
            var type = gpu().type(ref(EffectAssetRef.Bank.FX, DecoyGloveArt.RETICLE_INNER + i),
                    EffectMaterial.ADDITIVE);
            poses.pushPose();
            try {
                poses.translate(at.x, at.y, at.z);
                poses.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 0, 1), axis)
                        .rotateZ((float) (Math.TAU * phase * (i == 0 ? 1 : -1))));
                quad(buffers.getBuffer(type), poses.last(), 0, 0, .45f, 105);
                buffers.endBatch(type);
            } finally {
                poses.popPose();
            }
        }
    }

    private static EffectGpuCatalog gpu() {
        if (gpu == null) {
            gpu = new EffectGpuCatalog(++gpuGeneration, List.of(
                    new EffectGpuCatalog.CpuTexture(ref(EffectAssetRef.Bank.PARTICLE, media.puffSlot()), media.puff()),
                    new EffectGpuCatalog.CpuTexture(ref(EffectAssetRef.Bank.FX, DecoyGloveArt.RETICLE_INNER), media.reticleInner()),
                    new EffectGpuCatalog.CpuTexture(ref(EffectAssetRef.Bank.FX, DecoyGloveArt.RETICLE_OUTER), media.reticleOuter())),
                    List.of());
        }
        return gpu;
    }

    private static EffectAssetRef ref(EffectAssetRef.Bank bank, int slot) {
        return new EffectAssetRef(media.imageSha1(), 1, bank, slot);
    }

    private static void quad(VertexConsumer out, PoseStack.Pose pose, float centerX, float centerY,
                             float half, int alpha) {
        for (int n = 0; n < 4; n++) {
            int x = n == 1 || n == 2 ? 1 : -1;
            int y = n < 2 ? -1 : 1;
            out.addVertex(pose, centerX + x * half, centerY + y * half, 0)
                    .setUv((x + 1) / 2f, (1 - y) / 2f).setColor(255, 215, 187, alpha);
        }
    }

    private static final class Voice extends AbstractSoundInstance {
        private final Rac1PcmStream stream;

        Voice(Vec3 at, byte[] pcm, float rate, float gain, float pitch) {
            super(SOUND, SoundSource.PLAYERS, RandomSource.create());
            x = at.x;
            y = at.y;
            z = at.z;
            volume = gain;
            this.pitch = pitch;
            stream = new Rac1PcmStream(pcm, rate);
        }

        @Override public WeighedSoundEvents resolve(SoundManager manager) {
            sound = new Sound(SOUND, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 32);
            return new WeighedSoundEvents(SOUND, null);
        }

        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean loop) {
            return CompletableFuture.completedFuture(stream);
        }
    }
}
