package com.github.giannigr.racmc.client.pyrocitor;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.effect.EffectGpuCatalog;
import com.github.giannigr.racmc.client.effect.EffectWorldRenderer;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.effect.EffectMaterial;
import com.github.giannigr.racmc.effect.EffectRuntime;
import com.github.giannigr.racmc.effect.EffectSignal.Point;
import com.github.giannigr.racmc.item.weapon.pyrocitor.PyrocitorSignal;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class PyrocitorDrawing extends BlockEntityWithoutLevelRenderer {
    static final int LIFE = 6;
    private static final Point ZERO = new Point(0, 0, 0);
    private static final Rac1ItemTextureLease<ResourceLocation> WEAPON_TEXTURES =
            Rac1ImportedItemDrawing.textures("pyrocitor");
    private static final Rac1ItemTextureLease<ResourceLocation> AMMO_TEXTURES =
            Rac1ImportedItemDrawing.textures("pyrocitor_ammo");
    private static final Rac1ItemTextureLease<ResourceLocation> PILOT_TEXTURES =
            Rac1ImportedItemDrawing.textures("pyrocitor_pilot");
    private static PyrocitorMedia itemArt;
    private static Rac1ImportedItemPose.Sample idle;
    private static float[] nozzle;
    private static EffectGpuCatalog gpu;
    private static PyrocitorMedia gpuArt;

    private final boolean ammo;

    private PyrocitorDrawing(boolean ammo) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        this.ammo = ammo;
    }

    @SubscribeEvent public static void register(RegisterClientExtensionsEvent event) {
        register(event, "pyrocitor", false);
        register(event, "pyrocitor_ammo", true);
    }

    private static void register(RegisterClientExtensionsEvent event, String key, boolean ammo) {
        var id = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> event.registerItem(new IClientItemExtensions() {
            private PyrocitorDrawing renderer;

            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new PyrocitorDrawing(ammo);
                return renderer;
            }
        }, item));
    }

    static void clear() {
        WEAPON_TEXTURES.clear();
        AMMO_TEXTURES.clear();
        PILOT_TEXTURES.clear();
        if (gpu != null) gpu.close();
        gpu = null;
        gpuArt = null;
        itemArt = null;
        idle = null;
        nozzle = null;
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext display, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        var media = PyrocitorClientMedia.current();
        if (media == null) return;
        pose.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(pose);
            if (ammo) {
                var art = media.ammo();
                var mesh = art.mesh();
                if (display == ItemDisplayContext.GUI) Rac1ImportedItemDrawing.fitGui(pose, mesh.positions());
                var textures = AMMO_TEXTURES.get(art, Rac1ImportedItemDrawing.epoch(),
                        art.textures().toArray(Rac1Texture[]::new)).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(pose, buffers, mesh, textures, light, false);
                return;
            }
            if (itemArt != media) {
                idle = Rac1ImportedItemPose.sample(media.weapon(), 1, 0);
                nozzle = Rac1AttachmentSampler.sample(media.weapon(), "sequence_1", 0, 0).orElseThrow();
                itemArt = media;
            }
            var weapon = media.weapon();
            if (display == ItemDisplayContext.GUI) {
                Rac1ImportedItemDrawing.fitGui(pose, idle.positions());
                light = Rac1MeshRenderer.FULL_LIGHT;
            }
            var textures = WEAPON_TEXTURES.get(weapon, Rac1ImportedItemDrawing.epoch(),
                    weapon.textures()).toArray(ResourceLocation[]::new);
            Rac1MeshRenderer.render(pose, buffers, weapon.mesh(), idle.positions(), idle.normals(),
                    textures, light, false);
            if (display.firstPerson() || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
                var pilot = media.pilot();
                pose.translate(nozzle[12], nozzle[13], nozzle[14]);
                pose.scale(.5f, .5f, .5f);
                var pilotTextures = PILOT_TEXTURES.get(pilot, Rac1ImportedItemDrawing.epoch(),
                        pilot.textures().toArray(Rac1Texture[]::new)).toArray(ResourceLocation[]::new);
                Rac1MeshRenderer.render(pose, buffers, pilot.mesh(), pilotTextures, Rac1MeshRenderer.FULL_LIGHT, false);
            }
        } finally {
            pose.popPose();
        }
    }

    private static EffectAssetRef ref(PyrocitorMedia media, PyrocitorMedia.Sprite sprite) {
        return new EffectAssetRef(media.ammo().source().discSha1(), PyrocitorMedia.LEVEL,
                EffectAssetRef.Bank.PARTICLE, sprite.id());
    }

    static void flames(RenderLevelStageEvent event, PyrocitorMedia media,
                       Iterable<PyrocitorSignal> samples, long tick) {
        if (gpuArt != media) {
            var sprites = new ArrayList<EffectGpuCatalog.CpuTexture>();
            for (var sprite : media.flame()) sprites.add(new EffectGpuCatalog.CpuTexture(ref(media, sprite),
                    sprite.texture()));
            sprites.add(new EffectGpuCatalog.CpuTexture(ref(media, media.glow()), media.glow().texture()));
            if (gpu != null) gpu.close();
            gpu = new EffectGpuCatalog(RacMcClient.media().generation(), sprites, List.of());
            gpuArt = media;
        }
        var camera = event.getCamera();
        var cameraPoint = point(camera.getPosition());
        double partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var flame = new ArrayList<EffectRuntime.Draw>();
        var glow = new ArrayList<EffectRuntime.Draw>();
        for (var sample : samples) {
            double age = Math.max(0, tick + partial - sample.tick());
            if (age >= LIFE || sample.end().distanceToSqr(sample.from()) <= 1e-6
                    || camera.getPosition().distanceToSqr(sample.from()) > 48 * 48) continue;
            for (int i = 0; i < 3; i++) {
                long seed = sample.revision() * 31 + i * 19;
                var sprite = media.flame().get((int) (seed & 7));
                double travel = Math.min(1, .10 + i * .29 + age * .056);
                Vec3 position = sample.from().lerp(sample.end(), travel);
                var rotation = new Point(0, 0, (seed & 255) * Math.TAU / 256 + age * .10);
                float fade = (float) (1 - age / LIFE);
                int alpha = Math.round(64 * fade);
                flame.add(new EffectRuntime.Draw(seed, ref(media, sprite), EffectRuntime.Geometry.BILLBOARD,
                        point(position), (float) (42000 + age * 8000), rotation,
                        0xff762000 | alpha, EffectMaterial.NORMAL));
                if (i == 0) {
                    glow.add(new EffectRuntime.Draw(seed, ref(media, media.glow()), EffectRuntime.Geometry.BILLBOARD,
                            point(position), (float) (70000 + age * 9500), ZERO,
                            0xa0600000 | Math.round(26 * fade), EffectMaterial.ADDITIVE));
                }
            }
        }
        flame.sort(java.util.Comparator.comparingDouble((EffectRuntime.Draw draw) ->
                draw.position().distanceSquared(cameraPoint)).reversed());
        flame.addAll(glow);
        EffectWorldRenderer.render(new PoseStack(), Minecraft.getInstance().renderBuffers().bufferSource(),
                gpu, flame, cameraPoint, camera.rotation());
    }

    private static Point point(Vec3 vector) {
        return new Point(vector.x, vector.y, vector.z);
    }
}
